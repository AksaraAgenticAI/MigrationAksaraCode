"""Publish one decision to the existing managed agent inbox."""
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
    if (agent not in ("opencode","hermes") or choice not in ("once","deny","always") or
        not all(re.fullmatch("[a-f0-9]{32}", value) for value in (job,nonce)) or
        not re.fullmatch("[A-Za-z0-9_.:-]{1,160}",session)):
        return 64
    directory=Path.home()
    for part in (".local","state","aksara-agents","jobs"):
        directory=directory/part
        if directory.is_symlink() or not directory.is_dir():
            return 65
    stem=agent+"-"+job
    fd=os.open(directory/(stem+".json"),os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as stream:
        info=os.fstat(stream.fileno())
        if not stat.S_ISREG(info.st_mode) or not 0<info.st_size<=16384:
            return 65
        record=json.loads(stream.read(16385))
    if (record.get("job_id"),record.get("session_id"),record.get("state"))!=(job,session,"admitted"):
        return 65
    with tempfile.NamedTemporaryFile(dir=directory) as temp:
        temp.write(json.dumps(dict(job=job,nonce=nonce,choice=choice)).encode())
        temp.flush()
        os.link(temp.name,directory/(stem+"-decision-"+nonce+".json"))
    return 0


if __name__=="__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, TypeError, KeyError):
        sys.exit(65)
