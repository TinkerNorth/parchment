#!/usr/bin/env bash
# The Gradle gates shared by the local runner, Android CI, and the release build.
set -euo pipefail
cd "$(dirname "$0")/.."

case "${1:-}" in
  build)
    python3 scripts/check_version_consistency.py
    python3 -m unittest discover -s scripts -p '*_test.py'
    scripts/gradle-with-maven-retry.sh --console=plain --no-configuration-cache resolveRuntimeDependencies
    scripts/gradle-with-maven-retry.sh --console=plain spotlessCheck :layout-compiler:check \
      :library:lintDebug :sample:lintDebug \
      :library:test :sample:testDebugUnitTest :library:assembleRelease :sample:assembleDebug \
      :benchmark:lintRelease :benchmark:testDebugUnitTest :benchmark:assembleRelease \
      :recyclerview:lintDebug :recyclerview:testDebugUnitTest :recyclerview:assembleRelease \
      :adpf:lintDebug :adpf:testDebugUnitTest :adpf:assembleRelease \
      :library:releaseJavadocJar :recyclerview:releaseJavadocJar :adpf:releaseJavadocJar \
      :layout-compiler:jar :layout-compiler:sourcesJar :layout-compiler:javadocJar
    # Check the standalone Compose build before compilation loads the included Java project's
    # bundled Kotlin plugin, which still calls Gradle's deprecated Configuration.setVisible.
    scripts/gradle-with-maven-retry.sh --console=plain --warning-mode=fail --no-configuration-cache \
      -p examples/compose -PcheckConsumerFixtures=true -PcheckPaging=true help ktlintCheck detekt
    scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose -PcheckPaging=true \
      checkMosaicInputs lintDebug compileDebugAndroidTestKotlin \
      :parchment-compose:assembleRelease \
      :parchment-coroutines:testDebugUnitTest :parchment-coroutines:assembleRelease \
      :paging-check:testDebugUnitTest
    python3 scripts/check_maven_archives.py --built library
    python3 scripts/check_maven_archives.py --built recyclerview
    python3 scripts/check_maven_archives.py --built adpf
    python3 scripts/check_maven_archives.py --built layout-compiler
    python3 -B scripts/verify_compose_consumer.py
    ;;
  instrumented)
    scripts/gradle-with-maven-retry.sh --console=plain :library:connectedDebugAndroidTest
    scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose connectedDebugAndroidTest
    ;;
  shard)
    if [[ $# != 2 || ! $2 =~ ^[01]$ ]]; then
      echo "Usage: $0 shard 0|1" >&2
      exit 2
    fi
    scripts/gradle-with-maven-retry.sh --console=plain :library:connectedDebugAndroidTest \
      -Pandroid.testInstrumentationRunnerArguments.numShards=2 \
      "-Pandroid.testInstrumentationRunnerArguments.shardIndex=$2"
    if [[ $2 == 0 ]]; then
      scripts/gradle-with-maven-retry.sh --console=plain --stacktrace -p examples/compose connectedDebugAndroidTest
    fi
    ;;
  *) echo "Usage: $0 build|instrumented|shard [0|1]" >&2; exit 2 ;;
esac
