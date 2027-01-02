#!/bin/bash
# Real programs in the Cortex workspace, built and run the way a developer would. Runs inside Ubuntu.
# Usage: workloads.sh [check ...]; without names every check runs. One line per check:
#   ok NAME (seconds) | skip NAME: what is missing | FAIL NAME (seconds): last lines
# Everything stays below one temporary directory and nothing needs the network. Exit 1 if a check failed.
set -u
WORK=$(mktemp -d "${TMPDIR:-/tmp}/workloads.XXXXXX") || exit 2
trap 'rm -rf "$WORK"' EXIT
export HOME="$WORK/home" GOPATH="$WORK/go" GOCACHE="$WORK/gocache" CARGO_HOME="$WORK/cargo" GIT_CONFIG_NOSYSTEM=1 GOFLAGS=-mod=mod GOTOOLCHAIN=local
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
mkdir -p "$HOME"
need() { local c; for c; do command -v "$c" >/dev/null || { echo "$c" > "$WORK/missing"; return 1; }; done; }
is() { [ "$1" = "$2" ] || { echo "got '$1', wanted '$2'"; return 1; }; }

check_elf_static() {
  need gcc && printf '#include <stdio.h>\n#include <unistd.h>\nint main(int c,char**v){FILE*f=fopen("/etc/os-release","r");char b[64]="";if(f)fgets(b,64,f);printf("%%s:%%d:%%d:%%s",v[1],c,(int)getuid(),b);}\n' > s.c
  for kind in "-static" "-static-pie" "-no-pie" "-pie -fPIE"; do
    gcc $kind s.c -o s || return 1
    # A program without the C library's loader is one that no preloaded library reaches
    out=$(./s "a b") || { echo "$kind: exit $?"; return 1; }
    case $kind in -static*) want="a b:2:$(id -u):"; out=${out%%PRETTY*}; out=${out%%NAME*};; *) want="a b:2:$(id -u):$(head -1 /etc/os-release)";; esac
    is "$out" "$want" || { echo "$kind"; return 1; }
  done
}
check_elf_scripts() {
  printf '#!/usr/bin/env bash\necho env:$1\n' > a; printf '#!/bin/sh -e\necho sh:$1\n' > b; printf 'echo plain:$1\n' > c; printf '#!%s/a\n' "$PWD" > d; chmod +x a b c d
  is "$(./a 1)$(./b 2)$(bash -c './c 3')" "env:1sh:2plain:3" && is "$(./d)" "env:./d" && is "$(env -i "$PWD/b" 4)" "sh:4" && is "$(env -i /bin/true; echo $?)" 0
}
check_elf_damaged() {
  cp /usr/bin/true t; truncate -s 200 t; cp /usr/bin/true u; printf '\x3e' | dd of=u bs=1 seek=18 conv=notrunc 2>/dev/null; : > e; printf '\x7fELF' > h; head -c 4096 /dev/urandom > r; chmod +x t u e h r
  # Each must end with an error and nothing may hang, loop or start something else. An empty file is an empty script.
  for f in t u h r; do timeout 20 ./$f >/dev/null 2>&1; rc=$?; case $rc in 0|124) echo "$f: exit $rc"; return 1;; esac; done
  # The runtime makes a program without the execute permission runnable (archives unpacked by Android lose it), so that is no error here.
  timeout 20 bash -c ./e && { ./absent 2>/dev/null; is $? 127; }
}
check_exec_chain() {
  need python3 && python3 - <<'P'
import os, subprocess, sys
# 60 programs, each started by the one before; 100 kB of arguments; 2000 variables
n = subprocess.run([sys.executable, '-c', 'import os,sys\nn=int(sys.argv[2])\nif n: os.execv(sys.executable,[sys.executable,"-c",sys.argv[1],sys.argv[1],str(n-1)])\nprint("end",os.getpid())', 'x', '0'], capture_output=True, text=True)
assert n.stdout.startswith('end'), n
code = 'import os,sys\nn=int(sys.argv[2])\nif n: os.execv(sys.executable,[sys.executable,"-c",sys.argv[1],sys.argv[1],str(n-1)])\nprint("end")'
assert subprocess.run([sys.executable, '-c', code, code, '60'], capture_output=True, text=True).stdout == 'end\n'
args = ['a' * 99] * 1000
assert len(subprocess.run(['/bin/echo'] + args, capture_output=True).stdout) == 100000
env = dict(os.environ, **{f'V{i}': 'v' * 20 for i in range(2000)})
assert int(subprocess.run('env | grep -c ^V', shell=True, env=env, capture_output=True).stdout) >= 2000
P
}
check_c_make() {
  need make gcc && mkdir src && for i in $(seq 40); do echo "int f$i(int x){return x+$i;}" > src/f$i.c; done
  { for i in $(seq 40); do echo "int f$i(int);"; done; echo '#include <stdio.h>'; echo 'int main(){int s=0;'; for i in $(seq 40); do echo "s=f$i(s);"; done; echo 'printf("%d\n",s);}'; } > main.c
  printf 'O=$(patsubst %%.c,%%.o,$(wildcard src/*.c))\nlibf.so: $(O)\n\tgcc -shared -o $@ $^\n%%.o: %%.c\n\tgcc -fPIC -c $< -o $@\nmain: main.c libf.so\n\tgcc main.c -L. -lf -Wl,-rpath,'"'"'$$ORIGIN'"'"' -o $@\n' > Makefile
  make -s -j8 main && is "$(./main)" 820 && (cd / && is "$("$OLDPWD/main")" 820)
}
check_cpp_cmake() {
  need cmake ctest g++ && cat > CMakeLists.txt <<'P'
cmake_minimum_required(VERSION 3.20)
project(t CXX)
set(CMAKE_CXX_STANDARD 20)
find_package(Threads REQUIRED)
add_library(l SHARED l.cpp)
add_executable(t t.cpp)
target_link_libraries(t l Threads::Threads)
enable_testing()
add_test(NAME t COMMAND t)
P
  echo '#include <stdexcept>
void boom(){throw std::runtime_error("x");}' > l.cpp
  echo '#include <thread>
#include <vector>
#include <atomic>
#include <filesystem>
#include <stdexcept>
void boom();
int main(){std::atomic<long> n{0};std::vector<std::thread> v;for(int i=0;i<16;i++)v.emplace_back([&]{for(int k=0;k<10000;k++)n++;});for(auto&t:v)t.join();
try{boom();return 2;}catch(const std::runtime_error&){}return n==160000&&std::filesystem::exists("/etc/os-release")?0:1;}' > t.cpp
  cmake -S . -B b >/dev/null && cmake --build b -j4 >/dev/null && ctest --test-dir b --output-on-failure
}
check_rust_cargo() {
  need cargo rustc && cargo init -q --name t . && cat > src/main.rs <<'P'
use std::{process::Command, thread};
fn sum() -> u64 { (0..8).map(|i| thread::spawn(move || (0..1000u64).map(|x| x * i).sum::<u64>())).map(|t| t.join().unwrap()).sum() }
fn main() {
    let o = Command::new("uname").arg("-m").output().unwrap();
    println!("{} {}", sum(), String::from_utf8_lossy(&o.stdout).trim());
}
#[test]
fn adds() { assert_eq!(sum(), 13986000); assert!(std::fs::read_to_string("/etc/os-release").unwrap().contains("ubuntu")); }
P
  cargo test -q --offline && is "$(cargo run -q --release --offline)" "13986000 $(uname -m)"
}
check_go_module() {
  need go && go mod init example.invalid/t 2>/dev/null && cat > main.go <<'P'
package main
import ("fmt"; "net"; "io"; "os"; "os/exec"; "sync")
func sum() int { var w sync.WaitGroup; var m sync.Mutex; s := 0; for i := 0; i < 200; i++ { w.Add(1); go func() { defer w.Done(); m.Lock(); s += i; m.Unlock() }() }; w.Wait(); return s }
func main() {
  l, e := net.Listen("tcp", "127.0.0.1:0"); if e != nil { panic(e) }
  go func() { c, _ := l.Accept(); io.WriteString(c, "hello"); c.Close() }()
  c, e := net.Dial("tcp", l.Addr().String()); if e != nil { panic(e) }
  b, _ := io.ReadAll(c); o, e := exec.Command("uname", "-m").Output(); if e != nil { panic(e) }
  _, e = os.Stat("/etc/os-release"); fmt.Println(sum(), string(b), e == nil, len(o) > 1)
}
P
  echo 'package main
import "testing"
func TestSum(t *testing.T) { if sum() != 19900 { t.Fatal(sum()) } }' > main_test.go
  CGO_ENABLED=0 go build -o static . && is "$(./static)" "19900 hello true true" && go vet . && go test . && go build -ldflags='-s -w' -o small . && is "$(./small)" "19900 hello true true"
}
check_static_go_refusals() {
  # A static program asks the kernel itself. It must get an error for what Android refuses, and go on
  need go && go mod init example.invalid/refused 2>/dev/null && cat > main.go <<'P'
package main
import ("fmt"; "os"; "syscall")
func main() {
	for name, call := range map[string][4]uintptr{"fanotify_init": {262, 0, 0, 0}, "mq_unlink": {181, 0, 0, 0}, "semget": {190, 0, 1, 0}, "pidfd_open": {434, uintptr(os.Getpid()), 0, 0}} {
		if _, _, e := syscall.Syscall(call[0], call[1], call[2], call[3]); e != 0 { fmt.Fprintln(os.Stderr, name, e) }
	}
	fmt.Println("went on")
}
P
  CGO_ENABLED=0 go build -o refused . && is "$(./refused)" "went on"
}
check_typescript() {
  # The compiler of TypeScript 7 is a static Go program. The caller provides its two packages
  need node; [ -f /sdcard/typescript.tgz ] && [ -f /sdcard/typescript-linux-arm64.tgz ] || { echo "the TypeScript package" > "$WORK/missing"; return 1; }
  mkdir -p node_modules/typescript node_modules/@typescript/typescript-linux-arm64 &&
  tar xzf /sdcard/typescript.tgz --strip-components=1 -C node_modules/typescript && tar xzf /sdcard/typescript-linux-arm64.tgz --strip-components=1 -C node_modules/@typescript/typescript-linux-arm64 || return 1
  local tsc="node node_modules/typescript/bin/tsc"
  $tsc --version | grep -E '^Version 7\.' || { echo "version: exit ${PIPESTATUS[0]}"; return 1; }
  printf 'export const add = (a: number, b: number): number => a + b;\n' > add.ts && printf 'import { add } from "./add";\nconsole.log(add(40, 2));\n' > main.ts
  $tsc --strict --module commonjs --ignoreConfig --outDir out main.ts || return 1
  is "$(node out/main.js)" 42 || return 1
  echo 'const wrong: number = "text"; export { wrong };' > bad.ts; $tsc --noEmit --ignoreConfig bad.ts > said && { echo "a type error passed"; return 1; }; grep -q TS2322 said || { cat said; return 1; }
}
check_java_jar() {
  need javac jar java && mkdir -p p && cat > p/M.java <<'P'
package p;
import java.net.*; import java.net.http.*; import java.nio.file.*; import java.util.stream.*;
public class M { public static void main(String[] a) throws Exception {
  var s = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
  s.createContext("/", e -> { e.sendResponseHeaders(200, 2); e.getResponseBody().write("ok".getBytes()); e.close(); }); s.start();
  var r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.getAddress().getPort())).build(), HttpResponse.BodyHandlers.ofString()).body(); s.stop(0);
  var o = new String(new ProcessBuilder("uname", "-m").start().getInputStream().readAllBytes()).trim();
  System.out.println(r + IntStream.range(0, 100000).parallel().sum() + Files.exists(Path.of("/etc/os-release")) + o.isEmpty()); System.exit(0); } }
P
  javac -d out p/M.java && jar --create --file t.jar --main-class p.M -C out . && is "$(java -Xmx256m -jar t.jar)" "ok704982704truefalse"
}
check_python_extension() {
  need python3 gcc && python3 -m venv --system-site-packages v && cat > m.c <<'P'
#include <Python.h>
static PyObject *two(PyObject *s, PyObject *a) { return PyLong_FromLong(42); }
static PyMethodDef d[] = {{"two", two, METH_NOARGS, ""}, {0}};
static struct PyModuleDef m = {PyModuleDef_HEAD_INIT, "m", 0, -1, d};
PyMODINIT_FUNC PyInit_m(void) { return PyModule_Create(&m); }
P
  [ -e "$(python3 -c 'import sysconfig;print(sysconfig.get_path("include"))')/Python.h" ] || { echo python3-dev > "$WORK/missing"; return 1; }
  gcc -shared -fPIC $(python3-config --includes) m.c -o m.so && is "$(v/bin/python -c 'import m;print(m.two())')" 42 || return 1
  # A file: the processes of spawn and forkserver import it again
  cat > pool.py <<'P'
import asyncio, multiprocessing as mp, concurrent.futures as f
def sq(x): return x * x
async def go():
    s = await asyncio.start_server(lambda r, w: (w.write(b'hi'), w.close()), '127.0.0.1', 0)
    r, w = await asyncio.open_connection(*s.sockets[0].getsockname()); return await r.read()
if __name__ == '__main__':
    assert asyncio.run(go()) == b'hi'
    for how in ('fork', 'spawn', 'forkserver'):
        with f.ProcessPoolExecutor(4, mp_context=mp.get_context(how)) as p: assert sum(p.map(sq, range(50))) == 40425, how
P
  v/bin/python pool.py
}
check_node_workers() {
  need node && cat > t.mjs <<'P'
import { Worker, isMainThread, parentPort } from 'node:worker_threads'
import { spawnSync, fork } from 'node:child_process'; import http from 'node:http'; import fs from 'node:fs'; import assert from 'node:assert'
if (process.argv[2] === 'child') { process.send('pong') } else if (!isMainThread) { parentPort.postMessage(7) } else {
  const n = await Promise.all([...Array(4)].map(() => new Promise((ok, no) => new Worker(new URL(import.meta.url)).on('message', ok).on('error', no))))
  assert.equal(n.reduce((a, b) => a + b), 28)
  assert.match(spawnSync('uname', ['-m'], { encoding: 'utf8' }).stdout, /\w/)
  assert.equal(await new Promise(ok => fork(new URL(import.meta.url), ['child']).on('message', ok)), 'pong')
  const s = http.createServer((q, r) => r.end('ok')).listen(0, '127.0.0.1'); await new Promise(ok => s.on('listening', ok))
  assert.equal(await (await fetch(`http://127.0.0.1:${s.address().port}`)).text(), 'ok'); s.close(); s.closeAllConnections()
  const seen = new Promise(ok => { const w = fs.watch('.', (e, f) => { if (f === 'new') { w.close(); ok(f) } }) }); fs.writeFileSync('new', ''); await seen
}
P
  node t.mjs
}
check_pnpm_links() {
  need pnpm node && mkdir -p dep && echo '{"name":"dep","version":"1.0.0","main":"i.js"}' > dep/package.json && echo 'module.exports=5' > dep/i.js && (cd dep && npm pack --silent >/dev/null) &&
  for p in a b; do mkdir $p; echo '{"name":"'$p'","version":"1.0.0","dependencies":{"dep":"file:../dep/dep-1.0.0.tgz"}}' > $p/package.json; (cd $p && pnpm install --offline --store-dir "$WORK/store" --package-import-method=hardlink >/dev/null) || return 1; is "$(cd $p && node -p 'require("dep")')" 5 || return 1; done
}
check_git_repository() {
  need git && git init -q r && (cd r && for i in $(seq 30); do echo $i > f$i; git add . && git commit -qm c$i; done; git checkout -qb x && echo x > f1 && git commit -qam x && git checkout -q - && git merge -q --no-edit x && git gc -q && git fsck --full) >/dev/null &&
  git clone -q r local && git clone -q --no-local r copied && git -C local worktree add -q ../w x && is "$(git -C copied rev-list --count HEAD)$(cat w/f1)" "31x" && is "$(git -C local status --porcelain)" "" &&
  git clone -q --bare r bare && (cd copied && git remote set-url origin ../bare && echo y > y && git add y && git commit -qm y && git push -q origin HEAD) && is "$(git -C bare rev-list --count HEAD)" 32
}
check_hard_links() {
  # Names of one file: what is written through one is read through the other
  echo a > l1 && ln l1 l2 && echo b >> l1 && is "$(tr -d '\n' < l2)" ab && is "$(stat -c %h l2)" 2 && [ l1 -ef l2 ] && rm l1 && is "$(tr -d '\n' < l2)" ab &&
  mkdir t && ln l2 t/l3 && tar cf t.tar l2 t && mkdir o && tar xf t.tar -C o && [ o/l2 -ef o/t/l3 ] && cp -al t t2 && echo c >> t2/l3 && is "$(wc -l < l2)" 3 && mv t2/l3 n && is "$(wc -l < n)" 3
}
check_debugger() {
  # An emulated processor cannot be traced
  [ "${CHECK_MACHINE:-aarch64}" = aarch64 ] || { echo "a real ARM64 processor" > "$WORK/missing"; return 1; }
  need gdb gcc && printf 'int f(int x){return x*2;}\nint main(){return f(21)-42;}\n' > d.c && gcc -g d.c -o d && gdb -q -batch -ex 'break f' -ex run -ex 'print x' -ex finish -ex continue ./d > log 2>&1; grep -q '^\$1 = 21' log && grep -q 'exited normally' log || { tail -4 log; return 1; }
}
check_sqlite_concurrent() {
  need python3 && python3 - <<'P'
import sqlite3, threading
c = sqlite3.connect('d', timeout=60); c.execute('pragma journal_mode=wal'); c.execute('create table t(x)'); c.commit()
def go():
    k = sqlite3.connect('d', timeout=60)
    for i in range(50): k.execute('insert into t values(1)'); k.commit()
t = [threading.Thread(target=go) for _ in range(8)]; [x.start() for x in t]; [x.join() for x in t]
assert c.execute('select count(*) from t').fetchone()[0] == 400 and c.execute('pragma integrity_check').fetchone()[0] == 'ok'
P
}
check_tmux_persistence() {
  need tmux python3 || return 1
  export TMUX_TMPDIR="$WORK"
  tmux -L w new-session -d -s s -x 100 -y 30 'bash --norc' || return 1
  tmux -L w send-keys -t s 'X=kept; stty size > size; echo ready > up' Enter || return 1
  for i in $(seq 100); do [ -s up ] && break; sleep .1; done
  case "$(cat size)" in "29 100"|"30 100") ;; *) cat size; return 1;; esac
  # Keep stdin open. The script utility can forward EOF from /dev/null as Ctrl-D and log the shell out.
  python3 - <<'CLIENT' || return 1
import os, pty, signal, subprocess, time
pid, master = pty.fork()
if pid == 0:
    os.execlp("tmux", "tmux", "-L", "w", "attach", "-t", "s")
try:
    for _ in range(100):
        if subprocess.check_output(["tmux", "-L", "w", "list-clients", "-t", "s"]).strip():
            break
        time.sleep(.05)
    else:
        raise RuntimeError("tmux client never attached")
finally:
    os.kill(pid, signal.SIGKILL)
    _, status = os.waitpid(pid, 0)
    os.close(master)
    if os.waitstatus_to_exitcode(status) != -signal.SIGKILL:
        raise RuntimeError("tmux client exited before disconnect")
CLIENT
  tmux -L w send-keys -t s 'echo $X > again' Enter && for i in $(seq 100); do [ -s again ] && break; sleep .1; done; out=$(cat again); tmux -L w kill-server; is "$out" kept
}
check_packages() {
  need dpkg-deb dpkg apt-get && local a; a=$(dpkg --print-architecture); deb() { mkdir -p $1/DEBIAN $1/opt/workload-$1; echo "$3" > $1/opt/workload-$1/v; printf 'Package: workload-%s\nVersion: %s\nArchitecture: %s\nMaintainer: t <t@example.invalid>\nDescription: t\n%s' $1 $2 $a "${4:-}" > $1/DEBIAN/control; }
  deb a 1 one; deb b 1 two $'Depends: workload-a\n'; printf '#!/bin/sh\ntest ! -e /opt/workload-b/broken\n' > b/DEBIAN/postinst; chmod 755 b/DEBIAN/postinst; touch b/opt/workload-b/broken
  dpkg-deb -b a a.deb >/dev/null && dpkg-deb -b b b.deb >/dev/null || return 1
  trap 'sudo dpkg --purge --force-depends workload-b workload-a >/dev/null 2>&1' RETURN
  sudo apt-get install -y "$PWD/a.deb" "$PWD/b.deb" >/dev/null 2>&1 && { echo "a failing configuration passed"; return 1; }
  is "$(dpkg-query -W -f '${db:Status-Status}' workload-b)" half-configured || return 1
  rm /opt/workload-b/broken && sudo dpkg --configure -a >/dev/null && is "$(dpkg-query -W -f '${db:Status-Status}' workload-b)" installed || return 1
  # An upgrade that is cut off while dpkg unpacks leaves the old or the new file, and can be repeated
  deb a 2 three; head -c 30000000 /dev/urandom > a/opt/workload-a/big; dpkg-deb -Znone -b a a2.deb >/dev/null
  for after in .05 .1 .2 .4 .8; do
    sudo dpkg -i a2.deb >/dev/null 2>&1 & sleep $after; kill -9 $! $(pgrep -P $!) 2>/dev/null; wait $! 2>/dev/null
    case $(cat /opt/workload-a/v) in one|three) ;; *) echo "half a file"; return 1;; esac
  done
  sudo dpkg -i a2.deb >/dev/null && is "$(cat /opt/workload-a/v)" three && cmp a/opt/workload-a/big /opt/workload-a/big || return 1
  # Damaged archives change nothing
  head -c 9000 a2.deb > cut.deb; sudo dpkg -i cut.deb >/dev/null 2>&1 && { echo "a cut archive was installed"; return 1; }; is "$(dpkg-query -W -f '${Version}' workload-a)" 2 && dpkg --audit | { ! grep -q workload; }
}
check_hostile_archives() {
  need python3 tar && python3 - <<'P'
import tarfile, io, zipfile
def add(t, n, **k):
    i = tarfile.TarInfo(n); b = b'evil'; i.size = len(b)
    for a, v in k.items(): setattr(i, a, v)
    t.addfile(i, io.BytesIO(b) if i.isreg() else None)
with tarfile.open('h.tar', 'w') as t:
    add(t, '../escaped'); add(t, '/tmp/workloads-absolute'); add(t, 'link', type=tarfile.SYMTYPE, linkname='..', size=0); add(t, 'link/through')
with zipfile.ZipFile('h.zip', 'w') as z: z.writestr('../escaped', 'evil')
P
  mkdir in && tar xf h.tar -C in 2>/dev/null; [ ! -e escaped ] && [ ! -e through ] && [ ! -e /tmp/workloads-absolute ] || { echo "an archive wrote outside its directory"; return 1; }
  if command -v unzip >/dev/null; then unzip -qo h.zip -d in >/dev/null 2>&1; [ ! -e escaped ]; fi
}
check_backup() {
  # The commands of Aksara's Backup (CortexArchive): a home with its links and permissions, saved and put back in a new folder
  need python3 tar && mkdir -p h/p/bin h/p/many back && (cd h && echo k > p/.env && chmod 600 p/.env && printf '#!/bin/sh\necho run\n' > p/bin/r && chmod 750 p/bin/r && ln -s ../.env p/bin/e && ln p/.env p/hard && echo written >> p/hard && mkdir -p p/empty "p/a b" && echo u > "p/a b/é" && for i in $(seq 1500); do echo $i > p/many/$i; done && truncate -s 20M p/sparse && head -c 3000000 /dev/urandom > p/noise)
  save="tar --ignore-failed-read --warning=no-file-ignored --exclude-caches --anchored -C h -czf - ."; load="tar -xzpf - --no-same-owner --keep-old-files -C"
  $save > b.tgz && $load back < b.tgz && diff -r h back && is "$(stat -c %a back/p/.env back/p/bin/r | tr '\n' ' ')" "600 750 " && is "$(readlink back/p/bin/e)$(back/p/bin/r)" "../.envrun" || return 1
  # Two names of one file are still one file after the restore
  is "$(cat back/p/.env)" "$(printf 'k\nwritten')" && echo later >> back/p/hard && is "$(tail -1 back/p/.env)" later || return 1
  # A cut archive, a damaged one and a second restore over existing work all end with an error and leave the work alone
  mkdir c1 c2; head -c 1500000 b.tgz | $load c1 2>/dev/null && { echo "a cut backup looked whole"; return 1; }
  python3 -c 'd=bytearray(open("b.tgz","rb").read());d[len(d)//2]^=255;open("bad.tgz","wb").write(d)'; $load c2 < bad.tgz 2>/dev/null && { echo "a damaged backup looked whole"; return 1; }
  echo mine > back/p/.env; $load back < b.tgz 2>/dev/null && { echo "existing files were replaced"; return 1; }; is "$(cat back/p/.env)" mine || return 1
  # Stopped in the middle, it can be made again
  $save > stopped.tgz & sleep .2; kill -9 $! 2>/dev/null; wait $! 2>/dev/null; $save | tar -tzf - | grep -c many/ | grep -qx 1501
}
check_no_space() {
  # SMALL is a file system of a few megabytes that the caller provides
  [ -n "${SMALL:-}" ] && [ -d "$SMALL" ] || { echo "a small file system" > "$WORK/missing"; return 1; }
  head -c 40000000 /dev/zero > "$SMALL/f" 2>err && { echo "no error when full"; return 1; }; grep -qi 'no space' err || { cat err; return 1; }
  rm -f "$SMALL/f"; tar cf big.tar -C /usr/bin . 2>/dev/null; tar xf big.tar -C "$SMALL" >/dev/null 2>&1 && { echo "tar hid the error"; return 1; }; rm -rf "${SMALL:?}"/*; echo fine > "$SMALL/g" && is "$(cat "$SMALL/g")" fine; rm -f "$SMALL/g"
}
check_agent_tools() {
  need opencode rg jq uv && opencode --version | grep -Eq '[0-9]+\.[0-9]+' && uv --version >/dev/null && echo '{"a":[1,2]}' | jq -e '.a|length==2' >/dev/null && echo needle > n && is "$(rg -l needle .)" ./n
}

failed=0
all=$(declare -F | sed -n 's/^declare -f check_//p')
for name in ${*:-$all}; do
  declare -F "check_$name" >/dev/null || { echo "FAIL $name: no such check"; failed=1; continue; }
  mkdir -p "$WORK/$name"; rm -f "$WORK/missing"; start=$EPOCHREALTIME
  (cd "$WORK/$name" && "check_$name") > "$WORK/log" 2>&1 < /dev/null; rc=$?
  took=$(awk "BEGIN{printf \"%.1f\", $EPOCHREALTIME-$start}")
  if [ $rc -eq 0 ]; then echo "ok $name ($took s)"
  elif [ -s "$WORK/missing" ]; then echo "skip $name: $(cat "$WORK/missing") is not here"
  else echo "FAIL $name ($took s): exit $rc: $(tail -n 6 "$WORK/log" | tr '\n' '|' | tail -c 600)"; failed=1; fi
  chmod -R u+rwX "$WORK/$name" 2>/dev/null; rm -rf "${WORK:?}/$name"
done
exit $failed
