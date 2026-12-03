#!/bin/sh
# Keep standard Kali command directories visible to gh and its Git subprocess.
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin${PATH:+:${PATH}}"
hash -r 2>/dev/null || :
