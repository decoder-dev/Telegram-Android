import struct
import unittest
import zlib
from signed_theme_evidence import PACKAGE,LIGHT_LABEL,DARK_LABEL,png_samples,verify_theme


def png(value):
    def chunk(kind,data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))
    w,h=240,400
    return b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+chunk(b"IDAT",zlib.compress((b"\x00"+bytes([value])*w*3)*h))+chunk(b"IEND",b"")


def xml(label):
    return f'<hierarchy><node package="{PACKAGE}" enabled="true" clickable="true" bounds="[160,0][240,80]"><node package="{PACKAGE}" enabled="true" clickable="false" content-desc="{label}" bounds="[170,10][220,60]"/></node></hierarchy>'


class SignedThemeEvidenceTest(unittest.TestCase):
    def test_real_native_label_parent_and_screenshot_polarity(self):
        self.assertEqual(verify_theme(xml(LIGHT_LABEL),png(250),LIGHT_LABEL)["tap"],[195,35])
        self.assertEqual(verify_theme(xml(DARK_LABEL),png(25),DARK_LABEL)["matching_background_samples"],36)
        for bad in (xml(DARK_LABEL).replace(PACKAGE,"other.package"),
                    xml(DARK_LABEL).replace('enabled="true"','enabled="false"'),
                    xml(DARK_LABEL).replace('clickable="true"','clickable="false"'),
                    xml(DARK_LABEL).replace("[170,10][220,60]","[170,10][250,60]"),
                    xml(DARK_LABEL).replace("</hierarchy>","<node content-desc=\"Switch to day theme\"/></hierarchy>"),
                    "<hierarchy>"):
            with self.assertRaises(ValueError):verify_theme(bad,png(25),DARK_LABEL)
        with self.assertRaises(ValueError):verify_theme(xml(LIGHT_LABEL),png(25),DARK_LABEL)
        with self.assertRaises(ValueError):verify_theme(xml(DARK_LABEL),png(250),DARK_LABEL)

    def test_reject_header_truncation_crc_and_trailing_data(self):
        image=png(250)
        for bad in (image[:8],image[:-1],image[:-6]+b"badbad",image+b"x"):
            with self.assertRaises(ValueError):png_samples(bad)
