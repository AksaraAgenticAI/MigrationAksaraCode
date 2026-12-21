#!/usr/bin/env bash
# Fetch the exact upstream source and attested ARM64 release. Fail closed on mismatch.
set -euo pipefail
cd "$(dirname "$0")/.."
PIN=c3d3f4a10c046fd6c834c772b97f7578b46a04a0
TAG=v1.30.11
UPSTREAM=ssfuisu/cortex
APK=Cortex-arm64-v8a-signed.apk
TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT
git init -q "$TEMP/source"
git -C "$TEMP/source" remote add origin "https://github.com/$UPSTREAM.git"
git -C "$TEMP/source" fetch --depth=1 origin "refs/tags/$TAG"
git -C "$TEMP/source" checkout --detach FETCH_HEAD
test "$(git -C "$TEMP/source" rev-parse HEAD)" = "$PIN"
gh release download "$TAG" --repo "$UPSTREAM" --pattern "$APK" --pattern SHA256SUMS.txt --dir "$TEMP"
(
  cd "$TEMP"
  awk -v apk="$APK" '$2==apk || $2=="*"apk {print}' SHA256SUMS.txt > selected.sha256
  test "$(wc -l < selected.sha256)" -eq 1
  sha256sum -c selected.sha256
  gh attestation verify "$APK" --repo "$UPSTREAM" --source-digest "$PIN"
)
OUT=app/build/generated/cortex
rm -rf "$OUT"
mkdir -p "$OUT/java/org/cortex/terminal" "$OUT/assets/cortex-licenses" "$OUT/jniLibs/arm64-v8a"
for part in runtime pty; do
  cp -a "$TEMP/source/app/src/main/java/org/cortex/terminal/$part" "$OUT/java/org/cortex/terminal/"
done
# BootstrapManager uses DocumentPaths.deleteTree for symlink-safe rootfs cleanup.
# Import only the pure helper, not the upstream exported DocumentsProvider.
mkdir -p "$OUT/java/org/cortex/terminal/documents"
cp "$TEMP/source/app/src/main/java/org/cortex/terminal/documents/DocumentPaths.kt" "$OUT/java/org/cortex/terminal/documents/DocumentPaths.kt"
cp "$TEMP/source/LICENSE" "$OUT/assets/cortex-licenses/LICENSE"
if [ -f "$TEMP/source/NOTICE" ]; then cp "$TEMP/source/NOTICE" "$OUT/assets/cortex-licenses/NOTICE"; fi
python3 - "$TEMP/$APK" "$OUT" <<'PY'
import pathlib, sys, zipfile, shutil
apk, out = sys.argv[1], pathlib.Path(sys.argv[2])
with zipfile.ZipFile(apk) as z:
    names = set(z.namelist())
    required = ['assets/bootstrap-arm64.tar.zst', 'assets/libcortex-hook-arm64.so',
                'lib/arm64-v8a/libcortex-exec.so', 'lib/arm64-v8a/libcortex-pty.so']
    for name in required:
        assert name in names, f'Missing upstream component: {name}'
    assert names.intersection({"assets/devpkgs-arm64.tar", "assets/devpkgs-arm64.tar.gz"}), "Missing Cortex glibc development overlay"
    for item in z.infolist():
        name = item.filename
        p = pathlib.PurePosixPath(name)
        if item.is_dir() or '..' in p.parts or p.is_absolute():
            continue
        if name.startswith('assets/') and not ('bootstrap-arm.' in name or 'hook-arm.so' in name):
            target = out / name
        elif name in required[2:]:
            target = out / 'jniLibs' / pathlib.Path(name).relative_to('lib')
        else:
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        with z.open(item) as source, target.open('wb') as dest:
            shutil.copyfileobj(source, dest)
PY
printf 'Cortex %s\nSource: https://github.com/%s/tree/%s\n' "$TAG" "$UPSTREAM" "$PIN" > "$OUT/assets/cortex-licenses/UPSTREAM.txt"
sha256sum "$TEMP/$APK" | awk '{print $1}' > "$OUT/assets/cortex-licenses/upstream-apk.sha256"
echo "Prepared attested Cortex $TAG ARM64 runtime"
