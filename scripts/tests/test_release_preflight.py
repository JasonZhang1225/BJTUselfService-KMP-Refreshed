"""Keep release metadata validation independent of a live tag or signing key."""
import importlib.util
from pathlib import Path
import plistlib
import re
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]


class ReleasePreflightTest(unittest.TestCase):
    def setUp(self):
        spec = importlib.util.spec_from_file_location("preflight", ROOT / "scripts/check-package-version.py")
        self.preflight = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.preflight)
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.preflight.ROOT = Path(tmp.name)
        self.preflight.APP = Path(tmp.name) / "multiplatform"

    def fixture(self, version="3.0.0"):
        app = self.preflight.APP
        files = {
            "shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/update/AppUpdateChecker.kt":
                f'const val CURRENT_VERSION = "{version}"\nconst val CURRENT_BUILD = 54',
            "androidApp/build.gradle.kts": f'versionName = "{version}"\nversionCode = 54',
            "desktopApp/build.gradle.kts": 'val desktopPackageVersion = "3.0.0"\nval packageBuildVersion = 54',
            "windowsApp/build.gradle.kts": 'packageVersion = "3.0.0"',
        }
        for relative, source in files.items():
            path = app / relative
            path.parent.mkdir(parents=True)
            path.write_text(source, encoding="utf-8")
        for target in ("iosApp", "CourseScheduleWidget"):
            plist = app / "iosApp" / target / "Info.plist"
            plist.parent.mkdir(parents=True)
            plist.write_bytes(plistlib.dumps({"CFBundleShortVersionString": "3.0.0", "CFBundleVersion": "54"}))
        notes = self.preflight.ROOT / "docs/releases" / f"v{version}.md"
        notes.parent.mkdir(parents=True)
        notes.touch()
        return notes

    def test_only_matching_stable_tag_with_notes_can_publish(self):
        notes = self.fixture()
        self.preflight.check("refs/tags/v3.0.0")
        for ref in ("refs/heads/main", "refs/heads/v3.0.0", "refs/tags/v3.0.1"):
            with self.subTest(ref=ref), self.assertRaises(ValueError):
                self.preflight.check(ref)
        notes.unlink()
        with self.assertRaisesRegex(ValueError, "Missing release notes"):
            self.preflight.check("refs/tags/v3.0.0")

    def test_beta_can_build_but_cannot_publish(self):
        self.fixture("3.0.0-Beta")
        self.preflight.check()
        with self.assertRaises(ValueError):
            self.preflight.check("refs/tags/v3.0.0-Beta")

    def test_inconsistent_build_blocks_packaging(self):
        self.fixture()
        path = self.preflight.APP / "androidApp/build.gradle.kts"
        path.write_text('versionName = "3.0.0"\nversionCode = 53', encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "versionCode"):
            self.preflight.check()

    def test_changelog_round_trip_uses_utf8_without_python_utf8_mode(self):
        notes = self.fixture()
        notes.write_text("## 新增\n\n- 学期 📅\n\n## 优化\n\n- 课表\n\n## 修复\n\n- 作业\n", encoding="utf-8")
        script = self.preflight.ROOT / "scripts/sync-bundled-changelog.py"
        script.parent.mkdir()
        script.write_bytes((ROOT / "scripts" / script.name).read_bytes())
        command = [sys.executable, "-X", "utf8=0"]
        if sys.version_info >= (3, 10):
            command += ["-X", "warn_default_encoding", "-W", "error::EncodingWarning"]
        subprocess.run([*command, str(script)], check=True)
        output = next(self.preflight.APP.rglob("BundledChangelog.kt"))
        self.assertIn("学期 📅", output.read_text(encoding="utf-8"))
        subprocess.run([*command, str(script), "--check"], check=True)

    def test_releases_do_not_share_cancellation_group_with_test_packages(self):
        source = (ROOT / ".github/workflows/kmp-package.yml").read_text(encoding="utf-8")
        group = re.search(r"^  group: (.*)$", source, re.MULTILINE).group(1)
        self.assertIn("inputs.mirror_tag && 'mirror'", group)
        self.assertIn("inputs.publish_release && 'release' || 'build'", group)
        self.assertIn("github.ref", group)

    def test_workflows_pin_external_actions(self):
        for workflow in ("kmp-package", "kmp-security-check", "gitee-release-mirror"):
            source = (ROOT / ".github/workflows" / (workflow + ".yml")).read_text(encoding="utf-8")
            actions = re.findall(r"^\s*(?:-\s*)?uses:\s*([^\s#]+)", source, re.M)
            self.assertTrue(actions)
            for action in actions:
                if not action.startswith("./"):
                    self.assertRegex(action, r"@[a-f0-9]{40}$")
