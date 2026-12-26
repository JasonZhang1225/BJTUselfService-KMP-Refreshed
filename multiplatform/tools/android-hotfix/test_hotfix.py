import tempfile
import re
import unittest
from unittest.mock import patch
from pathlib import Path

from check_base import validate_diff, validate_run
from dex import parse, validate, ACADEMIC
from generate import ACADEMIC_FILE, HERE, RULE_FILE, compile_rules


class ProvenanceTest(unittest.TestCase):
    def test_scope(self):
        rule = RULE_FILE.as_posix()
        validate_diff([rule, "memory.md"])
        validate_diff([ACADEMIC_FILE.as_posix()])
        validate_diff([rule, ACADEMIC_FILE.as_posix()])
        for paths in ([], ["memory.md"], [rule, "multiplatform/androidApp/build.gradle.kts"],
                      [rule, "multiplatform/androidApp/src/main/AndroidManifest.xml"]):
            with self.subTest(paths=paths), self.assertRaises(ValueError):
                validate_diff(paths)

    def test_workflow(self):
        repo = "test/repo"
        run = dict(id=123, repository={"full_name": repo}, head_repository={"full_name": repo},
                   path=".github/workflows/kmp-package.yml", event="workflow_dispatch",
                   conclusion="success", head_sha="a" * 40)
        validate_run(run, repo, "123")
        for field, value in (("head_repository", {"full_name": "other/fork"}), ("id", 124),
                             ("path", "unknown.yml"), ("conclusion", "failure"), ("event", "pull_request")):
            with self.subTest(field=field), self.assertRaises(ValueError):
                validate_run({**run, field: value}, repo, "123")


class RulesTest(unittest.TestCase):
    @staticmethod
    def compile(source):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp)
            file = folder / "HotfixRules.java"
            file.write_text(source, encoding="utf8")
            return compile_rules(folder, file)

    @classmethod
    def setUpClass(cls):
        cls.source = (HERE.parents[2] / RULE_FILE).read_text(encoding="utf8")
        cls.base, _ = parse(cls.compile(cls.source))
        cls.base = {k: v for k, v in cls.base.items() if "PatchFeature" not in k}

    def test_compatible(self):
        validate(self.base, self.compile(self.replace_label_body('return "updated";')))

    @classmethod
    def replace_label_body(cls, code):
        # Locate the method even if its parameter name or formatting changes.
        start = re.search(r"versionLabel\s*\([^)]*\)\s*\{", cls.source).end()
        return cls.source[:start] + " if (Math.abs(-1) > 0) { " + code + " } " + cls.source[start:]

    def test_old_apk_without_academic_hooks(self):
        with self.assertRaisesRegex(ValueError, "ABI"):
            validate({k: v for k, v in self.base.items() if "AcademicRules" not in k}, self.compile(self.source))

    def test_missing_method(self):
        data = self.compile(self.source.replace("versionLabel", "renamed"))
        with self.assertRaisesRegex(ValueError, "ABI"):
            validate(self.base, data)

    def test_dependency(self):
        data = self.compile(self.replace_label_body('return Long.toString(System.nanoTime());'))
        with self.assertRaisesRegex(ValueError, "dependency"):
            validate(self.base, data)

    def test_reject_helper_in_wrong_namespace(self):
        source = self.source + "\nclass PatchFeatureInjected {}"
        with self.assertRaisesRegex(ValueError, "Only HotfixRules"):
            validate(self.base, self.compile(source))

    def test_helper_must_not_shadow_installed_class(self):
        helper = ACADEMIC.replace("AcademicRulesKt;", "PatchFeatureParity;")
        classes = {**self.base, helper: ("Ljava/lang/Object;", (), {})}
        with patch("dex.parse", return_value=(classes, set(classes))):
            validate(self.base, b"")
            with self.assertRaisesRegex(ValueError, "Only HotfixRules"):
                validate(classes, b"")

    def test_extra_class(self):
        data = self.compile(self.source + "\nclass Other {}")
        with self.assertRaisesRegex(ValueError, "Only HotfixRules"):
            validate(self.base, data)
