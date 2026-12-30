# SPDX-License-Identifier: Apache-2.0
import contextlib
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from scroll_benchmark import TrialError, compare, main


class GeometryComparisonTest(unittest.TestCase):
    def setUp(self):
        self.sample = dict(frames=48, dropped_reports=0, invalid_reports=0, start_px=0,
                           end_px=384, travel_px=384, updates=0, workload="steady", scene="list")

    def test_equal_work_is_comparable(self):
        self.assertEqual([], compare(self.sample, dict(self.sample)))

    def test_equal_endpoints_with_an_extra_reversal_are_different_work(self):
        self.assertIn("travel_px", compare(self.sample, dict(self.sample, travel_px=400)))

    def test_different_snap_target_is_different_work(self):
        self.assertIn("end_px", compare(self.sample, dict(self.sample, end_px=576)))

    def test_stationary_matched_steady_scroll_is_incomplete(self):
        row = dict(self.sample, end_px=0, travel_px=0)
        self.assertIn("travel_px", compare(row, dict(row)))

    def test_short_probe_requires_five_attached_cards(self):
        row = dict(self.sample, workload="short", end_px=8, travel_px=8, attached=4)
        self.assertIn("attached", compare(row, dict(row)))

    def test_all_prescribed_content_changes_must_be_delivered_without_scrolling(self):
        for workload, updates in (("change", 24), ("singleChange", 1)):
            with self.subTest(workload=workload):
                row = dict(self.sample, workload=workload, updates=updates, end_px=0, travel_px=0)
                self.assertEqual([], compare(row, dict(row)))
                row["updates"] = 0
                self.assertIn("updates", compare(row, dict(row)))

    def test_deep_jump_requires_every_logical_window_change(self):
        row = dict(self.sample, workload="jump", end_px=3840, travel_px=3840)
        self.assertIn("travel_px", compare(row, dict(row)))

    def test_matching_reversal_endpoints_require_the_same_turning_point(self):
        reverse = dict(self.sample, workload="reverse", turn_px=192)
        self.assertIn("turn_px", compare(reverse, dict(reverse, turn_px=-192)))

    def test_two_stationary_reversals_do_not_satisfy_the_requested_distance(self):
        row = dict(self.sample, workload="reverse", start_px=0, end_px=0, turn_px=0, travel_px=0)
        self.assertIn("travel_px", compare(row, dict(row)))
        self.assertIn("turn_px", compare(row, dict(row)))

    def test_legitimate_reversal_turns_at_the_circular_seam(self):
        row = dict(self.sample, scene="carousel", workload="reverse", start_px=76608,
                   end_px=76608, turn_px=0, travel_px=384)
        self.assertEqual([], compare(row, dict(row)))

    def test_matching_fling_no_ops_are_rejected_for_both_scenes(self):
        for scene in ("list", "carousel"):
            with self.subTest(scene=scene):
                row = dict(self.sample, scene=scene, workload="fling", start_px=0, end_px=0, travel_px=0)
                self.assertIn("travel_px", compare(row, dict(row)))

    def test_fling_must_actually_land_forward_after_crossing_the_seam(self):
        row = dict(self.sample, scene="carousel", workload="fling", start_px=76608,
                   end_px=192, travel_px=384)
        self.assertEqual([], compare(row, dict(row)))
        row["end_px"] = row["start_px"]
        self.assertIn("end_px", compare(row, dict(row)))

    def test_touch_drag_and_reversal_require_real_content_travel(self):
        for case, travel, end in (("touchDrag", 96, 96), ("touchReverse", 192, 0)):
            with self.subTest(case=case):
                row = dict(self.sample, workload=case, end_px=end, travel_px=travel, turn_px=96,
                           input_dispatch="MotionEvent", prime_travel_px=13)
                self.assertEqual([], compare(row, dict(row, prime_travel_px=20)))
                self.assertIn("travel_px", compare(dict(row, travel_px=0), row))
                self.assertIn("input_dispatch", compare(dict(row, input_dispatch="scrollBy"), row))
                self.assertIn("prime_travel_px", compare(dict(row, prime_travel_px=0), row))

    def test_nested_touch_reversal_requires_a_stationary_sibling_and_vertical_parent(self):
        row = dict(self.sample, workload="nestedTouchReverse", scene="carousel", end_px=0,
                   travel_px=192, turn_px=96, input_dispatch="MotionEvent", prime_travel_px=17,
                   sibling_travel_px=0, parent_travel_px=0)
        self.assertEqual([], compare(row, row))
        self.assertIn("sibling_travel_px", compare(dict(row, sibling_travel_px=8), row))
        self.assertIn("parent_travel_px", compare(dict(row, parent_travel_px=8), row))
        self.assertIn("turn_px", compare(dict(row, turn_px=8), row))

    def test_dropped_frame_reports_invalidate_timing(self):
        self.assertIn("dropped_reports", compare(self.sample, dict(self.sample, dropped_reports=2)))

    def test_missing_frame_timing_is_rejected(self):
        self.assertIn("frames", compare(self.sample, dict(self.sample, frames=0)))

    def test_multi_frame_workload_requires_enough_frame_samples(self):
        self.assertIn("frames", compare(self.sample, dict(self.sample, frames=2)))

    def test_single_frame_operation_probe_can_have_one_sample(self):
        probe = dict(self.sample, workload="short", frames=1, attached=5, end_px=8, travel_px=8)
        self.assertEqual([], compare(probe, dict(probe)))

    def test_runner_preserves_mismatched_raw_trials_and_returns_failure(self):
        status, trials = self.run_pairs([{}, {"travel_px": 400}])
        self.assertEqual(1, status)
        self.assertEqual(2, len(trials))
        self.assertFalse(trials[0]["comparable"])
        self.assertEqual(["travel_px"], trials[1]["comparison_failures"])

    def test_missing_frame_duration_is_a_timing_failure(self):
        self.assertIn("invalid_reports", compare(self.sample, dict(self.sample, invalid_reports=1)))

    def test_replacement_pair_keeps_invalid_attempts_and_meets_the_sample_count(self):
        status, trials = self.run_pairs([{"invalid_reports": 1}, {}, {}, {}])
        self.assertEqual(0, status)
        self.assertEqual([False, False, True, True], [trial["comparable"] for trial in trials])

    def test_three_invalid_pairs_fail_and_preserve_all_six_rows(self):
        status, trials = self.run_pairs([{"frames": 0}] * 6)
        self.assertEqual(1, status)
        self.assertEqual([0, 0, 1, 1, 2, 2], [trial["attempt"] for trial in trials])
        self.assertFalse(any(trial["comparable"] for trial in trials))

    def test_device_failure_preserves_both_rows_and_fails_without_retry(self):
        status, trials = self.run_pairs([TrialError("Invalid card rectangle"), {}])
        self.assertEqual(1, status)
        self.assertEqual("Invalid card rectangle", trials[0]["trial_error"])
        self.assertEqual(["trial_error"], trials[1]["comparison_failures"])

    def test_raw_exception_command_and_stderr_are_not_exported(self):
        error = subprocess.CalledProcessError(7, ["adb", "private-command"], stderr="private-stderr")
        status, trials = self.run_pairs([RuntimeError("private-message"), error])
        self.assertEqual(1, status)
        self.assertEqual(["Trial failed", "adb exited (7)"], [row["trial_error"] for row in trials])

    def test_adb_disconnect_and_timeout_preserve_both_raw_trials(self):
        disconnect = subprocess.CalledProcessError(1, ["adb", "shell"], stderr="device offline")
        timeout = subprocess.TimeoutExpired(["adb", "logcat"], 90)
        status, trials = self.run_pairs([disconnect, timeout])
        self.assertEqual(1, status)
        self.assertIn("device offline", trials[0]["trial_error"])
        self.assertIn("timed out", trials[1]["trial_error"])
        self.assertFalse(any(trial["comparable"] for trial in trials))

    def test_carousel_only_cannot_succeed_without_running_a_requested_list_probe(self):
        with self.assertRaises(SystemExit):
            self.run_pairs([], scene="carousel", workload="short")

    def test_change_count_is_part_of_the_work(self):
        self.assertIn("updates", compare(self.sample, dict(self.sample, updates=1)))

    def test_page_holder_pairs_use_the_carousel_and_configured_parchment_tile_budget(self):
        options = ("--control", "page", "--cache-size", "6")
        left = {"scene": "carousel", "engine": "parchment", "visible_accessible_cards": 3, "cache_size": 6}
        right = dict(left, engine="page")
        status, _ = self.run_pairs([left, right], *options, scene="carousel")
        self.assertEqual(0, status)
        self.assertEqual([("carousel", "parchment", "steady", 6, True),
                          ("carousel", "page", "steady", None, True)],
                         self.trial_arguments)

    def test_unmatched_inner_accessibility_nodes_fail_a_page_comparison(self):
        left = dict(self.sample, scene="carousel", engine="page", visible_accessible_cards=2)
        right = dict(left, engine="parchment", visible_accessible_cards=3)
        self.assertIn("visible_accessible_cards", compare(left, right))

    def test_requested_cache_size_must_match_the_capacity_supported_by_the_apk(self):
        candidate = dict(self.sample, requested_cache_size=6, cache_size=6)
        self.assertEqual([], compare(candidate, self.sample))
        baseline = dict(candidate, cache_size=0)
        self.assertIn("cache_size", compare(baseline, self.sample))

    def test_page_control_rejects_list_trials(self):
        with self.assertRaises(SystemExit):
            self.run_pairs([], "--control", "page")

    def test_page_control_rejects_fling_with_a_different_snap_distance(self):
        with self.assertRaises(SystemExit):
            self.run_pairs([], "--control", "page", scene="carousel", workload="fling")

    def run_pairs(self, results, *extra_args, scene="list", workload="steady"):
        with tempfile.TemporaryDirectory() as directory:
            base = Path(directory)
            apk = base / "test.apk"
            output = base / "raw.jsonl"
            apk.write_bytes(b"fixture")
            args = ["runner", "--serial", "test", "--label", "fixture", "--apk", str(apk),
                    "--output", str(output), "--repetitions", "1", "--warmups", "0",
                    "--scene", scene, "--workload", workload, *extra_args]
            with (patch("sys.argv", args), patch("scroll_benchmark.Device") as device,
                  contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO())):
                device.return_value.run.return_value = "Success"
                device.return_value.trial.side_effect = [
                    result if isinstance(result, Exception) else dict(self.sample, **result)
                    for result in results
                ]
                status = main()
                self.trial_arguments = [call.args for call in device.return_value.trial.call_args_list]
            rows = [json.loads(row) for row in output.read_text().splitlines()]
            return status, rows


if __name__ == "__main__":
    unittest.main()
