"""Offline exact-manifest and native ZIP attestations; never execute APKs."""
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

from live_test_dc_evidence import (
    PACKAGE, AttestationError, apk_metadata, digest, aapt_dump,
)

TEST_TREE = '''N: android=http://schemas.android.com/apk/res/android
  E: manifest (line=2)
    E: instrumentation (line=8)
      A: android:name(0x01010003)="androidx.test.runner.AndroidJUnitRunner" (Raw: "androidx.test.runner.AndroidJUnitRunner")
      A: android:targetPackage(0x01010021)="org.telegram.messenger.web" (Raw: "org.telegram.messenger.web")
    E: application (line=14)
      A: android:name(0x01010003)="not.the.runner" (Raw: "not.the.runner")
'''


class LiveAttestationTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.apk = Path(self.directory.name) / "test.apk"

    def archive(self, *names):
        with zipfile.ZipFile(self.apk, "w") as archive:
            for name in names:
                archive.writestr(name, b"fixture")

    def check(self, app=False, tree=TEST_TREE, badging=None):
        package = PACKAGE if app else PACKAGE + ".test"
        if badging is None:
            # Real aapt badging need not emit an instrumentation summary.
            badging = f"package: name='{package}'\n" + ("application-debuggable\n" if app else "")
        with patch("live_test_dc_evidence.aapt_dump", side_effect=lambda a, mode, p, *args: badging if mode=="badging" else tree):
            return apk_metadata(self.apk, Path("aapt"), package, app)

    def test_actual_manifest_authority_and_abi(self):
        self.archive("AndroidManifest.xml", "lib/x86_64/libtest.so")
        self.assertEqual(self.check(), digest(self.apk))
        for tree in (TEST_TREE.replace("androidx.test.runner.AndroidJUnitRunner", "fake.runner"),
                     TEST_TREE.replace("org.telegram.messenger.web", "other.package"),
                     TEST_TREE.replace("E: instrumentation", "E: application"),
                     TEST_TREE + TEST_TREE):
            with self.assertRaisesRegex(AttestationError, "^test_manifest$"):
                self.check(tree=tree, badging=f"package: name='{PACKAGE}.test'\ninstrumentation: name='androidx.test.runner.AndroidJUnitRunner' targetPackage='{PACKAGE}'")
        self.archive("AndroidManifest.xml", "lib/arm64-v8a/libtest.so")
        with self.assertRaisesRegex(AttestationError, "^test_zip_abi:native_set$"):
            self.check()

    def test_app_still_requires_debug_exact_native_abi_and_tmessages(self):
        self.archive("AndroidManifest.xml","lib/x86_64/libtmessages.49.so")
        self.assertEqual(self.check(app=True), digest(self.apk))
        with self.assertRaisesRegex(AttestationError,"^app_manifest$"):
            self.check(app=True,badging=f"package: name='{PACKAGE}'\n")
        self.archive("lib/x86_64/libtmessages.49.so","lib/arm64-v8a/libother.so")
        with self.assertRaisesRegex(AttestationError,"^app_zip_abi:native_set$"):
            self.check(app=True)
        self.archive("lib/x86_64/libother.so")
        with self.assertRaisesRegex(AttestationError,"^app_zip_abi:telegram_lib_missing$"):
            self.check(app=True)

    def test_zip_failure_reasons_are_fixed_and_never_include_entry_names(self):
        import warnings
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            self.archive("AndroidManifest.xml", "lib/x86_64/libtmessages.49.so",
                         "lib/x86_64/private-fixture.so", "lib/x86_64/private-fixture.so")
        with self.assertRaisesRegex(AttestationError, "^app_zip_abi:duplicate$"):
            self.check(app=True)
        self.archive("AndroidManifest.xml", "lib/x86_64/libtmessages.49.so")
        # Corrupt the real stored data (without corrupting its central directory).
        with zipfile.ZipFile(self.apk) as archive:
            entry=archive.getinfo("lib/x86_64/libtmessages.49.so")
        data=bytearray(self.apk.read_bytes())
        from struct import unpack_from
        filename_len,extra_len=unpack_from("<HH",data,entry.header_offset+26)
        data[entry.header_offset+30+filename_len+extra_len]^=1
        self.apk.write_bytes(data)
        with self.assertRaisesRegex(AttestationError, "^app_zip_abi:crc_or_read$"):
            self.check(app=True)
        self.archive("AndroidManifest.xml", "lib/x86_64/libtmessages.49.so")
        with patch("live_test_dc_evidence.zipfile.ZipFile.testzip", return_value="private-fixture"):
            with self.assertRaisesRegex(AttestationError, "^app_zip_abi:crc_or_read$"):
                self.check(app=True)
        with patch("live_test_dc_evidence.zipfile.ZipFile.testzip",
                   side_effect=zipfile.BadZipFile("private-fixture")):
            with self.assertRaisesRegex(AttestationError, "^app_zip_abi:crc_or_read$"):
                self.check(app=True)
        self.apk.write_bytes(b"not a ZIP")
        with self.assertRaisesRegex(AttestationError, "^app_zip_abi:zip_open$"):
            self.check(app=True)

    def test_instrumentation_and_app_reject_any_non_x86_64_native_payload(self):
        for abi in ("x86", "armeabi-v7a", "arm64-v8a", "riscv64"):
            with self.subTest(abi=abi):
                self.archive("lib/x86_64/libtmessages.49.so", f"lib/{abi}/libdependency.so")
                with self.assertRaisesRegex(AttestationError, "^app_zip_abi:native_set$"):
                    self.check(app=True)
                with self.assertRaisesRegex(AttestationError, "^test_zip_abi:native_set$"):
                    self.check()
        # Instrumentation may have no native payload, but app must carry Telegram.
        self.archive("AndroidManifest.xml")
        self.assertEqual(self.check(), digest(self.apk))
        with self.assertRaisesRegex(AttestationError, "^app_zip_abi:native_set$"):
            self.check(app=True)

    def test_tool_error_is_fixed_stage_and_stderr_is_discarded(self):
        self.archive("AndroidManifest.xml")
        with patch("live_test_dc_evidence.subprocess.check_output", side_effect=subprocess.CalledProcessError(1,["private"],output="private-output",stderr="private-error")) as call:
            with self.assertRaisesRegex(AttestationError,"^test_manifest$"):
                apk_metadata(self.apk,Path("aapt"),PACKAGE+".test",False)
            self.assertEqual(call.call_args.kwargs["stderr"],subprocess.DEVNULL)
            self.assertEqual(call.call_args.kwargs["timeout"],120)
