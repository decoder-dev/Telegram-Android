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


class RealGitlinkTest(unittest.TestCase):
    """Use actual sparse/recursive Git checkouts, not mocked status prefixes."""
    def setUp(self):
        import subprocess
        self.subprocess = subprocess
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name).resolve()
        self.test_repo = self.repo("conformance")
        self.required_repo = self.repo("required")
        self.parent_repo = self.repo("parent")
        self.add_link(self.parent_repo, self.test_repo, "tests/test262")
        self.add_link(self.parent_repo, self.required_repo, "deps/required")
        self.git(self.parent_repo, "config", "-f", ".gitmodules", "submodule.tests/test262.update", "none")
        self.git(self.parent_repo, "add", ".gitmodules")
        self.git(self.parent_repo, "commit", "-m", "Pinned test suite update=none")
        quickjs = self.repo("quickjs")
        self.add_link(quickjs, self.test_repo, "test262")
        self.git(quickjs, "config", "-f", ".gitmodules", "submodule.test262.update", "none")
        self.git(quickjs, "add", ".gitmodules")
        self.git(quickjs, "commit", "-m", "Pinned iOS test suite update=none")
        widget = self.repo("widget")
        self.add_link(widget, quickjs, "packages/ios/Sources/CQuickJS/quickjs")
        self.orig = self.repo("origin")
        self.add_link(self.orig, self.parent_repo, "TMessagesProj/jni/twidget/nova-safe")
        self.add_link(self.orig, widget, "TMessagesProj/jni/twidget/widget-sandbox")
        self.git(self.root, "clone", str(self.orig), "checkout")
        self.checkout = self.root / "checkout"
        self.git(self.checkout, "submodule", "update", "--init", "--recursive")
        self.parent = self.checkout / "TMessagesProj/jni/twidget/nova-safe"
        self.required = self.parent / "deps/required"
        self.optional = self.parent / "tests/test262"

    def tearDown(self):
        self.temp.cleanup()

    def git(self, cwd, *args):
        return self.subprocess.check_output(
            ["git", "-c", "protocol.file.allow=always", "-c", "user.name=Fixture",
             "-c", "user.email=fixture@example.invalid", *args], cwd=cwd,
            text=True, stderr=self.subprocess.STDOUT)

    def repo(self, name):
        path = self.root / name
        path.mkdir()
        self.git(path, "init", "-q")
        (path / "source.txt").write_text(name)
        self.git(path, "add", ".")
        self.git(path, "commit", "-m", "Initial")
        return path

    def add_link(self, repo, source, path):
        self.git(repo, "submodule", "add", str(source), path)
        self.git(repo, "commit", "-am", "Pinned submodule")

    def test_exact_optional_skipped_checkout_matches_actual_ci(self):
        from android_rust_cache import verify_native_gitlinks
        status = self.git(self.checkout, "submodule", "status", "--recursive", "--", "TMessagesProj/jni")
        self.assertTrue(any(line.startswith("-") and line.endswith("tests/test262")
                            for line in status.splitlines()), status)
        verified, absent = verify_native_gitlinks(self.checkout)
        self.assertEqual(verified, 4)
        self.assertEqual(absent, (
            "TMessagesProj/jni/twidget/nova-safe/tests/test262",
            "TMessagesProj/jni/twidget/widget-sandbox/packages/ios/Sources/CQuickJS/quickjs/test262",
        ))

    def test_required_absent_rejected(self):
        from android_rust_cache import verify_native_gitlinks
        self.git(self.parent, "submodule", "deinit", "-f", "deps/required")
        with self.assertRaisesRegex(ValueError, "not initialized"):
            verify_native_gitlinks(self.checkout)

    def test_required_wrong_commit_and_dirty_rejected(self):
        from android_rust_cache import verify_native_gitlinks
        (self.required / "source.txt").write_text("changed")
        with self.assertRaisesRegex(ValueError, "dirty"):
            verify_native_gitlinks(self.checkout)
        self.git(self.required, "add", ".")
        self.git(self.required, "commit", "-m", "Different commit")
        with self.assertRaisesRegex(ValueError, "revision mismatch"):
            verify_native_gitlinks(self.checkout)

    def test_optional_initialized_must_be_clean_and_pinned(self):
        from android_rust_cache import verify_native_gitlinks
        self.git(self.parent, "submodule", "update", "--init", "--checkout", "tests/test262")
        self.assertEqual(verify_native_gitlinks(self.checkout), (5, (
            "TMessagesProj/jni/twidget/widget-sandbox/packages/ios/Sources/CQuickJS/quickjs/test262",
        )))
        (self.optional / "untracked.txt").write_text("unexpected")
        with self.assertRaisesRegex(ValueError, "dirty"):
            verify_native_gitlinks(self.checkout)

    def test_optional_requires_pinned_update_none(self):
        from android_rust_cache import pinned_optional_update_none
        self.assertTrue(pinned_optional_update_none(self.parent, Path("tests/test262")))
        self.git(self.parent, "config", "-f", ".gitmodules", "submodule.tests/test262.update", "checkout")
        self.git(self.parent, "add", ".gitmodules")
        self.git(self.parent, "commit", "-m", "No longer optional")
        self.assertFalse(pinned_optional_update_none(self.parent, Path("tests/test262")))
