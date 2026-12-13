#!/usr/bin/env bash
# The Gradle gates shared by the local runner, Android CI, and the release build.
set -euo pipefail
cd "$(dirname "$0")/.."

case "${1:-}" in
  build)
    python3 scripts/check_version_consistency.py
    python3 -m unittest discover -s scripts -p '*_test.py'
    ./gradlew --console=plain --no-configuration-cache resolveRuntimeDependencies
    ./gradlew --console=plain spotlessCheck :library:lintDebug :sample:lintDebug \
      :library:test :sample:testDebugUnitTest :library:assembleRelease :sample:assembleDebug \
      :benchmark:lintRelease :benchmark:testDebugUnitTest :benchmark:assembleRelease \
      :recyclerview:lintDebug :recyclerview:testDebugUnitTest :recyclerview:assembleRelease \
      :library:releaseJavadocJar :recyclerview:releaseJavadocJar
    python3 scripts/check_maven_archives.py --built library
    python3 scripts/check_maven_archives.py --built recyclerview
    ;;
  instrumented)
    ./gradlew --console=plain :library:connectedDebugAndroidTest
    ./gradlew --console=plain -p examples/compose connectedDebugAndroidTest
    ;;
  *) echo "Usage: $0 build|instrumented" >&2; exit 2 ;;
esac
