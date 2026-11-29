#!/usr/bin/env bash
# Build the real Maven publication into a private local repository. Stage its versioned
# AAR and POM under their Maven names for the release checksums and signature bundles.
set -euo pipefail
cd "$(dirname "$0")/.."
repository=$(mktemp -d)
trap 'rm -rf "$repository"' EXIT
./gradlew --console=plain "-Dmaven.repo.local=$repository" :library:publishToMavenLocal

version=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
source="$repository/mobi/parchment/parchment/$version/parchment-$version"
destination=build/release-inputs
mkdir -p "$destination"
find "$destination" -maxdepth 1 -type f -name 'parchment-*' -delete
for suffix in .aar .pom; do
  cp "$source$suffix" "$destination/"
done
python3 scripts/maven_inventory.py "$source.pom" "$source.aar" library/gradle.lockfile \
  > "$destination/parchment-components.cdx.json"
