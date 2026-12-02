#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
if (( $# < 2 )); then
    echo 'Usage: reproduce-heavy.sh SOURCE_CHECKOUT NEW_OUTPUT_DIRECTORY [GRADLE_OPTIONS...]' >&2
    exit 2
fi
source_repo=$(cd "$1" && pwd)
mkdir "$2"
output=$(cd "$2" && pwd)
shift 2

mkdir "$output/core" "$output/work"
git -C "$source_repo" archive ca862199a65f4f001b4eac552a17d0f149b15660 | tar -x -C "$output/core"
git -C "$source_repo" archive 82337a32014896ee3083d2f9e6b9cbb0def9261a | tar -x -C "$output/work"
cd "$output/core"
./gradlew "$@" --max-workers=2 :library:assembleRelease
cp library/build/outputs/aar/library-release.aar "$output/final.aar"
cd "$output"
echo 'c6a0c511fa0f651d0457c2592726e84af059f4b76139bafec5b33640c7d4e5e3  final.aar' | shasum -a 256 -c -

cd "$output/work"
fixture="$output/core/benchmark/results/pixel-8/heavy"
GIT_CEILING_DIRECTORIES="$output" git apply "$fixture/heavy.patch"
./gradlew "$@" --max-workers=2 --no-configuration-cache -I "$fixture/validation/validate.gradle" \
    "-Dheavy.validation.dir=$fixture/validation" "-PbenchmarkAar=$output/final.aar" \
    :benchmark:assembleRelease :benchmark:lintRelease :benchmark:testDebugUnitTest \
    --tests mobi.parchment.benchmark.HeavyCardParityTest
cp benchmark/build/outputs/apk/release/benchmark-release.apk "$output/final.apk"
cp benchmark/build/test-results/testDebugUnitTest/TEST-mobi.parchment.benchmark.HeavyCardParityTest.xml "$output/host-parity.xml"
cd "$output"
shasum -a 256 final.aar final.apk > SHA256SUMS
