"""Check shared and platform versions before a packaging job can access signing secrets."""
import argparse
from pathlib import Path
import plistlib
import re

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "multiplatform"


def value(path, key):
    matches = re.findall(
        rf'^\s*(?:const val |val )?{key}\s*=\s*(?:"([^"]+)"|([0-9]+))\s*$',
        path.read_text(encoding="utf-8"),
        re.MULTILINE,
    )
    if len(matches) != 1:
        raise ValueError(f"Expected a single {key} in {path}")
    return "".join(matches[0])


def check(release_ref=None):
    shared = APP / "shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/update/AppUpdateChecker.kt"
    version = value(shared, "CURRENT_VERSION")
    build = value(shared, "CURRENT_BUILD")
    numeric = version.partition("-")[0]
    for module, key, expected in [
        ("androidApp", "versionName", version),
        ("androidApp", "versionCode", build),
        ("desktopApp", "desktopPackageVersion", numeric),
        ("desktopApp", "packageBuildVersion", build),
        ("windowsApp", "packageVersion", numeric),
    ]:
        if value(APP / module / "build.gradle.kts", key) != expected:
            raise ValueError(f"{module} {key} must be {expected}")
    for target in ("iosApp", "CourseScheduleWidget"):
        plist = plistlib.loads((APP / "iosApp" / target / "Info.plist").read_bytes())
        if plist["CFBundleShortVersionString"] != numeric or str(plist["CFBundleVersion"]) != build:
            raise ValueError(f"{target} must be {numeric} build {build}")
    if release_ref is not None:
        if release_ref != f"refs/tags/v{version}" or re.search(r"alpha|beta|gitee-test", version, re.I):
            raise ValueError(f"Release requires a matching stable version tag (source: {version})")
        if not (ROOT / "docs/releases" / f"v{version}.md").is_file():
            raise ValueError(f"Missing release notes for v{version}")
    print(f"Package metadata consistent: {version} / {build}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--release-ref")
    check(parser.parse_args().release_ref)
