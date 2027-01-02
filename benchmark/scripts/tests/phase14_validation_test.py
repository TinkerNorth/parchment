#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for phase14_spec and phase14_validation."""

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import phase14_ab  # noqa: E402
from tests.test_helpers import build_phase14_dataset, make_phase14_trial  # noqa: E402


SAMPLE_SF_DUMP_ACTIVE_DEVICE = """\
Display 4619827259835644672 (active) HWC layers:
-------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB)
-------------------------------------------------------------------------------
 VRI-mobi.parchment.benchmark/mobi.parchment.benchmark.Phase14AbActivity#301
           6 |            1 |     DEVICE |          0 |    0    0 1080 2400
-------------------------------------------------------------------------------
 ParchmentParallaxPlane#309
           5 |            0 |     DEVICE |          0 |    0  650 1080 1750
-------------------------------------------------------------------------------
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
-------------------------------------------------------------------------------
 Layer name
           Z |  Window Type |  Comp Type |  Transform |   Disp Frame (LTRB)
-------------------------------------------------------------------------------
 VRI-StatusBar#81
           7 |         2000 |     DEVICE |          0 |    0    0 1080  132
-------------------------------------------------------------------------------
 ParchmentParallaxPlane#215
           5 |            0 |     DEVICE |          0 |    0  650 1080 1750
-------------------------------------------------------------------------------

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

SAMPLE_SF_DUMP_SINGLE_LINE_AND_FALLBACK = """\
Display 1 HWC layers:
ParchmentParallaxPlane#42 | 5 | 0 | DEVICE | 0
"""

SAMPLE_SF_DUMP_SHORT_COLS_CLIENT = """\
Display 1 HWC layers:
ParchmentParallaxPlane#11
5 | CLIENT
"""

SAMPLE_SF_DUMP_UNKNOWN_COMP = """\
Display 1 HWC layers:
ParchmentParallaxPlane#12
5 | 0 | lowercase | 0
"""


class Phase14PlanAndParsersTest(unittest.TestCase):
    def test_abba_plan_structure_balance_and_error_checks(self):
        plan = phase14_ab.build_abba_plan(blocks=5, warmup_pairs=1)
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
        with self.assertRaisesRegex(ValueError, "At least one scenario"):
            phase14_ab.build_abba_plan(scenarios=[], blocks=1, warmup_pairs=0)
        with self.assertRaisesRegex(ValueError, "Duplicate Phase 14 scenario"):
            phase14_ab.build_abba_plan(scenarios=["downsampled-blur", "downsampled-blur"], blocks=1, warmup_pairs=0)

    def test_surfaceflinger_parser_handles_all_table_formats_and_section_terminators(self):
        dev = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_DEVICE)
        self.assertTrue(dev["sfLayerPresent"])
        self.assertEqual(dev["sfCompositionType"], "DEVICE")
        self.assertIn("ParchmentParallaxPlane#215", dev["sfMatchedRow"])

        active_dev = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_ACTIVE_DEVICE)
        self.assertTrue(active_dev["sfLayerPresent"])
        self.assertEqual(active_dev["sfCompositionType"], "DEVICE")

        multi = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_MULTI_DISPLAY)
        self.assertTrue(multi["sfLayerPresent"])
        self.assertIn("ParchmentParallaxPlane#777", multi["sfMatchedRow"])

        cli = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_CLIENT)
        self.assertEqual(cli["sfCompositionType"], "CLIENT")

        absent = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_ABSENT)
        self.assertFalse(absent["sfLayerPresent"])
        self.assertEqual(absent["sfCompositionType"], "NONE")
        self.assertIsNone(absent["sfMatchedRow"])

        displays_section = phase14_ab.parse_surfaceflinger_hwc_layer(
            "Display 1 HWC layers:\nDisplays (1)\nParchmentParallaxPlane#9 | 5 | 0 | DEVICE\n"
        )
        self.assertFalse(displays_section["sfLayerPresent"])

        single = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_SINGLE_LINE_AND_FALLBACK)
        self.assertTrue(single["sfLayerPresent"])
        self.assertEqual(single["sfCompositionType"], "DEVICE")

        short_cli = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_SHORT_COLS_CLIENT)
        self.assertEqual(short_cli["sfCompositionType"], "CLIENT")

        unknown = phase14_ab.parse_surfaceflinger_hwc_layer(SAMPLE_SF_DUMP_UNKNOWN_COMP)
        self.assertEqual(unknown["sfCompositionType"], "UNKNOWN")

    def test_parse_thermal_status_handles_known_unknown_and_missing_codes(self):
        self.assertEqual(phase14_ab.parse_thermal_status("IsStatusOverride: false\nThermal Status: 0\n"), "NONE")
        self.assertEqual(phase14_ab.parse_thermal_status("Thermal Status: 2"), "MODERATE")
        self.assertEqual(phase14_ab.parse_thermal_status("Current Status: 1"), "LIGHT")
        self.assertEqual(phase14_ab.parse_thermal_status("Thermal Status: 99"), "UNKNOWN_99")
        self.assertIsNone(phase14_ab.parse_thermal_status("no status line"))


class Phase14ValidationTest(unittest.TestCase):
    def test_validate_records_passes_complete_balanced_dataset(self):
        records = build_phase14_dataset(blocks=2)
        report = phase14_ab.validate_records(records, expected_refresh_rate_hz=120)
        self.assertTrue(report["valid"], report["errors"])
        self.assertEqual(report["recordCount"], 7 * 8)
        self.assertEqual(report["errors"], [])
        self.assertEqual(report["warnings"], [])

    def test_validate_handles_empty_input_bad_expected_rate_and_common_field_errors(self):
        with self.assertRaisesRegex(ValueError, "Unsupported expected_refresh_rate_hz"):
            phase14_ab.validate_records([], expected_refresh_rate_hz=90)

        empty_report = phase14_ab.validate_records([])
        self.assertFalse(empty_report["valid"])
        self.assertIn("No Phase 14 A/B records found", empty_report["errors"])

        rows = [make_phase14_trial("agsl-carousel-mask", arm, 0, i) for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
        cases = (
            ({"scenario": "bogus"}, "unknown scenario"),
            ({"arm": "other"}, "invalid arm"),
            ({"warmup": True}, "must not include warmup"),
            ({"artifactTrack": "baseline-3.0.0"}, "artifactTrack='candidate'"),
            ({"block": -1}, "block must be nonnegative"),
            ({"orderIndex": 4}, "orderIndex must be in 0..3"),
            ({"scenarioValid": False}, "scenarioValid is not True"),
            ({"environment": "host-jvm"}, "requires Android hardware/emulator"),
            ({"sdkInt": 30}, "sdkInt must be an integer >= 31"),
            ({"refreshRateHz": 0}, "missing/invalid refreshRateHz"),
            ({"requestedRefreshRateHz": 90}, "invalid requestedRefreshRateHz"),
            ({"requestedRefreshRateHz": 60}, "does not match requested 60 Hz"),
            ({"animationScale": 0.0}, "requires positive animationScale"),
            ({"thermalStatusBefore": ""}, "missing thermalStatusBefore"),
        )
        for overrides, snippet in cases:
            with self.subTest(overrides=overrides):
                mutated = [dict(rows[0], **overrides), *rows[1:]]
                report = phase14_ab.validate_records(mutated)
                self.assertFalse(report["valid"])
                self.assertTrue(any(snippet in err for err in report["errors"]), report["errors"])

        # Expected refresh rate mismatch + mixed refresh bands + elevated thermal warning + non-contiguous blocks.
        mismatch_exp = phase14_ab.validate_records(rows, expected_refresh_rate_hz=60)
        self.assertFalse(mismatch_exp["valid"])
        self.assertTrue(any("does not match expected 60 Hz" in e for e in mismatch_exp["errors"]))

        mixed_bands = [dict(rows[0], refreshRateHz=60.0, requestedRefreshRateHz=None), *rows[1:]]
        rep_mixed = phase14_ab.validate_records(mixed_bands)
        self.assertTrue(any("Mixed refresh rate bands" in e for e in rep_mixed["errors"]))

        elevated = [dict(rows[0], thermalStatusAfter="MODERATE"), *rows[1:]]
        rep_warm = phase14_ab.validate_records(elevated)
        self.assertTrue(rep_warm["valid"])
        self.assertTrue(any("elevated thermalStatusAfter=MODERATE" in w for w in rep_warm["warnings"]))

        non_contig = [dict(r, block=2) for r in rows]
        rep_nc = phase14_ab.validate_records(non_contig)
        self.assertFalse(rep_nc["valid"])
        self.assertTrue(any("non-contiguous ABBA block" in e for e in rep_nc["errors"]))

    def test_validate_rejects_repeated_trial_ids_and_impossible_frame_reports(self):
        rows = build_phase14_dataset(blocks=1)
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

    def test_validate_records_catches_all_scenario_invariants_and_abba_imbalance(self):
        # Broken ABBA ordering
        broken_order = [
            make_phase14_trial("downsampled-blur", "control", 0, 0),
            make_phase14_trial("downsampled-blur", "control", 0, 1),
            make_phase14_trial("downsampled-blur", "treatment", 0, 2),
            make_phase14_trial("downsampled-blur", "treatment", 0, 3),
        ]
        self.assertTrue(any("ABBA order violated" in e for e in phase14_ab.validate_records(broken_order, expected_refresh_rate_hz=120)["errors"]))

        invariant_cases = (
            ("touch-prediction", 0, {"touchPredictionEnabled": True}, "touchPredictionEnabled mismatch"),
            ("touch-prediction", 1, {"holdResidualPredictionPx": 1.5}, "holdResidualPredictionPx"),
            ("touch-prediction", 0, {"rawMoveEventsDelivered": 0}, "rawMoveEventsDelivered"),
            ("touch-prediction", 0, {"steadyDragFrames": 5}, "steadyDragFrames"),
            ("touch-prediction", 1, {"effectiveVisualLeadP50Px": 0.0}, "effectiveVisualLeadP50Px"),
            ("agsl-carousel-mask", 1, {"agslMaskActive": False}, "agslMaskActive"),
            ("downsampled-blur", 1, {"downsampledDrawCount": 0}, "treatment downsampledDrawCount"),
            ("downsampled-blur", 0, {"downsampledDrawCount": 5}, "control downsampledDrawCount"),
            ("downsampled-blur", 0, {"fullResBlurApplied": False}, "control fullResBlurApplied"),
            ("fling-layer-cache", 1, {"postSettleCachedLayers": 2}, "postSettleCachedLayers"),
            ("fling-layer-cache", 1, {"peakCachedLayers": 0}, "treatment peakCachedLayers"),
            ("fling-layer-cache", 0, {"peakCachedLayers": 3}, "control peakCachedLayers"),
            ("fling-layer-cache", 0, {"scrollDistancePx": 0}, "scrollDistancePx"),
            ("hwc-parallax-plane", 1, {"hardwarePlaneActive": False}, "hardwarePlaneActive"),
            ("hwc-parallax-plane", 1, {"sfLayerPresent": False}, "sfLayerPresent=True"),
            ("hwc-parallax-plane", 1, {"sfCompositionType": "CLIENT"}, "sfCompositionType='DEVICE'"),
            ("hwc-parallax-plane", 0, {"sfLayerPresent": True}, "sfLayerPresent=False"),
            ("adpf-workload-hints", 1, {"adpfDispatchedHints": 2}, "adpfDispatchedHints >= 5"),
            ("compiled-layout-factory", 1, {"structuralParity": False}, "structuralParity"),
            ("compiled-layout-factory", 1, {"inflateCpuUsPerCard": 0}, "inflateCpuUsPerCard"),
            ("compiled-layout-factory", 1, {"createViewCount": 10}, "createViewCount"),
        )
        for scenario, target_idx, overrides, snippet in invariant_cases:
            with self.subTest(scenario=scenario, overrides=overrides):
                rows = [make_phase14_trial(scenario, arm, 0, i) for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
                rows[target_idx].update(overrides)
                report = phase14_ab.validate_records(rows)
                self.assertFalse(report["valid"])
                self.assertTrue(any(snippet in err for err in report["errors"]), report["errors"])

    def test_adpf_hint_counts_burst_slice_and_unsupported_devices(self):
        rows = [make_phase14_trial("adpf-workload-hints", arm, 0, i) for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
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

        # Rate-limiting, permission denial, and API < 36 unsupported devices.
        rows[1].update(adpfAcceptedHints=7, adpfRateLimitedHints=1, adpfLastResultCode=-3)
        rows[2].update(adpfAcceptedHints=7, adpfLastResultCode=-8)
        report = phase14_ab.analyze_records(rows)
        self.assertTrue(report["validation"]["valid"])
        proof = report["scenarios"]["adpf-workload-hints"]["structuralProof"]
        self.assertEqual(proof["acceptedHintsTotal"], 14)
        self.assertEqual(proof["rateLimitedHintsTotal"], 1)
        self.assertEqual(proof["lastResultCodeCounts"], {"RESULT_RATE_LIMITED": 1, "RESULT_PERMISSION_DENIED": 1})

        for row in rows:
            row.update(sdkInt=35, adpfAvailable=False, adpfSessionActive=False, adpfAcceptedHints=0,
                       adpfDispatchedHints=0, adpfRateLimitedHints=0, adpfLastResultCode=-1)
        self.assertTrue(phase14_ab.validate_records(rows)["valid"])
        rows[1].update(adpfSessionActive=True, adpfDispatchedHints=8)
        self.assertFalse(phase14_ab.validate_records(rows)["valid"])

        # Burst slice and single-APK consistency.
        fresh = [make_phase14_trial("adpf-workload-hints", arm, 0, i) for i, arm in enumerate(phase14_ab.ABBA_ORDER)]
        for change in (
            dict(apkSha256="c" * 64), dict(apkSha256="invalid"), dict(burstCycleCount=4),
            dict(burstFirst6FrameCount=31), dict(burstFirst6Overruns=1), dict(burstFirst6Overruns=False),
            dict(burstFirst6FramesP95Ms=3), dict(burstFirst6FramesMaxMs=8), dict(burstFirst6FrameCount=19),
            dict(burstFirst6FramesP50Ms=5.0), dict(overrunCount=180, missedDeadlineFraction=1),
        ):
            with self.subTest(change=change):
                rep = phase14_ab.validate_records([*fresh[:-1], dict(fresh[-1], **change)])
                self.assertFalse(rep["valid"])
                self.assertIn("record[3]", rep["errors"][0])

        valid_slice = dict(fresh[0], burstFirst6FrameCount=1, burstFirst6FramesP50Ms=5.5,
                           burstFirst6FramesP95Ms=5.5, burstFirst6FramesMaxMs=5.5)
        self.assertTrue(phase14_ab.validate_records([valid_slice, *fresh[1:]])["valid"])


if __name__ == "__main__":
    unittest.main()
