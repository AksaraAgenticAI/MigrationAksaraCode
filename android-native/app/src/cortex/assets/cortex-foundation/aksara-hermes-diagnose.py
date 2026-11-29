#!/usr/bin/env python3
"""Runtime evidence from pinned Hermes PM; never turns this into an install receipt."""
import os
from pathlib import Path
import subprocess
import sys

PROBE = r'''
import sys
from pathlib import Path
root=Path(sys.argv[1])
sys.path.insert(0,str(root))
from pm.environments import activate_dependencies
activate_dependencies(root)
from hermes_cli.sqlite_runtime import probe_sqlite_runtime
info=probe_sqlite_runtime(sys.executable)
if info is None:
    print('[FAIL] Selected Hermes Python SQLite probe unavailable',flush=True)
    raise SystemExit(1)
print('[INFO] Selected Hermes Python: '+str(info.executable),flush=True)
print('[INFO] Selected SQLite: '+info.sqlite_version_string,flush=True)
if info.wal_reset_vulnerable:
    print('[FAIL] Upstream SQLite safety verification failed',flush=True)
    raise SystemExit(1)
print('[PASS] Upstream SQLite runtime verification',flush=True)
if sys.argv[2]=='sqlite': raise SystemExit(0)
if sys.argv[2]=='deps':
    import pm
    if not pm.venv_is_current(project_root=root):
        print('[FAIL] Selected Hermes dependency generation is stale',flush=True)
        raise SystemExit(1)
    print('[PASS] Selected Hermes dependency generation is current',flush=True)
import hermes_cli.main
if sys.argv[2]=='deps': raise SystemExit(0)
print('[PASS] Selected Hermes Python CLI import',flush=True)
if sys.argv[2]=='native':
    print('[INFO] Native core profile: desktop TUI and web products not required or verified',flush=True)
    raise SystemExit(0)
from hermes_cli.source_build import source_frontends, source_product_current
for workspace in source_frontends(root):
    kind,path=('tui',root/'ui-tui/dist') if workspace=='ui-tui' else ('web',root/'hermes_cli/web_dist')
    if not source_product_current(root,kind,path):
        print('[FAIL] Hermes '+kind+' product missing or stale',flush=True)
        raise SystemExit(1)
    print('[PASS] Hermes '+kind+' build receipt matches source',flush=True)
'''

COMPLETE_NATIVE = r'''
import sys
from pathlib import Path
root=Path(sys.argv[1]).resolve()
sys.path.insert(0,str(root))
from pm.environments import activate_dependencies
activate_dependencies(root)
import os
# Completion owns the updater lock. Its launcher children must not start a second lazy repair.
os.environ['HERMES_DISABLE_LAZY_INSTALLS'] = '1'
print('[INFO] Native Hermes ownership: effective uid='+str(os.geteuid())+' checkout uid='+str(root.lstat().st_uid),flush=True)
if root.lstat().st_uid!=os.geteuid():
    print('[FAIL] Hermes checkout ownership mismatch; repair runtime identity before retrying',flush=True)
    raise SystemExit(1)
from hermes_cli import source_build
from hermes_cli.source_completion import complete_source_checkout, _acquire_waiting
from hermes_cli.update_lock import UpdateLock, describe_holder
from hermes_cli.venv_sync import clear_completion, completion_pending_path
import pm
# Upstream supports Python-only source slices. Select that product set for
# this process without deleting files or editing the managed checkout.
# Configured Webapp/feature dependencies and maintenance still run upstream.
original=source_build.source_frontends
def native_frontends(project_root):
    return () if Path(project_root).resolve()==root else original(project_root)
source_build.source_frontends=native_frontends
print('[AKSARA] Native core completion: optional TUI/Web UI omitted; no frontend PASS claimed',flush=True)
# Own the same upstream lock across completion AND debt acknowledgement.
# The pinned updater supports nested acquisition in this same process.
lock=UpdateLock(install_root=root)
if not _acquire_waiting(lock,180):
    print('[BLOCKED] Hermes update lock: '+describe_holder(lock.holder),flush=True)
    raise SystemExit(75)
try:
    owed=[]
    ok=complete_source_checkout(root,desktop=False,assume_yes=True,
                                completion_message='✓ Native core completion',
                                followups=owed,lock_wait=0)
    if not ok or owed:
        for step,reason in owed:
            print('[FAIL] Hermes completion '+str(step)+': '+str(reason),flush=True)
        raise SystemExit(1)
    # A previous failed attempt may have armed upstream's lazy completion marker.
    # Never acknowledge it before real upstream success or with stale dependencies.
    if completion_pending_path(root).is_file():
        if not pm.venv_is_current(project_root=root):
            print('[FAIL] Hermes dependency generation is not current; repair required',flush=True)
            raise SystemExit(1)
        clear_completion(root)
        print('[PASS] Prior Hermes completion debt resolved under update lock',flush=True)
    raise SystemExit(0)
finally:
    lock.release()
'''


def main():
    if sys.argv[1:] not in ([], ['--sqlite-only'], ['--native-core'], ['--complete-native'], ['--dependency-health']):
        return 2
    dependency_health = sys.argv[1:] == ['--dependency-health']
    sqlite_only = sys.argv[1:] == ['--sqlite-only']
    native = sys.argv[1:] in (['--native-core'], ['--complete-native'])
    complete = sys.argv[1:] == ['--complete-native']
    root = Path(os.environ.get('HERMES_HOME', str(Path.home() / '.hermes'))) / 'hermes-agent'
    if not (root / 'pm/environments.py').is_file():
        bundled=Path(os.environ.get('CORTEX_ROOT') or '/')/'opt/aksara/hermes/hermes-agent'
        if (bundled/'pm/environments.py').is_file(): root=bundled
    if not (root / 'pm/environments.py').is_file():
        print('[BLOCKED] Managed Hermes source unavailable')
        return 69
    sys.path.insert(0, str(root))
    try:
        from pm.environments import project_python, activation_environment
        python = project_python(root)
        print('[INFO] Selected Hermes interpreter: '+str(python), flush=True)
        mode = 'deps' if dependency_health else 'sqlite' if sqlite_only else 'native' if native else 'full'
        # A diagnostic must be read-only with respect to lazy source repair.
        env = dict(activation_environment(root))
        env['HERMES_DISABLE_LAZY_INSTALLS'] = '1'
        result = subprocess.run([str(python), '-I', '-B', '-u', '-c', PROBE, str(root), mode], timeout=120, cwd=root, env=env)
        if result.returncode:
            return result.returncode if result.returncode > 0 else 128 - result.returncode
        if sqlite_only or dependency_health:
            return 0
        if complete:
            result = subprocess.run([str(python), '-I', '-B', '-u', '-c', COMPLETE_NATIVE, str(root)], cwd=root, env=env, timeout=1500)
            if result.returncode:
                return result.returncode if result.returncode > 0 else 128 - result.returncode
        # Maintenance can publish a newer selected generation. Re-read its environment.
        if complete:
            env = dict(activation_environment(root))
            env['HERMES_DISABLE_LAZY_INSTALLS'] = '1'
        from pm.environments import payload_command_dir
        command_dir=payload_command_dir(root)
        launcher = command_dir/'hermes' if command_dir else root / '.hermes/bin/hermes'
        command = ['bash',str(launcher)] if command_dir else [str(launcher)]
        result = subprocess.run([*command, '--version'], timeout=90, env=env)
        if result.returncode:
            return result.returncode if result.returncode > 0 else 128 - result.returncode
        if native:
            result = subprocess.run([*command, 'chat', '--help'], timeout=90, capture_output=True, text=True, env=env)
            if result.returncode or not all(flag in result.stdout for flag in ('--oneshot', '--format', '--query-file')):
                print('[FAIL] Native chat CLI contract unavailable',flush=True)
                return 1
            print('[PASS] Native chat CLI arguments present; frontend products not verified',flush=True)
        print('[PASS] Source launcher executes; provider inference remains unverified')
        return 0
    except (OSError, subprocess.TimeoutExpired, ImportError, RuntimeError, ValueError) as exc:
        print('[FAIL] Hermes diagnostic: ' + type(exc).__name__)
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
