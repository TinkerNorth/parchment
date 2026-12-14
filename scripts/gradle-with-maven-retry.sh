#!/usr/bin/env bash
set -euo pipefail

if [[ -x ./gradlew ]]; then
    gradlew=./gradlew
else
    script_dir=$(cd "$(dirname "$0")" && pwd)
    gradlew="$script_dir/../gradlew"
fi

has_offline=0
has_refresh=0
for arg in "$@"; do
    if [[ "$arg" == "--offline" ]]; then
        has_offline=1
    elif [[ "$arg" == "--refresh-dependencies" ]]; then
        has_refresh=1
    fi
done

log=$(mktemp)
trap 'rm -f "$log"' EXIT

for attempt in 1 2 3; do
    args=("$@")
    if (( attempt > 1 && has_offline == 0 && has_refresh == 0 )); then
        args=(--refresh-dependencies "${args[@]}")
    fi
    if "$gradlew" "${args[@]}" 2>&1 | tee "$log"; then
        exit 0
    else
        status=("${PIPESTATUS[@]}")
    fi
    if (( status[1] != 0 )); then exit "${status[1]}"; fi
    if (( attempt == 3 || status[0] >= 128 )) || ! awk '
        /^\* What went wrong:/ { failure = 1; failures++ }
        /^\* Try:/ { failure = 0 }
        failure && /Could not (GET|HEAD) / {
            if (maven) unrelated = 1
            maven = /https:\/\/repo\.maven\.apache\.org\/maven2\//
            if (!maven) unrelated = 1
        }
        failure && /Received status code/ {
            if (maven && /Received status code 429 from server:/) limited = 1
            else unrelated = 1
            maven = 0
        }
        failure && /There were failing tests|Compilation failed/ { unrelated = 1 }
        END { exit !(limited && failures == 1 && !maven && !unrelated) }
    ' "$log"; then
        exit "${status[0]}"
    fi
    delay=$((30 * attempt))
    echo "Maven Central rate-limited the Gradle build. Starting attempt $((attempt + 1)) of 3 in ${delay}s." >&2
    sleep "$delay"
done
