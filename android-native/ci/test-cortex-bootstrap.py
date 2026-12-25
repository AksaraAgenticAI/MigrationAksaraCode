"""Host orchestration regression with a fixture OpenCode archive; does not verify ARM64 installation."""
import hashlib
import io
import os
from pathlib import Path
import subprocess
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/cortex/assets/cortex-foundation'
PINNED = 'fed468566215fd38b26abab99018240c0d30772d3f45aee25621664ceff7e360'


def archive(path, launcher):
    data = launcher.encode()
    with tarfile.open(path, 'w:gz') as out:
        entry = tarfile.TarInfo('opencode')
        entry.size, entry.mode = len(data), 0o755
        out.addfile(entry, io.BytesIO(data))
    return hashlib.sha256(path.read_bytes()).hexdigest()


with tempfile.TemporaryDirectory(prefix='cortex-install-') as name:
    tmp = Path(name)
    home, tools = tmp / 'home', tmp / 'bin'
    home.mkdir()
    tools.mkdir()
    trace, download = tmp / 'trace', tmp / 'opencode.tgz'
    digest = archive(download, '#!/bin/sh\necho fixture-opencode\n')
    (tools / 'curl').write_text(r'''#!/bin/bash
[ "${1:-}" != --version ] || { echo 'curl fixture version'; exit; }
echo download >> "$TEST_TRACE"
[ -z "${TEST_OFFLINE:-}" ] || exit 7
while [ "$#" -gt 0 ]; do
  if [ "$1" = -o ] || [ "$1" = --output ]; then cp "$TEST_ARCHIVE" "$2"; exit; fi
  shift
done
''')
    (tools / 'uname').write_text('#!/bin/sh\necho aarch64\n')
    (tools / 'sleep').write_text('#!/bin/sh\nexit 0\n')
    # Explicit host-only fixtures for the workstation dependency probes.
    for command in ('ffmpeg', 'ffprobe', 'sqlite3', 'node', 'npm'):
        (tools / command).write_text('#!/bin/sh\n[ "${TEST_BAD_TOOL:-}" != "' + command + '" ] || exit 19\necho fixture-runtime\n')
    for p in tools.iterdir():
        p.chmod(0o755)
    script = tmp / 'aksara-agents'
    source = (ASSETS / 'aksara-agents').read_text()
    assert source.count(PINNED) == 1, 'the installer must pin exactly one OpenCode archive'
    source = source.replace(PINNED, digest)
    source = source.replace('/usr/local/bin/aksara-agents', str(script))
    source = source.replace('/usr/local/bin/', str(ASSETS) + '/')
    script.write_text(source)
    state = home / '.local/state/aksara-agents'
    memory = home / '.config/opencode/opencode.json'
    memory.parent.mkdir(parents=True)
    memory.write_text('{"model":"mine"}')
    launcher = home / '.local/bin/opencode'

    def call(*args, **extra):
        # A real OpenCode on this machine must not satisfy the probe.
        env = dict(os.environ, HOME=str(home), PATH=str(tools) + ':/usr/bin:/bin', TEST_TRACE=str(trace),
                   TEST_ARCHIVE=str(download), AKSARA_NATIVE_INSTALL='1', PYTHONDONTWRITEBYTECODE='1', **extra)
        return subprocess.run(['bash', str(script), *args], text=True, capture_output=True, timeout=20, env=env)

    def downloads():
        return trace.read_text().count('download') if trace.exists() else 0

    r = call('install', 'opencode', TEST_BAD_TOOL='ffprobe')
    assert r.returncode != 0 and 'Runtime dependency failed: ffprobe' in r.stdout, r.stdout + r.stderr
    assert not (state / 'installed-opencode').exists()
    assert downloads() == 0, 'a dependency failure must come before the download'

    r = call('install', 'opencode', TEST_OFFLINE='1')
    assert r.returncode != 0, r.stdout + r.stderr
    assert (state / 'install-pending-opencode').exists()
    assert not (state / 'installed-opencode').exists() and not launcher.exists()
    assert call('health', 'opencode').stdout.strip() == 'Interrupted'

    genuine = download.read_bytes()
    archive(download, '#!/bin/sh\necho tampered\n')
    r = call('install', 'opencode')
    assert r.returncode != 0 and not launcher.exists(), 'an archive with another digest was installed'
    download.write_bytes(genuine)

    r = call('install', 'opencode')
    assert r.returncode == 0, r.stdout + r.stderr
    assert (state / 'installed-opencode').read_text().strip() == 'verified'
    assert not (state / 'install-pending-opencode').exists()
    assert 'fixture-opencode' in subprocess.run([str(launcher)], text=True, capture_output=True).stdout
    before = downloads()
    r = call('install', 'opencode')
    assert r.returncode == 0 and downloads() == before, 'a working launcher must not be downloaded again'

    # A missing command is repaired from the verified cache.
    launcher.unlink()
    r = call('install', 'opencode', TEST_OFFLINE='1')
    assert r.returncode == 0 and launcher.exists(), r.stdout + r.stderr
    assert downloads() == before
    # Only OpenCode is an agent.
    assert call('install', 'other').returncode == 2
    assert memory.read_text() == '{"model":"mine"}'
    print('PASS: failed dependency, offline, tampered archive, install, no reinstall, repair from cache, profile kept (fixtures)')
