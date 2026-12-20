import hashlib,json,os,pathlib,re,secrets,stat,sys
def write_source():
    raw=sys.stdin.buffer.read(400001)
    if len(raw)>400000:raise ValueError("Input limit")
    row=json.loads(raw)
    relative=row.get("writePath")
    expected=row.get("expectedSha256")
    source=row.get("text")
    if not isinstance(relative,str) or len(relative)>512 or not isinstance(expected,str) or not re.fullmatch("[a-f0-9]{64}",expected) or not isinstance(source,str):
        raise ValueError("Invalid write request")
    data=source.encode("utf-8")
    if len(data)>65536 or b"\0" in data:raise ValueError("Invalid source buffer")
    parts=relative.split("/")
    if not parts or any(not p or p in (".","..") or p.startswith(".") for p in parts):
        raise ValueError("Invalid workspace path")
    if pathlib.Path(parts[-1]).suffix.lower() not in (".c",".cpp",".cc",".cxx",".h",".hpp",".py",".pyi",".go",".rs",".kt",".java",".lua",".ts",".tsx",".js",".jsx"):
        raise ValueError("Unsupported source type")
    fd=os.open(".",os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW)
    temp=None
    try:
        for part in parts[:-1]:
            child=os.open(part,os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW,dir_fd=fd)
            os.close(fd);fd=child
        name=parts[-1]
        def snapshot():
            desc=os.open(name,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd)
            with os.fdopen(desc,"rb") as stream:
                info=os.fstat(stream.fileno())
                if not stat.S_ISREG(info.st_mode) or info.st_nlink!=1 or info.st_size>65536:raise ValueError("Source is not a bounded regular file")
                contents=stream.read(65537)
                after=os.fstat(stream.fileno())
            signature=lambda item:(item.st_dev,item.st_ino,item.st_size,item.st_mtime_ns,item.st_ctime_ns)
            if len(contents)>65536 or b"\0" in contents or signature(info)!=signature(after):raise ValueError("Source changed while reading")
            if hashlib.sha256(contents).hexdigest()!=expected:raise ValueError("Original changed; reload before saving")
            return info,signature(info)
        info,original=snapshot()
        temp=".aksara-save-"+secrets.token_hex(12)
        desc=os.open(temp,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600,dir_fd=fd)
        with os.fdopen(desc,"wb") as stream:
            stream.write(data)
            os.fchmod(stream.fileno(),stat.S_IMODE(info.st_mode)&0o777)
            stream.flush();os.fsync(stream.fileno())
        _,latest=snapshot()
        if latest!=original:raise ValueError("Original identity changed; reload before saving")
        # Workspace supervisor serializes cooperative Aksara writers. External writers
        # ignoring the lock are not covered by a filesystem compare-and-swap.
        os.replace(temp,name,src_dir_fd=fd,dst_dir_fd=fd)
        temp=None
        os.fsync(fd)
        print("Saved source: "+hashlib.sha256(data).hexdigest(),flush=True)
    finally:
        if temp is not None:
            try:os.unlink(temp,dir_fd=fd)
            except FileNotFoundError:pass
        os.close(fd)
try:write_source()
except (OSError,ValueError,UnicodeError) as exc:
    print("Save unverified: "+str(exc)[:400],flush=True)