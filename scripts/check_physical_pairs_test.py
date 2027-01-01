# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import math
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest

import check_physical_pairs as pairs


ARCHIVE = Path(__file__).resolve().parents[1] / "benchmark/results/release-suite"
ARCHIVE_TRACK = "baseline-3.0.0"
CURRENT_TRACK = "baseline-3.1.0"


def captures(rate):
    return (
        ARCHIVE / f"physical-{rate}hz-candidate-and-recycler.jsonl",
        ARCHIVE / f"physical-{rate}hz-{ARCHIVE_TRACK}.jsonl",
    )


class PhysicalPairTest(unittest.TestCase):
    def setUp(self):
        self.candidate, self.baseline = [pairs.suite.load_jsonl([file]) for file in captures(60)]

    def check(self):
        pairs.check(self.candidate, self.baseline, 60, baseline_track=ARCHIVE_TRACK)

    def current_fixture(self, mode):
        for row in self.candidate + self.baseline:
            row["inputMode"] = mode
        for row in self.baseline:
            if row["artifactTrack"] == ARCHIVE_TRACK:
                row["artifactTrack"] = CURRENT_TRACK

    def test_non_archive_commands_require_an_explicit_track_even_for_copies(self):
        with TemporaryDirectory() as directory:
            candidate, baseline = [Path(directory) / path.name for path in captures(60)]
            for target, source in zip((candidate, baseline), captures(60), strict=True):
                target.write_bytes(source.read_bytes())
            command = [sys.executable, pairs.__file__, "--refresh-rate", "60"]
            for files in ((candidate, baseline), (captures(60)[0], baseline), (candidate, captures(60)[1])):
                with self.subTest(files=files):
                    result = subprocess.run([*command, *files], text=True, capture_output=True)
                    self.assertEqual(2, result.returncode)
                    self.assertIn("--baseline-track", result.stderr)
                    self.assertFalse(result.stdout)

    def test_archived_commands_keep_the_original_track_and_announce_it(self):
        for rate, axes in ((60, []), (120, ["--release-axes"])):
            command = [sys.executable, pairs.__file__, "--refresh-rate", str(rate), *axes, *captures(rate)]
            with self.subTest(rate=rate):
                result = subprocess.run(command, text=True, capture_output=True)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertIn(ARCHIVE_TRACK, result.stderr)

    def test_explicit_track_cannot_be_overridden_by_the_input(self):
        for args in (["--baseline-track", "candidate"], ["--baseline-track", CURRENT_TRACK]):
            command = [sys.executable, pairs.__file__, "--refresh-rate", "60", *args, *captures(60)]
            with self.subTest(args=args):
                result = subprocess.run(command, text=True, capture_output=True)
                self.assertEqual(2, result.returncode)
                self.assertFalse(result.stdout)
        with self.assertRaisesRegex(ValueError, "baseline track"):
            pairs.check(self.candidate, self.baseline, 60, baseline_track="candidate")

    def test_current_track_requires_a_complete_matching_plan_in_both_input_modes(self):
        for mode in ("touch", "dpad"):
            with self.subTest(mode=mode):
                self.current_fixture(mode)
                pairs.check(self.candidate, self.baseline, 60, baseline_track=CURRENT_TRACK)
        with self.assertRaisesRegex(ValueError, "artifactTrack"):
            self.check()
        self.baseline[-2]["artifactTrack"] = ARCHIVE_TRACK
        with self.assertRaisesRegex(ValueError, "artifactTrack"):
            pairs.check(self.candidate, self.baseline, 60, baseline_track=CURRENT_TRACK)
        del self.baseline[-2:]
        with self.assertRaisesRegex(ValueError, "expected 200"):
            pairs.check(self.candidate, self.baseline, 60, baseline_track=CURRENT_TRACK)

    def test_current_pairs_reject_missing_or_different_input_modes_across_passes(self):
        self.current_fixture("touch")
        del self.baseline[1]["inputMode"]
        with self.assertRaisesRegex(ValueError, "inputMode"):
            pairs.check(self.candidate, self.baseline, 60, baseline_track=CURRENT_TRACK)
        for row in self.baseline:
            row["inputMode"] = "dpad"
        with self.assertRaisesRegex(ValueError, "inputMode"):
            pairs.check(self.candidate, self.baseline, 60, baseline_track=CURRENT_TRACK)
        for row in self.candidate + self.baseline:
            del row["inputMode"]
        with self.assertRaisesRegex(ValueError, "inputMode"):
            pairs.check(self.candidate, self.baseline, 60, baseline_track=CURRENT_TRACK)

    def test_old_archives_cannot_be_mixed_with_new_input_metadata(self):
        self.baseline[-1]["inputMode"] = "touch"
        with self.assertRaisesRegex(ValueError, "inputMode"):
            self.check()

    def test_archives_follow_the_exact_two_pass_plans(self):
        for rate, axes, count in ((60, [], 400), (120, ["--release-axes"], 540)):
            command = [sys.executable, pairs.__file__, "--refresh-rate", str(rate),
                       "--baseline-track", ARCHIVE_TRACK, *axes, *captures(rate)]
            result = subprocess.run(command, text=True, capture_output=True)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn(str(count), result.stdout)
        command = [sys.executable, pairs.__file__, "--refresh-rate", "120",
                   "--baseline-track", ARCHIVE_TRACK, *captures(120)]
        result = subprocess.run(command, text=True, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("expected 200", result.stderr)

    def test_consuming_only_whole_pairs_can_still_lose_an_iteration(self):
        del self.candidate[:2]
        self.assertTrue(pairs.suite.validate_records(self.candidate)["valid"])
        with self.assertRaisesRegex(ValueError, "expected 200"):
            self.check()

    def test_reordered_or_repeated_rows_cannot_fill_a_missing_slot(self):
        self.candidate[:2] = reversed(self.candidate[:2])
        with self.assertRaisesRegex(ValueError, "orderIndex|artifactTrack"):
            self.check()
        self.candidate[:2] = self.candidate[4:6]
        with self.assertRaisesRegex(ValueError, "iteration"):
            self.check()

    def test_one_changed_field_invalidates_a_complete_pair(self):
        original = self.candidate[1]
        for field, value in (
            ("iteration", False), ("engine", "parchment"), ("runKind", "warm"),
            ("fontScale", True), ("contentProfile", "variable-text"), ("workload", "edge-stretch"),
            ("cacheSize", 3), ("prefetchCount", 0), ("geometryParity", False),
            ("environment", "emulator"), ("motionMode", "ci-deterministic"), ("animationScale", 2),
            ("requestedRefreshRateHz", None), ("refreshRateHz", 89.9), ("refreshRateHz", float("nan")),
            ("thermalStatus", "LIGHT"), ("droppedFrames", 1), ("targetSdk", 36),
            ("sdkInt", 33), ("apkSha256", "1" * 64), ("scrollDistancePx", 191),
            ("p50Ms", float("inf")), ("p50Ms", 0), ("p95Ms", 0), ("inputToVisibleMs", None),
            ("pssKb", float("nan")), ("pssKb", 0), ("overrunCount", 0.5),
        ):
            with self.subTest(field=field, value=value):
                self.candidate[1] = dict(original, **{field: value})
                with self.assertRaisesRegex(ValueError, field):
                    self.check()

    def test_a_consistent_second_pass_must_match_the_first_device_and_its_travel(self):
        for row in self.baseline:
            row["fingerprint"] = "another build"
        with self.assertRaisesRegex(ValueError, "fingerprint"):
            self.check()
        for row in self.baseline:
            row["fingerprint"] = self.candidate[0]["fingerprint"]
            row["scrollDistancePx"] += 1
        with self.assertRaisesRegex(ValueError, "scrollDistancePx"):
            self.check()

    def test_reusing_the_same_apk_or_an_unknown_build_is_not_a_comparison(self):
        for value in (self.candidate[0]["apkSha256"], "missing"):
            for row in self.baseline:
                row["apkSha256"] = value
            with self.assertRaisesRegex(ValueError, "apkSha256"):
                self.check()

    def test_90_hz_is_outside_a_120_hz_physical_run(self):
        candidate, baseline = [pairs.suite.load_jsonl([file]) for file in captures(120)]
        candidate[0]["refreshRateHz"] = 90
        self.assertTrue(pairs.suite.validate_records(candidate, expected_refresh_rate_hz=120)["valid"])
        with self.assertRaisesRegex(ValueError, "refreshRateHz"):
            pairs.check(candidate, baseline, 120, baseline_track=ARCHIVE_TRACK, release_axes=True)

    def test_nominal_refresh_allows_fractional_reporting_but_not_an_emulator_model(self):
        for row in self.candidate + self.baseline:
            row["refreshRateHz"] = 59.94
        self.check()
        for row in self.candidate + self.baseline:
            row["deviceModel"] = "sdk_gphone64_arm64"
        with self.assertRaisesRegex(ValueError, "deviceModel"):
            self.check()

    def test_each_pass_requires_strictly_less_than_half_a_hertz_of_error(self):
        for rate in (60, 120):
            candidate, baseline = [pairs.suite.load_jsonl([file]) for file in captures(rate)]
            options = dict(baseline_track=ARCHIVE_TRACK, release_axes=rate == 120)
            for track, rows in (("candidate", candidate), (ARCHIVE_TRACK, baseline)):
                for boundary in (rate - 0.5, rate + 0.5):
                    with self.subTest(track=track, boundary=boundary):
                        original = rows[-1]["refreshRateHz"]
                        rows[-1]["refreshRateHz"] = math.nextafter(boundary, rate)
                        pairs.check(candidate, baseline, rate, **options)
                        rows[-1]["refreshRateHz"] = boundary
                        with self.assertRaisesRegex(ValueError, f"{track} row {len(rows)}: refreshRateHz"):
                            pairs.check(candidate, baseline, rate, **options)
                        rows[-1]["refreshRateHz"] = original
