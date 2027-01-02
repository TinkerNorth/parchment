# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Shared constants, workload specs, dispersion math, and planning helpers for suite.py."""

import json
from pathlib import Path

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


def _is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def _is_int(value):
    return isinstance(value, int) and not isinstance(value, bool)


def _percentile_linear(ordered, quantile):
    if len(ordered) == 1:
        return ordered[0]
    position = (len(ordered) - 1) * quantile
    low = int(position)
    high = min(low + 1, len(ordered) - 1)
    fraction = position - low
    return ordered[low] + (ordered[high] - ordered[low]) * fraction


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
