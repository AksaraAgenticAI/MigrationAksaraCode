#!/bin/bash
# A workspace made with the runtime of the base image, then used with the application's newer one.
# Usage: migration.sh prepare | migration.sh verify     (the runtime is changed between the two)
set -u
cd /home || exit 2
case "${1:-}" in
prepare)
  rm -rf migration && mkdir migration && cd migration || exit 2
  # Names of one file as the base runtime keeps them: untouched, written through one name, and in a repository
  printf 'same\n' > a1 && ln a1 a2 && printf 'old\n' > b1 && ln b1 b2 && printf 'more\n' >> b1
  git init -q repo && (cd repo && echo 1 > f && git add f && git -c user.name=t -c user.email=t@example.invalid commit -qm one) && git clone -q repo copy
  mkdir tree && for i in $(seq 200); do echo "$i" > "tree/$i"; done && cp -al tree linked
  printf 'package main\nimport ("fmt";"os")\nfunc main(){b,_:=os.ReadFile("/etc/os-release");fmt.Println(len(b)>0)}\n' > m.go && CGO_ENABLED=0 go build -o static m.go && ./static > static.out
  python3 -m venv --without-pip venv && printf 'keep' > user-file && chmod 640 user-file && ln -s user-file user-link
  (find . -type f ! -path './copy/.git/*' ! -path './repo/.git/*' ! -name sums -exec sha256sum {} + | sort -k2) > ../migration.sums
  cat b2 > ../migration.b2; echo "ok migration_prepare";;
verify)
  cd migration || exit 2; failed=0
  check() { local name=$1; shift; if out=$("$@" 2>&1); then echo "ok migration_$name"; else echo "FAIL migration_$name: $(tail -c 400 <<< "$out" | tr '\n' '|')"; failed=1; fi; }
  # A patched static program may be patched again: its behaviour counts, not its bytes
  content() { grep -v ' ./static$' ../migration.sums | sha256sum -c --quiet; }
  links() { [ "$(cat a2)" = same ] && echo x >> a1 && [ "$(tail -1 a2)" = x ] && [ "$(stat -c %h a1)" = 2 ]; }
  written() { [ "$(tail -1 b1)" = more ] && cmp b2 ../migration.b2 && echo y >> b1 && [ "$(head -2 b1 | tail -1)" = more ]; }
  repository() { git -C copy fsck --full && git -C repo fsck --full && (cd copy && echo 2 > f && git -c user.name=t -c user.email=t@example.invalid commit -qam two && git push -q origin HEAD:refs/heads/new) && git -C repo log -1 --format=%s new | grep -qx two; }
  tree() { [ "$(cat linked/200)" = 200 ] && rm -r tree && [ "$(ls linked | wc -l)" = 200 ] && [ "$(cat linked/77)" = 77 ]; }
  static() { [ "$(./static)" = true ]; }
  user() { [ "$(cat user-link)" = keep ] && [ "$(stat -c %a user-file)" = 640 ] && venv/bin/python -c 'import sys; assert sys.prefix != sys.base_prefix'; }
  check content content; check links links; check written_links written; check repository repository; check tree tree; check static_program static; check user_files user
  cd .. && rm -rf migration migration.sums migration.b2; exit $failed;;
*) exit 2;;
esac
