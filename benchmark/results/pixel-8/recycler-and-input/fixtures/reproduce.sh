#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -eu -o pipefail
if (( $# < 3 )); then
    echo 'Usage: reproduce.sh SOURCE_CHECKOUT NEW_OUTPUT_DIRECTORY {paired|prepared|integrated-paired|integrated-prepared|final-paired|final-prepared} [GRADLE_OPTIONS...]' >&2
    exit 2
fi
src=$(cd "$1" && pwd)
mkdir "$2"
out=$(cd "$2" && pwd)
fixture=$(cd "$(dirname "$0")" && pwd)
mode=$3
shift 3
base=df9ed23f7ead02e5f54c7e603e241d648f006364
case "$mode" in
    paired|prepared) core='' ;;
    integrated-paired|integrated-prepared) core=30ce63f1dc46c55dacc4332ee27a20ce2aae63d1 ;;
    final-paired|final-prepared) core=ca862199a65f4f001b4eac552a17d0f149b15660 ;;
    *) exit 2 ;;
esac
mkdir "$out/work"
git -C "$src" archive "$base" | tar -x -C "$out/work"
cd "$out/work"
export GIT_CEILING_DIRECTORIES="$out"
git apply --check "$fixture/styled.patch"
git apply "$fixture/styled.patch"
if [[ "$mode" == *prepared ]]; then
    git apply --check "$fixture/preparation.patch"
    git apply "$fixture/preparation.patch"
fi
if [[ -n "$core" ]]; then
    # Preserve the exact application fixture in both comparisons and replace its entire production library.
    mv library/src/main "$out/original-fixture-library"
    git -C "$src" archive "$core" library/src/main | tar -x
    git apply --check "$fixture/integrated-counters.patch"
    git apply "$fixture/integrated-counters.patch"
fi
if [[ "$mode" == *prepared ]]; then
    ./gradlew "$@" --max-workers=2 --no-configuration-cache -I validation/validate.gradle \
        "-Dheavy.validation.dir=$PWD/validation" :benchmark:assembleRelease :benchmark:testDebugUnitTest \
        --tests mobi.parchment.benchmark.HeavyCardParityTest > "$out/build.log" 2>&1
else
    ./gradlew "$@" --max-workers=2 :benchmark:assembleRelease > "$out/build.log" 2>&1
fi
cp benchmark/build/outputs/apk/release/benchmark-release.apk "$out/$mode.apk"
python3 "$fixture/verify_apk.py" "$out/$mode.apk" "$fixture/$mode.entries.json"
