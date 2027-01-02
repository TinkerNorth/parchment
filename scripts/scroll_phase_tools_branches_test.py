# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for scroll_phase_export, scroll_phase_summary, and paired_parallax_benchmark."""

from __future__ import annotations

from contextlib import nullcontext
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import paired_parallax_benchmark as ppb
import scroll_phase_export as spe
import scroll_phase_summary as sps


class ScrollPhaseToolsBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def test_scroll_phase_export_branches_and_main(self) -> None:
        self.assertEqual(spe.failure_category("visible pixel parity"), "visible pixel parity")
        self.assertEqual(spe.failure_category("unrecognized error"), "trial error")

        # draw-only, action-only, and empty phase branches in public_trial
        base_row = {
            "workload": "steady",
            "iteration": 0,
            "order": 0,
            "build": "base",
            "engine": "parchment",
            "apk_sha256": "abc",
            "fingerprint": "fp",
            "producer_gap_ms": 16,
            "boot_minus_monotonic_ns": 1000,
            "hold_start_ns": 0,
            "up_ns": 0,
            "comparable": False,
            "comparison_failures": [],
        }
        draw_only = spe.public_trial({**base_row, "phase": {"draw": [[500, 10, 0]]}}, {}, 0)
        self.assertEqual(draw_only["phase"]["frame"], [])
        action_only = spe.public_trial({**base_row, "phase": {"action": [[0, 2000, 10, 0, 2100]]}}, {}, 0)
        self.assertEqual(action_only["phase"]["action"][0][1], 0)
        ordinal_only = spe.public_trial({**base_row, "phase": {"ordinal": [[0, 1]]}}, {}, 0)
        self.assertEqual(ordinal_only["phase"], {"ordinal": [[0, 1]]})

        # verify_presentations coalesced_endpoint mismatch, accepted without delays, and hold replay mismatch
        coalesced = {
            "input_measurement": "coalesced_endpoint",
            "requested_changing_moves": 1,
            "delivered_changing_moves": 1,
            "final_event_present_ns": 10,
            "final_dispatch_present_ns": 10,
            "hold_start_ns": 0,
            "up_ns": 1000,
            "boot_minus_monotonic_ns": 0,
            "end_px": 100,
            "phase": {
                "frame": [[0, 1, 10]],
                "action": [[0, 0, 100, 0, 5]],
                "draw": [[10, 100, 0]],
                "surface": [[1, 50]],
            },
        }
        with self.assertRaisesRegex(ValueError, "final offset"):
            spe.verify_presentations(coalesced)

        with self.assertRaisesRegex(ValueError, "no presentation delays"):
            spe.verify_presentations({"comparable": True, "phase": {"action": [[0, 0, 1, 0, 0]]}})

        # interrupted_trial error cases
        with self.assertRaisesRegex(ValueError, "Unrecognized interrupted"):
            spe.interrupted_trial({"workload": "steady", "engine": "parchment"}, "bad-name", {})
        with self.assertRaisesRegex(ValueError, "does not match"):
            spe.interrupted_trial(
                {"workload": "jump", "engine": "parchment"}, "steady-0-0-base-parchment", {"base": {}}
            )

        # main() --capture with --include-interrupted + --verify
        capture_jsonl = self.root / "capture.jsonl"
        traces_dir = self.root / "traces"
        (traces_dir / "steady-0-0-base-parchment").mkdir(parents=True)
        (traces_dir / "steady-1-0-base-parchment").mkdir(parents=True)
        capture_jsonl.write_text(json.dumps({**base_row, "phase": {}}) + "\n", encoding="utf-8")
        (traces_dir / "steady-1-0-base-parchment/trial.json").write_text(
            json.dumps({"workload": "steady", "engine": "parchment", "phase": {}}), encoding="utf-8"
        )
        out_file = self.root / "exported.jsonl"

        with patch("sys.argv", ["scroll_phase_export.py", "--capture", str(capture_jsonl), str(traces_dir)]), patch(
            "sys.stderr", io.StringIO()
        ), self.assertRaises(SystemExit):
            spe.main()

        with patch("scroll_phase_export.decoder", return_value=nullcontext(lambda _p: {})), patch(
            "sys.argv",
            [
                "scroll_phase_export.py",
                "--capture", str(capture_jsonl), str(traces_dir),
                "--output", str(out_file),
                "--include-interrupted",
            ],
        ):
            spe.main()
        lines = out_file.read_text(encoding="utf-8").splitlines()
        self.assertEqual(len(lines), 2)

        with patch("sys.argv", ["scroll_phase_export.py", "--verify", str(out_file)]):
            spe.main()

    def test_scroll_phase_summary_all_workload_branches_and_main(self) -> None:
        # 1. change workload without actions
        change_row = {
            "workload": "change",
            "build": "base",
            "engine": "parchment",
            "iteration": 0,
            "comparable": True,
            "p95_ms": 5.0,
            "frames": 10,
            "missed_deadline": 0,
            "travel_px": 0,
            "end_px": 0,
            "updates": 3,
            "phase": {"frame": [[0, 1, 10, 2_000_000, 0, 500_000, 400_000, 0, 0, 300_000, 0]]},
        }
        m_change = sps.metrics(change_row)
        self.assertIn("update_layout_measure_p50_ms", m_change)

        # 2. coalesced_endpoint workload
        coal_row = {
            **change_row,
            "workload": "steady",
            "input_measurement": "coalesced_endpoint",
            "requested_changing_moves": 20,
            "delivered_changing_moves": 10,
            "final_event_present_ns": 8_000_000,
            "final_dispatch_present_ns": 4_000_000,
            "phase": {"action": [[0, 100, 10, 0, 105]]},
        }
        m_coal = sps.metrics(coal_row)
        self.assertEqual(m_coal["final_event_present_ms"], 8.0)

        # 3. jump workload with 16 ordinals & matching draw frames
        actions = [[i, i * 100, (i + 1) * 10, i * 10, i * 100 + 5] for i in range(16)]
        draws = [[i * 100 + 8, (i + 1) * 10, i] for i in range(16)]
        frames = [
            [i * 100 + 8, i + 1, i * 100 + 20, 4_000_000, 0, 1_000_000, 1_000_000, 500_000, 500_000, 500_000, 500_000]
            for i in range(16)
        ]
        ordinals = [[i, 0, 1, 1, 1, 100_000, 50_000, 1, 200_000, 100_000] for i in range(16)]
        jump_row = {
            **change_row,
            "workload": "jump",
            "visible_latency_ns": [10_000_000] * 16,
            "phase": {"action": actions, "draw": draws, "frame": frames, "ordinal": ordinals},
        }
        m_jump = sps.metrics(jump_row)
        self.assertEqual(m_jump["requested_jumps"], 16)
        self.assertIn("first_visits_frame_p50_ms", m_jump)
        self.assertIn("revisits_request_cpu_p50_ms", m_jump)

        # 4. non-systemDrag workload with boot_minus_monotonic_ns moving/stationary windows
        steady_row = {
            **change_row,
            "workload": "steady",
            "visible_latency_ns": [12_000_000, 14_000_000],
            "boot_minus_monotonic_ns": 0,
            "hold_start_ns": 500,
            "up_ns": 1000,
            "phase": {
                "action": [[0, 100, 10, 0, 105], [1, 200, 20, 10, 205]],
                "draw": [[90, 10, 0]],
                "frame": [[120, 1, 150, 3_000_000], [600, 2, 650, 2_000_000]],
            },
        }
        m_steady = sps.metrics(steady_row)
        self.assertEqual(m_steady["moving_window_frames"], 1)
        self.assertEqual(m_steady["stationary_window_frames"], 1)

        # main()
        inp = self.root / "in.jsonl"
        inp.write_text(json.dumps(steady_row) + "\n", encoding="utf-8")
        out = io.StringIO()
        with patch("sys.argv", ["scroll_phase_summary.py", str(inp)]), patch("sys.stdout", out):
            sps.main()
        self.assertIn("steady/base/parchment", json.loads(out.getvalue()))

    def test_paired_parallax_benchmark_art_input_trials_and_main_mocked(self) -> None:
        # check_art across all 4 arms + mismatch error
        ppb.check_art({"paired_arm": "foreground"})
        ppb.check_art({"paired_arm": "static", "background_first": 0, "background_first_start": 0})
        ppb.check_art({"paired_arm": "isolated", "end_px": 0, "background_first": 3, "background_first_start": 192})
        scroll = ((0 + (480 - 64) // 2) * 96 + 32) // 64 - (480 - 96) // 2
        ord_s, inset_s = divmod(scroll, 96)
        ppb.check_art({"paired_arm": "strip", "end_px": 0, "background_first": ord_s, "background_first_start": -inset_s})
        with self.assertRaisesRegex(ValueError, "static background"):
            ppb.check_art({"paired_arm": "static", "background_first": 9, "background_first_start": 0})

        apk = self.root / "bench.apk"
        apk.write_bytes(b"apk")

        class FakeDevice:
            def __init__(self, _serial):
                self.scale = "1.0"
                self.compile_out = "Success"

            def run(self, *args):
                joined = " ".join(args)
                if "compile" in joined:
                    return self.compile_out
                if "dumpsys display" in joined:
                    return "DisplayDeviceInfo supportedModes=[{fps=60.0}, {fps=120.0}]"
                if "animator_duration_scale" in joined:
                    return self.scale
                return "ok"

            def trial(self, *_args, **kwargs):
                arm = kwargs["extras"][-1]
                base = {
                    "paired_arm": arm,
                    "end_px": 0,
                    "frames": 100,
                    "dropped_reports": 0,
                    "invalid_reports": 0,
                    "background_first": 0,
                    "background_first_start": 0,
                }
                if arm == "isolated":
                    base.update(background_first=3, background_first_start=192)
                elif arm == "strip":
                    base.update(background_first=ord_s, background_first_start=-inset_s)
                return base

        # Invalid repetitions
        with patch("sys.argv", ["ppb.py", "--serial", "s", "--apk", str(apk), "--output", str(self.root / "o.jsonl"), "--repetitions", "0"]), patch(
            "sys.stderr", io.StringIO()
        ), self.assertRaises(SystemExit):
            ppb.main()

        # Compile failure
        bad_dev = FakeDevice("s")
        bad_dev.compile_out = "Failure"
        with patch("paired_parallax_benchmark.Device", return_value=bad_dev), patch(
            "sys.argv", ["ppb.py", "--serial", "s", "--apk", str(apk), "--output", str(self.root / "o1.jsonl")]
        ), self.assertRaises(RuntimeError):
            ppb.main()

        # Animator duration scale 0 rejected
        zero_dev = FakeDevice("s")
        zero_dev.scale = "0"
        with patch("paired_parallax_benchmark.Device", return_value=zero_dev), patch(
            "sys.argv", ["ppb.py", "--serial", "s", "--apk", str(apk), "--output", str(self.root / "o2.jsonl")]
        ), patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit):
            ppb.main()

        # Standard main() run
        out_path = self.root / "std.jsonl"
        with patch("paired_parallax_benchmark.Device", return_value=FakeDevice("s")), patch(
            "paired_parallax_benchmark.check_motion", return_value=[]
        ), patch(
            "sys.argv",
            ["ppb.py", "--serial", "s", "--apk", str(apk), "--output", str(out_path), "--repetitions", "1", "--warmups", "0", "--workload", "steady"],
        ), patch("sys.stdout", io.StringIO()):
            ppb.main()
        self.assertEqual(len(out_path.read_text(encoding="utf-8").splitlines()), 4)

        # --input mode exercising both success and ValueError fallback + hold draw counting
        in_path = self.root / "in-mode.jsonl"
        call_idx = {"n": 0}

        def fake_capture(_dev, _parse, directory, *_args, paired_arm="foreground"):
            call_idx["n"] += 1
            row = {
                "workload": "systemDrag",
                "engine": "parchment",
                "paired_arm": paired_arm,
                "end_px": 0,
                "background_first": 0,
                "background_first_start": 0,
                "foreground_cache": 4,
                "boot_minus_monotonic_ns": 0,
                "hold_start_ns": 100,
                "up_ns": 200,
                "phase": {"draw": [[150, 10, 0]]},
            }
            if paired_arm == "isolated":
                row.update(background_first=3, background_first_start=192)
            elif paired_arm == "strip":
                row.update(background_first=ord_s, background_first_start=-inset_s)
            (directory / "trial.json").write_text(json.dumps(row), encoding="utf-8")
            if call_idx["n"] == 2:
                raise ValueError("synthetic capture failure")
            return row

        with patch("paired_parallax_benchmark.Device", return_value=FakeDevice("s")), patch(
            "paired_parallax_benchmark.decoder", return_value=nullcontext(lambda _p: {})
        ), patch("paired_parallax_benchmark.capture", side_effect=fake_capture), patch(
            "paired_parallax_benchmark.validate", return_value=[]
        ), patch(
            "sys.argv",
            ["ppb.py", "--serial", "s", "--apk", str(apk), "--output", str(in_path), "--repetitions", "1", "--input"],
        ), patch("sys.stdout", io.StringIO()):
            ppb.main()
        self.assertEqual(len(in_path.read_text(encoding="utf-8").splitlines()), 4)
