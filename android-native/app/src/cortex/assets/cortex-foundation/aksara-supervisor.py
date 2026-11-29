#!/usr/bin/env python3
"""Run only the explicitly supplied argv; supervise its dedicated process group."""
import os
import fcntl
import hashlib
from pathlib import Path
import signal
import subprocess
import sys
import time

def run(argv):
    if not argv:
        return 2
    parent = os.getppid()
    interrupted = [None]
    def cancel(sig, frame):
        interrupted[0] = sig
    for sig in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP):
        signal.signal(sig, cancel)
    try:
        child = subprocess.Popen(argv, start_new_session=True)
    except FileNotFoundError:
        print("Executable not found", file=sys.stderr)
        return 127
    except PermissionError:
        print("Executable permission denied", file=sys.stderr)
        return 126
    def send(sig):
        try:
            os.killpg(child.pid, sig)
        except ProcessLookupError:
            pass
    try:
        while child.poll() is None:
            if interrupted[0] is not None or os.getppid() != parent:
                send(interrupted[0] or signal.SIGTERM)
                try:
                    child.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    pass
                return 128 + (interrupted[0] or signal.SIGTERM)
            time.sleep(.15)
        rc = child.returncode
        return rc if rc >= 0 else 128 - rc
    finally:
        # Even a normally exiting leader may leave descendants in its own group.
        send(signal.SIGTERM)
        time.sleep(.15)
        send(signal.SIGKILL)
        try:
            child.wait(timeout=2)
        except subprocess.TimeoutExpired:
            pass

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
