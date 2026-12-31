import tempfile
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

from android_jvm_evidence import REQUIRED, export, verify_export, inspect


class AndroidJvmEvidenceTest(unittest.TestCase):
    def raw(self, path, *, omit=None, skip=None):
        cases=sorted(REQUIRED-{omit} if omit else REQUIRED)
        suite=ET.Element("testsuite",{"name":"synthetic gate fixture","tests":str(len(cases)),
                                    "failures":"0","errors":"0","skipped":str(int(skip is not None))})
        ET.SubElement(suite,"properties",{"private":"fixture-not-to-export"})
        for cls,name in cases:
            case=ET.SubElement(suite,"testcase",{"classname":cls,"name":name,"time":"0.1"})
            if (cls,name)==skip:ET.SubElement(case,"skipped")
        ET.SubElement(suite,"system-out").text="fixture private diagnostic"
        ET.ElementTree(suite).write(path/"TEST-fixture.xml",encoding="utf-8")

    def test_exact_source_and_actual_required_inventory(self):
        self.assertEqual(len(REQUIRED),345)
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            raw=root/"raw";raw.mkdir()
            self.raw(raw)
            result=root/"out"
            self.assertEqual(export(raw,result,"a"*40),([],len(REQUIRED)))
            self.assertNotIn("private",(result/"TEST-fixture.xml").read_text())
            self.assertEqual(verify_export(result,"a"*40),([],len(REQUIRED)))
            self.assertTrue(verify_export(result,"b"*40)[0])
            with (result/"TEST-fixture.xml").open("ab") as f:f.write(b" ")
            self.assertTrue(any("digest" in x for x in verify_export(result,"a"*40)[0]))

    def test_all_four_design_cases_are_required(self):
        cases=(
            ("org.telegram.messenger.banana.BananaGlassStyleTest","joinedTextAndAttachmentCardsUseContentSurfaceNotImageSurface"),
            ("org.telegram.ui.Business.BusinessBotLayoutTest","longLocalizedLabelsReserveStableDisjointSlots"),
            ("org.telegram.ui.Business.BusinessBotLayoutTest","narrowWidthsAndLargeLabelsPreserveBothTouchTargets"),
            ("org.telegram.ui.Business.BusinessBotLayoutTest","requestedInsetClampsInsteadOfOverlappingTrailingActions"),
        )
        for case in cases:
            self.assertIn(case,REQUIRED)
            with tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp)
                self.raw(root,omit=case)
                self.assertTrue(any("not executed" in x for x in inspect(root)[0]))
                self.raw(root,skip=case)
                self.assertTrue(any("skipped" in x for x in inspect(root)[0]))

    def test_missing_upstream_test_or_parameter_or_skip_blocks(self):
        for case in (("org.telegram.tgnet.TypeUpgradeTest","upgrade"),
                     ("org.telegram.utils.grid.GridZoomModelTest","wholeCountsAreTheLayout[tall 2..6,9]")):
            self.assertIn(case,REQUIRED)
            with tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp)
                self.raw(root,omit=case)
                self.assertTrue(any("not executed" in x for x in inspect(root)[0]))
                self.raw(root,skip=case)
                self.assertTrue(any("skipped" in x for x in inspect(root)[0]))


if __name__=="__main__":unittest.main()
