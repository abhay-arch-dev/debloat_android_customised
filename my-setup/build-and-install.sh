#!/usr/bin/env bash
# Build the customised launcher (../launcher) and install it on the TV as the default Home.
# Needs JDK 17 and Android SDK platform 34 (macOS: brew install openjdk@17 android-commandlinetools;
# sdkmanager "platforms;android-34" "build-tools;34.0.0"). Set the TV's Live TV app and dock first in
# ../launcher/app/src/main/res/values/config.xml (see tvs/*/README notes).
# Usage:  TV_HOST=<tv ip> ./build-and-install.sh      (through tools/relay.py: TV_HOST=127.0.0.1 TV_PORT=15555)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
: "${TV_HOST:?set TV_HOST to the TV IP}"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
exec "$HERE/../launcher/build-and-install.sh"
