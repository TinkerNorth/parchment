#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Test hygiene and bad/dead method-doubling CI gate (12 invariants)."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import json
from pathlib import Path
import sys

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from parchment_verify.classfile import ParsedClass  # noqa: E402
from parchment_verify.test_hygiene_bytecode import (  # noqa: E402
    DEFAULT_BYTECODE_MODULES,
    discover_repo_bytecode_dirs,
    load_classes_from_dirs,
)
from parchment_verify.test_hygiene_ledger import (  # noqa: E402
    COUNT_LEDGER_KEYS,
    DEFAULT_LEDGER,
    SET_LEDGER_KEYS,
    HygieneDiff,
    HygieneReport,
    analyze_test_hygiene,
    compare_against_ledger,
    format_report,
    load_ledger,
    report_to_ledger_dict,
    write_ledger,
)
from parchment_verify.test_hygiene_lex import (  # noqa: E402
    normalize_test_body,
    strip_comments_preserve_strings,
)
from parchment_verify.test_hygiene_source import (  # noqa: E402
    FLAT_TEST_DIRECTORIES,
    LOC_HARD_CAP,
    LOC_TARGET,
    DiscoveredTestMethod,
    TestFileInfo,
    discover_test_files,
    scan_flat_test_directories,
)
from parchment_verify.unused_bytecode_index import load_and_merge_indices  # noqa: E402

__all__ = [
    "DEFAULT_BYTECODE_MODULES",
    "DEFAULT_LEDGER",
    "FLAT_TEST_DIRECTORIES",
    "LOC_HARD_CAP",
    "LOC_TARGET",
    "DiscoveredTestMethod",
    "HygieneDiff",
    "HygieneReport",
    "TestFileInfo",
    "analyze_test_hygiene",
    "compare_against_ledger",
    "discover_repo_bytecode_dirs",
    "discover_test_files",
    "format_report",
    "load_ledger",
    "main",
    "normalize_test_body",
    "report_to_ledger_dict",
    "scan_flat_test_directories",
    "strip_comments_preserve_strings",
    "write_ledger",
]


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="Enforce zero regressions (and exact ledger if provided)")
    mode.add_argument("--report", action="store_true", help="Print full hygiene summary without failing")
    mode.add_argument("--write-ledger", action="store_true", help="Write current baseline to --ledger")

    parser.add_argument("--repo", type=Path, default=Path("."), help="Repository root directory")
    parser.add_argument("--ledger", type=Path, default=None, help="Path to test-hygiene ledger JSON")
    parser.add_argument(
        "--index",
        type=Path,
        action="append",
        default=[],
        help="Serialized JSON bytecode index produced by check_unused_bytecode.py --emit-index (repeatable)",
    )
    parser.add_argument(
        "--test-classes",
        type=Path,
        action="append",
        default=[],
        help="Compiled test bytecode directory (auto-discovered under --repo when omitted)",
    )
    parser.add_argument(
        "--main-classes",
        type=Path,
        action="append",
        default=[],
        help="Compiled main bytecode directory for transitive Android-runner and inheritance resolution",
    )
    parser.add_argument(
        "--source-only",
        action="store_true",
        help="Skip bytecode-dependent checks (rules 4, 5a, 10) when classes are not compiled",
    )
    parser.add_argument(
        "--require-bytecode",
        action="store_true",
        help="Fail if no compiled test classes are found",
    )
    parser.add_argument(
        "--max-only",
        action="store_true",
        help="Fail only on new regressions (do not fail on stale ledger entries)",
    )
    parser.add_argument("--format", choices=("text", "json"), default="text", help="Output format")
    return parser


def _load_bytecode(
    args: argparse.Namespace,
    repo_root: Path,
) -> tuple[dict[str, ParsedClass], dict[str, ParsedClass]]:
    if args.source_only:
        return {}, {}
    if args.index:
        snapshot = load_and_merge_indices(args.index)
        test_bc = snapshot.test_classes
        main_bc = {**snapshot.extra_main_classes, **snapshot.audited_classes}
    else:
        if args.test_classes or args.main_classes:
            t_dirs = list(args.test_classes)
            m_dirs = list(args.main_classes)
        else:
            m_dirs, t_dirs = discover_repo_bytecode_dirs(repo_root)
        test_bc = load_classes_from_dirs(t_dirs)
        main_bc = load_classes_from_dirs(m_dirs)
    if args.require_bytecode and not test_bc:
        raise FileNotFoundError(
            "No compiled test .class files found (compile test suites first or pass --test-classes / --index)"
        )
    return test_bc, main_bc


def main(argv: Sequence[str] | None = None) -> int:
    args = _build_parser().parse_args(argv)
    repo_root = args.repo.resolve()
    ledger_path = args.ledger if args.ledger is not None else (repo_root / DEFAULT_LEDGER)

    try:
        test_bc, main_bc = _load_bytecode(args, repo_root)
        report = analyze_test_hygiene(repo_root, test_classes=test_bc, main_classes=main_bc)

        if args.write_ledger:
            write_ledger(ledger_path, report)
            print(f"Wrote {ledger_path} ({report.scanned_files} test files, {report.scanned_test_classes} test classes).")
            return 0

        diff: HygieneDiff | None = None
        if not args.report:
            if ledger_path.is_file():
                ledger = load_ledger(ledger_path)
                exact = not args.max_only
            else:
                ledger = {
                    "schema_version": 1,
                    **{k: [] for k in SET_LEDGER_KEYS},
                    **{k: {} for k in COUNT_LEDGER_KEYS},
                }
                exact = False
            diff = compare_against_ledger(
                report,
                ledger,
                exact=exact,
                skip_bytecode_rules=(args.source_only or not test_bc),
            )

        if args.format == "json":
            payload: dict[str, object] = {
                "scanned_files": report.scanned_files,
                "scanned_test_classes": report.scanned_test_classes,
                "files_over_target_loc": report.files_over_target_loc,
                "findings": report_to_ledger_dict(report),
            }
            if diff is not None:
                payload["diff"] = {
                    "regressions": list(diff.regressions),
                    "stale_entries": list(diff.stale_entries),
                    "passed": diff.passed,
                }
            print(json.dumps(payload, indent=2))
        else:
            print(format_report(report, diff), end="")

        if args.report:
            return 0
        return 0 if (diff is None or diff.passed) else 1
    except (FileNotFoundError, ValueError, OSError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
