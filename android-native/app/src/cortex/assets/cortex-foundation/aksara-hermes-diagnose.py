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
import hermes_cli.main
print('[PASS] Selected Hermes Python CLI import',flush=True)
from hermes_cli.source_build import source_frontends, source_product_current
for workspace in source_frontends(root):
    kind,path=('tui',root/'ui-tui/dist') if workspace=='ui-tui' else ('web',root/'hermes_cli/web_dist')
    if not source_product_current(root,kind,path):
        print('[FAIL] Hermes '+kind+' product missing or stale',flush=True)
        raise SystemExit(1)
    print('[PASS] Hermes '+kind+' build receipt matches source',flush=True)
'''


def main():
    if sys.argv[1:] not in ([], ['--sqlite-only']):
        return 2
    sqlite_only = sys.argv[1:] == ['--sqlite-only']
    root = Path(os.environ.get('HERMES_HOME', str(Path.home() / '.hermes'))) / 'hermes-agent'
    if not (root / 'pm/environments.py').is_file():
        print('[BLOCKED] Managed Hermes source unavailable')
        return 69
    sys.path.insert(0, str(root))
    try:
        from pm.environments import project_python
        python = project_python(root)
        print('[INFO] Selected Hermes interpreter: '+str(python), flush=True)
        result = subprocess.run([str(python), '-I', '-B', '-u', '-c', PROBE, str(root), 'sqlite' if sqlite_only else 'full'], timeout=120)
        if result.returncode:
            return result.returncode if result.returncode > 0 else 128 - result.returncode
        if sqlite_only:
            return 0
        launcher = root / '.hermes/bin/hermes'
        result = subprocess.run([str(launcher), '--version'], timeout=90)
        if result.returncode:
            return result.returncode if result.returncode > 0 else 128 - result.returncode
        print('[PASS] Source launcher executes; provider inference remains unverified')
        return 0
    except (OSError, subprocess.TimeoutExpired, ImportError, RuntimeError, ValueError) as exc:
        print('[FAIL] Hermes diagnostic: ' + type(exc).__name__)
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
