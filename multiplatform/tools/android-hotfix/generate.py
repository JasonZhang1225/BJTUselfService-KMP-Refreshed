"""Build a signed, cumulative Android rule patch against an exact KMP package artifact."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

from dex import parse, require, validate, verify_loader_diff

HERE = Path(__file__).resolve().parent
PACKAGE = "team.bjtuss.bjtuselfservice.kmp"
RULE_FILE = Path("multiplatform/androidApp/src/main/java/team/bjtuss/bjtuselfservice/kmp/hotfix/HotfixRules.java")
ACADEMIC_FILE = Path("multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/hotfix/AcademicRules.kt")
CLASSPATH = os.pathsep.join(str(HERE / p) for p in ("build/classes/java/main", "build/libs/*"))


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def tool(name):
    suffix = (".bat" if name in ("d8", "apksigner") else ".exe") if os.name == "nt" else ""
    return Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0" / (name + suffix)


def output(*cmd):
    return subprocess.check_output(cmd).decode("utf8", "replace")


def inspect(apk, test, ci=False):
    cert = output(tool("apksigner"), "verify", "--print-certs", apk)
    fingerprints = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})", cert)
    require(len(fingerprints) == 1, "Expected one APK signer")
    info = output(tool("aapt"), "dump", "badging", apk)
    match = re.search(r"package: name='([^']+)' versionCode='([0-9]+)'", info)
    require(match and "native-code: 'arm64-v8a'" in info.splitlines(),
            "Wrong package or ABI")
    tree = output(tool("aapt"), "dump", "xmltree", apk, "AndroidManifest.xml")
    ids = re.findall(r'android:name[^\n]*="TINKER_ID"[^\n]*\n\s*A: android:value[^=]*="([^"]+)"', tree)
    build_pattern = r"[0-9]+_[0-9]+"
    if test and not ci:
        build_pattern = f"(?:{build_pattern}|local)"
    pattern = f"bjtu_{match[2]}_{build_pattern}" + ("_series" if ci else "_test" if test else "")
    require(len(ids) == 1 and re.fullmatch(pattern, ids[0]), "Missing or unexpected TINKER_ID")
    build = ids[0].removesuffix("_series").split("_", 2)[2]
    package = PACKAGE + (f".r{build}.hfseries" if ci else ".hftest" if test else "")
    require(match[1] == package, "Wrong package")
    with zipfile.ZipFile(apk) as z:
        require(len(z.namelist()) == len(set(z.namelist())), "Duplicate APK entries")
        require([k for k in z.namelist() if k.endswith(".dex")] == ["classes.dex"], "Single DEX required")
        base, _ = parse(z.read("classes.dex"))
    return ids[0], package, match[2], fingerprints[0], base


def compile_rules(folder, source):
    sdk = Path(os.environ["ANDROID_HOME"]) / "platforms/android-36/android.jar"
    subprocess.run(["javac", "-encoding", "UTF-8", "--release", "8", "-Xlint:-options", "-proc:none",
                    "-d", folder / "classes", source], check=True)
    require((HERE / "build/libs/AcademicRules.kt").read_bytes() ==
            (HERE.parents[2] / ACADEMIC_FILE).read_bytes(), "Stale academic rules, rebuild cli")
    subprocess.run(["jar", "cf", "rules.jar", "-C", "classes", ".",
                    "-C", HERE / "build/classes/kotlin/main", "team"], cwd=folder, check=True)
    subprocess.run([tool("d8"), "--min-api", "28", "--release", "--lib", sdk,
                    "--output", ".", "rules.jar"], cwd=folder, check=True)
    return (folder / "classes.dex").read_bytes()


def build(folder, apk, base, ident, data):
    validate(base, data)
    shutil.copyfile(apk, folder / "overlay.apk")
    with zipfile.ZipFile(folder / "overlay.apk", "a") as overlay:
        overlay.writestr("a.dex", data, compress_type=zipfile.ZIP_DEFLATED)
    subprocess.run(["java", "-Xmx2500m", "-cp", CLASSPATH, "PatchRunner",
                    HERE / "config.xml", "out", apk, "overlay.apk"], cwd=folder, check=True)
    unsigned = folder / "out/patch_unsigned.apk"
    with zipfile.ZipFile(unsigned) as patch:
        meta = patch.read("assets/package_meta.txt").decode().splitlines()
        require(all(k + "=" + ident in meta for k in ("TINKER_ID", "NEW_TINKER_ID")), "ID changed")
        require(patch.read("a.dex") == data and patch.read("classes.dex").startswith(b"DXDIFF"),
                "Unexpected DEX payload")
        expected = {"a.dex", "classes.dex", "test.dex", "assets/dex_meta.txt", "assets/package_meta.txt"}
        require(set(patch.namelist()) == expected and len(patch.namelist()) == len(expected),
                "Unexpected patch entries")
        verify_loader_diff(base, (folder / "out/tempPatchedDexes/classes.dex").read_bytes())
    return unsigned


def generate(args):
    require(re.fullmatch(r"v[0-9]+(?:[.][0-9]+){2}(?:(?i:Hotfix)[0-9]+|-[A-Za-z0-9.-]+)?", args.tag), "Invalid release tag")
    require(re.fullmatch("[1-9][0-9]{0,17}", args.sequence), "Invalid sequence")
    apk = args.base.resolve(strict=True)
    digest = sha(apk)
    ident, package, code, fingerprint, base = inspect(apk, args.test, args.ci)
    if args.build_id:
        suffix = "_series" if args.ci else "_test" if args.test else ""
        require(ident == f"bjtu_{code}_" + args.build_id.replace(".", "_") + suffix, "Wrong base run")
    if args.revoke:
        name = f"android-{ident}-{args.sequence}.revoke"
        row = "|".join([ident, package, code, args.tag, name, digest, args.sequence, "0", "revoke"])
        with tempfile.TemporaryDirectory() as temp:
            signed = Path(temp) / name
            subprocess.run(["java", "-cp", CLASSPATH, "SignManifest", fingerprint, signed, row], check=True)
            args.out.mkdir(parents=True, exist_ok=False)
            shutil.copyfile(signed, args.out / name)
        print(f"OK withdrawal {name} base={digest}")
        return
    name = f"android-{ident}-{args.sequence}.patch"
    with tempfile.TemporaryDirectory() as temp:
        folder = Path(temp)
        data = compile_rules(folder, args.source.resolve(strict=True))
        unsigned = build(folder, apk, base, ident, data)
        require(sha(apk) == digest, "Base changed")
        signed = folder / name
        subprocess.run(["jarsigner", "-keystore", os.environ["BJTU_ANDROID_KEYSTORE"],
                        "-storepass:env", "BJTU_ANDROID_STORE_PASSWORD", "-keypass:env", "BJTU_ANDROID_KEY_PASSWORD",
                        "-sigalg", "SHA256withRSA", "-digestalg", "SHA-256", "-signedjar", signed, unsigned,
                        os.environ["BJTU_ANDROID_KEY_ALIAS"]], check=True)
        length = signed.stat().st_size
        require(0 < length <= 2_097_152, "Oversize patch")
        row = "|".join([ident, package, code, args.tag, name, digest, args.sequence, str(length), sha(signed)])
        subprocess.run(["java", "-cp", CLASSPATH, "SignManifest", fingerprint, signed, row], check=True)
        args.out.mkdir(parents=True, exist_ok=False)
        for file in (signed, folder / (name + ".manifest")):
            shutil.copyfile(file, args.out / file.name)
        print(f"OK {name} bytes={length} sha256={sha(signed)} base={digest}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True, type=Path)
    parser.add_argument("--sequence", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--build-id", help="Expected KMP package run_number.run_attempt")
    parser.add_argument("--source", type=Path, default=HERE.parents[2] / RULE_FILE)
    parser.add_argument("--revoke", action="store_true", help="Sign a withdrawal instead of executable code")
    variants = parser.add_mutually_exclusive_group()
    variants.add_argument("--ci", action="store_true", help="Require isolated online CI package and ID")
    variants.add_argument("--test", action="store_true", help="Require isolated package and test ID")
    generate(parser.parse_args())
