# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Shared fixture builders and fake ADB doubles for benchmark/scripts unit tests."""

import io
from pathlib import Path
import sys
from zipfile import ZIP_STORED, ZipFile

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
BENCHMARK_DIR = SCRIPTS_DIR.parent
BASELINE_PATH = BENCHMARK_DIR / "results/baselines/pre_overhaul_baseline.json"
sys.path.insert(0, str(SCRIPTS_DIR))

import benchmark_schema  # noqa: E402
import phase14_spec  # noqa: E402


def zip_bytes(entries, compression=ZIP_STORED):
    data = io.BytesIO()
    with ZipFile(data, "w", compression) as archive:
        for name, content in entries.items():
            archive.writestr(name, content)
    return data.getvalue()


def make_host_record(
    *,
    workload="drag-reversal",
    artifact_track="candidate",
    engine="parchment",
    run_kind="warm",
    iteration=0,
    order_index=0,
    content_profile="fixed",
    layout_direction="ltr",
    font_scale=1.0,
    binds=6,
    measures=8,
    layouts=8,
    invalidations=4,
    creates=2,
    allocated_bytes=65536,
    heap_used_bytes=2048000,
    input_to_visible_ms=0.45,
    time_to_settle_ms=3.20,
    host_step_p50_ms=0.18,
    host_step_p95_ms=0.42,
    host_step_p99_ms=0.51,
    host_elapsed_ms=3.20,
    scroll_distance_px=192,
    geometry_parity=True,
    focus_parity=True,
    accessibility_parity=True,
    settled=True,
    capabilities=None,
):
    return {
        "schemaVersion": 1,
        "environment": "host-jvm",
        "deviceModel": "robolectric",
        "sdkInt": 36,
        "targetSdk": 36,
        "refreshRateHz": None,
        "animationScale": None,
        "thermalStatus": None,
        "motionMode": "host-jvm-deterministic",
        "runKind": run_kind,
        "iteration": iteration,
        "orderIndex": order_index,
        "artifactTrack": artifact_track,
        "engine": engine,
        "workload": workload,
        "contentProfile": content_profile,
        "layoutDirection": layout_direction,
        "fontScale": font_scale,
        "cacheSize": 2,
        "prefetchCount": 1,
        "scrollDistancePx": scroll_distance_px,
        "p50Ms": None,
        "p95Ms": None,
        "p99Ms": None,
        "overrunCount": None,
        "droppedFrames": None,
        "inputToVisibleMs": input_to_visible_ms,
        "timeToSettleMs": time_to_settle_ms,
        "hostStepP50Ms": host_step_p50_ms,
        "hostStepP95Ms": host_step_p95_ms,
        "hostStepP99Ms": host_step_p99_ms,
        "hostElapsedMs": host_elapsed_ms,
        "creates": creates,
        "binds": binds,
        "measures": measures,
        "layouts": layouts,
        "invalidations": invalidations,
        "heapUsedBytes": heap_used_bytes,
        "allocatedBytes": allocated_bytes,
        "allocations": None,
        "pssKb": None,
        "geometryParity": geometry_parity,
        "focusParity": focus_parity,
        "accessibilityParity": accessibility_parity,
        "settled": settled,
        "capabilities": capabilities or {},
    }


def make_android_record(
    *,
    environment="physical-hardware",
    device_model="Pixel 8",
    refresh_rate_hz=120.0,
    animation_scale=1.0,
    thermal_status="NONE",
    motion_mode="real-motion",
    workload="drag-reversal",
    artifact_track="candidate",
    engine="parchment",
    run_kind="warm",
    iteration=0,
    order_index=0,
    p50_ms=3.1,
    p95_ms=5.2,
    p99_ms=6.4,
    overrun_count=0,
    dropped_frames=0,
    pss_kb=48120,
    content_profile="fixed",
    layout_direction="ltr",
    font_scale=1.0,
):
    record = make_host_record(
        workload=workload,
        artifact_track=artifact_track,
        engine=engine,
        run_kind=run_kind,
        iteration=iteration,
        order_index=order_index,
        content_profile=content_profile,
        layout_direction=layout_direction,
        font_scale=font_scale,
    )
    record.update(
        {
            "environment": environment,
            "deviceModel": device_model,
            "sdkInt": 35,
            "refreshRateHz": refresh_rate_hz,
            "animationScale": animation_scale,
            "thermalStatus": thermal_status,
            "motionMode": motion_mode,
            "p50Ms": p50_ms,
            "p95Ms": p95_ms,
            "p99Ms": p99_ms,
            "overrunCount": overrun_count,
            "droppedFrames": dropped_frames,
            "pssKb": pss_kb,
            "hostStepP50Ms": None,
            "hostStepP95Ms": None,
            "hostStepP99Ms": None,
            "hostElapsedMs": None,
        }
    )
    return record


def make_phase14_trial(scenario, arm, block, order_index, **overrides):
    is_treatment = arm == "treatment"
    record = {
        "schemaVersion": 1,
        "scenario": scenario,
        "arm": arm,
        "trialId": f"{scenario}-{arm}-{block}-{order_index}",
        "block": block,
        "orderIndex": order_index,
        "warmup": False,
        "artifactTrack": "candidate",
        "environment": "physical-hardware",
        "deviceModel": "Pixel 8",
        "sdkInt": 37,
        "targetSdk": 36,
        "refreshRateHz": 120.0,
        "requestedRefreshRateHz": 120,
        "animationScale": 1.0,
        "thermalStatusBefore": "NONE",
        "thermalStatusAfter": "LIGHT",
        "pssKb": 62000,
        "allocatedBytes": 2400000,
        "scenarioValid": True,
        "validationDetail": "",
        "frameCount": 180,
        "firstDrawFrames": 0,
        "droppedFrames": 0,
        "invalidFrameReports": 0,
        "overrunCount": 0,
        "missedDeadlineFraction": 0.0,
        "totalMsP50": 3.4,
        "totalMsP95": 4.9,
        "totalMsP99": 5.6,
        "totalMsMax": 6.1,
        "inputMsP50": 0.12,
        "inputMsP95": 0.25,
        "layoutMeasureMsP50": 0.40,
        "layoutMeasureMsP95": 0.75,
        "drawMsP50": 0.80,
        "drawMsP95": 1.30,
        "drawMsP99": 1.60,
        "syncMsP50": 0.35,
        "syncMsP95": 0.60,
        "commandIssueMsP50": 0.90,
        "commandIssueMsP95": 1.40,
        "gpuMsP50": 1.60,
        "gpuMsP95": 2.40,
        "gpuMsP99": 2.80,
        "renderThreadMsP50": 1.45,
        "renderThreadMsP95": 2.10,
        "fingerprint": "google/shiba/shiba:17/TEST:user/release-keys",
        "apkSha256": "a" * 64,
    }
    if scenario == "touch-prediction":
        record.update(
            {
                "touchPredictionEnabled": is_treatment,
                "rawMoveEventsDelivered": 118 if is_treatment else 60,
                "batchedHistorySamples": 1 if is_treatment else 58,
                "steadyDragFrames": 50,
                "touchCallbacksPerFrame": 2.0 if is_treatment else 1.0,
                "dragEventToDrawLatencyP50Ms": 2.1 if is_treatment else 5.8,
                "dragEventToDrawLatencyP95Ms": 3.5 if is_treatment else 7.6,
                "effectiveVisualLeadP50Px": 16.4 if is_treatment else 0.0,
                "effectiveVisualLeadP95Px": 18.2 if is_treatment else 0.0,
                "effectiveLagReductionMs": 8.2 if is_treatment else 0.0,
                "holdResidualPredictionPx": 0.0,
                "holdAssertFrames": 18,
                "measuredVelocityPxPerSec": 2000.0,
                "scrollDistancePx": 900,
            }
        )
    elif scenario == "agsl-carousel-mask":
        record.update(
            {
                "agslMaskEnabled": is_treatment,
                "agslMaskActive": is_treatment,
                "cardCornerRadiusPx": 63.0,
                "scrollDistancePx": 4800,
            }
        )
    elif scenario == "downsampled-blur":
        record.update(
            {
                "blurRadiusPx": 63.0,
                "downsampledScale": 0.25 if is_treatment else 1.0,
                "downsampledDrawCount": 180 if is_treatment else 0,
                "fullResBlurApplied": not is_treatment,
                "scrollDistancePx": 1800,
                "gpuMsP50": 1.8 if is_treatment else 7.2,
                "gpuMsP95": 2.4 if is_treatment else 8.0,
                "gpuMsP99": 2.8 if is_treatment else 8.9,
                "totalMsP95": 4.1 if is_treatment else 11.8,
                "totalMsP99": 5.6 if is_treatment else 12.0,
                "totalMsMax": 6.1 if is_treatment else 14.0,
            }
        )
    elif scenario == "fling-layer-cache":
        record.update(
            {
                "flingLayerCachingEnabled": is_treatment,
                "childOnDrawCount": 42 if is_treatment else 240,
                "peakCachedLayers": 10 if is_treatment else 0,
                "postSettleCachedLayers": 0,
                "scrollDistancePx": 6400,
                "drawMsP50": 0.45 if is_treatment else 1.25,
            }
        )
    elif scenario == "hwc-parallax-plane":
        record.update(
            {
                "hardwarePlaneEnabled": is_treatment,
                "hardwarePlaneActive": is_treatment,
                "hardwarePlaneActiveFrames": 176 if is_treatment else 0,
                "backgroundDispatchDrawCount": 3 if is_treatment else 180,
                "backgroundOnDrawCount": 6 if is_treatment else 360,
                "scrollDistancePx": 1080,
                "sfLayerPresent": is_treatment,
                "sfCompositionType": "DEVICE" if is_treatment else "NONE",
                "sfMatchedRow": (
                    "ParchmentParallaxPlane#215 | 5 | 0 | DEVICE | 0" if is_treatment else None
                ),
            }
        )
    elif scenario == "adpf-workload-hints":
        record.update(
            {
                "adpfEnabled": is_treatment,
                "adpfAvailable": True,
                "adpfSessionActive": is_treatment,
                "adpfDispatchedHints": 8 if is_treatment else 0,
                "adpfAcceptedHints": 8 if is_treatment else 0,
                "adpfRateLimitedHints": 0,
                "adpfLastResultCode": 0 if is_treatment else -1,
                "burstCycleCount": 5,
                "burstFirst6FrameCount": 30,
                "burstFirst6Overruns": 0,
                "burstFirst6FramesP50Ms": 4.2 if is_treatment else 4.5,
                "burstFirst6FramesP95Ms": 6.1 if is_treatment else 6.6,
                "burstFirst6FramesMaxMs": 7.0 if is_treatment else 7.4,
                "totalMsP99": 6.6,
                "totalMsMax": 7.4,
                "scrollDistancePx": 12000,
            }
        )
    else:
        record.update(
            {
                "compiledFactoryEnabled": is_treatment,
                "structuralParity": True,
                "cardViewCount": 9,
                "inflateBatchCount": 200,
                "inflateCpuUsPerCard": 42.0 if is_treatment else 220.0,
                "inflateWallUsPerCard": 44.0 if is_treatment else 235.0,
                "inflateAllocatedBytesPerCard": 4100.0 if is_treatment else 12800.0,
                "createViewCount": 60,
                "createViewTotalCpuMs": 2.6 if is_treatment else 13.5,
                "createViewAvgCpuUs": 43.3 if is_treatment else 225.0,
                "scrollDistancePx": 18000,
            }
        )
    record.update(overrides)
    return record


def build_phase14_dataset(blocks=2):
    records = []
    for scenario in phase14_spec.SCENARIOS:
        for block in range(blocks):
            for order_index, arm in enumerate(phase14_spec.ABBA_ORDER):
                records.append(make_phase14_trial(scenario, arm, block, order_index))
    return records


def make_bench32_sample(step, token):
    scenario, arm, engine = step["scenario"], step["arm"], step["engine"]
    tv = scenario == benchmark_schema.TV or arm.startswith("tv")
    row = dict(
        step, trialId=token, schemaVersion=2, artifactTrack="candidate", scenarioValid=True,
        validationDetail="", warmup=False, environment="emulator", deviceModel="sdk_gphone",
        sdkInt=36, targetSdk=37, lowRamTv=False, inputMode="dpad" if tv else "touch", refreshRateHz=59.94,
        fingerprint="test/sdk/fingerprint", apkSha256="a" * 64,
        densityDpi=420, viewportWidthPx=1080, viewportHeightPx=2400, animationScale=1,
        frameCount=200, invalidFrameReports=0, droppedFrames=0, firstDrawFrames=0,
        overrunCount=1, missedDeadlineFraction=1 / 200, totalMsMax=12,
        thermalStatusBefore="NONE", thermalStatusAfter="LIGHT", allocatedBytes=8000,
        allocatedBytesPerFrame=40, pssKb=100000, coldPssKb=90000, pssDeltaKb=10000,
        itemCount=120, warmupFrames=20, dragFrames=120, topZMatchesCenter=True, flingSettled=True,
        scrollDistancePx=6200,
    )
    if engine == "compose-native":
        row.update(entryCount=0, recompositionCount=0)
    if scenario == benchmark_schema.TV:
        accepted = 50 if engine == "views" else 100
        if engine == "views":
            del row["itemCount"]
        else:
            row["itemCount"] = 6 if arm == "shelves" else 600
        row.update(repeatCount=100, focusMoves=accepted, focusLossCount=0, pageAdvanced=True,
                   lastRepeatedIndex=accepted * (3 if arm == "grid" else 1), pivotErrorPx=0,
                   beyondBoundsRemeasureCount=4,
                   keyEventToFocusSettleMsP50=17, keyEventToFocusSettleMsP95=32,
                   restoreCount=5 if arm == "shelves" else 0, arrVoteHz=None)
    elif scenario == benchmark_schema.CAROUSEL:
        shader = arm.endswith("-agsl")
        row.update(itemCount=60, warmupFrames=18, dragFrames=96, heroExpanded=True,
                   symmetricPreviews=True, focalErrorPx=0, shaderInstanceCount=int(shader),
                   agslMaskActive=shader, agslMaskEnabled=shader)
    elif scenario == benchmark_schema.DECK:
        row.update(itemCount=60, cycleCount=10, dismissCount=10, undoCount=10, dragFrames=380,
                   topIndex=0, residualOffsetPx=0, allocatedBytesPerCycle=800)
    elif scenario == benchmark_schema.CORE:
        tracked = arm.endswith("-tracked")
        row.update(itemCount=10000, scrollFrames=180, scrollDistancePx=8460, trackersAttached=tracked,
                   trackerWindowMeasured=True, viewabilityEvents=20 if tracked else 0,
                   playbackIndex=50 if tracked else None,
                   jumpCount=3, flingCount=3, maxJumpFrames=1)
    elif scenario == benchmark_schema.GALLERY:
        row.update(itemCount=11000, scrollFrames=180, scrollDistancePx=8460, reflowCount=2,
                   anchorDriftPx=0, unchangedTileLayouts=0)
    for phase in ("totalMs", "gpuMs", "drawMs", "layoutMeasureMs"):
        row.update({phase + "P50": 3.0, phase + "P95": 6.5, phase + "P99": 9.0})
    return row


def make_abba_trials(
    arms=("phone-outline", "phone-agsl"),
    *,
    engine="views",
    scenario=benchmark_schema.CAROUSEL,
):
    rows = []
    for block in range(5):
        for position, arm in enumerate((*arms, *reversed(arms))):
            row = make_bench32_sample(
                dict(engine=engine, scenario=scenario, arm=arm, block=block, orderIndex=position),
                f"{scenario}-{arm}-{block}-{position}",
            )
            row.update(
                environment="physical-hardware",
                deviceModel="phone",
                overrunCount=0,
                missedDeadlineFraction=0,
                refreshRateHz=60 if row["inputMode"] == "dpad" else 120,
            )
            for metric in ("totalMs", "gpuMs", "layoutMeasureMs"):
                row.update({metric + "P50": 5.0, metric + "P95": 8.0, metric + "P99": 10.0})
            rows.append(row)
    return rows


def candidate_trials(rows):
    """Give the second set of synthetic observations its own launch IDs."""
    return [dict(row, trialId=f"candidate.{i}") for i, row in enumerate(rows)]


def with_pss(row, pss):
    return dict(row, pssKb=pss, pssDeltaKb=pss - row["coldPssKb"])


class FakeSuiteAdbDevice:
    """Reusable fake ADB device for suite and Phase 14 CLI tests."""

    def __init__(self, serial, *, commands=None, responses=None):
        self.serial = serial
        self.command = ["adb", "-s", serial]
        self.commands = commands if commands is not None else []
        self._responses = {
            ("shell", "getprop", "ro.kernel.qemu"): "0",
            ("shell", "getprop", "ro.product.model"): "Pixel 8",
            ("shell", "getprop", "ro.build.fingerprint"): "google/shiba/shiba:15/AP4A/123:user/release-keys",
            ("shell", "dumpsys", "power"): "  mWakefulness=Awake",
            ("shell", "dumpsys", "trust"): ' User "Owner" (id=0): deviceLocked=0',
            ("shell", "dumpsys", "window", "policy"): "  KeyguardServiceDelegate\n    showing=false",
            ("shell", "dumpsys", "window"): "  All tokens:\n  Display #0\n    mInTouchMode=true\n",
        }
        if responses:
            self._responses.update(responses)

    def run(self, *args, timeout=90):
        assert timeout > 0
        self.commands.append(args)
        if args in self._responses:
            return self._responses[args]
        if args[:4] == ("shell", "settings", "get", "global"):
            return "1.0"
        if args[:4] == ("shell", "settings", "get", "system"):
            return "null"
        return ""
