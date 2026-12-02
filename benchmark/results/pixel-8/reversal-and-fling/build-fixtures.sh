#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail

if (( $# < 3 )); then
    echo "Usage: build-fixtures.sh BEFORE_CHECKOUT AFTER_CHECKOUT NEW_DIRECTORY [GRADLE_OPTIONS...]" >&2
    exit 2
fi
location=$(cd "$(dirname "$0")" && pwd)
repository=$(git -C "$location" rev-parse --show-toplevel)
before=$(cd "$1" && pwd)
after=$(cd "$2" && pwd)
mkdir "$3"
output=$(cd "$3" && pwd)
shift 3

for build in before after; do
    if [[ "$build" == before ]]; then source_dir="$before"; else source_dir="$after"; fi
    (cd "$source_dir" && ./gradlew "$@" :library:assembleRelease :benchmark:assembleRelease)
    cp "$source_dir/library/build/outputs/aar/library-release.aar" "$output/$build.aar"
    cp "$source_dir/benchmark/build/outputs/apk/release/benchmark-release.apk" "$output/light-$build.apk"
done

for kind in heavy probe; do
    project="$output/$kind"
    mkdir "$project"
    git -C "$repository" archive 82337a32014896ee3083d2f9e6b9cbb0def9261a | tar -x -C "$project"
    case "$kind" in
        heavy) GIT_CEILING_DIRECTORIES="$output" git -C "$project" apply "$location/../heavy/heavy.patch" ;;
        probe) GIT_CEILING_DIRECTORIES="$output" git -C "$project" apply "$location/trajectory.patch" ;;
    esac
    for build in before after; do
        archive="$output/$build.aar"
        (cd "$project" && ./gradlew "$@" "-PbenchmarkAar=$archive" :benchmark:assembleRelease)
        cp "$project/benchmark/build/outputs/apk/release/benchmark-release.apk" "$output/$kind-$build.apk"
    done
done
