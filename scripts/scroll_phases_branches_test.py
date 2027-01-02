# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch coverage tests for scripts/scroll_phases.py."""

from __future__ import annotations

from contextlib import contextmanager
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import scroll_phases as sp


class _FakePopen:
    def __init__(self, returncode: int = 0) -> None:
        self.stdin = io.BytesIO()
        self._rc = returncode

    def __enter__(self) -> _FakePopen:
        return self

    def __exit__(self, *_args: object) -> bool:
        return False

    def wait(self, timeout: float | None = None) -> int:
        return self._rc


class _FakeDevice:
    def __init__(self, trial_fn, *, compile_out: str = "Success") -> None:
        self.command = ["adb", "-s", "fake"]
        self._trial_fn = trial_fn
        self._compile_out = compile_out
        self.calls: list[tuple[str, ...]] = []

    def run(self, *args: str) -> str:
        self.calls.append(args)
        if args[:2] == ("shell", "getprop"):
            return "google/fake/14"
        if "compile" in args:
            return self._compile_out
        return "ok"

    def trial(self, scene: str, engine: str, workload: str, extras=()):
        return self._trial_fn(scene, engine, workload, extras)


class ScrollPhasesUnitBranchTests(unittest.TestCase):
    def test_presentations_draw_frames_attribute_dense_and_hold_edges(self) -> None:
        self.assertEqual(sp.phase_failure("frame reports: bad"), "frame reports")
        self.assertEqual(sp.phase_failure("unknown failure"), "trial error")

        # presentations: blank line, dropped (kind=4), unresolved, resolved, duplicate buffer conflict
        trace = "\n".join(
            [
                "",
                "a 1 1 10 1 100 10 4",
                "a 1 2 10 1 101 11 1",
                "a 1 3 10 1 102 12 9",
                "d 2 1 20 11 2",
                "d 2 2 20 12 4",
                "e 2 1 50",
            ]
        )
        self.assertEqual(sp.presentations(trace), {100: None, 101: 50, 102: "unresolved"})
        with self.assertRaisesRegex(ValueError, "conflicting app buffer"):
            sp.presentations("a 1 1 10 1 100 10 1\na 1 1 10 1 100 11 1\n")

        # draw_frames conflicts & missing FrameMetrics
        with self.assertRaisesRegex(ValueError, "conflicting window frames"):
            list(sp.draw_frames({"frame": [[10, 1, 20], [20, 2]], "draw": []}))
        with self.assertRaisesRegex(ValueError, "missing FrameMetrics"):
            list(sp.draw_frames({"frame": [[10, 1]], "draw": [[99, 5, 0]]}))

        # attribute error branches
        with self.assertRaisesRegex(ValueError, "discontinuous action ordinals"):
            sp.attribute({"action": [[1, 10, 5, 0]], "frame": [], "draw": []}, {})
        with self.assertRaisesRegex(ValueError, "missing actual presentation"):
            sp.attribute({"action": [[0, 10, 5, 0]], "frame": [[10, 7]], "draw": [[10, 5, 0]]}, {})
        with self.assertRaisesRegex(ValueError, "presentation before input"):
            sp.attribute({"action": [[0, 100, 5, 0]], "frame": [[10, 7]], "draw": [[10, 5, 0]]}, {7: 50})
        # None presentation and repeated offset are skipped cleanly
        lat = sp.attribute(
            {
                "action": [[0, 10, 5, 0]],
                "frame": [[10, 1], [20, 2], [30, 3]],
                "draw": [[10, 5, 0], [20, 5, 0], [30, 5, 0]],
            },
            {1: None, 2: 40, 3: 50},
        )
        self.assertEqual(lat, [30])

        # dense_endpoint errors & success
        with self.assertRaisesRegex(ValueError, "missing changing MotionEvent"):
            sp.dense_endpoint({"phase": {"action": []}}, {})
        with self.assertRaisesRegex(ValueError, "missing actual presentation"):
            sp.dense_endpoint(
                {"end_px": 10, "up_ns": 200, "phase": {"action": [[0, 10, 10, 0, 15]], "frame": [[1, 9]], "draw": [[1, 10, 0]]}},
                {},
            )
        with self.assertRaisesRegex(ValueError, "missing presented final offset"):
            sp.dense_endpoint(
                {"end_px": 10, "up_ns": 200, "phase": {"action": [[0, 10, 10, 0, 15]], "frame": [[1, 9], [2, 8]], "draw": [[1, 5, 0], [2, 10, 0]]}},
                {9: 50, 8: None},
            )
        with self.assertRaisesRegex(ValueError, "predates the last changing MOVE"):
            sp.dense_endpoint(
                {"end_px": 10, "up_ns": 200, "phase": {"action": [[0, 10, 10, 0, 50]], "frame": [[1, 9]], "draw": [[1, 10, 0]]}},
                {9: 40},
            )
        with self.assertRaisesRegex(ValueError, "after pointer up"):
            sp.dense_endpoint(
                {"end_px": 10, "up_ns": 40, "phase": {"action": [[0, 10, 10, 0, 15]], "frame": [[1, 9]], "draw": [[1, 10, 0]]}},
                {9: 50},
            )

        # hold_frames errors & None final_change
        with self.assertRaisesRegex(ValueError, "missing display frame for hold classification"):
            sp.hold_frames({"hold_start_ns": 10, "up_ns": 50, "phase": {"frame": [[1, 99]]}}, {}, None)
        self.assertEqual(
            sp.hold_frames({"hold_start_ns": 10, "up_ns": 50, "phase": {"frame": [[1, 1], [2, 2]]}}, {1: 20, 2: None}, None),
            {"presentations_during_hold": 1, "after_final_change_during_hold": None},
        )

    def test_validate_branches_across_workloads(self) -> None:
        self.assertEqual(sp.validate({"workload": "jump", "dropped_reports": 1, "frames": 10}), ["frame reports"])
        # jump failures: ordinals, unattributed geometry, layout cache accounting
        bad_jump = {
            "workload": "jump",
            "frames": 10,
            "start_px": 0,
            "end_px": 100,
            "travel_px": 100,
            "updates": 16,
            "binds": 4,
            "visible_accessible_cards": 2,
            "phase": {"ordinal": [0]},
            "visible_latency_ns": [None],
            "layout_cache_capacity": 2,
            "layout_cache_size": 3,
            "layout_cache_hits": 1,
            "layout_cache_builds": 1,
        }
        with mock.patch.object(sp, "check_motion", return_value=[]):
            errs = sp.validate(bad_jump)
        self.assertEqual(errs, ["jump ordinals or labels", "unattributed geometry", "layout cache accounting"])

        # change & payloadChange
        self.assertEqual(sp.validate({"workload": "change", "frames": 1, "updates": 10, "travel_px": 0}), ["updates or displacement"])
        self.assertEqual(sp.validate({"workload": "change", "frames": 1, "updates": 24, "travel_px": 0}), [])
        self.assertEqual(
            sp.validate({"workload": "payloadChange", "frames": 1, "updates": 24, "travel_px": 0, "payload_binds": 20, "binds": 1}),
            ["payload bind"],
        )
        self.assertEqual(
            sp.validate({"workload": "payloadChange", "frames": 1, "updates": 24, "travel_px": 0, "payload_binds": 24, "binds": 0}),
            [],
        )

        # systemDrag coalesced + independent errors
        self.assertEqual(
            sp.validate({"workload": "systemDrag", "frames": 1, "input_measurement": "coalesced_endpoint", "delivered_changing_moves": 0, "start_px": 0, "end_px": 10, "travel_px": 10}),
            ["dense final offset"],
        )
        self.assertEqual(
            sp.validate({"workload": "systemDrag", "frames": 1, "input_measurement": "coalesced_endpoint", "delivered_changing_moves": 5, "start_px": 0, "end_px": 10, "travel_px": 10, "final_dispatch_present_ns": 5, "hold_start_ns": 10, "up_ns": 5}),
            ["independent gesture"],
        )
        self.assertEqual(
            sp.validate({"workload": "systemDrag", "frames": 1, "phase": {"action": []}}),
            ["independent move count"],
        )
        actions_bad_step = [[i, i * 10, -1, i * 5] for i in range(17)]
        self.assertEqual(
            sp.validate({"workload": "systemDrag", "frames": 1, "phase": {"action": actions_bad_step}, "end_px": 99}),
            ["post-slop movement"],
        )
        actions_good_step = [[i, i * 10, -1, i * 6] for i in range(17)]
        self.assertEqual(
            sp.validate({"workload": "systemDrag", "frames": 1, "phase": {"action": actions_good_step}, "end_px": 102, "visible_latency_ns": [1] * 16}),
            ["unattributed geometry"],
        )
        self.assertEqual(
            sp.validate({"workload": "systemDrag", "frames": 1, "phase": {"action": actions_good_step}, "end_px": 102, "visible_latency_ns": [1] * 17, "hold_start_ns": 10, "up_ns": 20, "travel_px": 102}),
            [],
        )


class ScrollPhasesCaptureAndCliBranchTests(unittest.TestCase):
    def test_decoder_and_capture_branches(self) -> None:
        with (
            mock.patch.object(sp.subprocess, "run") as mock_run,
            mock.patch.object(sp.subprocess, "check_output", return_value="a 1 1 10 1 7 10 4\n"),
        ):
            with sp.decoder() as parse:
                self.assertEqual(parse(Path("/tmp/x.pftrace")), {7: None})
            mock_run.assert_called_once()

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            # 1) systemDrag coalesced + paired_arm + hold_start_ns
            dev = _FakeDevice(
                lambda *_a: {
                    "refresh_hz": 60,
                    "end_px": 100,
                    "up_ns": 500,
                    "hold_start_ns": 100,
                    "phase": {"action": [[0, 10, 100, 0, 20]], "frame": [[1, 7]], "draw": [[1, 100, 0]]},
                }
            )
            with (
                mock.patch.object(sp.subprocess, "Popen", return_value=_FakePopen(0)),
                mock.patch.object(sp.time, "sleep"),
            ):
                row = sp.capture(dev, lambda _p: {7: 200}, tmp_path, "parchment", "systemDrag", 2, 1, 8, None, paired_arm="a")
            self.assertEqual(row["input_measurement"], "coalesced_endpoint")
            self.assertEqual(row["presentations_during_hold"], 1)

            # 2) jump with layout_capacity and non-coalesced attribute
            dev_jump = _FakeDevice(
                lambda *_a: {
                    "refresh_hz": 60,
                    "end_px": 10,
                    "phase": {"action": [[0, 10, 10, 0]], "frame": [[1, 7]], "draw": [[1, 10, 0]]},
                }
            )
            with (
                mock.patch.object(sp.subprocess, "Popen", return_value=_FakePopen(0)),
                mock.patch.object(sp.time, "sleep"),
            ):
                row2 = sp.capture(dev_jump, lambda _p: {7: 30}, tmp_path, "parchment", "jump", 2, 1, 47, 4)
            self.assertEqual(row2["visible_latency_ns"], [20])

            # 3) Perfetto failure & empty phase records & empty action
            with (
                mock.patch.object(sp.subprocess, "Popen", return_value=_FakePopen(1)),
                mock.patch.object(sp.time, "sleep"),
                self.assertRaisesRegex(ValueError, "Perfetto capture failed"),
            ):
                sp.capture(dev_jump, lambda _p: {}, tmp_path, "parchment", "jump", 2, 1, 47, None)

            dev_empty = _FakeDevice(lambda *_a: {"phase": {}})
            with (
                mock.patch.object(sp.subprocess, "Popen", return_value=_FakePopen(0)),
                mock.patch.object(sp.time, "sleep"),
                self.assertRaisesRegex(ValueError, "No phase records"),
            ):
                sp.capture(dev_empty, lambda _p: {}, tmp_path, "parchment", "change", 2, 1, 47, None)

            dev_no_action = _FakeDevice(lambda *_a: {"phase": {"frame": []}})
            with (
                mock.patch.object(sp.subprocess, "Popen", return_value=_FakePopen(0)),
                mock.patch.object(sp.time, "sleep"),
            ):
                row3 = sp.capture(dev_no_action, lambda _p: {}, tmp_path, "parchment", "change", 2, 1, 47, None)
            self.assertEqual(row3["phase"], {"frame": []})

    def test_main_cli_validation_and_execution_branches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk1 = root / "base.apk"
            apk2 = root / "cand.apk"
            apk1.write_bytes(b"apk1")
            apk2.write_bytes(b"apk2")

            # Invalid counts & invalid crossover args
            with mock.patch.object(sys, "argv", ["scroll_phases.py", "--serial", "s", "--apk", str(apk1), "--output", str(root / "o.jsonl"), "--repetitions", "0"]):
                with self.assertRaises(SystemExit):
                    sp.main()
            with mock.patch.object(sys, "argv", ["scroll_phases.py", "--serial", "s", "--apk", str(apk1), "--output", str(root / "o.jsonl"), "--layout-cache-crossover", "2", "--workload", "change"]):
                with self.assertRaises(SystemExit):
                    sp.main()

            @contextmanager
            def fake_decoder():
                yield lambda _p: {}

            # 4-arm candidate-apk run with traces, jump pixel parity mismatch, and captured trial.json error
            out1 = root / "out1.jsonl"
            traces1 = root / "traces1"
            call_count = 0

            def fake_capture(_dev, _parse, directory, engine, workload, *_rest):
                nonlocal call_count
                call_count += 1
                if call_count == 1:
                    (directory / "trial.json").write_text(json.dumps({"saved": True}))
                    raise ValueError("missing FrameMetrics for draw 1")
                return {
                    "workload": workload,
                    "frames": 10,
                    "visible_card_pixels_sha256": f"hash-{engine}",
                    "phase": {"ordinal": list(range(16))},
                    "visible_accessible_cards": 3,
                    "visible_latency_ns": [10] * 16,
                }

            fake_dev = _FakeDevice(lambda *_a: {})
            with (
                mock.patch.object(sp, "Device", return_value=fake_dev),
                mock.patch.object(sp, "decoder", fake_decoder),
                mock.patch.object(sp, "capture", side_effect=fake_capture),
                mock.patch.object(sp, "check_motion", return_value=[]),
                mock.patch.object(
                    sys,
                    "argv",
                    [
                        "scroll_phases.py", "--serial", "s", "--apk", str(apk1),
                        "--candidate-apk", str(apk2), "--output", str(out1),
                        "--traces", str(traces1), "--workload", "jump",
                        "--repetitions", "1", "--warmups", "0",
                    ],
                ),
            ):
                rc = sp.main()
            self.assertEqual(rc, 1)
            rows = [json.loads(line) for line in out1.read_text().splitlines()]
            self.assertEqual(len(rows), 4)
            self.assertTrue(any(r.get("saved") for r in rows))
            self.assertIn("visible pixel parity", rows[0]["comparison_failures"])

            # Layout-cache crossover with capacity mismatch + compile failure
            out2 = root / "out2.jsonl"
            with (
                mock.patch.object(sp, "Device", return_value=_FakeDevice(lambda *_a: {})),
                mock.patch.object(sp, "decoder", fake_decoder),
                mock.patch.object(
                    sp,
                    "capture",
                    return_value={
                        "workload": "jump",
                        "frames": 10,
                        "visible_card_pixels_sha256": "same",
                        "phase": {"ordinal": list(range(16))},
                        "visible_accessible_cards": 3,
                        "visible_latency_ns": [10] * 16,
                        "layout_cache_capacity": 999,
                        "layout_cache_size": 0,
                        "layout_cache_hits": 0,
                        "layout_cache_builds": 0,
                        "binds": 0,
                    },
                ),
                mock.patch.object(sp, "check_motion", return_value=[]),
                mock.patch.object(
                    sys,
                    "argv",
                    [
                        "scroll_phases.py", "--serial", "s", "--apk", str(apk1),
                        "--layout-cache-crossover", "4", "--output", str(out2),
                        "--repetitions", "1", "--warmups", "0",
                    ],
                ),
            ):
                rc2 = sp.main()
            self.assertEqual(rc2, 1)
            self.assertIn("layout cache capacity", out2.read_text())

            # Speed compilation failure
            out3 = root / "out3.jsonl"
            with (
                mock.patch.object(sp, "Device", return_value=_FakeDevice(lambda *_a: {}, compile_out="Failure")),
                mock.patch.object(sp, "decoder", fake_decoder),
                mock.patch.object(
                    sys,
                    "argv",
                    [
                        "scroll_phases.py", "--serial", "s", "--apk", str(apk1),
                        "--output", str(out3), "--workload", "change",
                        "--repetitions", "1", "--warmups", "0",
                    ],
                ),
                self.assertRaisesRegex(RuntimeError, "Speed compilation failed"),
            ):
                sp.main()


if __name__ == "__main__":
    unittest.main()
