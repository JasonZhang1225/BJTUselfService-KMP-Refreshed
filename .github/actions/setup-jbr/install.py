"""Install a pinned JetBrains Runtime SDK on the GitHub runner."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

# https://github.com/JetBrains/JetBrainsRuntime/releases/tag/jbr-release-25.0.5.1b635.117
ARCHIVES = {
    ("Windows", "X64"): ("windows-x64", "zip",
        "7b46c8dd83e9b0df88eddf961320efa4b8c5c8f4d24663eb5d98d0113dfbfa68f2c5afb573865f05b05f28e2ebab314d1338728b8161071affc27233a772d9af"),
    ("Linux", "X64"): ("linux-x64", "tar.gz",
        "fa55f740a8d15d25bcb6953cc4bab75803f9ddc22436981232b074ef54277f1e9619635328a62595e467cbf1ee00b95d23f93cf49f6ffb1b00c68f99a16ac14a"),
    ("macOS", "ARM64"): ("osx-aarch64", "tar.gz",
        "3466265df5ebd5267a999d834ed2aa0fda88bc205101f755f1485b0a478198780f271909e2260d6ca1ebef3ccfd553b3312f3c7ab82ed409aea569921531c138"),
}


def main():
    system = os.environ["RUNNER_OS"]
    platform, ext, expected = ARCHIVES[system, os.environ["RUNNER_ARCH"]]
    temp = Path(os.environ["RUNNER_TEMP"])
    archive = temp / "bjtu-jbr-archive" / f"jbrsdk-25.0.5.1-{platform}-b635.117.{ext}"
    archive.parent.mkdir(exist_ok=True)
    if not archive.exists():
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", str(archive),
                        f"https://cache-redirector.jetbrains.com/intellij-jbr/{archive.name}"], check=True)
    digest = hashlib.sha512()
    with archive.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        raise SystemExit(f"SHA-512 mismatch for {archive.name}")
    root = Path(tempfile.mkdtemp(dir=temp))
    subprocess.run(["tar", "-xf", str(archive), "-C", str(root)], check=True)
    exe = ".exe" if system == "Windows" else ""
    java, = root.rglob("bin/java" + exe)
    home = java.parent.parent
    for tool in ("java", "javac", "jpackage"):
        subprocess.run([str(home / "bin" / (tool + exe)), "--version"], check=True)
    with open(os.environ["GITHUB_ENV"], "a", encoding="utf-8") as env:
        print(f"JAVA_HOME={home}", file=env)
    with open(os.environ["GITHUB_PATH"], "a", encoding="utf-8") as path:
        print(home / "bin", file=path)


if __name__ == "__main__":
    main()
