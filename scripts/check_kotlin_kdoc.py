# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Offline Kotlin explicit-API KDoc completeness gate and Markdown API generator."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import importlib.util
from pathlib import Path
import sys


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

from parchment_verify.kdoc_lexer import (  # noqa: E402, F401
    _collect_return_type,
    _extract_type_param_names,
    _extract_value_param_names,
    _format_tokens,
    _parse_leading_modifiers,
    _skip_annotation,
    _skip_balanced,
    _skip_supertypes_and_where,
    _tokenize,
)
from parchment_verify.kdoc_parser import (  # noqa: E402, F401
    PublicDeclaration,
    parse_kotlin_file,
)
from parchment_verify.kdoc_rules import (  # noqa: E402, F401
    KDocCheckResult,
    KDocViolation,
    _clean_kdoc_lines,
    _parse_kdoc,
    _split_named_tag,
    check_source_roots,
    format_markdown_api_reference,
    validate_declarations,
)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="Repository root directory (used for default source roots and relative paths)",
    )
    parser.add_argument(
        "--source-root",
        action="append",
        dest="source_roots",
        type=Path,
        default=None,
        help="Kotlin main source root to scan (repeatable; defaults to coroutines/src/main, compose/src/main, and compose-native/src/main)",
    )
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--strict",
        action="store_true",
        help="Fail with exit code 1 if any KDoc violation is found (default)",
    )
    mode.add_argument(
        "--report",
        action="store_true",
        help="Report all KDoc findings and exit 0 (audit mode)",
    )
    parser.add_argument(
        "--require-tags",
        action="store_true",
        help="Opt-in check requiring @param/@property for all declared parameters and @return for non-Unit functions",
    )
    parser.add_argument(
        "--emit-md",
        type=Path,
        default=None,
        help="Write deterministic offline Markdown API reference to this file",
    )
    args = parser.parse_args(argv)

    roots: tuple[Path, ...]
    if args.source_roots:
        roots = tuple(args.source_roots)
    else:
        roots = (
            args.repo / "coroutines/src/main",
            args.repo / "compose/src/main",
            args.repo / "compose-native/src/main",
        )

    try:
        result = check_source_roots(
            roots,
            display_root=args.repo,
            require_tags=args.require_tags,
        )
    except (OSError, ValueError) as error:
        print(f"Kotlin KDoc gate error: {error}", file=sys.stderr)
        return 1

    if args.emit_md is not None:
        args.emit_md.parent.mkdir(parents=True, exist_ok=True)
        args.emit_md.write_text(format_markdown_api_reference(result), encoding="utf-8")

    if result.violations:
        stream = sys.stdout if args.report else sys.stderr
        print(
            f"Found {len(result.violations)} Kotlin KDoc violation(s) across "
            f"{len(result.declarations)} public declarations in {len(result.scanned_files)} file(s):",
            file=stream,
        )
        for violation in result.violations:
            print(f"  - {violation.format(result.display_root)}", file=stream)
        return 0 if args.report else 1

    print(
        f"Verified Kotlin KDoc across {len(result.declarations)} public declarations "
        f"in {len(result.scanned_files)} file(s) (0 violations)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
