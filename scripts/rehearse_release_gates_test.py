# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for offline staged-release readiness rehearsal planning and full-mode guards."""

from __future__ import annotations

import dataclasses
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))

from rehearse_release_gates import (
    ALL_GATES,
    PENDING_NON_AUTOMATED_GATES,
    GateResult,
    RehearsalConfig,
    RehearsalReport,
    format_markdown_report,
    rehearse_release_gates,
)


def _write_fake_gate(directory: Path, filename: str, body: str) -> Path:
    path = directory / filename
    path.write_text(body, encoding="utf-8")
    return path


def _create_staged_repo(root: Path, version: str = "4.0.0-rc1") -> Path:
    """Create a minimal Maven-local layout matching scripts/stage-release.sh."""
    repo = root / "staged-maven"
    for artifact, ext in (
        ("parchment", ".aar"),
        ("parchment-recyclerview", ".aar"),
        ("parchment-adpf", ".aar"),
        ("parchment-layout-compiler", ".jar"),
        ("parchment-compose", ".aar"),
        ("parchment-compose-native", ".aar"),
        ("parchment-coroutines", ".aar"),
        ("parchment-bom", ".pom"),
    ):
        folder = repo / "mobi/parchment" / artifact / version
        folder.mkdir(parents=True, exist_ok=True)
        suffixes = (".pom", ".module")
        if ext != ".pom":
            suffixes += (ext, "-sources.jar", "-javadoc.jar")
        for suffix in suffixes:
            (folder / f"{artifact}-{version}{suffix}").write_bytes(b"staged")
    marker_dir = (
        repo
        / "mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin"
        / version
    )
    marker_dir.mkdir(parents=True, exist_ok=True)
    (marker_dir / f"mobi.parchment.layout-compiler.gradle.plugin-{version}.pom").write_bytes(
        b"<project/>"
    )
    return repo


class _RehearsalFixtureMixin:
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.project_root = self.root / "project"
        self.scripts_dir = self.project_root / "scripts"
        self.scripts_dir.mkdir(parents=True)
        self.version = "4.0.0-rc1"
        self.repo = _create_staged_repo(self.root, self.version)

    def _install_passing_gates(self, *, log_file: Path | None = None) -> None:
        log_stmt = (
            f"with open({str(log_file)!r}, 'a', encoding='utf-8') as fh:\n"
            f"    fh.write(f'{{Path(__file__).name}} {{sys.argv[1:]}}\\n')\n"
            if log_file is not None
            else ""
        )
        body = (
            "from pathlib import Path\n"
            "import sys\n"
            f"{log_stmt}"
            "print(f'OK {Path(__file__).name} {\" \".join(sys.argv[1:])}')\n"
        )
        for name in (
            "check_maven_archives.py",
            "check_bom_artifact.py",
            "check_release_inventory.py",
            "check_16kb_alignment.py",
            "check_public_abi.py",
            "check_footprint_budgets.py",
            "check_aar_extras.py",
            "check_compose_metrics.py",
            "check_kotlin_kdoc.py",
            "check_compatibility_matrix.py",
        ):
            _write_fake_gate(self.scripts_dir, name, body)


class RehearseReleaseGatesTest(_RehearsalFixtureMixin, unittest.TestCase):
    def full_config(self, **changes) -> RehearsalConfig:
        config = RehearsalConfig(
            repo=self.repo,
            version=self.version,
            full=True,
            release_bundle=self.root,
            compose_metrics_dir=self.root,
        )
        return dataclasses.replace(config, **changes)

    def full_plan(self) -> RehearsalReport:
        def accept(gate, commands, **_):
            return GateResult(gate, "PASS", 0, 1, "OK", tuple(commands))

        with patch("rehearse_release_gates._run_commands", side_effect=accept):
            return rehearse_release_gates(self.full_config())

    def fixture_plan(self, *, legacy_only=False) -> RehearsalReport:
        self._install_passing_gates()
        if legacy_only:
            (self.scripts_dir / "check_release_inventory.py").rename(
                self.scripts_dir / "check_release_artifacts.py"
            )
        website = self.project_root / "website"
        website.mkdir(exist_ok=True)
        (website / "versions.json").write_text('{"stable":{"version":"3.1.0"}}', encoding="utf-8")
        with patch("rehearse_release_gates.__file__", str(self.scripts_dir / "rehearse_release_gates.py")):
            return self.full_plan()

    def test_full_rehearsal_plans_all_published_abis_and_staged_native_metrics(self) -> None:
        report = self.full_plan()
        self.assertTrue(report.passed)
        data = report.to_dict()
        self.assertTrue(data["automated_passed"])
        self.assertEqual(data["overall_status"], "PASS_AUTOMATED_PENDING_MANUAL")
        self.assertEqual(data["counts"], {"pass": len(ALL_GATES), "fail": 0, "skipped": 0})
        self.assertIn("PENDING_HUMAN_REVIEW", format_markdown_report(report))
        plans = {result.gate: result.commands for result in report.results}
        abis = {
            Path(cmd[cmd.index("--check-compat") + 1]).stem
            for cmd in plans["public-abi"]
        }
        self.assertEqual(abis, {"library", "recyclerview", "adpf", "layout-compiler"})
        self.assertEqual(sum("--require-profile" in cmd for cmd in plans["aar-extras"]), 5)
        self.assertEqual(sum("--require-lint" in cmd for cmd in plans["aar-extras"]), 6)
        metrics, = plans["compose-metrics"]
        native = self.repo / "mobi/parchment/parchment-compose-native" / self.version
        archive = native / f"parchment-compose-native-{self.version}.aar"
        self.assertEqual(Path(metrics[metrics.index("--archive") + 1]), archive.resolve())
        self.assertIn("--allowlist", metrics)
        self.assertIn("--require-complete", metrics)

    def test_full_rehearsal_rejects_incomplete_or_substituted_checks(self) -> None:
        custom = self.root / "partial"
        custom.mkdir()
        (custom / "adpf.api").write_text("// Empty snapshot\n", encoding="utf-8")
        for changes in (
            {"gates": ("maven-archives",)},
            {"lockfiles_only": True},
            {"allow_missing_d8": True},
            {"release_bundle": None},
            {"compose_metrics_dir": None},
            {"scripts_dir": self.scripts_dir},
            {"project_root": self.project_root},
            {"script_overrides": {"public-abi": custom / "other.py"}},
            {"abi_baseline_dir": custom},
            {"budgets": custom / "budget.json"},
            {"compose_metrics_archive": custom / "other.aar"},
            {"compose_metrics_public_classes": custom / "one.txt"},
            {"compose_metrics_allowlist": custom / "skip.txt"},
        ):
            with self.subTest(changes=changes), self.assertRaisesRegex(ValueError, "--full"):
                rehearse_release_gates(self.full_config(**changes))

    def test_full_rehearsal_rejects_missing_and_empty_published_snapshots(self) -> None:
        abi = self.project_root / "checks/abi/3.1.0"
        abi.mkdir(parents=True)
        for name in ("library", "adpf", "recyclerview"):
            (abi / f"{name}.api").write_text("public class test/Sample {\n}\n", encoding="utf-8")
        for missing in (True, False):
            if not missing:
                (abi / "layout-compiler.api").write_text("// truncated\n", encoding="utf-8")
            with self.subTest(missing=missing):
                report = self.fixture_plan()
                abi_result = next(r for r in report.results if r.gate == "public-abi")
                self.assertEqual(abi_result.status, "FAIL")
                self.assertIn("layout-compiler.api", abi_result.summary)
                self.assertFalse(report.passed)

    def test_full_rehearsal_checks_footprint_coverage(self) -> None:
        folder = self.project_root / "checks/budgets"
        folder.mkdir(parents=True)
        (folder / "footprint.json").write_text(
            '{"schema_version":1,"modules":{"layout-compiler":{}}}',
            encoding="utf-8",
        )
        report = self.fixture_plan()
        result = next(r for r in report.results if r.gate == "footprint-budgets")
        self.assertEqual(result.status, "FAIL")
        self.assertIn("compose-native", result.summary)
        self.assertIn("lint", result.summary)

    def test_full_rehearsal_uses_inventory_even_with_an_old_verifier_present(self) -> None:
        _write_fake_gate(self.scripts_dir, "check_release_artifacts.py", "print('old')\n")
        result = next(r for r in self.fixture_plan().results if r.gate == "release-artifacts")
        command, = result.commands
        self.assertEqual(Path(command[2]).name, "check_release_inventory.py")
        self.assertIn("--staged-repo", command)

    def test_full_rehearsal_cannot_fall_back_to_a_legacy_verifier_when_inventory_is_absent(self) -> None:
        report = self.fixture_plan(legacy_only=True)
        result = next(r for r in report.results if r.gate == "release-artifacts")
        self.assertEqual(result.status, "FAIL")
        self.assertIn("check_release_inventory.py", result.summary)
        self.assertFalse(result.commands)
        self.assertFalse(report.to_dict()["automated_passed"])

    def test_full_rehearsal_cannot_disable_dex_measurement_with_null_limits(self) -> None:
        relative = Path("checks/budgets/footprint.json")
        budgets = json.loads((Path(__file__).resolve().parents[1] / relative).read_text(encoding="utf-8"))
        budgets["modules"]["compose"]["max_dex_methods"] = None
        fixture = self.project_root / relative
        fixture.parent.mkdir(parents=True)
        fixture.write_text(json.dumps(budgets), encoding="utf-8")
        result = next(r for r in self.fixture_plan().results if r.gate == "footprint-budgets")
        self.assertEqual(result.status, "FAIL")
        self.assertIn("compose", result.summary)

    def test_isolated_full_cli_refuses_incomplete_inputs(self) -> None:
        script = Path(__file__).resolve().with_name("rehearse_release_gates.py")
        previous = self.root / "previous.json"
        previous.write_text('{"automated_passed":true}', encoding="utf-8")
        result = subprocess.run(
            [
                sys.executable, "-I", "-B", str(script), "--full", "--repo", str(self.repo),
                "--version", self.version, "--report-json", str(previous),
            ],
            capture_output=True, text=True, timeout=30, check=False,
        )
        self.assertEqual(result.returncode, 2)
        self.assertIn("--full requires", result.stderr)
        self.assertFalse(json.loads(previous.read_text(encoding="utf-8"))["automated_passed"])
        self.assertNotIn("PASS", result.stdout)

    def test_full_mode_cannot_skip_even_one_gate(self) -> None:
        def incomplete(gate, *_args, **_kwargs):
            status = "SKIPPED" if gate == "public-abi" else "PASS"
            return GateResult(gate, status, None, 0, "missing")

        with patch("rehearse_release_gates._plan_gate_commands", side_effect=incomplete):
            report = rehearse_release_gates(self.full_config())
        self.assertFalse(report.passed)
        self.assertFalse(report.to_dict()["automated_passed"])
        self.assertEqual(report.to_dict()["overall_status"], "FAIL")

    def test_all_gates_pass_and_emit_deterministic_json_and_markdown(self) -> None:
        call_log = self.root / "calls.log"
        self._install_passing_gates(log_file=call_log)
        bundle_dir = self.root / "release-bundle"
        bundle_dir.mkdir()
        abi_dir = self.root / "abi-baselines"
        abi_dir.mkdir()
        for mod in ("library", "recyclerview", "adpf", "layout-compiler"):
            (abi_dir / f"{mod}.api").write_text("// baseline\n", encoding="utf-8")
        budgets_file = self.root / "footprint.json"
        budgets_file.write_text("{}", encoding="utf-8")
        metrics_dir = self.root / "compose-metrics"
        metrics_dir.mkdir()
        apk_path = self.root / "sample-release.apk"
        apk_path.write_bytes(b"apk")

        config = RehearsalConfig(
            repo=self.repo,
            version=self.version,
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            release_bundle=bundle_dir,
            abi_baseline_dir=abi_dir,
            budgets=budgets_file,
            compose_metrics_dir=metrics_dir,
            apks=(apk_path,),
            require_profile=True,
            require_lint=True,
            require_uncompressed_apk=True,
        )
        report = rehearse_release_gates(config)
        self.assertTrue(report.passed)
        self.assertCountEqual(
            report.staged_modules,
            (
                "library", "recyclerview", "adpf", "layout-compiler",
                "compose", "compose-native", "coroutines", "bom",
            ),
        )
        self.assertEqual([r.gate for r in report.results], list(ALL_GATES))
        self.assertTrue(all(r.status == "PASS" and r.exit_code == 0 for r in report.results))
        self.assertTrue(all(r.duration_ms >= 0 for r in report.results))

        with self.assertRaises(dataclasses.FrozenInstanceError):
            report.passed = False  # type: ignore[misc]
        with self.assertRaises(dataclasses.FrozenInstanceError):
            report.results[0].status = "FAIL"  # type: ignore[misc]

        payload = report.to_dict()
        self.assertEqual(payload["overall_status"], "PASS_DIAGNOSTIC_ONLY")
        self.assertFalse(payload["automated_passed"])
        self.assertEqual(
            payload["pending_gates"],
            {
                "signing_and_maven_central": "PENDING_MAINTAINER_ACTION",
                "stable_docs_promotion": "PENDING_MAINTAINER_ACTION",
                "physical_hardware_cadence_trials": "PENDING_PHYSICAL_HARDWARE",
                "manual_talkback_switch_access": "PENDING_HUMAN_REVIEW",
            },
        )
        self.assertEqual(payload["pending_gates"], dict(PENDING_NON_AUTOMATED_GATES))

        markdown = format_markdown_report(report)
        self.assertIn("signing_and_maven_central: PENDING_MAINTAINER_ACTION", markdown)
        self.assertIn("stable_docs_promotion: PENDING_MAINTAINER_ACTION", markdown)
        self.assertIn("physical_hardware_cadence_trials: PENDING_PHYSICAL_HARDWARE", markdown)
        self.assertIn("manual_talkback_switch_access: PENDING_HUMAN_REVIEW", markdown)
        for gate in ALL_GATES:
            self.assertIn(f"| `{gate}` | PASS |", markdown)

        recorded = call_log.read_text(encoding="utf-8")
        self.assertEqual(recorded.count("check_maven_archives.py "), 7)
        self.assertNotIn("check_maven_archives.py ['bom'", recorded)
        self.assertIn("check_maven_archives.py ['layout-compiler'", recorded)
        self.assertIn("check_bom_artifact.py ['--bom-dir'", recorded)
        self.assertIn(
            f"check_release_inventory.py ['{bundle_dir}', '--version', '{self.version}', "
            f"'--staged-repo', '{self.repo}']",
            recorded,
        )
        self.assertIn("'--marker-pom'", recorded)
        self.assertIn("check_16kb_alignment.py ['--require-native'", recorded)
        self.assertIn("'--require-uncompressed'", recorded)
        self.assertIn("check_aar_extras.py ['--aar'", recorded)
        self.assertIn("'--require-profile', '--require-lint'", recorded)
        self.assertIn("check_public_abi.py ['--check', '--archive'", recorded)
        self.assertIn("check_footprint_budgets.py ['--check', '--repo'", recorded)
        self.assertIn(f"'--staged-repo', '{self.repo}', '--version', '{self.version}'", recorded)
        self.assertIn("check_compose_metrics.py [", recorded)
        self.assertIn("check_kotlin_kdoc.py ['--strict', '--require-tags', '--repo'", recorded)
        self.assertIn("check_compatibility_matrix.py ['--repo'", recorded)

    def test_auto_discovery_skips_only_optional_gates(self) -> None:
        _write_fake_gate(self.scripts_dir, "check_maven_archives.py", "print('maven ok')\n")
        _write_fake_gate(self.scripts_dir, "check_bom_artifact.py", "print('bom ok')\n")
        config = RehearsalConfig(
            repo=self.repo,
            version=self.version,
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
        )
        report = rehearse_release_gates(config)
        self.assertTrue(report.passed)
        by_gate = {r.gate: r for r in report.results}
        self.assertEqual(by_gate["maven-archives"].status, "PASS")
        self.assertEqual(by_gate["bom-artifact"].status, "PASS")
        for skipped_gate in (
            "release-artifacts",
            "alignment-16kb",
            "public-abi",
            "footprint-budgets",
            "aar-extras",
            "compose-metrics",
            "kotlin-kdoc",
            "compatibility-matrix",
        ):
            self.assertEqual(by_gate[skipped_gate].status, "SKIPPED")
            self.assertIsNone(by_gate[skipped_gate].exit_code)

    def test_auto_discovery_requires_both_publication_verifiers(self) -> None:
        _write_fake_gate(self.scripts_dir, "check_kotlin_kdoc.py", "print('kdoc ok')\n")
        report = rehearse_release_gates(
            RehearsalConfig(repo=self.repo, version=self.version, scripts_dir=self.scripts_dir)
        )
        self.assertFalse(report.passed)
        self.assertEqual(
            {r.gate for r in report.results if r.status == "FAIL"},
            {"maven-archives", "bom-artifact"},
        )

    def test_explicitly_requested_missing_gate_or_missing_input_fails(self) -> None:
        _write_fake_gate(self.scripts_dir, "check_maven_archives.py", "print('ok')\n")
        _write_fake_gate(self.scripts_dir, "check_compose_metrics.py", "print('ok')\n")

        config = RehearsalConfig(
            repo=self.repo,
            version=self.version,
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            gates=("maven-archives", "alignment-16kb", "compose-metrics"),
        )
        report = rehearse_release_gates(config)
        self.assertFalse(report.passed)
        by_gate = {r.gate: r for r in report.results}
        self.assertEqual(by_gate["maven-archives"].status, "PASS")
        self.assertEqual(by_gate["alignment-16kb"].status, "FAIL")
        self.assertIn("not installed", by_gate["alignment-16kb"].summary.lower())
        self.assertEqual(by_gate["compose-metrics"].status, "FAIL")
        self.assertIn("--compose-metrics-dir", by_gate["compose-metrics"].summary)

    def test_failing_gate_collect_all_vs_fail_fast(self) -> None:
        _write_fake_gate(self.scripts_dir, "check_maven_archives.py", "print('ok')\n")
        _write_fake_gate(
            self.scripts_dir,
            "check_16kb_alignment.py",
            "import sys\nprint('bad alignment 4096', file=sys.stderr)\nsys.exit(3)\n",
        )
        _write_fake_gate(self.scripts_dir, "check_aar_extras.py", "print('extras ok')\n")

        collect_report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("maven-archives", "alignment-16kb", "aar-extras"),
                fail_fast=False,
            )
        )
        self.assertFalse(collect_report.passed)
        by_gate = {r.gate: r for r in collect_report.results}
        self.assertEqual(by_gate["maven-archives"].status, "PASS")
        self.assertEqual(by_gate["alignment-16kb"].status, "FAIL")
        self.assertEqual(by_gate["alignment-16kb"].exit_code, 3)
        self.assertIn("bad alignment 4096", by_gate["alignment-16kb"].output_excerpt)
        self.assertEqual(by_gate["aar-extras"].status, "PASS")

        fast_report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("maven-archives", "alignment-16kb", "aar-extras"),
                fail_fast=True,
            )
        )
        self.assertFalse(fast_report.passed)
        fast_by_gate = {r.gate: r for r in fast_report.results}
        self.assertEqual(fast_by_gate["maven-archives"].status, "PASS")
        self.assertEqual(fast_by_gate["alignment-16kb"].status, "FAIL")
        self.assertEqual(fast_by_gate["aar-extras"].status, "SKIPPED")
        self.assertIn("fail-fast", fast_by_gate["aar-extras"].summary)


if __name__ == "__main__":
    unittest.main()
