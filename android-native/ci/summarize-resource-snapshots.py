#!/usr/bin/env python3
"""Read only bounded, collected per-PID Android profiling receipts.

Missing data stays null. Snapshot clocks, identities and sources are explicit;
neither shared memory nor repeated observations are added across processes.
"""
import json
import pathlib
import re
import sys


def read(path):
    try:
        return path.read_text()
    except (FileNotFoundError, OSError):
        return ""


def proc_values(text, names):
    return {
        name: int(match.group(1)) if (
            match := re.search(r"^" + re.escape(name) + r":\s*(\d+)\s+kB\s*$", text, re.M)
        ) else None
        for name in names
    }


def dump_summary(text):
    # Android versions differ. Only interpret the labelled App Summary and
    # labelled totals, not arbitrary positions in the Detailed memory table.
    summary = text.partition("App Summary")[2]
    values = {}
    for key in ("Java Heap", "Native Heap", "Code", "Stack", "Graphics", "Private Other", "System", "Unknown"):
        match = re.search(r"^\s*" + re.escape(key) + r":\s*(\d+)(?:\s+(\d+))?\s*$", summary, re.M)
        values[key] = {"pssKiB": int(match.group(1)), "rssKiB": int(match.group(2)) if match.group(2) else None} if match else None

    def total(key):
        match = re.search(r"\b" + re.escape(key) + r":\s*(\d+)\b", summary or text)
        return int(match.group(1)) if match else None

    # USS can be derived from the specifically labelled private dirty/clean
    # columns of the detailed TOTAL row, when the standard header is present.
    private = None
    header = re.search(r"^\s*Pss\s+Private\s+Private\s+", text, re.M)
    if header and re.search(r"^\s*Total\s+Dirty\s+Clean\s+", text[header.end():], re.M):
        match = re.search(r"^\s*TOTAL\s+(\d+)\s+(\d+)\s+(\d+)\s+", text[header.end():], re.M)
        if match:
            private = {"privateDirtyKiB": int(match.group(2)), "privateCleanKiB": int(match.group(3))}
    return {"categories": values, "pssKiB": total("TOTAL PSS"), "rssKiB": total("TOTAL RSS"),
            "swapPssKiB": total("TOTAL SWAP PSS"), "private": private}


def summarize(root):
    snapshots = []
    for directory in sorted(root.iterdir()) if root.is_dir() else []:
        if not directory.is_dir():
            continue
        snapshot = {"label": directory.name, "utc": read(directory/"utc.txt").strip() or None,
                    "collectionStatus": read(directory/"status.txt").strip() or None, "processes": []}
        for folder in sorted(directory.glob("pid-*")):
            if not folder.is_dir() or not folder.name[4:].isdigit():
                continue
            row = {"pid": int(folder.name[4:]), "name": read(folder/"process-name.txt").strip() or None,
                   "identityConfirmed": read(folder/"identity.txt").startswith("same PID and process name")}
            # Refuse to characterize a replaced/unconfirmed process.
            if row["identityConfirmed"]:
                status = proc_values(read(folder/"status.txt"), ("VmRSS", "RssAnon", "RssFile", "RssShmem"))
                rollup = proc_values(read(folder/"smaps_rollup.txt"), ("Rss", "Pss", "Pss_Anon", "Pss_File", "Pss_Shmem",
                                                                            "Private_Clean", "Private_Dirty"))
                dump = dump_summary(read(folder/"meminfo.txt"))
                rss, rss_source = (rollup["Rss"], "smaps_rollup") if rollup["Rss"] is not None else (
                    (status["VmRSS"], "proc_status") if status["VmRSS"] is not None else (dump["rssKiB"], "dumpsys_meminfo"))
                pss, pss_source = (rollup["Pss"], "smaps_rollup") if rollup["Pss"] is not None else (dump["pssKiB"], "dumpsys_meminfo")
                if rollup["Private_Clean"] is not None and rollup["Private_Dirty"] is not None:
                    uss, uss_source = rollup["Private_Clean"] + rollup["Private_Dirty"], "smaps_rollup_private_clean_dirty"
                elif dump["private"] is not None:
                    uss, uss_source = sum(dump["private"].values()), "dumpsys_meminfo_private_clean_dirty"
                else:
                    uss, uss_source = None, None
                row.update({"rssKiB": rss, "rssSource": rss_source if rss is not None else None,
                            "pssKiB": pss, "pssSource": pss_source if pss is not None else None,
                            "ussKiB": uss, "ussSource": uss_source,
                            "procStatusKiB": status, "smapsRollupKiB": rollup, "androidMeminfo": dump})
            else:
                row.update({"rssKiB": None, "pssKiB": None, "ussKiB": None})
            snapshot["processes"].append(row)
        snapshots.append(snapshot)
    return {"method": "Per-PID observations in KiB; USS = private clean + dirty, no process aggregation or peak/leak inference.",
            "snapshots": snapshots}


if __name__ == "__main__":
    root, output = map(pathlib.Path, sys.argv[1:])
    output.write_text(json.dumps(summarize(root), indent=2) + "\n")
