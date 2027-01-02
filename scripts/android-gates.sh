#!/usr/bin/env bash
# The Gradle gates shared by the local runner, Android CI, and the release build.
set -euo pipefail
cd "$(dirname "$0")/.."

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
analyzer_path="${PATH}${sdk:+:$sdk/cmdline-tools/latest/bin}"

run_host_core() {
  python3 scripts/check_version_consistency.py
  python3 -B scripts/check_kotlin_kdoc.py --strict --require-tags
  python3 -B scripts/check_compatibility_matrix.py
  python3 -B scripts/check_third_party.py
  python3 -B scripts/check_test_hygiene.py --check --source-only
  python3 -B -m unittest discover -s scripts -p '*_test.py'
  python3 -B -m unittest discover -s benchmark/scripts -p '*_test.py'
  python3 -B benchmark/allocation/gate_test.py
  scripts/gradle-with-maven-retry.sh --console=plain --no-configuration-cache -PparchmentCoverage=true \
    resolveRuntimeDependencies
  # Run JVM unit tests, isolated allocation laws, and JaCoCo coverage reports first.
  scripts/gradle-with-maven-retry.sh --console=plain -PparchmentCoverage=true \
    :layout-compiler:check :layout-compiler:jacocoTestReport \
    :lint:check :lint:jacocoTestReport \
    :library:test :library:testDebugAllocationLaws :library:createDebugUnitTestCoverageReport \
    :sample:testDebugUnitTest :sample:createDebugUnitTestCoverageReport \
    :benchmark:testDebugUnitTest \
    :recyclerview:testDebugUnitTest :recyclerview:createDebugUnitTestCoverageReport \
    :adpf:testDebugUnitTest :adpf:createDebugUnitTestCoverageReport
  python3 -B scripts/jvm_reports.py --core --coverage
  # Build shippable release AARs/APKs/JARs without -PparchmentCoverage so lint.jar stays
  # stripped of debug tables and footprint/ABI/archive checks measure exact shipped artifacts.
  scripts/gradle-with-maven-retry.sh --console=plain \
    spotlessCheck :lint:jar \
    :library:lintDebug :sample:lintDebug :sample:lintRelease \
    :library:assembleRelease :sample:assembleDebug :sample:assembleRelease \
    :benchmark:lintRelease :benchmark:assembleRelease \
    :recyclerview:lintDebug :recyclerview:assembleRelease \
    :adpf:lintDebug :adpf:assembleRelease \
    :library:releaseJavadocJar :recyclerview:releaseJavadocJar :adpf:releaseJavadocJar \
    :layout-compiler:jar :layout-compiler:sourcesJar :layout-compiler:javadocJar
  python3 -B scripts/check_16kb_alignment.py --require-native adpf/build/outputs/aar/adpf-release.aar
  python3 -B scripts/check_16kb_alignment.py \
    sample/build/outputs/apk/release/sample-release-unsigned.apk
  python3 scripts/check_maven_archives.py --built library
  python3 scripts/check_maven_archives.py --built recyclerview
  python3 scripts/check_maven_archives.py --built adpf
  python3 scripts/check_maven_archives.py --built layout-compiler
  python3 -B scripts/check_public_abi.py --check --compat --repo . --abi-dir checks/abi/3.1.0
  python3 -B scripts/check_aar_extras.py --aar library/build/outputs/aar/library-release.aar --require-profile --require-lint
  python3 -B scripts/check_aar_extras.py --aar recyclerview/build/outputs/aar/recyclerview-release.aar --require-profile --require-lint
  python3 -B scripts/check_aar_extras.py --aar adpf/build/outputs/aar/adpf-release.aar --require-lint
  python3 -B scripts/check_footprint_budgets.py --check \
    --module library --module recyclerview --module adpf --module layout-compiler --module lint
  python3 -B scripts/check_unused_bytecode.py --emit-index build/reports/bytecode/core-index.json.gz \
    --scope core --require-all-modules
}

run_host_compose() {
  # Check the standalone Compose build before compilation loads the included Java project's
  # bundled Kotlin plugin, which still calls Gradle's deprecated Configuration.setVisible.
  scripts/gradle-with-maven-retry.sh --console=plain --warning-mode=fail --no-configuration-cache \
    -p examples/compose -PcheckConsumerFixtures=true -PcheckPaging=true -PcheckMosaicTrial=true \
    -PenableComposeBenchmark=true help ktlintCheck detekt
  # Run Compose JVM unit tests, isolated allocation laws, and JaCoCo coverage reports.
  scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose -PparchmentCoverage=true \
    -PcheckPaging=true -PcheckMosaicTrial=true -PenableComposeBenchmark=true \
    checkMosaicInputs :mosaic-trial:checkMosaicTrialInputs :parchment-compose:checkComposeInputs \
    :testDebugUnitTest --rerun \
    :parchment-compose:testDebugUnitTest --rerun :parchment-compose:createDebugUnitTestCoverageReport \
    :parchment-compose-native:testDebugUnitTest --rerun \
    :parchment-compose-native:testDebugAllocationLaws --rerun \
    :parchment-compose-native:createDebugUnitTestCoverageReport \
    :benchmark-compose:testDebugUnitTest --rerun \
    :parchment-coroutines:testDebugUnitTest --rerun :parchment-coroutines:createDebugUnitTestCoverageReport \
    :paging-check:testDebugUnitTest --rerun \
    :mosaic-trial:testDebugUnitTest --rerun \
    :showcase:testDebugUnitTest --rerun :showcase:createDebugUnitTestCoverageReport
  python3 -B scripts/jvm_reports.py --compose --coverage
  # Build shippable Compose/Coroutines/Showcase artifacts and run allocBenchmark without
  # -PparchmentCoverage so bundled lint.jar and release AARs match shipped artifacts exactly.
  scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose \
    -PcheckPaging=true -PcheckMosaicTrial=true -PenableComposeBenchmark=true \
    lintDebug compileDebugAndroidTestKotlin \
    :parchment-compose:assembleRelease \
    :parchment-compose-native:allocBenchmark \
    :benchmark-compose:lintRelease :benchmark-compose:assembleRelease \
    :parchment-coroutines:assembleRelease \
    :mosaic-trial:lintRelease :mosaic-trial:assembleRelease \
    :showcase:lintDebug :showcase:lintRelease :showcase:assembleDebug
  python3 -B -m unittest discover -s checks/mosaic-trial -p '*_test.py'
  PATH="$analyzer_path" python3 -B checks/mosaic-trial/check_apk.py \
    checks/mosaic-trial/build/outputs/apk/release/*.apk
  PATH="$analyzer_path" python3 -B scripts/check_showcase_apk.py \
    examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk
  # Test and production compilations share the compiler report filenames. Only release
  # compilations may write the reports used to verify the AAR and the showcase.
  scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose -PcheckPaging=true -PcheckMosaicTrial=true \
    -PparchmentComposeMetrics=true \
    :parchment-compose-native:compileReleaseKotlin --rerun :parchment-compose-native:assembleRelease \
    :showcase:compileReleaseKotlin --rerun :showcase:assembleRelease
  PATH="$analyzer_path" python3 -B scripts/check_showcase_apk.py --release \
    examples/compose/showcase/build/outputs/apk/release/showcase-release-unsigned.apk
  python3 -B scripts/check_16kb_alignment.py \
    examples/compose/showcase/build/outputs/apk/release/showcase-release-unsigned.apk
  python3 -B scripts/compose_visibility_integration.py
  python3 -B scripts/check_aar_extras.py --aar compose/build/outputs/aar/parchment-compose-release.aar --require-profile --require-lint
  python3 -B scripts/check_aar_extras.py --aar compose-native/build/outputs/aar/parchment-compose-native-release.aar --require-profile --require-lint
  python3 -B scripts/check_aar_extras.py --aar coroutines/build/outputs/aar/parchment-coroutines-release.aar --require-profile --require-lint
  python3 -B scripts/check_compose_metrics.py compose-native/build/compose-metrics \
    --archive compose-native/build/outputs/aar/parchment-compose-native-release.aar \
    --allowlist checks/compose-metrics/allowlist.txt --require-complete
  python3 -B scripts/check_compose_metrics.py examples/compose/showcase/build/compose-metrics --include-non-public
  python3 -B scripts/check_footprint_budgets.py --check \
    --module compose --module compose-native --module coroutines
  python3 -B scripts/check_unused_bytecode.py --emit-index build/reports/bytecode/compose-index.json.gz \
    --scope compose --require-all-modules
  python3 -B scripts/verify_compose_native_consumer.py
  PATH="$analyzer_path" python3 -B scripts/verify_compose_consumer.py
}

case "${1:-}" in
  host-core)
    run_host_core
    ;;
  host-compose)
    run_host_compose
    ;;
  build)
    run_host_core
    run_host_compose
    python3 -B scripts/check_unused_bytecode.py --check \
      --index build/reports/bytecode/core-index.json.gz \
      --index build/reports/bytecode/compose-index.json.gz
    python3 -B scripts/check_test_hygiene.py --check --require-bytecode \
      --index build/reports/bytecode/core-index.json.gz \
      --index build/reports/bytecode/compose-index.json.gz
    ;;
  consumers)
    python3 -B scripts/verify_bom_consumer.py
    python3 -B scripts/verify_adpf_and_compiler_consumers.py
    python3 -B scripts/verify_r8_consumers.py
    ;;
  instrumented)
    scripts/gradle-with-maven-retry.sh --console=plain :library:connectedDebugAndroidTest
    scripts/gradle-with-maven-retry.sh --console=plain :adpf:connectedDebugAndroidTest
    scripts/gradle-with-maven-retry.sh --console=plain :sample:connectedDebugAndroidTest
    scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose connectedDebugAndroidTest
    ;;
  shard)
    if [[ $# != 2 || ! $2 =~ ^[0-5]$ ]]; then
      echo "Usage: $0 shard 0|1|2|3|4|5" >&2
      exit 2
    fi
    case "$2" in
      0)
        scripts/gradle-with-maven-retry.sh --console=plain --stacktrace -p examples/compose \
          :connectedDebugAndroidTest \
          -Pandroid.testInstrumentationRunnerArguments.numShards=2 \
          -Pandroid.testInstrumentationRunnerArguments.shardIndex=0
        ;;
      1)
        scripts/gradle-with-maven-retry.sh --console=plain :library:connectedDebugAndroidTest \
          -Pandroid.testInstrumentationRunnerArguments.numShards=4 \
          -Pandroid.testInstrumentationRunnerArguments.shardIndex=0
        scripts/gradle-with-maven-retry.sh --console=plain :adpf:connectedDebugAndroidTest
        ;;
      2|3|4)
        scripts/gradle-with-maven-retry.sh --console=plain :library:connectedDebugAndroidTest \
          -Pandroid.testInstrumentationRunnerArguments.numShards=4 \
          "-Pandroid.testInstrumentationRunnerArguments.shardIndex=$(( $2 - 1 ))"
        if [[ $2 == 4 ]]; then
          scripts/gradle-with-maven-retry.sh --console=plain :sample:connectedDebugAndroidTest
        fi
        ;;
      5)
        scripts/gradle-with-maven-retry.sh --console=plain --stacktrace -p examples/compose \
          :connectedDebugAndroidTest \
          -Pandroid.testInstrumentationRunnerArguments.numShards=2 \
          -Pandroid.testInstrumentationRunnerArguments.shardIndex=1
        scripts/gradle-with-maven-retry.sh --console=plain --stacktrace -p examples/compose \
          :showcase:connectedDebugAndroidTest :showcase:assembleDebug
        PATH="$analyzer_path" python3 -B scripts/check_showcase_launch.py --verify-process-death
        ;;
    esac
    ;;
  *) echo "Usage: $0 build|host-core|host-compose|consumers|instrumented|shard [0-5]" >&2; exit 2 ;;
esac
