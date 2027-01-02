#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Run Parchment's Python unittest suites under coverage.py with branch tracking.

Discovers every `*_test.py` module across the configured suites, shards them
across parallel worker processes with isolated coverage data files inside a
temporary directory (never leaving `.coverage` files in the working tree),
combines results, enforces separate line and branch coverage floors, and
optionally writes a normalized JSON report for downstream CI gates.
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

REPO_ROOT = Path(__file__).resolve().parents[1]


@dataclass(frozen=True)
class SuiteSpec:
    name: str
    directory: str
    source: str
    pattern: str = "*_test.py"


SUITES: tuple[SuiteSpec, ...] = (
    SuiteSpec("scripts", "scripts", "scripts"),
    SuiteSpec("benchmark-scripts", "benchmark/scripts", "benchmark/scripts"),
    SuiteSpec("benchmark-allocation", "benchmark/allocation", "benchmark/allocation"),
    SuiteSpec("checks-mosaic-trial", "checks/mosaic-trial", "checks/mosaic-trial"),
    SuiteSpec("checks-upgrade", "checks/upgrade", "checks/upgrade"),
    SuiteSpec("website-scripts", "website/scripts", "website/scripts"),
    SuiteSpec("website-consumer", "website/tests/consumer", "website/tests/consumer"),
)

SUITES_BY_NAME: dict[str, SuiteSpec] = {suite.name: suite for suite in SUITES}

# Merge-blocking floors calibrated from the measured repo baseline
# (82.68% line / 77.15% branch across all 7 suites; 82.61% / 77.19% on
# Android-CI suites; 83.31% / 76.88% on Website-CI suites).
DEFAULT_THRESHOLDS: dict[str, float] = {
    "line": 80.0,
    "branch": 74.0,
}


def resolve_suites(selected: list[str] | None) -> tuple[SuiteSpec, ...]:
    if not selected:
        return SUITES
    resolved: list[SuiteSpec] = []
    seen: set[str] = set()
    for raw in selected:
        for item in raw.split(","):
            name = item.strip()
            if not name:
                continue
            if name not in SUITES_BY_NAME:
                valid = ", ".join(SUITES_BY_NAME)
                raise ValueError(f"Unknown suite {name!r}; expected one of: {valid}")
            if name not in seen:
                seen.add(name)
                resolved.append(SUITES_BY_NAME[name])
    if not resolved:
        raise ValueError("No Python coverage suites selected")
    return tuple(resolved)


def discover_test_modules(repo_root: Path, suite: SuiteSpec) -> list[str]:
    """Mirror `unittest discover -s <dir> -p <pattern>` module discovery."""
    suite_dir = repo_root / suite.directory
    if not suite_dir.is_dir():
        raise FileNotFoundError(f"Test suite directory not found: {suite_dir}")

    modules: list[str] = []
    for root, dirs, files in os.walk(suite_dir):
        root_path = Path(root)
        # unittest discover only descends into subdirectories that are Python packages.
        dirs[:] = sorted(
            d for d in dirs if not d.startswith(".") and d != "__pycache__" and (root_path / d / "__init__.py").is_file()
        )
        for filename in sorted(files):
            if not Path(filename).match(suite.pattern):
                continue
            rel = (root_path / filename).relative_to(suite_dir)
            modules.append(".".join(rel.with_suffix("").parts))
    return sorted(modules)


def build_shards(
    repo_root: Path,
    suites: tuple[SuiteSpec, ...],
    jobs: int,
) -> list[tuple[SuiteSpec, tuple[str, ...]]]:
    """Split large suites round-robin into worker shards for fast parallel execution."""
    worker_count = max(1, jobs)
    shards: list[tuple[SuiteSpec, tuple[str, ...]]] = []
    for suite in suites:
        modules = discover_test_modules(repo_root, suite)
        if not modules:
            raise ValueError(f"No test modules matching {suite.pattern!r} in {suite.directory}")
        shard_count = min(worker_count, len(modules)) if len(modules) >= 4 else 1
        buckets: list[list[str]] = [[] for _ in range(shard_count)]
        for index, module in enumerate(modules):
            buckets[index % shard_count].append(module)
        for bucket in buckets:
            shards.append((suite, tuple(bucket)))
    return shards


def _write_coveragerc(path: Path) -> None:
    path.write_text(
        "[run]\n"
        "branch = True\n"
        "relative_files = True\n"
        "omit =\n"
        "    *_test.py\n"
        "    */*_test.py\n"
        "\n"
        "[report]\n"
        "skip_empty = True\n",
        encoding="utf-8",
    )


def _percent(covered: int, total: int) -> float:
    return 100.0 if total == 0 else round((covered / total) * 100.0, 2)


def normalize_coverage_json(
    raw_payload: dict,
    *,
    suites: tuple[str, ...],
    thresholds: dict[str, float],
) -> dict:
    raw_files = raw_payload.get("files")
    if not isinstance(raw_files, dict):
        raise ValueError("coverage.py JSON missing 'files' object")

    files: dict[str, dict[str, dict[str, int | float] | float]] = {}
    total_lines_covered = 0
    total_lines = 0
    total_branches_covered = 0
    total_branches = 0

    for relpath, entry in sorted(raw_files.items()):
        normalized_path = relpath.replace("\\", "/")
        if normalized_path.endswith("_test.py"):
            continue
        summary = entry.get("summary")
        if not isinstance(summary, dict):
            raise ValueError(f"coverage.py JSON missing summary for {normalized_path!r}")

        lines_total = int(summary.get("num_statements", 0))
        lines_covered = int(summary.get("covered_lines", 0))
        branches_total = int(summary.get("num_branches", 0))
        branches_covered = int(summary.get("covered_branches", 0))

        total_lines_covered += lines_covered
        total_lines += lines_total
        total_branches_covered += branches_covered
        total_branches += branches_total

        file_record: dict[str, object] = {
            "lines": {
                "covered": lines_covered,
                "total": lines_total,
                "percent": _percent(lines_covered, lines_total),
            },
            "branches": {
                "covered": branches_covered,
                "total": branches_total,
                "percent": _percent(branches_covered, branches_total),
            },
            "combined_percent": round(float(summary.get("percent_covered", 0.0)), 2),
        }
        for detail_key in ("executed_lines", "missing_lines", "executed_branches", "missing_branches"):
            if detail_key in entry:
                file_record[detail_key] = entry[detail_key]
        files[normalized_path] = file_record

    totals = {
        "lines": {
            "covered": total_lines_covered,
            "total": total_lines,
            "percent": _percent(total_lines_covered, total_lines),
        },
        "branches": {
            "covered": total_branches_covered,
            "total": total_branches,
            "percent": _percent(total_branches_covered, total_branches),
        },
        "combined_percent": _percent(
            total_lines_covered + total_branches_covered,
            total_lines + total_branches,
        ),
    }

    failures = evaluate_thresholds(totals, thresholds)
    return {
        "schema_version": 1,
        "language": "python",
        "tool": "coverage.py",
        "suites": list(suites),
        "thresholds": thresholds,
        "file_count": len(files),
        "files": files,
        "totals": totals,
        "failures": failures,
        "passed": not failures,
    }


def evaluate_thresholds(
    totals: dict[str, dict[str, int | float] | float],
    thresholds: dict[str, float],
) -> list[str]:
    failures: list[str] = []
    for floor_name, metric_key in (("line", "lines"), ("branch", "branches")):
        metric = totals[metric_key]
        if not isinstance(metric, dict):
            raise TypeError(f"Expected dict metric for {metric_key!r}")
        floor = thresholds[floor_name]
        actual = float(metric["percent"])
        covered = int(metric["covered"])
        total = int(metric["total"])
        if actual < floor:
            failures.append(
                f"python {floor_name} coverage {actual:.2f}% "
                f"({covered}/{total}) is below floor {floor:.2f}%"
            )
    return failures


def _run_shard(
    python_bin: str,
    repo_root: Path,
    suite: SuiteSpec,
    modules: tuple[str, ...],
    rcfile: Path,
    data_file: Path,
) -> Path:
    suite_dir = str((repo_root / suite.directory).resolve())
    existing_pypath = os.environ.get("PYTHONPATH", "")
    pypath = f"{suite_dir}{os.pathsep}{existing_pypath}" if existing_pypath else suite_dir
    env = {
        **os.environ,
        "PYTHONDONTWRITEBYTECODE": "1",
        "PYTHONPATH": pypath,
        "COVERAGE_FILE": str(data_file),
    }
    cmd = [
        python_bin,
        "-B",
        "-m",
        "coverage",
        "run",
        f"--rcfile={rcfile}",
        "--branch",
        f"--source={suite.source}",
        "-m",
        "unittest",
        *modules,
    ]
    result = subprocess.run(
        cmd,
        cwd=repo_root,
        env=env,
        text=True,
        capture_output=True,
        timeout=900,
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"Python coverage shard {suite.name!r} ({', '.join(modules)}) failed "
            f"(exit {result.returncode}):\nstdout:\n{result.stdout}\nstderr:\n{result.stderr}"
        )
    return data_file


def run_python_coverage(
    repo_root: Path,
    suites: tuple[SuiteSpec, ...],
    thresholds: dict[str, float],
    *,
    python_bin: str = sys.executable,
    jobs: int = 4,
    json_out: Path | None = None,
    lcov_out: Path | None = None,
) -> dict:
    shards = build_shards(repo_root, suites, jobs)
    max_workers = max(1, min(jobs, len(shards)))
    with tempfile.TemporaryDirectory(prefix="parchment-py-cov-") as tmp_dir:
        work_dir = Path(tmp_dir)
        rcfile = work_dir / ".coveragerc"
        _write_coveragerc(rcfile)

        data_files: list[Path] = []
        if max_workers == 1:
            for index, (suite, modules) in enumerate(shards):
                data_files.append(
                    _run_shard(
                        python_bin,
                        repo_root,
                        suite,
                        modules,
                        rcfile,
                        work_dir / f"cov.{suite.name}.{index}",
                    )
                )
        else:
            with ThreadPoolExecutor(max_workers=max_workers) as executor:
                futures = {
                    executor.submit(
                        _run_shard,
                        python_bin,
                        repo_root,
                        suite,
                        modules,
                        rcfile,
                        work_dir / f"cov.{suite.name}.{index}",
                    ): (suite.name, index)
                    for index, (suite, modules) in enumerate(shards)
                }
                for future in as_completed(futures):
                    data_files.append(future.result())

        existing_data = sorted(path for path in data_files if path.is_file())
        if not existing_data:
            raise RuntimeError("No coverage data files were produced")

        combined_file = work_dir / "cov.combined"
        env = {
            **os.environ,
            "PYTHONDONTWRITEBYTECODE": "1",
            "COVERAGE_FILE": str(combined_file),
        }
        combine_cmd = [
            python_bin,
            "-B",
            "-m",
            "coverage",
            "combine",
            f"--rcfile={rcfile}",
            *(str(path) for path in existing_data),
        ]
        combine_result = subprocess.run(
            combine_cmd,
            cwd=repo_root,
            env=env,
            text=True,
            capture_output=True,
            timeout=120,
        )
        if combine_result.returncode != 0:
            raise RuntimeError(
                f"coverage combine failed (exit {combine_result.returncode}):\n"
                f"{combine_result.stdout}\n{combine_result.stderr}"
            )

        raw_json_path = work_dir / "raw-coverage.json"
        json_cmd = [
            python_bin,
            "-B",
            "-m",
            "coverage",
            "json",
            f"--rcfile={rcfile}",
            "-o",
            str(raw_json_path),
        ]
        json_result = subprocess.run(
            json_cmd,
            cwd=repo_root,
            env=env,
            text=True,
            capture_output=True,
            timeout=120,
        )
        if json_result.returncode != 0:
            raise RuntimeError(
                f"coverage json failed (exit {json_result.returncode}):\n"
                f"{json_result.stdout}\n{json_result.stderr}"
            )

        if lcov_out is not None:
            lcov_out.parent.mkdir(parents=True, exist_ok=True)
            lcov_result = subprocess.run(
                [
                    python_bin,
                    "-B",
                    "-m",
                    "coverage",
                    "lcov",
                    f"--rcfile={rcfile}",
                    "-o",
                    str(lcov_out),
                ],
                cwd=repo_root,
                env=env,
                text=True,
                capture_output=True,
                timeout=120,
            )
            if lcov_result.returncode != 0:
                raise RuntimeError(
                    f"coverage lcov failed (exit {lcov_result.returncode}):\n"
                    f"{lcov_result.stdout}\n{lcov_result.stderr}"
                )

        raw_payload = json.loads(raw_json_path.read_text(encoding="utf-8"))

    report = normalize_coverage_json(
        raw_payload,
        suites=tuple(suite.name for suite in suites),
        thresholds=thresholds,
    )
    if json_out is not None:
        json_out.parent.mkdir(parents=True, exist_ok=True)
        json_out.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return report


def format_report_summary(report: dict) -> str:
    totals = report["totals"]
    lines_m = totals["lines"]
    branches_m = totals["branches"]
    suites_str = ", ".join(report["suites"])
    header = [
        f"Python coverage (coverage.py --branch; {report['file_count']} files; suites: {suites_str}):",
        f"  Lines:    {lines_m['percent']:6.2f}% ({lines_m['covered']}/{lines_m['total']}) "
        f"[floor >= {report['thresholds']['line']:.2f}%]",
        f"  Branches: {branches_m['percent']:6.2f}% ({branches_m['covered']}/{branches_m['total']}) "
        f"[floor >= {report['thresholds']['branch']:.2f}%]",
        f"  Combined: {totals['combined_percent']:6.2f}%",
    ]
    by_dir: dict[str, list[int]] = {}
    for relpath, metrics in report["files"].items():
        parent = relpath.rsplit("/", 1)[0] if "/" in relpath else "."
        bucket = by_dir.setdefault(parent, [0, 0, 0, 0])
        bucket[0] += int(metrics["lines"]["covered"])
        bucket[1] += int(metrics["lines"]["total"])
        bucket[2] += int(metrics["branches"]["covered"])
        bucket[3] += int(metrics["branches"]["total"])
    header.append(f"  {'Directory':<34} {'Lines':>18} {'Branches':>18}")
    header.append("  " + "-" * 72)
    for directory, (lc, lt, bc, bt) in sorted(by_dir.items()):
        header.append(
            f"  {directory:<34} "
            f"{_percent(lc, lt):6.2f}% ({lc:5d}/{lt:<5d}) "
            f"{_percent(bc, bt):6.2f}% ({bc:5d}/{bt:<5d})"
        )
    return "\n".join(header)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=REPO_ROOT,
        help="Repository root directory (defaults to this script's repository root).",
    )
    parser.add_argument(
        "--suites",
        action="append",
        default=None,
        help="Comma-separated suite names to execute (defaults to all suites).",
    )
    parser.add_argument(
        "--jobs",
        type=int,
        default=4,
        help="Maximum worker processes to execute shards in parallel (default: 4).",
    )
    parser.add_argument(
        "--python",
        default=sys.executable,
        help="Python interpreter with coverage.py installed (defaults to current interpreter).",
    )
    parser.add_argument("--min-line", type=float, default=DEFAULT_THRESHOLDS["line"])
    parser.add_argument("--min-branch", type=float, default=DEFAULT_THRESHOLDS["branch"])
    parser.add_argument("--json-out", type=Path, default=None)
    parser.add_argument("--lcov-out", type=Path, default=None)
    args = parser.parse_args(argv)

    suites = resolve_suites(args.suites)
    thresholds = {
        "line": args.min_line,
        "branch": args.min_branch,
    }
    report = run_python_coverage(
        args.repo_root.resolve(),
        suites,
        thresholds,
        python_bin=args.python,
        jobs=args.jobs,
        json_out=args.json_out,
        lcov_out=args.lcov_out,
    )
    print(format_report_summary(report))
    if not report["passed"]:
        for failure in report["failures"]:
            print(f"FAIL: {failure}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
