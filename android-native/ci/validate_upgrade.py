#!/usr/bin/env python3
"""Prove on a disposable emulator that build N+1 updates build N in place and keeps its data.

Both unsigned release builds are signed by the production signer with a key made for this run and thrown away.
The emulator proves the Android update contract, not Cortex: the workstation needs a physical ARM64 phone.

  validate_upgrade.py N.apk N1.apk TEST.apk --version-code N --serial emulator-5554
"""
import argparse
import base64
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile

import sign_release_apk as release

PACKAGE = release.APPLICATION_ID
RUNNER = f"{PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"
PERMISSION = "android.permission.RECORD_AUDIO"


def key(directory, name):
    password = secrets.token_hex(16)
    store = directory / f"{name}.p12"
    subprocess.run(["keytool", "-genkeypair", "-keystore", store, "-storetype", "PKCS12", "-alias", "throwaway",
                    "-keyalg", "RSA", "-keysize", "2048", "-validity", "2", "-dname", f"CN=Throwaway {name}",
                    "-storepass:env", "THROWAWAY"], env={**os.environ, "THROWAWAY": password}, check=True, capture_output=True)
    listing = subprocess.run(["keytool", "-list", "-v", "-keystore", store, "-storepass:env", "THROWAWAY"],
                             env={**os.environ, "THROWAWAY": password}, check=True, capture_output=True, text=True).stdout
    return {"CORTEX_KEYSTORE_B64": base64.b64encode(store.read_bytes()).decode(), "CORTEX_KEYSTORE_PASSWORD": password,
            "CORTEX_KEY_ALIAS": "throwaway", "CORTEX_KEY_PASSWORD": password,
            "CORTEX_CERT_SHA256": re.search(r"SHA256: ([0-9A-F:]{95})", listing)[1]}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("old", type=Path)
    parser.add_argument("new", type=Path)
    parser.add_argument("test", type=Path)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()
    # Installing and uninstalling io.renaissance must never touch a phone that holds real data.
    if not re.fullmatch(r"emulator-[0-9]+", args.serial):
        parser.error("Only a disposable emulator may be used")

    def adb(*command, check=True):
        result = subprocess.run(["adb", "-s", args.serial, *map(str, command)], capture_output=True, text=True)
        if check and result.returncode:
            raise SystemExit(f"adb {' '.join(map(str, command[:3]))} failed: {result.stdout}{result.stderr}")
        return result.stdout + result.stderr

    def installed():
        dump = adb("shell", "dumpsys", "package", PACKAGE)
        return {"packages": sorted(line[8:] for line in adb("shell", "pm", "list", "packages", PACKAGE).split()
                                   if line != f"package:{PACKAGE}.test"),
                "version": int(re.search(r"versionCode=(\d+)", dump)[1]),
                "firstInstall": re.search(r"firstInstallTime=(.+)", dump)[1].strip(),
                "permission": bool(re.search(re.escape(PERMISSION) + r": granted=true", dump))}

    def instrument(phase):
        output = adb("shell", "am", "instrument", "-w", "-r", "-e", "class", f"my.aksara.nativeapp.UpgradeContinuityTest#{phase}",
                     "-e", "upgradePhase", phase, RUNNER)
        if "OK (1 test)" not in output or "STATUS_CODE: 0" not in output:
            raise SystemExit(f"{phase} failed:\n{output[-4000:]}")

    with tempfile.TemporaryDirectory(prefix="aksara-upgrade-") as temporary:
        folder = Path(temporary)
        ours, stranger = key(folder, "owner"), key(folder, "stranger")
        old, new, foreign, test = (folder / f"{name}.apk" for name in ("old", "new", "foreign", "test"))
        for identity, source, target, code in ((ours, args.old, old, args.version_code),
                                               (ours, args.new, new, args.version_code + 1),
                                               (stranger, args.new, foreign, args.version_code + 1)):
            os.environ.update(identity)
            release.sign(source, target, code)
        subprocess.run([release.tool("apksigner"), "sign", "--ks", folder / "owner.p12", "--ks-pass", "env:THROWAWAY",
                        "--out", test, args.test], env={**os.environ, "THROWAWAY": ours["CORTEX_KEYSTORE_PASSWORD"]}, check=True)
        for name in (f"{PACKAGE}.test", PACKAGE):
            adb("uninstall", name, check=False)
        try:
            adb("install", old)
            adb("install", test)
            adb("shell", "pm", "grant", PACKAGE, PERMISSION)
            instrument("seed")
            before = installed()
            assert before["version"] == args.version_code and before["permission"], before

            rejected = adb("install", "-r", foreign, check=False)
            assert "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in rejected, rejected
            assert installed() == before, "A rejected update changed the installation"
            print("Update signed by another key: rejected")

            adb("install", "-r", new)
            after = installed()
            assert after == {**before, "version": args.version_code + 1}, (before, after)
            assert after["packages"] == [PACKAGE], after
            instrument("verify")
            print(f"Update {args.version_code} to {args.version_code + 1}: accepted, one installation, state preserved")

            downgraded = adb("install", "-r", old, check=False)
            assert "INSTALL_FAILED_VERSION_DOWNGRADE" in downgraded, downgraded
            print("Older build over a newer one: rejected")
        finally:
            for name in (f"{PACKAGE}.test", PACKAGE):
                adb("uninstall", name, check=False)


if __name__ == "__main__":
    main()
