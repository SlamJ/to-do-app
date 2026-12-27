#!/usr/bin/env bash
# Runs Gradle in the build container: tools/gradle.sh testDebugUnitTest
set -euo pipefail
cd "$(dirname "$0")/.."
podman image exists sam-klar-build || podman build -q -t sam-klar-build -f tools/Containerfile tools >/dev/null
exec podman run --rm --init --security-opt label=disable -v "$PWD":/app -v sam-klar-gradle:/root/.gradle -v sam-klar-android:/root/.android -w /app \
  -e VERSION_CODE="${VERSION_CODE:-$(git rev-list --count HEAD 2>/dev/null || echo 1)}" sam-klar-build gradle --console=plain "$@"
