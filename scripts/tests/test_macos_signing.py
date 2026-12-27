#!/usr/bin/env python3
"""Offline regression tests for multiplatform/scripts/macos_signing.py.

Uses isolated temporary PATH stubs for codesign, security, hdiutil, and xcrun.
Never accesses real Keychains, private keys, trust settings, or installed apps.
Standard-library only.
"""

from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import plistlib
import stat
import subprocess
import sys
import tempfile
import textwrap
import unittest
from unittest import mock


ROOT = Path(__file__).resolve().parents[2]
SIGNING_DIR = ROOT / "multiplatform/scripts"
ENTITLEMENTS = ROOT / "multiplatform/desktopApp/packaging/macos/entitlements.app.plist"
sys.path.insert(0, str(SIGNING_DIR))
import macos_signing as ms  # noqa: E402


SCHEME_D_SHA1 = hashlib.sha1(b"SYNTHETIC-CERT:scheme-d").hexdigest().upper()
SCHEME_D_SHA1_ALT = hashlib.sha1(b"SYNTHETIC-CERT:scheme-d-alt").hexdigest().upper()
APPLE_DEV_SHA1 = hashlib.sha1(b"SYNTHETIC-CERT:apple-dev").hexdigest().upper()
DEVID_SHA1 = hashlib.sha1(b"SYNTHETIC-CERT:developer-id").hexdigest().upper()
SYNTHETIC_CERTS = {
    SCHEME_D_SHA1: b"SYNTHETIC-CERT:scheme-d",
    SCHEME_D_SHA1_ALT: b"SYNTHETIC-CERT:scheme-d-alt",
    APPLE_DEV_SHA1: b"SYNTHETIC-CERT:apple-dev",
    DEVID_SHA1: b"SYNTHETIC-CERT:developer-id",
}
BUNDLE_ID = "team.bjtuss.bjtuselfservice.kmp.macos"
DISPLAY_NAME = "交大自由行 KMP"
MACHO_64_LE = b"\xcf\xfa\xed\xfe" + b"\x00" * 64
JAVA_CLASS_BYTES = b"\xca\xfe\xba\xbe\x00\x00\x00\x41" + b"\x00" * 64


def make_fat_macho() -> bytes:
    # FAT_MAGIC, nfat_arch=1, fat_arch(cputype, cpusubtype, offset=28, size=64, align=2)
    import struct

    header = struct.pack(">II", 0xCAFEBABE, 1)
    arch = struct.pack(">IIIII", 0x0100000C, 0, 28, len(MACHO_64_LE), 2)
    return header + arch + MACHO_64_LE


def write_executable(path: Path, content: str) -> None:
    path.write_text(content, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def build_fake_app(
    parent: Path,
    app_name: str = "BJTUselfServiceKMP.app",
    *,
    bundle_id: str = BUNDLE_ID,
    display_name: str = DISPLAY_NAME,
    include_external_symlink: bool = True,
) -> tuple[Path, Path]:
    app = parent / app_name
    contents = app / "Contents"
    macos = contents / "MacOS"
    resources = contents / "Resources"
    macos.mkdir(parents=True)
    resources.mkdir(parents=True)

    info = {
        "CFBundleExecutable": "BJTUselfServiceKMP",
        "CFBundleIdentifier": bundle_id,
        "CFBundleName": display_name,
        "CFBundleDisplayName": display_name,
        "CFBundleShortVersionString": "2.0.5",
        "CFBundleVersion": "50",
    }
    with (contents / "Info.plist").open("wb") as stream:
        plistlib.dump(info, stream)

    (macos / "BJTUselfServiceKMP").write_bytes(MACHO_64_LE)
    (macos / "BJTUselfServiceKMP").chmod(0o755)

    (resources / "PrivacyInfo.xcprivacy").write_text("<plist/>", encoding="utf-8")
    localized = f'"CFBundleName" = "{display_name}";\n"CFBundleDisplayName" = "{display_name}";\n'
    for locale in ("zh-Hans.lproj", "zh_CN.lproj"):
        loc = resources / locale
        loc.mkdir(parents=True)
        (loc / "InfoPlist.strings").write_text(localized, encoding="utf-8")

    # Required helpers
    inp = resources / "InputSource" / "libBJTUInputSourceHelper.dylib"
    inp.parent.mkdir(parents=True)
    inp.write_bytes(MACHO_64_LE)
    cal = resources / "Calendar" / "BJTUCalendarHelper"
    cal.parent.mkdir(parents=True)
    cal.write_bytes(make_fat_macho())
    cal.chmod(0o755)
    vid = resources / "VideoFrame" / "BJTUVideoFrameHelper"
    vid.parent.mkdir(parents=True)
    vid.write_bytes(MACHO_64_LE)
    vid.chmod(0o755)

    # Embedded JDK runtime bundle
    runtime = contents / "runtime"
    (runtime / "Contents" / "MacOS").mkdir(parents=True)
    (runtime / "Contents" / "Home" / "lib" / "server").mkdir(parents=True)
    with (runtime / "Contents" / "Info.plist").open("wb") as stream:
        plistlib.dump(
            {
                "CFBundleExecutable": "libjli.dylib",
                "CFBundleIdentifier": "net.java.openjdk.jdk",
            },
            stream,
        )
    (runtime / "Contents" / "MacOS" / "libjli.dylib").write_bytes(MACHO_64_LE)
    (runtime / "Contents" / "Home" / "lib" / "server" / "libjvm.dylib").write_bytes(MACHO_64_LE)
    (runtime / "Contents" / "Home" / "lib" / "jspawnhelper").write_bytes(MACHO_64_LE)

    # Nested framework with versioned layout and symlinks
    fw = contents / "Frameworks" / "Fake.framework"
    fw_ver = fw / "Versions" / "A"
    (fw_ver / "Libraries").mkdir(parents=True)
    (fw_ver / "Fake").write_bytes(MACHO_64_LE)
    (fw_ver / "Libraries" / "libnested.dylib").write_bytes(MACHO_64_LE)
    os.symlink("A", fw / "Versions" / "Current")
    os.symlink("Versions/Current/Fake", fw / "Fake")

    # Java bytecode starting with 0xCAFEBABE must NOT be treated as Mach-O
    app_dir = contents / "app"
    app_dir.mkdir(parents=True)
    (app_dir / "Sample.class").write_bytes(JAVA_CLASS_BYTES)

    # Existing _CodeSignature directory must be ignored during discovery
    (contents / "_CodeSignature").mkdir(parents=True)
    (contents / "_CodeSignature" / "CodeResources").write_bytes(MACHO_64_LE)

    external_target = parent / "external-secret.dylib"
    external_target.write_bytes(MACHO_64_LE)
    if include_external_symlink:
        os.symlink(external_target, resources / "outside-link.dylib")

    return app, external_target


class FakeToolchain:
    """Writes fake codesign/security/hdiutil/xcrun executables backed by JSON state."""

    def __init__(self, tmpdir: Path) -> None:
        self.root = tmpdir
        self.bin_dir = tmpdir / "bin"
        self.bin_dir.mkdir()
        self.state_file = tmpdir / "state.json"
        self.log_file = tmpdir / "calls.jsonl"
        self.dmg_mount_source = tmpdir / "dmg-content"
        self.dmg_mount_source.mkdir()
        self.state: dict = {
            "identities_output": "",
            "identities": {},
            "signatures": {},
            "certs": {k: v.decode("utf-8") for k, v in SYNTHETIC_CERTS.items()},
            "cdhash_seed": "aabbccdd" * 5,
            "vtool_output": "      cmd LC_BUILD_VERSION\n    minos 12.0\n      sdk 27.1\n",
            "fail_verify": False,
        }
        self._save()
        self._install_stubs()

    def _save(self) -> None:
        self.state_file.write_text(json.dumps(self.state), encoding="utf-8")

    def set_identities(self, entries: list[tuple[str, str, str]]) -> None:
        lines = ["Policy: Code Signing", "Matching identities"]
        self.state["identities"] = {}
        for idx, (sha1, name, suffix) in enumerate(entries, start=1):
            suffix_part = f" {suffix}" if suffix else ""
            lines.append(f'  {idx}) {sha1} "{name}"{suffix_part}')
            # Store deterministic synthetic DER bytes whose SHA-1 matches sha1 lookup table in stub.
            self.state["identities"][sha1.upper()] = {
                "name": name,
                "sha1": sha1.upper(),
                "suffix": suffix,
            }
        lines.append(f"     {len(entries)} identities found")
        self.state["identities_output"] = "\n".join(lines) + "\n"
        self._save()

    def set_cdhash(self, cdhash: str) -> None:
        self.state["cdhash_seed"] = cdhash
        self._save()

    def calls(self, tool: str | None = None) -> list[list[str]]:
        if not self.log_file.is_file():
            return []
        result = []
        for line in self.log_file.read_text(encoding="utf-8").splitlines():
            item = json.loads(line)
            if tool is None or item["tool"] == tool:
                result.append(item["args"])
        return result

    def mutate_signature(self, target: Path, **updates) -> None:
        data = json.loads(self.state_file.read_text(encoding="utf-8"))
        key = str(target.resolve())
        entry = data["signatures"][key]
        entry.update(updates)
        self.state_file.write_text(json.dumps(data), encoding="utf-8")

    def env(self) -> dict[str, str]:
        cleaned = {
            key: value
            for key, value in os.environ.items()
            if not key.startswith("BJTU_MACOS_SIGN_")
        }
        return {
            **cleaned,
            "PATH": f"{self.bin_dir}:{os.environ.get('PATH', '')}",
            "FAKE_STATE": str(self.state_file),
            "FAKE_LOG": str(self.log_file),
            "FAKE_DMG_SRC": str(self.dmg_mount_source),
        }

    def _install_stubs(self) -> None:
        write_executable(
            self.bin_dir / "security",
            textwrap.dedent(
                f"""\
                #!{sys.executable}
                import json, os, sys
                state = json.loads(open(os.environ["FAKE_STATE"], encoding="utf-8").read())
                with open(os.environ["FAKE_LOG"], "a", encoding="utf-8") as log:
                    log.write(json.dumps({{"tool": "security", "args": sys.argv[1:]}}) + "\\n")
                if sys.argv[1:4] == ["find-identity", "-p", "codesigning"]:
                    sys.stdout.write(state["identities_output"])
                    raise SystemExit(0)
                sys.stderr.write(f"unexpected security call: {{sys.argv[1:]}}\\n")
                raise SystemExit(2)
                """
            ),
        )
        write_executable(
            self.bin_dir / "codesign",
            textwrap.dedent(
                f"""\
                #!{sys.executable}
                import hashlib, json, os, plistlib, sys
                from pathlib import Path

                args = sys.argv[1:]
                state_path = Path(os.environ["FAKE_STATE"])
                state = json.loads(state_path.read_text(encoding="utf-8"))
                with open(os.environ["FAKE_LOG"], "a", encoding="utf-8") as log:
                    log.write(json.dumps({{"tool": "codesign", "args": args}}) + "\\n")

                def save():
                    state_path.write_text(json.dumps(state), encoding="utf-8")

                def leaf_bytes_for(sha1_hex):
                    return state["certs"][sha1_hex.upper()].encode("utf-8")

                def actual_sha1(raw_bytes):
                    return hashlib.sha1(raw_bytes).hexdigest().upper()

                def resolve_bundle_id(target: Path):
                    info = target / "Contents" / "Info.plist"
                    if info.is_file():
                        with info.open("rb") as s:
                            return plistlib.load(s).get("CFBundleIdentifier", target.name)
                    if target.suffix == ".framework":
                        return f"fake.framework.{{target.stem}}"
                    return target.name

                # Sign mode
                if "--sign" in args:
                    idx = args.index("--sign")
                    sign_id = args[idx + 1]
                    ent = {{}}
                    if "--entitlements" in args:
                        ent_path = Path(args[args.index("--entitlements") + 1])
                        with ent_path.open("rb") as s:
                            ent = plistlib.load(s)
                    runtime = False
                    if "--options" in args:
                        opts = args[args.index("--options") + 1].split(",")
                        runtime = "runtime" in opts
                    target = Path(args[-1]).resolve()
                    ident = resolve_bundle_id(target)
                    is_adhoc = sign_id == "-"
                    authorities = []
                    team_id = "not set"
                    leaf_sha1 = None
                    if is_adhoc:
                        dr = f'cdhash H"{{state["cdhash_seed"]}}"'
                        flags = ["adhoc"] + (["runtime"] if runtime else [])
                        ts = None
                    else:
                        meta = state["identities"].get(sign_id.upper())
                        if not meta:
                            sys.stderr.write(f"{{sign_id}}: no identity found\\n")
                            raise SystemExit(1)
                        name = meta["name"]
                        raw_cert = leaf_bytes_for(meta["sha1"])
                        leaf_sha1 = actual_sha1(raw_cert)
                        authorities = [name]
                        if name.startswith("Apple Development:"):
                            authorities.extend(["Apple Worldwide Developer Relations Certification Authority", "Apple Root CA"])
                            team_id = "AB12CD34EF"
                            dr = (
                                f'anchor apple generic and identifier "{{ident}}" and '
                                f'certificate leaf[subject.OU] = "{{team_id}}"'
                            )
                        elif name.startswith("Developer ID Application:"):
                            authorities.extend(["Developer ID Certification Authority", "Apple Root CA"])
                            team_id = "AB12CD34EF"
                            dr = (
                                f'anchor apple generic and identifier "{{ident}}" and '
                                f'certificate leaf[subject.OU] = "{{team_id}}"'
                            )
                        else:
                            dr = f'identifier "{{ident}}" and certificate leaf = H"{{leaf_sha1.lower()}}"'
                        flags = ["runtime"] if runtime else []
                        has_secure_ts = "--timestamp" in args
                        ts = "2026 Dec 27 15:00:00" if has_secure_ts else None
                        signed_time = None if has_secure_ts else "Dec 27, 2026 at 15:00:00"
                    record = {{
                        "identifier": ident,
                        "is_adhoc": is_adhoc,
                        "authorities": authorities,
                        "team_identifier": team_id,
                        "flags": flags,
                        "cdhash": state["cdhash_seed"],
                        "timestamp": ts,
                        "signed_time": signed_time if not is_adhoc else None,
                        "designated_requirement": dr,
                        "leaf_sha1": leaf_sha1,
                        "cert_key": sign_id.upper() if not is_adhoc else None,
                        "entitlements": ent,
                    }}
                    state["signatures"][str(target)] = record
                    save()
                    raise SystemExit(0)

                # Verify mode
                if "--verify" in args:
                    if state.get("fail_verify"):
                        sys.stderr.write("signature invalid\\n")
                        raise SystemExit(1)
                    target = Path(args[-1]).resolve()
                    rec = state["signatures"].get(str(target))
                    if not rec:
                        sys.stderr.write(f"{{target}}: code object is not signed at all\\n")
                        raise SystemExit(1)
                    if rec.get("verify_fail"):
                        sys.stderr.write(f"{{target}}: nested signature invalid\\n")
                        raise SystemExit(1)
                    for a in args:
                        if a.startswith("-R="):
                            expected = a[3:]
                            if expected != rec["designated_requirement"]:
                                sys.stderr.write("test-requirement: code failed to satisfy specified code requirement(s)\\n")
                                raise SystemExit(3)
                    raise SystemExit(0)

                # Display mode
                if "--display" in args:
                    target = Path(args[-1]).resolve()
                    rec = state["signatures"].get(str(target))
                    if not rec:
                        sys.stderr.write(f"{{target}}: code object is not signed at all\\n")
                        raise SystemExit(1)
                    if rec.get("verify_fail"):
                        sys.stderr.write(f"{{target}}: nested signature invalid\\n")
                        raise SystemExit(1)
                    extract_prefix = None
                    for a in args:
                        if a.startswith("--extract-certificates="):
                            extract_prefix = a.split("=", 1)[1]
                    if extract_prefix is not None:
                        if rec["cert_key"]:
                            Path(f"{{extract_prefix}}0").write_bytes(leaf_bytes_for(rec["cert_key"]))
                        raise SystemExit(0)
                    if "-r-" in args:
                        sys.stderr.write(f"Executable={{target}}\\n")
                        sys.stdout.write(f'designated => {{rec["designated_requirement"]}}\\n')
                        raise SystemExit(0)
                    if "--entitlements" in args:
                        sys.stderr.write(f"Executable={{target}}\\n")
                        if rec["entitlements"]:
                            sys.stdout.buffer.write(plistlib.dumps(rec["entitlements"]))
                        raise SystemExit(0)
                    flag_str = ",".join(rec["flags"]) if rec["flags"] else "none"
                    lines = [
                        f"Executable={{target}}",
                        f"Identifier={{rec['identifier']}}",
                        f"Format=app bundle",
                        f"CodeDirectory v=20500 size=512 flags=0x10000({{flag_str}}) hashes=1+2 location=embedded",
                        f"CDHash={{rec['cdhash']}}",
                    ]
                    if rec["is_adhoc"]:
                        lines.append("Signature=adhoc")
                    else:
                        lines.append("Signature size=4783")
                        for auth in rec["authorities"]:
                            lines.append(f"Authority={{auth}}")
                    if rec.get("timestamp"):
                        lines.append(f"Timestamp={{rec['timestamp']}}")
                    if rec.get("signed_time"):
                        lines.append(f"Signed Time={{rec['signed_time']}}")
                    lines.append(f"TeamIdentifier={{rec['team_identifier']}}")
                    sys.stderr.write("\\n".join(lines) + "\\n")
                    raise SystemExit(0)

                sys.stderr.write(f"unexpected codesign args: {{args}}\\n")
                raise SystemExit(2)
                """
            ),
        )
        write_executable(
            self.bin_dir / "hdiutil",
            textwrap.dedent(
                f"""\
                #!{sys.executable}
                import json, os, shutil, sys
                from pathlib import Path
                args = sys.argv[1:]
                with open(os.environ["FAKE_LOG"], "a", encoding="utf-8") as log:
                    log.write(json.dumps({{"tool": "hdiutil", "args": args}}) + "\\n")
                if args and args[0] == "attach":
                    mount = Path(args[args.index("-mountpoint") + 1])
                    src = Path(os.environ["FAKE_DMG_SRC"])
                    if mount.exists():
                        shutil.rmtree(mount)
                    shutil.copytree(src, mount, symlinks=True)
                    raise SystemExit(0)
                if args and args[0] == "detach":
                    raise SystemExit(0)
                raise SystemExit(2)
                """
            ),
        )
        write_executable(
            self.bin_dir / "xcrun",
            textwrap.dedent(
                f"""\
                #!{sys.executable}
                import json, os, sys
                state = json.loads(open(os.environ["FAKE_STATE"], encoding="utf-8").read())
                with open(os.environ["FAKE_LOG"], "a", encoding="utf-8") as log:
                    log.write(json.dumps({{"tool": "xcrun", "args": sys.argv[1:]}}) + "\\n")
                if sys.argv[1:3] == ["vtool", "-show-build"]:
                    sys.stdout.write(state["vtool_output"])
                    raise SystemExit(0)
                raise SystemExit(2)
                """
            ),
        )


def synthetic_leaf_sha1(identity_sha1: str) -> str:
    return hashlib.sha1(SYNTHETIC_CERTS[identity_sha1.upper()]).hexdigest().upper()


class MacOsSigningConfigTests(unittest.TestCase):
    def test_entitlements_plist_contains_only_minimal_jvm_keys(self) -> None:
        with ENTITLEMENTS.open("rb") as stream:
            data = plistlib.load(stream)
        self.assertEqual(
            data,
            {
                "com.apple.security.cs.allow-jit": True,
                "com.apple.security.cs.allow-unsigned-executable-memory": True,
                "com.apple.security.cs.disable-library-validation": True,
            },
        )
        if sys.platform == "darwin":
            proc = subprocess.run(["plutil", "-lint", str(ENTITLEMENTS)], capture_output=True, text=True)
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)

    def test_resolve_defaults_and_modes(self) -> None:
        adhoc = ms.resolve_config()
        self.assertEqual(adhoc.mode, "adhoc")
        self.assertFalse(adhoc.hardened_runtime)
        self.assertEqual(adhoc.timestamp, "none")

        scheme_d = ms.resolve_config(mode="self-signed", identity="BJTUselfService KMP Local Signing")
        self.assertEqual(scheme_d.mode, "self-signed")
        self.assertTrue(scheme_d.hardened_runtime)
        self.assertEqual(scheme_d.timestamp, "none")

        apple_dev = ms.resolve_config(
            mode="apple-development",
            identity="Apple Development: Demo (AB12CD34EF)",
            team_id="ab12cd34ef",
        )
        self.assertEqual(apple_dev.team_id, "AB12CD34EF")
        self.assertTrue(apple_dev.hardened_runtime)
        self.assertEqual(apple_dev.timestamp, "none")

        dev_id = ms.resolve_config(mode="developer-id", identity="Developer ID Application: Demo (AB12CD34EF)")
        self.assertTrue(dev_id.hardened_runtime)
        self.assertEqual(dev_id.timestamp, "apple")

        inferred = ms.resolve_config(identity=SCHEME_D_SHA1.lower())
        self.assertEqual(inferred.mode, "identity")
        self.assertEqual(inferred.identity, SCHEME_D_SHA1)
        self.assertFalse(inferred.explicit_timestamp)
        self.assertEqual(ms.resolve_effective_timestamp(inferred, "developer-id"), "apple")
        self.assertEqual(ms.resolve_effective_timestamp(inferred, "self-signed"), "none")

        inferred_no_ts = ms.resolve_config(identity=DEVID_SHA1, timestamp="none")
        self.assertTrue(inferred_no_ts.explicit_timestamp)
        self.assertEqual(ms.resolve_effective_timestamp(inferred_no_ts, "developer-id"), "none")

    def test_resolve_rejects_missing_conflicting_and_implicit_adhoc_configs(self) -> None:
        for mode in ("self-signed", "apple-development", "developer-id", "identity"):
            with self.assertRaises(ms.SigningError, msg=mode):
                ms.resolve_config(mode=mode, identity="")
            with self.assertRaises(ms.SigningError, msg=f"{mode} dash"):
                ms.resolve_config(mode=mode, identity="-")

        with self.assertRaises(ms.SigningError):
            ms.resolve_config(identity="-")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="adhoc", identity="BJTUselfService KMP Local Signing")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="adhoc", expected_sha1=SCHEME_D_SHA1)
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="adhoc", team_id="AB12CD34EF")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="adhoc", require_stable=True)
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="self-signed", identity=SCHEME_D_SHA1, team_id="AB12CD34EF")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="self-signed", identity=SCHEME_D_SHA1, timestamp="apple")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="developer-id", identity=DEVID_SHA1, hardened_runtime="false")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="identity", identity=SCHEME_D_SHA1, expected_sha1=SCHEME_D_SHA1_ALT)
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="self-signed", identity=SCHEME_D_SHA1, keychain="/nonexistent/kc.keychain-db")
        with self.assertRaises(ms.SigningError):
            ms.resolve_config(mode="unknown-mode")

    def test_matching_and_valid_sections_repeat_the_same_identity(self) -> None:
        row = f'  1) {APPLE_DEV_SHA1} "Apple Development: Example"'
        rows = ms.parse_find_identity_output(f"Matching identities\n{row}\nValid identities only\n{row}")
        self.assertEqual(len(rows), 1)

    def test_identity_lookup_exact_matching_and_error_handling(self) -> None:
        identities = ms.parse_find_identity_output(
            "\n".join(
                [
                    "Policy: Code Signing",
                    "Matching identities",
                    f'  1) {SCHEME_D_SHA1} "BJTUselfService KMP Local Signing" (CSSMERR_TP_NOT_TRUSTED)',
                    f'  2) {SCHEME_D_SHA1_ALT} "BJTUselfService KMP Local Signing Other"',
                    f'  3) {APPLE_DEV_SHA1} "Apple Development: 测试 (AB12CD34EF)"',
                    "     3 identities found",
                ]
            )
        )
        matched, kind = ms.validate_identity_for_config(
            ms.resolve_config(mode="self-signed", identity="BJTUselfService KMP Local Signing"),
            identities,
        )
        self.assertEqual((matched.sha1, kind), (SCHEME_D_SHA1, "self-signed"))

        # Substring collision must fail.
        with self.assertRaises(ms.SigningError):
            ms.validate_identity_for_config(
                ms.resolve_config(mode="self-signed", identity="BJTUselfService"),
                identities,
            )

        # Duplicate CN must fail as ambiguous.
        dup = identities + [ms.KeychainIdentity(SCHEME_D_SHA1_ALT, "BJTUselfService KMP Local Signing", ())]
        with self.assertRaises(ms.SigningError):
            ms.validate_identity_for_config(
                ms.resolve_config(mode="self-signed", identity="BJTUselfService KMP Local Signing"),
                dup,
            )

        # Mode mismatches must fail.
        with self.assertRaises(ms.SigningError):
            ms.validate_identity_for_config(
                ms.resolve_config(mode="self-signed", identity="Apple Development: 测试 (AB12CD34EF)"),
                identities,
            )
        with self.assertRaises(ms.SigningError):
            ms.validate_identity_for_config(
                ms.resolve_config(mode="apple-development", identity="BJTUselfService KMP Local Signing"),
                identities,
            )

        # Untrusted Apple Development cert must fail.
        untrusted_apple = [ms.KeychainIdentity(APPLE_DEV_SHA1, "Apple Development: 测试 (AB12CD34EF)", ("CSSMERR_TP_NOT_TRUSTED",))]
        with self.assertRaises(ms.SigningError):
            ms.validate_identity_for_config(
                ms.resolve_config(mode="apple-development", identity=APPLE_DEV_SHA1),
                untrusted_apple,
            )

        # Expired self-signed cert must fail even alongside NOT_TRUSTED.
        expired = [
            ms.KeychainIdentity(
                SCHEME_D_SHA1,
                "BJTUselfService KMP Local Signing",
                ("CSSMERR_TP_NOT_TRUSTED", "CSSMERR_TP_CERT_EXPIRED"),
            )
        ]
        with self.assertRaises(ms.SigningError):
            ms.validate_identity_for_config(
                ms.resolve_config(mode="self-signed", identity=SCHEME_D_SHA1),
                expired,
            )

        # Generic 'identity' mode accepts both Scheme D self-signed and Apple Development.
        m_self, k_self = ms.validate_identity_for_config(
            ms.resolve_config(identity=SCHEME_D_SHA1),
            identities,
        )
        self.assertEqual((m_self.sha1, k_self), (SCHEME_D_SHA1, "self-signed"))
        m_dev, k_dev = ms.validate_identity_for_config(
            ms.resolve_config(identity="Apple Development: 测试 (AB12CD34EF)"),
            identities,
        )
        self.assertEqual((m_dev.sha1, k_dev), (APPLE_DEV_SHA1, "apple-development"))


@unittest.skipIf(os.name == "nt", "POSIX shebang toolchain stubs require a POSIX environment")
class MacOsSigningEndToEndStubTests(unittest.TestCase):
    def _run_cli(self, toolchain: FakeToolchain, *args: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [sys.executable, str(SIGNING_DIR / "macos_signing.py"), *args],
            env=toolchain.env(),
            capture_output=True,
            text=True,
        )

    def test_scheme_d_signs_inside_out_preserves_entitlements_and_passes_cross_version_dr(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities(
                [(SCHEME_D_SHA1, "BJTUselfService KMP Local Signing", "(CSSMERR_TP_NOT_TRUSTED)")]
            )
            fake_kc = tmp_path / "ci.keychain-db"
            fake_kc.write_bytes(b"placeholder")
            app, external = build_fake_app(tmp_path)
            report_v1 = tmp_path / "v1.json"
            leaf_sha1 = synthetic_leaf_sha1(SCHEME_D_SHA1)

            toolchain.set_cdhash("10" * 20)
            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--expected-display-name", DISPLAY_NAME,
                "--require-helpers",
                "--mode", "self-signed",
                "--identity", "BJTUselfService KMP Local Signing",
                "--keychain", str(fake_kc),
                "--expected-sha1", SCHEME_D_SHA1,
                "--report-json", str(report_v1),
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)

            # Inspect exact codesign sign invocations.
            sign_calls = [c for c in toolchain.calls("codesign") if "--sign" in c]
            self.assertGreaterEqual(len(sign_calls), 7)
            for call in sign_calls:
                self.assertNotIn("--deep", call)
                self.assertEqual(call[call.index("--sign") + 1], SCHEME_D_SHA1)
                self.assertEqual(call[call.index("--keychain") + 1], str(fake_kc.resolve()))
                self.assertIn("--options", call)
                self.assertEqual(call[call.index("--options") + 1], "runtime")
                self.assertIn("--timestamp=none", call)

            signed_targets = [Path(call[-1]).resolve() for call in sign_calls]
            self.assertEqual(signed_targets[-1], app.resolve())
            self.assertNotIn(external.resolve(), signed_targets)
            self.assertNotIn((app / "Contents/app/Sample.class").resolve(), signed_targets)
            self.assertNotIn((app / "Contents/_CodeSignature/CodeResources").resolve(), signed_targets)

            # Host entitlements must ONLY be attached to the outer app bundle.
            for call in sign_calls[:-1]:
                self.assertNotIn("--entitlements", call, f"unexpected entitlements on nested target: {call}")
            self.assertIn("--entitlements", sign_calls[-1])

            # Ordering: runtime dylib/jspawnhelper -> runtime bundle; framework inner lib -> framework bundle; helpers -> app.
            idx = {p: i for i, p in enumerate(signed_targets)}
            self.assertLess(idx[(app / "Contents/runtime/Contents/Home/lib/server/libjvm.dylib").resolve()], idx[(app / "Contents/runtime").resolve()])
            self.assertLess(idx[(app / "Contents/runtime/Contents/Home/lib/jspawnhelper").resolve()], idx[(app / "Contents/runtime").resolve()])
            self.assertLess(idx[(app / "Contents/Frameworks/Fake.framework/Versions/A/Libraries/libnested.dylib").resolve()], idx[(app / "Contents/Frameworks/Fake.framework").resolve()])
            for helper in ms.REQUIRED_HELPERS:
                self.assertLess(idx[(app / helper).resolve()], idx[app.resolve()])

            # Note: our stub computes SHA-1 over synthetic cert bytes, so verify expects matching cert SHA-1.
            v1_data = json.loads(report_v1.read_text(encoding="utf-8"))
            self.assertEqual(v1_data["effective_mode"], "self-signed")
            self.assertFalse(v1_data["is_adhoc"])
            self.assertEqual(v1_data["leaf_sha1"], leaf_sha1)
            self.assertIn(f'identifier "{BUNDLE_ID}"', v1_data["designated_requirement"])
            self.assertIn("certificate leaf", v1_data["designated_requirement"])

            # Cross-version v2 with different CDHash passes compare-dr.
            report_v2 = tmp_path / "v2.json"
            v2_data = {**v1_data, "cdhash": "20" * 20}
            report_v2.write_text(json.dumps(v2_data), encoding="utf-8")
            cmp_proc = self._run_cli(toolchain, "compare-dr", str(report_v1), str(report_v2))
            self.assertEqual(cmp_proc.returncode, 0, cmp_proc.stderr + cmp_proc.stdout)
            cmp_out = json.loads(cmp_proc.stdout)
            self.assertTrue(cmp_out["compatible"])
            self.assertTrue(cmp_out["cdhash_changed"])

            # Different leaf cert SHA-1 fails compare-dr.
            bad_v2 = tmp_path / "v2-bad.json"
            bad_v2.write_text(
                json.dumps(
                    {
                        **v1_data,
                        "leaf_sha1": synthetic_leaf_sha1(SCHEME_D_SHA1_ALT),
                        "designated_requirement": f'identifier "{BUNDLE_ID}" and certificate leaf = H"{synthetic_leaf_sha1(SCHEME_D_SHA1_ALT).lower()}"',
                    }
                ),
                encoding="utf-8",
            )
            bad_cmp = self._run_cli(toolchain, "compare-dr", str(report_v1), str(bad_v2))
            self.assertNotEqual(bad_cmp.returncode, 0)

    def test_apple_development_signing_and_team_id_verification(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities([(APPLE_DEV_SHA1, "Apple Development: Demo (AB12CD34EF)", "")])
            app, _ = build_fake_app(tmp_path)
            report = tmp_path / "apple-dev.json"

            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--expected-display-name", DISPLAY_NAME,
                "--require-helpers",
                "--mode", "apple-development",
                "--identity", "Apple Development: Demo (AB12CD34EF)",
                "--team-id", "AB12CD34EF",
                "--report-json", str(report),
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(data["effective_mode"], "apple-development")
            self.assertEqual(data["team_identifier"], "AB12CD34EF")
            self.assertIn("anchor apple generic", data["designated_requirement"])

            # Wrong team ID fails verify.
            wrong_team = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "apple-development",
                "--identity", "Apple Development: Demo (AB12CD34EF)",
                "--team-id", "ZZZZZZZZZZ",
            )
            self.assertNotEqual(wrong_team.returncode, 0)

    def test_missing_identity_fails_without_calling_codesign(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities([])
            app, _ = build_fake_app(tmp_path)

            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", "Missing Identity",
            )
            self.assertNotEqual(proc.returncode, 0)
            self.assertEqual(toolchain.calls("codesign"), [])

    def test_adhoc_mode_never_calls_security_and_warns(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            app, _ = build_fake_app(tmp_path)
            report = tmp_path / "adhoc.json"

            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--expected-display-name", DISPLAY_NAME,
                "--require-helpers",
                "--mode", "adhoc",
                "--report-json", str(report),
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            self.assertIn("ad-hoc", proc.stderr.lower())
            self.assertIn("cdhash", proc.stderr.lower())
            self.assertEqual(toolchain.calls("security"), [])
            self.assertTrue(json.loads(report.read_text(encoding="utf-8"))["is_adhoc"])

            # compare-dr must reject ad-hoc builds.
            bad_cmp = self._run_cli(toolchain, "compare-dr", str(report), str(report))
            self.assertNotEqual(bad_cmp.returncode, 0)

            # verify requesting stable identity on an ad-hoc bundle must fail.
            rejected = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(rejected.returncode, 0)

    def test_verify_detects_leaked_entitlements_and_mismatched_nested_identity(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities(
                [
                    (SCHEME_D_SHA1, "BJTUselfService KMP Local Signing", ""),
                    (SCHEME_D_SHA1_ALT, "Other Signing Cert", ""),
                ]
            )
            app, _ = build_fake_app(tmp_path)
            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)

            # Leak host entitlement onto BJTUCalendarHelper.
            cal = app / "Contents/Resources/Calendar/BJTUCalendarHelper"
            toolchain.mutate_signature(cal, entitlements={"com.apple.security.cs.allow-jit": True})
            leaked = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(leaked.returncode, 0)
            self.assertIn("unexpectedly carries entitlements", leaked.stderr)

            # Nested helper carrying non-host forbidden entitlement (get-task-allow) must also fail.
            toolchain.mutate_signature(cal, entitlements={"com.apple.security.get-task-allow": True})
            nested_gta = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(nested_gta.returncode, 0)
            self.assertIn("com.apple.security.get-task-allow", nested_gta.stderr)

            # Nested helper failing codesign --verify --strict must fail even if outer bundle passes.
            toolchain.mutate_signature(cal, entitlements={}, verify_fail=True)
            nested_corrupt = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(nested_corrupt.returncode, 0)
            self.assertIn("nested signature invalid", nested_corrupt.stderr)
            toolchain.mutate_signature(cal, verify_fail=False)

            # Restore entitlements, mismatch nested authority.
            toolchain.mutate_signature(cal, entitlements={}, authorities=["Other Signing Cert"])
            mismatched = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(mismatched.returncode, 0)
            self.assertIn("authority mismatch", mismatched.stderr)

            # Restore nested, tamper DR to cdhash-only.
            toolchain.mutate_signature(cal, authorities=["BJTUselfService KMP Local Signing"])
            toolchain.mutate_signature(app, designated_requirement=f'cdhash H"{"aa" * 20}"')
            bad_dr = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(bad_dr.returncode, 0)
            self.assertIn("cdhash-only", bad_dr.stderr)

            # Restore DR, drop required host entitlement, then test expected-dr mismatch & forbidden entitlement.
            good_dr = f'identifier "{BUNDLE_ID}" and certificate leaf = H"{SCHEME_D_SHA1.lower()}"'
            toolchain.mutate_signature(
                app,
                designated_requirement=good_dr,
                entitlements={"com.apple.security.cs.allow-jit": True},
            )
            missing_ent = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(missing_ent.returncode, 0)
            self.assertIn("entitlement mismatch", missing_ent.stderr)

            toolchain.mutate_signature(
                app,
                entitlements={
                    "com.apple.security.cs.allow-jit": True,
                    "com.apple.security.cs.allow-unsigned-executable-memory": True,
                    "com.apple.security.cs.disable-library-validation": True,
                    "com.apple.security.app-sandbox": True,
                },
            )
            sandboxed = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(sandboxed.returncode, 0)
            self.assertIn("app-sandbox", sandboxed.stderr)

            # Extra unlisted host entitlement (e.g. debugger) must also fail exact equality.
            toolchain.mutate_signature(
                app,
                entitlements={
                    "com.apple.security.cs.allow-jit": True,
                    "com.apple.security.cs.allow-unsigned-executable-memory": True,
                    "com.apple.security.cs.disable-library-validation": True,
                    "com.apple.security.cs.debugger": True,
                },
            )
            extra_ent = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertNotEqual(extra_ent.returncode, 0)
            self.assertIn("com.apple.security.cs.debugger", extra_ent.stderr)

            toolchain.mutate_signature(
                app,
                entitlements={
                    "com.apple.security.cs.allow-jit": True,
                    "com.apple.security.cs.allow-unsigned-executable-memory": True,
                    "com.apple.security.cs.disable-library-validation": True,
                },
            )
            wrong_expected_dr = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
                "--expected-dr", f'identifier "{BUNDLE_ID}" and certificate leaf = H"{SCHEME_D_SHA1_ALT.lower()}"',
            )
            self.assertNotEqual(wrong_expected_dr.returncode, 0)
            self.assertIn("Designated Requirement mismatch", wrong_expected_dr.stderr)

    def test_verify_dmg_mounts_readonly_checks_sdk_and_detaches_on_failure(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities([(SCHEME_D_SHA1, "BJTUselfService KMP Local Signing", "")])
            app, _ = build_fake_app(toolchain.dmg_mount_source, app_name=f"{DISPLAY_NAME}.app")
            fake_dmg = tmp_path / "BJTUselfServiceKMP-2.0.5.dmg"
            fake_dmg.write_bytes(b"fake-dmg")

            # Sign in-place on dmg_mount_source; then copy signatures so mounted temp copy matches.
            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--expected-display-name", DISPLAY_NAME,
                "--require-helpers",
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)

            # Make codesign resolve mounted copy signatures using the signed source path via a wrapper check:
            # Instead test verify-dmg failure still detaches cleanly and passes -readonly -nobrowse -noautoopen.
            verify_proc = self._run_cli(
                toolchain,
                "verify-dmg",
                "--dmg", str(fake_dmg),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
                "--verify-sdk-major", "27",
            )
            self.assertNotEqual(verify_proc.returncode, 0)
            hdiutil_calls = toolchain.calls("hdiutil")
            self.assertEqual(hdiutil_calls[0][0], "attach")
            self.assertIn("-readonly", hdiutil_calls[0])
            self.assertIn("-nobrowse", hdiutil_calls[0])
            self.assertIn("-noautoopen", hdiutil_calls[0])
            self.assertEqual(hdiutil_calls[-1][0], "detach")
            self.assertIn("-force", hdiutil_calls[-1])

            # Test successful verify-dmg path with path-remapping codesign stub.
            old_prefix = str(app.resolve())
            write_executable(
                toolchain.bin_dir / "codesign",
                textwrap.dedent(
                    f"""\
                    #!{sys.executable}
                    import hashlib, json, os, plistlib, sys
                    from pathlib import Path
                    args = sys.argv[1:]
                    state = json.loads(Path(os.environ["FAKE_STATE"]).read_text(encoding="utf-8"))
                    def remap(p: str) -> str:
                        if ".app" in p:
                            tail = p.split("{DISPLAY_NAME}.app", 1)[1]
                            return {old_prefix!r} + tail
                        return p
                    target = str(Path(args[-1]).resolve())
                    mapped = remap(target)
                    rec = state["signatures"].get(mapped)
                    if not rec:
                        sys.stderr.write(f"not signed: {{mapped}}\\n")
                        raise SystemExit(1)
                    if "--verify" in args:
                        raise SystemExit(0)
                    if "--extract-certificates=" in " ".join(args):
                        prefix = [a for a in args if a.startswith("--extract-certificates=")][0].split("=", 1)[1]
                        if rec["cert_key"]:
                            Path(f"{{prefix}}0").write_bytes(state["certs"][rec["cert_key"].upper()].encode("utf-8"))
                        raise SystemExit(0)
                    if "-r-" in args:
                        sys.stdout.write(f'designated => {{rec["designated_requirement"]}}\\n')
                        raise SystemExit(0)
                    if "--entitlements" in args:
                        if rec["entitlements"]:
                            sys.stdout.buffer.write(plistlib.dumps(rec["entitlements"]))
                        raise SystemExit(0)
                    flag_str = ",".join(rec["flags"]) if rec["flags"] else "none"
                    lines = [
                        f"Identifier={{rec['identifier']}}",
                        f"CodeDirectory v=20500 size=512 flags=0x10000({{flag_str}}) hashes=1+2",
                        f"CDHash={{rec['cdhash']}}",
                        *[f"Authority={{a}}" for a in rec["authorities"]],
                        f"TeamIdentifier={{rec['team_identifier']}}",
                    ]
                    if rec.get("timestamp"):
                        lines.append(f"Timestamp={{rec['timestamp']}}")
                    if rec.get("signed_time"):
                        lines.append(f"Signed Time={{rec['signed_time']}}")
                    sys.stderr.write("\\n".join(lines) + "\\n")
                    """
                ),
            )
            ok_proc = self._run_cli(
                toolchain,
                "verify-dmg",
                "--dmg", str(fake_dmg),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
                "--verify-sdk-major", "27",
                "--report-json", str(tmp_path / "dmg-report.json"),
            )
            self.assertEqual(ok_proc.returncode, 0, ok_proc.stderr + ok_proc.stdout)
            report = json.loads((tmp_path / "dmg-report.json").read_text(encoding="utf-8"))
            self.assertEqual(report["launcher_sdk_major"], 27)
            self.assertEqual(report["launcher_minos"], "12.0")
            self.assertEqual(report["app_name"], f"{DISPLAY_NAME}.app")

            # Universal binary vtool check must inspect every architecture slice.
            def set_vtool_output(text: str) -> None:
                data = json.loads(toolchain.state_file.read_text(encoding="utf-8"))
                data["vtool_output"] = text
                toolchain.state_file.write_text(json.dumps(data), encoding="utf-8")

            set_vtool_output(
                "/app/BJTUselfServiceKMP (architecture arm64):\n"
                "      cmd LC_BUILD_VERSION\n    minos 12.0\n      sdk 27.1\n"
                "/app/BJTUselfServiceKMP (architecture x86_64):\n"
                "      cmd LC_BUILD_VERSION\n    minos 12.0\n      sdk 26.2\n"
            )
            failed_sdk_report = tmp_path / "dmg-bad-sdk.json"
            bad_sdk = self._run_cli(
                toolchain,
                "verify-dmg",
                "--dmg", str(fake_dmg),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
                "--verify-sdk-major", "27",
                "--report-json", str(failed_sdk_report),
            )
            self.assertNotEqual(bad_sdk.returncode, 0)
            self.assertIn("x86_64", bad_sdk.stderr)
            self.assertFalse(failed_sdk_report.exists(), "incomplete report must not be written on SDK failure")

            set_vtool_output(
                "/app/BJTUselfServiceKMP (architecture arm64):\n"
                "      cmd LC_BUILD_VERSION\n    minos 12.0\n      sdk 27.1\n"
                "/app/BJTUselfServiceKMP (architecture x86_64):\n"
                "      cmd LC_BUILD_VERSION\n    minos 11.0\n      sdk 27.1\n"
            )
            bad_minos = self._run_cli(
                toolchain,
                "verify-dmg",
                "--dmg", str(fake_dmg),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
                "--verify-sdk-major", "27",
            )
            self.assertNotEqual(bad_minos.returncode, 0)
            self.assertIn("x86_64", bad_minos.stderr)

            set_vtool_output(
                "/app/BJTUselfServiceKMP (architecture arm64):\n"
                "      cmd LC_BUILD_VERSION\n    minos 12.0\n      sdk 27.1\n"
                "/app/BJTUselfServiceKMP (architecture x86_64):\n"
                "      cmd LC_BUILD_VERSION\n    minos 12.0\n      sdk 27.1\n"
            )
            ok_universal = self._run_cli(
                toolchain,
                "verify-dmg",
                "--dmg", str(fake_dmg),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", SCHEME_D_SHA1,
                "--verify-sdk-major", "27",
                "--report-json", str(tmp_path / "dmg-universal.json"),
            )
            self.assertEqual(ok_universal.returncode, 0, ok_universal.stderr + ok_universal.stdout)
            uni_report = json.loads((tmp_path / "dmg-universal.json").read_text(encoding="utf-8"))
            self.assertEqual(uni_report["launcher_architectures"], ["arm64", "x86_64"])

    def test_identity_mode_developer_id_timestamp_and_hardened_runtime(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities(
                [(DEVID_SHA1, "Developer ID Application: Demo (AB12CD34EF)", "")]
            )
            app, _ = build_fake_app(tmp_path)
            report = tmp_path / "devid.json"

            # Identity auto-inference must default to Apple timestamping for Developer ID.
            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--identity", DEVID_SHA1,
                "--report-json", str(report),
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            sign_calls = [c for c in toolchain.calls("codesign") if "--sign" in c]
            self.assertTrue(sign_calls)
            for call in sign_calls:
                self.assertIn("--timestamp", call)
                self.assertNotIn("--timestamp=none", call)
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(data["effective_mode"], "developer-id")
            self.assertEqual(data["timestamp_mode"], "apple")
            self.assertTrue(data["timestamp"])
            self.assertIsNone(data["signed_time"])

            # Verify via identity mode cannot disable Hardened Runtime for Developer ID.
            bypass_hr = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "identity",
                "--identity", DEVID_SHA1,
                "--hardened-runtime", "false",
            )
            self.assertNotEqual(bypass_hr.returncode, 0)
            self.assertIn("Hardened Runtime", bypass_hr.stderr)

            # Missing Developer ID runtime flag must fail even in identity mode.
            toolchain.mutate_signature(app, flags=[])
            missing_hr = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "identity",
                "--identity", DEVID_SHA1,
            )
            self.assertNotEqual(missing_hr.returncode, 0)
            self.assertIn("Hardened Runtime", missing_hr.stderr)

            # Local Signed Time must NOT satisfy Apple secure Timestamp requirement.
            toolchain.mutate_signature(
                app,
                flags=["runtime"],
                timestamp=None,
                signed_time="Dec 27, 2026 at 15:00:00",
            )
            missing_host_ts = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "developer-id",
                "--identity", DEVID_SHA1,
                "--timestamp", "apple",
            )
            self.assertNotEqual(missing_host_ts.returncode, 0)
            self.assertIn("Timestamp=", missing_host_ts.stderr)
            self.assertIn("Signed Time=", missing_host_ts.stderr)

            # Explicit timestamp=none is honored for Developer ID sign and verify.
            explicit_none = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--identity", DEVID_SHA1,
                "--timestamp", "none",
            )
            self.assertEqual(explicit_none.returncode, 0, explicit_none.stderr + explicit_none.stdout)

            # Missing nested Timestamp= fails when verifying Apple timestamp requirement.
            resign_ts = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--identity", DEVID_SHA1,
            )
            self.assertEqual(resign_ts.returncode, 0, resign_ts.stderr + resign_ts.stdout)
            cal = app / "Contents/Resources/Calendar/BJTUCalendarHelper"
            toolchain.mutate_signature(
                cal,
                timestamp=None,
                signed_time="Dec 27, 2026 at 15:00:00",
            )
            missing_nested_ts = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "developer-id",
                "--identity", DEVID_SHA1,
                "--timestamp", "apple",
            )
            self.assertNotEqual(missing_nested_ts.returncode, 0)
            self.assertIn(cal.name, missing_nested_ts.stderr)
            self.assertIn("Timestamp=", missing_nested_ts.stderr)
            self.assertIn("Signed Time=", missing_nested_ts.stderr)

    def test_match_report_pins_resolved_leaf_sha1_against_same_cn_swap(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            toolchain = FakeToolchain(tmp_path)
            toolchain.set_identities(
                [(SCHEME_D_SHA1, "BJTUselfService KMP Local Signing", "")]
            )
            app, _ = build_fake_app(tmp_path)
            report = tmp_path / "app-sign.json"

            # Sign with CN only (no expected-sha1).
            proc = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", "BJTUselfService KMP Local Signing",
                "--report-json", str(report),
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)

            # Original app matches the signing report.
            ok_match = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", "BJTUselfService KMP Local Signing",
                "--match-report", str(report),
            )
            self.assertEqual(ok_match.returncode, 0, ok_match.stderr + ok_match.stdout)

            # Re-sign with a different cert sharing the exact same CN.
            toolchain.set_identities(
                [(SCHEME_D_SHA1_ALT, "BJTUselfService KMP Local Signing", "")]
            )
            resign = self._run_cli(
                toolchain,
                "sign",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", "BJTUselfService KMP Local Signing",
            )
            self.assertEqual(resign.returncode, 0, resign.stderr + resign.stdout)

            swapped = self._run_cli(
                toolchain,
                "verify",
                "--app", str(app),
                "--entitlements", str(ENTITLEMENTS),
                "--mode", "self-signed",
                "--identity", "BJTUselfService KMP Local Signing",
                "--match-report", str(report),
            )
            self.assertNotEqual(swapped.returncode, 0)
            self.assertIn("leaf SHA-1", swapped.stderr)

    def test_stub_env_isolates_caller_signing_variables(self) -> None:
        with mock.patch.dict(
            os.environ,
            {"BJTU_MACOS_SIGN_REQUIRE_STABLE": "true", "BJTU_MACOS_SIGN_MODE": "developer-id"},
        ):
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                toolchain = FakeToolchain(tmp_path)
                app, _ = build_fake_app(tmp_path)
                proc = self._run_cli(
                    toolchain,
                    "sign",
                    "--app", str(app),
                    "--entitlements", str(ENTITLEMENTS),
                    "--mode", "adhoc",
                )
                self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)


if __name__ == "__main__":
    unittest.main()
