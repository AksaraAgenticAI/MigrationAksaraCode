#!/usr/bin/env python3
"""Host evidence parser fixtures: no Android, battery, or production measurements."""
import importlib.util
import pathlib
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("cpu_evidence", pathlib.Path(__file__).with_name("summarize-process-cpu.py"))
cpu = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cpu)


def stat(pid, user, system, start):
    fields = ["S"] + ["0"] * 49
    fields[11], fields[12], fields[19] = map(str, (user, system, start))
    return str(pid) + " (test comm ) with space) " + " ".join(fields)


def row(root, sample, pid, start, user, system, uptime, identity=True, unavailable=False):
    folder = root / f"sample-{sample}" / f"pid-{pid}"
    folder.mkdir(parents=True)
    (folder / "process-name.txt").write_text("io.renaissance.dev")
    (folder / "stat-source.txt").write_text("unavailable" if unavailable else "adb-shell")
    if not unavailable:
        (folder / "stat.txt").write_text(stat(pid, user, system, start))
    if identity:
        (folder / "identity-confirmed.txt").write_text("true")
    (folder / "uptime-before.txt").write_text(f"{uptime} 100.0")
    (folder / "uptime-after.txt").write_text(f"{uptime + 0.02} 100.0")


class CpuEvidenceTest(unittest.TestCase):
    def test_cpu_ticks_cpu_seconds_consecutive_identity_and_missing(self):
        with tempfile.TemporaryDirectory() as t:
            p = pathlib.Path(t)
            (p / "clock-ticks-per-second.txt").write_text("100\n")
            row(p, 1, 42, 11, 50, 20, 20)
            row(p, 2, 42, 11, 90, 30, 22)
            row(p, 3, 42, 99, 4, 5, 24)  # PID reused: no bridge
            row(p, 4, 42, 99, 44, 15, 26, identity=False)
            row(p, 5, 42, 99, 55, 25, 28)  # no bridge across bad identity
            row(p, 6, 42, 99, 65, 35, 30, unavailable=True)
            row(p, 7, 42, 99, 75, 40, 32)  # no bridge across denied stat
            report = cpu.phase_summary(p)
            self.assertEqual(len(report["intervals"]), 1)
            interval = report["intervals"][0]
            self.assertEqual((interval["userTicks"], interval["systemTicks"]), (40, 10))
            self.assertAlmostEqual(interval["elapsedSeconds"], 2)
            self.assertAlmostEqual(interval["cpuSeconds"], 0.5)
            self.assertAlmostEqual(interval["percentOfOneCore"], 25)
            self.assertEqual(report["perProcessSampled"][0]["measuredIntervals"], 1)
            self.assertIsNone(report["observations"][3]["counters"])

    def test_unknown_tick_rate_never_invents_cpu_seconds(self):
        with tempfile.TemporaryDirectory() as t:
            p = pathlib.Path(t)
            row(p, 1, 17, 9, 0, 0, 10)
            row(p, 2, 17, 9, 300, 100, 12)
            report = cpu.phase_summary(p)
            self.assertIsNone(report["clockTicksPerSecond"])
            self.assertEqual(report["intervals"][0]["userTicks"], 300)
            self.assertIsNone(report["intervals"][0]["cpuSeconds"])
            self.assertIsNone(report["perProcessSampled"][0]["sampledMeanPercentOfOneCore"])

    def test_condition_parser_uses_only_actual_labelled_device_values(self):
        with tempfile.TemporaryDirectory() as t:
            p = pathlib.Path(t)
            self.assertIsNone(cpu.battery_thermal(p)["emulatorBattery"]["level"])
            (p / "battery.txt").write_text("  level: 100\n  temperature: 250\n  voltage: 5000\n")
            (p / "thermalservice.txt").write_text("Thermal Status: 0\n")
            values = cpu.battery_thermal(p)
            self.assertEqual(values["emulatorBattery"]["temperatureTenthsC"], 250)
            self.assertEqual(values["thermalStatus"], 0)
            self.assertIsNone(values["emulatorBattery"]["chargeCounterMicroampHours"])
            self.assertIn("NOT physical", values["note"])


if __name__ == "__main__":
    unittest.main()
