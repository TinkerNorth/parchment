# SPDX-License-Identifier: Apache-2.0
"""Run the shell sampler on a host with scripted clocks and a log sink on stderr."""

import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


HERE = Path(__file__).resolve().parent
NONCE = "0123456789abcdef" * 2
LABEL = f"begin-A-{NONCE}"
TIMES = "1000000001 2000000002 3000000003 3000000004 2000000005 1000000006"


class ClockTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        folder = tempfile.TemporaryDirectory()
        cls.addClassCleanup(folder.cleanup)
        cls.binary = Path(folder.name) / "clock"
        subprocess.run([
            "cc", "-std=c17", "-D_POSIX_C_SOURCE=200809L", "-Wall", "-Wextra", "-Werror",
            "-Wpedantic", "-Wconversion", "-Wshadow",
            "-I", HERE / "clock_test", HERE / "clock.c", "-o", cls.binary,
        ], check=True, timeout=30)

    def check(self, status, *args, fault="", times=None):
        result = subprocess.run([self.binary, *args], capture_output=True, timeout=5,
                                env={**os.environ, "FAULT": fault})
        self.assertEqual(result.returncode, status, result.stderr)
        logged = status not in (2, 3) or fault == "post"
        marker = f"4 ParchmentCheck {args[0]}\n" if logged else ""
        self.assertEqual(result.stderr, marker.encode())
        line = f"{args[0]} 1234 100 {times}\n" if times else ""
        self.assertEqual(result.stdout, line.encode())

    def test_documented_digest_matches_the_source(self):
        digest = hashlib.sha256((HERE / "clock.c").read_bytes()).hexdigest()
        self.assertIn(digest + "  clock.c", (HERE / "README.md").read_text(encoding="utf-8"))

    def test_one_exact_marker_between_forward_and_reverse_clock_reads(self):
        for label in (LABEL, f"end-9_-{'x' * 61}-{NONCE}", f"begin-7{'-' * 63}-{NONCE}"):
            self.check(0, label, times=TIMES)

    def test_equal_readings_are_valid(self):
        self.check(0, LABEL, fault="equal",
                   times="1000000001 2000000001 3000000001 3000000001 2000000001 1000000001")

    def test_int64_limit_includes_the_fractional_second(self):
        self.check(0, LABEL, fault="limit", times=" ".join(["9223372036854775807"] * 6))
        self.check(3, LABEL, fault="overflow")

    def test_invalid_command_or_uid_writes_nothing(self):
        self.check(2)
        self.check(2, LABEL, "extra")
        self.check(2, LABEL, fault="root")
        self.check(2, LABEL, fault="app")
        for label in ("wrong-marker", "end-", "begin-A", LABEL[:-1], LABEL + "f",
                      LABEL[:-1] + "A", f"start-A-{NONCE}"):
            with self.subTest(label=label):
                self.check(2, label)
        for name in ("", "-a", "_a", "a b", "a\n", "aé", "a.", "a/", "a" * 65):
            with self.subTest(name=name):
                self.check(2, f"begin-{name}-{NONCE}")

    def test_invalid_tick_rate_or_clock_stops_before_logging(self):
        for fault in ("ticks", "sysconf", "read", "negative"):
            with self.subTest(fault=fault):
                self.check(3, LABEL, fault=fault)

    def test_a_clock_failure_after_logging_invalidates_the_marker(self):
        self.check(3, LABEL, fault="post")

    def test_only_log_result_one_is_success(self):
        for fault in ("denied", "dropped", "unexpected"):
            with self.subTest(fault=fault):
                self.check(4, LABEL, fault=fault)

    def test_each_regressing_clock_invalidates_the_record(self):
        for fault in ("wall", "boot", "mono"):
            with self.subTest(fault=fault):
                self.check(5, LABEL, fault=fault)

    def test_output_failure_invalidates_even_a_complete_line(self):
        self.check(6, LABEL, fault="print")
        self.check(6, LABEL, fault="flush", times=TIMES)
