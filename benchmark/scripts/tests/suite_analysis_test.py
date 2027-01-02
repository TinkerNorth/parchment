#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for suite_analysis and suite CLI validate/analyze/plan commands."""

from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import suite  # noqa: E402
from tests.test_helpers import make_android_record, make_host_record  # noqa: E402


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
        def tag(rows, source):
            for row in rows:
                row["_source"] = source
            return rows

        host_cand = tag([
            make_host_record(iteration=0, order_index=0, artifact_track="candidate", binds=4),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=1, artifact_track="candidate", binds=4),
        ], "host-jvm-candidate-and-recycler.jsonl")
        host_base = tag([
            make_host_record(iteration=0, order_index=0, artifact_track="baseline-2.4.0", binds=8),
            make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6),
            make_host_record(iteration=1, order_index=1, artifact_track="baseline-2.4.0", binds=8),
        ], "host-jvm-baseline-2.4.0.jsonl")
        emu_ci = tag([
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=0.0, motion_mode="ci-deterministic", iteration=0, order_index=0, artifact_track="candidate", p50_ms=7.0),
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=0.0, motion_mode="ci-deterministic", iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", p50_ms=8.0),
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=0.0, motion_mode="ci-deterministic", iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", p50_ms=8.0),
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=0.0, motion_mode="ci-deterministic", iteration=1, order_index=1, artifact_track="candidate", p50_ms=7.0),
        ], "emulator-ci-deterministic.jsonl")
        emu_real = tag([
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=1.0, motion_mode="real-motion", iteration=0, order_index=0, artifact_track="candidate", p50_ms=11.0),
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=1.0, motion_mode="real-motion", iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", p50_ms=12.0),
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=1.0, motion_mode="real-motion", iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", p50_ms=12.0),
            make_android_record(environment="emulator", device_model="sdk_gphone64_arm64", refresh_rate_hz=60.0, animation_scale=1.0, motion_mode="real-motion", iteration=1, order_index=1, artifact_track="candidate", p50_ms=11.0),
        ], "emulator-real-motion.jsonl")
        phys_60 = tag([
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=0, artifact_track="candidate", p50_ms=3.2, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=1, artifact_track="baseline-2.4.0", p50_ms=4.4, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=0, order_index=2, artifact_track="recycler-control", engine="recycler", p50_ms=4.0, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=0, artifact_track="baseline-2.4.0", p50_ms=4.4, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=1, artifact_track="recycler-control", engine="recycler", p50_ms=4.0, overrun_count=0),
            make_android_record(refresh_rate_hz=60.0, iteration=1, order_index=2, artifact_track="candidate", p50_ms=3.2, overrun_count=0),
        ], "physical-60hz.jsonl")
        phys_120 = tag([
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=0, artifact_track="candidate", p50_ms=5.5, overrun_count=2),
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=1, artifact_track="baseline-2.4.0", p50_ms=6.7, overrun_count=4),
            make_android_record(refresh_rate_hz=120.0, iteration=0, order_index=2, artifact_track="recycler-control", engine="recycler", p50_ms=6.1, overrun_count=3),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=0, artifact_track="baseline-2.4.0", p50_ms=6.7, overrun_count=4),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=1, artifact_track="recycler-control", engine="recycler", p50_ms=6.1, overrun_count=3),
            make_android_record(refresh_rate_hz=120.0, iteration=1, order_index=2, artifact_track="candidate", p50_ms=5.5, overrun_count=2),
        ], "physical-120hz.jsonl")

        summary = suite.analyze_records(host_cand + host_base + emu_ci + emu_real + phys_60 + phys_120)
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
            {"candidate", "baseline-2.4.0", "recycler-control (candidate pair)", "recycler-control (baseline-2.4.0 pair)"},
        )
        self.assertEqual(summary["environments"]["physical-hardware-60hz"]["warm"][scenario]["candidate"]["p50Ms"]["median"], 3.2)
        self.assertEqual(summary["environments"]["physical-hardware-120hz"]["warm"][scenario]["candidate"]["p50Ms"]["median"], 5.5)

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

        serialized = suite.serialize_summary_json(summary)
        self.assertIn("drag-reversal|fixed|ltr|1.0", serialized["environments"]["physical-hardware-60hz"]["warm"])
        json.dumps(serialized)

    def test_analysis_supports_paired_two_file_physical_captures_and_multi_partner_source(self):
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
        self.assertNotIn(".jsonl", suite.render_markdown(summary))

        # Source containing multiple partner tracks falls back to source-named recycler label.
        multi_partner = [
            {"artifactTrack": "candidate", "_source": "combo.jsonl"},
            {"artifactTrack": "baseline-3.0.0", "_source": "combo.jsonl"},
            {"artifactTrack": "recycler-control", "_source": "combo.jsonl"},
            {"artifactTrack": "candidate", "_source": "solo.jsonl"},
            {"artifactTrack": "recycler-control", "_source": "solo.jsonl"},
        ]
        labels = suite._resolve_display_tracks(multi_partner)
        self.assertEqual(labels["combo.jsonl"], "recycler-control (combo.jsonl)")
        self.assertEqual(labels["solo.jsonl"], "recycler-control (candidate pair)")

    def test_ordering_priority_and_baseline_3_0_0_paired_markdown(self):
        self.assertEqual(
            suite._ordered_tracks(
                {"baseline-2.4.0": {}, "baseline-3.0.0": {}, "recycler-control": {}, "candidate": {}}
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

        cand_rows = [
            dict(make_host_record(iteration=0, order_index=0, artifact_track="candidate", binds=4), _source="cand.jsonl"),
            dict(make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6), _source="cand.jsonl"),
            dict(make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6), _source="cand.jsonl"),
            dict(make_host_record(iteration=1, order_index=1, artifact_track="candidate", binds=4), _source="cand.jsonl"),
        ]
        base3_rows = [
            dict(make_host_record(iteration=0, order_index=0, artifact_track="baseline-3.0.0", binds=5), _source="b3.jsonl"),
            dict(make_host_record(iteration=0, order_index=1, artifact_track="recycler-control", engine="recycler", binds=6), _source="b3.jsonl"),
            dict(make_host_record(iteration=1, order_index=0, artifact_track="recycler-control", engine="recycler", binds=6), _source="b3.jsonl"),
            dict(make_host_record(iteration=1, order_index=1, artifact_track="baseline-3.0.0", binds=5), _source="b3.jsonl"),
        ]
        summary = suite.analyze_records(cand_rows + base3_rows)
        markdown = suite.render_markdown(summary)
        idx_cand = markdown.index("| `drag-reversal` | `candidate` |")
        idx_rc_cand = markdown.index("| `drag-reversal` | `recycler-control (candidate pair)` |")
        idx_b3 = markdown.index("| `drag-reversal` | `baseline-3.0.0` |")
        idx_rc_b3 = markdown.index("| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` |")
        self.assertLess(idx_cand, idx_rc_cand)
        self.assertLess(idx_rc_cand, idx_b3)
        self.assertLess(idx_b3, idx_rc_b3)
        serialized = suite.serialize_summary_json(summary)
        self.assertIn("baseline-3.0.0", serialized["environments"]["host-jvm"]["warm"]["drag-reversal|fixed|ltr|1.0"])

    def test_markdown_renders_axes_warnings_errors_empty_core_slice_and_dispersion_ranges(self):
        # Axis-only records trigger the empty core slice message AND the axis tables for both host and Android.
        host_axis_warn = make_host_record(
            artifact_track="baseline-2.4.0",
            content_profile="variable-text",
            layout_direction="rtl",
            font_scale=1.5,
            binds=10,
            geometry_parity=False,
            capabilities={"logicalRtlSupported": False},
        )
        host_axis_spread = make_host_record(
            artifact_track="baseline-2.4.0",
            content_profile="variable-text",
            layout_direction="rtl",
            font_scale=1.5,
            iteration=1,
            binds=14,
            geometry_parity=False,
            capabilities={"logicalRtlSupported": False},
        )
        android_axis_err = make_android_record(
            content_profile="variable-text",
            layout_direction="rtl",
            font_scale=2.0,
            device_model="",
            thermal_status=None,
            p50_ms=4.0,
        )
        android_axis_err["sdkInt"] = None
        android_axis_err["allocatedBytes"] = None
        android_axis_err["timeToSettleMs"] = None

        summary = suite.analyze_records([host_axis_warn, host_axis_spread, android_axis_err])
        self.assertFalse(summary["validation"]["valid"])
        self.assertTrue(summary["validation"]["warnings"])
        self.assertTrue(summary["validation"]["errors"])

        markdown = suite.render_markdown(summary)
        self.assertIn("Expected capability notes", markdown)
        self.assertIn("Validation errors", markdown)
        self.assertIn("_No samples recorded for this slice._", markdown)
        self.assertIn("Content, Locale & Accessibility Axes", markdown)
        self.assertIn("12.0 [IQR 2.0, 10..14]", markdown)
        self.assertIn("—", markdown)
        self.assertIn("!G/F/A/S", markdown)

        self.assertEqual(suite._fmt_int_disp(None), "—")
        self.assertEqual(suite._fmt_ms_disp(None), "—")

    def test_allocated_bytes_tables_preserve_zero_and_column_widths(self):
        for factory in (make_host_record, make_android_record):
            for include_axes in (True, False):
                row = factory()
                row["allocatedBytes"] = 0
                summary = suite.analyze_records([row])
                env = next(iter(summary["environments"]))
                lines = []
                scenarios = summary["environments"][env]
                suite._append_scenario_table(lines, env, next(iter(scenarios.values())), include_axes=include_axes)
                cells = [[cell.strip() for cell in line.strip("|").split("|")] for line in lines]
                self.assertIn("allocatedBytes", cells[0])
                self.assertEqual(len(cells[0]), len(cells[1]))
                self.assertEqual(len(cells[0]), len(cells[2]))
                self.assertEqual("0", cells[2][cells[0].index("allocatedBytes")])

    def test_cli_validate_analyze_and_plan_round_trip_and_strict_failure(self):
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
            with redirect_stdout(io.StringIO()):
                self.assertEqual(suite.main(["validate", str(jsonl_path)]), 0)
            self.assertEqual(
                suite.main(["analyze", str(jsonl_path), "--markdown-out", str(md_path), "--json-out", str(json_path), "--strict"]),
                0,
            )
            self.assertTrue(md_path.is_file())
            self.assertTrue(json_path.is_file())
            self.assertIn("drag-reversal", md_path.read_text(encoding="utf-8"))

            # analyze to stdout without --markdown-out, and --strict returns 1 on invalid records.
            stdout = io.StringIO()
            with redirect_stdout(stdout):
                self.assertEqual(suite.main(["analyze", str(jsonl_path)]), 0)
            self.assertIn("Parchment Release Benchmark Suite Summary", stdout.getvalue())

            bad_path = Path(tmp) / "bad.jsonl"
            bad_path.write_text(json.dumps(make_host_record(geometry_parity=False)) + "\n", encoding="utf-8")
            with redirect_stdout(io.StringIO()):
                self.assertEqual(suite.main(["analyze", str(bad_path), "--strict"]), 1)

        # CLI plan happy path + conflict rejections.
        plan_out = io.StringIO()
        with redirect_stdout(plan_out):
            self.assertEqual(
                suite.main(["plan", "--workload", "drag-reversal", "--run-kind", "warm", "--iterations", "1"]),
                0,
            )
        parsed_plan = json.loads(plan_out.getvalue())
        self.assertEqual(len(parsed_plan), 2)

        with redirect_stderr(io.StringIO()):
            self.assertEqual(suite.main(["plan", "--include-axes", "--release-axes"]), 2)
            self.assertEqual(suite.main(["plan", "--content-profile", "variable-text", "--release-axes"]), 2)


if __name__ == "__main__":
    unittest.main()
