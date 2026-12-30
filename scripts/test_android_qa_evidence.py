import json
from pathlib import Path
import struct
import tempfile
import unittest
import zlib
from android_qa_evidence import REQUIRED, VARIANTS, REQUIRED_NEW_TESTS, VARIANT_TESTS, png_ok, verify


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
        status="".join(f"INSTRUMENTATION_STATUS: test={name}\n" for name in REQUIRED_NEW_TESTS)
        log=(status+"OK (107 tests)\n" if api<35 else
             "".join(f"--- settings {variant} ---\n" + "".join(f"INSTRUMENTATION_STATUS: test={name}\n" for name in VARIANT_TESTS) + "OK (2 tests)\n" for variant in sorted(VARIANTS))
             +"--- remaining tests ---\n"+status+"OK (105 tests)\n")
        (root/"instrumentation.log").write_text(log)
        (root/"offline-voice.log").write_text("OK (1 test)\n")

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
