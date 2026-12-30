import tempfile
import unittest
from pathlib import Path

from android_rust_cache import directory_size, prune_final
from android_rust_bundle import prepare_compiler_target


class CompilerCacheTest(unittest.TestCase):
    def test_excludes_final_archive_and_prelink_without_removing_dependency(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            release = root / "x86_64-linux-android/release"
            deps = release / "deps"
            deps.mkdir(parents=True)
            final = [release / "libtgrust.a", release / "tgrust.o",
                     deps / "libtgrust-012345.a"]
            dep = deps / "libcrypto-a.rlib"
            for p in final + [dep]:
                p.write_bytes(b"1234")
            self.assertEqual(directory_size(root), 16)
            prune_final(root)
            self.assertTrue(dep.exists())
            self.assertTrue(all(not p.exists() for p in final))
            self.assertEqual(directory_size(root), 4)

    def test_cache_does_not_follow_symlinked_directory(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            cache = root / "cache"
            cache.mkdir()
            private = root / "private"
            private.mkdir()
            protected = private / "libtgrust.a"
            protected.write_bytes(b"should not be touched")
            (cache / "external").symlink_to(private, target_is_directory=True)
            with self.assertRaises(ValueError):
                prune_final(cache)
            self.assertTrue(protected.is_file())
            self.assertEqual(directory_size(cache), 0)
            self.assertFalse(prepare_compiler_target(cache, True))
            self.assertFalse(cache.exists())
            self.assertTrue(protected.is_file())

    def test_restore_gap_is_closed_even_when_cache_contains_final(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d).resolve() / "target"
            root.mkdir()
            for name in ("libtgrust.a", "libtgrust-hash.a", "tgrust.o"):
                (root / name).write_bytes(b"cached final output")
            (root / "dependency.rlib").write_bytes(b"intermediate")
            self.assertTrue(prepare_compiler_target(root, True))
            self.assertEqual([p.name for p in root.iterdir()], ["dependency.rlib"])

    def test_cold_invalid_target_fails_without_deletion(self):
        with tempfile.TemporaryDirectory() as d:
            target = Path(d).resolve() / "target"
            outside = Path(d).resolve() / "outside"
            outside.mkdir()
            target.symlink_to(outside, target_is_directory=True)
            with self.assertRaises(ValueError):
                prepare_compiler_target(target, False)
            self.assertTrue(target.is_symlink())
