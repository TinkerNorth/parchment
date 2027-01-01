# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for scripts/check_codeql_sarif.py."""

from __future__ import annotations

import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from check_codeql_sarif import (  # noqa: E402
    CPP_CATEGORY,
    EXACT_BASELINE_BY_CATEGORY,
    JAVA_KOTLIN_CATEGORY,
    BaselineFinding,
    main,
    normalize_message,
    verify_open_alerts_json,
    verify_sarif_path,
)


def _sarif_result(
    rule_id: str,
    uri: str,
    message: str,
    *,
    level: str | None = "note",
    line: int | None = 42,
    suppressions: list[dict[str, str]] | None = None,
) -> dict[str, object]:
    location: dict[str, object] = {"artifactLocation": {"uri": uri}}
    if line is not None:
        location["region"] = {"startLine": line}
    entry: dict[str, object] = {
        "ruleId": rule_id,
        "message": {"text": message},
        "locations": [{"physicalLocation": location}],
    }
    if level is not None:
        entry["level"] = level
    if suppressions is not None:
        entry["suppressions"] = suppressions
    return entry


def _baseline_java_results(*, with_sarif_links: bool = True) -> list[dict[str, object]]:
    results = []
    for index, entry in enumerate(EXACT_BASELINE_BY_CATEGORY[JAVA_KOTLIN_CATEGORY], start=1):
        msg = entry.message
        if with_sarif_links and msg.startswith("Invoking "):
            symbol = msg.split(" ", 2)[1]
            msg = msg.replace(symbol, f"[{symbol}](1)", 1)
        results.append(
            _sarif_result(
                entry.rule_id,
                entry.uri,
                msg,
                level="note",
                line=100 + index,
            )
        )
    return results


def _write_sarif(
    path: Path,
    *,
    results: list[dict[str, object]],
    category: str | None = None,
    extension_name: str | None = None,
    rules: list[dict[str, object]] | None = None,
) -> Path:
    run: dict[str, object] = {
        "tool": {
            "driver": {
                "name": "CodeQL",
                "rules": rules or [],
            },
            "extensions": [{"name": extension_name}] if extension_name else [],
        },
        "results": results,
    }
    if category is not None:
        run["automationDetails"] = {"id": category}
    payload = {"version": "2.1.0", "runs": [run]}
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload), encoding="utf-8")
    return path


class CheckCodeQLSarifTest(unittest.TestCase):
    def setUp(self) -> None:
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))

    def test_exact_java_kotlin_baseline_passes_with_links_plain_text_and_shifted_lines(self) -> None:
        for with_links in (True, False):
            with self.subTest(with_links=with_links):
                sarif_dir = self.root / f"java-{with_links}"
                _write_sarif(
                    sarif_dir / "java-kotlin.sarif",
                    results=_baseline_java_results(with_sarif_links=with_links),
                    category="/language:java-kotlin/",
                    extension_name="codeql/java-queries",
                )
                counts = verify_sarif_path(sarif_dir)
                self.assertEqual(
                    counts,
                    {JAVA_KOTLIN_CATEGORY: len(EXACT_BASELINE_BY_CATEGORY[JAVA_KOTLIN_CATEGORY])},
                )

    def test_clean_cpp_sarif_passes_with_zero_findings(self) -> None:
        sarif_dir = self.root / "cpp"
        _write_sarif(
            sarif_dir / "c-cpp.sarif",
            results=[],
            category="/language:c-cpp/",
            extension_name="codeql/cpp-queries",
        )
        self.assertEqual(verify_sarif_path(sarif_dir), {CPP_CATEGORY: 0})

    def test_rejects_any_new_error_warning_or_note_in_java_or_cpp(self) -> None:
        for level in ("error", "warning", "note"):
            with self.subTest(lang="java-kotlin", level=level):
                sarif_dir = self.root / f"java-new-{level}"
                extra = _sarif_result(
                    "java/unused-local-variable",
                    "library/src/main/java/mobi/parchment/NewFile.java",
                    "Local variable 'x' is never read.",
                    level=level,
                    line=12,
                )
                _write_sarif(
                    sarif_dir / "java-kotlin.sarif",
                    results=[*_baseline_java_results(), extra],
                    category="/language:java-kotlin/",
                )
                with self.assertRaisesRegex(ValueError, rf"java/unused-local-variable.*{level}.*NewFile\.java:12"):
                    verify_sarif_path(sarif_dir)

            with self.subTest(lang="c-cpp", level=level):
                sarif_dir = self.root / f"cpp-new-{level}"
                extra = _sarif_result(
                    "cpp/integer-overflow-tainted",
                    "adpf/src/main/cpp/adpf_bridge.c",
                    "Potential overflow.",
                    level=level,
                    line=77,
                )
                _write_sarif(
                    sarif_dir / "c-cpp.sarif",
                    results=[extra],
                    category="/language:c-cpp/",
                )
                with self.assertRaisesRegex(ValueError, rf"cpp/integer-overflow-tainted.*{level}.*adpf_bridge\.c:77"):
                    verify_sarif_path(sarif_dir)

    def test_exact_ledger_fails_when_baseline_entry_is_removed_to_force_tightening(self) -> None:
        sarif_dir = self.root / "missing-baseline"
        partial = _baseline_java_results()[1:]
        _write_sarif(
            sarif_dir / "java-kotlin.sarif",
            results=partial,
            category="/language:java-kotlin/",
        )
        with self.assertRaisesRegex(
            ValueError,
            r"(?s)1 baseline ledger entry/entries no longer occurred.*CheckedItems\.java.*alert #374",
        ):
            verify_sarif_path(sarif_dir)

    def test_rejects_duplicate_occurrence_of_an_allowlisted_finding(self) -> None:
        sarif_dir = self.root / "dup-baseline"
        results = _baseline_java_results()
        results.append(dict(results[0]))
        _write_sarif(
            sarif_dir / "java-kotlin.sarif",
            results=results,
            category="/language:java-kotlin/",
        )
        with self.assertRaisesRegex(ValueError, r"(?s)found 1 unexpected CodeQL finding.*CheckedItems\.java"):
            verify_sarif_path(sarif_dir)

    def test_rejects_severity_escalation_on_an_allowlisted_finding(self) -> None:
        for level in ("warning", "error"):
            with self.subTest(level=level):
                sarif_dir = self.root / f"escalated-{level}"
                results = _baseline_java_results()
                results[0] = {**results[0], "level": level}
                _write_sarif(
                    sarif_dir / "java-kotlin.sarif",
                    results=results,
                    category="/language:java-kotlin/",
                )
                with self.assertRaisesRegex(ValueError, rf"(?s)unexpected CodeQL finding.*\({level}\).*CheckedItems\.java"):
                    verify_sarif_path(sarif_dir)

    def test_missing_result_level_uses_rule_default_or_warning_per_sarif_spec(self) -> None:
        sarif_dir = self.root / "default-level"
        results = _baseline_java_results()
        results[0] = {k: v for k, v in results[0].items() if k != "level"}
        # Without a rule defaultConfiguration, SARIF defaults missing level to "warning" -> rejected.
        _write_sarif(sarif_dir / "java-kotlin.sarif", results=results, category="/language:java-kotlin/")
        with self.assertRaisesRegex(ValueError, r"\(warning\)"):
            verify_sarif_path(sarif_dir)

        # With rule defaultConfiguration.level == "note", exact match passes.
        _write_sarif(
            sarif_dir / "java-kotlin.sarif",
            results=results,
            category="/language:java-kotlin/",
            rules=[{"id": "java/deprecated-call", "defaultConfiguration": {"level": "note"}}],
        )
        self.assertEqual(
            verify_sarif_path(sarif_dir),
            {JAVA_KOTLIN_CATEGORY: len(EXACT_BASELINE_BY_CATEGORY[JAVA_KOTLIN_CATEGORY])},
        )

    def test_inline_sarif_suppressions_do_not_bypass_the_gate(self) -> None:
        sarif_dir = self.root / "suppressed"
        suppressed = _sarif_result(
            "java/concatenated-command-line",
            "library/src/main/java/mobi/parchment/Danger.java",
            "Command line is built with string concatenation.",
            level="error",
            line=10,
            suppressions=[{"kind": "inSource", "status": "accepted"}],
        )
        _write_sarif(
            sarif_dir / "java-kotlin.sarif",
            results=[*_baseline_java_results(), suppressed],
            category="/language:java-kotlin/",
        )
        with self.assertRaisesRegex(ValueError, r"java/concatenated-command-line"):
            verify_sarif_path(sarif_dir)

    def test_detects_category_from_extensions_or_filename_when_automation_details_absent(self) -> None:
        by_ext = self.root / "by-ext"
        _write_sarif(
            by_ext / "results.sarif",
            results=_baseline_java_results(),
            category=None,
            extension_name="codeql/java-queries",
        )
        self.assertEqual(
            verify_sarif_path(by_ext),
            {JAVA_KOTLIN_CATEGORY: len(EXACT_BASELINE_BY_CATEGORY[JAVA_KOTLIN_CATEGORY])},
        )

        by_name = self.root / "by-name"
        _write_sarif(by_name / "cpp.sarif", results=[], category=None, extension_name=None)
        self.assertEqual(verify_sarif_path(by_name), {CPP_CATEGORY: 0})

    def test_unknown_category_defaults_to_strict_zero_baseline(self) -> None:
        sarif_dir = self.root / "unknown-cat"
        _write_sarif(sarif_dir / "custom.sarif", results=[], category="/language:python")
        self.assertEqual(verify_sarif_path(sarif_dir), {"/language:python": 0})

        _write_sarif(
            sarif_dir / "custom.sarif",
            results=[_sarif_result("py/unused-import", "scripts/foo.py", "Unused import", level="note", line=1)],
            category="/language:python",
        )
        with self.assertRaisesRegex(ValueError, r"py/unused-import"):
            verify_sarif_path(sarif_dir)

    def test_fails_closed_on_missing_empty_or_malformed_sarif(self) -> None:
        with self.assertRaisesRegex(ValueError, "does not exist"):
            verify_sarif_path(self.root / "missing")

        empty_dir = self.root / "empty"
        empty_dir.mkdir()
        with self.assertRaisesRegex(ValueError, "No .sarif files"):
            verify_sarif_path(empty_dir)

        bad_json = self.root / "bad.sarif"
        bad_json.write_text("{not-json", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Failed to read SARIF"):
            verify_sarif_path(bad_json)

        no_runs = self.root / "noruns.sarif"
        no_runs.write_text(json.dumps({"version": "2.1.0", "runs": []}), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "no analysis runs"):
            verify_sarif_path(no_runs)

    def test_open_alerts_check_passes_on_empty_flat_or_paginated_payloads_and_fails_on_open_alert(self) -> None:
        self.assertEqual(verify_open_alerts_json("[]"), 0)
        self.assertEqual(verify_open_alerts_json("[[]]"), 0)
        self.assertEqual(verify_open_alerts_json("[[], []]"), 0)

        sample_alert = {
            "number": 401,
            "html_url": "https://github.com/TinkerNorth/parchment/security/code-scanning/401",
            "rule": {"id": "java/path-injection", "severity": "error", "security_severity_level": "high"},
            "most_recent_instance": {
                "location": {"path": "library/src/main/java/Foo.java", "start_line": 55},
                "message": {"text": "Uncontrolled data used in path expression."},
            },
        }
        for payload in ([sample_alert], [[], [sample_alert]]):
            with self.subTest(paginated=isinstance(payload[0], list)):
                with self.assertRaisesRegex(
                    ValueError,
                    r"(?s)1 open CodeQL alert.*#401 \[java/path-injection\] \(high\).*Foo\.java:55",
                ):
                    verify_open_alerts_json(json.dumps(payload))

        for bad in ("{", "{}", '["not-an-object"]'):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                verify_open_alerts_json(bad)

    def test_cli_returns_zero_on_pass_and_one_on_failure(self) -> None:
        sarif_dir = self.root / "cli-ok"
        _write_sarif(
            sarif_dir / "c-cpp.sarif",
            results=[],
            category="/language:c-cpp/",
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with patch("sys.stdout", stdout), patch("sys.stderr", stderr):
            rc = main([str(sarif_dir)])
        self.assertEqual(rc, 0)
        self.assertIn("CodeQL SARIF gate passed", stdout.getvalue())
        self.assertEqual(stderr.getvalue(), "")

        _write_sarif(
            sarif_dir / "c-cpp.sarif",
            results=[_sarif_result("cpp/bad", "adpf/src/main/cpp/a.c", "Bad", level="note", line=5)],
            category="/language:c-cpp/",
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with patch("sys.stdout", stdout), patch("sys.stderr", stderr):
            rc = main([str(sarif_dir)])
        self.assertEqual(rc, 1)
        self.assertIn("cpp/bad", stderr.getvalue())

        stdout = io.StringIO()
        stderr = io.StringIO()
        with patch("sys.stdin", io.StringIO("[[]]")), patch("sys.stdout", stdout), patch("sys.stderr", stderr):
            rc = main(["--check-open-alerts", "-"])
        self.assertEqual(rc, 0)
        self.assertIn("0 open alerts", stdout.getvalue())

    def test_normalize_message_strips_sarif_location_links(self) -> None:
        self.assertEqual(
            normalize_message("Invoking [AccessibilityNodeInfo.setChecked](1) should be avoided."),
            "Invoking AccessibilityNodeInfo.setChecked should be avoided.",
        )

    def test_custom_baseline_ledger_enforces_exact_multiplicity(self) -> None:
        entry = BaselineFinding("java/deprecated-call", "A.java", "Deprecated call.", 1, "shim")
        sarif_dir = self.root / "multiplicity"
        _write_sarif(
            sarif_dir / "java-kotlin.sarif",
            results=[_sarif_result("java/deprecated-call", "A.java", "Deprecated call.", level="note", line=10)],
            category="/language:java-kotlin/",
        )
        self.assertEqual(
            verify_sarif_path(sarif_dir, baseline_by_category={JAVA_KOTLIN_CATEGORY: (entry,)}),
            {JAVA_KOTLIN_CATEGORY: 1},
        )
        with self.assertRaisesRegex(ValueError, "no longer occurred"):
            verify_sarif_path(sarif_dir, baseline_by_category={JAVA_KOTLIN_CATEGORY: (entry, entry)})


if __name__ == "__main__":
    unittest.main()
