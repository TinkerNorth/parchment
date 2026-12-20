#!/usr/bin/env bash
# Rehearse the Maven publication in a private repository. Verify the companion archives
# before staging all publication files under their Maven names for checksums and signatures.
set -euo pipefail
cd "$(dirname "$0")/.."
repository=$(mktemp -d)
trap 'rm -rf "$repository"' EXIT
scripts/gradle-with-maven-retry.sh "$@" --console=plain "-Dmaven.repo.local=$repository" \
  :library:publishToMavenLocal :recyclerview:publishToMavenLocal :adpf:publishToMavenLocal \
  :layout-compiler:publishToMavenLocal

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
plugin_source="$repository/mobi/parchment/parchment-layout-compiler/$version/parchment-layout-compiler-$version"
marker_pom="$repository/mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/$version/mobi.parchment.layout-compiler.gradle.plugin-$version.pom"
python3 scripts/check_maven_archives.py layout-compiler "$plugin_source" --marker-pom "$marker_pom"
python3 scripts/verify_consumer_archives.py "$repository" "$version"

destination=build/release-inputs
mkdir -p "$destination"
find "$destination" -maxdepth 1 -type f \
  \( -name 'parchment-*' -o -name 'mobi.parchment.layout-compiler.gradle.plugin-*' \) -delete
for module in library recyclerview adpf; do
  artifact=$(artifact_for_module "$module")
  source="$repository/mobi/parchment/$artifact/$version/$artifact-$version"
  for suffix in .aar .pom -sources.jar -javadoc.jar; do cp "$source$suffix" "$destination/"; done
  python3 scripts/maven_inventory.py "$source.pom" "$source.aar" "$module/gradle.lockfile" \
    > "$destination/$artifact-components.cdx.json"
done
for suffix in .jar .pom -sources.jar -javadoc.jar; do cp "$plugin_source$suffix" "$destination/"; done
cp "$marker_pom" "$destination/"
python3 scripts/maven_inventory.py "$plugin_source.pom" "$plugin_source.jar" layout-compiler/gradle.lockfile \
  --marker-pom "$marker_pom" \
  > "$destination/parchment-layout-compiler-components.cdx.json"
