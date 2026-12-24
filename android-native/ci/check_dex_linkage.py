#!/usr/bin/env python3
"""Find calls that would end in NoSuchMethodError, NoSuchFieldError or NoClassDefFoundError inside one APK.

The integrated applications are built from their own source against one shared set of libraries. A library version that
compiles in one module can still lack a member another module, or another library, was compiled against. The compiler
cannot see that and the application fails only when the screen is opened. This reads every reference in the packaged dex
files and reports each one whose target the APK does not contain. Android's own classes are taken as present.
"""
import argparse
import json
import struct
import sys
import zipfile
from pathlib import Path

PLATFORM = ("Ljava/", "Ljavax/", "Landroid/", "Ldalvik/", "Lorg/json/", "Lorg/w3c/dom/", "Lorg/xml/sax/", "Lorg/xmlpull/",
            "Lsun/misc/", "Llibcore/", "Lcom/android/internal/")

# Parts a library looks for and does without. Each is absent on purpose, and its caller checks for it first.
OPTIONAL = {
    "Landroidx/window/extensions/": "foldable support that the phone's maker provides",
    "Landroidx/window/sidecar/": "the older form of the same",
    "Landroidx/compose/animation/tooling/": "Android Studio's animation preview",
    "Landroidx/test/": "present only while tests run",
    "Lcom/github/luben/zstd/": "Commons Compress: zstd archives",
    "Lorg/tukaani/xz/": "Commons Compress: xz archives",
    "Lorg/objectweb/asm/": "Commons Compress: pack200 archives",
    "Lorg/conscrypt/": "OkHttp: another TLS provider",
    "Lorg/bouncycastle/jsse/": "OkHttp: another TLS provider",
    "Lorg/openjsse/": "OkHttp: another TLS provider",
    "Lcom/google/re2j/": "jsoup: another pattern engine",
    "Ljdk/dynalink/": "Rhino: desktop Java only",
    "Lsun/nio/cs/": "desktop Java only",
    "Lcom/google/mediapipe/proto/": "MediaPipe's own diagnostics",
}

# Library classes nothing here uses, whose own dependency is left out on purpose. Only calls made by these classes are
# excused: the same missing target reached from anywhere else is still reported.
UNUSED = {
    "Landroidx/room/paging/LimitOffsetDataSource;": "Room: paged queries, for applications that add the Paging library",
}


class Dex:
    def __init__(self, data):
        self.d = data
        h = struct.unpack_from("<20I", data, 32)
        self.string_off, self.type_n, self.type_off = h[7], h[8], h[9]
        self.proto_off, self.field_n, self.field_off = h[11], h[12], h[13]
        self.method_n, self.method_off, self.class_n, self.class_off = h[14], h[15], h[16], h[17]
        self.strings = {}

    def uleb(self, p):
        r = s = 0
        while True:
            b = self.d[p]
            p += 1
            r |= (b & 127) << s
            if b < 128:
                return r, p
            s += 7

    def string(self, i):
        if i not in self.strings:
            off, = struct.unpack_from("<I", self.d, self.string_off + 4 * i)
            _, p = self.uleb(off)
            self.strings[i] = self.d[p:self.d.index(b"\0", p)].decode("utf-8", "replace")
        return self.strings[i]

    def type(self, i):
        return self.string(struct.unpack_from("<I", self.d, self.type_off + 4 * i)[0])

    def type_list(self, off):
        if not off:
            return []
        n, = struct.unpack_from("<I", self.d, off)
        return [self.type(t) for t in struct.unpack_from(f"<{n}H", self.d, off + 4)]

    def method(self, i):
        c, p, n = struct.unpack_from("<HHI", self.d, self.method_off + 8 * i)
        _, ret, params = struct.unpack_from("<III", self.d, self.proto_off + 12 * p)
        return self.type(c), self.string(n) + "(" + "".join(self.type_list(params)) + ")" + self.type(ret)

    def field(self, i):
        c, t, n = struct.unpack_from("<HHI", self.d, self.field_off + 8 * i)
        return self.type(c), self.string(n) + ":" + self.type(t)

    def classes(self):
        for i in range(self.class_n):
            c, _, sup, itf, _, _, data, _ = struct.unpack_from("<8I", self.d, self.class_off + 32 * i)
            fields, methods = set(), {}
            if data:
                sf, p = self.uleb(data)
                inf, p = self.uleb(p)
                dm, p = self.uleb(p)
                vm, p = self.uleb(p)
                for n in (sf, inf):
                    idx = 0
                    for _ in range(n):
                        d, p = self.uleb(p)
                        idx += d
                        _, p = self.uleb(p)
                        fields.add(self.field(idx)[1])
                for n in (dm, vm):
                    idx = 0
                    for _ in range(n):
                        d, p = self.uleb(p)
                        idx += d
                        _, p = self.uleb(p)
                        code, p = self.uleb(p)
                        methods[self.method(idx)[1]] = code
            yield self.type(c), None if sup == 0xffffffff else self.type(sup), self.type_list(itf), fields, methods


# Dalvik instruction widths in 16-bit units, by opcode.
WIDTH = [1] * 256
for lo, hi, w in ((0x02, 0x02, 2), (0x03, 0x03, 3), (0x05, 0x05, 2), (0x06, 0x06, 3), (0x08, 0x08, 2), (0x09, 0x09, 3),
                  (0x13, 0x13, 2), (0x14, 0x14, 3), (0x15, 0x16, 2), (0x17, 0x17, 3), (0x18, 0x18, 5), (0x19, 0x1a, 2),
                  (0x1b, 0x1b, 3), (0x1c, 0x1c, 2), (0x1f, 0x20, 2), (0x22, 0x23, 2), (0x24, 0x26, 3), (0x29, 0x29, 2),
                  (0x2a, 0x2c, 3), (0x2d, 0x3d, 2), (0x44, 0x6d, 2), (0x6e, 0x72, 3), (0x74, 0x78, 3), (0x90, 0xaf, 2),
                  (0xd0, 0xe2, 2), (0xfa, 0xfb, 4), (0xfc, 0xfd, 3), (0xfe, 0xff, 2)):
    for op in range(lo, hi + 1):
        WIDTH[op] = w


def references(dex, code):
    """(kind, index) for every invoke and field access of one method body."""
    n, = struct.unpack_from("<I", dex.d, code + 12)
    ins = struct.unpack_from(f"<{n}H", dex.d, code + 16)
    p = 0
    while p < n:
        unit = ins[p]
        op = unit & 255
        if op == 0 and unit:
            if unit == 0x100:
                p += ins[p + 1] * 2 + 4
            elif unit == 0x200:
                p += ins[p + 1] * 4 + 2
            else:
                p += (ins[p + 1] * (ins[p + 2] | ins[p + 3] << 16) + 1) // 2 + 4
            continue
        if 0x6e <= op <= 0x72 or 0x74 <= op <= 0x78:
            yield "m", ins[p + 1]
        elif 0x52 <= op <= 0x6d:
            yield "f", ins[p + 1]
        p += WIDTH[op]


def scan(apk):
    with zipfile.ZipFile(apk) as z:
        dexes = [Dex(z.read(n)) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex")]
    table = {}
    bodies = []
    for dex in dexes:
        for name, sup, itf, fields, methods in dex.classes():
            table.setdefault(name, (sup, itf, fields, methods.keys()))
            bodies.append((dex, name, methods))

    cache = {}

    def missing(kind, cls, member):
        """None when it resolves, or outside the application; else why it does not."""
        key = kind, cls, member
        if key in cache:
            return cache[key]
        seen, todo, out = set(), [cls], None
        if cls.startswith("["):
            todo = []
        elif cls.startswith(PLATFORM):
            # Libraries package a few empty stand-ins for these; the phone's own class is the one that loads.
            todo = []
        elif cls not in table:
            out = "class"
            todo = []
        else:
            out = kind
        while todo:
            c = todo.pop()
            if c in seen:
                continue
            seen.add(c)
            if c not in table:
                # A platform parent may declare it; java.lang.Object declares only these.
                if c != "Ljava/lang/Object;" or member.split("(")[0] in {
                        "<init>", "equals", "hashCode", "toString", "getClass", "notify", "notifyAll", "wait", "clone", "finalize"}:
                    out = None
                    break
                continue
            sup, itf, fields, methods = table[c]
            if member in (methods if kind == "m" else fields):
                out = None
                break
            todo += itf + ([sup] if sup else [])
        cache[key] = out
        return out

    found = {}
    for dex, name, methods in bodies:
        memo = dex.__dict__.setdefault("memo", {})
        for method, code in methods.items():
            if not code:
                continue
            for ref in references(dex, code):
                if ref not in memo:
                    cls, member = (dex.method if ref[0] == "m" else dex.field)(ref[1])
                    why = missing(ref[0], cls, member)
                    memo[ref] = why and (why, cls, member)
                if memo[ref]:
                    found.setdefault(memo[ref], set()).add(name + "->" + method)
    return found


def breaks(found):
    """What would stop the application: everything unresolved that is not an optional part or an unused class."""
    result = {}
    for key, callers in found.items():
        used = {caller for caller in callers if caller.split("->")[0] not in UNUSED}
        if used and not key[1].startswith(tuple(OPTIONAL)):
            result[key] = used
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--json", type=Path)
    args = parser.parse_args()
    result = breaks(scan(args.apk))
    if args.json:
        args.json.write_text(json.dumps([{"kind": k, "class": c, "member": m, "callers": sorted(v)}
                                         for (k, c, m), v in sorted(result.items())], indent=1))
    for (_, cls, member), callers in sorted(result.items()):
        print(f"::error::{cls}{member} is missing; called by {', '.join(sorted(callers)[:3])}")
    print(f"{len(result)} calls in {args.apk.name} would fail when reached")
    sys.exit(bool(result))
