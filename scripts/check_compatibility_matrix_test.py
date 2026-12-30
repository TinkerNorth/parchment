# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests verifying docs/COMPATIBILITY_MATRIX.md against repo build sources."""

from __future__ import annotations

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_compatibility_matrix import (
    EXPECTED_ARTIFACTS,
    check_compatibility_matrix,
    extract_repo_truth,
    main,
    parse_matrix_document,
)


REPO_ROOT = Path(__file__).resolve().parents[1]

COPY_PATHS = (
    "docs/COMPATIBILITY_MATRIX.md",
    "gradle.properties",
    "gradle/libs.versions.toml",
    "gradle/wrapper/gradle-wrapper.properties",
    "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentAndroidLibraryPlugin.kt",
    "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentKotlinAndroidPlugin.kt",
    "website/versions.json",
    "library/build.gradle.kts",
    "recyclerview/build.gradle.kts",
    "adpf/build.gradle.kts",
    "layout-compiler/build.gradle.kts",
    "coroutines/build.gradle.kts",
    "compose/build.gradle.kts",
    "compose-native/build.gradle.kts",
    "bom/build.gradle.kts",
)


def _clone_minimal_repo(dest: Path) -> Path:
    for rel in COPY_PATHS:
        src = REPO_ROOT / rel
        dst = dest / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
    return dest


class CompatibilityMatrixTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.repo = _clone_minimal_repo(Path(scratch.name))

    def test_real_repository_matrix_matches_build_truth(self) -> None:
        truth = extract_repo_truth(REPO_ROOT)
        parsed = parse_matrix_document(REPO_ROOT / "docs/COMPATIBILITY_MATRIX.md")
        self.assertEqual(set(parsed.artifacts), set(EXPECTED_ARTIFACTS))
        mismatches = check_compatibility_matrix(REPO_ROOT)
        self.assertEqual(mismatches, ())
        self.assertEqual(truth.toolchain["stableVersion"], "3.1.0")
        self.assertEqual(truth.artifacts["parchment-compose"].min_sdk, "24")
        self.assertEqual(truth.artifacts["parchment-compose"].compile_sdk, "37.1")
        self.assertEqual(truth.artifacts["parchment-compose-native"].min_sdk, "24")
        self.assertEqual(truth.artifacts["parchment-compose-native"].compile_sdk, "37.1")
        self.assertEqual(truth.artifacts["parchment-bom"].min_sdk, "N/A")

    def test_mutated_min_sdk_fails_with_exact_field_diff(self) -> None:
        catalog = self.repo / "gradle/libs.versions.toml"
        catalog.write_text(
            catalog.read_text(encoding="utf-8").replace('minSdk = "21"', 'minSdk = "23"'),
            encoding="utf-8",
        )
        mismatches = check_compatibility_matrix(self.repo)
        self.assertTrue(any("parchment" in m and "minSdk" in m and "23" in m for m in mismatches), mismatches)

        # Also test compose minSdk drift via convention plugin.
        compose_plugin = (
            self.repo
            / "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentKotlinAndroidPlugin.kt"
        )
        compose_plugin.write_text(
            compose_plugin.read_text(encoding="utf-8").replace("minSdk = 24", "minSdk = 26"),
            encoding="utf-8",
        )
        mismatches2 = check_compatibility_matrix(self.repo)
        self.assertTrue(
            any("parchment-compose" in m and "minSdk" in m and "26" in m for m in mismatches2),
            mismatches2,
        )

    def test_mutated_compile_sdk_including_minor_api_level_fails(self) -> None:
        compose_plugin = (
            self.repo
            / "build-logic/src/main/kotlin/mobi/parchment/buildlogic/ParchmentKotlinAndroidPlugin.kt"
        )
        compose_plugin.write_text(
            compose_plugin.read_text(encoding="utf-8").replace("minorApiLevel = 1", "minorApiLevel = 2"),
            encoding="utf-8",
        )
        mismatches = check_compatibility_matrix(self.repo)
        self.assertTrue(
            any("parchment-compose" in m and "compileSdk" in m and "37.2" in m for m in mismatches),
            mismatches,
        )

        catalog = self.repo / "gradle/libs.versions.toml"
        catalog.write_text(
            catalog.read_text(encoding="utf-8").replace('compileSdk = "37"', 'compileSdk = "36"'),
            encoding="utf-8",
        )
        mismatches2 = check_compatibility_matrix(self.repo)
        self.assertTrue(
            any("parchment" in m and "compileSdk" in m and "36" in m for m in mismatches2),
            mismatches2,
        )

    def test_mutated_toolchain_versions_each_fail(self) -> None:
        mutations = (
            ("gradle/libs.versions.toml", 'kotlin = "2.4.21"', 'kotlin = "2.5.0"', "kotlin"),
            (
                "gradle/libs.versions.toml",
                'coroutinesStdlib = "2.2.21"',
                'coroutinesStdlib = "2.2.99"',
                "coroutinesStdlib",
            ),
            ("gradle/libs.versions.toml", 'coroutines = "1.11.0"', 'coroutines = "1.12.0"', "coroutines"),
            (
                "gradle/libs.versions.toml",
                'composeBom = "2026.12.00"',
                'composeBom = "2027.01.00"',
                "composeBom",
            ),
            ("gradle/libs.versions.toml", 'agp = "9.5.3"', 'agp = "9.6.0"', "agp"),
            ("gradle/libs.versions.toml", 'java = "17"', 'java = "21"', "javaTarget"),
            (
                "gradle/wrapper/gradle-wrapper.properties",
                "gradle-9.9.4-bin.zip",
                "gradle-9.10.0-bin.zip",
                "gradle",
            ),
            ("website/versions.json", '"version": "3.1.0"', '"version": "3.2.0"', "stableVersion"),
        )
        for rel, old, new, expected_key in mutations:
            with self.subTest(key=expected_key):
                scratch = tempfile.TemporaryDirectory()
                self.addCleanup(scratch.cleanup)
                cloned = _clone_minimal_repo(Path(scratch.name))
                target = cloned / rel
                text = target.read_text(encoding="utf-8")
                self.assertIn(old, text)
                target.write_text(text.replace(old, new, 1), encoding="utf-8")
                mismatches = check_compatibility_matrix(cloned)
                self.assertTrue(
                    any(expected_key in m for m in mismatches),
                    f"Expected {expected_key!r} mismatch, got: {mismatches}",
                )

    def test_mutated_adpf_native_flags_fail(self) -> None:
        adpf_build = self.repo / "adpf/build.gradle.kts"
        adpf_build.write_text(
            adpf_build.read_text(encoding="utf-8").replace(
                '"-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"',
                '"-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=OFF"',
            ),
            encoding="utf-8",
        )
        mismatches = check_compatibility_matrix(self.repo)
        self.assertTrue(any("adpfNdk" in m for m in mismatches), mismatches)

    def test_missing_artifact_row_fails(self) -> None:
        doc = self.repo / "docs/COMPATIBILITY_MATRIX.md"
        lines = [
            line
            for line in doc.read_text(encoding="utf-8").splitlines()
            if not line.startswith("| `parchment-adpf` |")
        ]
        doc.write_text("\n".join(lines) + "\n", encoding="utf-8")
        mismatches = check_compatibility_matrix(self.repo)
        self.assertTrue(any("parchment-adpf" in m and "Missing" in m for m in mismatches), mismatches)

    def test_bom_requires_each_staged_companion_once_without_claiming_publication(self) -> None:
        doc = self.repo / "docs/COMPATIBILITY_MATRIX.md"
        original = doc.read_text(encoding="utf-8")
        row = next(line for line in original.splitlines() if line.startswith("| `parchment-bom` |"))
        self.assertIn("Source-staged", row)
        for artifact in ("parchment-compose", "parchment-compose-native", "parchment-coroutines"):
            with self.subTest(artifact=artifact):
                self.assertIn(f"`{artifact}`", row)
                bad_row = row.replace(f"`{artifact}`", "`parchment`")
                doc.write_text(original.replace(row, bad_row), encoding="utf-8")
                mismatches = check_compatibility_matrix(self.repo)
                self.assertTrue(any("parchment-bom" in m and artifact in m for m in mismatches), mismatches)

    def test_fabricated_maven_central_claim_on_unreleased_companion_fails(self) -> None:
        doc = self.repo / "docs/COMPATIBILITY_MATRIX.md"
        original = doc.read_text(encoding="utf-8")
        # Mutate parchment-compose Distribution cell to falsely claim Maven Central.
        bad = original.replace(
            "| `parchment-compose` | `compose` (`examples/compose`) | Source-staged (pre-release; not on Maven Central) |",
            "| `parchment-compose` | `compose` (`examples/compose`) | Maven Central (`3.1.0`) |",
        )
        self.assertNotEqual(bad, original)
        doc.write_text(bad, encoding="utf-8")
        mismatches = check_compatibility_matrix(self.repo)
        self.assertTrue(
            any("parchment-compose" in m and "Maven Central" in m for m in mismatches),
            mismatches,
        )

        # Also reject fabricated upcoming Maven coordinates anywhere in the document.
        doc.write_text(
            original + "\nUse `mobi.parchment:parchment-compose-native:3.1.0` today.\n",
            encoding="utf-8",
        )
        mismatches2 = check_compatibility_matrix(self.repo)
        self.assertTrue(
            any("parchment-compose-native" in m and "unreleased" in m.lower() for m in mismatches2),
            mismatches2,
        )

    def test_isolated_cli_exit_codes(self) -> None:
        script = REPO_ROOT / "scripts/check_compatibility_matrix.py"
        ok_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(script), "--repo", str(self.repo)],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, ok_proc.returncode, ok_proc.stderr)
        self.assertIn("Verified docs/COMPATIBILITY_MATRIX.md", ok_proc.stdout)

        # Drift a version and verify exit code 1 with diagnostic on stderr.
        catalog = self.repo / "gradle/libs.versions.toml"
        catalog.write_text(
            catalog.read_text(encoding="utf-8").replace('agp = "9.5.3"', 'agp = "9.9.9"'),
            encoding="utf-8",
        )
        bad_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(script), "--repo", str(self.repo)],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(1, bad_proc.returncode, bad_proc.stdout)
        self.assertIn("agp", bad_proc.stderr)

    def test_in_process_main_returns_zero_on_clean_repo(self) -> None:
        import contextlib
        import io

        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            code = main(["--repo", str(self.repo)])
        self.assertEqual(0, code)
        self.assertIn("Verified docs/COMPATIBILITY_MATRIX.md", buf.getvalue())


if __name__ == "__main__":
    unittest.main()
