# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for scripts/verify_process_death.py."""

from __future__ import annotations

from pathlib import Path
import sys
import unittest

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from verify_process_death import parse_single_pid, verify_pid_transition


class VerifyProcessDeathTest(unittest.TestCase):
    def test_parse_single_pid_accepts_positive_integer_and_rejects_malformed(self) -> None:
        self.assertEqual(parse_single_pid("12345\n", "pkg"), 12345)
        for bad in ("", "   ", "12 34", "abc", "0", "-5"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                parse_single_pid(bad, "pkg")

    def test_verify_pid_transition_requires_distinct_positive_pids(self) -> None:
        verify_pid_transition(1001, 2002, "pkg")
        with self.assertRaisesRegex(ValueError, "not killed"):
            verify_pid_transition(1001, 1001, "pkg")
        with self.assertRaisesRegex(ValueError, "positive"):
            verify_pid_transition(0, 2002, "pkg")


if __name__ == "__main__":
    unittest.main()
