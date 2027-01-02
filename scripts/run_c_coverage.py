#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Compile and run host C test suites under ASan/UBSan and llvm-cov.

Enforces multi-dimensional coverage floors (line, branch, region, function) on
Parchment's native C sources (`adpf/src/main/cpp/parchment_adpf.c` and
`checks/mosaic-trial/clock.c`) without leaving build or profile artifacts in the
working tree.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

REPO_ROOT = Path(__file__).resolve().parents[1]

COMMON_CFLAGS: tuple[str, ...] = (
    "-std=c11",
    "-Wall",
    "-Wextra",
    "-Wpedantic",
    "-Wconversion",
    "-Wshadow",
    "-Werror",
    "-O0",
    "-g",
)

COVERAGE_CFLAGS: tuple[str, ...] = (
    "-fprofile-instr-generate",
    "-fcoverage-mapping",
)

SANITIZER_CFLAGS: tuple[str, ...] = (
    "-fsanitize=address,undefined",
    "-fno-omit-frame-pointer",
    "-fno-sanitize-recover=all",
)

DEFAULT_THRESHOLDS: dict[str, float] = {
    "line": 98.0,
    "branch": 95.0,
    "region": 95.0,
    "function": 100.0,
}

CLOCK_NONCE = "0123456789abcdef" * 2
CLOCK_LABEL = f"begin-A-{CLOCK_NONCE}"
CLOCK_TIMES = "1000000001 2000000002 3000000003 3000000004 2000000005 1000000006"


@dataclass(frozen=True)
class ClockCase:
    status: int
    args: tuple[str, ...]
    fault: str = ""
    times: str | None = None


CLOCK_CASES: tuple[ClockCase, ...] = (
    ClockCase(0, (CLOCK_LABEL,), times=CLOCK_TIMES),
    ClockCase(0, (f"end-9_-{'x' * 61}-{CLOCK_NONCE}",), times=CLOCK_TIMES),
    ClockCase(0, (f"begin-7{'-' * 63}-{CLOCK_NONCE}",), times=CLOCK_TIMES),
    ClockCase(
        0,
        (CLOCK_LABEL,),
        fault="equal",
        times="1000000001 2000000001 3000000001 3000000001 2000000001 1000000001",
    ),
    ClockCase(0, (CLOCK_LABEL,), fault="limit", times=" ".join(["9223372036854775807"] * 6)),
    ClockCase(3, (CLOCK_LABEL,), fault="overflow"),
    ClockCase(2, ()),
    ClockCase(2, (CLOCK_LABEL, "extra")),
    ClockCase(2, (CLOCK_LABEL,), fault="root"),
    ClockCase(2, (CLOCK_LABEL,), fault="app"),
    ClockCase(2, ("wrong-marker",)),
    ClockCase(2, ("end-",)),
    ClockCase(2, ("begin-A",)),
    ClockCase(2, (CLOCK_LABEL[:-1],)),
    ClockCase(2, (CLOCK_LABEL + "f",)),
    ClockCase(2, (CLOCK_LABEL[:-1] + "A",)),
    ClockCase(2, (f"start-A-{CLOCK_NONCE}",)),
    ClockCase(2, (f"begin--{CLOCK_NONCE}",)),
    ClockCase(2, (f"begin--a-{CLOCK_NONCE}",)),
    ClockCase(2, (f"begin-_a-{CLOCK_NONCE}",)),
    ClockCase(2, (f"begin-a b-{CLOCK_NONCE}",)),
    ClockCase(2, (f"begin-a.-{CLOCK_NONCE}",)),
    ClockCase(2, (f"begin-{'a' * 65}-{CLOCK_NONCE}",)),
    ClockCase(3, (CLOCK_LABEL,), fault="ticks"),
    ClockCase(3, (CLOCK_LABEL,), fault="sysconf"),
    ClockCase(3, (CLOCK_LABEL,), fault="read"),
    ClockCase(3, (CLOCK_LABEL,), fault="negative"),
    ClockCase(3, (CLOCK_LABEL,), fault="post"),
    ClockCase(4, (CLOCK_LABEL,), fault="denied"),
    ClockCase(4, (CLOCK_LABEL,), fault="dropped"),
    ClockCase(4, (CLOCK_LABEL,), fault="unexpected"),
    ClockCase(5, (CLOCK_LABEL,), fault="wall"),
    ClockCase(5, (CLOCK_LABEL,), fault="boot"),
    ClockCase(5, (CLOCK_LABEL,), fault="mono"),
    ClockCase(6, (CLOCK_LABEL,), fault="print"),
    ClockCase(6, (CLOCK_LABEL,), fault="flush", times=CLOCK_TIMES),
)


@dataclass(frozen=True)
class Toolchain:
    clang: tuple[str, ...]
    llvm_profdata: tuple[str, ...]
    llvm_cov: tuple[str, ...]


def _clang_major_version(clang_bin: str) -> str | None:
    try:
        output = subprocess.check_output(
            [clang_bin, "--version"],
            text=True,
            stderr=subprocess.STDOUT,
            timeout=15,
        )
    except (OSError, subprocess.SubprocessError):
        return None
    match = re.search(r"clang version (\d+)", output)
    return match.group(1) if match else None


def _resolve_llvm_tool(tool: str, major: str | None, platform: str) -> tuple[str, ...]:
    if platform == "darwin":
        xcrun = shutil.which("xcrun")
        if xcrun is not None:
            return (xcrun, tool)
    candidates: list[str] = []
    if major:
        candidates.append(f"{tool}-{major}")
        candidates.append(f"/usr/lib/llvm-{major}/bin/{tool}")
    candidates.append(tool)
    for candidate in candidates:
        if os.path.isabs(candidate):
            if os.access(candidate, os.X_OK):
                return (candidate,)
        else:
            found = shutil.which(candidate)
            if found is not None:
                return (found,)
    raise RuntimeError(
        f"Unable to find {tool!r} on PATH (checked {', '.join(candidates)}). "
        "Install llvm / clang tools."
    )


def discover_toolchain(platform: str | None = None) -> Toolchain:
    active_platform = sys.platform if platform is None else platform
    clang_bin = shutil.which("clang")
    if clang_bin is None:
        raise RuntimeError("Unable to find 'clang' on PATH.")
    major = _clang_major_version(clang_bin)
    return Toolchain(
        clang=(clang_bin,),
        llvm_profdata=_resolve_llvm_tool("llvm-profdata", major, active_platform),
        llvm_cov=_resolve_llvm_tool("llvm-cov", major, active_platform),
    )


def _run_checked(
    cmd: list[str],
    *,
    cwd: Path,
    env: dict[str, str] | None = None,
    timeout: int = 60,
) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(
        cmd,
        cwd=cwd,
        env=env,
        text=True,
        capture_output=True,
        timeout=timeout,
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"Command failed (exit {result.returncode}): {' '.join(cmd)}\n"
            f"stdout:\n{result.stdout}\nstderr:\n{result.stderr}"
        )
    return result


def parse_llvm_cov_summary(export_payload: dict, target_relpath: str) -> dict[str, dict[str, int | float]]:
    data = export_payload.get("data")
    if not isinstance(data, list) or not data:
        raise ValueError("llvm-cov export JSON missing non-empty 'data' array")
    files = data[0].get("files")
    if not isinstance(files, list):
        raise ValueError("llvm-cov export JSON missing 'files' list")

    normalized_target = target_relpath.replace("\\", "/")
    matched = None
    for entry in files:
        filename = str(entry.get("filename", "")).replace("\\", "/")
        if filename == normalized_target or filename.endswith("/" + normalized_target):
            matched = entry
            break
    if matched is None:
        available = [str(item.get("filename", "")) for item in files]
        raise ValueError(
            f"Target source {target_relpath!r} not found in llvm-cov export (available: {available})"
        )

    summary = matched.get("summary")
    if not isinstance(summary, dict):
        raise ValueError(f"Missing summary for {target_relpath!r} in llvm-cov export")

    metrics: dict[str, dict[str, int | float]] = {}
    for metric_key in ("lines", "branches", "regions", "functions"):
        raw = summary.get(metric_key)
        if not isinstance(raw, dict):
            raise ValueError(f"Missing {metric_key!r} metric for {target_relpath!r}")
        total = int(raw["count"])
        covered = int(raw["covered"])
        percent = 100.0 if total == 0 else round((covered / total) * 100.0, 2)
        metrics[metric_key] = {
            "covered": covered,
            "total": total,
            "percent": percent,
        }
    line_coverage = extract_llvm_cov_line_coverage(matched)
    if line_coverage:
        metrics["line_coverage"] = line_coverage
    return metrics


def extract_llvm_cov_line_coverage(file_entry: dict) -> dict[str, dict[str, int]]:
    """Extract per-line hit counts and branch totals from an llvm-cov export file entry."""
    line_hits: dict[int, int] = {}
    raw_segments = file_entry.get("segments")
    if isinstance(raw_segments, list):
        for seg in raw_segments:
            if not isinstance(seg, list) or len(seg) < 5:
                continue
            line_no = int(seg[0])
            count = int(seg[2])
            has_count = bool(seg[3])
            is_gap = bool(seg[5]) if len(seg) > 5 else False
            if not has_count or is_gap:
                continue
            prev = line_hits.get(line_no)
            line_hits[line_no] = count if prev is None else max(prev, count)

    branch_stats: dict[int, list[int]] = {}
    raw_branches = file_entry.get("branches")
    if isinstance(raw_branches, list):
        for branch in raw_branches:
            if not isinstance(branch, list) or len(branch) < 6:
                continue
            line_no = int(branch[0])
            true_count = int(branch[4])
            false_count = int(branch[5])
            bucket = branch_stats.setdefault(line_no, [0, 0])
            bucket[0] += int(true_count > 0) + int(false_count > 0)
            bucket[1] += 2

    all_lines = sorted(set(line_hits) | set(branch_stats))
    return {
        str(line_no): {
            "hits": line_hits.get(line_no, 0),
            "branches_covered": branch_stats.get(line_no, [0, 0])[0],
            "branches_total": branch_stats.get(line_no, [0, 0])[1],
        }
        for line_no in all_lines
    }


def aggregate_metrics(
    per_file: dict[str, dict[str, dict[str, int | float]]],
) -> dict[str, dict[str, int | float]]:
    totals: dict[str, dict[str, int | float]] = {}
    for metric_key in ("lines", "branches", "regions", "functions"):
        covered = sum(int(file_metrics[metric_key]["covered"]) for file_metrics in per_file.values())
        total = sum(int(file_metrics[metric_key]["total"]) for file_metrics in per_file.values())
        percent = 100.0 if total == 0 else round((covered / total) * 100.0, 2)
        totals[metric_key] = {
            "covered": covered,
            "total": total,
            "percent": percent,
        }
    return totals


def evaluate_thresholds(
    per_file: dict[str, dict[str, dict[str, int | float]]],
    thresholds: dict[str, float],
) -> list[str]:
    metric_map = (
        ("line", "lines"),
        ("branch", "branches"),
        ("region", "regions"),
        ("function", "functions"),
    )
    failures: list[str] = []
    for relpath, metrics in sorted(per_file.items()):
        for floor_name, metric_key in metric_map:
            floor = thresholds[floor_name]
            actual = float(metrics[metric_key]["percent"])
            covered = int(metrics[metric_key]["covered"])
            total = int(metrics[metric_key]["total"])
            if actual < floor:
                failures.append(
                    f"{relpath}: {floor_name} coverage {actual:.2f}% "
                    f"({covered}/{total}) is below floor {floor:.2f}%"
                )
    return failures


def _sanitizer_env() -> dict[str, str]:
    return {
        **os.environ,
        "UBSAN_OPTIONS": "print_stacktrace=1:halt_on_error=1",
        "ASAN_OPTIONS": "halt_on_error=1",
    }


def _export_cov_json(
    toolchain: Toolchain,
    binary: Path,
    profdata: Path,
    target_source: Path,
    repo_root: Path,
) -> dict:
    result = _run_checked(
        [
            *toolchain.llvm_cov,
            "export",
            "--format=text",
            str(binary),
            f"-instr-profile={profdata}",
            str(target_source),
        ],
        cwd=repo_root,
    )
    return json.loads(result.stdout)


def _run_adpf_suite(
    toolchain: Toolchain,
    repo_root: Path,
    work_dir: Path,
) -> tuple[str, dict[str, dict[str, int | float]]]:
    rel_target = "adpf/src/main/cpp/parchment_adpf.c"
    target_source = repo_root / rel_target
    test_source = repo_root / "adpf/src/test/cpp/parchment_adpf_host_test.c"
    stub_include = repo_root / "adpf/src/test/cpp/stub_include"

    cov_bin = work_dir / "parchment_adpf_cov"
    san_bin = work_dir / "parchment_adpf_san"
    profraw = work_dir / "parchment_adpf.profraw"
    profdata = work_dir / "parchment_adpf.profdata"

    base_cmd = [*toolchain.clang, *COMMON_CFLAGS, "-I", str(stub_include), str(test_source)]
    _run_checked([*base_cmd, *COVERAGE_CFLAGS, "-o", str(cov_bin)], cwd=repo_root)
    _run_checked([*base_cmd, *SANITIZER_CFLAGS, "-o", str(san_bin)], cwd=repo_root)

    _run_checked(
        [str(cov_bin)],
        cwd=repo_root,
        env={**os.environ, "LLVM_PROFILE_FILE": str(profraw)},
    )
    _run_checked([str(san_bin)], cwd=repo_root, env=_sanitizer_env())

    _run_checked(
        [*toolchain.llvm_profdata, "merge", "-sparse", str(profraw), "-o", str(profdata)],
        cwd=repo_root,
    )
    export_payload = _export_cov_json(toolchain, cov_bin, profdata, target_source, repo_root)
    return rel_target, parse_llvm_cov_summary(export_payload, rel_target)


def _verify_clock_invocation(
    binary: Path,
    case: ClockCase,
    *,
    cwd: Path,
    base_env: dict[str, str],
) -> None:
    result = subprocess.run(
        [str(binary), *case.args],
        cwd=cwd,
        env={**base_env, "FAULT": case.fault},
        capture_output=True,
        timeout=10,
    )
    if result.returncode != case.status:
        raise RuntimeError(
            f"clock case {case} exited with {result.returncode} (expected {case.status})\n"
            f"stderr: {result.stderr.decode('utf-8', errors='replace')}"
        )
    logged = case.status not in (2, 3) or case.fault == "post"
    expected_stderr = f"4 ParchmentCheck {case.args[0]}\n".encode() if logged else b""
    if result.stderr != expected_stderr:
        raise RuntimeError(
            f"clock case {case} stderr mismatch: got {result.stderr!r}, expected {expected_stderr!r}"
        )
    expected_stdout = (
        f"{case.args[0]} 1234 100 {case.times}\n".encode() if case.times is not None else b""
    )
    if result.stdout != expected_stdout:
        raise RuntimeError(
            f"clock case {case} stdout mismatch: got {result.stdout!r}, expected {expected_stdout!r}"
        )


def _run_clock_suite(
    toolchain: Toolchain,
    repo_root: Path,
    work_dir: Path,
) -> tuple[str, dict[str, dict[str, int | float]]]:
    rel_target = "checks/mosaic-trial/clock.c"
    target_source = repo_root / rel_target
    stub_include = repo_root / "checks/mosaic-trial/clock_test"

    cov_bin = work_dir / "clock_cov"
    san_bin = work_dir / "clock_san"
    profdata = work_dir / "clock.profdata"

    base_cmd = [
        *toolchain.clang,
        *COMMON_CFLAGS,
        "-D_POSIX_C_SOURCE=200809L",
        "-I",
        str(stub_include),
        str(target_source),
    ]
    _run_checked([*base_cmd, *COVERAGE_CFLAGS, "-o", str(cov_bin)], cwd=repo_root)
    _run_checked([*base_cmd, *SANITIZER_CFLAGS, "-o", str(san_bin)], cwd=repo_root)

    profraws: list[Path] = []
    san_env = _sanitizer_env()
    for index, case in enumerate(CLOCK_CASES):
        profraw = work_dir / f"clock_{index}.profraw"
        _verify_clock_invocation(
            cov_bin,
            case,
            cwd=repo_root,
            base_env={**os.environ, "LLVM_PROFILE_FILE": str(profraw)},
        )
        if profraw.is_file():
            profraws.append(profraw)
        _verify_clock_invocation(
            san_bin,
            case,
            cwd=repo_root,
            base_env=san_env,
        )

    if not profraws:
        raise RuntimeError("No .profraw files produced while running clock coverage suite")

    _run_checked(
        [
            *toolchain.llvm_profdata,
            "merge",
            "-sparse",
            *(str(path) for path in profraws),
            "-o",
            str(profdata),
        ],
        cwd=repo_root,
    )
    export_payload = _export_cov_json(toolchain, cov_bin, profdata, target_source, repo_root)
    return rel_target, parse_llvm_cov_summary(export_payload, rel_target)


def run_c_coverage(
    repo_root: Path,
    thresholds: dict[str, float],
    *,
    json_out: Path | None = None,
) -> dict:
    toolchain = discover_toolchain()
    per_file: dict[str, dict[str, dict[str, int | float]]] = {}
    with tempfile.TemporaryDirectory(prefix="parchment-c-cov-") as tmp_dir:
        work_dir = Path(tmp_dir)
        for runner in (_run_adpf_suite, _run_clock_suite):
            relpath, metrics = runner(toolchain, repo_root, work_dir)
            per_file[relpath] = metrics

    totals = aggregate_metrics(per_file)
    failures = evaluate_thresholds(per_file, thresholds)
    report = {
        "schema_version": 1,
        "language": "c",
        "tool": "llvm-cov",
        "sanitizers": ["address", "undefined"],
        "thresholds": thresholds,
        "files": per_file,
        "totals": totals,
        "failures": failures,
        "passed": not failures,
    }
    if json_out is not None:
        json_out.parent.mkdir(parents=True, exist_ok=True)
        json_out.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return report


def format_report_table(report: dict) -> str:
    lines = [
        "Native C coverage (Clang llvm-cov + ASan/UBSan):",
        f"{'File':<42} {'Lines':>14} {'Branches':>14} {'Regions':>14} {'Functions':>14}",
        "-" * 102,
    ]
    for relpath, metrics in sorted(report["files"].items()):
        lines.append(
            f"{relpath:<42} "
            f"{metrics['lines']['percent']:6.2f}% ({metrics['lines']['covered']}/{metrics['lines']['total']}) "
            f"{metrics['branches']['percent']:6.2f}% ({metrics['branches']['covered']}/{metrics['branches']['total']}) "
            f"{metrics['regions']['percent']:6.2f}% ({metrics['regions']['covered']}/{metrics['regions']['total']}) "
            f"{metrics['functions']['percent']:6.2f}% ({metrics['functions']['covered']}/{metrics['functions']['total']})"
        )
    totals = report["totals"]
    lines.append("-" * 102)
    lines.append(
        f"{'TOTAL':<42} "
        f"{totals['lines']['percent']:6.2f}% ({totals['lines']['covered']}/{totals['lines']['total']}) "
        f"{totals['branches']['percent']:6.2f}% ({totals['branches']['covered']}/{totals['branches']['total']}) "
        f"{totals['regions']['percent']:6.2f}% ({totals['regions']['covered']}/{totals['regions']['total']}) "
        f"{totals['functions']['percent']:6.2f}% ({totals['functions']['covered']}/{totals['functions']['total']})"
    )
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=REPO_ROOT,
        help="Repository root directory (defaults to this script's repository root).",
    )
    parser.add_argument(
        "--json-out",
        type=Path,
        default=None,
        help="Optional path to write normalized multi-dimensional coverage JSON.",
    )
    parser.add_argument("--min-line", type=float, default=DEFAULT_THRESHOLDS["line"])
    parser.add_argument("--min-branch", type=float, default=DEFAULT_THRESHOLDS["branch"])
    parser.add_argument("--min-region", type=float, default=DEFAULT_THRESHOLDS["region"])
    parser.add_argument("--min-function", type=float, default=DEFAULT_THRESHOLDS["function"])
    args = parser.parse_args(argv)

    thresholds = {
        "line": args.min_line,
        "branch": args.min_branch,
        "region": args.min_region,
        "function": args.min_function,
    }
    report = run_c_coverage(args.repo_root.resolve(), thresholds, json_out=args.json_out)
    print(format_report_table(report))
    if not report["passed"]:
        for failure in report["failures"]:
            print(f"FAIL: {failure}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
