#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Dedicated Phase 14 opt-in A/B benchmark runner, validator, and analyzer."""

import argparse
from collections import Counter, defaultdict
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parent))
import suite  # noqa: E402
from benchmark_schema import (  # noqa: E402
    check_apk, check_stage_bounds, check_totals, check_trial_id, expect_fields, frame_metrics,
    number, parse, read_android, require,
)

PACKAGE = suite.PACKAGE
ACTIVITY_COMPONENT = PACKAGE + "/.Phase14AbActivity"
INJECTOR_COMPONENT = PACKAGE + "/.Phase14AbInjector"
PARALLAX_LAYER_PREFIX = "ParchmentParallaxPlane"

SCENARIOS = (
    "touch-prediction",
    "agsl-carousel-mask",
    "downsampled-blur",
    "fling-layer-cache",
    "hwc-parallax-plane",
    "adpf-workload-hints",
    "compiled-layout-factory",
)

INSTRUMENTATION_SCENARIOS = frozenset({"touch-prediction", "adpf-workload-hints"})
ARMS = ("control", "treatment")
ABBA_ORDER = ("control", "treatment", "treatment", "control")
WARMUP_ORDER = ("control", "treatment")

SAFE_THERMAL_STATUSES = frozenset({"NONE", "LIGHT"})

SCENARIO_META = {
    "touch-prediction": {
        "title": "240 Hz Unbuffered Touch Ingestion + Visual Drag Prediction",
        "pr": "#249",
        "controlLabel": "`setTouchPredictionEnabled(false)` (VSYNC-batched, no prediction)",
        "treatmentLabel": "`setTouchPredictionEnabled(true)` (unbuffered + visual prediction)",
        "primaryMetric": "batchedHistorySamples",
        "secondaryMetric": "effectiveVisualLeadP50Px",
        "note": (
            "Disclosure: `Phase14AbInjector` uses `UiAutomation.injectInputEvent` at 240 Hz "
            "(`4 ms` spacing) to exercise `InputDispatcher -> ViewRootImpl`, not physical "
            "touch-IC digitizer scanout. `holdResidualPredictionPx` asserts `0.0` during "
            "stationary hold and post-`ACTION_UP`."
        ),
    },
    "agsl-carousel-mask": {
        "title": "AGSL SDF Rounded Carousel Masking",
        "pr": "#250",
        "controlLabel": "`setHardwareShaderMaskingEnabled(false)` (outline clip fallback)",
        "treatmentLabel": "`setHardwareShaderMaskingEnabled(true)` (API 33+ AGSL SDF shader)",
        "primaryMetric": "totalMsP50",
        "secondaryMetric": "gpuMsP50",
        "note": (
            "Quality-vs-GPU-cost structural measurement: AGSL SDF delivers sub-pixel "
            "anti-aliased rounded morphing across `48dp..156dp` multi-browse preview cards "
            "(2 large lanes on Pixel 8) via a per-window `RuntimeShader` pass while verifying "
            "120 Hz frame-budget headroom."
        ),
    },
    "downsampled-blur": {
        "title": "Quarter-Res `BlurEffects.DownsampledBlur` vs Full-Res `BlurEffects.apply`",
        "pr": "#250",
        "controlLabel": "`BlurEffects.apply(list, 24dp)` (full-resolution `RenderEffect`)",
        "treatmentLabel": "`BlurEffects.DownsampledBlur(0.25f)` (quarter-res `RenderNode`, 16x fewer fragments)",
        "primaryMetric": "gpuMsP50",
        "secondaryMetric": "totalMsP95",
        "note": (
            "Strict apples-to-apples single-draw-per-frame comparison over a live 180-frame "
            "scrolling list at `24dp` blur radius (`discard()` deferred to `onDetachedFromWindow()`)."
        ),
    },
    "fling-layer-cache": {
        "title": "Fast-Fling Ephemeral `RenderNode` Layer Caching",
        "pr": "#250",
        "controlLabel": "`setFlingLayerCachingEnabled(false)`",
        "treatmentLabel": "`setFlingLayerCachingEnabled(true)` (API 29+ ephemeral `RenderNode`)",
        "primaryMetric": "gpuMsP50",
        "secondaryMetric": "totalMsP50",
        "note": (
            "Measured on eligible static `SparklineCardView` items (4 `TextView`s + 24-segment "
            "vector sparkline) under a `6500 px/s` fling. Primary GPU/command-issue/frame timings "
            "capture compositor replay savings while `childOnDrawCount` serves as a diagnostic "
            "UI-recording counter; `postSettleCachedLayers` verifies immediate discard (`0`) with "
            "zero persistent VRAM leak. Trade-off: promoting all visible cards synchronously on "
            "the first fling frame creates a 1-frame rasterization spike (`totalMsP99`) that can "
            "occasionally shift the Mali GPU into a queued fence state (bimodal `gpuMsP50`), which "
            "is why fling layer caching remains opt-in."
        ),
    },
    "hwc-parallax-plane": {
        "title": "API 34+ HWC Hardware Background Parallax Plane",
        "pr": "#251",
        "controlLabel": "`setHardwareBackgroundPlaneEnabled(false)` (Canvas background draw)",
        "treatmentLabel": "`setHardwareBackgroundPlaneEnabled(true)` (`ParchmentParallaxPlane` HWC overlay)",
        "primaryMetric": "gpuMsP50",
        "secondaryMetric": "drawMsP50",
        "note": (
            "Measurement freezes at frame 180 before emitting `PHASE14_ACTIVE`, after which live "
            "`dumpsys SurfaceFlinger --hwclayers` verifies `ParchmentParallaxPlane` `DEVICE` "
            "composition during an unmeasured scrolling tail so dump overhead never contaminates "
            "`FrameMetrics`. Trade-offs: slight `pssKb` graphics-buffer overhead for "
            "double-buffered `HardwareBuffer` slots and a 1-frame tile-handoff tail spike "
            "(`totalMsP99` / `overrunCount`)."
        ),
    },
    "adpf-workload-hints": {
        "title": "API 36+ ADPF Power HAL Workload Hints",
        "pr": "#252",
        "controlLabel": "`setWorkloadHintSink(null)`",
        "treatmentLabel": "`AdpfWorkloadHintSink.create()` across 5 x 1,500 ms idle-dwell -> cold-burst cycles",
        "primaryMetric": "burstFirst6FramesP95Ms",
        "secondaryMetric": "burstFirst6FramesMaxMs",
        "note": (
            "Exercises `TOUCH_DOWN`, `FLING_START`, and `PROGRAMMATIC_JUMP` bursts after true "
            "1,500 ms idle dwells (zero UI/Choreographer work). On Pixel 8, Android HWUI already "
            "runs a platform ADPF session and input boost wakes CPUs on touch, so cold-burst "
            "deltas may be modest positive or neutral within IQR while verifying live Power HAL "
            "delivery and zero JNI/IPC regression."
        ),
    },
    "compiled-layout-factory": {
        "title": "Build-Time XML `layout-compiler` (`TypedViewFactory`) vs `LayoutInflater`",
        "pr": "#253",
        "controlLabel": "`LayoutInflater.inflate(R.layout.phase14_bench_card, parent, false)`",
        "treatmentLabel": "`Phase14BenchCardFactory.INSTANCE.createView(context, parent, 0)`",
        "primaryMetric": "inflateCpuUsPerCard",
        "secondaryMetric": "createViewTotalCpuMs",
        "note": (
            "Combines 200-card isolated creation (CPU, wall time, allocation bytes, plus automated "
            "9-view tree/ID/dimension parity check) with 60-card live 120 Hz cold-scroll "
            "`StagedAdapter` integration (`cacheSize=0`, `prefetchCount=0`)."
        ),
    },
}

# Tuple format: (json_field, display_label, unit, lower_is_better)
SCENARIO_METRICS = {
    "touch-prediction": (
        ("batchedHistorySamples", "Batched History Samples", "count", True),
        ("rawMoveEventsDelivered", "Raw MOVE Events Delivered", "count", False),
        ("touchCallbacksPerFrame", "Touch Callbacks / Frame", "cb/f", False),
        ("dragEventToDrawLatencyP50Ms", "Event-to-Draw Latency P50", "ms", True),
        ("dragEventToDrawLatencyP95Ms", "Event-to-Draw Latency P95", "ms", True),
        ("effectiveVisualLeadP50Px", "Visual Lead P50", "px", False),
        ("effectiveVisualLeadP95Px", "Visual Lead P95", "px", False),
        ("effectiveLagReductionMs", "Effective Lag Reduction", "ms", False),
        ("holdResidualPredictionPx", "Hold Residual Prediction", "px", True),
        ("totalMsP50", "Frame Total P50", "ms", True),
        ("totalMsP95", "Frame Total P95", "ms", True),
        ("totalMsP99", "Frame Total P99", "ms", True),
        ("inputMsP50", "Input P50", "ms", True),
        ("layoutMeasureMsP50", "Layout/Measure P50", "ms", True),
        ("drawMsP50", "Draw P50", "ms", True),
        ("overrunCount", "120 Hz Overruns", "count", True),
        ("allocatedBytes", "Allocated Bytes", "bytes", True),
    ),
    "agsl-carousel-mask": (
        ("totalMsP50", "Frame Total P50", "ms", True),
        ("totalMsP95", "Frame Total P95", "ms", True),
        ("totalMsP99", "Frame Total P99", "ms", True),
        ("drawMsP50", "Draw P50", "ms", True),
        ("drawMsP95", "Draw P95", "ms", True),
        ("syncMsP50", "Sync P50", "ms", True),
        ("commandIssueMsP50", "Command Issue P50", "ms", True),
        ("gpuMsP50", "GPU P50", "ms", True),
        ("gpuMsP95", "GPU P95", "ms", True),
        ("gpuMsP99", "GPU P99", "ms", True),
        ("overrunCount", "120 Hz Overruns", "count", True),
        ("droppedFrames", "Dropped Frames", "count", True),
        ("allocatedBytes", "Allocated Bytes", "bytes", True),
        ("pssKb", "PSS Memory", "KB", True),
    ),
    "downsampled-blur": (
        ("gpuMsP50", "GPU P50", "ms", True),
        ("gpuMsP95", "GPU P95", "ms", True),
        ("gpuMsP99", "GPU P99", "ms", True),
        ("totalMsP50", "Frame Total P50", "ms", True),
        ("totalMsP95", "Frame Total P95", "ms", True),
        ("totalMsP99", "Frame Total P99", "ms", True),
        ("commandIssueMsP50", "Command Issue P50", "ms", True),
        ("commandIssueMsP95", "Command Issue P95", "ms", True),
        ("drawMsP50", "Draw P50", "ms", True),
        ("drawMsP95", "Draw P95", "ms", True),
        ("overrunCount", "120 Hz Overruns", "count", True),
        ("droppedFrames", "Dropped Frames", "count", True),
        ("pssKb", "PSS Memory", "KB", True),
        ("allocatedBytes", "Allocated Bytes", "bytes", True),
    ),
    "fling-layer-cache": (
        ("gpuMsP50", "GPU P50", "ms", True),
        ("gpuMsP95", "GPU P95", "ms", True),
        ("commandIssueMsP50", "Command Issue P50", "ms", True),
        ("totalMsP50", "Frame Total P50", "ms", True),
        ("totalMsP95", "Frame Total P95", "ms", True),
        ("totalMsP99", "Frame Total P99", "ms", True),
        ("drawMsP50", "Draw P50", "ms", True),
        ("drawMsP95", "Draw P95", "ms", True),
        ("drawMsP99", "Draw P99", "ms", True),
        ("syncMsP50", "Sync P50", "ms", True),
        ("childOnDrawCount", "Sparkline `onDraw` Calls (diag)", "count", True),
        ("overrunCount", "120 Hz Overruns", "count", True),
        ("droppedFrames", "Dropped Frames", "count", True),
        ("scrollDistancePx", "Scroll Distance", "px", False),
        ("pssKb", "Post-Settle PSS", "KB", True),
    ),
    "hwc-parallax-plane": (
        ("gpuMsP50", "GPU P50", "ms", True),
        ("gpuMsP95", "GPU P95", "ms", True),
        ("gpuMsP99", "GPU P99", "ms", True),
        ("commandIssueMsP50", "Command Issue P50", "ms", True),
        ("drawMsP50", "Draw P50", "ms", True),
        ("drawMsP95", "Draw P95", "ms", True),
        ("totalMsP50", "Frame Total P50", "ms", True),
        ("totalMsP95", "Frame Total P95", "ms", True),
        ("totalMsP99", "Frame Total P99", "ms", True),
        ("syncMsP50", "Sync P50", "ms", True),
        ("backgroundDispatchDrawCount", "Background `dispatchDraw` Calls (total)", "count", True),
        ("backgroundOnDrawCount", "Background Child `onDraw` Calls (diag)", "count", True),
        ("overrunCount", "120 Hz Overruns", "count", True),
        ("pssKb", "PSS Memory", "KB", True),
    ),
    "adpf-workload-hints": (
        ("burstFirst6FramesP50Ms", "Cold-Burst First-6 P50", "ms", True),
        ("burstFirst6FramesP95Ms", "Cold-Burst First-6 P95", "ms", True),
        ("burstFirst6FramesMaxMs", "Cold-Burst First-6 Max", "ms", True),
        ("burstFirst6Overruns", "Cold-Burst First-6 Overruns", "count", True),
        ("totalMsP50", "Overall Frame Total P50", "ms", True),
        ("totalMsP95", "Overall Frame Total P95", "ms", True),
        ("totalMsP99", "Overall Frame Total P99", "ms", True),
        ("layoutMeasureMsP50", "Layout/Measure P50", "ms", True),
        ("layoutMeasureMsP95", "Layout/Measure P95", "ms", True),
        ("overrunCount", "Overall 120 Hz Overruns", "count", True),
        ("droppedFrames", "Dropped Frames", "count", True),
    ),
    "compiled-layout-factory": (
        ("inflateCpuUsPerCard", "Bulk Create CPU / Card (200x)", "us", True),
        ("inflateWallUsPerCard", "Bulk Create Wall / Card (200x)", "us", True),
        ("inflateAllocatedBytesPerCard", "Bulk Create Alloc / Card", "bytes", True),
        ("createViewTotalCpuMs", "Cold-Scroll `createView` Total CPU", "ms", True),
        ("createViewAvgCpuUs", "Cold-Scroll `createView` Avg CPU", "us", True),
        ("totalMsP50", "Cold-Scroll Frame Total P50", "ms", True),
        ("totalMsP95", "Cold-Scroll Frame Total P95", "ms", True),
        ("totalMsP99", "Cold-Scroll Frame Total P99", "ms", True),
        ("layoutMeasureMsP50", "Cold-Scroll Layout/Measure P50", "ms", True),
        ("layoutMeasureMsP95", "Cold-Scroll Layout/Measure P95", "ms", True),
        ("overrunCount", "Cold-Scroll Overruns", "count", True),
        ("allocatedBytes", "Cold-Scroll Allocated Bytes", "bytes", True),
    ),
}

ADPF_RESULT_NAMES = {
    0: "RESULT_OK",
    -1: "RESULT_UNAVAILABLE",
    -2: "RESULT_INVALID_HANDLE",
    -3: "RESULT_RATE_LIMITED",
    -4: "RESULT_NOT_SUPPORTED",
    -5: "RESULT_PIPE",
    -6: "RESULT_INVALID_ARG",
    -7: "RESULT_UNKNOWN",
    -8: "RESULT_PERMISSION_DENIED",
}


def _is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def _is_int(value):
    return isinstance(value, int) and not isinstance(value, bool)


def build_abba_plan(*, scenarios=None, blocks=5, warmup_pairs=1):
    """Build an ABBA counterbalanced trial plan across selected Phase 14 scenarios."""
    if blocks < 1:
        raise ValueError(f"blocks must be >= 1, got {blocks!r}")
    if warmup_pairs < 0:
        raise ValueError(f"warmup_pairs must be >= 0, got {warmup_pairs!r}")
    selected = list(SCENARIOS) if scenarios is None else list(scenarios)
    if not selected:
        raise ValueError("At least one scenario is required")
    seen_scenarios = set()
    for scenario in selected:
        if scenario not in SCENARIOS:
            raise ValueError(f"Unsupported Phase 14 scenario: {scenario!r}")
        if scenario in seen_scenarios:
            raise ValueError(f"Duplicate Phase 14 scenario: {scenario!r}")
        seen_scenarios.add(scenario)

    plan = []
    for scenario in selected:
        for warmup_index in range(warmup_pairs):
            for order_index, arm in enumerate(WARMUP_ORDER):
                plan.append(
                    {
                        "scenario": scenario,
                        "arm": arm,
                        "block": -(warmup_index + 1),
                        "orderIndex": order_index,
                        "warmup": True,
                    }
                )
        for block in range(blocks):
            for order_index, arm in enumerate(ABBA_ORDER):
                plan.append(
                    {
                        "scenario": scenario,
                        "arm": arm,
                        "block": block,
                        "orderIndex": order_index,
                        "warmup": False,
                    }
                )
    return plan


def parse_surfaceflinger_hwc_layer(dump_text, *, layer_prefix=PARALLAX_LAYER_PREFIX):
    """Parse `dumpsys SurfaceFlinger` HWC composition table for a target layer name prefix."""
    lines = dump_text.splitlines()
    in_hwc_table = False
    pending_layer_name = None

    def _extract_comp_type(columns):
        # Standard Android HWC table columns:
        # Z | Window Type | Comp Type | Transform | Disp Frame (LTRB) | Source Crop (LTRB) | ...
        if len(columns) >= 3:
            candidate = columns[2].strip()
            if candidate and re.match(r"^[A-Z][A-Z0-9_]*$", candidate):
                return candidate
        for token in columns:
            cleaned = token.strip()
            if cleaned in (
                "DEVICE",
                "CLIENT",
                "SOLID_COLOR",
                "CURSOR",
                "SIDEBAND",
                "DISPLAY_DECORATION",
                "SKIP_CLIENT_COLOR_TRANSFORM",
            ):
                return cleaned
        return "UNKNOWN"

    for raw_line in lines:
        stripped = raw_line.strip()
        if re.match(r"^Display\s+\S+(?:\s+\([^)]*\))*\s+HWC layers\b", stripped):
            in_hwc_table = True
            pending_layer_name = None
            continue
        if not in_hwc_table:
            continue
        if not stripped:
            in_hwc_table = False
            pending_layer_name = None
            continue
        if stripped.startswith("Window Infos:") or stripped.startswith("Displays ("):
            in_hwc_table = False
            pending_layer_name = None
            continue
        if set(stripped) <= {"-"}:
            pending_layer_name = None
            continue
        if stripped == "Layer name" or ("Comp Type" in stripped and "|" in stripped):
            pending_layer_name = None
            continue

        if "|" in stripped:
            cols = [part.strip() for part in stripped.split("|")]
            if pending_layer_name is not None:
                comp_type = _extract_comp_type(cols)
                return {
                    "sfLayerPresent": True,
                    "sfCompositionType": comp_type,
                    "sfMatchedRow": f"{pending_layer_name} | {stripped}",
                }
            # Fallback for single-line HWC table formats where layer name is in column 0.
            if cols and (
                cols[0].startswith(layer_prefix)
                or re.search(rf"\b{re.escape(layer_prefix)}(?:#|\b)", cols[0])
            ):
                comp_type = _extract_comp_type(cols[1:] if len(cols) >= 4 else cols)
                return {
                    "sfLayerPresent": True,
                    "sfCompositionType": comp_type,
                    "sfMatchedRow": stripped,
                }
            continue

        if stripped.startswith(layer_prefix) or re.search(
            rf"\b{re.escape(layer_prefix)}(?:#|\b)", stripped
        ):
            pending_layer_name = stripped
        else:
            pending_layer_name = None

    return {
        "sfLayerPresent": False,
        "sfCompositionType": "NONE",
        "sfMatchedRow": None,
    }


def check_adpf_hints(record, treatment):
    """Check accounting independently of the driver's scenarioValid flag."""
    api36 = number(record, "sdkInt", integer=True, minimum=31) >= 36
    active = api36 and treatment
    expect_fields(record, adpfEnabled=treatment, adpfAvailable=api36, adpfSessionActive=active)
    number(record, "scrollDistancePx", integer=True, minimum=1)
    dispatched = number(record, "adpfDispatchedHints", integer=True)
    accepted = number(record, "adpfAcceptedHints", integer=True)
    limited = number(record, "adpfRateLimitedHints", integer=True)
    last = number(record, "adpfLastResultCode", integer=True, minimum=min(ADPF_RESULT_NAMES))
    if active:
        require(dispatched >= 5, "treatment requires adpfDispatchedHints >= 5")
    else:
        require(dispatched == 0, "inactive session requires adpfDispatchedHints == 0")
        require(last == -1, "inactive session requires adpfLastResultCode == -1")
    other = dispatched - accepted - limited
    require(other >= 0, "ADPF accepted and rate-limited hints exceed dispatches")
    if active:
        # Every dispatched hint has one result. Other errors are valid observations.
        require(last in ADPF_RESULT_NAMES, "Unknown adpfLastResultCode")
        outcomes = {0: accepted, -3: limited}
        require(outcomes.get(last, other) > 0, "adpfLastResultCode contradicts hint counts")


def check_burst_slice(record):
    # Five disjoint ADPF bursts contribute at most their first six valid frames each.
    expect_fields(record, burstCycleCount=5)
    count = number(record, "burstFirst6FrameCount", integer=True, minimum=1)
    require(count <= min(record["frameCount"], 6 * record["burstCycleCount"]), "Invalid burstFirst6FrameCount")
    overruns = number(record, "burstFirst6Overruns", integer=True)
    require(overruns <= min(count, record["overrunCount"]) and
            count - overruns <= record["frameCount"] - record["overrunCount"], "Invalid burstFirst6Overruns")
    ranks = (("P50Ms", 50), ("P95Ms", 95), ("MaxMs", 100))
    samples = check_totals(record, "burstFirst6Frames", count, ranks)
    check_stage_bounds(record, [(count, samples)])


def validate_records(records, *, expected_refresh_rate_hz=None):
    """Validate Phase 14 A/B JSONL records, ABBA balance, and per-scenario structural invariants."""
    if expected_refresh_rate_hz is not None and expected_refresh_rate_hz not in suite.VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported expected_refresh_rate_hz: {expected_refresh_rate_hz!r}")

    errors = []
    warnings = []
    scenario_counts = Counter()
    trial_ids = set()
    apk = None
    # scenario -> block -> list of (orderIndex, arm)
    block_orders = defaultdict(lambda: defaultdict(list))
    observed_refresh_bands = set()

    if not records:
        errors.append("No Phase 14 A/B records found")

    for index, record in enumerate(records):
        prefix = f"record[{index}]"
        if not _is_int(record.get("schemaVersion")) or record["schemaVersion"] != 1:
            errors.append(f"{prefix}: expected schemaVersion=1, got {record.get('schemaVersion')!r}")

        scenario = record.get("scenario")
        if scenario not in SCENARIOS:
            errors.append(f"{prefix}: unknown scenario {scenario!r}")
            continue
        scenario_counts[scenario] += 1

        arm = record.get("arm")
        if arm not in ARMS:
            errors.append(f"{prefix}: invalid arm {arm!r}")

        if record.get("warmup") is not False:
            errors.append(f"{prefix}: measured JSONL must not include warmup records")

        if record.get("artifactTrack") != "candidate":
            errors.append(
                f"{prefix}: expected artifactTrack='candidate', got {record.get('artifactTrack')!r}"
            )

        block = record.get("block")
        order_index = record.get("orderIndex")
        if not _is_int(block) or block < 0:
            errors.append(f"{prefix}: block must be nonnegative int, got {block!r}")
        if not _is_int(order_index) or order_index not in (0, 1, 2, 3):
            errors.append(f"{prefix}: orderIndex must be in 0..3 for ABBA, got {order_index!r}")
        if _is_int(block) and block >= 0 and _is_int(order_index) and arm in ARMS:
            block_orders[scenario][block].append((order_index, arm))

        if record.get("scenarioValid") is not True:
            errors.append(
                f"{prefix}: scenarioValid is not True for {scenario}/{arm} "
                f"(detail={record.get('validationDetail')!r})"
            )

        env = record.get("environment")
        is_android = env in ("emulator", "physical-hardware")
        if not is_android:
            errors.append(f"{prefix}: Phase 14 A/B requires Android hardware/emulator, got {env!r}")

        sdk = record.get("sdkInt")
        if not _is_int(sdk) or sdk < 31:
            errors.append(f"{prefix}: sdkInt must be an integer >= 31, got {sdk!r}")

        refresh = record.get("refreshRateHz")
        refresh_valid = _is_number(refresh) and float(refresh) > 0.0
        if not refresh_valid:
            errors.append(f"{prefix}: missing/invalid refreshRateHz {refresh!r}")
        else:
            observed_refresh_bands.add(suite.refresh_rate_band(refresh))
            requested = record.get("requestedRefreshRateHz")
            if requested is not None:
                if not _is_int(requested) or requested not in suite.VALID_REFRESH_RATES:
                    errors.append(f"{prefix}: invalid requestedRefreshRateHz {requested!r}")
                elif not suite.refresh_rate_matches_target(refresh, requested):
                    errors.append(
                        f"{prefix}: refreshRateHz {refresh!r} does not match requested {requested} Hz"
                    )
            if expected_refresh_rate_hz is not None and not suite.refresh_rate_matches_target(
                refresh, expected_refresh_rate_hz
            ):
                errors.append(
                    f"{prefix}: refreshRateHz {refresh!r} does not match expected "
                    f"{expected_refresh_rate_hz} Hz"
                )

        anim_scale = record.get("animationScale")
        if not _is_number(anim_scale) or float(anim_scale) <= 0.0:
            errors.append(f"{prefix}: requires positive animationScale, got {anim_scale!r}")

        for thermal_key in ("thermalStatusBefore", "thermalStatusAfter"):
            status = record.get(thermal_key)
            if not status:
                errors.append(f"{prefix}: missing {thermal_key}")
            elif status not in SAFE_THERMAL_STATUSES:
                warnings.append(f"{prefix}: elevated {thermal_key}={status} in {scenario}/{arm}")

        try:
            check_trial_id(record, trial_ids)
            apk = check_apk(record, apk)
            frame_metrics(record, 1)
            if scenario == "adpf-workload-hints":
                check_burst_slice(record)
        except ValueError as error:
            errors.append(f"{prefix}: {error}")

        # Scenario-specific structural invariants
        is_treatment = arm == "treatment"
        if scenario == "touch-prediction":
            if record.get("touchPredictionEnabled") is not is_treatment:
                errors.append(f"{prefix}: touchPredictionEnabled mismatch for {arm}")
            residual = record.get("holdResidualPredictionPx")
            if not _is_number(residual) or float(residual) != 0.0:
                errors.append(
                    f"{prefix}: holdResidualPredictionPx must be 0.0, got {residual!r}"
                )
            if not _is_int(record.get("rawMoveEventsDelivered")) or record["rawMoveEventsDelivered"] <= 0:
                errors.append(f"{prefix}: rawMoveEventsDelivered must be > 0")
            if not _is_int(record.get("steadyDragFrames")) or record["steadyDragFrames"] < 20:
                errors.append(
                    f"{prefix}: steadyDragFrames must be >= 20, got {record.get('steadyDragFrames')!r}"
                )
            if is_treatment:
                lead = record.get("effectiveVisualLeadP50Px")
                if not _is_number(lead) or float(lead) <= 0.0:
                    errors.append(
                        f"{prefix}: treatment effectiveVisualLeadP50Px must be > 0, got {lead!r}"
                    )
        elif scenario == "agsl-carousel-mask":
            if record.get("agslMaskActive") is not is_treatment:
                errors.append(
                    f"{prefix}: agslMaskActive={record.get('agslMaskActive')!r} expected {is_treatment}"
                )
        elif scenario == "downsampled-blur":
            draws = record.get("downsampledDrawCount")
            if is_treatment:
                if not _is_int(draws) or draws <= 0:
                    errors.append(f"{prefix}: treatment downsampledDrawCount must be > 0, got {draws!r}")
            else:
                if draws != 0:
                    errors.append(f"{prefix}: control downsampledDrawCount must be 0, got {draws!r}")
                if record.get("fullResBlurApplied") is not True:
                    errors.append(f"{prefix}: control fullResBlurApplied must be True")
        elif scenario == "fling-layer-cache":
            peak = record.get("peakCachedLayers")
            post = record.get("postSettleCachedLayers")
            if post != 0:
                errors.append(f"{prefix}: postSettleCachedLayers must be 0, got {post!r}")
            if is_treatment:
                if not _is_int(peak) or peak <= 0:
                    errors.append(f"{prefix}: treatment peakCachedLayers must be > 0, got {peak!r}")
            else:
                if peak != 0:
                    errors.append(f"{prefix}: control peakCachedLayers must be 0, got {peak!r}")
            if not _is_number(record.get("scrollDistancePx")) or record["scrollDistancePx"] <= 0:
                errors.append(f"{prefix}: scrollDistancePx must be > 0")
        elif scenario == "hwc-parallax-plane":
            if record.get("hardwarePlaneActive") is not is_treatment:
                errors.append(
                    f"{prefix}: hardwarePlaneActive={record.get('hardwarePlaneActive')!r} "
                    f"expected {is_treatment}"
                )
            sf_present = record.get("sfLayerPresent")
            sf_comp = record.get("sfCompositionType")
            if is_treatment:
                if sf_present is not True:
                    errors.append(
                        f"{prefix}: treatment requires sfLayerPresent=True for {PARALLAX_LAYER_PREFIX}"
                    )
                if sf_comp != "DEVICE":
                    errors.append(
                        f"{prefix}: treatment requires sfCompositionType='DEVICE', got {sf_comp!r}"
                    )
            else:
                if sf_present is not False or sf_comp != "NONE":
                    errors.append(
                        f"{prefix}: control requires sfLayerPresent=False & sfCompositionType='NONE', "
                        f"got present={sf_present!r} comp={sf_comp!r}"
                    )
        elif scenario == "adpf-workload-hints":
            try:
                check_adpf_hints(record, is_treatment)
            except ValueError as error:
                errors.append(f"{prefix}: {error}")
        elif scenario == "compiled-layout-factory":
            if record.get("structuralParity") is not True:
                errors.append(f"{prefix}: compiled-layout-factory structuralParity must be True")
            if not _is_number(record.get("inflateCpuUsPerCard")) or record["inflateCpuUsPerCard"] <= 0:
                errors.append(f"{prefix}: inflateCpuUsPerCard must be > 0")
            if not _is_int(record.get("createViewCount")) or record["createViewCount"] < 40:
                errors.append(
                    f"{prefix}: createViewCount must be >= 40, got {record.get('createViewCount')!r}"
                )

    if len(observed_refresh_bands) > 1:
        errors.append(f"Mixed refresh rate bands in dataset: {sorted(observed_refresh_bands)}")

    # Verify strict ABBA block counterbalancing per scenario
    expected_abba_pairs = [(idx, arm) for idx, arm in enumerate(ABBA_ORDER)]
    for scenario, blocks_map in sorted(block_orders.items()):
        block_ids = sorted(blocks_map.keys())
        if block_ids != list(range(len(block_ids))):
            errors.append(
                f"{scenario}: non-contiguous ABBA block indices {block_ids}"
            )
        for block_id, pairs in sorted(blocks_map.items()):
            sorted_pairs = sorted(pairs)
            if sorted_pairs != expected_abba_pairs:
                errors.append(
                    f"{scenario} block {block_id}: ABBA order violated, expected "
                    f"{expected_abba_pairs}, got {sorted_pairs}"
                )

    return {
        "valid": not errors,
        "recordCount": len(records),
        "scenarioCounts": dict(sorted(scenario_counts.items())),
        "errors": errors,
        "warnings": warnings,
    }


def compute_paired_block_deltas(records, metric_field):
    """Compute per-ABBA-block paired delta: mean(B_block) - mean(A_block) for each complete block."""
    by_block = defaultdict(lambda: {"control": [], "treatment": []})
    for record in records:
        block = record.get("block")
        arm = record.get("arm")
        val = record.get(metric_field)
        if _is_int(block) and block >= 0 and arm in ARMS and _is_number(val):
            by_block[block][arm].append(float(val))
    deltas = []
    for block_id in sorted(by_block.keys()):
        ctrl = by_block[block_id]["control"]
        treat = by_block[block_id]["treatment"]
        if len(ctrl) == 2 and len(treat) == 2:
            mean_ctrl = sum(ctrl) / len(ctrl)
            mean_treat = sum(treat) / len(treat)
            deltas.append(mean_treat - mean_ctrl)
    return deltas


def _summarize_structural_proof(scenario, ctrl_records, treat_records):
    if scenario == "touch-prediction":
        all_residuals = [
            float(r["holdResidualPredictionPx"])
            for r in ctrl_records + treat_records
            if _is_number(r.get("holdResidualPredictionPx"))
        ]
        return {
            "maxHoldResidualPredictionPx": max(all_residuals) if all_residuals else None,
            "treatmentEnabledCount": sum(
                1 for r in treat_records if r.get("touchPredictionEnabled") is True
            ),
            "controlDisabledCount": sum(
                1 for r in ctrl_records if r.get("touchPredictionEnabled") is False
            ),
        }
    if scenario == "agsl-carousel-mask":
        return {
            "treatmentAgslActiveCount": sum(
                1 for r in treat_records if r.get("agslMaskActive") is True
            ),
            "controlAgslActiveCount": sum(
                1 for r in ctrl_records if r.get("agslMaskActive") is True
            ),
            "treatmentTotal": len(treat_records),
            "controlTotal": len(ctrl_records),
        }
    if scenario == "downsampled-blur":
        draws = [r["downsampledDrawCount"] for r in treat_records if _is_int(r.get("downsampledDrawCount"))]
        return {
            "controlFullResAppliedCount": sum(
                1 for r in ctrl_records if r.get("fullResBlurApplied") is True
            ),
            "treatmentDownsampledDrawsMedian": (
                suite.compute_dispersion(draws)["median"] if draws else None
            ),
        }
    if scenario == "fling-layer-cache":
        peaks = [r["peakCachedLayers"] for r in treat_records if _is_int(r.get("peakCachedLayers"))]
        post_max = max(
            (r.get("postSettleCachedLayers", 0) for r in ctrl_records + treat_records),
            default=0,
        )
        return {
            "treatmentPeakCachedLayersMedian": (
                suite.compute_dispersion(peaks)["median"] if peaks else None
            ),
            "maxPostSettleCachedLayers": post_max,
        }
    if scenario == "hwc-parallax-plane":
        comp_counts = Counter(r.get("sfCompositionType", "NONE") for r in treat_records)
        ctrl_comp_counts = Counter(r.get("sfCompositionType", "NONE") for r in ctrl_records)
        sample_row = next(
            (r.get("sfMatchedRow") for r in treat_records if r.get("sfMatchedRow")), None
        )
        return {
            "treatmentActiveCount": sum(
                1 for r in treat_records if r.get("hardwarePlaneActive") is True
            ),
            "treatmentSfCompositionCounts": dict(sorted(comp_counts.items())),
            "controlSfCompositionCounts": dict(sorted(ctrl_comp_counts.items())),
            "sampleSfMatchedRow": sample_row,
        }
    if scenario == "adpf-workload-hints":
        dispatched = [
            r["adpfDispatchedHints"]
            for r in treat_records
            if _is_int(r.get("adpfDispatchedHints"))
        ]
        accepted = [
            r["adpfAcceptedHints"] for r in treat_records if _is_int(r.get("adpfAcceptedHints"))
        ]
        rate_limited = [
            r["adpfRateLimitedHints"]
            for r in treat_records
            if _is_int(r.get("adpfRateLimitedHints"))
        ]
        result_codes = Counter(
            ADPF_RESULT_NAMES.get(code, str(code)) if _is_int(code) else "INVALID"
            for code in (r.get("adpfLastResultCode") for r in treat_records)
        )
        return {
            "adpfAvailableCount": sum(1 for r in treat_records if r.get("adpfAvailable") is True),
            "adpfSessionActiveCount": sum(
                1 for r in treat_records if r.get("adpfSessionActive") is True
            ),
            "dispatchedHintsMedian": (
                suite.compute_dispersion(dispatched)["median"] if dispatched else None
            ),
            "dispatchedHintsTotal": sum(dispatched),
            "acceptedHintsTotal": sum(accepted),
            "rateLimitedHintsTotal": sum(rate_limited),
            "lastResultCodeCounts": dict(sorted(result_codes.items())),
        }
    if scenario == "compiled-layout-factory":
        return {
            "structuralParityPassedCount": sum(
                1 for r in ctrl_records + treat_records if r.get("structuralParity") is True
            ),
            "totalTrials": len(ctrl_records) + len(treat_records),
            "cardViewCount": next(
                (r.get("cardViewCount") for r in treat_records if _is_int(r.get("cardViewCount"))),
                None,
            ),
        }
    return {}


def analyze_records(records, *, expected_refresh_rate_hz=None):
    """Validate and compute paired ABBA A/B statistics across all scenarios."""
    validation = validate_records(records, expected_refresh_rate_hz=expected_refresh_rate_hz)
    by_scenario = defaultdict(list)
    for record in records:
        scenario = record.get("scenario")
        if scenario in SCENARIOS:
            by_scenario[scenario].append(record)

    device_models = sorted({r.get("deviceModel", "unknown") for r in records if r.get("deviceModel")})
    sdks = sorted({r.get("sdkInt") for r in records if _is_int(r.get("sdkInt"))})
    fingerprints = sorted({r.get("fingerprint") for r in records if r.get("fingerprint")})
    refresh_rates = [
        float(r["refreshRateHz"]) for r in records if _is_number(r.get("refreshRateHz"))
    ]
    thermal_before = Counter(r.get("thermalStatusBefore", "UNKNOWN") for r in records)
    thermal_after = Counter(r.get("thermalStatusAfter", "UNKNOWN") for r in records)

    metadata = {
        "deviceModels": device_models,
        "sdkInts": sdks,
        "fingerprints": fingerprints,
        "refreshRateMedianHz": (
            suite.compute_dispersion(refresh_rates)["median"] if refresh_rates else None
        ),
        "totalTrials": len(records),
        "thermalBeforeCounts": dict(sorted(thermal_before.items())),
        "thermalAfterCounts": dict(sorted(thermal_after.items())),
    }

    scenarios_summary = {}
    for scenario in SCENARIOS:
        sc_records = by_scenario.get(scenario, [])
        if not sc_records:
            continue
        ctrl_records = [r for r in sc_records if r.get("arm") == "control"]
        treat_records = [r for r in sc_records if r.get("arm") == "treatment"]
        blocks = sorted({r["block"] for r in sc_records if _is_int(r.get("block")) and r["block"] >= 0})

        metrics_out = {}
        for field, label, unit, lower_is_better in SCENARIO_METRICS[scenario]:
            ctrl_vals = [float(r[field]) for r in ctrl_records if _is_number(r.get(field))]
            treat_vals = [float(r[field]) for r in treat_records if _is_number(r.get(field))]
            if not ctrl_vals or not treat_vals:
                continue
            ctrl_disp = suite.compute_dispersion(ctrl_vals)
            treat_disp = suite.compute_dispersion(treat_vals)
            block_deltas = compute_paired_block_deltas(sc_records, field)
            delta_disp = suite.compute_dispersion(block_deltas) if block_deltas else None
            pct_change = (
                ((treat_disp["median"] - ctrl_disp["median"]) / ctrl_disp["median"]) * 100.0
                if ctrl_disp["median"] != 0.0
                else None
            )
            paired_pct = (
                (delta_disp["median"] / ctrl_disp["median"]) * 100.0
                if delta_disp is not None and ctrl_disp["median"] != 0.0
                else None
            )
            metrics_out[field] = {
                "label": label,
                "unit": unit,
                "lowerIsBetter": lower_is_better,
                "control": ctrl_disp,
                "treatment": treat_disp,
                "pairedBlockDelta": delta_disp,
                "percentChange": pct_change,
                "pairedPercentChange": paired_pct,
            }

        scenarios_summary[scenario] = {
            "meta": SCENARIO_META[scenario],
            "blocks": len(blocks),
            "controlCount": len(ctrl_records),
            "treatmentCount": len(treat_records),
            "metrics": metrics_out,
            "structuralProof": _summarize_structural_proof(scenario, ctrl_records, treat_records),
        }

    return {
        "schemaVersion": 1,
        "validation": validation,
        "metadata": metadata,
        "scenarios": scenarios_summary,
    }


def _fmt_value(value, unit, *, signed=False):
    if value is None:
        return "N/A"
    sign = "+" if signed and value > 0 else ""
    if unit in ("count", "bytes", "KB", "px") and abs(value - round(value)) < 1e-6:
        return f"{sign}{int(round(value)):,}"
    if unit in ("bytes", "KB"):
        return f"{sign}{value:,.1f}"
    if unit == "us":
        return f"{sign}{value:.2f}"
    if unit == "ms":
        return f"{sign}{value:.3f}"
    return f"{sign}{value:.2f}"


def _fmt_disp(disp, unit, *, signed=False):
    if disp is None:
        return "N/A"
    med = _fmt_value(disp["median"], unit, signed=signed)
    q1 = _fmt_value(disp["q1"], unit, signed=signed)
    q3 = _fmt_value(disp["q3"], unit, signed=signed)
    suffix = f" {unit}" if unit not in ("count",) else ""
    return f"{med}{suffix} [{q1}..{q3}]"


def _fmt_pct(pct):
    if pct is None:
        return "N/A"
    sign = "+" if pct > 0 else ""
    return f"{sign}{pct:.1f}%"


def render_markdown(summary):
    """Render a publication-grade Markdown report from an analyzed Phase 14 A/B summary."""
    meta = summary["metadata"]
    val = summary["validation"]
    lines = [
        "# Phase 14 Opt-In Capabilities — Dedicated A/B Benchmark Report",
        "",
        "## Hardware & Experimental Controls",
        "",
        f"- **Device(s)**: {', '.join(meta['deviceModels']) or 'unknown'} "
        f"(API {', '.join(str(s) for s in meta['sdkInts']) or 'unknown'})",
        f"- **Observed Display Refresh Rate (median)**: "
        f"{meta['refreshRateMedianHz']:.1f} Hz" if meta["refreshRateMedianHz"] else "- **Observed Display Refresh Rate**: N/A",
        f"- **Total Measured Trials**: {meta['totalTrials']}",
        f"- **Validation Status**: {'PASS' if val['valid'] else 'FAIL'} "
        f"({len(val['errors'])} errors, {len(val['warnings'])} warnings)",
        "- **Counterbalancing**: Paired ABBA blocks (`control, treatment, treatment, control`; "
        "mean within-block order index = `1.5` for both arms)",
        "- **Isolation**: `am force-stop mobi.parchment.benchmark` before every trial, "
        "non-debuggable `<profileable/>` release APK precompiled via `cmd package compile -f -m speed`",
        f"- **Thermal Status (Before / After)**: "
        f"`{meta['thermalBeforeCounts']}` / `{meta['thermalAfterCounts']}`",
        "",
        "## Executive Summary",
        "",
        "| Scenario | PR | Trials (A/B) | Primary Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Delta [Q1..Q3] | % Change |",
        "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ]

    for scenario in SCENARIOS:
        sc = summary["scenarios"].get(scenario)
        if not sc:
            continue
        sc_meta = sc["meta"]
        primary_key = sc_meta["primaryMetric"]
        metric = sc["metrics"].get(primary_key)
        if metric is None and sc["metrics"]:
            metric = next(iter(sc["metrics"].values()))
        if metric is None:
            continue
        unit = metric["unit"]
        lines.append(
            f"| `{scenario}` | {sc_meta['pr']} | {sc['controlCount']}/{sc['treatmentCount']} | "
            f"{metric['label']} | {_fmt_disp(metric['control'], unit)} | "
            f"{_fmt_disp(metric['treatment'], unit)} | "
            f"{_fmt_disp(metric['pairedBlockDelta'], unit, signed=True)} | "
            f"{_fmt_pct(metric['pairedPercentChange'])} |"
        )

    lines.append("")
    lines.append("## Detailed Per-Scenario Results")
    lines.append("")

    for idx, scenario in enumerate(SCENARIOS, start=1):
        sc = summary["scenarios"].get(scenario)
        if not sc:
            continue
        sc_meta = sc["meta"]
        lines.append(f"### {idx}. `{scenario}` — {sc_meta['title']} ({sc_meta['pr']})")
        lines.append("")
        lines.append(f"- **Control (A)**: {sc_meta['controlLabel']}")
        lines.append(f"- **Treatment (B)**: {sc_meta['treatmentLabel']}")
        lines.append(
            f"- **Design**: {sc['blocks']} ABBA block(s) "
            f"({sc['controlCount']} Control + {sc['treatmentCount']} Treatment measured trials)"
        )
        proof = sc["structuralProof"]
        if proof:
            proof_parts = [f"`{k}={v}`" for k, v in proof.items() if v is not None]
            lines.append(f"- **Structural Verification**: {', '.join(proof_parts)}")
        lines.append(f"- **Notes**: {sc_meta['note']}")
        lines.append("")
        lines.append(
            "| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | "
            "Paired ABBA Block Delta [Q1..Q3] | % Change |"
        )
        lines.append("| --- | --- | --- | --- | --- |")
        for field, _, _, _ in SCENARIO_METRICS[scenario]:
            m = sc["metrics"].get(field)
            if not m:
                continue
            unit = m["unit"]
            lines.append(
                f"| {m['label']} | {_fmt_disp(m['control'], unit)} | "
                f"{_fmt_disp(m['treatment'], unit)} | "
                f"{_fmt_disp(m['pairedBlockDelta'], unit, signed=True)} | "
                f"{_fmt_pct(m['pairedPercentChange'])} |"
            )
        lines.append("")

    return "\n".join(lines).rstrip() + "\n"


def _live_logcat(command):
    return suite._live_suite_log(command)


def _await_phase14_log(
    process,
    reader,
    token,
    deadline,
    *,
    ready=False,
    on_active=None,
    instrument_proc=None,
    instrument_exit_grace_sec=1.5,
):
    stage = "starting logcat" if ready else "waiting for PHASE14_RESULT"
    fragment = b""
    active_result = None
    active_seen = False
    instrument_exited_at = None
    while time.monotonic() < deadline:
        chunk = reader.readline()
        if not chunk:
            if process.poll() is not None:
                raise RuntimeError(f"logcat exited ({process.returncode}) for {token} while {stage}")
            if instrument_proc is not None:
                rc = instrument_proc.poll()
                if rc is not None:
                    now = time.monotonic()
                    if instrument_exited_at is None:
                        instrument_exited_at = now
                    elif now - instrument_exited_at >= instrument_exit_grace_sec:
                        raise RuntimeError(
                            f"Phase14AbInjector exited prematurely (rc={rc}) for {token} while {stage}"
                        )
            time.sleep(min(0.02, max(0.0, deadline - time.monotonic())))
            continue
        fragment += chunk
        if not fragment.endswith(b"\n"):
            continue
        line = fragment.decode("utf-8", errors="replace").rstrip("\r\n")
        fragment = b""
        if ready and line == "READY-" + token:
            return None, None
        suite.check_trial_failure(line, token)
        if not ready and on_active is not None and line == "PHASE14_ACTIVE " + token:
            active_seen = True
            active_result = on_active()
            continue
        marker = "PHASE14_RESULT " + token + " "
        if not ready and line.startswith(marker):
            try:
                payload = parse(line[len(marker) :])
                require(isinstance(payload, dict), "Expected a result object")
                expect_fields(payload, trialId=token)
            except ValueError:
                raise RuntimeError(f"Invalid PHASE14_RESULT for {token}") from None
            return payload, (active_seen, active_result)
    raise RuntimeError(f"Phase 14 trial {token} timed out {stage}")


def parse_thermal_status(output):
    """Parse Android `dumpsys thermalservice` status code into a canonical thermal status name."""
    match = re.search(r"(?:Thermal|Current)\s+Status:\s*(\d+)", output or "")
    if not match:
        return None
    code = int(match.group(1))
    names = {
        0: "NONE",
        1: "LIGHT",
        2: "MODERATE",
        3: "SEVERE",
        4: "CRITICAL",
        5: "EMERGENCY",
        6: "SHUTDOWN",
    }
    return names.get(code, f"UNKNOWN_{code}")


def _query_thermal_status(device):
    try:
        output = device.run("shell", "dumpsys", "thermalservice", timeout=10)
    except Exception:
        return None
    return parse_thermal_status(output)


def _capture_surfaceflinger_hwc(device, *, layer_prefix=PARALLAX_LAYER_PREFIX):
    """Capture HWC layers via `--hwclayers` fast path, falling back to full SurfaceFlinger dump."""
    sf_dump = ""
    try:
        candidate = device.run("shell", "dumpsys", "SurfaceFlinger", "--hwclayers", timeout=15)
        if candidate and "HWC layers" in candidate:
            sf_dump = candidate
    except Exception:
        sf_dump = ""
    if not sf_dump:
        sf_dump = device.run("shell", "dumpsys", "SurfaceFlinger", timeout=15)
    return parse_surfaceflinger_hwc_layer(sf_dump, layer_prefix=layer_prefix)


def _reap_instrument_proc(proc, *, timeout=5.0, force_kill=False):
    if force_kill and proc.poll() is None:
        proc.kill()
    try:
        stdout, stderr = proc.communicate(timeout=max(0.1, timeout))
    except subprocess.TimeoutExpired:
        proc.kill()
        stdout, stderr = proc.communicate()
    return stdout or "", stderr or ""


def _cool_down_if_warm(device, last_thermal_status, *, max_wait_sec=20.0):
    if last_thermal_status in SAFE_THERMAL_STATUSES or last_thermal_status is None:
        return
    print(
        f"WARNING: Thermal status reached {last_thermal_status}; pausing up to "
        f"{max_wait_sec:.0f}s to cool down...",
        file=sys.stderr,
        flush=True,
    )
    deadline = time.monotonic() + max_wait_sec
    while time.monotonic() < deadline:
        time.sleep(2.0)
        current = _query_thermal_status(device)
        if current in SAFE_THERMAL_STATUSES:
            print(f"Thermal status recovered to {current}; resuming.", file=sys.stderr, flush=True)
            return


def _run_phase14_trial(device, step, *, timeout=60):
    token = uuid.uuid4().hex
    scenario = step["scenario"]
    device.run("shell", "am", "force-stop", PACKAGE)
    deadline = time.monotonic() + timeout

    def capture_surfaceflinger():
        return _capture_surfaceflinger_hwc(device, layer_prefix=PARALLAX_LAYER_PREFIX)

    on_active = capture_surfaceflinger if scenario == "hwc-parallax-plane" else None
    instrument_proc = None

    with _live_logcat(device.command) as (log_proc, reader):
        device.run(
            "shell",
            "log",
            "-p",
            "i",
            "-t",
            "ParchmentBench",
            "READY-" + token,
            timeout=max(1.0, deadline - time.monotonic()),
        )
        _await_phase14_log(log_proc, reader, token, deadline, ready=True)

        if scenario in INSTRUMENTATION_SCENARIOS:
            instrument_cmd = device.command + [
                "shell",
                "am",
                "instrument",
                "-w",
                "-e",
                "scenario",
                scenario,
                "-e",
                "arm",
                step["arm"],
                "-e",
                "token",
                token,
                "-e",
                "block",
                str(step["block"]),
                "-e",
                "order_index",
                str(step["orderIndex"]),
                "-e",
                "warmup",
                "true" if step["warmup"] else "false",
                INJECTOR_COMPONENT,
            ]
            instrument_proc = subprocess.Popen(
                instrument_cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
            )
        else:
            device.run(
                "shell",
                "am",
                "start",
                "-n",
                ACTIVITY_COMPONENT,
                "--es",
                "scenario",
                scenario,
                "--es",
                "arm",
                step["arm"],
                "--es",
                "token",
                token,
                "--ei",
                "block",
                str(step["block"]),
                "--ei",
                "order_index",
                str(step["orderIndex"]),
                "--ez",
                "warmup",
                "true" if step["warmup"] else "false",
                timeout=max(1.0, deadline - time.monotonic()),
            )

        primary_error = None
        try:
            row, active_info = _await_phase14_log(
                log_proc,
                reader,
                token,
                deadline,
                on_active=on_active,
                instrument_proc=instrument_proc,
            )
        except BaseException as exc:
            primary_error = exc
            raise
        finally:
            if instrument_proc is not None:
                stdout, _ = _reap_instrument_proc(
                    instrument_proc,
                    timeout=max(2.0, min(10.0, deadline - time.monotonic())),
                    force_kill=(primary_error is not None),
                )
                if primary_error is None:
                    if (
                        instrument_proc.returncode != 0
                        or "INSTRUMENTATION_CODE: -1" not in stdout
                    ):
                        raise RuntimeError(
                            f"Phase14AbInjector failed (rc={instrument_proc.returncode}) for "
                            f"{scenario}/{step['arm']}"
                        )

    if scenario == "hwc-parallax-plane":
        active_seen, sf_info = active_info
        if not active_seen or sf_info is None:
            raise RuntimeError(
                f"Did not observe PHASE14_ACTIVE marker for live SurfaceFlinger capture on "
                f"{scenario}/{step['arm']}"
            )
        row.update(sf_info)

    return row


def _select_device_serial(requested_serial):
    if requested_serial:
        return requested_serial
    adb = shutil.which("adb")
    if not adb:
        raise RuntimeError("No adb binary found and no --serial supplied")
    proc = subprocess.run([adb, "devices", "-l"], capture_output=True, text=True, check=False)
    devices = suite.parse_adb_devices(proc.stdout)
    physical = [d for d in devices if not d["emulator"]]
    if not physical:
        raise RuntimeError(
            "No physical Android device attached in `adb devices -l`; pass --serial explicitly"
        )
    return physical[0]["serial"]


def _cmd_run(args):
    try:
        plan = build_abba_plan(
            scenarios=args.scenario,
            blocks=args.blocks,
            warmup_pairs=args.warmup_pairs,
        )
        serial = _select_device_serial(args.serial)
    except (ValueError, RuntimeError) as exc:
        print(str(exc), file=sys.stderr)
        return 2

    if not args.apk.is_file():
        print(f"Missing candidate APK: {args.apk}", file=sys.stderr)
        return 2

    device = suite.AdbDevice(serial)
    is_qemu = device.run("shell", "getprop", "ro.kernel.qemu") == "1"
    model = device.run("shell", "getprop", "ro.product.model")
    environment = suite.classify_android_environment(is_qemu=is_qemu, model=model)
    fingerprint = device.run("shell", "getprop", "ro.build.fingerprint")
    suite.ensure_screen_ready(device)

    apk_sha256 = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    device.run("install", "-r", str(args.apk), timeout=120)
    device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE, timeout=180)

    args.output.parent.mkdir(parents=True, exist_ok=True)
    last_thermal = None
    first_trial = True

    with suite.configured_animation_scale(device, "real-motion"), suite.configured_refresh_rate(
        device, args.refresh_rate
    ):
        try:
            with args.output.open("x", encoding="utf-8") as output:
                for idx, step in enumerate(plan, start=1):
                    if not first_trial:
                        cooldown = (
                            max(4.0, args.cooldown_sec)
                            if step["scenario"] == "adpf-workload-hints"
                            else args.cooldown_sec
                        )
                        if cooldown > 0.0:
                            time.sleep(cooldown)
                    first_trial = False
                    _cool_down_if_warm(device, last_thermal)

                    row = _run_phase14_trial(device, step, timeout=args.trial_timeout)
                    observed_hz = row.get("refreshRateHz")
                    if not suite.refresh_rate_matches_target(observed_hz, args.refresh_rate):
                        raise RuntimeError(
                            f"Display refresh rate did not lock to {args.refresh_rate} Hz band: "
                            f"observed refreshRateHz={observed_hz!r} for "
                            f"{step['scenario']}/{step['arm']}"
                        )
                    row["requestedRefreshRateHz"] = args.refresh_rate
                    row["environment"] = environment
                    row["fingerprint"] = fingerprint
                    row["apkSha256"] = apk_sha256
                    last_thermal = row.get("thermalStatusAfter")

                    kind = "WARMUP" if step["warmup"] else f"block={step['block']} order={step['orderIndex']}"
                    print(
                        f"[{idx}/{len(plan)}] {step['scenario']} {step['arm']} ({kind}) "
                        f"valid={row.get('scenarioValid')} frames={row.get('frameCount')} "
                        f"p50={row.get('totalMsP50')}ms thermal={last_thermal}",
                        flush=True,
                    )
                    if not step["warmup"]:
                        output.write(json.dumps(row, sort_keys=True) + "\n")
                        output.flush()
        finally:
            try:
                device.run("shell", "am", "force-stop", PACKAGE, timeout=15)
            except Exception:
                pass
    return 0


def _cmd_validate(args):
    records = [row for path in args.inputs for row in read_android(path)]
    report = validate_records(records, expected_refresh_rate_hz=args.refresh_rate)
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0 if report["valid"] else 1


def _cmd_analyze(args):
    records = [row for path in args.inputs for row in read_android(path)]
    summary = analyze_records(records, expected_refresh_rate_hz=args.refresh_rate)
    markdown = render_markdown(summary)
    if args.markdown_out:
        args.markdown_out.parent.mkdir(parents=True, exist_ok=True)
        args.markdown_out.write_text(markdown, encoding="utf-8")
    else:
        print(markdown, end="")
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(
            json.dumps(summary, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    if args.strict and not summary["validation"]["valid"]:
        print(
            json.dumps(summary["validation"], indent=2, sort_keys=True),
            file=sys.stderr,
        )
        return 1
    return 0


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    run_p = subparsers.add_parser("run", help="Run Phase 14 ABBA A/B benchmarks on Android")
    run_p.add_argument("--serial", help="ADB device serial (optional; defaults to first physical device)")
    run_p.add_argument("--apk", type=Path, required=True, help="Candidate benchmark release APK")
    run_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=suite.VALID_REFRESH_RATES,
        default=120,
        help="Target display refresh rate in Hz (default: 120)",
    )
    run_p.add_argument(
        "--blocks",
        type=int,
        default=5,
        help="Number of ABBA blocks per scenario (4 measured trials per block, default: 5)",
    )
    run_p.add_argument(
        "--warmup-pairs",
        type=int,
        default=1,
        help="Number of discarded (control, treatment) warmup pairs per scenario (default: 1)",
    )
    run_p.add_argument(
        "--scenario",
        choices=SCENARIOS,
        action="append",
        help="Run only specific scenario(s); repeatable (default: all 7 scenarios)",
    )
    run_p.add_argument(
        "--cooldown-sec",
        type=float,
        default=2.0,
        help="Inter-trial cooldown seconds (ADPF uses at least 4.0s; default: 2.0)",
    )
    run_p.add_argument(
        "--trial-timeout",
        type=float,
        default=60.0,
        help="Per-trial timeout in seconds (default: 60)",
    )
    run_p.add_argument("--output", type=Path, required=True, help="Output JSONL path (exclusive create)")
    run_p.set_defaults(func=_cmd_run)

    val_p = subparsers.add_parser("validate", help="Validate Phase 14 A/B JSONL files")
    val_p.add_argument("inputs", nargs="+", type=Path)
    val_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=suite.VALID_REFRESH_RATES,
        help="Require every record to match the specified display refresh rate band (60 or 120 Hz)",
    )
    val_p.set_defaults(func=_cmd_validate)

    ana_p = subparsers.add_parser("analyze", help="Analyze Phase 14 A/B JSONL files and render reports")
    ana_p.add_argument("inputs", nargs="+", type=Path)
    ana_p.add_argument("--markdown-out", type=Path)
    ana_p.add_argument("--json-out", type=Path)
    ana_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=suite.VALID_REFRESH_RATES,
        help="Optional refresh rate band assertion during validation",
    )
    ana_p.add_argument("--strict", action="store_true", help="Exit nonzero if validation fails")
    ana_p.set_defaults(func=_cmd_analyze)

    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except (OSError, ValueError, OverflowError) as error:
        print(f"Cannot process Phase 14 capture: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
