#!/usr/bin/env python3
"""Regression tests for the Windows hotpatch trust key and workflow secret scope.

These tests are standard-library only so they run both locally and on the
Windows pull-request security-check runner.
"""

from __future__ import annotations

import base64
from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[2]
CODEC = ROOT / "multiplatform/windowsApp/src/bootstrapMain/java/team/bjtuss/bjtuselfservice/windows/bootstrap/HotpatchManifestCodec.java"
ARTIFACT_TOOL = ROOT / "multiplatform/windowsApp/src/bootstrapMain/java/team/bjtuss/bjtuselfservice/windows/bootstrap/HotpatchArtifactTool.java"
FIXTURES = ROOT / "multiplatform/windowsApp/src/windowsTest/kotlin/team/bjtuss/bjtuselfservice/windows/update/HotpatchTestFixtures.kt"
PACKAGE_WORKFLOW = ROOT / ".github/workflows/kmp-package.yml"
SECURITY_WORKFLOW = ROOT / ".github/workflows/kmp-security-check.yml"
MIRROR_WORKFLOW = ROOT / ".github/workflows/gitee-release-mirror.yml"
KEY_SCRIPT = ROOT / "scripts/generate-windows-hotpatch-keys.py"

PRODUCTION_PUBLIC_KEY = "MCowBQYDK2VwAyEAJisUM9DH56WK+fWHsCR14LeB7uB0O4CghCHQNUPJHrE="
LEGACY_TEST_PUBLIC_KEY = "MCowBQYDK2VwAyEA11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo="
TEST_PUBLIC_KEY = "MCowBQYDK2VwAyEAfZ8FMt8ybMkiKZUgg8YkW8F73D066ouKCEs1fygSVMs="
TEST_PRIVATE_KEY = "MC4CAQAwBQYDK2VwBCIEIFbFqSvsiqXolgC8BBrYmTj3p5TEFwlAPzCxg/Hq3FKq"
SECRET_NAME = "BJTU_WINDOWS_HOTPATCH_ED25519_PRIVATE_KEY"
SECRET_EXPR = "secrets." + SECRET_NAME
SPKI_PREFIX = bytes.fromhex("302a300506032b6570032100")


def indentation(line: str) -> int:
    return len(line) - len(line.lstrip(" "))


def job_lines(text: str, job_name: str) -> list[str]:
    lines = text.splitlines()
    try:
        start = lines.index("jobs:")
    except ValueError:
        raise AssertionError("workflow has no jobs block")
    jobs = []
    for index in range(start + 1, len(lines)):
        line = lines[index]
        if re.fullmatch(r"  [A-Za-z0-9_-]+:", line):
            jobs.append((line.strip()[:-1], index))
    for position, (name, index) in enumerate(jobs):
        if name == job_name:
            end = jobs[position + 1][1] if position + 1 < len(jobs) else len(lines)
            return lines[index:end]
    raise AssertionError(f"job {job_name!r} not found")


def parse_steps(lines: list[str]) -> list[dict]:
    steps_index = None
    for index, line in enumerate(lines):
        if line == "    steps:":
            steps_index = index
            break
    if steps_index is None:
        raise AssertionError("job has no steps")
    steps: list[dict] = []
    current: dict | None = None
    for line in lines[steps_index + 1:]:
        stripped = line.strip()
        if not stripped:
            continue
        level = indentation(line)
        if level == 6 and stripped.startswith("- "):
            current = {"lines": [line]}
            steps.append(current)
        elif level < 6:
            break
        elif current is not None:
            current["lines"].append(line)
    parsed = []
    for step in steps:
        entry = {"name": "", "if": "", "env": [], "run": "", "uses": "", "id": ""}
        step_lines = step["lines"]
        index = 0
        while index < len(step_lines):
            raw = step_lines[index]
            if index == 0 and raw.strip().startswith("- "):
                # Expand the "- " list marker so the first step key behaves
                # like the other eight-space-indented keys.
                raw = "        " + raw.lstrip(" ")[2:]
            level = indentation(raw)
            stripped = raw.strip()
            if level == 8:
                key, _, value = stripped.partition(":")
                key = key.strip()
                value = value.strip()
                if key == "if":
                    pieces = [value] if value not in (">-", ">", "|", "|-") else []
                    index += 1
                    while index < len(step_lines) and indentation(step_lines[index]) > 8:
                        pieces.append(step_lines[index].strip())
                        index += 1
                    entry["if"] = " ".join(piece for piece in pieces if piece)
                    continue
                if key == "env":
                    index += 1
                    while index < len(step_lines) and indentation(step_lines[index]) > 8:
                        entry["env"].append(step_lines[index].strip())
                        index += 1
                    continue
                if key == "run":
                    body = []
                    if value in ("|", "|-", ">", ">-"):
                        index += 1
                        while index < len(step_lines) and indentation(step_lines[index]) > 8:
                            body.append(step_lines[index][10:] if len(step_lines[index]) >= 10 else "")
                            index += 1
                    else:
                        body.append(value)
                        index += 1
                    entry["run"] = "\n".join(body)
                    continue
                entry[key] = value
            index += 1
        parsed.append(entry)
    return parsed


class ProductionKeyTests(unittest.TestCase):
    def test_compiled_default_key_is_production_and_not_legacy_vector(self):
        text = CODEC.read_text(encoding="utf-8")
        self.assertRegex(
            text,
            r'DEFAULT_PUBLIC_KEY_BASE64\s*=\s*"' + re.escape(PRODUCTION_PUBLIC_KEY) + r'"',
        )
        self.assertRegex(
            text,
            r'LEGACY_TEST_PUBLIC_KEY_BASE64\s*=\s*"' + re.escape(LEGACY_TEST_PUBLIC_KEY) + r'"',
        )
        self.assertNotEqual(PRODUCTION_PUBLIC_KEY, LEGACY_TEST_PUBLIC_KEY)
        self.assertIn("isUsableHotpatchPublicKey", text)
        self.assertIn("compact.equals(LEGACY_TEST_PUBLIC_KEY_BASE64)", text)

    def test_compiled_public_keys_are_ed25519_spki_and_distinct(self):
        for key in (PRODUCTION_PUBLIC_KEY, LEGACY_TEST_PUBLIC_KEY, TEST_PUBLIC_KEY):
            raw = base64.b64decode(key, validate=True)
            self.assertEqual(len(raw), 44, key)
            self.assertEqual(raw[:12], SPKI_PREFIX, key)
        self.assertEqual(len({PRODUCTION_PUBLIC_KEY, LEGACY_TEST_PUBLIC_KEY, TEST_PUBLIC_KEY}), 3)

    def test_test_fixtures_never_use_production_or_legacy_keys(self):
        text = FIXTURES.read_text(encoding="utf-8")
        self.assertIn(TEST_PUBLIC_KEY, text)
        self.assertIn(TEST_PRIVATE_KEY, text)
        self.assertNotIn(PRODUCTION_PUBLIC_KEY, text)
        self.assertNotIn('"' + LEGACY_TEST_PUBLIC_KEY + '"', text)
        derived = re.search(r'TEST_PRIVATE_KEY_BASE64\s*=\s*"([^"]+)"', text)
        self.assertIsNotNone(derived)
        self.assertEqual(derived.group(1), TEST_PRIVATE_KEY)
        self.assertEqual(len(base64.b64decode(TEST_PRIVATE_KEY, validate=True)), 48)
        # Legacy constants are read from the codec only to prove rejection.
        self.assertIn("HotpatchManifestCodec.LEGACY_TEST_PUBLIC_KEY_BASE64", text)

    def test_signing_refuses_when_compiled_public_key_is_not_a_production_key(self):
        text = ARTIFACT_TOOL.read_text(encoding="utf-8")
        self.assertIn("isUsableHotpatchPublicKey(HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64)", text)
        self.assertIn("refusing to sign", text)
        key_script = KEY_SCRIPT.read_text(encoding="utf-8")
        self.assertIn('GITHUB_SECRET_NAME = "' + SECRET_NAME + '"', key_script)

    def test_per_user_packaging_keeps_dir_chooser_and_uses_separate_upgrade_code(self):
        gradle = (ROOT / "multiplatform/windowsApp/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn("perUserInstall = true", gradle)
        self.assertIn("dirChooser = true", gradle)
        self.assertIn('upgradeUuid = "c7ccf72f-9a7b-4faa-a5cf-43a1ffe0f2b1"', gradle)
        self.assertNotIn('upgradeUuid = "8f3a1c2e-7b64-4d91-a5e0-2c9b6f4d8a17"', gradle)
        migration = (ROOT / "multiplatform/windowsApp/src/windowsMain/kotlin/team/bjtuss/bjtuselfservice/windows/update/WindowsInstallMigration.kt").read_text(encoding="utf-8")
        self.assertIn('WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE = "8f3a1c2e-7b64-4d91-a5e0-2c9b6f4d8a17"', migration)
        self.assertIn("WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE", migration)
        self.assertNotIn("WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE = \"c7ccf72f", migration)
        wxs = (ROOT / "multiplatform/windowsApp/packaging/jpackage/main.wxs").read_text(encoding="utf-8")
        self.assertNotIn("BjtuRunInstallMigration", wxs)
        self.assertNotIn("CleanupUserData", wxs)
        self.assertIn("BJTU_LEGACY_EXE", wxs)
        execute = wxs.split("<InstallExecuteSequence>")[1].split("</InstallExecuteSequence>")[0]
        self.assertIn('Action="BjtuCheckLegacyInstall" Before="LaunchConditions">NOT Installed AND NOT REMOVE', execute)
        self.assertIn("BJTU_LEGACY_NOTICE_DLL", wxs)
        shim = (ROOT / "multiplatform/windowsApp/packaging/JpackageShim.cs").read_text(encoding="utf-8")
        shim_code = "\n".join(line for line in shim.splitlines() if not line.lstrip().startswith("//"))
        self.assertIn('Environment.SetEnvironmentVariable("BJTU_LEGACY_NOTICE_DLL"', shim_code)
        self.assertNotIn("EnvironmentVariables", shim_code)
        self.assertIn("BjtuCheckLegacyInstall", PACKAGE_WORKFLOW.read_text(encoding="utf-8"))
        notice = (ROOT / "multiplatform/windowsApp/packaging/LegacyInstallNotice.cpp").read_text(encoding="utf-8")
        self.assertIn("8F3A1C2E-7B64-4D91-A5E0-2C9B6F4D8A17", notice)
        self.assertIn("-Setup.exe", notice)
        self.assertIn("请勿手动卸载", notice)
        setup = (ROOT / "multiplatform/windowsApp/packaging/Setup.cs").read_text(encoding="utf-8")
        self.assertIn("--bjtu-migrate-install", setup)
        self.assertIn("packageWindowsSetup", gradle)
        self.assertIn("100_000_000L", gradle)
        self.assertEqual(gradle.count(",payload.msi"), 1)
        self.assertNotIn("machine.msi", setup + gradle)
        self.assertNotIn('"/a ', setup.split("static int VerifyInstaller")[0])
        self.assertIn("--verify-installer", setup)
        self.assertLess(setup.index("if (!verify && LowIntegrity())"), setup.index("temp = PreparePayload()"))
        self.assertIn("MsiRecordReadStream", setup)
        self.assertIn("--verify-stage", PACKAGE_WORKFLOW.read_text(encoding="utf-8"))
        workflow = PACKAGE_WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("packageWindowsSetup", workflow)
        self.assertIn("kmp-windows-setup", workflow)
        self.assertNotIn("kmp-windows-msi", workflow)
        self.assertIn("--prepare-release dist", workflow)
        security = SECURITY_WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("WindowsInstallMigrationTest.xml", security)


class WorkflowSecretScopeTests(unittest.TestCase):
    def test_signing_secret_is_only_referenced_inside_the_guarded_release_step(self):
        text = PACKAGE_WORKFLOW.read_text(encoding="utf-8")
        self.assertEqual(
            text.count(SECRET_EXPR),
            1,
            "the signing secret must be referenced from exactly one guarded step-level env",
        )
        lines = job_lines(text, "windows")
        steps_start = next(index for index, line in enumerate(lines) if line == "    steps:")
        job_env_text = "\n".join(lines[:steps_start])
        self.assertNotIn(SECRET_EXPR, job_env_text)
        steps = parse_steps(lines)
        signing = [step for step in steps if any(SECRET_EXPR in item for item in step["env"])]
        self.assertEqual(len(signing), 1)
        step = signing[0]
        self.assertEqual(step["name"], "Build Windows incremental hotpatch")
        condition = step["if"]
        required = (
            "github.event_name == 'workflow_dispatch'",
            "inputs.publish_release",
            "startsWith(github.ref, 'refs/tags/v')",
            "!contains(github.ref_name, 'alpha')",
            "!contains(github.ref_name, 'beta')",
            "github.ref_name != 'v1.0.0-gitee-test'",
        )
        for token in required:
            self.assertIn(token, condition)
        self.assertNotIn("pull_request", condition)
        self.assertNotIn("refs/tags/debug-", condition.replace("!contains", ""))

        # The env is attached to this step itself, not inherited from another step.
        for other in steps:
            if other is step:
                continue
            self.assertFalse(any(SECRET_EXPR in item for item in other["env"]), other["name"])
            self.assertNotIn(SECRET_NAME, other["run"], other["name"])

        run_body = step["run"]
        self.assertIn("IsNullOrWhiteSpace($env:" + SECRET_NAME + ")", run_body)
        self.assertLess(
            run_body.index("IsNullOrWhiteSpace($env:" + SECRET_NAME + ")"),
            run_body.index(":windowsApp:packageHotpatch"),
        )
        self.assertIn("present=false", run_body)
        self.assertIn("present=true", run_body)
        self.assertIn("exit 0", run_body)
        self.assertNotIn("Legacy", run_body)
        self.assertNotIn(TEST_PRIVATE_KEY, text)
        self.assertNotIn(LEGACY_TEST_PUBLIC_KEY, text)

        # Hotpatch rename/upload only run when the guarded signing step produced a patch.
        rename = next(step for step in steps if step["name"] == "Rename Windows hotpatch")
        self.assertIn("steps.hotpatch_build.outputs.present == 'true'", rename["if"])
        upload = next(step for step in steps if step["name"] == "Upload Windows hotpatch")
        self.assertIn("steps.hotpatch.outputs.present == 'true'", upload["if"])

        # The ordinary MSI build never sees the signing secret.
        msi_step = next(step for step in steps if step["name"] == "Build MSI")
        self.assertNotIn(SECRET_EXPR, "\n".join(msi_step["env"]))
        self.assertNotIn(SECRET_NAME, msi_step["run"])

    def test_pr_security_workflow_never_references_the_signing_secret(self):
        for path in (SECURITY_WORKFLOW, MIRROR_WORKFLOW):
            text = path.read_text(encoding="utf-8")
            self.assertNotIn(SECRET_NAME, text, path.name)
            self.assertNotIn("BJTU_WINDOWS_HOTPATCH", text, path.name)

    def test_windows_pr_ci_really_runs_hotpatch_tests_and_gates_on_reports(self):
        text = SECURITY_WORKFLOW.read_text(encoding="utf-8")
        self.assertIn('"scripts/**"', text)
        self.assertIn('".github/workflows/kmp-package.yml"', text)
        steps = parse_steps(job_lines(text, "windows"))
        gradle = next(step for step in steps if ":windowsApp:windowsTest" in step["run"])
        self.assertIn("--rerun", gradle["run"])
        windows_task = gradle["run"].split(":windowsApp:windowsTest", 1)[1].split(":shared:desktopTest", 1)[0]
        self.assertNotIn("--tests", windows_task, "Windows must run the whole suite, including DPAPI and remote secrets")
        self.assertIn(":shared:desktopTest", gradle["run"])
        self.assertIn('--tests "*.shared.update.*"', gradle["run"])
        self.assertIn('--tests "*AppUpdateDownloadUiTest*"', gradle["run"])
        self.assertIn("$LASTEXITCODE -ne 0", gradle["run"])
        self.assertNotIn("continue-on-error", text)
        self.assertNotIn("|| true", gradle["run"])

        verify = next(step for step in steps if "Verify Windows hotpatch test reports" in step["name"])
        for token in (
            "Required hotpatch/update test report missing",
            "$tests -le 0",
            "Skipped hotpatch/update tests are not allowed",
            "windowsApp/build/test-results/windowsTest",
            "shared/build/test-results/desktopTest",
            "AppUpdateCheckerTest.xml",
            "WindowsInstallMigrationTest.xml",
        ):
            self.assertIn(token, verify["run"])
        scripts_step = next(step for step in steps if "Verify Windows hotpatch scripts" in step["name"])
        self.assertIn("scripts.tests.test_generate_windows_hotpatch_keys", scripts_step["run"])
        self.assertIn("scripts.tests.test_windows_hotpatch_release_metadata", scripts_step["run"])
        self.assertIn("scripts.tests.test_windows_hotpatch_workflow", scripts_step["run"])


if __name__ == "__main__":
    unittest.main()
