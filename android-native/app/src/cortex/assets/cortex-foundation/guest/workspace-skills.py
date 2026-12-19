import os, pathlib
root = pathlib.Path.cwd().resolve()
entries = []
remaining = 5000

def visit(directory, depth):
    global remaining
    with os.scandir(directory) as children:
        for child in children:
            if remaining <= 0 or len(entries) >= 100:
                return
            remaining -= 1
            if child.name == "SKILL.md" and child.is_file(follow_symlinks=False):
                relative = pathlib.Path(child.path).relative_to(root).as_posix()
                if relative.isprintable():
                    entries.append(relative)
            elif depth < 4 and child.is_dir(follow_symlinks=False):
                visit(child.path, depth + 1)

print("Workspace skill files. Discovery does not establish loading or execution.")
for relative in (".agents/skills", ".opencode/skills", ".claude/skills", "skills"):
    directory = root / relative
    if directory.is_dir() and directory.resolve() == directory:
        visit(directory, 1)
for entry in sorted(set(entries)):
    print(entry)
if not entries:
    print("No workspace SKILL.md files found within limits.")