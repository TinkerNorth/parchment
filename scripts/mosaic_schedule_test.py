# SPDX-License-Identifier: Apache-2.0
"""Offline controls for planning sparse mosaic launches."""

from collections import Counter
from contextlib import redirect_stderr
import hashlib
import io
from itertools import groupby, permutations, product
import json
from pathlib import Path
import tempfile
import unittest

from mosaic_schedule import main, schedule


RENDERERS = {"View", "AndroidView", "groups", "items"}
RATES = (("60", (60,)), ("120", (120,)), ("both", (60, 120)))


class ScheduleTest(unittest.TestCase):
    def setUp(self):
        self.output = Path(self.enterContext(tempfile.TemporaryDirectory())) / "plan.jsonl"

    def assert_balanced(self, rows, labels):
        self.assertEqual(len(rows), len(labels))
        for row in rows:
            self.assertCountEqual(row, labels)
        for period in zip(*rows, strict=True):
            self.assertCountEqual(period, labels)
        neighbors = Counter(pair for row in rows for pair in zip(row, row[1:], strict=False))
        self.assertEqual(neighbors, Counter(permutations(labels, 2)))

    def test_each_square_balances_renderer_periods_and_ordered_neighbors(self):
        for hz, rates in RATES:
            strata = set(product(rates, ("cold", "warm")))
            cycle = len(strata)
            orders = []
            slots = schedule("pilot", 2 * cycle, hz)
            measured = (row for row in slots if row["phase"] == "measure")
            for number, group in groupby(measured, key=lambda row: row["round"]):
                self.assertEqual(number, len(orders) + 1)
                order = []
                for key, block in groupby(group, key=lambda row: (row["hz"], row["process"])):
                    order.append(key)
                    rows = list(block)
                    with self.subTest(hz=hz, square=number, stratum=key):
                        positions = [(s["block"], s["period"]) for s in rows]
                        self.assertEqual(positions, list(product(range(1, 5), repeat=2)))
                        labels = [s["renderer"] for s in rows]
                        self.assert_balanced([labels[i:i + 4] for i in range(0, 16, 4)], RENDERERS)
                orders.append(order)
            with self.subTest(hz=hz):
                self.assertEqual(len(orders), 2 * cycle)
                self.assert_balanced(orders[:cycle], strata)
                self.assert_balanced(orders[cycle:], strata)

    def test_distinct_launches_force_stop_only_for_cold_measurements_and_warm_primers(self):
        for hz, rates in RATES:
            with self.subTest(hz=hz):
                rows = list(schedule("D_2-pilot", 2, hz))
                self.assertEqual(len(rows), 96 * len(rates))
                self.assertEqual(len({id(row) for row in rows}), len(rows))
                for number, row in enumerate(rows, 1):
                    self.assertEqual(row["id"], f"D_2-pilot-{number:05d}")
                remaining = iter(rows)
                for first in remaining:
                    self.assertIs(first["forceStop"], True)
                    if first["process"] == "cold":
                        self.assertEqual(first["phase"], "measure")
                        continue
                    self.assertEqual((first["process"], first["phase"]), ("warm", "primer"))
                    measured = next(remaining, None)
                    self.assertIsNotNone(measured)
                    self.assertIs(measured["forceStop"], False)
                    expected = first | dict(id=measured["id"], phase="measure", forceStop=False)
                    self.assertEqual(measured, expected)

    def test_cli_reproduces_the_original_jsonl_bytes_and_iterator(self):
        # SHA-256 of the original hardware_schedule.py output, including the final newline.
        cases = (
            ("d1", 2, "60", "6c047c10e72efd4dc3c143fe3d69968267453edff84f0a6d02a49c36fc93f0d4"),
            ("D_2-pilot", 2, "120", "32357e2af4676c828df3e0b14a0e6a6c22131d3fdbe0c45b43febed9b2ab3000"),
            ("pilot", 4, "both", "57a2bc0652ac2295332fa4292d963b81da9757b8348830890f32b6856a31a2ba"),
        )
        for session, count, hz, digest in cases:
            with self.subTest(hz=hz):
                output = self.output.with_name(f"{hz}.jsonl")
                rate = [] if hz == "both" else ["--hz", hz]
                main(["--session", session, "--squares", str(count), *rate, str(output)])
                data = output.read_bytes()
                self.assertEqual(hashlib.sha256(data).hexdigest(), digest)
                self.assertEqual(list(map(json.loads, data.splitlines())), list(schedule(session, count, hz)))

    def test_cli_never_overwrites_existing_output(self):
        self.output.write_bytes(b"previous plan\n")
        with self.assertRaises(SystemExit) as rejected, redirect_stderr(io.StringIO()):
            main(["--session", "pilot", "--squares", "1", str(self.output)])
        self.assertEqual(rejected.exception.code, 2)
        self.assertEqual(self.output.read_bytes(), b"previous plan\n")

    def test_session_length_accounts_for_the_last_launch_number(self):
        session = "x" * 58
        main(["--session", session, "--squares", "1", str(self.output)])
        labels = {json.loads(line)["id"] for line in self.output.read_bytes().splitlines()}
        self.assertEqual(len(labels), 96)
        self.assertEqual({len(label) for label in labels}, {64})
        # Crossing 99,999 launches takes one more character from the session label.
        for hz, last in (("both", 1041), ("60", 2083), ("120", 2083)):
            with self.subTest(hz=hz):
                self.assertEqual(next(schedule(session, last, hz))["id"], session + "-00001")
                self.assertEqual(next(schedule(session[1:], last + 1, hz))["id"], session[1:] + "-00001")
                with self.assertRaises(ValueError):
                    next(schedule(session, last + 1, hz))

    def test_invalid_calls_fail_before_the_first_launch_or_output_file(self):
        requests = [
            ("pilot", 0, "60"), ("pilot", -1, "120"), ("pilot", 1.5, "both"), ("pilot", True, "60"),
            ("pilot", 1, "90"), ("pilot", 1, "60.0"), ("pilot", 1, "all"), ("x" * 58, 1042, "both"),
        ]
        for label in ("", "_x", "-x", "../lab", "x y", "café", "x\n", "x" * 59):
            requests.append((label, 1, "both"))
        for session, count, hz in requests:
            with self.subTest(session=session, count=count, hz=hz, entry="schedule"):
                with self.assertRaises(ValueError):
                    next(schedule(session, count, hz))
            with self.subTest(session=session, count=count, hz=hz, entry="cli"):
                with self.assertRaises(SystemExit) as rejected, redirect_stderr(io.StringIO()):
                    main([f"--session={session}", "--squares", str(count), "--hz", hz, str(self.output)])
                self.assertEqual(rejected.exception.code, 2)
                self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
