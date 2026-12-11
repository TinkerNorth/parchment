#!/usr/bin/env bash
# Build the real Maven publication into a private local repository. Stage its versioned
# AAR and POM under their Maven names for the release checksums and signature bundles.
set -euo pipefail
cd "$(dirname "$0")/.."
repository=$(mktemp -d)
trap 'rm -rf "$repository"' EXIT
scripts/gradle-with-maven-retry.sh "$@" --console=plain "-Dmaven.repo.local=$repository" \
  :library:publishToMavenLocal :recyclerview:publishToMavenLocal

version=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
destination=build/release-inputs
mkdir -p "$destination"
find "$destination" -maxdepth 1 -type f -name 'parchment-*' -delete
for module in library recyclerview; do
  artifact=parchment
  if [[ "$module" == recyclerview ]]; then artifact=parchment-recyclerview; fi
  source="$repository/mobi/parchment/$artifact/$version/$artifact-$version"
  for suffix in .aar .pom; do cp "$source$suffix" "$destination/"; done
  python3 scripts/maven_inventory.py "$source.pom" "$source.aar" "$module/gradle.lockfile" \
    > "$destination/$artifact-components.cdx.json"
done
