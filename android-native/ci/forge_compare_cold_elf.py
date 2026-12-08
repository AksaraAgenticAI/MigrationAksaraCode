#!/usr/bin/env python3
"""Isolated audit: compare actual ELF section bytes, not just rootfs path hashes."""
import hashlib
import json
import pathlib
import re
import struct
import sys

root = pathlib.Path(sys.argv[1])
out = pathlib.Path(sys.argv[2])
names = ("_libolm.abi3.so", "_pilk.cpython-314-aarch64-linux-gnu.so")

def sections(path):
    data = path.read_bytes()
    if data[:6] != b"\x7fELF\x02\x01":
        raise ValueError(f"Expected little-endian ELF64: {path}")
    h = struct.unpack_from("<16sHHIQQQIHHHHHH", data)
    if h[2] != 183:
        raise ValueError(f"Expected AArch64: {path}")
    off, size, count, string_index = h[6], h[11], h[12], h[13]
    if size != 64 or not count or string_index >= count or off + count*size > len(data):
        raise ValueError(f"Invalid section table: {path}")
    sh = [struct.unpack_from("<IIQQQQIIQQ", data, off+i*size) for i in range(count)]
    strings = sh[string_index]
    table = data[strings[4]:strings[4]+strings[5]]
    results = {}
    for idx, row in enumerate(sh):
        name = table[row[0]:].split(b"\0",1)[0].decode("ascii","replace")
        if row[1] == 8:  # SHT_NOBITS: no file-backed bytes
            content = b""
        else:
            if row[4] + row[5] > len(data):
                raise ValueError(f"Invalid section range: {path}")
            content = data[row[4]:row[4]+row[5]]
        results[f"{idx}:{name}"] = {"name":name,"type":row[1],"flags":row[2],"size":row[5],"sha256":hashlib.sha256(content).hexdigest()}
    # Report only generic build-path families and counts; never upload arbitrary
    # string contents or environment values from binaries.
    families = {key:len(re.findall(pattern,data)) for key,pattern in {
        "fixed_staging":rb"/tmp/aksara-workstation-build-v1",
        "uv_temporary":rb"/(?:\.tmp|tmp)[A-Za-z0-9_-]{5,}",
        "runner_workspace":rb"/home/runner/work/",
    }.items()}
    return {"sha256":hashlib.sha256(data).hexdigest(),"bytes":len(data),"sections":results,"path_family_hits":families}

report = {"schema":1,"scope":"two installed ARM64 Python extensions from independent final archives","binaries":{}}
for name in names:
    a,b = [sections(root/f"cold-workstation-{leg}"/"elf"/name) for leg in ("a","b")]
    keys = sorted(set(a["sections"])|set(b["sections"]))
    different = [{"key":k,"a":a["sections"].get(k),"b":b["sections"].get(k)} for k in keys if a["sections"].get(k)!=b["sections"].get(k)]
    report["binaries"][name] = {"a":a,"b":b,"byte_equal":a["sha256"]==b["sha256"],"changed_sections":different}
out.write_text(json.dumps(report,indent=2,sort_keys=True)+"\n")
