import json, os, pathlib, re, select, shutil, subprocess, sys, tempfile, time
persistent=len(sys.argv)>1 and sys.argv[1]=="session"
seq=0
def session_emit(seq,state,rows):
    print("@AKSARA_INSPECT:"+json.dumps({"seq":seq,"state":state,"rows":[str(x)[:4000] for x in rows[:24]]},ensure_ascii=True),flush=True)
def session_input(limit=400000):
    raw=sys.stdin.buffer.readline(limit+1)
    if not raw:raise EOFError("Editor session closed")
    if len(raw)>limit or not raw.endswith(b"\n"):raise ValueError("Editor request limit")
    row=json.loads(raw)
    if not isinstance(row,dict):raise ValueError("Invalid editor request")
    return row
def main():
    global seq
    if persistent:row=session_input()
    else:
        raw=sys.stdin.buffer.read(400001)
        if len(raw)>400000:raise ValueError("Input limit")
        row=json.loads(raw)
    suffix=row.get("suffix")
    source=row.get("text")
    position=row.get("position")
    if suffix not in (".c",".cpp",".cc",".cxx") or not isinstance(source,str) or not 0<len(source.encode("utf-8"))<=65536 or "\0" in source:
        raise ValueError("Invalid source")
    attach=row.get("query")=="attach"
    if (row.get("query") not in ("breakpoint","attach")) or (attach and not persistent) or not isinstance(position,dict):
        raise ValueError("Invalid breakpoint")
    line=position.get("line")
    if type(line) is not int or not 0<=line<len(source.split("\n")):
        raise ValueError("Invalid breakpoint line")
    gdb=shutil.which("gdb")
    cc=shutil.which("cc" if suffix==".c" else "c++") or shutil.which("clang" if suffix==".c" else "clang++")
    if not gdb or not cc:
        if persistent:session_emit(0,"closed",["Debugger: Not installed (GDB and matching compiler required)"])
        else:print("Debugger: Not installed (GDB and matching compiler required)")
        return
    with tempfile.TemporaryDirectory(prefix="aksara-debug-source-") as work:
        env=dict(os.environ,HOME=work,XDG_CONFIG_HOME=work,XDG_CACHE_HOME=work,LC_ALL="C",LANG="C",DEBUGINFOD_URLS="")
        for key in ("GDBHISTFILE","CPATH","C_INCLUDE_PATH","CPLUS_INCLUDE_PATH","LIBRARY_PATH","GCC_EXEC_PREFIX","COMPILER_PATH"):
            env.pop(key,None)
        file=pathlib.Path(work,"source"+suffix)
        file.write_text(source,encoding="utf-8")
        target=pathlib.Path(work,"target")
        with tempfile.TemporaryFile() as log:
            build=subprocess.run([cc,"-g","-O0",str(file),"-o",str(target)],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,timeout=10)
            if build.returncode!=0:
                log.seek(0)
                message=log.read(8192).decode("utf-8","replace")
                if persistent:session_emit(0,"closed",["Debugger: Compile failed",message])
                else:
                    print("Debugger: Compile failed")
                    print(message)
                return
        proc=subprocess.Popen([gdb,"--nx","--quiet","--interpreter=mi2","-iex","set auto-load off","-iex","set disable-randomization off"],cwd=work,env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        pending=b""
        total=0
        deadline=time.monotonic()+16
        token=0
        attached=None
        attached_identity=None
        reported_pid=None
        def read():
            nonlocal pending,total
            while b"\n" not in pending:
                remaining=deadline-time.monotonic()
                if remaining<=0 or not select.select([proc.stdout],[],[],remaining)[0]:
                    raise TimeoutError("Debugger response timeout")
                data=os.read(proc.stdout.fileno(),4096)
                if not data:raise EOFError("Debugger exited")
                total+=len(data)
                if total>(524288 if persistent else 65536):raise ValueError("Debugger output limit")
                pending+=data
            result,pending=pending.split(b"\n",1)
            return result.decode("utf-8","replace").rstrip("\r")
        def command(text,expected="done",stop=False):
            nonlocal token,reported_pid
            token+=1
            marker=str(token)+"^"
            proc.stdin.write((str(token)+text+"\n").encode())
            proc.stdin.flush()
            accepted=False
            stopped=None
            while True:
                response=read()
                if response.startswith(marker):
                    if not (response==marker+expected or response.startswith(marker+expected+",")):
                        raise ValueError("Debugger rejected "+text.split(" ",1)[0]+": "+response[:500])
                    accepted=True
                    if not stop:return response
                elif response.startswith("=thread-group-started,"):
                    match=re.search(r'(?:^|,)pid="([0-9]+)"(?:,|$)',response)
                    if match:reported_pid=int(match.group(1))
                elif response.startswith("*stopped,"):
                    stopped=response
                if accepted and stopped is not None:return stopped
        def identity(child):
            # A live unreaped Popen child cannot be replaced by an unrelated PID.
            # Check the Linux start token, parent and executable before and after attach.
            if child.poll() is not None:raise ValueError("Owned target already exited")
            root=pathlib.Path("/proc",str(child.pid))
            stat=(root/"stat").read_text()
            fields=stat[stat.rfind(")")+2:].split()
            if len(fields)<20 or int(fields[1])!=os.getpid() or fields[0]=="Z":
                raise ValueError("Owned target identity not verified")
            exe=(root/"exe").resolve(strict=True)
            if exe!=target.resolve(strict=True):raise ValueError("Owned executable identity mismatch")
            return (child.pid,int(fields[19]),str(exe))
        try:
            command("-file-exec-and-symbols "+json.dumps(str(target)))
            # Separate inferior I/O from the debugger protocol.
            command("-inferior-tty-set /dev/null")
            if attach:
                attached=subprocess.Popen([str(target)],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                attached_identity=identity(attached)
                stop=command("-target-attach "+str(attached.pid),expected="done",stop=True)
                if reported_pid!=attached.pid or identity(attached)!=attached_identity:
                    raise ValueError("Attach process identity not verified")
                if 'reason="' not in stop:raise ValueError("Attach stop evidence missing")
                session_emit(0,"ready",["Owned process attached: "+str(attached.pid),"Stop: "+stop[:1800],"Locals: "+command("-stack-list-variables --simple-values")[:3000]])
            else:
                bp=command("-break-insert "+json.dumps(str(file)+":"+str(line+1)))
                match=re.search(r'number="([0-9]+)"',bp)
                if not match:raise ValueError("Missing breakpoint receipt")
                resolved=re.search(r'line="([0-9]+)"',bp)
                if not resolved or int(resolved.group(1))!=line+1:
                    raise ValueError("Breakpoint relocated or line not verified; select an executable line")
                stop=command("-exec-run",expected="running",stop=True)
                if 'reason="breakpoint-hit"' not in stop or ('bkptno="'+match.group(1)+'"') not in stop:
                    raise ValueError("Requested breakpoint not reached: "+stop[:500])
                if 'line="'+str(line+1)+'"' not in stop:
                    raise ValueError("Breakpoint stop line not verified")
            if persistent:
                if not attach:session_emit(0,"ready",["Breakpoint reached: "+stop[:1800],"Locals: "+command("-stack-list-variables --simple-values")[:3000]])
                for expected in range(1,33):
                    row=session_input(8192)
                    seq=expected
                    if type(row.get("seq")) is not int or row["seq"]!=seq:raise ValueError("Debugger request sequence")
                    action=row.get("action")
                    deadline=time.monotonic()+16
                    if action=="close":
                        session_emit(seq,"closed",["Debugger stopped; owned target cleanup requested"])
                        return
                    if attach and identity(attached)!=attached_identity:raise ValueError("Owned target identity changed")
                    if action=="locals":rows=["Locals: "+command("-stack-list-variables --simple-values")[:3000]]
                    elif action=="backtrace":rows=["Stack: "+command("-stack-list-frames 0 15")[:3500]]
                    elif action=="breakpoint":
                        number=row.get("line")
                        if type(number) is not int or not 0<=number<len(source.split("\n")):raise ValueError("Invalid breakpoint line")
                        reply=command("-break-insert "+json.dumps(str(file)+":"+str(number+1)))
                        resolved=re.search(r'line="([0-9]+)"',reply)
                        if not resolved or int(resolved.group(1))!=number+1:raise ValueError("Breakpoint relocated or unverified")
                        rows=["Breakpoint: "+reply[:3000]]
                    elif action in ("next","step","finish","continue"):
                        stopped=command({"next":"-exec-next","step":"-exec-step","finish":"-exec-finish","continue":"-exec-continue"}[action],expected="running",stop=True)
                        reason=re.search(r'reason="([^"]+)"',stopped)
                        if not reason:raise ValueError("Missing debugger stop reason")
                        if reason.group(1) in ("exited","exited-normally","exited-signalled"):
                            session_emit(seq,"closed",["Target exit: "+stopped[:1800]])
                            return
                        rows=["Stop: "+stopped[:1800],"Locals: "+command("-stack-list-variables --simple-values")[:3000]]
                    else:raise ValueError("Unsupported debugger action")
                    session_emit(seq,"closed" if seq==32 else "ready",rows)
                    if seq==32:return
                return
            print("Breakpoint reached: "+stop[:1800],flush=True)
            print("Locals: "+command("-stack-list-variables --simple-values")[:3000],flush=True)
            stepped=command("-exec-next",expected="running",stop=True)
            print("Step: "+stepped[:1800],flush=True)
            if 'reason="end-stepping-range"' not in stepped:
                print("Debugger: Step stopped with a different reason; not verified",flush=True)
                return
            print("Locals after step: "+command("-stack-list-variables --simple-values")[:3000],flush=True)
            print("Debugger: Breakpoint, locals and step verified; target will be terminated, not continued",flush=True)
        finally:
            if proc.poll() is None:
                try:
                    proc.stdin.write(b"999-gdb-exit\n");proc.stdin.flush()
                    proc.wait(timeout=1)
                except (OSError,subprocess.TimeoutExpired):
                    proc.kill();proc.wait(timeout=1)
            if attached is not None and attached.poll() is None:
                attached.terminate()
                try:attached.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    attached.kill();attached.wait(timeout=2)
try:
    main()
except (ValueError,OSError,EOFError,TimeoutError,subprocess.TimeoutExpired) as exc:
    if persistent:session_emit(seq,"closed",["Debugger: Unverified ("+str(exc)[:800]+")"])
    else:print("Debugger: Unverified ("+str(exc)[:800]+")")