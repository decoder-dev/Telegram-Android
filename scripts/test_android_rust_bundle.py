import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import android_rust_bundle as bundle


class RustBundleEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.folder = Path(self.tmp.name)
        self.abi = "x86_64"
        (self.folder / "libtgrust.a").write_bytes(b"synthetic archive fixture")
        (self.folder / "mtproto_engine.h").write_bytes(b"synthetic header fixture")
        (self.folder / "source.txt").write_text(
            f"{self.abi} rustc={bundle.RUST_VERSION} mtproto-engine={bundle.ENGINE_PIN[:12]}-dirty\n"
        )
        self.expected = {
            "format": 1, "source_commit": "a" * 40, "engine_commit": bundle.ENGINE_PIN,
            "patch_sha256": "b" * 64, "abi": self.abi, "engine_abi": 6,
            "rust_version": bundle.RUST_VERSION, "ndk_version": bundle.NDK_VERSION,
            "header_sha256": bundle.sha(self.folder / "mtproto_engine.h"),
        }
        self.metadata = dict(self.expected, archive_sha256=bundle.sha(self.folder / "libtgrust.a"),
                             source_record_sha256=bundle.sha(self.folder / "source.txt"), resolver_symbol=True)
        self.patch = patch.object(bundle, "expected", return_value=self.expected)
        self.patch.start()
        self.write_metadata(self.metadata)

    def tearDown(self):
        self.patch.stop()
        self.tmp.cleanup()

    def write_metadata(self, value):
        (self.folder / "manifest.json").write_text(json.dumps(value))

    def test_complete_fixture_validates(self):
        self.assertIn(bundle.ENGINE_PIN[:12], bundle.validate_files(self.folder, self.abi))

    def test_rejects_other_source_patch_or_abi(self):
        for key, value in (("source_commit", "c" * 40), ("patch_sha256", "d" * 64),
                           ("engine_abi", 5), ("abi", "arm64-v8a"), ("resolver_symbol", False)):
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.write_metadata(dict(self.metadata, **{key: value}))
                bundle.validate_files(self.folder, self.abi)

    def test_rejects_modified_archive_header_or_source_record(self):
        for name in ("libtgrust.a", "mtproto_engine.h", "source.txt"):
            path = self.folder / name
            before = path.read_bytes()
            with self.subTest(file=name), self.assertRaises(ValueError):
                path.write_bytes(before + b"tampered")
                bundle.validate_files(self.folder, self.abi)
            path.write_bytes(before)

    def test_rejects_missing_archive(self):
        (self.folder / "libtgrust.a").unlink()
        with self.assertRaises(ValueError):
            bundle.validate_files(self.folder, self.abi)


if __name__ == "__main__":
    unittest.main()
