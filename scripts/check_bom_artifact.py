# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Verify staged parchment-bom Maven POM and Gradle Module Metadata parity."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import dataclasses
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


POM_NS = "{http://maven.apache.org/POM/4.0.0}"
EXPECTED_GROUP = "mobi.parchment"
EXPECTED_ARTIFACT = "parchment-bom"
DEFAULT_REQUIRED_ARTIFACTS: tuple[str, ...] = (
    "parchment",
    "parchment-recyclerview",
    "parchment-adpf",
    "parchment-layout-compiler",
)
_CHECKSUM_SUFFIXES: tuple[str, ...] = (".md5", ".sha1", ".sha256", ".sha512")
_EXPECTED_VARIANTS: dict[str, str] = {
    "apiElements": "java-api",
    "runtimeElements": "java-runtime",
}


@dataclasses.dataclass(frozen=True)
class BomVerificationResult:
    """Verified metadata summary for a staged parchment-bom publication."""

    bom_dir: Path
    version: str
    constraints: tuple[tuple[str, str, str], ...]
    variants: tuple[str, ...]


def _validate_version(version: str) -> str:
    stripped = version.strip()
    if not stripped or stripped != version or "/" in stripped or "\\" in stripped or ".." in stripped:
        raise ValueError(f"Invalid BOM version: {version!r}")
    return stripped


def _allowed_sidecars(base_names: tuple[str, str]) -> frozenset[str]:
    allowed: set[str] = set(base_names)
    for base in base_names:
        allowed.add(f"{base}.asc")
        for suffix in _CHECKSUM_SUFFIXES:
            allowed.add(f"{base}{suffix}")
            allowed.add(f"{base}.asc{suffix}")
    return frozenset(allowed)


def _child_text(parent: ET.Element, tag: str, label: str) -> str:
    elem = parent.find(f"{POM_NS}{tag}")
    if elem is None or elem.text is None or not elem.text.strip():
        raise ValueError(f"Missing or empty <{tag}> in {label}")
    return elem.text.strip()


def _verify_central_portal_metadata(project: ET.Element, pom_name: str) -> None:
    _child_text(project, "name", pom_name)
    _child_text(project, "description", pom_name)
    url = _child_text(project, "url", pom_name)
    if not url.startswith("https://"):
        raise ValueError(f"POM <url> must use https:// in {pom_name}: {url!r}")

    licenses = project.findall(f"{POM_NS}licenses/{POM_NS}license")
    if not licenses:
        raise ValueError(f"Missing <licenses>/<license> in {pom_name}")
    for lic in licenses:
        _child_text(lic, "name", f"{pom_name} <license>")
        _child_text(lic, "url", f"{pom_name} <license>")

    developers = project.findall(f"{POM_NS}developers/{POM_NS}developer")
    if not developers:
        raise ValueError(f"Missing <developers>/<developer> in {pom_name}")
    for dev in developers:
        _child_text(dev, "id", f"{pom_name} <developer>")
        _child_text(dev, "name", f"{pom_name} <developer>")

    scm = project.find(f"{POM_NS}scm")
    if scm is None:
        raise ValueError(f"Missing <scm> metadata in {pom_name}")
    for field in ("connection", "developerConnection", "url"):
        _child_text(scm, field, f"{pom_name} <scm>")


def _verify_pom(
    pom_path: Path,
    version: str,
    required_artifacts: Sequence[str],
) -> tuple[tuple[str, str, str], ...]:
    try:
        project = ET.parse(pom_path).getroot()
    except ET.ParseError as error:
        raise ValueError(f"Invalid XML in {pom_path.name}: {error}") from error

    if project.tag != f"{POM_NS}project":
        raise ValueError(f"Unexpected root tag {project.tag!r} in {pom_path.name}")
    if _child_text(project, "modelVersion", pom_path.name) != "4.0.0":
        raise ValueError(f"Expected <modelVersion>4.0.0</modelVersion> in {pom_path.name}")

    group_id = _child_text(project, "groupId", pom_path.name)
    artifact_id = _child_text(project, "artifactId", pom_path.name)
    pom_version = _child_text(project, "version", pom_path.name)
    packaging = _child_text(project, "packaging", pom_path.name)
    if (group_id, artifact_id, pom_version) != (EXPECTED_GROUP, EXPECTED_ARTIFACT, version):
        raise ValueError(
            f"Wrong coordinates in {pom_path.name}: got {group_id}:{artifact_id}:{pom_version}, "
            f"expected {EXPECTED_GROUP}:{EXPECTED_ARTIFACT}:{version}"
        )
    if packaging != "pom":
        raise ValueError(f"Expected <packaging>pom</packaging> in {pom_path.name}, got {packaging!r}")

    _verify_central_portal_metadata(project, pom_path.name)

    if project.find(f"{POM_NS}dependencies") is not None:
        raise ValueError(
            f"BOM {pom_path.name} must not declare direct <dependencies> outside <dependencyManagement>"
        )

    dep_mgmt = project.find(f"{POM_NS}dependencyManagement")
    if dep_mgmt is None:
        raise ValueError(f"Missing <dependencyManagement> in {pom_path.name}")
    managed_deps = dep_mgmt.findall(f"{POM_NS}dependencies/{POM_NS}dependency")
    if not managed_deps:
        raise ValueError(f"<dependencyManagement> contains zero constraints in {pom_path.name}")

    constraints: list[tuple[str, str, str]] = []
    seen_coords: set[tuple[str, str]] = set()
    for dep in managed_deps:
        dep_group = _child_text(dep, "groupId", f"{pom_path.name} managed dependency")
        dep_art = _child_text(dep, "artifactId", f"{pom_path.name} managed dependency")
        dep_ver = _child_text(dep, "version", f"{pom_path.name} managed dependency")
        if dep_group != EXPECTED_GROUP:
            raise ValueError(
                f"Unexpected external group {dep_group!r} in {pom_path.name} managed dependency {dep_art!r}"
            )
        if dep_ver != version:
            raise ValueError(
                f"Version mismatch for {dep_group}:{dep_art} in {pom_path.name}: "
                f"got {dep_ver!r}, expected {version!r}"
            )
        if (dep_group, dep_art) in seen_coords:
            raise ValueError(f"Duplicate managed constraint {dep_group}:{dep_art} in {pom_path.name}")
        seen_coords.add((dep_group, dep_art))
        constraints.append((dep_group, dep_art, dep_ver))

    present_artifacts = {art for _, art, _ in constraints}
    missing_required = [art for art in required_artifacts if art not in present_artifacts]
    if missing_required:
        raise ValueError(
            f"{pom_path.name} <dependencyManagement> is missing required artifacts: {missing_required}"
        )
    return tuple(sorted(constraints))


def _verify_module_metadata(
    module_path: Path,
    version: str,
    pom_constraints: tuple[tuple[str, str, str], ...],
) -> tuple[str, ...]:
    try:
        data = json.loads(module_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        raise ValueError(f"Invalid JSON in {module_path.name}: {error}") from error

    if not isinstance(data, dict):
        raise ValueError(f"Root JSON value in {module_path.name} must be an object")
    if data.get("formatVersion") != "1.1":
        raise ValueError(
            f"Expected Gradle module metadata formatVersion '1.1' in {module_path.name}, "
            f"got {data.get('formatVersion')!r}"
        )

    component = data.get("component")
    if not isinstance(component, dict):
        raise ValueError(f"Missing component object in {module_path.name}")
    actual_comp = (component.get("group"), component.get("module"), component.get("version"))
    if actual_comp != (EXPECTED_GROUP, EXPECTED_ARTIFACT, version):
        raise ValueError(
            f"Wrong component coordinates in {module_path.name}: got {actual_comp}, "
            f"expected {(EXPECTED_GROUP, EXPECTED_ARTIFACT, version)}"
        )

    variants = data.get("variants")
    if not isinstance(variants, list) or not variants:
        raise ValueError(f"Missing variants list in {module_path.name}")

    seen_variants: set[str] = set()
    for variant in variants:
        if not isinstance(variant, dict):
            raise ValueError(f"Malformed variant entry in {module_path.name}")
        name = variant.get("name")
        if name not in _EXPECTED_VARIANTS or name in seen_variants:
            raise ValueError(f"Unexpected or duplicate variant {name!r} in {module_path.name}")
        seen_variants.add(name)

        attrs = variant.get("attributes")
        if not isinstance(attrs, dict):
            raise ValueError(f"Missing attributes on variant {name!r} in {module_path.name}")
        if attrs.get("org.gradle.category") != "platform":
            raise ValueError(
                f"Variant {name!r} in {module_path.name} must have org.gradle.category='platform'"
            )
        expected_usage = _EXPECTED_VARIANTS[name]
        if attrs.get("org.gradle.usage") != expected_usage:
            raise ValueError(
                f"Variant {name!r} in {module_path.name} must have org.gradle.usage={expected_usage!r}, "
                f"got {attrs.get('org.gradle.usage')!r}"
            )

        if variant.get("files"):
            raise ValueError(
                f"Platform BOM variant {name!r} in {module_path.name} must not publish files"
            )
        if variant.get("dependencies"):
            raise ValueError(
                f"Platform BOM variant {name!r} in {module_path.name} must not declare runtime dependencies"
            )

        raw_constraints = variant.get("dependencyConstraints")
        if not isinstance(raw_constraints, list) or not raw_constraints:
            raise ValueError(
                f"Variant {name!r} in {module_path.name} has empty or missing dependencyConstraints"
            )
        parsed_constraints: list[tuple[str, str, str]] = []
        seen_pairs: set[tuple[str, str]] = set()
        for entry in raw_constraints:
            if not isinstance(entry, dict):
                raise ValueError(f"Malformed constraint in variant {name!r} of {module_path.name}")
            c_group = entry.get("group")
            c_mod = entry.get("module")
            c_ver_obj = entry.get("version")
            c_ver = c_ver_obj.get("requires") if isinstance(c_ver_obj, dict) else None
            if not all(isinstance(v, str) and v for v in (c_group, c_mod, c_ver)):
                raise ValueError(
                    f"Incomplete constraint {entry!r} in variant {name!r} of {module_path.name}"
                )
            if c_ver != version:
                raise ValueError(
                    f"Constraint version mismatch in variant {name!r} of {module_path.name}: "
                    f"{c_group}:{c_mod} requires {c_ver!r}, expected {version!r}"
                )
            pair = (c_group, c_mod)
            if pair in seen_pairs:
                raise ValueError(
                    f"Duplicate constraint {c_group}:{c_mod} in variant {name!r} of {module_path.name}"
                )
            seen_pairs.add(pair)
            parsed_constraints.append((c_group, c_mod, c_ver))

        if tuple(sorted(parsed_constraints)) != pom_constraints:
            raise ValueError(
                f"POM / Gradle module constraint parity mismatch in variant {name!r} of {module_path.name}: "
                f"module={sorted(parsed_constraints)}, pom={list(pom_constraints)}"
            )

    missing_variants = sorted(set(_EXPECTED_VARIANTS) - seen_variants)
    if missing_variants:
        raise ValueError(f"Missing expected platform variants in {module_path.name}: {missing_variants}")
    return tuple(sorted(seen_variants))


def check_bom_directory(
    bom_dir: Path,
    version: str,
    *,
    required_artifacts: Sequence[str] = DEFAULT_REQUIRED_ARTIFACTS,
) -> BomVerificationResult:
    """Validate a staged parchment-bom/<version>/ directory for POM & .module integrity."""
    ver = _validate_version(version)
    if not bom_dir.is_dir():
        raise ValueError(f"Staged BOM directory does not exist: {bom_dir}")

    pom_name = f"{EXPECTED_ARTIFACT}-{ver}.pom"
    module_name = f"{EXPECTED_ARTIFACT}-{ver}.module"
    allowed = _allowed_sidecars((pom_name, module_name))

    entries = sorted(bom_dir.iterdir(), key=lambda p: p.name)
    unexpected = [p.name for p in entries if not p.is_file() or p.name not in allowed]
    if unexpected:
        raise ValueError(
            f"Unexpected or forbidden files in constraints-only BOM directory {bom_dir}: {unexpected}"
        )

    pom_path = bom_dir / pom_name
    module_path = bom_dir / module_name
    if not pom_path.is_file():
        raise ValueError(f"Missing required BOM POM: {pom_path}")
    if not module_path.is_file():
        raise ValueError(f"Missing required BOM Gradle module metadata: {module_path}")

    pom_constraints = _verify_pom(pom_path, ver, required_artifacts)
    variants = _verify_module_metadata(module_path, ver, pom_constraints)
    return BomVerificationResult(
        bom_dir=bom_dir,
        version=ver,
        constraints=pom_constraints,
        variants=variants,
    )


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    loc = parser.add_mutually_exclusive_group(required=True)
    loc.add_argument(
        "--bom-dir",
        type=Path,
        help="Direct path to staged parchment-bom/<version>/ directory",
    )
    loc.add_argument(
        "--repo",
        type=Path,
        help="Root of staged Maven repository containing mobi/parchment/parchment-bom/<version>/",
    )
    parser.add_argument("--version", required=True, help="Expected parchment-bom release version")
    parser.add_argument(
        "--require-artifact",
        action="append",
        dest="required_artifacts",
        default=None,
        help="Artifact ID required in BOM constraints (repeatable; defaults to published core artifacts)",
    )
    args = parser.parse_args(argv)

    try:
        ver = _validate_version(args.version)
        bom_dir = (
            args.bom_dir
            if args.bom_dir is not None
            else args.repo / "mobi/parchment" / EXPECTED_ARTIFACT / ver
        )
        required = (
            tuple(args.required_artifacts)
            if args.required_artifacts
            else DEFAULT_REQUIRED_ARTIFACTS
        )
        result = check_bom_directory(bom_dir, ver, required_artifacts=required)
    except (OSError, ValueError) as error:
        print(f"parchment-bom verification failed: {error}", file=sys.stderr)
        return 1

    print(
        f"Verified parchment-bom {result.version} "
        f"({len(result.constraints)} constraints, variants: {', '.join(result.variants)})"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
