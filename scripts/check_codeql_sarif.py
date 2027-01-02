# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Merge-blocking CodeQL SARIF zero-new-alert gate and GitHub open-alert verifier."""

from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
import json
from pathlib import Path
import re
import sys
from typing import Any


ALLOWED_BASELINE_LEVEL = "note"
SARIF_LINK_RE = re.compile(r"\[([^\]]+)\]\(\d+\)")

JAVA_KOTLIN_CATEGORY = "/language:java-kotlin"
CPP_CATEGORY = "/language:c-cpp"


@dataclass(frozen=True)
class BaselineFinding:
    """One exact, documented CodeQL note-level finding expected on HEAD."""

    rule_id: str
    uri: str
    message: str
    alert_number: int
    reason: str

    def key(self) -> tuple[str, str, str]:
        return (self.rule_id, self.uri, self.message)


@dataclass(frozen=True)
class SarifFinding:
    """Normalized finding extracted from a SARIF run result."""

    category: str
    sarif_file: str
    rule_id: str
    level: str
    uri: str
    line: int | None
    message: str

    def key(self) -> tuple[str, str, str]:
        return (self.rule_id, self.uri, self.message)

    def format_short(self) -> str:
        loc = f"{self.uri}:{self.line}" if self.line is not None else self.uri
        return f"[{self.rule_id}] ({self.level}) {loc} — {self.message}"


# Exact, strictly-scoped baseline ledger keyed by CodeQL category.
# Every entry MUST be level="note" and correspond to a dismissed GitHub Code Scanning
# alert with an explicit justification. If any finding disappears (e.g. a pre-API shim
# is retired or a Kotlin compiler quirk is fixed), this gate FAILS to force tightening.
EXACT_BASELINE_BY_CATEGORY: Mapping[str, tuple[BaselineFinding, ...]] = {
    JAVA_KOTLIN_CATEGORY: (
        # Guarded pre-API fallback shims (minSdk=21 with compileSdk=37, zero runtime deps).
        BaselineFinding(
            rule_id="java/deprecated-call",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/CheckedItems.java",
            message="Invoking AccessibilityNodeInfo.setChecked should be avoided because it has been deprecated.",
            alert_number=374,
            reason="Guarded pre-API 36 fallback in CheckedItems.setLegacyChecked for API 21-35.",
        ),
        BaselineFinding(
            rule_id="java/deprecated-call",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/CollectionAccessibility.java",
            message="Invoking CollectionItemInfo.obtain should be avoided because it has been deprecated.",
            alert_number=72,
            reason="Guarded pre-API 30 fallback in CollectionAccessibility.itemInfo for API 21-29.",
        ),
        BaselineFinding(
            rule_id="java/deprecated-call",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/CollectionAccessibility.java",
            message="Invoking CollectionInfo.obtain should be avoided because it has been deprecated.",
            alert_number=89,
            reason="Guarded pre-API 30 fallback in CollectionAccessibility.collectionInfo for API 21-29.",
        ),
        BaselineFinding(
            rule_id="java/deprecated-call",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/ChapterAccessibility.java",
            message="Invoking View.announceForAccessibility should be avoided because it has been deprecated.",
            alert_number=105,
            reason="Guarded pre-API 34 fallback in ChapterAccessibility.announceLegacyHeading for API 21-33.",
        ),
        BaselineFinding(
            rule_id="java/deprecated-call",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/ChapterAccessibility.java",
            message="Invoking AccessibilityNodeInfo.recycle should be avoided because it has been deprecated.",
            alert_number=106,
            reason="Guarded pre-API 33 fallback in ChapterAccessibility.announceLegacyHeading for API 21-32.",
        ),
        # Kotlin 2.4 compiler-synthesized local variable in zero-property data object equals().
        BaselineFinding(
            rule_id="java/local-variable-is-never-read",
            uri="checks/paging/src/test/java/test/parchment/paging/PagingTestHarness.kt",
            message="Variable 'DataSetChanged tmp0_other_with_cast' is never read.",
            alert_number=207,
            reason="Kotlin 2.4 compiler-synthesized local variable in data object DataSetChanged equals().",
        ),
        # Frozen 3.1.0 public binary-compatible overridable/interface API hooks.
        BaselineFinding(
            rule_id="java/unused-parameter",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java",
            message="The parameter 'position' is never used.",
            alert_number=195,
            reason="Public overridable API LayoutManager.onItemClick(View, int, long) preserves binary compatibility.",
        ),
        BaselineFinding(
            rule_id="java/unused-parameter",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java",
            message="The parameter 'id' is never used.",
            alert_number=196,
            reason="Public overridable API LayoutManager.onItemClick(View, int, long) preserves binary compatibility.",
        ),
        BaselineFinding(
            rule_id="java/unused-parameter",
            uri="library/src/main/java/mobi/parchment/widget/adapterview/OnItemGestureListener.java",
            message="The parameter 'direction' is never used.",
            alert_number=94,
            reason="Public interface OnItemGestureListener.onSwipe(int, int) delivers physical swipe direction.",
        ),
    ),
    CPP_CATEGORY: (),
}


def normalize_message(text: str) -> str:
    """Normalize CodeQL SARIF markdown location links ([Symbol](1) -> Symbol)."""
    return SARIF_LINK_RE.sub(r"\1", text).strip()


def normalize_uri(uri: str) -> str:
    """Normalize artifact URI to repo-relative POSIX format."""
    cleaned = uri.replace("\\", "/").strip()
    if cleaned.startswith("file://"):
        cleaned = cleaned[len("file://") :]
    while cleaned.startswith("./"):
        cleaned = cleaned[2:]
    return cleaned


def normalize_category(raw: str) -> str:
    """Normalize a SARIF automationDetails.id / CodeQL category string."""
    cleaned = raw.strip()
    while len(cleaned) > 1 and cleaned.endswith("/"):
        cleaned = cleaned[:-1]
    return cleaned


def detect_run_category(
    run: Mapping[str, Any],
    sarif_path: Path,
    explicit_category: str | None = None,
) -> str:
    """Determine the CodeQL category for a single SARIF run."""
    if explicit_category:
        return normalize_category(explicit_category)

    automation = run.get("automationDetails")
    if isinstance(automation, Mapping):
        auto_id = automation.get("id")
        if isinstance(auto_id, str) and auto_id.strip():
            return normalize_category(auto_id)

    tool = run.get("tool")
    if isinstance(tool, Mapping):
        extensions = tool.get("extensions")
        if isinstance(extensions, list):
            for ext in extensions:
                if not isinstance(ext, Mapping):
                    continue
                name = ext.get("name")
                if not isinstance(name, str):
                    continue
                if name.startswith("codeql/java-"):
                    return JAVA_KOTLIN_CATEGORY
                if name.startswith("codeql/cpp-"):
                    return CPP_CATEGORY

    stem = sarif_path.stem.lower()
    if stem in ("java", "java-kotlin", "kotlin"):
        return JAVA_KOTLIN_CATEGORY
    if stem in ("cpp", "c-cpp"):
        return CPP_CATEGORY
    return f"<unknown:{sarif_path.name}>"


def _extract_rule_default_levels(run: Mapping[str, Any]) -> dict[str, str]:
    levels: dict[str, str] = {}
    tool = run.get("tool")
    if not isinstance(tool, Mapping):
        return levels
    components: list[Mapping[str, Any]] = []
    driver = tool.get("driver")
    if isinstance(driver, Mapping):
        components.append(driver)
    extensions = tool.get("extensions")
    if isinstance(extensions, list):
        components.extend(ext for ext in extensions if isinstance(ext, Mapping))
    for component in components:
        rules = component.get("rules")
        if not isinstance(rules, list):
            continue
        for rule in rules:
            if not isinstance(rule, Mapping):
                continue
            rule_id = rule.get("id")
            default_cfg = rule.get("defaultConfiguration")
            if isinstance(rule_id, str) and isinstance(default_cfg, Mapping):
                level = default_cfg.get("level")
                if isinstance(level, str) and level.strip():
                    levels[rule_id] = level.strip().lower()
    return levels


def _extract_location(result: Mapping[str, Any]) -> tuple[str, int | None]:
    locations = result.get("locations")
    if isinstance(locations, list) and locations:
        first = locations[0]
        if isinstance(first, Mapping):
            physical = first.get("physicalLocation")
            if isinstance(physical, Mapping):
                artifact = physical.get("artifactLocation")
                uri = ""
                if isinstance(artifact, Mapping) and isinstance(artifact.get("uri"), str):
                    uri = normalize_uri(artifact["uri"])
                region = physical.get("region")
                line = None
                if isinstance(region, Mapping) and isinstance(region.get("startLine"), int):
                    line = region["startLine"]
                return uri or "<unknown>", line
    return "<unknown>", None


def _extract_message(result: Mapping[str, Any]) -> str:
    message = result.get("message")
    if isinstance(message, Mapping):
        text = message.get("text")
        if isinstance(text, str):
            return normalize_message(text)
        markdown = message.get("markdown")
        if isinstance(markdown, str):
            return normalize_message(markdown)
    return ""


def parse_sarif_file(
    sarif_path: Path,
    *,
    explicit_category: str | None = None,
) -> tuple[set[str], list[SarifFinding]]:
    """Parse one SARIF file into (categories_seen, findings)."""
    try:
        payload = json.loads(sarif_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError(f"Failed to read SARIF file {sarif_path}: {error}") from error

    if not isinstance(payload, Mapping):
        raise ValueError(f"SARIF file {sarif_path} must contain a JSON object")
    runs = payload.get("runs")
    if not isinstance(runs, list) or not runs:
        raise ValueError(f"SARIF file {sarif_path} contains no analysis runs")

    categories_seen: set[str] = set()
    findings: list[SarifFinding] = []
    for run in runs:
        if not isinstance(run, Mapping):
            raise ValueError(f"SARIF file {sarif_path} contains a non-object run entry")
        category = detect_run_category(run, sarif_path, explicit_category=explicit_category)
        categories_seen.add(category)
        rule_levels = _extract_rule_default_levels(run)
        results = run.get("results")
        if results is None:
            continue
        if not isinstance(results, list):
            raise ValueError(f"SARIF file {sarif_path} has non-list run.results")
        for result in results:
            if not isinstance(result, Mapping):
                raise ValueError(f"SARIF file {sarif_path} contains a non-object result entry")
            rule_id = result.get("ruleId")
            if not isinstance(rule_id, str) or not rule_id.strip():
                rule_obj = result.get("rule")
                if isinstance(rule_obj, Mapping) and isinstance(rule_obj.get("id"), str):
                    rule_id = rule_obj["id"]
                else:
                    rule_id = "<unknown-rule>"
            raw_level = result.get("level")
            if isinstance(raw_level, str) and raw_level.strip():
                level = raw_level.strip().lower()
            else:
                # SARIF 2.1.0 §3.27.10 defaults missing result.level to rule default or "warning".
                level = rule_levels.get(rule_id, "warning")
            uri, line = _extract_location(result)
            message = _extract_message(result)
            findings.append(
                SarifFinding(
                    category=category,
                    sarif_file=sarif_path.name,
                    rule_id=rule_id.strip(),
                    level=level,
                    uri=uri,
                    line=line,
                    message=message,
                )
            )
    return categories_seen, findings


def discover_sarif_files(target: Path) -> list[Path]:
    """Return all .sarif files under a directory, or a single .sarif file."""
    if not target.exists():
        raise ValueError(f"SARIF path does not exist: {target}")
    if target.is_file():
        if target.suffix.lower() != ".sarif":
            raise ValueError(f"Expected a .sarif file, got: {target}")
        return [target]
    files = sorted(path for path in target.rglob("*.sarif") if path.is_file())
    if not files:
        raise ValueError(f"No .sarif files found under {target}")
    return files


def verify_sarif_path(
    target: Path,
    *,
    baseline_by_category: Mapping[str, Sequence[BaselineFinding]] = EXACT_BASELINE_BY_CATEGORY,
    explicit_category: str | None = None,
) -> dict[str, int]:
    """Verify every SARIF file under target against the exact baseline ledger.

    Returns a mapping of category -> verified baseline finding count on success.
    Raises ValueError on any unexpected finding, severity escalation, duplicate finding,
    or missing/stale baseline entry.
    """
    sarif_files = discover_sarif_files(target)
    categories_seen: set[str] = set()
    findings_by_category: dict[str, list[SarifFinding]] = defaultdict(list)

    for sarif_file in sarif_files:
        run_categories, run_findings = parse_sarif_file(
            sarif_file,
            explicit_category=explicit_category,
        )
        categories_seen.update(run_categories)
        for finding in run_findings:
            findings_by_category[finding.category].append(finding)

    errors: list[str] = []
    verified_counts: dict[str, int] = {}

    for category in sorted(categories_seen):
        expected_entries = tuple(baseline_by_category.get(category, ()))
        remaining = Counter(entry.key() for entry in expected_entries)
        entries_by_key: dict[tuple[str, str, str], BaselineFinding] = {
            entry.key(): entry for entry in expected_entries
        }
        actual_findings = findings_by_category.get(category, [])
        unexpected: list[SarifFinding] = []
        matched = 0

        for finding in actual_findings:
            key = finding.key()
            if finding.level == ALLOWED_BASELINE_LEVEL and remaining.get(key, 0) > 0:
                remaining[key] -= 1
                matched += 1
            else:
                unexpected.append(finding)

        stale: list[tuple[BaselineFinding, int]] = []
        for key, count in sorted(remaining.items()):
            if count > 0:
                stale.append((entries_by_key[key], count))

        if unexpected:
            errors.append(
                f"{category}: found {len(unexpected)} unexpected CodeQL finding(s):"
            )
            for finding in unexpected:
                errors.append(f"  - {finding.format_short()}")

        if stale:
            total_stale = sum(count for _, count in stale)
            errors.append(
                f"{category}: {total_stale} baseline ledger entry/entries no longer occurred "
                "(tighten EXACT_BASELINE_BY_CATEGORY in scripts/check_codeql_sarif.py):"
            )
            for entry, count in stale:
                suffix = f" (x{count})" if count > 1 else ""
                errors.append(
                    f"  - [{entry.rule_id}] {entry.uri} — {entry.message} "
                    f"(alert #{entry.alert_number}){suffix}"
                )

        verified_counts[category] = matched

    if errors:
        raise ValueError("CodeQL SARIF gate failed:\n" + "\n".join(errors))
    return verified_counts


def verify_open_alerts_json(raw_json: str) -> int:
    """Assert that a GitHub code-scanning open alerts API payload has zero open alerts."""
    try:
        payload = json.loads(raw_json)
    except json.JSONDecodeError as error:
        raise ValueError(f"Failed to parse GitHub open-alerts JSON: {error}") from error

    if not isinstance(payload, list):
        raise ValueError(f"Expected JSON array from GitHub open-alerts API, got {type(payload).__name__}")

    alerts: list[Mapping[str, Any]] = []
    if all(isinstance(page, list) for page in payload):
        # gh api --paginate --slurp wraps each page in a nested list.
        for page in payload:
            for item in page:
                if not isinstance(item, Mapping):
                    raise ValueError("Malformed alert object inside paginated open-alerts payload")
                alerts.append(item)
    else:
        for item in payload:
            if not isinstance(item, Mapping):
                raise ValueError("Malformed alert object inside open-alerts payload")
            alerts.append(item)

    if alerts:
        lines = [f"Repository has {len(alerts)} open CodeQL alert(s) (expected 0):"]
        for alert in alerts:
            num = alert.get("number", "?")
            rule = alert.get("rule") if isinstance(alert.get("rule"), Mapping) else {}
            rule_id = rule.get("id", "<unknown-rule>")
            severity = rule.get("security_severity_level") or rule.get("severity") or "unknown"
            instance = (
                alert.get("most_recent_instance")
                if isinstance(alert.get("most_recent_instance"), Mapping)
                else {}
            )
            loc = instance.get("location") if isinstance(instance.get("location"), Mapping) else {}
            path = loc.get("path", "<unknown>")
            line = loc.get("start_line")
            loc_str = f"{path}:{line}" if isinstance(line, int) else str(path)
            msg_obj = instance.get("message") if isinstance(instance.get("message"), Mapping) else {}
            msg = msg_obj.get("text", "")
            url = alert.get("html_url", "")
            detail = f"  - #{num} [{rule_id}] ({severity}) {loc_str}"
            if msg:
                detail += f" — {msg}"
            if url:
                detail += f" ({url})"
            lines.append(detail)
        raise ValueError("\n".join(lines))
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "sarif_path",
        nargs="?",
        type=Path,
        help="Directory containing .sarif files (or a single .sarif file) written by codeql-action/analyze.",
    )
    parser.add_argument(
        "--category",
        default=None,
        help="Optional CodeQL category override (e.g. /language:java-kotlin or /language:c-cpp).",
    )
    parser.add_argument(
        "--check-open-alerts",
        metavar="JSON_PATH",
        help="Verify zero open GitHub Code Scanning alerts from a JSON file or '-' for stdin.",
    )
    args = parser.parse_args(argv)

    if args.check_open_alerts is not None:
        if args.sarif_path is not None:
            parser.error("Cannot combine sarif_path with --check-open-alerts")
        try:
            raw = (
                sys.stdin.read()
                if args.check_open_alerts == "-"
                else Path(args.check_open_alerts).read_text(encoding="utf-8")
            )
            verify_open_alerts_json(raw)
        except (ValueError, OSError) as error:
            print(error, file=sys.stderr)
            return 1
        print("CodeQL open-alerts gate passed: 0 open alerts.")
        return 0

    if args.sarif_path is None:
        parser.error("sarif_path is required unless --check-open-alerts is set")

    try:
        verified = verify_sarif_path(args.sarif_path, explicit_category=args.category)
    except (ValueError, OSError) as error:
        print(error, file=sys.stderr)
        return 1

    summary = ", ".join(f"{cat}={count} exact baseline" for cat, count in sorted(verified.items()))
    print(f"CodeQL SARIF gate passed ({summary}).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
