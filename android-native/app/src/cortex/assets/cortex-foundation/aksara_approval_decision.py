"""Publish one decision to the existing managed agent inbox."""
import fcntl
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile


def main():
    payload=sys.stdin.buffer.read(4097)
    if len(payload)>4096:
        return 64
    row=json.loads(payload)
    agent,job,nonce,session,choice=(row[k] for k in ("agent","job","nonce","session","choice"))
    if (agent!="opencode" or choice not in ("once","deny","always") or
        not all(re.fullmatch("[a-f0-9]{32}", value) for value in (job,nonce)) or
        not re.fullmatch("[A-Za-z0-9_.:-]{1,160}",session)):
        return 64
    directory=Path.home()
    for part in (".local","state","aksara-agents","jobs"):
        directory=directory/part
        if directory.is_symlink() or not directory.is_dir():
            return 65
    stem=agent+"-"+job
    # Hard links are refused by Android and only emulated in the guest. One lock and a rename give the same
    # result everywhere: the first decision stands, and the engine never reads a partial file. The job is checked
    # under the same lock, so a decision cannot arrive after its task ended.
    target=directory/(stem+"-decision-"+nonce+".json")
    folder=os.open(directory,os.O_RDONLY|os.O_DIRECTORY)
    name=None
    try:
        fcntl.flock(folder,fcntl.LOCK_EX)
        fd=os.open(directory/(stem+".json"),os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        with os.fdopen(fd,"rb") as stream:
            info=os.fstat(stream.fileno())
            if not stat.S_ISREG(info.st_mode) or not 0<info.st_size<=16384:
                return 65
            record=json.loads(stream.read(16385))
        if (record.get("job_id"),record.get("session_id"),record.get("state"))!=(job,session,"admitted"):
            return 65
        if os.path.lexists(target):
            return 65
        with tempfile.NamedTemporaryFile(dir=directory,delete=False) as temp:
            name=temp.name
            temp.write(json.dumps(dict(job=job,nonce=nonce,choice=choice)).encode())
        os.replace(name,target)
        name=None
    finally:
        if name:
            os.unlink(name)
        os.close(folder)
    return 0


if __name__=="__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, TypeError, KeyError):
        sys.exit(65)
