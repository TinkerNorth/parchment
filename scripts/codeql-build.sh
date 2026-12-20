#!/usr/bin/env bash
set -euo pipefail

# Clean on every attempt so CodeQL traces javac even after a partially completed build.
"$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-configuration-cache \
    --no-build-cache -p layout-compiler clean compileJava
exec "$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-configuration-cache \
    --no-build-cache clean :recyclerview:resolveRuntimeDependencies \
    :library:assembleDebug :recyclerview:assembleDebug :adpf:assembleDebug :sample:assembleDebug
