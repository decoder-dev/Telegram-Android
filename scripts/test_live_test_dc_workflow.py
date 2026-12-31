import json
from pathlib import Path
import re
import tempfile
import unittest
import struct
import zlib
import subprocess
import os
import textwrap
from unittest.mock import patch
from live_test_dc_publish import verify, fallback, MARKER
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
        self.assertEqual(re.findall(r"^  ([a-z_]+):",trigger,re.M),["workflow_dispatch","workflow_call"])
        self.assertNotIn("contents: write",content)
        self.assertIn("-gpu lavapipe -wipe-data",content)
        self.assertNotIn("cache: gradle",content)
        self.assertNotIn("gh release",content)
        self.assertNotIn("logcat",content)
        for required in ('test "$GITHUB_EVENT_NAME" = workflow_dispatch','test "$CONFIRMATION" = TEST-DC-ONLY',
                         'test "$REVIEWED_COMMIT" = "$GITHUB_SHA"','needs: [policy, rust_bundle]',
                         'uses: ./.github/workflows/android-rust-bundle.yml','--abi x86_64',
                         '-Pandroid.injected.build.abi=x86_64',':TMessagesProj_AppStandalone:assembleAfatDebugAndroidTest',
                         'force-avd-creation: true','emulator-port: 5554','-wipe-data -no-snapshot','--explicit-test-network-only',
                         'Destroy disposable guest without unlocking its network','python3 scripts/live_test_dc_destroy.py preflight',
                         'export ANDROID_AVD_HOME="$HOME/.android/avd"',
                         'scripts/live_test_dc_evidence.py finalize','trap \'rm -f "$private_log"\' EXIT'):
            self.assertIn(required,content)
        paths=content.split("      - name: Upload sanitized exact-source outcome only",1)[1].split("          if-no-files-found:",1)[0].split("          path: |",1)[1]
        self.assertEqual(set(x.strip().split("/")[-1] for x in paths.splitlines() if x.strip()),{BUILD,LIVE,MARKER,*SHOTS})
        self.assertNotIn("BANANAGRAM_RELEASE_KEYSTORE",content)
        self.assertIn("if: always() && steps.publish_marker.outcome == 'success'",content)
        self.assertIn("--expect-success",content)
        self.assertNotIn("cp build/test-dc",content)

    def test_live_only_uses_explicit_x86_64_packaging_and_release_stays_fat(self):
        live=(ROOT/".github/workflows/android-test-dc.yml").read_text()
        app_gradle=(ROOT/"TMessagesProj_AppStandalone/build.gradle").read_text()
        self.assertIn("-Pandroid.injected.build.abi=x86_64 -PbananaLiveTestX86_64=true",live)
        self.assertIn("providers.gradleProperty('bananaLiveTestX86_64').orNull",app_gradle)
        self.assertIn("def bananaLiveTestX86Only = bananaLiveTestX86Value == 'true'",app_gradle)
        self.assertRegex(app_gradle,r'(?s)if \(bananaLiveTestX86Only\) \{\s*abiFilters "x86_64"\s*\} else \{\s*abiFilters "armeabi-v7a", "arm64-v8a", "x86", "x86_64"')
        self.assertNotIn('excludes += ["**/armeabi-v7a/**"',app_gradle)
        self.assertNotIn("androidComponents.beforeVariants",app_gradle)
        guard=app_gradle.split("if (bananaLiveTestX86Only) {",1)[1].split("\nrepositories {",1)[0]
        allowed=re.findall(r"'(:TMessagesProj[^']+)'",guard)
        self.assertEqual(set(allowed),{":TMessagesProj:verifyBananaReleaseCredentials",
                                       ":TMessagesProj_AppStandalone:assembleAfatDebug",
                                       ":TMessagesProj_AppStandalone:assembleAfatDebugAndroidTest"})
        self.assertEqual(len(allowed),3)
        self.assertIn("gradle.startParameter.taskNames",guard)
        self.assertIn("requested.size() != allowed.size() || requested.toSet() != allowed",guard)
        self.assertIn("TEST_DC_X86_64_REQUIRES_EXACT_DEBUG_TASKS",guard)
        self.assertIn('python3 scripts/live_test_dc_build_failure.py "$private_log"',live)
        failure_body=live.split('scripts/live_test_dc_build_failure.py "$private_log"',1)[1].split("          fi",1)[0]
        self.assertIn("exit 1",failure_body)
        self.assertNotIn('cat "$private_log"',live)
        for other in (ROOT/".github/workflows/android.yml",ROOT/".github/workflows/release.yml",ROOT/"codemagic.yaml"):
            self.assertNotIn("bananaLiveTestX86_64",other.read_text())

    def test_existing_default_workflow_route_only_explicit_reviewed_token(self):
        caller=(ROOT/".github/workflows/android.yml").read_text()
        block=caller.split("  live_test_dc:",1)[1].split("  rust_bundle:",1)[0]
        self.assertIn("github.event_name == 'workflow_dispatch' && startsWith(inputs.diagnostic_run, 'TEST-DC-ONLY')",block)
        self.assertIn("dispatch_token: ${{ inputs.diagnostic_run }}",block)
        self.assertIn("reviewed_commit: ${{ github.sha }}",block)
        self.assertEqual(set(re.findall(r"secrets\.([A-Z_]+)",block)),{"TELEGRAM_API_ID","TELEGRAM_API_HASH"})
        self.assertNotIn("secrets: inherit",block)
        self.assertEqual(caller.count("inputs.diagnostic_run != '' && !startsWith(inputs.diagnostic_run, 'TEST-DC-ONLY')"),2)
        self.assertEqual(caller.count("if: inputs.diagnostic_run == ''"),3)
        self.assertIn("cancel-in-progress: ${{ !startsWith(inputs.diagnostic_run, 'TEST-DC-ONLY') }}",caller)
        def route(event, value):
            reserved=value.upper().startswith("TEST-DC-ONLY")
            return (not value, event=="workflow_dispatch" and reserved,
                    event=="workflow_dispatch" and bool(value) and not reserved)
        for event,token,expected in (
            ("push","",(True,False,False)),("pull_request","",(True,False,False)),
            ("workflow_dispatch","",(True,False,False)),("workflow_dispatch","123456",(False,False,True)),
            ("workflow_dispatch","TEST-DC-ONLY:"+COMMIT,(False,True,False)),
            ("workflow_dispatch","TEST-DC-ONLY",(False,True,False)),
            ("workflow_dispatch","test-dc-only:bad",(False,True,False)),
            ("push","TEST-DC-ONLY:"+COMMIT,(False,False,False))):
            self.assertEqual(route(event,token),expected)

        live=(ROOT/".github/workflows/android-test-dc.yml").read_text()
        script=textwrap.dedent(live.split("        run: |",1)[1].split("\n  rust_bundle:",1)[0])
        base=dict(os.environ,GITHUB_EVENT_NAME="workflow_dispatch",CONFIRMATION="TEST-DC-ONLY",
                  REVIEWED_COMMIT=COMMIT,GITHUB_SHA=COMMIT,
                  CALLER_WORKFLOW_REF="decoder-dev/Telegram-Android/.github/workflows/android.yml@refs/heads/qa",
                  DISPATCH_TOKEN="TEST-DC-ONLY:"+COMMIT)
        def result(**overrides):
            return subprocess.run(["bash","-e","-c",script],capture_output=True,env=dict(base,**overrides)).returncode
        self.assertEqual(result(),0)
        for changes in ({"DISPATCH_TOKEN":""},{"DISPATCH_TOKEN":"TEST-DC-ONLY"},
                        {"DISPATCH_TOKEN":"TEST-DC-ONLY:"+"f"*40},{"DISPATCH_TOKEN":"test-dc-only:"+COMMIT},
                        {"GITHUB_EVENT_NAME":"push"},{"GITHUB_EVENT_NAME":"pull_request"},
                        {"REVIEWED_COMMIT":"f"*40},{"CALLER_WORKFLOW_REF":"repo/.github/workflows/release.yml@refs/heads/main"}):
            self.assertNotEqual(result(**changes),0)
        self.assertEqual(result(CALLER_WORKFLOW_REF="repo/.github/workflows/android-test-dc.yml@refs/heads/main",DISPATCH_TOKEN=""),0)
        self.assertNotEqual(result(CALLER_WORKFLOW_REF="repo/.github/workflows/android-test-dc.yml@refs/heads/main"),0)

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
            output=root/"publish"
            self.assertTrue(finalize(root,root,output,COMMIT,True,True))
            self.assertEqual(verify(output,COMMIT),"success")
            # A successful marker cannot be reused after an interrupted sanitizer
            # (workflow requests --expect-unavailable in that branch).
            proc=subprocess.run([os.sys.executable,str(ROOT/"scripts/live_test_dc_publish.py"),"verify","--directory",str(output),"--commit",COMMIT,"--expect-unavailable"],capture_output=True)
            self.assertNotEqual(proc.returncode,0)
            clean=json.loads((output/LIVE).read_text())
            self.assertEqual(clean["observed_stages"],list(STAGES))
            self.assertEqual(clean["device"],{"api":33,"abi":"x86_64","page_size":4096})
            self.assertNotIn("raw_identity",clean)
            self.assertNotIn("unknown_secret",json.loads((output/BUILD).read_text()))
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
                output=root/"publish"
                self.assertFalse(finalize(root,root,output,COMMIT,kind!="teardown",kind!="action"))
                self.assertEqual(verify(output,COMMIT),"unavailable_or_failed")
                clean=json.loads((output/LIVE).read_text())
                self.assertEqual(clean["result"],"unavailable_or_failed")
                self.assertNotIn("screenshots",clean)
                self.assertFalse(any((output/n).exists() for n in SHOTS))


    def test_interrupted_sanitizer_never_exposes_raw_and_fallback_is_bare(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root);out=root/"publish"
            with patch("live_test_dc_evidence.publish",side_effect=RuntimeError("interrupted before atomic rename")):
                with self.assertRaises(RuntimeError):finalize(root,root,out,COMMIT,True,True)
            self.assertFalse(out.exists())
            self.assertTrue((root/SHOTS[0]).exists()) # untouched private input
            with self.assertRaises(ValueError):verify(out,COMMIT)
            fallback(out,COMMIT)
            self.assertEqual(verify(out,COMMIT),"unavailable_or_failed")
            self.assertEqual({p.name for p in out.iterdir()},{LIVE,MARKER})
            (out/SHOTS[0]).write_bytes(PNG)
            with self.assertRaises(ValueError):verify(out,COMMIT)
            fallback(out,COMMIT)
            self.assertEqual({p.name for p in out.iterdir()},{LIVE,MARKER})
            with patch.dict(os.environ,{"GITHUB_RUN_ID":"12345","GITHUB_RUN_ATTEMPT":"2"}):
                with self.assertRaises(ValueError):verify(out,COMMIT)
                fallback(out,COMMIT);self.assertEqual(verify(out,COMMIT),"unavailable_or_failed")
            (out/LIVE).write_text("{}")
            with self.assertRaises(ValueError):verify(out,COMMIT)


if __name__=="__main__":unittest.main()
