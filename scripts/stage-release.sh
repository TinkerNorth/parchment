#!/usr/bin/env bash
# Rehearse the Maven publication in a private repository. Verify the companion archives
# before staging all publication files under their Maven names for checksums and signatures.
set -euo pipefail
cd "$(dirname "$0")/.."
repository=$(mktemp -d)
trap 'rm -rf "$repository"' EXIT

publish_tasks_out=$(python3 -I -B scripts/release_manifest.py --publish-local-tasks)
publish_tasks=()
while IFS= read -r task; do
  publish_tasks+=("$task")
done <<< "$publish_tasks_out"

scripts/gradle-with-maven-retry.sh "$@" --console=plain "-Dmaven.repo.local=$repository" \
  "${publish_tasks[@]}"

version=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
stage_rows_out=$(python3 -I -B scripts/release_manifest.py --stage-rows --repo "$repository" --version "$version")
while IFS=$'\t' read -r module _artifact _primary_suffix _suffixes_csv source _lockfile _sbom marker_pom; do
  if [ "$marker_pom" != "-" ]; then
    python3 scripts/check_maven_archives.py "$module" "$source" --marker-pom "$marker_pom"
  else
    python3 scripts/check_maven_archives.py "$module" "$source"
  fi
done <<< "$stage_rows_out"
python3 scripts/verify_consumer_archives.py "$repository" "$version"

destination=build/release-inputs
mkdir -p "$destination"
cleanup_globs_out=$(python3 -I -B scripts/release_manifest.py --cleanup-globs)
find_args=()
while IFS= read -r glob; do
  if [ "${#find_args[@]}" -gt 0 ]; then
    find_args+=(-o)
  fi
  find_args+=(-name "$glob")
done <<< "$cleanup_globs_out"
find "$destination" -maxdepth 1 -type f \( "${find_args[@]}" \) -delete

while IFS=$'\t' read -r _module _artifact primary_suffix suffixes_csv source lockfile sbom marker_pom; do
  IFS=',' read -r -a suffixes <<< "$suffixes_csv"
  for suffix in "${suffixes[@]}"; do cp "$source$suffix" "$destination/"; done
  if [ "$marker_pom" != "-" ]; then
    cp "$marker_pom" "$destination/"
    python3 scripts/maven_inventory.py "$source.pom" "$source$primary_suffix" "$lockfile" \
      --marker-pom "$marker_pom" \
      > "$destination/$sbom"
  else
    python3 scripts/maven_inventory.py "$source.pom" "$source$primary_suffix" "$lockfile" \
      > "$destination/$sbom"
  fi
done <<< "$stage_rows_out"
