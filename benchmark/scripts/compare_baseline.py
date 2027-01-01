#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Compare schema-1 release captures, plus optional matched Android ABBA JSONL files.

Exit 0 for PASS/WARN, 1 for a regression, 2 for malformed or incomparable inputs.
Effect sizes and block pairing apply only to raw Android observations.
No Android evidence is inferred from the host.
"""

import argparse
from collections import defaultdict
from decimal import Decimal
import json
import math
from pathlib import Path
from statistics import mean, median
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import phase14_ab  # noqa: E402
import suite  # noqa: E402
from benchmark_schema import (  # noqa: E402
    CORE, GALLERY, MIN_BLOCKS, SCENARIOS as SCENARIOS, android_configuration, arm_groups, check_tracker_window,
    label, number, parse, read_android, require, trial_metrics,
)

BUDGETS = HERE.parents[1] / "checks/budgets/footprint.json"
COUNTERS = ("creates", "binds", "measures", "layouts", "invalidations")
TIMED_PHASES = ("totalMs", "gpuMs", "layoutMeasureMs")
# These paths allocated in the pre-overhaul capture. Its values still describe
# the measured deltas but cannot establish a steady-state budget for them.
ZERO_MEDIAN_PROBES = {
    "spatial.masonry_10k_visible_window_query",
    "spatial.justified_10k_visible_window_query",
    "compose_native.projected_bounds_12cards",
    "compose_native.viewability_12items_same_window",
    "compose_native.playback_focus_12items_same_window",
    "compose_native.playback_focus_12items_sliding_window",
}
APK_FIELDS = (
    "apk_bytes", "total_dex_bytes", "total_method_ids_size",
    "parchment_library_defined_classes", "parchment_library_defined_methods",
    "parchment_library_dex_bytes",
)


def mapping(row, key):
    value = row.get(key)
    require(isinstance(value, dict), f"Expected object for {key}")
    return value


def paired(before, after, section):
    """Only iterate after checking coverage, so missing records never become zeroes."""
    require(before and before.keys() <= after.keys(),
            f"{section} is empty or missing rows {sorted(before.keys() - after.keys())}")
    for name in sorted(before):
        yield name, mapping(before, name), mapping(after, name)


def delta(subject, metric, old, new, status="INFO", **details):
    change = new - old
    return {
        "subject": subject, "metric": metric, "baseline": old, "candidate": new,
        "delta": change, "percent": change * 100 / old if old > 0 else None,
        "status": status, **details,
    }


def limit(value, ceiling):
    return "FAIL" if value > ceiling else "PASS"


def overlaps(a, b):
    return max(a["q1"], b["q1"]) <= min(a["q3"], b["q3"])


def footprints(before, after):
    budgets = mapping(parse(BUDGETS.read_text(encoding="utf-8")), "modules")
    require(before.keys() == after.keys() == budgets.keys(), "Module/budget inventory mismatch")
    for name, a, b in paired(before, after, "module_footprints"):
        budget = budgets[name]
        for metric in ("archive_bytes", "runtime_deps", "dex_methods", "dex_bytes"):
            if metric.startswith("dex_") and budget["max_dex_methods"] is None:
                require(metric in a and metric in b and a[metric] is b[metric] is None,
                        f"{name} is a JAR without {metric}")
                continue
            minimum = 0 if metric == "runtime_deps" else 1
            old, new = (number(r, metric, integer=True, minimum=minimum) for r in (a, b))
            ceiling = budget.get("max_" + metric)
            status = limit(new, ceiling) if ceiling is not None else "INFO"
            yield delta(name, metric, old, new, status, ceiling=ceiling)
        old, new = (mapping(r, "so_bytes_per_abi") for r in (a, b))
        require(old.keys() <= new.keys(), f"{name} missing native libraries")
        for path in sorted(new):
            size = number(new, path, integer=True, minimum=1)
            previous = number(old, path, integer=True, minimum=1) if path in old else 0
            ceiling = budget["max_so_bytes_per_abi"]
            yield delta(name, path, previous, size, limit(size, ceiling), ceiling=ceiling)


def verify_apk(name, report, libraries):
    """Reconcile the reported retained code with the class owners and DEX headers."""
    files = report.get("dex_files")
    require(isinstance(files, list) and len(files) == number(report, "dex_file_count", integer=True, minimum=1)
            and all(isinstance(row, dict) for row in files), f"{name} incomplete DEX inventory")
    names = {label(row, "name") for row in files}
    require("classes.dex" in names and len(names) == len(files), f"{name} invalid DEX names")
    for field in ("dex_bytes", "method_ids_size", "class_defs_size", "field_ids_size", "string_ids_size"):
        require(sum(number(row, field, integer=True) for row in files)
                == number(report, "total_" + field, integer=True), f"{name} inconsistent total_{field}")
    classes = number(report, "apk_defined_classes", integer=True, minimum=1)
    methods = number(report, "apk_defined_methods", integer=True, minimum=1)
    require(classes == report["total_class_defs_size"] and methods <= report["total_method_ids_size"],
            f"{name} inconsistent APK totals")
    modules = mapping(report, "by_module")
    app = name.removesuffix("_release") + "_app"
    require(app in modules and modules.keys() <= libraries | {app}, f"{name} invalid R8 owners")
    for module in modules:
        require(mapping(modules, module).get("is_parchment_library") is (module in libraries),
                f"{name} incorrect library attribution for {module}")
    for field, total in (("defined_classes", classes), ("defined_methods", methods),
                         ("dex_bytes", report["total_dex_bytes"])):
        retained = sum(number(owner, field, integer=True) for owner in modules.values()
                       if owner["is_parchment_library"])
        require(retained == number(report, "parchment_library_" + field, integer=True, minimum=1)
                <= number(report, "parchment_namespace_" + field, integer=True) <= total,
                f"{name} inconsistent retained {field}")


def apks(before, after):
    expected = {"r8_consumer_release", "sample_release", "showcase_release"}
    require(before.keys() == after.keys() == expected, "R8 APK inventory mismatch")
    budgets = mapping(parse(BUDGETS.read_text(encoding="utf-8")), "modules")
    libraries = {name for name, config in budgets.items() if config["max_dex_methods"] is not None}
    for name, a, b in paired(before, after, "r8_release_apks"):
        verify_apk(name, a, libraries)
        verify_apk(name, b, libraries)
        for metric in APK_FIELDS:
            old, new = (number(r, metric, integer=True, minimum=1) for r in (a, b))
            status = "INFO"
            if metric == "parchment_library_dex_bytes":
                status = "FAIL" if 100 * new > 105 * old else "WARN" if 100 * new > 102 * old else "PASS"
            yield delta(name, metric, old, new, status)


def compose(before, after):
    expected = {"parchment_compose_native", "showcase"}
    require(before.keys() == after.keys() == expected, "Compose metrics module mismatch")
    for name, a, b in paired(before, after, "compose_compiler_metrics"):
        for metric in ("public_api_classes_unstable", "public_api_classes_runtime",
                       "check_compose_metrics_exit_code"):
            old, new = (number(r, metric, integer=True) for r in (a, b))
            yield delta(name, metric, old, new, limit(new, 0))
        key = "named_composables_restartable_non_skippable"
        require(all(isinstance(r.get(key), list) for r in (a, b)), f"Expected list for {key}")
        yield delta(name, key, len(a[key]), len(b[key]), limit(len(b[key]), 0))


def junit(before, after):
    expected = {"benchmark_debug_unit_tests", "compose_native_targeted_perf_tests",
                "library_targeted_perf_tests"}
    require(before.keys() == after.keys() == expected, "JUnit groups mismatch")
    for group, a, b in paired(before, after, "junit_verification"):
        require(a and a.keys() <= b.keys(), f"Missing {group} test classes {sorted(a.keys() - b.keys())}")
        for key in ("tests", "errors", "failures", "skipped"):
            totals = []
            for classes in (a, b):
                totals.append(sum(number(mapping(classes, name), key, integer=True,
                                         minimum=1 if key == "tests" else 0) for name in classes))
            old, new = totals
            status = limit(new, 0) if key != "tests" else "INFO"
            yield delta(group, key, old, new, status)


def allocation_summary(counts, iters):
    per_op = [count / iters for count in counts]
    return {
        "min_bytes_per_op": min(per_op),
        "median_bytes_per_op": median(per_op),
        "max_bytes_per_op": max(per_op),
    }


def probes(data):
    flags = data.get("jvm_flags")
    require(isinstance(flags, list) and all(isinstance(f, str) for f in flags)
            and "-XX:-DoEscapeAnalysis" in flags
            and "-XX:+DoEscapeAnalysis" not in flags, "Expected disabled JVM escape analysis")
    benchmarks = data.get("benchmarks")
    require(isinstance(benchmarks, list) and len(benchmarks) >= 14, "Missing allocation probes")
    indexed = {}
    for row in benchmarks:
        require(isinstance(row, dict), "Invalid allocation probe")
        name = label(row, "name")
        require(name not in indexed, f"Duplicate allocation probe {name}")
        trials = number(row, "trials", integer=True, minimum=5)
        iters = number(row, "iters", integer=True, minimum=5000)
        number(row, "median_ns_per_op")
        require(number(row, "min_bytes_per_op") <= number(row, "median_bytes_per_op")
                <= number(row, "max_bytes_per_op"), f"{name} invalid allocation range")
        if "allocated_bytes_by_trial" in row:
            counts = row["allocated_bytes_by_trial"]
            require(isinstance(counts, list) and len(counts) == trials
                    and all(type(count) is int and 0 <= count < 2**63 for count in counts),
                    f"{name} invalid allocated_bytes_by_trial")
            for key, expected in allocation_summary(counts, iters).items():
                require(row[key] == expected, f"{name} {key} disagrees with allocated_bytes_by_trial")
        indexed[name] = row
    require(indexed.keys() >= ZERO_MEDIAN_PROBES,
            f"Missing allocation probes {sorted(ZERO_MEDIAN_PROBES - indexed.keys())}")
    return indexed


def allocations(before, after):
    for name, a, b in paired(probes(before), probes(after), "pure_jvm_allocation_probes"):
        require(a["iters"] <= b["iters"] and a["trials"] <= b["trials"],
                f"{name} reduced allocation probe sample")
        allowance = 0 if a["median_bytes_per_op"] == 0 else 16
        for key in ("median_bytes_per_op", "max_bytes_per_op"):
            old, new = a[key], b[key]
            warning, ceiling = old, old + allowance
            if name in ZERO_MEDIAN_PROBES:
                if key == "median_bytes_per_op":
                    ceiling = 0
                else:
                    # VM activity can affect a single trial. Cap its effect
                    # without relaxing a stricter zero-median reference.
                    warning = min(warning, 1)
                    ceiling = min(ceiling, 16)
            status = "FAIL" if new > ceiling else "WARN" if new > warning else "PASS"
            yield delta(name, key, old, new, status, ceiling=ceiling)
        yield delta(name, "median_ns_per_op", a["median_ns_per_op"], b["median_ns_per_op"])


def host_records(data):
    validation = mapping(data, "validation")
    require(validation.get("valid") is True and validation.get("errors") == [],
            "Invalid host suite validation")
    env = mapping(data, "environments")
    metadata = mapping(data, "environmentMetadata")
    require(env.keys() == metadata.keys() == {"host-jvm"}, "Host-only suite required")
    meta = mapping(metadata, "host-jvm")
    require(meta.get("motionModes") == ["host-jvm-deterministic"]
            and meta.get("deviceModels") == ["robolectric"]
            and all(meta.get(key) == [] for key in ("animationScales", "refreshRatesHz", "thermalStatuses")),
            "Host hardware metadata mismatch")
    records = {}
    runs = mapping(env, "host-jvm")
    require(runs.keys() == {"cold", "warm"}, "Missing host run kind")
    for kind in runs:
        scenarios = mapping(runs, kind)
        for scenario in scenarios:
            tracks = mapping(scenarios, scenario)
            require({"candidate", "recycler-control"} <= tracks.keys(), f"Missing track for {scenario}")
            for track in tracks:
                row = mapping(tracks, track)
                subject = f"host-jvm/{kind}/{scenario}/{track}"
                require(all(row.get(key) is True for key in
                            ("geometryParity", "accessibilityParity", "focusParity", "settled")),
                        f"Invalid parity or settlement for {subject}")
                samples = number(row, "samples", integer=True, minimum=5)
                positions = row.get("orderIndices")
                require(positions == [0, 1] and all(type(p) is int for p in positions),
                        f"Unbalanced host run {subject}")
                for metric in suite.WORK_METRIC_FIELDS + suite.HOST_TIMING_FIELDS:
                    stats = mapping(row, metric)
                    values = [number(stats, key) for key in ("min", "q1", "median", "q3", "max")]
                    require(number(stats, "count", integer=True) == samples and values == sorted(values)
                            and math.isclose(number(stats, "iqr"), values[3] - values[1]),
                            f"Invalid dispersion for {subject}/{metric}")
                    if metric in COUNTERS:
                        require(all(int(v) == v for v in (values[0], values[2], values[4])),
                                f"Nonintegral host counter {subject}/{metric}")
                records[subject] = row
    total = sum(row["samples"] for row in records.values())
    require(total >= 270 and number(meta, "samples", integer=True)
            == number(validation, "recordCount", integer=True) == total,
            "Host sample count mismatch")
    slots = mapping(data, "hardwareSlots")
    require(slots.keys() == set(suite.HARDWARE_SLOTS), "Host hardware slots mismatch")
    for name in slots:
        slot = mapping(slots, name)
        expected = ("CAPTURED", total) if name == "host-jvm" else ("PENDING", 0)
        require((slot.get("status"), number(slot, "samples", integer=True)) == expected,
                f"Unexpected host capture status for {name}")
    return records, meta


def host(before, after):
    baseline, a_meta = host_records(before)
    candidate, b_meta = host_records(after)
    require(a_meta.get("sdkInts") and a_meta["sdkInts"] == b_meta.get("sdkInts"), "Host SDK mismatch")
    require(baseline.keys() == candidate.keys(), "Host workload or track inventory mismatch")
    for subject, a, b in paired(baseline, candidate, "host_jvm_release_suite"):
        require(a["samples"] == b["samples"], f"Unmatched sample count for {subject}")
        require(all(a["scrollDistancePx"][k] == b["scrollDistancePx"][k] for k in ("min", "median", "max")),
                f"Unmatched scroll distance for {subject}")
        for metric in suite.WORK_METRIC_FIELDS + suite.HOST_TIMING_FIELDS:
            left, right = a[metric], b[metric]
            old, new = left["median"], right["median"]
            status = limit(new, old) if metric in COUNTERS else "INFO"
            yield delta(subject, metric, old, new, status, iqr_overlap=overlaps(left, right))
            if metric in COUNTERS and (left["max"] != old or right["max"] != new):
                yield delta(subject, metric + ".max", left["max"], right["max"],
                            limit(right["max"], left["max"]))


def android_runs(records, *, tracker_windows=None):
    records = tuple(records)
    require(records, "No Android records")
    if tracker_windows is None:
        tracker_windows = {}
    runs = defaultdict(dict)
    configs = {}
    trial_ids = set()
    apk_by_engine = {}
    capture_config = None
    for row in records:
        require(isinstance(row, dict), "Expected Android JSON object")
        version = number(row, "schemaVersion", integer=True)
        require(version in (1, 2), "Unsupported Android schema")
        scenario, arm = label(row, "scenario"), label(row, "arm")
        engine = label(row, "engine") if version == 2 else "phase14"
        group = (version, engine, scenario, arm)
        config = android_configuration(row, version)
        if capture_config is None:
            capture_config = (version, config)
        require(capture_config == (version, config), f"Mixed Android schema or environment for {group}")
        configs[group] = config
        metrics = trial_metrics(row, version, trial_ids)
        check_tracker_window(row, tracker_windows)
        require(apk_by_engine.setdefault(engine, row["apkSha256"]) == row["apkSha256"],
                f"Mixed APKs for {engine}")
        block = number(row, "block", integer=True)
        index = number(row, "orderIndex", integer=True)
        require(index < 4 and (block, index) not in runs[group], f"Invalid ABBA position in {group}")
        runs[group][block, index] = metrics

    # A missing grid treatment cannot be balanced by a different layout's treatment.
    # A standalone measurement occupies the full block, never half of an A/B pair.
    if capture_config[0] == 1:
        validation = phase14_ab.validate_records(records)
        require(validation["valid"], f"Invalid Phase 14 capture: {validation['errors'][:3]}")
    for group, measurements in runs.items():
        version, engine, scenario, arm = group
        blocks = {block for block, _ in measurements}
        require(len(blocks) >= MIN_BLOCKS and blocks == set(range(len(blocks))),
                f"Expected at least five contiguous ABBA blocks for {group}")
        if version == 1:
            continue  # The Phase 14 validator checked its exact control and treatment order.
        pairs = arm_groups(scenario, engine, configs[group]["inputMode"])
        pair = next(pair for pair in pairs if arm in pair)
        positions = {0, 1, 2, 3} if len(pair) == 1 else {0, 3} if arm == pair[0] else {1, 2}
        require(measurements.keys() == {(block, i) for block in blocks for i in positions},
                f"Invalid ABBA order for {group}")
        if len(pair) == 2:
            other = (*group[:3], pair[1] if arm == pair[0] else pair[0])
            require(other in runs and len(runs[other]) == len(measurements),
                    f"Missing complementary ABBA arm for {group}")
    return runs, configs


def android_status(metric, old, new):
    if metric == "pssKb":
        if new <= old + 1024 or new * 100 <= old * 102:
            return "PASS"
        return "FAIL" if new * 100 > old * 105 else "WARN"
    if not metric.startswith(TIMED_PHASES):
        return "INFO"
    old, new = Decimal(str(old)), Decimal(str(new))
    if new <= old + Decimal("0.15") or new * 100 <= old * 103:
        return "PASS"
    return "FAIL" if new > old + Decimal("0.25") and new * 100 > old * 107 else "WARN"


def block_means(trials, metric):
    grouped = defaultdict(list)
    # Preserve decimal milliseconds through averaging. A float block mean
    # can already be just above an inclusive 3% or 7% boundary.
    timed = metric.startswith(TIMED_PHASES)
    for (block, _), row in trials.items():
        value = row[metric]
        grouped[block].append(Decimal(str(value)) if timed else value)
    return [mean(grouped[block]) for block in sorted(grouped)]


def device_budgets(runs, configs):
    """Evaluate absolute ceilings without needing a historical Android capture."""
    for group, trials in sorted(runs.items()):
        if configs[group]["lowRamTv"]:
            peak = max(row["pssKb"] for row in trials.values())
            ceiling = 120 * 1024
            yield group, "peakPssKb", peak, ceiling, limit(peak, ceiling)
        if group[2] == CORE and group[3].endswith("-tracked"):
            bare = (*group[:3], group[3].removesuffix("-tracked"))
            control = block_means(runs[bare], "allocatedBytesPerFrame")
            tracked = block_means(trials, "allocatedBytesPerFrame")
            # android_runs has checked that the two arms cover exactly the same block IDs.
            overhead = median(b - a for a, b in zip(control, tracked, strict=True))
            ceiling = 128
            status = limit(overhead, ceiling) if configs[group]["environment"] == "physical-hardware" else "INFO"
            yield group, "trackerOverheadBytesPerFrame", float(overhead), ceiling, status


def android(before, after):
    # Revisit the same observations for Phase 14 validation and ID matching, even for iterators.
    before, after = tuple(before), tuple(after)
    tracker_windows = {}
    baseline, a_meta = android_runs(before, tracker_windows=tracker_windows)
    candidate, b_meta = android_runs(after, tracker_windows=tracker_windows)
    baseline_ids = {row["trialId"] for row in before}
    require(baseline_ids.isdisjoint(row["trialId"] for row in after),
            "Android captures share a trial ID")
    require(a_meta == b_meta, "Android environment, scenario or arm mismatch")
    previous = {(group, metric): value for group, metric, value, _, _ in device_budgets(baseline, a_meta)}
    for group, metric, value, ceiling, status in device_budgets(candidate, b_meta):
        yield delta("/".join(group[1:]), metric, previous[group, metric], value, status, ceiling=ceiling)
    for group in sorted(baseline):
        a, b = baseline[group], candidate[group]
        require(a.keys() == b.keys(), f"Unmatched ABBA positions for {group}")
        # Core and gallery report just the scripted drag. Cover Flow and the
        # carousel include a velocity-driven fling, whose travel can vary.
        if group[0] == 2 and group[2] in (CORE, GALLERY):
            for position in a:
                require(a[position]["scrollDistancePx"] == b[position]["scrollDistancePx"],
                        f"Unmatched scrollDistancePx for {group} at block/order {position}")
        fields = next(iter(a.values())).keys()
        require(all(row.keys() == fields for trials in (a, b) for row in trials.values()),
                f"Unmatched Android metrics for {group}")
        subject = "/".join(group[1:])
        for metric in fields:
            x, y = block_means(a, metric), block_means(b, metric)
            left, right = suite.compute_dispersion(x), suite.compute_dispersion(y)
            if metric in ("overrunCount", "overrunRatePct"):
                # A single trial can breach the count or percentage-point ceiling.
                _, old, new = max((b[k][metric] - a[k][metric], a[k][metric], b[k][metric]) for k in a)
                status = limit(new, old + (2 if metric == "overrunCount" else 1))
                if metric == "overrunRatePct":
                    old, new = float(old), float(new)
            else:
                # Dispersion converts to float, so use the original block means
                # for the verdict, including the middle pair for even block counts.
                old, new = median(x), median(y)
                status = android_status(metric, old, new)
                old, new = float(old), float(new)
            dominates = sum((v > u) - (v < u) for v in y for u in x)
            yield delta(subject, metric, old, new, status, blocks=len(x),
                        iqr_overlap=overlaps(left, right), cliffs_delta=dominates / (len(x) * len(y)),
                        block_mean_delta=float(mean(v - u for u, v in zip(x, y, strict=True))))


def compare(before, after, baseline_android=None, candidate_android=None):
    metadata = []
    for capture in (before, after):
        require(isinstance(capture, dict) and number(capture, "schema_version", integer=True) == 1,
                "Expected schema_version 1")
        meta = mapping(capture, "capture_metadata")
        keys = ("git_commit", "version_name", "host_os", "java_version")
        require("git_dirty" not in meta or type(meta["git_dirty"]) is bool, "Invalid git_dirty flag")
        metadata.append({**{key: label(meta, key) for key in keys}, "git_dirty": meta.get("git_dirty")})
        allocation = mapping(capture, "pure_jvm_allocation_probes")
        if "java_version" in allocation:
            require(f'"{label(allocation, "java_version")}"' in meta["java_version"],
                    "Allocation JVM version does not match capture metadata")
    for key in ("host_os", "java_version"):
        require(metadata[0][key] == metadata[1][key], f"Host {key} mismatch")
    section = "pure_jvm_allocation_probes"
    require(mapping(before, section).get("jvm_flags") == mapping(after, section).get("jvm_flags"),
            "Allocation JVM flags mismatch")
    rows = []
    sections = {
        "module_footprints": footprints, "r8_release_apks": apks, "compose_compiler_metrics": compose,
        "junit_verification": junit, "pure_jvm_allocation_probes": allocations,
        "host_jvm_release_suite": host,
    }
    for key, checker in sections.items():
        for row in checker(mapping(before, key), mapping(after, key)):
            rows.append({"section": key, **row})
    captured = baseline_android is not None
    require(captured == (candidate_android is not None), "Both Android JSONL files are required")
    if captured:
        baseline_android, candidate_android = tuple(baseline_android), tuple(candidate_android)
        rows.extend({"section": "android", **row} for row in android(baseline_android, candidate_android))
    statuses = [row["status"] for row in rows]
    report = {
        "baseline": metadata[0], "candidate": metadata[1],
        "android": "CAPTURED" if captured else "NOT_CAPTURED",
        "android_environment": candidate_android[0]["environment"] if captured else None,
        "status": "FAIL" if "FAIL" in statuses else "WARN" if "WARN" in statuses else "PASS",
        "failures": statuses.count("FAIL"), "warnings": statuses.count("WARN"), "rows": rows,
    }
    if captured and any(row["scenario"] == CORE for row in candidate_android):
        report["tracker_window_measured"] = {
            side: all(row.get("trackerWindowMeasured", False) for row in trials if row["scenario"] == CORE)
            for side, trials in (("baseline", baseline_android), ("candidate", candidate_android))
        }
    return report


def render_markdown(report):
    def revision(meta):
        dirty = {True: "dirty", False: "clean", None: "working tree state unknown"}[meta["git_dirty"]]
        return f"`{meta['git_commit']}` ({dirty})"

    counters = [r for r in report["rows"] if r["section"] == "host_jvm_release_suite"
                and r["metric"] in COUNTERS]
    changes = sum(row["delta"] != 0 for row in counters)
    lines = [
        f"# Baseline comparison — {report['status']}", "",
        f"{revision(report['baseline'])} → {revision(report['candidate'])}",
        "", f"{report['failures']} failures, {report['warnings']} warnings. Android **{report['android']}**.",
        "", f"{changes} of {len(counters)} host work medians changed. The gate also checks peak counts.",
        "", "INFO metrics have no threshold. The full JSON report includes host timings, allocation "
        "diagnostics and passing work counts. Nonpositive baselines have no percentage change.",
        "", "The six optimized JVM probes require a zero median even when the reference allocated. "
        "Peaks above 1 B/op warn and above 16 B/op fail. Stricter reference limits still apply.",
        "", "| Subject | Metric | Before | After | Delta | Change | Result |",
        "| --- | --- | ---: | ---: | ---: | ---: | --- |",
    ]
    android_heading = False
    for row in report["rows"]:
        if row["section"] == "android" and not android_heading:
            android_heading = True
            lines.extend(["", f"## Android ABBA runs ({report['android_environment']})", ""])
            for side, measured in report.get("tracker_window_measured", {}).items():
                if not measured:
                    lines.extend([f"The {side} includes lifetime tracker counts. Activity during "
                                  "measurement is unverified.", ""])
            lines.extend([
                "Frame times and PSS use the median of block means. Overruns show the worst paired "
                "trial difference. The 120 MiB low-RAM TV cap applies to peak PSS across all trials. "
                "Tracker overhead is the median within-block difference between tracked and bare "
                "allocations. Physical hardware has a 128 B/frame ceiling.",
                "", "| Subject | Metric | Before | After | Delta | Change | Result | IQR overlap "
                "| Cliff’s delta | Paired mean delta |",
                "| --- | --- | ---: | ---: | ---: | ---: | --- | --- | ---: | ---: |",
            ])
        if row["section"] == "host_jvm_release_suite" and row["status"] in ("PASS", "INFO"):
            continue
        subject = row["subject"].replace("|", "\\|")
        percent = "—" if row["percent"] is None else f"{row['percent']:+.2f}%"
        line = (f"| {subject} | {row['metric']} | {row['baseline']:.9g} | {row['candidate']:.9g} "
                f"| {row['delta']:+.9g} | {percent} | {row['status']} |")
        if "cliffs_delta" in row:
            overlap = "Yes" if row["iqr_overlap"] else "No"
            line += f" {overlap} | {row['cliffs_delta']:+.3f} | {row['block_mean_delta']:+.6g} |"
        elif row["section"] == "android":
            line += " — | — | — |"
        lines.append(line)
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--baseline-android", type=Path, metavar="JSONL")
    parser.add_argument("--candidate-android", type=Path, metavar="JSONL")
    parser.add_argument("--markdown", type=Path, help="Write Markdown here instead of stdout")
    parser.add_argument("--json", type=Path, help="Write every paired metric and its verdict")
    args = parser.parse_args(argv)
    try:
        inputs = [args.baseline, args.candidate, args.baseline_android, args.candidate_android]
        outputs = [p.resolve() for p in (args.markdown, args.json) if p]
        require(len(outputs) == len(set(outputs)) and not set(outputs) & {p.resolve() for p in inputs if p},
                "Use separate paths for inputs and reports")
        report = compare(parse(args.baseline.read_text(encoding="utf-8")),
                         parse(args.candidate.read_text(encoding="utf-8")),
                         read_android(args.baseline_android), read_android(args.candidate_android))
        if args.json:
            args.json.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8")
        markdown = render_markdown(report)
        if args.markdown:
            args.markdown.write_text(markdown, encoding="utf-8")
        else:
            print(markdown, end="")
        return 1 if report["status"] == "FAIL" else 0
    except (OSError, ValueError, OverflowError) as error:
        print(f"Cannot compare captures: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
