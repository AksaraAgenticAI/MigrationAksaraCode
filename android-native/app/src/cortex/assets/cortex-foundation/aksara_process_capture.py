"""Capture real commands under the Cortex process-group supervisor with graceful deadlines."""
from dataclasses import dataclass
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time


@dataclass
class Captured:
    args: list
    returncode: int
    stdout: str
    process_exit: int
    timed_out: bool
    seconds: float
    log_path: str

    def iter_lines(self):
        with open(self.log_path,encoding='utf-8',errors='replace') as stream:
            while True:
                line=stream.readline(1024*1024+1)
                if not line:break
                if len(line)>1024*1024:raise ValueError('Oversized structured workload event; complete evidence unavailable')
                yield line


def capture(argv,cwd=None,input=None,timeout=180,log_directory=None,supervisor=None):
    if not argv or timeout<=0:raise ValueError('Command/deadline required')
    store=Path(log_directory) if log_directory is not None else Path.home()/'.local/state/aksara-acceptance/logs'
    store.mkdir(parents=True,exist_ok=True,mode=0o700)
    if store.is_symlink():raise ValueError('Diagnostic directory is a symlink')
    runner=Path(supervisor) if supervisor is not None else Path(__file__).with_name('aksara-supervisor.py')
    started=time.monotonic()
    timed_out=False
    process=None
    with tempfile.NamedTemporaryFile(dir=store,prefix='command-',suffix='.log',delete=False) as output:
        path=output.name
        try:
            process=subprocess.Popen([sys.executable,str(runner),*argv],cwd=cwd,
                stdin=subprocess.PIPE if input is not None else subprocess.DEVNULL,
                stdout=output,stderr=subprocess.STDOUT,start_new_session=True)
            # A child may stall before reading its input. Include pipe writes
            # in the same deadline and always allow the supervisor to reap.
            try:
                process.communicate(input=None if input is None else input.encode('utf-8'),timeout=timeout)
            except subprocess.TimeoutExpired:
                timed_out=True
                process.send_signal(signal.SIGTERM)
                try:process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill();process.wait()
        finally:
            if process is not None and process.poll() is None:
                process.terminate()
                try:process.wait(timeout=5)
                except subprocess.TimeoutExpired:process.kill();process.wait()
            if process is not None and process.stdin is not None:process.stdin.close()
        code=process.returncode
        code=code if code>=0 else 128-code
        output.flush()
    with open(path,'rb') as stream:
        stream.seek(max(0,stream.seek(0,os.SEEK_END)-65536))
        tail=stream.read(65536).decode('utf-8',errors='replace')
    return Captured(list(argv),124 if timed_out else code,tail,code,timed_out,
                    round(time.monotonic()-started,3),path)
