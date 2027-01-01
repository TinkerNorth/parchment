#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Summarize complete measured blocks in styled-prefetch runner JSONL."""
import argparse
import json
from collections import defaultdict
from pathlib import Path
from statistics import median


def report(path):
    blocks = defaultdict(dict)
    prepared = None
    for line in path.read_text().splitlines():
        row = json.loads(line)
        if row.get("iteration", -1) < 0 or not row.get("comparable"):
            continue
        is_prepared = "preparation" in row
        if prepared is not None and prepared != is_prepared:
            raise ValueError("Use a separate sample file for each experiment.")
        prepared = is_prepared
        label = ((row["engine"], "prepared" if row["preparation"] else "fallback")
                 if is_prepared else (row["engine"], str(row["arm_count"])))
        key = (row["workload"], row["iteration"], row["attempt"])
        if label in blocks[key]:
            raise ValueError(f"Duplicate arm {label} for block {key}")
        blocks[key][label] = row
    if not blocks:
        raise ValueError("No comparable measured blocks")
    workloads = sorted({key[0] for key in blocks})
    for workload in workloads:
        group = [rows for key, rows in blocks.items() if key[0] == workload]
        labels = set(group[0])
        if len(labels) != (4 if prepared else 2) or any(set(rows) != labels for rows in group):
            raise ValueError("Incomplete measured block")
        print(f"\n{workload} — {len(group)} measured blocks")
        for label in sorted(labels):
            samples = [rows[label] for rows in group]
            ms = lambda key, samples=samples: round(median(row.get(key, 0) for row in samples) / 1e6, 3)
            summary = {
                "binds": median(row["binds"] for row in samples),
                "prepared_binds": median(row.get("ui_prepared_binds", 0) for row in samples),
                "worker_started": median(row.get("worker_started", 0) for row in samples),
                "second_candidate_binds": median(row["second_candidate_binds"] for row in samples),
                "ui_cpu_ms": ms("main_thread_cpu_ns"),
                "ui_text_cpu_ms": ms("rich_text_cpu_ns"),
                "worker_cpu_ms": ms("worker_cpu_ns"),
                "ui_plus_worker_cpu_ms": round(median(row["main_thread_cpu_ns"] + row.get("worker_cpu_ns", 0) for row in samples) / 1e6, 3),
                "frame_p95_ms": round(median(row["p95_ms"] for row in samples), 3),
                "missed_frames": sum(row["missed_deadline"] for row in samples),
                "frames": sum(row["frames"] for row in samples),
            }
            print("/".join(label), json.dumps(summary))
        pairs = [((engine, "prepared"), (engine, "fallback")) for engine in ("parchment", "recycler")] if prepared else [(next(label for label in labels if label[1] == "2"), next(label for label in labels if label[1] == "1"))]
        for treatment, control in pairs:
            ratios = [rows[treatment]["p95_ms"] / rows[control]["p95_ms"] for rows in group]
            print(f"{'/'.join(treatment)} / {'/'.join(control)} P95 ratio {median(ratios):.4f}, lower in {sum(x < 1 for x in ratios)}/{len(ratios)} blocks")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("samples", type=Path)
    report(parser.parse_args().samples)
