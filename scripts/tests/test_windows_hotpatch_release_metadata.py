"""Tests for Windows hotpatch release-notes metadata generation."""

import importlib.util
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import warnings
import zipfile


SCRIPT_PATH = Path(__file__).resolve().parents[1] / "windows-hotpatch-release-metadata.py"
_MODULE_NAME = "windows_hotpatch_release_metadata"
_SPEC = importlib.util.spec_from_file_location(_MODULE_NAME, SCRIPT_PATH)
if _SPEC is None or _SPEC.loader is None:
    raise RuntimeError(f"Cannot load {SCRIPT_PATH}")
meta = importlib.util.module_from_spec(_SPEC)
sys.modules[_MODULE_NAME] = meta
_SPEC.loader.exec_module(meta)


MANIFEST_FORMAT = "bjtu-win-hotpatch-v1"
TAG = "v2.0.5-Alpha"
VERSION = "2.0.5-Alpha"
BUILD = "57"
RUNTIME = "0123456789abcdef" * 4
OTHER_RUNTIME = "fedcba9876543210" * 4
MAIN_CLASS = "team.bjtuss.bjtuselfservice.windows.bootstrap.WindowsBootstrapMain"
DEFAULT_ENTRY = "patch|lib/app-0.jar|123|" + "a" * 64


def manifest_bytes(**overrides):
    """Build a full standard manifest, allowing fields or extra lines to vary."""
    values = {
        "format": MANIFEST_FORMAT,
        "tag": TAG,
        "version": VERSION,
        "build": BUILD,
        "runtimeFingerprint": RUNTIME,
        "mainClass": MAIN_CLASS,
    }
    entries = overrides.pop("entries", (DEFAULT_ENTRY,))
    extra_lines = overrides.pop("extra_lines", ())
    values.update(overrides)
    lines = [f"{key}={value}" for key, value in values.items() if value is not None]
    lines.extend(f"entry.{index}={value}" for index, value in enumerate(entries))
    lines.extend(extra_lines)
    return ("\n".join(lines) + "\n").encode("utf-8")


def write_patch_zip(path, manifest=manifest_bytes(), extra_entries=()):
    """Create a ZIP with optional manifest and arbitrary sibling members."""
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        if manifest is not None:
            archive.writestr("manifest.txt", manifest)
        archive.writestr("manifest.sig", b"signature-placeholder")
        archive.writestr("lib/app-0.jar", b"jar-placeholder")
        for name, data in extra_entries:
            archive.writestr(name, data)
    return path


class ManifestParsingTests(unittest.TestCase):
    def test_standard_manifest_parses_and_uppercase_hex_is_normalized(self):
        lower = meta.parse_manifest(manifest_bytes())
        self.assertEqual(lower, meta.HotpatchMetadata(build=57, runtime=RUNTIME))
        upper = meta.parse_manifest(manifest_bytes(runtimeFingerprint=RUNTIME.upper()))
        self.assertEqual(upper.build, 57)
        self.assertEqual(upper.runtime, RUNTIME)
        self.assertEqual(meta.format_hotpatch_marker(upper),
                         f"<!-- bjtu-win-hotpatch:v1 build=57 runtime={RUNTIME} -->")

    def test_positive_build_boundaries_are_accepted(self):
        for raw in ("1", "57", "2147483647"):
            with self.subTest(build=raw):
                parsed = meta.parse_manifest(manifest_bytes(build=raw))
                self.assertEqual(parsed.build, int(raw))

    def test_duplicate_keys_are_rejected_for_headers_and_entries(self):
        duplicate_lines = [
            "format=" + MANIFEST_FORMAT,
            "build=58",
            "runtimeFingerprint=" + OTHER_RUNTIME,
            "entry.0=" + DEFAULT_ENTRY,
        ]
        for duplicate in duplicate_lines:
            with self.subTest(duplicate=duplicate.split("=", 1)[0]):
                data = manifest_bytes(extra_lines=(duplicate,))
                with self.assertRaisesRegex(meta.ReleaseMetadataError, "duplicate key"):
                    meta.parse_manifest(data)

    def test_bad_format_values_are_rejected(self):
        for bad_format in ("", "v2", "bjtu-win-hotpatch-v2", "BJTU-WIN-HOTPATCH-V1",
                           MANIFEST_FORMAT + " ", " " + MANIFEST_FORMAT):
            with self.subTest(value=bad_format):
                with self.assertRaisesRegex(meta.ReleaseMetadataError, "format") as caught:
                    meta.parse_manifest(manifest_bytes(format=bad_format))
                if bad_format.strip():
                    self.assertNotIn(bad_format.strip(), str(caught.exception).replace(MANIFEST_FORMAT, ""))

    def test_bad_build_values_are_rejected_without_echoing_the_value(self):
        bad_values = ("", "0", "-1", "+1", "01", "1.0", "abc", "57 ", " 57",
                      "0x39", "2147483648", "SECRET_BUILD_VALUE", "9" * 5000)
        for bad_build in bad_values:
            with self.subTest(length=len(bad_build), prefix=bad_build[:12]):
                with self.assertRaisesRegex(meta.ReleaseMetadataError, "build") as caught:
                    meta.parse_manifest(manifest_bytes(build=bad_build))
                if bad_build and bad_build != "build":
                    self.assertNotIn(bad_build, str(caught.exception))

    def test_bad_runtime_values_are_rejected_without_echoing_the_value(self):
        bad_values = (
            "", RUNTIME[:-1], RUNTIME + "0", "g" * 64, RUNTIME[:-1] + "G",
            " " + RUNTIME, RUNTIME + " ", "0x" + "0" * 62, "z" * 64,
            "\uff10" * 64,
        )
        for bad_runtime in bad_values:
            with self.subTest(length=len(bad_runtime), prefix=bad_runtime[:8]):
                with self.assertRaisesRegex(meta.ReleaseMetadataError, "runtimeFingerprint") as caught:
                    meta.parse_manifest(manifest_bytes(runtimeFingerprint=bad_runtime))
                if bad_runtime:
                    self.assertNotIn(bad_runtime, str(caught.exception))

    def test_manifest_must_be_nonempty_strict_utf8_without_bom_cr_or_nul(self):
        valid = manifest_bytes()
        cases = [
            (b"", "empty"),
            (b"\xef\xbb\xbf" + valid, "BOM"),
            (valid.replace(b"\n", b"\r\n"), "carriage returns"),
            (valid + b"\x00", "NUL"),
            (b"\xff\xfe\xfd", "UTF-8"),
            (b"\xc3\x28", "UTF-8"),
        ]
        for data, expected in cases:
            with self.subTest(expected=expected):
                with self.assertRaisesRegex(meta.ReleaseMetadataError, expected):
                    meta.parse_manifest(data)

    def test_missing_required_keys_and_malformed_lines_are_rejected(self):
        for key in ("format", "tag", "version", "build", "runtimeFingerprint", "mainClass"):
            with self.subTest(missing=key):
                data = manifest_bytes(**{key: None})
                with self.assertRaisesRegex(meta.ReleaseMetadataError, "missing required key.*" + key):
                    meta.parse_manifest(data)
        malformed_cases = [
            (manifest_bytes(extra_lines=("not-a-key-value-line",)), "not a key=value pair"),
            (manifest_bytes(extra_lines=("=value",)), "empty key"),
            (manifest_bytes(extra_lines=("unknownKey=SECRET_VALUE",)), "unknown key"),
            (manifest_bytes(extra_lines=("entry.00=" + DEFAULT_ENTRY,)), "invalid entry.N"),
            (manifest_bytes(extra_lines=("entry.=" + DEFAULT_ENTRY,)), "invalid entry.N"),
            (manifest_bytes(entries=(DEFAULT_ENTRY, "")), "empty value"),
        ]
        for data, expected in malformed_cases:
            with self.subTest(expected=expected):
                with self.assertRaisesRegex(meta.ReleaseMetadataError, expected) as caught:
                    meta.parse_manifest(data)
                self.assertNotIn("SECRET_VALUE", str(caught.exception))

    def test_other_standard_header_values_are_validated(self):
        cases = [
            ({"tag": ".."}, "tag"),
            ({"tag": "bad/tag"}, "tag"),
            ({"version": "bad version"}, "version"),
            ({"version": "v" * 65}, "version"),
            ({"mainClass": "not a class"}, "mainClass"),
        ]
        for override, expected in cases:
            with self.subTest(field=expected):
                with self.assertRaisesRegex(meta.ReleaseMetadataError, expected):
                    meta.parse_manifest(manifest_bytes(**override))

    def test_manifest_size_limit_is_exactly_256_kib(self):
        valid = manifest_bytes()
        padding_length = meta.MAX_MANIFEST_BYTES - len(valid) - 2
        exact = valid + b"#" + b"a" * padding_length + b"\n"
        self.assertEqual(len(exact), meta.MAX_MANIFEST_BYTES)
        self.assertEqual(meta.parse_manifest(exact).build, 57)
        too_large = exact[:-1] + b"a\n"
        self.assertEqual(len(too_large), meta.MAX_MANIFEST_BYTES + 1)
        with self.assertRaisesRegex(meta.ReleaseMetadataError, "256 KiB"):
            meta.parse_manifest(too_large)


class ZipInputTests(unittest.TestCase):
    def test_only_exact_top_level_manifest_is_read_from_archive(self):
        expected = manifest_bytes()
        nested_manifest = manifest_bytes(build="99")
        with tempfile.TemporaryDirectory() as temp:
            root_directory = Path(temp)
            directory = root_directory / "work"
            directory.mkdir()
            patch = directory / "app-win-patch.zip"
            write_patch_zip(
                patch,
                expected,
                extra_entries=(
                    ("nested/manifest.txt", nested_manifest),
                    ("../outside.txt", b"must not be extracted"),
                    ("manifest.txt.bak", nested_manifest),
                ),
            )
            self.assertEqual(meta.read_manifest_from_zip(patch), expected)
            self.assertEqual(meta.parse_manifest(meta.read_manifest_from_zip(patch)).build, 57)
            self.assertEqual(sorted(item.name for item in directory.iterdir()), ["app-win-patch.zip"])
            self.assertEqual(sorted(item.name for item in root_directory.iterdir()), ["work"])
            self.assertFalse((root_directory / "outside.txt").exists())

    def test_missing_top_level_manifest_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            without_manifest = directory / "missing.zip"
            write_patch_zip(without_manifest, manifest=None,
                            extra_entries=(("nested/manifest.txt", manifest_bytes()),))
            with self.assertRaisesRegex(meta.ReleaseMetadataError, "does not contain a top-level manifest.txt"):
                meta.read_manifest_from_zip(without_manifest)
            empty_zip = directory / "empty.zip"
            with zipfile.ZipFile(empty_zip, "w"):
                pass
            with self.assertRaisesRegex(meta.ReleaseMetadataError, "does not contain a top-level manifest.txt"):
                meta.read_manifest_from_zip(empty_zip)

    def test_non_zip_and_truncated_zip_files_are_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            plain = directory / "not.zip"
            plain.write_bytes(b"this is definitely not a ZIP archive")
            with self.assertRaisesRegex(meta.ReleaseMetadataError, "not a valid ZIP archive"):
                meta.read_manifest_from_zip(plain)
            valid = write_patch_zip(directory / "valid.zip")
            truncated = directory / "truncated.zip"
            truncated.write_bytes(valid.read_bytes()[:-12])
            with self.assertRaises(meta.ReleaseMetadataError):
                meta.read_manifest_from_zip(truncated)
            with self.assertRaisesRegex(meta.ReleaseMetadataError, "not found"):
                meta.read_manifest_from_zip(directory / "does-not-exist.zip")

    def test_duplicate_top_level_manifest_entries_are_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            patch = Path(temp) / "duplicate.zip"
            with warnings.catch_warnings():
                warnings.simplefilter("ignore", UserWarning)
                with zipfile.ZipFile(patch, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                    archive.writestr("manifest.txt", manifest_bytes())
                    archive.writestr("manifest.txt", manifest_bytes(build="58"))
            with self.assertRaisesRegex(meta.ReleaseMetadataError, "more than one manifest.txt"):
                meta.read_manifest_from_zip(patch)

    def test_zip_manifest_read_enforces_256_kib_limit(self):
        valid = manifest_bytes()
        padding_length = meta.MAX_MANIFEST_BYTES - len(valid) - 2
        exact = valid + b"#" + b"a" * padding_length + b"\n"
        too_large = exact[:-1] + b"a\n"
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            exact_zip = write_patch_zip(directory / "exact.zip", exact)
            self.assertEqual(meta.read_manifest_from_zip(exact_zip), exact)
            huge_zip = write_patch_zip(directory / "huge.zip", too_large)
            with self.assertRaisesRegex(meta.ReleaseMetadataError, "256 KiB"):
                meta.read_manifest_from_zip(huge_zip)


class ReleaseNotesRenderingTests(unittest.TestCase):
    def setUp(self):
        self.metadata = meta.HotpatchMetadata(build=57, runtime=RUNTIME)
        self.marker = f"<!-- bjtu-win-hotpatch:v1 build=57 runtime={RUNTIME} -->"

    def test_body_is_preserved_and_new_marker_is_last_and_unique(self):
        notes = "# 发布说明\n\n## 修复\n\n- 第一行保持两个空格  \n- 第二行\n"
        rendered = meta.render_release_notes(notes, self.metadata)
        self.assertEqual(rendered, notes + "\n" + self.marker + "\n")
        self.assertTrue(rendered.startswith(notes))
        self.assertEqual(rendered.splitlines()[-1], self.marker)
        self.assertEqual(rendered.count("bjtu-win-hotpatch:v1"), 1)
        self.assertTrue(rendered.endswith("\n"))

    def test_existing_markers_are_removed_and_replaced_with_one_marker(self):
        v2_comment = f"<!-- bjtu-win-hotpatch:v2 build=1 runtime={OTHER_RUNTIME} -->"
        body = f"# 发布说明\n\n原正文，包含另一个版本的注释：\n\n{v2_comment}\n"
        old_first = f"<!-- bjtu-win-hotpatch:v1 build=50 runtime={OTHER_RUNTIME} -->"
        old_last = ("<!--\n  bjtu-win-hotpatch:v1\n  build = 51\n  "
                    f"runtime = {OTHER_RUNTIME.upper()}\n-->")
        notes = f"{old_first}\n\n{body}\n{old_last}\n"
        rendered = meta.render_release_notes(notes, self.metadata)
        expected = body.strip(" \t\r\n") + "\n\n" + self.marker + "\n"
        self.assertEqual(rendered, expected)
        self.assertEqual(rendered.count("bjtu-win-hotpatch:v1"), 1)
        self.assertEqual(rendered.count(self.marker), 1)
        self.assertEqual(rendered.splitlines()[-1], self.marker)
        self.assertIn(v2_comment, rendered)
        self.assertNotIn("build=50", rendered)
        self.assertNotIn("build = 51", rendered)

    def test_bom_is_removed_and_empty_or_whitespace_notes_get_only_marker(self):
        rendered = meta.render_release_notes("\ufeff# 标题\n\n正文\n", self.metadata)
        self.assertFalse(rendered.startswith("\ufeff"))
        self.assertEqual(rendered, "# 标题\n\n正文\n\n" + self.marker + "\n")
        self.assertEqual(meta.render_release_notes("", self.metadata), self.marker + "\n")
        self.assertEqual(meta.render_release_notes(" \r\n\t", self.metadata), self.marker + "\n")
        self.assertEqual(meta.render_release_notes("\ufeff", self.metadata), self.marker + "\n")

    def test_internal_crlf_and_leading_body_whitespace_are_untouched_without_old_marker(self):
        notes = "  # 标题\r\n\r\n正文\r\n"
        rendered = meta.render_release_notes(notes, self.metadata)
        self.assertEqual(rendered, "  # 标题\r\n\r\n正文\n\n" + self.marker + "\n")


class CliEndToEndTests(unittest.TestCase):
    def run_cli(self, workdir, *args):
        env = os.environ.copy()
        env["PYTHONDONTWRITEBYTECODE"] = "1"
        return subprocess.run(
            [sys.executable, "-B", str(SCRIPT_PATH), *args],
            cwd=workdir,
            env=env,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="strict",
            timeout=30,
            check=False,
        )

    def test_cli_generates_utf8_no_bom_notes_with_marker_at_end_and_no_extraction(self):
        notes = "# 发布说明\n\n- 中文正文保持原样\n- 第二项\n"
        marker = f"<!-- bjtu-win-hotpatch:v1 build=57 runtime={RUNTIME} -->"
        with tempfile.TemporaryDirectory() as root:
            root_directory = Path(root)
            workdir = root_directory / "work"
            workdir.mkdir()
            notes_path = workdir / "input.md"
            patch_path = workdir / "app-win-patch.zip"
            output_path = workdir / "output.md"
            notes_path.write_bytes(notes.encode("utf-8"))
            write_patch_zip(
                patch_path,
                manifest_bytes(),
                extra_entries=(
                    ("../outside.txt", b"must not be extracted"),
                    ("nested/manifest.txt", manifest_bytes(build="99")),
                    ("should-not-be-extracted.jar", b"must not be extracted"),
                ),
            )

            result = self.run_cli(
                str(workdir),
                "--notes", str(notes_path),
                "--patch", str(patch_path),
                "--output", str(output_path),
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout, "")
            self.assertEqual(result.stderr, "")
            self.assertTrue(output_path.is_file())
            output_bytes = output_path.read_bytes()
            self.assertFalse(output_bytes.startswith(b"\xef\xbb\xbf"))
            self.assertTrue(output_bytes.endswith(b"\n"))
            output_text = output_bytes.decode("utf-8")
            self.assertEqual(output_text, notes + "\n" + marker + "\n")
            self.assertEqual(output_text.splitlines()[-1], marker)
            self.assertEqual(output_text.count("bjtu-win-hotpatch:v1"), 1)

            self.assertEqual(sorted(item.name for item in workdir.iterdir()),
                             ["app-win-patch.zip", "input.md", "output.md"])
            self.assertEqual(sorted(item.name for item in root_directory.iterdir()), ["work"])
            self.assertFalse((root_directory / "outside.txt").exists())

    def test_cli_replaces_existing_marker_in_place(self):
        body = "# 发布说明\n\n正文保持原样\n"
        old_marker = f"<!-- bjtu-win-hotpatch:v1 build=50 runtime={OTHER_RUNTIME} -->"
        new_marker = f"<!-- bjtu-win-hotpatch:v1 build=57 runtime={RUNTIME} -->"
        with tempfile.TemporaryDirectory() as temp:
            workdir = Path(temp)
            notes_path = workdir / "notes.md"
            patch_path = write_patch_zip(workdir / "app-win-patch.zip")
            notes_path.write_bytes(f"{body}\n{old_marker}\n".encode("utf-8"))
            result = self.run_cli(
                str(workdir),
                "--notes", str(notes_path),
                "--patch", str(patch_path),
                "--output", str(notes_path),
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout, "")
            self.assertEqual(result.stderr, "")
            output = notes_path.read_bytes().decode("utf-8")
            self.assertEqual(output, body + "\n" + new_marker + "\n")
            self.assertEqual(output.count("bjtu-win-hotpatch:v1"), 1)
            self.assertNotIn("build=50", output)

    def test_cli_error_is_nonzero_clear_and_does_not_write_output_or_echo_values(self):
        sentinel = "SENSITIVE_BUILD_SENTINEL"
        with tempfile.TemporaryDirectory() as temp:
            workdir = Path(temp)
            notes_path = workdir / "input.md"
            patch_path = write_patch_zip(workdir / "invalid.zip", manifest_bytes(build=sentinel))
            output_path = workdir / "output.md"
            notes_path.write_text("# Notes\n\nBody\n", encoding="utf-8", newline="")
            result = self.run_cli(
                str(workdir),
                "--notes", str(notes_path),
                "--patch", str(patch_path),
                "--output", str(output_path),
            )
            self.assertEqual(result.returncode, 1)
            self.assertEqual(result.stdout, "")
            self.assertTrue(result.stderr.startswith("error: "), result.stderr)
            self.assertIn("build", result.stderr)
            self.assertNotIn(sentinel, result.stderr)
            self.assertFalse(output_path.exists())
            self.assertEqual(notes_path.read_text(encoding="utf-8"), "# Notes\n\nBody\n")

    def test_cli_rejects_non_zip_patch_without_writing_output(self):
        with tempfile.TemporaryDirectory() as temp:
            workdir = Path(temp)
            notes_path = workdir / "input.md"
            patch_path = workdir / "not-a-zip.zip"
            output_path = workdir / "output.md"
            notes_path.write_text("Release body\n", encoding="utf-8")
            patch_path.write_bytes(b"plain bytes, not a zip")
            result = self.run_cli(
                str(workdir),
                "--notes", str(notes_path),
                "--patch", str(patch_path),
                "--output", str(output_path),
            )
            self.assertEqual(result.returncode, 1)
            self.assertEqual(result.stdout, "")
            self.assertIn("ZIP", result.stderr)
            self.assertFalse(output_path.exists())


if __name__ == "__main__":
    unittest.main()
