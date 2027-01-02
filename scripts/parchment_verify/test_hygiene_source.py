# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Source-level test-hygiene scanners (rules 1-3, 5b, 6-12)."""

from __future__ import annotations

from collections import defaultdict
from collections.abc import Sequence
from dataclasses import dataclass
import hashlib
from pathlib import Path
import re

from parchment_verify.classfile import ParsedClass
from parchment_verify.source_lex import strip_comments_and_strings
from parchment_verify.test_hygiene_lex import (
    annotation_chains,
    extract_annotation_text,
    extract_method_body,
    normalize_test_body,
    parse_class_scopes,
    strip_comments_preserve_strings,
)

LOC_TARGET = 600
LOC_HARD_CAP = 800

# Flat legacy test package directories being retired to themed subpackages / source roots.
# Directories with 0 direct Java/Kotlin files are omitted from the ledger, locking them at 0.
FLAT_TEST_DIRECTORIES: tuple[str, ...] = (
    "library/src/test/java/mobi/parchment/widget/adapterview",
    "compose-native/src/test/java/mobi/parchment/compose/lazy",
)

_EXCLUDED_DIR_PARTS = frozenset({"build", ".git", "work", "planning", "website", ".gradle"})
_TEST_LAYERS = ("test", "androidTest", "phase14Test")

_JAVA_TEST_METHOD_RE = re.compile(
    r"\s*(?:(?:public|protected|private|final|static|synchronized)\s+)*void\s+([A-Za-z_$][\w$]*)\s*\("
)
_KOTLIN_TEST_METHOD_RE = re.compile(
    r"\s*(?:(?:public|protected|private|internal|final|open|override|suspend)\s+)*"
    r"fun\s+(?:`([^`\r\n]+)`|([A-Za-z_$][\w$]*))\s*\("
)
_TEST_ANN_NAMES = frozenset({"Test", "org.junit.Test", "org.junit.jupiter.api.Test"})
_IGNORE_ANN_NAMES = frozenset({"Ignore", "org.junit.Ignore", "Disabled", "org.junit.jupiter.api.Disabled"})
_RUN_WITH_ANN_NAMES = frozenset({"RunWith", "org.junit.runner.RunWith"})

_BANNED_FILENAME_RE = re.compile(
    r"(?:Hardening|Fixes|Misc|Utils2|Stage\d+|Phase\d+|A\d+[A-Z]|M3).*Tests?\.(?:java|kt)$"
)
_INLINE_DOUBLE_RE = re.compile(
    r"\bclass\s+(?:MyViewGroup|TestAdapter|Rows|Cards)\b"
    r"|\bextends\s+BaseAdapter\b"
    r"|:\s*(?:MeasureScope|Placeable|SaverScope)\b"
)
_SHARED_FIXTURE_SUFFIXES = (
    "Fixtures",
    "Fixture",
    "Harness",
    "Fakes",
    "Fake",
    "Stubs",
    "TestHost",
)
_SUPPRESS_RE = re.compile(r"@\s*(?:file:)?Suppress(?:Warnings)?\s*\(")
_REFLECTION_RE = re.compile(
    r"\b(?:getDeclaredField|getDeclaredMethod|getDeclaredConstructor|setAccessible)\s*\("
)
_JAVA_PRIVATE_CONST_RE = re.compile(
    r"\bprivate\s+(?:static\s+final|final\s+static)\s+"
    r"(?:boolean|byte|char|short|int|long|float|double|String)\s+([A-Za-z_$][\w$]*)\s*="
)
_KOTLIN_PRIVATE_CONST_RE = re.compile(r"\bprivate\s+const\s+val\s+([A-Za-z_$][\w$]*)\b")
_RUNNER_IMPORT_RE = re.compile(
    r"^\s*import\s+(?:org\.robolectric\.(?:RobolectricTestRunner|annotation\.Config)"
    r"|androidx\.test\.ext\.junit\.runners\.AndroidJUnit4)\s*;?\s*$",
    re.MULTILINE,
)
_RUNNER_OR_CONFIG_ANN_RE = re.compile(
    r"@\s*(?:(?:org\.junit\.runner\.)?RunWith|(?:org\.robolectric\.annotation\.)?Config)\s*\([^)]*\)"
)
_SOURCE_ANDROID_REF_RE = re.compile(
    r"\b(?:android\.|androidx\.(?!annotation\.|test\.ext\.junit\.runners\.AndroidJUnit4\b)"
    r"|org\.robolectric\.(?!RobolectricTestRunner\b|annotation\.Config\b)"
    r"|ComposeTestRule|createComposeRule|createAndroidComposeRule"
    r"|ApplicationProvider|InstrumentationRegistry|RuntimeEnvironment"
    r"|Shadows\.|ShadowLooper|ShadowSystemClock|Robolectric\.)"
)
_TRIVIAL_LOCAL_CALL_RE = re.compile(r"(?:[A-Za-z_$][\w$]*\s*\([^;{}]*\)\s*;?\s*){1,2}")


@dataclass(frozen=True)
class TestFileInfo:
    path: Path
    relpath: str
    module: str
    layer: str
    is_kotlin: bool


@dataclass(frozen=True)
class DiscoveredTestMethod:
    file: TestFileInfo
    class_name: str
    method_name: str
    body_digest: str
    is_trivial_delegation: bool
    is_ignored: bool


@dataclass(frozen=True)
class SourceHygieneFindings:
    scanned_files: int
    files_over_target_loc: int
    ignored_tests: tuple[str, ...]
    duplicate_test_bodies: tuple[str, ...]
    duplicate_test_names: tuple[str, ...]
    dead_constants: tuple[str, ...]
    oversized_test_files: dict[str, int]
    banned_test_filenames: tuple[str, ...]
    multiple_top_level_test_classes: tuple[str, ...]
    duplicated_inline_test_doubles: dict[str, int]
    unnecessary_android_runner: tuple[str, ...]
    unguarded_test_suppressions: dict[str, int]
    test_private_reflection: dict[str, int]
    flat_test_directories: dict[str, int]


def discover_test_files(repo_root: Path) -> tuple[TestFileInfo, ...]:
    """Find every Java/Kotlin file under */src/{test,androidTest,phase14Test} (including themed roots)."""
    results: list[TestFileInfo] = []
    for path in sorted(repo_root.rglob("*")):
        if path.suffix not in (".java", ".kt") or not path.is_file():
            continue
        rel = path.relative_to(repo_root)
        parts = rel.parts
        if any(part in _EXCLUDED_DIR_PARTS for part in parts) or "src" not in parts:
            continue
        src_idx = parts.index("src")
        if src_idx + 1 >= len(parts) or parts[src_idx + 1] not in _TEST_LAYERS:
            continue
        module = "/".join(parts[:src_idx]) if src_idx > 0 else "."
        results.append(
            TestFileInfo(
                path=path,
                relpath=rel.as_posix(),
                module=module,
                layer=parts[src_idx + 1],
                is_kotlin=(path.suffix == ".kt"),
            )
        )
    return tuple(results)


def scan_flat_test_directories(
    repo_root: Path,
    *,
    monitored_dirs: Sequence[str] = FLAT_TEST_DIRECTORIES,
) -> dict[str, int]:
    """Count direct Java/Kotlin test files left in monitored legacy flat test directories."""
    counts: dict[str, int] = {}
    for rel in monitored_dirs:
        directory = repo_root / rel
        if not directory.is_dir():
            continue
        direct = sum(1 for p in directory.iterdir() if p.is_file() and p.suffix in (".java", ".kt"))
        if direct > 0:
            counts[rel] = direct
    return dict(sorted(counts.items()))


def _has_justification_comment(lines: Sequence[str], line_idx: int) -> bool:
    if "//" in lines[line_idx] or "/*" in lines[line_idx]:
        return True
    prev_idx = line_idx - 1
    if prev_idx >= 0 and lines[prev_idx].strip():
        prev = lines[prev_idx].strip()
        return prev.startswith(("//", "/*", "*")) or prev.endswith("*/")
    return False


def scan_source_hygiene(
    repo_root: Path,
    *,
    test_files: Sequence[TestFileInfo] | None = None,
    test_classes: dict[str, ParsedClass] | None = None,
    touches_android: set[str] | frozenset[str] = frozenset(),
) -> SourceHygieneFindings:
    """Run all source-level hygiene checks (rules 1-3, 5b, 6-12)."""
    files = tuple(discover_test_files(repo_root) if test_files is None else test_files)
    tests_bc = test_classes or {}

    ignored_tests: list[str] = []
    discovered_methods: list[DiscoveredTestMethod] = []
    dead_constants: list[str] = []
    oversized: dict[str, int] = {}
    files_over_target = 0
    banned_names: list[str] = []
    multi_top_level: list[str] = []
    inline_doubles: dict[str, int] = {}
    unnecessary_runners: list[str] = []
    unguarded_suppressions: dict[str, int] = {}
    reflection_hits: dict[str, int] = {}

    for tf in files:
        raw_source = tf.path.read_text(encoding="utf-8")
        lines = raw_source.splitlines()
        loc = len(lines)
        if loc > LOC_HARD_CAP:
            oversized[tf.relpath] = loc
        elif loc > LOC_TARGET:
            files_over_target += 1

        if _BANNED_FILENAME_RE.search(tf.path.name):
            banned_names.append(tf.relpath)

        stripped = strip_comments_and_strings(raw_source, is_kotlin=tf.is_kotlin)
        no_comments = strip_comments_preserve_strings(raw_source, is_kotlin=tf.is_kotlin)
        chains = annotation_chains(stripped, is_kotlin=tf.is_kotlin)
        scopes = parse_class_scopes(stripped, chains, is_kotlin=tf.is_kotlin)

        if tf.path.stem.endswith(("Test", "Tests")):
            non_private_tops = [sc.name for sc in scopes if sc.is_top_level and "private" not in sc.modifiers]
            if len(non_private_tops) > 1:
                multi_top_level.append(f"{tf.relpath} ({', '.join(non_private_tops)})")

        if not tf.path.stem.endswith(_SHARED_FIXTURE_SUFFIXES):
            double_hits = len(_INLINE_DOUBLE_RE.findall(stripped))
            if double_hits > 0:
                inline_doubles[tf.relpath] = double_hits

        unguarded_count = sum(
            1
            for idx, s_line in enumerate(stripped.splitlines())
            if _SUPPRESS_RE.search(s_line) and not _has_justification_comment(lines, idx)
        )
        if unguarded_count > 0:
            unguarded_suppressions[tf.relpath] = unguarded_count

        refl_count = len(_REFLECTION_RE.findall(stripped))
        if refl_count > 0:
            reflection_hits[tf.relpath] = refl_count

        const_re = _KOTLIN_PRIVATE_CONST_RE if tf.is_kotlin else _JAVA_PRIVATE_CONST_RE
        search_text = no_comments if tf.is_kotlin else stripped
        for m in const_re.finditer(stripped):
            const_name = m.group(1)
            if const_name != "serialVersionUID" and len(re.findall(rf"\b{re.escape(const_name)}\b", search_text)) <= 1:
                dead_constants.append(f"const {tf.relpath}:{const_name}")

        for sc in scopes:
            if any(name in _IGNORE_ANN_NAMES for name, _ in sc.annotations):
                ignored_tests.append(f"{tf.relpath}:{sc.name}")

        method_re = _KOTLIN_TEST_METHOD_RE if tf.is_kotlin else _JAVA_TEST_METHOD_RE
        for chain_start, chain_end, anns in chains:
            ann_names = {name for name, _ in anns}
            if not (_TEST_ANN_NAMES & ann_names):
                continue
            enclosing_cands = [sc for sc in scopes if sc.body_start < chain_start < sc.body_end]
            enclosing = max(enclosing_cands, key=lambda sc: sc.body_start) if enclosing_cands else None
            cls_name = enclosing.name if enclosing is not None else tf.path.stem
            m_match = method_re.match(stripped, chain_end)
            if not m_match:
                continue
            method_name = m_match.group(1) or (m_match.group(2) if tf.is_kotlin else "")
            if not method_name:
                continue
            is_ignored = bool(_IGNORE_ANN_NAMES & ann_names) or (
                enclosing is not None and any(n in _IGNORE_ANN_NAMES for n, _ in enclosing.annotations)
            )
            if is_ignored:
                ignored_tests.append(f"{tf.relpath}:{cls_name}#{method_name}")
            raw_body = extract_method_body(no_comments, stripped, m_match.end() - 1, is_kotlin=tf.is_kotlin)
            ann_sig = extract_annotation_text(no_comments, stripped, chain_start, chain_end)
            digest = hashlib.sha256(f"{ann_sig}::{normalize_test_body(raw_body)}".encode()).hexdigest()[:16]
            discovered_methods.append(
                DiscoveredTestMethod(
                    file=tf,
                    class_name=cls_name,
                    method_name=method_name,
                    body_digest=digest,
                    is_trivial_delegation=bool(_TRIVIAL_LOCAL_CALL_RE.fullmatch(raw_body.strip())),
                    is_ignored=is_ignored,
                )
            )

        runner_args = [args or "" for _cs, _ce, anns in chains for name, args in anns if name in _RUN_WITH_ANN_NAMES]
        if any("RobolectricTestRunner" in r or "AndroidJUnit4" in r for r in runner_args):
            cleaned_src = _RUNNER_OR_CONFIG_ANN_RE.sub("", _RUNNER_IMPORT_RE.sub("", stripped))
            needs_android = bool(_SOURCE_ANDROID_REF_RE.search(cleaned_src))
            if not needs_android and tests_bc:
                pkg_match = re.search(r"^\s*package\s+([\w.]+)", stripped, re.MULTILINE)
                pkg_prefix = (pkg_match.group(1).replace(".", "/") + "/") if pkg_match else ""
                internal_name = f"{pkg_prefix}{tf.path.stem}"
                if internal_name in tests_bc:
                    needs_android = internal_name in touches_android
                else:
                    needs_android = any(
                        f"{pkg_prefix}{sc.name}" in tests_bc and f"{pkg_prefix}{sc.name}" in touches_android
                        for sc in scopes
                    )
            if not needs_android:
                unnecessary_runners.append(tf.relpath)

    body_groups: dict[tuple[str, str, str], list[DiscoveredTestMethod]] = defaultdict(list)
    by_mod_layer_name: dict[tuple[str, str, str], list[str]] = defaultdict(list)
    by_mod_name: dict[tuple[str, str], list[tuple[str, str]]] = defaultdict(list)
    for dm in discovered_methods:
        body_groups[(dm.file.module, dm.file.layer, dm.body_digest)].append(dm)
        by_mod_layer_name[(dm.file.module, dm.file.layer, dm.method_name)].append(dm.class_name)
        by_mod_name[(dm.file.module, dm.method_name)].append((dm.file.layer, dm.class_name))

    dup_bodies: list[str] = []
    for (mod, layer, _digest), members in sorted(body_groups.items()):
        if len(members) <= 1:
            continue
        if all(m.is_trivial_delegation for m in members):
            by_cls: dict[str, list[str]] = defaultdict(list)
            for m in members:
                by_cls[m.class_name].append(f"{m.class_name}#{m.method_name}")
            for cls_members in sorted(by_cls.values()):
                if len(cls_members) > 1:
                    dup_bodies.append(f"{mod}:{layer}:{' == '.join(sorted(cls_members))}")
        else:
            dup_bodies.append(f"{mod}:{layer}:{' == '.join(sorted(f'{m.class_name}#{m.method_name}' for m in members))}")

    dup_names: list[str] = []
    for (mod, layer, mname), owners in sorted(by_mod_layer_name.items()):
        if len(owners) > 1:
            dup_names.append(f"{mod}:{layer}:{mname} [{', '.join(sorted(owners))}]")
    for (mod, mname), entries in sorted(by_mod_name.items()):
        if len({layer for layer, _ in entries}) > 1:
            dup_names.append(f"{mod}:cross-layer:{mname} [{', '.join(sorted(f'{ly}/{c}' for ly, c in entries))}]")

    return SourceHygieneFindings(
        scanned_files=len(files),
        files_over_target_loc=files_over_target,
        ignored_tests=tuple(sorted(set(ignored_tests))),
        duplicate_test_bodies=tuple(sorted(dup_bodies)),
        duplicate_test_names=tuple(sorted(dup_names)),
        dead_constants=tuple(sorted(set(dead_constants))),
        oversized_test_files=dict(sorted(oversized.items())),
        banned_test_filenames=tuple(sorted(banned_names)),
        multiple_top_level_test_classes=tuple(sorted(multi_top_level)),
        duplicated_inline_test_doubles=dict(sorted(inline_doubles.items())),
        unnecessary_android_runner=tuple(sorted(unnecessary_runners)),
        unguarded_test_suppressions=dict(sorted(unguarded_suppressions.items())),
        test_private_reflection=dict(sorted(reflection_hits.items())),
        flat_test_directories=scan_flat_test_directories(repo_root),
    )
