#!/usr/bin/env bash
# Build a signed release APK for Audio Nexus Player.
# Signing credentials: single password line in signing-pass.txt (chmod 600, gitignored).
# Keystore: my-upload-key.jks (alias "upload").
set -euo pipefail
cd "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export JAVA_HOME=$HOME/tools/jdk21
export ANDROID_HOME=$HOME/tools/android-sdk
# '|| true' tolerates a missing trailing newline
read -r STORE_PASSWORD < signing/signing-pass.txt || true
KEY_PASSWORD="$STORE_PASSWORD"
export STORE_PASSWORD KEY_PASSWORD
./gradlew assembleRelease --no-daemon