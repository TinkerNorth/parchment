# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Phase 14 A/B scenario metadata, metric specifications, and ABBA plan builder."""

from suite_spec import PACKAGE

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
