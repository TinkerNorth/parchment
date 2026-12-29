# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Pure-Python verifier for Android 15/16 16 KB page-size alignment on APKs, AARs, and .so files."""
from __future__ import annotations

import argparse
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

from parchment_verify.archives import (  # noqa: E402, F401
    ABI_32BIT,
    ABI_64BIT,
    ELF_MACHINE_FOR_ABI,
    ELF_MAGIC,
    ELF_PT_LOAD,
    ELFCLASS32,
    ELFCLASS64,
    ELFDATA2LSB,
    KNOWN_ABIS,
    PAGE_ALIGNMENT_16KB,
    ApkEntryResult,
    ArtifactCheckResult,
    ElfAlignmentResult,
    PtLoadSegment,
    check_aar_16kb,
    check_apk_16kb,
    check_elf_bytes,
    check_path_16kb as check_path,
    check_so_16kb,
    open_verified_zip as _open_verified_zip,
)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "paths",
        nargs="+",
        type=Path,
        help="One or more .apk, .aar, or .so files to verify for 16 KB page-size readiness",
    )
    parser.add_argument(
        "--require-uncompressed",
        action="store_true",
        help="Reject compressed (.so not ZIP_STORED) native libraries inside APKs",
    )
    parser.add_argument(
        "--require-native",
        action="store_true",
        help="Fail if an APK or AAR contains zero native .so libraries",
    )
    parser.add_argument(
        "--abi",
        choices=sorted(KNOWN_ABIS),
        default=None,
        help="Explicit ABI for standalone .so files (inferred from parent directory if omitted)",
    )
    args = parser.parse_args(argv)
    try:
        for target in args.paths:
            result = check_path(
                target,
                require_uncompressed=args.require_uncompressed,
                require_native=args.require_native,
                abi=args.abi,
            )
            print(
                f"Verified 16 KB readiness for {result.path.name} "
                f"({result.kind}, {len(result.entries)} native libraries)"
            )
    except (OSError, ValueError) as error:
        print(f"16 KB page-size alignment check failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
