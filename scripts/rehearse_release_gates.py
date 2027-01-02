# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Run offline staged-release readiness gates and emit a deterministic report.

This orchestrator executes installed automated release verification scripts against a
staged Maven repository without touching signing keys, Maven Central credentials,
release tags, or Stable documentation promotion. Non-automated maintainer, physical
hardware, and human accessibility gates are always reported explicitly as pending.
"""

from __future__ import annotations

import argparse
from collections.abc import Sequence
import importlib.util
from pathlib import Path
import sys


def _bootstrap_parchment_verify() -> None:
    if "parchment_verify" in sys.modules:
        return
    try:
        import parchment_verify  # noqa: F401
        return
    except ModuleNotFoundError:
        pass
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load parchment_verify from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


_bootstrap_parchment_verify()

from parchment_verify.manifest import ALL_ARTIFACTS  # noqa: E402
from parchment_verify.rehearsal_model import (  # noqa: E402, F401
    ALL_GATES,
    LINT_REQUIRED_MODULES,
    MAX_EXCERPT_CHARS,
    PENDING_NON_AUTOMATED_DETAILS,
    PENDING_NON_AUTOMATED_GATES,
    PROFILE_REQUIRED_MODULES,
    GateResult,
    RehearsalConfig,
    RehearsalReport,
    StagedModule,
    child_env as _child_env,
    discover_staged_modules,
    format_json_report,
    format_markdown_report,
    missing_or_skip as _missing_or_skip,
    parse_gates as _parse_gates,
    parse_script_overrides as _parse_script_overrides,
    resolve_script as _resolve_script,
    run_commands as _run_commands,
    trim_excerpt as _trim_excerpt,
    validate_version as _validate_version,
)
from parchment_verify.rehearsal_plan import (  # noqa: E402, F401
    plan_gate_commands as _plan_gate_commands,
    resolve_full_config,
)


def _full_config(config: RehearsalConfig) -> RehearsalConfig:
    return resolve_full_config(config, script_file=Path(__file__))


def rehearse_release_gates(config: RehearsalConfig) -> RehearsalReport:
    """Execute selected offline release-readiness gates and return an immutable report."""
    version = _validate_version(config.version)
    if config.full:
        config = _full_config(config)
    if not config.repo.is_dir():
        raise ValueError(f"Staged Maven repository directory does not exist: {config.repo}")
    if config.timeout_seconds <= 0:
        raise ValueError(f"timeout_seconds must be positive: {config.timeout_seconds}")

    scripts_dir = (
        config.scripts_dir
        if config.scripts_dir is not None
        else Path(__file__).resolve().parent
    )
    project_root = (
        config.project_root
        if config.project_root is not None
        else scripts_dir.parent
    )

    explicit = config.full or config.gates is not None
    selected_gates = config.gates if config.gates is not None else ALL_GATES
    if not selected_gates:
        raise ValueError("At least one gate must be selected")
    unknown = [g for g in selected_gates if g not in ALL_GATES]
    if unknown:
        raise ValueError(f"Unknown release gate(s): {unknown}. Valid gates: {list(ALL_GATES)}")

    staged = discover_staged_modules(config.repo, version)
    results: list[GateResult] = []
    failed_gate: str | None = None
    for gate in selected_gates:
        if failed_gate is not None and config.fail_fast:
            results.append(
                GateResult(
                    gate=gate,
                    status="SKIPPED",
                    exit_code=None,
                    duration_ms=0,
                    summary=f"Skipped due to --fail-fast after {failed_gate} failed",
                )
            )
            continue

        planned = _plan_gate_commands(
            gate,
            config,
            project_root=project_root,
            scripts_dir=scripts_dir,
            staged=staged,
            explicit=explicit,
        )
        if isinstance(planned, GateResult):
            result = planned
        else:
            result = _run_commands(
                gate,
                planned,
                cwd=project_root,
                scripts_dir=scripts_dir,
                fail_fast=config.fail_fast,
                timeout_seconds=config.timeout_seconds,
            )
        results.append(result)
        if result.status == "FAIL" and failed_gate is None:
            failed_gate = gate

    passed_count = sum(1 for r in results if r.status == "PASS")
    failed_count = sum(1 for r in results if r.status == "FAIL")
    overall_passed = failed_count == 0 and passed_count > 0
    if config.full:
        overall_passed = passed_count == len(ALL_GATES) and len(staged) == len(ALL_ARTIFACTS)

    return RehearsalReport(
        repo=config.repo,
        version=version,
        passed=overall_passed,
        full=config.full,
        results=tuple(results),
        staged_modules=tuple(m.module for m in staged),
        pending_gates=PENDING_NON_AUTOMATED_GATES,
    )


def _configuration_failure(args: argparse.Namespace, error: Exception) -> RehearsalReport:
    failure = GateResult("configuration", "FAIL", 2, 0, str(error))
    return RehearsalReport(
        repo=args.repo,
        version=args.version,
        passed=False,
        results=(failure,),
        staged_modules=(),
        full=args.full,
    )


def _write_reports(args: argparse.Namespace, report: RehearsalReport) -> str:
    md_text = format_markdown_report(report)
    if args.report_json is not None:
        args.report_json.parent.mkdir(parents=True, exist_ok=True)
        args.report_json.write_text(format_json_report(report), encoding="utf-8")
    if args.report_md is not None:
        args.report_md.parent.mkdir(parents=True, exist_ok=True)
        args.report_md.write_text(md_text, encoding="utf-8")
    return md_text


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True, help="Staged Maven repository directory")
    parser.add_argument("--version", required=True, help="Staged Maven version (e.g. 4.0.0-rc1)")
    parser.add_argument("--project-root", type=Path, default=None, help="Repository checkout root")
    parser.add_argument("--scripts-dir", type=Path, default=None, help="Directory containing gate scripts")
    parser.add_argument(
        "--gates",
        action="append",
        default=None,
        help=f"Comma-separated or repeatable gate list (choices: {', '.join(ALL_GATES)})",
    )
    parser.add_argument(
        "--script",
        action="append",
        default=None,
        metavar="GATE=PATH",
        help="Explicit script path override for a specific gate",
    )
    parser.add_argument(
        "--fail-fast",
        action="store_true",
        help="Stop executing remaining gates after the first failure",
    )
    parser.add_argument(
        "--full",
        action="store_true",
        help="Require every automated release gate, the staged bundle and Compose metrics. "
        "By default run diagnostic checks only.",
    )
    parser.add_argument("--release-bundle", type=Path, default=None, help="Optional release bundle directory")
    parser.add_argument("--abi-baseline-dir", type=Path, default=None, help="Directory of <module>.api baselines")
    parser.add_argument("--abi-compat", action="store_true", help="Run check_public_abi.py in --check-compat mode")
    parser.add_argument("--abi-strict-exact", action="store_true", help="With --abi-compat, fail on additions")
    parser.add_argument("--budgets", type=Path, default=None, help="Path to footprint.json budget config")
    parser.add_argument("--allow-missing-d8", action="store_true", help="Forward --allow-missing-d8 to footprint check")
    parser.add_argument("--lockfiles-only", action="store_true", help="Forward --lockfiles-only to footprint check")
    parser.add_argument("--compose-metrics-dir", type=Path, default=None, help="Compose Compiler metrics report dir")
    parser.add_argument("--compose-metrics-allowlist", type=Path, default=None, help="Compose metrics allowlist file")
    parser.add_argument(
        "--compose-metrics-public-classes",
        type=Path,
        default=None,
        help="Public classes list for Compose metrics filtering",
    )
    parser.add_argument(
        "--compose-metrics-archive",
        type=Path,
        default=None,
        help="AAR/JAR archive for Compose metrics public class filtering",
    )
    parser.add_argument(
        "--apk",
        action="append",
        dest="apks",
        type=Path,
        default=[],
        help="Optional APK path to check for 16 KB ZIP & ELF alignment (repeatable)",
    )
    parser.add_argument(
        "--require-uncompressed-apk",
        action="store_true",
        help="Reject compressed native libraries in --apk inputs",
    )
    parser.add_argument("--require-profile", action="store_true", help="Require baseline-prof.txt in AARs")
    parser.add_argument("--require-lint", action="store_true", help="Require lint.jar in AARs")
    parser.add_argument("--timeout-seconds", type=int, default=300, help="Per-command timeout in seconds")
    parser.add_argument("--report-json", type=Path, default=None, help="Write deterministic JSON report to file")
    parser.add_argument("--report-md", type=Path, default=None, help="Write concise Markdown report to file")
    args = parser.parse_args(argv)

    try:
        gates = _parse_gates(args.gates)
        overrides = _parse_script_overrides(args.script)
    except ValueError as error:
        _write_reports(args, _configuration_failure(args, error))
        parser.error(str(error))

    config = RehearsalConfig(
        repo=args.repo,
        full=args.full,
        version=args.version,
        project_root=args.project_root,
        scripts_dir=args.scripts_dir,
        gates=gates,
        fail_fast=args.fail_fast,
        release_bundle=args.release_bundle,
        abi_baseline_dir=args.abi_baseline_dir,
        abi_compat=args.abi_compat,
        abi_strict_exact=args.abi_strict_exact,
        budgets=args.budgets,
        allow_missing_d8=args.allow_missing_d8,
        lockfiles_only=args.lockfiles_only,
        compose_metrics_dir=args.compose_metrics_dir,
        compose_metrics_allowlist=args.compose_metrics_allowlist,
        compose_metrics_public_classes=args.compose_metrics_public_classes,
        compose_metrics_archive=args.compose_metrics_archive,
        apks=tuple(args.apks),
        require_uncompressed_apk=args.require_uncompressed_apk,
        require_profile=args.require_profile,
        require_lint=args.require_lint,
        script_overrides=overrides,
        timeout_seconds=args.timeout_seconds,
    )

    try:
        report = rehearse_release_gates(config)
        exit_code = 0 if report.passed else 1
    except (OSError, ValueError) as error:
        print(f"Release rehearsal configuration error: {error}", file=sys.stderr)
        exit_code = 2
        report = _configuration_failure(args, error)

    print(_write_reports(args, report), end="")
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
