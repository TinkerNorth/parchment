#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for the expanded Parchment release benchmark runner and analyzer."""

from contextlib import redirect_stderr
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import suite  # noqa: E402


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
):
    record = make_host_record(
        workload=workload,
        artifact_track=artifact_track,
        engine=engine,
        run_kind=run_kind,
        iteration=iteration,
        order_index=order_index,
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


class DispersionTests(unittest.TestCase):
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


class ValidationTests(unittest.TestCase):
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

        with tempfile.TemporaryDirectory() as tmp:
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


class AnalysisAndMarkdownTests(unittest.TestCase):
    def test_analysis_separates_environments_cold_vs_warm_and_paired_recycler_controls(self):
        cand_records = [
            make_host_record(run_kind="cold", iteration=0, order_index=0, artifact_track="candidate", binds=10),
            make_host_record(run_kind="cold", iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=12),
            make_host_record(run_kind="cold", iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=12),
            make_host_record(run_kind="cold", iteration=1, order_index=1, artifact_track="candidate", binds=10),
            make_host_record(run_kind="warm", iteration=0, order_index=0, artifact_track="candidate", binds=4),
            make_host_record(run_kind="warm", iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(run_kind="warm", iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(run_kind="warm", iteration=1, order_index=1, artifact_track="candidate", binds=4),
        ]
        base_records = [
            make_host_record(run_kind="warm", iteration=0, order_index=0, artifact_track="baseline-2.4.0", binds=7),
            make_host_record(run_kind="warm", iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(run_kind="warm", iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(run_kind="warm", iteration=1, order_index=1, artifact_track="baseline-2.4.0", binds=7),
        ]
        for r in cand_records:
            r["_source"] = "host-jvm-candidate-and-recycler.jsonl"
        for r in base_records:
            r["_source"] = "host-jvm-baseline-2.4.0.jsonl"

        summary = suite.analyze_records(cand_records + base_records)
        self.assertTrue(summary["validation"]["valid"], summary["validation"]["errors"])
        self.assertEqual(summary["hardwareSlots"]["physical-hardware-60hz"]["status"], "PENDING")
        self.assertEqual(summary["hardwareSlots"]["physical-hardware-120hz"]["status"], "PENDING")
        warm_tracks = summary["environments"]["host-jvm"]["warm"][("drag-reversal", "fixed", "ltr", 1.0)]
        self.assertEqual(warm_tracks["candidate"]["samples"], 2)
        self.assertEqual(warm_tracks["baseline-2.4.0"]["samples"], 2)
        self.assertEqual(warm_tracks["recycler-control (candidate pair)"]["samples"], 2)
        self.assertEqual(warm_tracks["recycler-control (baseline-2.4.0 pair)"]["samples"], 2)

        markdown = suite.render_markdown(summary)
        self.assertIn("host-jvm (Robolectric)", markdown)
        self.assertIn("PENDING", markdown)
        self.assertIn("recycler-control (candidate pair)", markdown)
        self.assertIn("recycler-control (baseline-2.4.0 pair)", markdown)
        self.assertIn("N/A (host-jvm)", markdown)

    def test_physical_hardware_slots_aggregate_distinct_devices_and_thermals(self):
        records = [
            make_android_record(refresh_rate_hz=60.0, device_model="Pixel 6a", thermal_status="NONE", iteration=0, order_index=0),
            make_android_record(refresh_rate_hz=120.0, device_model="Pixel 8", thermal_status="NONE", iteration=0, order_index=0),
            make_android_record(refresh_rate_hz=120.0, device_model="Pixel 9 Pro", thermal_status="LIGHT", iteration=1, order_index=0),
        ]
        summary = suite.analyze_records(records)
        self.assertTrue(summary["validation"]["valid"], summary["validation"]["errors"])
        self.assertEqual(summary["hardwareSlots"]["physical-hardware-60hz"]["status"], "CAPTURED")
        slot_120 = summary["hardwareSlots"]["physical-hardware-120hz"]
        self.assertEqual(slot_120["status"], "CAPTURED")
        self.assertIn("Pixel 8", slot_120["details"])
        self.assertIn("Pixel 9 Pro", slot_120["details"])
        self.assertIn("LIGHT", slot_120["details"])
        self.assertIn("physical-hardware-60hz", summary["environments"])
        self.assertIn("physical-hardware-120hz", summary["environments"])
        self.assertNotIn("physical-hardware", summary["environments"])
        markdown = suite.render_markdown(summary)
        self.assertIn("## Environment: physical-hardware (60 Hz)", markdown)
        self.assertIn("## Environment: physical-hardware (120 Hz)", markdown)
        self.assertNotIn("N/A (host-jvm)", markdown)

    def test_analysis_separates_all_five_hardware_slots_and_scopes_recycler_labels_per_slot(self):
        host_cand = [
            make_host_record(iteration=0, order_index=0, artifact_track="candidate", binds=4),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=1, artifact_track="candidate", binds=4),
        ]
        for row in host_cand:
            row["_source"] = "host-jvm-candidate-and-recycler.jsonl"

        host_base = [
            make_host_record(iteration=0, order_index=0, artifact_track="baseline-2.4.0", binds=8),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=1, artifact_track="baseline-2.4.0", binds=8),
        ]
        for row in host_base:
            row["_source"] = "host-jvm-baseline-2.4.0.jsonl"

        emu_ci = [
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=0.0,
                motion_mode="ci-deterministic",
                iteration=0,
                order_index=0,
                artifact_track="candidate",
                p50_ms=7.0,
            ),
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=0.0,
                motion_mode="ci-deterministic",
                iteration=0,
                order_index=1,
                artifact_track="recycler-control",
                engine="recycler",
                p50_ms=8.0,
            ),
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=0.0,
                motion_mode="ci-deterministic",
                iteration=1,
                order_index=0,
                artifact_track="recycler-control",
                engine="recycler",
                p50_ms=8.0,
            ),
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=0.0,
                motion_mode="ci-deterministic",
                iteration=1,
                order_index=1,
                artifact_track="candidate",
                p50_ms=7.0,
            ),
        ]
        for row in emu_ci:
            row["_source"] = "emulator-ci-deterministic.jsonl"

        emu_real = [
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=1.0,
                motion_mode="real-motion",
                iteration=0,
                order_index=0,
                artifact_track="candidate",
                p50_ms=11.0,
            ),
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=1.0,
                motion_mode="real-motion",
                iteration=0,
                order_index=1,
                artifact_track="recycler-control",
                engine="recycler",
                p50_ms=12.0,
            ),
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=1.0,
                motion_mode="real-motion",
                iteration=1,
                order_index=0,
                artifact_track="recycler-control",
                engine="recycler",
                p50_ms=12.0,
            ),
            make_android_record(
                environment="emulator",
                device_model="sdk_gphone64_arm64",
                refresh_rate_hz=60.0,
                animation_scale=1.0,
                motion_mode="real-motion",
                iteration=1,
                order_index=1,
                artifact_track="candidate",
                p50_ms=11.0,
            ),
        ]
        for row in emu_real:
            row["_source"] = "emulator-real-motion.jsonl"

        phys_60 = [
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=0, artifact_track="candidate", p50_ms=3.2, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=1, artifact_track="baseline-2.4.0", p50_ms=4.4, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=2, artifact_track="recycler-control", engine="recycler", p50_ms=4.0, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=0, artifact_track="baseline-2.4.0", p50_ms=4.4, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=1, artifact_track="recycler-control", engine="recycler", p50_ms=4.0, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=2, artifact_track="candidate", p50_ms=3.2, overrun_count=0),
        ]
        for row in phys_60:
            row["_source"] = "physical-60hz.jsonl"

        phys_120 = [
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=0, artifact_track="candidate", p50_ms=5.5, overrun_count=2),
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=1, artifact_track="baseline-2.4.0", p50_ms=6.7, overrun_count=4),
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=2, artifact_track="recycler-control", engine="recycler", p50_ms=6.1, overrun_count=3),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=0, artifact_track="baseline-2.4.0", p50_ms=6.7, overrun_count=4),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=1, artifact_track="recycler-control", engine="recycler", p50_ms=6.1, overrun_count=3),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=2, artifact_track="candidate", p50_ms=5.5, overrun_count=2),
        ]
        for row in phys_120:
            row["_source"] = "physical-120hz.jsonl"

        summary = suite.analyze_records(
            host_cand + host_base + emu_ci + emu_real + phys_60 + phys_120
        )
        self.assertTrue(summary["validation"]["valid"], summary["validation"]["errors"])

        expected_slots = [
            "host-jvm",
            "emulator-ci-deterministic",
            "emulator-real-motion",
            "physical-hardware-60hz",
            "physical-hardware-120hz",
        ]
        self.assertEqual(list(summary["environments"].keys()), expected_slots)
        self.assertEqual(list(summary["environmentMetadata"].keys()), expected_slots)

        scenario = ("drag-reversal", "fixed", "ltr", 1.0)
        self.assertEqual(
            set(summary["environments"]["host-jvm"]["warm"][scenario].keys()),
            {
                "candidate",
                "baseline-2.4.0",
                "recycler-control (candidate pair)",
                "recycler-control (baseline-2.4.0 pair)",
            },
        )
        self.assertEqual(
            set(summary["environments"]["emulator-ci-deterministic"]["warm"][scenario].keys()),
            {"candidate", "recycler-control"},
        )
        self.assertEqual(
            set(summary["environments"]["emulator-real-motion"]["warm"][scenario].keys()),
            {"candidate", "recycler-control"},
        )
        self.assertEqual(
            set(summary["environments"]["physical-hardware-60hz"]["warm"][scenario].keys()),
            {"candidate", "baseline-2.4.0", "recycler-control"},
        )
        self.assertEqual(
            set(summary["environments"]["physical-hardware-120hz"]["warm"][scenario].keys()),
            {"candidate", "baseline-2.4.0", "recycler-control"},
        )
        self.assertEqual(
            summary["environments"]["physical-hardware-60hz"]["warm"][scenario]["candidate"]["p50Ms"]["median"],
            3.2,
        )
        self.assertEqual(
            summary["environments"]["physical-hardware-120hz"]["warm"][scenario]["candidate"]["p50Ms"]["median"],
            5.5,
        )
        self.assertEqual(
            summary["environments"]["physical-hardware-60hz"]["warm"][scenario]["candidate"]["overrunCount"]["median"],
            0.0,
        )
        self.assertEqual(
            summary["environments"]["physical-hardware-120hz"]["warm"][scenario]["candidate"]["overrunCount"]["median"],
            2.0,
        )

        markdown = suite.render_markdown(summary)
        for heading in (
            "## Environment: host-jvm (Robolectric)",
            "## Environment: emulator (CI deterministic, animationScale=0.0)",
            "## Environment: emulator (real-motion, animationScale=1.0)",
            "## Environment: physical-hardware (60 Hz)",
            "## Environment: physical-hardware (120 Hz)",
        ):
            self.assertIn(heading, markdown)
        self.assertNotIn("physical-60hz.jsonl", markdown)
        self.assertNotIn("physical-120hz.jsonl", markdown)
        self.assertNotIn("emulator-ci-deterministic.jsonl", markdown)
        self.assertNotIn("emulator-real-motion.jsonl", markdown)

        serialized = suite.serialize_summary_json(summary)
        self.assertEqual(list(serialized["environments"].keys()), expected_slots)
        self.assertEqual(list(serialized["environmentMetadata"].keys()), expected_slots)
        self.assertIn("drag-reversal|fixed|ltr|1.0", serialized["environments"]["physical-hardware-60hz"]["warm"])
        self.assertIn("drag-reversal|fixed|ltr|1.0", serialized["environments"]["physical-hardware-120hz"]["warm"])
        json.dumps(serialized)

    def test_analysis_supports_paired_two_file_physical_captures_per_slot(self):
        def paired_records(hz, track, source_name):
            rows = [
                make_android_record(refresh_rate_hz=hz, iteration=0, order_index=0, artifact_track=track),
                make_android_record(refresh_rate_hz=hz, iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
                make_android_record(refresh_rate_hz=hz, iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler"),
                make_android_record(refresh_rate_hz=hz, iteration=1, order_index=1, artifact_track=track),
            ]
            for row in rows:
                row["_source"] = source_name
            return rows

        all_rows = (
            paired_records(60.0, "candidate", "physical-60hz-candidate-and-recycler.jsonl")
            + paired_records(60.0, "baseline-2.4.0", "physical-60hz-baseline-2.4.0.jsonl")
            + paired_records(120.0, "candidate", "physical-120hz-candidate-and-recycler.jsonl")
            + paired_records(120.0, "baseline-2.4.0", "physical-120hz-baseline-2.4.0.jsonl")
        )
        summary = suite.analyze_records(all_rows)
        self.assertTrue(summary["validation"]["valid"], summary["validation"]["errors"])
        scenario = ("drag-reversal", "fixed", "ltr", 1.0)
        expected_tracks = {
            "candidate",
            "baseline-2.4.0",
            "recycler-control (candidate pair)",
            "recycler-control (baseline-2.4.0 pair)",
        }
        self.assertEqual(set(summary["environments"]["physical-hardware-60hz"]["warm"][scenario].keys()), expected_tracks)
        self.assertEqual(set(summary["environments"]["physical-hardware-120hz"]["warm"][scenario].keys()), expected_tracks)
        markdown = suite.render_markdown(summary)
        self.assertNotIn(".jsonl", markdown)

    def test_cli_validate_and_analyze_round_trip(self):
        records = [
            make_host_record(iteration=0, order_index=0, artifact_track="candidate"),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler"),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler"),
            make_host_record(iteration=1, order_index=1, artifact_track="candidate"),
        ]
        with tempfile.TemporaryDirectory() as tmp:
            jsonl_path = Path(tmp) / "sample.jsonl"
            md_path = Path(tmp) / "summary.md"
            json_path = Path(tmp) / "summary.json"
            jsonl_path.write_text(
                "\n".join(json.dumps(row, sort_keys=True) for row in records) + "\n",
                encoding="utf-8",
            )
            self.assertEqual(suite.main(["validate", str(jsonl_path)]), 0)
            self.assertEqual(
                suite.main(
                    [
                        "analyze",
                        str(jsonl_path),
                        "--markdown-out",
                        str(md_path),
                        "--json-out",
                        str(json_path),
                        "--strict",
                    ]
                ),
                0,
            )
            self.assertTrue(md_path.is_file())
            self.assertTrue(json_path.is_file())
            self.assertIn("drag-reversal", md_path.read_text(encoding="utf-8"))


class RunnerAndPlanTests(unittest.TestCase):
    def test_execution_plan_alternates_order_and_supports_custom_axes(self):
        axes = suite.resolve_axes(
            content_profiles=["fixed", "variable-text"],
            layout_directions=["ltr", "rtl"],
            font_scales=[1.0, 1.5],
            include_default_axes=False,
        )
        self.assertEqual(len(axes), 8)
        plan = suite.build_execution_plan(
            tracks=["candidate", "baseline-2.4.0", "recycler-control"],
            workloads=["drag-reversal"],
            iterations=3,
            run_kinds=("warm",),
            axes=[axes[0]],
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

    def test_animation_scale_context_restores_on_partial_write_failure(self):
        commands = []

        class FlakyDevice:
            def run(self, *args, timeout=90):
                commands.append(args)
                if args[:3] == ("shell", "settings", "get"):
                    return "0.5"
                if args == ("shell", "settings", "put", "global", "transition_animation_scale", "1.0"):
                    raise RuntimeError("transient adb failure")
                return ""

        with self.assertRaises(RuntimeError):
            with suite.configured_animation_scale(FlakyDevice(), "real-motion"):
                pass

        restored = [
            cmd
            for cmd in commands
            if cmd[:4] == ("shell", "settings", "put", "global") and cmd[-1] == "0.5"
        ]
        self.assertTrue(
            any(cmd[4] == "window_animation_scale" for cmd in restored),
            f"Expected window_animation_scale to be restored after partial failure, got {commands}",
        )

    def test_parser_exposes_axis_flags_on_plan_and_run_android(self):
        parser = suite.build_parser()
        plan_args = parser.parse_args(
            [
                "plan",
                "--workload",
                "drag-reversal",
                "--content-profile",
                "variable-text",
                "--layout-direction",
                "rtl",
                "--font-scale",
                "1.5",
            ]
        )
        self.assertEqual(plan_args.content_profile, ["variable-text"])
        self.assertEqual(plan_args.layout_direction, ["rtl"])
        self.assertEqual(plan_args.font_scale, [1.5])

        run_args = parser.parse_args(
            [
                "run-android",
                "--candidate-apk",
                "/tmp/a.apk",
                "--output",
                "/tmp/out.jsonl",
                "--include-axes",
            ]
        )
        self.assertTrue(run_args.include_axes)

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
            "List of devices attached\n"
            "emulator-5554          device product:sdk_gphone64_arm64 model:sdk_gphone64_arm64\n"
        )
        self.assertEqual(len(devices), 1)
        self.assertTrue(devices[0]["emulator"])

    def test_refresh_rate_context_sets_and_restores_prior_and_null_values(self):
        commands = []

        class MockDevice:
            def run(self, *args, timeout=90):
                commands.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "120.0"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "null"
                return ""

        with suite.configured_refresh_rate(MockDevice(), 60) as desired:
            self.assertEqual(desired, "60.0")
            self.assertIn(("shell", "settings", "put", "system", "peak_refresh_rate", "60.0"), commands)
            self.assertIn(("shell", "settings", "put", "system", "min_refresh_rate", "60.0"), commands)

        self.assertIn(("shell", "settings", "put", "system", "peak_refresh_rate", "120.0"), commands)
        self.assertIn(("shell", "settings", "delete", "system", "min_refresh_rate"), commands)

        noop_commands = []

        class NoopDevice:
            def run(self, *args, timeout=90):
                noop_commands.append(args)
                return ""

        with suite.configured_refresh_rate(NoopDevice(), None) as desired_none:
            self.assertIsNone(desired_none)
        self.assertEqual(noop_commands, [])

        with self.assertRaises(ValueError):
            with suite.configured_refresh_rate(NoopDevice(), 90):
                pass

    def test_refresh_rate_context_restores_on_partial_write_failure(self):
        commands = []

        class FlakyDevice:
            def run(self, *args, timeout=90):
                commands.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "null"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "60.0"
                if args == ("shell", "settings", "put", "system", "min_refresh_rate", "120.0"):
                    raise RuntimeError("transient adb failure")
                return ""

        with self.assertRaises(RuntimeError):
            with suite.configured_refresh_rate(FlakyDevice(), 120):
                pass

        self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), commands)
        self.assertIn(("shell", "settings", "put", "system", "min_refresh_rate", "60.0"), commands)

        first_fail_commands = []

        class FirstPutFailsDevice:
            def run(self, *args, timeout=90):
                first_fail_commands.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return ""
                if args == ("shell", "settings", "put", "system", "peak_refresh_rate", "60.0"):
                    raise RuntimeError("first put failed")
                return ""

        with self.assertRaises(RuntimeError):
            with suite.configured_refresh_rate(FirstPutFailsDevice(), 60):
                pass
        self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), first_fail_commands)
        self.assertFalse(any("min_refresh_rate" in cmd for cmd in first_fail_commands))

    def test_refresh_rate_matches_target_boundaries(self):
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

    def test_ensure_screen_ready_covers_awake_unlocked_dozing_and_locked_states(self):
        class FakeDevice:
            def __init__(
                self,
                power,
                trust,
                policy,
                window="  All tokens:\n  Display #0\n    mInTouchMode=true\n",
                serial="TESTSERIAL",
            ):
                self.power = power
                self.trust = trust
                self.policy = policy
                self.window = window
                self.serial = serial

            def run(self, *args, timeout=90):
                if args == ("shell", "dumpsys", "power"):
                    return self.power
                if args == ("shell", "dumpsys", "trust"):
                    return self.trust
                if args == ("shell", "dumpsys", "window", "policy"):
                    return self.policy
                if args == ("shell", "dumpsys", "window"):
                    return self.window
                raise AssertionError(f"Unexpected command: {args}")

        awake_unlocked = FakeDevice(
            power="Power Manager State:\n  mWakefulness=Awake\n  Display Power: state=ON\n",
            trust=(
                "Trust manager state:\n"
                ' User "Owner" (id=0) (current): trusted=0, trustManaged=0, deviceLocked=0\n'
                ' User "Work" (id=10): trusted=0, trustManaged=0, deviceLocked=1\n'
            ),
            policy=(
                "  KeyguardServiceDelegate\n"
                "    showing=false\n"
                "    occluded=false\n"
                "  StatusBar\n"
                "    showing=true\n"
            ),
        )
        suite.ensure_screen_ready(awake_unlocked)

        dozing = FakeDevice(
            power="Power Manager State:\n  mWakefulness=Dozing\n",
            trust=' User "Owner" (id=0): deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
        )
        with self.assertRaises(RuntimeError) as dozing_ctx:
            suite.ensure_screen_ready(dozing)
        self.assertIn("Dozing", str(dozing_ctx.exception))
        self.assertIn("unlock", str(dozing_ctx.exception).lower())

        asleep = FakeDevice(
            power="Power Manager State:\n  mWakefulness=Asleep\n",
            trust=' User "Owner" (id=0): deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
        )
        with self.assertRaises(RuntimeError) as asleep_ctx:
            suite.ensure_screen_ready(asleep)
        self.assertIn("Asleep", str(asleep_ctx.exception))

        locked_trust = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0) (current): trusted=0, deviceLocked=1\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
        )
        with self.assertRaises(RuntimeError) as locked_trust_ctx:
            suite.ensure_screen_ready(locked_trust)
        self.assertIn("deviceLocked=1", str(locked_trust_ctx.exception))

        locked_keyguard = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=true\n    occluded=false\n",
        )
        with self.assertRaises(RuntimeError) as locked_kg_ctx:
            suite.ensure_screen_ready(locked_keyguard)
        self.assertIn("Keyguard", str(locked_kg_ctx.exception))

        non_touch = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window="  All tokens:\n  Display #0\n    mInTouchMode=false\n",
            serial="PIXEL8SERIAL",
        )
        suite.ensure_screen_ready(non_touch, input_mode="dpad")
        with self.assertRaisesRegex(RuntimeError, "mInTouchMode=true"):
            suite.ensure_screen_ready(awake_unlocked, input_mode="dpad")
        with self.assertRaisesRegex(ValueError, "input"):
            suite.ensure_screen_ready(non_touch, input_mode="any")
        with self.assertRaises(RuntimeError) as non_touch_ctx:
            suite.ensure_screen_ready(non_touch)
        self.assertIn("mInTouchMode=false", str(non_touch_ctx.exception))
        self.assertIn("adb -s PIXEL8SERIAL shell input tap 1 1", str(non_touch_ctx.exception))

        unknown_touch = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window="  All tokens:\n  Display #0\n    mCurrentFocus=null\n",
            serial="PIXEL8SERIAL",
        )
        with self.assertRaises(RuntimeError) as unknown_touch_ctx:
            suite.ensure_screen_ready(unknown_touch)
        with self.assertRaisesRegex(RuntimeError, "unknown"):
            suite.ensure_screen_ready(unknown_touch, input_mode="dpad")
        self.assertIn("mInTouchMode=unknown", str(unknown_touch_ctx.exception))
        self.assertIn("adb -s PIXEL8SERIAL shell input tap 1 1", str(unknown_touch_ctx.exception))

        multi_display_pass = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window=(
                "  All tokens:\n"
                "  Display #0\n"
                "    mInTouchMode=true\n"
                "  Display #1\n"
                "    mInTouchMode=false\n"
            ),
        )
        suite.ensure_screen_ready(multi_display_pass)

        multi_display_fail = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window=(
                "  All tokens:\n"
                "  Display #0\n"
                "    mInTouchMode=false\n"
                "  Display #1\n"
                "    mInTouchMode=true\n"
            ),
            serial="PIXEL8SERIAL",
        )
        with self.assertRaises(RuntimeError) as multi_fail_ctx:
            suite.ensure_screen_ready(multi_display_fail)
        self.assertIn("mInTouchMode=false", str(multi_fail_ctx.exception))

        inline_display_zero = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window="  Display #0 mInTouchMode=true\n  Display #1 mInTouchMode=false\n",
        )
        suite.ensure_screen_ready(inline_display_zero)

        legacy_flat_window = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window="WINDOW MANAGER POLICY STATE:\n  mInTouchMode=true\n",
        )
        suite.ensure_screen_ready(legacy_flat_window)

        secondary_only_indented = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window=(
                "  All tokens:\n"
                "  Display #0\n"
                "    mCurrentFocus=null\n"
                "  Display #1\n"
                "    mInTouchMode=true\n"
            ),
            serial="PIXEL8SERIAL",
        )
        with self.assertRaises(RuntimeError) as secondary_indented_ctx:
            suite.ensure_screen_ready(secondary_only_indented)
        self.assertIn("mInTouchMode=unknown", str(secondary_indented_ctx.exception))

        secondary_only_inline = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window="  Display #1 mInTouchMode=true\n",
            serial="PIXEL8SERIAL",
        )
        with self.assertRaises(RuntimeError) as secondary_inline_ctx:
            suite.ensure_screen_ready(secondary_only_inline)
        self.assertIn("mInTouchMode=unknown", str(secondary_inline_ctx.exception))

        display_content_format_fail = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window=(
                "  Display: mDisplayId=1\n"
                "    mInTouchMode=true\n"
                "  Display: mDisplayId=0\n"
                "    mInTouchMode=false\n"
            ),
            serial="PIXEL8SERIAL",
        )
        with self.assertRaises(RuntimeError) as display_content_ctx:
            suite.ensure_screen_ready(display_content_format_fail)
        self.assertIn("mInTouchMode=false", str(display_content_ctx.exception))

        display_content_format_pass = FakeDevice(
            power="  mWakefulness=Awake\n",
            trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
            policy="  KeyguardServiceDelegate\n    showing=false\n",
            window=(
                "  Display: mDisplayId=1\n"
                "    mInTouchMode=false\n"
                "  Display: mDisplayId=0\n"
                "    mInTouchMode=true\n"
            ),
        )
        suite.ensure_screen_ready(display_content_format_pass)

        for raw_serial, expected_arg in (
            (None, "<serial>"),
            ("", "<serial>"),
            ("my device 1", "'my device 1'"),
        ):
            device_with_serial = FakeDevice(
                power="  mWakefulness=Awake\n",
                trust=' User "Owner" (id=0): trusted=0, deviceLocked=0\n',
                policy="  KeyguardServiceDelegate\n    showing=false\n",
                window="  Display #0\n    mInTouchMode=false\n",
                serial=raw_serial,
            )
            with self.assertRaises(RuntimeError) as serial_ctx:
                suite.ensure_screen_ready(device_with_serial)
            self.assertIn(
                f"adb -s {expected_arg} shell input tap 1 1",
                str(serial_ctx.exception),
            )

    def test_settings_context_disconnect_preserves_root_error_and_logs_all_recovery_commands(self):
        attempts = []

        class DisconnectDevice:
            def __init__(self):
                self.serial = "PIXEL8SERIAL"
                self.command = ["adb", "-s", self.serial]
                self.disconnected = False

            def run(self, *args, timeout=90):
                attempts.append(args)
                if args == ("shell", "settings", "get", "global", "window_animation_scale"):
                    return "1.0"
                if args == ("shell", "settings", "get", "global", "transition_animation_scale"):
                    return "0.5"
                if args == ("shell", "settings", "get", "global", "animator_duration_scale"):
                    return "null"
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "120.0"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "null"
                if self.disconnected:
                    raise subprocess.CalledProcessError(
                        1, self.command + list(args), stderr="error: device 'PIXEL8SERIAL' not found"
                    )
                return ""

        device = DisconnectDevice()
        stderr = io.StringIO()
        with redirect_stderr(stderr):
            with self.assertRaises(RuntimeError) as root_ctx:
                with suite.configured_animation_scale(
                    device, "ci-deterministic"
                ), suite.configured_refresh_rate(device, 60):
                    device.disconnected = True
                    raise RuntimeError("root failure")

        self.assertEqual(str(root_ctx.exception), "root failure")
        expected_restores = [
            ("shell", "settings", "put", "system", "peak_refresh_rate", "120.0"),
            ("shell", "settings", "delete", "system", "min_refresh_rate"),
            ("shell", "settings", "put", "global", "window_animation_scale", "1.0"),
            ("shell", "settings", "put", "global", "transition_animation_scale", "0.5"),
            ("shell", "settings", "delete", "global", "animator_duration_scale"),
        ]
        for expected in expected_restores:
            self.assertIn(expected, attempts)
            expected_cmd = "adb -s PIXEL8SERIAL " + " ".join(expected)
            self.assertIn(expected_cmd, stderr.getvalue())

    def test_settings_context_clean_body_cleanup_failure_attempts_all_and_is_not_masked(self):
        attempts = []
        inner_failure = subprocess.CalledProcessError(
            1,
            ["adb", "-s", "PIXEL8SERIAL", "shell", "settings", "put", "system", "peak_refresh_rate", "120.0"],
            stderr="error: device offline",
        )

        class PartialDisconnectDevice:
            def __init__(self):
                self.serial = "PIXEL8SERIAL"
                self.command = ["adb", "-s", self.serial]
                self.in_cleanup = False

            def run(self, *args, timeout=90):
                attempts.append(args)
                if args == ("shell", "settings", "get", "global", "window_animation_scale"):
                    return "1.0"
                if args == ("shell", "settings", "get", "global", "transition_animation_scale"):
                    return "1.0"
                if args == ("shell", "settings", "get", "global", "animator_duration_scale"):
                    return "null"
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "120.0"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "null"
                if self.in_cleanup and args == (
                    "shell",
                    "settings",
                    "put",
                    "system",
                    "peak_refresh_rate",
                    "120.0",
                ):
                    raise inner_failure
                if self.in_cleanup and args == (
                    "shell",
                    "settings",
                    "put",
                    "global",
                    "transition_animation_scale",
                    "1.0",
                ):
                    raise subprocess.CalledProcessError(
                        1, self.command + list(args), stderr="outer cleanup failed"
                    )
                return ""

        device = PartialDisconnectDevice()
        stderr = io.StringIO()
        with redirect_stderr(stderr):
            with self.assertRaises(subprocess.CalledProcessError) as cleanup_ctx:
                with suite.configured_animation_scale(
                    device, "ci-deterministic"
                ), suite.configured_refresh_rate(device, 60):
                    device.in_cleanup = True

        self.assertIs(cleanup_ctx.exception, inner_failure)
        self.assertIn(("shell", "settings", "delete", "system", "min_refresh_rate"), attempts)
        self.assertIn(("shell", "settings", "put", "global", "window_animation_scale", "1.0"), attempts)
        self.assertIn(("shell", "settings", "delete", "global", "animator_duration_scale"), attempts)
        err_text = stderr.getvalue()
        self.assertIn(
            "adb -s PIXEL8SERIAL shell settings put system peak_refresh_rate 120.0", err_text
        )
        self.assertIn(
            "adb -s PIXEL8SERIAL shell settings put global transition_animation_scale 1.0", err_text
        )

    def test_settings_context_keyboard_interrupt_is_never_masked_by_cleanup_disconnect(self):
        attempts = []

        class DisconnectOnInterruptDevice:
            def __init__(self):
                self.serial = "PIXEL8SERIAL"
                self.command = ["adb", "-s", self.serial]
                self.disconnected = False

            def run(self, *args, timeout=90):
                attempts.append(args)
                if args[:4] == ("shell", "settings", "get", "global"):
                    return "1.0"
                if args[:4] == ("shell", "settings", "get", "system"):
                    return "null"
                if self.disconnected:
                    raise subprocess.CalledProcessError(
                        1, self.command + list(args), stderr="error: device not found"
                    )
                return ""

        device = DisconnectOnInterruptDevice()
        stderr = io.StringIO()
        with redirect_stderr(stderr):
            with self.assertRaises(KeyboardInterrupt):
                with suite.configured_animation_scale(
                    device, "ci-deterministic"
                ), suite.configured_refresh_rate(device, 120):
                    device.disconnected = True
                    raise KeyboardInterrupt()

        err_text = stderr.getvalue()
        self.assertIn("adb -s PIXEL8SERIAL shell settings delete system peak_refresh_rate", err_text)
        self.assertIn("adb -s PIXEL8SERIAL shell settings delete system min_refresh_rate", err_text)
        self.assertIn(
            "adb -s PIXEL8SERIAL shell settings put global window_animation_scale 1.0", err_text
        )
        self.assertIn(
            "adb -s PIXEL8SERIAL shell settings put global transition_animation_scale 1.0", err_text
        )
        self.assertIn(
            "adb -s PIXEL8SERIAL shell settings put global animator_duration_scale 1.0", err_text
        )
        self.assertIn(("shell", "settings", "delete", "system", "min_refresh_rate"), attempts)
        self.assertIn(("shell", "settings", "put", "global", "animator_duration_scale", "1.0"), attempts)

    def test_settings_context_setup_failure_plus_cleanup_disconnect_preserves_setup_error(self):
        attempts = []

        class SerialOnlyDisconnectDevice:
            def __init__(self):
                self.serial = "SERIAL ONLY"

            def run(self, *args, timeout=90):
                attempts.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "120.0"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "null"
                if args == ("shell", "settings", "put", "system", "min_refresh_rate", "60.0"):
                    raise RuntimeError("setup put failed")
                if args in (
                    ("shell", "settings", "put", "system", "peak_refresh_rate", "120.0"),
                    ("shell", "settings", "delete", "system", "min_refresh_rate"),
                ):
                    raise subprocess.CalledProcessError(
                        1, ["adb", "-s", self.serial, *args], stderr="device offline"
                    )
                return ""

        stderr = io.StringIO()
        with redirect_stderr(stderr):
            with self.assertRaises(RuntimeError) as setup_ctx:
                with suite.configured_refresh_rate(SerialOnlyDisconnectDevice(), 60):
                    pass

        self.assertEqual(str(setup_ctx.exception), "setup put failed")
        self.assertIn(("shell", "settings", "put", "system", "peak_refresh_rate", "120.0"), attempts)
        self.assertIn(("shell", "settings", "delete", "system", "min_refresh_rate"), attempts)
        err_text = stderr.getvalue()
        self.assertIn(
            "adb -s 'SERIAL ONLY' shell settings put system peak_refresh_rate 120.0", err_text
        )
        self.assertIn(
            "adb -s 'SERIAL ONLY' shell settings delete system min_refresh_rate", err_text
        )

    def test_resolve_android_tracks_and_parser_support_baseline_only_and_refresh_rate(self):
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
        with self.assertRaises(ValueError):
            suite.resolve_android_tracks()

        parser = suite.build_parser()
        base_only = parser.parse_args(
            [
                "run-android",
                "--baseline-apk",
                "/tmp/base.apk",
                "--refresh-rate",
                "60",
                "--output",
                "/tmp/out.jsonl",
            ]
        )
        self.assertIsNone(base_only.candidate_apk)
        self.assertEqual(base_only.baseline_apk, base)
        self.assertEqual(base_only.refresh_rate, 60)

        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "missing-apk.jsonl"
            rc = suite.main(["run-android", "--output", str(out_path)])
            self.assertEqual(rc, 2)
            self.assertFalse(out_path.exists())

    def test_run_android_baseline_only_installs_once_validates_refresh_rate_and_track(self):
        with tempfile.TemporaryDirectory() as tmp:
            base_apk = Path(tmp) / "baseline.apk"
            base_apk.write_bytes(b"fake-baseline-apk")
            out_path = Path(tmp) / "physical-60hz-baseline.jsonl"

            commands = []

            class FakeAdbDevice:
                def __init__(self, serial):
                    self.serial = serial
                    self.command = ["adb", "-s", serial]

                def run(self, *args, timeout=90):
                    commands.append(args)
                    if args == ("shell", "getprop", "ro.kernel.qemu"):
                        return "0"
                    if args == ("shell", "getprop", "ro.product.model"):
                        return "Pixel 8"
                    if args == ("shell", "getprop", "ro.build.fingerprint"):
                        return "google/shiba/shiba:15/AP4A/123:user/release-keys"
                    if args == ("shell", "dumpsys", "power"):
                        return "  mWakefulness=Awake"
                    if args == ("shell", "dumpsys", "trust"):
                        return ' User "Owner" (id=0): deviceLocked=0'
                    if args == ("shell", "dumpsys", "window", "policy"):
                        return "  KeyguardServiceDelegate\n    showing=false"
                    if args == ("shell", "dumpsys", "window"):
                        return "  All tokens:\n  Display #0\n    mInTouchMode=true\n"
                    if args[:4] == ("shell", "settings", "get", "global"):
                        return "1.0"
                    if args[:4] == ("shell", "settings", "get", "system"):
                        return "null"
                    return ""

            def fake_trial(device, step, *, motion_mode, timeout=45):
                return make_android_record(
                    environment="physical-hardware",
                    device_model="Pixel 8",
                    refresh_rate_hz=60.0,
                    animation_scale=1.0,
                    motion_mode=motion_mode,
                    workload=step["workload"],
                    artifact_track=step["track"],
                    engine="recycler" if step["track"] == "recycler-control" else "parchment",
                    run_kind=step["runKind"],
                    iteration=step["iteration"],
                    order_index=step["orderIndex"],
                )

            with mock.patch.object(suite, "AdbDevice", FakeAdbDevice), mock.patch.object(
                suite, "_run_android_trial", side_effect=fake_trial
            ):
                rc = suite.main(
                    [
                        "run-android",
                        "--serial",
                        "PIXEL8SERIAL",
                        "--baseline-apk",
                        str(base_apk),
                        "--refresh-rate",
                        "60",
                        "--workload",
                        "drag-reversal",
                        "--run-kind",
                        "warm",
                        "--iterations",
                        "2",
                        "--output",
                        str(out_path),
                    ]
                )
            self.assertEqual(rc, 0)

            installs = [cmd for cmd in commands if cmd[:2] == ("install", "-r")]
            compiles = [cmd for cmd in commands if cmd[:4] == ("shell", "cmd", "package", "compile")]
            self.assertEqual(len(installs), 1)
            self.assertEqual(len(compiles), 1)
            self.assertIn(("shell", "settings", "put", "system", "peak_refresh_rate", "60.0"), commands)
            self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), commands)

            rows = suite.load_jsonl([out_path])
            self.assertEqual(len(rows), 4)
            self.assertEqual([r["artifactTrack"] for r in rows], ["baseline-2.4.0", "recycler-control", "recycler-control", "baseline-2.4.0"])
            self.assertTrue(all(r["requestedRefreshRateHz"] == 60 for r in rows))
            report = suite.validate_records(rows, expected_refresh_rate_hz=60)
            self.assertTrue(report["valid"], report["errors"])

            # Verify immediate failure if refresh rate does not lock to requested band
            bad_rate_out = Path(tmp) / "bad-rate.jsonl"
            commands.clear()

            def wrong_rate_trial(device, step, *, motion_mode, timeout=45):
                row = fake_trial(device, step, motion_mode=motion_mode, timeout=timeout)
                row["refreshRateHz"] = 120.0
                return row

            with mock.patch.object(suite, "AdbDevice", FakeAdbDevice), mock.patch.object(
                suite, "_run_android_trial", side_effect=wrong_rate_trial
            ):
                with self.assertRaises(RuntimeError) as rate_err:
                    suite.main(
                        [
                            "run-android",
                            "--serial",
                            "PIXEL8SERIAL",
                            "--baseline-apk",
                            str(base_apk),
                            "--refresh-rate",
                            "60",
                            "--workload",
                            "drag-reversal",
                            "--run-kind",
                            "warm",
                            "--iterations",
                            "1",
                            "--output",
                            str(bad_rate_out),
                        ]
                    )
            self.assertIn("60 Hz", str(rate_err.exception))
            self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), commands)

            # Verify immediate failure if APK emits mismatched artifactTrack
            bad_track_out = Path(tmp) / "bad-track.jsonl"

            def wrong_track_trial(device, step, *, motion_mode, timeout=45):
                row = fake_trial(device, step, motion_mode=motion_mode, timeout=timeout)
                row["artifactTrack"] = "candidate"
                return row

            with mock.patch.object(suite, "AdbDevice", FakeAdbDevice), mock.patch.object(
                suite, "_run_android_trial", side_effect=wrong_track_trial
            ):
                with self.assertRaises(RuntimeError) as track_err:
                    suite.main(
                        [
                            "run-android",
                            "--serial",
                            "PIXEL8SERIAL",
                            "--baseline-apk",
                            str(base_apk),
                            "--refresh-rate",
                            "60",
                            "--workload",
                            "drag-reversal",
                            "--run-kind",
                            "warm",
                            "--iterations",
                            "1",
                            "--output",
                            str(bad_track_out),
                        ]
                    )
            self.assertIn("artifactTrack", str(track_err.exception))

            # Verify ensure_screen_ready fails BEFORE modifying settings or creating output
            locked_out = Path(tmp) / "locked-device.jsonl"
            locked_commands = []

            class LockedAdbDevice(FakeAdbDevice):
                def run(self, *args, timeout=90):
                    locked_commands.append(args)
                    if args == ("shell", "dumpsys", "power"):
                        return "  mWakefulness=Dozing"
                    return super().run(*args, timeout=timeout)

            with mock.patch.object(suite, "AdbDevice", LockedAdbDevice):
                with self.assertRaises(RuntimeError) as locked_err:
                    suite.main(
                        [
                            "run-android",
                            "--serial",
                            "PIXEL8SERIAL",
                            "--baseline-apk",
                            str(base_apk),
                            "--refresh-rate",
                            "60",
                            "--output",
                            str(locked_out),
                        ]
                    )
            self.assertIn("Dozing", str(locked_err.exception))
            self.assertFalse(locked_out.exists())
            self.assertFalse(any(cmd[:3] == ("shell", "settings", "put") for cmd in locked_commands))

            # Verify mInTouchMode=false fails BEFORE modifying settings or creating output
            non_touch_out = Path(tmp) / "non-touch-device.jsonl"
            non_touch_commands = []

            class NonTouchAdbDevice(FakeAdbDevice):
                def run(self, *args, timeout=90):
                    non_touch_commands.append(args)
                    if args == ("shell", "dumpsys", "window"):
                        return "  All tokens:\n  Display #0\n    mInTouchMode=false\n"
                    return super().run(*args, timeout=timeout)

            with mock.patch.object(suite, "AdbDevice", NonTouchAdbDevice):
                with self.assertRaises(RuntimeError) as non_touch_err:
                    suite.main(
                        [
                            "run-android",
                            "--serial",
                            "PIXEL8SERIAL",
                            "--baseline-apk",
                            str(base_apk),
                            "--refresh-rate",
                            "60",
                            "--output",
                            str(non_touch_out),
                        ]
                    )
            self.assertIn("mInTouchMode=false", str(non_touch_err.exception))
            self.assertIn("adb -s PIXEL8SERIAL shell input tap 1 1", str(non_touch_err.exception))
            self.assertFalse(non_touch_out.exists())
            self.assertFalse(
                any(cmd[:3] == ("shell", "settings", "put") for cmd in non_touch_commands)
            )

    def test_310_baseline_can_be_selected_without_capability_waivers(self):
        apk = Path("baseline.apk")
        parser = suite.build_parser()
        options = ["run-android", "--output", "raw.jsonl", "--baseline-apk", str(apk)]
        args = parser.parse_args(options + ["--baseline-track", "baseline-3.1.0", "--input-mode", "dpad"])
        self.assertEqual("dpad", args.input_mode)
        self.assertEqual("touch", parser.parse_args(options).input_mode)
        self.assertEqual(
            (["baseline-3.1.0", "recycler-control"], {"baseline-3.1.0": apk, "recycler-control": apk}),
            suite.resolve_android_tracks(baseline_apk=apk, baseline_track=args.baseline_track),
        )
        clean = make_host_record(artifact_track="baseline-3.1.0")
        self.assertTrue(suite.validate_records([clean])["valid"])
        for field in ("geometryParity", "focusParity", "accessibilityParity", "settled"):
            self.assertFalse(suite.validate_records([{**clean, field: False}])["valid"], field)

    def test_allocated_bytes_tables_preserve_zero_and_column_widths(self):
        for factory in (make_host_record, make_android_record):
            for include_axes in (True, False):
                row = factory()
                row["allocatedBytes"] = 0
                summary = suite.analyze_records([row])
                env = next(iter(summary["environments"]))
                lines = []
                scenarios = summary["environments"][env]
                # Extract a single run slice without relying on workload ordering.
                suite._append_scenario_table(lines, env, next(iter(scenarios.values())), include_axes=include_axes)
                cells = [[cell.strip() for cell in line.strip("|").split("|")] for line in lines]
                self.assertIn("allocatedBytes", cells[0])
                self.assertEqual(len(cells[0]), len(cells[1]))
                self.assertEqual(len(cells[0]), len(cells[2]))
                self.assertEqual("0", cells[2][cells[0].index("allocatedBytes")])

    def test_validation_refuses_to_pool_dpad_and_touch_or_unknown_input(self):
        first = make_android_record()
        second = {**first, "iteration": 1}
        self.assertTrue(suite.validate_records([first, second])["valid"])
        for mode in ("dpad", "unknown", None):
            self.assertFalse(suite.validate_records([first, {**second, "inputMode": mode}])["valid"])

    def test_baseline_3_0_0_track_resolution_strict_validation_and_ordering(self):
        self.assertIn("baseline-3.0.0", suite.ARTIFACT_TRACKS)
        self.assertEqual(suite.BASELINE_TRACKS, ("baseline-2.4.0", "baseline-3.0.0", "baseline-3.1.0"))

        cand = Path("/tmp/cand.apk")
        base3 = Path("/tmp/base-3.0.0.apk")
        self.assertEqual(
            suite.resolve_android_tracks(baseline_apk=base3, baseline_track="baseline-3.0.0"),
            (["baseline-3.0.0", "recycler-control"], {"baseline-3.0.0": base3, "recycler-control": base3}),
        )
        self.assertEqual(
            suite.resolve_android_tracks(
                candidate_apk=cand, baseline_apk=base3, baseline_track="baseline-3.0.0"
            ),
            (
                ["candidate", "baseline-3.0.0", "recycler-control"],
                {"candidate": cand, "baseline-3.0.0": base3, "recycler-control": cand},
            ),
        )
        with self.assertRaises(ValueError):
            suite.resolve_android_tracks(baseline_apk=base3, baseline_track="baseline-1.0.0")

        # Strict validation: ZERO capability waivers for baseline-3.0.0 across G/F/A/S.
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
                make_host_record(
                    artifact_track="baseline-3.0.0",
                    accessibility_parity=False,
                ),
            ),
            (
                "settled",
                make_host_record(
                    artifact_track="baseline-3.0.0",
                    settled=False,
                ),
            ),
        )
        for field, bad_record in strict_failures:
            with self.subTest(field=field):
                report = suite.validate_records([bad_record])
                self.assertFalse(report["valid"], f"Expected baseline-3.0.0 to reject {field}=False")
                self.assertEqual(report["warnings"], [])
                self.assertTrue(any(field in err for err in report["errors"]), report["errors"])

        # Ordering priority: candidate, recycler-control, baseline-3.0.0, baseline-2.4.0.
        self.assertEqual(
            suite._ordered_tracks(
                {
                    "baseline-2.4.0": {},
                    "baseline-3.0.0": {},
                    "recycler-control": {},
                    "candidate": {},
                }
            ),
            ["candidate", "recycler-control", "baseline-3.0.0", "baseline-2.4.0"],
        )
        self.assertEqual(
            suite._ordered_tracks(
                {
                    "recycler-control (baseline-2.4.0 pair)": {},
                    "baseline-2.4.0": {},
                    "recycler-control (baseline-3.0.0 pair)": {},
                    "baseline-3.0.0": {},
                    "recycler-control (candidate pair)": {},
                    "candidate": {},
                }
            ),
            [
                "candidate",
                "recycler-control (candidate pair)",
                "baseline-3.0.0",
                "recycler-control (baseline-3.0.0 pair)",
                "baseline-2.4.0",
                "recycler-control (baseline-2.4.0 pair)",
            ],
        )

        # Paired analysis & markdown/JSON serialization with baseline-3.0.0.
        cand_rows = [
            dict(
                make_host_record(iteration=0, order_index=0, artifact_track="candidate", binds=4),
                _source="host-jvm-candidate-and-recycler.jsonl",
            ),
            dict(
                make_host_record(
                    iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6
                ),
                _source="host-jvm-candidate-and-recycler.jsonl",
            ),
            dict(
                make_host_record(
                    iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6
                ),
                _source="host-jvm-candidate-and-recycler.jsonl",
            ),
            dict(
                make_host_record(iteration=1, order_index=1, artifact_track="candidate", binds=4),
                _source="host-jvm-candidate-and-recycler.jsonl",
            ),
        ]
        base3_rows = [
            dict(
                make_host_record(iteration=0, order_index=0, artifact_track="baseline-3.0.0", binds=5),
                _source="host-jvm-baseline-3.0.0.jsonl",
            ),
            dict(
                make_host_record(
                    iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6
                ),
                _source="host-jvm-baseline-3.0.0.jsonl",
            ),
            dict(
                make_host_record(
                    iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6
                ),
                _source="host-jvm-baseline-3.0.0.jsonl",
            ),
            dict(
                make_host_record(iteration=1, order_index=1, artifact_track="baseline-3.0.0", binds=5),
                _source="host-jvm-baseline-3.0.0.jsonl",
            ),
        ]
        summary = suite.analyze_records(cand_rows + base3_rows)
        self.assertTrue(summary["validation"]["valid"], summary["validation"]["errors"])
        self.assertEqual(summary["validation"]["warnings"], [])
        markdown = suite.render_markdown(summary)
        idx_cand = markdown.index("| `drag-reversal` | `candidate` |")
        idx_rc_cand = markdown.index("| `drag-reversal` | `recycler-control (candidate pair)` |")
        idx_b3 = markdown.index("| `drag-reversal` | `baseline-3.0.0` |")
        idx_rc_b3 = markdown.index("| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` |")
        self.assertLess(idx_cand, idx_rc_cand)
        self.assertLess(idx_rc_cand, idx_b3)
        self.assertLess(idx_b3, idx_rc_b3)
        serialized = suite.serialize_summary_json(summary)
        self.assertIn(
            "baseline-3.0.0",
            serialized["environments"]["host-jvm"]["warm"]["drag-reversal|fixed|ltr|1.0"],
        )

    def test_release_axes_plan_matches_export_suite_and_runs_baseline_3_0_0(self):
        plan = suite.build_execution_plan(
            tracks=["baseline-3.0.0", "recycler-control"],
            workloads=list(suite.WORKLOADS),
            iterations=5,
            run_kinds=("cold", "warm"),
            include_release_axes=True,
        )
        # 10 workloads * 2 runKinds * 5 iters * 2 tracks = 200 core + 7 warm axes * 5 * 2 = 70 => 270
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
        unique_axis_scenarios = list(dict.fromkeys(axis_steps))
        self.assertEqual(unique_axis_scenarios, expected_axis_scenarios)
        self.assertEqual(len(axis_steps), 7 * 5 * 2)

        # Filtered workload only appends matching release axis scenarios.
        filtered = suite.build_execution_plan(
            tracks=["candidate", "recycler-control"],
            workloads=["drag-reversal"],
            iterations=2,
            run_kinds=("warm",),
            include_release_axes=True,
        )
        # 1 core warm + 4 drag-reversal warm axes = 5 scenarios * 2 iters * 2 tracks = 20
        self.assertEqual(len(filtered), 20)

        # Reject conflicting --release-axes combinations in plan & run-android.
        self.assertEqual(suite.main(["plan", "--include-axes", "--release-axes"]), 2)
        self.assertEqual(
            suite.main(["plan", "--content-profile", "variable-text", "--release-axes"]),
            2,
        )
        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "conflict.jsonl"
            rc = suite.main(
                [
                    "run-android",
                    "--candidate-apk",
                    "/tmp/a.apk",
                    "--include-axes",
                    "--release-axes",
                    "--output",
                    str(out_path),
                ]
            )
            self.assertEqual(rc, 2)
            self.assertFalse(out_path.exists())

            # End-to-end mock run-android with --baseline-track baseline-3.0.0 --release-axes.
            base3_apk = Path(tmp) / "baseline-3.0.0.apk"
            base3_apk.write_bytes(b"fake-3.0.0-apk")
            run_out = Path(tmp) / "physical-120hz-baseline-3.0.0.jsonl"

            class FakeAdbDevice:
                def __init__(self, serial):
                    self.serial = serial
                    self.command = ["adb", "-s", serial]

                def run(self, *args, timeout=90):
                    if args == ("shell", "getprop", "ro.kernel.qemu"):
                        return "0"
                    if args == ("shell", "getprop", "ro.product.model"):
                        return "Pixel 8"
                    if args == ("shell", "getprop", "ro.build.fingerprint"):
                        return "google/shiba/shiba:17/BP2A/123:user/release-keys"
                    if args == ("shell", "dumpsys", "power"):
                        return "  mWakefulness=Awake"
                    if args == ("shell", "dumpsys", "trust"):
                        return ' User "Owner" (id=0): deviceLocked=0'
                    if args == ("shell", "dumpsys", "window", "policy"):
                        return "  KeyguardServiceDelegate\n    showing=false"
                    if args == ("shell", "dumpsys", "window"):
                        return "  All tokens:\n  Display #0\n    mInTouchMode=true\n"
                    if args[:4] == ("shell", "settings", "get", "global"):
                        return "1.0"
                    if args[:4] == ("shell", "settings", "get", "system"):
                        return "null"
                    return ""

            def fake_trial(device, step, *, motion_mode, timeout=45):
                rec = make_android_record(
                    environment="physical-hardware",
                    device_model="Pixel 8",
                    refresh_rate_hz=120.0,
                    animation_scale=1.0,
                    motion_mode=motion_mode,
                    workload=step["workload"],
                    artifact_track=step["track"],
                    engine="recycler" if step["track"] == "recycler-control" else "parchment",
                    run_kind=step["runKind"],
                    iteration=step["iteration"],
                    order_index=step["orderIndex"],
                )
                rec["contentProfile"] = step["contentProfile"]
                rec["layoutDirection"] = step["layoutDirection"]
                rec["fontScale"] = step["fontScale"]
                return rec

            with mock.patch.object(suite, "AdbDevice", FakeAdbDevice), mock.patch.object(
                suite, "_run_android_trial", side_effect=fake_trial
            ):
                rc = suite.main(
                    [
                        "run-android",
                        "--serial",
                        "PIXEL8SERIAL",
                        "--baseline-apk",
                        str(base3_apk),
                        "--baseline-track",
                        "baseline-3.0.0",
                        "--refresh-rate",
                        "120",
                        "--workload",
                        "paged-release",
                        "--run-kind",
                        "warm",
                        "--release-axes",
                        "--iterations",
                        "2",
                        "--output",
                        str(run_out),
                    ]
                )
            self.assertEqual(rc, 0)
            rows = suite.load_jsonl([run_out])
            # paged-release warm fixed/ltr/1.0 + paged-release warm variable-text/rtl/1.0 = 2 * 2 * 2 = 8
            self.assertEqual(len(rows), 8)
            self.assertEqual({r["artifactTrack"] for r in rows}, {"baseline-3.0.0", "recycler-control"})
            report = suite.validate_records(rows, expected_refresh_rate_hz=120)
            self.assertTrue(report["valid"], report["errors"])
            self.assertEqual(report["warnings"], [])


if __name__ == "__main__":
    unittest.main()
