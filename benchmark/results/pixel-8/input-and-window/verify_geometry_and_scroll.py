#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Check and tabulate the finite-grid, variable-extent and standard scroll experiments."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
from statistics import median
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[3] / "scripts"))
from scroll_benchmark import WORKLOADS, compare

BUILDS = ("before", "after")
BLOCKS = ("before-1", "after-1", "after-2", "before-2")
EMU_BLOCKS = ("base-1", "current-1", "current-2", "base-2")
SCENES = ("list", "carousel")
GRID_MODES = ("CORE", "PATTERN", "STOCK_GRID")
GRID_STEPS = dict(forward=51, reverse=23, interior=26, interior_reverse=23,
                  boundary=49, boundary_reverse=23, jump=48023)
EXTENT_MODES = ("MEASURED", "INDEXED", "ANDROIDX")
EXTENT_STEPS = dict(cold_forward=48013, warm_reverse=0, warm_forward=48013)
MATRIX_FIELDS = frozenset(
    (
        "apk_sha256", "attached", "attempt", "binds", "cache_size", "comparable",
        "comparison_failures", "creates", "dropped_reports", "elapsed_ms", "emulator",
        "end_px", "engine", "fingerprint", "fling_velocity_px_s", "frames",
        "invalid_reports", "iteration", "label", "layouts", "measures",
        "missed_deadline", "missed_deadline_fraction", "model", "order", "over_20ms",
        "p50_ms", "p95_ms", "p99_ms", "positive_overrun_p95_ms",
        "positive_overrun_p99_ms", "refresh_hz", "requested_cache_size",
        "requested_prefetch_count", "scene", "start_px", "travel_px", "trial_error",
        "turn_px", "updates", "workload",
    )
)
LOCAL_FIELDS = {"serial", "host_load_1min_at_start", "host_logical_cpus"}


def check(condition, message):
    if not condition:
        raise ValueError(message)


def json_lines(path, logcat=False):
    records = []
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if not line.strip() or logcat and line.startswith("--------- beginning of "):
            continue
        try:
            records.append(json.loads(line))
        except ValueError as error:
            raise ValueError(f"{path.name}:{number}: {error}") from error
    return records


def dump(path, rows):
    path.write_text("".join(json.dumps(row, sort_keys=True, separators=(",", ":")) + "\n"
                            for row in rows))


def native(rows, build):
    """Check the exact sequence, including every timed call and untimed snap."""
    grid = []
    extents = []
    it = iter(rows)
    common = {"mode", "phase", "offset_px", "visible", "binds", "elapsed_ns", "ui_cpu_ns"}
    for trial in range(12):
        direction = 1 if trial // 3 % 2 == 0 else -1
        for order in range(3):
            mode = GRID_MODES[(trial + direction * order) % 3]
            for phase, offset in GRID_STEPS.items():
                row = next(it, {})
                key = build, trial, order, mode, phase
                check(set(row) == common | {"trial", "order", "attached"}, str(key))
                check((row["trial"], row["order"], row["mode"], row["phase"], row["offset_px"])
                      == (trial, order, mode, phase, offset), str(key))
                visible = 2 * ((offset + 191) // 80 - offset // 80 + 1)
                check(row["visible"] == visible <= row["attached"] <= 8, str(key))
                check(row["elapsed_ns"] > 0 and row["ui_cpu_ns"] > 0 and row["binds"] >= 0,
                      str(key))
                grid.append(dict(build=build, **row))
            if mode == "PATTERN":
                snap = next(it, {})
                check(snap == dict(mode=mode, phase="snap", position=1202, top=0),
                      f"{build} missing exact snap after trial {trial}")
                grid.append(dict(build=build, **snap))
    for run in range(3):
        for order in range(3):
            mode = EXTENT_MODES[(run + order) % 3]
            for phase, offset in EXTENT_STEPS.items():
                row = next(it, {})
                key = build, run, mode, phase
                check(set(row) == common | {"round", "creates", "measures", "metadata"}, str(key))
                check((row["round"], row["mode"], row["phase"], row["offset_px"])
                      == (run, mode, phase, offset), str(key))
                check(row["visible"] == (5 if offset == 0 else 6), str(key))
                check(row["metadata"] == (4096 if mode == "INDEXED" and phase == "cold_forward"
                                          else 0), str(key))
                check(row["elapsed_ns"] > 0 and row["ui_cpu_ns"] > 0 and
                      min(row["creates"], row["measures"], row["binds"]) >= 0, str(key))
                extents.append(dict(build=build, **row))
    check(next(it, None) is None, f"{build} unexpected extra native observations")
    return grid, extents


def scrub(row):
    unknown = set(row) - MATRIX_FIELDS - LOCAL_FIELDS
    check(not unknown, f"Review unidentified matrix fields before export: {sorted(unknown)}")
    clean = {k: v for k, v in row.items() if k in MATRIX_FIELDS}
    if "trial_error" in clean:
        clean["trial_error"] = True
    return clean


def matrix(rows, emulator=False):
    fingerprints = {(r["model"], r["fingerprint"], r["emulator"]) for r in rows}
    check(len(fingerprints) == 1 and all(v[2] == emulator for v in fingerprints),
          "Expected a single device of the specified type")
    blocks = EMU_BLOCKS if emulator else BLOCKS
    apk_hashes = []
    for build in (block.split("-")[0] for block in blocks[:2]):
        hashes = {r["apk_sha256"] for r in rows if r["label"].split("-")[0] == build}
        check(len(hashes) == 1, f"Expected one APK throughout {build}")
        apk_hashes.append(hashes.pop())
    check(apk_hashes[0] != apk_hashes[1], "Expected distinct baseline and candidate APKs")
    grouped = defaultdict(list)
    for row in rows:
        check(not set(row) - MATRIX_FIELDS, "Unexpected fields in public matrix")
        if "trial_error" not in row:
            check(row["frames"] >= 0 and row["refresh_hz"] > 0, "Invalid frame count or refresh rate")
            if row["frames"]:
                check(0 <= row["missed_deadline"] <= row["frames"] and
                      0 <= row["p50_ms"] <= row["p95_ms"] <= row["p99_ms"], "Invalid frame metrics")
            if row["engine"] == "parchment":
                check(row["requested_cache_size"] == 2, "Unexpected requested bound-tile cache")
        grouped[row["label"], row["scene"], row["workload"], row["iteration"]].append(row)
    accepted = defaultdict(list)
    counts = Counter()
    expected_sequence = []
    for block in blocks:
        for scene in SCENES:
            for workload in WORKLOADS:
                for iteration in (-1, 0, 1):
                    key = block, scene, workload, iteration
                    group = grouped.pop(key, [])
                    check(len(group) in (2, 4, 6), f"Missing or incomplete attempts {key}")
                    expected_sequence.extend(group)
                    expected_order = ("recycler", "parchment") if iteration % 2 else (
                        "parchment", "recycler")
                    category = "warmup" if iteration < 0 else "measured"
                    for attempt in range(len(group) // 2):
                        pair = group[2 * attempt:2 * attempt + 2]
                        check(tuple(r["engine"] for r in pair) == expected_order, str(key))
                        for order, row in enumerate(pair):
                            check((row["order"], row["attempt"]) == (order, attempt), str(key))
                        failures = compare(*pair)
                        for row in pair:
                            check(row["comparison_failures"] == failures
                                  and row["comparable"] == (not failures), str(key))
                        counts[category, "rejected" if failures else "accepted"] += 1
                        retriable = failures and set(failures) <= {
                            "frames", "dropped_reports", "invalid_reports"}
                        must_retry = bool(retriable) and attempt < 2
                        check(must_retry == (2 * attempt + 2 < len(group)),
                              f"Unexpected or missing retry {key}")
                        if not failures and iteration >= 0:
                            prefix = block.split("-")[0], scene, workload
                            accepted[prefix].append({r["engine"]: r for r in pair})
                    if failures:
                        counts[category, "no accepted pair"] += 1
    check(not grouped, "Unexpected block, scene, workload or iteration")
    check(expected_sequence == rows, "Matrix records out of capture order")
    return accepted, counts


def import_matrix(source, dest, emulator):
    devices = set()
    standard = []
    for block in EMU_BLOCKS if emulator else BLOCKS:
        records = json_lines(source / f"matrix-{block}.jsonl")
        check(all(row["label"] == block for row in records), f"Mislabeled {block} input")
        devices.update(row["serial"] for row in records)
        standard.extend(scrub(r) for r in records)
    check(len(devices) == 1, "Expected the same device for all matrix blocks")
    matrix(standard, emulator)
    dest.mkdir(parents=True, exist_ok=True)
    dump(dest / "scroll-matrix.jsonl", standard)


def import_results(source, dest):
    grid, extents = [], []
    for label, build in zip(("base", "head"), BUILDS, strict=True):
        status = (source / f"{label}-instrument.log").read_text()
        check("OK (2 tests)" in status and "FAILURES" not in status, f"{label} instrumentation")
        operations = json_lines(source / f"{label}-operations.log", logcat=True)
        g, e = native(operations, build)
        grid.extend(g)
        extents.extend(e)
    import_matrix(source, dest, False)
    dump(dest / "finite-grid.jsonl", grid)
    dump(dest / "variable-extents.jsonl", extents)


def rounded_median(values):
    return round(median(values), 3)


def summarize_native(dest):
    grid = json_lines(dest / "finite-grid.jsonl")
    extents = json_lines(dest / "variable-extents.jsonl")
    for build in BUILDS:
        records = [dict(row) for row in grid + extents if row["build"] == build]
        for r in records:
            del r["build"]
        native(records, build)
    check(len(grid) == 528 and len(extents) == 54, "Unexpected native observation total")
    print("GRID and EXTENTS: median UI CPU ms / elapsed ms / binds")
    for records, modes, steps in ((grid, GRID_MODES, GRID_STEPS),
                                  (extents, EXTENT_MODES, EXTENT_STEPS)):
        for phase in steps:
            for mode in modes:
                values = []
                for build in BUILDS:
                    sample = [r for r in records if (r["build"], r["phase"], r["mode"])
                              == (build, phase, mode)]
                    cpu = median(r["ui_cpu_ns"] for r in sample) / 1e6
                    elapsed = median(r["elapsed_ns"] for r in sample) / 1e6
                    values.append((round(cpu, 4), round(elapsed, 4), median(r["binds"] for r in sample)))
                print(phase, mode, *values)


def summarize_matrix(dest, emulator):
    raw = json_lines(dest / "scroll-matrix.jsonl")
    accepted, counts = matrix(raw, emulator)
    print("ATTEMPTS", dict(counts))
    print("MATRIX: P / RV median P95 ms, pairwise median P/RV, P faster / accepted, median binds")
    for scene in SCENES:
        for w in WORKLOADS:
            for build in (("base", "current") if emulator else BUILDS):
                pairs = accepted[build, scene, w]
                if not pairs:
                    print(build, scene, w, "NO ACCEPTED PAIRS")
                    continue
                p = [r["parchment"] for r in pairs]
                rv = [r["recycler"] for r in pairs]
                ratios = [a["p95_ms"] / b["p95_ms"] for a, b in zip(p, rv, strict=True)]
                print(build, scene, w, rounded_median(r["p95_ms"] for r in p),
                      rounded_median(r["p95_ms"] for r in rv), rounded_median(ratios), f"{sum(r < 1 for r in ratios)}/{len(ratios)}",
                      median(r["binds"] for r in p), median(r["binds"] for r in rv))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--import-from", dest="source", type=Path,
                        help="validate, scrub and export the recorded device logs before verification")
    parser.add_argument("--emulator-matrix", action="store_true",
                        help="verify the API 37 virtual release matrix")
    parser.add_argument("--directory", type=Path)
    args = parser.parse_args()
    dest = args.directory or (HERE.parents[1] / "emulator-input-and-window" if args.emulator_matrix else HERE)
    if args.emulator_matrix:
        if args.source:
            import_matrix(args.source, dest, True)
    else:
        if args.source:
            import_results(args.source, dest)
        summarize_native(dest)
    summarize_matrix(dest, args.emulator_matrix)
