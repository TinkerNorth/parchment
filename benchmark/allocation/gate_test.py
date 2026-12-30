#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Checks the allocation probe protocol and the pinned workload inventory."""

from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import gate


class AllocationTest(unittest.TestCase):
    def setUp(self):
        self.lines = []
        for row in gate.REFERENCE["benchmarks"]:
            for value in (20, 5, 3, 4, 10):
                iters = row["iters"]
                self.lines.append(f'{row["name"]} {iters // 5} {iters} {value * iters} 0')

    def test_reports_all_baseline_names_and_medians_using_independent_trial_orders(self):
        for i, allocated in enumerate((3, 10, 1, 4, 2)):
            self.lines[i] = self.lines[i][:-1] + str(allocated)
        rows = gate.summarize(self.lines)
        self.assertEqual([row["name"] for row in gate.REFERENCE["benchmarks"]],
                         [row["name"] for row in rows])
        self.assertEqual(5, rows[0]["trials"])
        self.assertEqual([3, 10, 1, 4, 2], rows[0]["allocated_bytes_by_trial"])
        self.assertEqual(5.0, rows[0]["median_ns_per_op"])
        self.assertEqual(0.0001, rows[0]["min_bytes_per_op"])
        self.assertEqual(0.0003, rows[0]["median_bytes_per_op"])
        self.assertEqual(0.001, rows[0]["max_bytes_per_op"])

    def run_gate(self, report, lines, version="25.0.4.1"):
        options = ["-XX:-DoEscapeAnalysis"]
        if version == "21.0.7":
            options.append("-Xbatch")
        with patch.object(gate, "REPORT", report), patch("subprocess.run") as launch:
            launch.return_value.stdout = "\n".join([version, *lines])
            output = f"openjdk {version} 2026-08-18"
            java = "/gradle/toolchain with spaces/bin/java"
            with redirect_stdout(io.StringIO()), patch("subprocess.check_output", return_value=output) as probe:
                status = gate.main("locked classpath", java)
            probe.assert_called_once_with([java, "--version"], text=True)
            self.assertEqual(
                [java, *options, "-cp", "locked classpath", gate.MAIN],
                launch.call_args.args[0],
            )
            return status

    def test_emits_a_comparable_capture_and_preserves_a_failing_trial(self):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "out" / "capture.json"
            self.assertEqual(0, self.run_gate(report, self.lines))
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(["-XX:-DoEscapeAnalysis"], data["jvm_flags"])
            self.assertEqual("25.0.4.1", data["java_version"])
            for probe in data["benchmarks"]:
                self.assertEqual([0] * probe["trials"], probe["allocated_bytes_by_trial"])
            self.lines[0] = self.lines[0][:-1] + "1"
            self.assertEqual(1, self.run_gate(report, self.lines))
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual([1, 0, 0, 0, 0], data["benchmarks"][0]["allocated_bytes_by_trial"])
            self.assertEqual(0.0001, data["benchmarks"][0]["max_bytes_per_op"])

    def test_java_21_standalone_check_records_synchronous_compilation(self):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "capture.json"
            self.assertEqual(0, self.run_gate(report, self.lines, "21.0.7"))
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(["-XX:-DoEscapeAnalysis", "-Xbatch"], data["jvm_flags"])

    def test_optimized_probe_distinguishes_a_single_noisy_trial_from_a_nonzero_median(self):
        name = "compose_native.projected_bounds_12cards"
        trials = [i for i, line in enumerate(self.lines) if line.split()[0] == name]
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "capture.json"
            for version in ("21.0.7", "25.0.4.1"):
                with self.subTest(version=version):
                    lines = self.lines.copy()
                    lines[trials[0]] = lines[trials[0]][:-1] + "448"
                    self.assertEqual(0, self.run_gate(report, lines, version))
                    for i in trials[1:3]:
                        lines[i] = lines[i][:-1] + "1"
                    self.assertEqual(1, self.run_gate(report, lines, version))
                    data = json.loads(report.read_text(encoding="utf-8"))
                    probe = next(p for p in data["benchmarks"] if p["name"] == name)
                    self.assertEqual(0.0001, probe["median_bytes_per_op"])

    def test_an_aborted_capture_cannot_leave_a_stale_report(self):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "capture.json"
            report.write_text("stale", encoding="utf-8")
            with self.assertRaises(ValueError):
                self.run_gate(report, self.lines[:-1])
            self.assertFalse(report.exists())

    def test_incomplete_duplicate_or_malformed_capture_is_rejected(self):
        for lines in ([], self.lines[:-1], self.lines[5:], self.lines + self.lines[:5]):
            with self.subTest(length=len(lines)), self.assertRaises(ValueError):
                gate.summarize(lines)

    def test_wrong_workload_warmup_iterations_or_negative_counters_are_rejected(self):
        for token, bad in enumerate(("renamed", "0", "5000", "-1", "-1")):
            record = self.lines[0].split()
            record[token] = bad
            with self.subTest(token=token), self.assertRaises(ValueError):
                gate.summarize([" ".join(record), *self.lines[1:]])


if __name__ == "__main__":
    unittest.main()
