#!/usr/bin/env bash
set -euo pipefail

# Clean on every attempt so CodeQL traces both compilers after a partial build.
# Release Gradle daemon memory before CodeQL evaluates its queries.
"$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-daemon --no-configuration-cache \
    --no-build-cache -p layout-compiler clean compileJava
"$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-daemon --no-configuration-cache \
    --no-build-cache -p lint clean compileJava
"$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-daemon --no-configuration-cache \
    --no-build-cache clean :recyclerview:resolveRuntimeDependencies \
    :library:assembleDebug :recyclerview:assembleDebug :adpf:assembleDebug :sample:assembleDebug \
    :benchmark:compileDebugJavaWithJavac
exec "$(dirname "$0")/gradle-with-maven-retry.sh" --console=plain --no-daemon --no-configuration-cache \
    --no-build-cache -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true \
    clean :checkAnalysisSources
