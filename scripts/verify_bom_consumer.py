# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Verify parchment-bom metadata and offline Gradle consumer alignment in .module and .pom modes."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import importlib.util
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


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

from parchment_verify.archives import verify_bom_module as _verify_bom_module  # noqa: E402
from parchment_verify.archives import verify_bom_pom as _verify_bom_pom  # noqa: E402
from parchment_verify.gradle_runner import run_gradle  # noqa: E402
from parchment_verify.manifest import (  # noqa: E402
    ALL_ARTIFACTS,
    BOM_ARTIFACT as _BOM_SPEC,
    BOM_CONSTRAINT_ARTIFACTS,
    MAVEN_GROUP_ID,
    local_publish_tasks_by_build,
)

ROOT = Path(__file__).resolve().parents[1]
GROUP = MAVEN_GROUP_ID
BOM_ARTIFACT = _BOM_SPEC.artifact_id
DEFAULT_VERSION = "0.0.0-bom-test"
EXPECTED_CONSTRAINTS: tuple[str, ...] = BOM_CONSTRAINT_ARTIFACTS
REQUESTED_CONSUMER_ARTIFACTS: tuple[str, ...] = (
    "parchment",
    "parchment-recyclerview",
)
REQUESTED_ADPF_CONSUMER_ARTIFACTS = ("parchment", "parchment-adpf")
ANDROID_LIBRARIES = tuple(spec.artifact_id for spec in ALL_ARTIFACTS if spec.packaging == "aar")
CONSUMER_CONFIGURATIONS = {
    "RESOLVED_PLATFORM": (),
    "RESOLVED": REQUESTED_CONSUMER_ARTIFACTS,
    "RESOLVED_ADPF": REQUESTED_ADPF_CONSUMER_ARTIFACTS,
    "RESOLVED_COMPILER": ("parchment-layout-compiler",),
    "RESOLVED_COMPILE": ANDROID_LIBRARIES,
    "RESOLVED_RUNTIME": ANDROID_LIBRARIES,
}


def verify_bom_pom(pom_path: Path, expected_version: str) -> tuple[str, ...]:
    """Validate that a parchment-bom POM is constraints-only and aligns all candidate artifacts."""
    constraints = _verify_bom_pom(
        pom_path,
        expected_version,
        EXPECTED_CONSTRAINTS,
        group_id=GROUP,
        artifact_id=BOM_ARTIFACT,
        require_central_portal=True,
        exact_artifacts=True,
    )
    return tuple(sorted(artifact for _, artifact, _ in constraints))


def verify_bom_module(module_path: Path, expected_version: str) -> tuple[str, ...]:
    """Validate Gradle Module Metadata (.module) for parchment-bom."""
    expected_tuples = tuple(sorted((GROUP, art, expected_version) for art in EXPECTED_CONSTRAINTS))
    _verify_bom_module(
        module_path,
        expected_version,
        expected_tuples,
        group_id=GROUP,
        artifact_id=BOM_ARTIFACT,
        require_all_variants=True,
        allow_enforced_platform=False,
    )
    return tuple(sorted(EXPECTED_CONSTRAINTS))


def verify_resolved_coordinates(
    lines: Sequence[str],
    expected_artifacts: Sequence[str],
    expected_version: str,
    *,
    prefix: str = "RESOLVED",
) -> dict[str, str]:
    """Verify resolved Parchment coordinates match BOM alignment without pulling unrequested modules."""
    resolved: dict[str, str] = {}
    tag = f"{prefix}\t"
    for raw in lines:
        line = raw.strip()
        if not line.startswith(tag):
            continue
        parts = line.split("\t")
        if len(parts) != 4:
            raise ValueError(f"Malformed {prefix} line: {line!r}")
        _, group, module, version = parts
        if group != GROUP:
            continue
        if module in resolved and resolved[module] != version:
            raise ValueError(f"Conflicting versions resolved for {module}: {resolved[module]} vs {version}")
        resolved[module] = version

    unexpected = sorted(set(resolved) - set(expected_artifacts) - {BOM_ARTIFACT})
    if unexpected:
        raise ValueError(f"Unrequested Parchment artifacts leaked into {prefix}: {unexpected}")

    for artifact in (*expected_artifacts, BOM_ARTIFACT):
        actual_version = resolved.get(artifact)
        if actual_version is None:
            raise ValueError(f"Expected Parchment artifact missing from consumer resolution: {artifact}")
        if actual_version != expected_version:
            raise ValueError(
                f"Resolved {artifact} at {actual_version!r}, expected BOM-aligned {expected_version!r}"
            )
    return resolved


def _run_gradle(project_dir: Path, offline: bool, *args: str) -> str:
    try:
        completed = run_gradle(ROOT, project_dir, args, offline=offline, capture_output=True)
    except subprocess.CalledProcessError as error:
        raise RuntimeError(
            f"Gradle command failed ({error.returncode}): {' '.join(error.cmd)}\n"
            f"STDOUT:\n{error.output or ''}\nSTDERR:\n{error.stderr or ''}"
        ) from error
    return completed.stdout


def stage_bom_artifacts(repo_dir: Path, version: str, offline: bool) -> None:
    """Stage the release candidates from both Gradle builds in one isolated repository."""
    for build_dir, tasks in local_publish_tasks_by_build().items():
        _run_gradle(
            ROOT / build_dir,
            offline,
            f"-Dmaven.repo.local={repo_dir}",
            f"-PVERSION_NAME={version}",
            *tasks,
        )


def _prepare_consumer(project: Path, repo: Path, version: str, metadata: str) -> None:
    """Give each build only its metadata format and binaries from the staged repository."""
    for spec in ALL_ARTIFACTS:
        source = spec.staged_prefix(repo, version)
        destination = project / "consumer-maven" / spec.maven_repo_prefix / version
        destination.mkdir(parents=True)
        shutil.copy(source.parent / f"{source.name}{metadata}", destination)
        if spec.packaging != "pom":
            binary = f"{source.name}{spec.primary_suffix}"
            shutil.copy(source.parent / binary, destination)

    fixtures = ROOT / "checks"
    for name in ("settings.gradle.kts", "gradle.properties"):
        shutil.copy(fixtures / "consumers" / name, project)
    shutil.copy(fixtures / "consumers/bom.gradle.kts", project / "build.gradle.kts")
    (project / "gradle").mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", project / "gradle")
    for module in ("compose", "compose-native", "coroutines"):
        shutil.copytree(fixtures / module / "src/main/java", project / "src/main/java", dirs_exist_ok=True)
    shutil.copy(fixtures / "compose/src/main/AndroidManifest.xml", project / "src/main")


def run_consumer_resolution(
    repo_dir: Path,
    version: str,
    offline: bool,
    mode_label: str,
) -> dict[str, str]:
    """Compile all Kotlin readers together and check each isolated versionless classpath."""
    mode = {"module": "metadata", "pom": "pom"}[mode_label]
    with tempfile.TemporaryDirectory(prefix="parchment-bom-reader-") as tmp:
        project = Path(tmp) / mode
        _prepare_consumer(project, repo_dir, version, f".{mode_label}")
        stdout = _run_gradle(
            project,
            offline,
            f"-PbomVersion={version}",
            "printResolvedBomCoordinates",
            "compileReleaseKotlin",
        )
        lines = stdout.splitlines()
        resolved: dict[str, str] = {}
        for prefix, expected in CONSUMER_CONFIGURATIONS.items():
            resolved.update(verify_resolved_coordinates(lines, expected, version, prefix=prefix))
        return resolved


def verify_bom_end_to_end(version: str, repo_dir: Path | None, offline: bool) -> None:
    """Verify BOM .pom + .module metadata and consumer resolution in both .module and .pom modes."""
    with tempfile.TemporaryDirectory(prefix="parchment-bom-verify-") as tmp:
        work = Path(tmp)
        staged_repo = repo_dir if repo_dir is not None else (work / "m2-module")
        if repo_dir is None:
            staged_repo.mkdir(parents=True, exist_ok=True)
            stage_bom_artifacts(staged_repo, version, offline)

        bom_dir = staged_repo / _BOM_SPEC.maven_repo_prefix / version
        pom_constraints = verify_bom_pom(bom_dir / f"{BOM_ARTIFACT}-{version}.pom", version)
        module_constraints = verify_bom_module(bom_dir / f"{BOM_ARTIFACT}-{version}.module", version)

        module_resolved = run_consumer_resolution(staged_repo, version, offline, "module")
        pom_resolved = run_consumer_resolution(staged_repo, version, offline, "pom")

        print(
            f"Verified {BOM_ARTIFACT}:{version} "
            f"(pom={len(pom_constraints)} constraints, module={len(module_constraints)} constraints; "
            f"module-mode={sorted(module_resolved.items())}, pom-mode={sorted(pom_resolved.items())})"
        )


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--version",
        default=DEFAULT_VERSION,
        help=f"Version to stage and verify (default: {DEFAULT_VERSION})",
    )
    parser.add_argument(
        "--repo-dir",
        type=Path,
        default=None,
        help="Optional pre-staged Maven repository directory; skips publishing when set.",
    )
    parser.add_argument(
        "--offline",
        action="store_true",
        help="Pass --offline to Gradle invocations.",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    verify_bom_end_to_end(version=args.version, repo_dir=args.repo_dir, offline=args.offline)
    return 0


if __name__ == "__main__":
    sys.exit(main())
