# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Per-gate command planning and full-rehearsal configuration resolution."""

from __future__ import annotations

import dataclasses
import json
from pathlib import Path
import sys

from parchment_verify.manifest import (
    ALL_ARTIFACTS,
    PUBLISHED_ARTIFACTS,
    all_artifact_for_module,
)
from parchment_verify.rehearsal_model import (
    LINT_REQUIRED_MODULES,
    PROFILE_REQUIRED_MODULES,
    GateResult,
    RehearsalConfig,
    StagedModule,
    missing_or_skip,
    resolve_script,
    validate_version,
)


def _plan_maven_or_bom(
    gate: str,
    config: RehearsalConfig,
    scripts_dir: Path,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    platform = gate == "bom-artifact"
    verifier = "check_bom_artifact.py" if platform else "check_maven_archives.py"
    script = resolve_script(gate, (verifier,), scripts_dir, config.script_overrides)
    if script is None:
        return GateResult(gate, "FAIL", 1, 0, f"Script not installed: {verifier}")
    commands: list[tuple[str, ...]] = []
    missing: list[str] = []
    for spec in ALL_ARTIFACTS:
        if (spec.packaging == "pom") != platform:
            continue
        prefix = spec.staged_prefix(config.repo, config.version)
        files = [Path(f"{prefix}{suffix}") for suffix in spec.all_suffixes]
        cmd = [py, "-B", str(script)]
        if platform:
            cmd.extend(["--bom-dir", str(prefix.parent), "--version", config.version])
        else:
            cmd.extend([spec.module, str(prefix)])
        if spec.marker is not None:
            marker = spec.marker.staged_pom_path(config.repo, config.version)
            files.append(marker)
            cmd.extend(["--marker-pom", str(marker)])
        missing.extend(path.name for path in files if not path.is_file() or not path.stat().st_size)
        commands.append(tuple(cmd))
    if missing:
        reason = f"Missing or empty staged files in {config.repo}: {', '.join(missing)}"
        return GateResult(gate, "FAIL", 1, 0, reason)
    return tuple(commands)


def _plan_release_artifacts(
    gate: str,
    config: RehearsalConfig,
    scripts_dir: Path,
    explicit: bool,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    script = resolve_script(
        gate,
        ("check_release_inventory.py",)
        if config.full
        else ("check_release_artifacts.py", "check_release_inventory.py"),
        scripts_dir,
        config.script_overrides,
    )
    if script is None:
        return missing_or_skip(
            gate,
            explicit=explicit,
            reason="Script not installed: check_release_artifacts.py or check_release_inventory.py",
        )
    if script.name == "check_release_inventory.py":
        if config.release_bundle is None:
            return missing_or_skip(
                gate,
                explicit=explicit,
                reason="No --release-bundle provided for check_release_inventory.py",
            )
        if not config.release_bundle.exists():
            return GateResult(
                gate=gate,
                status="FAIL",
                exit_code=1,
                duration_ms=0,
                summary=f"Release bundle path does not exist: {config.release_bundle}",
            )
        return (
            (
                py,
                "-B",
                str(script),
                str(config.release_bundle),
                "--version",
                config.version,
                "--staged-repo",
                str(config.repo),
            ),
        )
    cmd = [py, "-B", str(script), "--repo", str(config.repo), "--version", config.version]
    if config.release_bundle is not None:
        if not config.release_bundle.exists():
            return GateResult(
                gate=gate,
                status="FAIL",
                exit_code=1,
                duration_ms=0,
                summary=f"Release bundle path does not exist: {config.release_bundle}",
            )
        cmd.extend(["--bundle", str(config.release_bundle)])
    return (tuple(cmd),)


def _plan_alignment_16kb(
    gate: str,
    config: RehearsalConfig,
    scripts_dir: Path,
    staged: tuple[StagedModule, ...],
    explicit: bool,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    script = resolve_script(gate, ("check_16kb_alignment.py",), scripts_dir, config.script_overrides)
    if script is None:
        return missing_or_skip(gate, explicit=explicit, reason="Script not installed: check_16kb_alignment.py")
    commands: list[tuple[str, ...]] = []
    adpf_aars = [m.archive for m in staged if m.module == "adpf" and m.extension == ".aar"]
    other_aars = [m.archive for m in staged if m.module != "adpf" and m.extension == ".aar"]
    if adpf_aars:
        commands.append((py, "-B", str(script), "--require-native", *(str(p) for p in adpf_aars)))
    if other_aars:
        commands.append((py, "-B", str(script), *(str(p) for p in other_aars)))
    for apk in config.apks:
        if not apk.is_file():
            return GateResult(
                gate=gate,
                status="FAIL",
                exit_code=1,
                duration_ms=0,
                summary=f"APK file does not exist: {apk}",
            )
        apk_cmd = [py, "-B", str(script)]
        if config.require_uncompressed_apk:
            apk_cmd.append("--require-uncompressed")
        apk_cmd.append(str(apk))
        commands.append(tuple(apk_cmd))
    if not commands:
        return missing_or_skip(
            gate,
            explicit=explicit,
            reason="No staged AAR or --apk inputs found for 16 KB alignment verification",
        )
    return tuple(commands)


def _plan_public_abi(
    gate: str,
    config: RehearsalConfig,
    project_root: Path,
    scripts_dir: Path,
    staged: tuple[StagedModule, ...],
    explicit: bool,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    script = resolve_script(gate, ("check_public_abi.py",), scripts_dir, config.script_overrides)
    if script is None:
        return missing_or_skip(gate, explicit=explicit, reason="Script not installed: check_public_abi.py")
    baseline_dir = config.abi_baseline_dir
    if baseline_dir is not None:
        if not baseline_dir.is_dir():
            return GateResult(
                gate=gate,
                status="FAIL",
                exit_code=1,
                duration_ms=0,
                summary=f"ABI baseline directory does not exist: {baseline_dir}",
            )
    else:
        default_abi = project_root / "checks/abi"
        if default_abi.is_dir() and any(default_abi.glob("*.api")):
            baseline_dir = default_abi
        else:
            return missing_or_skip(
                gate,
                explicit=explicit,
                reason="No --abi-baseline-dir provided and checks/abi has no .api snapshots",
            )
    if config.full:
        for spec in PUBLISHED_ARTIFACTS:
            snapshot = baseline_dir / f"{spec.module}.api"
            if not snapshot.is_file() or not any(
                line.startswith(("public ", "protected "))
                for line in snapshot.read_text(encoding="utf-8").splitlines()
            ):
                return GateResult(gate, "FAIL", 1, 0, f"Missing or empty ABI snapshot: {snapshot}")
    commands: list[tuple[str, ...]] = []
    for item in staged:
        if item.extension == ".pom":
            continue
        snapshot = baseline_dir / f"{item.module}.api"
        if not snapshot.is_file():
            continue
        if config.abi_compat:
            cmd = [py, "-B", str(script), "--check-compat", str(snapshot), str(item.archive)]
            if config.abi_strict_exact:
                cmd.append("--strict-exact")
            commands.append(tuple(cmd))
        else:
            commands.append(
                (py, "-B", str(script), "--check", "--archive", str(item.archive), "--snapshot", str(snapshot))
            )
    if not commands:
        return GateResult(
            gate=gate,
            status="FAIL",
            exit_code=1,
            duration_ms=0,
            summary=f"No matching <module>.api baselines in {baseline_dir} for staged modules",
        )
    return tuple(commands)


def _plan_footprint_budgets(
    gate: str,
    config: RehearsalConfig,
    project_root: Path,
    scripts_dir: Path,
    explicit: bool,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    script = resolve_script(gate, ("check_footprint_budgets.py",), scripts_dir, config.script_overrides)
    if script is None:
        return missing_or_skip(
            gate, explicit=explicit, reason="Script not installed: check_footprint_budgets.py"
        )
    budgets_path = config.budgets
    if budgets_path is not None:
        if not budgets_path.is_file():
            return GateResult(
                gate=gate,
                status="FAIL",
                exit_code=1,
                duration_ms=0,
                summary=f"Footprint budget config does not exist: {budgets_path}",
            )
    else:
        default_budgets = project_root / "checks/budgets/footprint.json"
        if default_budgets.is_file():
            budgets_path = default_budgets
        else:
            return missing_or_skip(
                gate,
                explicit=explicit,
                reason="No --budgets config provided and checks/budgets/footprint.json is absent",
            )
    if config.full:
        required = {a.module for a in ALL_ARTIFACTS if a.packaging != "pom"}
        required.add("lint")
        content = json.loads(budgets_path.read_text(encoding="utf-8"))
        modules = content.get("modules") if isinstance(content, dict) else None
        missing = required.difference(modules) if isinstance(modules, dict) else required
        if missing:
            names = ", ".join(sorted(missing))
            return GateResult(gate, "FAIL", 1, 0, f"Missing footprint budgets for {names}")
        for spec in ALL_ARTIFACTS:
            if spec.packaging != "aar":
                continue
            budget = modules[spec.module]
            if not isinstance(budget, dict) or budget.get("max_dex_methods") is None:
                return GateResult(gate, "FAIL", 1, 0, f"Missing DEX budget for {spec.module}")
    cmd = [
        py,
        "-B",
        str(script),
        "--check",
        "--repo",
        str(project_root),
        "--config",
        str(budgets_path),
        "--staged-repo",
        str(config.repo),
        "--version",
        config.version,
    ]
    if config.allow_missing_d8:
        cmd.append("--allow-missing-d8")
    if config.lockfiles_only:
        cmd.append("--lockfiles-only")
    return (tuple(cmd),)


def _plan_aar_extras(
    gate: str,
    config: RehearsalConfig,
    scripts_dir: Path,
    staged: tuple[StagedModule, ...],
    explicit: bool,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    script = resolve_script(gate, ("check_aar_extras.py",), scripts_dir, config.script_overrides)
    if script is None:
        return missing_or_skip(gate, explicit=explicit, reason="Script not installed: check_aar_extras.py")
    aars = [m for m in staged if m.extension == ".aar"]
    if not aars:
        return missing_or_skip(
            gate, explicit=explicit, reason="No staged AARs found for AAR extras verification"
        )
    commands: list[tuple[str, ...]] = []
    for item in aars:
        cmd = [py, "-B", str(script), "--aar", str(item.archive)]
        if config.require_profile and item.module in PROFILE_REQUIRED_MODULES:
            cmd.append("--require-profile")
        if config.require_lint and item.module in LINT_REQUIRED_MODULES:
            cmd.append("--require-lint")
        commands.append(tuple(cmd))
    return tuple(commands)


def _plan_compose_metrics(
    gate: str,
    config: RehearsalConfig,
    scripts_dir: Path,
    explicit: bool,
    py: str,
) -> tuple[tuple[str, ...], ...] | GateResult:
    script = resolve_script(gate, ("check_compose_metrics.py",), scripts_dir, config.script_overrides)
    if script is None:
        return missing_or_skip(gate, explicit=explicit, reason="Script not installed: check_compose_metrics.py")
    if config.compose_metrics_dir is None:
        return missing_or_skip(
            gate,
            explicit=explicit,
            reason="No --compose-metrics-dir provided for Compose Compiler metrics verification",
        )
    if not config.compose_metrics_dir.is_dir():
        return GateResult(
            gate=gate,
            status="FAIL",
            exit_code=1,
            duration_ms=0,
            summary=f"Compose metrics directory does not exist: {config.compose_metrics_dir}",
        )
    cmd = [py, "-B", str(script), str(config.compose_metrics_dir)]
    if config.full:
        cmd.append("--require-complete")
    if config.compose_metrics_allowlist is not None:
        cmd.extend(["--allowlist", str(config.compose_metrics_allowlist)])
    if config.compose_metrics_public_classes is not None:
        cmd.extend(["--public-classes", str(config.compose_metrics_public_classes)])
    if config.compose_metrics_archive is not None:
        cmd.extend(["--archive", str(config.compose_metrics_archive)])
    return (tuple(cmd),)


def plan_gate_commands(
    gate: str,
    config: RehearsalConfig,
    *,
    project_root: Path,
    scripts_dir: Path,
    staged: tuple[StagedModule, ...],
    explicit: bool,
) -> tuple[tuple[str, ...], ...] | GateResult:
    py = sys.executable

    if gate in ("maven-archives", "bom-artifact"):
        return _plan_maven_or_bom(gate, config, scripts_dir, py)
    if gate == "release-artifacts":
        return _plan_release_artifacts(gate, config, scripts_dir, explicit, py)
    if gate == "alignment-16kb":
        return _plan_alignment_16kb(gate, config, scripts_dir, staged, explicit, py)
    if gate == "public-abi":
        return _plan_public_abi(gate, config, project_root, scripts_dir, staged, explicit, py)
    if gate == "footprint-budgets":
        return _plan_footprint_budgets(gate, config, project_root, scripts_dir, explicit, py)
    if gate == "aar-extras":
        return _plan_aar_extras(gate, config, scripts_dir, staged, explicit, py)
    if gate == "compose-metrics":
        return _plan_compose_metrics(gate, config, scripts_dir, explicit, py)
    if gate == "kotlin-kdoc":
        script = resolve_script(gate, ("check_kotlin_kdoc.py",), scripts_dir, config.script_overrides)
        if script is None:
            return missing_or_skip(gate, explicit=explicit, reason="Script not installed: check_kotlin_kdoc.py")
        return ((py, "-B", str(script), "--strict", "--require-tags", "--repo", str(project_root)),)
    if gate == "compatibility-matrix":
        script = resolve_script(
            gate, ("check_compatibility_matrix.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return missing_or_skip(
                gate,
                explicit=explicit,
                reason="Script not installed: check_compatibility_matrix.py",
            )
        return ((py, "-B", str(script), "--repo", str(project_root)),)

    raise ValueError(f"Unknown release gate: {gate!r}")


def resolve_full_config(config: RehearsalConfig, *, script_file: Path) -> RehearsalConfig:
    """Bind a full run to this checkout's verifiers, published ABI and footprint limits."""
    if config.release_bundle is None or config.compose_metrics_dir is None:
        raise ValueError("--full requires --release-bundle and --compose-metrics-dir")
    if config.gates is not None or config.script_overrides or config.scripts_dir or config.project_root:
        raise ValueError("--full runs all gates from this checkout without script or root overrides")
    if config.allow_missing_d8 or config.lockfiles_only:
        raise ValueError("--full requires D8 and all footprint checks")
    if config.budgets or config.abi_baseline_dir or config.compose_metrics_allowlist:
        raise ValueError("--full uses the checked-in budgets, stable ABI and Compose allowlist")
    if config.compose_metrics_public_classes or config.compose_metrics_archive:
        raise ValueError("--full obtains public Compose classes from the staged compose-native AAR")

    root = script_file.resolve().parent.parent
    try:
        versions = json.loads((root / "website/versions.json").read_text(encoding="utf-8"))
        stable = versions["stable"]["version"]
    except (KeyError, TypeError, OSError, ValueError) as error:
        raise ValueError("--full requires Stable version metadata in website/versions.json") from error
    if not isinstance(stable, str):
        raise ValueError("--full requires a Stable version string")
    abi = root / "checks/abi" / validate_version(stable)
    native = all_artifact_for_module("compose-native")
    prefix = native.staged_prefix(config.repo.resolve(), config.version)
    return dataclasses.replace(
        config,
        repo=config.repo.resolve(),
        release_bundle=config.release_bundle.resolve(),
        abi_baseline_dir=abi,
        abi_compat=True,
        require_profile=True,
        require_lint=True,
        compose_metrics_dir=config.compose_metrics_dir.resolve(),
        compose_metrics_allowlist=root / "checks/compose-metrics/allowlist.txt",
        compose_metrics_archive=Path(f"{prefix}{native.primary_suffix}"),
        apks=tuple(apk.resolve() for apk in config.apks),
    )
