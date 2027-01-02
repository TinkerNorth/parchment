#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for suite_spec: dispersion math, device/rate classification, planning, and JSONL loading."""

import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import suite  # noqa: E402


class DispersionAndClassificationTests(unittest.TestCase):
    def test_dispersion_for_odd_even_and_single_samples(self):
        single = suite.compute_dispersion([4.0])
        self.assertEqual(single["count"], 1)
        self.assertEqual(single["median"], 4.0)
        self.assertEqual(single["iqr"], 0.0)
        self.assertEqual(single["min"], 4.0)
        self.assertEqual(single["max"], 4.0)

        five = suite.compute_dispersion([10.0, 2.0, 8.0, 4.0, 6.0])
        self.assertEqual(five["count"], 5)
        self.assertEqual(five["median"], 6.0)
        self.assertEqual(five["q1"], 4.0)
        self.assertEqual(five["q3"], 8.0)
        self.assertEqual(five["iqr"], 4.0)
        self.assertEqual(five["min"], 2.0)
        self.assertEqual(five["max"], 10.0)

        four = suite.compute_dispersion([1.0, 2.0, 3.0, 4.0])
        self.assertEqual(four["count"], 4)
        self.assertEqual(four["median"], 2.5)
        self.assertEqual(four["q1"], 1.75)
        self.assertEqual(four["q3"], 3.25)
        self.assertEqual(four["iqr"], 1.5)

    def test_dispersion_rejects_empty_sequence(self):
        with self.assertRaises(ValueError):
            suite.compute_dispersion([])

    def test_all_ten_required_workloads_are_registered(self):
        expected = {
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
        }
        self.assertEqual(set(suite.WORKLOADS), expected)

    def test_target_animation_scale_and_hardware_slot_classification(self):
        self.assertEqual(suite.target_animation_scale("real-motion"), "1.0")
        self.assertEqual(suite.target_animation_scale("ci-deterministic"), "0.0")
        with self.assertRaisesRegex(ValueError, "Unsupported Android motion mode"):
            suite.target_animation_scale("host-jvm-deterministic")

        self.assertEqual(suite.classify_hardware_slot({"environment": "host-jvm"}), "host-jvm")
        self.assertEqual(
            suite.classify_hardware_slot({"environment": "emulator", "motionMode": "real-motion"}),
            "emulator-real-motion",
        )
        self.assertEqual(
            suite.classify_hardware_slot({"environment": "emulator", "motionMode": "ci-deterministic"}),
            "emulator-ci-deterministic",
        )
        self.assertEqual(
            suite.classify_hardware_slot({"environment": "physical-hardware", "refreshRateHz": 120.0}),
            "physical-hardware-120hz",
        )
        self.assertEqual(
            suite.classify_hardware_slot({"environment": "physical-hardware", "refreshRateHz": None}),
            "physical-hardware-60hz",
        )
        with self.assertRaisesRegex(ValueError, "Unsupported environment"):
            suite.classify_hardware_slot({"environment": "unknown"})

    def test_refresh_rate_matches_target_boundaries_and_invalid_target(self):
        self.assertTrue(suite.refresh_rate_matches_target(59.94, 60))
        self.assertTrue(suite.refresh_rate_matches_target(60.0, 60))
        self.assertTrue(suite.refresh_rate_matches_target(89.9, 60))
        self.assertFalse(suite.refresh_rate_matches_target(90.0, 60))
        self.assertFalse(suite.refresh_rate_matches_target(120.0, 60))
        self.assertFalse(suite.refresh_rate_matches_target(0.0, 60))
        self.assertFalse(suite.refresh_rate_matches_target(None, 60))

        self.assertTrue(suite.refresh_rate_matches_target(90.0, 120))
        self.assertTrue(suite.refresh_rate_matches_target(120.0, 120))
        self.assertFalse(suite.refresh_rate_matches_target(89.9, 120))
        self.assertFalse(suite.refresh_rate_matches_target(60.0, 120))
        self.assertFalse(suite.refresh_rate_matches_target(None, 120))

        with self.assertRaisesRegex(ValueError, "Unsupported refresh rate target"):
            suite.refresh_rate_matches_target(60.0, 90)

    def test_device_classification_and_adb_parsing(self):
        self.assertEqual(
            suite.classify_android_environment(is_qemu=True, model="sdk_gphone64_arm64"),
            "emulator",
        )
        self.assertEqual(
            suite.classify_android_environment(is_qemu=False, model="Pixel 8"),
            "physical-hardware",
        )
        devices = suite.parse_adb_devices(
            "* daemon started successfully\n"
            "List of devices attached\n"
            "\n"
            "badline\n"
            "OFFLINE123             offline product:pixel\n"
            "emulator-5554          device baretoken product:sdk_gphone64_arm64 model:sdk_gphone64_arm64\n"
            "PIXEL8SERIAL           device product:shiba model:Pixel_8\n"
        )
        self.assertEqual(len(devices), 2)
        self.assertTrue(devices[0]["emulator"])
        self.assertFalse(devices[1]["emulator"])
        self.assertEqual(devices[1]["serial"], "PIXEL8SERIAL")
        self.assertEqual(devices[1]["model"], "Pixel_8")


class PlanningAndLoadingTests(unittest.TestCase):
    def test_resolve_android_tracks_supports_candidate_baseline_and_both(self):
        cand = Path("/tmp/cand.apk")
        base = Path("/tmp/base.apk")
        self.assertEqual(
            suite.resolve_android_tracks(candidate_apk=cand),
            (["candidate", "recycler-control"], {"candidate": cand, "recycler-control": cand}),
        )
        self.assertEqual(
            suite.resolve_android_tracks(baseline_apk=base),
            (["baseline-2.4.0", "recycler-control"], {"baseline-2.4.0": base, "recycler-control": base}),
        )
        self.assertEqual(
            suite.resolve_android_tracks(candidate_apk=cand, baseline_apk=base),
            (
                ["candidate", "baseline-2.4.0", "recycler-control"],
                {"candidate": cand, "baseline-2.4.0": base, "recycler-control": cand},
            ),
        )
        self.assertEqual(
            suite.resolve_android_tracks(baseline_apk=base, baseline_track="baseline-3.0.0"),
            (["baseline-3.0.0", "recycler-control"], {"baseline-3.0.0": base, "recycler-control": base}),
        )
        self.assertEqual(
            suite.resolve_android_tracks(
                candidate_apk=cand, baseline_apk=base, baseline_track="baseline-3.0.0"
            ),
            (
                ["candidate", "baseline-3.0.0", "recycler-control"],
                {"candidate": cand, "baseline-3.0.0": base, "recycler-control": cand},
            ),
        )
        with self.assertRaises(ValueError):
            suite.resolve_android_tracks()
        with self.assertRaises(ValueError):
            suite.resolve_android_tracks(baseline_apk=base, baseline_track="baseline-1.0.0")

    def test_resolve_axes_default_matrix_and_custom_combinations(self):
        self.assertEqual(
            suite.resolve_axes(),
            [{"contentProfile": "fixed", "layoutDirection": "ltr", "fontScale": 1.0}],
        )
        self.assertEqual(
            suite.resolve_axes(include_default_axes=True),
            [dict(axis) for axis in suite.DEFAULT_AXIS_MATRIX],
        )
        axes = suite.resolve_axes(
            content_profiles=["fixed", "variable-text"],
            layout_directions=["ltr", "rtl"],
            font_scales=[1.0, 1.5],
            include_default_axes=False,
        )
        self.assertEqual(len(axes), 8)

    def test_execution_plan_alternates_order_and_validates_inputs(self):
        plan = suite.build_execution_plan(
            tracks=["candidate", "baseline-2.4.0", "recycler-control"],
            workloads=["drag-reversal"],
            iterations=3,
            run_kinds=("warm",),
            axes=[{"contentProfile": "fixed", "layoutDirection": "ltr", "fontScale": 1.0}],
        )
        self.assertEqual(
            [item["track"] for item in plan if item["iteration"] == 0],
            ["candidate", "baseline-2.4.0", "recycler-control"],
        )
        self.assertEqual(
            [item["track"] for item in plan if item["iteration"] == 1],
            ["baseline-2.4.0", "recycler-control", "candidate"],
        )
        self.assertEqual(
            [item["track"] for item in plan if item["iteration"] == 2],
            ["recycler-control", "candidate", "baseline-2.4.0"],
        )

        with self.assertRaisesRegex(ValueError, "At least one artifact track"):
            suite.build_execution_plan(tracks=[], workloads=["drag-reversal"], iterations=1)
        with self.assertRaisesRegex(ValueError, "iterations must be positive"):
            suite.build_execution_plan(tracks=["candidate"], workloads=["drag-reversal"], iterations=0)
        with self.assertRaisesRegex(ValueError, "Duplicate scenario"):
            suite.build_execution_plan(
                tracks=["candidate"],
                workloads=["drag-reversal", "drag-reversal"],
                iterations=1,
                run_kinds=("warm",),
            )

    def test_release_axes_plan_matches_export_suite(self):
        plan = suite.build_execution_plan(
            tracks=["baseline-3.0.0", "recycler-control"],
            workloads=list(suite.WORKLOADS),
            iterations=5,
            run_kinds=("cold", "warm"),
            include_release_axes=True,
        )
        self.assertEqual(len(plan), 270)
        axis_steps = [
            (s["workload"], s["contentProfile"], s["layoutDirection"], s["fontScale"], s["runKind"])
            for s in plan
            if (s["contentProfile"], s["layoutDirection"], s["fontScale"]) != ("fixed", "ltr", 1.0)
        ]
        expected_axis_scenarios = [
            ("drag-reversal", "variable-text", "ltr", 1.0, "warm"),
            ("drag-reversal", "variable-text", "rtl", 1.0, "warm"),
            ("drag-reversal", "variable-text", "ltr", 1.5, "warm"),
            ("drag-reversal", "variable-text", "ltr", 2.0, "warm"),
            ("paged-release", "variable-text", "rtl", 1.0, "warm"),
            ("sticky-headers-mutation", "variable-text", "ltr", 1.5, "warm"),
            ("variable-height-jump", "variable-text", "ltr", 2.0, "warm"),
        ]
        self.assertEqual(list(dict.fromkeys(axis_steps)), expected_axis_scenarios)
        self.assertEqual(len(axis_steps), 7 * 5 * 2)

        filtered = suite.build_execution_plan(
            tracks=["candidate", "recycler-control"],
            workloads=["drag-reversal"],
            iterations=2,
            run_kinds=("warm",),
            include_release_axes=True,
        )
        self.assertEqual(len(filtered), 20)

    def test_load_jsonl_skips_blanks_and_rejects_invalid_json_or_non_objects(self):
        with tempfile.TemporaryDirectory() as tmp:
            valid = Path(tmp) / "valid.jsonl"
            valid.write_text('\n  \n{"a": 1}\n\n{"b": 2}\n', encoding="utf-8")
            rows = suite.load_jsonl([valid])
            self.assertEqual(len(rows), 2)
            self.assertEqual(rows[0]["_source"], "valid.jsonl")

            broken = Path(tmp) / "broken.jsonl"
            broken.write_text("{not-json\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "invalid JSON"):
                suite.load_jsonl([broken])

            array = Path(tmp) / "array.jsonl"
            array.write_text("[1, 2, 3]\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "expected JSON object"):
                suite.load_jsonl([array])

            self.assertEqual(json.dumps(rows[0]["a"]), "1")


if __name__ == "__main__":
    unittest.main()
