# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Gradle version-catalog (`gradle/libs.versions.toml`) dead-entry checks."""

from __future__ import annotations

import os
from pathlib import Path
import re
import tomllib

from parchment_verify.source_lex import (
    strip_comments_and_strings,
    strip_kotlin_comments,
)


CATALOG_SKIP_DIRS = frozenset({".git", "work", "planning", "build", ".gradle", "node_modules", "website"})
CATALOG_LIBS_CHAIN_RE = re.compile(r"(?<![A-Za-z0-9_.])libs((?:\s*\.\s*[A-Za-z_][A-Za-z0-9_]*)+)")
CATALOG_SEGMENT_RE = re.compile(r"\.\s*([A-Za-z_][A-Za-z0-9_]*)")
CATALOG_FIND_VERSION_RE = re.compile(r'\bfindVersion\s*\(\s*"([^"]+)"\s*\)')
CATALOG_FIND_LIBRARY_RE = re.compile(r'\bfindLibrary\s*\(\s*"([^"]+)"\s*\)')
CATALOG_FIND_PLUGIN_RE = re.compile(r'\bfindPlugin\s*\(\s*"([^"]+)"\s*\)')
CATALOG_FIND_BUNDLE_RE = re.compile(r'\bfindBundle\s*\(\s*"([^"]+)"\s*\)')
CATALOG_ACCESSOR_PROPERTIES = frozenset(
    {"version", "pluginId", "group", "name", "module", "orNull", "isPresent", "versionConstraint"}
)


def _catalog_alias_segments(alias):
    return tuple(part for part in re.split(r"[-_.]", alias) if part)


def _match_catalog_chain(seg_pairs, table):
    first_call_idx = len(seg_pairs)
    for idx, (_, is_call) in enumerate(seg_pairs):
        if is_call:
            first_call_idx = idx
            break
    non_call = tuple(name for name, _ in seg_pairs[:first_call_idx])
    for length in range(len(non_call), 0, -1):
        prefix = non_call[:length]
        if prefix in table:
            if length == len(non_call) or non_call[length] in CATALOG_ACCESSOR_PROPERTIES:
                return table[prefix]
            return None
    return None


def collect_gradle_catalog_sources(root):
    root_path = Path(root)
    sources = {}
    for dirpath, dirnames, filenames in os.walk(root_path):
        dirnames[:] = sorted(name for name in dirnames if name not in CATALOG_SKIP_DIRS)
        rel_dir = Path(dirpath).relative_to(root_path)
        in_build_logic = bool(rel_dir.parts) and rel_dir.parts[0] == "build-logic"
        for filename in sorted(filenames):
            if filename.endswith(".gradle.kts") or (in_build_logic and filename.endswith(".kt")):
                file_path = Path(dirpath) / filename
                rel_path = file_path.relative_to(root_path).as_posix()
                sources[rel_path] = file_path.read_text(encoding="utf-8")
    return sources


def check_catalog_usage(catalog_text, sources):
    catalog = tomllib.loads(catalog_text)
    versions = catalog.get("versions", {})
    libraries = catalog.get("libraries", {})
    plugins = catalog.get("plugins", {})
    bundles = catalog.get("bundles", {})

    version_by_seg = {_catalog_alias_segments(key): key for key in versions}
    library_by_seg = {_catalog_alias_segments(key): key for key in libraries}
    plugin_by_seg = {_catalog_alias_segments(key): key for key in plugins}
    bundle_by_seg = {_catalog_alias_segments(key): key for key in bundles}

    used_versions = set()
    used_libraries = set()
    used_plugins = set()
    used_bundles = set()

    for source in sources.values():
        uncommented = strip_kotlin_comments(source)
        for key in CATALOG_FIND_VERSION_RE.findall(uncommented):
            if key in versions:
                used_versions.add(key)
        for key in CATALOG_FIND_LIBRARY_RE.findall(uncommented):
            if key in libraries:
                used_libraries.add(key)
        for key in CATALOG_FIND_PLUGIN_RE.findall(uncommented):
            if key in plugins:
                used_plugins.add(key)
        for key in CATALOG_FIND_BUNDLE_RE.findall(uncommented):
            if key in bundles:
                used_bundles.add(key)

        code = strip_comments_and_strings(source, is_kotlin=True)
        for match in CATALOG_LIBS_CHAIN_RE.finditer(code):
            chain_start = match.start(1)
            seg_pairs = []
            for seg_match in CATALOG_SEGMENT_RE.finditer(match.group(1)):
                abs_end = chain_start + seg_match.end(1)
                cursor = abs_end
                while cursor < len(code) and code[cursor] in " \t":
                    cursor += 1
                is_call = cursor < len(code) and code[cursor] == "("
                seg_pairs.append((seg_match.group(1), is_call))
            if not seg_pairs:
                continue
            head = seg_pairs[0][0]
            if head == "plugins":
                hit = _match_catalog_chain(seg_pairs[1:], plugin_by_seg)
                if hit is not None:
                    used_plugins.add(hit)
            elif head == "versions":
                hit = _match_catalog_chain(seg_pairs[1:], version_by_seg)
                if hit is not None:
                    used_versions.add(hit)
            elif head == "bundles":
                hit = _match_catalog_chain(seg_pairs[1:], bundle_by_seg)
                if hit is not None:
                    used_bundles.add(hit)
            else:
                hit = _match_catalog_chain(seg_pairs, library_by_seg)
                if hit is not None:
                    used_libraries.add(hit)

    for bundle_key in used_bundles:
        bundle_items = bundles.get(bundle_key, ())
        if isinstance(bundle_items, list):
            for lib_alias in bundle_items:
                if lib_alias in libraries:
                    used_libraries.add(lib_alias)

    for table, used_keys in ((libraries, used_libraries), (plugins, used_plugins)):
        for key in used_keys:
            entry = table[key]
            if isinstance(entry, dict):
                version_spec = entry.get("version")
                if isinstance(version_spec, dict) and isinstance(version_spec.get("ref"), str):
                    ref = version_spec["ref"]
                    if ref in versions:
                        used_versions.add(ref)

    unused_sections = []
    for section, defined, used in (
        ("versions", versions, used_versions),
        ("libraries", libraries, used_libraries),
        ("plugins", plugins, used_plugins),
        ("bundles", bundles, used_bundles),
    ):
        missing = sorted(set(defined) - used)
        if missing:
            unused_sections.append(f"[{section}] {', '.join(missing)}")
    if unused_sections:
        raise ValueError(
            "gradle/libs.versions.toml contains unused entries with zero Gradle references: "
            + "; ".join(unused_sections)
        )


def check_version_catalog_usage(root):
    root_path = Path(root)
    catalog_text = (root_path / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    sources = collect_gradle_catalog_sources(root_path)
    if not sources:
        raise ValueError("No Gradle build scripts found when checking gradle/libs.versions.toml usage")
    check_catalog_usage(catalog_text, sources)
