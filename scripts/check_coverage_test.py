# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Comprehensive unit tests for scripts/check_coverage.py."""

from __future__ import annotations

from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import check_coverage


SAMPLE_JACOCO_XML = """<?xml version="1.0" encoding="UTF-8"?>
<report name="debug">
  <package name="mobi/parchment/engine">
    <class name="mobi/parchment/engine/CoreMath" sourcefilename="CoreMath.java">
      <counter type="INSTRUCTION" missed="10" covered="90"/>
      <counter type="BRANCH" missed="2" covered="18"/>
      <counter type="LINE" missed="2" covered="18"/>
      <counter type="COMPLEXITY" missed="1" covered="9"/>
      <counter type="METHOD" missed="0" covered="5"/>
      <counter type="CLASS" missed="0" covered="1"/>
    </class>
    <class name="mobi/parchment/engine/CoreMath$Helper" sourcefilename="CoreMath.java">
      <counter type="INSTRUCTION" missed="0" covered="10"/>
      <counter type="BRANCH" missed="0" covered="2"/>
      <counter type="LINE" missed="0" covered="2"/>
      <counter type="COMPLEXITY" missed="0" covered="1"/>
      <counter type="METHOD" missed="0" covered="1"/>
      <counter type="CLASS" missed="0" covered="1"/>
    </class>
    <class name="mobi/parchment/engine/ComposableSingletons$CoreMathKt" sourcefilename="CoreMath.java">
      <counter type="INSTRUCTION" missed="50" covered="0"/>
      <counter type="BRANCH" missed="10" covered="0"/>
      <counter type="LINE" missed="20" covered="0"/>
      <counter type="COMPLEXITY" missed="5" covered="0"/>
      <counter type="METHOD" missed="2" covered="0"/>
      <counter type="CLASS" missed="1" covered="0"/>
    </class>
    <class name="mobi/parchment/engine/R$id" sourcefilename="R.java">
      <counter type="LINE" missed="5" covered="0"/>
      <counter type="CLASS" missed="1" covered="0"/>
    </class>
    <class name="mobi/parchment/engine/BuildConfig" sourcefilename="BuildConfig.java">
      <counter type="LINE" missed="3" covered="0"/>
      <counter type="CLASS" missed="1" covered="0"/>
    </class>
    <class name="mobi/parchment/engine/Manifest$permission" sourcefilename="Manifest.java">
      <counter type="LINE" missed="2" covered="0"/>
      <counter type="CLASS" missed="1" covered="0"/>
    </class>
    <class name="mobi/parchment/engine/WeakClass" sourcefilename="WeakClass.java">
      <counter type="INSTRUCTION" missed="50" covered="50"/>
      <counter type="BRANCH" missed="6" covered="4"/>
      <counter type="LINE" missed="5" covered="5"/>
      <counter type="COMPLEXITY" missed="4" covered="2"/>
      <counter type="METHOD" missed="1" covered="1"/>
      <counter type="CLASS" missed="0" covered="1"/>
    </class>
    <sourcefile name="CoreMath.java">
      <line nr="10" mi="0" ci="5" mb="0" cb="2"/>
      <line nr="11" mi="0" ci="3" mb="0" cb="0"/>
      <line nr="12" mi="0" ci="4" mb="0" cb="0"/>
      <line nr="13" mi="0" ci="2" mb="0" cb="0"/>
      <line nr="14" mi="0" ci="2" mb="0" cb="0"/>
      <line nr="15" mi="4" ci="0" mb="1" cb="1"/>
      <line nr="16" mi="0" ci="0" mb="0" cb="0"/>
    </sourcefile>
    <sourcefile name="BuildConfig.java">
      <line nr="1" mi="1" ci="0" mb="0" cb="0"/>
    </sourcefile>
  </package>
  <package name="mobi/parchment/generated">
    <class name="mobi/parchment/generated/RecyclingCardFactory" sourcefilename="RecyclingCardFactory.java">
      <counter type="INSTRUCTION" missed="400" covered="0"/>
      <counter type="BRANCH" missed="80" covered="0"/>
      <counter type="LINE" missed="120" covered="0"/>
      <counter type="COMPLEXITY" missed="40" covered="0"/>
      <counter type="METHOD" missed="8" covered="0"/>
      <counter type="CLASS" missed="1" covered="0"/>
    </class>
    <sourcefile name="RecyclingCardFactory.java">
      <line nr="12" mi="4" ci="0" mb="2" cb="0"/>
    </sourcefile>
  </package>
</report>
"""


def _write_fixture_reports(root: Path, *, jacoco_xml: str = SAMPLE_JACOCO_XML) -> dict[str, object]:
    src_file = root / "library/src/main/java/mobi/parchment/engine/CoreMath.java"
    src_file.parent.mkdir(parents=True, exist_ok=True)
    src_file.write_text("// stub\n", encoding="utf-8")

    jacoco_path = root / "library/report.xml"
    jacoco_path.parent.mkdir(parents=True, exist_ok=True)
    jacoco_path.write_text(jacoco_xml, encoding="utf-8")

    c_path = root / "build/c.json"
    c_path.parent.mkdir(parents=True, exist_ok=True)
    c_path.write_text(
        json.dumps(
            {
                "totals": {
                    "lines": {"covered": 100, "total": 100, "percent": 100.0},
                    "branches": {"covered": 50, "total": 50, "percent": 100.0},
                    "regions": {"covered": 80, "total": 80, "percent": 100.0},
                    "functions": {"covered": 5, "total": 5, "percent": 100.0},
                },
                "files": {
                    "adpf/src/main/cpp/parchment_adpf.c": {
                        "line_coverage": {
                            "10": {"hits": 3, "branches_covered": 2, "branches_total": 2},
                            "11": {"hits": 0, "branches_covered": 1, "branches_total": 2},
                        }
                    }
                },
            }
        ),
        encoding="utf-8",
    )

    py_path = root / "build/py.json"
    py_path.write_text(
        json.dumps(
            {
                "totals": {
                    "lines": {"covered": 85, "total": 100, "percent": 85.0},
                    "branches": {"covered": 40, "total": 50, "percent": 80.0},
                },
                "files": {
                    "scripts/tool.py": {
                        "executed_lines": [1, 2, 3, 4, 5],
                        "missing_lines": [6],
                        "executed_branches": [[2, 3], [2, 4]],
                        "missing_branches": [[5, 6]],
                    }
                },
            }
        ),
        encoding="utf-8",
    )

    lcov_path = root / "website/coverage/lcov.info"
    lcov_path.parent.mkdir(parents=True, exist_ok=True)
    (root / "website/src/lib").mkdir(parents=True, exist_ok=True)
    (root / "website/src/lib/app.mjs").write_text("// stub\n", encoding="utf-8")
    lcov_path.write_text(
        "TN:\n"
        "SF:src/lib/app.mjs\n"
        "FN:1,main\n"
        "FNDA:4,main\n"
        "FNF:1\n"
        "FNH:1\n"
        "DA:1,4\n"
        "DA:2,4\n"
        "DA:3,0\n"
        "LF:3\n"
        "LH:2\n"
        "BRDA:2,0,0,2\n"
        "BRDA:2,0,1,0\n"
        "BRDA:3,0,0,-\n"
        "BRF:3\n"
        "BRH:1\n"
        "end_of_record\n",
        encoding="utf-8",
    )

    return {
        "schema_version": 1,
        "max_slack_pp": 2.0,
        "diff_gate": {
            "min_line": 90.0,
            "min_branch": 85.0,
            "min_executable_lines": 5,
            "min_branches": 2,
        },
        "class_floor": {
            "min_line": 70.0,
            "min_branch": 60.0,
            "exceptions": {
                "library": {
                    "mobi.parchment.engine.WeakClass": {"line": 49.2, "branch": 39.2},
                }
            },
        },
        "modules": {
            "library": {
                "format": "jacoco",
                "report": "library/report.xml",
                "source_roots": ["library/src/main/java"],
                "required_in_scopes": ["android-ci", "all"],
                "floors": {
                    "line": 75.8,
                    "branch": 79.2,
                    "instruction": 70.6,
                    "method": 86.7,
                    "complexity": 65.8,
                    "class": 99.2,
                },
            },
            "native-c": {
                "format": "llvm-cov-json",
                "report": "build/c.json",
                "source_roots": ["."],
                "required_in_scopes": ["android-ci", "all"],
                "floors": {
                    "line": 99.0,
                    "branch": 99.0,
                    "region": 99.0,
                    "function": 100.0,
                },
            },
            "python": {
                "format": "python-json",
                "report": "build/py.json",
                "source_roots": ["."],
                "required_in_scopes": ["android-ci", "all"],
                "floors": {"line": 84.2, "branch": 79.2},
            },
            "website-js": {
                "format": "lcov",
                "report": "website/coverage/lcov.info",
                "source_roots": ["website"],
                "required_in_scopes": ["website", "all"],
                "floors": {"line": 65.8, "branch": 32.5, "function": 99.2},
            },
        },
        "packages": {
            "mobi.parchment.engine": {
                "module": "library",
                "floors": {
                    "line": 75.8,
                    "branch": 79.2,
                    "instruction": 70.6,
                    "method": 86.7,
                    "complexity": 65.8,
                    "class": 99.2,
                },
            }
        },
    }


class CheckCoverageUnitTest(unittest.TestCase):
    def test_jacoco_parser_excludes_synthetics_and_groups_nested_classes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write_fixture_reports(root)
            report = check_coverage.parse_jacoco_xml(
                root / "library/report.xml",
                "library",
                repo_root=root,
                source_roots=("library/src/main/java",),
            )
            self.assertEqual(report.excluded_synthetics, 5)
            self.assertNotIn("mobi.parchment.generated", report.packages)
            self.assertNotIn("mobi.parchment.generated.RecyclingCardFactory", report.classes)
            self.assertTrue(all("generated/" not in path for path in report.line_map))
            self.assertTrue(check_coverage.is_excluded_jacoco_class("mobi/parchment/generated/FooFactory"))
            self.assertTrue(check_coverage.is_excluded_jacoco_class("mobi/parchment/generated/test/BarFactory"))
            self.assertEqual(report.counters["line"], check_coverage.Counter(25, 32))
            self.assertEqual(report.counters["branch"], check_coverage.Counter(24, 32))
            self.assertEqual(report.counters["instruction"], check_coverage.Counter(150, 210))
            self.assertEqual(report.counters["method"], check_coverage.Counter(7, 8))
            self.assertEqual(report.counters["complexity"], check_coverage.Counter(12, 17))
            self.assertEqual(report.counters["class"], check_coverage.Counter(3, 3))
            # CoreMath + CoreMath$Helper aggregated under top-level CoreMath.
            self.assertIn("mobi.parchment.engine.CoreMath", report.classes)
            self.assertNotIn("mobi.parchment.engine.CoreMath$Helper", report.classes)
            self.assertEqual(
                report.classes["mobi.parchment.engine.CoreMath"]["line"],
                check_coverage.Counter(20, 22),
            )
            src_key = "library/src/main/java/mobi/parchment/engine/CoreMath.java"
            self.assertIn(src_key, report.line_map)
            self.assertTrue(report.line_map[src_key][10].line_covered)
            self.assertFalse(report.line_map[src_key][15].line_covered)
            self.assertEqual(report.line_map[src_key][15].branches_covered, 1)
            self.assertEqual(report.line_map[src_key][15].branches_total, 2)
            self.assertNotIn(16, report.line_map[src_key])

    def test_parsers_support_raw_llvm_raw_python_and_derived_lcov(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            raw_llvm = root / "raw_llvm.json"
            raw_llvm.write_text(
                json.dumps(
                    {
                        "data": [
                            {
                                "totals": {
                                    "lines": {"covered": 9, "count": 10},
                                    "branches": {"covered": 3, "count": 4},
                                    "regions": {"covered": 9, "count": 10},
                                    "functions": {"covered": 2, "count": 2},
                                },
                                "files": [
                                    {
                                        "filename": str(root / "adpf/parchment_adpf.c"),
                                        "segments": [[10, 1, 5, True, True, False], [11, 1, 0, True, True, False]],
                                        "branches": [[10, 1, 10, 8, 5, 0, 0, 0, 4]],
                                    }
                                ],
                            }
                        ]
                    }
                ),
                encoding="utf-8",
            )
            c_rep = check_coverage.parse_llvm_cov_json(raw_llvm, "native-c", repo_root=root)
            self.assertEqual(c_rep.counters["line"].percent, 90.0)
            self.assertTrue(c_rep.line_map["adpf/parchment_adpf.c"][10].line_covered)
            self.assertEqual(c_rep.line_map["adpf/parchment_adpf.c"][10].branches_covered, 1)

            raw_py = root / "raw_py.json"
            raw_py.write_text(
                json.dumps(
                    {
                        "totals": {
                            "covered_lines": 18,
                            "num_statements": 20,
                            "covered_branches": 7,
                            "num_branches": 8,
                        },
                        "files": {
                            "scripts/x.py": {
                                "executed_lines": [1, 2],
                                "missing_lines": [3],
                                "executed_branches": [[2, 3]],
                                "missing_branches": [[2, 4]],
                            }
                        },
                    }
                ),
                encoding="utf-8",
            )
            py_rep = check_coverage.parse_python_json(raw_py, "python", repo_root=root)
            self.assertEqual(py_rep.counters["line"].percent, 90.0)
            self.assertEqual(py_rep.counters["branch"].percent, 87.5)
            self.assertEqual(py_rep.line_map["scripts/x.py"][2].branches_total, 2)

            # LCOV without LF/LH/BRF/BRH/FNF/FNH and without trailing end_of_record.
            lcov = root / "derived.info"
            lcov.write_text(
                "SF:src/lib/no_summary.mjs\n"
                "FNDA:1,alpha\n"
                "FNDA:0,beta\n"
                "DA:1,2\n"
                "DA:2,0\n"
                "BRDA:1,0,0,1\n"
                "BRDA:1,0,1,0\n",
                encoding="utf-8",
            )
            js_rep = check_coverage.parse_lcov(lcov, "website-js", repo_root=root, source_roots=("website",))
            self.assertEqual(js_rep.counters["line"], check_coverage.Counter(1, 2))
            self.assertEqual(js_rep.counters["branch"], check_coverage.Counter(1, 2))
            self.assertEqual(js_rep.counters["function"], check_coverage.Counter(1, 2))

    def test_parsers_reject_invalid_inputs(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            bad_xml = root / "bad.xml"
            bad_xml.write_text("<notreport/>", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "expected <report>"):
                check_coverage.parse_jacoco_xml(bad_xml, "library", repo_root=root)

            bad_json = root / "bad.json"
            bad_json.write_text("{}", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "unrecognized llvm-cov"):
                check_coverage.parse_llvm_cov_json(bad_json, "native-c", repo_root=root)
            with self.assertRaisesRegex(ValueError, "invalid coverage.py"):
                check_coverage.parse_python_json(bad_json, "python", repo_root=root)

            empty_lcov = root / "empty.info"
            empty_lcov.write_text("\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "empty LCOV"):
                check_coverage.parse_lcov(empty_lcov, "website-js", repo_root=root)

            with self.assertRaisesRegex(ValueError, "Unsupported coverage format"):
                check_coverage.parse_report(bad_json, "x", "cobertura", repo_root=root)

    def test_calibrated_config_passes_all_gates_cleanly(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_fixture_reports(root)
            calibrated = check_coverage.build_calibrated_config(
                cfg,
                check_coverage.evaluate_coverage(root, cfg, scope="all").reports,
            )
            ev = check_coverage.evaluate_coverage(root, calibrated, scope="all")
            self.assertTrue(ev.passed, f"Unexpected failures: {ev}")
            self.assertEqual(ev.ratchet_snippet, {})
            summary = check_coverage.format_markdown_summary(ev, calibrated)
            self.assertIn("Multi-Dimensional Coverage Gate (PASS)", summary)
            self.assertIn("High-Integrity Package Floors", summary)
            self.assertIn("`website-js`", summary)

    def test_floor_breach_and_anti_slack_ratchet_emit_exact_snippet(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_fixture_reports(root)
            calibrated = check_coverage.build_calibrated_config(
                cfg,
                check_coverage.evaluate_coverage(root, cfg, scope="all").reports,
            )
            # Trigger floor breach on python branch and ratchet on python line + package line.
            calibrated["modules"]["python"]["floors"]["branch"] = 90.0
            calibrated["modules"]["python"]["floors"]["line"] = 70.0
            calibrated["packages"]["mobi.parchment.engine"]["floors"]["line"] = 60.0

            ev = check_coverage.evaluate_coverage(root, calibrated, scope="android-ci")
            self.assertFalse(ev.passed)
            self.assertTrue(any("module:python branch" in f for f in ev.floor_failures))
            self.assertTrue(any("module:python line" in f for f in ev.ratchet_failures))
            self.assertTrue(any("package:mobi.parchment.engine line" in f for f in ev.ratchet_failures))
            self.assertEqual(ev.ratchet_snippet["modules"]["python"]["line"], 84.2)
            self.assertIn("mobi.parchment.engine", ev.ratchet_snippet["packages"])

    def test_per_class_floor_enforces_new_regressions_graduations_and_stale_entries(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_fixture_reports(root)
            calibrated = check_coverage.build_calibrated_config(
                cfg,
                check_coverage.evaluate_coverage(root, cfg, scope="all").reports,
            )
            # 1. Remove WeakClass from exceptions -> must fail per-class floor!
            calibrated["class_floor"]["exceptions"]["library"].pop("mobi.parchment.engine.WeakClass")
            ev_missing = check_coverage.evaluate_coverage(root, calibrated, scope="android-ci")
            self.assertFalse(ev_missing.passed)
            self.assertEqual(len(ev_missing.class_failures), 2)

            # 2. Add WeakClass back with higher floor than actual -> regression failure!
            calibrated["class_floor"]["exceptions"]["library"]["mobi.parchment.engine.WeakClass"] = {
                "line": 55.0,
                "branch": 45.0,
            }
            ev_reg = check_coverage.evaluate_coverage(root, calibrated, scope="android-ci")
            self.assertEqual(len(ev_reg.class_failures), 2)

            # 3. Add WeakClass with too-loose floor (> 2 pp slack) + graduated CoreMath + stale DeletedClass!
            calibrated["class_floor"]["exceptions"]["library"] = {
                "mobi.parchment.engine.WeakClass": {"line": 40.0, "branch": 30.0},
                "mobi.parchment.engine.CoreMath": {"line": 65.0, "branch": 55.0},
                "mobi.parchment.engine.DeletedClass": {"line": 50.0},
            }
            ev_ratchet = check_coverage.evaluate_coverage(root, calibrated, scope="android-ci")
            self.assertFalse(ev_ratchet.passed)
            self.assertIn("mobi.parchment.engine.CoreMath", ev_ratchet.ratchet_snippet["remove_class_exceptions"]["library"])
            self.assertIn("mobi.parchment.engine.DeletedClass", ev_ratchet.ratchet_snippet["remove_class_exceptions"]["library"])
            self.assertIn("mobi.parchment.engine.WeakClass", ev_ratchet.ratchet_snippet["update_class_exceptions"]["library"])

    def test_git_diff_parser_and_new_code_coverage_gate(self) -> None:
        diff = (
            "diff --git a/library/src/main/java/mobi/parchment/engine/CoreMath.java b/library/src/main/java/mobi/parchment/engine/CoreMath.java\n"
            "--- a/library/src/main/java/mobi/parchment/engine/CoreMath.java\n"
            "+++ b/library/src/main/java/mobi/parchment/engine/CoreMath.java\n"
            "@@ -10,0 +10,5 @@\n"
            "@@ -20,2 +20,0 @@\n"
            "diff --git a/deleted.java b/deleted.java\n"
            "--- a/deleted.java\n"
            "+++ /dev/null\n"
            "@@ -1,3 +0,0 @@\n"
            "diff --git a/scripts/tool.py b/scripts/tool.py\n"
            "--- a/scripts/tool.py\n"
            "+++ b/scripts/tool.py\n"
            "@@ -1 +1 @@\n"
        )
        changed = check_coverage.parse_git_diff_added_lines(diff)
        self.assertEqual(
            changed["library/src/main/java/mobi/parchment/engine/CoreMath.java"],
            {10, 11, 12, 13, 14},
        )
        self.assertEqual(changed["scripts/tool.py"], {1})
        self.assertNotIn("deleted.java", changed)

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_fixture_reports(root)
            calibrated = check_coverage.build_calibrated_config(
                cfg,
                check_coverage.evaluate_coverage(root, cfg, scope="all").reports,
            )
            # Passing diff: lines 10..14 in CoreMath are 5/5 (100%) lines and 2/2 (100%) branches!
            ev_ok = check_coverage.evaluate_coverage(root, calibrated, scope="all", diff_text=diff)
            self.assertTrue(ev_ok.passed)
            assert ev_ok.diff_eval is not None
            self.assertEqual(ev_ok.diff_eval.lines_covered, 6)
            self.assertEqual(ev_ok.diff_eval.lines_total, 6)

            # Failing diff: include line 15 in CoreMath (missed line + 1/2 branches) & line 6 in tool.py & line 11 in C!
            bad_diff = (
                "+++ b/library/src/main/java/mobi/parchment/engine/CoreMath.java\n"
                "@@ -10,0 +10,6 @@\n"
                "+++ b/scripts/tool.py\n"
                "@@ -5,0 +5,2 @@\n"
                "+++ b/adpf/src/main/cpp/parchment_adpf.c\n"
                "@@ -11,0 +11,1 @@\n"
            )
            ev_fail = check_coverage.evaluate_coverage(root, calibrated, scope="all", diff_text=bad_diff)
            self.assertFalse(ev_fail.passed)
            assert ev_fail.diff_eval is not None
            self.assertEqual(len(ev_fail.diff_eval.failures), 2)
            self.assertIn("library/src/main/java/mobi/parchment/engine/CoreMath.java", ev_fail.diff_eval.uncovered_lines)
            self.assertIn("scripts/tool.py", ev_fail.diff_eval.uncovered_branches)

    def test_cli_check_report_calibrate_and_summary_md(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_fixture_reports(root)
            cfg_path = root / "checks/budgets/coverage.json"
            cfg_path.parent.mkdir(parents=True, exist_ok=True)
            cfg_path.write_text(json.dumps(cfg), encoding="utf-8")

            # Calibrate writes updated config JSON to stdout.
            cal_out = StringIO()
            with redirect_stdout(cal_out):
                rc = check_coverage.main(["--calibrate", "--repo", str(root), "--scope", "all"])
            self.assertEqual(rc, 0)
            calibrated = json.loads(cal_out.getvalue())
            cfg_path.write_text(json.dumps(calibrated), encoding="utf-8")

            # --check passes and appends --summary-md.
            summary_file = root / "summary.md"
            out = StringIO()
            with redirect_stdout(out):
                rc = check_coverage.main(
                    [
                        "--check",
                        "--repo",
                        str(root),
                        "--scope",
                        "all",
                        "--summary-md",
                        str(summary_file),
                    ]
                )
            self.assertEqual(rc, 0)
            self.assertIn("Multi-Dimensional Coverage Gate (PASS)", summary_file.read_text(encoding="utf-8"))

            # --report always exits 0 even with floor breach; --check exits 1 and prints diagnostics.
            calibrated["modules"]["python"]["floors"]["line"] = 99.0
            cfg_path.write_text(json.dumps(calibrated), encoding="utf-8")
            with redirect_stdout(StringIO()):
                self.assertEqual(check_coverage.main(["--report", "--repo", str(root), "--scope", "android-ci"]), 0)
            err = StringIO()
            with redirect_stdout(StringIO()), redirect_stderr(err):
                rc = check_coverage.main(["--check", "--repo", str(root), "--scope", "android-ci"])
            self.assertEqual(rc, 1)
            self.assertIn("Floor breaches:", err.getvalue())

            # Missing required report exits 1 cleanly.
            (root / "build/py.json").unlink()
            err_missing = StringIO()
            with redirect_stderr(err_missing):
                rc = check_coverage.main(["--check", "--repo", str(root), "--scope", "android-ci"])
            self.assertEqual(rc, 1)
            self.assertIn("Required coverage report missing", err_missing.getvalue())

    def test_collect_git_diff_falls_back_on_shallow_checkout(self) -> None:
        calls: list[list[str]] = []

        def fake_run(cmd, **kwargs):
            calls.append(cmd)
            if "..." in cmd[-1]:
                return subprocess.CompletedProcess(cmd, 128, "", "no merge base")
            return subprocess.CompletedProcess(cmd, 0, "+++ b/a.py\n@@ -1 +1 @@\n", "")

        with patch("check_coverage.subprocess.run", side_effect=fake_run):
            text = check_coverage.collect_git_diff(Path("."), "deadbeef")
        self.assertIn("+++ b/a.py", text)
        self.assertEqual(len(calls), 2)

        with (
            patch(
                "check_coverage.subprocess.run",
                return_value=subprocess.CompletedProcess(["git"], 128, "", "fatal"),
            ),
            self.assertRaisesRegex(RuntimeError, "git diff failed"),
        ):
            check_coverage.collect_git_diff(Path("."), "deadbeef")

    def test_edge_cases_config_validation_empty_counters_and_cli_diagnostics(self) -> None:
        self.assertEqual(check_coverage.Counter(3, 5).missed, 2)
        self.assertEqual(check_coverage.calibrated_floor(0.0), 0.0)
        self.assertEqual(check_coverage.calibrated_floor(100.0, exact_100=True), 100.0)

        # Zero-line class and unknown counter type in JaCoCo XML; relative path fallback.
        xml = """<?xml version="1.0" encoding="UTF-8"?>
        <report name="debug">
          <package name="mobi/parchment/empty">
            <class name="mobi/parchment/empty/Marker" sourcefilename="Marker.java">
              <counter type="UNKNOWN" missed="0" covered="1"/>
              <counter type="LINE" missed="0" covered="0"/>
              <counter type="CLASS" missed="0" covered="1"/>
            </class>
            <class name="mobi/parchment/empty/ZeroClass" sourcefilename="ZeroClass.java">
              <counter type="LINE" missed="4" covered="0"/>
              <counter type="BRANCH" missed="0" covered="0"/>
              <counter type="INSTRUCTION" missed="10" covered="0"/>
              <counter type="METHOD" missed="1" covered="0"/>
              <counter type="COMPLEXITY" missed="1" covered="0"/>
              <counter type="CLASS" missed="1" covered="0"/>
            </class>
            <sourcefile name="ZeroClass.java">
              <line nr="5" mi="4" ci="0" mb="0" cb="0"/>
            </sourcefile>
          </package>
        </report>
        """
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_fixture_reports(root, jacoco_xml=xml)
            # Load config validation errors.
            missing_cfg = root / "missing.json"
            with self.assertRaises(FileNotFoundError):
                check_coverage.load_config(missing_cfg)
            bad_schema = root / "bad.json"
            bad_schema.write_text(json.dumps({"schema_version": 2}), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "schema_version"):
                check_coverage.load_config(bad_schema)
            missing_key = root / "missing_key.json"
            missing_key.write_text(json.dumps({"schema_version": 1}), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "missing required top-level key"):
                check_coverage.load_config(missing_key)

            # Optional scope skips missing website-js report cleanly.
            (root / "website/coverage/lcov.info").unlink()
            ev_opt = check_coverage.evaluate_coverage(root, cfg, scope="android-ci")
            self.assertNotIn("website-js", ev_opt.reports)
            # Missing high-integrity package reports floor failure cleanly.
            self.assertTrue(any("not found in module" in f for f in ev_opt.floor_failures))

            # Calibrate handles 0% class and empty class exceptions cleanly.
            calibrated = check_coverage.build_calibrated_config(cfg, ev_opt.reports)
            self.assertEqual(
                calibrated["class_floor"]["exceptions"]["library"]["mobi.parchment.empty.ZeroClass"]["line"],
                0.0,
            )

            # Merging overlapping diff line points across two reports takes max/or coverage.
            rep_a = check_coverage.ModuleReport(
                module="a",
                fmt="python-json",
                counters={"line": check_coverage.Counter(1, 2)},
                packages={},
                classes={},
                line_map={
                    "scripts/shared.py": {
                        1: check_coverage.LinePoint(False, 0, 2),
                        2: check_coverage.LinePoint(True, 1, 2),
                    }
                },
            )
            rep_b = check_coverage.ModuleReport(
                module="b",
                fmt="python-json",
                counters={"line": check_coverage.Counter(2, 2)},
                packages={},
                classes={},
                line_map={
                    "scripts/shared.py": {
                        1: check_coverage.LinePoint(True, 2, 2),
                        2: check_coverage.LinePoint(False, 2, 2),
                    }
                },
            )
            de = check_coverage.evaluate_diff_coverage(
                {"scripts/shared.py": {1, 2, 99}, "README.md": {1}},
                {"a": rep_a, "b": rep_b},
                cfg["diff_gate"],
                base_ref="HEAD~1",
            )
            self.assertEqual(de.lines_covered, 2)
            self.assertEqual(de.branches_covered, 4)
            self.assertEqual(de.failures, ())

            # CLI --calibrate --write + --check ratchet/diff stderr printing.
            cfg_path = root / "checks/budgets/coverage.json"
            cfg_path.parent.mkdir(parents=True, exist_ok=True)
            cfg_path.write_text(json.dumps(cfg), encoding="utf-8")
            self.assertEqual(
                check_coverage.main(["--calibrate", "--write", "--repo", str(root), "--scope", "android-ci"]),
                0,
            )
            written = json.loads(cfg_path.read_text(encoding="utf-8"))
            written["modules"]["python"]["floors"]["line"] = 70.0
            cfg_path.write_text(json.dumps(written), encoding="utf-8")
            err = StringIO()
            bad_diff = (
                "+++ b/scripts/tool.py\n"
                "@@ -1,0 +1,6 @@\n"
            )
            with (
                patch("check_coverage.collect_git_diff", return_value=bad_diff),
                redirect_stdout(StringIO()),
                redirect_stderr(err),
            ):
                rc = check_coverage.main(
                    ["--check", "--repo", str(root), "--scope", "android-ci", "--diff-base", "abc123"]
                )
            self.assertEqual(rc, 1)
            self.assertIn("Anti-slack ratchet required:", err.getvalue())
            self.assertIn("Updated ratchet snippet", err.getvalue())
            self.assertIn("Uncovered changed lines/branches:", err.getvalue())


if __name__ == "__main__":
    unittest.main()
