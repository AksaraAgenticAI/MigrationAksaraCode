import struct
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from check_jni_classes import missing


def dex(*names):
    header, strings, types, defs, data = 112, b"", b"", b"", b""
    base = header + 40 * len(names)
    for index, name in enumerate(names):
        strings += struct.pack("<I", base + len(data))
        types += struct.pack("<I", index)
        defs += struct.pack("<8I", index, *[0] * 7)
        data += bytes([len(name) + 2]) + f"L{name};".encode() + b"\0"
    head = bytearray(header)
    struct.pack_into("<4I", head, 56, len(names), header, len(names), header + 4 * len(names))
    struct.pack_into("<2I", head, 96, len(names), header + 8 * len(names))
    return bytes(head) + strings + types + defs + data


class CheckJniClassesTest(unittest.TestCase):
    def test_reports_only_classes_native_code_names_and_the_minified_build_lost(self):
        with tempfile.TemporaryDirectory() as folder:
            full, small = Path(folder, "full.apk"), Path(folder, "small.apk")
            for path, names in ((full, ["a/Kept", "a/Lost$Inner", "a/Unused"]), (small, ["a/Kept", "b"])):
                with ZipFile(path, "w") as apk:
                    apk.writestr("classes.dex", dex(*names))
                    apk.writestr("lib/arm64-v8a/libx.so", b"\x7fELF\0a/Kept\0(La/Lost$Inner;)V\0java/lang/String\0")
            self.assertEqual({"lib/arm64-v8a/libx.so": ["a/Lost$Inner"]}, missing(full, small))
            self.assertEqual({}, missing(full, full))


if __name__ == "__main__":
    unittest.main()
