#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -eu -o pipefail
if (( $# < 4 )); then
    echo 'Usage: reproduce.sh PARCHMENT_CHECKOUT BEFORE_AAR AFTER_AAR NEW_OUTPUT_DIRECTORY [GRADLE_OPTIONS...]' >&2
    exit 2
fi
fixture_dir=$(cd "$(dirname "$0")" && pwd)
source_repo=$(cd "$1" && pwd)
before_dir=$(cd "$(dirname "$2")" && pwd)
before_aar="$before_dir/$(basename "$2")"
after_dir=$(cd "$(dirname "$3")" && pwd)
after_aar="$after_dir/$(basename "$3")"
mkdir "$4"
output=$(cd "$4" && pwd)
mkdir "$output/work"
shift 4
version=82337a32014896ee3083d2f9e6b9cbb0def9261a
git -C "$source_repo" archive "$version" | tar -x -C "$output/work"
cd "$output/work"
GIT_CEILING_DIRECTORIES="$output" git apply --check "$fixture_dir/heavy.patch"
GIT_CEILING_DIRECTORIES="$output" git apply "$fixture_dir/heavy.patch"
for target in before after; do
    case "$target" in
        before)
            aar="$before_aar"
            expected=254af27d383bb90f1221483eb408d69b8155d72c55f6de59f23d225f069d8d78
            ;;
        after)
            aar="$after_aar"
            expected=f05daec4aafb9e4d19c3a97347dd42c12c60db9e61612f23ce7bd6816d9faa4b
            ;;
    esac
    actual=$(shasum -a 256 "$aar" | awk '{print $1}')
    if [[ "$actual" != "$expected" ]]; then
        echo "Unexpected $target AAR SHA-256: $actual" >&2
        exit 1
    fi
    ./gradlew "$@" --max-workers=2 --no-configuration-cache \
        -I "$fixture_dir/validation/validate.gradle" \
        -Dheavy.validation.dir="$fixture_dir/validation" -PbenchmarkAar="$aar" \
        :benchmark:assembleRelease :benchmark:lintRelease spotlessCheck \
        :benchmark:testDebugUnitTest --tests mobi.parchment.benchmark.HeavyCardParityTest \
        > "$output/build-$target.log" 2>&1 || { tail -60 "$output/build-$target.log" >&2; exit 1; }
    cp benchmark/build/outputs/apk/release/benchmark-release.apk "$output/$target.apk"
    cp benchmark/build/test-results/testDebugUnitTest/TEST-mobi.parchment.benchmark.HeavyCardParityTest.xml \
        "$output/validation-$target.xml"
done
(cd "$output" && shasum -a 256 before.apk after.apk > apk-sha256.txt)
