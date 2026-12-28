"""Regression tests for the Android resource merge and external links."""
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

MAIN = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main"


class AndroidResources(unittest.TestCase):
    def test_values_contain_no_stray_text(self):
        for path in (MAIN / "res").glob("values*/*.xml"):
            with self.subTest(path=path):
                root = ET.parse(path).getroot()
                self.assertFalse((root.text or "").strip())
                for element in root:
                    self.assertFalse((element.tail or "").strip(), element.get("name"))

    def test_russian_banana_format_arguments(self):
        def resources(folder):
            root = ET.parse(MAIN / "res" / folder / "strings.xml").getroot()
            return {e.get("name"): "".join(e.itertext()) for e in root.findall("string")}

        def signature(text):
            return sorted(re.findall(r"%(?:\d+\$)?([dsf])", text.replace("%%", "")))

        ru = resources("values-ru")
        for key, text in resources("values").items():
            if key.startswith("Banana"):
                with self.subTest(key=key):
                    self.assertIn(key, ru)
                    self.assertEqual(signature(text), signature(ru[key]))

    def test_device_bulletin_does_not_launch_package_manager(self):
        source = (MAIN / "java/com/radolyn/ayugram/AyuCustomHandlers.java").read_text()
        self.assertIn("SecretMessageXiaomiFailure", source)
        self.assertNotIn("ACTION_DELETE", source)
        self.assertNotIn("ACTION_UNINSTALL_PACKAGE", source)
        self.assertNotIn("startActivity(", source)
