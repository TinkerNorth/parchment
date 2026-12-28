# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Verify parchment-bom metadata and offline Gradle consumer alignment in .module and .pom modes."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
GROUP = "mobi.parchment"
BOM_ARTIFACT = "parchment-bom"
DEFAULT_VERSION = "0.0.0-bom-test"
EXPECTED_CONSTRAINTS: tuple[str, ...] = (
    "parchment",
    "parchment-recyclerview",
    "parchment-adpf",
    "parchment-layout-compiler",
)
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


def _xml_local(tag: str) -> str:
    if "}" in tag:
        return tag.split("}", 1)[1]
    return tag


def _child_text(element: ET.Element, name: str) -> str:
    for child in element:
        if _xml_local(child.tag) == name:
            return (child.text or "").strip()
    return ""


def verify_bom_pom(pom_path: Path, expected_version: str) -> tuple[str, ...]:
    """Validate that a parchment-bom POM is constraints-only and aligns all published artifacts."""
    root = ET.fromstring(pom_path.read_text(encoding="utf-8"))
    packaging = _child_text(root, "packaging")
    if packaging != "pom":
        raise ValueError(f"Expected <packaging>pom</packaging> in {pom_path}, got {packaging!r}")

    for child in root:
        if _xml_local(child.tag) == "dependencies":
            direct = [dep for dep in child if _xml_local(dep.tag) == "dependency"]
            if direct:
                raise ValueError(f"BOM {pom_path} must not declare direct <dependencies> ({len(direct)} found)")

    managed: dict[str, str] = {}
    for child in root:
        if _xml_local(child.tag) != "dependencyManagement":
            continue
        for deps_el in child:
            if _xml_local(deps_el.tag) != "dependencies":
                continue
            for dep in deps_el:
                if _xml_local(dep.tag) != "dependency":
                    continue
                group = _child_text(dep, "groupId")
                artifact = _child_text(dep, "artifactId")
                version = _child_text(dep, "version")
                if group != GROUP:
                    raise ValueError(f"Unexpected BOM constraint group {group!r} for {artifact!r}")
                if artifact in managed:
                    raise ValueError(f"Duplicate BOM constraint for {artifact!r}")
                if version != expected_version:
                    raise ValueError(
                        f"BOM constraint {artifact!r} has version {version!r}, expected {expected_version!r}"
                    )
                managed[artifact] = version

    expected = set(EXPECTED_CONSTRAINTS)
    actual = set(managed)
    if actual != expected:
        missing = sorted(expected - actual)
        extra = sorted(actual - expected)
        raise ValueError(f"BOM POM constraint mismatch: missing={missing}, extra={extra}")
    return tuple(sorted(actual))


def verify_bom_module(module_path: Path, expected_version: str) -> tuple[str, ...]:
    """Validate Gradle Module Metadata (.module) for parchment-bom."""
    data = json.loads(module_path.read_text(encoding="utf-8"))
    component = data.get("component", {})
    if component.get("group") != GROUP or component.get("module") != BOM_ARTIFACT:
        raise ValueError(f"Unexpected BOM component identity in {module_path}: {component}")
    if component.get("version") != expected_version:
        raise ValueError(
            f"Unexpected BOM module version {component.get('version')!r}, expected {expected_version!r}"
        )

    variants = data.get("variants", [])
    if not variants:
        raise ValueError(f"BOM module {module_path} declares no variants")

    matched_variants = 0
    for variant in variants:
        attrs = variant.get("attributes", {})
        category = attrs.get("org.gradle.category")
        if category not in {"platform", "enforced-platform"}:
            raise ValueError(f"Unexpected BOM variant category {category!r} in {variant.get('name')!r}")
        direct_deps = variant.get("dependencies", [])
        if direct_deps:
            raise ValueError(f"BOM variant {variant.get('name')!r} must not declare direct dependencies")
        if category == "platform":
            matched_variants += 1
            constraints = variant.get("dependencyConstraints", [])
            actual: dict[str, str] = {}
            for item in constraints:
                if item.get("group") != GROUP:
                    raise ValueError(f"Unexpected BOM constraint group in .module: {item}")
                name = str(item.get("module", ""))
                ver = str(item.get("version", {}).get("requires", ""))
                if ver != expected_version:
                    raise ValueError(
                        f"BOM .module constraint {name!r} has version {ver!r}, expected {expected_version!r}"
                    )
                actual[name] = ver
            if set(actual) != set(EXPECTED_CONSTRAINTS):
                raise ValueError(
                    f"BOM .module variant {variant.get('name')!r} constraints {sorted(actual)} "
                    f"!= {sorted(EXPECTED_CONSTRAINTS)}"
                )

    if matched_variants == 0:
        raise ValueError(f"BOM module {module_path} has no 'platform' variants")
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
    cmd = [
        str(ROOT / "gradlew"),
        "--console=plain",
        "--no-configuration-cache",
        "-p",
        str(project_dir),
    ]
    if offline:
        cmd.append("--offline")
    cmd.extend(args)
    completed = subprocess.run(
        cmd,
        cwd=ROOT,
        capture_output=True,
        text=True,
    )
    if completed.returncode != 0:
        raise RuntimeError(
            f"Gradle command failed ({completed.returncode}): {' '.join(cmd)}\n"
            f"STDOUT:\n{completed.stdout}\nSTDERR:\n{completed.stderr}"
        )
    return completed.stdout


def stage_bom_artifacts(repo_dir: Path, version: str, offline: bool) -> None:
    """Publish BOM and published Parchment artifacts into an isolated local Maven directory."""
    _run_gradle(
        ROOT,
        offline,
        f"-Dmaven.repo.local={repo_dir}",
        f"-PVERSION_NAME={version}",
        ":bom:publishToMavenLocal",
        ":library:publishToMavenLocal",
        ":recyclerview:publishToMavenLocal",
        ":adpf:publishToMavenLocal",
        ":layout-compiler:publishToMavenLocal",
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

        bom_dir = staged_repo / "mobi" / "parchment" / BOM_ARTIFACT / version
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
