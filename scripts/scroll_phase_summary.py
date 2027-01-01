#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Summarize one crossover JSONL file using medians of accepted per-trial statistics."""
import argparse
from collections import defaultdict
import json
import math
from pathlib import Path
import statistics

from scroll_phases import draw_frames


def durations(result, prefix, values):
    values = sorted(v / 1_000_000 for v in values if v is not None)
    if values:
        result[prefix + "_p50_ms"] = statistics.median(values)
        result[prefix + "_p95_ms"] = values[math.ceil(.95 * len(values)) - 1]


def metrics(row):
    phases = row["phase"]
    workload = row["workload"]
    result = {"window_p95_ms": row["p95_ms"], "frames": row["frames"],
              "missed_deadline": row["missed_deadline"], "travel_px": row["travel_px"],
              "end_px": row["end_px"]}
    for field in ("binds", "payload_binds", "updates", "presentations_during_hold",
                  "after_final_change_during_hold", "layout_cache_size", "layout_cache_hits",
                  "layout_cache_builds"):
        if row.get(field) is not None:
            result[field] = row[field]
    if not phases.get("action"):
        if workload in ("change", "payloadChange"):
            for col, name in ((5, "layout_measure"), (6, "draw"), (9, "gpu")):
                durations(result, "update_" + name, [f[col] for f in phases.get("frame", [])])
        return result
    if row.get("input_measurement") == "coalesced_endpoint":
        result["requested_changing_moves"] = row["requested_changing_moves"]
        result["delivered_changing_moves"] = row["delivered_changing_moves"]
        result["final_event_present_ms"] = row["final_event_present_ns"] / 1e6
        result["final_dispatch_present_ms"] = row["final_dispatch_present_ns"] / 1e6
        return result
    latencies = row["visible_latency_ns"]
    result["observed_targets"] = sum(n is not None for n in latencies)
    result["changing_inputs" if workload != "jump" else "requested_jumps"] = len(latencies)
    if workload == "jump":
        # Each jump is separated by three callbacks. Only report a frame split when exactly
        # one window frame drew that destination after the request and before the next jump.
        frames = defaultdict(list)
        for ordinal, offset, frame in draw_frames(phases):
            if offset == phases["action"][ordinal][2]:
                frames[ordinal].append(frame)
        for group, indices in (("first_visits", range(2)), ("revisits", range(2, 16))):
            ordinals = [phases["ordinal"][i] for i in indices]
            durations(result, group + "_request_present", [latencies[i] for i in indices])
            for col, name in ((2, "binds"), (3, "measures"), (4, "layouts"), (7, "creates")):
                result[group + "_" + name] = sum(o[col] for o in ordinals)
            for col, name in ((5, "text_wall"), (6, "text_cpu"),
                              (8, "request_wall"), (9, "request_cpu")):
                if all(len(o) > col for o in ordinals):
                    durations(result, group + "_" + name, [o[col] for o in ordinals])
            if all(len(frames[i]) == 1 for i in indices):
                for col, name in ((3, "frame"), (5, "layout_measure"), (6, "draw"),
                                  (7, "sync"), (8, "command"), (9, "gpu"), (10, "unknown_delay")):
                    durations(result, group + "_" + name, [frames[i][0][col] for i in indices])
        return result
    # Keep the threshold-crossing sample separate from the remaining 16 equal 6px steps.
    if workload == "systemDrag":
        if len(phases["action"]) > 1:
            after_crossing = phases["action"][1][3]
            result["slop_crossing_px"] = after_crossing - phases["action"][0][3]
            result["post_slop_travel_px"] = row["end_px"] - after_crossing
        if latencies[0] is not None:
            result["first_event_present_ms"] = latencies[0] / 1e6
        delivery = [a[4] - a[1] for a in phases["action"]]
        durations(result, "after_slop_event_dispatch", delivery[1:])
        durations(result, "after_slop_event_present", latencies[1:])
        durations(result, "after_slop_dispatch_present",
                  [latency - delay for latency, delay in zip(latencies[1:], delivery[1:], strict=True)
                   if latency is not None])
    else:
        durations(result, "widget_dispatch_present", latencies)
    if row.get("boot_minus_monotonic_ns") is not None:
        origin = row["boot_minus_monotonic_ns"]
        start = phases["action"][0][1]
        hold = row["hold_start_ns"]
        up = row["up_ns"]
        for name, low, high in (("moving", start, hold), ("stationary", hold, up)):
            # On-frame dispatch may follow the intended vsync by a few ms. Classify the
            # synthetic first draw via its recorded action, not by the first event timestamp.
            if name == "moving" and workload != "systemDrag" and phases.get("draw"):
                low = min(low, phases["draw"][0][0] + origin)
            frame_times = [f[3] for f in phases["frame"] if low <= f[0] + origin < high]
            result[name + "_window_frames"] = len(frame_times)
            durations(result, name + "_window", frame_times)
    return result


def summarize(rows):
    groups = defaultdict(list)
    for row in rows:
        if row["iteration"] >= 0:
            groups["/".join(row[k] for k in ("workload", "build", "engine"))].append(row)
    summary = {}
    for key, group in groups.items():
        measured = [metrics(row) for row in group if row["comparable"]]
        values = defaultdict(list)
        for trial in measured:
            for name, value in trial.items():
                values[name].append(value)
        summary[key] = {name: round(statistics.median(sample), 4) for name, sample in values.items()}
        summary[key]["accepted_trials"] = len(measured)
        summary[key]["excluded_measured_trials"] = len(group) - len(measured)
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    args = parser.parse_args()
    with args.input.open() as src:
        print(json.dumps(summarize(map(json.loads, src)), indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
