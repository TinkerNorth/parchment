# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for scripts/check_codeql_sarif.py."""

from __future__ import annotations

import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import check_codeql_sarif as ccs


class CodeqlSarifBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def test_uri_category_rule_level_location_and_message_helpers(self) -> None:
        self.assertEqual(ccs.normalize_uri("file://./src\\Main.java"), "src/Main.java")
        self.assertEqual(ccs.normalize_category("/language:c-cpp///"), "/language:c-cpp")

        # detect_run_category: explicit, extensions (java & cpp), stem fallbacks, unknown
        self.assertEqual(ccs.detect_run_category({}, Path("x.sarif"), "/custom/"), "/custom")
        self.assertEqual(
            ccs.detect_run_category({"tool": {"extensions": ["skip", {"name": 1}, {"name": "codeql/java-queries"}]}}, Path("a.sarif")),
            ccs.JAVA_KOTLIN_CATEGORY,
        )
        self.assertEqual(
            ccs.detect_run_category({"tool": {"extensions": [{"name": "codeql/cpp-queries"}]}}, Path("a.sarif")),
            ccs.CPP_CATEGORY,
        )
        self.assertEqual(ccs.detect_run_category({}, Path("java-kotlin.sarif")), ccs.JAVA_KOTLIN_CATEGORY)
        self.assertEqual(ccs.detect_run_category({}, Path("c-cpp.sarif")), ccs.CPP_CATEGORY)
        self.assertEqual(ccs.detect_run_category({}, Path("mystery.sarif")), "<unknown:mystery.sarif>")

        # _extract_rule_default_levels, _extract_location, _extract_message edge cases
        self.assertEqual(ccs._extract_rule_default_levels({"tool": "bad"}), {})
        levels = ccs._extract_rule_default_levels(
            {
                "tool": {
                    "driver": {"rules": ["skip", {"id": "R1", "defaultConfiguration": {"level": "Note"}}]},
                    "extensions": [{"rules": "not-list"}, {"rules": [{"id": "R2", "defaultConfiguration": {"level": "Error"}}]}],
                }
            }
        )
        self.assertEqual(levels, {"R1": "note", "R2": "error"})
        self.assertEqual(ccs._extract_location({}), ("<unknown>", None))
        self.assertEqual(ccs._extract_message({"message": {"markdown": "  md  text "}}), "md  text")
        self.assertEqual(ccs._extract_message({}), "")

    def test_parse_discover_open_alerts_and_main_edge_branches(self) -> None:
        # Malformed SARIF files
        for name, content, pattern in (
            ("bad-json.sarif", "{", "Failed to read SARIF"),
            ("not-obj.sarif", "[]", "must contain a JSON object"),
            ("no-runs.sarif", '{"runs": []}', "no analysis runs"),
            ("bad-run.sarif", '{"runs": ["bad"]}', "non-object run"),
            ("bad-results.sarif", '{"runs": [{"results": "nope"}]}', "non-list run.results"),
            ("bad-res-item.sarif", '{"runs": [{"results": [123]}]}', "non-object result"),
        ):
            p = self.root / name
            p.write_text(content, encoding="utf-8")
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, pattern):
                ccs.parse_sarif_file(p)

        # Run with results=None + run with rule.id fallback and missing ruleId/level
        ok_sarif = self.root / "cpp.sarif"
        ok_sarif.write_text(
            json.dumps(
                {
                    "runs": [
                        {"automationDetails": {"id": "/language:c-cpp"}},
                        {
                            "automationDetails": {"id": "/language:c-cpp"},
                            "results": [
                                {"rule": {"id": "cpp/rule"}, "message": {"markdown": "from md"}},
                                {},
                            ],
                        },
                    ]
                }
            ),
            encoding="utf-8",
        )
        cats, findings = ccs.parse_sarif_file(ok_sarif)
        self.assertEqual(cats, {"/language:c-cpp"})
        self.assertEqual([f.rule_id for f in findings], ["cpp/rule", "<unknown-rule>"])

        # discover_sarif_files error paths
        with self.assertRaisesRegex(ValueError, "does not exist"):
            ccs.discover_sarif_files(self.root / "missing.sarif")
        not_sarif = self.root / "a.json"
        not_sarif.write_text("{}", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, r"Expected a \.sarif"):
            ccs.discover_sarif_files(not_sarif)
        empty_dir = self.root / "empty"
        empty_dir.mkdir()
        with self.assertRaisesRegex(ValueError, r"No \.sarif files"):
            ccs.discover_sarif_files(empty_dir)

        # verify_open_alerts_json errors and paginated lists
        for raw, pattern in (
            ("{", "Failed to parse"),
            ("{}", "Expected JSON array"),
            ("[123]", "Malformed alert object"),
            ("[[123]]", "Malformed alert object inside paginated"),
        ):
            with self.subTest(raw=raw), self.assertRaisesRegex(ValueError, pattern):
                ccs.verify_open_alerts_json(raw)
        self.assertEqual(ccs.verify_open_alerts_json("[[], []]"), 0)

        # In-process main(): --check-open-alerts from stdin and file, parser errors, and SARIF check
        with patch("sys.stdin", io.StringIO("[]")), patch("sys.stdout", io.StringIO()):
            self.assertEqual(ccs.main(["--check-open-alerts", "-"]), 0)
        with patch("sys.stdin", io.StringIO("[123]")), patch("sys.stderr", io.StringIO()):
            self.assertEqual(ccs.main(["--check-open-alerts", "-"]), 1)

        with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit):
            ccs.main([str(ok_sarif), "--check-open-alerts", "-"])
        with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit):
            ccs.main([])

        clean_cpp = self.root / "clean.sarif"
        clean_cpp.write_text(json.dumps({"runs": [{"automationDetails": {"id": "/language:c-cpp"}, "results": []}]}), encoding="utf-8")
        with patch("sys.stdout", io.StringIO()):
            self.assertEqual(ccs.main([str(clean_cpp)]), 0)
        with patch("sys.stderr", io.StringIO()):
            self.assertEqual(ccs.main([str(ok_sarif)]), 1)
