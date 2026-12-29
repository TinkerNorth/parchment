#!/usr/bin/env bash
set -euo pipefail

# Clean on every attempt so CodeQL traces the NDK C compiler for adpf/src/main/cpp/.
exec "$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-daemon \
    --no-configuration-cache --no-build-cache :adpf:clean :adpf:externalNativeBuildDebug
