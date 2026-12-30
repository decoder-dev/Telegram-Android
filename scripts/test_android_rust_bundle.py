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
                             source_record_sha256=bundle.sha(self.folder / "source.txt"), resolver_symbol=True,
                             compiler_cache={"mode": "disabled", "key": "", "fresh_final_archive": True})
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

    def test_compiler_cache_is_not_cached_final_archive(self):
        modes = ({"mode":"hit","key":"d"*64,"fresh_final_archive":True},
                 {"mode":"miss","key":"d"*64,"fresh_final_archive":True})
        for mode in modes:
            self.write_metadata(dict(self.metadata, compiler_cache=mode))
            self.assertIn(bundle.ENGINE_PIN[:12], bundle.validate_files(self.folder, self.abi))
        for invalid in (None, {"mode":"hit","key":"d"*64,"fresh_final_archive":False},
                        {"mode":"hit","key":"bad","fresh_final_archive":True}):
            self.write_metadata(dict(self.metadata, compiler_cache=invalid))
            with self.assertRaises(ValueError):
                bundle.validate_files(self.folder, self.abi)

    def test_github_ci_requires_real_key_and_fresh_archive(self):
        with self.assertRaises(ValueError):
            bundle.validate_files(self.folder, self.abi, require_cache=True)
        for mode in ("hit", "miss"):
            self.write_metadata(dict(self.metadata, compiler_cache={
                "mode": mode, "key": "a" * 64, "fresh_final_archive": True}))
            self.assertTrue(bundle.validate_files(self.folder, self.abi, require_cache=True))

    def test_rejects_missing_archive(self):
        (self.folder / "libtgrust.a").unlink()
        with self.assertRaises(ValueError):
            bundle.validate_files(self.folder, self.abi)



class RustBundleNdkSelectionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.sdk = self.root / "sdk"
        self.pinned = self.sdk / "ndk" / bundle.NDK_VERSION
        self.other = self.root / "runner-default"
        self.make_ndk(self.pinned, f"Pkg.Desc = Android NDK\nPkg.Revision\t=\t{bundle.NDK_VERSION}\n")
        self.make_ndk(self.other, "Pkg.Desc = Android NDK\nPkg.Revision = 29.0.1\n")

    def tearDown(self):
        self.tmp.cleanup()

    @staticmethod
    def make_ndk(ndk, properties):
        nm = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
        nm.parent.mkdir(parents=True, exist_ok=True)
        nm.write_text("#!/bin/sh\nexit 0\n")
        nm.chmod(0o755)
        (ndk / "source.properties").write_text(properties)

    def test_sdk_side_by_side_pin_wins_over_inherited_runner_ndk(self):
        import os
        with patch.dict(os.environ, {
            "ANDROID_SDK_ROOT": str(self.sdk), "ANDROID_HOME": str(self.sdk),
            "ANDROID_NDK_HOME": str(self.other), "ANDROID_NDK_ROOT": str(self.other), "NDK_HOME": str(self.other),
        }, clear=True):
            ndk, nm = bundle.sdk_ndk()
            self.assertEqual(ndk, self.pinned)
            self.assertEqual(nm, self.pinned / "toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm")

    def test_explicit_workflow_path_wins_over_conflicting_sdk_and_ndk(self):
        import os
        with patch.dict(os.environ, {
            "ANDROID_SDK_ROOT": str(self.root / "wrong-sdk"), "ANDROID_NDK_HOME": str(self.other),
        }, clear=True):
            self.assertEqual(bundle.sdk_ndk(self.pinned)[0], self.pinned)
            with self.assertRaisesRegex(ValueError, r"Pkg.Revision=29\.0\.1"):
                bundle.sdk_ndk(self.other)

    def test_missing_or_ambiguous_exact_pin_fails_closed(self):
        import os
        with patch.dict(os.environ, {
            "ANDROID_SDK_ROOT": str(self.sdk), "ANDROID_NDK_HOME": str(self.other),
        }, clear=True):
            props = self.pinned / "source.properties"
            props.write_text(f"Pkg.Revision={bundle.NDK_VERSION}\nPkg.Revision=29.0.1\n")
            with self.assertRaisesRegex(ValueError, "Pkg.Revision="):
                bundle.sdk_ndk()
            props.unlink()
            with self.assertRaisesRegex(ValueError, "not found"):
                bundle.sdk_ndk()

    def test_ci_shell_renders_same_pinned_path_despite_runner_default(self):
        import os
        import re
        import subprocess
        import textwrap
        yaml = (bundle.ROOT / ".github/workflows/android-rust-bundle.yml").read_text()

        def run_block(name):
            section = yaml.split(f"      - name: {name}\n", 1)[1].split("      - name:", 1)[0]
            return textwrap.dedent(section.split("        run: |\n", 1)[1])

        stub = self.root / "bin"
        stub.mkdir()
        for command, capture in (("sdkmanager", "SDK_CAPTURE"), ("python3", "BUILD_CAPTURE")):
            path = stub / command
            path.write_text(f'#!/bin/sh\nprintf "%s\\n" "$@" > "${capture}"\n')
            path.chmod(0o755)
        rustup = stub / "rustup"
        rustup.write_text("#!/bin/sh\nexit 0\n")
        rustup.chmod(0o755)
        sdk_capture = self.root / "sdk-args"
        build_capture = self.root / "build-args"
        env = dict(os.environ, PATH=f"{stub}:{os.environ.get('PATH', '')}",
                   ANDROID_SDK_ROOT=str(self.sdk), ANDROID_NDK_HOME=str(self.other),
                   ANDROID_NDK_ROOT=str(self.other), ABI="x86_64",
                   SDK_CAPTURE=str(sdk_capture), BUILD_CAPTURE=str(build_capture))
        install = run_block("Install pinned Rust and NDK toolchains")
        install = re.sub(r"\$\{\{ matrix\.target \}\}", "x86_64-linux-android", install)
        subprocess.run(["bash", "-e", "-c", install], check=True, env=env)
        subprocess.run(["bash", "-e", "-c", run_block("Build and attest the pinned proxy resolver ABI")],
                       check=True, env=env)
        self.assertEqual(sdk_capture.read_text().splitlines(),
                         [f"--sdk_root={self.sdk}", "--install", f"ndk;{bundle.NDK_VERSION}"])
        actual = build_capture.read_text().splitlines()
        self.assertEqual(actual[actual.index("--ndk") + 1], str(self.pinned))
        self.assertIn("--host-tests", actual)

    def test_ci_uses_same_sdk_root_for_install_and_explicit_pin(self):
        yaml = (bundle.ROOT / ".github/workflows/android-rust-bundle.yml").read_text()
        self.assertIn(f'sdkmanager --sdk_root="$ANDROID_SDK_ROOT" --install \'ndk;{bundle.NDK_VERSION}\'', yaml)
        self.assertIn(f'--ndk "$ANDROID_SDK_ROOT/ndk/{bundle.NDK_VERSION}"', yaml)
        codemagic = (bundle.ROOT / "codemagic.yaml").read_text()
        self.assertIn(f'--ndk "$ANDROID_SDK_ROOT/ndk/{bundle.NDK_VERSION}"', codemagic)


if __name__ == "__main__":
    unittest.main()
