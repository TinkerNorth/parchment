#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Summarize matched, measured device trials. Output one JSON record per workload per file."""
import argparse
from collections import Counter, defaultdict
from itertools import permutations
import json
from pathlib import Path
from statistics import median


METRICS = (
    "p50_ms", "p95_ms", "p99_ms", "positive_overrun_p95_ms", "elapsed_ms", "frames",
    "creates", "binds", "layouts", "measures", "travel_px", "prime_travel_px",
    "main_thread_cpu_ns", "rich_text_cpu_ns", "rich_text_build_ns", "prefetch_binds",
    "parent_travel_px", "sibling_travel_px", "second_candidate_binds", "worker_cpu_ns", "worker_started", "worker_finished",
    "ui_prepared_binds", "ui_fallback_binds", "warmup_ui_prepared_binds",
    "warmup_worker_started", "warmup_worker_cpu_ns",
)


def arm_name(row):
    engine = row.get("arm_engine", row["engine"])
    if "arm" in row and "build" in row:
        if row["arm"] != f'{row["build"]}/{engine}':
            raise ValueError("Crossover arm disagrees with its build or engine")
        return f'{row["build"]}-{engine}'
    if "preparation" in row:
        return engine + ("-prepared" if row["preparation"] else "-ordinary")
    if "arm_count" in row:
        return engine + "-" + str(row["arm_count"])
    return engine


def ratio_summary(ratios):
    return {"median_p95_ratio": median(ratios), "lower_p95": sum(x < 1 for x in ratios),
            "pairs": len(ratios)}


def summarize(path):
    workloads = defaultdict(lambda: defaultdict(list))
    with path.open(encoding="utf-8") as stream:
        for line in stream:
            row = json.loads(line)
            key = (row.get("scene", "carousel"), row["workload"])
            workloads[key][row["iteration"], row.get("attempt", 0)].append(row)

    for (scene, workload), groups in sorted(workloads.items()):
        arms = defaultdict(list)
        reasons = Counter()
        accepted_iterations = set()
        warmups = 0
        rejected = 0
        rejected_warmups = 0
        expected_arms = None
        for (iteration, _attempt), rows in sorted(groups.items()):
            names = {arm_name(row) for row in rows}
            if expected_arms is None:
                expected_arms = names
            expected_count = 4 if "preparation" in rows[0] or "build" in rows[0] else 2
            if (len(rows) != expected_count or len(names) != len(rows) or names != expected_arms
                    or {row["order"] for row in rows} != set(range(expected_count))):
                raise ValueError(f"{path.name}: duplicate or incomplete comparison at {iteration}")
            flags = {row["comparable"] for row in rows}
            if len(flags) != 1:
                raise ValueError(f"{path.name}: inconsistent comparability at {iteration}")
            if not flags.pop():
                if iteration < 0:
                    rejected_warmups += 1
                else:
                    rejected += 1
                reasons.update(set(reason for row in rows for reason in row["comparison_failures"]))
                continue
            if iteration in accepted_iterations:
                raise ValueError(f"{path.name}: duplicate accepted comparison at {iteration}")
            accepted_iterations.add(iteration)
            if iteration < 0:
                warmups += 1
                continue
            for row in rows:
                arms[arm_name(row)].append(row)

        medians = {}
        for arm, rows in sorted(arms.items()):
            values = {key: median(row[key] for row in rows) for key in METRICS
                      if all(key in row for row in rows)}
            values["frames_total"] = sum(row["frames"] for row in rows)
            values["misses_total"] = sum(row["missed_deadline"] for row in rows)
            if "ui_prepared_binds" in values:
                values["ui_plus_worker_cpu_ns"] = median(row["main_thread_cpu_ns"] + row["worker_cpu_ns"]
                                                         for row in rows)
                for key in ("binds", "ui_prepared_binds", "ui_fallback_binds", "worker_started",
                            "worker_finished", "warmup_ui_prepared_binds"):
                    values[key + "_total"] = sum(row[key] for row in rows)
            medians[arm] = values

        comparisons = {}
        # Emit both directions. With an even sample count the median of inverse
        # ratios can differ from the inverse of the median.
        for left, right in permutations(sorted(arms), 2):
            ratios = [a["p95_ms"] / b["p95_ms"] for a, b in zip(arms[left], arms[right], strict=True)]
            comparisons[left + "/" + right] = ratio_summary(ratios)
        crossover = ("new-parchment", "new-recycler", "old-parchment", "old-recycler")
        if set(arms) == set(crossover):
            ratios = [(new_p["p95_ms"] / new_r["p95_ms"]) / (old_p["p95_ms"] / old_r["p95_ms"])
                      for new_p, new_r, old_p, old_r in zip(*(arms[name] for name in crossover), strict=True)]
            comparisons["(new-parchment/new-recycler)/(old-parchment/old-recycler)"] = ratio_summary(ratios)
        yield dict(file=path.name, scene=scene, workload=workload, measured=len(accepted_iterations) - warmups,
                   warmups=warmups, rejected_measured=rejected, rejected_warmups=rejected_warmups,
                   failures=dict(sorted(reasons.items())), medians=medians, comparisons=comparisons)


def summarize_native(path):
    cases = defaultdict(list)
    for line in path.read_text(encoding="utf-8").splitlines():
        row = json.loads(line)
        cases[row["phase"], row["mode"]].append(row)
    for (phase, mode), rows in sorted(cases.items()):
        keys = ("offset_px", "visible", "attached", "binds", "creates", "measures", "metadata",
                "elapsed_ns", "ui_cpu_ns", "position", "target", "top")
        values = {key: median(r[key] for r in rows) for key in keys
                  if all(isinstance(r.get(key), (int, float)) for r in rows)}
        yield dict(file=path.name, phase=phase, mode=mode, observations=len(rows), medians=values)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="*", type=Path)
    paths = parser.parse_args().files or sorted(Path(__file__).resolve().parent.glob("*.jsonl"))
    for path in paths:
        probe = path.stem.removeprefix("pixel-final-") in ("variable-extents", "finite-pattern")
        for summary in (summarize_native(path) if probe else summarize(path)):
            print(json.dumps(summary, sort_keys=True))


if __name__ == "__main__":
    main()
