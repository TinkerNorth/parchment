#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Bytecode reachability dead-symbol and test-only production bloat CI gate."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import json
from pathlib import Path
import sys
from zipfile import BadZipFile

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from parchment_verify.unused_bytecode_index import (  # noqa: E402
    BytecodeSnapshot,
    load_and_merge_indices,
    write_bytecode_index,
)
from parchment_verify.unused_bytecode_io import (  # noqa: E402
    DEFAULT_ABI_DIR,
    DEFAULT_AUDITED_APP_MODULES,
    DEFAULT_AUDITED_LIBRARY_MODULES,
    DEFAULT_LEDGER,
    discover_repo_inputs,
    discover_repo_metadata,
    load_classes_from_path,
    load_many,
    parse_layout_xml_classes,
    parse_manifest_classes,
    parse_proguard_rules,
    parse_service_and_plugin_roots,
    proguard_pattern_matches,
)
from parchment_verify.unused_bytecode_ledger import (  # noqa: E402
    LedgerDiff,
    compare_against_ledger,
    format_report,
    load_ledger,
    write_ledger,
)
from parchment_verify.unused_bytecode_reachability import (  # noqa: E402
    AuditResult,
    analyze_bytecode,
)
from parchment_verify.unused_bytecode_roots import is_utility_private_ctor  # noqa: E402

__all__ = [
    "AuditResult",
    "BytecodeSnapshot",
    "DEFAULT_ABI_DIR",
    "DEFAULT_AUDITED_APP_MODULES",
    "DEFAULT_AUDITED_LIBRARY_MODULES",
    "DEFAULT_LEDGER",
    "LedgerDiff",
    "analyze_bytecode",
    "compare_against_ledger",
    "discover_repo_inputs",
    "format_report",
    "is_utility_private_ctor",
    "load_and_merge_indices",
    "load_classes_from_path",
    "load_ledger",
    "main",
    "parse_layout_xml_classes",
    "parse_manifest_classes",
    "parse_proguard_rules",
    "parse_service_and_plugin_roots",
    "proguard_pattern_matches",
    "write_bytecode_index",
    "write_ledger",
]


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="Enforce zero regressions (and exact ledger if provided)")
    mode.add_argument("--report", action="store_true", help="Print full report without failing")
    mode.add_argument("--write-ledger", action="store_true", help="Write current dead/test_only findings to --ledger")
    mode.add_argument(
        "--emit-index",
        type=Path,
        default=None,
        help="Emit a serialized JSON bytecode index for --scope (for cross-job CI merge)",
    )

    parser.add_argument("--repo", type=Path, default=Path("."), help="Repository root for auto-discovery")
    parser.add_argument(
        "--scope",
        choices=("all", "core", "compose"),
        default="all",
        help="Module slice in --repo auto-discovery mode (default: all)",
    )
    parser.add_argument(
        "--index",
        type=Path,
        action="append",
        default=[],
        help="Serialized JSON bytecode index produced by --emit-index (repeatable; merges slices)",
    )
    parser.add_argument("--main-classes", type=Path, action="append", default=[])
    parser.add_argument("--app-classes", type=Path, action="append", default=[])
    parser.add_argument("--extra-main-classes", type=Path, action="append", default=[])
    parser.add_argument("--test-classes", type=Path, action="append", default=[])
    parser.add_argument("--abi-dir", type=Path, default=None)
    parser.add_argument("--proguard", type=Path, action="append", default=[])
    parser.add_argument("--manifest", type=Path, action="append", default=[])
    parser.add_argument("--layout-res-dir", type=Path, action="append", default=[])
    parser.add_argument("--service-dir", type=Path, action="append", default=[])
    parser.add_argument("--ledger", type=Path, default=None)
    parser.add_argument("--max-only", action="store_true")
    parser.add_argument("--require-all-modules", action="store_true")
    parser.add_argument("--format", choices=("text", "json"), default="text")
    return parser


def _load_snapshot_and_metadata(
    args: argparse.Namespace,
) -> tuple[BytecodeSnapshot, Path | None, list[Path], list[Path], list[Path], list[Path], Path | None]:
    repo_root = args.repo.resolve()
    if args.index:
        snapshot = load_and_merge_indices(args.index)
        pg_paths, mf_paths, layout_dirs, service_dirs = discover_repo_metadata(repo_root)
        abi_dir = args.abi_dir if args.abi_dir is not None else (repo_root / DEFAULT_ABI_DIR)
        ledger_path = args.ledger if args.ledger is not None else (repo_root / DEFAULT_LEDGER)
        return (
            snapshot,
            abi_dir,
            pg_paths + list(args.proguard),
            mf_paths + list(args.manifest),
            layout_dirs + list(args.layout_res_dir),
            service_dirs + list(args.service_dir),
            ledger_path,
        )

    auto_mode = not args.main_classes and not args.app_classes
    if auto_mode:
        lib_p, app_p, extra_p, test_p, pg_p, mf_p, res_d, svc_d = discover_repo_inputs(
            repo_root,
            scope=args.scope,
            require_all_modules=args.require_all_modules,
        )
        main_paths, app_paths = lib_p, app_p
        extra_paths = extra_p + list(args.extra_main_classes)
        test_paths = test_p + list(args.test_classes)
        proguard_paths = pg_p + list(args.proguard)
        manifest_paths = mf_p + list(args.manifest)
        layout_dirs = res_d + list(args.layout_res_dir)
        service_dirs = svc_d + list(args.service_dir)
        abi_dir = args.abi_dir if args.abi_dir is not None else (repo_root / DEFAULT_ABI_DIR)
        ledger_path = args.ledger if args.ledger is not None else (repo_root / DEFAULT_LEDGER)
    else:
        main_paths = list(args.main_classes)
        app_paths = list(args.app_classes)
        extra_paths = list(args.extra_main_classes)
        test_paths = list(args.test_classes)
        proguard_paths = list(args.proguard)
        manifest_paths = list(args.manifest)
        layout_dirs = list(args.layout_res_dir)
        service_dirs = list(args.service_dir)
        abi_dir = args.abi_dir
        ledger_path = args.ledger

    lib_classes, lib_roots = load_many(main_paths)
    app_loaded, app_roots = load_many(app_paths)
    extra_loaded, extra_roots = load_many(extra_paths)
    test_loaded, _ = load_many(test_paths)
    svc_roots = parse_service_and_plugin_roots(service_dirs) if args.emit_index is not None else set()
    snapshot = BytecodeSnapshot(
        audited_classes={**lib_classes, **app_loaded},
        app_classes=set(app_loaded.keys()),
        extra_main_classes=extra_loaded,
        test_classes=test_loaded,
        extra_root_classes=lib_roots | app_roots | extra_roots | svc_roots,
    )
    return snapshot, abi_dir, proguard_paths, manifest_paths, layout_dirs, service_dirs, ledger_path


def main(argv: Sequence[str] | None = None) -> int:
    args = _build_parser().parse_args(argv)
    try:
        snapshot, abi_dir, proguard_paths, manifest_paths, layout_dirs, service_dirs, ledger_path = (
            _load_snapshot_and_metadata(args)
        )
        if not snapshot.audited_classes:
            raise ValueError("No production .class files found to audit (compile modules first or pass --main-classes)")

        if args.emit_index is not None:
            write_bytecode_index(args.emit_index, snapshot)
            print(
                f"Wrote bytecode index {args.emit_index} "
                f"(audited={len(snapshot.audited_classes)}, extra={len(snapshot.extra_main_classes)}, "
                f"tests={len(snapshot.test_classes)})."
            )
            return 0

        result = analyze_bytecode(
            snapshot.audited_classes,
            app_classes=snapshot.app_classes,
            extra_main_classes=snapshot.extra_main_classes,
            test_classes=snapshot.test_classes,
            abi_dir=abi_dir,
            proguard_paths=proguard_paths,
            manifest_paths=manifest_paths,
            layout_res_dirs=layout_dirs,
            service_dirs=service_dirs,
            extra_root_classes=snapshot.extra_root_classes,
        )

        if args.write_ledger:
            if ledger_path is None:
                raise ValueError("--write-ledger requires --ledger or --repo auto-discovery")
            write_ledger(ledger_path, result)
            print(f"Wrote {ledger_path} (dead={len(result.dead)}, test_only={len(result.test_only)}).")
            return 0

        diff: LedgerDiff | None = None
        if ledger_path is not None and not args.report:
            ledger_dead, ledger_test_only = load_ledger(ledger_path)
            diff = compare_against_ledger(result, ledger_dead, ledger_test_only, exact=not args.max_only)

        if args.format == "json":
            payload: dict[str, object] = {
                "audited_classes": result.audited_classes,
                "dead": list(result.dead),
                "test_only": list(result.test_only),
                "exempt_test_seams": list(result.exempt_test_seams),
            }
            if diff is not None:
                payload["diff"] = {
                    "new_dead": list(diff.new_dead),
                    "stale_dead": list(diff.stale_dead),
                    "new_test_only": list(diff.new_test_only),
                    "stale_test_only": list(diff.stale_test_only),
                    "passed": diff.passed,
                }
            print(json.dumps(payload, indent=2))
        else:
            print(format_report(result, diff), end="")

        if args.report:
            return 0
        if diff is not None:
            return 0 if diff.passed else 1
        return 0 if (not result.dead and not result.test_only) else 1
    except (FileNotFoundError, ValueError, OSError, BadZipFile) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
