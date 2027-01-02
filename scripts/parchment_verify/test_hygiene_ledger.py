# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Test-hygiene aggregation, ledger I/O, exact diffing, and report formatting."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
import json
from pathlib import Path

from parchment_verify.classfile import ParsedClass
from parchment_verify.test_hygiene_bytecode import (
    audit_dead_test_bytecode,
    audit_shadowed_junit_methods,
    compute_classes_touching_android,
)
from parchment_verify.test_hygiene_source import TestFileInfo, scan_source_hygiene

DEFAULT_LEDGER = Path("checks/budgets/test-hygiene-ledger.json")

SET_LEDGER_KEYS: tuple[str, ...] = (
    "ignored_tests",
    "duplicate_test_bodies",
    "duplicate_test_names",
    "shadowed_junit_methods",
    "dead_test_helpers",
    "banned_test_filenames",
    "multiple_top_level_test_classes",
    "unnecessary_android_runner",
)
COUNT_LEDGER_KEYS: tuple[str, ...] = (
    "oversized_test_files",
    "duplicated_inline_test_doubles",
    "unguarded_test_suppressions",
    "test_private_reflection",
    "flat_test_directories",
)
BYTECODE_DEPENDENT_KEYS = frozenset(
    {
        "shadowed_junit_methods",
        "dead_test_helpers",
        "unnecessary_android_runner",
    }
)


@dataclass(frozen=True)
class HygieneReport:
    scanned_files: int
    scanned_test_classes: int
    files_over_target_loc: int
    ignored_tests: tuple[str, ...]
    duplicate_test_bodies: tuple[str, ...]
    duplicate_test_names: tuple[str, ...]
    shadowed_junit_methods: tuple[str, ...]
    dead_test_helpers: tuple[str, ...]
    oversized_test_files: dict[str, int]
    banned_test_filenames: tuple[str, ...]
    multiple_top_level_test_classes: tuple[str, ...]
    duplicated_inline_test_doubles: dict[str, int]
    unnecessary_android_runner: tuple[str, ...]
    unguarded_test_suppressions: dict[str, int]
    test_private_reflection: dict[str, int]
    flat_test_directories: dict[str, int]


@dataclass(frozen=True)
class HygieneDiff:
    regressions: tuple[str, ...]
    stale_entries: tuple[str, ...]

    @property
    def passed(self) -> bool:
        return not (self.regressions or self.stale_entries)


def analyze_test_hygiene(
    repo_root: Path,
    *,
    test_files: Sequence[TestFileInfo] | None = None,
    test_classes: dict[str, ParsedClass] | None = None,
    main_classes: dict[str, ParsedClass] | None = None,
) -> HygieneReport:
    """Run all 12 test-hygiene checks across source files and optional compiled bytecode."""
    tests_bc = dict(test_classes or {})
    main_bc = dict(main_classes or {})
    touches_android = compute_classes_touching_android(tests_bc, main_bc) if tests_bc else set()
    src = scan_source_hygiene(
        repo_root,
        test_files=test_files,
        test_classes=tests_bc,
        touches_android=touches_android,
    )
    shadowed = audit_shadowed_junit_methods(tests_bc, main_bc) if tests_bc else ()
    dead_bc = audit_dead_test_bytecode(tests_bc) if tests_bc else []
    # Deduplicate non-compile-time static final fields already reported by bytecode audit.
    bc_field_stems = {
        (entry.split(" ", 1)[1].split(".", 1)[0].rsplit("/", 1)[-1].split("$", 1)[0], entry.split(".", 1)[1].split(":", 1)[0])
        for entry in dead_bc
        if entry.startswith("field ")
    }
    dedup_consts = [
        c
        for c in src.dead_constants
        if (Path(c.split(" ", 1)[1].rsplit(":", 1)[0]).stem, c.rsplit(":", 1)[1]) not in bc_field_stems
    ]
    all_dead_helpers = tuple(sorted(set(dead_bc) | set(dedup_consts)))

    return HygieneReport(
        scanned_files=src.scanned_files,
        scanned_test_classes=len(tests_bc),
        files_over_target_loc=src.files_over_target_loc,
        ignored_tests=src.ignored_tests,
        duplicate_test_bodies=src.duplicate_test_bodies,
        duplicate_test_names=src.duplicate_test_names,
        shadowed_junit_methods=shadowed,
        dead_test_helpers=all_dead_helpers,
        oversized_test_files=src.oversized_test_files,
        banned_test_filenames=src.banned_test_filenames,
        multiple_top_level_test_classes=src.multiple_top_level_test_classes,
        duplicated_inline_test_doubles=src.duplicated_inline_test_doubles,
        unnecessary_android_runner=src.unnecessary_android_runner,
        unguarded_test_suppressions=src.unguarded_test_suppressions,
        test_private_reflection=src.test_private_reflection,
        flat_test_directories=src.flat_test_directories,
    )


def report_to_ledger_dict(report: HygieneReport) -> dict[str, object]:
    return {
        "schema_version": 1,
        "ignored_tests": list(report.ignored_tests),
        "duplicate_test_bodies": list(report.duplicate_test_bodies),
        "duplicate_test_names": list(report.duplicate_test_names),
        "shadowed_junit_methods": list(report.shadowed_junit_methods),
        "dead_test_helpers": list(report.dead_test_helpers),
        "oversized_test_files": dict(sorted(report.oversized_test_files.items())),
        "banned_test_filenames": list(report.banned_test_filenames),
        "multiple_top_level_test_classes": list(report.multiple_top_level_test_classes),
        "duplicated_inline_test_doubles": dict(sorted(report.duplicated_inline_test_doubles.items())),
        "unnecessary_android_runner": list(report.unnecessary_android_runner),
        "unguarded_test_suppressions": dict(sorted(report.unguarded_test_suppressions.items())),
        "test_private_reflection": dict(sorted(report.test_private_reflection.items())),
        "flat_test_directories": dict(sorted(report.flat_test_directories.items())),
    }


def load_ledger(path: Path) -> dict[str, object]:
    if not path.is_file():
        raise FileNotFoundError(f"Test-hygiene ledger not found: {path}")
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("schema_version") != 1:
        raise ValueError(f"{path}: expected JSON object with schema_version == 1")
    for key in SET_LEDGER_KEYS:
        val = data.get(key)
        if not isinstance(val, list) or not all(isinstance(x, str) for x in val):
            raise ValueError(f"{path}: {key!r} must be a list of strings")
    for key in COUNT_LEDGER_KEYS:
        val = data.get(key)
        if not isinstance(val, dict) or not all(
            isinstance(k, str) and type(v) is int and v > 0 for k, v in val.items()
        ):
            raise ValueError(f"{path}: {key!r} must be a map of path -> positive int")
    return data


def write_ledger(path: Path, report: HygieneReport) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(report_to_ledger_dict(report), indent=2) + "\n", encoding="utf-8")


def compare_against_ledger(
    report: HygieneReport,
    ledger: dict[str, object],
    *,
    exact: bool = True,
    skip_bytecode_rules: bool = False,
) -> HygieneDiff:
    actual = report_to_ledger_dict(report)
    regressions: list[str] = []
    stale: list[str] = []

    for key in SET_LEDGER_KEYS:
        if skip_bytecode_rules and key in BYTECODE_DEPENDENT_KEYS:
            continue
        act_set = set(actual[key])  # type: ignore[arg-type]
        led_set = set(ledger[key])  # type: ignore[arg-type]
        for item in sorted(act_set - led_set):
            regressions.append(f"[{key}] + {item}")
        if exact:
            for item in sorted(led_set - act_set):
                stale.append(f"[{key}] - {item}")

    for key in COUNT_LEDGER_KEYS:
        act_map: dict[str, int] = actual[key]  # type: ignore[assignment]
        led_map: dict[str, int] = ledger[key]  # type: ignore[assignment]
        for item, count in sorted(act_map.items()):
            cap = led_map.get(item)
            if cap is None:
                regressions.append(f"[{key}] + {item} ({count})")
            elif count > cap:
                regressions.append(f"[{key}] ^ {item}: {count} > ledger cap {cap}")
        if exact:
            for item, cap in sorted(led_map.items()):
                if item not in act_map:
                    stale.append(f"[{key}] - {item} (was {cap})")
                elif act_map[item] < cap:
                    stale.append(f"[{key}] v {item}: {act_map[item]} < ledger cap {cap}")

    return HygieneDiff(regressions=tuple(regressions), stale_entries=tuple(stale))


def format_report(report: HygieneReport, diff: HygieneDiff | None = None) -> str:
    lines = [
        f"Test hygiene audit ({report.scanned_files} test files, {report.scanned_test_classes} test classes):",
        f"  1. ignored_tests:                   {len(report.ignored_tests)}",
        f"  2. duplicate_test_bodies:           {len(report.duplicate_test_bodies)}",
        f"  3. duplicate_test_names:            {len(report.duplicate_test_names)}",
        f"  4. shadowed_junit_methods:          {len(report.shadowed_junit_methods)}",
        f"  5. dead_test_helpers:               {len(report.dead_test_helpers)}",
        f"  6. oversized_test_files (>800 LOC): {len(report.oversized_test_files)} "
        f"(+{report.files_over_target_loc} in 601..800 target band)",
        f"  7. banned_test_filenames:           {len(report.banned_test_filenames)}",
        f"  8. multiple_top_level_test_classes: {len(report.multiple_top_level_test_classes)}",
        f"  9. duplicated_inline_test_doubles:  {len(report.duplicated_inline_test_doubles)} files "
        f"({sum(report.duplicated_inline_test_doubles.values())} hits)",
        f" 10. unnecessary_android_runner:      {len(report.unnecessary_android_runner)}",
        f" 11. unguarded_test_suppressions:     {len(report.unguarded_test_suppressions)} files "
        f"({sum(report.unguarded_test_suppressions.values())} hits)",
        f"     test_private_reflection:         {len(report.test_private_reflection)} files "
        f"({sum(report.test_private_reflection.values())} hits)",
        f" 12. flat_test_directories:           {len(report.flat_test_directories)} dirs "
        f"({sum(report.flat_test_directories.values())} files)",
    ]
    if diff is None:
        return "\n".join(lines) + "\n"
    if diff.regressions:
        lines.append(f"REGRESSIONS ({len(diff.regressions)}):")
        for item in diff.regressions:
            lines.append(f"  {item}")
    if diff.stale_entries:
        lines.append(f"STALE LEDGER ENTRIES ({len(diff.stale_entries)}) — shrink ledger:")
        for item in diff.stale_entries:
            lines.append(f"  {item}")
    if diff.passed:
        lines.append("PASS: test-hygiene ledger matches exactly.")
    return "\n".join(lines) + "\n"
