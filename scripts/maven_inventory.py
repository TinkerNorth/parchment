"""Write the Maven components inside the release for the fleet's SBOM cataloger."""
import argparse
import importlib.util
import json
from pathlib import Path
import sys
from urllib.parse import quote
import xml.etree.ElementTree as ET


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
from parchment_verify.archives import pom_child_text as _pom_text, sha256_file  # noqa: E402
_PLUGIN_MARKER = _MANIFEST.default_plugin_artifact().marker
_PACKAGING_BY_SUFFIX = _MANIFEST.packaging_rules_by_suffix()
MARKER_GROUP = _PLUGIN_MARKER.group_id
MARKER_ARTIFACT = _PLUGIN_MARKER.artifact_id


def component(group, artifact, version):
    return {
        "type": "library",
        "group": group,
        "name": artifact,
        "version": version,
        "purl": f"pkg:maven/{quote(group, safe='')}/{quote(artifact, safe='')}@{quote(version, safe='')}",
    }


def _pom_licenses(pom, label):
    licenses = [
        {"license": {"name": name.text.strip()}}
        for name in pom.findall("{*}licenses/{*}license/{*}name")
        if name.text and name.text.strip()
    ]
    if not licenses:
        raise ValueError(f"{label} is missing <licenses>")
    return licenses


def _marker_component(marker_pom_path, plugin_coords, plugin_licenses):
    label = marker_pom_path.name
    marker_pom = ET.parse(marker_pom_path).getroot()
    packaging = _pom_text(marker_pom, "packaging", label)
    if packaging != "pom":
        raise ValueError(f"{label} must use <packaging>pom</packaging>, got {packaging!r}")
    group = _pom_text(marker_pom, "groupId", label)
    artifact = _pom_text(marker_pom, "artifactId", label)
    version = _pom_text(marker_pom, "version", label)
    expected_coords = (MARKER_GROUP, MARKER_ARTIFACT, plugin_coords[2])
    if (group, artifact, version) != expected_coords:
        raise ValueError(
            f"{label} coordinates {(group, artifact, version)} do not match expected {expected_coords}"
        )
    licenses = _pom_licenses(marker_pom, label)
    if licenses != plugin_licenses:
        raise ValueError(f"{label} licenses do not match plugin POM licenses")
    deps = marker_pom.findall("{*}dependencies/{*}dependency")
    if len(deps) != 1:
        raise ValueError(f"{label} must declare exactly 1 dependency, found {len(deps)}")
    dep_coords = tuple(_pom_text(deps[0], field, label) for field in ("groupId", "artifactId", "version"))
    if dep_coords != plugin_coords:
        raise ValueError(f"{label} dependency {dep_coords} does not match plugin {plugin_coords}")
    marker = component(group, artifact, version)
    marker["purl"] += "?type=pom"
    marker["hashes"] = [{"alg": "SHA-256", "content": sha256_file(marker_pom_path)}]
    marker["licenses"] = licenses
    return marker


def inventory(pom_path, artifact_path, lock_path, marker_pom_path=None):
    suffix = artifact_path.suffix
    packaging_rule = _PACKAGING_BY_SUFFIX.get(suffix)
    if packaging_rule is None:
        raise ValueError(f"Unsupported Maven artifact archive {artifact_path.name}")
    runtime_config, purl_suffix, allowed_packaging = packaging_rule

    if marker_pom_path is not None and suffix != _MANIFEST.default_plugin_artifact().primary_suffix:
        raise ValueError("--marker-pom is only supported for .jar plugin artifacts")

    pom = ET.parse(pom_path).getroot()
    packaging_node = pom.find("{*}packaging")
    packaging = packaging_node.text.strip() if packaging_node is not None and packaging_node.text else None
    if packaging not in allowed_packaging:
        raise ValueError(f"{pom_path.name} has unexpected <packaging>{packaging}</packaging> for {artifact_path.name}")

    coords = tuple(_pom_text(pom, field, pom_path.name) for field in ("groupId", "artifactId", "version"))
    licenses = _pom_licenses(pom, pom_path.name)
    library = component(*coords)
    library["purl"] += purl_suffix
    library["hashes"] = [{"alg": "SHA-256", "content": sha256_file(artifact_path)}]
    library["licenses"] = licenses

    packages = [library]
    if marker_pom_path is not None:
        packages.append(_marker_component(marker_pom_path, coords, licenses))

    if suffix == ".pom":
        if packaging != "pom" or pom_path != artifact_path:
            raise ValueError("Platform metadata and the primary artifact must be the same POM")
        if lock_path is not None:
            raise ValueError("A platform does not have a runtime lockfile")
        if coords[:2] != (_MANIFEST.BOM_ARTIFACT.group_id, _MANIFEST.BOM_ARTIFACT.artifact_id):
            raise ValueError(f"Unexpected platform coordinates: {coords!r}")
    else:
        if lock_path is None:
            raise ValueError(f"Missing runtime lockfile for {artifact_path.name}")
        packages.extend(_locked_dependencies(lock_path, runtime_config))
    return {"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1, "components": packages}


def _locked_dependencies(lock_path, runtime_config):
    saw_empty_runtime = False
    runtime_deps = []
    for line in lock_path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        if line.startswith("empty="):
            empty_configs = [entry for entry in line.split("=", 1)[1].split(",") if entry]
            if runtime_config in empty_configs:
                saw_empty_runtime = True
            continue
        if "=" not in line:
            raise ValueError(f"Malformed lockfile line in {lock_path.name}: {line}")
        coordinate, configurations = line.split("=", 1)
        if runtime_config in configurations.split(","):
            parts = coordinate.split(":")
            if len(parts) != 3 or not all(parts):
                raise ValueError(f"Malformed Maven coordinate in {lock_path.name}: {coordinate}")
            runtime_deps.append(component(*parts))

    if saw_empty_runtime and runtime_deps:
        raise ValueError(f"{lock_path.name} lists both empty={runtime_config} and runtime dependencies")
    if not saw_empty_runtime and not runtime_deps:
        raise ValueError(f"{lock_path.name} does not lock {runtime_config}")

    return runtime_deps


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pom", type=Path)
    parser.add_argument("artifact", type=Path)
    parser.add_argument("lockfile", nargs="?", type=Path)
    parser.add_argument("--marker-pom", type=Path)
    args = parser.parse_args()
    try:
        print(json.dumps(inventory(args.pom, args.artifact, args.lockfile, args.marker_pom), indent=2))
    except (ET.ParseError, OSError, ValueError) as error:
        parser.exit(1, f"{error}\n")
