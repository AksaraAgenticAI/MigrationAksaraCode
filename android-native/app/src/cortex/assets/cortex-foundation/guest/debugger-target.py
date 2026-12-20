import os, re, shutil, subprocess, tempfile
gdb=shutil.which("gdb")
cc=shutil.which("cc") or shutil.which("clang")
if not gdb or not cc:
    print("Debugger target: Not installed (requires GDB and C compiler)")
    raise SystemExit(0)
try:
    with tempfile.TemporaryDirectory(prefix="aksara-owned-debug-") as work:
        env=dict(os.environ,HOME=work,XDG_CONFIG_HOME=work,XDG_CACHE_HOME=work,LC_ALL="C",LANG="C",DEBUGINFOD_URLS="")
        source=os.path.join(work,"probe.c")
        target=os.path.join(work,"probe")
        with open(source,"w",encoding="ascii") as out:
            out.write("int main(void) {\n    volatile int value=42;\n    return value==42 ? 0 : 1;\n}\n")
        build=subprocess.run([cc,"-g","-O0",source,"-o",target],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=8)
        if build.returncode!=0:
            print("Debugger target: Unverified (fixture compile failed)")
            raise SystemExit(0)
        with tempfile.TemporaryFile() as log:
            run=subprocess.run([gdb,"--nx","--quiet","--batch","-iex","set auto-load off","-ex","set disable-randomization off","-ex","file "+target,"-ex","break main","-ex","run","-ex","next","-ex","print value","-ex","continue"],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,timeout=12)
            log.seek(0)
            output=log.read(65537)
        verified=run.returncode==0 and len(output)<=65536 and re.search(rb"Breakpoint 1, main\b",output) and re.search(rb"\$1 = 42(?:\r?\n|$)",output) and re.search(rb"(?m)^3\s+return value==42",output) and re.search(rb"exited normally\]",output)
        print("Debugger target: Breakpoint and expression verified; step and normal exit verified" if verified else "Debugger target: Unverified (launch, ptrace, step, value or exit evidence unavailable)")
except (OSError,subprocess.TimeoutExpired):
    print("Debugger target: Unverified (runtime or timeout)")
print("Owned synthetic executable only; no attach to other processes or user binaries.")