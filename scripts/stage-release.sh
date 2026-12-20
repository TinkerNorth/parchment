#!/usr/bin/env bash
# Rehearse the Maven publication in a private repository. Verify the companion archives
# before staging all four files under their Maven names for checksums and signatures.
set -euo pipefail
cd "$(dirname "$0")/.."
repository=$(mktemp -d)
trap 'rm -rf "$repository"' EXIT
scripts/gradle-with-maven-retry.sh "$@" --console=plain "-Dmaven.repo.local=$repository" \
  :library:publishToMavenLocal :recyclerview:publishToMavenLocal :adpf:publishToMavenLocal

artifact_for_module() {
  case "$1" in
    library) echo parchment ;;
    recyclerview) echo parchment-recyclerview ;;
    adpf) echo parchment-adpf ;;
    *) echo "Unknown module: $1" >&2; exit 2 ;;
  esac
}

version=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
for module in library recyclerview adpf; do
  artifact=$(artifact_for_module "$module")
  source="$repository/mobi/parchment/$artifact/$version/$artifact-$version"
  python3 scripts/check_maven_archives.py "$module" "$source"
done
python3 scripts/verify_consumer_archives.py "$repository" "$version"

destination=build/release-inputs
mkdir -p "$destination"
find "$destination" -maxdepth 1 -type f -name 'parchment-*' -delete
for module in library recyclerview adpf; do
  artifact=$(artifact_for_module "$module")
  source="$repository/mobi/parchment/$artifact/$version/$artifact-$version"
  for suffix in .aar .pom -sources.jar -javadoc.jar; do cp "$source$suffix" "$destination/"; done
  python3 scripts/maven_inventory.py "$source.pom" "$source.aar" "$module/gradle.lockfile" \
    > "$destination/$artifact-components.cdx.json"
done
