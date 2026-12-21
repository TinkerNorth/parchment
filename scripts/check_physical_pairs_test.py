# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

from pathlib import Path
import subprocess
import sys
import unittest

import check_physical_pairs as pairs


ARCHIVE = Path(__file__).resolve().parents[1] / "benchmark/results/release-suite"


def captures(rate):
    return (
        ARCHIVE / f"physical-{rate}hz-candidate-and-recycler.jsonl",
        ARCHIVE / f"physical-{rate}hz-baseline-3.0.0.jsonl",
    )


class PhysicalPairTest(unittest.TestCase):
    def setUp(self):
        self.candidate, self.baseline = [pairs.suite.load_jsonl([file]) for file in captures(60)]

    def check(self):
        pairs.check(self.candidate, self.baseline, 60)

    def test_archives_follow_the_exact_two_pass_plans(self):
        for rate, axes, count in ((60, [], 400), (120, ["--release-axes"], 540)):
            command = [sys.executable, pairs.__file__, "--refresh-rate", str(rate), *axes, *captures(rate)]
            result = subprocess.run(command, text=True, capture_output=True)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn(str(count), result.stdout)
        command = [sys.executable, pairs.__file__, "--refresh-rate", "120", *captures(120)]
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
        for field, value in (
            ("iteration", False), ("engine", "parchment"), ("runKind", "warm"),
            ("fontScale", True), ("contentProfile", "variable-text"), ("workload", "edge-stretch"),
            ("cacheSize", 3), ("prefetchCount", 0), ("geometryParity", False),
            ("environment", "emulator"), ("motionMode", "ci-deterministic"), ("animationScale", 2),
            ("requestedRefreshRateHz", None), ("refreshRateHz", 89.9), ("refreshRateHz", float("nan")),
            ("thermalStatus", "LIGHT"), ("droppedFrames", 1), ("targetSdk", 36),
            ("sdkInt", 33), ("apkSha256", "1" * 64), ("scrollDistancePx", 191),
            ("p50Ms", float("inf")), ("p95Ms", 0), ("inputToVisibleMs", None),
            ("pssKb", float("nan")), ("overrunCount", 0.5),
        ):
            with self.subTest(field=field, value=value):
                original = self.candidate[1]
                self.candidate[1] = dict(original, **{field: value})
                with self.assertRaisesRegex(ValueError, field):
                    self.check()
                self.candidate[1] = original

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
            pairs.check(candidate, baseline, 120, release_axes=True)

    def test_nominal_refresh_allows_fractional_reporting_but_not_an_emulator_model(self):
        for row in self.candidate + self.baseline:
            row["refreshRateHz"] = 59.94
        self.check()
        for row in self.candidate + self.baseline:
            row["deviceModel"] = "sdk_gphone64_arm64"
        with self.assertRaisesRegex(ValueError, "deviceModel"):
            self.check()
