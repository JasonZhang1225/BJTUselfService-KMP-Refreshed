#!/usr/bin/env python3
"""Generate an offline Ed25519 key pair for Windows hotpatch signing.

The default command prints both keys and short configuration guidance to
stdout. It never writes files. The private key is a PKCS#8 v1 wrapper around
a 32-byte Ed25519 seed; the public key is an X.509 SubjectPublicKeyInfo
wrapper around a 32-byte Ed25519 public key. Both values are Base64 encoded.

Only the Python standard library is used. The seed is generated with
secrets.token_bytes(32), and the public key follows RFC 8032 section 5.1.5.
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import secrets
from typing import NamedTuple, Optional, Sequence


SEED_LENGTH = 32
GITHUB_SECRET_NAME = "BJTU_WINDOWS_HOTPATCH_ED25519_PRIVATE_KEY"

# Complete DER prefix for an RFC 8410 Ed25519 PKCS#8 PrivateKeyInfo (48 bytes
# once the 32-byte seed is appended).
PKCS8_ED25519_PREFIX = bytes.fromhex("302e020100300506032b657004220420")

# Complete DER prefix for an RFC 8410 Ed25519 SubjectPublicKeyInfo (44 bytes
# once the 32-byte public key is appended).
SPKI_ED25519_PREFIX = bytes.fromhex("302a300506032b6570032100")

PUBLIC_KEY_LABEL = "Public key (X.509 SPKI, Base64):"
PRIVATE_KEY_LABEL = "Private key (PKCS#8, Base64; keep this secret):"

# Ed25519 uses the twisted Edwards curve -x^2 + y^2 = 1 + d*x^2*y^2 over
# GF(2^255 - 19). These constants come from RFC 8032 section 5.1.
_FIELD_PRIME = 2**255 - 19
_EDWARDS_D = (-121665 * pow(121666, _FIELD_PRIME - 2, _FIELD_PRIME)) % _FIELD_PRIME
_BASE_POINT = (
    15112221349535400772501151409588531511454012693041857206046113283949847762202,
    46316835694926478169428394003475163141307993866256225615783033603165251855960,
)
_IDENTITY = (0, 1)


class KeyPair(NamedTuple):
    """Base64-encoded SPKI public key and PKCS#8 private key."""

    public_key: str
    private_key: str


def _require_bytes(value: bytes, name: str, length: int) -> bytes:
    if not isinstance(value, (bytes, bytearray, memoryview)):
        raise TypeError(f"{name} must be bytes-like, got {type(value).__name__}")
    raw = bytes(value)
    if len(raw) != length:
        raise ValueError(f"{name} must be exactly {length} bytes, got {len(raw)}")
    return raw


def _point_add(first: tuple[int, int], second: tuple[int, int]) -> tuple[int, int]:
    """Add two affine points on Ed25519 using the complete addition formula."""
    x1, y1 = first
    x2, y2 = second
    p = _FIELD_PRIME
    product = (_EDWARDS_D * x1 * x2 * y1 * y2) % p
    x_numerator = (x1 * y2 + y1 * x2) % p
    y_numerator = (y1 * y2 + x1 * x2) % p
    x_denominator = (1 + product) % p
    y_denominator = (1 - product) % p
    x3 = x_numerator * pow(x_denominator, p - 2, p) % p
    y3 = y_numerator * pow(y_denominator, p - 2, p) % p
    return x3, y3


def ed25519_public_key(seed: bytes) -> bytes:
    """Derive the raw 32-byte Ed25519 public key from a 32-byte seed."""
    raw_seed = _require_bytes(seed, "seed", SEED_LENGTH)
    scalar_bytes = bytearray(hashlib.sha512(raw_seed).digest()[:SEED_LENGTH])
    scalar_bytes[0] &= 248       # Clear the three least significant bits.
    scalar_bytes[31] &= 127      # Clear the most significant bit.
    scalar_bytes[31] |= 64       # Set the second most significant bit.
    scalar = int.from_bytes(scalar_bytes, "little")

    # [scalar]B with double-and-add. All arithmetic is modulo _FIELD_PRIME.
    x, y = _IDENTITY
    base_x, base_y = _BASE_POINT
    while scalar:
        if scalar & 1:
            x, y = _point_add((x, y), (base_x, base_y))
        base_x, base_y = _point_add((base_x, base_y), (base_x, base_y))
        scalar >>= 1

    encoded = bytearray(y.to_bytes(SEED_LENGTH, "little"))
    encoded[31] |= (x & 1) << 7
    return bytes(encoded)


def encode_pkcs8_private_key(seed: bytes) -> str:
    """Return the Base64 PKCS#8 private key (DER prefix plus seed)."""
    raw_seed = _require_bytes(seed, "seed", SEED_LENGTH)
    return base64.b64encode(PKCS8_ED25519_PREFIX + raw_seed).decode("ascii")


def encode_spki_public_key(pub: bytes) -> str:
    """Return the Base64 X.509 SPKI public key (DER prefix plus public key)."""
    raw_public_key = _require_bytes(pub, "public key", SEED_LENGTH)
    return base64.b64encode(SPKI_ED25519_PREFIX + raw_public_key).decode("ascii")


def generate_keypair(seed: Optional[bytes] = None) -> KeyPair:
    """Generate an Ed25519 key pair, or encode the pair for a supplied seed."""
    if seed is None:
        seed = secrets.token_bytes(SEED_LENGTH)
    raw_seed = _require_bytes(seed, "seed", SEED_LENGTH)
    public_key = ed25519_public_key(raw_seed)
    return KeyPair(
        public_key=encode_spki_public_key(public_key),
        private_key=encode_pkcs8_private_key(raw_seed),
    )


def _format_default_output(keypair: KeyPair) -> str:
    return "\n".join([
        "Windows incremental hotpatch Ed25519 key pair",
        "",
        "Generated locally. No files were written; stdout is the only output.",
        "",
        PUBLIC_KEY_LABEL,
        keypair.public_key,
        "",
        PRIVATE_KEY_LABEL,
        keypair.private_key,
        "",
        "Configuration",
        f"  1. In GitHub, add an Actions repository secret named {GITHUB_SECRET_NAME}",
        "     and paste the private key above (one line, Base64) as its value.",
        "  2. In multiplatform/windowsApp/src/bootstrapMain/java/.../HotpatchManifestCodec.java,",
        "     replace DEFAULT_PUBLIC_KEY_BASE64 with the public key above and update the matching",
        "     Actions secret at the same time. The committed constant is the production public key;",
        "     never compile a development or test key into a release build.",
        "  3. Keep the private key out of Git, logs, and build artifacts. Re-running",
        "     this script generates a brand-new key pair.",
    ])


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Generate an Ed25519 key pair for Windows hotpatch signing without "
            "writing any files. By default, prints both Base64 keys and setup guidance."
        ),
        allow_abbrev=False,
    )
    output_mode = parser.add_mutually_exclusive_group()
    output_mode.add_argument(
        "--public-only",
        action="store_true",
        help="print only the Base64 X.509 SPKI public key",
    )
    output_mode.add_argument(
        "--json",
        action="store_true",
        help="print a JSON object containing publicKey, privateKey, and githubSecretName",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = _build_parser().parse_args(argv)
    keypair = generate_keypair()

    if args.public_only:
        print(keypair.public_key)
    elif args.json:
        print(json.dumps({
            "publicKey": keypair.public_key,
            "privateKey": keypair.private_key,
            "githubSecretName": GITHUB_SECRET_NAME,
        }, indent=2))
    else:
        print(_format_default_output(keypair))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
