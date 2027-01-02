#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for suite_validation: schema, hardware honesty, parity, and order balance."""

from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import suite  # noqa: E402
from tests.test_helpers import make_android_record, make_host_record  # noqa: E402


class ValidationTests(unittest.TestCase):
    def test_valid_host_and_android_records_pass_validation(self):
        host_records = [
            make_host_record(iteration=0, order_index=0, artifact_track="candidate", engine="parchment"),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler"),
            make_host_record(iteration=1, order_index=1, artifact_track="candidate", engine="parchment"),
        ]
        report = suite.validate_records(host_records)
        self.assertTrue(report["valid"], report["errors"])
        self.assertEqual(report["errors"], [])

        android_records = [
            make_android_record(iteration=0, order_index=0, artifact_track="candidate", engine="parchment"),
            make_android_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_android_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler"),
            make_android_record(iteration=1, order_index=1, artifact_track="candidate", engine="parchment"),
        ]
        android_report = suite.validate_records(android_records)
        self.assertTrue(android_report["valid"], android_report["errors"])

    def test_host_jvm_rejects_fabricated_android_hardware_metrics_including_animation_scale(self):
        for field, value in (
            ("p50Ms", 3.5),
            ("p95Ms", 6.0),
            ("p99Ms", 8.0),
            ("overrunCount", 0),
            ("droppedFrames", 0),
            ("refreshRateHz", 120.0),
            ("animationScale", 1.0),
            ("thermalStatus", "NONE"),
            ("pssKb", 40000),
        ):
            bad = make_host_record()
            bad[field] = value
            report = suite.validate_records([bad])
            self.assertFalse(report["valid"], f"Expected rejection when host-jvm sets {field}")
            self.assertTrue(
                any(field in error for error in report["errors"]),
                f"Expected error mentioning {field}, got {report['errors']}",
            )

    def test_validate_rejects_invalid_common_and_android_field_values(self):
        common_bad_cases = (
            ("workload", "unknown-workload", "unknown workload"),
            ("runKind", "hot", "invalid runKind"),
            ("artifactTrack", "nightly", "invalid artifactTrack"),
            ("contentProfile", "rich", "invalid contentProfile"),
            ("layoutDirection", "ttb", "invalid layoutDirection"),
            ("fontScale", 0.0, "fontScale must be positive"),
            ("motionMode", "unknown-motion", "invalid motionMode"),
            ("orderIndex", -1, "orderIndex must be a nonnegative int"),
            ("sdkInt", 19, "sdkInt must be an Android API level >= 21"),
            ("deviceModel", "", "missing deviceModel"),
            ("binds", -1, "'binds' must be a nonnegative int"),
            ("allocatedBytes", -5, "'allocatedBytes' must be null or a nonnegative int"),
            ("geometryParity", "yes", "'geometryParity' must be a boolean"),
        )
        for field, value, snippet in common_bad_cases:
            with self.subTest(field=field, value=value):
                bad = make_host_record()
                bad[field] = value
                report = suite.validate_records([bad])
                self.assertFalse(report["valid"])
                self.assertTrue(any(snippet in err for err in report["errors"]), report["errors"])

        # Missing integer iteration skips order grouping cleanly without crashing.
        no_iter = make_host_record()
        no_iter["iteration"] = None
        self.assertTrue(suite.validate_records([no_iter])["valid"])

        android_bad_cases = (
            ({"motionMode": "host-jvm-deterministic"}, "requires motionMode"),
            ({"refreshRateHz": 0.0}, "requires positive refreshRateHz"),
            ({"thermalStatus": None}, "requires thermalStatus"),
            ({"animationScale": "fast"}, "requires numeric animationScale"),
            ({"p50Ms": -1.0}, "requires nonnegative 'p50Ms'"),
        )
        for overrides, snippet in android_bad_cases:
            with self.subTest(overrides=overrides):
                bad = make_android_record()
                bad.update(overrides)
                report = suite.validate_records([bad])
                self.assertFalse(report["valid"])
                self.assertTrue(any(snippet in err for err in report["errors"]), report["errors"])

    def test_android_environment_requires_frame_metrics_pss_motion_mode_and_scale_match(self):
        for field in ("p50Ms", "p95Ms", "p99Ms", "overrunCount", "droppedFrames", "pssKb"):
            bad = make_android_record()
            bad[field] = None
            report = suite.validate_records([bad])
            self.assertFalse(report["valid"], f"Expected Android rejection when {field} is None")
            self.assertTrue(any(field in err for err in report["errors"]))

        bad_mode = make_android_record(motion_mode="invalid-mode")
        self.assertFalse(suite.validate_records([bad_mode])["valid"])

        bad_ci_scale = make_android_record(
            environment="emulator",
            device_model="sdk_gphone64_arm64",
            refresh_rate_hz=60.0,
            motion_mode="ci-deterministic",
            animation_scale=1.0,
        )
        ci_report = suite.validate_records([bad_ci_scale])
        self.assertFalse(ci_report["valid"])
        self.assertTrue(any("ci-deterministic" in err for err in ci_report["errors"]))

        bad_real_scale = make_android_record(animation_scale=0.0, motion_mode="real-motion")
        real_report = suite.validate_records([bad_real_scale])
        self.assertFalse(real_report["valid"])
        self.assertTrue(any("real-motion" in err for err in real_report["errors"]))

    def test_counterbalanced_order_balanced_counts_and_unique_order_indices(self):
        biased = [
            make_host_record(iteration=0, order_index=0, artifact_track="candidate", engine="parchment"),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_host_record(iteration=1, order_index=0, artifact_track="candidate", engine="parchment"),
            make_host_record(iteration=1, order_index=1, artifact_track="recycler-control", engine="recycler"),
        ]
        report = suite.validate_records(biased)
        self.assertFalse(report["valid"])
        self.assertTrue(any("counterbalanced" in err.lower() for err in report["errors"]))

        duplicate_order = [
            make_host_record(iteration=0, order_index=0, artifact_track="candidate", engine="parchment"),
            make_host_record(iteration=0, order_index=0, artifact_track="recycler-control", engine="recycler"),
        ]
        dup_report = suite.validate_records(duplicate_order)
        self.assertFalse(dup_report["valid"])
        self.assertTrue(any("duplicate orderIndex" in err for err in dup_report["errors"]))

        unbalanced = [
            make_host_record(iteration=0, order_index=0, artifact_track="candidate", engine="parchment"),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler"),
        ]
        unbal_report = suite.validate_records(unbalanced)
        self.assertFalse(unbal_report["valid"])
        self.assertTrue(any("unbalanced" in err.lower() for err in unbal_report["errors"]))

    def test_parity_failure_is_flagged_and_expected_baseline_limitations_warn_cleanly(self):
        broken = make_host_record(geometry_parity=False)
        report = suite.validate_records([broken])
        self.assertFalse(report["valid"])
        self.assertTrue(any("geometryParity" in err for err in report["errors"]))

        # baseline-2.4.0 without matching capability limitation must still fail.
        unwaived_240 = make_host_record(
            artifact_track="baseline-2.4.0",
            accessibility_parity=False,
        )
        self.assertFalse(suite.validate_records([unwaived_240])["valid"])

        baseline_rtl = make_host_record(
            artifact_track="baseline-2.4.0",
            layout_direction="rtl",
            geometry_parity=False,
            capabilities={"logicalRtlSupported": False},
        )
        rtl_report = suite.validate_records([baseline_rtl])
        self.assertTrue(rtl_report["valid"], rtl_report["errors"])
        self.assertTrue(any("logicalRtlSupported" in warn for warn in rtl_report["warnings"]))

        baseline_resize_focus = make_host_record(
            workload="resize-lane-boundary",
            artifact_track="baseline-2.4.0",
            focus_parity=False,
            capabilities={"adaptiveLanesSupported": False, "focusPreservedAcrossResize": False},
        )
        resize_report = suite.validate_records([baseline_resize_focus])
        self.assertTrue(resize_report["valid"], resize_report["errors"])
        self.assertTrue(any("adaptiveLanesSupported" in warn for warn in resize_report["warnings"]))

    def test_validation_enforces_counterbalanced_order_per_slot_and_rejects_mixed_refresh_bands(self):
        valid_60 = [
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=0, artifact_track="candidate"),
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler"),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=1, artifact_track="candidate"),
        ]
        biased_120 = [
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=0, artifact_track="candidate"),
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=0, artifact_track="candidate"),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=1, artifact_track="recycler-control", engine="recycler"),
        ]
        slot_order_report = suite.validate_records(valid_60 + biased_120)
        self.assertFalse(slot_order_report["valid"])
        self.assertTrue(
            any("physical-hardware-120hz" in err and "counterbalanced" in err.lower() for err in slot_order_report["errors"]),
            slot_order_report["errors"],
        )

        report_60_ok = suite.validate_records(valid_60, expected_refresh_rate_hz=60)
        self.assertTrue(report_60_ok["valid"], report_60_ok["errors"])

        mixed_records = [
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=0, artifact_track="candidate"),
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
        ]
        mixed_expected_60 = suite.validate_records(mixed_records, expected_refresh_rate_hz=60)
        self.assertFalse(mixed_expected_60["valid"])
        self.assertTrue(any("60 Hz" in err for err in mixed_expected_60["errors"]), mixed_expected_60["errors"])

        mixed_expected_120 = suite.validate_records(mixed_records, expected_refresh_rate_hz=120)
        self.assertFalse(mixed_expected_120["valid"])
        self.assertTrue(any("120 Hz" in err for err in mixed_expected_120["errors"]), mixed_expected_120["errors"])

        tagged_mixed = [
            dict(make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=0, artifact_track="candidate"), requestedRefreshRateHz=60, _source="run.jsonl"),
            dict(make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"), requestedRefreshRateHz=60, _source="run.jsonl"),
        ]
        tagged_report = suite.validate_records(tagged_mixed)
        self.assertFalse(tagged_report["valid"])
        self.assertTrue(any("refresh" in err.lower() for err in tagged_report["errors"]), tagged_report["errors"])

        boundary_90_as_60 = suite.validate_records(
            [make_android_record(refresh_rate_hz=90.0)], expected_refresh_rate_hz=60
        )
        self.assertFalse(boundary_90_as_60["valid"])
        boundary_90_as_120 = suite.validate_records(
            [make_android_record(refresh_rate_hz=90.0)], expected_refresh_rate_hz=120
        )
        self.assertTrue(boundary_90_as_120["valid"], boundary_90_as_120["errors"])

        host_with_expected = suite.validate_records([make_host_record()], expected_refresh_rate_hz=60)
        self.assertFalse(host_with_expected["valid"])

        with tempfile.TemporaryDirectory() as tmp, redirect_stdout(io.StringIO()):
            mixed_path = Path(tmp) / "mixed.jsonl"
            mixed_path.write_text(
                "\n".join(json.dumps(row, sort_keys=True) for row in mixed_records) + "\n",
                encoding="utf-8",
            )
            self.assertEqual(suite.main(["validate", "--refresh-rate", "60", str(mixed_path)]), 1)

        with self.assertRaises(ValueError):
            suite.validate_records([], expected_refresh_rate_hz=75)

        bad_host_req = dict(make_host_record(), requestedRefreshRateHz=60)
        self.assertFalse(suite.validate_records([bad_host_req])["valid"])

        bad_android_req = dict(make_android_record(refresh_rate_hz=60.0), requestedRefreshRateHz=90)
        self.assertFalse(suite.validate_records([bad_android_req])["valid"])

        mixed_tagged_sources = [
            dict(make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=0), requestedRefreshRateHz=60, _source="mixed-req.jsonl"),
            dict(make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=1), requestedRefreshRateHz=120, _source="mixed-req.jsonl"),
        ]
        mixed_req_report = suite.validate_records(mixed_tagged_sources)
        self.assertFalse(mixed_req_report["valid"])
        self.assertTrue(
            any("Mixed requestedRefreshRateHz" in err for err in mixed_req_report["errors"]),
            mixed_req_report["errors"],
        )

        invalid_env_summary = suite.analyze_records([{"environment": "bogus"}])
        self.assertFalse(invalid_env_summary["validation"]["valid"])
        self.assertEqual(invalid_env_summary["environments"], {})

    def test_validation_refuses_to_pool_dpad_and_touch_or_unknown_input(self):
        first = make_android_record()
        second = {**first, "iteration": 1}
        self.assertTrue(suite.validate_records([first, second])["valid"])
        for mode in ("dpad", "unknown", None):
            self.assertFalse(suite.validate_records([first, {**second, "inputMode": mode}])["valid"])

    def test_baseline_3_0_0_and_3_1_0_enforce_strict_parity_without_waivers(self):
        self.assertIn("baseline-3.0.0", suite.ARTIFACT_TRACKS)
        self.assertEqual(suite.BASELINE_TRACKS, ("baseline-2.4.0", "baseline-3.0.0", "baseline-3.1.0"))

        strict_failures = (
            (
                "geometryParity",
                make_host_record(
                    artifact_track="baseline-3.0.0",
                    layout_direction="rtl",
                    geometry_parity=False,
                    capabilities={"logicalRtlSupported": False},
                ),
            ),
            (
                "focusParity",
                make_host_record(
                    workload="resize-lane-boundary",
                    artifact_track="baseline-3.0.0",
                    focus_parity=False,
                    capabilities={
                        "adaptiveLanesSupported": False,
                        "focusPreservedAcrossResize": False,
                    },
                ),
            ),
            (
                "accessibilityParity",
                make_host_record(artifact_track="baseline-3.0.0", accessibility_parity=False),
            ),
            (
                "settled",
                make_host_record(artifact_track="baseline-3.0.0", settled=False),
            ),
        )
        for field, bad_record in strict_failures:
            with self.subTest(field=field):
                report = suite.validate_records([bad_record])
                self.assertFalse(report["valid"], f"Expected baseline-3.0.0 to reject {field}=False")
                self.assertEqual(report["warnings"], [])
                self.assertTrue(any(field in err for err in report["errors"]), report["errors"])

        clean_310 = make_host_record(artifact_track="baseline-3.1.0")
        self.assertTrue(suite.validate_records([clean_310])["valid"])
        for field in ("geometryParity", "focusParity", "accessibilityParity", "settled"):
            self.assertFalse(suite.validate_records([{**clean_310, field: False}])["valid"], field)


if __name__ == "__main__":
    unittest.main()
