# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Verify staged parchment-bom Maven POM and Gradle Module Metadata parity."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import dataclasses
import importlib.util
from pathlib import Path
import sys


def _bootstrap_parchment_verify() -> None:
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

from parchment_verify.archives import POM_NS, verify_bom_module, verify_bom_pom  # noqa: E402, F401
from parchment_verify.manifest import (  # noqa: E402
    BOM_ARTIFACT,
    BOM_CONSTRAINT_ARTIFACTS,
    MAVEN_GROUP_ID,
)

EXPECTED_GROUP = MAVEN_GROUP_ID
EXPECTED_ARTIFACT = BOM_ARTIFACT.artifact_id
DEFAULT_REQUIRED_ARTIFACTS: tuple[str, ...] = BOM_CONSTRAINT_ARTIFACTS
_CHECKSUM_SUFFIXES: tuple[str, ...] = (".md5", ".sha1", ".sha256", ".sha512")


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

    pom_constraints = verify_bom_pom(
        pom_path,
        ver,
        DEFAULT_REQUIRED_ARTIFACTS,
        group_id=EXPECTED_GROUP,
        artifact_id=EXPECTED_ARTIFACT,
        require_central_portal=True,
        exact_artifacts=True,
    )
    missing = set(required_artifacts) - set(DEFAULT_REQUIRED_ARTIFACTS)
    if missing:
        raise ValueError(f"Requested constraints outside the release manifest: {sorted(missing)}")
    variants = verify_bom_module(
        module_path,
        ver,
        pom_constraints,
        group_id=EXPECTED_GROUP,
        artifact_id=EXPECTED_ARTIFACT,
        require_all_variants=True,
        allow_enforced_platform=False,
    )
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
        help="Also assert that this artifact belongs to the release manifest (repeatable)",
    )
    args = parser.parse_args(argv)

    try:
        ver = _validate_version(args.version)
        bom_dir = (
            args.bom_dir
            if args.bom_dir is not None
            else args.repo / BOM_ARTIFACT.maven_repo_prefix / ver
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
