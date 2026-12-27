#!/usr/bin/env bash
# Builds dist/klar.apk. Needs only podman.
set -euo pipefail
cd "$(dirname "$0")/.."
# Android only installs an update signed with the same key, so keep both files. Git ignores them.
if [ ! -f klar.keystore ]; then
  umask 077
  pass=$(head -c 24 /dev/urandom | base64 | tr -d '+/=')
  echo "password=$pass" > keystore.properties
  podman run --rm --security-opt label=disable -v "$PWD":/app -w /app sam-klar-build keytool -genkeypair \
    -keystore klar.keystore -alias klar -storepass "$pass" -keypass "$pass" -keyalg RSA -keysize 3072 -validity 20000 -dname "CN=klar"
fi
unset VERSION_CODE
tools/gradle.sh -q assembleRelease
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk dist/klar.apk
ls -lh dist/klar.apk
