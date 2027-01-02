#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Deterministic pure-Python JVM public and protected ABI snapshot checker."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import importlib.util
from pathlib import Path
import sys
from zipfile import BadZipFile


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

from parchment_verify.abi_compat import (  # noqa: E402, F401
    _visibility_narrowed,
    _visibility_of,
    _visibility_widened,
    check_binary_compatibility,
)
from parchment_verify.abi_extract import (  # noqa: E402, F401
    KNOWN_MODULES,
    SNAPSHOT_HEADER,
    ClassAbi,
    CompatibilityReport,
    CompatIssue,
    FieldAbi,
    MethodAbi,
    _class_sort_key,
    _extract_classes_from_zip,
    _field_sort_key,
    _format_class_header,
    _format_field_modifiers,
    _format_method_modifiers,
    _method_sort_key,
    _ParsedClass,
    extract_archive_abi,
    parse_classfile_abi,
)
from parchment_verify.abi_snapshot import (  # noqa: E402, F401
    _ParsedHeader,
    _parse_class_header,
    _parse_field_line,
    _parse_method_line,
    check_archive_abi,
    diff_abi_snapshots,
    format_abi_snapshot,
    load_abi_surface,
    parse_abi_snapshot,
    write_archive_abi,
)
from parchment_verify.classfile import (  # noqa: E402, F401
    ACC_ABSTRACT,
    ACC_ANNOTATION,
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_MODULE,
    ACC_NATIVE,
    ACC_PRIVATE,
    ACC_PROTECTED,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
    ACC_TRANSIENT,
    ACC_VARARGS,
    ACC_VOLATILE,
    KOTLIN_METADATA_DESCRIPTOR,
    KotlinMetadata,
)
from parchment_verify.gradle_runner import read_version_name as _read_version_name  # noqa: E402


def module_archive_path(repo_root: Path, module: str) -> Path:
    if module in ("library", "recyclerview", "adpf"):
        return repo_root / module / f"build/outputs/aar/{module}-release.aar"
    if module == "layout-compiler":
        version = _read_version_name(repo_root)
        return repo_root / module / f"build/libs/parchment-layout-compiler-{version}.jar"
    if module == "compose":
        return repo_root / "compose/build/outputs/aar/parchment-compose-release.aar"
    if module == "compose-native":
        return repo_root / "compose-native/build/outputs/aar/parchment-compose-native-release.aar"
    if module == "coroutines":
        return repo_root / "coroutines/build/outputs/aar/parchment-coroutines-release.aar"
    raise ValueError(f"Unknown Parchment module {module!r}; expected one of {KNOWN_MODULES}")


def discover_repo_targets(
    repo_root: Path,
    abi_dir: Path | None = None,
    modules: Sequence[str] = (),
) -> tuple[tuple[str, Path, Path], ...]:
    snapshot_dir = (repo_root / "checks/abi") if abi_dir is None else abi_dir
    if modules:
        selected = tuple(modules)
    else:
        if not snapshot_dir.is_dir():
            raise ValueError(f"Missing ABI snapshot directory {snapshot_dir}")
        selected = tuple(sorted(path.stem for path in snapshot_dir.glob("*.api")))
        if not selected:
            raise ValueError(f"No .api snapshot files found in {snapshot_dir}")
    return tuple(
        (module, module_archive_path(repo_root, module), snapshot_dir / f"{module}.api")
        for module in selected
    )


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="Verify archive ABI matches snapshot(s)")
    mode.add_argument("--write", action="store_true", help="Write deterministic ABI snapshot(s)")
    mode.add_argument(
        "--check-compat",
        nargs=2,
        type=Path,
        metavar=("BASELINE", "CANDIDATE"),
        help="Verify binary/source compatibility between two .api snapshots or .aar/.jar archives",
    )
    parser.add_argument(
        "--compat",
        action="store_true",
        help="With --check, allow backwards-compatible additions while still failing on breaking ABI changes",
    )
    parser.add_argument(
        "--strict-exact",
        action="store_true",
        help="With --check-compat or --compat, also fail on unreviewed backwards-compatible additions",
    )
    parser.add_argument("--archive", type=Path, help="Single AAR or JAR archive to inspect")
    parser.add_argument("--snapshot", type=Path, help="Snapshot .api file path for --archive")
    parser.add_argument("--repo", type=Path, help="Repository root containing checks/abi/*.api")
    parser.add_argument("--abi-dir", type=Path, help="Override checks/abi snapshot directory")
    parser.add_argument(
        "--module",
        action="append",
        default=[],
        choices=KNOWN_MODULES,
        help="Limit --repo mode to specific module(s)",
    )
    args = parser.parse_args(argv)

    try:
        if args.check_compat is not None:
            if args.archive is not None or args.snapshot is not None or args.repo is not None:
                parser.error("--check-compat cannot be combined with --archive, --snapshot, or --repo")
            baseline_path, candidate_path = args.check_compat
            report = check_binary_compatibility(
                load_abi_surface(baseline_path),
                load_abi_surface(candidate_path),
            )
            rendered = report.format_report(strict_exact=args.strict_exact)
            if not report.is_compatible(strict_exact=args.strict_exact):
                parser.exit(1, f"{rendered}\n")
            print(rendered)
            return

        if args.archive is not None or args.snapshot is not None:
            if args.archive is None or args.snapshot is None or args.repo is not None:
                parser.error("Use either (--archive AND --snapshot) OR --repo")
            targets = ((args.archive.stem, args.archive, args.snapshot),)
        elif args.repo is not None:
            targets = discover_repo_targets(args.repo, abi_dir=args.abi_dir, modules=args.module)
        else:
            parser.error("Specify either (--archive and --snapshot) or --repo")

        for name, archive_path, snapshot_path in targets:
            if args.write:
                write_archive_abi(archive_path, snapshot_path)
                print(f"Wrote ABI snapshot {snapshot_path} from {archive_path.name}")
            elif args.compat:
                report = check_binary_compatibility(
                    load_abi_surface(snapshot_path),
                    load_abi_surface(archive_path),
                )
                rendered = report.format_report(strict_exact=args.strict_exact)
                if not report.is_compatible(strict_exact=args.strict_exact):
                    parser.exit(1, f"{name} ({snapshot_path.name}):\n{rendered}\n")
                print(f"Verified compatible ABI {name} ({snapshot_path.name}): {rendered}")
            else:
                check_archive_abi(archive_path, snapshot_path)
                print(f"Verified ABI snapshot {name} ({snapshot_path.name})")
    except (BadZipFile, OSError, ValueError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
