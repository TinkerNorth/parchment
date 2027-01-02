# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""CLI, report formatting, and edge-case tests for staged-release rehearsals."""

from __future__ import annotations

import dataclasses
import json
from pathlib import Path
import subprocess
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from rehearse_release_gates import (
    MAX_EXCERPT_CHARS,
    RehearsalConfig,
    format_json_report,
    main,
    rehearse_release_gates,
)
from rehearse_release_gates_test import _RehearsalFixtureMixin, _write_fake_gate


class RehearseReleaseGatesCliTest(_RehearsalFixtureMixin, unittest.TestCase):
    def test_zero_executed_gates_fails_closed(self) -> None:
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
                sys.executable, "-I", "-B", str(script_path),
                "--repo", str(self.repo),
                "--version", self.version,
                "--project-root", str(self.project_root),
                "--scripts-dir", str(self.scripts_dir),
                "--gates", "maven-archives,alignment-16kb,aar-extras",
                "--report-json", str(json_out),
                "--report-md", str(md_out),
            ],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, ok_proc.returncode, ok_proc.stderr)
        parsed = json.loads(json_out.read_text(encoding="utf-8"))
        self.assertEqual(parsed["version"], self.version)
        self.assertEqual(parsed["overall_status"], "PASS_DIAGNOSTIC_ONLY")
        self.assertFalse(parsed["automated_passed"])
        self.assertTrue(parsed["checks_passed"])
        self.assertEqual(parsed["mode"], "diagnostic")
        self.assertEqual(parsed["pending_gates"]["signing_and_maven_central"], "PENDING_MAINTAINER_ACTION")
        self.assertEqual(parsed["pending_gates"]["stable_docs_promotion"], "PENDING_MAINTAINER_ACTION")
        self.assertEqual(parsed["pending_gates"]["physical_hardware_cadence_trials"], "PENDING_PHYSICAL_HARDWARE")
        self.assertEqual(parsed["pending_gates"]["manual_talkback_switch_access"], "PENDING_HUMAN_REVIEW")
        md_text = md_out.read_text(encoding="utf-8")
        self.assertIn("## Automated Gates", md_text)
        self.assertIn("diagnostic only", md_text)
        self.assertIn("## Maintainer-Only & Pending Hardware Gates", md_text)
        self.assertIn("signing_and_maven_central: PENDING_MAINTAINER_ACTION", md_text)

        _write_fake_gate(
            self.scripts_dir,
            "check_aar_extras.py",
            "import sys\nprint('stale profile rule', file=sys.stderr)\nsys.exit(1)\n",
        )
        fail_proc = subprocess.run(
            [
                sys.executable, "-I", "-B", str(script_path),
                "--repo", str(self.repo),
                "--version", self.version,
                "--project-root", str(self.project_root),
                "--scripts-dir", str(self.scripts_dir),
                "--gates", "maven-archives,aar-extras",
                "--report-json", str(json_out),
                "--report-md", str(md_out),
            ],
            capture_output=True, text=True, timeout=30,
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
                report = rehearse_release_gates(
                    RehearsalConfig(
                        repo=self.repo, version=self.version, scripts_dir=self.scripts_dir, fail_fast=True
                    )
                )
                path.write_bytes(original)
                self.assertFalse(report.passed)
                self.assertEqual(report.results[0].status, "FAIL")
                self.assertIn(name, report.results[0].summary)
                self.assertFalse(report.results[0].commands)

    def test_targeted_gates_can_run_independently_on_a_partial_repo(self) -> None:
        self._install_passing_gates()
        next(self.repo.rglob("parchment-compose-native-*.aar")).unlink()
        config = RehearsalConfig(
            repo=self.repo,
            version=self.version,
            scripts_dir=self.scripts_dir,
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
