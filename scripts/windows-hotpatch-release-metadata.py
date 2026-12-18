#!/usr/bin/env python3
"""Append Windows hotpatch metadata to release notes read from a patch ZIP.

Usage:
    python scripts/windows-hotpatch-release-metadata.py \
        --notes INPUT.md --patch APP-win-patch.zip --output OUTPUT.md

The script reads only the top-level manifest.txt member directly from the ZIP
(never extracting archive members), validates the hotpatch metadata fields,
removes previous v1 hotpatch markers from the notes, and appends one canonical
marker at the end. The output is UTF-8 without a BOM and ends with a newline.
Input and output paths may be identical. No manifest fields or notes are
printed by this tool.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys
from typing import NamedTuple, Optional, Sequence, Union
import zipfile


MANIFEST_NAME = "manifest.txt"
MANIFEST_FORMAT = "bjtu-win-hotpatch-v1"
MAX_MANIFEST_BYTES = 256 * 1024
# Release clients parse both the manifest build and the marker build as a
# signed 32-bit integer. Standard manifests are serialized as decimal.
MAX_BUILD = 2_147_483_647

_REQUIRED_HEADERS = ("format", "tag", "version", "build", "runtimeFingerprint", "mainClass")
_HEADER_KEYS = frozenset(_REQUIRED_HEADERS)
_TAG_PATTERN = re.compile(r"[A-Za-z0-9._-]+")
_VERSION_PATTERN = re.compile(r"[A-Za-z0-9._+-]+")
_MAIN_CLASS_PATTERN = re.compile(r"(?:[A-Za-z_$][A-Za-z0-9_$]*\.)*[A-Za-z_$][A-Za-z0-9_$]*")
_POSITIVE_INTEGER_PATTERN = re.compile(r"[1-9][0-9]*")
_RUNTIME_PATTERN = re.compile(r"[0-9a-fA-F]{64}")
_ENTRY_KEY_PATTERN = re.compile(r"entry\.(0|[1-9][0-9]*)")

# Matches the v1 metadata comment shape understood by the release clients.
_RELEASE_MARKER = re.compile(r"<!--\s*bjtu-win-hotpatch:v1(?=\s|-->)[\s\S]*?-->")
# Prefer removing a standalone marker together with its own line ending so a
# marker at the start or end of the notes does not leave an extra blank line.
_STANDALONE_MARKER_LINE = re.compile(
    r"(?m)^[ \t]*<!--\s*bjtu-win-hotpatch:v1(?=\s|-->)[\s\S]*?-->[ \t]*(?:\r?\n|$)"
)

PathInput = Union[str, Path]


class ReleaseMetadataError(ValueError):
    """A user-facing validation or I/O error with no manifest contents."""


class HotpatchMetadata(NamedTuple):
    build: int
    runtime: str


def parse_manifest(data: bytes) -> HotpatchMetadata:
    """Strictly parse a manifest and return the metadata needed by releases.

    The parser validates the header format, duplicate/unknown keys, build,
    runtime fingerprint, and other standard header values. Entry keys are
    checked for canonical indexing and duplicates; entry payloads are left to
    the artifact verifier and signature checks.
    """
    if not isinstance(data, (bytes, bytearray, memoryview)):
        raise TypeError("manifest data must be bytes-like")
    raw = bytes(data)
    if len(raw) > MAX_MANIFEST_BYTES:
        raise ReleaseMetadataError("manifest.txt exceeds the 256 KiB size limit")
    if not raw:
        raise ReleaseMetadataError("manifest.txt is empty")
    if raw.startswith(b"\xef\xbb\xbf"):
        raise ReleaseMetadataError("manifest.txt must be UTF-8 without a BOM")
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError:
        raise ReleaseMetadataError("manifest.txt is not valid UTF-8") from None
    if "\r" in text:
        raise ReleaseMetadataError("manifest.txt contains unsupported carriage returns; use LF line endings")
    if "\x00" in text:
        raise ReleaseMetadataError("manifest.txt contains unsupported NUL characters")

    headers = {}
    entry_indices = set()
    for line_number, line in enumerate(text.split("\n"), start=1):
        if line == "" or line.startswith("#"):
            continue
        if "=" not in line:
            raise ReleaseMetadataError(f"manifest.txt line {line_number} is not a key=value pair")
        key, value = line.split("=", 1)
        if not key:
            raise ReleaseMetadataError(f"manifest.txt line {line_number} has an empty key")

        if key.startswith("entry."):
            match = _ENTRY_KEY_PATTERN.fullmatch(key)
            if match is None:
                raise ReleaseMetadataError("manifest.txt contains an invalid entry.N key")
            index = int(match.group(1))
            if index in entry_indices:
                raise ReleaseMetadataError(f"manifest.txt contains duplicate key: entry.{index}")
            entry_indices.add(index)
            if not value:
                raise ReleaseMetadataError(f"manifest.txt entry.{index} has an empty value")
            continue

        if key not in _HEADER_KEYS:
            raise ReleaseMetadataError("manifest.txt contains an unknown key")
        if key in headers:
            raise ReleaseMetadataError(f"manifest.txt contains duplicate key: {key}")
        headers[key] = value

    missing = [key for key in _REQUIRED_HEADERS if key not in headers]
    if missing:
        raise ReleaseMetadataError("manifest.txt is missing required key(s): " + ", ".join(missing))

    format_version = headers["format"]
    if format_version != MANIFEST_FORMAT:
        raise ReleaseMetadataError(f"manifest.txt format must be exactly {MANIFEST_FORMAT}")

    tag = headers["tag"]
    if len(tag) > 128 or tag in (".", "..") or _TAG_PATTERN.fullmatch(tag) is None:
        raise ReleaseMetadataError("manifest.txt tag is invalid")
    version = headers["version"]
    if len(version) > 64 or _VERSION_PATTERN.fullmatch(version) is None:
        raise ReleaseMetadataError("manifest.txt version is invalid")
    main_class = headers["mainClass"]
    if len(main_class) > 256 or _MAIN_CLASS_PATTERN.fullmatch(main_class) is None:
        raise ReleaseMetadataError("manifest.txt mainClass is invalid")

    raw_build = headers["build"]
    if len(raw_build) > len(str(MAX_BUILD)) or _POSITIVE_INTEGER_PATTERN.fullmatch(raw_build) is None:
        raise ReleaseMetadataError("manifest.txt build must be a positive 32-bit decimal integer")
    build = int(raw_build)
    if not 0 < build <= MAX_BUILD:
        raise ReleaseMetadataError("manifest.txt build must be a positive 32-bit decimal integer")

    raw_runtime = headers["runtimeFingerprint"]
    if _RUNTIME_PATTERN.fullmatch(raw_runtime) is None:
        raise ReleaseMetadataError("manifest.txt runtimeFingerprint must be exactly 64 hexadecimal characters")
    runtime = raw_runtime.lower()
    return HotpatchMetadata(build=build, runtime=runtime)


def read_manifest_from_zip(patch_path: PathInput) -> bytes:
    """Read only top-level manifest.txt from a patch ZIP, capped at 256 KiB."""
    try:
        with zipfile.ZipFile(patch_path, "r") as archive:
            matches = [info for info in archive.infolist() if info.filename == MANIFEST_NAME]
            if not matches:
                raise ReleaseMetadataError("Patch ZIP does not contain a top-level manifest.txt entry")
            if len(matches) != 1:
                raise ReleaseMetadataError("Patch ZIP contains more than one manifest.txt entry")
            info = matches[0]
            if info.is_dir():
                raise ReleaseMetadataError("manifest.txt in patch ZIP is not a file")
            if info.file_size > MAX_MANIFEST_BYTES:
                raise ReleaseMetadataError("manifest.txt exceeds the 256 KiB size limit")
            try:
                with archive.open(info, "r") as member:
                    # Never trust the header size alone: cap the decompressed read too.
                    raw = member.read(MAX_MANIFEST_BYTES + 1)
            except Exception:
                raise ReleaseMetadataError("manifest.txt in patch ZIP is corrupt, encrypted, or unsupported") from None
            if len(raw) > MAX_MANIFEST_BYTES:
                raise ReleaseMetadataError("manifest.txt exceeds the 256 KiB size limit")
            return raw
    except ReleaseMetadataError:
        raise
    except FileNotFoundError:
        raise ReleaseMetadataError("Patch ZIP was not found") from None
    except PermissionError:
        raise ReleaseMetadataError("Patch ZIP could not be read due to file permissions") from None
    except (zipfile.BadZipFile, zipfile.LargeZipFile):
        raise ReleaseMetadataError("Patch file is not a valid ZIP archive") from None
    except (OSError, EOFError, RuntimeError, NotImplementedError, ValueError):
        raise ReleaseMetadataError("Patch file is not a valid readable ZIP archive") from None


def format_hotpatch_marker(metadata: HotpatchMetadata) -> str:
    """Return the canonical release metadata comment for validated metadata."""
    return f"<!-- bjtu-win-hotpatch:v1 build={metadata.build} runtime={metadata.runtime} -->"


def render_release_notes(notes: str, metadata: HotpatchMetadata) -> str:
    """Replace earlier v1 markers and append one new marker at the end."""
    if not isinstance(notes, str):
        raise TypeError("release notes must be text")
    notes = notes.lstrip("\ufeff")
    had_marker = _RELEASE_MARKER.search(notes) is not None
    cleaned = _STANDALONE_MARKER_LINE.sub("", notes)
    cleaned = _RELEASE_MARKER.sub("", cleaned)
    if had_marker:
        # Separator whitespace around a removed machine marker is not body.
        body = cleaned.strip(" \t\r\n")
    else:
        # Preserve leading body whitespace and all interior formatting.
        body = cleaned.rstrip(" \t\r\n")
    marker = format_hotpatch_marker(metadata)
    if body:
        return f"{body}\n\n{marker}\n"
    return f"{marker}\n"


def update_release_notes(notes_path: PathInput, patch_path: PathInput, output_path: PathInput) -> HotpatchMetadata:
    """Read inputs, append the patch metadata, and write UTF-8 notes to output."""
    metadata = parse_manifest(read_manifest_from_zip(patch_path))
    try:
        notes_bytes = Path(notes_path).read_bytes()
    except OSError as error:
        raise ReleaseMetadataError("Cannot read release notes: " + (error.strerror or type(error).__name__)) from None
    try:
        notes_text = notes_bytes.decode("utf-8")
    except UnicodeDecodeError:
        raise ReleaseMetadataError("Release notes are not valid UTF-8") from None

    rendered = render_release_notes(notes_text, metadata)
    try:
        Path(output_path).write_bytes(rendered.encode("utf-8"))
    except OSError as error:
        raise ReleaseMetadataError("Cannot write output release notes: " + (error.strerror or type(error).__name__)) from None
    return metadata


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Append validated Windows hotpatch metadata from a patch ZIP to release notes. "
            "Only top-level manifest.txt is read; archive members are never extracted."
        ),
        allow_abbrev=False,
    )
    parser.add_argument("--notes", required=True, metavar="INPUT_MD", help="input release notes (UTF-8)")
    parser.add_argument("--patch", required=True, metavar="PATCH_ZIP", help="hotpatch ZIP containing top-level manifest.txt")
    parser.add_argument("--output", required=True, metavar="OUTPUT_MD", help="output notes path (may equal --notes)")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = _build_parser().parse_args(argv)
    try:
        update_release_notes(args.notes, args.patch, args.output)
    except ReleaseMetadataError as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
