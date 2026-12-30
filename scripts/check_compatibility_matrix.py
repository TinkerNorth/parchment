# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Verify docs/COMPATIBILITY_MATRIX.md against repository build scripts and catalogs."""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
import dataclasses
import importlib.util
import json
from pathlib import Path
import re
import sys
import tomllib
from types import MappingProxyType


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

from parchment_verify.manifest import BOM_CONSTRAINT_ARTIFACTS  # noqa: E402
from parchment_verify.source_lex import strip_kotlin_comments as _strip_kotlin_comments  # noqa: E402


DEFAULT_MATRIX_RELPATH = Path("docs/COMPATIBILITY_MATRIX.md")

PUBLISHED_ARTIFACTS: tuple[str, ...] = (
    "parchment",
    "parchment-recyclerview",
    "parchment-adpf",
    "parchment-layout-compiler",
)

SOURCE_STAGED_ARTIFACTS: tuple[str, ...] = (
    "parchment-coroutines",
    "parchment-compose",
    "parchment-compose-native",
    "parchment-bom",
)

EXPECTED_ARTIFACTS: tuple[str, ...] = PUBLISHED_ARTIFACTS + SOURCE_STAGED_ARTIFACTS

REQUIRED_TOOLCHAIN_KEYS: tuple[str, ...] = (
    "stableVersion",
    "gradle",
    "agp",
    "javaTarget",
    "kotlin",
    "coroutinesStdlib",
    "coroutines",
    "composeBom",
    "adpfNdk",
)

UNRELEASED_COORD_PATTERN = re.compile(
    r"mobi\.parchment:(parchment-coroutines|parchment-compose|parchment-compose-native|parchment-bom):[0-9A-Za-z._+-]+"
)


@dataclasses.dataclass(frozen=True)
class ArtifactBuildTruth:
    """Ground-truth compatibility properties parsed from module build scripts."""

    artifact: str
    min_sdk: str
    compile_sdk: str
    java_target: str
    published: bool
    kotlin_language_version: str | None = None
    adpf_abis: tuple[str, ...] = ()


@dataclasses.dataclass(frozen=True)
class RepoBuildTruth:
    """Aggregated compatibility ground truth parsed from repository build files."""

    toolchain: Mapping[str, str]
    artifacts: Mapping[str, ArtifactBuildTruth]
    recyclerview_version: str
    poolingcontainer_version: str


@dataclasses.dataclass(frozen=True)
class MatrixArtifactRow:
    """Single row parsed from the Artifact compatibility table in COMPATIBILITY_MATRIX.md."""

    artifact: str
    module: str
    distribution: str
    min_sdk: str
    compile_sdk: str
    java_target: str
    kotlin_floor: str
    runtime_deps: str
    native_alignment: str


@dataclasses.dataclass(frozen=True)
class ParsedMatrixDocument:
    """Parsed tables and raw text of docs/COMPATIBILITY_MATRIX.md."""

    toolchain: Mapping[str, str]
    artifacts: Mapping[str, MatrixArtifactRow]
    raw_text: str


def _clean_cell(cell: str) -> str:
    text = cell.strip()
    if len(text) >= 2 and text.startswith("`") and text.endswith("`") and "`" not in text[1:-1]:
        return text[1:-1].strip()
    return text


def _split_markdown_row(line: str) -> list[str]:
    stripped = line.strip()
    if stripped.startswith("|"):
        stripped = stripped[1:]
    if stripped.endswith("|"):
        stripped = stripped[:-1]
    return [part.strip() for part in stripped.split("|")]


def _is_separator_row(cells: Sequence[str]) -> bool:
    return bool(cells) and all(bool(re.fullmatch(r":?-{3,}:?", c)) for c in cells)


def _extract_section_table(lines: Sequence[str], heading: str) -> list[list[str]]:
    in_section = False
    table_lines: list[str] = []
    for line in lines:
        stripped = line.strip()
        if stripped == heading:
            in_section = True
            continue
        if in_section:
            if stripped.startswith("## "):
                break
            if stripped.startswith("|") and stripped.endswith("|"):
                table_lines.append(stripped)
            elif table_lines:
                break
    if len(table_lines) < 3:
        raise ValueError(f"Missing or incomplete Markdown table under {heading!r}")
    header = _split_markdown_row(table_lines[0])
    separator = _split_markdown_row(table_lines[1])
    if len(header) != len(separator) or not _is_separator_row(separator):
        raise ValueError(f"Malformed Markdown table separator under {heading!r}")
    rows: list[list[str]] = []
    for raw in table_lines[2:]:
        cells = _split_markdown_row(raw)
        if len(cells) != len(header):
            raise ValueError(
                f"Expected {len(header)} columns under {heading!r}, got {len(cells)} in row: {raw}"
            )
        rows.append(cells)
    return rows


def parse_matrix_document(matrix_path: Path) -> ParsedMatrixDocument:
    """Parse toolchain and artifact compatibility tables from COMPATIBILITY_MATRIX.md."""
    raw_text = matrix_path.read_text(encoding="utf-8")
    lines = raw_text.splitlines()

    toolchain: dict[str, str] = {}
    for row in _extract_section_table(lines, "## Shared build toolchain"):
        if len(row) != 3:
            raise ValueError(f"Expected 3 columns in Shared build toolchain row: {row}")
        key = _clean_cell(row[0])
        value = _clean_cell(row[1])
        if key in toolchain:
            raise ValueError(f"Duplicate toolchain key {key!r} in {matrix_path.name}")
        toolchain[key] = value

    artifacts: dict[str, MatrixArtifactRow] = {}
    for row in _extract_section_table(lines, "## Artifact compatibility table"):
        if len(row) != 9:
            raise ValueError(f"Expected 9 columns in Artifact compatibility row: {row}")
        name = _clean_cell(row[0])
        if name in artifacts:
            raise ValueError(f"Duplicate artifact row {name!r} in {matrix_path.name}")
        artifacts[name] = MatrixArtifactRow(
            artifact=name,
            module=_clean_cell(row[1]),
            distribution=row[2].strip(),
            min_sdk=_clean_cell(row[3]),
            compile_sdk=_clean_cell(row[4]),
            java_target=_clean_cell(row[5]),
            kotlin_floor=row[6].strip(),
            runtime_deps=row[7].strip(),
            native_alignment=row[8].strip(),
        )

    return ParsedMatrixDocument(
        toolchain=MappingProxyType(toolchain),
        artifacts=MappingProxyType(artifacts),
        raw_text=raw_text,
    )


def _read_build_file(repo_root: Path, candidates: Sequence[str]) -> str:
    for rel in candidates:
        path = repo_root / rel
        if path.is_file():
            return _strip_kotlin_comments(path.read_text(encoding="utf-8"))
    raise FileNotFoundError(f"Missing build file; tried: {', '.join(candidates)}")


def _read_optional_source(repo_root: Path, rel: str) -> str:
    path = repo_root / rel
    if path.is_file():
        return _strip_kotlin_comments(path.read_text(encoding="utf-8"))
    return ""


def _effective_build_sources(repo_root: Path, build_text: str) -> tuple[str, ...]:
    """Return module build text followed by any applied build-logic convention plugin sources."""
    sources = [build_text]
    if 'id("parchment.compose-library")' in build_text:
        plugin_src = _read_optional_source(
            repo_root,
            "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentKotlinAndroidPlugin.kt",
        )
        if plugin_src:
            sources.append(plugin_src)
        base_src = _read_optional_source(
            repo_root,
            "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentAndroidLibraryPlugin.kt",
        )
        if base_src:
            sources.append(base_src)
    elif 'id("parchment.kotlin-android")' in build_text or 'id("parchment.android-library")' in build_text:
        if 'id("parchment.android-library")' in build_text:
            base_src = _read_optional_source(
                repo_root,
                "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentAndroidLibraryPlugin.kt",
            )
            if base_src:
                sources.append(base_src)
        if 'id("parchment.kotlin-android")' in build_text:
            kotlin_src = _read_optional_source(
                repo_root,
                "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentKotlinAndroidPlugin.kt",
            )
            if kotlin_src:
                sources.append(kotlin_src)
    return tuple(sources)


def _parse_compile_sdk(build_sources: Sequence[str], shared_compile_sdk: str) -> str:
    for build_text in build_sources:
        release_block = re.search(
            r"compileSdk\s*\{\s*version\s*=\s*release\(\s*(\d+)\s*\)\s*\{\s*minorApiLevel\s*=\s*(\d+)\s*\}\s*\}",
            build_text,
            re.DOTALL,
        )
        if release_block:
            return f"{release_block.group(1)}.{release_block.group(2)}"
        if re.search(
            r'(?:compileSdk\s*=\s*(?:libs|shared)\.versions\.compileSdk\b|libs\.findVersion\(\s*"compileSdk"\s*\))',
            build_text,
            re.DOTALL,
        ):
            return shared_compile_sdk
        literal = re.search(r"compileSdk\s*=\s*(\d+)\b", build_text)
        if literal:
            return literal.group(1)
    raise ValueError("Unable to determine compileSdk from build.gradle.kts")


def _parse_min_sdk(build_sources: Sequence[str], shared_min_sdk: str) -> str:
    for build_text in build_sources:
        if re.search(
            r'(?:minSdk\s*=\s*(?:libs|shared)\.versions\.minSdk\b|libs\.findVersion\(\s*"minSdk"\s*\))',
            build_text,
            re.DOTALL,
        ):
            return shared_min_sdk
        literal = re.search(r"minSdk\s*=\s*(\d+)\b", build_text)
        if literal:
            return literal.group(1)
    raise ValueError("Unable to determine minSdk from build.gradle.kts")


def _parse_java_target(build_sources: Sequence[str], shared_java: str) -> str:
    for build_text in build_sources:
        if re.search(
            r'(?:JavaVersion\.toVersion\(\s*(?:libs|shared)\.versions\.java\b|libs\.findVersion\(\s*"java"\s*\))',
            build_text,
        ):
            return shared_java
        if re.search(r"JavaLanguageVersion\.of\(\s*(?:libs|shared)\.versions\.java\b", build_text):
            return shared_java
        if re.search(r"options\.release\.set\(\s*(?:libs|shared)\.versions\.java\b", build_text):
            return shared_java
        jvm_target = re.search(r"JvmTarget\.JVM_(\d+)\b", build_text)
        java_ver = re.search(r"JavaVersion\.VERSION_(\d+)\b", build_text)
        if jvm_target and java_ver and jvm_target.group(1) != java_ver.group(1):
            raise ValueError(
                f"Conflicting Java target in build script: JVM_{jvm_target.group(1)} vs VERSION_{java_ver.group(1)}"
            )
        if jvm_target:
            return jvm_target.group(1)
        if java_ver:
            return java_ver.group(1)
        lang_literal = re.search(r"JavaLanguageVersion\.of\(\s*(\d+)\s*\)", build_text)
        if lang_literal:
            return lang_literal.group(1)
    raise ValueError("Unable to determine Java bytecode target from build.gradle.kts")


def _parse_kotlin_language_version(build_text: str) -> str | None:
    match = re.search(r"KotlinVersion\.KOTLIN_(\d+)_(\d+)\b", build_text)
    if match:
        return f"{match.group(1)}.{match.group(2)}"
    return None


def _parse_adpf_native_policy(adpf_build: str) -> tuple[str, tuple[str, ...]]:
    cmake_match = re.search(
        r'externalNativeBuild\s*\{\s*cmake\s*\{[^}]*version\s*=\s*"([^"]+)"',
        adpf_build,
        re.DOTALL,
    )
    if not cmake_match:
        raise ValueError("Unable to determine CMake version in adpf/build.gradle.kts")
    cmake_ver = cmake_match.group(1)

    stl_match = re.search(r'"-DANDROID_STL=([^"]+)"', adpf_build)
    page_match = re.search(r'"-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=([^"]+)"', adpf_build)
    if not stl_match or not page_match:
        raise ValueError("Missing ANDROID_STL or ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES in adpf/build.gradle.kts")

    abi_match = re.search(r"abiFilters\s*\+=\s*listOf\(([^)]+)\)", adpf_build, re.DOTALL)
    if not abi_match:
        raise ValueError("Missing ndk.abiFilters in adpf/build.gradle.kts")
    abis = tuple(re.findall(r'"([^"]+)"', abi_match.group(1)))

    hardcoded_ndk = re.search(r'^\s*ndkVersion\s*=\s*"([^"]+)"', adpf_build, re.MULTILINE)
    if hardcoded_ndk:
        ndk_clause = f"pinned NDK {hardcoded_ndk.group(1)}"
    elif (
        "parchmentNdkVersion" in adpf_build
        and "ANDROID_NDK_LATEST_HOME" in adpf_build
        and "ANDROID_NDK_HOME" in adpf_build
    ):
        ndk_clause = (
            "dynamic NDK via parchmentNdkVersion / ANDROID_NDK_LATEST_HOME / ANDROID_NDK_HOME"
        )
    else:
        raise ValueError("Unable to determine NDK resolution policy in adpf/build.gradle.kts")

    summary = (
        f"CMake {cmake_ver} (ANDROID_STL={stl_match.group(1)}, "
        f"ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES={page_match.group(1)}; {ndk_clause})"
    )
    return summary, abis


def _parse_gradle_wrapper_version(wrapper_path: Path) -> str:
    text = wrapper_path.read_text(encoding="utf-8")
    match = re.search(r"gradle-([0-9]+(?:\.[0-9]+)+)-(?:bin|all)\.zip", text)
    if not match:
        raise ValueError(f"Unable to parse Gradle version from {wrapper_path}")
    return match.group(1)


def extract_repo_truth(repo_root: Path) -> RepoBuildTruth:
    """Extract ground-truth SDK, toolchain, and artifact metadata from the repository."""
    root_toml = tomllib.loads((repo_root / "gradle/libs.versions.toml").read_text(encoding="utf-8"))
    root_versions = root_toml["versions"]
    versions_json = json.loads((repo_root / "website/versions.json").read_text(encoding="utf-8"))

    stable_version = str(versions_json["stable"]["version"])
    gradle_version = _parse_gradle_wrapper_version(
        repo_root / "gradle/wrapper/gradle-wrapper.properties"
    )
    shared_compile_sdk = str(root_versions["compileSdk"])
    shared_min_sdk = str(root_versions["minSdk"])
    shared_java = str(root_versions["java"])

    library_build = _read_build_file(repo_root, ("library/build.gradle.kts",))
    rv_build = _read_build_file(repo_root, ("recyclerview/build.gradle.kts",))
    adpf_build = _read_build_file(repo_root, ("adpf/build.gradle.kts",))
    lc_build = _read_build_file(repo_root, ("layout-compiler/build.gradle.kts",))
    coroutines_build = _read_build_file(
        repo_root, ("coroutines/build.gradle.kts", "examples/compose/coroutines/build.gradle.kts")
    )
    compose_build = _read_build_file(
        repo_root, ("compose/build.gradle.kts", "examples/compose/compose/build.gradle.kts")
    )
    compose_native_build = _read_build_file(
        repo_root, ("compose-native/build.gradle.kts",)
    )
    _read_build_file(repo_root, ("bom/build.gradle.kts",))

    library_sources = _effective_build_sources(repo_root, library_build)
    rv_sources = _effective_build_sources(repo_root, rv_build)
    adpf_sources = _effective_build_sources(repo_root, adpf_build)
    lc_sources = _effective_build_sources(repo_root, lc_build)
    coroutines_sources = _effective_build_sources(repo_root, coroutines_build)
    compose_sources = _effective_build_sources(repo_root, compose_build)
    compose_native_sources = _effective_build_sources(repo_root, compose_native_build)

    adpf_ndk_summary, adpf_abis = _parse_adpf_native_policy(adpf_build)

    toolchain = MappingProxyType(
        {
            "stableVersion": stable_version,
            "gradle": gradle_version,
            "agp": str(root_versions["agp"]),
            "javaTarget": shared_java,
            "kotlin": str(root_versions["kotlin"]),
            "coroutinesStdlib": str(root_versions["coroutinesStdlib"]),
            "coroutines": str(root_versions["coroutines"]),
            "composeBom": str(root_versions["composeBom"]),
            "adpfNdk": adpf_ndk_summary,
        }
    )

    artifacts = MappingProxyType(
        {
            "parchment": ArtifactBuildTruth(
                artifact="parchment",
                min_sdk=_parse_min_sdk(library_sources, shared_min_sdk),
                compile_sdk=_parse_compile_sdk(library_sources, shared_compile_sdk),
                java_target=_parse_java_target(library_sources, shared_java),
                published=True,
            ),
            "parchment-recyclerview": ArtifactBuildTruth(
                artifact="parchment-recyclerview",
                min_sdk=_parse_min_sdk(rv_sources, shared_min_sdk),
                compile_sdk=_parse_compile_sdk(rv_sources, shared_compile_sdk),
                java_target=_parse_java_target(rv_sources, shared_java),
                published=True,
            ),
            "parchment-adpf": ArtifactBuildTruth(
                artifact="parchment-adpf",
                min_sdk=_parse_min_sdk(adpf_sources, shared_min_sdk),
                compile_sdk=_parse_compile_sdk(adpf_sources, shared_compile_sdk),
                java_target=_parse_java_target(adpf_sources, shared_java),
                published=True,
                adpf_abis=adpf_abis,
            ),
            "parchment-layout-compiler": ArtifactBuildTruth(
                artifact="parchment-layout-compiler",
                min_sdk="N/A",
                compile_sdk="N/A",
                java_target=_parse_java_target(lc_sources, shared_java),
                published=True,
            ),
            "parchment-coroutines": ArtifactBuildTruth(
                artifact="parchment-coroutines",
                min_sdk=_parse_min_sdk(coroutines_sources, shared_min_sdk),
                compile_sdk=_parse_compile_sdk(coroutines_sources, shared_compile_sdk),
                java_target=_parse_java_target(coroutines_sources, shared_java),
                published=False,
                kotlin_language_version=_parse_kotlin_language_version(coroutines_build),
            ),
            "parchment-compose": ArtifactBuildTruth(
                artifact="parchment-compose",
                min_sdk=_parse_min_sdk(compose_sources, shared_min_sdk),
                compile_sdk=_parse_compile_sdk(compose_sources, shared_compile_sdk),
                java_target=_parse_java_target(compose_sources, shared_java),
                published=False,
            ),
            "parchment-compose-native": ArtifactBuildTruth(
                artifact="parchment-compose-native",
                min_sdk=_parse_min_sdk(compose_native_sources, shared_min_sdk),
                compile_sdk=_parse_compile_sdk(compose_native_sources, shared_compile_sdk),
                java_target=_parse_java_target(compose_native_sources, shared_java),
                published=False,
            ),
            "parchment-bom": ArtifactBuildTruth(
                artifact="parchment-bom",
                min_sdk="N/A",
                compile_sdk="N/A",
                java_target="N/A",
                published=False,
            ),
        }
    )

    pooling_version = str(root_versions.get("poolingContainer", root_versions.get("poolingcontainer")))

    return RepoBuildTruth(
        toolchain=toolchain,
        artifacts=artifacts,
        recyclerview_version=str(root_versions["recyclerview"]),
        poolingcontainer_version=pooling_version,
    )


def check_compatibility_matrix(
    repo_root: Path,
    matrix_path: Path | None = None,
) -> tuple[str, ...]:
    """Compare docs/COMPATIBILITY_MATRIX.md against repo build files and return mismatches."""
    doc_path = matrix_path if matrix_path is not None else (repo_root / DEFAULT_MATRIX_RELPATH)
    truth = extract_repo_truth(repo_root)
    parsed = parse_matrix_document(doc_path)
    mismatches: list[str] = []

    # 1. Toolchain table exact checks.
    for key in REQUIRED_TOOLCHAIN_KEYS:
        expected = truth.toolchain[key]
        actual = parsed.toolchain.get(key)
        if actual is None:
            mismatches.append(f"Toolchain key '{key}': Missing from {doc_path.name} (expected {expected!r})")
        elif actual != expected:
            mismatches.append(
                f"Toolchain key '{key}': doc has {actual!r}, build files have {expected!r}"
            )
    extra_keys = sorted(set(parsed.toolchain) - set(REQUIRED_TOOLCHAIN_KEYS))
    if extra_keys:
        mismatches.append(f"Unexpected toolchain keys in {doc_path.name}: {extra_keys}")

    # 2. Artifact rows presence & exact field checks.
    for name in EXPECTED_ARTIFACTS:
        expected_art = truth.artifacts[name]
        row = parsed.artifacts.get(name)
        if row is None:
            mismatches.append(f"Artifact '{name}': Missing row from {doc_path.name}")
            continue
        if row.min_sdk != expected_art.min_sdk:
            mismatches.append(
                f"Artifact '{name}' minSdk: doc has {row.min_sdk!r}, build has {expected_art.min_sdk!r}"
            )
        if row.compile_sdk != expected_art.compile_sdk:
            mismatches.append(
                f"Artifact '{name}' compileSdk: doc has {row.compile_sdk!r}, build has {expected_art.compile_sdk!r}"
            )
        if row.java_target != expected_art.java_target:
            mismatches.append(
                f"Artifact '{name}' javaTarget: doc has {row.java_target!r}, build has {expected_art.java_target!r}"
            )

        stable_ver = truth.toolchain["stableVersion"]
        if expected_art.published:
            if "Maven Central" not in row.distribution or f"`{stable_ver}`" not in row.distribution:
                mismatches.append(
                    f"Artifact '{name}' distribution: expected Maven Central (`{stable_ver}`), got {row.distribution!r}"
                )
        else:
            dist_lower = row.distribution.lower()
            if "source-staged" not in dist_lower or "not on maven central" not in dist_lower:
                mismatches.append(
                    f"Artifact '{name}' distribution: unreleased companion must state "
                    f"'Source-staged' and 'not on Maven Central', got {row.distribution!r}"
                )

    extra_artifacts = sorted(set(parsed.artifacts) - set(EXPECTED_ARTIFACTS))
    if extra_artifacts:
        mismatches.append(f"Unexpected artifact rows in {doc_path.name}: {extra_artifacts}")

    # 3. Artifact-specific dependency, Kotlin, and native cross-checks.
    rv_row = parsed.artifacts.get("parchment-recyclerview")
    if rv_row is not None:
        expected_rv = f"androidx.recyclerview:recyclerview:{truth.recyclerview_version}"
        expected_pool = f"androidx.customview:customview-poolingcontainer:{truth.poolingcontainer_version}"
        if expected_rv not in rv_row.runtime_deps:
            mismatches.append(
                f"Artifact 'parchment-recyclerview' runtime_deps missing {expected_rv!r}"
            )
        if expected_pool not in rv_row.runtime_deps:
            mismatches.append(
                f"Artifact 'parchment-recyclerview' runtime_deps missing {expected_pool!r}"
            )

    lc_row = parsed.artifacts.get("parchment-layout-compiler")
    if lc_row is not None:
        if f"AGP `{truth.toolchain['agp']}`" not in lc_row.runtime_deps:
            mismatches.append(
                f"Artifact 'parchment-layout-compiler' runtime_deps must reference AGP `{truth.toolchain['agp']}`"
            )

    adpf_row = parsed.artifacts.get("parchment-adpf")
    if adpf_row is not None:
        for abi in truth.artifacts["parchment-adpf"].adpf_abis:
            if abi not in adpf_row.native_alignment:
                mismatches.append(
                    f"Artifact 'parchment-adpf' native_alignment missing ABI {abi!r}"
                )
        if "ANDROID_STL=none" not in adpf_row.native_alignment or "16 KB" not in adpf_row.native_alignment:
            mismatches.append(
                "Artifact 'parchment-adpf' native_alignment must document ANDROID_STL=none and 16 KB alignment"
            )

    coro_row = parsed.artifacts.get("parchment-coroutines")
    if coro_row is not None:
        lang = truth.artifacts["parchment-coroutines"].kotlin_language_version
        if lang is not None and f"Kotlin `{lang}`" not in coro_row.kotlin_floor:
            mismatches.append(
                f"Artifact 'parchment-coroutines' kotlin_floor must reference Kotlin `{lang}`"
            )
        for label, needle in (
            ("coroutinesStdlib", f"kotlin-stdlib:{truth.toolchain['coroutinesStdlib']}"),
            ("kotlin", f"Kotlin `{truth.toolchain['kotlin']}`"),
        ):
            if needle not in coro_row.kotlin_floor:
                mismatches.append(
                    f"Artifact 'parchment-coroutines' kotlin_floor missing {label} ({needle!r})"
                )
        for dep in (
            f"kotlin-stdlib:{truth.toolchain['coroutinesStdlib']}",
            f"kotlinx-coroutines-core:{truth.toolchain['coroutines']}",
            f"kotlinx-coroutines-android:{truth.toolchain['coroutines']}",
        ):
            if dep not in coro_row.runtime_deps:
                mismatches.append(
                    f"Artifact 'parchment-coroutines' runtime_deps missing {dep!r}"
                )

    compose_row = parsed.artifacts.get("parchment-compose")
    if compose_row is not None:
        if f"Kotlin `{truth.toolchain['kotlin']}`" not in compose_row.kotlin_floor:
            mismatches.append(
                f"Artifact 'parchment-compose' kotlin_floor must reference Kotlin `{truth.toolchain['kotlin']}`"
            )
        if f"Compose BOM `{truth.toolchain['composeBom']}`" not in compose_row.kotlin_floor:
            mismatches.append(
                f"Artifact 'parchment-compose' kotlin_floor must reference Compose BOM `{truth.toolchain['composeBom']}`"
            )
        if f"Compose BOM `{truth.toolchain['composeBom']}`" not in compose_row.runtime_deps:
            mismatches.append(
                f"Artifact 'parchment-compose' runtime_deps must reference Compose BOM `{truth.toolchain['composeBom']}`"
            )

    compose_native_row = parsed.artifacts.get("parchment-compose-native")
    if compose_native_row is not None:
        if f"Kotlin `{truth.toolchain['kotlin']}`" not in compose_native_row.kotlin_floor:
            mismatches.append(
                f"Artifact 'parchment-compose-native' kotlin_floor must reference Kotlin `{truth.toolchain['kotlin']}`"
            )
        if f"Compose BOM `{truth.toolchain['composeBom']}`" not in compose_native_row.kotlin_floor:
            mismatches.append(
                f"Artifact 'parchment-compose-native' kotlin_floor must reference Compose BOM `{truth.toolchain['composeBom']}`"
            )
        if f"Compose BOM `{truth.toolchain['composeBom']}`" not in compose_native_row.runtime_deps:
            mismatches.append(
                f"Artifact 'parchment-compose-native' runtime_deps must reference Compose BOM `{truth.toolchain['composeBom']}`"
            )

    bom_row = parsed.artifacts.get("parchment-bom")
    if bom_row is not None:
        if "java-platform" not in bom_row.kotlin_floor.lower():
            mismatches.append(
                "Artifact 'parchment-bom' kotlin_floor must document Gradle java-platform"
            )
        aligned = re.findall(r"`(parchment[\w-]*)`", bom_row.runtime_deps)
        if sorted(aligned) != sorted(BOM_CONSTRAINT_ARTIFACTS):
            mismatches.append(
                f"Artifact 'parchment-bom' runtime_deps lists {aligned}, "
                f"expected exactly {list(BOM_CONSTRAINT_ARTIFACTS)}"
            )

    # 4. Whole-document anti-fabrication check for unreleased Maven coordinates.
    for match in UNRELEASED_COORD_PATTERN.finditer(parsed.raw_text):
        mismatches.append(
            f"Fabricated Maven coordinate for unreleased artifact in {doc_path.name}: {match.group(0)!r}"
        )

    return tuple(mismatches)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="Repository root directory",
    )
    parser.add_argument(
        "--matrix",
        type=Path,
        default=None,
        help="Path to COMPATIBILITY_MATRIX.md (defaults to <repo>/docs/COMPATIBILITY_MATRIX.md)",
    )
    args = parser.parse_args(argv)
    try:
        mismatches = check_compatibility_matrix(args.repo, args.matrix)
    except (OSError, ValueError, KeyError, json.JSONDecodeError, tomllib.TOMLDecodeError) as error:
        print(f"Compatibility matrix check error: {error}", file=sys.stderr)
        return 1

    if mismatches:
        print("Compatibility matrix drift detected:", file=sys.stderr)
        for item in mismatches:
            print(f"  - {item}", file=sys.stderr)
        return 1

    print(
        f"Verified docs/COMPATIBILITY_MATRIX.md ({len(EXPECTED_ARTIFACTS)} artifacts, "
        f"{len(REQUIRED_TOOLCHAIN_KEYS)} toolchain pins)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
