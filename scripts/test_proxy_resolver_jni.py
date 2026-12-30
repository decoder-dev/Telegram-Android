"""Exercise literal class, signature and visibility checks with synthetic DEX structure."""
import importlib.util
from pathlib import Path
import struct
import unittest

spec = importlib.util.spec_from_file_location(
    "resolver", Path(__file__).with_name("check-proxy-resolver-jni.py"))
resolver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(resolver)


def fixture(name="resolve", flags=9, result="[Ljava/lang/String;", arg="Ljava/lang/String;", code=1):
    data = bytearray(1024)
    data[:8] = b"dex\n035\0"
    def u32(offset, value):
        struct.pack_into("<I", data, offset, value)
    def u16(offset, value):
        struct.pack_into("<H", data, offset, value)
    strings = [resolver.DESCRIPTOR, name, result, arg]
    for i, field in enumerate(strings):
        pos = 400 + i * 100
        u32(120 + i * 4, pos)
        raw = field.encode()
        data[pos:pos+len(raw)+2] = bytes([len(raw)]) + raw + b"\0"
    u32(60,120)
    u32(68,140)
    for i, idx in enumerate([0,2,3]):
        u32(140 + i * 4, idx)
    u32(76,160)
    u32(164,1)
    u32(168,180)
    u32(180,1)
    u16(184,2)
    u32(92,200)
    u16(200,0)
    u16(202,0)
    u32(204,1)
    u32(96,1)
    u32(100,220)
    u32(220,0)
    u32(244,260)
    data[260:267] = bytes([0,0,1,0,0,flags,code])
    return data


class ResolverTest(unittest.TestCase):
    def test_exact_declared_native_entry(self):
        self.assertTrue(resolver.has_resolver(fixture()))

    def test_renamed_and_incorrect_method_rejected(self):
        for kwargs in [{"name":"a"}, {"flags":1}, {"flags":8},
                       {"result":"Ljava/lang/String;"}, {"arg":"I"}, {"code":0}]:
            with self.subTest(kwargs=kwargs):
                self.assertFalse(resolver.has_resolver(fixture(**kwargs)))
