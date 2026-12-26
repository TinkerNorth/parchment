"""Check that the signed release bundle retains every Maven artifact, checksum, and SBOM component."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import sys
from zipfile import BadZipFile, ZipFile


def _load_release_manifest():
    manifest_path = Path(__file__).resolve().with_name("release_manifest.py")
    for name in ("release_manifest", "scripts.release_manifest"):
        existing = sys.modules.get(name)
        if existing is not None and getattr(existing, "__file__", None):
            if Path(existing.__file__).resolve() == manifest_path:
                return existing
    spec = importlib.util.spec_from_file_location("release_manifest", manifest_path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load {manifest_path}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["release_manifest"] = module
    spec.loader.exec_module(module)
    return module


_MANIFEST = _load_release_manifest()
_PLUGIN_MARKER = _MANIFEST.default_plugin_artifact().marker
MAVEN_GROUP_ID = _MANIFEST.MAVEN_GROUP_ID
PLUGIN_DESCRIPTOR = _PLUGIN_MARKER.descriptor
MARKER_GROUP = _PLUGIN_MARKER.group_id
MARKER_ARTIFACT = _PLUGIN_MARKER.artifact_id
ARTIFACTS = tuple(
    (
        spec.artifact_id,
        spec.primary_suffix,
        (spec.marker.group_id, spec.marker.artifact_id) if spec.marker is not None else None,
    )
    for spec in _MANIFEST.PUBLISHED_ARTIFACTS
)
CHECKSUM_LINE = re.compile(r"^([0-9a-f]{64}) [ *](.+)$")


def check_components(seed, spdx, cyclonedx):
    expected = {component["purl"] for component in seed["components"]}
    if not expected:
        raise ValueError("Staging listed no Maven components")
    spdx_urls = {
        ref["referenceLocator"] for package in spdx["packages"]
        for ref in package.get("externalRefs", []) if ref["referenceType"] == "purl"
    }
    cdx_urls = {component.get("purl") for component in cyclonedx.get("components", [])}
    for name, found in (("SPDX", spdx_urls), ("CycloneDX", cdx_urls)):
        missing = expected - found
        if missing:
            raise ValueError(f"{name} omits {', '.join(sorted(missing))}")


def parse_sha256sums(path):
    if not path.is_file():
        raise ValueError(f"Missing {path.name}")
    checksums = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        match = CHECKSUM_LINE.match(line)
        if not match:
            raise ValueError(f"Malformed SHA256SUMS line: {line}")
        digest, name = match.groups()
        if name in checksums:
            raise ValueError(f"Duplicate SHA256SUMS entry for {name}")
        checksums[name] = digest
    if not checksums:
        raise ValueError("SHA256SUMS is empty")
    return checksums


def _check_zip_artifact(path, suffix):
    try:
        with ZipFile(path) as jar:
            names = jar.namelist()
            if len(set(names)) != len(names) or jar.testzip() is not None:
                raise ValueError(f"Corrupt or duplicate entries in {path.name}")
            if suffix == ".aar" and "classes.jar" not in names:
                raise ValueError(f"{path.name} is missing classes.jar")
            if suffix == ".jar":
                if PLUGIN_DESCRIPTOR not in names:
                    raise ValueError(f"{path.name} is missing {PLUGIN_DESCRIPTOR}")
                if not any(name.endswith(".class") for name in names):
                    raise ValueError(f"{path.name} contains no compiled classes")
            if suffix == "-sources.jar" and not any(name.endswith(".java") for name in names):
                raise ValueError(f"{path.name} contains no Java sources")
            if suffix == "-javadoc.jar" and "index.html" not in names:
                raise ValueError(f"{path.name} is missing index.html")
    except BadZipFile as error:
        raise ValueError(f"{path.name} is not a valid zip archive") from error


def _find_component(group, artifact, seed):
    for component in seed.get("components", []):
        if component.get("group") == group and component.get("name") == artifact:
            return component
    raise ValueError(f"Staging inventory is missing component {group}:{artifact}")


def _component_sha256(component, label):
    hashes = {
        entry["alg"]: entry["content"]
        for entry in component.get("hashes", [])
        if "alg" in entry and "content" in entry
    }
    digest = hashes.get("SHA-256")
    if not digest:
        raise ValueError(f"Staging inventory omits SHA-256 hash for {label}")
    return digest


def _check_bundle_file(bundle, filename, checksums, *, expected_inventory_hash=None, zip_suffix=None):
    path = bundle / filename
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Release bundle is missing {filename}")
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    expected_digest = checksums.get(filename)
    if expected_digest is None:
        raise ValueError(f"SHA256SUMS omits {filename}")
    if expected_digest != digest:
        raise ValueError(f"SHA256SUMS checksum mismatch for {filename}")
    if expected_inventory_hash is not None and expected_inventory_hash != digest:
        raise ValueError(f"Inventory hash mismatch for {filename}")
    if zip_suffix is not None:
        _check_zip_artifact(path, zip_suffix)
    sig = bundle / f"{filename}.sigstore.json"
    if not sig.is_file() or sig.stat().st_size == 0:
        raise ValueError(f"Release bundle is missing {sig.name}")


def check_maven_files(bundle, artifact, primary_suffix, marker_coords, seed, checksums):
    spec = _MANIFEST.artifact_for_id(artifact)
    primary = _find_component(spec.group_id, artifact, seed)
    version = primary.get("version")
    if not version:
        raise ValueError(f"Staging inventory omits version for {artifact}")
    expected_purl = spec.purl(version)
    if primary.get("purl") != expected_purl:
        raise ValueError(
            f"Staging inventory PURL {primary.get('purl')!r} for {artifact} does not match {expected_purl!r}"
        )
    primary_hash = _component_sha256(primary, artifact)
    for suffix in (primary_suffix, *spec.companion_suffixes):
        filename = f"{artifact}-{version}{suffix}"
        _check_bundle_file(
            bundle,
            filename,
            checksums,
            expected_inventory_hash=primary_hash if suffix == primary_suffix else None,
            zip_suffix=suffix if suffix in (primary_suffix, "-sources.jar", "-javadoc.jar") else None,
        )
    if marker_coords is not None:
        marker_group, marker_artifact = marker_coords
        marker = _find_component(marker_group, marker_artifact, seed)
        if marker.get("version") != version:
            raise ValueError(
                f"Mismatched marker POM version {marker.get('version')!r} for {artifact} {version!r}"
            )
        expected_marker_purl = (
            spec.marker.purl(version)
            if spec.marker is not None
            else f"pkg:maven/{marker_group}/{marker_artifact}@{version}?type=pom"
        )
        if marker.get("purl") != expected_marker_purl:
            raise ValueError(
                f"Staging inventory PURL {marker.get('purl')!r} for {marker_artifact} "
                f"does not match {expected_marker_purl!r}"
            )
        marker_hash = _component_sha256(marker, marker_artifact)
        _check_bundle_file(
            bundle,
            f"{marker_artifact}-{version}.pom",
            checksums,
            expected_inventory_hash=marker_hash,
        )
    return version


def check_bundle(bundle):
    def read_json(name):
        path = bundle / name
        if not path.is_file():
            raise ValueError(f"Release bundle is missing {name}")
        return json.loads(path.read_text(encoding="utf-8"))

    spdx = read_json("parchment.sbom.spdx.json")
    cdx = read_json("parchment.sbom.cdx.json")
    checksums = parse_sha256sums(bundle / "SHA256SUMS")
    sums_sig = bundle / "SHA256SUMS.sigstore.json"
    if not sums_sig.is_file() or sums_sig.stat().st_size == 0:
        raise ValueError(f"Release bundle is missing {sums_sig.name}")
    versions = set()
    for artifact, primary_suffix, marker_coords in ARTIFACTS:
        seed = read_json(f"{artifact}-components.cdx.json")
        check_components(seed, spdx, cdx)
        versions.add(check_maven_files(bundle, artifact, primary_suffix, marker_coords, seed, checksums))
    if len(versions) != 1:
        raise ValueError(f"Mismatched artifact versions in release bundle: {sorted(versions)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    args = parser.parse_args()
    try:
        check_bundle(args.bundle)
    except (OSError, ValueError, json.JSONDecodeError) as error:
        parser.exit(1, f"{error}\n")
