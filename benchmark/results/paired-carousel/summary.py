#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Recompute the carousel tables or print all comparison rows with --json."""

import argparse
import json
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / "scripts"))
import compare_baseline as gate  # noqa: E402


def comparisons(device, directory):
    def capture(build, suffix=""):
        return gate.read_android(directory / f"pair{build}-{device}{suffix}.jsonl")

    old, new = capture("before"), capture("after")
    new_repeat, old_repeat = capture("after", "-reverse"), capture("before", "-reverse")
    for first, second in ((old, old_repeat), (new, new_repeat)):
        gate.require(first[0]["apkSha256"] == second[0]["apkSha256"], "Control APK changed")
    gate.require(old[0]["apkSha256"] != new[0]["apkSha256"], "Expected two builds")
    return {
        "Old first": list(gate.android(old, new)),
        "New first": list(gate.android(old_repeat, new_repeat)),
        "Old control": list(gate.android(old, old_repeat)),
        "New control": list(gate.android(new, new_repeat)),
    }


def tables(results):
    print("| Emulator | Comparison | Failures | Warnings |")
    print("| --- | --- | ---: | ---: |")
    for device, comparisons in results.items():
        for label, rows in comparisons.items():
            statuses = [row["status"] for row in rows]
            print(f"| {device} | {label} | {statuses.count('FAIL')} | {statuses.count('WARN')} |")

    print()
    print("| Emulator | Order | Mask | Draw P50 µs | Total P95 ms | Total P99 ms | PSS KiB | Overruns | Rate change in points |")
    print("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    for device, comparisons in results.items():
        for label in ("Old first", "New first"):
            for mask in ("Outline", "AGSL"):
                delta = {r["metric"]: r["delta"] for r in comparisons[label]
                         if r["subject"].endswith("-" + mask.lower())}
                print(f"| {device} | {label} | {mask} | {delta['drawMsP50'] * 1000:+.2f} "
                      f"| {delta['totalMsP95']:+.2f} "
                      f"| {delta['totalMsP99']:+.2f} | {delta['pssKb']:+,.1f} "
                      f"| {delta['overrunCount']:+} | {delta['overrunRatePct']:+.2f} |")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--json", action="store_true")
    parser.add_argument("--series", choices=("first", "verification", "draw-change", "final"), default="final")
    args = parser.parse_args()
    directory = HERE if args.series == "first" else HERE / args.series
    results = {device: comparisons(device.lower(), directory) for device in ("TV", "Phone")}
    if args.json:
        print(json.dumps(results, indent=2, allow_nan=False))
    else:
        tables(results)
