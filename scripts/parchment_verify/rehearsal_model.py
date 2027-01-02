# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Data models, command runner, and report formatters for offline release rehearsals."""

from __future__ import annotations

from collections.abc import Mapping, Sequence
import dataclasses
import json
import os
from pathlib import Path
import subprocess
import time
from types import MappingProxyType
from typing import Any

from parchment_verify.manifest import ALL_ARTIFACTS


ALL_GATES: tuple[str, ...] = (
    "maven-archives",
    "bom-artifact",
    "release-artifacts",
    "alignment-16kb",
    "public-abi",
    "footprint-budgets",
    "aar-extras",
    "compose-metrics",
    "kotlin-kdoc",
    "compatibility-matrix",
)

PROFILE_REQUIRED_MODULES: frozenset[str] = frozenset(
    {"library", "recyclerview", "compose", "compose-native", "coroutines"}
)
LINT_REQUIRED_MODULES: frozenset[str] = frozenset(
    {"library", "recyclerview", "adpf", "compose", "compose-native", "coroutines"}
)

PENDING_NON_AUTOMATED_GATES: Mapping[str, str] = MappingProxyType(
    {
        "signing_and_maven_central": "PENDING_MAINTAINER_ACTION",
        "stable_docs_promotion": "PENDING_MAINTAINER_ACTION",
        "physical_hardware_cadence_trials": "PENDING_PHYSICAL_HARDWARE",
        "manual_talkback_switch_access": "PENDING_HUMAN_REVIEW",
    }
)

PENDING_NON_AUTOMATED_DETAILS: Mapping[str, Mapping[str, str]] = MappingProxyType(
    {
        "signing_and_maven_central": MappingProxyType(
            {
                "status": "PENDING_MAINTAINER_ACTION",
                "detail": (
                    "PGP/GPG signing, Maven Central publication, and release tagging "
                    "are maintainer-only actions never executed by rehearsal scripts."
                ),
            }
        ),
        "stable_docs_promotion": MappingProxyType(
            {
                "status": "PENDING_MAINTAINER_ACTION",
                "detail": (
                    "Promoting website Stable documentation and versions.json happens "
                    "only after Maven Central artifacts are live."
                ),
            }
        ),
        "physical_hardware_cadence_trials": MappingProxyType(
            {
                "status": "PENDING_PHYSICAL_HARDWARE",
                "detail": (
                    "Paired 60 Hz and 120 Hz physical-device cadence and sparse mosaic "
                    "trials must be executed on real hardware outside CI emulators."
                ),
            }
        ),
        "manual_talkback_switch_access": MappingProxyType(
            {
                "status": "PENDING_HUMAN_REVIEW",
                "detail": (
                    "Human TalkBack, Switch Access, 200% font scale, and reduced-motion "
                    "review (see docs/testing/A5_HUMAN_ACCESSIBILITY_PROTOCOL.md)."
                ),
            }
        ),
    }
)

MAX_EXCERPT_CHARS = 1200


@dataclasses.dataclass(frozen=True)
class StagedModule:
    """Resolved artifact paths for a single module inside a staged Maven repository."""

    module: str
    artifact_id: str
    extension: str
    prefix: Path
    archive: Path
    marker_pom: Path | None = None


@dataclasses.dataclass(frozen=True)
class RehearsalConfig:
    """Immutable configuration for an offline release-gate rehearsal run."""

    repo: Path
    version: str
    project_root: Path | None = None
    scripts_dir: Path | None = None
    gates: tuple[str, ...] | None = None
    fail_fast: bool = False
    release_bundle: Path | None = None
    abi_baseline_dir: Path | None = None
    abi_compat: bool = False
    abi_strict_exact: bool = False
    budgets: Path | None = None
    allow_missing_d8: bool = False
    lockfiles_only: bool = False
    compose_metrics_dir: Path | None = None
    compose_metrics_allowlist: Path | None = None
    compose_metrics_public_classes: Path | None = None
    compose_metrics_archive: Path | None = None
    apks: tuple[Path, ...] = ()
    require_uncompressed_apk: bool = False
    require_profile: bool = False
    require_lint: bool = False
    script_overrides: Mapping[str, Path] = dataclasses.field(default_factory=dict)
    timeout_seconds: int = 300
    full: bool = False

    def __post_init__(self) -> None:
        object.__setattr__(
            self,
            "script_overrides",
            MappingProxyType(dict(self.script_overrides)),
        )


@dataclasses.dataclass(frozen=True)
class GateResult:
    """Outcome of a single automated release-readiness gate."""

    gate: str
    status: str  # "PASS", "FAIL", or "SKIPPED"
    exit_code: int | None
    duration_ms: int
    summary: str
    commands: tuple[tuple[str, ...], ...] = ()
    output_excerpt: str = ""

    def to_dict(self) -> dict[str, Any]:
        return {
            "gate": self.gate,
            "status": self.status,
            "exit_code": self.exit_code,
            "duration_ms": self.duration_ms,
            "summary": self.summary,
            "commands": [list(cmd) for cmd in self.commands],
            "output_excerpt": self.output_excerpt,
        }


@dataclasses.dataclass(frozen=True)
class RehearsalReport:
    """Complete immutable release-readiness rehearsal report."""

    repo: Path
    version: str
    passed: bool
    results: tuple[GateResult, ...]
    staged_modules: tuple[str, ...]
    pending_gates: Mapping[str, str] = dataclasses.field(default_factory=lambda: PENDING_NON_AUTOMATED_GATES)
    full: bool = False

    @property
    def overall_status(self) -> str:
        if not self.passed:
            return "FAIL"
        return "PASS_AUTOMATED_PENDING_MANUAL" if self.full else "PASS_DIAGNOSTIC_ONLY"

    def to_dict(self) -> dict[str, Any]:
        counts = {
            "pass": sum(1 for r in self.results if r.status == "PASS"),
            "fail": sum(1 for r in self.results if r.status == "FAIL"),
            "skipped": sum(1 for r in self.results if r.status == "SKIPPED"),
        }
        return {
            "version": self.version,
            "repo": str(self.repo),
            "staged_modules": list(self.staged_modules),
            "overall_status": self.overall_status,
            "mode": "full" if self.full else "diagnostic",
            "checks_passed": self.passed,
            "automated_passed": self.passed and self.full,
            "counts": counts,
            "gates": [r.to_dict() for r in self.results],
            "pending_gates": dict(self.pending_gates),
            "pending_gate_details": {
                key: dict(info) for key, info in PENDING_NON_AUTOMATED_DETAILS.items()
            },
        }


def validate_version(version: str) -> str:
    stripped = version.strip()
    if not stripped or stripped != version:
        raise ValueError(f"Invalid release version: {version!r}")
    if "/" in stripped or "\\" in stripped or ".." in stripped:
        raise ValueError(f"Release version must not contain path separators or '..': {version!r}")
    return stripped


def discover_staged_modules(repo: Path, version: str) -> tuple[StagedModule, ...]:
    """Discover staged Maven modules matching the Parchment release layout."""
    found: list[StagedModule] = []
    for spec in ALL_ARTIFACTS:
        prefix = spec.staged_prefix(repo, version)
        archive = Path(f"{prefix}{spec.primary_suffix}")
        if archive.is_file():
            found.append(
                StagedModule(
                    module=spec.module,
                    artifact_id=spec.artifact_id,
                    extension=spec.primary_suffix,
                    prefix=prefix,
                    archive=archive,
                    marker_pom=spec.marker.staged_pom_path(repo, version) if spec.marker else None,
                )
            )
    return tuple(found)


def trim_excerpt(text: str, limit: int = MAX_EXCERPT_CHARS) -> str:
    normalized = text.replace("\r\n", "\n").strip()
    if len(normalized) <= limit:
        return normalized
    return normalized[: limit - 16].rstrip() + "\n... [truncated]"


def child_env(scripts_dir: Path) -> dict[str, str]:
    env = dict(os.environ)
    existing = env.get("PYTHONPATH", "")
    scripts_str = str(scripts_dir)
    env["PYTHONPATH"] = f"{scripts_str}{os.pathsep}{existing}" if existing else scripts_str
    return env


def run_commands(
    gate: str,
    commands: Sequence[tuple[str, ...]],
    *,
    cwd: Path,
    scripts_dir: Path,
    fail_fast: bool,
    timeout_seconds: int,
) -> GateResult:
    start = time.monotonic()
    outputs: list[str] = []
    executed: list[tuple[str, ...]] = []
    first_failure_code: int | None = None
    failed_count = 0

    env = child_env(scripts_dir)
    for cmd in commands:
        executed.append(cmd)
        try:
            proc = subprocess.run(
                list(cmd),
                cwd=cwd,
                env=env,
                capture_output=True,
                text=True,
                timeout=timeout_seconds,
            )
        except subprocess.TimeoutExpired as exc:
            first_failure_code = first_failure_code or 124
            failed_count += 1
            outputs.append(f"Command timed out after {timeout_seconds}s: {' '.join(cmd)}")
            if exc.stderr:
                stderr_text = (
                    exc.stderr.decode("utf-8", errors="replace")
                    if isinstance(exc.stderr, bytes)
                    else exc.stderr
                )
                outputs.append(stderr_text)
            if fail_fast:
                break
            continue
        except OSError as exc:
            first_failure_code = first_failure_code or 1
            failed_count += 1
            outputs.append(f"Failed to launch command {' '.join(cmd)}: {exc}")
            if fail_fast:
                break
            continue

        combined = "\n".join(part for part in (proc.stdout.strip(), proc.stderr.strip()) if part)
        if combined:
            outputs.append(combined)
        if proc.returncode != 0:
            if first_failure_code is None:
                first_failure_code = proc.returncode
            failed_count += 1
            if fail_fast:
                break

    duration_ms = max(0, int(round((time.monotonic() - start) * 1000)))
    excerpt = trim_excerpt("\n".join(outputs))
    if failed_count == 0:
        return GateResult(
            gate=gate,
            status="PASS",
            exit_code=0,
            duration_ms=duration_ms,
            summary=f"Passed ({len(executed)} check(s))",
            commands=tuple(executed),
            output_excerpt=excerpt,
        )
    return GateResult(
        gate=gate,
        status="FAIL",
        exit_code=first_failure_code if first_failure_code is not None else 1,
        duration_ms=duration_ms,
        summary=f"Failed ({failed_count}/{len(executed)} check(s) failed)",
        commands=tuple(executed),
        output_excerpt=excerpt,
    )


def missing_or_skip(gate: str, *, explicit: bool, reason: str) -> GateResult:
    if explicit:
        return GateResult(gate=gate, status="FAIL", exit_code=1, duration_ms=0, summary=reason)
    return GateResult(gate=gate, status="SKIPPED", exit_code=None, duration_ms=0, summary=reason)


def resolve_script(
    gate: str,
    default_names: tuple[str, ...],
    scripts_dir: Path,
    overrides: Mapping[str, Path],
) -> Path | None:
    if gate in overrides:
        candidate = overrides[gate]
        return candidate if candidate.is_file() else None
    for name in default_names:
        candidate = scripts_dir / name
        if candidate.is_file():
            return candidate
    return None


def format_json_report(report: RehearsalReport) -> str:
    """Serialize a rehearsal report as deterministic indented JSON."""
    return json.dumps(report.to_dict(), indent=2, sort_keys=True) + "\n"


def format_markdown_report(report: RehearsalReport) -> str:
    """Render a concise Markdown readiness report with explicit pending manual gates."""
    status_label = "FAIL"
    if report.passed:
        status_label = (
            "PASS (all automated gates passed, manual and hardware checks pending)"
            if report.full
            else "PASS (diagnostic only, run --full for release readiness)"
        )
    staged_list = ", ".join(f"`{m}`" for m in report.staged_modules) if report.staged_modules else "_none_"
    lines = [
        f"# Release Readiness Rehearsal (`{report.version}`)",
        "",
        f"- **Automated Verdict:** {status_label}",
        f"- **Staged Repository:** `{report.repo}`",
        f"- **Discovered Modules:** {staged_list}",
        "",
        "## Automated Gates",
        "",
        "| Gate | Status | Exit | Duration (ms) | Summary |",
        "| --- | --- | --- | ---: | --- |",
    ]
    for result in report.results:
        exit_str = "-" if result.exit_code is None else str(result.exit_code)
        safe_summary = result.summary.replace("|", "\\|").replace("\n", " ")
        lines.append(
            f"| `{result.gate}` | {result.status} | {exit_str} | {result.duration_ms} | {safe_summary} |"
        )

    failures = [r for r in report.results if r.status == "FAIL" and r.output_excerpt]
    if failures:
        lines.extend(["", "## Failure Output Excerpts", ""])
        for failure in failures:
            lines.append(f"### `{failure.gate}` (exit {failure.exit_code})")
            lines.append("")
            lines.append("```text")
            lines.append(failure.output_excerpt)
            lines.append("```")
            lines.append("")

    lines.extend(["", "## Maintainer-Only & Pending Hardware Gates", ""])
    for key, status in report.pending_gates.items():
        detail = PENDING_NON_AUTOMATED_DETAILS[key]["detail"]
        lines.append(f"- `{key}: {status}` — {detail}")
    lines.append("")
    return "\n".join(lines)


def parse_gates(raw_values: Sequence[str] | None) -> tuple[str, ...] | None:
    if not raw_values:
        return None
    selected: list[str] = []
    seen: set[str] = set()
    for chunk in raw_values:
        for item in chunk.split(","):
            name = item.strip()
            if not name:
                continue
            if name not in ALL_GATES:
                raise ValueError(f"Unknown gate {name!r}. Valid gates: {', '.join(ALL_GATES)}")
            if name not in seen:
                seen.add(name)
                selected.append(name)
    if not selected:
        raise ValueError("--gates did not specify any gate names")
    return tuple(selected)


def parse_script_overrides(raw_values: Sequence[str] | None) -> dict[str, Path]:
    overrides: dict[str, Path] = {}
    if not raw_values:
        return overrides
    for spec in raw_values:
        gate, sep, raw_path = spec.partition("=")
        gate = gate.strip()
        raw_path = raw_path.strip()
        if not sep or not gate or not raw_path:
            raise ValueError(f"Invalid --script override {spec!r}; expected GATE=PATH")
        if gate not in ALL_GATES:
            raise ValueError(f"Unknown gate in --script override: {gate!r}")
        overrides[gate] = Path(raw_path)
    return overrides
