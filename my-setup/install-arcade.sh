#!/usr/bin/env bash
# Build the Arcade app (Synthwave Run + Super Over) and install it; then choose "Show card" on the TV.
# Usage:  TV_HOST=<tv ip> ./install-arcade.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$HERE/.."
: "${TV_HOST:?set TV_HOST to the TV IP}"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
PY="$REPO/tools/venv/bin/python"
APK="$HERE/arcade/app/build/outputs/apk/release/app-release.apk"
[ "${SKIP_BUILD:-}" = 1 ] || (cd "$HERE/arcade" && printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties && ./gradlew --no-daemon -q assembleRelease)
"$PY" -I "$REPO/tools/b64push.py" "$APK" /data/local/tmp/arcade.apk
OUT=$("$PY" -I "$REPO/tools/tv.py" 'pm install -r /data/local/tmp/arcade.apk; rm -f /data/local/tmp/arcade.apk')
echo "$OUT"; case "$OUT" in *Success*) ;; *) echo "install failed" >&2; exit 1 ;; esac
"$PY" -I "$REPO/tools/tv.py" input keyevent KEYCODE_HOME >/dev/null
echo "Installed. Press Home and choose Show card."
