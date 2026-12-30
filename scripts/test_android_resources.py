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

    def test_official_13_5_resource_additions_and_format_signatures(self):
        import hashlib
        import json
        from collections import Counter
        repo = MAIN.parents[2]
        manifest = json.loads((repo / "docs/upstream-13.5-resource-sync.json").read_text())
        self.assertEqual("6121048fa20114a8a44534ffad0758a5587be63d", manifest["source_commit"])
        self.assertEqual(154, len(manifest["keys"]))
        entries = []
        for path in (MAIN / "res/values").glob("*.xml"):
            entries += [(node.tag, node.get("name"), "".join(node.itertext()))
                        for node in ET.parse(path).getroot() if node.get("name")]
        counts = Counter((tag, name) for tag, name, _ in entries)
        self.assertFalse([key for key, count in counts.items() if count != 1])
        strings = {name: value for tag, name, value in entries if tag == "string"}
        imported = {name: strings[name] for name in manifest["keys"]}
        digest = hashlib.sha256(json.dumps(imported, ensure_ascii=False, sort_keys=True,
                                           separators=(",", ":")).encode()).hexdigest()
        self.assertEqual(manifest["strings_sha256"], digest)
        for name, tokens in manifest["format_arguments"].items():
            self.assertEqual(tokens, re.findall(r"%(?:\d+\$)?[dsf]", imported[name]), name)
        self.assertEqual(11, len(manifest["assets"]))
        for relative, expected in manifest["assets"].items():
            path = repo / relative
            self.assertIn(path.suffix, {".xml", ".webp", ".agsl"})
            self.assertEqual(expected, hashlib.sha256(path.read_bytes()).hexdigest(), relative)
            if path.suffix == ".xml":
                root = ET.parse(path).getroot()
                self.assertEqual("vector", root.tag)
                # The imported icons must stay standalone under the old theme.
                self.assertFalse([value for node in root.iter() for value in node.attrib.values()
                                  if value.startswith(("@", "?"))], relative)

    def test_old_resource_callers_remain_compatible(self):
        strings = {e.get("name") for e in ET.parse(MAIN / "res/values/strings.xml").getroot()}
        for name in ("AudioRecorderUseNewRecorder", "Gift2ResaleSearchHint"):
            self.assertIn(name, strings)
        # Full 13.5 source migration removed these four caller-dependent assets.
        # Any remaining Java/Kotlin caller must still have its matching resource.
        removed = ("gift_bubble.agsl", "roundcamera_flash_off.json", "roundcamera_flash_on.json", "roundcamera_flip.json")
        callers = [path for path in (MAIN / "java").rglob("*")
                   if path.suffix in (".java", ".kt")]
        for name in removed:
            resource_id = Path(name).stem
            if not (MAIN / "res/raw" / name).is_file():
                pattern = re.compile(r"\bR\.raw\." + re.escape(resource_id) + r"\b")
                self.assertFalse([str(path) for path in callers if pattern.search(path.read_text(errors="replace"))], name)
