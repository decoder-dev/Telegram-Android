import tempfile
import unittest
from pathlib import Path

from android_rust_cache import directory_size, prune_final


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
            prune_final(cache)
            self.assertTrue(protected.is_file())
            self.assertEqual(directory_size(cache), 0)
