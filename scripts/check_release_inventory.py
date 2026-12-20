"""Check that the signed release bundle retains every Maven artifact, checksum, and SBOM component."""
import argparse
import hashlib
import json
from pathlib import Path
import re
from zipfile import BadZipFile, ZipFile

ARTIFACTS = ("parchment", "parchment-recyclerview", "parchment-adpf")
MAVEN_SUFFIXES = (".aar", ".pom", "-sources.jar", "-javadoc.jar")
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
            if suffix == "-sources.jar" and not any(name.endswith(".java") for name in names):
                raise ValueError(f"{path.name} contains no Java sources")
            if suffix == "-javadoc.jar" and "index.html" not in names:
                raise ValueError(f"{path.name} is missing index.html")
    except BadZipFile as error:
        raise ValueError(f"{path.name} is not a valid zip archive") from error


def _primary_component(artifact, seed):
    for component in seed.get("components", []):
        if component.get("group") == "mobi.parchment" and component.get("name") == artifact:
            return component
    raise ValueError(f"Staging inventory is missing primary component for {artifact}")


def check_maven_files(bundle, artifact, seed, checksums):
    primary = _primary_component(artifact, seed)
    version = primary.get("version")
    if not version:
        raise ValueError(f"Staging inventory omits version for {artifact}")
    aar_hashes = {
        entry["alg"]: entry["content"]
        for entry in primary.get("hashes", [])
        if "alg" in entry and "content" in entry
    }
    for suffix in MAVEN_SUFFIXES:
        filename = f"{artifact}-{version}{suffix}"
        path = bundle / filename
        if not path.is_file() or path.stat().st_size == 0:
            raise ValueError(f"Release bundle is missing {filename}")
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        expected_digest = checksums.get(filename)
        if expected_digest is None:
            raise ValueError(f"SHA256SUMS omits {filename}")
        if expected_digest != digest:
            raise ValueError(f"SHA256SUMS checksum mismatch for {filename}")
        if suffix == ".aar" and "SHA-256" in aar_hashes and aar_hashes["SHA-256"] != digest:
            raise ValueError(f"Inventory hash mismatch for {filename}")
        if suffix in (".aar", "-sources.jar", "-javadoc.jar"):
            _check_zip_artifact(path, suffix)
        sig = bundle / f"{filename}.sigstore.json"
        if not sig.is_file() or sig.stat().st_size == 0:
            raise ValueError(f"Release bundle is missing {sig.name}")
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
    for artifact in ARTIFACTS:
        seed = read_json(f"{artifact}-components.cdx.json")
        check_components(seed, spdx, cdx)
        versions.add(check_maven_files(bundle, artifact, seed, checksums))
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
