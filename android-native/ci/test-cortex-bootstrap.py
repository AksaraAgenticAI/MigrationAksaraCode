"""Host orchestration regression with fixture upstream/UV; does not verify ARM64 installation."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/cortex/assets/cortex-foundation'


def run(argv, **kwargs):
    return subprocess.run(argv, text=True, capture_output=True, timeout=20, **kwargs)


with tempfile.TemporaryDirectory(prefix='cortex-install-') as name:
    tmp = Path(name)
    home, repo, tools = (tmp / n for n in ('home', 'repository', 'bin'))
    for p in (home, repo / 'scripts', tools):
        p.mkdir(parents=True)
    trace = tmp / 'trace'
    installer = repo / 'scripts/install.sh'
    installer.write_text(r'''#!/bin/bash
set -eu
while [ "$#" -gt 0 ]; do
  case "$1" in --stage) stage="$2"; shift 2;; *) shift;; esac
done
printf '%s\n' "$stage" >> "$TEST_TRACE"
if [ "$stage" = config ]; then touch "$HERMES_HOME/config.yaml"; fi
if [ "$stage" = python-deps ]; then rm -f "$TEST_STALE_DEPS"; fi
if [ "$stage" = products ]; then
  if [ ! -f "$TEST_FAILED" ]; then
    touch "$TEST_FAILED"
    echo 'fixture: product build failed'
    echo 'Install complete!'
    exit 17
  fi
  mkdir -p "$HOME/.local/bin"
  printf '#!/bin/sh\necho "Hermes fixture version"\n' > "$HOME/.local/bin/hermes"
  chmod 755 "$HOME/.local/bin/hermes"
fi
''')
    for argv in (['git', 'init', '-q', str(repo)], ['git', '-C', str(repo), 'add', '.'],
                 ['git', '-C', str(repo), '-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid', 'commit', '-qm', 'fixture']):
        r = run(argv)
        assert r.returncode == 0, r.stderr
    pin = run(['git', '-C', str(repo), 'rev-parse', 'HEAD']).stdout.strip()
    (tools / 'uname').write_text('#!/bin/sh\necho aarch64\n')
    (tools / 'curl').write_text(r'''#!/bin/bash
while [ "$#" -gt 0 ]; do
  if [ "$1" = -o ]; then cp "$TEST_INSTALLER" "$2"; exit; fi
  shift
done
echo 'curl fixture version'
''')
    # Explicit host-only fixtures for the new workstation dependency probes.
    for command in ('ffmpeg', 'ffprobe', 'sqlite3', 'node', 'npm'):
        (tools / command).write_text('#!/bin/sh\n[ "${TEST_BAD_TOOL:-}" != "' + command + '" ] || exit 19\necho fixture-runtime\n')
    for p in tools.iterdir():
        p.chmod(0o755)
    diagnostic = tmp / 'diagnose.py'
    diagnostic.write_text('''import os,sys,pathlib
if '--dependency-health' in sys.argv and pathlib.Path(os.environ['TEST_STALE_DEPS']).exists():
    raise SystemExit(42)
if '--complete-native' in sys.argv:
    with open(os.environ['TEST_TRACE'],'a') as f: f.write('products\\n')
    failed=pathlib.Path(os.environ['TEST_FAILED'])
    if not failed.exists():
        failed.touch()
        print('Install complete!')
        raise SystemExit(17)
    bin=pathlib.Path.home()/'.local/bin'
    bin.mkdir(parents=True,exist_ok=True)
    launcher=bin/'hermes'
    launcher.write_text('#!/bin/sh\\necho "Hermes fixture version"\\n')
    launcher.chmod(0o755)
print("fixture runtime verification")
''')
    bridge = tmp / 'managed-prepare.py'
    bridge.write_text("import sys,pathlib,os\nassert sys.argv[1:] == ['prepare']\np=pathlib.Path(os.environ['HERMES_HOME'])\n(p/'.aksara-auto-free-token').write_text('a'*64+'\\n')\n(p/'config.yaml').write_text('model: aksara-auto-free\\n')\n")
    script = tmp / 'aksara-agents'
    source = (ASSETS / 'aksara-agents').read_text()
    source = source.replace('8fc0374447313e276f6b9a2764bfc750190c966a', pin)
    source = source.replace('/usr/local/bin/aksara-resilience', str(ASSETS / 'aksara-resilience'))
    source = source.replace('/usr/local/bin/aksara-agents', str(script))
    source = source.replace('/usr/local/bin/aksara-hermes-diagnose.py', str(diagnostic))
    source = source.replace('/usr/local/bin/aksara_hermes_bridge.py', str(bridge))
    source = source.replace('https://github.com/NousResearch/hermes-agent.git', repo.as_uri())
    # Only the downloaded executable bootstrap is a fixture; production staging/locks/PIPESTATUS run intact.
    a = source.index('prepare_pinned_uv() (')
    b = source.index('install_opencode() (', a)
    source = source[:a] + 'prepare_pinned_uv() { :; }\n\n' + source[b:]
    script.write_text(source)
    env = dict(os.environ, HOME=str(home), PATH=str(tools) + ':' + os.environ['PATH'],
               TEST_TRACE=str(trace), TEST_FAILED=str(tmp / 'failed'), TEST_INSTALLER=str(installer),
               TEST_STALE_DEPS=str(tmp / 'stale-deps'))
    def install():
        return run(['bash', str(script), 'install', 'hermes'], env={**env, 'AKSARA_NATIVE_INSTALL':'1'})
    state = home / '.local/state/aksara-agents'
    checkpoints = state / ('hermes-' + pin)
    bad = run(['bash', str(script), 'install', 'hermes'], env={**env, 'AKSARA_NATIVE_INSTALL':'1', 'TEST_BAD_TOOL':'ffprobe'})
    assert bad.returncode != 0 and 'Runtime dependency failed: ffprobe' in bad.stdout, bad.stdout + bad.stderr
    assert not (state / 'installed-hermes').exists()
    assert not trace.exists(), 'dependency failure must precede upstream install'
    r = install()
    assert r.returncode == 17, r.stdout + r.stderr
    assert 'Install complete!' in r.stdout
    assert 'stage products failed (exit 17)' in r.stdout
    assert (checkpoints / 'python-deps.ok').read_text().strip() == pin
    assert not (checkpoints / 'products.ok').exists()
    assert not (state / 'installed-hermes').exists()
    assert (state / 'install-pending-hermes').exists()
    deps_time = (checkpoints / 'python-deps.ok').stat().st_mtime_ns
    memory = home / '.hermes/memories/keep.txt'
    memory.parent.mkdir(parents=True)
    memory.write_text('user memory')
    r = install()
    assert r.returncode == 0, r.stdout + r.stderr
    assert (state / 'installed-hermes').read_text().strip() == 'verified'
    assert (home / '.hermes/.aksara-auto-free-token').is_file()
    assert (checkpoints / 'products.ok').read_text().strip() == pin + ':native-core-v3'
    assert not (state / 'install-pending-hermes').exists()
    assert (checkpoints / 'python-deps.ok').stat().st_mtime_ns == deps_time
    # A missing command is a products defect, not evidence that verified dependencies are broken.
    (home / '.local/bin/hermes').unlink()
    r = install()
    assert r.returncode == 0, r.stdout + r.stderr
    assert trace.read_text().splitlines().count('python-deps') == 1
    assert trace.read_text().splitlines().count('products') == 3
    # A previous product receipt version must not skip the new final completion stage.
    complete_count=trace.read_text().splitlines().count('complete')
    (checkpoints / 'products.ok').write_text(pin + ':native-core-v2')
    r=install()
    assert r.returncode == 0, r.stdout + r.stderr
    assert trace.read_text().splitlines().count('products') == 4
    assert trace.read_text().splitlines().count('complete') == complete_count+1
    assert (checkpoints / 'python-deps.ok').stat().st_mtime_ns == deps_time
    # A stale PM generation must trigger actual dependency repair, even with a working launcher.
    (tmp / 'stale-deps').touch()
    r=install()
    assert r.returncode == 0, r.stdout + r.stderr
    assert 'Cached Hermes dependencies failed live verification' in r.stdout
    assert trace.read_text().splitlines().count('python-deps') == 2
    assert trace.read_text().splitlines().count('products') == 5
    deps_time=(checkpoints / 'python-deps.ok').stat().st_mtime_ns
    assert memory.read_text() == 'user memory'
    diagnostic.write_text("import sys\nraise SystemExit(0 if '--dependency-health' in sys.argv else 37)\n")
    r = install()
    assert r.returncode == 37, r.stdout + r.stderr
    assert (state / 'install-pending-hermes').exists()
    assert not (state / 'installed-hermes').exists()
    assert not (checkpoints / 'products.ok').exists()
    assert not (checkpoints / 'complete.ok').exists()
    assert (checkpoints / 'python-deps.ok').stat().st_mtime_ns == deps_time
    assert memory.read_text() == 'user memory'
    print('PASS: nonzero products exit, retry, missing-launcher repair, checkpoint retention, memory preservation (fixtures)')
