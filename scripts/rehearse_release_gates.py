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
from collections.abc import Mapping, Sequence
import dataclasses
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from types import MappingProxyType
from typing import Any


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

def _manifest():
    path = Path(__file__).with_name("release_manifest.py")
    spec = importlib.util.spec_from_file_location("release_manifest", path)
    if spec is None or spec.loader is None:
        raise ImportError(f"Cannot load {path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


_MANIFEST = _manifest()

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


def _validate_version(version: str) -> str:
    stripped = version.strip()
    if not stripped or stripped != version:
        raise ValueError(f"Invalid release version: {version!r}")
    if "/" in stripped or "\\" in stripped or ".." in stripped:
        raise ValueError(f"Release version must not contain path separators or '..': {version!r}")
    return stripped


def discover_staged_modules(repo: Path, version: str) -> tuple[StagedModule, ...]:
    """Discover staged Maven modules matching the Parchment release layout."""
    found: list[StagedModule] = []
    for spec in _MANIFEST.ALL_ARTIFACTS:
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


def _trim_excerpt(text: str, limit: int = MAX_EXCERPT_CHARS) -> str:
    normalized = text.replace("\r\n", "\n").strip()
    if len(normalized) <= limit:
        return normalized
    return normalized[: limit - 16].rstrip() + "\n... [truncated]"


def _child_env(scripts_dir: Path) -> dict[str, str]:
    env = dict(os.environ)
    existing = env.get("PYTHONPATH", "")
    scripts_str = str(scripts_dir)
    env["PYTHONPATH"] = f"{scripts_str}{os.pathsep}{existing}" if existing else scripts_str
    return env


def _run_commands(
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

    env = _child_env(scripts_dir)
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
    excerpt = _trim_excerpt("\n".join(outputs))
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


def _missing_or_skip(gate: str, *, explicit: bool, reason: str) -> GateResult:
    if explicit:
        return GateResult(
            gate=gate,
            status="FAIL",
            exit_code=1,
            duration_ms=0,
            summary=reason,
        )
    return GateResult(
        gate=gate,
        status="SKIPPED",
        exit_code=None,
        duration_ms=0,
        summary=reason,
    )


def _resolve_script(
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


def _plan_gate_commands(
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
        # Plan against the manifest so a missing artifact cannot silently drop out of a run.
        # The platform has its own verifier and no binary, sources or documentation.
        platform = gate == "bom-artifact"
        verifier = "check_bom_artifact.py" if platform else "check_maven_archives.py"
        script = _resolve_script(gate, (verifier,), scripts_dir, config.script_overrides)
        if script is None:
            return GateResult(gate, "FAIL", 1, 0, f"Script not installed: {verifier}")
        commands: list[tuple[str, ...]] = []
        missing = []
        for spec in _MANIFEST.ALL_ARTIFACTS:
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

    if gate == "release-artifacts":
        script = _resolve_script(
            gate,
            ("check_release_inventory.py",) if config.full else (
                "check_release_artifacts.py", "check_release_inventory.py",
            ),
            scripts_dir,
            config.script_overrides,
        )
        if script is None:
            return _missing_or_skip(
                gate,
                explicit=explicit,
                reason="Script not installed: check_release_artifacts.py or check_release_inventory.py",
            )
        if script.name == "check_release_inventory.py":
            if config.release_bundle is None:
                return _missing_or_skip(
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
            return ((
                py, "-B", str(script), str(config.release_bundle),
                "--version", config.version, "--staged-repo", str(config.repo),
            ),)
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

    if gate == "alignment-16kb":
        script = _resolve_script(
            gate, ("check_16kb_alignment.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
                gate, explicit=explicit, reason="Script not installed: check_16kb_alignment.py"
            )
        commands = []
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
            return _missing_or_skip(
                gate,
                explicit=explicit,
                reason="No staged AAR or --apk inputs found for 16 KB alignment verification",
            )
        return tuple(commands)

    if gate == "public-abi":
        script = _resolve_script(
            gate, ("check_public_abi.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
                gate, explicit=explicit, reason="Script not installed: check_public_abi.py"
            )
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
                return _missing_or_skip(
                    gate,
                    explicit=explicit,
                    reason="No --abi-baseline-dir provided and checks/abi has no .api snapshots",
                )
        if config.full:
            for spec in _MANIFEST.PUBLISHED_ARTIFACTS:
                snapshot = baseline_dir / f"{spec.module}.api"
                if not snapshot.is_file() or not any(
                    line.startswith(("public ", "protected "))
                    for line in snapshot.read_text(encoding="utf-8").splitlines()
                ):
                    return GateResult(gate, "FAIL", 1, 0, f"Missing or empty ABI snapshot: {snapshot}")
        commands = []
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
                    (
                        py,
                        "-B",
                        str(script),
                        "--check",
                        "--archive",
                        str(item.archive),
                        "--snapshot",
                        str(snapshot),
                    )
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

    if gate == "footprint-budgets":
        script = _resolve_script(
            gate, ("check_footprint_budgets.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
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
                return _missing_or_skip(
                    gate,
                    explicit=explicit,
                    reason="No --budgets config provided and checks/budgets/footprint.json is absent",
                )
        if config.full:
            required = {a.module for a in _MANIFEST.ALL_ARTIFACTS if a.packaging != "pom"}
            required.add("lint")
            content = json.loads(budgets_path.read_text(encoding="utf-8"))
            modules = content.get("modules") if isinstance(content, dict) else None
            missing = required.difference(modules) if isinstance(modules, dict) else required
            if missing:
                names = ", ".join(sorted(missing))
                return GateResult(gate, "FAIL", 1, 0, f"Missing footprint budgets for {names}")
            for spec in _MANIFEST.ALL_ARTIFACTS:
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

    if gate == "aar-extras":
        script = _resolve_script(
            gate, ("check_aar_extras.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
                gate, explicit=explicit, reason="Script not installed: check_aar_extras.py"
            )
        aars = [m for m in staged if m.extension == ".aar"]
        if not aars:
            return _missing_or_skip(
                gate, explicit=explicit, reason="No staged AARs found for AAR extras verification"
            )
        commands = []
        for item in aars:
            cmd = [py, "-B", str(script), "--aar", str(item.archive)]
            if config.require_profile and item.module in PROFILE_REQUIRED_MODULES:
                cmd.append("--require-profile")
            if config.require_lint and item.module in LINT_REQUIRED_MODULES:
                cmd.append("--require-lint")
            commands.append(tuple(cmd))
        return tuple(commands)

    if gate == "compose-metrics":
        script = _resolve_script(
            gate, ("check_compose_metrics.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
                gate, explicit=explicit, reason="Script not installed: check_compose_metrics.py"
            )
        if config.compose_metrics_dir is None:
            return _missing_or_skip(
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

    if gate == "kotlin-kdoc":
        script = _resolve_script(
            gate, ("check_kotlin_kdoc.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
                gate, explicit=explicit, reason="Script not installed: check_kotlin_kdoc.py"
            )
        return ((py, "-B", str(script), "--strict", "--require-tags", "--repo", str(project_root)),)

    if gate == "compatibility-matrix":
        script = _resolve_script(
            gate, ("check_compatibility_matrix.py",), scripts_dir, config.script_overrides
        )
        if script is None:
            return _missing_or_skip(
                gate,
                explicit=explicit,
                reason="Script not installed: check_compatibility_matrix.py",
            )
        return ((py, "-B", str(script), "--repo", str(project_root)),)

    raise ValueError(f"Unknown release gate: {gate!r}")


def _full_config(config: RehearsalConfig) -> RehearsalConfig:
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

    root = Path(__file__).resolve().parent.parent
    try:
        versions = json.loads((root / "website/versions.json").read_text(encoding="utf-8"))
        stable = versions["stable"]["version"]
    except (KeyError, TypeError, OSError, ValueError) as error:
        raise ValueError("--full requires Stable version metadata in website/versions.json") from error
    if not isinstance(stable, str):
        raise ValueError("--full requires a Stable version string")
    abi = root / "checks/abi" / _validate_version(stable)
    native = _MANIFEST.all_artifact_for_module("compose-native")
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
        overall_passed = (
            passed_count == len(ALL_GATES)
            and len(staged) == len(_MANIFEST.ALL_ARTIFACTS)
        )

    return RehearsalReport(
        repo=config.repo,
        version=version,
        passed=overall_passed,
        full=config.full,
        results=tuple(results),
        staged_modules=tuple(m.module for m in staged),
        pending_gates=PENDING_NON_AUTOMATED_GATES,
    )


def format_json_report(report: RehearsalReport) -> str:
    """Serialize a rehearsal report as deterministic indented JSON."""
    return json.dumps(report.to_dict(), indent=2, sort_keys=True) + "\n"


def format_markdown_report(report: RehearsalReport) -> str:
    """Render a concise Markdown readiness report with explicit pending manual gates."""
    status_label = "FAIL"
    if report.passed:
        status_label = (
            "PASS (all automated gates passed, manual and hardware checks pending)"
            if report.full else "PASS (diagnostic only, run --full for release readiness)"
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

    lines.extend(
        [
            "",
            "## Maintainer-Only & Pending Hardware Gates",
            "",
        ]
    )
    for key, status in report.pending_gates.items():
        detail = PENDING_NON_AUTOMATED_DETAILS[key]["detail"]
        lines.append(f"- `{key}: {status}` — {detail}")
    lines.append("")
    return "\n".join(lines)


def _parse_gates(raw_values: Sequence[str] | None) -> tuple[str, ...] | None:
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


def _parse_script_overrides(raw_values: Sequence[str] | None) -> dict[str, Path]:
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


def _configuration_failure(args: argparse.Namespace, error: Exception) -> RehearsalReport:
    failure = GateResult("configuration", "FAIL", 2, 0, str(error))
    return RehearsalReport(
        repo=args.repo, version=args.version, passed=False, results=(failure,),
        staged_modules=(), full=args.full,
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
        "--full", action="store_true",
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
