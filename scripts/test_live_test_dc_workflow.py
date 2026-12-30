import json
from pathlib import Path
import re
import tempfile
import unittest
import struct
import zlib
from live_test_dc_evidence import finalize, digest, STAGES, SHOTS, BUILD, LIVE
from test_android_qa_evidence import chunk
PNG=(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',240,400,8,2,0,0,0))+
     chunk(b'IDAT',zlib.compress((b'\x00'+b'\x00'*720)*400))+chunk(b'IEND',b''))

ROOT=Path(__file__).resolve().parents[1]
COMMIT="a"*40


class ManualWorkflowTest(unittest.TestCase):
    def test_manual_only_reviewed_commit_and_sanitized_upload(self):
        content=(ROOT/".github/workflows/android-test-dc.yml").read_text()
        trigger=content.split("\non:",1)[1].split("\npermissions:",1)[0]
        self.assertEqual(re.findall(r"^  ([a-z_]+):",trigger,re.M),["workflow_dispatch"])
        self.assertNotIn("contents: write",content)
        self.assertNotIn("gh release",content)
        self.assertNotIn("logcat",content)
        for required in ('test "$GITHUB_EVENT_NAME" = workflow_dispatch','test "$CONFIRMATION" = TEST-DC-ONLY',
                         'test "$REVIEWED_COMMIT" = "$GITHUB_SHA"','needs: [policy, rust_bundle]',
                         'uses: ./.github/workflows/android-rust-bundle.yml','--abi x86_64',
                         '-Pandroid.injected.build.abi=x86_64',':TMessagesProj_AppStandalone:assembleAfatDebugAndroidTest',
                         'force-avd-creation: true','-wipe-data -no-snapshot','--explicit-test-network-only',
                         'Destroy disposable guest without unlocking its network','rm -rf -- "$avd_home"',
                         'scripts/live_test_dc_evidence.py finalize','trap \'rm -f "$private_log"\' EXIT'):
            self.assertIn(required,content)
        paths=content.split("      - name: Upload sanitized exact-source outcome only",1)[1].split("          if-no-files-found:",1)[0].split("          path: |",1)[1]
        self.assertEqual(set(x.strip().split("/")[-1] for x in paths.splitlines() if x.strip()),{BUILD,LIVE,*SHOTS})
        self.assertNotIn("BANANAGRAM_RELEASE_KEYSTORE",content)

    def fixture(self,root):
        build={"commit":COMMIT,"package":"org.telegram.messenger.web","debug":True,"abi":"x86_64",
               "app_sha256":"b"*64,"test_sha256":"c"*64,"rust_archive_sha256":"d"*64,"rust_manifest_sha256":"e"*64}
        (root/BUILD).write_text(json.dumps(dict(build,unknown_secret="not exported")))
        for n in SHOTS:(root/n).write_bytes(PNG)
        live={"commit":COMMIT,"result":"success","observed_stages":list(STAGES),"expected_stages":list(STAGES),
              "device":{"api":33,"abi":"x86_64","page_size":4096},"app_sha256":build["app_sha256"],
              "test_sha256":build["test_sha256"],"screenshots":{n:digest(root/n) for n in SHOTS},
              "raw_identity":"must not appear"}
        (root/LIVE).write_text(json.dumps(live))

    def test_success_only_exact_eight_stage_source_hash_and_teardown(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root)
            self.assertTrue(finalize(root,COMMIT,True,True))
            clean=json.loads((root/LIVE).read_text())
            self.assertEqual(clean["observed_stages"],list(STAGES))
            self.assertEqual(clean["device"],{"api":33,"abi":"x86_64","page_size":4096})
            self.assertNotIn("raw_identity",clean)
            self.assertNotIn("unknown_secret",json.loads((root/BUILD).read_text()))
        for kind in ("stage","source","hash","png","teardown","action","missing","device"):
            with tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);self.fixture(root)
                path=root/LIVE;live=json.loads(path.read_text())
                if kind=="stage":live["observed_stages"].pop()
                if kind=="source":live["commit"]="f"*40
                if kind=="hash":live["app_sha256"]="f"*64
                if kind=="device":live["device"]["api"]=36
                path.write_text(json.dumps(live))
                if kind=="png":(root/SHOTS[0]).write_bytes(PNG[:-1])
                if kind=="missing":path.unlink()
                self.assertFalse(finalize(root,COMMIT,kind!="teardown",kind!="action"))
                clean=json.loads(path.read_text())
                self.assertEqual(clean["result"],"unavailable_or_failed")
                self.assertNotIn("screenshots",clean)
                self.assertFalse(any((root/n).exists() for n in SHOTS))


if __name__=="__main__":unittest.main()
