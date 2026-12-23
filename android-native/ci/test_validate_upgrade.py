#!/usr/bin/env python3
"""The upgrade check must fail when the emulator reports a failure. Android's own tools often exit with 0 after one."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

CHECK = Path(__file__).with_name("validate_upgrade.py")
# A scripted phone. FAIL names the one step that goes wrong.
ADB = r'''#!/usr/bin/env python3
import os, sys, pathlib
args, fail = sys.argv[3:], os.environ.get("FAIL", "")
state = pathlib.Path(os.environ["STATE"])
line = " ".join(args)
if args[0] == "install":
    name = pathlib.Path(args[-1]).name
    if name == "foreign.apk":
        if fail == "foreign": state.write_text("2")
        else: print("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"); sys.exit(1)
    elif name == "old.apk" and "-r" in args:
        if fail != "downgrade": print("Failure [INSTALL_FAILED_VERSION_DOWNGRADE]"); sys.exit(1)
    elif name == "new.apk":
        if fail == "update": print("Failure [INSTALL_FAILED_TEST_ONLY]"); sys.exit(1)
        state.write_text("2")
    elif name == "old.apk": state.write_text("1")
elif "instrument" in line:
    phase = args[-2]
    if fail == phase: print("INSTRUMENTATION_STATUS_CODE: -2\nFAILURES!!!\nTests run: 1,  Failures: 1")
    elif fail == phase + "-skipped": print("INSTRUMENTATION_STATUS_CODE: -4\nOK (1 test)")
    else: print("INSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)")
elif "dumpsys" in line:
    first = "2" if fail == "reinstalled" and state.read_text() == "2" else "1"
    print(f"versionCode={state.read_text()} minSdk\nfirstInstallTime={first}\nandroid.permission.RECORD_AUDIO: granted=true")
elif "list packages" in line: print("package:io.renaissance\npackage:io.renaissance.test")
'''


class UpgradeExitCodeTest(unittest.TestCase):
    def check(self, fail=""):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            sdk = folder / "sdk/build-tools/35.0.0"
            sdk.mkdir(parents=True)
            for path, text in ((folder / "adb", ADB), (sdk / "apksigner", "#!/bin/sh\nexit 0\n")):
                path.write_text(text)
                path.chmod(0o755)
            # Real signing has its own tests; here only the exit code of the check matters.
            runner = ("import sys;sys.path.insert(0,sys.argv.pop(1));import sign_release_apk as r;"
                      "r.throwaway_key=lambda *a:{'CORTEX_KEYSTORE_B64':'','CORTEX_KEYSTORE_PASSWORD':'x'};"
                      "r.sign=lambda *a:None;import validate_upgrade as v;v.main()")
            return subprocess.run([sys.executable, "-c", runner, str(CHECK.parent), "n.apk", "n1.apk", "t.apk", "--version-code", "1",
                                   "--serial", "emulator-5554"], capture_output=True, text=True,
                                  env={**os.environ, "PATH": f"{folder}:{os.environ['PATH']}", "ANDROID_HOME": str(folder / "sdk"),
                                       "STATE": str(folder / "state"), "FAIL": fail})

    def test_a_good_upgrade_passes(self):
        result = self.check()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("accepted, one installation, state preserved", result.stdout)

    def test_every_broken_step_fails_the_command(self):
        for step in ("seed", "verify", "seed-skipped", "verify-skipped", "update", "foreign", "downgrade", "reinstalled"):
            with self.subTest(step):
                self.assertNotEqual(self.check(step).returncode, 0)

    def test_a_physical_phone_is_refused(self):
        result = subprocess.run([sys.executable, str(CHECK), "a", "b", "c", "--version-code", "1", "--serial", "R5CT"], capture_output=True)
        self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
