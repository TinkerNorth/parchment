# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for rehearsal runner timeouts, OSError, planners, and in-process CLI."""

from __future__ import annotations

import io
import json
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))

import rehearse_release_gates as rrg
from rehearse_release_gates import (
    GateResult,
    RehearsalConfig,
    RehearsalReport,
    _child_env,
    _parse_gates,
    _parse_script_overrides,
    _plan_gate_commands,
    _resolve_script,
    _run_commands,
    format_markdown_report,
    rehearse_release_gates,
)
from rehearse_release_gates_test import _RehearsalFixtureMixin, _write_fake_gate


class RehearseReleaseGatesBranchesTest(_RehearsalFixtureMixin, unittest.TestCase):
    def test_run_commands_handles_timeout_and_oserror_with_and_without_fail_fast(self) -> None:
        timeout_bytes = subprocess.TimeoutExpired(cmd=["x"], timeout=1, stderr=b"hung bytes")
        timeout_str = subprocess.TimeoutExpired(cmd=["y"], timeout=1, stderr="hung text")

        with patch("parchment_verify.rehearsal_model.subprocess.run", side_effect=[timeout_bytes, timeout_str]):
            res = _run_commands(
                "public-abi",
                (("cmd1",), ("cmd2",)),
                cwd=self.root,
                scripts_dir=self.scripts_dir,
                fail_fast=False,
                timeout_seconds=1,
            )
        self.assertEqual(res.status, "FAIL")
        self.assertEqual(res.exit_code, 124)
        self.assertIn("hung bytes", res.output_excerpt)
        self.assertIn("hung text", res.output_excerpt)

        with patch("parchment_verify.rehearsal_model.subprocess.run", side_effect=timeout_bytes):
            res_ff = _run_commands(
                "public-abi",
                (("cmd1",), ("cmd2",)),
                cwd=self.root,
                scripts_dir=self.scripts_dir,
                fail_fast=True,
                timeout_seconds=1,
            )
        self.assertEqual(len(res_ff.commands), 1)

        with patch("parchment_verify.rehearsal_model.subprocess.run", side_effect=OSError("no exec")):
            res_os = _run_commands(
                "public-abi",
                (("cmd1",), ("cmd2",)),
                cwd=self.root,
                scripts_dir=self.scripts_dir,
                fail_fast=False,
                timeout_seconds=5,
            )
        self.assertEqual(res_os.status, "FAIL")
        self.assertEqual(res_os.exit_code, 1)
        self.assertIn("no exec", res_os.output_excerpt)

        with patch("parchment_verify.rehearsal_model.subprocess.run", side_effect=OSError("no exec")):
            res_os_ff = _run_commands(
                "public-abi",
                (("cmd1",), ("cmd2",)),
                cwd=self.root,
                scripts_dir=self.scripts_dir,
                fail_fast=True,
                timeout_seconds=5,
            )
        self.assertEqual(len(res_os_ff.commands), 1)

    def test_child_env_resolve_script_parse_helpers_and_markdown_failures(self) -> None:
        with patch.dict("os.environ", {"PYTHONPATH": "/existing"}, clear=False):
            env = _child_env(self.scripts_dir)
            self.assertTrue(env["PYTHONPATH"].startswith(str(self.scripts_dir)))
            self.assertIn("/existing", env["PYTHONPATH"])
        with patch.dict("os.environ", {}, clear=True):
            env2 = _child_env(self.scripts_dir)
            self.assertEqual(env2["PYTHONPATH"], str(self.scripts_dir))

        self.assertIsNone(_resolve_script("public-abi", ("check_public_abi.py",), self.scripts_dir, {"public-abi": self.root / "missing.py"}))

        self.assertIsNone(_parse_gates(None))
        self.assertEqual(_parse_gates(["public-abi, , public-abi"]), ("public-abi",))
        with self.assertRaisesRegex(ValueError, "did not specify"):
            _parse_gates([" , , "])
        with self.assertRaisesRegex(ValueError, "Unknown gate in --script"):
            _parse_script_overrides(["bogus=foo.py"])

        report = RehearsalReport(
            repo=self.repo,
            version=self.version,
            passed=False,
            results=(GateResult("public-abi", "FAIL", 1, 5, "bad|line\nnext", (), "trace output"),),
            staged_modules=(),
        )
        md = format_markdown_report(report)
        self.assertIn("## Failure Output Excerpts", md)
        self.assertIn("bad\\|line next", md)
        self.assertIn("_none_", md)

    def test_planner_edge_branches_and_validation_errors(self) -> None:
        self._install_passing_gates()
        empty_repo = self.root / "empty"
        empty_repo.mkdir()

        # Legacy check_release_artifacts.py with valid and missing --release-bundle
        _write_fake_gate(self.scripts_dir, "check_release_artifacts.py", "print('ok')\n")
        bundle = self.root / "bundle"
        bundle.mkdir()
        cmds = _plan_gate_commands(
            "release-artifacts",
            RehearsalConfig(repo=self.repo, version=self.version, release_bundle=bundle),
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            staged=(),
            explicit=True,
        )
        self.assertIn("--bundle", cmds[0])
        missing_res = _plan_gate_commands(
            "release-artifacts",
            RehearsalConfig(repo=self.repo, version=self.version, release_bundle=self.root / "nope"),
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            staged=(),
            explicit=True,
        )
        self.assertEqual(missing_res.status, "FAIL")

        # Empty staged modules -> alignment-16kb and aar-extras skip when non-explicit, fail when explicit
        for gate in ("alignment-16kb", "aar-extras"):
            res = _plan_gate_commands(
                gate,
                RehearsalConfig(repo=empty_repo, version=self.version),
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                staged=(),
                explicit=False,
            )
            self.assertEqual(res.status, "SKIPPED")

        # public-abi with baseline dir containing no matching module .api
        empty_abi = self.root / "empty-abi"
        empty_abi.mkdir()
        res_abi = _plan_gate_commands(
            "public-abi",
            RehearsalConfig(repo=empty_repo, version=self.version, abi_baseline_dir=empty_abi),
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            staged=(),
            explicit=True,
        )
        self.assertEqual(res_abi.status, "FAIL")

        # footprint-budgets forwarding --allow-missing-d8 and --lockfiles-only
        budgets = self.root / "fp.json"
        budgets.write_text("{}", encoding="utf-8")
        fp_cmds = _plan_gate_commands(
            "footprint-budgets",
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                budgets=budgets,
                allow_missing_d8=True,
                lockfiles_only=True,
            ),
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            staged=(),
            explicit=True,
        )
        self.assertIn("--allow-missing-d8", fp_cmds[0])
        self.assertIn("--lockfiles-only", fp_cmds[0])

        # compose-metrics forwarding --public-classes and --archive
        mdir = self.root / "metrics"
        mdir.mkdir()
        cm_cmds = _plan_gate_commands(
            "compose-metrics",
            RehearsalConfig(
                repo=self.repo,
                version=self.version,
                compose_metrics_dir=mdir,
                compose_metrics_public_classes=self.root / "pub.txt",
                compose_metrics_archive=self.root / "lib.aar",
            ),
            project_root=self.project_root,
            scripts_dir=self.scripts_dir,
            staged=(),
            explicit=True,
        )
        self.assertIn("--public-classes", cm_cmds[0])
        self.assertIn("--archive", cm_cmds[0])

        with self.assertRaisesRegex(ValueError, "Unknown release gate"):
            _plan_gate_commands(
                "unknown-gate",
                RehearsalConfig(repo=self.repo, version=self.version),
                project_root=self.project_root,
                scripts_dir=self.scripts_dir,
                staged=(),
                explicit=True,
            )

        # Config validation errors: non-positive timeout, empty gates, unknown gate, invalid versions.json for --full
        with self.assertRaisesRegex(ValueError, "timeout_seconds"):
            rehearse_release_gates(RehearsalConfig(repo=self.repo, version=self.version, timeout_seconds=0))
        with self.assertRaisesRegex(ValueError, "At least one gate"):
            rehearse_release_gates(RehearsalConfig(repo=self.repo, version=self.version, gates=()))
        with self.assertRaisesRegex(ValueError, "Unknown release gate"):
            rehearse_release_gates(RehearsalConfig(repo=self.repo, version=self.version, gates=("bogus",)))

        website = self.project_root / "website"
        website.mkdir(exist_ok=True)
        (website / "versions.json").write_text("not json", encoding="utf-8")
        with patch("rehearse_release_gates.__file__", str(self.scripts_dir / "rehearse_release_gates.py")):
            with self.assertRaisesRegex(ValueError, "Stable version metadata"):
                rehearse_release_gates(
                    RehearsalConfig(
                        repo=self.repo,
                        version=self.version,
                        full=True,
                        release_bundle=bundle,
                        compose_metrics_dir=mdir,
                    )
                )
        (website / "versions.json").write_text(json.dumps({"stable": {"version": 123}}), encoding="utf-8")
        with patch("rehearse_release_gates.__file__", str(self.scripts_dir / "rehearse_release_gates.py")):
            with self.assertRaisesRegex(ValueError, "Stable version string"):
                rehearse_release_gates(
                    RehearsalConfig(
                        repo=self.repo,
                        version=self.version,
                        full=True,
                        release_bundle=bundle,
                        compose_metrics_dir=mdir,
                    )
                )

    def test_in_process_main_success_failure_and_configuration_error(self) -> None:
        self._install_passing_gates()
        json_out = self.root / "r.json"
        md_out = self.root / "r.md"
        with patch("sys.stdout", io.StringIO()):
            code = rrg.main(
                [
                    "--repo", str(self.repo),
                    "--version", self.version,
                    "--project-root", str(self.project_root),
                    "--scripts-dir", str(self.scripts_dir),
                    "--gates", "maven-archives,bom-artifact",
                    "--report-json", str(json_out),
                    "--report-md", str(md_out),
                ]
            )
        self.assertEqual(code, 0)
        self.assertTrue(json_out.is_file())
        self.assertTrue(md_out.is_file())

        with patch("sys.stdout", io.StringIO()), patch("sys.stderr", io.StringIO()):
            err_code = rrg.main(["--repo", str(self.root / "missing"), "--version", self.version])
        self.assertEqual(err_code, 2)
