# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for scripts/run_c_coverage.py."""

from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import run_c_coverage

REPO_ROOT = Path(__file__).resolve().parents[1]


class RunCCoverageUnitTest(unittest.TestCase):
    def test_parse_llvm_cov_summary_matches_repo_relative_path(self) -> None:
        payload = {
            "data": [
                {
                    "files": [
                        {
                            "filename": "/tmp/checkout/adpf/src/main/cpp/parchment_adpf.c",
                            "summary": {
                                "lines": {"count": 200, "covered": 198, "percent": 99.0},
                                "branches": {"count": 120, "covered": 117, "percent": 97.5},
                                "regions": {"count": 220, "covered": 215, "percent": 97.73},
                                "functions": {"count": 10, "covered": 10, "percent": 100.0},
                            },
                        }
                    ]
                }
            ]
        }
        metrics = run_c_coverage.parse_llvm_cov_summary(
            payload, "adpf/src/main/cpp/parchment_adpf.c"
        )
        self.assertEqual(metrics["lines"], {"covered": 198, "total": 200, "percent": 99.0})
        self.assertEqual(metrics["branches"], {"covered": 117, "total": 120, "percent": 97.5})
        self.assertEqual(metrics["regions"], {"covered": 215, "total": 220, "percent": 97.73})
        self.assertEqual(metrics["functions"], {"covered": 10, "total": 10, "percent": 100.0})

    def test_extract_llvm_cov_line_coverage_parses_segments_and_branches(self) -> None:
        file_entry = {
            "segments": [
                [10, 1, 5, True, True, False],
                [10, 12, 2, True, False, False],
                [11, 1, 0, True, True, False],
                [12, 1, 9, False, False, False],
                [13, 1, 9, True, True, True],
            ],
            "branches": [
                [10, 4, 10, 12, 3, 2, 0, 0, 4],
                [11, 4, 11, 12, 0, 1, 0, 0, 4],
            ],
        }
        line_cov = run_c_coverage.extract_llvm_cov_line_coverage(file_entry)
        self.assertEqual(line_cov["10"], {"hits": 5, "branches_covered": 2, "branches_total": 2})
        self.assertEqual(line_cov["11"], {"hits": 0, "branches_covered": 1, "branches_total": 2})
        self.assertNotIn("12", line_cov)
        self.assertNotIn("13", line_cov)

    def test_parse_llvm_cov_summary_rejects_missing_target(self) -> None:
        payload = {"data": [{"files": [{"filename": "/other.c", "summary": {}}]}]}
        with self.assertRaisesRegex(ValueError, "parchment_adpf.c"):
            run_c_coverage.parse_llvm_cov_summary(payload, "adpf/src/main/cpp/parchment_adpf.c")

    def test_evaluate_thresholds_reports_every_failing_dimension(self) -> None:
        per_file = {
            "adpf/src/main/cpp/parchment_adpf.c": {
                "lines": {"covered": 97, "total": 100, "percent": 97.0},
                "branches": {"covered": 94, "total": 100, "percent": 94.0},
                "regions": {"covered": 96, "total": 100, "percent": 96.0},
                "functions": {"covered": 9, "total": 10, "percent": 90.0},
            }
        }
        failures = run_c_coverage.evaluate_thresholds(per_file, run_c_coverage.DEFAULT_THRESHOLDS)
        self.assertEqual(len(failures), 3)
        joined = "\n".join(failures)
        self.assertIn("line coverage 97.00%", joined)
        self.assertIn("branch coverage 94.00%", joined)
        self.assertIn("function coverage 90.00%", joined)

    def test_aggregate_metrics_combines_counts_across_files(self) -> None:
        per_file = {
            "a.c": {
                "lines": {"covered": 90, "total": 100, "percent": 90.0},
                "branches": {"covered": 50, "total": 50, "percent": 100.0},
                "regions": {"covered": 100, "total": 100, "percent": 100.0},
                "functions": {"covered": 5, "total": 5, "percent": 100.0},
            },
            "b.c": {
                "lines": {"covered": 100, "total": 100, "percent": 100.0},
                "branches": {"covered": 45, "total": 50, "percent": 90.0},
                "regions": {"covered": 90, "total": 100, "percent": 90.0},
                "functions": {"covered": 5, "total": 5, "percent": 100.0},
            },
        }
        totals = run_c_coverage.aggregate_metrics(per_file)
        self.assertEqual(totals["lines"], {"covered": 190, "total": 200, "percent": 95.0})
        self.assertEqual(totals["branches"], {"covered": 95, "total": 100, "percent": 95.0})
        self.assertEqual(totals["regions"], {"covered": 190, "total": 200, "percent": 95.0})
        self.assertEqual(totals["functions"], {"covered": 10, "total": 10, "percent": 100.0})

    def test_resolve_llvm_tool_prefers_xcrun_on_macos_and_versioned_on_linux(self) -> None:
        with patch("run_c_coverage.shutil.which", side_effect=lambda name: "/usr/bin/xcrun" if name == "xcrun" else None):
            self.assertEqual(
                run_c_coverage._resolve_llvm_tool("llvm-cov", "21", "darwin"),
                ("/usr/bin/xcrun", "llvm-cov"),
            )
        with patch("run_c_coverage.shutil.which", side_effect=lambda name: "/usr/bin/llvm-cov-18" if name == "llvm-cov-18" else None):
            self.assertEqual(
                run_c_coverage._resolve_llvm_tool("llvm-cov", "18", "linux"),
                ("/usr/bin/llvm-cov-18",),
            )
        with (
            patch("run_c_coverage.shutil.which", return_value=None),
            patch("run_c_coverage.os.access", return_value=False),
            self.assertRaisesRegex(RuntimeError, "llvm-cov"),
        ):
            run_c_coverage._resolve_llvm_tool("llvm-cov", "18", "linux")

    def test_end_to_end_native_c_coverage_and_json_report(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            out_json = Path(directory) / "c-coverage.json"
            exit_code = run_c_coverage.main(["--repo-root", str(REPO_ROOT), "--json-out", str(out_json)])
            self.assertEqual(exit_code, 0)
            payload = json.loads(out_json.read_text(encoding="utf-8"))
            self.assertTrue(payload["passed"])
            self.assertEqual(payload["language"], "c")
            self.assertEqual(payload["tool"], "llvm-cov")
            for relpath in ("adpf/src/main/cpp/parchment_adpf.c", "checks/mosaic-trial/clock.c"):
                self.assertIn(relpath, payload["files"])
                metrics = payload["files"][relpath]
                self.assertGreaterEqual(metrics["lines"]["percent"], 98.0)
                self.assertGreaterEqual(metrics["branches"]["percent"], 95.0)
                self.assertGreaterEqual(metrics["regions"]["percent"], 95.0)
                self.assertEqual(metrics["functions"]["percent"], 100.0)


if __name__ == "__main__":
    unittest.main()
