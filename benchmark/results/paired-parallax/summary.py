#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Print matched four-arm timing summaries from a paired benchmark JSON Lines file."""

import json
import statistics
import sys
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "scripts"))
from scroll_phases import dense_endpoint

ARMS = ("foreground", "static", "strip", "isolated")


def input_summary(rows):
    print("| Arm | Changing MOVEs delivered / requested | Final event to presentation | Final dispatch to presentation | App draws during stationary hold |")
    print("| --- | ---: | ---: | ---: | ---: |")
    for row in rows:
        actions = len(row["phase"].get("action", []))
        try:
            final_draws = [draw for draw in row["phase"]["draw"] if draw[1] == row["end_px"]]
            final_phase = dict(row["phase"], draw=final_draws)
            endpoint = dense_endpoint(dict(row, phase=final_phase), dict(final_phase["surface"]))
            event = f"{endpoint['final_event_present_ns'] / 1000000:.1f} ms"
            dispatch = f"{endpoint['final_dispatch_present_ns'] / 1000000:.1f} ms"
        except ValueError:
            event = dispatch = "Unresolved"
        print(f"| {row['paired_arm']} | {actions}/17 | {event} | {dispatch} | "
              f"{row['application_draws_during_hold']} |")


def summarize(path):
    rows = [json.loads(line) for line in path.read_text().splitlines()]
    if rows and "phase" in rows[0]:
        input_summary(rows)
        return
    blocks = defaultdict(list)
    for row in rows:
        if row["iteration"] >= 0:
            blocks[row["workload"], row["iteration"]].append(row)
    kept = defaultdict(list)
    for (workload, _), block in blocks.items():
        if {row["paired_arm"] for row in block} == set(ARMS) and all(row["complete_timing"] for row in block):
            for row in block:
                kept[workload, row["paired_arm"]].append(row)
    print("| Workload | Arm | Matched runs | Total P95 / P99 ms | Layout + draw P95 ms | GPU P95 ms | Missed deadlines | Process PSS MiB |")
    print("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    measured_workloads = {workload for workload, _ in blocks}
    for workload in ("steady", "reverse", "jump"):
        if workload not in measured_workloads:
            continue
        for arm in ARMS:
            rows = kept[workload, arm]
            if not rows:
                print(f"| {workload} | {arm} | 0 | — | — | — | — | — |")
                continue
            def median(name, rows=rows):
                return statistics.median(row[name] for row in rows)
            missed = sum(row["missed_deadline"] for row in rows)
            frames = sum(row["frames"] for row in rows)
            print(f"| {workload} | {arm} | {len(rows)} | {median('p95_ms'):.1f} / {median('p99_ms'):.1f} | "
                  f"{median('layout_draw_p95_ms'):.2f} | {median('gpu_p95_ms'):.1f} | "
                  f"{missed}/{frames} | {median('process_pss_kib') / 1024:.1f} |")


if __name__ == "__main__":
    for name in sys.argv[1:]:
        summarize(Path(name))
