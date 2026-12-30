#!/usr/bin/env python3
"""Require the literal JNI proxy resolver class and static method in signed APK DEX."""
import argparse
import re
import struct
from pathlib import Path
from zipfile import ZipFile

DESCRIPTOR = "Lorg/telegram/messenger/banana/ProxyDnsResolver;"


def has_resolver(data):
    if data[:4] != b"dex\n" or len(data) < 112:
        raise ValueError("Expected a DEX file")
    def u32(offset):
        return struct.unpack_from("<I", data, offset)[0]
    def u16(offset):
        return struct.unpack_from("<H", data, offset)[0]
    def uleb(offset):
        result = 0
        for shift in range(0, 35, 7):
            byte = data[offset]
            offset += 1
            result |= (byte & 127) << shift
            if not byte & 128:
                return result, offset
        raise ValueError("Invalid ULEB128")
    def string(index):
        _, offset = uleb(u32(u32(60) + index * 4))
        return data[offset:data.index(b"\0", offset)].decode("utf-8", errors="replace")
    def typename(index):
        return string(u32(u32(68) + index * 4))
    for i in range(u32(96)):
        entry = u32(100) + i * 32
        if typename(u32(entry)) != DESCRIPTOR:
            continue
        offset = u32(entry + 24)
        if not offset:
            return False
        sizes = []
        for _ in range(4):
            size, offset = uleb(offset)
            sizes.append(size)
        for count in sizes[:2]:
            for _ in range(count):
                _, offset = uleb(offset)
                _, offset = uleb(offset)
        index = 0
        for _ in range(sizes[2]):  # direct methods: include all static methods
            delta, offset = uleb(offset)
            flags, offset = uleb(offset)
            code, offset = uleb(offset)
            index += delta
            method = u32(92) + index * 8
            if string(u32(method + 4)) != "resolve":
                continue
            proto = u32(76) + u16(method + 2) * 12
            parameters = u32(proto + 8)
            if (flags & 0x9 == 0x9 and code and typename(u16(method)) == DESCRIPTOR
                    and typename(u32(proto + 4)) == "[Ljava/lang/String;"
                    and parameters and u32(parameters) == 1
                    and typename(u16(parameters + 4)) == "Ljava/lang/String;"):
                return True
        return False
    return False


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    with ZipFile(args.apk) as apk:
        if not any(has_resolver(apk.read(name)) for name in apk.namelist()
                   if re.fullmatch(r"classes\d*\.dex", name)):
            raise SystemExit("R8 removed or renamed ProxyDnsResolver.resolve(String): String[]")
    print("Verified literal proxy resolver JNI class and method in DEX")


if __name__ == "__main__":
    main()
