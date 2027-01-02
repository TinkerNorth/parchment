# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Exact shrinking ledger loading, comparison, and report formatting for dead-bytecode audits."""

from __future__ import annotations

from dataclasses import dataclass
import json
from pathlib import Path

from parchment_verify.unused_bytecode_reachability import AuditResult


@dataclass(frozen=True)
class LedgerDiff:
    new_dead: tuple[str, ...]
    stale_dead: tuple[str, ...]
    new_test_only: tuple[str, ...]
    stale_test_only: tuple[str, ...]

    @property
    def passed(self) -> bool:
        return not (self.new_dead or self.stale_dead or self.new_test_only or self.stale_test_only)


def load_ledger(path: Path) -> tuple[frozenset[str], frozenset[str]]:
    if not path.is_file():
        raise FileNotFoundError(f"Unused-bytecode ledger not found: {path}")
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("schema_version") != 1:
        raise ValueError(f"{path}: expected JSON object with schema_version == 1")
    dead_raw = data.get("dead")
    test_only_raw = data.get("test_only")
    if not isinstance(dead_raw, list) or not all(isinstance(x, str) for x in dead_raw):
        raise ValueError(f"{path}: 'dead' must be a list of strings")
    if not isinstance(test_only_raw, list) or not all(isinstance(x, str) for x in test_only_raw):
        raise ValueError(f"{path}: 'test_only' must be a list of strings")
    return frozenset(dead_raw), frozenset(test_only_raw)


def write_ledger(path: Path, result: AuditResult) -> None:
    payload = {
        "schema_version": 1,
        "dead": list(result.dead),
        "test_only": list(result.test_only),
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def compare_against_ledger(
    result: AuditResult,
    ledger_dead: frozenset[str],
    ledger_test_only: frozenset[str],
    *,
    exact: bool = True,
) -> LedgerDiff:
    actual_dead = frozenset(result.dead)
    actual_test_only = frozenset(result.test_only)
    return LedgerDiff(
        new_dead=tuple(sorted(actual_dead - ledger_dead)),
        stale_dead=tuple(sorted(ledger_dead - actual_dead)) if exact else (),
        new_test_only=tuple(sorted(actual_test_only - ledger_test_only)),
        stale_test_only=tuple(sorted(ledger_test_only - actual_test_only)) if exact else (),
    )


def format_report(result: AuditResult, diff: LedgerDiff | None = None) -> str:
    lines = [
        f"Bytecode dead-symbol audit ({result.audited_classes} audited classes): "
        f"dead={len(result.dead)}, test_only={len(result.test_only)}, "
        f"exempt_test_seams={len(result.exempt_test_seams)}",
    ]
    if diff is None:
        if result.dead:
            lines.append(f"Dead production symbols ({len(result.dead)}):")
            lines.extend(f"  - {item}" for item in result.dead)
        if result.test_only:
            lines.append(f"Test-only production symbols ({len(result.test_only)}):")
            lines.extend(f"  - {item}" for item in result.test_only)
        return "\n".join(lines) + "\n"

    for heading, items, marker in (
        ("NEW dead production symbols", diff.new_dead, "+"),
        ("NEW test-only production symbols", diff.new_test_only, "+"),
        ("STALE dead ledger entries — remove from ledger", diff.stale_dead, "-"),
        ("STALE test_only ledger entries — remove from ledger", diff.stale_test_only, "-"),
    ):
        if items:
            lines.append(f"{heading} ({len(items)}):")
            lines.extend(f"  {marker} {item}" for item in items)
    if diff.passed:
        lines.append("PASS: unused-bytecode ledger matches exactly.")
    return "\n".join(lines) + "\n"
