#!/usr/bin/env python3
"""macOS desktop app signing, verification, and cross-version DR comparison.

Single source of truth shared by Gradle (FinalizeMacDistributable, FinalizeMacDmg),
verify-apple-release-metadata.sh, and GitHub Actions workflows.

Standard-library only. Never falls back silently from an explicit signing identity
to ad-hoc signing, never uses ``codesign --deep`` for signing, never mutates trust
settings, and never accesses Keychain when running ``adhoc``, ``verify``,
``verify-dmg``, or ``compare-dr``.
"""

from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass
import hashlib
import json
import os
from pathlib import Path
import plistlib
import re
import struct
import subprocess
import sys
import tempfile
from typing import Any, Sequence


DEFAULT_BUNDLE_ID = "team.bjtuss.bjtuselfservice.kmp.macos"
DEFAULT_DISPLAY_NAME = "交大自由行 KMP"
DEFAULT_ENTITLEMENTS_REL = "desktopApp/packaging/macos/entitlements.app.plist"

VALID_MODES = ("adhoc", "self-signed", "apple-development", "developer-id", "identity")
STABLE_MODES = ("self-signed", "apple-development", "developer-id", "identity")
VALID_TIMESTAMPS = ("none", "apple")
REQUIRED_HELPERS = (
    "Contents/Resources/InputSource/libBJTUInputSourceHelper.dylib",
    "Contents/Resources/Calendar/BJTUCalendarHelper",
    "Contents/Resources/VideoFrame/BJTUVideoFrameHelper",
)
NESTED_BUNDLE_SUFFIXES = (
    ".app",
    ".appex",
    ".framework",
    ".xpc",
    ".bundle",
    ".plugin",
    ".jdk",
)
APPLE_ISSUED_PREFIXES = (
    "Apple Development:",
    "Developer ID Application:",
    "Apple Distribution:",
    "Mac Developer:",
    "iPhone Developer:",
    "iPhone Distribution:",
)
FATAL_SELF_SIGNED_CSSM_ERRORS = {
    "CSSMERR_CERT_EXPIRED",
    "CSSMERR_CERT_REVOKED",
    "CSSMERR_TP_CERT_EXPIRED",
    "CSSMERR_TP_CERT_REVOKED",
    "CSSMERR_TP_WRONG_KU",
}

MACHO_MAGICS_SINGLE = {
    b"\xfe\xed\xfa\xce",  # MH_MAGIC (32-bit BE)
    b"\xce\xfa\xed\xfe",  # MH_CIGAM (32-bit LE)
    b"\xfe\xed\xfa\xcf",  # MH_MAGIC_64 (64-bit BE)
    b"\xcf\xfa\xed\xfe",  # MH_CIGAM_64 (64-bit LE)
}
MACHO_MAGICS_FAT = {
    b"\xca\xfe\xba\xbe": 20,  # FAT_MAGIC (struct fat_arch = 20 bytes)
    b"\xca\xfe\xba\xbf": 32,  # FAT_MAGIC_64 (struct fat_arch_64 = 32 bytes)
}

SHA1_HEX_RE = re.compile(r"^[0-9A-Fa-f]{40}$")
IDENTITY_LINE_RE = re.compile(
    r'^\s*\d+\)\s+([0-9A-Fa-f]{40})\s+"((?:\\.|[^"\\])*)"(?:\s+(.*))?$'
)
CODE_DIR_FLAGS_RE = re.compile(r"flags=0x[0-9a-fA-F]+\(([^)]*)\)")
TEAM_ID_RE = re.compile(r"^[A-Z0-9]{10}$")


class SigningError(RuntimeError):
    """Raised when signing configuration, identity resolution, or verification fails."""


@dataclass(frozen=True)
class SigningConfig:
    mode: str
    identity: str | None
    keychain: str | None
    expected_sha1: str | None
    team_id: str | None
    expected_dr: str | None
    hardened_runtime: bool
    timestamp: str
    require_stable: bool
    explicit_mode: bool
    explicit_timestamp: bool = False

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class KeychainIdentity:
    sha1: str
    name: str
    errors: tuple[str, ...]

    @property
    def is_trusted_and_valid(self) -> bool:
        return not self.errors


@dataclass(frozen=True)
class SignatureInfo:
    path: str
    identifier: str | None
    is_adhoc: bool
    authorities: tuple[str, ...]
    team_identifier: str | None
    flags: tuple[str, ...]
    cdhash: str | None
    timestamp: str | None
    signed_time: str | None
    designated_requirement: str | None
    leaf_sha1: str | None
    entitlements: dict[str, Any]

    @property
    def has_hardened_runtime(self) -> bool:
        return "runtime" in self.flags

    def to_dict(self) -> dict[str, Any]:
        return {
            "path": self.path,
            "identifier": self.identifier,
            "is_adhoc": self.is_adhoc,
            "authorities": list(self.authorities),
            "team_identifier": self.team_identifier,
            "flags": list(self.flags),
            "cdhash": self.cdhash,
            "timestamp": self.timestamp,
            "signed_time": self.signed_time,
            "designated_requirement": self.designated_requirement,
            "leaf_sha1": self.leaf_sha1,
            "entitlements": self.entitlements,
        }


def _clean_optional(value: str | None) -> str | None:
    if value is None:
        return None
    stripped = value.strip()
    return stripped if stripped else None


def normalize_sha1(value: str, label: str = "SHA-1 fingerprint") -> str:
    cleaned = re.sub(r"[\s:]+", "", value).upper()
    if not SHA1_HEX_RE.match(cleaned):
        raise SigningError(f"Invalid {label}: expected 40 hex characters, got {value!r}")
    return cleaned


def is_sha1_identity(identity: str) -> bool:
    return bool(SHA1_HEX_RE.match(re.sub(r"[\s:]+", "", identity)))


def parse_bool(value: str, label: str) -> bool:
    lowered = value.strip().lower()
    if lowered in ("1", "true", "yes", "on"):
        return True
    if lowered in ("0", "false", "no", "off"):
        return False
    raise SigningError(f"Invalid boolean for {label}: {value!r} (expected true/false)")


def normalize_requirement(raw: str | None) -> str | None:
    cleaned = _clean_optional(raw)
    if cleaned is None:
        return None
    if cleaned.startswith("designated =>"):
        cleaned = cleaned[len("designated =>"):].strip()
    return " ".join(cleaned.split())


def resolve_config(
    *,
    mode: str | None = None,
    identity: str | None = None,
    keychain: str | None = None,
    expected_sha1: str | None = None,
    team_id: str | None = None,
    expected_dr: str | None = None,
    hardened_runtime: str | None = None,
    timestamp: str | None = None,
    require_stable: str | bool | None = None,
) -> SigningConfig:
    raw_mode = _clean_optional(mode)
    raw_identity = _clean_optional(identity)
    raw_keychain = _clean_optional(keychain)
    raw_sha1 = _clean_optional(expected_sha1)
    raw_team = _clean_optional(team_id)
    raw_dr = normalize_requirement(expected_dr)
    raw_hr = _clean_optional(hardened_runtime)
    raw_ts = _clean_optional(timestamp)

    if isinstance(require_stable, bool):
        must_be_stable = require_stable
    elif _clean_optional(require_stable) is not None:
        must_be_stable = parse_bool(str(require_stable), "require-stable")
    else:
        must_be_stable = False

    explicit_mode = raw_mode is not None
    if raw_mode is not None:
        resolved_mode = raw_mode.lower()
        if resolved_mode not in VALID_MODES:
            raise SigningError(
                f"Invalid macOS signing mode {raw_mode!r}; expected one of: {', '.join(VALID_MODES)}"
            )
    elif raw_identity is not None:
        if raw_identity == "-":
            raise SigningError(
                "Refusing implicit ad-hoc identity '-'. Use BJTU_MACOS_SIGN_MODE=adhoc explicitly "
                "for keyless local/CI builds, or provide a stable signing certificate identity."
            )
        resolved_mode = "identity"
    else:
        resolved_mode = "adhoc"

    if must_be_stable and resolved_mode == "adhoc":
        raise SigningError(
            "Stable signing is required (require-stable=true), so ad-hoc signing is rejected. "
            "Configure BJTU_MACOS_SIGN_MODE (prefer 'self-signed' Scheme D, or 'apple-development' / "
            "'developer-id') and BJTU_MACOS_SIGN_IDENTITY."
        )

    if resolved_mode == "adhoc":
        if raw_identity is not None and raw_identity != "-":
            raise SigningError(
                f"Conflicting signing config: mode=adhoc cannot be combined with identity {raw_identity!r}."
            )
        if raw_sha1 is not None:
            raise SigningError("Conflicting signing config: mode=adhoc cannot be combined with expected-sha1.")
        if raw_team is not None:
            raise SigningError("Conflicting signing config: mode=adhoc cannot be combined with team-id.")
        if raw_dr is not None:
            raise SigningError("Conflicting signing config: mode=adhoc cannot be combined with expected-dr.")
        if raw_keychain is not None:
            raise SigningError("Conflicting signing config: mode=adhoc cannot be combined with keychain.")
        normalized_identity = None
        normalized_sha1 = None
        normalized_team = None
    else:
        if raw_identity is None or raw_identity == "-":
            raise SigningError(
                f"Signing mode {resolved_mode!r} requires an explicit stable identity "
                "(set BJTU_MACOS_SIGN_IDENTITY or -PbjtuMacosSignIdentity). "
                "Silent fallback to ad-hoc signing is forbidden."
            )
        normalized_identity = (
            normalize_sha1(raw_identity, "signing identity SHA-1")
            if is_sha1_identity(raw_identity)
            else raw_identity
        )
        normalized_sha1 = normalize_sha1(raw_sha1) if raw_sha1 is not None else None
        if normalized_sha1 is not None and is_sha1_identity(normalized_identity):
            if normalized_identity != normalized_sha1:
                raise SigningError(
                    f"Identity SHA-1 {normalized_identity} does not match expected-sha1 {normalized_sha1}."
                )
        if raw_team is not None:
            normalized_team = raw_team.upper()
            if not TEAM_ID_RE.match(normalized_team):
                raise SigningError(
                    f"Invalid Apple Team ID {raw_team!r}: expected 10 uppercase alphanumeric characters."
                )
            if resolved_mode == "self-signed":
                raise SigningError(
                    "Conflicting signing config: self-signed (Scheme D) certificates have "
                    "TeamIdentifier=not set and cannot be combined with team-id."
                )
        else:
            normalized_team = None

    resolved_keychain: str | None = None
    if raw_keychain is not None:
        kc_path = Path(raw_keychain).expanduser()
        if not kc_path.is_file():
            raise SigningError(f"Signing keychain file not found: {kc_path}")
        resolved_keychain = str(kc_path.resolve())

    if raw_hr is not None:
        hr_enabled = parse_bool(raw_hr, "hardened-runtime")
    else:
        hr_enabled = resolved_mode != "adhoc"

    if resolved_mode == "developer-id" and not hr_enabled:
        raise SigningError("Developer ID signing requires Hardened Runtime (--options runtime).")

    explicit_timestamp = raw_ts is not None
    if explicit_timestamp:
        resolved_ts = raw_ts.lower()
        if resolved_ts not in VALID_TIMESTAMPS:
            raise SigningError(
                f"Invalid timestamp mode {raw_ts!r}; expected one of: {', '.join(VALID_TIMESTAMPS)}"
            )
    else:
        resolved_ts = "apple" if resolved_mode == "developer-id" else "none"

    if resolved_mode in ("adhoc", "self-signed") and resolved_ts == "apple":
        raise SigningError(
            f"Signing mode {resolved_mode!r} cannot use Apple timestamping (--timestamp); use 'none'."
        )

    return SigningConfig(
        mode=resolved_mode,
        identity=normalized_identity,
        keychain=resolved_keychain,
        expected_sha1=normalized_sha1,
        team_id=normalized_team,
        expected_dr=raw_dr,
        hardened_runtime=hr_enabled,
        timestamp=resolved_ts,
        require_stable=must_be_stable,
        explicit_mode=explicit_mode,
        explicit_timestamp=explicit_timestamp,
    )


def resolve_effective_timestamp(config: SigningConfig, effective_kind: str) -> str:
    """Determine the effective timestamp mode after resolving the certificate kind."""
    if config.explicit_timestamp:
        return config.timestamp
    return "apple" if effective_kind == "developer-id" else "none"


def config_from_args_and_env(args: argparse.Namespace) -> SigningConfig:
    env = os.environ
    return resolve_config(
        mode=args.mode if args.mode is not None else env.get("BJTU_MACOS_SIGN_MODE"),
        identity=args.identity if args.identity is not None else env.get("BJTU_MACOS_SIGN_IDENTITY"),
        keychain=args.keychain if args.keychain is not None else env.get("BJTU_MACOS_SIGN_KEYCHAIN"),
        expected_sha1=(
            args.expected_sha1
            if args.expected_sha1 is not None
            else env.get("BJTU_MACOS_SIGN_EXPECTED_SHA1")
        ),
        team_id=args.team_id if args.team_id is not None else env.get("BJTU_MACOS_SIGN_TEAM_ID"),
        expected_dr=(
            args.expected_dr if args.expected_dr is not None else env.get("BJTU_MACOS_SIGN_EXPECTED_DR")
        ),
        hardened_runtime=(
            args.hardened_runtime
            if args.hardened_runtime is not None
            else env.get("BJTU_MACOS_SIGN_HARDENED_RUNTIME")
        ),
        timestamp=args.timestamp if args.timestamp is not None else env.get("BJTU_MACOS_SIGN_TIMESTAMP"),
        require_stable=(
            args.require_stable
            if args.require_stable is not None
            else env.get("BJTU_MACOS_SIGN_REQUIRE_STABLE")
        ),
    )


def _run(cmd: Sequence[str], *, check: bool = True) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(
        list(cmd),
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if check and result.returncode != 0:
        detail = (result.stderr or "").strip() or (result.stdout or "").strip()
        raise SigningError(
            f"Command failed (exit {result.returncode}): {' '.join(cmd)}\n{detail}"
        )
    return result


def parse_find_identity_output(text: str) -> list[KeychainIdentity]:
    identities: list[KeychainIdentity] = []
    for line in text.splitlines():
        match = IDENTITY_LINE_RE.match(line)
        if not match:
            continue
        sha1 = match.group(1).upper()
        name = match.group(2).replace('\\"', '"').replace("\\\\", "\\")
        trailing = match.group(3) or ""
        errors = tuple(re.findall(r"CSSMERR_[A-Z0-9_]+", trailing))
        # security lists matching identities and then repeats the valid subset.
        entry = KeychainIdentity(sha1=sha1, name=name, errors=errors)
        if entry not in identities:
            identities.append(entry)
    return identities


def classify_identity_name(name: str) -> str:
    if name.startswith("Apple Development:"):
        return "apple-development"
    if name.startswith("Developer ID Application:"):
        return "developer-id"
    if name.startswith(APPLE_ISSUED_PREFIXES):
        return "unsupported-apple"
    return "self-signed"


def validate_identity_for_config(
    config: SigningConfig,
    identities: Sequence[KeychainIdentity],
) -> tuple[KeychainIdentity, str]:
    """Match exactly one identity by 40-hex SHA-1 or exact CN and validate mode invariants."""
    assert config.identity is not None
    if is_sha1_identity(config.identity):
        target_sha1 = config.identity
        matches = [entry for entry in identities if entry.sha1 == target_sha1]
    else:
        matches = [entry for entry in identities if entry.name == config.identity]

    if not matches:
        raise SigningError(
            f"Requested signing identity {config.identity!r} was not found in the searched keychain"
            + (f" ({config.keychain})" if config.keychain else "")
            + ". Refusing to fall back to ad-hoc signing."
        )
    if len(matches) > 1:
        candidates = ", ".join(f"{entry.sha1} ({entry.name})" for entry in matches)
        raise SigningError(
            f"Signing identity {config.identity!r} is ambiguous ({len(matches)} exact matches): "
            f"{candidates}. Pass the 40-hex SHA-1 fingerprint via BJTU_MACOS_SIGN_IDENTITY."
        )

    matched = matches[0]
    if config.expected_sha1 is not None and matched.sha1 != config.expected_sha1:
        raise SigningError(
            f"Matched identity {matched.name!r} has SHA-1 {matched.sha1}, "
            f"which does not match expected-sha1 {config.expected_sha1}."
        )

    effective_kind = classify_identity_name(matched.name)
    if effective_kind == "unsupported-apple":
        raise SigningError(
            f"Identity {matched.name!r} is not a supported macOS desktop signing identity "
            "(expected Scheme D self-signed, Apple Development, or Developer ID Application)."
        )

    if config.mode != "identity" and effective_kind != config.mode:
        raise SigningError(
            f"Signing mode mismatch: requested mode {config.mode!r}, "
            f"but identity {matched.name!r} ({matched.sha1}) is {effective_kind!r}."
        )

    if effective_kind == "self-signed":
        if config.team_id is not None:
            raise SigningError(
                f"Identity {matched.name!r} is self-signed (Scheme D) and has no Apple Team ID, "
                f"so it cannot satisfy expected team-id {config.team_id!r}."
            )
        if config.timestamp == "apple":
            raise SigningError(
                f"Identity {matched.name!r} is self-signed (Scheme D) and cannot use Apple timestamping; "
                "set timestamp=none."
            )
        fatal = sorted(err for err in matched.errors if err in FATAL_SELF_SIGNED_CSSM_ERRORS)
        if fatal:
            raise SigningError(
                f"Self-signed identity {matched.name!r} ({matched.sha1}) is unusable: {', '.join(fatal)}."
            )
        other_errors = sorted(err for err in matched.errors if err != "CSSMERR_TP_NOT_TRUSTED")
        if other_errors:
            raise SigningError(
                f"Self-signed identity {matched.name!r} ({matched.sha1}) reported errors: "
                f"{', '.join(other_errors)}."
            )
        if "CSSMERR_TP_NOT_TRUSTED" in matched.errors:
            print(
                f"WARNING: Self-signed identity {matched.name!r} ({matched.sha1}) is currently "
                "marked CSSMERR_TP_NOT_TRUSTED. Signing proceeds without changing trust settings; "
                "trust/Gatekeeper verification remains separate.",
                file=sys.stderr,
            )
    else:
        if matched.errors:
            raise SigningError(
                f"Apple-issued identity {matched.name!r} ({matched.sha1}) is not valid/trusted: "
                f"{', '.join(matched.errors)}."
            )
        if effective_kind == "developer-id" and not config.hardened_runtime:
            raise SigningError("Developer ID signing requires Hardened Runtime (--options runtime).")

    return matched, effective_kind


def lookup_keychain_identity(config: SigningConfig) -> tuple[KeychainIdentity, str]:
    cmd = ["security", "find-identity", "-p", "codesigning"]
    if config.keychain is not None:
        cmd.append(config.keychain)
    result = _run(cmd, check=True)
    identities = parse_find_identity_output(result.stdout)
    return validate_identity_for_config(config, identities)


def is_macho_file(path: Path) -> bool:
    try:
        if path.is_symlink() or not path.is_file():
            return False
        size = path.stat().st_size
        if size < 4:
            return False
        with path.open("rb") as stream:
            magic = stream.read(4)
            if magic in MACHO_MAGICS_SINGLE:
                return True
            arch_size = MACHO_MAGICS_FAT.get(magic)
            if arch_size is None or size < 8 + arch_size:
                return False
            nfat_raw = stream.read(4)
            if len(nfat_raw) != 4:
                return False
            nfat_arch = struct.unpack(">I", nfat_raw)[0]
            # Java .class files also start with 0xCAFEBABE, followed by minor/major
            # version (e.g., Java 21 = 65). Validating count and slice bounds avoids
            # misclassifying JVM bytecode as a universal Mach-O binary.
            if not (1 <= nfat_arch <= 20):
                return False
            header_end = 8 + nfat_arch * arch_size
            if size < header_end:
                return False
            for _ in range(nfat_arch):
                entry = stream.read(arch_size)
                if len(entry) != arch_size:
                    return False
                if arch_size == 20:
                    _, _, offset, slice_size, _ = struct.unpack(">IIIII", entry)
                else:
                    _, _, offset, slice_size, _, _ = struct.unpack(">IIQQII", entry)
                if offset < header_end or slice_size == 0 or offset + slice_size > size:
                    return False
            return True
    except OSError:
        return False


def _read_info_plist(bundle: Path) -> dict[str, Any]:
    info_path = bundle / "Contents" / "Info.plist"
    if not info_path.is_file():
        raise SigningError(f"Missing Info.plist: {info_path}")
    with info_path.open("rb") as stream:
        data = plistlib.load(stream)
    if not isinstance(data, dict):
        raise SigningError(f"Invalid Info.plist root object: {info_path}")
    return data


def _resolve_nested_bundle_exec(bundle: Path) -> Path | None:
    if bundle.suffix == ".framework":
        stem = bundle.stem
        current_candidate = bundle / "Versions" / "Current" / stem
        if current_candidate.exists():
            return Path(os.path.realpath(current_candidate))
        direct = bundle / stem
        if direct.is_file() and not direct.is_symlink():
            return Path(os.path.realpath(direct))
        return None
    info_path = bundle / "Contents" / "Info.plist"
    if info_path.is_file():
        try:
            with info_path.open("rb") as stream:
                info = plistlib.load(stream)
            exec_name = info.get("CFBundleExecutable")
            if isinstance(exec_name, str) and exec_name:
                exec_path = bundle / "Contents" / "MacOS" / exec_name
                if exec_path.is_file() and not exec_path.is_symlink():
                    return Path(os.path.realpath(exec_path))
        except Exception:
            return None
    return None


def discover_nested_code(app: Path) -> tuple[list[Path], list[Path], Path]:
    """Return (standalone_machos_inside_out, nested_bundles_inside_out, main_executable)."""
    app_resolved = app.resolve()
    info = _read_info_plist(app_resolved)
    exec_name = info.get("CFBundleExecutable")
    if not isinstance(exec_name, str) or not exec_name:
        raise SigningError(f"Info.plist missing CFBundleExecutable in {app_resolved}")
    main_exec = app_resolved / "Contents" / "MacOS" / exec_name
    if not main_exec.is_file() or main_exec.is_symlink():
        raise SigningError(f"Main executable missing or is symlink: {main_exec}")
    main_exec_real = Path(os.path.realpath(main_exec))

    contents_dir = app_resolved / "Contents"
    runtime_bundle = contents_dir / "runtime"
    has_runtime_bundle = (
        runtime_bundle.is_dir()
        and not runtime_bundle.is_symlink()
        and (runtime_bundle / "Contents" / "Info.plist").is_file()
    )

    nested_bundles: list[Path] = []
    bundle_execs: set[Path] = {main_exec_real}
    macho_files: list[Path] = []

    for root_str, dirnames, filenames in os.walk(contents_dir, topdown=True, followlinks=False):
        root_path = Path(root_str)
        # Never descend into symlinks or existing signature metadata directories.
        dirnames[:] = sorted(
            d for d in dirnames if not (root_path / d).is_symlink() and d != "_CodeSignature"
        )
        if root_path != contents_dir:
            is_bundle = root_path.suffix in NESTED_BUNDLE_SUFFIXES or (
                has_runtime_bundle and root_path == runtime_bundle
            )
            if is_bundle:
                nested_bundles.append(root_path)
                bundle_exec = _resolve_nested_bundle_exec(root_path)
                if bundle_exec is not None:
                    bundle_execs.add(bundle_exec)
        for filename in sorted(filenames):
            file_path = root_path / filename
            if file_path.is_symlink():
                continue
            real_path = Path(os.path.realpath(file_path))
            if real_path in bundle_execs:
                continue
            if is_macho_file(file_path):
                macho_files.append(file_path)

    # Filter again in case a nested bundle executable appeared before its bundle directory.
    macho_files = [p for p in macho_files if Path(os.path.realpath(p)) not in bundle_execs]

    def inside_out_key(path: Path) -> tuple[int, str]:
        return (-len(path.relative_to(app_resolved).parts), path.relative_to(app_resolved).as_posix())

    macho_files.sort(key=inside_out_key)
    nested_bundles.sort(key=inside_out_key)
    return macho_files, nested_bundles, main_exec


def _build_codesign_args(
    target: Path,
    sign_identity: str,
    config: SigningConfig,
    *,
    entitlements: Path | None = None,
) -> list[str]:
    cmd = ["codesign", "--force", "--sign", sign_identity]
    if config.keychain is not None:
        cmd.extend(["--keychain", config.keychain])
    if config.hardened_runtime:
        cmd.extend(["--options", "runtime"])
    cmd.append("--timestamp" if config.timestamp == "apple" else "--timestamp=none")
    if entitlements is not None:
        cmd.extend(["--entitlements", str(entitlements)])
    cmd.append(str(target))
    return cmd


def _parse_entitlements_xml(stdout: str) -> dict[str, Any]:
    raw = stdout.strip()
    if not raw:
        return {}
    xml_start = raw.find("<?xml")
    payload = raw[xml_start:] if xml_start >= 0 else raw
    parsed = plistlib.loads(payload.encode("utf-8"))
    if not isinstance(parsed, dict):
        raise SigningError(f"Expected entitlements dictionary plist, got {type(parsed).__name__}")
    return parsed


def _parse_signature_metadata(text: str) -> dict[str, Any]:
    identifier: str | None = None
    is_adhoc = False
    authorities: list[str] = []
    team_identifier: str | None = None
    flags: list[str] = []
    cdhash: str | None = None
    timestamp: str | None = None
    signed_time: str | None = None

    for line in text.splitlines():
        if line.startswith("Identifier="):
            identifier = line.split("=", 1)[1].strip()
        elif line.startswith("Signature="):
            if line.split("=", 1)[1].strip().lower() == "adhoc":
                is_adhoc = True
        elif line.startswith("Authority="):
            authorities.append(line.split("=", 1)[1].strip())
        elif line.startswith("TeamIdentifier="):
            team_identifier = line.split("=", 1)[1].strip()
        elif line.startswith("CodeDirectory "):
            match = CODE_DIR_FLAGS_RE.search(line)
            if match:
                raw_flags = match.group(1).strip()
                if raw_flags and raw_flags != "none":
                    flags = [part.strip() for part in raw_flags.split(",") if part.strip()]
                    if "adhoc" in flags:
                        is_adhoc = True
        elif line.startswith("CDHash="):
            cdhash = line.split("=", 1)[1].strip().lower()
        elif line.startswith("Timestamp="):
            timestamp = line.split("=", 1)[1].strip()
        elif line.startswith("Signed Time="):
            signed_time = line.split("=", 1)[1].strip()

    return {
        "identifier": identifier,
        "is_adhoc": is_adhoc,
        "authorities": tuple(authorities),
        "team_identifier": team_identifier,
        "flags": tuple(flags),
        "cdhash": cdhash,
        "timestamp": timestamp,
        "signed_time": signed_time,
    }


def _extract_leaf_sha1(target: Path) -> str | None:
    with tempfile.TemporaryDirectory(prefix="bjtu-cert-extract-") as tmpdir:
        prefix = Path(tmpdir) / "cert-"
        result = _run(
            ["codesign", "--display", f"--extract-certificates={prefix}", str(target)],
            check=False,
        )
        leaf = Path(f"{prefix}0")
        if result.returncode != 0 or not leaf.is_file():
            return None
        return hashlib.sha1(leaf.read_bytes()).hexdigest().upper()


def inspect_signature(target: Path, *, include_leaf_sha1: bool = True) -> SignatureInfo:
    dv = _run(["codesign", "--display", "--verbose=4", str(target)], check=True)
    meta = _parse_signature_metadata(f"{dv.stderr}\n{dv.stdout}")

    dr_result = _run(["codesign", "--display", "-r-", str(target)], check=False)
    designated: str | None = None
    if dr_result.returncode == 0:
        for line in (dr_result.stdout + "\n" + dr_result.stderr).splitlines():
            if line.strip().startswith("designated =>"):
                designated = normalize_requirement(line.strip())
                break

    ent_result = _run(
        ["codesign", "--display", "--entitlements", "-", "--xml", str(target)],
        check=True,
    )
    entitlements = _parse_entitlements_xml(ent_result.stdout)

    leaf_sha1: str | None = None
    if include_leaf_sha1 and not meta["is_adhoc"]:
        leaf_sha1 = _extract_leaf_sha1(target)

    return SignatureInfo(
        path=str(target),
        identifier=meta["identifier"],
        is_adhoc=meta["is_adhoc"],
        authorities=meta["authorities"],
        team_identifier=meta["team_identifier"],
        flags=meta["flags"],
        cdhash=meta["cdhash"],
        timestamp=meta["timestamp"],
        signed_time=meta["signed_time"],
        designated_requirement=designated,
        leaf_sha1=leaf_sha1,
        entitlements=entitlements,
    )


def _is_cdhash_only_dr(dr: str) -> bool:
    lowered = dr.lower()
    if "cdhash" not in lowered:
        return False
    return "certificate leaf" not in lowered and "anchor apple" not in lowered and "certificate root" not in lowered


def _validate_dr(dr: str | None, bundle_id: str, effective_kind: str) -> None:
    if not dr:
        raise SigningError("Signed app has no Designated Requirement (DR).")
    if _is_cdhash_only_dr(dr):
        raise SigningError(
            f"Designated Requirement is cdhash-only ({dr!r}), which changes on every build "
            "and triggers repeated macOS Keychain authorization prompts across upgrades."
        )
    expected_id_clause = f'identifier "{bundle_id}"'
    if expected_id_clause not in dr:
        raise SigningError(
            f"Designated Requirement {dr!r} does not bind {expected_id_clause}."
        )
    if effective_kind in ("apple-development", "developer-id"):
        if "anchor apple generic" not in dr.lower():
            raise SigningError(
                f"{effective_kind} Designated Requirement must contain 'anchor apple generic'; got {dr!r}."
            )
    elif effective_kind == "self-signed":
        lowered = dr.lower()
        if "certificate leaf" not in lowered and "certificate root" not in lowered and "anchor " not in lowered:
            raise SigningError(
                f"Self-signed (Scheme D) Designated Requirement must anchor to a certificate "
                f"(e.g., certificate leaf = H\"...\"); got {dr!r}."
            )


def _load_expected_entitlements(path: Path) -> dict[str, Any]:
    if not path.is_file():
        raise SigningError(f"Entitlements plist not found: {path}")
    with path.open("rb") as stream:
        data = plistlib.load(stream)
    if not isinstance(data, dict):
        raise SigningError(f"Entitlements plist root must be a dict: {path}")
    return data


def _verify_app_metadata(
    app: Path,
    *,
    expected_bundle_id: str,
    expected_display_name: str | None,
    require_helpers: bool,
) -> dict[str, Any]:
    info = _read_info_plist(app)
    bundle_id = info.get("CFBundleIdentifier")
    if bundle_id != expected_bundle_id:
        raise SigningError(
            f"CFBundleIdentifier mismatch in {app}: expected {expected_bundle_id!r}, got {bundle_id!r}."
        )
    privacy = app / "Contents" / "Resources" / "PrivacyInfo.xcprivacy"
    if not privacy.is_file():
        raise SigningError(f"Missing PrivacyInfo.xcprivacy: {privacy}")

    if expected_display_name is not None:
        for key in ("CFBundleName", "CFBundleDisplayName"):
            actual = info.get(key)
            if actual != expected_display_name:
                raise SigningError(
                    f"Info.plist {key} mismatch in {app}: expected {expected_display_name!r}, got {actual!r}."
                )
        for locale in ("zh-Hans.lproj", "zh_CN.lproj"):
            strings_file = app / "Contents" / "Resources" / locale / "InfoPlist.strings"
            if not strings_file.is_file():
                raise SigningError(f"Missing localized strings file: {strings_file}")
            content = strings_file.read_text(encoding="utf-8")
            for key in ("CFBundleName", "CFBundleDisplayName"):
                expected_line = f'"{key}" = "{expected_display_name}";'
                if expected_line not in content:
                    raise SigningError(
                        f"{strings_file} missing expected entry {expected_line!r}."
                    )

    if require_helpers:
        for rel in REQUIRED_HELPERS:
            helper = app / rel
            if not helper.is_file() or helper.is_symlink():
                raise SigningError(f"Required macOS helper missing or is symlink: {helper}")
    return info


def _validate_against_match_report(
    report_path: Path,
    *,
    effective_kind: str,
    host_sig: SignatureInfo,
    expected_bundle_id: str,
) -> None:
    if not report_path.is_file():
        raise SigningError(f"Signing match report not found: {report_path}")
    try:
        baseline = json.loads(report_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        raise SigningError(f"Invalid signing match report JSON ({report_path}): {error}") from error
    if not isinstance(baseline, dict):
        raise SigningError(f"Expected JSON object in signing match report: {report_path}")

    baseline_bundle_id = baseline.get("bundle_id")
    if baseline_bundle_id is not None and baseline_bundle_id != expected_bundle_id:
        raise SigningError(
            f"Signing match report bundle_id mismatch: expected {baseline_bundle_id!r}, "
            f"got {expected_bundle_id!r}."
        )
    baseline_is_adhoc = baseline.get("is_adhoc")
    if isinstance(baseline_is_adhoc, bool) and baseline_is_adhoc != host_sig.is_adhoc:
        raise SigningError(
            f"Signing match report ad-hoc mode mismatch: report has is_adhoc={baseline_is_adhoc}, "
            f"artifact has is_adhoc={host_sig.is_adhoc}."
        )
    baseline_mode = baseline.get("effective_mode")
    if baseline_mode is not None and baseline_mode != effective_kind:
        raise SigningError(
            f"Signing match report mode mismatch: report has {baseline_mode!r}, "
            f"artifact has {effective_kind!r}."
        )
    if not host_sig.is_adhoc:
        baseline_sha1 = baseline.get("leaf_sha1")
        if not isinstance(baseline_sha1, str) or not baseline_sha1.strip():
            raise SigningError(
                f"Signing match report {report_path} is missing leaf_sha1 for non-ad-hoc signing."
            )
        normalized_baseline_sha1 = normalize_sha1(baseline_sha1, "match-report leaf_sha1")
        if host_sig.leaf_sha1 != normalized_baseline_sha1:
            raise SigningError(
                f"Signed app leaf SHA-1 does not match signing report {report_path}: "
                f"expected {normalized_baseline_sha1}, got {host_sig.leaf_sha1}."
            )
        baseline_dr = normalize_requirement(baseline.get("designated_requirement"))
        if baseline_dr is not None and host_sig.designated_requirement != baseline_dr:
            raise SigningError(
                f"Signed app Designated Requirement does not match signing report {report_path}:\n"
                f"  expected: {baseline_dr}\n"
                f"  actual:   {host_sig.designated_requirement}"
            )
        baseline_team = _clean_optional(baseline.get("team_identifier"))
        if baseline_team is not None and baseline_team != "not set":
            if host_sig.team_identifier != baseline_team:
                raise SigningError(
                    f"Signed app TeamIdentifier does not match signing report {report_path}: "
                    f"expected {baseline_team!r}, got {host_sig.team_identifier!r}."
                )


def _parse_vtool_build_sections(vtool_out: str) -> list[tuple[str | None, str]]:
    header_re = re.compile(r"^.*\(architecture\s+([^)]+)\):\s*$")
    sections: list[tuple[str | None, list[str]]] = []
    current_arch: str | None = None
    current_lines: list[str] = []
    saw_header = False

    for line in vtool_out.splitlines():
        match = header_re.match(line)
        if match:
            if saw_header or current_lines:
                sections.append((current_arch, current_lines))
            saw_header = True
            current_arch = match.group(1).strip()
            current_lines = []
        else:
            current_lines.append(line)

    if saw_header or current_lines:
        sections.append((current_arch, current_lines))

    return [(arch, "\n".join(lines)) for arch, lines in sections if saw_header or "".join(lines).strip()]


def verify_app(
    app: Path,
    config: SigningConfig,
    *,
    entitlements_path: Path,
    expected_bundle_id: str = DEFAULT_BUNDLE_ID,
    expected_display_name: str | None = None,
    require_helpers: bool = False,
    match_report_path: Path | None = None,
    report_path: Path | None = None,
) -> dict[str, Any]:
    app_resolved = app.resolve()
    if not app_resolved.is_dir():
        raise SigningError(f"App bundle not found: {app_resolved}")

    _verify_app_metadata(
        app_resolved,
        expected_bundle_id=expected_bundle_id,
        expected_display_name=expected_display_name,
        require_helpers=require_helpers,
    )
    expected_entitlements = _load_expected_entitlements(entitlements_path)

    _run(["codesign", "--verify", "--deep", "--strict", "--verbose=2", str(app_resolved)], check=True)
    host_sig = inspect_signature(app_resolved, include_leaf_sha1=True)

    if host_sig.identifier != expected_bundle_id:
        raise SigningError(
            f"Signature Identifier mismatch: expected {expected_bundle_id!r}, got {host_sig.identifier!r}."
        )

    if config.mode == "adhoc":
        if not host_sig.is_adhoc:
            raise SigningError(
                f"Expected ad-hoc signature (mode=adhoc), but app is signed with authorities: "
                f"{list(host_sig.authorities)}."
            )
        effective_kind = "adhoc"
        print(
            "WARNING: macOS app is ad-hoc signed. Its Designated Requirement is bound to CDHash, "
            "so macOS Keychain may prompt for authorization again after upgrades, and it is not notarized.",
            file=sys.stderr,
        )
    else:
        if host_sig.is_adhoc:
            raise SigningError(
                f"App is ad-hoc signed, which violates requested signing mode {config.mode!r} "
                f"(identity {config.identity!r})."
            )
        if not host_sig.authorities:
            raise SigningError("Non-ad-hoc signature is missing Authority metadata.")
        leaf_cn = host_sig.authorities[0]
        effective_kind = classify_identity_name(leaf_cn)
        if effective_kind == "unsupported-apple":
            raise SigningError(f"Unsupported Apple signing authority: {leaf_cn!r}.")
        if config.mode != "identity" and effective_kind != config.mode:
            raise SigningError(
                f"Signed app authority mismatch: requested mode {config.mode!r}, "
                f"but artifact was signed with {effective_kind!r} ({leaf_cn!r})."
            )
        if config.identity is not None:
            if is_sha1_identity(config.identity):
                if host_sig.leaf_sha1 != config.identity:
                    raise SigningError(
                        f"Signed app leaf SHA-1 mismatch: expected {config.identity}, got {host_sig.leaf_sha1}."
                    )
            elif leaf_cn != config.identity:
                raise SigningError(
                    f"Signed app leaf CN mismatch: expected {config.identity!r}, got {leaf_cn!r}."
                )
        if config.expected_sha1 is not None and host_sig.leaf_sha1 != config.expected_sha1:
            raise SigningError(
                f"Signed app leaf SHA-1 mismatch: expected {config.expected_sha1}, got {host_sig.leaf_sha1}."
            )
        if effective_kind in ("apple-development", "developer-id"):
            if not host_sig.team_identifier or host_sig.team_identifier == "not set":
                raise SigningError(
                    f"{effective_kind} signature is missing a valid TeamIdentifier."
                )
            if config.team_id is not None and host_sig.team_identifier != config.team_id:
                raise SigningError(
                    f"TeamIdentifier mismatch: expected {config.team_id!r}, got {host_sig.team_identifier!r}."
                )
        elif config.team_id is not None:
            raise SigningError(
                f"Self-signed (Scheme D) signature has no TeamIdentifier and cannot satisfy team-id {config.team_id!r}."
            )
        _validate_dr(host_sig.designated_requirement, expected_bundle_id, effective_kind)

    if effective_kind == "developer-id" and not config.hardened_runtime:
        raise SigningError("Developer ID signing requires Hardened Runtime (--options runtime).")
    if effective_kind == "developer-id" and not host_sig.has_hardened_runtime:
        raise SigningError(
            "Developer ID signed app is missing required Hardened Runtime flag ('runtime')."
        )

    expected_timestamp = resolve_effective_timestamp(config, effective_kind)
    if effective_kind in ("adhoc", "self-signed") and expected_timestamp == "apple":
        raise SigningError(
            f"Signing mode {effective_kind!r} cannot use Apple timestamping (--timestamp); use 'none'."
        )
    if expected_timestamp == "apple" and not host_sig.timestamp:
        signed_time_note = (
            f" (found local Signed Time={host_sig.signed_time!r}, which is not a secure Apple timestamp)"
            if host_sig.signed_time
            else ""
        )
        raise SigningError(
            f"Signed app is missing required Apple secure timestamp (Timestamp=){signed_time_note}."
        )

    if config.hardened_runtime and not host_sig.has_hardened_runtime:
        raise SigningError(
            "Signed app is missing Hardened Runtime flag ('runtime') required by signing config."
        )
    if not config.hardened_runtime and host_sig.has_hardened_runtime:
        raise SigningError(
            "Signed app unexpectedly has Hardened Runtime flag ('runtime') disabled in signing config."
        )

    if config.expected_dr is not None:
        if host_sig.designated_requirement != config.expected_dr:
            raise SigningError(
                f"Designated Requirement mismatch:\n  expected: {config.expected_dr}\n"
                f"  actual:   {host_sig.designated_requirement}"
            )
        _run(["codesign", "--verify", "--strict", f"-R={config.expected_dr}", str(app_resolved)], check=True)

    if match_report_path is not None:
        _validate_against_match_report(
            match_report_path,
            effective_kind=effective_kind,
            host_sig=host_sig,
            expected_bundle_id=expected_bundle_id,
        )

    if host_sig.entitlements != expected_entitlements:
        missing_or_wrong = [
            key
            for key, expected_value in expected_entitlements.items()
            if host_sig.entitlements.get(key) != expected_value
        ]
        extra_keys = sorted(key for key in host_sig.entitlements if key not in expected_entitlements)
        details: list[str] = []
        if missing_or_wrong:
            details.append(
                "missing/mismatched "
                + ", ".join(
                    f"{key!r} (expected {expected_entitlements[key]!r}, got {host_sig.entitlements.get(key)!r})"
                    for key in missing_or_wrong
                )
            )
        if extra_keys:
            details.append("unexpected extra " + ", ".join(repr(key) for key in extra_keys))
        raise SigningError("Main app entitlement mismatch: " + "; ".join(details) + ".")

    macho_files, nested_bundles, _ = discover_nested_code(app_resolved)
    nested_targets = macho_files + nested_bundles
    nested_reports: list[dict[str, Any]] = []
    for nested in nested_targets:
        # Helpers under Contents/Resources are sealed as resources rather than nested code,
        # so verify each discovered target independently before reading its metadata.
        _run(["codesign", "--verify", "--strict", str(nested)], check=True)
        nested_sig = inspect_signature(nested, include_leaf_sha1=(config.mode != "adhoc"))
        if nested_sig.is_adhoc != host_sig.is_adhoc:
            raise SigningError(
                f"Nested code signature mode mismatch at {nested.relative_to(app_resolved)}: "
                f"host adhoc={host_sig.is_adhoc}, nested adhoc={nested_sig.is_adhoc}."
            )
        if not host_sig.is_adhoc:
            if nested_sig.authorities[:1] != host_sig.authorities[:1]:
                raise SigningError(
                    f"Nested code authority mismatch at {nested.relative_to(app_resolved)}: "
                    f"expected {host_sig.authorities[:1]}, got {nested_sig.authorities[:1]}."
                )
            if host_sig.leaf_sha1 and nested_sig.leaf_sha1 != host_sig.leaf_sha1:
                raise SigningError(
                    f"Nested code leaf SHA-1 mismatch at {nested.relative_to(app_resolved)}: "
                    f"expected {host_sig.leaf_sha1}, got {nested_sig.leaf_sha1}."
                )
        if nested_sig.has_hardened_runtime != host_sig.has_hardened_runtime:
            raise SigningError(
                f"Nested code Hardened Runtime mismatch at {nested.relative_to(app_resolved)}: "
                f"expected runtime={host_sig.has_hardened_runtime}, got {nested_sig.has_hardened_runtime}."
            )
        if expected_timestamp == "apple" and not nested_sig.timestamp:
            signed_time_note = (
                f" (found local Signed Time={nested_sig.signed_time!r}, which is not a secure Apple timestamp)"
                if nested_sig.signed_time
                else ""
            )
            raise SigningError(
                f"Nested code {nested.relative_to(app_resolved)} is missing required Apple secure "
                f"timestamp (Timestamp=){signed_time_note}."
            )
        if nested_sig.entitlements:
            unexpected_ent = ", ".join(sorted(nested_sig.entitlements.keys()))
            raise SigningError(
                f"Nested code {nested.relative_to(app_resolved)} unexpectedly carries entitlements: "
                f"{unexpected_ent}."
            )
        nested_reports.append(
            {
                "relative_path": nested.relative_to(app_resolved).as_posix(),
                "identifier": nested_sig.identifier,
                "is_adhoc": nested_sig.is_adhoc,
                "authority": nested_sig.authorities[0] if nested_sig.authorities else None,
                "leaf_sha1": nested_sig.leaf_sha1,
                "hardened_runtime": nested_sig.has_hardened_runtime,
                "timestamp": nested_sig.timestamp,
                "signed_time": nested_sig.signed_time,
                "entitlement_keys": sorted(nested_sig.entitlements.keys()),
            }
        )

    report: dict[str, Any] = {
        "schema_version": 1,
        "app_name": app_resolved.name,
        "bundle_id": expected_bundle_id,
        "configured_mode": config.mode,
        "effective_mode": effective_kind,
        "is_adhoc": host_sig.is_adhoc,
        "authorities": list(host_sig.authorities),
        "leaf_sha1": host_sig.leaf_sha1,
        "team_identifier": host_sig.team_identifier,
        "hardened_runtime": host_sig.has_hardened_runtime,
        "timestamp_mode": expected_timestamp,
        "timestamp": host_sig.timestamp,
        "signed_time": host_sig.signed_time,
        "cdhash": host_sig.cdhash,
        "designated_requirement": host_sig.designated_requirement,
        "entitlements": host_sig.entitlements,
        "nested_verified_count": len(nested_reports),
        "nested_code": nested_reports,
    }

    if report_path is not None:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    return report


def sign_app(
    app: Path,
    config: SigningConfig,
    *,
    entitlements_path: Path,
    expected_bundle_id: str = DEFAULT_BUNDLE_ID,
    expected_display_name: str | None = None,
    require_helpers: bool = False,
    report_path: Path | None = None,
) -> dict[str, Any]:
    app_resolved = app.resolve()
    if not app_resolved.is_dir():
        raise SigningError(f"App bundle not found: {app_resolved}")

    _verify_app_metadata(
        app_resolved,
        expected_bundle_id=expected_bundle_id,
        expected_display_name=expected_display_name,
        require_helpers=require_helpers,
    )
    _load_expected_entitlements(entitlements_path)

    if config.mode == "adhoc":
        sign_target = "-"
        effective_kind = "adhoc"
        print(
            "WARNING: Signing macOS app with ad-hoc identity (-). "
            "No stable certificate was configured; DR is bound to CDHash, "
            "Keychain will re-prompt across versions, and the app is not notarized.",
            file=sys.stderr,
        )
    else:
        matched, effective_kind = lookup_keychain_identity(config)
        # Always pass the exact 40-hex SHA-1 to avoid codesign's substring CN matching.
        sign_target = matched.sha1
        print(
            f"Resolved macOS signing identity: mode={effective_kind} name={matched.name!r} sha1={matched.sha1}"
        )

    effective_timestamp = resolve_effective_timestamp(config, effective_kind)
    effective_config = SigningConfig(
        mode=effective_kind,
        identity=sign_target if effective_kind != "adhoc" else None,
        keychain=config.keychain,
        expected_sha1=config.expected_sha1,
        team_id=config.team_id,
        expected_dr=config.expected_dr,
        hardened_runtime=config.hardened_runtime,
        timestamp=effective_timestamp,
        require_stable=config.require_stable,
        explicit_mode=True,
        explicit_timestamp=config.explicit_timestamp,
    )

    macho_files, nested_bundles, _ = discover_nested_code(app_resolved)
    # Strictly inside-out; never pass --deep during signing and never stamp host
    # JVM entitlements onto nested libraries, helpers, frameworks, or runtime.
    for target in macho_files:
        _run(_build_codesign_args(target, sign_target, effective_config, entitlements=None), check=True)
    for bundle in nested_bundles:
        _run(_build_codesign_args(bundle, sign_target, effective_config, entitlements=None), check=True)

    _run(
        _build_codesign_args(app_resolved, sign_target, effective_config, entitlements=entitlements_path),
        check=True,
    )

    return verify_app(
        app_resolved,
        effective_config,
        entitlements_path=entitlements_path,
        expected_bundle_id=expected_bundle_id,
        expected_display_name=expected_display_name,
        require_helpers=require_helpers,
        report_path=report_path,
    )


def verify_dmg(
    dmg: Path,
    config: SigningConfig,
    *,
    entitlements_path: Path,
    expected_bundle_id: str = DEFAULT_BUNDLE_ID,
    expected_display_name: str | None = None,
    expected_app_name: str | None = None,
    verify_sdk_major: int | None = None,
    require_helpers: bool = True,
    match_report_path: Path | None = None,
    report_path: Path | None = None,
) -> dict[str, Any]:
    dmg_resolved = dmg.resolve()
    if not dmg_resolved.is_file():
        raise SigningError(f"DMG not found: {dmg_resolved}")

    with tempfile.TemporaryDirectory(prefix="bjtu-verify-dmg-") as tmpdir:
        mount_point = Path(tmpdir) / "mnt"
        mount_point.mkdir()
        attached = False
        try:
            _run(
                [
                    "hdiutil",
                    "attach",
                    str(dmg_resolved),
                    "-nobrowse",
                    "-readonly",
                    "-noautoopen",
                    "-mountpoint",
                    str(mount_point),
                ],
                check=True,
            )
            attached = True
            apps = sorted(
                entry
                for entry in mount_point.iterdir()
                if entry.is_dir() and not entry.is_symlink() and entry.name.endswith(".app")
            )
            if len(apps) != 1:
                raise SigningError(
                    f"Expected exactly 1 .app inside {dmg_resolved.name}, found {len(apps)}: "
                    f"{[a.name for a in apps]}"
                )
            app = apps[0]
            if expected_app_name is not None and app.name != expected_app_name:
                raise SigningError(
                    f"Unexpected .app name inside DMG: expected {expected_app_name!r}, got {app.name!r}."
                )
            report = verify_app(
                app,
                config,
                entitlements_path=entitlements_path,
                expected_bundle_id=expected_bundle_id,
                expected_display_name=expected_display_name,
                require_helpers=require_helpers,
                match_report_path=match_report_path,
                report_path=None,
            )
            if verify_sdk_major is not None:
                info = _read_info_plist(app)
                launcher = app / "Contents" / "MacOS" / str(info["CFBundleExecutable"])
                vtool_out = _run(["xcrun", "vtool", "-show-build", str(launcher)], check=True).stdout
                sections = _parse_vtool_build_sections(vtool_out)
                if not sections:
                    raise SigningError(
                        f"Launcher vtool output contained no build sections:\n{vtool_out}"
                    )
                checked_sdk_majors: list[int] = []
                checked_minos: list[str] = []
                checked_archs: list[str] = []
                for arch, section in sections:
                    label = f" (architecture {arch})" if arch else ""
                    sdk_match = re.search(r"^\s*sdk\s+(\d+)\.", section, re.MULTILINE)
                    minos_match = re.search(r"^\s*minos\s+([0-9.]+)", section, re.MULTILINE)
                    if not sdk_match or int(sdk_match.group(1)) != verify_sdk_major:
                        raise SigningError(
                            f"Launcher SDK major mismatch{label} (expected {verify_sdk_major}):\n{vtool_out}"
                        )
                    if not minos_match or minos_match.group(1) != "12.0":
                        raise SigningError(
                            f"Launcher minos mismatch{label} (expected 12.0):\n{vtool_out}"
                        )
                    checked_sdk_majors.append(int(sdk_match.group(1)))
                    checked_minos.append(minos_match.group(1))
                    if arch:
                        checked_archs.append(arch)
                report["launcher_sdk_major"] = checked_sdk_majors[0]
                report["launcher_minos"] = checked_minos[0]
                if checked_archs:
                    report["launcher_architectures"] = checked_archs
            if report_path is not None:
                report_path.parent.mkdir(parents=True, exist_ok=True)
                report_path.write_text(
                    json.dumps(report, ensure_ascii=False, indent=2) + "\n",
                    encoding="utf-8",
                )
            return report
        finally:
            if attached:
                _run(["hdiutil", "detach", str(mount_point), "-force"], check=False)


def compare_reports(before: dict[str, Any], after: dict[str, Any]) -> dict[str, Any]:
    errors: list[str] = []
    if before.get("is_adhoc") or after.get("is_adhoc"):
        errors.append("Ad-hoc builds cannot guarantee Keychain ACL continuity across versions.")
    if before.get("bundle_id") != after.get("bundle_id"):
        errors.append(
            f"Bundle ID changed: {before.get('bundle_id')!r} -> {after.get('bundle_id')!r}."
        )
    before_dr = normalize_requirement(before.get("designated_requirement"))
    after_dr = normalize_requirement(after.get("designated_requirement"))
    if not before_dr or not after_dr:
        errors.append("Missing Designated Requirement in one or both reports.")
    elif _is_cdhash_only_dr(before_dr) or _is_cdhash_only_dr(after_dr):
        errors.append("Designated Requirement is cdhash-only in one or both reports.")
    elif before_dr != after_dr:
        errors.append(
            f"Designated Requirement changed:\n  before: {before_dr}\n  after:  {after_dr}"
        )

    before_mode = before.get("effective_mode")
    after_mode = after.get("effective_mode")
    if before_mode == "self-signed" or after_mode == "self-signed":
        if before.get("leaf_sha1") != after.get("leaf_sha1"):
            errors.append(
                f"Self-signed leaf SHA-1 changed: {before.get('leaf_sha1')!r} -> {after.get('leaf_sha1')!r}."
            )
    elif before_mode in ("apple-development", "developer-id") or after_mode in ("apple-development", "developer-id"):
        if not before.get("team_identifier") or before.get("team_identifier") == "not set":
            errors.append("Missing TeamIdentifier in baseline Apple-issued report.")
        if before.get("team_identifier") != after.get("team_identifier"):
            errors.append(
                f"TeamIdentifier changed: {before.get('team_identifier')!r} -> {after.get('team_identifier')!r}."
            )

    if errors:
        raise SigningError("Cross-version DR comparison FAILED:\n- " + "\n- ".join(errors))

    return {
        "compatible": True,
        "bundle_id": after.get("bundle_id"),
        "designated_requirement": after_dr,
        "before_mode": before_mode,
        "after_mode": after_mode,
        "before_leaf_sha1": before.get("leaf_sha1"),
        "after_leaf_sha1": after.get("leaf_sha1"),
        "before_team_identifier": before.get("team_identifier"),
        "after_team_identifier": after.get("team_identifier"),
        "cdhash_changed": before.get("cdhash") != after.get("cdhash"),
    }


def _load_report_or_inspect(path: Path) -> dict[str, Any]:
    if path.is_file() and path.suffix == ".json":
        data = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(data, dict):
            raise SigningError(f"Expected JSON object in report: {path}")
        return data
    if path.is_dir() and path.name.endswith(".app"):
        info = _read_info_plist(path)
        bundle_id = str(info.get("CFBundleIdentifier") or "")
        sig = inspect_signature(path, include_leaf_sha1=True)
        effective_mode = (
            "adhoc"
            if sig.is_adhoc
            else (classify_identity_name(sig.authorities[0]) if sig.authorities else "unknown")
        )
        return {
            "bundle_id": bundle_id,
            "effective_mode": effective_mode,
            "is_adhoc": sig.is_adhoc,
            "authorities": list(sig.authorities),
            "leaf_sha1": sig.leaf_sha1,
            "team_identifier": sig.team_identifier,
            "cdhash": sig.cdhash,
            "designated_requirement": sig.designated_requirement,
        }
    raise SigningError(f"Expected a .json signing report or .app bundle: {path}")


def _add_config_flags(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--mode", default=None)
    parser.add_argument("--identity", default=None)
    parser.add_argument("--keychain", default=None)
    parser.add_argument("--expected-sha1", default=None)
    parser.add_argument("--team-id", default=None)
    parser.add_argument("--expected-dr", default=None)
    parser.add_argument("--hardened-runtime", default=None)
    parser.add_argument("--timestamp", default=None)
    parser.add_argument("--require-stable", default=None)


def _default_entitlements() -> Path:
    return Path(__file__).resolve().parents[1] / DEFAULT_ENTITLEMENTS_REL


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    resolve_parser = subparsers.add_parser("resolve", help="Validate and print resolved signing config JSON.")
    _add_config_flags(resolve_parser)

    for cmd_name, help_text in (
        ("sign", "Sign a macOS .app bundle inside-out and verify the result."),
        ("verify", "Verify a signed macOS .app bundle without mutating it."),
    ):
        sub = subparsers.add_parser(cmd_name, help=help_text)
        sub.add_argument("--app", type=Path, required=True)
        sub.add_argument("--entitlements", type=Path, default=_default_entitlements())
        sub.add_argument("--expected-bundle-id", default=DEFAULT_BUNDLE_ID)
        sub.add_argument("--expected-display-name", default=None)
        sub.add_argument("--require-helpers", action="store_true")
        if cmd_name == "verify":
            sub.add_argument(
                "--match-report",
                type=Path,
                default=None,
                help="Require verified identity/leaf SHA-1/DR to match a signing report JSON.",
            )
        sub.add_argument("--report-json", type=Path, default=None)
        _add_config_flags(sub)

    dmg_parser = subparsers.add_parser("verify-dmg", help="Read-only mount a DMG and verify its .app signature.")
    dmg_parser.add_argument("--dmg", type=Path, required=True)
    dmg_parser.add_argument("--entitlements", type=Path, default=_default_entitlements())
    dmg_parser.add_argument("--expected-bundle-id", default=DEFAULT_BUNDLE_ID)
    dmg_parser.add_argument("--expected-display-name", default=DEFAULT_DISPLAY_NAME)
    dmg_parser.add_argument("--expected-app-name", default=f"{DEFAULT_DISPLAY_NAME}.app")
    dmg_parser.add_argument("--verify-sdk-major", type=int, default=None)
    dmg_parser.add_argument("--no-require-helpers", action="store_true")
    dmg_parser.add_argument(
        "--match-report",
        type=Path,
        default=None,
        help="Require verified identity/leaf SHA-1/DR to match a signing report JSON.",
    )
    dmg_parser.add_argument("--report-json", type=Path, default=None)
    _add_config_flags(dmg_parser)

    cmp_parser = subparsers.add_parser(
        "compare-dr",
        help="Verify cross-version Keychain ACL DR compatibility between two reports or .app bundles.",
    )
    cmp_parser.add_argument("before", type=Path)
    cmp_parser.add_argument("after", type=Path)
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "resolve":
            config = config_from_args_and_env(args)
            print(json.dumps(config.to_dict(), ensure_ascii=False, indent=2))
            return 0
        if args.command == "sign":
            config = config_from_args_and_env(args)
            report = sign_app(
                args.app,
                config,
                entitlements_path=args.entitlements,
                expected_bundle_id=args.expected_bundle_id,
                expected_display_name=args.expected_display_name,
                require_helpers=args.require_helpers,
                report_path=args.report_json,
            )
            print(
                f"macOS signing & verification passed: mode={report['effective_mode']} "
                f"bundle_id={report['bundle_id']} nested={report['nested_verified_count']} "
                f"dr={report['designated_requirement']}"
            )
            return 0
        if args.command == "verify":
            config = config_from_args_and_env(args)
            report = verify_app(
                args.app,
                config,
                entitlements_path=args.entitlements,
                expected_bundle_id=args.expected_bundle_id,
                expected_display_name=args.expected_display_name,
                require_helpers=args.require_helpers,
                match_report_path=args.match_report,
                report_path=args.report_json,
            )
            print(
                f"macOS signature verification passed: mode={report['effective_mode']} "
                f"bundle_id={report['bundle_id']} nested={report['nested_verified_count']} "
                f"dr={report['designated_requirement']}"
            )
            return 0
        if args.command == "verify-dmg":
            config = config_from_args_and_env(args)
            report = verify_dmg(
                args.dmg,
                config,
                entitlements_path=args.entitlements,
                expected_bundle_id=args.expected_bundle_id,
                expected_display_name=args.expected_display_name,
                expected_app_name=args.expected_app_name,
                verify_sdk_major=args.verify_sdk_major,
                require_helpers=not args.no_require_helpers,
                match_report_path=args.match_report,
                report_path=args.report_json,
            )
            print(
                f"macOS DMG signature verification passed: app={report['app_name']} "
                f"mode={report['effective_mode']} bundle_id={report['bundle_id']} "
                f"nested={report['nested_verified_count']} dr={report['designated_requirement']}"
            )
            return 0
        if args.command == "compare-dr":
            result = compare_reports(
                _load_report_or_inspect(args.before),
                _load_report_or_inspect(args.after),
            )
            print(json.dumps(result, ensure_ascii=False, indent=2))
            return 0
        raise SigningError(f"Unknown command: {args.command}")
    except SigningError as error:
        print(f"error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
