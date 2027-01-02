# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for scripts/run_python_coverage.py."""

from __future__ import annotations

import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

import run_python_coverage


class RunPythonCoverageUnitTest(unittest.TestCase):
    def test_resolve_suites_defaults_and_validates_names(self) -> None:
        all_suites = run_python_coverage.resolve_suites(None)
        self.assertEqual(all_suites, run_python_coverage.SUITES)

        subset = run_python_coverage.resolve_suites(["scripts,checks-mosaic-trial", "scripts"])
        self.assertEqual([suite.name for suite in subset], ["scripts", "checks-mosaic-trial"])

        with self.assertRaisesRegex(ValueError, "Unknown suite"):
            run_python_coverage.resolve_suites(["does-not-exist"])

        with self.assertRaisesRegex(ValueError, "No Python coverage suites"):
            run_python_coverage.resolve_suites([","])

    def test_discover_and_shard_only_descends_into_packages(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            suite_dir = root / "s"
            (suite_dir / "pkg").mkdir(parents=True)
            (suite_dir / "pkg" / "__init__.py").write_text("", encoding="utf-8")
            (suite_dir / "pkg" / "sub_test.py").write_text("", encoding="utf-8")
            (suite_dir / "not_pkg").mkdir()
            (suite_dir / "not_pkg" / "ignored_test.py").write_text("", encoding="utf-8")
            for idx in range(4):
                (suite_dir / f"m{idx}_test.py").write_text("", encoding="utf-8")

            spec = run_python_coverage.SuiteSpec("s", "s", "s")
            modules = run_python_coverage.discover_test_modules(root, spec)
            self.assertEqual(
                modules,
                ["m0_test", "m1_test", "m2_test", "m3_test", "pkg.sub_test"],
            )
            shards = run_python_coverage.build_shards(root, (spec,), jobs=2)
            self.assertEqual(len(shards), 2)
            flattened = [mod for _, bucket in shards for mod in bucket]
            self.assertCountEqual(flattened, modules)

    def test_normalize_coverage_json_computes_separate_line_and_branch_percents(self) -> None:
        raw = {
            "files": {
                "scripts/alpha.py": {
                    "summary": {
                        "num_statements": 100,
                        "covered_lines": 85,
                        "num_branches": 40,
                        "covered_branches": 30,
                        "percent_covered": 82.14,
                    },
                    "executed_lines": [1, 2],
                    "missing_lines": [3],
                    "executed_branches": [[2, 3]],
                    "missing_branches": [[2, 4]],
                },
                "scripts/alpha_test.py": {
                    "summary": {
                        "num_statements": 50,
                        "covered_lines": 50,
                        "num_branches": 10,
                        "covered_branches": 10,
                        "percent_covered": 100.0,
                    }
                },
                "checks/upgrade/beta.py": {
                    "summary": {
                        "num_statements": 100,
                        "covered_lines": 75,
                        "num_branches": 60,
                        "covered_branches": 40,
                        "percent_covered": 71.88,
                    }
                },
            }
        }
        report = run_python_coverage.normalize_coverage_json(
            raw,
            suites=("scripts", "checks-upgrade"),
            thresholds={"line": 80.0, "branch": 70.0},
        )
        self.assertEqual(report["file_count"], 2)
        self.assertNotIn("scripts/alpha_test.py", report["files"])
        self.assertEqual(report["files"]["scripts/alpha.py"]["executed_lines"], [1, 2])
        self.assertEqual(report["files"]["scripts/alpha.py"]["missing_branches"], [[2, 4]])
        self.assertEqual(report["totals"]["lines"], {"covered": 160, "total": 200, "percent": 80.0})
        self.assertEqual(report["totals"]["branches"], {"covered": 70, "total": 100, "percent": 70.0})
        self.assertTrue(report["passed"])
        self.assertEqual(report["failures"], [])

        rendered = run_python_coverage.format_report_summary(report)
        self.assertIn("Lines:     80.00% (160/200)", rendered)
        self.assertIn("Branches:  70.00% (70/100)", rendered)
        self.assertIn("checks/upgrade", rendered)

    def test_evaluate_thresholds_reports_line_and_branch_breaches(self) -> None:
        totals = {
            "lines": {"covered": 70, "total": 100, "percent": 70.0},
            "branches": {"covered": 50, "total": 100, "percent": 50.0},
            "combined_percent": 60.0,
        }
        failures = run_python_coverage.evaluate_thresholds(totals, {"line": 75.0, "branch": 60.0})
        self.assertEqual(len(failures), 2)
        self.assertIn("line coverage 70.00%", failures[0])
        self.assertIn("branch coverage 50.00%", failures[1])

    def test_synthetic_suite_runs_when_coverage_module_is_available(self) -> None:
        if importlib.util.find_spec("coverage") is None:
            self.skipTest("coverage module is not installed in the active interpreter")

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            pkg = root / "mini"
            pkg.mkdir()
            (pkg / "calc.py").write_text(
                "def classify(x: int) -> str:\n"
                "    if x > 0:\n"
                "        return 'pos'\n"
                "    return 'nonpos'\n",
                encoding="utf-8",
            )
            (pkg / "calc_test.py").write_text(
                "import unittest\n"
                "import calc\n"
                "class CalcTest(unittest.TestCase):\n"
                "    def test_both(self):\n"
                "        self.assertEqual(calc.classify(1), 'pos')\n"
                "        self.assertEqual(calc.classify(0), 'nonpos')\n",
                encoding="utf-8",
            )
            json_out = root / "out" / "py-cov.json"
            lcov_out = root / "out" / "py-cov.info"
            report = run_python_coverage.run_python_coverage(
                root,
                (run_python_coverage.SuiteSpec("mini", "mini", "mini"),),
                {"line": 100.0, "branch": 100.0},
                jobs=1,
                json_out=json_out,
                lcov_out=lcov_out,
            )
            self.assertTrue(report["passed"])
            self.assertEqual(report["totals"]["lines"]["percent"], 100.0)
            self.assertEqual(report["totals"]["branches"]["percent"], 100.0)
            saved = json.loads(json_out.read_text(encoding="utf-8"))
            self.assertEqual(saved["file_count"], 1)
            self.assertIn("SF:mini/calc.py", lcov_out.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
