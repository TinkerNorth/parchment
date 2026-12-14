#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for the expanded Parchment release benchmark runner and analyzer."""

import json
from pathlib import Path
import sys
import tempfile
import unittest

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
        self.assertEqual(summary["hardwareSlots"]["physical-hardware-60hz"]["status"], "CAPTURED")
        slot_120 = summary["hardwareSlots"]["physical-hardware-120hz"]
        self.assertEqual(slot_120["status"], "CAPTURED")
        self.assertIn("Pixel 8", slot_120["details"])
        self.assertIn("Pixel 9 Pro", slot_120["details"])
        self.assertIn("LIGHT", slot_120["details"])
        markdown = suite.render_markdown(summary)
        self.assertNotIn("N/A (host-jvm)", markdown)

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


if __name__ == "__main__":
    unittest.main()
