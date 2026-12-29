# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Single source of truth for Parchment's published, BOM, and companion Maven artifacts."""

from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import quote

MAVEN_GROUP_ID = "mobi.parchment"
DEFAULT_COMPANION_SUFFIXES = (".pom", ".module", "-sources.jar", "-javadoc.jar")
NO_MARKER_SENTINEL = "-"


def _require_non_empty(field_name: str, value: str) -> None:
    if not isinstance(value, str) or not value or value != value.strip():
        raise ValueError(f"{field_name} must be a non-empty trimmed string, got {value!r}")
    if any(ch in value for ch in ("\t", "\n", "\r")):
        raise ValueError(f"{field_name} must not contain control whitespace, got {value!r}")


def _require_token(field_name: str, value: str) -> None:
    _require_non_empty(field_name, value)
    if any(ch.isspace() for ch in value):
        raise ValueError(f"{field_name} must not contain whitespace, got {value!r}")


@dataclass(frozen=True)
class PluginMarkerSpec:
    plugin_id: str
    group_id: str
    artifact_id: str
    descriptor: str
    implementation_class: str
    packaging: str = "pom"
    suffixes: tuple[str, ...] = (".pom",)

    def __post_init__(self) -> None:
        _require_token("plugin_id", self.plugin_id)
        _require_token("group_id", self.group_id)
        _require_token("artifact_id", self.artifact_id)
        _require_token("descriptor", self.descriptor)
        _require_token("implementation_class", self.implementation_class)
        if self.packaging != "pom":
            raise ValueError(f"Plugin marker packaging must be 'pom', got {self.packaging!r}")
        if self.group_id != self.plugin_id:
            raise ValueError(
                f"Plugin marker group_id {self.group_id!r} must match plugin_id {self.plugin_id!r}"
            )
        expected_artifact = f"{self.plugin_id}.gradle.plugin"
        if self.artifact_id != expected_artifact:
            raise ValueError(
                f"Plugin marker artifact_id {self.artifact_id!r} must be {expected_artifact!r}"
            )
        expected_descriptor = f"META-INF/gradle-plugins/{self.plugin_id}.properties"
        if self.descriptor != expected_descriptor:
            raise ValueError(
                f"Plugin marker descriptor {self.descriptor!r} must be {expected_descriptor!r}"
            )
        if self.suffixes != (".pom",):
            raise ValueError(f"Plugin marker suffixes must be ('.pom',), got {self.suffixes!r}")

    @property
    def maven_repo_prefix(self) -> str:
        return f"{self.group_id.replace('.', '/')}/{self.artifact_id}"

    def pom_filename(self, version: str) -> str:
        _require_token("version", version)
        return f"{self.artifact_id}-{version}.pom"

    def staged_pom_path(self, repo_dir: Path, version: str) -> Path:
        return Path(repo_dir) / self.maven_repo_prefix / version / self.pom_filename(version)

    def purl(self, version: str) -> str:
        _require_token("version", version)
        return (
            f"pkg:maven/{quote(self.group_id, safe='')}/{quote(self.artifact_id, safe='')}"
            f"@{quote(version, safe='')}?type=pom"
        )


@dataclass(frozen=True)
class ArtifactSpec:
    module: str
    group_id: str
    artifact_id: str
    product_name: str
    packaging: str
    primary_suffix: str
    runtime_classpath: str = ""
    javadoc_variant: str = ""
    companion_suffixes: tuple[str, ...] = DEFAULT_COMPANION_SUFFIXES
    marker: PluginMarkerSpec | None = None
    published: bool = True
    build_dir: str = "."
    project_name: str = ""
    source_lang: str = "java"

    def __post_init__(self) -> None:
        _require_token("module", self.module)
        _require_token("group_id", self.group_id)
        _require_token("artifact_id", self.artifact_id)
        _require_non_empty("product_name", self.product_name)
        if self.packaging not in ("aar", "jar", "pom"):
            raise ValueError(f"Unsupported packaging {self.packaging!r} for {self.artifact_id}")
        if self.build_dir not in (".", "examples/compose"):
            raise ValueError(f"Unexpected Gradle build directory: {self.build_dir!r}")
        if self.project_name:
            _require_token("project_name", self.project_name)
        if self.packaging != "pom":
            _require_token("runtime_classpath", self.runtime_classpath)
            _require_token("javadoc_variant", self.javadoc_variant)
        expected_suffix = f".{self.packaging}"
        if self.primary_suffix != expected_suffix:
            raise ValueError(
                f"primary_suffix {self.primary_suffix!r} does not match packaging {self.packaging!r}"
            )
        if self.packaging != "pom" and not self.companion_suffixes:
            raise ValueError(f"companion_suffixes must be non-empty for {self.artifact_id}")
        seen_suffixes: set[str] = {self.primary_suffix}
        for suffix in self.companion_suffixes:
            _require_token("companion_suffix", suffix)
            if suffix in seen_suffixes:
                raise ValueError(f"Duplicate suffix {suffix!r} for {self.artifact_id}")
            seen_suffixes.add(suffix)
        if self.marker is not None and self.packaging != "jar":
            raise ValueError(
                f"Plugin marker is only valid for 'jar' packaging, not {self.packaging!r}"
            )

        if self.packaging == "pom":
            if self.source_lang != "none" or self.runtime_classpath or self.javadoc_variant:
                raise ValueError("A Maven platform has no source language, classpath or documentation variant")
            if self.companion_suffixes != (".module",):
                raise ValueError("A Maven platform needs exactly its POM and Gradle module metadata")
        elif self.source_lang not in ("java", "kotlin"):
            raise ValueError(f"Unsupported source language {self.source_lang!r}")

    @property
    def gradle_path(self) -> str:
        return f":{self.project_name or self.module}"

    @property
    def all_suffixes(self) -> tuple[str, ...]:
        return (self.primary_suffix, *self.companion_suffixes)

    @property
    def maven_repo_prefix(self) -> str:
        return f"{self.group_id.replace('.', '/')}/{self.artifact_id}"

    @property
    def publish_local_task(self) -> str:
        return f"{self.gradle_path}:publishToMavenLocal"

    @property
    def publish_central_task(self) -> str:
        return f"{self.gradle_path}:publishAndReleaseToMavenCentral"

    @property
    def lockfile_relpath(self) -> str | None:
        if self.packaging == "pom":
            return None
        return f"{self.module}/gradle.lockfile"

    @property
    def components_sbom_filename(self) -> str:
        return f"{self.artifact_id}-components.cdx.json"

    @property
    def purl_type_suffix(self) -> str:
        if self.packaging == "aar":
            return "?type=aar"
        if self.packaging == "pom":
            return "?type=pom"
        return ""

    @property
    def cleanup_globs(self) -> tuple[str, ...]:
        globs = [f"{self.artifact_id}-*"]
        if self.marker is not None:
            globs.append(f"{self.marker.artifact_id}-*")
        return tuple(globs)

    def staged_prefix(self, repo_dir: Path, version: str) -> Path:
        _require_token("version", version)
        return Path(repo_dir) / self.maven_repo_prefix / version / f"{self.artifact_id}-{version}"

    def purl(self, version: str) -> str:
        _require_token("version", version)
        return (
            f"pkg:maven/{quote(self.group_id, safe='')}/{quote(self.artifact_id, safe='')}"
            f"@{quote(version, safe='')}{self.purl_type_suffix}"
        )

    def publication_coordinates(self) -> tuple[tuple[str, str, tuple[str, ...]], ...]:
        entries: list[tuple[str, str, tuple[str, ...]]] = [
            (self.maven_repo_prefix, self.artifact_id, self.all_suffixes),
        ]
        if self.marker is not None:
            entries.append(
                (self.marker.maven_repo_prefix, self.marker.artifact_id, self.marker.suffixes)
            )
        return tuple(entries)


LAYOUT_COMPILER_MARKER = PluginMarkerSpec(
    plugin_id="mobi.parchment.layout-compiler",
    group_id="mobi.parchment.layout-compiler",
    artifact_id="mobi.parchment.layout-compiler.gradle.plugin",
    descriptor="META-INF/gradle-plugins/mobi.parchment.layout-compiler.properties",
    implementation_class="mobi.parchment.layoutcompiler.ParchmentLayoutCompilerPlugin",
)

PUBLISHED_ARTIFACTS: tuple[ArtifactSpec, ...] = (
    ArtifactSpec(
        module="library",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment",
        product_name="Parchment",
        packaging="aar",
        primary_suffix=".aar",
        runtime_classpath="releaseRuntimeClasspath",
        javadoc_variant="releaseJavadocElements",
    ),
    ArtifactSpec(
        module="recyclerview",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment-recyclerview",
        product_name="Parchment RecyclerView",
        packaging="aar",
        primary_suffix=".aar",
        runtime_classpath="releaseRuntimeClasspath",
        javadoc_variant="releaseJavadocElements",
    ),
    ArtifactSpec(
        module="adpf",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment-adpf",
        product_name="Parchment ADPF",
        packaging="aar",
        primary_suffix=".aar",
        runtime_classpath="releaseRuntimeClasspath",
        javadoc_variant="releaseJavadocElements",
    ),
    ArtifactSpec(
        module="layout-compiler",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment-layout-compiler",
        product_name="Parchment Layout Compiler",
        packaging="jar",
        primary_suffix=".jar",
        runtime_classpath="runtimeClasspath",
        javadoc_variant="javadocElements",
        marker=LAYOUT_COMPILER_MARKER,
    ),
)

BOM_ARTIFACT = ArtifactSpec(
    module="bom",
    group_id=MAVEN_GROUP_ID,
    artifact_id="parchment-bom",
    product_name="Parchment BOM",
    packaging="pom",
    primary_suffix=".pom",
    source_lang="none",
    companion_suffixes=(".module",),
    published=False,
)

COMPANION_ARTIFACTS: tuple[ArtifactSpec, ...] = (
    ArtifactSpec(
        module="compose",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment-compose",
        product_name="Parchment Compose",
        packaging="aar",
        primary_suffix=".aar",
        runtime_classpath="releaseRuntimeClasspath",
        build_dir="examples/compose",
        project_name="parchment-compose",
        source_lang="kotlin",
        javadoc_variant="releaseJavadocElements",
        published=False,
    ),
    ArtifactSpec(
        module="compose-native",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment-compose-native",
        product_name="Parchment Compose Native",
        packaging="aar",
        primary_suffix=".aar",
        runtime_classpath="releaseRuntimeClasspath",
        build_dir="examples/compose",
        project_name="parchment-compose-native",
        source_lang="kotlin",
        javadoc_variant="releaseJavadocElements",
        published=False,
    ),
    ArtifactSpec(
        module="coroutines",
        group_id=MAVEN_GROUP_ID,
        artifact_id="parchment-coroutines",
        product_name="Parchment Coroutines",
        packaging="aar",
        primary_suffix=".aar",
        runtime_classpath="releaseRuntimeClasspath",
        build_dir="examples/compose",
        project_name="parchment-coroutines",
        source_lang="kotlin",
        javadoc_variant="releaseJavadocElements",
        published=False,
    ),
    BOM_ARTIFACT,
)

ALL_ARTIFACTS: tuple[ArtifactSpec, ...] = PUBLISHED_ARTIFACTS + COMPANION_ARTIFACTS
BOM_CONSTRAINT_ARTIFACTS: tuple[str, ...] = (
    tuple(spec.artifact_id for spec in ALL_ARTIFACTS if spec.packaging != "pom")
)


def validate_manifest(artifacts: tuple[ArtifactSpec, ...]) -> None:
    if not artifacts:
        raise ValueError("Release manifest must declare at least one ArtifactSpec")
    tasks: set[tuple[str, str]] = set()
    modules: set[str] = set()
    artifact_ids: set[str] = set()
    products: set[str] = set()
    coordinates: set[tuple[str, str]] = set()
    plugin_ids: set[str] = set()
    for spec in artifacts:
        if spec.module in modules:
            raise ValueError(f"Duplicate module in release manifest: {spec.module!r}")
        modules.add(spec.module)
        if spec.artifact_id in artifact_ids:
            raise ValueError(f"Duplicate artifact_id in release manifest: {spec.artifact_id!r}")
        artifact_ids.add(spec.artifact_id)
        if spec.product_name in products:
            raise ValueError(f"Duplicate product_name in release manifest: {spec.product_name!r}")
        products.add(spec.product_name)
        coord = (spec.group_id, spec.artifact_id)
        if coord in coordinates:
            raise ValueError(f"Duplicate Maven coordinate in release manifest: {coord!r}")
        coordinates.add(coord)
        task = (spec.build_dir, spec.gradle_path)
        if task in tasks:
            raise ValueError(f"Duplicate Gradle publication project: {task!r}")
        tasks.add(task)
        if spec.marker is not None:
            if spec.marker.plugin_id in plugin_ids:
                raise ValueError(
                    f"Duplicate plugin_id in release manifest: {spec.marker.plugin_id!r}"
                )
            plugin_ids.add(spec.marker.plugin_id)
            marker_coord = (spec.marker.group_id, spec.marker.artifact_id)
            if marker_coord in coordinates:
                raise ValueError(
                    f"Duplicate Maven coordinate in release manifest: {marker_coord!r}"
                )
            coordinates.add(marker_coord)


validate_manifest(PUBLISHED_ARTIFACTS)
validate_manifest(ALL_ARTIFACTS)

_BY_MODULE: dict[str, ArtifactSpec] = {spec.module: spec for spec in PUBLISHED_ARTIFACTS}
_BY_ID: dict[str, ArtifactSpec] = {spec.artifact_id: spec for spec in PUBLISHED_ARTIFACTS}
_ALL_BY_MODULE: dict[str, ArtifactSpec] = {spec.module: spec for spec in ALL_ARTIFACTS}
_ALL_BY_ID: dict[str, ArtifactSpec] = {spec.artifact_id: spec for spec in ALL_ARTIFACTS}


def artifact_for_module(module: str) -> ArtifactSpec:
    spec = _BY_MODULE.get(module)
    if spec is None:
        raise ValueError(f"Unknown release module: {module!r}")
    return spec


def artifact_for_id(artifact_id: str) -> ArtifactSpec:
    spec = _BY_ID.get(artifact_id)
    if spec is None:
        raise ValueError(f"Unknown release artifact: {artifact_id!r}")
    return spec


def all_artifact_for_module(module: str) -> ArtifactSpec:
    spec = _ALL_BY_MODULE.get(module)
    if spec is None:
        raise ValueError(f"Unknown Parchment module: {module!r}")
    return spec


def all_artifact_for_id(artifact_id: str) -> ArtifactSpec:
    spec = _ALL_BY_ID.get(artifact_id)
    if spec is None:
        raise ValueError(f"Unknown Parchment artifact: {artifact_id!r}")
    return spec


def default_plugin_artifact() -> ArtifactSpec:
    plugins = tuple(spec for spec in PUBLISHED_ARTIFACTS if spec.marker is not None)
    if len(plugins) != 1:
        raise ValueError(f"Expected exactly 1 Gradle plugin artifact, found {len(plugins)}")
    return plugins[0]


def local_publish_tasks_by_build() -> dict[str, tuple[str, ...]]:
    """Group local publication tasks in dependency order for the two independent builds."""
    groups: dict[str, list[str]] = {}
    for spec in ALL_ARTIFACTS:
        groups.setdefault(spec.build_dir, []).append(spec.publish_local_task)
    return {build: tuple(tasks) for build, tasks in groups.items()}


def module_names() -> tuple[str, ...]:
    return tuple(spec.module for spec in ALL_ARTIFACTS)


def product_names() -> dict[str, str]:
    return {spec.module: spec.product_name for spec in ALL_ARTIFACTS}


def packaging_rules_by_suffix() -> dict[str, tuple[str, str, tuple[str | None, str]]]:
    rules: dict[str, tuple[str, str, tuple[str | None, str]]] = {}
    for spec in ALL_ARTIFACTS:
        rule = (spec.runtime_classpath, spec.purl_type_suffix, (None, spec.packaging))
        existing = rules.get(spec.primary_suffix)
        if existing is not None and existing != rule:
            raise ValueError(
                f"Conflicting packaging rules for suffix {spec.primary_suffix!r}: {existing} vs {rule}"
            )
        rules[spec.primary_suffix] = rule
    return rules


def stage_cleanup_globs() -> tuple[str, ...]:
    globs: list[str] = []
    seen: set[str] = set()
    for spec in ALL_ARTIFACTS:
        for glob in spec.cleanup_globs:
            if glob not in seen:
                seen.add(glob)
                globs.append(glob)
    return tuple(globs)


def stage_rows(repo_dir: Path, version: str) -> tuple[tuple[str, ...], ...]:
    _require_token("version", version)
    rows: list[tuple[str, ...]] = []
    for spec in ALL_ARTIFACTS:
        source_prefix = str(spec.staged_prefix(repo_dir, version))
        marker_pom = (
            str(spec.marker.staged_pom_path(repo_dir, version))
            if spec.marker is not None
            else NO_MARKER_SENTINEL
        )
        rows.append(
            (
                spec.module,
                spec.artifact_id,
                spec.primary_suffix,
                ",".join(spec.all_suffixes),
                source_prefix,
                spec.lockfile_relpath or NO_MARKER_SENTINEL,
                spec.components_sbom_filename,
                marker_pom,
            )
        )
    return tuple(rows)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument(
        "--publish-local-tasks",
        action="store_true",
        help="Print each build directory and local publication task as a tab-separated pair",
    )
    mode.add_argument(
        "--cleanup-globs",
        action="store_true",
        help="Print release-inputs cleanup filename globs, one per line",
    )
    mode.add_argument(
        "--stage-rows",
        action="store_true",
        help="Print tab-separated staging rows for --repo and --version",
    )
    parser.add_argument("--repo", type=Path, help="Staged Maven repository directory")
    parser.add_argument("--version", help="Release VERSION_NAME")
    args = parser.parse_args(argv)

    if args.publish_local_tasks:
        for spec in ALL_ARTIFACTS:
            print(f"{spec.build_dir}\t{spec.publish_local_task}")
        return 0
    if args.cleanup_globs:
        for glob in stage_cleanup_globs():
            print(glob)
        return 0
    if args.repo is None or not args.version:
        parser.error("--stage-rows requires both --repo and --version")
    for row in stage_rows(args.repo, args.version):
        print("\t".join(row))
    return 0
