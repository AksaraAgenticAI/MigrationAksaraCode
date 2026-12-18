#!/usr/bin/env python3
"""Run only the explicitly supplied argv; supervise its owned process tree, including nested process groups."""
import os
import fcntl
import hashlib
import json
from pathlib import Path
import signal
import subprocess
import sys
import time

def enable_subreaper():
    # Linux permits an unprivileged process to adopt only its own orphaned descendants.
    try:
        import ctypes
        libc=ctypes.CDLL(None,use_errno=True)
        function=libc.prctl
        function.argtypes=[ctypes.c_int,ctypes.c_ulong,ctypes.c_ulong,ctypes.c_ulong,ctypes.c_ulong]
        function.restype=ctypes.c_int
        return function(36,1,0,0,0)==0  # PR_SET_CHILD_SUBREAPER
    except (ImportError,AttributeError,OSError):
        return False


def process_info(pid):
    try:
        text=Path('/proc',str(pid),'stat').read_text()
        fields=text[text.rfind(')')+2:].split()
        return {'state':fields[0],'parent':int(fields[1]),'start':int(fields[19])}
    except (OSError,ValueError,IndexError):
        return None


def shared_hermes_gateway(pid,start):
    # Upstream explicitly detaches this authority from its clients. Its live ownership
    # record, not a process name alone, protects other sessions from client cancellation.
    try:
        command=Path('/proc',str(pid),'cmdline').read_bytes()
        if b'hermes' not in command.lower():return False
        selected={}
        for field in Path('/proc',str(pid),'environ').read_bytes().split(b'\0'):
            key,separator,value=field.partition(b'=')
            if key in (b'HERMES_HOME',b'HERMES_GATEWAY_DETACHED') and separator:selected[key]=value
        if selected.get(b'HERMES_GATEWAY_DETACHED')!=b'1' or not selected.get(b'HERMES_HOME'):return False
        lock=Path(os.fsdecode(selected[b'HERMES_HOME']))/'gateway.lock'
        if lock.is_symlink() or not lock.is_file() or lock.stat().st_size>65536:return False
        record=json.loads(lock.read_text())
        return isinstance(record,dict) and record.get('kind')=='hermes-gateway' and type(record.get('pid')) is int and record['pid']==pid and record.get('start_time')==start
    except (OSError,ValueError,TypeError):
        return False


class ProcessTree:
    def __init__(self,child):
        self.owner=os.getpid()
        self.child=child
        self.known={}
        self.refresh()

    def refresh(self):
        found={}
        queue=[(self.owner,False)]
        seen={self.owner}
        protected=set()
        snapshot=None
        while queue:
            parent,inherited=queue.pop()
            try:
                children=Path('/proc',str(parent),'task',str(parent),'children').read_text().split()
                children=[int(pid) for pid in children]
            except (OSError,ValueError):
                # Some Android kernels omit task/children. Fall back to visible proc ancestry.
                if snapshot is None:
                    snapshot={}
                    try:
                        for path in Path('/proc').iterdir():
                            if path.name.isdecimal():
                                info=process_info(int(path.name))
                                if info is not None:snapshot[int(path.name)]=info
                    except OSError:pass
                children=[pid for pid,info in snapshot.items() if info['parent']==parent]
            for pid in children:
                if pid in seen:continue
                seen.add(pid)
                info=process_info(pid)
                if info is not None:
                    independent=inherited or (pid!=self.child.pid and shared_hermes_gateway(pid,info['start']))
                    if independent:protected.add(pid)
                    else:found[pid]=info['start']
                    queue.append((pid,independent))
        self.known.update(found)
        for pid,start in list(self.known.items()):
            info=process_info(pid)
            if pid in protected or info is None or info['start']!=start:self.known.pop(pid,None)
        self.reap_adopted()

    def reap_adopted(self):
        self.child.poll()  # Popen must retain its own leader's exact exit status.
        for pid,start in list(self.known.items()):
            if pid==self.child.pid:continue
            info=process_info(pid)
            if info is not None and info['start']==start and info['parent']==self.owner and info['state']=='Z':
                try:os.waitpid(pid,os.WNOHANG)
                except (ChildProcessError,OSError):pass

    def live(self):
        return [(pid,start) for pid,start in self.known.items()
                if (info:=process_info(pid)) is not None and info['start']==start and info['state']!='Z']

    def stop(self,requested):
        sent=set()
        deadline=time.monotonic()+3
        while True:
            self.refresh()
            current=self.live()
            if not current:return True
            force=time.monotonic()>=deadline
            for pid,start in current:
                key=(pid,start,force)
                if key in sent:continue
                # Recheck identity immediately before signalling; never target a reused PID.
                info=process_info(pid)
                if info is not None and info['start']==start:
                    try:os.kill(pid,signal.SIGKILL if force else requested)
                    except ProcessLookupError:pass
                sent.add(key)
            if time.monotonic()>=deadline+1:
                self.refresh();return not self.live()
            time.sleep(.05)


def run(argv):
    if not argv:
        return 2
    parent=os.getppid()
    interrupted=[None]
    def cancel(sig,frame):interrupted[0]=sig
    for sig in (signal.SIGTERM,signal.SIGINT,signal.SIGHUP):signal.signal(sig,cancel)
    if not enable_subreaper():
        print('Subreaper unavailable; orphan tracking is limited to visible process ancestry.',file=sys.stderr)
    try:
        child=subprocess.Popen(argv,start_new_session=True)
    except FileNotFoundError:
        print('Executable not found',file=sys.stderr);return 127
    except PermissionError:
        print('Executable permission denied',file=sys.stderr);return 126
    tree=ProcessTree(child)
    requested=None
    last_scan=time.monotonic()
    try:
        # Short tooling commands can finish before the first process-tree polling interval.
        try:child.wait(timeout=.15)
        except subprocess.TimeoutExpired:pass
        while child.poll() is None:
            if interrupted[0] is not None or os.getppid()!=parent:
                requested=interrupted[0] or signal.SIGTERM
                break
            if time.monotonic()-last_scan>=1:
                tree.refresh();last_scan=time.monotonic()
            time.sleep(.15)
        rc=128+requested if requested is not None else child.returncode
        if rc is not None and rc<0:rc=128-rc
    finally:
        complete=tree.stop(requested or signal.SIGTERM)
        try:child.wait(timeout=1)
        except subprocess.TimeoutExpired:complete=False
    if not complete:
        print('Owned descendants remain pending kernel termination; task cleanup is incomplete.',file=sys.stderr)
        return 76
    return rc if rc is not None else 1

def main(argv):
    # Session locks protect one agent; this lock protects a project shared by agents.
    if not argv or argv[0] != "--workspace":
        return run(argv)
    if len(argv) < 4 or argv[2] != "--":
        return 2
    workspace = Path(argv[1]).resolve(strict=True)
    if not workspace.is_dir():
        return 2
    store = Path.home() / ".local/state/aksara-agents/workspace-locks"
    store.mkdir(parents=True, exist_ok=True, mode=0o700)
    key = hashlib.sha256(os.fsencode(workspace)).hexdigest()
    fd = os.open(store / (key + ".lock"), os.O_CREAT | os.O_RDWR | os.O_NOFOLLOW, 0o600)
    try:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print("Workspace busy: another supervised operation owns this project. Retry after it finishes.", file=sys.stderr)
            return 75
        return run(argv[3:])
    finally:
        os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
