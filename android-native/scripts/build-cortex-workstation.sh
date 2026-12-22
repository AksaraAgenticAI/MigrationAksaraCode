#!/usr/bin/env bash
# CI-only ARM64 preparation; never run apt, git clone or pip on the phone for the bundled core.
set -euo pipefail
cd "$(dirname "$0")/.."
test "$(uname -m)" = aarch64
out="$PWD/app/build/generated/cortex/assets"
base="$out/bootstrap-arm64.tar.zst"
test -s "$base"
delivery="$(realpath -m "${1:-build/workstation}")"
mkdir -p "$delivery"
# Resolve every build-time Ubuntu package against a fixed signed archive. The
# snapshot must contain the exact package state of the upstream bootstrap and
# development overlay: apt never downgrades, so a snapshot older than the
# bootstrap leaves sibling packages uninstallable. 20261219T190000Z is the first
# hourly snapshot after the Cortex v1.30.11 bootstrap upgrade (2026-12-19 18:24 UTC).
apt_snapshot=20261219T190000Z
# The reviewed Ubuntu tar security source rebuilt below; it must equal the bootstrap's tar.
reviewed_tar=1.35+dfsg-4ubuntu0.5
overlay="$out/devpkgs-arm64.tar"
if [ ! -s "$overlay" ]; then overlay="$out/devpkgs-arm64.tar.gz"; fi
test -s "$overlay"
# Early compatibility gate: verify the snapshot signatures with the bootstrap's own
# archive keyring and report every bootstrap/snapshot version conflict before any
# chroot, compiler or download work. Never fall back to a live mirror.
python3 scripts/check-bootstrap-snapshot.py "$base" "$apt_snapshot" --overlay "$overlay" --report "$delivery/snapshot-compatibility.txt"
# Editable wheels, uv path keys and compiler debug information can record
# the absolute build path. Each hosted runner has its own filesystem; use a
# fixed, exclusively created private path for independent CI builds. Never
# reuse an existing directory, including a symlink or an interrupted build.
if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
  work=/tmp/aksara-workstation-build-v1
  (umask 077; mkdir -- "$work") || { echo "Fresh private workstation staging path required" >&2; exit 1; }
else
  work="$(mktemp -d)"
fi
root="$work/root"
mkdir "$root"
mounted=()
cleanup(){
  local failed=0
  for ((i=${#mounted[@]}-1;i>=0;i--)); do sudo umount "${mounted[i]}" || failed=1; done
  if [ "$failed" = 0 ]; then sudo rm -rf -- "$work"; else echo "Mount cleanup incomplete; leaving staging directory intact" >&2; fi
}
trap cleanup EXIT
sudo tar --zstd -xf "$base" -C "$root"
# Chroot is only the CI build mechanism. Android still uses the original native ELF loader.
sudo mkdir -p "$root"/{proc,dev,etc,opt/aksara,usr/local/bin}
sudo mount -t proc proc "$root/proc"; mounted+=("$root/proc")
# Bind only required device nodes, not the host filesystem.
for name in null zero random urandom; do
  sudo touch "$root/dev/$name"
  sudo mount --bind "/dev/$name" "$root/dev/$name"
  mounted+=("$root/dev/$name")
done
sudo rm -f "$root/etc/resolv.conf"
sudo cp -L /etc/resolv.conf "$root/etc/resolv.conf"
sudo mkdir -p "$root/usr/sbin"
# Cortex already ships its own service-start policy. Preserve it exactly.
policy="$root/usr/sbin/policy-rc.d"
if [ -e "$policy" ] || [ -L "$policy" ]; then
  sudo mv -- "$policy" "$work/original-policy-rc.d"
fi
printf '#!/bin/sh\nexit 101\n' | sudo tee "$root/usr/sbin/policy-rc.d" >/dev/null
sudo chmod 755 "$root/usr/sbin/policy-rc.d"
apt_env=()
inside(){ sudo chroot "$root" /usr/bin/env -i HOME=/root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin DEBIAN_FRONTEND=noninteractive "${apt_env[@]}" "$@"; }
# The fixed snapshot ($apt_snapshot, checked above) resolves every build-time
# package. The shipped Cortex sources remain unchanged for runtime package management.
sudo tee "$root/tmp/aksara-snapshot.sources" >/dev/null <<EOF
Types: deb deb-src
URIs: https://snapshot.ubuntu.com/ubuntu/$apt_snapshot/
Suites: resolute resolute-updates resolute-backports resolute-security
Components: main restricted universe multiverse
Architectures: arm64
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
Check-Valid-Until: no
EOF
# The fixed historical snapshot has intentionally expired validity timestamps;
# archive signatures and package hashes are still mandatory. Never use live
# mirrors as a fallback or leave this temporary configuration in the payload.
sudo tee "$root/tmp/aksara-snapshot.conf" >/dev/null <<'EOF'
Dir::Etc::sourcelist "/tmp/aksara-snapshot.sources";
Dir::Etc::sourceparts "-";
APT::Update::Error-Mode "any";
EOF
apt_env=(APT_CONFIG=/tmp/aksara-snapshot.conf)
sudo find "$root/var/lib/apt/lists" -mindepth 1 -maxdepth 1 -exec rm -rf -- {} +
printf '%s\n' "$apt_snapshot" > "$delivery/apt-snapshot.txt"
inside dpkg --print-architecture | grep -qx arm64
# Preserve the Android-patched glibc and loader. Fail instead of silently upgrading held libraries.
libc_before="$(inside dpkg-query -W -f='${Version}' libc6)"
inside apt-mark hold libc6 libc-bin
# Use the exact upstream development overlay, including real headers, static libraries
# and the reviewed dpkg metadata, before asking apt to resolve compiler dependencies.
sudo python3 scripts/install-cortex-dev-overlay.py "$root" "$overlay"
inside dpkg-query -W libc6-dev libc-dev-bin libcrypt-dev linux-libc-dev rpcsvc-proto
inside apt-get update
# Developer, data/document, media, network and terminal tooling. No recommends/GUI/browser download.
packages=(git git-lfs gh openssh-client binutils gdb patch diffutils nano default-jdk-headless python3-dev python3 python3-venv python3-pip python3-numpy python3-scipy python3-pandas python3-pil python3-matplotlib python3-docx python3-openpyxl python3-lxml python3-xlsxwriter python3-typing-extensions python3-reportlab python3-pytest python3-requests python3-yaml nodejs npm gcc g++ clang rustc cargo golang-go perl ruby php-cli lua5.4 dpkg-dev cmake make ninja-build meson autoconf automake libtool pkg-config ffmpeg imagemagick sqlite3 curl wget aria2 dnsutils iproute2 iputils-ping net-tools netcat-openbsd socat traceroute whois mtr-tiny rsync procps psmisc lsof strace screen bash-completion zsh fish coreutils findutils grep sed gawk less man-db file tree ncdu zip unzip tar gzip bzip2 xz-utils jq yq shellcheck shfmt vim neovim micro tmux htop ripgrep gnupg openssl ca-certificates zstd)
# Retry the same signed snapshot once on transient transport failure. Never advance to a live index.
if ! inside apt-get -s install --no-remove --no-install-recommends "${packages[@]}" > "$delivery/apt-plan.txt"; then
  inside apt-get update
  inside apt-get -s install --no-remove --no-install-recommends "${packages[@]}" > "$delivery/apt-plan.txt" || { cat "$delivery/apt-plan.txt"; exit 100; }
fi
if ! inside apt-get install --no-remove --no-install-recommends -y "${packages[@]}"; then
  echo "APT install failed; retrying the same pinned Ubuntu snapshot once" >&2
  inside apt-get update
  inside apt-get install --no-remove --no-install-recommends -y "${packages[@]}"
fi
# Rebuild the exact reviewed Ubuntu tar in a separate disposable CI chroot.
# Ubuntu build-dep can select uutils in place of GNU coreutils. That solver
# decision must never modify the runtime root. Transfer only the rebuilt deb.
tar_version="$(inside dpkg-query -W -f='${Version}' tar)"
test "$tar_version" = "$reviewed_tar"
gnu_before="$(inside dpkg-query -W -f='${Version}' coreutils-from-gnu)"
test -n "$gnu_before"
inside /usr/bin/ls --version | grep -F 'GNU coreutils'
inside apt-get --no-remove --no-install-recommends -y install libseccomp2
runtime_root="$root"
runtime_mount_count=${#mounted[@]}
root="$work/tar-builder"
mkdir "$root"
sudo tar --zstd -xf "$base" -C "$root"
sudo mkdir -p "$root"/{proc,dev,etc,tmp,usr/sbin}
# The Android base has private temporary-directory permissions. Restore standard
# POSIX /tmp permissions only inside this disposable CI builder for UID 1000.
sudo chown 0:0 "$root/tmp"
sudo chmod 1777 "$root/tmp"
sudo mount -t proc proc "$root/proc"; mounted+=("$root/proc")
for name in null zero random urandom; do
  sudo touch "$root/dev/$name"
  sudo mount --bind "/dev/$name" "$root/dev/$name"
  mounted+=("$root/dev/$name")
done
sudo rm -f "$root/etc/resolv.conf" "$root/usr/sbin/policy-rc.d"
sudo cp -L /etc/resolv.conf "$root/etc/resolv.conf"
printf '#!/bin/sh\nexit 101\n' | sudo tee "$root/usr/sbin/policy-rc.d" >/dev/null
sudo chmod 755 "$root/usr/sbin/policy-rc.d"
sudo cp "$runtime_root/tmp/aksara-snapshot.sources" "$runtime_root/tmp/aksara-snapshot.conf" "$root/tmp/"
sudo find "$root/var/lib/apt/lists" -mindepth 1 -maxdepth 1 -exec rm -rf -- {} +
# Cortex pins rust-coreutils to -1 because it needs ARMv8.1 on Android phones.
# Ubuntu build-essential requires coreutils-from-uutils (rust-coreutils), so
# lift exactly that one pin in this disposable CI builder only. Every other
# Cortex pin (glibc, locales, sudo-rs) stays; the runtime root is not touched.
builder_pins="$root/etc/apt/preferences.d/01cortex-pins"
if [ -e "$builder_pins" ] && grep -q 'rust-coreutils' "$builder_pins"; then
  grep -qx 'Package: rust-coreutils sudo-rs' "$builder_pins"
  test "$(grep -c 'rust-coreutils' "$builder_pins")" = 1
  sudo sed -i 's/^Package: rust-coreutils sudo-rs$/Package: sudo-rs/' "$builder_pins"
  if grep -q 'rust-coreutils' "$builder_pins"; then exit 1; fi
fi
inside apt-mark hold libc6 libc-bin
sudo python3 scripts/install-cortex-dev-overlay.py "$root" "$overlay"
test "$(inside dpkg-query -W -f='${Version}' libc6)" = "$libc_before"
inside apt-get update
# Only the observed provider substitution is permitted in the disposable
# builder. Unknown removals stop the build; runtime installs remain --no-remove.
inside apt-get -s --no-install-recommends build-dep "tar=$tar_version" > "$delivery/tar-build-dep-plan.txt"
awk '$1=="Remv" && $2!="coreutils-from-gnu" {bad=1} END {exit bad}' "$delivery/tar-build-dep-plan.txt"
inside apt-get --no-install-recommends -y build-dep "tar=$tar_version"
inside apt-get --no-remove --no-install-recommends -y install fakeroot
test "$(inside dpkg-query -W -f='${Version}' libc6)" = "$libc_before"
sudo mkdir -p "$root/tmp/aksara-tar-build"
sudo install -m 644 scripts/patch-cortex-tar-source.py "$root/tmp/aksara-tar-build/patch-cortex-tar-source.py"
sudo install -m 644 scripts/test-cortex-tar.py "$root/tmp/aksara-tar-build/test-cortex-tar.py"
inside bash -c 'cd /tmp/aksara-tar-build && apt-get source "tar=$1"' _ "$tar_version"
tar_source="$(sudo find "$root/tmp/aksara-tar-build" -maxdepth 1 -type d -name 'tar-1.35*' -print)"
test -d "$tar_source"
sudo python3 scripts/patch-cortex-tar-source.py "$tar_source" "$tar_version"
sudo tar -C "$root/tmp/aksara-tar-build" -czf "$delivery/tar-cortex-source.tar.gz" "$(basename "$tar_source")" patch-cortex-tar-source.py test-cortex-tar.py
sudo chown "$(id -u):$(id -g)" "$delivery/tar-cortex-source.tar.gz"
# GNU tar configure explicitly refuses root. Compile as an unprivileged
# numeric UID in the isolated builder; fakeroot is build-only.
sudo chown -R 1000:1000 "$root/tmp/aksara-tar-build"
sudo chroot --userspec=1000:1000 --groups=1000 "$root" /usr/bin/env -i \
  HOME=/tmp/aksara-tar-build PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
  bash -c 'set -e; test "$(id -u)" = 1000; test -w /tmp; probe="$(mktemp -d /tmp/aksara-tar-probe.XXXXXX)"; mkfifo "$probe/jobserver"; rm "$probe/jobserver"; rmdir "$probe"; cd "/tmp/aksara-tar-build/$1"; export ac_cv_func_openat2=no; dpkg-buildpackage -b -us -uc -j2' _ "$(basename "$tar_source")"
tar_deb="$(sudo find "$root/tmp/aksara-tar-build" -maxdepth 1 -type f -name 'tar_*+aksara1_arm64.deb' -print)"
test -f "$tar_deb"
test "$(inside dpkg-deb -f "/tmp/aksara-tar-build/$(basename "$tar_deb")" Package)" = tar
test "$(inside dpkg-deb -f "/tmp/aksara-tar-build/$(basename "$tar_deb")" Architecture)" = arm64
test "$(inside dpkg-deb -f "/tmp/aksara-tar-build/$(basename "$tar_deb")" Version)" = "$tar_version+aksara1"
sudo mkdir -p "$runtime_root/tmp/aksara-tar-build"
sudo install -m 644 "$tar_deb" "$runtime_root/tmp/aksara-tar-build/tar.deb"
sudo install -m 644 scripts/test-cortex-tar.py "$runtime_root/tmp/aksara-tar-build/test-cortex-tar.py"
while ((${#mounted[@]} > runtime_mount_count)); do
  i=$((${#mounted[@]}-1))
  sudo umount "${mounted[i]}"
  unset 'mounted[i]'
done
sudo rm -rf -- "$root"
root="$runtime_root"
# The builder-only pin change must never reach the delivered runtime root.
runtime_pins="$root/etc/apt/preferences.d/01cortex-pins"
if [ -e "$runtime_pins" ]; then
  tar --zstd -xOf "$base" etc/apt/preferences.d/01cortex-pins | cmp - "$runtime_pins"
fi
inside dpkg -i /tmp/aksara-tar-build/tar.deb
test "$(inside dpkg-query -W -f='${Version}' tar)" = "$tar_version+aksara1"
test "$(inside dpkg-query -W -f='${Version}' coreutils-from-gnu)" = "$gnu_before"
inside /usr/bin/ls --version | grep -F 'GNU coreutils'
test "$(inside dpkg-query -W -f='${Version}' libc6)" = "$libc_before"
inside python3 /tmp/aksara-tar-build/test-cortex-tar.py > "$delivery/tar-compatibility-smoke.txt"
grep -qx CORTEX_TAR_COMPAT_OK "$delivery/tar-compatibility-smoke.txt"
sudo rm -rf "$root/tmp/aksara-tar-build"
# Evidence must name the requested immutable archive, not a silently retained
# live mirror or stale list. The release files are authenticated by APT above.
inside apt-get indextargets --format '$(URI)' > "$delivery/apt-index-uris.txt"
awk -v prefix="https://snapshot.ubuntu.com/ubuntu/$apt_snapshot/" 'NF {n++; if(index($0,prefix)!=1) bad=1} END {exit(n==0||bad)}' "$delivery/apt-index-uris.txt"
(
  cd "$root/var/lib/apt/lists"
  sudo find . -maxdepth 1 -type f -name '*InRelease' -print0 | LC_ALL=C sort -z | sudo xargs -0 -r sha256sum
) > "$delivery/apt-index-sha256.txt"
test "$(wc -l < "$delivery/apt-index-sha256.txt")" -ge 4

# GitHub CLI 2.46.0's upstream safeexec delegates to Go os/exec.LookPath.
# In the Android-hosted Linux guest, Go calls faccessat2(AT_EACCESS), which
# Android seccomp terminates with SIGSYS. Build the same pinned upstream CLI
# on the trusted ARM64 CI host with a narrow os.Stat-based PATH resolver.
gh_version=2.46.0
gh_commit=b54f7a3bde50df3c31fdd68b638a0c0378a0ad58
gh_build_date=2024-03-20
gh_source="$work/gh-cli"
safeexec_module="$PWD/tools/cortex-gh-safeexec"
test -f "$safeexec_module/go.mod"
command -v go >/dev/null
git clone --depth 1 --branch "v$gh_version" https://github.com/cli/cli.git "$gh_source"
test "$(git -C "$gh_source" rev-parse HEAD)" = "$gh_commit"
(
  cd "$safeexec_module"
  go test ./...
)
(
  cd "$gh_source"
  go mod edit -replace="github.com/cli/safeexec=$safeexec_module"
  CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -buildvcs=false \
    -ldflags="-s -w -X github.com/cli/cli/v2/internal/build.Version=$gh_version -X github.com/cli/cli/v2/internal/build.Date=$gh_build_date" \
    -o "$work/gh" ./cmd/gh
)
"$work/gh" --version | grep -F "gh version $gh_version"
sudo install -m 755 "$work/gh" "$root/usr/bin/gh"
install -m 755 "$work/gh" "$delivery/gh-linux-arm64"
test "$(inside dpkg-query -W -f='${Version}' libc6)" = "$libc_before"
# Put Git at the first standard guest PATH entry so Go-based gh can resolve it reliably.
sudo ln -sfn /usr/bin/git "$root/usr/local/bin/git"
# Ship the browser launcher in the sealed rootfs; runtime asset staging is not a boot prerequisite.
sudo install -m 755 app/src/cortex/assets/cortex-foundation/aksara-browser "$root/usr/local/bin/aksara-browser"
sudo ln -sfn aksara-browser "$root/usr/local/bin/xdg-open"
# Verify the patched Go resolver inside the sealed guest with the exact
# gh -> Git config path, without network access or real account credentials.
sudo mkdir -p "$root/tmp/aksara-gh-smoke/home" "$root/tmp/aksara-gh-smoke/config"
sudo unshare --net -- chroot "$root" /usr/bin/env -i \
  HOME=/tmp/aksara-gh-smoke/home \
  PATH=/usr/local/bin:/usr/bin:/bin \
  GH_CONFIG_DIR=/tmp/aksara-gh-smoke/config \
  GIT_CONFIG_GLOBAL=/tmp/aksara-gh-smoke/gitconfig \
  GH_TOKEN=aksara-local-exec-probe \
  gh auth setup-git --hostname github.com --force
sudo chroot "$root" /usr/bin/env -i \
  GIT_CONFIG_GLOBAL=/tmp/aksara-gh-smoke/gitconfig \
  git config --get-all credential.https://github.com.helper | grep -q 'gh auth git-credential'
sudo rm -rf "$root/tmp/aksara-gh-smoke"
inside dpkg --audit > "$delivery/dpkg-audit.txt"
test ! -s "$delivery/dpkg-audit.txt"
inside dpkg-query -W -f='${Package}\t${Version}\t${Architecture}\n' > "$delivery/ubuntu-packages.tsv"
# Version-pinned npm distribution, not the standalone executable with its own Node.
# Require an independently cross-checked Corepack SHA-512 pin, live registry metadata and the actual archive to agree.
pnpm_version=10.34.7
pnpm_archive="pnpm-$pnpm_version.tgz"
pnpm_integrity="$(inside npm --cache /tmp/aksara-pnpm-cache --registry https://registry.npmjs.org view "pnpm@$pnpm_version" dist.integrity)"
pnpm_expected='sha512-upirxYVTmTM3W1lx9LxtbHOhtLftxKh559EC/lQj0eAjCdZ8YKEfBJVQk6luUhrZw7E4zdZUylvlY/N4s65IvQ=='
test "$pnpm_integrity" = "$pnpm_expected" || { echo "pnpm registry integrity differs from the pinned digest" >&2; exit 1; }
inside npm --cache /tmp/aksara-pnpm-cache --registry https://registry.npmjs.org pack --ignore-scripts --pack-destination /tmp "pnpm@$pnpm_version"
actual="sha512-$(sudo openssl dgst -sha512 -binary "$root/tmp/$pnpm_archive" | openssl base64 -A)"
test "$actual" = "$pnpm_integrity"
sudo install -m 644 "$root/tmp/$pnpm_archive" "$root/opt/aksara/$pnpm_archive"
sudo cat "$root/opt/aksara/$pnpm_archive" > "$delivery/$pnpm_archive"
inside npm --cache /tmp/aksara-pnpm-cache --offline install --global --prefix /usr/local --ignore-scripts --omit=optional --no-audit --no-fund "/opt/aksara/$pnpm_archive"
test "$(inside pnpm --version)" = "$pnpm_version"
printf 'pnpm\t%s\tnpm-registry\t%s\n' "$pnpm_version" "$pnpm_integrity" >> "$delivery/ubuntu-packages.tsv"
sudo rm -rf -- "$root/tmp/aksara-pnpm-cache" "$root/tmp/$pnpm_archive"
# Ubuntu resolute has no python3-pptx; install the exact upstream pure-Python wheel in CI.
wheel=python_pptx-1.0.2-py3-none-any.whl
curl -fL --retry 4 --connect-timeout 20 "https://files.pythonhosted.org/packages/d9/4f/00be2196329ebbff56ce564aa94efb0fbc828d00de250b1980de1a34ab49/$wheel" -o "$work/$wheel"
printf '%s  %s\n' 160838e0b8565a8b1f67947675886e9fea18aa5e795db7ae531606d68e785cba "$work/$wheel" | sha256sum -c -
sudo install -m 644 "$work/$wheel" "$root/tmp/$wheel"
# Install alongside Ubuntu's apt-provided NumPy, not the non-relocatable /usr/local site.
python_site="$(inside /usr/bin/python3 -c 'import numpy,pathlib; print(pathlib.Path(numpy.__file__).parent.parent)')"
case "$python_site" in /usr/lib/python*/dist-packages) ;; *) echo "Unexpected Python site: $python_site"; exit 1;; esac
inside /usr/bin/python3 -m pip install --break-system-packages --no-deps --no-index --no-cache-dir --target "$python_site" "/tmp/$wheel"
# Retain the small integrity-pinned wheel as a separate APK repair asset.
install -m 644 "$work/$wheel" "$delivery/$wheel"
sudo install -m 644 "$work/$wheel" "$root/opt/aksara/$wheel"
sudo rm -f "$root/tmp/$wheel"
printf 'python-pptx\t1.0.2\tpure-python-wheel\tsha256:160838e0b8565a8b1f67947675886e9fea18aa5e795db7ae531606d68e785cba\n' >> "$delivery/ubuntu-packages.tsv"
inside python3 -c 'import numpy, scipy, pandas, PIL, matplotlib, docx, openpyxl, pptx, reportlab, sqlite3; from pptx import Presentation; assert Presentation() is not None'
# Known OpenCode artifact, same pin as the existing installer.
curl -fL --retry 4 --connect-timeout 20 https://github.com/anomalyco/opencode/releases/download/v2.4.0/opencode-linux-arm64.tar.gz -o "$work/opencode.tgz"
printf '%s  %s\n' fed468566215fd38b26abab99018240c0d30772d3f45aee25621664ceff7e360 "$work/opencode.tgz" | sha256sum -c -
member="$(tar -tzf "$work/opencode.tgz" | awk '/(^|\/)opencode$/ {print}')"
test "$(printf '%s\n' "$member" | wc -l)" = 1
case "$member" in /*|*..*|'') exit 1;; esac
tar -xOzf "$work/opencode.tgz" "$member" > "$work/opencode"
sudo install -m 755 "$work/opencode" "$root/usr/local/bin/opencode"
inside opencode --version
# Hermes' own sealed Linux payload: relative launchers, locked tools, dependencies, offline uv cache.
pin=8fc0374447313e276f6b9a2764bfc750190c966a
git init -q "$work/hermes-src"
git -C "$work/hermes-src" remote add origin https://github.com/NousResearch/hermes-agent.git
git -C "$work/hermes-src" fetch --depth=1 origin "$pin"
git -C "$work/hermes-src" checkout --detach FETCH_HEAD
test "$(git -C "$work/hermes-src" rev-parse HEAD)" = "$pin"
# Upstream compiles with the staged CPython but checks cache_from_source with
# the host interpreter (different cache tag on Ubuntu 24.04). Run coverage in
# the exact same isolated staged interpreter, including syntax validation.
# Only patch the CI builder checkout; git snapshot still uses the verified pin.
python3 - "$work/hermes-src/scripts/bundles/bytecode.py" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
source = p.read_text(encoding="utf-8")
old = "        missing, _unparseable = _uncovered(source_root)"
new = '''        import json
        coverage = subprocess.check_output(
            [str(python), "-I", "-c",
             "import json, runpy, sys; from pathlib import Path; "
             "missing, skipped = runpy.run_path(sys.argv[1])['_uncovered'](Path(sys.argv[2])); "
             "print(json.dumps([[str(p) for p in missing], skipped]))",
             str(Path(__file__).resolve()), str(source_root)],
            text=True, timeout=30 * 60, stdin=subprocess.DEVNULL)
        paths, _unparseable = json.loads(coverage)
        missing = [Path(p) for p in paths]'''
if source.count(old) != 1:
    raise SystemExit("Hermes bytecode upstream contract changed; review pinned builder patch")
patched = source.replace(old, new, 1)
compile(patched, str(p), "exec")
p.write_text(patched, encoding="utf-8")
PY
# Baked unchecked-hash bytecode otherwise records the random mktemp staging
# path in co_filename. Strip the full payload root and use the canonical
# in-distro installation path; preserve the compiled code and cache coverage.
python3 - "$work/hermes-src/scripts/bundles/bytecode.py" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
source = p.read_text(encoding="utf-8")
old = '"--invalidation-mode", "unchecked-hash", str(source_root)'
new = '"--invalidation-mode", "unchecked-hash", "-s", str(root), "-p", "/opt/aksara/hermes", str(source_root)'
if source.count(old) != 1:
    raise SystemExit("Hermes compileall path contract changed")
patched = source.replace(old, new, 1)
compile(patched, str(p), "exec")
p.write_text(patched, encoding="utf-8")
PY
# Android phones do not provide the NVIDIA CUDA runtime. Keep CPU and Vulkan,
# plus every other upstream tool; omit the incompatible CUDA accelerator before
# staging, so upstream facts, locks and manifest are still generated honestly.
python3 - "$work/hermes-src/scripts/bundles/native.py" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
s = p.read_text(encoding="utf-8")
old = '    if "python" not in names:'
new = '    if target == "linux-arm64":\n        names = [name for name in names if name != "llamacpp-cuda"]\n' + old
if s.count(old) != 1:
    raise SystemExit("Hermes package selection contract changed")
s = s.replace(old, new, 1)
compile(s, str(p), "exec")
p.write_text(s, encoding="utf-8")
PY
(
 cd "$work/hermes-src"
 # Use upstream's standalone staging entry point: it isolates HOME, HERMES_HOME,
 # HERMES_RUNTIME_DIR, XDG state and UV cache before PM resolves dependent tools.
 # Invoking native.main directly leaves npm looking in the ambient tool store.
 # Give source-aware compilers/build backends the same upstream revision epoch.
 # Do not rewrite the uv repair cache or installed package timestamps after staging.
 # Give build subprocesses a stable parent for temporary paths, while keeping
 # uv's own unique revision/temporary names and on-disk metadata intact.
 mkdir -m 700 "$work/hermes-tmp"
 export TMPDIR="$work/hermes-tmp"
 export SOURCE_DATE_EPOCH="$(git show -s --format=%ct "$pin")" TZ=UTC PYTHONHASHSEED=0
 [[ "$SOURCE_DATE_EPOCH" =~ ^[0-9]+$ ]]
 export UV_CACHE_DIR="$work/uv-cache" PYTHONUNBUFFERED=1
 python3 -B - "$work/hermes" "$pin" <<'PY'
import sys
from argparse import Namespace
from scripts.bundles.native import stage_native
raise SystemExit(stage_native(Namespace(out=sys.argv[1],ref=sys.argv[2],frontends={})))
PY
)
test -s "$work/hermes/manifest.json"
# Smoke the actual upstream launch contract after relocation with network disabled.
sudo unshare --net -- runuser -u "$(id -un)" -- env PATH="$PATH" bash "$work/hermes-src/scripts/smoke-payload.sh" "$work/hermes"
sudo mv "$work/hermes" "$root/opt/aksara/hermes"
# No CI home, credential, gateway session or API key is included.
sudo install -m 755 /dev/stdin "$root/usr/local/bin/hermes" <<'WRAPPER'
#!/bin/bash
set -e
payload="${CORTEX_ROOT:-}/opt/aksara/hermes"
export HERMES_HOME="${HERMES_HOME:-$HOME/.hermes}"
# One-time migration for this Cortex profile. Preserve provider credentials and
# allow later user tool changes; never overwrite the profile on every launch.
marker="$HERMES_HOME/.aksara-full-toolsets-v1"
if [ ! -f "$marker" ]; then
  mkdir -p "$HERMES_HOME"
  # Hermes 2026.9.24 configures toolsets through config.yaml; "hermes tools"
  # is an interactive per-tool UI, not a "tools enable" subcommand.
  /usr/bin/python3 - "$HERMES_HOME/config.yaml" <<'PY'
from pathlib import Path
import sys
import yaml

path = Path(sys.argv[1])
path.parent.mkdir(parents=True, exist_ok=True)
try:
    config = yaml.safe_load(path.read_text(encoding="utf-8")) if path.is_file() else {}
except (OSError, yaml.YAMLError) as exc:
    raise SystemExit(f"Cannot safely update Hermes toolset config: {exc}")
if config is None:
    config = {}
if not isinstance(config, dict):
    raise SystemExit("Hermes config.yaml must contain a YAML mapping")
# Hermes ignores the deprecated top-level "toolsets" key. CLI tools are
# selected through platform_toolsets.cli; preserve every other platform.
platform_toolsets = config.get("platform_toolsets", {})
if platform_toolsets is None:
    platform_toolsets = {}
if not isinstance(platform_toolsets, dict):
    raise SystemExit("Hermes platform_toolsets must be a YAML mapping")
toolsets = platform_toolsets.get("cli", ["hermes-cli"])
if isinstance(toolsets, str):
    toolsets = [toolsets]
if not isinstance(toolsets, list) or not all(isinstance(item, str) for item in toolsets):
    raise SystemExit("Hermes platform_toolsets.cli must be a list of names")
for name in ("hermes-cli", "video", "video_gen", "x_search", "stt", "kanban", "context_engine", "a2a"):
    if name not in toolsets:
        toolsets.append(name)
platform_toolsets["cli"] = toolsets
config["platform_toolsets"] = platform_toolsets
temp = path.with_name(path.name + ".aksara-tmp")
temp.write_text(yaml.safe_dump(config, sort_keys=False), encoding="utf-8")
temp.replace(path)
PY
  bash "$payload/bin/hermes" config set stt.enabled true >&2
  touch "$marker"
fi
exec bash "$payload/bin/hermes" "$@"
WRAPPER
# Expose pinned UV/Bun if the sealed store contains these commands. The manifest smoke verifies them
# through the official Hermes payload; don't create dangling global links.
for tool in uv uvx bun; do
  candidate="$(sudo find "$root/opt/aksara/hermes/tools" -type f -name "$tool" -perm -u+x -print -quit)"
  if [ -n "$candidate" ]; then
    # /usr/local/bin -> /opt needs three parent components.
    sudo ln -sfn "../../../${candidate#"$root/"}" "$root/usr/local/bin/$tool"
  fi
done
sudo install -m 755 app/src/cortex/assets/cortex-foundation/aksara-workstation "$root/usr/local/bin/aksara-workstation"
sudo install -m 755 app/src/cortex/assets/cortex-foundation/aksara-pkg "$root/usr/local/bin/pkg"
sudo install -m 755 app/src/cortex/assets/cortex-foundation/aksara-capabilities "$root/usr/local/bin/aksara-capabilities"
sudo install -m 755 app/src/cortex/assets/cortex-foundation/aksara-setup-storage "$root/usr/local/bin/aksara-setup-storage"
sudo install -m 755 app/src/cortex/assets/cortex-foundation/aksara-native "$root/usr/local/bin/aksara-native"
# Go: GOROOT discovery for the -trimpath distribution build under the Native ELF Loader.
sudo install -m 755 app/src/cortex/assets/cortex-foundation/go "$root/usr/local/bin/go"
sudo install -m 755 app/src/cortex/assets/cortex-foundation/gh "$root/usr/local/bin/gh"
printf '%s\n' "$pin" | sudo tee "$root/opt/aksara/workstation.revision" >/dev/null
# Validate the relocated bundle inside the prepared Ubuntu root with no network or provider.
if sudo unshare --net -- chroot "$root" /usr/bin/env -i HOME=/home PATH=/usr/local/bin:/usr/bin:/bin HERMES_HOME=/home/.hermes HERMES_DISABLE_LAZY_INSTALLS=1 UV_OFFLINE=1 bash /usr/local/bin/aksara-workstation > "$delivery/offline-smoke.txt" 2>&1; then
  cat "$delivery/offline-smoke.txt"
else
  status=$?
  echo "Aksara workstation offline smoke failed (exit $status); complete diagnostics follow:" >&2
  cat "$delivery/offline-smoke.txt" >&2
  exit "$status"
fi
sudo unshare --net -- chroot "$root" /usr/bin/env -i HOME=/home PATH=/usr/local/bin:/usr/bin:/bin HERMES_HOME=/home/.hermes HERMES_DISABLE_LAZY_INSTALLS=1 UV_OFFLINE=1 hermes tools list | sed -E 's/\x1B\[[0-9;]*m//g' | tee "$delivery/hermes-toolsets.txt"
# Validate the profile configuration separately from runtime capability gates.
# Video/X search/context engine/A2A may legitimately remain unavailable until the
# user adds provider credentials or installs the corresponding plugin. STT is a
# config-only capability, not a CLI toolset, so inspect its own switch.
sudo python3 - "$root/home/.hermes/config.yaml" <<'PY'
from pathlib import Path
import sys
import yaml

path = Path(sys.argv[1])
if not path.is_file():
    raise SystemExit("Hermes profile config was not created")
config = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
if not isinstance(config, dict):
    raise SystemExit("Hermes profile config is not a YAML mapping")
platforms = config.get("platform_toolsets")
if not isinstance(platforms, dict):
    raise SystemExit("Hermes platform_toolsets config is missing")
cli = platforms.get("cli")
if not isinstance(cli, list):
    raise SystemExit("Hermes CLI platform toolsets are missing")
for name in ("video", "video_gen", "x_search", "kanban", "context_engine", "a2a"):
    if name not in cli:
        raise SystemExit(f"Hermes CLI optional toolset was not persisted: {name}")
if (config.get("stt") or {}).get("enabled") is not True:
    raise SystemExit("Hermes STT config-only capability is not enabled")
PY
# The default CLI core must actually resolve. Provider/plugin-gated optional
# toolsets are recorded above but are not falsely treated as installed backends.
for name in web browser terminal file code_execution vision image_gen tts skills todo memory session_search connections clarify delegation cronjob computer_use; do
  grep -Eq "enabled[[:space:]]+$name[[:space:]]" "$delivery/hermes-toolsets.txt" || { echo "Hermes core toolset not enabled: $name"; exit 1; }
done
# Cold audit 47759687362 identified 101 drifting python-pptx caches.
# Compile the exact pinned wheel's installed sources inside the guest, with
# checked-hash invalidation and canonical in-guest filenames (no staging path).
# This keeps useful bytecode and does not alter any package source or repair cache.
inside /usr/bin/python3 -m compileall -q -f --invalidation-mode checked-hash "$python_site/pptx"
inside /usr/bin/python3 -B -c 'import pathlib, importlib.util, struct, pptx; root=pathlib.Path(pptx.__file__).parent; caches=list(root.rglob("*.pyc")); assert caches; assert all(p.read_bytes()[:4]==importlib.util.MAGIC_NUMBER and struct.unpack("<I",p.read_bytes()[4:8])[0]==3 for p in caches)'
# Retain package copyright notices; no user profiles, package caches or CI credentials.
inside apt-get clean
apt_env=()
sudo rm -f "$root/tmp/aksara-snapshot.sources" "$root/tmp/aksara-snapshot.conf"
sudo rm -f "$policy" "$root/etc/resolv.conf"
if [ -e "$work/original-policy-rc.d" ] || [ -L "$work/original-policy-rc.d" ]; then
  sudo mv -- "$work/original-policy-rc.d" "$policy"
fi
sudo rm -rf "$root/var/lib/apt/lists/"* "$root/root/.cache" "$root/home/.hermes" "$root/home/.cache"

# Cold-build report 47746971369 identified build-smoke artifacts below.
# Preserve Hermes's sealed uv cache, bytecode, package metadata and tool payloads:
# those participate in offline recovery and must be normalized at their source.
sudo rm -rf -- "$root/home/.npm/_logs" "$root/home/.local/share/opencode/log" \
  "$root/root/.local/share/opencode/log" "$root/tmp/node-compile-cache"
# Logs from APT/dpkg are build-only; retain their parent directories for runtime.
sudo rm -f -- "$root/var/log/apt/history.log" "$root/var/log/apt/term.log" \
  "$root/var/log/alternatives.log" "$root/var/log/dpkg.log"
# Detach all temporary mounts BEFORE walking the rootfs; /proc contains host kernel
# magic links that cannot (and must never) be rewritten. Pop each successful mount
# so the EXIT trap retries only the mounts that still exist on a failure.
while ((${#mounted[@]})); do
  i=$((${#mounted[@]}-1))
  sudo umount "${mounted[i]}"
  unset 'mounted[i]'
done
# Normalize absolute Linux symlinks exactly within the staged rootfs; never resolve them on the host.
sudo python3 - "$root" <<'PY'
import os,sys
root=os.path.abspath(sys.argv[1])
for directory, dirs, files in os.walk(root,followlinks=False):
    if directory == root:
        dirs[:] = [name for name in dirs if name not in {"proc", "dev", "sys", "run"}]
    for name in dirs+files:
        p=os.path.join(directory,name)
        if not os.path.islink(p): continue
        dest=os.readlink(p)
        if dest.startswith("/"):
            target=os.path.join(root,os.path.normpath(dest).lstrip("/"))
            os.unlink(p)
            os.symlink(os.path.relpath(target,directory),p)
PY
sudo mkdir -p "$root/var/lib/apt/lists/partial"
# Native extractor handles a tar.zst; no separate user download. Keep under GitHub single asset cap.
sudo du -x -h -d 2 "$root" | sort -hr | head -n 80 > "$delivery/rootfs-size.txt" || true
cat "$delivery/rootfs-size.txt"
sudo tar --sort=name --format=gnu --numeric-owner --owner=0 --group=0 --exclude='./dev/*' --exclude='./proc/*' --exclude='./sys/*' --exclude='./run/*' -C "$root" -cf - . | zstd -T2 -19 -o "$delivery/bootstrap-arm64.tar.zst"
zstd -t "$delivery/bootstrap-arm64.tar.zst"
# Test the actual final archive after normalization, not just the pre-seal staging tree.
# Remove the disposable staging root first to avoid doubling peak disk consumption.
sudo rm -rf -- "$root"
mkdir "$root"
sudo tar --zstd -xf "$delivery/bootstrap-arm64.tar.zst" -C "$root"
sudo mount -t proc proc "$root/proc"; mounted+=("$root/proc")
for name in null zero random urandom; do
  sudo touch "$root/dev/$name"
  sudo mount --bind "/dev/$name" "$root/dev/$name"
  mounted+=("$root/dev/$name")
done
sudo unshare --net -- chroot "$root" /usr/bin/env -i HOME=/home PATH=/usr/local/bin:/usr/bin:/bin HERMES_HOME=/home/.hermes HERMES_DISABLE_LAZY_INSTALLS=1 UV_OFFLINE=1 bash /usr/local/bin/aksara-workstation > "$delivery/final-archive-smoke.txt"
grep -qx WORKSTATION_LOCAL_OK "$delivery/final-archive-smoke.txt"
# The package database as it is delivered, and as the runtime's first start leaves it (disposable QA root only).
bash scripts/verify-cortex-package-db.sh "$root" "$out/../java/org/cortex/terminal/runtime/AptConfigurator.kt" | tee -a "$delivery/final-archive-smoke.txt"
grep -qx CORTEX_PACKAGE_DB_OK "$delivery/final-archive-smoke.txt"
# The composer's command lookup against this image's own Bash completion, Make, Git and package database.
bash scripts/verify-cortex-command-evidence.sh "$root" | tee -a "$delivery/final-archive-smoke.txt"
grep -qx CORTEX_COMMAND_EVIDENCE_OK "$delivery/final-archive-smoke.txt"
# Repeat the ENOSYS workload against the actual sealed/re-extracted tar.
# This fixture lives only in the disposable QA root, not in the shipped archive.
sudo install -m 644 scripts/test-cortex-tar.py "$root/tmp/test-cortex-tar.py"
sudo unshare --net -- chroot "$root" /usr/bin/env -i HOME=/home PATH=/usr/local/bin:/usr/bin:/bin python3 /tmp/test-cortex-tar.py > "$delivery/final-tar-compatibility-smoke.txt"
grep -qx CORTEX_TAR_COMPAT_OK "$delivery/final-tar-compatibility-smoke.txt"
sudo rm -f "$root/tmp/test-cortex-tar.py"
# Simulate the owner-device missing module on the disposable re-extracted tree.
# The shipped archive remains immutable. A repair must succeed without networking.
sudo rm -rf -- "$root$python_site/pptx" "$root$python_site/python_pptx-1.0.2.dist-info"
# Simulate an older workstation that did not ship PNPM, in this disposable QA tree only.
sudo rm -f -- "$root/usr/local/bin/pnpm" "$root/usr/local/bin/pnpx"
sudo rm -rf -- "$root/usr/local/lib/node_modules/pnpm"
if inside sh -c 'command -v pnpm'; then echo "Unexpected alternate PNPM installation" >&2; exit 1; fi
if inside /usr/bin/python3 -c 'import pptx' 2>/dev/null; then
  echo "Repair fixture still has an alternate PPTX installation" >&2; exit 1
fi
sudo unshare --net -- chroot "$root" /usr/bin/env -i HOME=/home PATH=/usr/local/bin:/usr/bin:/bin CORTEX_ROOT=/ HERMES_HOME=/home/.hermes HERMES_DISABLE_LAZY_INSTALLS=1 UV_OFFLINE=1 bash /usr/local/bin/aksara-workstation --runtime > "$delivery/offline-repair-smoke.txt"
grep -q 'PPTX repair: attempting bundled wheel' "$delivery/offline-repair-smoke.txt"
grep -qx 'PPTX ROUNDTRIP PASS' "$delivery/offline-repair-smoke.txt"
grep -q 'PNPM repair: attempting bundled package' "$delivery/offline-repair-smoke.txt"
grep -qx WORKSTATION_LOCAL_OK "$delivery/offline-repair-smoke.txt"
bytes="$(stat -c %s "$delivery/bootstrap-arm64.tar.zst")"
# Online payload is independent of APK size. Keep 47,483,648 bytes below the
# GitHub release asset ceiling (2 GiB); larger payloads require segmented delivery.
test "$bytes" -lt 2100000000 || { echo "Workstation exceeds online single-asset budget: $bytes; segmented delivery required"; exit 1; }
python3 - "$delivery" "$bytes" "$pin" "$apt_snapshot" "$gh_commit" "$pnpm_expected" "$base" "$overlay" "$out/cortex-licenses/upstream-apk.sha256" "$work/opencode" <<'PY'
import json, pathlib, sys, hashlib
d=pathlib.Path(sys.argv[1])
with (d/'bootstrap-arm64.tar.zst').open('rb') as f:
    digest=hashlib.file_digest(f,'sha256').hexdigest()
(d/'workstation-manifest.json').write_text(json.dumps({'schema':1,'profile':'full-workstation','architecture':'arm64','payloadBytes':int(sys.argv[2]),'payloadSha256':digest,'hermesCommit':sys.argv[3],'opencodeVersion':'2.4.0','pnpmVersion':'10.34.7','pnpmSha256':hashlib.sha256((d/'pnpm-10.34.7.tgz').read_bytes()).hexdigest(),'ghVersion':'2.46.0','ghSha256':hashlib.sha256((d/'gh-linux-arm64').read_bytes()).hexdigest(),'aptSnapshot':sys.argv[4],'aptIndexReceiptSha256':hashlib.sha256((d/'apt-index-sha256.txt').read_bytes()).hexdigest(),'ghCommit':sys.argv[5],'pnpmIntegrity':sys.argv[6],'cortexBaseSha256':hashlib.file_digest(open(sys.argv[7],'rb'),'sha256').hexdigest(),'cortexOverlaySha256':hashlib.file_digest(open(sys.argv[8],'rb'),'sha256').hexdigest(),'cortexUpstreamApkSha256':pathlib.Path(sys.argv[9]).read_text().strip(),'opencodeBinarySha256':hashlib.file_digest(open(sys.argv[10],'rb'),'sha256').hexdigest(),'pythonPptxSha256':hashlib.file_digest(open(d/'python_pptx-1.0.2-py3-none-any.whl','rb'),'sha256').hexdigest(),'providerInferenceVerified':False},indent=2)+'\n')
PY
echo "Full Workstation compressed payload: $bytes bytes" >> "$GITHUB_STEP_SUMMARY"
