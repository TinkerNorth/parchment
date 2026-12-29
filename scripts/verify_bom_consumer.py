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
    BOM_ARTIFACT as _BOM_SPEC,
    BOM_CONSTRAINT_ARTIFACTS,
    MAVEN_GROUP_ID,
    PUBLISHED_ARTIFACTS,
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
FORBIDDEN_CONSUMER_ARTIFACTS: tuple[str, ...] = (
    "parchment-adpf",
    "parchment-layout-compiler",
)
REQUESTED_ADPF_CONSUMER_ARTIFACTS: tuple[str, ...] = (
    "parchment",
    "parchment-adpf",
)
FORBIDDEN_ADPF_CONSUMER_ARTIFACTS: tuple[str, ...] = (
    "parchment-recyclerview",
    "parchment-layout-compiler",
)

_CONSUMER_SETTINGS = """\
pluginManagement {
    repositories {
        mavenCentral()
        google()
    }
}
rootProject.name = "parchment-bom-consumer"
"""

_CONSUMER_BUILD = """\
plugins {
    `java-base`
}

val repoDir = providers.gradleProperty("bomRepoDir").get()
val bomVersion = providers.gradleProperty("bomVersion").get()

repositories {
    maven { url = uri(file(repoDir)) }
    google()
    mavenCentral()
}

val bomCheck = configurations.create("bomCheck") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(
            org.gradle.api.attributes.Usage.USAGE_ATTRIBUTE,
            objects.named(org.gradle.api.attributes.Usage::class.java, org.gradle.api.attributes.Usage.JAVA_RUNTIME),
        )
        attribute(
            org.gradle.api.attributes.Category.CATEGORY_ATTRIBUTE,
            objects.named(org.gradle.api.attributes.Category::class.java, org.gradle.api.attributes.Category.LIBRARY),
        )
        attribute(
            org.gradle.api.attributes.Attribute.of("com.android.build.api.attributes.BuildTypeAttr", String::class.java),
            "release",
        )
    }
}

val bomAdpfCheck = configurations.create("bomAdpfCheck") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(
            org.gradle.api.attributes.Usage.USAGE_ATTRIBUTE,
            objects.named(org.gradle.api.attributes.Usage::class.java, org.gradle.api.attributes.Usage.JAVA_RUNTIME),
        )
        attribute(
            org.gradle.api.attributes.Category.CATEGORY_ATTRIBUTE,
            objects.named(org.gradle.api.attributes.Category::class.java, org.gradle.api.attributes.Category.LIBRARY),
        )
        attribute(
            org.gradle.api.attributes.Attribute.of("com.android.build.api.attributes.BuildTypeAttr", String::class.java),
            "release",
        )
    }
}

dependencies {
    add("bomCheck", platform("mobi.parchment:parchment-bom:$bomVersion"))
    add("bomCheck", "mobi.parchment:parchment")
    add("bomCheck", "mobi.parchment:parchment-recyclerview")

    add("bomAdpfCheck", platform("mobi.parchment:parchment-bom:$bomVersion"))
    add("bomAdpfCheck", "mobi.parchment:parchment-adpf")
}

tasks.register("printResolvedBomCoordinates") {
    doLast {
        fun dump(prefix: String, cfg: org.gradle.api.artifacts.Configuration) {
            val result = cfg.incoming.resolutionResult
            val unresolved = result.allDependencies.filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>()
            if (unresolved.isNotEmpty()) {
                throw GradleException("Unresolved dependencies in ${cfg.name}: " + unresolved.joinToString { it.failure.message ?: it.requested.displayName })
            }
            for (component in result.allComponents) {
                val id = component.id
                if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier) {
                    println("$prefix\\t${id.group}\\t${id.module}\\t${id.version}")
                }
            }
        }
        dump("RESOLVED", bomCheck)
        dump("RESOLVED_ADPF", bomAdpfCheck)
    }
}
"""


def verify_bom_pom(pom_path: Path, expected_version: str) -> tuple[str, ...]:
    """Validate that a parchment-bom POM is constraints-only and aligns all published artifacts."""
    constraints = _verify_bom_pom(
        pom_path,
        expected_version,
        EXPECTED_CONSTRAINTS,
        group_id=GROUP,
        artifact_id=BOM_ARTIFACT,
        require_central_portal=False,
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
        require_all_variants=False,
        allow_enforced_platform=True,
    )
    return tuple(sorted(EXPECTED_CONSTRAINTS))


def verify_resolved_coordinates(
    lines: Sequence[str],
    expected_artifacts: Sequence[str],
    forbidden_artifacts: Sequence[str],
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

    for forbidden in forbidden_artifacts:
        if forbidden in resolved:
            raise ValueError(f"Unrequested Parchment artifact leaked into consumer classpath: {forbidden}")

    for artifact in expected_artifacts:
        actual_version = resolved.get(artifact)
        if actual_version is None:
            raise ValueError(f"Expected Parchment artifact missing from consumer resolution: {artifact}")
        if actual_version != expected_version:
            raise ValueError(
                f"Resolved {artifact} at {actual_version!r}, expected BOM-aligned {expected_version!r}"
            )
    return resolved


def strip_module_metadata(src_repo: Path, dst_repo: Path) -> Path:
    """Copy a staged Maven repository and remove all .module files to force pure POM resolution."""
    if dst_repo.exists():
        shutil.rmtree(dst_repo)
    shutil.copytree(src_repo, dst_repo)
    for module_file in dst_repo.rglob("*.module*"):
        module_file.unlink()
    for pom_file in dst_repo.rglob("*.pom"):
        text = pom_file.read_text(encoding="utf-8")
        cleaned = text.replace("<!-- do_not_remove: published-with-gradle-metadata -->", "")
        if cleaned != text:
            pom_file.write_text(cleaned, encoding="utf-8")
    return dst_repo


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
    """Publish BOM and published Parchment artifacts into an isolated local Maven directory."""
    publish_tasks = (
        _BOM_SPEC.publish_local_task,
        *(spec.publish_local_task for spec in PUBLISHED_ARTIFACTS),
    )
    _run_gradle(
        ROOT,
        offline,
        f"-Dmaven.repo.local={repo_dir}",
        f"-PVERSION_NAME={version}",
        *publish_tasks,
    )


def run_consumer_resolution(
    repo_dir: Path,
    version: str,
    offline: bool,
    mode_label: str,
) -> dict[str, str]:
    """Run an isolated consumer Gradle build resolving versionless coordinates through parchment-bom."""
    with tempfile.TemporaryDirectory(prefix=f"parchment-bom-{mode_label}-") as tmp:
        consumer_dir = Path(tmp)
        (consumer_dir / "settings.gradle.kts").write_text(_CONSUMER_SETTINGS, encoding="utf-8")
        (consumer_dir / "build.gradle.kts").write_text(_CONSUMER_BUILD, encoding="utf-8")
        stdout = _run_gradle(
            consumer_dir,
            offline,
            f"-PbomRepoDir={repo_dir}",
            f"-PbomVersion={version}",
            "printResolvedBomCoordinates",
        )
        lines = stdout.splitlines()
        core_resolved = verify_resolved_coordinates(
            lines,
            expected_artifacts=REQUESTED_CONSUMER_ARTIFACTS,
            forbidden_artifacts=FORBIDDEN_CONSUMER_ARTIFACTS,
            expected_version=version,
            prefix="RESOLVED",
        )
        adpf_resolved = verify_resolved_coordinates(
            lines,
            expected_artifacts=REQUESTED_ADPF_CONSUMER_ARTIFACTS,
            forbidden_artifacts=FORBIDDEN_ADPF_CONSUMER_ARTIFACTS,
            expected_version=version,
            prefix="RESOLVED_ADPF",
        )
        return {**core_resolved, **adpf_resolved}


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
        pom_repo = strip_module_metadata(staged_repo, work / "m2-pom")
        pom_resolved = run_consumer_resolution(pom_repo, version, offline, "pom")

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
