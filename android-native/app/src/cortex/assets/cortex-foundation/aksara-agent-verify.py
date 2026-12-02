#!/usr/bin/env python3
"""One explicitly requested inference probe, using the same headless transport as native UI.

Receipts bind evidence to the executable/configuration context. Empty legacy markers,
changed binaries/configuration, failed exits and incomplete JSON cannot report Verified.
Provider secrets are hashed in private context evidence; never printed or copied into it.
"""
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time

from aksara_agent_protocol import CHALLENGE, VerificationStream


def context_fingerprint(agent):
    if agent not in ('opencode', 'hermes'):
        raise ValueError('unknown agent')
    binary = shutil.which(agent)
    if not binary:
        raise FileNotFoundError(agent)
    target = Path(binary).resolve(strict=True)
    st = target.stat()
    digest = hashlib.sha256()
    def add(value):
        data = str(value).encode('utf-8', 'surrogateescape')
        digest.update(len(data).to_bytes(8, 'big')); digest.update(data)
    add(agent); add(target); add((st.st_dev, st.st_ino, st.st_size, st.st_mtime_ns, st.st_mode))
    home = Path.home()
    workspace=Path.cwd().resolve()
    add(workspace)
    configs = []
    metadata = []
    if agent == 'hermes':
        profile = Path(os.environ.get('HERMES_HOME') or home / '.hermes').resolve()
        owner = profile.parent.parent if profile.parent.name == 'profiles' else profile
        source = profile / 'hermes-agent'
        if not (source / 'pm/environments.py').is_file(): source = owner / 'hermes-agent'
        configs += [profile / 'config.yaml', profile / '.env', profile / '.aksara-auto-free-token', Path(__file__).with_name('aksara_hermes_auto_free.py'), Path(__file__).with_name('aksara_hermes_bridge.py'), source / 'install-stamp.json', source / '.hermes-bootstrap-complete']
        key = hashlib.sha256(str(source.resolve()).encode()).hexdigest()[:16]
        configs += [owner / 'installs' / key / 'facts.json']
        store = Path(os.environ.get('HERMES_RUNTIME_DIR') or owner / 'tools')
        configs += [store / 'facts.json']
    else:
        config = Path(os.environ.get('XDG_CONFIG_HOME') or home / '.config') / 'opencode'
        data = Path(os.environ.get('XDG_DATA_HOME') or home / '.local/share') / 'opencode'
        configs += [config / 'opencode.json', config / 'opencode.jsonc', data / 'auth.json', workspace / 'opencode.json', workspace / 'opencode.jsonc', workspace / '.opencode/opencode.json', workspace / '.opencode/opencode.jsonc']
        # v2 stores credentials in SQLite; inspect only file metadata, not private SQL tables.
        # A session/database change conservatively invalidates old inference evidence.
        metadata += sorted(data.glob('opencode*.db*'))
        if os.environ.get('OPENCODE_CONFIG'):
            configs.append(Path(os.environ['OPENCODE_CONFIG']))
    for path in configs:
        add(path)
        if not path.is_file():
            add('absent'); continue
        add('present')
        content=hashlib.sha256()
        with path.open('rb') as stream:
            while True:
                chunk = stream.read(65536)
                if not chunk: break
                content.update(chunk)
        add(content.hexdigest())
    for path in metadata:
        add(path)
        if path.is_file():
            info = path.stat()
            add((info.st_ino, info.st_size, info.st_mtime_ns))
    selected = {}
    for name, value in os.environ.items():
        if re.search(r'(API_KEY|TOKEN|PASSWORD|SECRET)$', name) or name in (
            'OPENAI_BASE_URL', 'OPENAI_MODEL', 'ANTHROPIC_BASE_URL', 'ANTHROPIC_MODEL',
            'OPENROUTER_BASE_URL', 'HERMES_HOME', 'HERMES_MODEL', 'HERMES_RUNTIME_DIR',
            'OPENCODE_CONFIG', 'OPENCODE_CONFIG_CONTENT', 'OPENCODE_CLI_CONFIG_CONTENT'):
            selected[name] = value
    add(json.dumps(selected, sort_keys=True))
    return digest.hexdigest()


def current(agent, marker):
    try:
        marker = Path(marker)
        if marker.is_symlink() or not marker.is_file() or marker.stat().st_size > 65536:
            return False
        receipt = json.loads(marker.read_text())
        return (isinstance(receipt, dict) and receipt.get('schema') == 1 and receipt.get('agent') == agent
                and receipt.get('context_sha256') == context_fingerprint(agent))
    except (OSError, ValueError, TypeError):
        return False


def publish(agent, marker):
    marker = Path(marker)
    marker.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    receipt = {'schema': 1, 'agent': agent, 'context_sha256': context_fingerprint(agent),
               'workspace':str(Path.cwd().resolve()), 'verified_utc': datetime.datetime.now(datetime.timezone.utc).isoformat()}
    atomic_text(marker,json.dumps(receipt)+'\n')


def atomic_text(path,text):
    path=Path(path)
    path.parent.mkdir(parents=True,exist_ok=True,mode=0o700)
    temp=None
    try:
        with tempfile.NamedTemporaryFile(mode='w',dir=path.parent,prefix='.inference-',delete=False) as stream:
            temp=Path(stream.name)
            stream.write(text);stream.flush();os.fsync(stream.fileno())
        os.replace(temp,path)
    finally:
        if temp is not None: temp.unlink(missing_ok=True)


def verify(agent, command=None, diagnostic=None):
    if agent not in ('opencode', 'hermes'):
        return 2
    argv = ['bash', '/usr/local/bin/aksara-agents', 'headless-locked', agent]
    if agent == 'opencode':
        argv += ['run', '--format', 'json', '--agent', 'plan', '--', CHALLENGE]
    else:
        argv += ['--in', os.getcwd(), 'chat', '--oneshot', '--format', 'stream-json', '--query-file', '-']
    if command is not None: argv = command  # Host fixture injection; not exposed by the CLI.
    interrupted = [None]
    previous = {}
    def cancel(sig, unused): interrupted[0] = sig
    for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
        previous[sig] = signal.signal(sig, cancel)
    process = None
    out = err = None
    outcome = [1]
    def finish(code):
        outcome[0] = code
        return code
    try:
        out, err = tempfile.TemporaryFile(), tempfile.TemporaryFile()
        process = subprocess.Popen(argv, stdin=subprocess.PIPE if agent == 'hermes' else subprocess.DEVNULL,
                                   stdout=out, stderr=err)
        if process.stdin is not None:
            try:
                process.stdin.write(CHALLENGE.encode()); process.stdin.close()
            except BrokenPipeError:
                pass
        while process.poll() is None:
            if interrupted[0] is not None:
                process.send_signal(interrupted[0])
                try: process.wait(timeout=5)
                except subprocess.TimeoutExpired: process.kill(); process.wait()
                return finish(128 + interrupted[0])
            if os.fstat(out.fileno()).st_size > 4*1024*1024 or os.fstat(err.fileno()).st_size > 4*1024*1024:
                return finish(70)  # This is a short challenge, not an ordinary long-running task.
            time.sleep(.1)
        if interrupted[0] is not None: return finish(128 + interrupted[0])
        rc = process.returncode if process.returncode >= 0 else 128 - process.returncode
        if rc != 0: return finish(rc)
        out.seek(0)
        evidence = VerificationStream(agent)
        while True:
            raw = out.readline(256*1024+1)
            if not raw: break
            if len(raw) > 256*1024: return finish(70)
            evidence.accept(raw.decode('utf-8', errors='replace'))
        return finish(0 if evidence.verified(rc) else 70)
    except FileNotFoundError:
        return finish(127)
    except PermissionError:
        return finish(126)
    except (OSError, ValueError):
        return finish(1)
    finally:
        if process is not None and process.poll() is None:
            process.terminate()
            try: process.wait(timeout=5)
            except subprocess.TimeoutExpired: process.kill(); process.wait()
        if diagnostic is not None and out is not None and err is not None:
            try:
                path=Path(diagnostic); path.parent.mkdir(parents=True,exist_ok=True,mode=0o700)
                lines=[datetime.datetime.now(datetime.timezone.utc).isoformat()+" agent="+agent+" exit="+str(outcome[0]),"argv: "+json.dumps(argv)]
                for label, stream in [('stdout',out),('stderr',err)]:
                    size=os.fstat(stream.fileno()).st_size
                    stream.seek(max(0,size-65536))
                    text=stream.read(65536).decode('utf-8',errors='replace')
                    text=re.sub(r'(?i)(https?://)[^\s/@]+:[^\s/@]+@',r'\1<redacted>@',text)
                    text=re.sub(r'(?i)(authorization|api[_-]?key|access[_-]?token|password|secret|bearer)([=:\s]+)[^\s,;]+',r'\1\2<redacted>',text)
                    lines += [label+':',text]
                atomic_text(path,'\n'.join(lines)+'\n')
            except OSError:
                pass
        if out is not None: out.close()
        if err is not None: err.close()
        for sig, handler in previous.items(): signal.signal(sig, handler)


def main():
    os.umask(0o077)
    if len(sys.argv) == 4 and sys.argv[1] == 'current':
        return 0 if current(sys.argv[2], sys.argv[3]) else 1
    if len(sys.argv) != 3 or sys.argv[1] != 'verify' or sys.argv[2] not in ('opencode', 'hermes'):
        return 2
    agent = sys.argv[2]
    marker = Path.home() / '.local/state/aksara-agents' / ('ready-' + agent)
    marker.unlink(missing_ok=True)
    log=marker.with_name("verify-"+agent+".log")
    rc = verify(agent,diagnostic=log)
    if rc == 0:
        try: publish(agent, marker)
        except (OSError, ValueError):
            print('Inference succeeded, but its private verification receipt could not be written.', file=sys.stderr)
            return 1
        print(agent + ': actual inference verified (structured completion and exact reply)')
    else:
        print(agent + ': inference not verified (exit '+str(rc)+'). Private diagnostic: '+str(log)+'; review before sharing.', file=sys.stderr)
    return rc


if __name__ == '__main__':
    raise SystemExit(main())
