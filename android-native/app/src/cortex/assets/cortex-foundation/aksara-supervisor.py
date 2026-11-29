#!/usr/bin/env python3
"""Run only the explicitly supplied argv; supervise its dedicated process group."""
import os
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
    child = subprocess.Popen(argv, start_new_session=True)
    def send(sig):
        try:
            os.killpg(child.pid, sig)
        except ProcessLookupError:
            pass
    try:
        while child.poll() is None:
            if interrupted[0] is not None or os.getppid() != parent:
                send(signal.SIGTERM)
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

if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
