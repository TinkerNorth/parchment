#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Run the release allocation suite on the caller's Java and gate every measured path."""

import json
from pathlib import Path
from statistics import median
import subprocess
import sys

BENCHMARK = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BENCHMARK / "scripts"))
import compare_baseline as comparison  # noqa: E402

BASELINE = BENCHMARK / "results/baselines/pre_overhaul_baseline.json"
REFERENCE = comparison.parse(BASELINE.read_text(encoding="utf-8"))["pure_jvm_allocation_probes"]
REPORT = BENCHMARK / "build/reports/allocation.json"
FLAG = "-XX:-DoEscapeAnalysis"
MAIN = "mobi.parchment.benchmark.AllocHotPathSuite"


def summarize(lines):
    """Require all trials in original order and keep even sub-centibyte allocations visible."""
    rows = []
    offset = 0
    for reference in REFERENCE["benchmarks"]:
        name = reference["name"]
        iters = reference["iters"]
        trials = reference["trials"]
        elapsed, allocated = [], []
        for line in lines[offset:offset + trials]:
            subject, warmup, count, nanos, size = line.split()
            if (subject, int(warmup), int(count)) != (name, iters // 5, iters):
                raise ValueError(f"Expected {name} with {iters // 5} warmups and {iters} iterations")
            if int(nanos) < 0 or int(size) < 0:
                raise ValueError(f"Invalid counters for {name}")
            elapsed.append(int(nanos) / iters)
            allocated.append(int(size))
        if len(elapsed) != trials:
            raise ValueError(f"Expected {trials} trials for {name}")
        offset += trials
        rows.append({
            "name": name, "iters": iters, "trials": trials,
            "median_ns_per_op": median(elapsed), "allocated_bytes_by_trial": allocated,
            **comparison.allocation_summary(allocated, iters),
        })
    if offset != len(lines):
        raise ValueError("Unexpected extra allocation trials")
    return rows


def main(classpath, java):
    REPORT.unlink(missing_ok=True)
    # HotSpot 21 can resolve symbols on the measuring thread during background
    # compilation under load. Keep synchronous compilation out of matched JDK 25 runs.
    runtime = subprocess.check_output([java, "--version"], text=True)
    options = [FLAG]
    if runtime.split()[1].split(".")[0] == "21":
        options.append("-Xbatch")
    process = subprocess.run([java, *options, "-cp", classpath, MAIN],
                             stdout=subprocess.PIPE, text=True, check=True)
    version, *lines = process.stdout.splitlines()
    capture = {
        "java_version": version, "jvm_flags": options,
        "methodology": REFERENCE["methodology"], "benchmarks": summarize(lines),
    }
    results = list(comparison.allocations(REFERENCE, capture))
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps(capture, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    print(f"Java {version} {' '.join(options)} — {REPORT}")
    for row in results:
        if row["status"] != "INFO":
            print(f'{row["status"]} {row["subject"]} {row["metric"]} '
                  f'{row["baseline"]} -> {row["candidate"]}')
    return 1 if any(row["status"] == "FAIL" for row in results) else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
