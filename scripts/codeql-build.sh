#!/usr/bin/env bash
set -euo pipefail

log=$(mktemp)
trap 'rm -f "$log"' EXIT

for attempt in 1 2 3; do
    # Clean on every attempt so CodeQL traces javac even after a partially completed build.
    if ./gradlew --console=plain --no-configuration-cache --no-build-cache \
        clean :recyclerview:resolveRuntimeDependencies \
        :library:assembleDebug :recyclerview:assembleDebug :sample:assembleDebug 2>&1 | tee "$log"; then
        exit 0
    else
        status=("${PIPESTATUS[@]}")
    fi
    if (( status[1] != 0 )); then exit "${status[1]}"; fi
    if (( attempt == 3 )) || ! awk '
        /^\* What went wrong:/ { failure = 1; failures++ }
        /^\* Try:/ { failure = 0 }
        failure && /Could not (GET|HEAD) / { maven = /https:\/\/repo\.maven\.apache\.org\/maven2\// }
        failure && maven && /Received status code 429 from server:/ { limited = 1 }
        END { exit !(limited && failures == 1) }
    ' "$log"; then
        exit "${status[0]}"
    fi
    delay=$((30 * attempt))
    echo "Maven Central rate-limited the Gradle build. Retrying in ${delay}s." >&2
    sleep "$delay"
done
