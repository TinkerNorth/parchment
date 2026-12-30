#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Expanded release benchmark runner, validator, and comparative analyzer."""

import argparse
from collections import defaultdict
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time
import uuid

PACKAGE = "mobi.parchment.benchmark"

WORKLOADS = (
    "drag-reversal",
    "fling-snap",
    "edge-stretch",
    "paged-release",
    "parallax-continuous",
    "scene-handoff",
    "resize-lane-boundary",
    "sticky-headers-mutation",
    "nested-carousels",
    "variable-height-jump",
)

ENVIRONMENTS = ("host-jvm", "emulator", "physical-hardware")
RUN_KINDS = ("cold", "warm")
BASELINE_TRACKS = ("baseline-2.4.0", "baseline-3.0.0", "baseline-3.1.0")
INPUT_MODES = ("touch", "dpad")
ARTIFACT_TRACKS = ("candidate", *reversed(BASELINE_TRACKS), "recycler-control")
CONTENT_PROFILES = ("fixed", "variable-text")
LAYOUT_DIRECTIONS = ("ltr", "rtl")
MOTION_MODES = ("host-jvm-deterministic", "ci-deterministic", "real-motion")
ANDROID_MOTION_MODES = ("ci-deterministic", "real-motion")

DEFAULT_AXIS_MATRIX = (
    {"contentProfile": "fixed", "layoutDirection": "ltr", "fontScale": 1.0},
    {"contentProfile": "variable-text", "layoutDirection": "ltr", "fontScale": 1.0},
    {"contentProfile": "variable-text", "layoutDirection": "rtl", "fontScale": 1.0},
    {"contentProfile": "variable-text", "layoutDirection": "ltr", "fontScale": 1.5},
    {"contentProfile": "variable-text", "layoutDirection": "ltr", "fontScale": 2.0},
)

RELEASE_AXIS_SCENARIOS = (
    {
        "workload": "drag-reversal",
        "contentProfile": "variable-text",
        "layoutDirection": "ltr",
        "fontScale": 1.0,
    },
    {
        "workload": "drag-reversal",
        "contentProfile": "variable-text",
        "layoutDirection": "rtl",
        "fontScale": 1.0,
    },
    {
        "workload": "drag-reversal",
        "contentProfile": "variable-text",
        "layoutDirection": "ltr",
        "fontScale": 1.5,
    },
    {
        "workload": "drag-reversal",
        "contentProfile": "variable-text",
        "layoutDirection": "ltr",
        "fontScale": 2.0,
    },
    {
        "workload": "paged-release",
        "contentProfile": "variable-text",
        "layoutDirection": "rtl",
        "fontScale": 1.0,
    },
    {
        "workload": "sticky-headers-mutation",
        "contentProfile": "variable-text",
        "layoutDirection": "ltr",
        "fontScale": 1.5,
    },
    {
        "workload": "variable-height-jump",
        "contentProfile": "variable-text",
        "layoutDirection": "ltr",
        "fontScale": 2.0,
    },
)

ANIMATION_SETTINGS = (
    "window_animation_scale",
    "transition_animation_scale",
    "animator_duration_scale",
)

VALID_REFRESH_RATES = (60, 120)
REFRESH_120HZ_THRESHOLD_HZ = 90.0
REFRESH_RATE_SETTINGS = (
    "peak_refresh_rate",
    "min_refresh_rate",
)

HARDWARE_SLOTS = (
    "host-jvm",
    "emulator-ci-deterministic",
    "emulator-real-motion",
    "physical-hardware-60hz",
    "physical-hardware-120hz",
)

SLOT_LABELS = {
    "host-jvm": "host-jvm (Robolectric)",
    "emulator-ci-deterministic": "emulator (CI deterministic, animationScale=0.0)",
    "emulator-real-motion": "emulator (real-motion, animationScale=1.0)",
    "physical-hardware-60hz": "physical-hardware (60 Hz)",
    "physical-hardware-120hz": "physical-hardware (120 Hz)",
}

HOST_JVM_NULL_ONLY_FIELDS = (
    "p50Ms",
    "p95Ms",
    "p99Ms",
    "overrunCount",
    "droppedFrames",
    "refreshRateHz",
    "animationScale",
    "thermalStatus",
    "pssKb",
)

ANDROID_REQUIRED_NUMERIC_FIELDS = (
    "p50Ms",
    "p95Ms",
    "p99Ms",
    "overrunCount",
    "droppedFrames",
    "pssKb",
)

WORK_METRIC_FIELDS = (
    "binds",
    "measures",
    "layouts",
    "invalidations",
    "creates",
    "allocatedBytes",
    "heapUsedBytes",
    "scrollDistancePx",
)

HOST_TIMING_FIELDS = (
    "inputToVisibleMs",
    "timeToSettleMs",
    "hostStepP50Ms",
    "hostStepP95Ms",
    "hostStepP99Ms",
    "hostElapsedMs",
)

ANDROID_TIMING_FIELDS = (
    "p50Ms",
    "p95Ms",
    "p99Ms",
    "overrunCount",
    "droppedFrames",
    "inputToVisibleMs",
    "timeToSettleMs",
    "pssKb",
)


def compute_dispersion(values):
    """Compute sample count, median, quartiles (linear interpolation), IQR, min, and max."""
    if not values:
        raise ValueError("Cannot compute dispersion of an empty sequence")
    ordered = sorted(float(v) for v in values)
    count = len(ordered)
    q1 = _percentile_linear(ordered, 0.25)
    med = _percentile_linear(ordered, 0.50)
    q3 = _percentile_linear(ordered, 0.75)
    return {
        "count": count,
        "median": med,
        "q1": q1,
        "q3": q3,
        "iqr": q3 - q1,
        "min": ordered[0],
        "max": ordered[-1],
    }


def _percentile_linear(ordered, quantile):
    if len(ordered) == 1:
        return ordered[0]
    position = (len(ordered) - 1) * quantile
    low = int(position)
    high = min(low + 1, len(ordered) - 1)
    fraction = position - low
    return ordered[low] + (ordered[high] - ordered[low]) * fraction


def target_animation_scale(motion_mode):
    if motion_mode == "real-motion":
        return "1.0"
    if motion_mode == "ci-deterministic":
        return "0.0"
    raise ValueError(f"Unsupported Android motion mode: {motion_mode}")


def classify_android_environment(*, is_qemu, model):
    lowered = (model or "").lower()
    emulator_tokens = ("sdk_gphone", "emulator", "android sdk built for", "ranchu", "goldfish")
    if is_qemu or any(token in lowered for token in emulator_tokens):
        return "emulator"
    return "physical-hardware"


def refresh_rate_band(refresh_rate_hz):
    return 120 if float(refresh_rate_hz) >= REFRESH_120HZ_THRESHOLD_HZ else 60


def refresh_rate_matches_target(observed_hz, target_hz):
    if target_hz not in VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported refresh rate target: {target_hz!r}")
    if not _is_number(observed_hz) or float(observed_hz) <= 0.0:
        return False
    return refresh_rate_band(observed_hz) == target_hz


def classify_hardware_slot(record):
    env = record.get("environment")
    if env == "host-jvm":
        return "host-jvm"
    if env == "emulator":
        return (
            "emulator-real-motion"
            if record.get("motionMode") == "real-motion"
            else "emulator-ci-deterministic"
        )
    if env == "physical-hardware":
        refresh = record.get("refreshRateHz")
        hz = float(refresh) if _is_number(refresh) else 0.0
        return (
            "physical-hardware-120hz"
            if hz >= REFRESH_120HZ_THRESHOLD_HZ
            else "physical-hardware-60hz"
        )
    raise ValueError(f"Unsupported environment: {env!r}")


def resolve_android_tracks(
    *, candidate_apk=None, baseline_apk=None, baseline_track="baseline-2.4.0"
):
    if baseline_track not in BASELINE_TRACKS:
        raise ValueError(f"Unsupported baseline track: {baseline_track!r}")
    if candidate_apk and baseline_apk:
        tracks = ["candidate", baseline_track, "recycler-control"]
        apk_map = {
            "candidate": candidate_apk,
            baseline_track: baseline_apk,
            "recycler-control": candidate_apk,
        }
        return tracks, apk_map
    if candidate_apk:
        tracks = ["candidate", "recycler-control"]
        apk_map = {
            "candidate": candidate_apk,
            "recycler-control": candidate_apk,
        }
        return tracks, apk_map
    if baseline_apk:
        tracks = [baseline_track, "recycler-control"]
        apk_map = {
            baseline_track: baseline_apk,
            "recycler-control": baseline_apk,
        }
        return tracks, apk_map
    raise ValueError("At least one of --candidate-apk or --baseline-apk is required")


def parse_adb_devices(raw_output):
    """Parse `adb devices -l` output into serial, state, model, and emulator flag."""
    devices = []
    for raw_line in raw_output.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("List of devices") or line.startswith("*"):
            continue
        parts = line.split()
        if len(parts) < 2 or parts[1] != "device":
            continue
        serial = parts[0]
        kv = {}
        for token in parts[2:]:
            if ":" in token:
                key, value = token.split(":", 1)
                kv[key] = value
        model = kv.get("model", "")
        is_emulator = serial.startswith("emulator-") or (
            classify_android_environment(is_qemu=False, model=model) == "emulator"
        )
        devices.append(
            {
                "serial": serial,
                "model": model,
                "product": kv.get("product", ""),
                "emulator": is_emulator,
            }
        )
    return devices


def resolve_axes(
    *,
    content_profiles=None,
    layout_directions=None,
    font_scales=None,
    include_default_axes=False,
):
    """Resolve content/locale/font-scale axes from CLI options or default matrix."""
    if not content_profiles and not layout_directions and not font_scales:
        if include_default_axes:
            return [dict(axis) for axis in DEFAULT_AXIS_MATRIX]
        return [{"contentProfile": "fixed", "layoutDirection": "ltr", "fontScale": 1.0}]
    profiles = content_profiles or ["fixed"]
    directions = layout_directions or ["ltr"]
    scales = font_scales or [1.0]
    resolved = []
    for profile in profiles:
        for direction in directions:
            for scale in scales:
                resolved.append(
                    {
                        "contentProfile": profile,
                        "layoutDirection": direction,
                        "fontScale": float(scale),
                    }
                )
    return resolved


def build_execution_plan(
    *,
    tracks,
    workloads,
    iterations,
    run_kinds=("cold", "warm"),
    axes=None,
    include_release_axes=False,
):
    """Build a counterbalanced alternating execution plan across iterations."""
    if not tracks:
        raise ValueError("At least one artifact track is required")
    if iterations < 1:
        raise ValueError("iterations must be positive")
    axis_list = axes or [
        {"contentProfile": "fixed", "layoutDirection": "ltr", "fontScale": 1.0}
    ]
    plan = []
    seen_scenarios = set()
    track_count = len(tracks)

    def append_scenario(workload, axis, run_kind):
        key = (
            workload,
            axis["contentProfile"],
            axis["layoutDirection"],
            float(axis["fontScale"]),
            run_kind,
        )
        if key in seen_scenarios:
            raise ValueError(f"Duplicate scenario in execution plan: {key}")
        seen_scenarios.add(key)
        for iteration in range(iterations):
            offset = iteration % track_count
            rotated = list(tracks[offset:]) + list(tracks[:offset])
            for order_index, track in enumerate(rotated):
                plan.append(
                    {
                        "workload": workload,
                        "contentProfile": axis["contentProfile"],
                        "layoutDirection": axis["layoutDirection"],
                        "fontScale": float(axis["fontScale"]),
                        "runKind": run_kind,
                        "iteration": iteration,
                        "orderIndex": order_index,
                        "track": track,
                    }
                )

    for workload in workloads:
        for axis in axis_list:
            for run_kind in run_kinds:
                append_scenario(workload, axis, run_kind)

    if include_release_axes:
        workload_set = set(workloads)
        for scenario in RELEASE_AXIS_SCENARIOS:
            if scenario["workload"] in workload_set:
                append_scenario(scenario["workload"], scenario, "warm")

    return plan


def load_jsonl(paths):
    records = []
    for path in paths:
        source_name = Path(path).name
        text = Path(path).read_text(encoding="utf-8")
        for line_number, line in enumerate(text.splitlines(), start=1):
            stripped = line.strip()
            if not stripped:
                continue
            try:
                parsed = json.loads(stripped)
            except json.JSONDecodeError as exc:
                raise ValueError(f"{path}:{line_number}: invalid JSON: {exc}") from exc
            if not isinstance(parsed, dict):
                raise ValueError(f"{path}:{line_number}: expected JSON object")
            parsed["_source"] = source_name
            records.append(parsed)
    return records


def _is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def _is_int(value):
    return isinstance(value, int) and not isinstance(value, bool)


def _baseline_limitation_reason(record, parity_field):
    if record.get("artifactTrack") != "baseline-2.4.0":
        return None
    caps = record.get("capabilities") or {}
    if parity_field == "geometryParity" and record.get("layoutDirection") == "rtl":
        if caps.get("logicalRtlSupported") is False:
            return "logicalRtlSupported=False"
    if (
        parity_field == "focusParity"
        and record.get("workload") == "resize-lane-boundary"
        and caps.get("adaptiveLanesSupported") is False
        and caps.get("focusPreservedAcrossResize") is False
    ):
        return "adaptiveLanesSupported=False (host recreation drops focus)"
    return None


def validate_records(records, *, expected_refresh_rate_hz=None):
    """Validate benchmark JSONL records, hardware honesty, parity flags, and order balance."""
    if expected_refresh_rate_hz is not None and expected_refresh_rate_hz not in VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported expected_refresh_rate_hz: {expected_refresh_rate_hz!r}")

    errors = []
    warnings = []
    order_groups = defaultdict(lambda: defaultdict(set))
    track_counts = defaultdict(lambda: defaultdict(int))
    iteration_orders = defaultdict(list)
    source_requested_rates = defaultdict(set)
    source_refresh_bands = defaultdict(set)
    input_modes = {}

    for index, record in enumerate(records):
        prefix = f"record[{index}]"
        env = record.get("environment")
        if env not in ENVIRONMENTS:
            errors.append(f"{prefix}: invalid environment {env!r}")
            continue

        source = record.get("_source", "<memory>")
        slot_key = classify_hardware_slot(record)
        if env != "host-jvm":
            # Older captures only ran in touch mode. Never aggregate those
            # frames with remote-control trials in the same hardware slot.
            mode = record.get("inputMode", "touch")
            if mode not in INPUT_MODES:
                errors.append(f"{prefix}: invalid inputMode {mode!r}")
            elif input_modes.setdefault(slot_key, mode) != mode:
                errors.append(f"{prefix}: mixed input modes for {slot_key}")

        workload = record.get("workload")
        if workload not in WORKLOADS:
            errors.append(f"{prefix}: unknown workload {workload!r}")

        run_kind = record.get("runKind")
        if run_kind not in RUN_KINDS:
            errors.append(f"{prefix}: invalid runKind {run_kind!r}")

        track = record.get("artifactTrack")
        if track not in ARTIFACT_TRACKS:
            errors.append(f"{prefix}: invalid artifactTrack {track!r}")

        content_profile = record.get("contentProfile")
        if content_profile not in CONTENT_PROFILES:
            errors.append(f"{prefix}: invalid contentProfile {content_profile!r}")

        direction = record.get("layoutDirection")
        if direction not in LAYOUT_DIRECTIONS:
            errors.append(f"{prefix}: invalid layoutDirection {direction!r}")

        font_scale = record.get("fontScale")
        if not _is_number(font_scale) or float(font_scale) <= 0.0:
            errors.append(f"{prefix}: fontScale must be positive, got {font_scale!r}")

        motion_mode = record.get("motionMode")
        if motion_mode not in MOTION_MODES:
            errors.append(f"{prefix}: invalid motionMode {motion_mode!r}")

        order_index = record.get("orderIndex")
        if not _is_int(order_index) or order_index < 0:
            errors.append(f"{prefix}: orderIndex must be a nonnegative int, got {order_index!r}")

        sdk_int = record.get("sdkInt")
        if not _is_int(sdk_int) or sdk_int < 21:
            errors.append(f"{prefix}: sdkInt must be an Android API level >= 21, got {sdk_int!r}")

        if not record.get("deviceModel"):
            errors.append(f"{prefix}: missing deviceModel")

        requested_refresh = record.get("requestedRefreshRateHz")

        if env == "host-jvm":
            for field in HOST_JVM_NULL_ONLY_FIELDS:
                if record.get(field) is not None:
                    errors.append(
                        f"{prefix}: host-jvm must report null for Android hardware metric "
                        f"'{field}', got {record.get(field)!r}"
                    )
            if requested_refresh is not None:
                errors.append(
                    f"{prefix}: host-jvm must not set requestedRefreshRateHz, "
                    f"got {requested_refresh!r}"
                )
            if expected_refresh_rate_hz is not None:
                errors.append(
                    f"{prefix}: host-jvm record has no display refreshRateHz to match "
                    f"requested {expected_refresh_rate_hz} Hz band"
                )
        else:
            if motion_mode not in ANDROID_MOTION_MODES:
                errors.append(
                    f"{prefix}: Android environment '{env}' requires motionMode in "
                    f"{ANDROID_MOTION_MODES}, got {motion_mode!r}"
                )
            refresh = record.get("refreshRateHz")
            refresh_valid = _is_number(refresh) and float(refresh) > 0.0
            if not refresh_valid:
                errors.append(
                    f"{prefix}: Android environment '{env}' requires positive refreshRateHz, "
                    f"got {refresh!r}"
                )
            else:
                source_refresh_bands[source].add(refresh_rate_band(refresh))
            if requested_refresh is not None:
                if not _is_int(requested_refresh) or requested_refresh not in VALID_REFRESH_RATES:
                    errors.append(
                        f"{prefix}: requestedRefreshRateHz must be in {VALID_REFRESH_RATES}, "
                        f"got {requested_refresh!r}"
                    )
                else:
                    source_requested_rates[source].add(requested_refresh)
                    if refresh_valid and not refresh_rate_matches_target(refresh, requested_refresh):
                        errors.append(
                            f"{prefix}: observed refreshRateHz {refresh!r} does not match "
                            f"requested {requested_refresh} Hz band"
                        )
            if expected_refresh_rate_hz is not None and refresh_valid:
                if not refresh_rate_matches_target(refresh, expected_refresh_rate_hz):
                    errors.append(
                        f"{prefix}: observed refreshRateHz {refresh!r} does not match "
                        f"requested {expected_refresh_rate_hz} Hz band"
                    )
            if _is_int(sdk_int) and sdk_int >= 29 and not record.get("thermalStatus"):
                errors.append(
                    f"{prefix}: Android API {sdk_int} requires thermalStatus, got "
                    f"{record.get('thermalStatus')!r}"
                )
            anim_scale = record.get("animationScale")
            if anim_scale is None or not _is_number(anim_scale):
                errors.append(
                    f"{prefix}: Android environment '{env}' requires numeric animationScale, "
                    f"got {anim_scale!r}"
                )
            elif motion_mode == "real-motion" and float(anim_scale) <= 0.0:
                errors.append(
                    f"{prefix}: real-motion run requires animationScale > 0, got {anim_scale!r}"
                )
            elif motion_mode == "ci-deterministic" and float(anim_scale) != 0.0:
                errors.append(
                    f"{prefix}: ci-deterministic run requires animationScale == 0.0, "
                    f"got {anim_scale!r}"
                )
            for field in ANDROID_REQUIRED_NUMERIC_FIELDS:
                val = record.get(field)
                if not _is_number(val) or float(val) < 0.0:
                    errors.append(
                        f"{prefix}: Android environment '{env}' requires nonnegative '{field}', "
                        f"got {val!r}"
                    )

        for count_field in ("binds", "measures", "layouts", "invalidations"):
            val = record.get(count_field)
            if not _is_int(val) or val < 0:
                errors.append(
                    f"{prefix}: '{count_field}' must be a nonnegative int, got {val!r}"
                )

        allocated_bytes = record.get("allocatedBytes")
        if allocated_bytes is not None and (not _is_int(allocated_bytes) or allocated_bytes < 0):
            errors.append(
                f"{prefix}: 'allocatedBytes' must be null or a nonnegative int, got "
                f"{allocated_bytes!r}"
            )

        for parity_field in ("geometryParity", "focusParity", "accessibilityParity", "settled"):
            val = record.get(parity_field)
            if not isinstance(val, bool):
                errors.append(f"{prefix}: '{parity_field}' must be a boolean, got {val!r}")
            elif not val:
                reason = _baseline_limitation_reason(record, parity_field)
                if reason is not None:
                    warnings.append(
                        f"{prefix}: expected baseline-2.4.0 limitation ({reason}) "
                        f"for {workload} ({direction})"
                    )
                else:
                    errors.append(
                        f"{prefix}: parity check '{parity_field}' failed for "
                        f"{track}/{workload} ({content_profile}, {direction}, {font_scale}x)"
                    )

        iteration = record.get("iteration")
        if _is_int(iteration) and _is_int(order_index):
            group_key = (
                source,
                slot_key,
                motion_mode,
                workload,
                content_profile,
                direction,
                float(font_scale) if _is_number(font_scale) else 0.0,
                run_kind,
            )
            order_groups[group_key][track].add(order_index)
            order_groups[group_key]["__iterations__"].add(iteration)
            track_counts[group_key][track] += 1
            iteration_orders[(group_key, iteration)].append(order_index)

    for source, requested_rates in sorted(source_requested_rates.items()):
        if len(requested_rates) > 1:
            errors.append(
                f"Mixed requestedRefreshRateHz {sorted(requested_rates)} within single run '{source}'"
            )
        observed_bands = source_refresh_bands.get(source, set())
        if len(observed_bands) > 1:
            errors.append(
                f"Mixed refresh rate bands {sorted(observed_bands)} within single run '{source}' "
                f"with requestedRefreshRateHz {sorted(requested_rates)}"
            )

    for (group_key, iteration), indices in sorted(iteration_orders.items()):
        if len(indices) != len(set(indices)):
            errors.append(
                f"duplicate orderIndex values {indices} in iteration {iteration} for {group_key}"
            )

    for group_key, track_orders in sorted(order_groups.items()):
        iterations_seen = track_orders.get("__iterations__", set())
        tracks_seen = [k for k in track_orders if k != "__iterations__"]
        if len(tracks_seen) >= 2:
            counts = {track_counts[group_key][t] for t in tracks_seen}
            if len(counts) > 1:
                errors.append(
                    f"Unbalanced sample counts across tracks in {group_key}: "
                    f"{dict(track_counts[group_key])}"
                )
        if len(tracks_seen) >= 2 and len(iterations_seen) >= 2:
            for track in tracks_seen:
                observed_positions = track_orders[track]
                if len(observed_positions) < 2:
                    errors.append(
                        f"Counterbalanced alternating order violated for {group_key}: "
                        f"track '{track}' only ran at orderIndex {sorted(observed_positions)} "
                        f"across {len(iterations_seen)} iterations"
                    )

    return {
        "valid": not errors,
        "recordCount": len(records),
        "errors": errors,
        "warnings": warnings,
    }


def _resolve_display_tracks(records):
    """Keep recycler-control separate per paired capture source within a hardware slot."""
    sources_with_recycler = {
        r.get("_source", "<memory>")
        for r in records
        if r.get("artifactTrack") == "recycler-control"
    }
    if len(sources_with_recycler) <= 1:
        return {}
    partner_by_source = {}
    for source in sources_with_recycler:
        partners = sorted(
            {
                r.get("artifactTrack")
                for r in records
                if r.get("_source", "<memory>") == source
                and r.get("artifactTrack") != "recycler-control"
            }
        )
        if len(partners) == 1:
            partner_by_source[source] = f"recycler-control ({partners[0]} pair)"
        else:
            partner_by_source[source] = f"recycler-control ({source})"
    return partner_by_source


def analyze_records(records):
    """Aggregate records by hardware slot, runKind, scenario key, and display track."""
    validation = validate_records(records)
    records_by_slot = defaultdict(list)
    for record in records:
        if record.get("environment") not in ENVIRONMENTS:
            continue
        records_by_slot[classify_hardware_slot(record)].append(record)

    recycler_labels_by_slot = {
        slot_key: _resolve_display_tracks(slot_records)
        for slot_key, slot_records in records_by_slot.items()
    }

    grouped = defaultdict(lambda: defaultdict(lambda: defaultdict(lambda: defaultdict(list))))
    slot_meta = {}
    slot_accumulators = {
        slot_key: {
            "samples": 0,
            "models": set(),
            "sdks": set(),
            "rates": set(),
            "thermals": set(),
            "scales": set(),
        }
        for slot_key in HARDWARE_SLOTS
    }

    for slot_key in HARDWARE_SLOTS:
        slot_records = records_by_slot.get(slot_key, [])
        if not slot_records:
            continue
        recycler_labels = recycler_labels_by_slot[slot_key]
        meta = slot_meta.setdefault(
            slot_key,
            {
                "deviceModels": set(),
                "sdkInts": set(),
                "refreshRatesHz": set(),
                "animationScales": set(),
                "thermalStatuses": set(),
                "motionModes": set(),
                "samples": 0,
            },
        )
        acc = slot_accumulators[slot_key]
        for record in slot_records:
            run_kind = record["runKind"]
            scenario_key = (
                record["workload"],
                record["contentProfile"],
                record["layoutDirection"],
                float(record["fontScale"]),
            )
            track = record["artifactTrack"]
            if track == "recycler-control":
                source = record.get("_source", "<memory>")
                display_track = recycler_labels.get(source, track)
            else:
                display_track = track
            grouped[slot_key][run_kind][scenario_key][display_track].append(record)

            meta["deviceModels"].add(record.get("deviceModel"))
            meta["sdkInts"].add(record.get("sdkInt"))
            if record.get("refreshRateHz") is not None:
                meta["refreshRatesHz"].add(round(float(record["refreshRateHz"]), 2))
            if record.get("animationScale") is not None:
                meta["animationScales"].add(round(float(record["animationScale"]), 2))
            if record.get("thermalStatus") is not None:
                meta["thermalStatuses"].add(record["thermalStatus"])
            if record.get("motionMode") is not None:
                meta["motionModes"].add(record["motionMode"])
            meta["samples"] += 1

            acc["samples"] += 1
            if record.get("deviceModel"):
                acc["models"].add(record["deviceModel"])
            if record.get("sdkInt") is not None:
                acc["sdks"].add(int(record["sdkInt"]))
            if record.get("refreshRateHz") is not None:
                acc["rates"].add(round(float(record["refreshRateHz"]), 1))
            if record.get("thermalStatus"):
                acc["thermals"].add(record["thermalStatus"])
            if record.get("animationScale") is not None:
                acc["scales"].add(round(float(record["animationScale"]), 2))

    pending_messages = {
        "host-jvm": "No host-jvm records present",
        "emulator-ci-deterministic": (
            "Deterministic CI emulator suite (animationScale=0.0) not captured in this input"
        ),
        "emulator-real-motion": (
            "Real-motion emulator suite (animationScale=1.0) not captured in this input"
        ),
        "physical-hardware-60hz": "No physical 60 Hz Android device attached / captured",
        "physical-hardware-120hz": "No physical 120 Hz Android device attached / captured",
    }
    hardware_slots = {}
    for slot_key in HARDWARE_SLOTS:
        acc = slot_accumulators[slot_key]
        if acc["samples"] == 0:
            hardware_slots[slot_key] = {
                "status": "PENDING",
                "samples": 0,
                "details": pending_messages[slot_key],
            }
        else:
            models_str = ", ".join(sorted(acc["models"]))
            sdks_str = ", ".join(f"API {s}" for s in sorted(acc["sdks"]))
            if slot_key == "host-jvm":
                details = (
                    f"Robolectric {sdks_str} ({models_str}); "
                    "deterministic work counts & host wall timings only (no Android FrameMetrics/PSS)"
                )
            else:
                rates_str = ", ".join(f"{r:.1f} Hz" for r in sorted(acc["rates"]))
                thermals_str = ", ".join(sorted(acc["thermals"])) or "unknown"
                scales_str = ", ".join(str(s) for s in sorted(acc["scales"])) or "unknown"
                details = (
                    f"{models_str} ({sdks_str}; {rates_str}; "
                    f"animationScale={scales_str}; thermal={thermals_str})"
                )
            hardware_slots[slot_key] = {
                "status": "CAPTURED",
                "samples": acc["samples"],
                "details": details,
            }

    environments_summary = {}
    for slot_key in HARDWARE_SLOTS:
        if slot_key not in grouped:
            continue
        by_run_kind = grouped[slot_key]
        environments_summary[slot_key] = {}
        timing_fields = HOST_TIMING_FIELDS if slot_key == "host-jvm" else ANDROID_TIMING_FIELDS
        metric_fields = WORK_METRIC_FIELDS + timing_fields
        for run_kind, by_scenario in by_run_kind.items():
            scenarios_out = {}
            for scenario_key, by_track in by_scenario.items():
                tracks_out = {}
                for track, rows in by_track.items():
                    track_metrics = {"samples": len(rows)}
                    for field in metric_fields:
                        values = [r[field] for r in rows if _is_number(r.get(field))]
                        if values:
                            track_metrics[field] = compute_dispersion(values)
                    track_metrics["geometryParity"] = all(bool(r["geometryParity"]) for r in rows)
                    track_metrics["focusParity"] = all(bool(r["focusParity"]) for r in rows)
                    track_metrics["accessibilityParity"] = all(
                        bool(r["accessibilityParity"]) for r in rows
                    )
                    track_metrics["settled"] = all(bool(r["settled"]) for r in rows)
                    track_metrics["orderIndices"] = sorted({r["orderIndex"] for r in rows})
                    caps = {}
                    for r in rows:
                        for k, v in (r.get("capabilities") or {}).items():
                            caps[k] = v
                    track_metrics["capabilities"] = caps
                    tracks_out[track] = track_metrics
                scenarios_out[scenario_key] = tracks_out
            environments_summary[slot_key][run_kind] = scenarios_out

    serialized_env_meta = {}
    for slot_key in HARDWARE_SLOTS:
        if slot_key not in slot_meta:
            continue
        meta = slot_meta[slot_key]
        serialized_env_meta[slot_key] = {
            "deviceModels": sorted(m for m in meta["deviceModels"] if m is not None),
            "sdkInts": sorted(s for s in meta["sdkInts"] if s is not None),
            "refreshRatesHz": sorted(meta["refreshRatesHz"]),
            "animationScales": sorted(meta["animationScales"]),
            "thermalStatuses": sorted(meta["thermalStatuses"]),
            "motionModes": sorted(meta["motionModes"]),
            "samples": meta["samples"],
        }

    return {
        "validation": validation,
        "hardwareSlots": hardware_slots,
        "environmentMetadata": serialized_env_meta,
        "environments": environments_summary,
    }


def _fmt_int_disp(metric):
    if not metric:
        return "—"
    if metric["iqr"] == 0.0 and metric["min"] == metric["max"]:
        return f"{int(round(metric['median']))}"
    return (
        f"{metric['median']:.1f} [IQR {metric['iqr']:.1f}, "
        f"{int(round(metric['min']))}..{int(round(metric['max']))}]"
    )


def _fmt_ms_disp(metric):
    if not metric:
        return "—"
    return f"{metric['median']:.2f} [IQR {metric['iqr']:.2f}]"


def _fmt_parity(track_metrics):
    g = "G" if track_metrics["geometryParity"] else "!G"
    f = "F" if track_metrics["focusParity"] else "!F"
    a = "A" if track_metrics["accessibilityParity"] else "!A"
    s = "S" if track_metrics["settled"] else "!S"
    return f"{g}/{f}/{a}/{s}"


def _ordered_tracks(tracks_dict):
    priority = {
        "candidate": 0,
        "recycler-control (candidate pair)": 1,
        "recycler-control": 2,
    }
    for index, baseline in enumerate(reversed(BASELINE_TRACKS)):
        priority[baseline] = 3 + 2 * index
        priority[f"recycler-control ({baseline} pair)"] = 4 + 2 * index
    return sorted(tracks_dict.keys(), key=lambda name: (priority.get(name, 99), name))


def render_markdown(summary):
    """Render a clear Markdown comparative benchmark report."""
    lines = [
        "# Parchment Release Benchmark Suite Summary",
        "",
        "## Capture Environments & Hardware Status",
        "",
        "| Environment Slot | Status | Samples | Details |",
        "| --- | --- | ---: | --- |",
    ]
    for slot_key in HARDWARE_SLOTS:
        slot = summary["hardwareSlots"][slot_key]
        lines.append(
            f"| {SLOT_LABELS[slot_key]} | **{slot['status']}** | {slot['samples']} | {slot['details']} |"
        )

    validation = summary["validation"]
    lines.extend(
        [
            "",
            "## Validation & Methodology Checks",
            "",
            f"- Records validated: **{validation['recordCount']}**",
            f"- Schema, hardware honesty, counterbalanced order & parity valid: "
            f"**{'PASS' if validation['valid'] else 'FAIL'}**",
        ]
    )
    if validation["warnings"]:
        lines.append(f"- Expected capability notes ({len(validation['warnings'])}):")
        for warning in sorted(set(validation["warnings"])):
            lines.append(f"  - {warning}")
    if validation["errors"]:
        lines.append(f"- Validation errors ({len(validation['errors'])}):")
        for err in validation["errors"]:
            lines.append(f"  - {err}")

    for slot_key in HARDWARE_SLOTS:
        if slot_key not in summary["environments"]:
            continue
        meta = summary["environmentMetadata"][slot_key]
        slot_label = SLOT_LABELS[slot_key]
        is_host = slot_key == "host-jvm"
        fallback = "N/A (host-jvm)" if is_host else "unknown"
        lines.extend(
            [
                "",
                f"## Environment: {slot_label}",
                "",
                f"- Device models: `{', '.join(meta['deviceModels']) or 'unknown'}`",
                f"- Android SDK: `{', '.join(str(s) for s in meta['sdkInts'])}`",
                f"- Refresh rate (Hz): "
                f"`{', '.join(str(r) for r in meta['refreshRatesHz']) or fallback}`",
                f"- Animation scale: "
                f"`{', '.join(str(a) for a in meta['animationScales']) or fallback}`",
                f"- Thermal status: "
                f"`{', '.join(meta['thermalStatuses']) or fallback}`",
                f"- Android FrameMetrics / Process PSS: "
                f"{'N/A (host-jvm) — deterministic work counts and JVM wall timings only' if is_host else 'Captured via FrameMetrics and Debug.getPss()'}",
            ]
        )

        for run_kind in RUN_KINDS:
            if run_kind not in summary["environments"][slot_key]:
                continue
            run_title = "Cold Runs" if run_kind == "cold" else "Warm Runs"
            scenarios = summary["environments"][slot_key][run_kind]
            baseline_scenarios = {
                k: v for k, v in scenarios.items() if (k[1], k[2], k[3]) == ("fixed", "ltr", 1.0)
            }
            axis_scenarios = {
                k: v for k, v in scenarios.items() if (k[1], k[2], k[3]) != ("fixed", "ltr", 1.0)
            }

            lines.extend(["", f"### {run_title} — Core Workload Matrix (fixed / LTR / 1.0x font)", ""])
            _append_scenario_table(lines, slot_key, baseline_scenarios)

            if axis_scenarios:
                lines.extend(
                    [
                        "",
                        f"### {run_title} — Content, Locale & Accessibility Axes "
                        "(variable-text / RTL / large font)",
                        "",
                    ]
                )
                _append_scenario_table(lines, slot_key, axis_scenarios, include_axes=True)

    lines.append("")
    return "\n".join(lines)


def _append_scenario_table(lines, env, scenarios, *, include_axes=False):
    if not scenarios:
        lines.append("_No samples recorded for this slice._")
        return
    if env == "host-jvm":
        if include_axes:
            lines.append(
                "| Workload | Axis | Track | N | Binds | Measures | Layouts | Inval | "
                "Host Settle ms | FrameMetrics / PSS | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | ---: | --- |"
            )
        else:
            lines.append(
                "| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | "
                "Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | ---: | --- |"
            )
    else:
        if include_axes:
            lines.append(
                "| Workload | Axis | Track | N | P50 ms | P95 ms | P99 ms | Overruns | "
                "Binds | Measures | PSS KiB | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |"
            )
        else:
            lines.append(
                "| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | "
                "Binds | Measures | Layouts | PSS KiB | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |"
            )

    workload_order = {name: idx for idx, name in enumerate(WORKLOADS)}
    ordered_keys = sorted(
        scenarios.keys(),
        key=lambda k: (workload_order.get(k[0], 999), k[1], k[2], k[3]),
    )
    for key in ordered_keys:
        workload, content_profile, direction, font_scale = key
        axis_label = f"{content_profile} / {direction} / {font_scale:.1f}x"
        tracks = scenarios[key]
        for track in _ordered_tracks(tracks):
            m = tracks[track]
            parity = _fmt_parity(m)
            if env == "host-jvm":
                if include_axes:
                    lines.append(
                        f"| `{workload}` | {axis_label} | `{track}` | {m['samples']} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('layouts'))} | "
                        f"{_fmt_int_disp(m.get('invalidations'))} | "
                        f"{_fmt_ms_disp(m.get('timeToSettleMs'))} | N/A (host-jvm) | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )
                else:
                    lines.append(
                        f"| `{workload}` | `{track}` | {m['samples']} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('layouts'))} | "
                        f"{_fmt_int_disp(m.get('invalidations'))} | "
                        f"{_fmt_int_disp(m.get('creates'))} | "
                        f"{_fmt_ms_disp(m.get('hostStepP95Ms'))} | "
                        f"{_fmt_ms_disp(m.get('timeToSettleMs'))} | N/A (host-jvm) | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )
            else:
                if include_axes:
                    lines.append(
                        f"| `{workload}` | {axis_label} | `{track}` | {m['samples']} | "
                        f"{_fmt_ms_disp(m.get('p50Ms'))} | {_fmt_ms_disp(m.get('p95Ms'))} | "
                        f"{_fmt_ms_disp(m.get('p99Ms'))} | "
                        f"{_fmt_int_disp(m.get('overrunCount'))} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('pssKb'))} | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )
                else:
                    lines.append(
                        f"| `{workload}` | `{track}` | {m['samples']} | "
                        f"{_fmt_ms_disp(m.get('p50Ms'))} | {_fmt_ms_disp(m.get('p95Ms'))} | "
                        f"{_fmt_ms_disp(m.get('p99Ms'))} | "
                        f"{_fmt_int_disp(m.get('overrunCount'))} | "
                        f"{_fmt_int_disp(m.get('droppedFrames'))} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('layouts'))} | "
                        f"{_fmt_int_disp(m.get('pssKb'))} | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )


def serialize_summary_json(summary):
    """Convert tuple scenario keys to JSON-safe strings."""
    serializable = {
        "validation": summary["validation"],
        "hardwareSlots": summary["hardwareSlots"],
        "environmentMetadata": summary["environmentMetadata"],
        "environments": {},
    }
    for slot_key, by_run_kind in summary["environments"].items():
        serializable["environments"][slot_key] = {}
        for run_kind, scenarios in by_run_kind.items():
            serializable["environments"][slot_key][run_kind] = {
                f"{w}|{c}|{d}|{f:.1f}": tracks for (w, c, d, f), tracks in scenarios.items()
            }
    return serializable


class AdbDevice:
    def __init__(self, serial):
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        executable = shutil.which("adb") or str(Path(sdk or "") / "platform-tools" / "adb")
        self.executable = executable
        self.serial = serial
        self.command = [executable, "-s", serial]

    def run(self, *args, timeout=90):
        result = subprocess.run(
            self.command + list(args),
            check=True,
            capture_output=True,
            text=True,
            timeout=timeout,
        )
        return result.stdout.strip()


def _restore_setting_args(namespace, setting, prior):
    if prior is None:
        return ("shell", "settings", "delete", namespace, setting)
    return ("shell", "settings", "put", namespace, setting, prior)


def _format_adb_command(device, args):
    prefix = getattr(device, "command", None)
    if not prefix:
        serial = getattr(device, "serial", None)
        prefix = ["adb", "-s", serial] if serial else ["adb"]
    return shlex.join(str(part) for part in (*prefix, *args))


def _restore_settings(device, namespace, previous, *, root_error):
    failures = []
    for setting, prior in previous.items():
        restore_args = _restore_setting_args(namespace, setting, prior)
        try:
            device.run(*restore_args)
        except Exception as exc:
            failures.append((setting, _format_adb_command(device, restore_args), exc))
    if not failures:
        return
    lines = [
        f"WARNING: Failed to restore Android {namespace} settings during cleanup "
        f"({len(failures)} of {len(previous)} failed):"
    ]
    for setting, recovery_cmd, exc in failures:
        lines.append(f"  - {setting}: {exc}")
        lines.append(f"    Recovery: {recovery_cmd}")
    print("\n".join(lines), file=sys.stderr, flush=True)
    if root_error is None:
        raise failures[0][2]


@contextmanager
def configured_animation_scale(device, motion_mode):
    desired = target_animation_scale(motion_mode)
    previous = {}
    root_error = None
    try:
        for setting in ANIMATION_SETTINGS:
            current = (device.run("shell", "settings", "get", "global", setting) or "").strip()
            previous[setting] = None if current in ("", "null") else current
            device.run("shell", "settings", "put", "global", setting, desired)
        yield desired
    except BaseException as exc:
        root_error = exc
        raise
    finally:
        _restore_settings(device, "global", previous, root_error=root_error)


@contextmanager
def configured_refresh_rate(device, refresh_rate_hz):
    if refresh_rate_hz is None:
        yield None
        return
    if refresh_rate_hz not in VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported refresh rate: {refresh_rate_hz!r}")
    desired = f"{refresh_rate_hz}.0"
    previous = {}
    root_error = None
    try:
        for setting in REFRESH_RATE_SETTINGS:
            current = (device.run("shell", "settings", "get", "system", setting) or "").strip()
            previous[setting] = None if current in ("", "null") else current
            device.run("shell", "settings", "put", "system", setting, desired)
        yield desired
    except BaseException as exc:
        root_error = exc
        raise
    finally:
        _restore_settings(device, "system", previous, root_error=root_error)


def _trust_device_locked(trust_dump):
    lock_lines = [line for line in trust_dump.splitlines() if "deviceLocked=" in line]
    current_lines = [line for line in lock_lines if "(current)" in line]
    candidates = current_lines or lock_lines
    return any(re.search(r"\bdeviceLocked=1\b", line) for line in candidates)


def _keyguard_is_showing(window_policy_dump):
    in_keyguard_block = False
    block_indent = -1
    for raw_line in window_policy_dump.splitlines():
        stripped = raw_line.strip()
        if not stripped:
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if stripped.startswith("KeyguardServiceDelegate"):
            in_keyguard_block = True
            block_indent = indent
            if "showing=true" in stripped:
                return True
            continue
        if in_keyguard_block:
            if indent <= block_indent:
                in_keyguard_block = False
            elif stripped == "showing=true" or stripped.startswith("showing=true "):
                return True
    return False


def _window_touch_mode(window_dump):
    active_display = None
    display_indent = -1
    fallback = None
    for raw_line in window_dump.splitlines():
        stripped = raw_line.strip()
        if not stripped:
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if active_display is not None and indent <= display_indent:
            active_display = None
        display_match = re.match(
            r"^Display(?:\s+#|:\s+mDisplayId=)(\d+)\b", stripped
        )
        if display_match:
            display_id = int(display_match.group(1))
            inline = re.search(r"\bmInTouchMode=(true|false)\b", stripped)
            if inline and display_id == 0:
                return inline.group(1) == "true"
            active_display = display_id
            display_indent = indent
            continue
        match = re.search(r"\bmInTouchMode=(true|false)\b", stripped)
        if not match:
            continue
        if active_display == 0:
            return match.group(1) == "true"
        if active_display is None and fallback is None:
            fallback = match.group(1) == "true"
    return fallback


def ensure_screen_ready(device, input_mode="touch"):
    """Require an awake, unlocked device with known display-zero input mode."""
    if input_mode not in INPUT_MODES:
        raise ValueError(f"Unsupported input mode: {input_mode!r}")
    power_dump = device.run("shell", "dumpsys", "power")
    wake_match = re.search(r"\bmWakefulness=(\w+)", power_dump)
    wakefulness = wake_match.group(1) if wake_match else "unknown"
    if wakefulness != "Awake":
        raise RuntimeError(
            f"Android device screen is not awake (mWakefulness={wakefulness}). "
            "Wake and unlock the device before running benchmarks."
        )

    trust_dump = device.run("shell", "dumpsys", "trust")
    if _trust_device_locked(trust_dump):
        raise RuntimeError(
            "Android device is locked (dumpsys trust reports deviceLocked=1). "
            "Wake and unlock the device before running benchmarks."
        )

    policy_dump = device.run("shell", "dumpsys", "window", "policy")
    if _keyguard_is_showing(policy_dump):
        raise RuntimeError(
            "Android device keyguard is showing (dumpsys window policy reports "
            "KeyguardServiceDelegate showing=true). "
            "Wake and unlock the device before running benchmarks."
        )

    window_dump = device.run("shell", "dumpsys", "window")
    touch_mode = _window_touch_mode(window_dump)
    if touch_mode is not (input_mode == "touch"):
        reported = "unknown" if touch_mode is None else str(touch_mode).lower()
        if input_mode == "dpad":
            raise RuntimeError(
                f"Android device is not in D-pad mode (dumpsys window reports "
                f"mInTouchMode={reported}). Use the directional pad before running benchmarks."
            )
        serial = getattr(device, "serial", None)
        serial_arg = shlex.quote(str(serial)) if serial else "<serial>"
        raise RuntimeError(
            f"Android device is not in touch mode (dumpsys window reports "
            f"mInTouchMode={reported}). Tap the device screen or run "
            f"`adb -s {serial_arg} shell input tap 1 1` before running benchmarks."
        )


@contextmanager
def _live_suite_log(command):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "suite.log"
        with path.open("wb") as writer, path.open("rb") as reader:
            process = subprocess.Popen(
                command
                + [
                    "logcat",
                    "-v",
                    "raw",
                    "-b",
                    "main",
                    "-s",
                    "ParchmentBench:I",
                ],
                stdout=writer,
                stderr=subprocess.STDOUT,
            )
            try:
                yield process, reader
            finally:
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=2)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=2)


def check_trial_failure(line, token):
    """Only export known stages. Older APKs appended arbitrary exception messages."""
    marker = "FAILED " + token
    if line == marker or line.startswith(marker + " "):
        for stage in ("setup", "frame", "report", "inject"):
            if line == marker + " " + stage:
                raise RuntimeError(f"{marker} {stage}")
        raise RuntimeError(marker)


def _await_suite_log(process, reader, token, deadline, *, ready=False):
    stage = "starting logcat" if ready else "waiting for SUITE_RESULT"
    fragment = b""
    while time.monotonic() < deadline:
        chunk = reader.readline()
        if not chunk:
            if process.poll() is not None:
                raise RuntimeError(f"logcat exited ({process.returncode}) for {token} while {stage}")
            time.sleep(min(0.025, max(0.0, deadline - time.monotonic())))
            continue
        fragment += chunk
        if not fragment.endswith(b"\n"):
            continue
        line = fragment.decode("utf-8", errors="replace").rstrip("\r\n")
        fragment = b""
        if ready and line == "READY-" + token:
            return None
        check_trial_failure(line, token)
        marker = "SUITE_RESULT " + token + " "
        if not ready and line.startswith(marker):
            return json.loads(line[len(marker) :])
    raise RuntimeError(f"Suite trial {token} timed out {stage}")


def _run_android_trial(device, step, *, motion_mode, timeout=45):
    token = uuid.uuid4().hex
    engine = "recycler" if step["track"] == "recycler-control" else "parchment"
    if step["runKind"] == "cold":
        device.run("shell", "am", "force-stop", PACKAGE)
    deadline = time.monotonic() + timeout
    with _live_suite_log(device.command) as (process, reader):
        device.run(
            "shell",
            "log",
            "-p",
            "i",
            "-t",
            "ParchmentBench",
            "READY-" + token,
            timeout=max(0.001, deadline - time.monotonic()),
        )
        _await_suite_log(process, reader, token, deadline, ready=True)
        device.run(
            "shell",
            "am",
            "start",
            "-n",
            PACKAGE + "/.BenchmarkActivity",
            "--ez",
            "suite_mode",
            "true",
            "--es",
            "engine",
            engine,
            "--es",
            "workload",
            step["workload"],
            "--es",
            "content_profile",
            step["contentProfile"],
            "--es",
            "layout_direction",
            step["layoutDirection"],
            "--ef",
            "font_scale",
            str(step["fontScale"]),
            "--es",
            "run_kind",
            step["runKind"],
            "--ei",
            "iteration",
            str(step["iteration"]),
            "--ei",
            "order_index",
            str(step["orderIndex"]),
            "--es",
            "motion_mode",
            motion_mode,
            "--es",
            "token",
            token,
            timeout=max(0.001, deadline - time.monotonic()),
        )
        return _await_suite_log(process, reader, token, deadline)


def _cmd_validate(args):
    records = load_jsonl(args.inputs)
    report = validate_records(records, expected_refresh_rate_hz=args.refresh_rate)
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0 if report["valid"] else 1


def _cmd_analyze(args):
    records = load_jsonl(args.inputs)
    summary = analyze_records(records)
    markdown = render_markdown(summary)
    if args.markdown_out:
        args.markdown_out.parent.mkdir(parents=True, exist_ok=True)
        args.markdown_out.write_text(markdown, encoding="utf-8")
    else:
        print(markdown)
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(
            json.dumps(serialize_summary_json(summary), indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    if args.strict and not summary["validation"]["valid"]:
        return 1
    return 0


def _validate_axis_args(args):
    if args.release_axes and (
        args.include_axes
        or args.content_profile
        or args.layout_direction
        or args.font_scale
    ):
        raise ValueError(
            "--release-axes cannot be combined with --include-axes or explicit "
            "--content-profile / --layout-direction / --font-scale filters"
        )


def _cmd_plan(args):
    try:
        _validate_axis_args(args)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 2
    tracks = args.track or ["candidate", "recycler-control"]
    workloads = args.workload or list(WORKLOADS)
    axes = resolve_axes(
        content_profiles=args.content_profile,
        layout_directions=args.layout_direction,
        font_scales=args.font_scale,
        include_default_axes=args.include_axes,
    )
    plan = build_execution_plan(
        tracks=tracks,
        workloads=workloads,
        iterations=args.iterations,
        run_kinds=tuple(args.run_kind or RUN_KINDS),
        axes=axes,
        include_release_axes=args.release_axes,
    )
    print(json.dumps(plan, indent=2, sort_keys=True))
    return 0


def _cmd_run_android(args):
    try:
        _validate_axis_args(args)
        tracks, apk_map = resolve_android_tracks(
            candidate_apk=args.candidate_apk,
            baseline_apk=args.baseline_apk,
            baseline_track=args.baseline_track,
        )
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 2

    if not args.serial:
        adb = shutil.which("adb")
        if not adb:
            print(
                "No adb binary found and no --serial supplied. Physical 60 Hz / 120 Hz "
                "hardware slots remain PENDING.",
                file=sys.stderr,
            )
            return 2
        proc = subprocess.run([adb, "devices", "-l"], capture_output=True, text=True, check=False)
        devices = parse_adb_devices(proc.stdout)
        physical = [d for d in devices if not d["emulator"]]
        if not physical:
            print(
                "No physical Android devices attached in `adb devices -l`. "
                "Physical 60 Hz / 120 Hz hardware slots remain PENDING. "
                "Pass --serial <emulator-id> explicitly to run on an emulator.",
                file=sys.stderr,
            )
            return 2
        args.serial = physical[0]["serial"]

    device = AdbDevice(args.serial)
    is_qemu = device.run("shell", "getprop", "ro.kernel.qemu") == "1"
    model = device.run("shell", "getprop", "ro.product.model")
    environment = classify_android_environment(is_qemu=is_qemu, model=model)
    fingerprint = device.run("shell", "getprop", "ro.build.fingerprint")
    ensure_screen_ready(device, input_mode=args.input_mode)

    apk_hashes = {
        track: hashlib.sha256(Path(path).read_bytes()).hexdigest()
        for track, path in apk_map.items()
    }
    workloads = args.workload or list(WORKLOADS)
    axes = resolve_axes(
        content_profiles=args.content_profile,
        layout_directions=args.layout_direction,
        font_scales=args.font_scale,
        include_default_axes=args.include_axes,
    )
    plan = build_execution_plan(
        tracks=tracks,
        workloads=workloads,
        iterations=args.iterations,
        run_kinds=tuple(args.run_kind or RUN_KINDS),
        axes=axes,
        include_release_axes=args.release_axes,
    )

    installed_apk = None
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with configured_animation_scale(device, args.motion_mode), configured_refresh_rate(
        device, args.refresh_rate
    ):
        with args.output.open("x", encoding="utf-8") as output:
            for step in plan:
                apk_path = apk_map[step["track"]]
                if installed_apk != apk_path:
                    device.run("install", "-r", str(apk_path))
                    device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE)
                    installed_apk = apk_path
                row = _run_android_trial(device, step, motion_mode=args.motion_mode)
                observed_track = row.get("artifactTrack")
                if observed_track != step["track"]:
                    raise RuntimeError(
                        f"APK emitted artifactTrack={observed_track!r} for planned track "
                        f"{step['track']!r}; verify --candidate-apk / --baseline-apk paths"
                    )
                if args.refresh_rate is not None:
                    observed_hz = row.get("refreshRateHz")
                    if not refresh_rate_matches_target(observed_hz, args.refresh_rate):
                        raise RuntimeError(
                            f"Display refresh rate did not lock to requested {args.refresh_rate} Hz "
                            f"band: observed refreshRateHz={observed_hz!r} for "
                            f"{step['workload']} ({step['track']})"
                        )
                    row["requestedRefreshRateHz"] = args.refresh_rate
                row["environment"] = environment
                row["inputMode"] = args.input_mode
                row["fingerprint"] = fingerprint
                row["apkSha256"] = apk_hashes[step["track"]]
                output.write(json.dumps(row, sort_keys=True) + "\n")
                output.flush()
                print(
                    f"{environment} {step['runKind']} {step['workload']} "
                    f"{step['contentProfile']}/{step['layoutDirection']}/{step['fontScale']}x "
                    f"{step['track']} iter={step['iteration']} order={step['orderIndex']}",
                    flush=True,
                )
    return 0


def _add_axis_arguments(subparser):
    subparser.add_argument("--content-profile", choices=CONTENT_PROFILES, action="append")
    subparser.add_argument("--layout-direction", choices=LAYOUT_DIRECTIONS, action="append")
    subparser.add_argument("--font-scale", type=float, action="append")
    subparser.add_argument(
        "--include-axes",
        action="store_true",
        help="Include the default variable-text, RTL, and 1.5x/2.0x large-font axis matrix",
    )
    subparser.add_argument(
        "--release-axes",
        action="store_true",
        help=(
            "Append the 7 warm release axis scenarios matching ReleaseSuiteExportTest "
            "alongside core workloads in one pass"
        ),
    )


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    val_p = subparsers.add_parser("validate", help="Validate benchmark JSONL files")
    val_p.add_argument("inputs", nargs="+", type=Path)
    val_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=VALID_REFRESH_RATES,
        help="Require every record to match the specified display refresh rate band (60 or 120 Hz)",
    )
    val_p.set_defaults(func=_cmd_validate)

    ana_p = subparsers.add_parser("analyze", help="Analyze JSONL files and render comparison tables")
    ana_p.add_argument("inputs", nargs="+", type=Path)
    ana_p.add_argument("--markdown-out", type=Path)
    ana_p.add_argument("--json-out", type=Path)
    ana_p.add_argument("--strict", action="store_true", help="Exit nonzero if validation fails")
    ana_p.set_defaults(func=_cmd_analyze)

    plan_p = subparsers.add_parser("plan", help="Print counterbalanced execution plan")
    plan_p.add_argument("--track", choices=ARTIFACT_TRACKS, action="append")
    plan_p.add_argument("--workload", choices=WORKLOADS, action="append")
    plan_p.add_argument("--run-kind", choices=RUN_KINDS, action="append")
    plan_p.add_argument("--iterations", type=int, default=5)
    _add_axis_arguments(plan_p)
    plan_p.set_defaults(func=_cmd_plan)

    run_p = subparsers.add_parser("run-android", help="Run suite on an Android emulator or device")
    run_p.add_argument(
        "--input-mode", choices=INPUT_MODES, default="touch",
        help="Require touch or D-pad input mode on the target display before collecting samples",
    )
    run_p.add_argument("--serial", help="ADB device serial (optional; fails cleanly if no device)")
    run_p.add_argument(
        "--candidate-apk",
        type=Path,
        help="Candidate benchmark release APK (runs counterbalanced candidate vs recycler-control)",
    )
    run_p.add_argument(
        "--baseline-apk",
        type=Path,
        help=(
            "Parchment baseline APK (alone runs baseline vs recycler-control with one install; "
            "combined runs all 3 tracks)"
        ),
    )
    run_p.add_argument(
        "--baseline-track",
        choices=BASELINE_TRACKS,
        default="baseline-2.4.0",
        help="Artifact track expected from --baseline-apk (default: baseline-2.4.0)",
    )
    run_p.add_argument(
        "--motion-mode",
        choices=ANDROID_MOTION_MODES,
        default="real-motion",
        help="Separate real-motion (animationScale=1.0) from deterministic CI (0.0)",
    )
    run_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=VALID_REFRESH_RATES,
        help="Lock Android display peak/min refresh rate to 60 or 120 Hz and restore on exit",
    )
    run_p.add_argument("--workload", choices=WORKLOADS, action="append")
    run_p.add_argument("--run-kind", choices=RUN_KINDS, action="append")
    run_p.add_argument("--iterations", type=int, default=5)
    _add_axis_arguments(run_p)
    run_p.add_argument("--output", type=Path, required=True)
    run_p.set_defaults(func=_cmd_run_android)

    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
