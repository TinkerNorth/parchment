"""Check that the signed release bundle retains every Maven artifact, checksum, and SBOM component."""
import argparse
import filecmp
import importlib.util
import json
from pathlib import Path
import re
import sys


def _bootstrap_parchment_verify():
    if "parchment_verify" in sys.modules:
        return
    try:
        import parchment_verify  # noqa: F401
        return
    except ModuleNotFoundError:
        pass
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load parchment_verify from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


_bootstrap_parchment_verify()

from parchment_verify import manifest as _MANIFEST  # noqa: E402
from parchment_verify.archives import open_verified_zip, sha256_file  # noqa: E402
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
    for spec in _MANIFEST.ALL_ARTIFACTS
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


def _check_zip_artifact(path, suffix, source_lang):
    with open_verified_zip(path, path.name) as jar:
        names = jar.namelist()
        if suffix == ".aar" and "classes.jar" not in names:
            raise ValueError(f"{path.name} is missing classes.jar")
        if suffix == ".jar":
            if PLUGIN_DESCRIPTOR not in names:
                raise ValueError(f"{path.name} is missing {PLUGIN_DESCRIPTOR}")
            if not any(name.endswith(".class") for name in names):
                raise ValueError(f"{path.name} contains no compiled classes")
        if suffix == "-sources.jar":
            extension, language = {"java": (".java", "Java"), "kotlin": (".kt", "Kotlin")}[source_lang]
            if not any(name.endswith(extension) and jar.getinfo(name).file_size for name in names):
                raise ValueError(f"{path.name} contains no {language} sources")
        if suffix == "-javadoc.jar" and "index.html" not in names:
            raise ValueError(f"{path.name} is missing index.html")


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


def _check_bundle_file(bundle, filename, checksums, *, expected_inventory_hash=None):
    path = bundle / filename
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Release bundle is missing {filename}")
    digest = sha256_file(path)
    expected_digest = checksums.get(filename)
    if expected_digest is None:
        raise ValueError(f"SHA256SUMS omits {filename}")
    if expected_digest != digest:
        raise ValueError(f"SHA256SUMS checksum mismatch for {filename}")
    if expected_inventory_hash is not None and expected_inventory_hash != digest:
        raise ValueError(f"Inventory hash mismatch for {filename}")
    sig = bundle / f"{filename}.sigstore.json"
    if not sig.is_file() or sig.stat().st_size == 0:
        raise ValueError(f"Release bundle is missing {sig.name}")


def _check_gradle_metadata(path, spec, version):
    try:
        metadata = json.loads(path.read_text(encoding="utf-8"))
    except (UnicodeError, json.JSONDecodeError) as error:
        raise ValueError(f"Invalid Gradle metadata in {path.name}: {error}") from error
    if not isinstance(metadata, dict) or metadata.get("formatVersion") != "1.1":
        raise ValueError(f"Unsupported Gradle metadata in {path.name}")
    component = metadata.get("component")
    expected = {"group": spec.group_id, "module": spec.artifact_id, "version": version}
    if not isinstance(component, dict) or not expected.items() <= component.items():
        raise ValueError(f"Gradle coordinates in {path.name} do not match {expected}")
    variants = metadata.get("variants")
    if not isinstance(variants, list) or not variants:
        raise ValueError(f"Missing Gradle variants in {path.name}")


def check_maven_files(bundle, artifact, primary_suffix, marker_coords, seed, checksums):
    spec = _MANIFEST.all_artifact_for_id(artifact)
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
        )
        if suffix in (".aar", ".jar", "-sources.jar", "-javadoc.jar"):
            _check_zip_artifact(bundle / filename, suffix, spec.source_lang)
        elif suffix == ".module":
            _check_gradle_metadata(bundle / filename, spec, version)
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


def compare_rebuilt(bundle: Path, rebuilt: Path) -> None:
    """Require a byte-for-byte match in both directions, excluding signing and scan outputs."""
    published = {
        path.name for path in bundle.iterdir()
        if path.is_file() and path.name.endswith((".module", ".pom", ".jar", ".aar", "-components.cdx.json"))
    }
    actual = {path.name for path in rebuilt.iterdir() if path.is_file()}
    if not published or actual != published:
        raise ValueError(
            f"Rebuilt publication missing {sorted(published - actual)}, unexpected {sorted(actual - published)}"
        )
    for name in sorted(published):
        if not filecmp.cmp(bundle / name, rebuilt / name, shallow=False):
            raise ValueError(f"Rebuilt publication differs from signed bundle: {name}")


def _maven_payloads(version):
    for spec in _MANIFEST.ALL_ARTIFACTS:
        for prefix, artifact, suffixes in spec.publication_coordinates():
            for suffix in suffixes:
                yield Path(prefix) / version / f"{artifact}-{version}{suffix}"


def _check_inventory(bundle, checksums, version, staged_repo):
    payloads = tuple(_maven_payloads(version))
    expected = {path.name for path in payloads}
    expected.update(spec.components_sbom_filename for spec in _MANIFEST.ALL_ARTIFACTS)
    expected.update(("parchment.sbom.spdx.json", "parchment.sbom.cdx.json"))
    if checksums.keys() != expected:
        raise ValueError(
            f"SHA256SUMS missing {sorted(expected - checksums.keys())}, "
            f"unexpected {sorted(checksums.keys() - expected)}"
        )

    # The tag workflow downloads SLSA provenance separately after hardening.
    signed = expected | {"SHA256SUMS"}
    allowed = signed | {f"{name}.sigstore.json" for name in signed} | {"parchment.intoto.jsonl"}
    unexpected = sorted(path.name for path in bundle.iterdir() if path.name not in allowed or not path.is_file())
    if unexpected:
        raise ValueError(f"Unexpected release bundle entries: {unexpected}")

    if staged_repo is not None:
        for relative in payloads:
            staged = staged_repo / relative
            if not staged.is_file():
                raise ValueError(f"Staged Maven repository is missing {relative}")
            if sha256_file(staged) != checksums[relative.name]:
                raise ValueError(f"Staged Maven file differs from signed bundle: {relative}")


def check_bundle(bundle, *, expected_version=None, staged_repo=None):
    checksums = parse_sha256sums(bundle / "SHA256SUMS")
    sums_sig = bundle / "SHA256SUMS.sigstore.json"
    if not sums_sig.is_file() or sums_sig.stat().st_size == 0:
        raise ValueError(f"Release bundle is missing {sums_sig.name}")

    def read_json(name):
        _check_bundle_file(bundle, name, checksums)
        return json.loads((bundle / name).read_text(encoding="utf-8"))

    spdx = read_json("parchment.sbom.spdx.json")
    cdx = read_json("parchment.sbom.cdx.json")
    versions = set()
    for artifact, primary_suffix, marker_coords in ARTIFACTS:
        seed = read_json(f"{artifact}-components.cdx.json")
        check_components(seed, spdx, cdx)
        versions.add(check_maven_files(bundle, artifact, primary_suffix, marker_coords, seed, checksums))
    if len(versions) != 1:
        raise ValueError(f"Mismatched artifact versions in release bundle: {sorted(versions)}")
    version = next(iter(versions))
    if expected_version is not None and version != expected_version:
        raise ValueError(f"Release bundle version {version!r} does not match {expected_version!r}")
    _check_inventory(bundle, checksums, version, staged_repo)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("--version", help="Require the release bundle to match this Maven version")
    parser.add_argument("--compare-rebuilt", type=Path)
    parser.add_argument("--staged-repo", type=Path, help="Verify each Maven file in this staged repository")
    args = parser.parse_args()
    try:
        check_bundle(args.bundle, expected_version=args.version, staged_repo=args.staged_repo)
        if args.compare_rebuilt is not None:
            compare_rebuilt(args.bundle, args.compare_rebuilt)
    except (OSError, ValueError, json.JSONDecodeError) as error:
        parser.exit(1, f"{error}\n")
