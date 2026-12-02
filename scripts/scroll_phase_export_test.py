# SPDX-License-Identifier: Apache-2.0
import unittest
from scroll_phase_export import public_trial


class ExportTest(unittest.TestCase):
    def test_relative_timestamps_and_tokens_preserve_presentation_and_remove_device_details(self):
        source = dict(serial="do-not-export", fingerprint="public-build", host="user-home",
                      comparable=True, comparison_failures=[], engine="parchment", workload="touchDrag",
                      boot_minus_monotonic_ns=200, hold_start_ns=1400, up_ns=1700,
                      presentations_during_hold=0, after_final_change_during_hold=0,
                      visible_latency_ns=[20], phase={"action": [[0, 1220, 6, 0, 1222]],
                      "draw": [[1000, 6, 0]], "frame": [[1000, 987654321, 990, 10]]})
        safe = public_trial(source, {987654321: 1240}, 0)
        self.assertNotIn("serial", safe)
        self.assertNotIn("host", safe)
        self.assertEqual(safe["phase"]["action"], [[0, 30, 6, 0, 32]])
        self.assertEqual(safe["phase"]["draw"], [[10, 6, 0]])
        self.assertEqual(safe["phase"]["frame"], [[10, 1, 0, 10]])
        self.assertEqual(safe["phase"]["surface"], [[1, 50]])
        self.assertEqual(safe["hold_start_ns"], 210)
        self.assertEqual(safe["boot_minus_monotonic_ns"], 0)
        self.assertEqual(safe["attempt"], 0)

    def test_failed_trials_keep_the_arm_and_failure_without_logcat_or_host_diagnostics(self):
        source = dict(comparable=False, comparison_failures=[
            "base/recycler: missing FrameMetrics for draw 930000000000",
            "base/parchment: missing display frame for hold classification: 36549",
            "candidate/parchment: adb -s PRIVATE_SERIAL /Users/person/path"])
        self.assertEqual(public_trial(source, {}, 1)["comparison_failures"],
                         ["base/recycler: missing FrameMetrics for draw",
                          "base/parchment: missing display frame for hold classification",
                          "candidate/parchment: trial error"])

    def test_missing_window_reports_preserve_relative_draws_and_application_counters(self):
        row = dict(comparable=False, comparison_failures=["base/parchment: frame reports"],
                   boot_minus_monotonic_ns=200, hold_start_ns=0, up_ns=0,
                   phase={"draw": [[1000, 60, 0]], "action": [[0, 1190, 60, 0, 1192]],
                          "ordinal": [[0, 60, 3, 3, 3, 900, 800, 0]]})
        phase = public_trial(row, {}, 0)["phase"]
        self.assertEqual(phase["frame"], [])
        self.assertEqual(phase["surface"], [])
        self.assertEqual(phase["draw"], [[0, 60, 0]])
        self.assertEqual(phase["action"], [[0, -10, 60, 0, -8]])
        self.assertEqual(phase["ordinal"], row["phase"]["ordinal"])

    def test_offline_verifier_detects_changed_public_presentation_timestamp(self):
        from scroll_phase_export import verify_presentations
        row = dict(visible_latency_ns=[20], hold_start_ns=0, comparable=True, phase={
            "frame": [[10, 1, 0]], "action": [[0, 30, 6, 0, 32]], "draw": [[10, 6, 0]],
            "surface": [[1, 51]]})
        with self.assertRaisesRegex(ValueError, "delays"):
            verify_presentations(row)

    def test_unpaired_result_is_preserved_as_an_interruption_with_no_claimed_display_endpoint(self):
        from scroll_phase_export import interrupted_trial
        raw = dict(engine="parchment", workload="jump", end_px=3840, boot_minus_monotonic_ns=200,
                   hold_start_ns=0, up_ns=0, phase={"frame": [[1000, 9876, 990]], "draw": [[1000, 6, 0]],
                   "action": [[0, 1220, 6, 0, 1222]]})
        prior = {"base": dict(apk_sha256="abc", fingerprint="build", producer_gap_ms=None)}
        missing = interrupted_trial(raw, "jump-0-0-base-parchment", prior)
        safe = public_trial(missing, {}, 0)
        self.assertFalse(safe["comparable"])
        self.assertEqual(safe["collection_status"], "interrupted before pair completion")
        self.assertEqual(safe["comparison_failures"], ["incomplete block"])
        self.assertEqual(safe["phase"]["surface"], [[1, "unresolved"]])
        self.assertNotIn("visible_latency_ns", safe)
