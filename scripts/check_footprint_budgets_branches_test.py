# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for check_footprint_budgets DEX measurement, staging, reports, and CLI."""

from __future__ import annotations

import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import check_footprint_budgets as cfb


def _minimal_dex_bytes(method_ids: int = 10) -> bytes:
    header = bytearray(112)
    header[0:8] = b"dex\n039\x00"
    struct.pack_into("<I", header, 32, 112)  # file_size
    struct.pack_into("<I", header, 36, 112)  # header_size
    struct.pack_into("<I", header, 40, cfb.DEX_ENDIAN_CONSTANT)
    struct.pack_into("<I", header, 88, method_ids)
    return bytes(header)


class FootprintBudgetsBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def _write_aar(self, path: Path, *, include_lint: bool = True) -> Path:
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as zf:
            zf.writestr("classes.jar", b"PK\x05\x06" + b"\x00" * 18)
            if include_lint:
                zf.writestr("lint.jar", b"PK\x05\x06" + b"\x00" * 18)
        return path

    def test_load_budgets_and_lockfile_validation_errors(self) -> None:
        with self.assertRaises(FileNotFoundError):
            cfb.load_budgets(self.root / "missing.json")

        cfg = self.root / "bad.json"
        for payload, pattern in (
            ({"schema_version": 2, "modules": {}}, "schema_version == 1"),
            ({"schema_version": 1, "modules": {}}, "non-empty 'modules'"),
            ({"schema_version": 1, "modules": {"lib": {"archive": "a"}}}, "unexpected fields"),
            (
                {
                    "schema_version": 1,
                    "modules": {
                        "lib": {
                            "archive": " ",
                            "lockfile": "a.lock",
                            "lockfile_configuration": "cfg",
                            "max_archive_bytes": 1,
                            "max_dex_methods": 1,
                            "max_runtime_deps": 0,
                            "max_so_bytes_per_abi": 0,
                        }
                    },
                },
                "non-empty string",
            ),
            (
                {
                    "schema_version": 1,
                    "modules": {
                        "lib": {
                            "archive": "a.aar",
                            "lockfile": "a.lock",
                            "lockfile_configuration": "cfg",
                            "max_archive_bytes": -1,
                            "max_dex_methods": 1,
                            "max_runtime_deps": 0,
                            "max_so_bytes_per_abi": 0,
                        }
                    },
                },
                "non-negative integer",
            ),
        ):
            cfg.write_text(json.dumps(payload), encoding="utf-8")
            with self.subTest(pattern=pattern), self.assertRaisesRegex(ValueError, pattern):
                cfb.load_budgets(cfg)

        with self.assertRaises(FileNotFoundError):
            cfb.count_locked_dependencies(self.root / "missing.lockfile", "cfg")
        with self.assertRaises(FileNotFoundError):
            cfb.measure_archive_footprint(self.root / "missing.aar")

    def test_measure_dex_methods_d8_paths_and_staged_lint_archive(self) -> None:
        aar = self._write_aar(self.root / "lib.aar")
        jar = self.root / "tool.jar"
        with ZipFile(jar, "w") as zf:
            zf.writestr("META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\n")

        with self.assertRaisesRegex(ValueError, "at least one DEX file"):
            cfb.measure_dex_methods(aar, dex_files=())

        with patch("check_footprint_budgets.find_d8", return_value=None):
            with self.assertRaises(FileNotFoundError):
                cfb.measure_dex_methods(aar)

        fake_d8 = self.root / "d8"
        fake_d8.write_text("#!/bin/sh\n", encoding="utf-8")

        def fake_run(cmd, **_kwargs):
            out_dir = Path(cmd[cmd.index("--output") + 1])
            (out_dir / "classes.dex").write_bytes(_minimal_dex_bytes(42))

        with patch("check_footprint_budgets.find_d8", return_value=fake_d8), patch(
            "check_footprint_budgets.subprocess.run", side_effect=fake_run
        ):
            self.assertEqual(cfb.measure_dex_methods(aar), 42)
            self.assertEqual(cfb.measure_dex_methods(jar), 42)

        with patch("check_footprint_budgets.find_d8", return_value=fake_d8), patch(
            "check_footprint_budgets.subprocess.run"
        ):
            with self.assertRaisesRegex(ValueError, "produced no classes"):
                cfb.measure_dex_methods(aar)

        # Staged archive extraction for lint.jar (present vs missing)
        staged = self.root / "staged"
        lib_dir = staged / "mobi/parchment/parchment/3.0.0"
        self._write_aar(lib_dir / "parchment-3.0.0.aar", include_lint=True)
        lock = self.root / "gradle.lockfile"
        lock.write_text("empty=runtimeClasspath\n", encoding="utf-8")
        lint_budget = cfb.ModuleBudget("lint", "lint.jar", "gradle.lockfile", "runtimeClasspath", 10_000, None, 0, 0)
        res = cfb.check_budgets(self.root, (lint_budget,), staged_repo=staged, version="3.0.0")
        self.assertEqual(res[0].violations, ())

        self._write_aar(lib_dir / "parchment-3.0.0.aar", include_lint=False)
        with self.assertRaisesRegex(ValueError, "Missing lint.jar"):
            cfb.check_budgets(self.root, (lint_budget,), staged_repo=staged, version="3.0.0")

        # Version and staged_repo argument errors
        with self.assertRaisesRegex(ValueError, "Invalid version"):
            cfb.check_budgets(self.root, (lint_budget,), version="../bad")
        with self.assertRaisesRegex(ValueError, "--staged-repo requires --version"):
            cfb.check_budgets(self.root, (lint_budget,), staged_repo=staged)

    def test_evaluate_budget_d8_fallback_format_json_and_in_process_main(self) -> None:
        lock = self.root / "gradle.lockfile"
        lock.write_text("empty=releaseRuntimeClasspath\n", encoding="utf-8")
        aar = self._write_aar(self.root / "library/build/outputs/aar/library-release.aar")
        cfg = self.root / "checks/budgets/footprint.json"
        cfg.parent.mkdir(parents=True)
        cfg.write_text(
            json.dumps(
                {
                    "schema_version": 1,
                    "modules": {
                        "library": {
                            "archive": "library/build/outputs/aar/library-release.aar",
                            "lockfile": "gradle.lockfile",
                            "lockfile_configuration": "releaseRuntimeClasspath",
                            "max_archive_bytes": 100_000,
                            "max_dex_methods": 50,
                            "max_runtime_deps": 0,
                            "max_so_bytes_per_abi": 0,
                        }
                    },
                }
            ),
            encoding="utf-8",
        )
        budget = cfb.load_budgets(cfg)[0]

        # Missing d8 fails without allow_missing_d8 and passes with allow_missing_d8
        with patch("check_footprint_budgets.find_d8", return_value=None):
            with self.assertRaises(FileNotFoundError):
                cfb.evaluate_module_budget(self.root, budget, allow_missing_d8=False)
            res_skip = cfb.evaluate_module_budget(self.root, budget, allow_missing_d8=True)
            self.assertIsNone(res_skip.dex_methods)

        # With d8 returning 99 methods (> 50 ceiling) triggers DEX budget violation
        fake_d8 = self.root / "d8"
        fake_d8.write_text("", encoding="utf-8")
        with patch("check_footprint_budgets.find_d8", return_value=fake_d8), patch(
            "check_footprint_budgets.measure_dex_methods", return_value=99
        ):
            res_over = cfb.evaluate_module_budget(self.root, budget)
            self.assertIn("DEX methods 99 > 50", res_over.violations[0])
            rendered_json = json.loads(cfb.format_json_report((res_over,)))
            self.assertEqual(rendered_json["modules"]["library"]["status"], "FAIL")

        # In-process main(): --report markdown, --report json, --check pass, --check fail, unknown module
        with patch("check_footprint_budgets.find_d8", return_value=None):
            out = io.StringIO()
            with patch("sys.stdout", out):
                cfb.main(["--report", "--repo", str(self.root), "--allow-missing-d8", "--module", "library"])
            self.assertIn("| library |", out.getvalue())

            out_json = io.StringIO()
            with patch("sys.stdout", out_json):
                cfb.main(["--report", "--format", "json", "--repo", str(self.root), "--lockfiles-only"])
            self.assertEqual(json.loads(out_json.getvalue())["modules"]["library"]["status"], "PASS")

            out_chk = io.StringIO()
            with patch("sys.stdout", out_chk):
                cfb.main(["--check", "--repo", str(self.root), "--allow-missing-d8", "--version", "3.0.0"])
            self.assertIn("Verified footprint budgets", out_chk.getvalue())

            with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
                cfb.main(["--check", "--repo", str(self.root), "--module", "unknown"])
            self.assertEqual(ctx.exception.code, 1)

        with patch("check_footprint_budgets.find_d8", return_value=fake_d8), patch(
            "check_footprint_budgets.measure_dex_methods", return_value=99
        ), patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
            cfb.main(["--check", "--repo", str(self.root)])
        self.assertEqual(ctx.exception.code, 1)
        self.assertTrue(aar.is_file())
