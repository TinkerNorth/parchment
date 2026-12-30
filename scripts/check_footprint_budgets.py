#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify AAR/JAR byte size, DEX method count, native .so size, and lockfile dependency budgets."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
from contextlib import ExitStack
from dataclasses import dataclass
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile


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
    DEX_ENDIAN_CONSTANT,
    DEX_HEADER_SIZE,
    MAX_DEX_VERSION,
    MIN_DEX_VERSION,
    DexStats,
    open_verified_zip,
    parse_dex_header,
)
from parchment_verify.gradle_runner import find_d8, read_version_name as _read_version_name  # noqa: E402
from parchment_verify.manifest import all_artifact_for_module  # noqa: E402

DEFAULT_CONFIG = Path("checks/budgets/footprint.json")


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
    with open_verified_zip(archive_path, archive_path.name) as zf:
        for info in zf.infolist():
            if info.filename.endswith(".so"):
                so_sizes[info.filename] = info.file_size
    return archive_bytes, so_sizes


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


def _staged_archive(staged_repo: Path, version: str, module: str, stack: ExitStack) -> Path:
    # Lint ships inside the AARs. Measure the copy consumers get even when the
    # checkout has no local build outputs or still contains a previous release.
    spec = all_artifact_for_module("library" if module == "lint" else module)
    archive = Path(f"{spec.staged_prefix(staged_repo, version)}{spec.primary_suffix}")
    if module != "lint":
        return archive
    scratch = stack.enter_context(tempfile.TemporaryDirectory(prefix="parchment-lint-"))
    lint = Path(scratch) / "lint.jar"
    with open_verified_zip(archive, archive.name) as aar:
        if "lint.jar" not in aar.namelist():
            raise ValueError(f"Missing lint.jar in {archive}")
        lint.write_bytes(aar.read("lint.jar"))
    return lint


def evaluate_module_budget(
    repo_root: Path,
    budget: ModuleBudget,
    *,
    archive_path: Path | None = None,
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
        if archive_path is None:
            template = budget.archive
            if "{version}" in template:
                template = template.replace("{version}", _read_version_name(repo_root))
            archive_path = repo_root / template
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
    staged_repo: Path | None = None,
    version: str | None = None,
    lockfiles_only: bool = False,
    d8_path: Path | None = None,
    allow_missing_d8: bool = False,
) -> tuple[ModuleFootprintResult, ...]:
    if version is not None and (not version.strip() or "/" in version or "\\" in version or ".." in version):
        raise ValueError(f"Invalid version: {version!r}")
    if staged_repo is not None and version is None:
        raise ValueError("--staged-repo requires --version")
    results = []
    with ExitStack() as stack:
        for budget in budgets:
            archive = None
            if not lockfiles_only and version is not None:
                if staged_repo is None:
                    archive = repo_root / budget.archive.replace("{version}", version)
                else:
                    archive = _staged_archive(staged_repo, version, budget.module, stack)
            results.append(evaluate_module_budget(
                repo_root,
                budget,
                archive_path=archive,
                lockfiles_only=lockfiles_only,
                d8_path=d8_path,
                allow_missing_d8=allow_missing_d8,
            ))
    return tuple(results)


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
    parser.add_argument("--staged-repo", type=Path, help="Measure binaries from this Maven repository")
    parser.add_argument("--version", help="Candidate version for local builds or --staged-repo")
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
            staged_repo=args.staged_repo,
            version=args.version,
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
