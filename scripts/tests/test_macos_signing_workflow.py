#!/usr/bin/env python3
"""Static regression tests for macOS signing wiring in Gradle and GitHub Actions."""

from __future__ import annotations

from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[2]
DESKTOP_GRADLE = ROOT / "multiplatform/desktopApp/build.gradle.kts"
PACKAGE_WORKFLOW = ROOT / ".github/workflows/kmp-package.yml"
SECURITY_WORKFLOW = ROOT / ".github/workflows/kmp-security-check.yml"
VERIFY_APPLE_SCRIPT = ROOT / "multiplatform/scripts/verify-apple-release-metadata.sh"
ENTITLEMENTS = ROOT / "multiplatform/desktopApp/packaging/macos/entitlements.app.plist"
MACOS_SIGNING_DOC = ROOT / "docs/build/macos-signing.md"


def job_block(text: str, job_name: str) -> str:
    lines = text.splitlines()
    start = lines.index("jobs:")
    jobs = [
        (line.strip()[:-1], idx)
        for idx, line in enumerate(lines[start + 1 :], start=start + 1)
        if re.fullmatch(r"  [A-Za-z0-9_-]+:", line)
    ]
    for pos, (name, idx) in enumerate(jobs):
        if name == job_name:
            end = jobs[pos + 1][1] if pos + 1 < len(jobs) else len(lines)
            return "\n".join(lines[idx:end])
    raise AssertionError(f"job {job_name!r} not found")


class MacOsSigningWorkflowTests(unittest.TestCase):
    def test_desktop_gradle_uses_single_signing_flow_without_deep_or_forced_adhoc(self) -> None:
        text = DESKTOP_GRADLE.read_text(encoding="utf-8")
        # Neither FinalizeMacDistributable nor FinalizeMacDmg may invoke codesign directly or force ad-hoc.
        self.assertNotIn('"codesign"', text)
        self.assertNotIn('"--deep"', text)
        self.assertNotIn('"--sign"', text)
        self.assertIn("scripts/macos_signing.py", text)
        self.assertIn("packaging/macos/entitlements.app.plist", text)
        self.assertIn('val macBundleId = "team.bjtuss.bjtuselfservice.kmp.macos"', text)
        self.assertIn("bundleID = macBundleId", text)

        dist = text.split("abstract class FinalizeMacDistributable", 1)[1].split(
            "abstract class FinalizeMacDmg", 1
        )[0]
        # Mutations must precede signing.
        sign_at = dist.index('command = "sign"')
        for mutation in (
            "PrivacyInfo.xcprivacy",
            "libBJTUInputSourceHelper.dylib",
            "BJTUCalendarHelper",
            "BJTUVideoFrameHelper",
            "InfoPlist.strings",
            "ITSAppUsesNonExemptEncryption",
        ):
            self.assertLess(dist.index(mutation), sign_at, f"{mutation} must happen before final signing")

        dmg = text.split("abstract class FinalizeMacDmg", 1)[1].split("plugins {", 1)[0]
        dmg_code = "\n".join(
            line for line in dmg.splitlines() if not line.lstrip().startswith("//")
        )
        # FinalizeMacDmg must NOT mutate Info.plist / InfoPlist.strings after signing.
        self.assertNotIn("PlistBuddy", dmg_code)
        self.assertNotIn("InfoPlist.strings", dmg_code)
        self.assertIn("signedApp.set(finalizeMacDistributable.flatMap { it.appBundle })", text)
        self.assertIn("signedAppReport.set(finalizeMacDistributable.flatMap { it.signingReport })", text)
        self.assertIn("val source = signedApp.get().asFile", dmg_code)
        self.assertNotIn("oldApp.renameTo(newApp)", dmg_code)
        self.assertLess(dmg_code.index("deleteRecursively()"),
                        dmg_code.index('commandLine("/usr/bin/ditto", source.absolutePath, newApp.absolutePath)'))
        self.assertLess(dmg_code.index('commandLine("/usr/bin/ditto", source.absolutePath, newApp.absolutePath)'),
                        dmg_code.index('command = "verify"'))
        self.assertIn("matchReport = signedAppReport.get().asFile", dmg_code)
        self.assertEqual(text.count("applyMacOsSigningConfig(macOsSigningSettings)"), 2)

    def test_kmp_package_scopes_p12_secrets_to_prepare_step_and_verifies_dmg(self) -> None:
        macos = job_block(PACKAGE_WORKFLOW.read_text(encoding="utf-8"), "macos")
        prepare_at = macos.index("- name: Prepare macOS signing keychain (optional)")
        build_at = macos.index("- name: Build macOS DMG")
        prepare_step = macos[prepare_at:build_at]

        # Secrets appear only inside the prepare step.
        for secret in ("BJTU_MACOS_SIGN_P12_BASE64", "BJTU_MACOS_SIGN_P12_PASSWORD"):
            self.assertEqual(macos.count(f"secrets.{secret}"), 1)
            self.assertIn(f"secrets.{secret}", prepare_step)

        self.assertIn('NORM_MACOS_SIGN_MODE="$(python3 -c \'import os; print(os.environ.get("CFG_MACOS_SIGN_MODE", "").strip().lower())\')"', prepare_step)
        self.assertIn('[ "$NORM_MACOS_SIGN_MODE" = "adhoc" ]', prepare_step)
        self.assertIn('[ -n "$NORM_MACOS_SIGN_MODE" ] && [ "$NORM_MACOS_SIGN_MODE" != "adhoc" ]', prepare_step)
        self.assertIn('BJTU_MACOS_SIGN_MODE=adhoc', prepare_step)
        self.assertIn('BJTU_MACOS_SIGN_HARDENED_RUNTIME="${CFG_MACOS_SIGN_HARDENED_RUNTIME:-}"', prepare_step)
        self.assertIn('BJTU_MACOS_SIGN_TIMESTAMP="${CFG_MACOS_SIGN_TIMESTAMP:-}"', prepare_step)
        self.assertIn('write_env BJTU_MACOS_SIGN_HARDENED_RUNTIME "${CFG_MACOS_SIGN_HARDENED_RUNTIME:-}"', prepare_step)
        self.assertIn('write_env BJTU_MACOS_SIGN_TIMESTAMP "${CFG_MACOS_SIGN_TIMESTAMP:-}"', prepare_step)
        self.assertIn('trap \'rm -f "$P12_PATH"\' EXIT', prepare_step)
        self.assertEqual(prepare_step.count('BJTU_MACOS_SIGN_IDENTITY="${CFG_MACOS_SIGN_IDENTITY:-}"'), 2)
        self.assertIn("::warning::", prepare_step)
        self.assertIn("GITHUB_STEP_SUMMARY", prepare_step)
        self.assertIn("macos_signing.py verify-dmg", macos)
        self.assertIn('--match-report "$APP_SIGNING_REPORT"', macos)
        self.assertIn("--verify-sdk-major 27", macos)
        self.assertIn("- name: Cleanup temporary macOS signing keychain", macos)
        cleanup = macos.split("- name: Cleanup temporary macOS signing keychain", 1)[1]
        self.assertIn("if: always()", cleanup)

    def test_kmp_security_check_runs_offline_tests_and_explicit_adhoc_smoke(self) -> None:
        text = SECURITY_WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("scripts/tests/test_macos_signing.py", text)
        self.assertIn("scripts/tests/test_macos_signing_workflow.py", text)
        apple = job_block(text, "apple")
        self.assertIn("scripts.tests.test_macos_signing scripts.tests.test_macos_signing_workflow", apple)
        self.assertIn("BJTU_MACOS_SIGN_MODE: adhoc", apple)
        self.assertIn("macos_signing.py verify", apple)

    def test_verify_apple_release_metadata_delegates_to_macos_signing_verifier(self) -> None:
        text = VERIFY_APPLE_SCRIPT.read_text(encoding="utf-8")
        self.assertIn("scripts/macos_signing.py", text)
        self.assertIn("desktopApp/packaging/macos/entitlements.app.plist", text)
        self.assertIn("--require-helpers", text)
        self.assertTrue(ENTITLEMENTS.is_file())
        self.assertTrue(MACOS_SIGNING_DOC.is_file())


if __name__ == "__main__":
    unittest.main()
