import ast
import json
import re
from pathlib import Path
import struct
import tempfile
import unittest
import zlib
from android_qa_evidence import REQUIRED, VARIANTS, REQUIRED_NEW_TESTS, VARIANT_TESTS, VARIANT_TEST_IDS, SIGNATURE_TEST_IDS, REMAINDER_TEST_COUNT, DISTINCT_TEST_COUNT, successful_tests, instrumentation_completed, VOICE_TEST_ID, png_ok, verify


def chunk(kind, data):
    return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))

PNG=(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",1,1,8,2,0,0,0))
     +chunk(b"IDAT",zlib.compress(b"\x00\x00\x00\x00"))+chunk(b"IEND",b""))


class AndroidQaEvidenceTest(unittest.TestCase):
    def fixture(self, root, api):
        (root/"screens").mkdir()
        for name in REQUIRED:
            (root/"screens"/name).write_bytes(PNG)
        (root/"device-info.json").write_text(json.dumps(dict(api=api, page_size=4096)))
        (root/"provenance.json").write_text(json.dumps(dict(commit="a"*40,app_sha256="b"*64,test_sha256="c"*64)))
        def statuses(ids):
            return "".join(f"INSTRUMENTATION_STATUS: class={cls}\n"
                           f"INSTRUMENTATION_STATUS: test={name}\n"
                           "INSTRUMENTATION_STATUS: id=AndroidJUnitRunner\n"
                           "INSTRUMENTATION_STATUS_CODE: 0\n" for cls,name in ids)
        remainder={("org.telegram.banana.Fixture",name) for name in REQUIRED_NEW_TESTS-VARIANT_TESTS-{name for _,name in SIGNATURE_TEST_IDS}}
        remainder.update(SIGNATURE_TEST_IDS)
        remainder.update(("org.telegram.banana.Fixture",f"otherTest{i}") for i in range(REMAINDER_TEST_COUNT-len(remainder)))
        log=("".join(f"--- settings {variant} ---\n"+statuses(sorted(VARIANT_TEST_IDS))+"OK (2 tests)\nINSTRUMENTATION_CODE: -1\n"
                     for variant in sorted(VARIANTS))
             +"--- remaining tests ---\n"+statuses(sorted(remainder))+f"OK ({REMAINDER_TEST_COUNT} tests)\nINSTRUMENTATION_CODE: -1\n")
        (root/"instrumentation.log").write_text(log)
        (root/"offline-voice.log").write_text(statuses([VOICE_TEST_ID])+"OK (1 test)\nINSTRUMENTATION_CODE: -1\n")

    def test_full_matrix_evidence_contract(self):
        for api in (33,34,35,36):
            with tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);self.fixture(root,api)
                self.assertEqual(verify(root,"a"*40,api),( [],len(REQUIRED)))

    def test_one_variant_cannot_drop_named_style_test(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root,35)
            path=root/"instrumentation.log"
            text=path.read_text()
            text=text.replace("INSTRUMENTATION_STATUS: test=officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette\n", "", 1)
            path.write_text(text)
            self.assertTrue(any("variant settings/style" in x for x in verify(root,"a"*40,35)[0]))

    def test_no_duplicate_success_can_replace_missing_real_case(self):
        for api in (33,34,35,36):
            with tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);self.fixture(root,api)
                path=root/"instrumentation.log"
                text=path.read_text().replace("test=otherTest1\n","test=otherTest0\n",1)
                path.write_text(text)
                issues,_=verify(root,"a"*40,api)
                self.assertTrue(any("duplicate instrumentation" in x for x in issues))
                self.assertTrue(any(f"{DISTINCT_TEST_COUNT} distinct" in x for x in issues))

    def test_legacy_single_aggregate_cannot_authorize_any_api(self):
        for api in (33,34,35,36):
            with tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);self.fixture(root,api)
                (root/"instrumentation.log").write_text("OK (107 tests)\n")
                self.assertTrue(any("missing or duplicate" in x for x in verify(root,"a"*40,api)[0]))

    def test_successful_status_not_start_or_progress(self):
        log=("INSTRUMENTATION_STATUS: class=org.telegram.banana.Fixture\n"
             "INSTRUMENTATION_STATUS: test=notCompleted\nINSTRUMENTATION_STATUS_CODE: 1\n"
             "INSTRUMENTATION_STATUS: stream=phase checkpoint\nINSTRUMENTATION_STATUS_CODE: 2\n"
             "INSTRUMENTATION_STATUS: class=org.telegram.banana.Fixture\n"
             "INSTRUMENTATION_STATUS: test=done\nINSTRUMENTATION_STATUS: id=AndroidJUnitRunner\n"
             "INSTRUMENTATION_STATUS_CODE: 0\n")
        self.assertEqual(successful_tests(log),[("org.telegram.banana.Fixture","done")])
        self.assertEqual(len(REQUIRED),351)
        self.assertEqual(DISTINCT_TEST_COUNT,111)
        self.assertEqual(REMAINDER_TEST_COUNT+len(VARIANTS)*len(VARIANT_TEST_IDS),125)

    def test_missing_or_wrong_runner_or_terminal_rejected(self):
        for old,new in (
            ("INSTRUMENTATION_STATUS: id=AndroidJUnitRunner\n",""),
            ("INSTRUMENTATION_STATUS: id=AndroidJUnitRunner\n","INSTRUMENTATION_STATUS: id=OtherRunner\n"),
            ("INSTRUMENTATION_CODE: -1\n",""),
            ("INSTRUMENTATION_CODE: -1\n","INSTRUMENTATION_CODE: 0\n"),
            ("INSTRUMENTATION_CODE: -1\n","INSTRUMENTATION_CODE: -1\nINSTRUMENTATION_CODE: -1\n"),
        ):
            with self.subTest(old=old,new=new), tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);self.fixture(root,33)
                path=root/"instrumentation.log"
                path.write_text(path.read_text().replace(old,new,1))
                self.assertTrue(any("incomplete or duplicate" in issue
                                    for issue in verify(root,"a"*40,33)[0]))

    def test_voice_identity_and_page_size_require_real_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root,35)
            (root/"offline-voice.log").write_text("OK (1 test)\n")
            (root/"device-info.json").write_text(json.dumps(dict(api=35,page_size=16384)))
            issues,_=verify(root,"a"*40,35)
            self.assertTrue(any("offline voice" in issue for issue in issues))
            self.assertTrue(any("actual emulator" in issue for issue in issues))

    def test_exact_native_source_suite_includes_four_signature_definitions(self):
        root=Path(__file__).resolve().parents[1]
        runner=(root/"scripts/run-android-smoke.py").read_text()
        assignments=ast.parse(runner).body
        suite=next(ast.literal_eval(n.value) for n in assignments if isinstance(n,ast.Assign)
                   and any(isinstance(t,ast.Name) and t.id=="SUITE" for t in n.targets))
        methods=[]
        for cls in suite.split(","):
            source=(root/"TMessagesProj_AppStandalone/src/androidTest/java"/(cls.replace(".","/")+".java")).read_text()
            methods.extend((cls,name) for name in re.findall(r"@Test(?:\([^)]*\))?\s+(?:public\s+)?void\s+(\w+)\s*\(",source))
        self.assertEqual(len(methods),DISTINCT_TEST_COUNT)
        self.assertEqual(len(set(methods)),DISTINCT_TEST_COUNT)
        self.assertTrue(SIGNATURE_TEST_IDS|VARIANT_TEST_IDS <= set(methods))
        self.assertNotIn("org.telegram.banana.BananaLiveChatTest",suite)
        self.assertNotIn("org.telegram.banana.BananaTestServerProbe",suite)
        fixture=(root/"TMessagesProj_AppStandalone/src/androidTest/java/org/telegram/banana/DialogSignatureFixtureTest.java").read_text()
        self.assertIn('new File(dir,"signature-"+PALETTES[n]+".png")',fixture)
        self.assertEqual({name for name in REQUIRED if name.startswith("signature-")},
                         {"signature-Classic White.png","signature-Banana Cream.png","signature-Banana Graphite.png","signature-Classic Black.png"})

    def test_signature_evidence_cannot_be_omitted_or_spoofed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root,33)
            path=root/"instrumentation.log"
            text=path.read_text().replace("INSTRUMENTATION_STATUS: class=org.telegram.banana.DialogSignatureFixtureTest\n", "INSTRUMENTATION_STATUS: class=org.telegram.banana.Forged\n")
            path.write_text(text)
            (root/"screens"/"signature-Banana Cream.png").unlink()
            issues,_=verify(root,"a"*40,33)
            self.assertTrue(any("missing exact dialog signature" in x for x in issues))
            self.assertTrue(any("missing screenshots" in x for x in issues))

    def test_missing_corrupt_stale_wrong_source_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root,35)
            paths=sorted((root/"screens").glob("*.png"))
            paths[0].unlink()
            paths[1].write_bytes(PNG[:-2])
            (root/"instrumentation-attempt1.log").write_text("failed")
            issues,_=verify(root,"f"*40,35)
            self.assertTrue(any("source commit" in x for x in issues))
            self.assertTrue(any("missing screenshots" in x for x in issues))
            self.assertTrue(any("invalid PNG" in x for x in issues))
            self.assertTrue(any("retry" in x for x in issues))

    def test_wrong_or_partial_suites_do_not_authorize(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);self.fixture(root,35)
            (root/"instrumentation.log").write_text("--- settings en:0 ---\nOK (1 test)\n--- remaining tests ---\nOK (100 tests)\n")
            self.assertTrue(any("missing or duplicate" in x for x in verify(root,"a"*40,35)[0]))
            self.assertTrue(any("actual emulator" in x for x in verify(root,"a"*40,36)[0]))
            (root/"offline-voice.log").unlink()
            self.assertTrue(any("offline voice" in x for x in verify(root,"a"*40,35)[0]))


if __name__=="__main__":
    unittest.main()
