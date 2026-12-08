#!/usr/bin/env bash
# Opt-in, disposable offline emulator only. Reuses existing VisualParityTest.
set -euo pipefail
if [[ $# != 4 || "${FORGE_DISPOSABLE_OFFLINE_EMULATOR:-}" != yes ]]; then
  echo "Usage: FORGE_DISPOSABLE_OFFLINE_EMULATOR=yes bash forge/visual-offline.sh emulator-PORT app.apk test.apk NEW_OUTPUT_DIR" >&2
  echo "Use a disposable emulator with host-enforced network isolation and no personal data." >&2
  exit 2
fi
serial=$1; app=$2; test=$3; out=$4
[[ "$serial" =~ ^emulator-[0-9]+$ && -f "$app" && -f "$test" && ! -e "$out" ]] || exit 2
a() { adb -s "$serial" "$@"; }
[[ "$(a get-state)" == device && "$(a shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || exit 2
# Host isolation is a prerequisite; these guest checks are additional safeguards.
[[ "$(a shell settings get global airplane_mode_on | tr -d '\r')" == 1 ]] || exit 2
[[ "$(a shell settings get global wifi_on | tr -d '\r')" == 0 ]] || exit 2
[[ "$(a shell settings get global mobile_data | tr -d '\r')" == 0 ]] || exit 2
mkdir -p "$out"
git rev-parse HEAD > "$out/source-commit.txt"
sha256sum "$app" "$test" > "$out/apk-sha256.txt"
a shell getprop ro.build.fingerprint > "$out/device-fingerprint.txt"
a shell getprop ro.build.version.sdk > "$out/api-level.txt"
a install -r "$app"
a install -r "$test"
trap 'a shell wm size reset >/dev/null || true; a shell wm density reset >/dev/null || true' EXIT
a shell wm density 160
a shell settings put system font_scale 1.0
a shell settings put global window_animation_scale 0
a shell settings put global transition_animation_scale 0
a shell settings put global animator_duration_scale 0
a shell settings put secure immersive_mode_confirmations confirmed
remote=/sdcard/Android/data/my.aksara.nativeapp/files/visual
for spec in '360 800' '390 844' '393 852' '412 915'; do
  read -r width height <<< "$spec"
  a shell wm size "${width}x${height}"
  a shell rm -rf "$remote"
  a shell am instrument -w -r -e class my.aksara.nativeapp.VisualParityTest my.aksara.nativeapp.test/androidx.test.runner.AndroidJUnitRunner > "$out/test-$width.txt"
  grep -Eq '^OK \([1-9][0-9]* tests?\)' "$out/test-$width.txt"
  mkdir "$out/$width"
  a pull "$remote/." "$out/$width/"
  for screen in welcome connection portal thinking attachments streaming chat; do
    [[ -s "$out/$width/$width-$screen.png" && -s "$out/$width/$width-$screen.capture.json" ]] || exit 1
  done
done
# Validate capture dimensions and obstruction metadata before handing evidence to the existing comparator.
python3 - "$out" <<'PY'
import json, pathlib, struct, sys
root = pathlib.Path(sys.argv[1])
for width, height in [(360,800),(390,844),(393,852),(412,915)]:
    for screen in ("welcome","connection","portal","thinking","attachments","streaming","chat"):
        base = root / str(width) / f"{width}-{screen}"
        with base.with_suffix(".png").open("rb") as stream:
            header = stream.read(24)
        if len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
            raise SystemExit(f"Invalid PNG: {base}")
        if struct.unpack(">II", header[16:24]) != (width, height):
            raise SystemExit(f"Capture dimensions mismatch: {base}")
        meta = json.loads(base.with_suffix(".capture.json").read_text())
        if meta.get("systemEducationVisible") is not False or (meta.get("width"), meta.get("height")) != (width,height):
            raise SystemExit(f"Capture metadata mismatch: {base}")
PY
echo "Offline visual capture complete. Compare using existing visual lab with approved matching baseline; capture alone is not visual acceptance."
