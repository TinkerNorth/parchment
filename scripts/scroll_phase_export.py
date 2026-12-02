#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Export relative trial records and measured presentation timestamps from local Pixel captures."""
import argparse
from collections import Counter
import json
from pathlib import Path
import re

from scroll_phases import attribute, decoder, dense_endpoint, hold_frames

FIELDS = frozenset("""
apk_sha256 attached binds build cache_size clock_sample_span_ns comparable configured_cache creates
dropped_reports elapsed_ms end_px engine fingerprint fling_velocity_px_s frames input_dispatch
invalid_reports iteration layout_cache_builds layout_cache_capacity layout_cache_hits layout_cache_size
layouts measures missed_deadline missed_deadline_fraction order over_20ms p50_ms p95_ms p99_ms
parent_travel_px payload_binds positive_overrun_p95_ms positive_overrun_p99_ms prefetch_enabled
prime_travel_px producer_gap_ms refresh_hz requested_prefetch_count scene sibling_travel_px start_px
styled text_cpu_ns text_wall_ns travel_px turn_px updates visible_accessible_cards visible_card_pixels_sha256
visible_latency_ns workload presentations_during_hold after_final_change_during_hold
input_measurement requested_changing_moves delivered_changing_moves final_event_present_ns final_dispatch_present_ns
""".split())
FAILURES = ("missing FrameMetrics for draw", "missing actual presentation for token",
            "missing display frame for hold classification", "frame reports", "independent move count",
            "post-slop movement", "unattributed geometry", "dense final offset", "missing presented final offset",
            "final offset predates the last changing MOVE", "missing changing MotionEvent", "jump ordinals or labels",
            "layout cache accounting", "layout cache capacity", "updates or displacement",
            "payload bind", "independent gesture")
ARM = re.compile(r"(base|candidate|cache[0-9]+)/(recycler|parchment)")


def failure_category(message):
    if message == "visible pixel parity":
        return message
    arm, _, detail = message.partition(": ")
    if not ARM.fullmatch(arm):
        return "trial error"
    reason = next((failure for failure in FAILURES if detail == failure or
                   detail.startswith(failure + " ")), "trial error")
    return f"{arm}: {reason}"


def public_trial(row, actual, attempt):
    safe = {name: value for name, value in row.items() if name in FIELDS}
    safe["comparison_failures"] = [failure_category(e) for e in row["comparison_failures"]]
    safe["attempt"] = attempt
    phases = row.get("phase", {})
    frames = phases.get("frame", [])
    if not frames:
        return safe
    mono = min(min(f[0], f[2]) for f in frames)
    boot = mono + row["boot_minus_monotonic_ns"]
    tokens = {token: i for i, token in enumerate(dict.fromkeys(f[1] for f in frames), 1)}
    safe["boot_minus_monotonic_ns"] = 0
    for name in ("hold_start_ns", "up_ns"):
        safe[name] = row[name] - boot if row[name] else 0
    data = {"frame": [[f[0] - mono, tokens[f[1]], f[2] - mono, *f[3:]] for f in frames]}
    if "action" in phases:
        data["action"] = [[i, start - boot, target, before, dispatch - boot]
                          for i, start, target, before, dispatch in phases["action"]]
        data["draw"] = [[ts - mono, px, i] for ts, px, i in phases.get("draw", [])]
        data["surface"] = [[local, actual[token] - boot if isinstance(actual.get(token), int)
                            else actual.get(token, "unresolved")] for token, local in tokens.items()]
    if "ordinal" in phases:
        data["ordinal"] = phases["ordinal"]
    safe["phase"] = data
    verify_presentations(safe)
    return safe


def verify_presentations(row):
    phases = row.get("phase", {})
    if row.get("input_measurement") == "coalesced_endpoint" and "final_event_present_ns" in row:
        presented = dict(phases["surface"])
        replay = dense_endpoint(row, presented)
        if any(row[key] != value for key, value in replay.items()):
            raise ValueError("Relative presentation replay disagrees with the final offset")
        final = phases["action"][-1][1] + replay["final_event_present_ns"]
    elif "visible_latency_ns" in row:
        presented = dict(phases["surface"])
        delays = attribute(phases, presented)
        if delays != row["visible_latency_ns"]:
            raise ValueError("Relative presentation replay disagrees with the captured delays")
        final = None if delays[-1] is None else phases["action"][-1][1] + delays[-1]
    else:
        if row.get("comparable") and "action" in phases:
            raise ValueError("Accepted movement has no presentation delays")
        return
    if row["hold_start_ns"]:
        counts = hold_frames(row, presented, final)
        if any(row[key] != count for key, count in counts.items()):
            raise ValueError("Relative hold replay disagrees with the captured counts")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--verify", type=Path, help="verify an archived file offline")
    mode.add_argument("--capture", nargs=2, type=Path, metavar=("JSONL", "TRACE_DIR"),
                        action="append", help="primary capture, followed by any retries")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if args.verify:
        with args.verify.open() as stream:
            for line in stream:
                verify_presentations(json.loads(line))
        return
    if not args.output:
        parser.error("--output is required when exporting")
    attempts = Counter()
    with decoder() as parse, args.output.open("x") as output:
        for source, traces in args.capture:
            with source.open() as stream:
                for line in stream:
                    row = json.loads(line)
                    key = tuple(row[k] for k in ("workload", "iteration", "order", "build", "engine"))
                    directory = traces / "-".join(map(str, key))
                    path = directory / "raw.pftrace"
                    actual = parse(path) if row.get("phase", {}).get("action") else {}
                    result = public_trial(row, actual, attempts[key])
                    attempts[key] += 1
                    print(json.dumps(result, ensure_ascii=False, separators=(",", ":")), file=output)


if __name__ == "__main__":
    main()
