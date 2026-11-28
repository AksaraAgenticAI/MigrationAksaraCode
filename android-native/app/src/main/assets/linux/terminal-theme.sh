#!/bin/sh
# AKSARA Obsidian · Black & Crimson. Only shell visuals.
case "$-" in *i*) ;; *) return 0 ;; esac
printf '\033]10;#E0DFDC\007\033]11;#000000\007\033]12;#EF4444\007'
printf '\033]4;1;#CE5962\007\033]4;3;#EF4444\007'
[ "$AKSARA_PROMPT_OFF" = "1" ] && return 0
AKSARA_RED="$(printf '\033[38;2;239;68;68m')"
AKSARA_RESET="$(printf '\033[0m')"
PS1="$AKSARA_RED"'aksara@kali:\w\$ '"$AKSARA_RESET"
export PS1
