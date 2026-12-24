#!/usr/bin/env python3
"""Temporary: opens each integrated application of an installed APK the way a person does and keeps the reason it stops."""
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

apk, out = sys.argv[1], pathlib.Path(sys.argv[2])
PKG = "io.renaissance.dev"


def adb(*args, timeout=60, binary=False):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return b"" if binary else "timeout"
    return r.stdout if binary else (r.stdout + r.stderr).decode("utf-8", "replace")


def sh(command, timeout=60):
    return adb("shell", command, timeout=timeout)


def shot(name):
    (out / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def nodes():
    sh("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml", 40)
    text = sh("cat /sdcard/w.xml")
    try:
        root = ET.fromstring(text[text.index("<?xml"):] if "<?xml" in text else text)
    except (ET.ParseError, ValueError):
        return []
    found = []
    for n in root.iter("node"):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        found.append((n.get("text") or n.get("content-desc") or "", (x1 + x2) // 2, (y1 + y2) // 2))
    return [f for f in found if f[0]]


def tap(*labels, tries=6):
    for _ in range(tries):
        seen = nodes()
        for label in labels:
            for text, x, y in seen:
                if re.fullmatch(label, text, re.I | re.S):
                    print("  tap", text[:60], x, y)
                    sh(f"input tap {x} {y}")
                    time.sleep(3)
                    return True
        time.sleep(2)
    print("  not found", labels, "on screen:", [t[:50] for t, _, _ in seen][:40])
    return False


def begin(name):
    print("==", name, flush=True)
    adb("logcat", "-b", "all", "-c")


def end(name):
    shot(name)
    print("  screen:", [t[:50] for t, _, _ in nodes()][:30])
    print("  processes:", re.findall(rf"{re.escape(PKG)}\S*", sh("ps -A -o NAME")))
    print("  crash:", adb("logcat", "-d", "-b", "crash")[:9000])
    (out / f"{name}-logcat.txt").write_text(adb("logcat", "-d", "-b", "all"))
    sys.stdout.flush()


adb("root")
time.sleep(4)
adb("wait-for-device")
print(sh("getprop ro.product.cpu.abilist"))
print(adb("install", "-g", "--abi", "arm64-v8a", apk, timeout=600))
sh("settings put global window_animation_scale 0; settings put system screen_off_timeout 1800000")
subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=6", "-f", "lavfi", "-i",
                "sine=frequency=440:duration=6", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-y", "/tmp/clip.mp4"], check=True)
adb("push", "/tmp/clip.mp4", "/sdcard/DCIM/clip.mp4")
sh("content call --uri content://media --method scan_volume --arg external_primary")

for name, activity in {"episteme": "com.aryan.reader.MainActivity", "mochy": "com.mochyy.mochymusic.MainActivity",
                       "warden": "dev.warden.MainActivity", "stream": "org.schabi.newpipe.MainActivity"}.items():
    begin(name)
    print(sh(f"am start -W -n {PKG}/{activity}", 90))
    time.sleep(12)
    shot(name + "-early")
    time.sleep(35)
    end(name)
    sh(f"am force-stop {PKG}")

begin("concat")
print(sh(f"am start -W -n {PKG}/app.concat.editor.MainActivity", 90))
time.sleep(15)
end("concat-open")
tap("New project", ".*new project.*", "Start.*", "Create.*")
time.sleep(6)
end("concat-new")
tap("Add media", ".*add.*", "Import", ".*import.*", ".*media.*")
time.sleep(6)
end("concat-picker")
tap("(Video|Photo|Media).*taken.*", "Video.*", ".*clip.*", "Photo.*")
time.sleep(2)
tap("Add.*", "Done", "Select", tries=2)
time.sleep(30)
end("concat-import")
print(sh(f"run-as {PKG} sh -c 'cat files/app.concat.editor/logs/* | tail -n 200'; cat /data/data/{PKG}/files/app.concat.editor/logs/* | tail -n 200"))
print(sh("ls -t /data/tombstones | head -4; f=$(ls -t /data/tombstones/tombstone_0? | head -1); head -n 90 $f"))
sh(f"am force-stop {PKG}")

begin("hikes")
print(sh(f"am start -W -n {PKG}/my.aksara.nativeapp.MainActivity", 90))
time.sleep(25)
end("aksara")
tap("Dashboard")
time.sleep(3)
tap("Open Hikes.*", ".*Hikes.*")
time.sleep(25)
end("hikes")
print(sh("dumpsys activity exit-info " + PKG)[:9000])
