#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify AAR/JAR byte size, DEX method count, native .so size, and lockfile dependency budgets."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
from zipfile import BadZipFile, ZipFile

DEX_HEADER_SIZE = 0x70
DEX_ENDIAN_CONSTANT = 0x12345678
MIN_DEX_VERSION = 35
MAX_DEX_VERSION = 41
DEFAULT_CONFIG = Path("checks/budgets/footprint.json")


@dataclass(frozen=True)
class DexStats:
    version: str
    string_ids_size: int
    type_ids_size: int
    proto_ids_size: int
    field_ids_size: int
    method_ids_size: int
    class_defs_size: int


@dataclass(frozen=True)
class ModuleBudget:
    module: str
    archive: str
    lockfile: str
    lockfile_configuration: str
    max_archive_bytes: int
    max_dex_methods: int | None
    max_runtime_deps: int
    max_so_bytes_per_abi: int


@dataclass(frozen=True)
class ModuleFootprintResult:
    budget: ModuleBudget
    archive_bytes: int | None
    dex_methods: int | None
    runtime_deps: tuple[str, ...]
    so_bytes_by_entry: tuple[tuple[str, int], ...]
    violations: tuple[str, ...]

    @property
    def max_so_bytes(self) -> int:
        if not self.so_bytes_by_entry:
            return 0
        return max(size for _, size in self.so_bytes_by_entry)


def _require_non_negative_int(value: object, field_name: str) -> int:
    if type(value) is not int or value < 0:
        raise ValueError(f"Budget field {field_name} must be a non-negative integer, got {value!r}")
    return value


def _require_non_empty_str(value: object, field_name: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f"Budget field {field_name} must be a non-empty string, got {value!r}")
    return value


def load_budgets(config_path: Path) -> tuple[ModuleBudget, ...]:
    if not config_path.is_file():
        raise FileNotFoundError(f"Budget config not found: {config_path}")
    data = json.loads(config_path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("schema_version") != 1:
        raise ValueError(f"{config_path}: expected schema_version == 1")
    modules = data.get("modules")
    if not isinstance(modules, dict) or not modules:
        raise ValueError(f"{config_path}: expected non-empty 'modules' object")
    required_keys = {
        "archive",
        "lockfile",
        "lockfile_configuration",
        "max_archive_bytes",
        "max_dex_methods",
        "max_runtime_deps",
        "max_so_bytes_per_abi",
    }
    budgets = []
    for name, raw in modules.items():
        if not isinstance(raw, dict) or raw.keys() != required_keys:
            raise ValueError(f"{config_path}: unexpected fields for module {name!r}")
        max_dex = raw["max_dex_methods"]
        if max_dex is not None:
            max_dex = _require_non_negative_int(max_dex, f"{name}.max_dex_methods")
        budgets.append(ModuleBudget(
            module=_require_non_empty_str(name, "module"),
            archive=_require_non_empty_str(raw["archive"], f"{name}.archive"),
            lockfile=_require_non_empty_str(raw["lockfile"], f"{name}.lockfile"),
            lockfile_configuration=_require_non_empty_str(
                raw["lockfile_configuration"], f"{name}.lockfile_configuration"
            ),
            max_archive_bytes=_require_non_negative_int(raw["max_archive_bytes"], f"{name}.max_archive_bytes"),
            max_dex_methods=max_dex,
            max_runtime_deps=_require_non_negative_int(raw["max_runtime_deps"], f"{name}.max_runtime_deps"),
            max_so_bytes_per_abi=_require_non_negative_int(
                raw["max_so_bytes_per_abi"], f"{name}.max_so_bytes_per_abi"
            ),
        ))
    return tuple(budgets)


def parse_dex_header(data: bytes, label: str = "classes.dex") -> DexStats:
    """Parse a little-endian DEX header (versions 035..041) in pure Python."""
    if len(data) < DEX_HEADER_SIZE:
        raise ValueError(f"{label} is too small to be a DEX file ({len(data)} bytes)")
    magic = data[:8]
    if magic[:4] != b"dex\n" or magic[7:8] != b"\x00":
        raise ValueError(f"{label} does not start with valid DEX magic: {magic!r}")
    version_bytes = magic[4:7]
    if not re.fullmatch(rb"[0-9]{3}", version_bytes):
        raise ValueError(f"{label} has invalid DEX version digits: {version_bytes!r}")
    version_num = int(version_bytes.decode("ascii"))
    if not MIN_DEX_VERSION <= version_num <= MAX_DEX_VERSION:
        raise ValueError(
            f"{label} has unsupported DEX version {version_num:03d}; "
            f"expected {MIN_DEX_VERSION:03d}..{MAX_DEX_VERSION:03d}"
        )
    file_size, header_size, endian_tag = struct.unpack_from("<III", data, 32)
    if header_size != DEX_HEADER_SIZE:
        raise ValueError(f"{label} has unexpected DEX header_size 0x{header_size:x}")
    if endian_tag != DEX_ENDIAN_CONSTANT:
        raise ValueError(f"{label} has unexpected DEX endian_tag 0x{endian_tag:x}")
    if file_size > len(data):
        raise ValueError(f"{label} DEX file_size ({file_size}) exceeds actual size ({len(data)})")

    string_ids_size, = struct.unpack_from("<I", data, 56)
    type_ids_size, = struct.unpack_from("<I", data, 64)
    proto_ids_size, = struct.unpack_from("<I", data, 72)
    field_ids_size, = struct.unpack_from("<I", data, 80)
    method_ids_size, = struct.unpack_from("<I", data, 88)
    class_defs_size, = struct.unpack_from("<I", data, 96)
    return DexStats(
        version=version_bytes.decode("ascii"),
        string_ids_size=string_ids_size,
        type_ids_size=type_ids_size,
        proto_ids_size=proto_ids_size,
        field_ids_size=field_ids_size,
        method_ids_size=method_ids_size,
        class_defs_size=class_defs_size,
    )


def count_locked_dependencies(lockfile_path: Path, configuration: str) -> tuple[str, ...]:
    """Count exact locked dependencies for one Gradle configuration in gradle.lockfile."""
    if not lockfile_path.is_file():
        raise FileNotFoundError(f"Lockfile not found: {lockfile_path}")
    deps: list[str] = []
    empty_configs: set[str] = set()
    for line_no, raw in enumerate(lockfile_path.read_text(encoding="utf-8").splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        key, sep, value = line.partition("=")
        if not sep or not key:
            raise ValueError(f"Malformed lockfile entry at {lockfile_path}:{line_no}: {raw!r}")
        configs = [item.strip() for item in value.split(",") if item.strip()]
        if key == "empty":
            empty_configs.update(configs)
        elif configuration in configs:
            deps.append(key)
    if configuration in empty_configs and deps:
        raise ValueError(f"{lockfile_path} marks {configuration!r} both empty and non-empty")
    if configuration not in empty_configs and not deps:
        raise ValueError(f"{lockfile_path} does not lock configuration {configuration!r}")
    return tuple(sorted(deps))


def measure_archive_footprint(archive_path: Path) -> tuple[int, dict[str, int]]:
    """Return (archive_bytes, {so_entry: uncompressed_bytes}) after strict ZIP validation."""
    if not archive_path.is_file():
        raise FileNotFoundError(f"Archive not found: {archive_path}")
    archive_bytes = archive_path.stat().st_size
    so_sizes: dict[str, int] = {}
    with ZipFile(archive_path) as zf:
        names = zf.namelist()
        if len(set(names)) != len(names) or zf.testzip() is not None:
            raise ValueError(f"Duplicate or corrupt entries in {archive_path.name}")
        for info in zf.infolist():
            if info.filename.endswith(".so"):
                so_sizes[info.filename] = info.file_size
    return archive_bytes, so_sizes


def _version_sort_key(path: Path) -> tuple[int, ...]:
    return tuple(int(part) for part in re.findall(r"\d+", path.parent.name))


def find_d8(explicit: Path | None = None) -> Path | None:
    if explicit is not None:
        if not explicit.is_file():
            raise FileNotFoundError(f"Explicit d8 binary not found: {explicit}")
        return explicit
    on_path = shutil.which("d8")
    if on_path:
        return Path(on_path)
    candidates: list[Path] = []
    sdk_roots = [
        os.environ.get("ANDROID_HOME"),
        os.environ.get("ANDROID_SDK_ROOT"),
        str(Path.home() / "Library/Android/sdk"),
        str(Path.home() / "Android/Sdk"),
    ]
    for raw_root in sdk_roots:
        if not raw_root:
            continue
        build_tools = Path(raw_root) / "build-tools"
        if not build_tools.is_dir():
            continue
        for tool in build_tools.glob("*/d8"):
            if tool.is_file():
                candidates.append(tool)
        for tool in build_tools.glob("*/d8.bat"):
            if tool.is_file():
                candidates.append(tool)
    if not candidates:
        return None
    candidates.sort(key=_version_sort_key)
    return candidates[-1]


def measure_dex_methods(
    archive_path: Path,
    *,
    d8_path: Path | None = None,
    dex_files: Sequence[Path] | None = None,
    min_api: int = 21,
) -> int:
    if dex_files is not None:
        files = tuple(dex_files)
        if not files:
            raise ValueError("Expected at least one DEX file")
        return sum(parse_dex_header(path.read_bytes(), path.name).method_ids_size for path in files)

    tool = find_d8(d8_path)
    if tool is None:
        raise FileNotFoundError("Android SDK d8 tool not found; set ANDROID_HOME or pass --d8")

    with tempfile.TemporaryDirectory(prefix="parchment-dex-") as tmp:
        tmp_dir = Path(tmp)
        if archive_path.suffix == ".aar":
            with ZipFile(archive_path) as aar:
                classes_jar = tmp_dir / "classes.jar"
                classes_jar.write_bytes(aar.read("classes.jar"))
            target_jar = classes_jar
        else:
            target_jar = archive_path
        out_dir = tmp_dir / "dex-out"
        out_dir.mkdir()
        subprocess.run(
            [str(tool), "--min-api", str(min_api), "--output", str(out_dir), str(target_jar)],
            check=True,
            capture_output=True,
            text=True,
        )
        produced = sorted(out_dir.glob("classes*.dex"))
        if not produced:
            raise ValueError(f"d8 produced no classes*.dex for {archive_path.name}")
        return sum(parse_dex_header(path.read_bytes(), path.name).method_ids_size for path in produced)


def _read_version_name(repo_root: Path) -> str:
    props = repo_root / "gradle.properties"
    if not props.is_file():
        raise FileNotFoundError(f"Missing {props}")
    for line in props.read_text(encoding="utf-8").splitlines():
        if line.startswith("VERSION_NAME="):
            return line.split("=", 1)[1].strip()
    raise ValueError(f"VERSION_NAME not found in {props}")


def _resolve_archive_path(repo_root: Path, template: str) -> Path:
    if "{version}" in template:
        version = _read_version_name(repo_root)
        return repo_root / template.replace("{version}", version)
    return repo_root / template


def evaluate_module_budget(
    repo_root: Path,
    budget: ModuleBudget,
    *,
    lockfiles_only: bool = False,
    d8_path: Path | None = None,
    allow_missing_d8: bool = False,
    dex_files: Sequence[Path] | None = None,
) -> ModuleFootprintResult:
    violations: list[str] = []
    runtime_deps = count_locked_dependencies(repo_root / budget.lockfile, budget.lockfile_configuration)
    if len(runtime_deps) > budget.max_runtime_deps:
        delta = len(runtime_deps) - budget.max_runtime_deps
        sample = ", ".join(runtime_deps[:5])
        suffix = f" ({sample}{'...' if len(runtime_deps) > 5 else ''})" if runtime_deps else ""
        violations.append(
            f"{budget.module}: runtime deps {len(runtime_deps)} > {budget.max_runtime_deps} (+{delta}){suffix}"
        )

    archive_bytes: int | None = None
    dex_methods: int | None = None
    so_entries: tuple[tuple[str, int], ...] = ()

    if not lockfiles_only:
        archive_path = _resolve_archive_path(repo_root, budget.archive)
        archive_bytes, so_map = measure_archive_footprint(archive_path)
        so_entries = tuple(sorted(so_map.items()))
        if archive_bytes > budget.max_archive_bytes:
            delta = archive_bytes - budget.max_archive_bytes
            violations.append(
                f"{budget.module}: archive size {archive_bytes} > {budget.max_archive_bytes} (+{delta} bytes)"
            )
        for entry_name, so_size in so_entries:
            if so_size > budget.max_so_bytes_per_abi:
                delta = so_size - budget.max_so_bytes_per_abi
                violations.append(
                    f"{budget.module}: {entry_name} size {so_size} > {budget.max_so_bytes_per_abi} (+{delta} bytes)"
                )
        if budget.max_dex_methods is not None:
            if dex_files is not None:
                dex_methods = measure_dex_methods(archive_path, dex_files=dex_files)
            else:
                tool = find_d8(d8_path)
                if tool is None:
                    if not allow_missing_d8:
                        raise FileNotFoundError(
                            f"{budget.module}: Android SDK d8 not found for DEX method check "
                            "(pass --d8, set ANDROID_HOME, or use --allow-missing-d8)"
                        )
                else:
                    dex_methods = measure_dex_methods(archive_path, d8_path=tool)
            if dex_methods is not None and dex_methods > budget.max_dex_methods:
                delta = dex_methods - budget.max_dex_methods
                violations.append(
                    f"{budget.module}: DEX methods {dex_methods} > {budget.max_dex_methods} (+{delta})"
                )

    return ModuleFootprintResult(
        budget=budget,
        archive_bytes=archive_bytes,
        dex_methods=dex_methods,
        runtime_deps=runtime_deps,
        so_bytes_by_entry=so_entries,
        violations=tuple(violations),
    )


def check_budgets(
    repo_root: Path,
    budgets: Sequence[ModuleBudget],
    *,
    lockfiles_only: bool = False,
    d8_path: Path | None = None,
    allow_missing_d8: bool = False,
) -> tuple[ModuleFootprintResult, ...]:
    return tuple(
        evaluate_module_budget(
            repo_root,
            budget,
            lockfiles_only=lockfiles_only,
            d8_path=d8_path,
            allow_missing_d8=allow_missing_d8,
        )
        for budget in budgets
    )


def _fmt_ratio(actual: int | None, ceiling: int | None) -> str:
    if ceiling is None:
        return "n/a"
    if actual is None:
        return f"— / {ceiling:,}"
    return f"{actual:,} / {ceiling:,}"


def format_markdown_report(results: Sequence[ModuleFootprintResult]) -> str:
    lines = [
        "| Module | Archive (B) | DEX Methods | Runtime Deps | Max `.so` / ABI (B) | Status |",
        "| --- | ---: | ---: | ---: | ---: | --- |",
    ]
    for res in results:
        b = res.budget
        so_actual = None if res.archive_bytes is None else res.max_so_bytes
        status = "PASS" if not res.violations else "FAIL"
        lines.append(
            f"| {b.module} | {_fmt_ratio(res.archive_bytes, b.max_archive_bytes)} | "
            f"{_fmt_ratio(res.dex_methods, b.max_dex_methods)} | "
            f"{_fmt_ratio(len(res.runtime_deps), b.max_runtime_deps)} | "
            f"{_fmt_ratio(so_actual, b.max_so_bytes_per_abi)} | {status} |"
        )
    return "\n".join(lines) + "\n"


def format_json_report(results: Sequence[ModuleFootprintResult]) -> str:
    payload = {
        "modules": {
            res.budget.module: {
                "archive_bytes": res.archive_bytes,
                "max_archive_bytes": res.budget.max_archive_bytes,
                "dex_methods": res.dex_methods,
                "max_dex_methods": res.budget.max_dex_methods,
                "runtime_deps": len(res.runtime_deps),
                "max_runtime_deps": res.budget.max_runtime_deps,
                "max_so_bytes_per_abi": res.budget.max_so_bytes_per_abi,
                "so_bytes_by_entry": dict(res.so_bytes_by_entry),
                "violations": list(res.violations),
                "status": "PASS" if not res.violations else "FAIL",
            }
            for res in results
        }
    }
    return json.dumps(payload, indent=2, sort_keys=True) + "\n"


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--report", action="store_true", help="Print footprint table against configured ceilings")
    mode.add_argument("--check", action="store_true", help="Enforce footprint budgets and fail on any breach")
    parser.add_argument("--repo", type=Path, default=Path("."), help="Repository root directory")
    parser.add_argument("--config", type=Path, help="Path to footprint.json (defaults to <repo>/checks/budgets/footprint.json)")
    parser.add_argument("--module", action="append", default=[], help="Limit evaluation to specific module(s)")
    parser.add_argument("--format", choices=("markdown", "json"), default="markdown", help="Report output format")
    parser.add_argument("--lockfiles-only", action="store_true", help="Check gradle.lockfile runtime dependency counts only")
    parser.add_argument("--d8", type=Path, help="Explicit path to Android SDK d8 tool")
    parser.add_argument("--allow-missing-d8", action="store_true", help="Skip DEX method checks when d8 is unavailable")
    args = parser.parse_args(argv)

    try:
        config_path = (args.repo / DEFAULT_CONFIG) if args.config is None else args.config
        budgets = load_budgets(config_path)
        if args.module:
            wanted = set(args.module)
            available = {b.module for b in budgets}
            unknown = sorted(wanted - available)
            if unknown:
                raise ValueError(f"Unknown module(s): {unknown}")
            budgets = tuple(b for b in budgets if b.module in wanted)
        results = check_budgets(
            args.repo,
            budgets,
            lockfiles_only=args.lockfiles_only,
            d8_path=args.d8,
            allow_missing_d8=args.allow_missing_d8,
        )
        if args.report:
            output = format_json_report(results) if args.format == "json" else format_markdown_report(results)
            print(output, end="")
            return
        all_violations = [v for res in results for v in res.violations]
        if all_violations:
            summary = "\n".join(all_violations)
            raise ValueError(f"Footprint budget violations:\n{summary}")
        print(f"Verified footprint budgets for {len(results)} modules.")
    except (BadZipFile, OSError, subprocess.CalledProcessError, ValueError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
