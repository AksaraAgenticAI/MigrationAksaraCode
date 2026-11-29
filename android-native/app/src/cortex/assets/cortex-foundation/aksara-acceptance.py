#!/usr/bin/env python3
"""Real Cortex acceptance probes. Host execution reports BLOCKED, never emulates Android.

Artifacts are private and retained. Package/dependency installs and provider calls require
explicit flags. Existing projects, profiles, credentials and package versions are not removed.
"""
import argparse
import datetime
import json
import os
from pathlib import Path
import platform
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from aksara_agent_protocol import CHALLENGE, VerificationStream
from aksara_agent_workloads import run as run_agent_workloads
from aksara_process_capture import capture

NAMES = {
    'U': ['Ubuntu initialization', 'Native ARM64 execution', 'APT update', 'Package installation and detection',
          'C compilation/link/execution', 'C++ compilation/execution', 'Python packages/subprocesses',
          'Node/npm/child processes', 'Rust compilation/execution', 'DNS/HTTPS/local networking',
          'Interactive terminal applications', 'Git and authorized storage'],
    'O': ['Installation', 'Official TUI', 'Keyboard/Enter', 'Actual assistant response', 'Streaming',
          'Native interface', 'Provider/model selection', 'Project modification', 'Authorized command', 'Continuation/cancellation'],
    'H': ['Required installation stages', 'Runtime products/launcher', 'Truthful receipt', 'Dependencies/native extensions',
          'Upstream SQLite verification', 'Provider configuration', 'Actual assistant response', 'Native streaming',
          'Autonomous task', 'Project artifacts', 'Skills/memory persistence', 'Continuation/cancellation'],
    'I': ['Three concurrent sessions', 'Shared workspace', 'OpenCode project', 'Ubuntu project execution',
          'Hermes project review', 'Local server', 'Artifact export', 'Background execution', 'Interrupted recovery',
          'Upgrade preservation', 'Sustained stability', 'Unrelated features'],
}


def redacted(text):
    text = re.sub(r'(?i)(https?://)[^\s/@]+:[^\s/@]+@', r'\1<redacted>@', text)
    return re.sub(r'(?i)(authorization|api[_-]?key|access[_-]?token|password|secret|bearer)([=:\s]+)[^\s,;]+',
                  r'\1\2<redacted>', text)[-8192:]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--packages', action='store_true', help='Authorize APT update and bind9-dnsutils installation')
    parser.add_argument('--dependencies', action='store_true', help='Authorize pinned PyPI/npm dependency downloads into new test projects')
    parser.add_argument('--install-agents', action='store_true', help='Run both real pinned installers (can take hours)')
    parser.add_argument('--inference', action='store_true', help='Authorize one provider request per agent using existing configuration')
    parser.add_argument('--agent-workloads', action='store_true', help='Authorize real agent project creation/defect repair, Hermes review, and session continuation requests in a new shared workspace')
    args = parser.parse_args()
    os.umask(0o077)
    rows = {f'{prefix}{i:02}': {'name': name, 'status': 'NOT TESTED', 'reason': 'Requires interactive device/workload acceptance; see engineering report', 'evidence': []}
            for prefix, names in NAMES.items() for i, name in enumerate(names, 1)}
    report = {'schema': 1, 'created_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(),
              'machine': platform.machine(), 'tests': rows, 'workloads': {}}

    def publish():
        args.output.parent.mkdir(parents=True, exist_ok=True)
        temporary = args.output.with_name(args.output.name + '.tmp')
        temporary.write_text(json.dumps(report, indent=2) + '\n')
        temporary.replace(args.output)

    root = Path(os.environ.get('CORTEX_ROOT', '/nonexistent-cortex-root'))
    if platform.machine() != 'aarch64' or not root.is_dir() or not Path('/system/bin').is_dir():
        for row in rows.values():
            row.update(status='BLOCKED', reason='Requires actual Android ARM64 Cortex environment; this host is not a device')
        publish()
        print('BLOCKED: no Android ARM64 Cortex runtime. No acceptance commands executed.')
        return 2
    try:
        base=Path.home()/'aksara-agent-workspace'
        if base.is_symlink():raise RuntimeError('Shared workspace root is a symlink')
        base.mkdir(exist_ok=True)
        if base.resolve().parent!=Path.home().resolve():raise RuntimeError('Invalid shared workspace root')
        work=Path(tempfile.mkdtemp(prefix='acceptance-',dir=base))
    except (OSError,RuntimeError) as exc:
        for row in rows.values():row.update(status='BLOCKED',reason=redacted(str(exc)))
        publish();return 2
    report['workspace'] = str(work)

    def command(argv, cwd=work, input=None, timeout=180):
        result=capture(argv,cwd=cwd,input=input,timeout=timeout)
        evidence={'argv':argv,'exit':result.returncode,'process_exit':result.process_exit,
                  'timed_out':result.timed_out,'seconds':result.seconds,'private_log':result.log_path,
                  'output':redacted(result.stdout)}
        return result, evidence

    def case(key, action):
        try:
            evidence = action()
            rows[key].update(status='PASS', reason='Executed successfully on this device', evidence=evidence)
        except Exception as exc:
            rows[key].update(status='FAIL', reason=redacted(str(exc)) or type(exc).__name__)
        publish()

    def checked(argv, **kwargs):
        result, evidence = command(argv, **kwargs)
        if result.returncode:
            raise RuntimeError(json.dumps(evidence))
        return evidence

    def blocked(key, reason):
        rows[key].update(status='BLOCKED', reason=reason)

    case('U01', lambda: [checked(['bash', '-c', 'test -x /usr/bin/apt && grep -qx ID=ubuntu /etc/os-release && grep -q "26.04" /etc/os-release'])])
    case('U02', lambda: [checked(['/usr/bin/true']), checked(['getconf', 'GNU_LIBC_VERSION']), checked(['uname', '-m'])])
    lock = str(Path.home() / '.local/state/aksara-agents/install.lock')
    Path(lock).parent.mkdir(parents=True, exist_ok=True)
    if args.packages:
        case('U03', lambda: [checked(['flock', '-n', '-E', '75', lock, 'sudo', 'apt-get', 'update'], timeout=900)])
        def packages():
            evidence = [checked(['flock', '-n', '-E', '75', lock, 'sudo', 'apt-get', 'install', '--no-remove', '-y', 'bind9-dnsutils'], timeout=900)]
            r, e = command(['dpkg-query', '-W', '-f=${Package}\t${db:Status-Abbrev}\t${Version}\n', 'dnsutils', 'bind9-dnsutils'])
            evidence.append(e)
            assert r.returncode in (0, 1) and any(line.split('\t')[0] in ('dnsutils', 'bind9-dnsutils') and line.split('\t')[1].strip() == 'ii' for line in r.stdout.splitlines() if len(line.split('\t')) == 3), 'No installed DNS provider'
            evidence.append(checked(['dig', '-v']))
            return evidence
        case('U04', packages)
    else:
        for key in ('U03', 'U04'): blocked(key, 'Run with --packages to authorize real APT operations')

    c = work / 'native'; c.mkdir()
    (c / 'add.c').write_text('int add(int a,int b){return a+b;}\n')
    (c / 'main.c').write_text('#include <stdio.h>\nint add(int,int); int main(void){FILE *f=fopen("c-result.txt","w"); if(!f)return 2; fprintf(f,"%d\\n",add(19,23)); return fclose(f);}\n')
    def compile_c():
        evidence = [checked(['gcc', '-Wall', '-Wextra', '-Werror', 'main.c', 'add.c', '-o', 'project'], cwd=c), checked([str(c / 'project')], cwd=c)]
        assert (c / 'c-result.txt').read_text() == '42\n', 'C artifact mismatch'
        return evidence
    case('U05', compile_c)
    (c / 'main.cpp').write_text('#include <algorithm>\n#include <fstream>\n#include <future>\n#include <vector>\nint main(){std::vector<int> v{3,1,2}; std::sort(v.begin(),v.end()); auto f=std::async(std::launch::async,[v]{return v[0]+v[1]+v[2];}); std::ofstream("cpp-result.txt")<<f.get(); return 0;}\n')
    def compile_cpp():
        evidence = [checked(['g++', '-std=c++17', '-pthread', '-Wall', '-Wextra', '-Werror', 'main.cpp', '-o', 'cpp-project'], cwd=c), checked([str(c / 'cpp-project')], cwd=c)]
        assert (c / 'cpp-result.txt').read_text() == '6', 'C++ artifact mismatch'
        return evidence
    case('U06', compile_cpp)
    rust = work / 'rust'; (rust / 'src').mkdir(parents=True)
    (rust / 'Cargo.toml').write_text('[package]\nname="cortex-acceptance"\nversion="0.1.0"\nedition="2021"\n')
    (rust / 'src/main.rs').write_text('fn answer()->u32{(1..=6).sum()}\nfn main(){std::fs::write("rust-result.txt",answer().to_string()).unwrap();}\n#[test] fn real_test(){assert_eq!(answer(),21);}\n')
    def compile_rust():
        evidence = [checked(['cargo', 'test', '--offline'], cwd=rust, timeout=600), checked(['cargo', 'run', '--offline'], cwd=rust, timeout=600)]
        assert (rust / 'rust-result.txt').read_text() == '21', 'Rust artifact mismatch'
        return evidence
    case('U09', compile_rust)

    if args.dependencies:
        py = work / 'python'; py.mkdir()
        (py / 'requirements.txt').write_text('Flask==3.1.2\n')
        (py / 'app.py').write_text('from flask import Flask\napp=Flask(__name__)\n@app.get("/answer")\ndef answer(): return {"answer":42}\n')
        (py / 'test_app.py').write_text('''import json, subprocess, sys, threading, unittest, urllib.request
from werkzeug.serving import make_server
from app import app
class ProjectTest(unittest.TestCase):
 def test_real_http_and_subprocess(self):
  server=make_server('127.0.0.1',0,app); thread=threading.Thread(target=server.serve_forever);thread.start()
  try:
   with urllib.request.urlopen('http://127.0.0.1:%d/answer'%server.server_port,timeout=10) as r: self.assertEqual(json.load(r),{'answer':42})
   self.assertEqual(subprocess.check_output([sys.executable,'-c','import subprocess,sys;print(subprocess.check_output([sys.executable,"-c","print(42)"]).decode().strip())'],text=True).strip(),'42')
  finally: server.shutdown();thread.join();server.server_close()
''')
        def python_project():
            evidence = [checked([sys.executable, '-m', 'venv', '.venv'], cwd=py)]
            python = str(py / '.venv/bin/python')
            evidence += [checked([python, '-m', 'pip', 'install', '-r', 'requirements.txt'], cwd=py, timeout=900), checked([python, '-m', 'unittest', '-v'], cwd=py)]
            return evidence
        case('U07', python_project)
        node = work / 'node'; node.mkdir()
        (node / 'package.json').write_text(json.dumps({'name': 'cortex-acceptance', 'version': '1.0.0', 'private': True,
             'dependencies': {'is-number': '7.0.0'}, 'scripts': {'test': 'node test.cjs'}}))
        (node / 'test.cjs').write_text('''const assert=require('node:assert/strict'),fs=require('node:fs'),cp=require('node:child_process');
assert.equal(require('is-number')(42),true);fs.writeFileSync('result.txt','42');assert.equal(fs.readFileSync('result.txt','utf8'),'42');
assert.equal(cp.execFileSync(process.execPath,['-e','console.log(42)'],{encoding:'utf8'}).trim(),'42');
const s=require('node:http').createServer((q,r)=>r.end('42'));s.listen(0,'127.0.0.1',async()=>{try{assert.equal(await(await fetch('http://127.0.0.1:'+s.address().port)).text(),'42');}catch(e){console.error(e);process.exitCode=1;}finally{s.close();}});
''')
        case('U08', lambda: [checked(['npm', 'install', '--ignore-scripts', '--no-audit', '--no-fund'], cwd=node, timeout=900), checked(['npm', 'test'], cwd=node)])
    else:
        for key in ('U07', 'U08'): blocked(key, 'Run with --dependencies to install pinned dependencies in new private test projects')

    def network():
        evidence = [checked(['getent', 'ahosts', 'github.com']), checked(['curl', '--fail', '--head', '--connect-timeout', '15', '--max-time', '30', 'https://github.com/'])]
        evidence += [checked([sys.executable, '-c', 'import urllib.request; r=urllib.request.urlopen("https://github.com",timeout=30); assert r.status==200']),
                     checked(['node', '-e', 'fetch("https://github.com").then(r=>{if(!r.ok)process.exitCode=1}).catch(()=>process.exitCode=1)'])]
        return evidence
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200); self.end_headers(); self.wfile.write(b'CORTEX_LOCAL_OK')
        def log_message(self, *unused): pass
    def local_server():
        server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        thread = threading.Thread(target=server.serve_forever); thread.start()
        try:
            with urllib.request.urlopen('http://127.0.0.1:' + str(server.server_port), timeout=10) as r:
                assert r.read() == b'CORTEX_LOCAL_OK'
            return [{'loopback_http': 'CORTEX_LOCAL_OK', 'host': '127.0.0.1'}]
        finally: server.shutdown(); thread.join(); server.server_close()
    case('I06', local_server)
    case('U10', lambda: network() + local_server())

    for agent, install_key in (('opencode', 'O01'), ('hermes', 'H01')):
        if args.install_agents:
            case(install_key, lambda agent=agent: [checked(['bash', '/usr/local/bin/aksara-agents', 'native-install', agent], timeout=4*60*60)])
        else: blocked(install_key, 'Run with --install-agents to execute the actual installation')
    def hermes_runtime():
        return [checked([sys.executable, '/usr/local/bin/aksara-hermes-diagnose.py'], timeout=240)]
    case('H02', hermes_runtime)
    case('H05', lambda: [checked([sys.executable, '/usr/local/bin/aksara-hermes-diagnose.py', '--sqlite-only'], timeout=180)])
    for agent, key in (('opencode', 'O04'), ('hermes', 'H07')):
        if not args.inference:
            blocked(key, 'Requires existing provider authentication and --inference authorization'); continue
        def inference(agent=agent):
            argv = ['bash', '/usr/local/bin/aksara-agents', 'headless', agent]
            prompt = CHALLENGE
            argv += ['run', '--format', 'json', '--agent', 'plan', '--', prompt] if agent == 'opencode' else ['--in', str(work), 'chat', '--oneshot', '--format', 'stream-json', '--query-file', '-']
            r, evidence = command(argv, input=prompt if agent == 'hermes' else None, timeout=240)
            stream=VerificationStream(agent)
            for line in r.iter_lines(): stream.accept(line)
            assert stream.verified(r.returncode), json.dumps(evidence)
            return [evidence]
        case(key, inference)
    if args.agent_workloads:
        run_agent_workloads(work,command,rows,report,publish,redacted)
    try:
        evidence = checked(['ffmpeg', '-nostdin', '-f', 'lavfi', '-i', 'testsrc=size=320x240:rate=10', '-t', '2', '-c:v', 'mpeg4', str(work / 'sample.mp4')])
        evidence2 = checked(['ffprobe', '-v', 'error', '-show_entries', 'format=duration,size', '-of', 'json', str(work / 'sample.mp4')])
        assert (work / 'sample.mp4').stat().st_size > 0
        report['workloads']['ffmpeg'] = {'status': 'PASS', 'evidence': [evidence, evidence2], 'export': 'NOT TESTED: use Android Storage Manager'}
    except Exception as exc:
        report['workloads']['ffmpeg'] = {'status': 'FAIL', 'reason': redacted(str(exc))}
    publish()
    print(str(args.output))
    if any(r['status'] == 'FAIL' for r in rows.values()) or any(w.get('status')=='FAIL' for w in report['workloads'].values()): return 1
    return 2 if any(r['status'] != 'PASS' for r in rows.values()) else 0


if __name__ == '__main__':
    raise SystemExit(main())
