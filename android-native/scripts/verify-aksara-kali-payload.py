import hashlib, pathlib, sys, tarfile
archive, manifest = map(pathlib.Path, sys.argv[1:3])
repo, tag = sys.argv[3:5]
assert archive.stat().st_size < 2147483648, "Release asset exceeds 2 GiB"
count = size = 0
seen = set()
with tarfile.open(archive, "r|gz") as tar:
    for member in tar:
        count += 1
        size += member.size if member.isfile() else 0
        name = member.name.removeprefix("./").lstrip("/")
        assert ".." not in pathlib.PurePosixPath(name).parts, name
        seen.add(name)
assert 0 < count <= 800000 and 0 < size <= 12 * 1024**3, (count,size)
for name in ("usr/bin/sh","usr/bin/apt","usr/bin/dpkg","usr/bin/gcc","usr/bin/python3","usr/bin/ffmpeg","var/lib/dpkg/status","etc/aksara-preinstalled-packages.txt","usr/local/bin/opencode","usr/share/aksara/opencode-version"):
    assert name in seen, name
with archive.open("rb") as f:
    digest = hashlib.file_digest(f,"sha256").hexdigest()
manifest.parent.mkdir(parents=True, exist_ok=True)
manifest.write_text(f"architecture=arm64\ndistribution=kali\nurl=https://github.com/{repo}/releases/download/{tag}/kali-arm64.bundle\nsha256={digest}\nbytes={archive.stat().st_size}\nentries={count}\nexpanded={size}\n")
print(f"Verified archive: {count} entries, {size} expanded bytes, SHA256 {digest}")
