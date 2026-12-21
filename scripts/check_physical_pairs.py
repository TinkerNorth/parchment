#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Check the two physical release-suite passes before comparing their records."""

import argparse
import importlib.util
import math
from pathlib import Path
import re


RUNNER = Path(__file__).resolve().parents[1] / "benchmark/scripts/suite.py"
spec = importlib.util.spec_from_file_location("parchment_release_suite", RUNNER)
suite = importlib.util.module_from_spec(spec)
spec.loader.exec_module(suite)


def device(row):
    keys = ("fingerprint", "deviceModel", "sdkInt", "targetSdk")
    result = {key: row.get(key) for key in keys}
    for key in ("fingerprint", "deviceModel"):
        value = result[key]
        if not isinstance(value, str) or value.strip().lower() in ("", "unknown"):
            raise ValueError(f"Missing {key}")
        if suite.classify_android_environment(is_qemu=False, model=value) == "emulator":
            raise ValueError(f"{key} identifies an emulator")
    for key in ("sdkInt", "targetSdk"):
        if type(result[key]) is not int or result[key] < 31:
            raise ValueError(f"Invalid {key} for the API 31+ benchmark")
    return result


def check_metrics(row, label, rate):
    fields = (*suite.ANDROID_REQUIRED_NUMERIC_FIELDS, "refreshRateHz", "inputToVisibleMs", "timeToSettleMs")
    for field in fields:
        value = row.get(field)
        if type(value) not in (int, float) or not math.isfinite(value) or value < 0:
            raise ValueError(f"{label}: invalid {field}")
    for field in ("pssKb", "overrunCount"):
        if type(row[field]) is not int:
            raise ValueError(f"{label}: expected integer {field}")
    if abs(row["refreshRateHz"] - rate) >= 0.5:
        raise ValueError(f"{label}: refreshRateHz does not round unambiguously to {rate} Hz")
    if not row["p50Ms"] <= row["p95Ms"] <= row["p99Ms"]:
        raise ValueError(f"{label}: inconsistent p50Ms, p95Ms and p99Ms")


def check_pass(rows, track, rate, release_axes, identity):
    plan = suite.build_execution_plan(
        tracks=[track, "recycler-control"], workloads=suite.WORKLOADS,
        iterations=5, include_release_axes=release_axes,
    )
    if len(rows) != len(plan):
        raise ValueError(f"{track}: expected {len(plan)} rows, got {len(rows)}")
    digest = rows[0].get("apkSha256")
    if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise ValueError(f"{track}: invalid apkSha256")
    common = dict(
        identity, apkSha256=digest, schemaVersion=1, environment="physical-hardware",
        motionMode="real-motion", animationScale=float(suite.target_animation_scale("real-motion")),
        requestedRefreshRateHz=rate, thermalStatus="NONE", droppedFrames=0,
        cacheSize=2, prefetchCount=1,
    )
    for number, (row, step) in enumerate(zip(rows, plan), 1):
        label = f"{track} row {number}"
        expected = {**common, **step}
        expected["artifactTrack"] = expected.pop("track")
        expected["engine"] = "recycler" if step["track"] == "recycler-control" else "parchment"
        for key, wanted in expected.items():
            value = row.get(key)
            if value != wanted or isinstance(value, bool) or (type(wanted) is int and type(value) is not int):
                raise ValueError(f"{label}: unexpected {key}")
        check_metrics(row, label, rate)
    report = suite.validate_records(rows, expected_refresh_rate_hz=rate)
    if report["errors"] or report["warnings"]:
        raise ValueError(f"{track}: " + (report["errors"] + report["warnings"])[0])
    return digest


def check(candidate, baseline, rate, release_axes=False):
    if not candidate:
        raise ValueError("Missing candidate pass")
    identity = device(candidate[0])
    current = check_pass(candidate, "candidate", rate, release_axes, identity)
    prior = check_pass(baseline, "baseline-3.0.0", rate, release_axes, identity)
    if current == prior:
        raise ValueError("Candidate and baseline share an apkSha256")
    for start in range(0, len(candidate), 2):
        pair = candidate[start:start + 2] + baseline[start:start + 2]
        distances = [row.get("scrollDistancePx") for row in pair]
        if any(type(n) is not int or n < 0 or n != distances[0] for n in distances):
            raise ValueError(f"Invalid or unmatched scrollDistancePx at rows {start + 1} and {start + 2}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--refresh-rate", type=int, choices=suite.VALID_REFRESH_RATES, required=True)
    parser.add_argument("--release-axes", action="store_true", help="Require the extra warm release scenarios")
    parser.add_argument("candidate", type=Path)
    parser.add_argument("baseline", type=Path)
    args = parser.parse_args()
    try:
        candidate = suite.load_jsonl([args.candidate])
        baseline = suite.load_jsonl([args.baseline])
        check(candidate, baseline, args.refresh_rate, args.release_axes)
    except (OSError, ValueError, OverflowError) as error:
        parser.error(str(error))
    print(f"Verified {len(candidate) + len(baseline)} records against the {args.refresh_rate} Hz paired plan.")


if __name__ == "__main__":
    main()
