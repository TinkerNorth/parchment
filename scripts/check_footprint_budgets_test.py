# SPDX-License-Identifier: Apache-2.0
"""Offline synthetic controls for archive, DEX method, native .so, and lockfile footprint budgets."""

from __future__ import annotations

import io
import json
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_footprint_budgets import (
    DexStats,
    ModuleBudget,
    check_budgets,
    count_locked_dependencies,
    evaluate_module_budget,
    format_markdown_report,
    load_budgets,
    measure_archive_footprint,
    parse_dex_header,
)
import check_footprint_budgets


def _make_dex_bytes(
    *,
    version: bytes = b"035",
    magic: bytes | None = None,
    endian_tag: int = 0x12345678,
    header_size: int = 0x70,
    string_ids_size: int = 120,
    type_ids_size: int = 40,
    proto_ids_size: int = 35,
    field_ids_size: int = 25,
    method_ids_size: int = 90,
    class_defs_size: int = 10,
    total_size: int = 112,
) -> bytes:
    header = bytearray(max(112, total_size))
    header[0:8] = (b"dex\n" + version + b"\x00") if magic is None else magic
    struct.pack_into("<I", header, 32, len(header))
    struct.pack_into("<I", header, 36, header_size)
    struct.pack_into("<I", header, 40, endian_tag)
    struct.pack_into("<I", header, 56, string_ids_size)
    struct.pack_into("<I", header, 64, type_ids_size)
    struct.pack_into("<I", header, 72, proto_ids_size)
    struct.pack_into("<I", header, 80, field_ids_size)
    struct.pack_into("<I", header, 88, method_ids_size)
    struct.pack_into("<I", header, 96, class_defs_size)
    return bytes(header)


def _write_aar(path: Path, *, payload_bytes: int = 16, so_entries: dict[str, bytes] | None = None) -> Path:
    classes_buf = io.BytesIO()
    with ZipFile(classes_buf, "w") as jar:
        jar.writestr("demo/Dummy.class", b"\x00" * payload_bytes)
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as aar:
        aar.writestr("classes.jar", classes_buf.getvalue())
        for name, data in (so_entries or {}).items():
            aar.writestr(name, data)
    return path


class FootprintBudgetsTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))

    def test_dex_header_parser_supports_versions_035_through_041_and_rejects_invalid_headers(self):
        for ver in (b"035", b"037", b"038", b"039", b"040", b"041"):
            with self.subTest(version=ver):
                dex = _make_dex_bytes(
                    version=ver,
                    string_ids_size=500,
                    type_ids_size=80,
                    proto_ids_size=60,
                    field_ids_size=45,
                    method_ids_size=321,
                    class_defs_size=12,
                )
                stats = parse_dex_header(dex, "classes.dex")
                self.assertEqual(
                    DexStats(
                        version=ver.decode("ascii"),
                        string_ids_size=500,
                        type_ids_size=80,
                        proto_ids_size=60,
                        field_ids_size=45,
                        method_ids_size=321,
                        class_defs_size=12,
                    ),
                    stats,
                )

        for label, bad_bytes, pattern in (
            ("too-short", b"dex\n035\x00", "too small"),
            ("bad-magic", _make_dex_bytes(magic=b"dey\n035\x00"), "DEX magic"),
            ("bad-version-low", _make_dex_bytes(version=b"034"), "DEX version"),
            ("bad-version-high", _make_dex_bytes(version=b"042"), "DEX version"),
            ("bad-endian", _make_dex_bytes(endian_tag=0x78563412), "endian"),
            ("bad-header-size", _make_dex_bytes(header_size=64), "header_size"),
        ):
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, pattern):
                parse_dex_header(bad_bytes, f"{label}.dex")

    def test_lockfile_parser_counts_exact_runtime_deps_and_rejects_missing_or_contradictory_configs(self):
        lockfile = self.root / "gradle.lockfile"
        lockfile.write_text(
            "# Gradle lockfile\n"
            "com.example:compile-only:1.0=compileClasspath\n"
            "empty=debugRuntimeClasspath,releaseRuntimeClasspath\n",
            encoding="utf-8",
        )
        self.assertEqual((), count_locked_dependencies(lockfile, "releaseRuntimeClasspath"))
        self.assertEqual(("com.example:compile-only:1.0",), count_locked_dependencies(lockfile, "compileClasspath"))

        with self.assertRaisesRegex(ValueError, "does not lock configuration"):
            count_locked_dependencies(lockfile, "runtimeClasspath")

        lockfile.write_text(
            "com.example:leaked:1.0=releaseRuntimeClasspath\n"
            "empty=releaseRuntimeClasspath\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "both empty and non-empty"):
            count_locked_dependencies(lockfile, "releaseRuntimeClasspath")

        lockfile.write_text("malformed-line-without-equals\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Malformed lockfile"):
            count_locked_dependencies(lockfile, "releaseRuntimeClasspath")

    def test_synthetic_oversized_aar_dex_so_stray_dep_missing_archive_and_passing_budgets(self):
        repo = self.root / "repo"
        (repo / "gradle.properties").parent.mkdir(parents=True)
        (repo / "gradle.properties").write_text("VERSION_NAME=3.1.0\n", encoding="utf-8")

        lib_lock = repo / "library/gradle.lockfile"
        lib_lock.parent.mkdir(parents=True)
        lib_lock.write_text("empty=debugRuntimeClasspath,releaseRuntimeClasspath\n", encoding="utf-8")
        lib_aar = _write_aar(repo / "library/build/outputs/aar/library-release.aar", payload_bytes=64)

        adpf_lock = repo / "adpf/gradle.lockfile"
        adpf_lock.parent.mkdir(parents=True)
        adpf_lock.write_text("empty=debugRuntimeClasspath,releaseRuntimeClasspath\n", encoding="utf-8")
        adpf_aar = _write_aar(
            repo / "adpf/build/outputs/aar/adpf-release.aar",
            payload_bytes=32,
            so_entries={
                "jni/arm64-v8a/libparchment_adpf.so": b"\x7fELF" + b"\x00" * 500,
                "jni/x86_64/libparchment_adpf.so": b"\x7fELF" + b"\x00" * 400,
            },
        )

        lib_dex = self.root / "lib.dex"
        lib_dex.write_bytes(_make_dex_bytes(method_ids_size=200))
        adpf_dex = self.root / "adpf.dex"
        adpf_dex.write_bytes(_make_dex_bytes(method_ids_size=40))

        lib_budget = ModuleBudget(
            module="library",
            archive="library/build/outputs/aar/library-release.aar",
            lockfile="library/gradle.lockfile",
            lockfile_configuration="releaseRuntimeClasspath",
            max_archive_bytes=lib_aar.stat().st_size + 512,
            max_dex_methods=250,
            max_runtime_deps=0,
            max_so_bytes_per_abi=0,
        )
        adpf_budget = ModuleBudget(
            module="adpf",
            archive="adpf/build/outputs/aar/adpf-release.aar",
            lockfile="adpf/gradle.lockfile",
            lockfile_configuration="releaseRuntimeClasspath",
            max_archive_bytes=adpf_aar.stat().st_size + 512,
            max_dex_methods=100,
            max_runtime_deps=0,
            max_so_bytes_per_abi=600,
        )

        # Passing baseline
        lib_result = evaluate_module_budget(repo, lib_budget, dex_files=(lib_dex,))
        adpf_result = evaluate_module_budget(repo, adpf_budget, dex_files=(adpf_dex,))
        self.assertEqual((), lib_result.violations)
        self.assertEqual((), adpf_result.violations)
        self.assertEqual(200, lib_result.dex_methods)
        self.assertEqual(504, adpf_result.max_so_bytes)
        table = format_markdown_report((lib_result, adpf_result))
        self.assertIn("| library |", table)
        self.assertIn("| adpf |", table)
        self.assertIn("PASS", table)

        # 1. Oversized AAR
        tight_archive = ModuleBudget(**(lib_budget.__dict__ | {"max_archive_bytes": lib_aar.stat().st_size - 1}))
        res = evaluate_module_budget(repo, tight_archive, dex_files=(lib_dex,))
        self.assertTrue(any("archive size" in v for v in res.violations))

        # 2. DEX methods exceeding max_dex_methods
        big_dex = self.root / "big.dex"
        big_dex.write_bytes(_make_dex_bytes(method_ids_size=251))
        res = evaluate_module_budget(repo, lib_budget, dex_files=(big_dex,))
        self.assertTrue(any("DEX methods 251 > 250 (+1)" in v for v in res.violations))

        # 3. Stray runtime dep in library gradle.lockfile
        lib_lock.write_text("com.example:stray:1.0=releaseRuntimeClasspath\nempty=\n", encoding="utf-8")
        res = evaluate_module_budget(repo, lib_budget, dex_files=(lib_dex,))
        self.assertTrue(any("runtime deps 1 > 0" in v and "com.example:stray:1.0" in v for v in res.violations))
        lib_lock.write_text("empty=debugRuntimeClasspath,releaseRuntimeClasspath\n", encoding="utf-8")

        # 4. Oversized .so in ADPF AAR
        tight_so = ModuleBudget(**(adpf_budget.__dict__ | {"max_so_bytes_per_abi": 450}))
        res = evaluate_module_budget(repo, tight_so, dex_files=(adpf_dex,))
        self.assertTrue(any("jni/arm64-v8a/libparchment_adpf.so" in v and "504 > 450" in v for v in res.violations))

        # 5. Pure-Java AAR with unexpected .so
        stray_so_aar = _write_aar(
            repo / "library/build/outputs/aar/library-release.aar",
            payload_bytes=16,
            so_entries={"jni/arm64-v8a/libstray.so": b"\x7fELF"},
        )
        self.assertEqual(4, measure_archive_footprint(stray_so_aar)[1]["jni/arm64-v8a/libstray.so"])
        res = evaluate_module_budget(repo, lib_budget, dex_files=(lib_dex,))
        self.assertTrue(any("libstray.so" in v for v in res.violations))

        # 6. Missing archive fails loudly
        stray_so_aar.unlink()
        with self.assertRaisesRegex(FileNotFoundError, "library-release.aar"):
            evaluate_module_budget(repo, lib_budget, dex_files=(lib_dex,))

    def test_rehearsal_measures_staged_binaries_and_embedded_lint_without_build_outputs(self):
        (self.root / "gradle.properties").write_text("VERSION_NAME=3.1.0\n", encoding="utf-8")
        (self.root / "gradle.lockfile").write_text("empty=runtimeClasspath\n", encoding="utf-8")
        config = self.root / "budgets.json"
        cfg = {
            "archive": "{version}.jar",
            "lockfile": "gradle.lockfile",
            "lockfile_configuration": "runtimeClasspath",
            "max_archive_bytes": 1024,
            "max_dex_methods": None,
            "max_runtime_deps": 0,
            "max_so_bytes_per_abi": 0,
        }
        modules = {"library": cfg, "layout-compiler": cfg, "lint": cfg}
        config.write_text(json.dumps({"schema_version": 1, "modules": modules}), encoding="utf-8")

        # Both local outputs are stale. Only the staged repository contains the candidate bytes.
        for version in ("3.1.0", "3.2.0"):
            with ZipFile(self.root / f"{version}.jar", "w") as jar:
                jar.writestr("stale.class", b"x" * 2048)
        staged = self.root / "staged"
        core = _write_aar(staged / "mobi/parchment/parchment/3.2.0/parchment-3.2.0.aar")
        lint = io.BytesIO()
        with ZipFile(lint, "w") as jar:
            jar.writestr("Detector.class", b"lint")
        with ZipFile(core, "a") as aar:
            aar.writestr("lint.jar", lint.getvalue())
        compiler = staged / "mobi/parchment/parchment-layout-compiler/3.2.0/parchment-layout-compiler-3.2.0.jar"
        compiler.parent.mkdir(parents=True)
        with ZipFile(compiler, "w") as jar:
            jar.writestr("Plugin.class", b"plugin")
        command = [
            sys.executable, "-I", "-B", check_footprint_budgets.__file__,
            "--report", "--format", "json", "--repo", str(self.root), "--config", str(config),
            "--staged-repo", str(staged), "--version", "3.2.0",
        ]
        run = subprocess.run(command, capture_output=True, text=True, timeout=30)
        self.assertEqual(0, run.returncode, run.stderr)
        results = json.loads(run.stdout)["modules"]
        self.assertEqual(core.stat().st_size, results["library"]["archive_bytes"])
        self.assertEqual(compiler.stat().st_size, results["layout-compiler"]["archive_bytes"])
        self.assertEqual(len(lint.getvalue()), results["lint"]["archive_bytes"])

        compiler.unlink()
        missing = subprocess.run(command, capture_output=True, text=True, timeout=30)
        self.assertEqual(1, missing.returncode, missing.stderr)
        self.assertIn(compiler.name, missing.stderr)

        _write_aar(core)
        no_lint = subprocess.run([*command, "--module", "lint"], capture_output=True, text=True, timeout=30)
        self.assertEqual(1, no_lint.returncode, no_lint.stderr)
        self.assertIn("Missing lint.jar", no_lint.stderr)

    def test_build_version_override_and_staged_repo_require_an_unambiguous_version(self):
        (self.root / "gradle.properties").write_text("VERSION_NAME=3.1.0\n", encoding="utf-8")
        (self.root / "gradle.lockfile").write_text("empty=runtimeClasspath\n", encoding="utf-8")
        budget = ModuleBudget(
            "lint", "lint-{version}.jar", "gradle.lockfile", "runtimeClasspath", 500, None, 0, 0,
        )
        for version, size in (("3.1.0", 512), ("3.2.0", 10)):
            with ZipFile(self.root / f"lint-{version}.jar", "w") as jar:
                jar.writestr("Detector.class", b"x" * size)
        self.assertTrue(check_budgets(self.root, [budget])[0].violations)
        self.assertFalse(check_budgets(self.root, [budget], version="3.2.0")[0].violations)
        with self.assertRaisesRegex(ValueError, "requires --version"):
            check_budgets(self.root, [budget], staged_repo=self.root)
        with self.assertRaisesRegex(ValueError, "Invalid version"):
            check_budgets(self.root, [budget], staged_repo=self.root, version="../3.2.0")

    def test_checked_in_footprint_config_matches_real_repo_lockfiles_and_cli_report_check(self):
        repo_root = Path(__file__).resolve().parents[1]
        budgets = load_budgets(repo_root / "checks/budgets/footprint.json")
        self.assertEqual(
            {"library", "recyclerview", "adpf", "layout-compiler", "lint", "compose", "compose-native", "coroutines"},
            {b.module for b in budgets},
        )
        # Core library, adpf, layout-compiler, and lint must enforce exact 0 runtime dependencies.
        by_name = {b.module: b for b in budgets}
        for zero_dep in ("library", "adpf", "layout-compiler", "lint"):
            self.assertEqual(0, by_name[zero_dep].max_runtime_deps)

        # Validate real repo lockfiles in --lockfiles-only mode (no built AARs required).
        results = check_budgets(repo_root, budgets, lockfiles_only=True)
        self.assertEqual(len(budgets), len(results))
        self.assertTrue(all(not r.violations for r in results))

        # CLI --report and --check with --lockfiles-only
        script = str(Path(check_footprint_budgets.__file__))
        report_res = subprocess.run(
            [sys.executable, "-B", script, "--report", "--lockfiles-only", "--repo", str(repo_root)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, report_res.returncode, report_res.stderr)
        self.assertIn("| library |", report_res.stdout)
        self.assertIn("| layout-compiler |", report_res.stdout)
        self.assertIn("| lint |", report_res.stdout)

        json_res = subprocess.run(
            [sys.executable, "-B", script, "--report", "--format", "json", "--lockfiles-only", "--repo", str(repo_root)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, json_res.returncode, json_res.stderr)
        parsed_json = json.loads(json_res.stdout)
        self.assertEqual(8, len(parsed_json["modules"]))

        check_res = subprocess.run(
            [sys.executable, "-B", script, "--check", "--lockfiles-only", "--repo", str(repo_root)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, check_res.returncode, check_res.stderr)

        # CLI --check fails with exit code 1 when a ceiling is breached in a scratch budget file
        bad_cfg = self.root / "bad-footprint.json"
        raw = json.loads((repo_root / "checks/budgets/footprint.json").read_text(encoding="utf-8"))
        raw["modules"]["recyclerview"]["max_runtime_deps"] = 1
        bad_cfg.write_text(json.dumps(raw), encoding="utf-8")
        fail_res = subprocess.run(
            [
                sys.executable, "-B", script, "--check", "--lockfiles-only",
                "--repo", str(repo_root), "--config", str(bad_cfg),
            ],
            capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(0, fail_res.returncode)
        self.assertIn("recyclerview", fail_res.stderr)
        self.assertIn("runtime deps", fail_res.stderr)


if __name__ == "__main__":
    unittest.main()
