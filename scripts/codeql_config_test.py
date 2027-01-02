# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Guard Parchment's CodeQL workflow and Compose synthetic query filter."""

from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = ROOT / ".github/workflows/codeql.yml"
CONFIG = ROOT / ".github/codeql/codeql-config.yml"

EXCLUDED_RULES = ("java/field-masks-super-field",)
ACTION_PIN_RE = re.compile(
    r"uses:\s+github/codeql-action/(init|analyze)@([0-9a-f]{40})\b"
)


def _strip_comments(text: str) -> str:
    return "\n".join(line.split("#", 1)[0].rstrip() for line in text.splitlines())


def _query_filters_block() -> str:
    body = _strip_comments(CONFIG.read_text(encoding="utf-8"))
    match = re.search(
        r"^query-filters:\s*\n((?:[ \t]+.*\n?|\n)*)",
        body,
        re.MULTILINE,
    )
    if not match:
        raise AssertionError(f"Missing top-level query-filters block in {CONFIG}")
    return match.group(1)


def _excluded_rule_ids() -> list[str]:
    return re.findall(r"^\s+-\s+([a-z0-9-]+/[a-z0-9-]+)\s*$", _query_filters_block(), re.MULTILINE)


class CodeQLConfigTest(unittest.TestCase):
    """Hold Parchment's CodeQL config to exact Compose synthetic exclusions only."""

    def test_workflow_uses_full_security_and_quality_suites_and_config_file(self) -> None:
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("languages: java-kotlin", text)
        self.assertIn("languages: c-cpp", text)
        self.assertIn('category: "/language:java-kotlin"', text)
        self.assertIn('category: "/language:c-cpp"', text)
        self.assertIn("queries: security-extended,security-and-quality", text)
        self.assertIn("config-file: ./.github/codeql/codeql-config.yml", text)
        self.assertTrue(CONFIG.is_file(), f"Missing {CONFIG}")

    def test_workflow_never_cancels_in_flight_main_runs(self) -> None:
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", text)

    def test_init_and_analyze_pin_the_same_codeql_action_commit(self) -> None:
        matches = ACTION_PIN_RE.findall(WORKFLOW.read_text(encoding="utf-8"))
        actions = {action for action, _ in matches}
        shas = {sha for _, sha in matches}
        self.assertEqual({"init", "analyze"}, actions)
        self.assertEqual(len(matches), 4)
        self.assertEqual(len(shas), 1)

    def test_exactly_compose_stable_field_mask_rule_is_excluded(self) -> None:
        self.assertEqual(sorted(EXCLUDED_RULES), sorted(_excluded_rule_ids()))

    def test_rules_are_excluded_by_exact_id_never_by_tag_severity_or_kind(self) -> None:
        keys = set(re.findall(r"^\s*(?:-\s+)?([A-Za-z.\-]+):", _query_filters_block(), re.MULTILINE))
        self.assertEqual({"exclude", "id"}, keys)

    def test_workflow_enforces_sarif_zero_new_alert_and_open_alert_gates(self) -> None:
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertEqual(text.count("output: sarif-results"), 2)
        self.assertEqual(text.count("python3 -I scripts/check_codeql_sarif.py sarif-results"), 2)
        self.assertIn("if: github.event_name != 'pull_request'", text)
        self.assertIn("security-events: read", text)
        self.assertIn("code-scanning/alerts?state=open&per_page=100", text)
        self.assertIn("python3 -I scripts/check_codeql_sarif.py --check-open-alerts -", text)


if __name__ == "__main__":
    unittest.main()
