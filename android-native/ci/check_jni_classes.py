#!/usr/bin/env python3
"""List classes that native libraries name but R8 removed or renamed.

  check_jni_classes.py FULL.apk MINIFIED.apk

JNI finds classes by name at run time, so a missing keep rule only shows up as a crash. Every class path spelled out
in a native library and present in the unminified build must still exist in the minified one.
"""
import re
import struct
import sys
from zipfile import ZipFile


def classes(dex):
    """Class paths defined by one DEX file."""
    string_ids, = struct.unpack_from("<I", dex, 60)
    type_ids, = struct.unpack_from("<I", dex, 68)
    count, class_defs = struct.unpack_from("<2I", dex, 96)
    for index in range(count):
        kind, = struct.unpack_from("<I", dex, class_defs + 32 * index)
        name, = struct.unpack_from("<I", dex, type_ids + 4 * kind)
        start, = struct.unpack_from("<I", dex, string_ids + 4 * name)
        while dex[start] & 0x80:  # ULEB128 length before the text
            start += 1
        yield dex[start + 2:dex.index(0, start + 1) - 1]


def defined(apk):
    return {name for entry in apk.namelist() if re.fullmatch(r"classes\d*\.dex", entry) for name in classes(apk.read(entry))}


def missing(full, minified):
    """Native library -> class paths it names that only the unminified build defines."""
    with ZipFile(full) as before, ZipFile(minified) as after:
        lost = defined(before) - defined(after)
        named = {entry: {name.lstrip(b"L") for name in re.findall(rb"[A-Za-z_][\w$]*(?:/[\w$]+)+", after.read(entry))} & lost
                 for entry in after.namelist() if re.fullmatch(r"lib/[^/]+/[^/]+\.so", entry)}
    return {entry: sorted(name.decode() for name in names) for entry, names in named.items() if names}


if __name__ == "__main__":
    found = missing(*sys.argv[1:3])
    for library, names in found.items():
        print(library, *names, sep="\n  ")
    sys.exit(bool(found))
