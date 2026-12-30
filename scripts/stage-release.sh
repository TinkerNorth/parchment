#!/usr/bin/env bash
# Rehearse the Maven publication in a private repository. Verify the companion archives
# before staging all publication files under their Maven names for checksums and signatures.
set -euo pipefail
cd "$(dirname "$0")/.."
repository=$(mktemp -d)
trap 'rm -rf "$repository"' EXIT

publish_tasks_out=$(python3 -I -B scripts/release_manifest.py --publish-local-tasks)
root_tasks=()
compose_tasks=()
while IFS=$'\t' read -r build task; do
  case "$build" in
    .) root_tasks+=("$task") ;;
    examples/compose) compose_tasks+=("$task") ;;
    *) echo "Unknown publication build: $build" >&2; exit 1 ;;
  esac
done <<< "$publish_tasks_out"
if (( ${#root_tasks[@]} == 0 || ${#compose_tasks[@]} == 0 )); then
  echo "Missing root or Kotlin publication tasks" >&2
  exit 1
fi

options=("$@" --console=plain "-Dmaven.repo.local=$repository")
scripts/gradle-with-maven-retry.sh "${options[@]}" "${root_tasks[@]}"
scripts/gradle-with-maven-retry.sh -p examples/compose "${options[@]}" "${compose_tasks[@]}" :stageComposeBomPom

version=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
for option in "$@"; do
  case "$option" in
    -PVERSION_NAME=*) version=${option#*=} ;;
  esac
done
stage_rows_out=$(python3 -I -B scripts/release_manifest.py --stage-rows --repo "$repository" --version "$version")
while IFS=$'\t' read -r module _artifact _primary_suffix _suffixes_csv source _lockfile _sbom marker_pom; do
  # The platform has no sources or Javadoc. The consumer check validates both
  # its Maven constraints and every Gradle variant.
  if [ "$_primary_suffix" = ".pom" ]; then
    continue
  elif [ "$marker_pom" != "-" ]; then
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
  inventory=("$source.pom" "$source$primary_suffix")
  if [ "$lockfile" != "-" ]; then inventory+=("$lockfile"); fi
  if [ "$marker_pom" != "-" ]; then
    cp "$marker_pom" "$destination/"
    inventory+=(--marker-pom "$marker_pom")
  fi
  python3 -I -B scripts/maven_inventory.py "${inventory[@]}" > "$destination/$sbom"
done <<< "$stage_rows_out"
