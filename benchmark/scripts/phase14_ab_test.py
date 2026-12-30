#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for the Phase 14 opt-in A/B benchmark runner, validator, and analyzer."""

import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest
from contextlib import contextmanager, redirect_stderr, redirect_stdout
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import phase14_ab  # noqa: E402


SAMPLE_SF_DUMP_ACTIVE_DEVICE = """\
Display 4619827259835644672 (active) HWC layers:
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB) |          Source Crop (LTRB) |     Frame Rate (Explicit) (Seamlessness) [Focused]
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 VRI-mobi.parchment.benchmark/mobi.parchment.benchmark.Phase14AbActivity#301
           6 |            1 |     DEVICE |          0 |    0    0 1080 2400 |    0.0    0.0 1080.0 2400.0 |                                              [*]
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 ParchmentParallaxPlane#309
           5 |            0 |     DEVICE |          0 |    0  650 1080 1750 |   84.0    0.0 1164.0 1100.0 |                                              [ ]
---------------------------------------------------------------------------------------------------------------------------------------------------------------
"""

SAMPLE_SF_DUMP_MULTI_DISPLAY = """\
Display 1234567890 (inactive) (virtual) HWC layers:
-------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB)
-------------------------------------------------------------------------------
 VirtualOverlay#1
           1 |            0 |     CLIENT |          0 |    0    0  720 1280
-------------------------------------------------------------------------------

Display 4619827259835644672 (active) HWC layers:
-------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB)
-------------------------------------------------------------------------------
 ParchmentParallaxPlane#777
           4 |            0 |     DEVICE |          0 |    0  650 1080 1750
-------------------------------------------------------------------------------
"""

SAMPLE_SF_DUMP_DEVICE = """\
Display 4619827078044484352 HWC layers (top to bottom):
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB) |          Source Crop (LTRB) |     Frame Rate (Explicit) (Seamlessness) [Focused]
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 VRI-StatusBar#81
           7 |         2000 |     DEVICE |          0 |    0    0 1080  132 |    0.0    0.0 1080.0  132.0 |                                              [ ]
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 VRI-mobi.parchment.benchmark/mobi.parchment.benchmark.Phase14AbActivity#210
           6 |            1 |     DEVICE |          0 |    0    0 1080 2400 |    0.0    0.0 1080.0 2400.0 |                                              [*]
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 ParchmentParallaxPlane#215
           5 |            0 |     DEVICE |          0 |    0  650 1080 1750 |  120.0    0.0 1200.0 1100.0 |                                              [ ]
---------------------------------------------------------------------------------------------------------------------------------------------------------------

Window Infos:
  name=ParchmentParallaxPlane#215
"""

SAMPLE_SF_DUMP_CLIENT = """\
Display 4619827078044484352 HWC layers (top to bottom):
-------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB)
-------------------------------------------------------------------------------
 ParchmentParallaxPlane#99
           4 |            0 |     CLIENT |          0 |    0  650 1080 1750
-------------------------------------------------------------------------------
"""

SAMPLE_SF_DUMP_ABSENT = """\
Display 4619827078044484352 HWC layers (top to bottom):
-------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB)
-------------------------------------------------------------------------------
 VRI-mobi.parchment.benchmark/mobi.parchment.benchmark.Phase14AbActivity#210
           6 |            1 |     DEVICE |          0 |    0    0 1080 2400
-------------------------------------------------------------------------------

Window Infos:
  ParchmentParallaxPlane#stale
"""


def make_trial(scenario, arm, block, order_index, **overrides):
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
    elif scenario == "compiled-layout-factory":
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


def build_complete_dataset(blocks=2):
    records = []
    for scenario in phase14_ab.SCENARIOS:
        for block in range(blocks):
            for order_index, arm in enumerate(phase14_ab.ABBA_ORDER):
                records.append(make_trial(scenario, arm, block, order_index))
    return records


class Phase14AbTest(unittest.TestCase):
    def test_abba_plan_structure_and_balance(self):
        plan = phase14_ab.build_abba_plan(blocks=5, warmup_pairs=1)
        # 7 scenarios * (2 warmup + 20 measured) = 154
        self.assertEqual(len(plan), 7 * (2 + 20))
        measured = [step for step in plan if not step["warmup"]]
        self.assertEqual(len(measured), 140)
        for scenario in phase14_ab.SCENARIOS:
            sc_measured = [step for step in measured if step["scenario"] == scenario]
            self.assertEqual(len(sc_measured), 20)
            ctrl_orders = [s["orderIndex"] for s in sc_measured if s["arm"] == "control"]
            treat_orders = [s["orderIndex"] for s in sc_measured if s["arm"] == "treatment"]
            self.assertEqual(sum(ctrl_orders) / len(ctrl_orders), 1.5)
            self.assertEqual(sum(treat_orders) / len(treat_orders), 1.5)

        with self.assertRaises(ValueError):
            phase14_ab.build_abba_plan(blocks=0)
        with self.assertRaises(ValueError):
            phase14_ab.build_abba_plan(warmup_pairs=-1)
        with self.assertRaises(ValueError):
            phase14_ab.build_abba_plan(scenarios=["bogus"])

    def test_surfaceflinger_parser_handles_device_client_absent_and_sections(self):
        dev = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_DEVICE)
        self.assertTrue(dev["sfLayerPresent"])
        self.assertEqual(dev["sfCompositionType"], "DEVICE")
        self.assertIn("ParchmentParallaxPlane#215", dev["sfMatchedRow"])

        active_dev = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_ACTIVE_DEVICE)
        self.assertTrue(active_dev["sfLayerPresent"])
        self.assertEqual(active_dev["sfCompositionType"], "DEVICE")
        self.assertIn("ParchmentParallaxPlane#309", active_dev["sfMatchedRow"])

        multi = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_MULTI_DISPLAY)
        self.assertTrue(multi["sfLayerPresent"])
        self.assertEqual(multi["sfCompositionType"], "DEVICE")
        self.assertIn("ParchmentParallaxPlane#777", multi["sfMatchedRow"])

        cli = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_CLIENT)
        self.assertTrue(cli["sfLayerPresent"])
        self.assertEqual(cli["sfCompositionType"], "CLIENT")

        absent = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_ABSENT)
        self.assertFalse(absent["sfLayerPresent"])
        self.assertEqual(absent["sfCompositionType"], "NONE")
        self.assertIsNone(absent["sfMatchedRow"])

    def test_capture_surfaceflinger_hwc_prefers_hwclayers_and_falls_back(self):
        fast_device = mock.MagicMock()
        fast_device.run.return_value = SAMPLE_SF_DUMP_ACTIVE_DEVICE
        fast_res = phase14_ab._capture_surfaceflinger_hwc(fast_device)
        self.assertTrue(fast_res["sfLayerPresent"])
        self.assertEqual(fast_res["sfCompositionType"], "DEVICE")
        fast_device.run.assert_called_once_with(
            "shell", "dumpsys", "SurfaceFlinger", "--hwclayers", timeout=15
        )

        fallback_device = mock.MagicMock()
        fallback_device.run.side_effect = ["", SAMPLE_SF_DUMP_DEVICE]
        fallback_res = phase14_ab._capture_surfaceflinger_hwc(fallback_device)
        self.assertTrue(fallback_res["sfLayerPresent"])
        self.assertEqual(fallback_res["sfCompositionType"], "DEVICE")
        self.assertEqual(fallback_device.run.call_count, 2)

    def test_parse_thermal_status_handles_thermal_and_current_status_formats(self):
        self.assertEqual(
            phase14_ab.parse_thermal_status("IsStatusOverride: false\nThermal Status: 0\n"),
            "NONE",
        )
        self.assertEqual(
            phase14_ab.parse_thermal_status("Thermal Status: 2"),
            "MODERATE",
        )
        self.assertEqual(
            phase14_ab.parse_thermal_status("Current Status: 1"),
            "LIGHT",
        )
        self.assertIsNone(phase14_ab.parse_thermal_status("no status line"))

    def test_validate_records_passes_complete_balanced_dataset(self):
        records = build_complete_dataset(blocks=2)
        report = phase14_ab.validate_records(records, expected_refresh_rate_hz=120)
        self.assertTrue(report["valid"], report["errors"])
        self.assertEqual(report["recordCount"], 7 * 8)
        self.assertEqual(report["errors"], [])
        self.assertEqual(report["warnings"], [])

    def test_validate_rejects_repeated_trial_ids_and_impossible_frame_reports(self):
        rows = build_complete_dataset(blocks=1)
        for change in (
            dict(schemaVersion=True), dict(trialId=rows[0]["trialId"]), dict(trialId="bad token"),
            dict(trialId=None),
            dict(overrunCount=181, missedDeadlineFraction=181 / 180), dict(overrunCount=True),
            dict(frameCount=0), dict(droppedFrames=1), dict(invalidFrameReports=1),
            dict(missedDeadlineFraction=1), dict(totalMsMax=5.5), dict(firstDrawFrames=-1),
            dict(totalMsP50=0), dict(frameCount=1), dict(drawMsP99=0),
        ):
            with self.subTest(change=change):
                report = phase14_ab.validate_records([*rows[:-1], dict(rows[-1], **change)])
                self.assertFalse(report["valid"])
                self.assertEqual(1, len(report["errors"]))
                self.assertIn(f"record[{len(rows) - 1}]", report["errors"][0])

    def test_validate_records_catches_invariants_and_abba_imbalance(self):
        # 1. Broken ABBA ordering
        broken_order = [
            make_trial("downsampled-blur", "control", 0, 0),
            make_trial("downsampled-blur", "control", 0, 1),
            make_trial("downsampled-blur", "treatment", 0, 2),
            make_trial("downsampled-blur", "treatment", 0, 3),
        ]
        rep = phase14_ab.validate_records(broken_order, expected_refresh_rate_hz=120)
        self.assertFalse(rep["valid"])
        self.assertTrue(any("ABBA order violated" in e for e in rep["errors"]))

        # 2. Non-zero hold residual in touch-prediction
        bad_hold = [
            make_trial("touch-prediction", "control", 0, 0),
            make_trial("touch-prediction", "treatment", 0, 1, holdResidualPredictionPx=1.5),
            make_trial("touch-prediction", "treatment", 0, 2),
            make_trial("touch-prediction", "control", 0, 3),
        ]
        rep = phase14_ab.validate_records(bad_hold)
        self.assertFalse(rep["valid"])
        self.assertTrue(any("holdResidualPredictionPx" in e for e in rep["errors"]))

        # 3. HWC parallax fell back to CLIENT
        bad_hwc = [
            make_trial("hwc-parallax-plane", "control", 0, 0),
            make_trial("hwc-parallax-plane", "treatment", 0, 1, sfCompositionType="CLIENT"),
            make_trial("hwc-parallax-plane", "treatment", 0, 2),
            make_trial("hwc-parallax-plane", "control", 0, 3),
        ]
        rep = phase14_ab.validate_records(bad_hwc)
        self.assertFalse(rep["valid"])
        self.assertTrue(any("sfCompositionType='DEVICE'" in e for e in rep["errors"]))

        # 4. ADPF insufficient dispatched hints
        bad_adpf = [
            make_trial("adpf-workload-hints", "control", 0, 0),
            make_trial("adpf-workload-hints", "treatment", 0, 1, adpfDispatchedHints=2),
            make_trial("adpf-workload-hints", "treatment", 0, 2),
            make_trial("adpf-workload-hints", "control", 0, 3),
        ]
        rep = phase14_ab.validate_records(bad_adpf)
        self.assertFalse(rep["valid"])
        self.assertTrue(any("adpfDispatchedHints >= 5" in e for e in rep["errors"]))

        # 5. Fling layer cache leaked post-settle layer
        bad_fling = [
            make_trial("fling-layer-cache", "control", 0, 0),
            make_trial("fling-layer-cache", "treatment", 0, 1, postSettleCachedLayers=2),
            make_trial("fling-layer-cache", "treatment", 0, 2),
            make_trial("fling-layer-cache", "control", 0, 3),
        ]
        rep = phase14_ab.validate_records(bad_fling)
        self.assertFalse(rep["valid"])
        self.assertTrue(any("postSettleCachedLayers" in e for e in rep["errors"]))

        # 6. Touch prediction zero steady drag frames
        bad_steady = [
            make_trial("touch-prediction", "control", 0, 0, steadyDragFrames=0),
            make_trial("touch-prediction", "treatment", 0, 1),
            make_trial("touch-prediction", "treatment", 0, 2),
            make_trial("touch-prediction", "control", 0, 3),
        ]
        rep = phase14_ab.validate_records(bad_steady)
        self.assertFalse(rep["valid"])
        self.assertTrue(any("steadyDragFrames" in e for e in rep["errors"]))

    def test_adpf_hint_counts_and_last_result_must_agree_with_the_arm(self):
        rows = [make_trial("adpf-workload-hints", arm, 0, i)
                for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
        for index, change in (
            (0, dict(adpfDispatchedHints=False)), (0, dict(adpfAcceptedHints=1)),
            (0, dict(adpfLastResultCode=0)), (0, dict(adpfEnabled=True)),
            (1, dict(adpfAcceptedHints=999)), (1, dict(adpfRateLimitedHints=1)),
            (1, dict(adpfAcceptedHints=0)), (1, dict(adpfRateLimitedHints=-1)),
            (1, dict(adpfRateLimitedHints=0.0)), (1, dict(adpfLastResultCode=-3)),
            (1, dict(adpfLastResultCode=-8)), (1, dict(adpfLastResultCode=False)),
            (1, dict(adpfLastResultCode=1)), (1, dict(adpfLastResultCode=-9)),
            (1, dict(adpfLastResultCode=[])), (1, dict(adpfEnabled=False)), (1, dict(scrollDistancePx=0)),
        ):
            with self.subTest(index=index, change=change):
                bad = rows.copy()
                bad[index] = dict(rows[index], **change)
                validation = phase14_ab.analyze_records(bad)["validation"]
                self.assertFalse(validation["valid"])
                self.assertIn(f"record[{index}]", validation["errors"][0])

    def test_adpf_allows_rate_limiting_permission_denial_and_unsupported_devices(self):
        scenario = "adpf-workload-hints"
        rows = [make_trial(scenario, arm, 0, i) for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
        rows[1].update(adpfAcceptedHints=7, adpfRateLimitedHints=1, adpfLastResultCode=-3)
        rows[2].update(adpfAcceptedHints=7, adpfLastResultCode=-8)
        report = phase14_ab.analyze_records(rows)
        self.assertTrue(report["validation"]["valid"])
        proof = report["scenarios"][scenario]["structuralProof"]
        self.assertEqual(proof["acceptedHintsTotal"], 14)
        self.assertEqual(proof["rateLimitedHintsTotal"], 1)
        self.assertEqual(proof["lastResultCodeCounts"], {"RESULT_RATE_LIMITED": 1, "RESULT_PERMISSION_DENIED": 1})
        for row in rows:
            row.update(sdkInt=35, adpfAvailable=False, adpfSessionActive=False, adpfAcceptedHints=0,
                       adpfDispatchedHints=0, adpfRateLimitedHints=0, adpfLastResultCode=-1)
        self.assertTrue(phase14_ab.validate_records(rows)["valid"])
        rows[1].update(adpfSessionActive=True, adpfDispatchedHints=8)
        self.assertFalse(phase14_ab.validate_records(rows)["valid"])

    def test_phase14_requires_one_apk_and_consistent_burst_slice(self):
        rows = [make_trial("adpf-workload-hints", arm, 0, i)
                for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
        self.assertTrue(phase14_ab.validate_records(rows)["valid"])
        for change in (
            dict(apkSha256="c" * 64), dict(apkSha256="invalid"), dict(burstCycleCount=4),
            dict(burstFirst6FrameCount=31), dict(burstFirst6Overruns=1), dict(burstFirst6Overruns=False),
            dict(burstFirst6FramesP95Ms=3), dict(burstFirst6FramesMaxMs=8), dict(burstFirst6FrameCount=19),
            dict(burstFirst6FramesP50Ms=5.0), dict(overrunCount=180, missedDeadlineFraction=1),
        ):
            with self.subTest(change=change):
                report = phase14_ab.validate_records([*rows[:-1], dict(rows[-1], **change)])
                self.assertFalse(report["valid"])
                self.assertIn("record[3]", report["errors"][0])
        valid_slice = dict(rows[0], burstFirst6FrameCount=1, burstFirst6FramesP50Ms=5.5,
                           burstFirst6FramesP95Ms=5.5, burstFirst6FramesMaxMs=5.5)
        self.assertTrue(phase14_ab.validate_records([valid_slice, *rows[1:]])["valid"])

    def test_paired_abba_block_delta_requires_complete_blocks_and_cancels_drift(self):
        # True treatment effect is -5.0 ms; linear drift adds +2.0 ms per orderIndex.
        records = []
        for block in range(3):
            base = 10.0 + block * 1.0
            for order_index, arm in enumerate(phase14_ab.ABBA_ORDER):
                drift = 2.0 * order_index
                effect = -5.0 if arm == "treatment" else 0.0
                records.append(
                    make_trial(
                        "downsampled-blur",
                        arm,
                        block,
                        order_index,
                        gpuMsP50=base + drift + effect,
                    )
                )
        # Add an incomplete block (missing second control at orderIndex=3): must be excluded.
        records.append(make_trial("downsampled-blur", "control", 3, 0, gpuMsP50=100.0))
        records.append(make_trial("downsampled-blur", "treatment", 3, 1, gpuMsP50=1.0))
        records.append(make_trial("downsampled-blur", "treatment", 3, 2, gpuMsP50=1.0))

        deltas = phase14_ab.compute_paired_block_deltas(records, "gpuMsP50")
        self.assertEqual(len(deltas), 3)
        for delta in deltas:
            self.assertAlmostEqual(delta, -5.0, places=9)

    def test_instrumentation_trial_error_precedence_and_reaping(self):
        step = {
            "scenario": "touch-prediction",
            "arm": "treatment",
            "block": 0,
            "orderIndex": 1,
            "warmup": False,
        }
        fake_device = mock.MagicMock()
        fake_device.command = ["adb", "-s", "TEST"]

        class FakeProc:
            def __init__(self, *, returncode=0, stdout="INSTRUMENTATION_CODE: -1\n", stderr="", hang=False):
                self.returncode = None if hang else returncode
                self._final_rc = returncode
                self._stdout = stdout
                self._stderr = stderr
                self._hang = hang
                self.killed = False
                self.communicated = False

            def poll(self):
                return self.returncode

            def kill(self):
                self.killed = True
                self.returncode = -9

            def communicate(self, timeout=None):
                self.communicated = True
                if self._hang and not self.killed:
                    raise subprocess.TimeoutExpired(cmd="am instrument", timeout=timeout)
                if self.returncode is None:
                    self.returncode = self._final_rc
                return self._stdout, self._stderr

        @contextmanager
        def fake_logcat(_cmd):
            log_proc = mock.MagicMock()
            log_proc.poll.return_value = None
            yield log_proc, io.BytesIO(b"")

        # 1. Primary exception from _await_phase14_log is preserved while hung proc is killed.
        hung_proc = FakeProc(returncode=1, stdout="", hang=True)
        with mock.patch.object(phase14_ab, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_ab.subprocess, "Popen", return_value=hung_proc), \
                mock.patch.object(
                    phase14_ab,
                    "_await_phase14_log",
                    side_effect=[(None, None), RuntimeError("FAILED tok boom")],
                ):
            with self.assertRaisesRegex(RuntimeError, "FAILED tok boom"):
                phase14_ab._run_phase14_trial(fake_device, step, timeout=10)
        self.assertTrue(hung_proc.killed)
        self.assertTrue(hung_proc.communicated)

        # 2. Missing INSTRUMENTATION_CODE: -1 fails loudly when no primary error occurred.
        bad_code_proc = FakeProc(returncode=0, stdout="private-output\nINSTRUMENTATION_CODE: 0\n",
                                 stderr="private-error")
        with mock.patch.object(phase14_ab, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_ab.subprocess, "Popen", return_value=bad_code_proc), \
                mock.patch.object(
                    phase14_ab,
                    "_await_phase14_log",
                    side_effect=[(None, None), ({"scenarioValid": True}, (False, None))],
                ):
            with self.assertRaisesRegex(RuntimeError, "Phase14AbInjector failed") as error:
                phase14_ab._run_phase14_trial(fake_device, step, timeout=10)
            self.assertNotIn("private", str(error.exception))

        # 3. Clean exit (rc=0 + INSTRUMENTATION_CODE: -1) succeeds.
        ok_proc = FakeProc(returncode=0, stdout="INSTRUMENTATION_CODE: -1\n")
        with mock.patch.object(phase14_ab, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_ab.subprocess, "Popen", return_value=ok_proc), \
                mock.patch.object(
                    phase14_ab,
                    "_await_phase14_log",
                    side_effect=[(None, None), ({"scenarioValid": True}, (False, None))],
                ):
            row = phase14_ab._run_phase14_trial(fake_device, step, timeout=10)
        self.assertEqual(row, {"scenarioValid": True})

        # 4. Premature crash of instrument_proc fails fast inside _await_phase14_log.
        crashed_proc = FakeProc(returncode=139, stdout="")
        log_proc = mock.MagicMock()
        log_proc.poll.return_value = None
        with self.assertRaisesRegex(RuntimeError, "exited prematurely \\(rc=139\\)"):
            phase14_ab._await_phase14_log(
                log_proc,
                io.BytesIO(b""),
                "tok-crash",
                time.monotonic() + 10.0,
                instrument_proc=crashed_proc,
                instrument_exit_grace_sec=0.05,
            )

    def test_trial_readers_do_not_export_stale_logs_or_legacy_error_details(self):
        process = mock.Mock(returncode=7)
        process.poll.return_value = 7
        for read in (phase14_ab._await_phase14_log, phase14_ab.suite._await_suite_log):
            for line, expected in ((b"FAILED abc private\n", "FAILED abc"),
                                   (b"FAILED abc setup\n", "FAILED abc setup"),
                                   (b"FAILED abcd private\n", "logcat exited (7)")):
                stream = io.BytesIO(b"AndroidRuntime: private\nRESULT stale private\n" + line)
                with self.subTest(read=read, line=line), self.assertRaises(RuntimeError) as error:
                    read(process, stream, "abc", time.monotonic() + 1)
                self.assertTrue(str(error.exception).startswith(expected))
                self.assertNotIn("private", str(error.exception))

    def test_phase14_log_checks_the_body_token_and_rejects_ambiguous_results(self):
        def read(payload):
            stream = io.BytesIO(f"PHASE14_RESULT abc {payload}\n".encode())
            return phase14_ab._await_phase14_log(mock.Mock(), stream, "abc", time.monotonic() + 1)[0]

        self.assertEqual({"trialId": "abc"}, read('{"trialId":"abc"}'))
        for payload in ('{"trialId":"private"}', '{"trialId":"private","trialId":"abc"}',
                        '{"trialId":"abc","overrunCount":NaN}', '[]', '{}'):
            with self.subTest(payload=payload):
                with self.assertRaisesRegex(RuntimeError, "PHASE14_RESULT") as error:
                    read(payload)
                self.assertNotIn("private", str(error.exception))

    def test_phase14_cli_rejects_duplicate_members_before_validation_or_analysis(self):
        rows = build_complete_dataset(blocks=1)
        lines = [json.dumps(row) for row in rows]
        lines[0] = '{"trialId":"' + rows[1]["trialId"] + '",' + lines[0][1:]
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp) / "duplicate.jsonl"
            source.write_text("\n".join(lines), encoding="utf-8")
            for command in ("validate", "analyze"):
                err = io.StringIO()
                with self.subTest(command=command), redirect_stdout(io.StringIO()), redirect_stderr(err):
                    self.assertEqual(2, phase14_ab.main([command, str(source)]))
                    self.assertIn("Duplicate JSON field 'trialId'", err.getvalue())

    def test_analyze_and_cli_roundtrip_render_markdown_and_json(self):
        records = build_complete_dataset(blocks=2)
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            jsonl_path = tmp_path / "phase14.jsonl"
            md_path = tmp_path / "README.md"
            json_path = tmp_path / "summary.json"
            jsonl_path.write_text(
                "\n".join(json.dumps(r) for r in records) + "\n", encoding="utf-8"
            )

            buf = io.StringIO()
            with redirect_stdout(buf):
                rc_val = phase14_ab.main(
                    ["validate", "--refresh-rate", "120", str(jsonl_path)]
                )
            self.assertEqual(rc_val, 0)
            self.assertTrue(json.loads(buf.getvalue())["valid"])

            rc_ana = phase14_ab.main(
                [
                    "analyze",
                    str(jsonl_path),
                    "--refresh-rate",
                    "120",
                    "--markdown-out",
                    str(md_path),
                    "--json-out",
                    str(json_path),
                    "--strict",
                ]
            )
            self.assertEqual(rc_ana, 0)
            md_text = md_path.read_text(encoding="utf-8")
            self.assertIn("Phase 14 Opt-In Capabilities", md_text)
            self.assertIn("UiAutomation.injectInputEvent", md_text)
            for scenario in phase14_ab.SCENARIOS:
                self.assertIn(f"`{scenario}`", md_text)
            summary_json = json.loads(json_path.read_text(encoding="utf-8"))
            self.assertTrue(summary_json["validation"]["valid"])
            self.assertEqual(len(summary_json["scenarios"]), 7)
            self.assertEqual(
                summary_json["scenarios"]["hwc-parallax-plane"]["structuralProof"][
                    "treatmentSfCompositionCounts"
                ],
                {"DEVICE": 4},
            )
            self.assertEqual(
                summary_json["scenarios"]["hwc-parallax-plane"]["meta"]["primaryMetric"],
                "gpuMsP50",
            )
            self.assertEqual(
                summary_json["scenarios"]["fling-layer-cache"]["meta"]["primaryMetric"],
                "gpuMsP50",
            )
            self.assertIn(
                "commandIssueMsP50",
                summary_json["scenarios"]["fling-layer-cache"]["metrics"],
            )
            self.assertIn(
                "backgroundDispatchDrawCount",
                summary_json["scenarios"]["hwc-parallax-plane"]["metrics"],
            )
            self.assertIn(
                "commandIssueMsP50",
                summary_json["scenarios"]["hwc-parallax-plane"]["metrics"],
            )

    def test_plan_rejects_empty_and_duplicate_scenarios(self):
        with self.assertRaisesRegex(ValueError, "At least one scenario"):
            phase14_ab.build_abba_plan(scenarios=[], blocks=1, warmup_pairs=0)
        with self.assertRaisesRegex(ValueError, "Duplicate Phase 14 scenario"):
            phase14_ab.build_abba_plan(
                scenarios=["downsampled-blur", "downsampled-blur"],
                blocks=1,
                warmup_pairs=0,
            )

    def test_validate_rejects_missing_sdk_int_and_low_steady_drag_frames(self):
        bad_sdk = [
            make_trial("adpf-workload-hints", arm, 0, idx)
            for idx, arm in enumerate(phase14_ab.ABBA_ORDER)
        ]
        bad_sdk[0].pop("sdkInt")
        res_sdk = phase14_ab.validate_records(bad_sdk, expected_refresh_rate_hz=120)
        self.assertFalse(res_sdk["valid"])
        self.assertTrue(any("sdkInt" in err for err in res_sdk["errors"]))

        bad_frames = [
            make_trial("touch-prediction", arm, 0, idx)
            for idx, arm in enumerate(phase14_ab.ABBA_ORDER)
        ]
        bad_frames[0]["steadyDragFrames"] = 5
        res_frames = phase14_ab.validate_records(bad_frames, expected_refresh_rate_hz=120)
        self.assertFalse(res_frames["valid"])
        self.assertTrue(any("steadyDragFrames" in err for err in res_frames["errors"]))


if __name__ == "__main__":
    unittest.main()
