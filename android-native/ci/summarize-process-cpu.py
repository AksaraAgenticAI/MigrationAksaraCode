#!/usr/bin/env python3
"""Device per-process CPU counter evidence, not simulated battery or peak CPU."""
import json
import pathlib
import re
import sys


def read(path):
    try:
        return path.read_text(errors="replace").strip()
    except OSError:
        return ""


def clock_rate(value):
    return int(value) if re.fullmatch(r"[1-9][0-9]*", value) else None


def uptime(value):
    match = re.fullmatch(r"(\d+(?:\.\d+)?)\s+\d+(?:\.\d+)?", value)
    return float(match.group(1)) if match else None


def proc_stat(value, pid):
    # /proc/<pid>/stat comm is parenthesized and may contain spaces or ')'.
    # Field 14 utime, 15 stime, 22 starttime; do not count child CPU.
    opening, closing = value.find(" ("), value.rfind(") ")
    if opening < 1 or closing <= opening or value[:opening] != str(pid):
        return None
    fields = value[closing + 2:].split()
    try:
        result = dict(userTicks=int(fields[11]), systemTicks=int(fields[12]), startTicks=int(fields[19]))
        return result if all(x >= 0 for x in result.values()) else None
    except (IndexError, ValueError):
        return None


def phase_summary(directory):
    rate = clock_rate(read(directory / "clock-ticks-per-second.txt"))
    intervals, observations = [], []
    previous = {}
    samples = sorted((p for p in directory.glob("sample-*") if p.is_dir() and p.name[7:].isdigit()),
                     key=lambda p: int(p.name[7:]))
    for sample in samples:
        current = {}
        index = int(sample.name[7:])
        for folder in sorted(sample.glob("pid-*")):
            if not folder.is_dir() or not folder.name[4:].isdigit():
                continue
            pid = int(folder.name[4:])
            name = read(folder / "process-name.txt")
            source = read(folder / "stat-source.txt")
            before, after = (uptime(read(folder / f"uptime-{side}.txt")) for side in ("before", "after"))
            identity = read(folder / "identity-confirmed.txt") == "true"
            counters = proc_stat(read(folder / "stat.txt"), pid) if identity else None
            midpoint = (before + after) / 2 if before is not None and after is not None and 0 <= after-before <= 2 else None
            row = dict(sample=index, pid=pid, name=name or None, source=source or None, identityConfirmed=identity,
                       uptimeSeconds=midpoint, readWindowSeconds=after-before if before is not None and after is not None else None,
                       counters=counters)
            observations.append(row)
            if not counters or not name or midpoint is None:
                continue
            key = (pid, name, counters["startTicks"])
            current[key] = row
            old = previous.get(key)
            if old is None or old["sample"] + 1 != index:
                continue
            elapsed = midpoint - old["uptimeSeconds"]
            user = counters["userTicks"] - old["counters"]["userTicks"]
            system = counters["systemTicks"] - old["counters"]["systemTicks"]
            if elapsed <= 0 or user < 0 or system < 0:
                continue
            cpu_seconds = (user + system) / rate if rate else None
            intervals.append(dict(pid=pid, name=name, processStartTicks=counters["startTicks"],
                                  fromSample=old["sample"], toSample=index, elapsedSeconds=elapsed,
                                  userTicks=user, systemTicks=system, cpuSeconds=cpu_seconds,
                                  percentOfOneCore=100 * cpu_seconds / elapsed if cpu_seconds is not None else None))
        previous = current
    groups = {}
    for interval in intervals:
        key = (interval["pid"], interval["name"], interval["processStartTicks"])
        values = groups.setdefault(key, dict(pid=key[0], name=key[1], processStartTicks=key[2],
                                             measuredIntervals=0, sampledDurationSeconds=0.0,
                                             userTicks=0, systemTicks=0))
        values["measuredIntervals"] += 1
        values["sampledDurationSeconds"] += interval["elapsedSeconds"]
        values["userTicks"] += interval["userTicks"]
        values["systemTicks"] += interval["systemTicks"]
    for values in groups.values():
        seconds = (values["userTicks"] + values["systemTicks"]) / rate if rate else None
        values["sampledCpuSeconds"] = seconds
        values["sampledMeanPercentOfOneCore"] = seconds * 100 / values["sampledDurationSeconds"] if seconds is not None else None
    return dict(clockTicksPerSecond=rate, samples=len(samples), observations=observations, intervals=intervals,
                perProcessSampled=list(groups.values()),
                note="Only consecutive same PID/name/starttime intervals. Percent uses one CPU core (can exceed 100%); "
                     "missing process/tick rate remains unmeasured, no phase total or peak inference.")


def battery_thermal(directory):
    battery = read(directory / "battery.txt")
    thermal = read(directory / "thermalservice.txt")
    values = {}
    for label, key in (("level", "level"), ("voltage", "voltageMillivolts"), ("temperature", "temperatureTenthsC"),
                       ("Charge counter", "chargeCounterMicroampHours"), ("status", "status")):
        match = re.search(r"^\s*" + re.escape(label) + r":\s*(-?\d+)\s*$", battery, re.M | re.I)
        values[key] = int(match.group(1)) if match else None
    status = re.search(r"^\s*(?:Thermal Status|Current thermal status)\s*:\s*(\d+)\s*$", thermal, re.M | re.I)
    return dict(emulatorBattery=values, thermalStatus=int(status.group(1)) if status else None,
                rawFiles=sorted(p.name for p in directory.glob("*.txt") if p.stat().st_size),
                note="Emulator-reported values can be synthetic/constant; NOT physical battery drain, energy, or temperature.")


def summarize(root):
    phases = root / "cpu-phases"
    conditions = root / "device-conditions"
    return dict(method="Ordinary adb debug emulator: sampled /proc stat user/system ticks and device uptime. "
                       "Unmeasured values are null, not zero; no physical power inference.",
                cpuPhases={p.name: phase_summary(p) for p in sorted(phases.iterdir()) if p.is_dir()} if phases.is_dir() else {},
                phaseConditions={p.name: battery_thermal(p) for p in sorted(conditions.iterdir()) if p.is_dir()} if conditions.is_dir() else {})


if __name__ == "__main__":
    root, output = map(pathlib.Path, sys.argv[1:])
    output.write_text(json.dumps(summarize(root), indent=2) + "\n")
