"""Tests for the offline Windows hotpatch Ed25519 key generator."""

import base64
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


SCRIPT_PATH = Path(__file__).resolve().parents[1] / "generate-windows-hotpatch-keys.py"
_MODULE_NAME = "generate_windows_hotpatch_keys"
_SPEC = importlib.util.spec_from_file_location(_MODULE_NAME, SCRIPT_PATH)
if _SPEC is None or _SPEC.loader is None:
    raise RuntimeError(f"Cannot load {SCRIPT_PATH}")
keys = importlib.util.module_from_spec(_SPEC)
sys.modules[_MODULE_NAME] = keys
_SPEC.loader.exec_module(keys)


# Public RFC 8032 section 7.1 TEST 1, TEST 2, and TEST 3 vectors.
# These are published test values, not keys for any real deployment.
RFC8032_VECTORS = [
    (
        "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60",
        "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
    ),
    (
        "4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb",
        "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
    ),
    (
        "c5aa8df43f9f837bedb7442f31dcb7b166d38535076f094b85ce3a2e0b4458f7",
        "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025",
    ),
]
PKCS8_PREFIX_HEX = "302e020100300506032b657004220420"
SPKI_PREFIX_HEX = "302a300506032b6570032100"


class Ed25519KeyGeneratorTests(unittest.TestCase):
    def seed_from_private(self, encoded):
        der = base64.b64decode(encoded, validate=True)
        prefix = bytes.fromhex(PKCS8_PREFIX_HEX)
        self.assertEqual(len(der), len(prefix) + 32)
        self.assertEqual(der[:len(prefix)], prefix)
        return der[len(prefix):]

    def test_rfc8032_seed_to_public_key_vectors_1_2_and_3(self):
        for number, (seed_hex, public_hex) in enumerate(RFC8032_VECTORS, start=1):
            with self.subTest(vector=number):
                public_key = keys.ed25519_public_key(bytes.fromhex(seed_hex))
                self.assertIsInstance(public_key, bytes)
                self.assertEqual(len(public_key), 32)
                self.assertEqual(public_key.hex(), public_hex)

    def test_pkcs8_private_key_has_expected_header_length_and_seed(self):
        for number, (seed_hex, _) in enumerate(RFC8032_VECTORS, start=1):
            with self.subTest(vector=number):
                seed = bytes.fromhex(seed_hex)
                encoded = keys.encode_pkcs8_private_key(seed)
                self.assertIsInstance(encoded, str)
                der = base64.b64decode(encoded, validate=True)
                self.assertEqual(len(der), 48)
                self.assertEqual(der[:2], bytes([0x30, len(der) - 2]))
                self.assertEqual(der[:16], bytes.fromhex(PKCS8_PREFIX_HEX))
                self.assertEqual(der[16:], seed)

    def test_spki_public_key_has_expected_header_length_and_public_bytes(self):
        for number, (seed_hex, public_hex) in enumerate(RFC8032_VECTORS, start=1):
            with self.subTest(vector=number):
                public_key = bytes.fromhex(public_hex)
                encoded = keys.encode_spki_public_key(public_key)
                self.assertIsInstance(encoded, str)
                der = base64.b64decode(encoded, validate=True)
                self.assertEqual(len(der), 44)
                self.assertEqual(der[:2], bytes([0x30, len(der) - 2]))
                self.assertEqual(der[:12], bytes.fromhex(SPKI_PREFIX_HEX))
                self.assertEqual(der[12:], public_key)
                self.assertEqual(keys.ed25519_public_key(bytes.fromhex(seed_hex)), public_key)

    def test_same_seed_always_produces_the_same_keypair(self):
        seed = bytes.fromhex(RFC8032_VECTORS[0][0])
        first = keys.generate_keypair(seed)
        second = keys.generate_keypair(seed)
        self.assertEqual(first, second)
        self.assertEqual(first.public_key, keys.encode_spki_public_key(keys.ed25519_public_key(seed)))
        self.assertEqual(first.private_key, keys.encode_pkcs8_private_key(seed))
        self.assertEqual(self.seed_from_private(first.private_key), seed)

    def test_two_random_keypairs_are_different_and_internally_consistent(self):
        first = keys.generate_keypair()
        second = keys.generate_keypair()
        self.assertNotEqual(first.private_key, second.private_key)
        self.assertNotEqual(first.public_key, second.public_key)
        for keypair in (first, second):
            seed = self.seed_from_private(keypair.private_key)
            self.assertEqual(len(seed), 32)
            self.assertEqual(
                keypair.public_key,
                keys.encode_spki_public_key(keys.ed25519_public_key(seed)),
            )

    def test_generate_without_seed_uses_32_bytes_from_secrets(self):
        fake_seed = bytes(range(32))
        with patch.object(keys.secrets, "token_bytes", return_value=fake_seed) as token_bytes:
            keypair = keys.generate_keypair()
        token_bytes.assert_called_once_with(32)
        self.assertEqual(keypair.private_key, keys.encode_pkcs8_private_key(fake_seed))
        self.assertEqual(
            keypair.public_key,
            keys.encode_spki_public_key(keys.ed25519_public_key(fake_seed)),
        )

    def test_wrong_lengths_and_non_byte_inputs_are_rejected(self):
        functions = (
            keys.ed25519_public_key,
            keys.encode_pkcs8_private_key,
            keys.encode_spki_public_key,
        )
        for function in functions:
            with self.subTest(function=function.__name__):
                for invalid in (b"", bytes(31), bytes(33)):
                    with self.assertRaises(ValueError):
                        function(invalid)
                with self.assertRaises(TypeError):
                    function("00" * 32)
        with self.assertRaises(ValueError):
            keys.generate_keypair(bytes(31))


class GenerateKeysCliTests(unittest.TestCase):
    def run_cli(self, workdir, *args):
        env = os.environ.copy()
        env["PYTHONDONTWRITEBYTECODE"] = "1"
        return subprocess.run(
            [sys.executable, str(SCRIPT_PATH), *args],
            cwd=workdir,
            env=env,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="strict",
            timeout=30,
            check=False,
        )

    def test_default_output_contains_both_parseable_keys_guidance_and_no_files(self):
        with tempfile.TemporaryDirectory() as workdir:
            result = self.run_cli(workdir)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stderr, "")
            self.assertEqual(os.listdir(workdir), [])

            lines = result.stdout.splitlines()
            self.assertEqual(lines.count(keys.PUBLIC_KEY_LABEL), 1)
            self.assertEqual(lines.count(keys.PRIVATE_KEY_LABEL), 1)
            public_index = lines.index(keys.PUBLIC_KEY_LABEL)
            private_index = lines.index(keys.PRIVATE_KEY_LABEL)
            public_encoded = lines[public_index + 1].strip()
            private_encoded = lines[private_index + 1].strip()

            seed = self.seed_from_private_for_cli(private_encoded)
            self.assertEqual(
                public_encoded,
                keys.encode_spki_public_key(keys.ed25519_public_key(seed)),
            )
            public_der = base64.b64decode(public_encoded, validate=True)
            self.assertEqual(len(public_der), 44)
            self.assertEqual(public_der[:12], bytes.fromhex(SPKI_PREFIX_HEX))

            self.assertEqual(result.stdout.count(keys.GITHUB_SECRET_NAME), 1)
            self.assertIn("GitHub", result.stdout)
            self.assertIn("Configuration", result.stdout)
            self.assertEqual(os.listdir(workdir), [])

    def seed_from_private_for_cli(self, encoded):
        der = base64.b64decode(encoded, validate=True)
        prefix = bytes.fromhex(PKCS8_PREFIX_HEX)
        if len(der) != 48 or der[:16] != prefix:
            self.fail("CLI private key is not a 48-byte Ed25519 PKCS#8 DER value")
        return der[16:]

    def test_json_output_contains_both_parseable_keys_and_guidance_metadata(self):
        with tempfile.TemporaryDirectory() as workdir:
            result = self.run_cli(workdir, "--json")
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stderr, "")
            self.assertEqual(os.listdir(workdir), [])

            payload = json.loads(result.stdout)
            self.assertEqual(
                set(payload),
                {"publicKey", "privateKey", "githubSecretName"},
            )
            self.assertEqual(payload["githubSecretName"], keys.GITHUB_SECRET_NAME)
            seed = self.seed_from_private_for_cli(payload["privateKey"])
            self.assertEqual(
                payload["publicKey"],
                keys.encode_spki_public_key(keys.ed25519_public_key(seed)),
            )
            self.assertEqual(os.listdir(workdir), [])

    def test_public_only_output_is_one_parseable_key_without_private_material(self):
        with tempfile.TemporaryDirectory() as workdir:
            result = self.run_cli(workdir, "--public-only")
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stderr, "")
            self.assertEqual(os.listdir(workdir), [])

            lines = result.stdout.splitlines()
            self.assertEqual(len(lines), 1)
            der = base64.b64decode(lines[0], validate=True)
            self.assertEqual(len(der), 44)
            self.assertEqual(der[:12], bytes.fromhex(SPKI_PREFIX_HEX))
            self.assertNotIn(keys.GITHUB_SECRET_NAME, result.stdout)
            self.assertNotIn("Private key", result.stdout)
            self.assertEqual(os.listdir(workdir), [])


if __name__ == "__main__":
    unittest.main()
