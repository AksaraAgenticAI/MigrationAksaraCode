import base64, os, pathlib, stat, sys
allowed={".c",".cpp",".cc",".cxx",".h",".hpp",".py",".pyi",".go",".rs",".kt",".java",".lua",".ts",".tsx",".js",".jsx"}
if sys.argv[1]=="project-files":
    count=0
    for directory, dirs, files in os.walk("."):
        dirs[:]=sorted(d for d in dirs if not d.startswith(".") and d not in ("node_modules","target","build"))
        for name in sorted(files):
            path=pathlib.Path(directory,name)
            if not name.startswith(".") and path.suffix.lower() in allowed and not path.is_symlink() and path.is_file() and str(path).isprintable():
                print(path)
                count+=1
                if count>=150:sys.exit(0)
else:
    parts=sys.argv[2].split("/")
    if any(not p or p.startswith(".") for p in parts) or pathlib.Path(parts[-1]).suffix.lower() not in allowed:sys.exit(64)
    fd=os.open(".",os.O_DIRECTORY|os.O_RDONLY)
    for part in parts[:-1]:
        child=os.open(part,os.O_DIRECTORY|os.O_RDONLY|os.O_NOFOLLOW,dir_fd=fd)
        os.close(fd)
        fd=child
    with os.fdopen(os.open(parts[-1],os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd),"rb") as source:
        info=os.fstat(source.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_nlink!=1:sys.exit(65)
        data=source.read(65537)
        if len(data)>65536 or b"\0" in data:sys.exit(65)
        data.decode("utf-8")
        print("source:"+base64.b64encode(data).decode())