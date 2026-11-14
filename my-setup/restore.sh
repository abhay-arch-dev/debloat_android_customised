#!/usr/bin/env bash
# Undo one TV's debloat: re-enable every package in its debloat-applied.txt, give Home back to the stock
# launcher and switch Private DNS back to automatic. The new launcher stays installed.
# Usage:  TV_HOST=<tv ip> ./restore.sh tvs/oneplus-c00        (or tvs/xiaomi-mitv-axso0)
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$HERE/.."
TV="${1:?usage: restore.sh tvs/<tv folder>}"
: "${TV_HOST:?set TV_HOST to the TV IP}"
tv() { "$REPO/tools/venv/bin/python" -I "$REPO/tools/tv.py" "$@"; }
grep -vE '^\s*(#|$)' "$HERE/$TV/debloat-applied.txt" | sed 's/#.*//' | awk '{print $1}' | while read -r p; do
  echo "enable $p: $(tv pm enable --user 0 "$p" </dev/null | tail -n 1)"   # one pm call per package
done
echo "enable stock launcher: $(tv pm enable --user 0 com.google.android.tvlauncher | tail -n 1)"
tv cmd package set-home-activity --user 0 com.google.android.tvlauncher/.MainActivity
tv settings put global private_dns_mode opportunistic
tv settings delete global private_dns_specifier
echo "Still disabled:"; tv pm list packages -d
