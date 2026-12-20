import json, os, select, shutil, subprocess, tempfile, time, pathlib, sys, stat

tools = ("clangd", "rust-analyzer", "gopls", "typescript-language-server", "pyright-langserver", "lua-language-server", "kotlin-language-server", "jdtls", "gdb", "lldb", "debugpy")
print("Engineering runtime inventory (presence is not capability parity)")
for tool in tools:
    print(tool + "\t" + ("Present" if shutil.which(tool) else "Not installed"))

def session_emit(seq,state,rows):
    print("@AKSARA_INSPECT:"+json.dumps({"seq":seq,"state":state,"rows":[str(x)[:4000] for x in rows[:24]]},ensure_ascii=True),flush=True)
def session_input(limit=400000):
    raw=sys.stdin.buffer.readline(limit+1)
    if not raw:raise EOFError("Editor session closed")
    if len(raw)>limit or not raw.endswith(b"\n"):raise ValueError("Editor request limit")
    row=json.loads(raw)
    if not isinstance(row,dict):raise ValueError("Invalid editor request")
    return row
def lsp_probe(tool, args, source=None, symbols=False, query=None, position=None, persistent=False, project_file=None):
    path = shutil.which(tool)
    if not path:
        return "Not installed"
    proc = None
    seq = 0
    try:
        with tempfile.TemporaryDirectory(prefix="aksara-lsp-") as work:
            env = dict(os.environ, HOME=work, XDG_CONFIG_HOME=work, XDG_CACHE_HOME=work, XDG_DATA_HOME=work, GOPROXY="off", GOSUMDB="off", GOTOOLCHAIN="local")
            root=pathlib.Path.cwd().resolve() if project_file else pathlib.Path(work)
            if project_file:
                parts=pathlib.PurePosixPath(project_file).parts
                if not parts or any(part in ("..",".","/") or part.startswith(".") for part in parts):
                    raise ValueError("Invalid project file")
                snapshot=root.joinpath(*parts)
                if snapshot.resolve()!=snapshot or not snapshot.is_file() or not snapshot.is_relative_to(root):
                    raise ValueError("Project file is not a regular workspace member")
                if snapshot.suffix.lower()!=source[0]:raise ValueError("Source suffix mismatch")
            else:
                snapshot=pathlib.Path(work,"aksara-probe"+(source[0] if source else ".cpp"))
            fixture=source[1] if source else "int main() { return missing_aksara_symbol; }\n"
            if source is not None and not project_file:
                snapshot.write_text(fixture,encoding="utf-8")
            launch=[path]+args+(["--compile-commands-dir="+work] if tool=="clangd" and not project_file else [])
            if tool=="jdtls":launch+=["-data",os.path.join(work,"jdt-workspace")]
            if tool=="rust-analyzer":env["CARGO_NET_OFFLINE"]="true"
            proc=subprocess.Popen(launch,cwd=root,env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
            uri=snapshot.as_uri()
            buffer=b""
            received=0
            request_id=0
            version=1
            cached=None
            def send(method,params,ident=None):
                row={"jsonrpc":"2.0","method":method,"params":params}
                if ident is not None:row["id"]=ident
                wire(row)
            def wire(row):
                message=json.dumps(row).encode()
                if len(message)>400000:raise ValueError("LSP request limit")
                proc.stdin.write(("Content-Length: %d\r\n\r\n"%len(message)).encode()+message)
                proc.stdin.flush()
            def read(deadline):
                nonlocal buffer,received,cached
                while True:
                    if time.monotonic()>=deadline:raise TimeoutError("LSP response timeout")
                    if b"\r\n\r\n" in buffer:
                        header,payload=buffer.split(b"\r\n\r\n",1)
                        lengths=[line.split(b":",1)[1].strip() for line in header.split(b"\r\n") if line.lower().startswith(b"content-length:")]
                        if len(lengths)!=1:raise ValueError("Invalid LSP framing")
                        length=int(lengths[0])
                        if not 0<length<=262144:raise ValueError("Invalid LSP length")
                        if len(payload)>=length:
                            reply=json.loads(payload[:length])
                            buffer=payload[length:]
                            if not isinstance(reply,dict) or reply.get("jsonrpc")!="2.0":raise ValueError("Invalid LSP response")
                            if "method" in reply and "id" in reply:
                                answer={"jsonrpc":"2.0","id":reply["id"]}
                                params=reply.get("params")
                                if reply["method"]=="workspace/configuration" and isinstance(params,dict) and isinstance(params.get("items"),list) and len(params["items"])<=64:
                                    answer["result"]=[None]*len(params["items"])
                                else:answer["error"]={"code":-32601,"message":"Unsupported client request"}
                                wire(answer)
                                continue
                            if reply.get("method")=="textDocument/publishDiagnostics":
                                params=reply.get("params")
                                if isinstance(params,dict) and params.get("uri")==uri and isinstance(params.get("diagnostics"),list):
                                    # A stale unversioned diagnostic is not proof for an edited buffer.
                                    if params.get("version")==version or (version==1 and params.get("version") is None):
                                        cached=params["diagnostics"]
                            return reply
                    if len(buffer)>270000:raise ValueError("LSP buffer limit")
                    ready,_,_=select.select([proc.stdout],[],[],max(0,deadline-time.monotonic()))
                    if not ready:raise TimeoutError("LSP response timeout")
                    data=os.read(proc.stdout.fileno(),4096)
                    if not data:raise EOFError("Language server exited")
                    received+=len(data)
                    if received>(2097152 if persistent else 262144):raise ValueError("LSP output limit")
                    buffer+=data
            def request(method,params):
                nonlocal request_id
                request_id+=1
                ident=request_id
                send(method,params,ident)
                deadline=time.monotonic()+8
                while True:
                    reply=read(deadline)
                    if type(reply.get("id")) is int and reply["id"]==ident and "method" not in reply:
                        if "error" in reply or "result" not in reply:raise ValueError("LSP request rejected: "+method)
                        return reply["result"]
            capabilities={"general":{"positionEncodings":["utf-16"]},"textDocument":{"publishDiagnostics":{"versionSupport":True}}}
            init=request("initialize",{"processId":None,"rootUri":root.as_uri() if project_file else None,"capabilities":capabilities,"workspaceFolders":[{"uri":root.as_uri(),"name":root.name}] if project_file else None})
            if not isinstance(init,dict) or not isinstance(init.get("capabilities"),dict):raise ValueError("Invalid initialize result")
            caps=init["capabilities"]
            if tool!="clangd" and source is None:return "Initialize response verified"
            if caps.get("positionEncoding","utf-16")!="utf-16":return "Unverified (unsupported position encoding)"
            send("initialized",{})
            send("textDocument/didOpen",{"textDocument":{"uri":uri,"languageId":source[2] if source else "cpp","version":version,"text":fixture}})
            def diagnostic_rows(rows):
                rows=[item for item in rows if isinstance(item,dict)]
                counts={i:sum(item.get("severity")==i for item in rows) for i in (1,2)}
                detail=[]
                for item in rows[:4]:
                    span=item.get("range")
                    start=span.get("start") if isinstance(span,dict) else None
                    line=start.get("line") if isinstance(start,dict) else None
                    if type(line) is int and line>=0:
                        detail.append("line "+str(line+1)+": "+str(item.get("message","")).replace("\n"," ").replace("\r"," ")[:140])
                return "%d errors, %d warnings"%(counts[1],counts[2])+(" | "+" | ".join(detail) if detail else "")
            def diagnostics():
                if isinstance(caps.get("diagnosticProvider"),dict):
                    report=request("textDocument/diagnostic",{"textDocument":{"uri":uri}})
                    if isinstance(report,dict) and report.get("kind")=="full" and isinstance(report.get("items"),list):
                        return report["items"]
                deadline=time.monotonic()+8
                while cached is None:read(deadline)
                return cached
            def format_result(action,pos):
                if action=="diagnostics":
                    rows=diagnostics()
                    if source is None:
                        return "Initialize response verified; synthetic diagnostics verified" if any(isinstance(item,dict) and item.get("severity")==1 and "missing_aksara_symbol" in str(item.get("message","")) for item in rows) else "Initialize response verified; diagnostics unverified"
                    return diagnostic_rows(rows)
                cap={"symbols":"documentSymbolProvider","hover":"hoverProvider","completion":"completionProvider","definition":"definitionProvider"}[action]
                if caps.get(cap) is None or caps.get(cap) is False:return action.capitalize()+" unavailable (server capability not advertised)"
                params={"textDocument":{"uri":uri}}
                if action!="symbols":params["position"]=pos
                value=request("textDocument/"+("documentSymbol" if action=="symbols" else action),params)
                if value is None:return action.capitalize()+": None reported"
                if action=="hover":
                    if not isinstance(value,dict):return "Hover unverified"
                    contents=value.get("contents")
                    items=contents if isinstance(contents,list) else [contents]
                    rows=[]
                    for item in items[:8]:
                        entry=item if isinstance(item,str) else item.get("value") if isinstance(item,dict) else None
                        if isinstance(entry,str):rows.append(entry[:500])
                    return "Hover: "+(" | ".join(rows) if rows else "None reported")
                if action=="completion":
                    items=value.get("items") if isinstance(value,dict) else value
                    if not isinstance(items,list):return "Completion unverified"
                    rows=[item["label"][:100] for item in items[:20] if isinstance(item,dict) and isinstance(item.get("label"),str)]
                    return "Completion: "+(" | ".join(rows) if rows else "None reported")
                if action=="symbols":
                    if not isinstance(value,list):return "Symbols unverified"
                    items=[]
                    queue=list(value[:40])
                    while queue and len(items)<20:
                        item=queue.pop(0)
                        if not isinstance(item,dict):continue
                        name=item.get("name")
                        if not isinstance(name,str) or not name.strip():continue
                        location=item.get("location")
                        if isinstance(location,dict) and location.get("uri")!=uri:continue
                        span=item.get("selectionRange") or (location.get("range") if isinstance(location,dict) else None) or item.get("range")
                        pos=span.get("start",{}) if isinstance(span,dict) else {}
                        line=pos.get("line") if isinstance(pos,dict) else None
                        if type(line) is int and line>=0:items.append(name.replace("\n"," ").replace("\r"," ")[:80]+" @ "+str(line+1))
                        children=item.get("children")
                        if isinstance(children,list) and len(queue)<40:queue.extend(children[:40-len(queue)])
                    return "Symbols: "+(" | ".join(items) if items else "None reported")
                items=value if isinstance(value,list) else [value]
                rows=[]
                outside=0
                from urllib.parse import urlsplit,unquote
                for item in items[:20]:
                    if not isinstance(item,dict):continue
                    target=item.get("targetUri",item.get("uri"))
                    span=item.get("targetSelectionRange",item.get("range"))
                    pos=span.get("start") if isinstance(span,dict) else None
                    if not isinstance(pos,dict) or type(pos.get("line")) is not int or type(pos.get("character")) is not int or pos["line"]<0 or pos["character"]<0:continue
                    location="line %d, column %d"%(pos["line"]+1,pos["character"]+1)
                    if target==uri:rows.append(location)
                    elif project_file and isinstance(target,str):
                        parsed=urlsplit(target)
                        candidate=pathlib.Path(unquote(parsed.path))
                        if parsed.scheme=="file" and not parsed.netloc and candidate.is_absolute() and candidate.resolve()==candidate and candidate.is_relative_to(root) and candidate.is_file():
                            relative=candidate.relative_to(root)
                            if not any(part.startswith(".") for part in relative.parts):
                                rows.append(str(relative)[:180]+":"+str(pos["line"]+1)+":"+str(pos["character"]+1))
                            else:outside+=1
                        else:outside+=1
                    else:outside+=1
                return "Definition: "+(" | ".join(rows) if rows else "No local definition reported")+(" | External locations omitted" if outside else "")
            if not persistent:
                return format_result(query or ("symbols" if symbols else "diagnostics"),position)
            session_emit(0,"ready",["Project language server ready" if project_file else "Isolated language server ready"])
            for expected in range(1,33):
                row=session_input()
                seq=expected
                if type(row.get("seq")) is not int or row["seq"]!=expected:raise ValueError("Editor request sequence")
                action=row.get("action")
                if action=="close":
                    send("textDocument/didClose",{"textDocument":{"uri":uri}})
                    request("shutdown",None)
                    send("exit",None)
                    session_emit(seq,"closed",["Language server closed"])
                    return ""
                if action not in ("diagnostics","symbols","hover","completion","definition"):raise ValueError("Unsupported editor action")
                updated=row.get("text")
                if not isinstance(updated,str) or len(updated.encode("utf-8"))>65536 or "\0" in updated:raise ValueError("Invalid editor buffer")
                if updated!=fixture:
                    sync=caps.get("textDocumentSync")
                    mode=sync.get("change") if isinstance(sync,dict) else sync
                    if mode not in (1,2):
                        session_emit(seq,"ready",["Document changes unsupported by server; reopen session"])
                        continue
                    change={"text":updated}
                    if mode==2:
                        old=fixture.split("\n")
                        change["range"]={"start":{"line":0,"character":0},"end":{"line":len(old)-1,"character":len(old[-1].encode("utf-16-le"))//2}}
                    version+=1
                    cached=None
                    send("textDocument/didChange",{"textDocument":{"uri":uri,"version":version},"contentChanges":[change]})
                    fixture=updated
                line,character=row.get("line"),row.get("character")
                lines=fixture.split("\n")
                if action in ("hover","completion","definition") and (type(line) is not int or type(character) is not int or not 0<=line<len(lines) or not 0<=character<=len(lines[line].encode("utf-16-le"))//2):raise ValueError("Invalid cursor position")
                result=format_result(action,{"line":line,"character":character})
                session_emit(seq,"closed" if expected==32 else "ready",["Editor buffer: "+result])
                if expected==32:return ""
            return ""
    except Exception as exc:
        if persistent:
            session_emit(seq,"closed",["Language server unverified: "+str(exc)[:500]])
            return ""
        return "Unverified (probe could not complete)"
    finally:
        if proc is not None:
            try:
                if proc.poll() is None:proc.kill()
                proc.wait(timeout=1)
            except Exception:pass

servers = (
    ("clangd", ["--enable-config=false", "--background-index=false"]),
    ("gopls", ["serve"]),
    ("rust-analyzer", []),
    ("kotlin-language-server", []),
    ("lua-language-server", []),
    ("jdtls", []),
    ("typescript-language-server", ["--stdio"]),
    ("pyright-langserver", ["--stdio"]),
)
if len(sys.argv)>1 and sys.argv[1] in ("workspace-diagnostics","workspace-symbols"):
    symbols=sys.argv[1]=="workspace-symbols"
    print("Isolated workspace symbols:" if symbols else "Isolated workspace diagnostics:", "at most four source snapshots; no project include paths or build flags.")
    commands=dict(servers)
    language_by_suffix={
        ".c":("clangd","c"), ".cpp":("clangd","cpp"), ".cc":("clangd","cpp"), ".cxx":("clangd","cpp"), ".h":("clangd","cpp"), ".hpp":("clangd","cpp"),
        ".py":("pyright-langserver","python"), ".pyi":("pyright-langserver","python"),
        ".rs":("rust-analyzer","rust"), ".kt":("kotlin-language-server","kotlin"),
        ".lua":("lua-language-server","lua"), ".java":("jdtls","java"),
        ".go":("gopls","go"), ".ts":("typescript-language-server","typescript"), ".tsx":("typescript-language-server","typescriptreact"),
        ".js":("typescript-language-server","javascript"), ".jsx":("typescript-language-server","javascriptreact")}
    if len(sys.argv)>2 and sys.argv[2]=="buffer":
        persistent=len(sys.argv)>3 and sys.argv[3]=="session"
        if persistent:row=session_input()
        else:
            raw=sys.stdin.buffer.read(400001)
            if len(raw)>400000:raise ValueError("Buffer input limit")
            row=json.loads(raw)
        suffix=row.get("suffix")
        source=row.get("text")
        if suffix not in language_by_suffix or not isinstance(source,str) or len(source.encode("utf-8"))>65536 or "\0" in source:
            raise ValueError("Invalid source buffer")
        tool,language=language_by_suffix[suffix]
        query=row.get("query")
        position=row.get("position")
        if query is not None:
            if not symbols or query not in ("hover","completion","definition") or not isinstance(position,dict):
                raise ValueError("Invalid cursor query")
            line,character=position.get("line"),position.get("character")
            lines=source.split("\n")
            if type(line) is not int or type(character) is not int or not 0<=line<len(lines) or not 0<=character<=len(lines[line].encode("utf-16-le"))//2:
                raise ValueError("Invalid cursor position")
        if persistent:
            result=lsp_probe(tool,commands[tool],(suffix,source,language),persistent=True,project_file=row.get("projectFile"))
            if result:session_emit(0,"closed",[result])
        else:
            print("Editor buffer: "+lsp_probe(tool,commands[tool],(suffix,source,language),symbols=symbols,query=query,position=position),flush=True)
        sys.exit(0)
    unavailable=set()
    count = 0
    scanned = 0
    for directory, dirs, names, fd in os.fwalk(".", follow_symlinks=False):
        dirs[:] = sorted(d for d in dirs if not d.startswith(".") and d not in ("node_modules","build","vendor","target","dist"))
        scanned += len(dirs)+len(names)+1
        if scanned>512:
            break
        for name in sorted(names):
            suffix=pathlib.Path(name).suffix.lower()
            if suffix not in language_by_suffix or name.startswith("."):
                continue
            tool, language=language_by_suffix[suffix]
            if not shutil.which(tool):
                if tool not in unavailable:
                    print(tool+": Not installed",flush=True)
                    unavailable.add(tool)
                continue
            try:
                desc=os.open(name,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd)
                with os.fdopen(desc,"rb") as stream:
                    info=os.fstat(stream.fileno())
                    if not stat.S_ISREG(info.st_mode) or not 0<info.st_size<=65536:
                        continue
                    raw=stream.read(65537)
                if len(raw)>65536 or b"\0" in raw:
                    continue
                source=raw.decode("utf-8")
            except (OSError,UnicodeError):
                continue
            relative=os.path.join(directory,name).replace("\n"," ").replace("\r"," ")
            print(relative[:200]+": "+lsp_probe(tool,commands[tool],(suffix,source,language),symbols=symbols),flush=True)
            count+=1
            if count>=4:break
        if count>=4:break
    if not count:print("No eligible UTF-8 source with installed language server found within scan limits.")
    sys.exit(0)
for tool, args in servers:
    print(tool + " LSP: " + lsp_probe(tool, args), flush=True)

def debugger_probe():
    path = shutil.which("gdb")
    if not path:
        return "Not installed"
    proc = None
    try:
        with tempfile.TemporaryDirectory(prefix="aksara-debug-") as work:
            # MI startup only: no target, attach, executable, or project commands.
            proc = subprocess.Popen([path, "--nx", "--quiet", "--interpreter=mi2"],
                cwd=work, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
            proc.stdin.write(b"1-gdb-version\n2-gdb-exit\n")
            proc.stdin.flush()
            deadline = time.monotonic() + 4
            buffer = b""
            while time.monotonic() < deadline:
                ready, _, _ = select.select([proc.stdout], [], [], max(0, deadline-time.monotonic()))
                if not ready:
                    break
                data = os.read(proc.stdout.fileno(), 4096)
                if not data:
                    break
                buffer += data
                if len(buffer) > 65536:
                    return "Unverified (output limit)"
                if b"1^done" in [line.rstrip(b"\r") for line in buffer.split(b"\n")[:-1]]:
                    return "MI version response verified"
            return "Unverified (no MI response)"
    except Exception:
        return "Unverified (probe could not complete)"
    finally:
        if proc is not None:
            try:
                proc.kill()
                proc.wait(timeout=1)
            except Exception:
                pass

print("gdb MI: " + debugger_probe(), flush=True)
print("Other LSP servers: presence only; debugger attach not verified.")
print("Android ptrace restrictions may prevent debugging even with a debugger installed.")