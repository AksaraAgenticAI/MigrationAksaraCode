"""Offline installer contract test. Uses a temporary Git repo and mock upstream stages."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "app/src/main/assets/linux/aksara-agents.sh"

def run(*args, env=None, check=True, **kwargs):
    return subprocess.run(args, env=env, check=check, text=True, **kwargs)

def write_executable(path, content):
    path.write_text(content)
    path.chmod(0o755)

with tempfile.TemporaryDirectory(prefix="aksara-agent-test-") as name:
    tmp = Path(name)
    repo, home, state, binpath, workspace = (tmp / n for n in ("repo", "home", "state", "bin", "workspace"))
    for directory in (repo, home, state, binpath, workspace):
        directory.mkdir()
    (repo / "scripts").mkdir()
    trace = tmp / "trace"
    fail_once = tmp / "fail-once"
    installer = repo / "scripts/install.sh"
    write_executable(installer, """#!/bin/bash
set -eu
while [ "$#" -gt 0 ]; do
  case "$1" in --stage) stage="$2"; shift 2;; *) shift;; esac
done
echo "$stage" >> "$MOCK_TRACE"
if [ "$stage" = python-deps ] && [ ! -f "$MOCK_FAIL_ONCE" ]; then
  touch "$MOCK_FAIL_ONCE"; exit 17
fi
if [ "$stage" = config ]; then
  touch "$HERMES_HOME/config.yaml"
fi
if [ "$stage" = products ]; then
  printf '#!/bin/sh\nprintf "Hermes mock version\\n"\n' > "$MOCK_BIN/hermes"
  chmod +x "$MOCK_BIN/hermes"
fi
""")
    run("git", "init", "-q", str(repo))
    run("git", "-C", str(repo), "add", ".")
    run("git", "-C", str(repo), "-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-qm", "fixture")
    pin = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"], text=True).strip()
    write_executable(binpath / "uname", '#!/bin/sh\nprintf "aarch64\\n"\n')
    write_executable(binpath / "curl", """#!/bin/bash
set -eu
while [ "$#" -gt 0 ]; do
  if [ "$1" = -o ]; then cp "$MOCK_INSTALLER" "$2"; exit; fi
  shift
done
exit 0
""")
    script = tmp / "aksara-agents"
    source = SCRIPT.read_text().replace("8fc0374447313e276f6b9a2764bfc750190c966a", pin)
    source = source.replace('export PATH="/usr/local/bin:/root/.local/bin:/usr/local/sbin:/usr/sbin:/usr/bin:/sbin:/bin"', f'export PATH="{binpath}:/usr/bin:/bin"')
    source = source.replace("export HERMES_HOME=/root/.hermes", f"export HERMES_HOME={home}")
    source = source.replace("state=/root/.local/state/aksara-agents", f"state={state}")
    source = source.replace("/workspace", str(workspace))
    source = source.replace("https://github.com/NousResearch/hermes-agent.git", repo.as_uri())
    source = source.replace("/usr/local/bin/aksara-agents", str(script))
    write_executable(script, source)
    run("bash", "-n", str(script))
    env = dict(os.environ, MOCK_TRACE=str(trace), MOCK_FAIL_ONCE=str(fail_once), MOCK_BIN=str(binpath), MOCK_INSTALLER=str(installer))
    def install():
        return run("bash", str(script), "install", "hermes", env=env, check=False)
    # A failed dependency stage must not publish a completed install.
    assert install().returncode != 0
    receipts = state / f"hermes-{pin}"
    assert (receipts / "venv.ok").is_file()
    assert not (receipts / "python-deps.ok").exists()
    assert (state / "install-pending-hermes").is_file()
    assert not (state / "installed-hermes").exists()
    profile = home / "memories"
    profile.mkdir()
    (profile / "keep.txt").write_text("do not erase")
    assert install().returncode == 0
    assert trace.read_text().splitlines() == ["prerequisites", "venv", "python-deps", "prerequisites", "python-deps", "config", "products", "complete"]
    assert (state / "installed-hermes").is_file()
    assert not (state / "install-pending-hermes").exists()
    assert (profile / "keep.txt").read_text() == "do not erase"
    before = trace.read_text()
    assert install().returncode == 0
    assert trace.read_text() == before, "existing launcher must not reinstall"
    declined = run("bash", str(script), "run", "opencode", input="BATAL\n", env=env, check=False)
    assert declined.returncode == 0
    assert run("bash", str(script), "run", "openclaw", env=env, check=False).returncode != 0
    assert (profile / "keep.txt").read_text() == "do not erase"
    print("Offline bootstrap: failure, checkpoint retry, existing install and cancellation passed.")
