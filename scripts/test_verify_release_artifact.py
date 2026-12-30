import importlib.util
import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

spec=importlib.util.spec_from_file_location("verify_release_artifact",Path(__file__).with_name("verify-release-artifact.py"))
mod=importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)

COMMIT="a"*40
VERSION="13.4.6"
CODE=74239
PREVIOUS=74229
BADGING=f"package: name='{mod.PACKAGE}' versionCode='{CODE}' versionName='{VERSION}'\nsdkVersion:'33'\ntargetSdkVersion:'36'\napplication: label='BananaGram' icon='res/icon.xml'\n"
SIGN=f"Verified using v2 scheme (APK Signature Scheme v2): true\nSigner #1 certificate SHA-256 digest: {mod.EXPECTED_SIGNER}\n"


class ReleaseArtifactTest(unittest.TestCase):
    def fixture(self, root):
        apk=root/f"BananaGram-{VERSION}-release.apk"
        with zipfile.ZipFile(apk,"w") as z:z.writestr("AndroidManifest.xml","fixture")
        digest=hashlib.sha256(apk.read_bytes()).hexdigest()
        (root/"SHA256SUMS").write_text(f"{digest}  ./{apk.name}\n")
        (root/"build-info.txt").write_text(
            f"Version: {VERSION}\nCommit: {COMMIT}\nPackage: {mod.PACKAGE}\nVersionCode: {CODE}\nAutomated acceptance tests skipped: false\n")
        return digest

    def invoke(self, root, code=CODE, previous=PREVIOUS):
        return mod.verify(root,Path("/dummy"),COMMIT,VERSION,code,previous)

    def mocked_run(self, *cmd):
        return BADGING if Path(cmd[0]).name=="aapt" else SIGN if Path(cmd[0]).name=="apksigner" else ""

    def test_verification_requires_actual_tools(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(mod,"run",side_effect=self.mocked_run) as tool:
            root=Path(tmp)
            expected=self.fixture(root)
            self.assertEqual(self.invoke(root),expected)
            self.assertEqual(tool.call_count,5)

    def test_rejects_downgrade_skipped_tests_and_tampering(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(mod,"run",side_effect=self.mocked_run):
            root=Path(tmp);self.fixture(root)
            with self.assertRaises(ValueError):self.invoke(root, previous=CODE)
            p=root/"build-info.txt";p.write_text(p.read_text().replace("skipped: false","skipped: true"))
            with self.assertRaises(ValueError):self.invoke(root)
            self.fixture(root);p=root/f"BananaGram-{VERSION}-release.apk";p.write_bytes(p.read_bytes()+b"tamper")
            with self.assertRaises(ValueError):self.invoke(root)

    def test_rejects_wrong_signature(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root)
            def tool(*cmd): return self.mocked_run(*cmd).replace(mod.EXPECTED_SIGNER,"0"*64)
            with patch.object(mod,"run",side_effect=tool), self.assertRaises(ValueError):
                self.invoke(root)


if __name__=="__main__":unittest.main()
