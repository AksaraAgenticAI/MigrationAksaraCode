#!/usr/bin/env python3
"""Atomic managed OpenCode publication/rollback, preserving the previous executable.

The caller owns agent/install locks and verifies the release archive first. This helper
owns a separate publication lock, verifies real execution, and never replaces user data,
configuration, profiles or an independently changed command during rollback.
"""
import contextlib
import datetime
import fcntl
import hashlib
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile


class Failure(Exception):
    def __init__(self, message, code=1):
        super().__init__(message); self.code=code


def sha(path):
    digest=hashlib.sha256()
    with Path(path).open('rb') as stream:
        while True:
            block=stream.read(1024*1024)
            if not block: break
            digest.update(block)
    return digest.hexdigest()


def regular(path):
    try: mode=Path(path).lstat().st_mode
    except FileNotFoundError: return False
    if not stat.S_ISREG(mode): raise Failure('Managed executable/backup is not a regular file; retained untouched')
    return True


def sync_dir(path):
    fd=os.open(path,os.O_RDONLY|os.O_DIRECTORY)
    try: os.fsync(fd)
    finally: os.close(fd)


def copy_stage(source,directory,mode=0o755):
    fd=os.open(source,os.O_RDONLY|os.O_NOFOLLOW)
    temporary=None
    try:
        if not stat.S_ISREG(os.fstat(fd).st_mode): raise Failure('Source is not a regular file')
        with tempfile.NamedTemporaryFile(dir=directory,prefix='.opencode-',delete=False) as out:
            temporary=Path(out.name)
            with os.fdopen(fd,'rb',closefd=False) as stream: shutil.copyfileobj(stream,out,1024*1024)
            out.flush();os.fchmod(out.fileno(),mode);os.fsync(out.fileno())
        return temporary
    except BaseException:
        if temporary is not None: temporary.unlink(missing_ok=True)
        raise
    finally: os.close(fd)


def probe(path):
    with tempfile.TemporaryFile() as output:
        try:
            result=subprocess.run([str(path),'--version'],stdout=output,stderr=subprocess.STDOUT,timeout=45)
        except subprocess.TimeoutExpired: raise Failure('Executable verification timed out',124)
        except PermissionError: raise Failure('Executable permission denied',126)
        except FileNotFoundError: raise Failure('Executable/interpreter not found',127)
        code=result.returncode if result.returncode>=0 else 128-result.returncode
        output.seek(max(0,output.seek(0,os.SEEK_END)-2048))
        version=output.read(2048).decode('utf-8',errors='replace').strip()
        if code: raise Failure('Executable verification failed (exit '+str(code)+')',code)
        if not version: raise Failure('Executable returned no version evidence',70)
        return version


class OpenCodeTransaction:
    def __init__(self):
        self.home=Path.home().resolve()
        self.bin=self.home/'.local/bin'
        self.store=self.home/'.local/state/aksara-agents/rollback/opencode'
        self.target=self.bin/'opencode'
        self.journal=self.store/'transaction.json'

    @contextlib.contextmanager
    def lock(self):
        self.bin.mkdir(parents=True,exist_ok=True)
        self.store.mkdir(parents=True,exist_ok=True,mode=0o700)
        if self.bin.is_symlink() or self.store.is_symlink(): raise Failure('Managed directory is a symlink; retained untouched')
        fd=os.open(self.store/'publication.lock',os.O_CREAT|os.O_RDWR|os.O_NOFOLLOW,0o600)
        try:
            try: fcntl.flock(fd,fcntl.LOCK_EX|fcntl.LOCK_NB)
            except BlockingIOError: raise Failure('OpenCode publication is busy',75)
            yield
        finally: os.close(fd)

    def read(self):
        if not self.journal.exists(): return None
        if not regular(self.journal) or self.journal.stat().st_size>65536: raise Failure('Invalid transaction record')
        try: record=json.loads(self.journal.read_text())
        except (OSError,ValueError): raise Failure('Unreadable transaction record; inspect before repair')
        if not isinstance(record,dict) or record.get('schema')!=1: raise Failure('Unknown transaction record schema')
        for key in ('new_sha','old_sha'):
            value=record.get(key)
            if value is not None and (not isinstance(value,str) or len(value)!=64 or any(c not in '0123456789abcdef' for c in value)):
                raise Failure('Invalid binary digest in transaction record')
        if not record.get('new_sha'): raise Failure('Transaction has no published binary identity')
        mode=record.get('old_mode',0o755)
        if type(mode) is not int or not 0<=mode<=0o777: raise Failure('Invalid previous executable permissions in transaction record')
        return record

    def write(self,record):
        record={**record,'schema':1,'updated_utc':datetime.datetime.now(datetime.timezone.utc).isoformat()}
        path=None
        try:
            with tempfile.NamedTemporaryFile(mode='w',dir=self.store,prefix='.transaction-',delete=False) as out:
                path=Path(out.name);json.dump(record,out);out.write('\n');out.flush();os.fsync(out.fileno())
            os.replace(path,self.journal);sync_dir(self.store)
        finally:
            if path is not None: path.unlink(missing_ok=True)

    def restore(self,record,phase):
        previous=record.get('old_sha')
        if previous is None: raise Failure('No previous managed OpenCode binary is available',69)
        backup=self.store/(previous+'.bin')
        if not regular(backup) or sha(backup)!=previous: raise Failure('Previous binary backup is missing or damaged')
        current=sha(self.target) if regular(self.target) else None
        if current==previous:
            version=probe(self.target);self.write({**record,'phase':phase});return version
        if current!=record['new_sha']: raise Failure('Current command changed independently; rollback refused without overwriting it',75)
        staged=copy_stage(backup,self.bin,int(record.get('old_mode',0o755))&0o777)
        try:
            version=probe(staged)
            if sha(self.target)!=record['new_sha']: raise Failure('Current command changed during rollback; retained untouched',75)
            os.replace(staged,self.target);sync_dir(self.bin)
            probe(self.target)
            self.write({**record,'phase':phase})
            return version
        finally: staged.unlink(missing_ok=True)

    def prune(self,kept):
        """Each copy is a whole executable, and only the recorded one can be restored: the others just fill the phone."""
        for path in self.store.glob('*.bin'):
            name=path.name[:-4]
            if name!=kept and len(name)==64 and all(c in '0123456789abcdef' for c in name):
                with contextlib.suppress(OSError): path.unlink()

    def publish(self,candidate):
        candidate=Path(candidate)
        if not regular(candidate): raise Failure('Candidate is missing')
        staged=copy_stage(candidate,self.bin)
        published=False
        record=None
        try:
            version=probe(staged)
            new_sha=sha(staged)
            previous=self.read()
            old_sha=sha(self.target) if regular(self.target) else None
            if old_sha==new_sha:
                probe(self.target)
                if previous is not None and previous.get('new_sha')==new_sha:
                    self.write({**previous,'phase':'published'})
                return 'Already at the verified candidate; previous rollback copy retained'
            old_mode=self.target.stat().st_mode&0o777 if old_sha else 0o755
            if old_sha:
                backup=copy_stage(self.target,self.store,0o700)
                try:
                    if sha(backup)!=old_sha: raise Failure('Current command changed while backing up; retained untouched',75)
                    os.replace(backup,self.store/(old_sha+'.bin'));sync_dir(self.store)
                finally: backup.unlink(missing_ok=True)
            record={'schema':1,'phase':'prepared','new_sha':new_sha,'old_sha':old_sha,'old_mode':old_mode,'version':version}
            self.write(record)
            if (sha(self.target) if regular(self.target) else None)!=old_sha:
                raise Failure('Current command changed during publication; retained untouched',75)
            os.replace(staged,self.target);published=True;sync_dir(self.bin)
            probe(self.target)
            self.write({**record,'phase':'published'})
            self.prune(old_sha)
            return 'Published verified OpenCode; previous executable retained for explicit rollback'
        except (OSError,Failure) as exc:
            if published and record is not None:
                try:
                    if record['old_sha'] is not None:
                        self.restore(record,'restored-after-failure')
                    elif regular(self.target) and sha(self.target)==record['new_sha']:
                        self.target.unlink();sync_dir(self.bin);self.write({**record,'phase':'failed-no-previous'})
                except (OSError,Failure) as recovery:
                    raise Failure(str(exc)+'; automatic restoration could not complete: '+str(recovery)) from exc
            raise
        finally: staged.unlink(missing_ok=True)

    def retained(self):
        record=self.read()
        if record is None or record.get('old_sha') is None or not regular(self.target): return False
        if sha(self.target)!=record['old_sha']: return False
        probe(self.target)
        return True

    def status(self):
        record=self.read()
        if record is None: return {'state':'no recorded binary transaction'}
        current=sha(self.target) if regular(self.target) else None
        return {'phase':record.get('phase'),'current_sha256':current,'candidate_matches':current==record['new_sha'],
                'previous_matches':record.get('old_sha') is not None and current==record['old_sha'],
                'previous_backup_valid':record.get('old_sha') is not None and regular(self.store/(record['old_sha']+'.bin')) and sha(self.store/(record['old_sha']+'.bin'))==record['old_sha']}


def main():
    os.umask(0o077)
    if len(sys.argv)<3 or sys.argv[2]!='opencode': return 2
    operation=sys.argv[1]
    if operation not in ('publish','rollback','status','retained') or len(sys.argv)!=(4 if operation=='publish' else 3): return 2
    transaction=OpenCodeTransaction()
    try:
        with transaction.lock():
            if operation=='publish': print(transaction.publish(sys.argv[3]))
            elif operation=='rollback':
                record=transaction.read()
                if record is None: raise Failure('No recorded previous OpenCode binary',69)
                print('Previous OpenCode restored: '+transaction.restore(record,'rolled-back'))
            elif operation=='retained': return 0 if transaction.retained() else 1
            else: print(json.dumps(transaction.status()))
        return 0
    except Failure as exc:
        print('OpenCode transaction: '+str(exc),file=sys.stderr);return exc.code
    except OSError as exc:
        print('OpenCode transaction I/O failure: '+str(exc),file=sys.stderr);return 1


if __name__=='__main__':raise SystemExit(main())
