# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for offline staged-release readiness rehearsal orchestration."""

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
    main,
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


class RehearseReleaseGatesTest(unittest.TestCase):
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

    def full_config(self, **changes) -> RehearsalConfig:
        config = RehearsalConfig(
            repo=self.repo, version=self.version, full=True,
            release_bundle=self.root, compose_metrics_dir=self.root,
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
            (self.scripts_dir / "check_release_inventory.py").rename(self.scripts_dir / "check_release_artifacts.py")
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
            '{"schema_version":1,"modules":{"layout-compiler":{}}}', encoding="utf-8",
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
            [sys.executable, "-I", "-B", str(script), "--full", "--repo", str(self.repo),
             "--version", self.version, "--report-json", str(previous)],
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
        self.assertCountEqual(report.staged_modules, (
            "library", "recyclerview", "adpf", "layout-compiler",
            "compose", "compose-native", "coroutines", "bom",
        ))
        self.assertEqual([r.gate for r in report.results], list(ALL_GATES))
        self.assertTrue(all(r.status == "PASS" and r.exit_code == 0 for r in report.results))
        self.assertTrue(all(r.duration_ms >= 0 for r in report.results))

        # Verify immutability of report and gate results.
        with self.assertRaises(dataclasses.FrozenInstanceError):
            report.passed = False  # type: ignore[misc]
        with self.assertRaises(dataclasses.FrozenInstanceError):
            report.results[0].status = "FAIL"  # type: ignore[misc]

        # Verify exact pending non-automated markers are ALWAYS preserved verbatim.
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

        # Verify real CLI flags were passed to underlying verifiers.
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
        _write_fake_gate(
            self.scripts_dir,
            "check_maven_archives.py",
            "print('maven ok')\n",
        )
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
        report = rehearse_release_gates(RehearsalConfig(
            repo=self.repo, version=self.version, scripts_dir=self.scripts_dir,
        ))
        self.assertFalse(report.passed)
        self.assertEqual({r.gate for r in report.results if r.status == "FAIL"}, {
            "maven-archives", "bom-artifact",
        })

    def test_explicitly_requested_missing_gate_or_missing_input_fails(self) -> None:
        _write_fake_gate(self.scripts_dir, "check_maven_archives.py", "print('ok')\n")
        _write_fake_gate(self.scripts_dir, "check_compose_metrics.py", "print('ok')\n")

        # alignment-16kb script is missing while explicitly requested; compose-metrics lacks its dir.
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

        # Default collect-all runs aar-extras even after alignment-16kb fails.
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

        # --fail-fast skips remaining gates after first failure.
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

    def test_zero_executed_gates_fails_closed(self) -> None:
        # Empty scripts dir: no gate script installed -> must NOT silently pass!
        report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
            )
        )
        self.assertFalse(report.passed)
        self.assertEqual(report.to_dict()["overall_status"], "FAIL")

    def test_abi_compat_mode_and_script_overrides(self) -> None:
        call_log = self.root / "override.log"
        custom_abi = _write_fake_gate(
            self.root,
            "custom_abi.py",
            "import sys\n"
            f"with open({str(call_log)!r}, 'a', encoding='utf-8') as fh:\n"
            "    fh.write(' '.join(sys.argv[1:]) + '\\n')\n",
        )
        abi_dir = self.root / "abi"
        abi_dir.mkdir()
        (abi_dir / "library.api").write_text("// baseline\n", encoding="utf-8")

        report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("public-abi",),
                abi_baseline_dir=abi_dir,
                abi_compat=True,
                abi_strict_exact=True,
                script_overrides={"public-abi": custom_abi},
            )
        )
        self.assertTrue(report.passed)
        logged = call_log.read_text(encoding="utf-8")
        self.assertIn("--check-compat", logged)
        self.assertIn("--strict-exact", logged)

    def test_invalid_version_or_missing_repo_raises_value_error(self) -> None:
        for bad_version in ("", "   ", "../1.0", "1.0/bad", "1.0\\bad"):
            with self.subTest(version=bad_version), self.assertRaises(ValueError):
                rehearse_release_gates(
                    RehearsalConfig(
                        repo=self.repo,
                        version=bad_version,
                        project_root=self.project_root,
                        scripts_dir=self.scripts_dir,
                    )
                )
        with self.assertRaises(ValueError):
            rehearse_release_gates(
                RehearsalConfig(
                    repo=self.root / "does-not-exist",
                    version=self.version,
                    project_root=self.project_root,
                    scripts_dir=self.scripts_dir,
                )
            )

    def test_isolated_cli_writes_json_and_markdown_and_returns_exact_exit_codes(self) -> None:
        self._install_passing_gates()
        script_path = Path(__file__).resolve().parent / "rehearse_release_gates.py"
        json_out = self.root / "reports/readiness.json"
        md_out = self.root / "reports/readiness.md"

        ok_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script_path),
                "--repo",
                str(self.repo),
                "--version",
                self.version,
                "--project-root",
                str(self.project_root),
                "--scripts-dir",
                str(self.scripts_dir),
                "--gates",
                "maven-archives,alignment-16kb,aar-extras",
                "--report-json",
                str(json_out),
                "--report-md",
                str(md_out),
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, ok_proc.returncode, ok_proc.stderr)
        parsed = json.loads(json_out.read_text(encoding="utf-8"))
        self.assertEqual(parsed["version"], self.version)
        self.assertEqual(parsed["overall_status"], "PASS_DIAGNOSTIC_ONLY")
        self.assertFalse(parsed["automated_passed"])
        self.assertTrue(parsed["checks_passed"])
        self.assertEqual(parsed["mode"], "diagnostic")
        self.assertEqual(
            parsed["pending_gates"]["signing_and_maven_central"],
            "PENDING_MAINTAINER_ACTION",
        )
        self.assertEqual(
            parsed["pending_gates"]["stable_docs_promotion"],
            "PENDING_MAINTAINER_ACTION",
        )
        self.assertEqual(
            parsed["pending_gates"]["physical_hardware_cadence_trials"],
            "PENDING_PHYSICAL_HARDWARE",
        )
        self.assertEqual(
            parsed["pending_gates"]["manual_talkback_switch_access"],
            "PENDING_HUMAN_REVIEW",
        )
        md_text = md_out.read_text(encoding="utf-8")
        self.assertIn("## Automated Gates", md_text)
        self.assertIn("diagnostic only", md_text)
        self.assertIn("## Maintainer-Only & Pending Hardware Gates", md_text)
        self.assertIn("signing_and_maven_central: PENDING_MAINTAINER_ACTION", md_text)

        # Now break one gate and confirm exit code 1 while still writing JSON/Markdown reports.
        _write_fake_gate(
            self.scripts_dir,
            "check_aar_extras.py",
            "import sys\nprint('stale profile rule', file=sys.stderr)\nsys.exit(1)\n",
        )
        fail_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script_path),
                "--repo",
                str(self.repo),
                "--version",
                self.version,
                "--project-root",
                str(self.project_root),
                "--scripts-dir",
                str(self.scripts_dir),
                "--gates",
                "maven-archives,aar-extras",
                "--report-json",
                str(json_out),
                "--report-md",
                str(md_out),
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(1, fail_proc.returncode, fail_proc.stdout)
        fail_parsed = json.loads(json_out.read_text(encoding="utf-8"))
        self.assertEqual(fail_parsed["overall_status"], "FAIL")
        aar_entry = next(g for g in fail_parsed["gates"] if g["gate"] == "aar-extras")
        self.assertEqual(aar_entry["status"], "FAIL")
        self.assertIn("stale profile rule", aar_entry["output_excerpt"])

    def test_invalid_gate_or_override_replaces_previous_reports(self) -> None:
        previous = self.root / "previous.json"
        markdown = self.root / "previous.md"
        for option, name in (("--gates", "not-a-real-gate"), ("--script", "no-equals-sign")):
            with self.subTest(option=option):
                previous.write_text('{"automated_passed":true}', encoding="utf-8")
                markdown.write_text("PASS", encoding="utf-8")
                with self.assertRaises(SystemExit) as ctx:
                    main([
                        "--repo", str(self.repo), "--version", self.version, option, name,
                        "--report-json", str(previous), "--report-md", str(markdown),
                    ])
                self.assertEqual(ctx.exception.code, 2)
                self.assertFalse(json.loads(previous.read_text(encoding="utf-8"))["automated_passed"])
                self.assertIn("FAIL", markdown.read_text(encoding="utf-8"))

    def test_release_artifacts_prefers_check_release_artifacts_over_inventory(self) -> None:
        call_log = self.root / "rel.log"
        self._install_passing_gates(log_file=call_log)
        _write_fake_gate(
            self.scripts_dir,
            "check_release_artifacts.py",
            "from pathlib import Path\nimport sys\n"
            f"with open({str(call_log)!r}, 'a', encoding='utf-8') as fh:\n"
            "    fh.write(f'{Path(__file__).name} {sys.argv[1:]}\\n')\n",
        )
        report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("release-artifacts",),
            )
        )
        self.assertTrue(report.passed)
        logged = call_log.read_text(encoding="utf-8")
        self.assertIn("check_release_artifacts.py ['--repo'", logged)
        self.assertNotIn("check_release_inventory.py", logged)

    def test_auto_discovers_repo_abi_and_budgets_and_companions(self) -> None:
        call_log = self.root / "auto.log"
        self._install_passing_gates(log_file=call_log)
        # Populate default project checks/abi and checks/budgets/footprint.json.
        (self.project_root / "checks/abi").mkdir(parents=True)
        (self.project_root / "checks/abi/compose.api").write_text("// compose\n", encoding="utf-8")
        (self.project_root / "checks/budgets").mkdir(parents=True)
        (self.project_root / "checks/budgets/footprint.json").write_text("{}", encoding="utf-8")

        report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("maven-archives", "public-abi", "footprint-budgets", "aar-extras"),
            )
        )
        self.assertTrue(report.passed)
        self.assertIn("compose", report.staged_modules)
        logged = call_log.read_text(encoding="utf-8")
        self.assertIn(f"parchment-compose-{self.version}.aar", logged)
        self.assertIn("check_maven_archives.py ['compose'", logged)
        self.assertIn("compose.api", logged)
        self.assertIn("footprint.json", logged)

    def test_explicit_missing_paths_and_empty_repo_fail_cleanly(self) -> None:
        self._install_passing_gates()
        empty_repo = self.root / "empty-repo"
        empty_repo.mkdir()
        report_empty = rehearse_release_gates(
            RehearsalConfig(
                repo=empty_repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("maven-archives",),
            )
        )
        self.assertFalse(report_empty.passed)
        self.assertIn("Missing or empty staged files", report_empty.results[0].summary)

        missing_path = self.root / "missing"
        report_bad_inputs = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("release-artifacts", "alignment-16kb", "public-abi", "footprint-budgets", "compose-metrics"),
                release_bundle=missing_path,
                apks=(missing_path / "app.apk",),
                abi_baseline_dir=missing_path,
                budgets=missing_path / "footprint.json",
                compose_metrics_dir=missing_path,
            )
        )
        self.assertFalse(report_bad_inputs.passed)
        self.assertTrue(all(r.status == "FAIL" for r in report_bad_inputs.results))

    def test_noisy_failure_output_is_bounded_and_json_is_deterministic(self) -> None:
        from rehearse_release_gates import MAX_EXCERPT_CHARS, format_json_report

        _write_fake_gate(
            self.scripts_dir,
            "check_maven_archives.py",
            "import sys\nprint('X' * 5000, file=sys.stderr)\nsys.exit(1)\n",
        )
        report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("maven-archives",),
            )
        )
        self.assertFalse(report.passed)
        excerpt = report.results[0].output_excerpt
        self.assertLessEqual(len(excerpt), MAX_EXCERPT_CHARS)
        self.assertTrue(excerpt.endswith("[truncated]"))
        j1 = format_json_report(report)
        j2 = format_json_report(report)
        self.assertEqual(j1, j2)
        self.assertTrue(j1.endswith("\n"))

    def test_archive_gate_rejects_incomplete_publications_before_running_verifiers(self) -> None:
        self._install_passing_gates()
        for name in (
            f"parchment-compose-native-{self.version}.aar",
            f"parchment-layout-compiler-{self.version}.jar",
            f"parchment-{self.version}.pom",
            f"parchment-coroutines-{self.version}.module",
            f"parchment-compose-{self.version}-javadoc.jar",
            f"mobi.parchment.layout-compiler.gradle.plugin-{self.version}.pom",
        ):
            with self.subTest(missing=name):
                path, = self.repo.rglob(name)
                original = path.read_bytes()
                path.unlink()
                report = rehearse_release_gates(RehearsalConfig(
                    repo=self.repo, version=self.version, scripts_dir=self.scripts_dir,
                    fail_fast=True,
                ))
                path.write_bytes(original)
                self.assertFalse(report.passed)
                self.assertEqual(report.results[0].status, "FAIL")
                self.assertIn(name, report.results[0].summary)
                self.assertFalse(report.results[0].commands)

    def test_targeted_gates_can_run_independently_on_a_partial_repo(self) -> None:
        self._install_passing_gates()
        next(self.repo.rglob("parchment-compose-native-*.aar")).unlink()
        config = RehearsalConfig(
            repo=self.repo, version=self.version, scripts_dir=self.scripts_dir,
            gates=("bom-artifact", "aar-extras"),
        )
        self.assertTrue(rehearse_release_gates(config).passed)
        archive_check = dataclasses.replace(config, gates=("maven-archives",))
        self.assertFalse(rehearse_release_gates(archive_check).passed)

    def test_bom_artifact_required_in_default_and_explicit_mode(self) -> None:
        self._install_passing_gates()
        bom_dir = self.repo / "mobi/parchment/parchment-bom" / self.version
        bom_dir.rename(bom_dir.with_name("other-version"))
        auto_report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
            )
        )
        self.assertFalse(auto_report.passed)
        by_gate = {r.gate: r for r in auto_report.results}
        self.assertEqual(by_gate["bom-artifact"].status, "FAIL")
        self.assertNotIn("bom", auto_report.staged_modules)

        explicit_report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("bom-artifact",),
            )
        )
        self.assertFalse(explicit_report.passed)
        self.assertEqual(explicit_report.results[0].status, "FAIL")
        self.assertIn("parchment-bom", explicit_report.results[0].summary)

    def test_aar_extras_applies_per_module_profile_and_lint_expectations(self) -> None:
        call_log = self.root / "aar-extras-flags.log"
        self._install_passing_gates(log_file=call_log)
        report = rehearse_release_gates(
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                gates=("aar-extras",),
                require_profile=True,
                require_lint=True,
            )
        )
        self.assertTrue(report.passed)
        lines = call_log.read_text(encoding="utf-8").splitlines()
        by_artifact: dict[str, str] = {}
        for line in lines:
            for artifact in (
                "parchment-recyclerview",
                "parchment-adpf",
                "parchment-compose-native",
                "parchment-compose",
                "parchment-coroutines",
                "parchment",
            ):
                if f"/{artifact}-{self.version}.aar" in line:
                    by_artifact[artifact] = line
                    break
        self.assertEqual(
            set(by_artifact),
            {
                "parchment",
                "parchment-recyclerview",
                "parchment-adpf",
                "parchment-compose",
                "parchment-compose-native",
                "parchment-coroutines",
            },
        )
        for full_artifact in (
            "parchment",
            "parchment-recyclerview",
            "parchment-compose",
            "parchment-compose-native",
            "parchment-coroutines",
        ):
            self.assertIn("'--require-profile'", by_artifact[full_artifact])
            self.assertIn("'--require-lint'", by_artifact[full_artifact])
        self.assertNotIn("'--require-profile'", by_artifact["parchment-adpf"])
        self.assertIn("'--require-lint'", by_artifact["parchment-adpf"])


if __name__ == "__main__":
    unittest.main()
