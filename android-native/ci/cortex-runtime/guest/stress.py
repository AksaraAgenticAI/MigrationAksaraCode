#!/usr/bin/env python3
"""Load on the Cortex runtime, with numbers. One "number NAME VALUE UNIT" line each; exit 1 when something broke."""
import concurrent.futures
import hashlib
import mmap
import os
from pathlib import Path
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time

ROUNDS = int(os.environ.get('STRESS_ROUNDS', '1'))


def number(name, value, unit):
    print(f'number {name} {value:.1f} {unit}' if isinstance(value, float) else f'number {name} {value} {unit}', flush=True)


def timed(action):
    start = time.perf_counter()
    action()
    return time.perf_counter() - start


def starts():
    """Programs started one after another and from eight threads at once."""
    def one(_=None):
        assert subprocess.run(['/usr/bin/true']).returncode == 0
    number('program_start', timed(lambda: [one() for _ in range(200)]) / 200 * 1000, 'ms')
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        number('program_starts_8_at_once', 400 / timed(lambda: list(pool.map(one, range(400)))), 'per second')


def crowd():
    """150 programs alive at the same time, each in a pipe with its own answer."""
    children = [subprocess.Popen(['/bin/cat'], stdin=subprocess.PIPE, stdout=subprocess.PIPE) for _ in range(150)]
    for index, child in enumerate(children):
        child.stdin.write(f'{index}'.encode() * 1000)
        child.stdin.close()
    for index, child in enumerate(children):
        assert child.stdout.read() == f'{index}'.encode() * 1000 and child.wait() == 0
        child.stdout.close()
    number('programs_alive_at_once', len(children), 'programs')


def files(folder):
    """20 000 small files: make, look at, list, rename, link, remove."""
    def make():
        for index in range(20000):
            path = folder / str(index % 100)
            path.mkdir(exist_ok=True)
            (path / str(index)).write_text(str(index))
    number('small_files_written', 20000 / timed(make), 'per second')
    number('stat', 40000 / timed(lambda: [os.stat(folder / str(i % 100) / str(i)) for _ in range(2) for i in range(20000)]), 'per second')
    assert sum(len(names) for _, _, names in os.walk(folder)) == 20000
    number('hard_links', 200 / timed(lambda: [os.link(folder / '0' / str(i * 100), folder / f'link{i}') for i in range(200)]), 'per second')
    assert all((folder / f'link{i}').read_text() == str(i * 100) for i in range(200))
    number('files_removed', 20200 / timed(lambda: shutil.rmtree(folder)), 'per second')


def large(folder):
    """256 MB written, synchronised, read back and mapped."""
    path, block = folder / 'large', os.urandom(1 << 20)
    wanted = hashlib.sha256(block * 8).hexdigest()

    def write():
        with path.open('wb') as out:
            for _ in range(256):
                out.write(block)
            out.flush()
            os.fsync(out.fileno())
    number('file_written', 256 / timed(write), 'MB per second')

    def read():
        with path.open('rb') as source:
            while source.read(1 << 20):
                pass
    number('file_read', 256 / timed(read), 'MB per second')
    with path.open('rb') as source, mmap.mmap(source.fileno(), 0, access=mmap.ACCESS_READ) as view:
        assert hashlib.sha256(view[:8 << 20]).hexdigest() == wanted
    path.unlink()


def shared(folder):
    """Several programs write one database and one log at once; nothing is lost or mixed."""
    base = sqlite3.connect(folder / 'd')
    base.execute('pragma journal_mode=wal')
    base.execute('create table t(w, n)')
    base.commit()
    code = '''import sqlite3,sys,os
c=sqlite3.connect(sys.argv[1]+"/d",timeout=120)
f=os.open(sys.argv[1]+"/log",os.O_WRONLY|os.O_APPEND|os.O_CREAT)
for i in range(100):
    c.execute("insert into t values(?,?)",(sys.argv[2],i));c.commit();os.write(f,(sys.argv[2]*50+"\\n").encode())'''
    workers = [subprocess.Popen([sys.executable, '-c', code, str(folder), str(i)]) for i in range(6)]
    assert [w.wait() for w in workers] == [0] * 6
    assert base.execute('select count(*) from t').fetchone()[0] == 600 and base.execute('pragma integrity_check').fetchone()[0] == 'ok'
    lines = (folder / 'log').read_text().splitlines()
    assert len(lines) == 600 and all(len(set(line)) == 1 and len(line) == 50 for line in lines)
    number('database_commits_from_6_programs', len(lines), 'commits')


def threads():
    """300 threads that each start a program's worth of work and end."""
    done = []
    pool = [threading.Thread(target=lambda: done.append(sum(range(1000)))) for _ in range(300)]
    for thread in pool:
        thread.start()
    for thread in pool:
        thread.join()
    assert len(done) == 300
    number('threads', len(done), 'threads')


def ours():
    return sum(1 for entry in Path('/proc').iterdir() if entry.name.isdecimal())


def main():
    before, descriptors, failed = ours(), len(os.listdir('/proc/self/fd')), 0
    for _ in range(ROUNDS):
        with tempfile.TemporaryDirectory(prefix='stress.') as name:
            folder = Path(name)
            (folder / 'files').mkdir()
            for check, arguments in ((starts, ()), (crowd, ()), (files, (folder / 'files',)), (large, (folder,)), (shared, (folder,)), (threads, ())):
                try:
                    check(*arguments)
                    print('ok stress_' + check.__name__, flush=True)
                except Exception as problem:  # every kind of load is reported
                    failed = 1
                    print(f'FAIL stress_{check.__name__}: {type(problem).__name__}: {problem}', flush=True)
    time.sleep(.5)
    left = ours() - before, len(os.listdir('/proc/self/fd')) - descriptors
    print(('ok' if left == (0, 0) else 'FAIL') + f' stress_nothing_left: {left[0]} programs, {left[1]} open files', flush=True)
    return 1 if failed or left != (0, 0) else 0


if __name__ == '__main__':
    sys.exit(main())
