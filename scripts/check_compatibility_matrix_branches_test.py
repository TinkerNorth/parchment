# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for scripts/check_compatibility_matrix.py."""

from __future__ import annotations

import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import check_compatibility_matrix as ccm


REPO_ROOT = Path(__file__).resolve().parents[1]


class CompatibilityMatrixBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def test_markdown_table_and_build_parser_edge_cases(self) -> None:
        doc = self.root / "matrix.md"
        # Missing / incomplete table
        doc.write_text("## Shared build toolchain\n| A | B | C |\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Missing or incomplete"):
            ccm.parse_matrix_document(doc)

        # Malformed separator
        doc.write_text(
            "## Shared build toolchain\n| A | B | C |\n| x | y | z |\n| 1 | 2 | 3 |\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Malformed Markdown table separator"):
            ccm.parse_matrix_document(doc)

        # Wrong column count inside row
        doc.write_text(
            "## Shared build toolchain\n| A | B | C |\n| --- | --- | --- |\n| 1 | 2 |\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Expected 3 columns"):
            ccm.parse_matrix_document(doc)

        # Wrong column count for toolchain table (2 cols) and duplicate key
        doc.write_text(
            "## Shared build toolchain\n| A | B |\n| --- | --- |\n| 1 | 2 |\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Expected 3 columns in Shared build toolchain"):
            ccm.parse_matrix_document(doc)

        doc.write_text(
            "## Shared build toolchain\n| A | B | C |\n| --- | --- | --- |\n"
            "| `agp` | `1` | note |\n| `agp` | `2` | dup |\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Duplicate toolchain key"):
            ccm.parse_matrix_document(doc)

        # Duplicate artifact row and wrong artifact column count
        doc.write_text(
            "## Shared build toolchain\n| A | B | C |\n| --- | --- | --- |\n| `agp` | `1` | note |\n"
            "## Artifact compatibility table\n| A | B |\n| --- | --- |\n| 1 | 2 |\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Expected 9 columns in Artifact"):
            ccm.parse_matrix_document(doc)

        row9 = "| `parchment` | `library` | Maven | `21` | `36` | `17` | None | None | N/A |"
        doc.write_text(
            "## Shared build toolchain\n| A | B | C |\n| --- | --- | --- |\n| `agp` | `1` | note |\n"
            "## Artifact compatibility table\n"
            "| 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 |\n"
            "| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n"
            f"{row9}\n{row9}\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Duplicate artifact row"):
            ccm.parse_matrix_document(doc)

        # Build helper edge cases
        with self.assertRaises(FileNotFoundError):
            ccm._read_build_file(self.root, ("missing/build.gradle.kts",))
        self.assertEqual(ccm._read_optional_source(self.root, "missing.kt"), "")

        self.assertEqual(
            ccm._parse_compile_sdk(["compileSdk { version = release(36) { minorApiLevel = 1 } }"], "36"),
            "36.1",
        )
        self.assertEqual(ccm._parse_compile_sdk(["compileSdk = 35"], "36"), "35")
        with self.assertRaisesRegex(ValueError, "compileSdk"):
            ccm._parse_compile_sdk(["// nothing"], "36")

        self.assertEqual(ccm._parse_min_sdk(["minSdk = 21"], "23"), "21")
        with self.assertRaisesRegex(ValueError, "minSdk"):
            ccm._parse_min_sdk(["// nothing"], "23")

        self.assertEqual(ccm._parse_java_target(["JavaLanguageVersion.of(libs.versions.java)"], "17"), "17")
        self.assertEqual(ccm._parse_java_target(["options.release.set(libs.versions.java)"], "17"), "17")
        self.assertEqual(ccm._parse_java_target(["JvmTarget.JVM_17"], "17"), "17")
        self.assertEqual(ccm._parse_java_target(["JavaVersion.VERSION_11"], "17"), "11")
        self.assertEqual(ccm._parse_java_target(["JavaLanguageVersion.of(21)"], "17"), "21")
        with self.assertRaisesRegex(ValueError, "Conflicting Java target"):
            ccm._parse_java_target(["JvmTarget.JVM_17\nJavaVersion.VERSION_11"], "17")
        with self.assertRaisesRegex(ValueError, "Java bytecode target"):
            ccm._parse_java_target(["// nothing"], "17")

        self.assertEqual(ccm._parse_kotlin_language_version("KotlinVersion.KOTLIN_2_1"), "2.1")
        self.assertIsNone(ccm._parse_kotlin_language_version("// none"))

        # _parse_adpf_native_policy hardcoded NDK & error branches
        hardcoded = (
            'externalNativeBuild { cmake { version = "3.22.1" } }\n'
            '"-DANDROID_STL=none"\n"-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"\n'
            'abiFilters += listOf("arm64-v8a", "x86_64")\n'
            'ndkVersion = "28.0.1"\n'
        )
        summary, abis = ccm._parse_adpf_native_policy(hardcoded)
        self.assertIn("pinned NDK 28.0.1", summary)
        self.assertEqual(abis, ("arm64-v8a", "x86_64"))
        for bad_adpf, pattern in (
            ("// empty", "CMake version"),
            ('externalNativeBuild { cmake { version = "3.22.1" } }', "ANDROID_STL"),
            (hardcoded.replace('abiFilters += listOf("arm64-v8a", "x86_64")', ""), "abiFilters"),
            (hardcoded.replace('ndkVersion = "28.0.1"', ""), "NDK resolution policy"),
        ):
            with self.subTest(pattern=pattern), self.assertRaisesRegex(ValueError, pattern):
                ccm._parse_adpf_native_policy(bad_adpf)

        bad_wrap = self.root / "wrapper.properties"
        bad_wrap.write_text("distributionUrl=https://example.org/other.zip\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Gradle version"):
            ccm._parse_gradle_wrapper_version(bad_wrap)

    def test_cross_check_mismatches_and_in_process_main(self) -> None:
        real_matrix = (REPO_ROOT / "docs/COMPATIBILITY_MATRIX.md").read_text(encoding="utf-8")
        # Add an extra toolchain key, extra artifact row, and break per-artifact cross checks
        mutated = (
            real_matrix
            .replace("| `adpfNdk` |", "| `extraKey` | `1` | extra |\n| `adpfNdk` |")
            .replace("| `parchment-bom` |", "| `parchment-extra` | `x` | Source-staged (not on Maven Central) | `N/A` | `N/A` | `N/A` | None | None | N/A |\n| `parchment-bom` |")
            .replace("androidx.recyclerview:recyclerview:", "androidx.recyclerview:wrong:")
            .replace("androidx.customview:customview-poolingcontainer:", "androidx.customview:wrong:")
            .replace("ANDROID_STL=none", "ANDROID_STL=c++_shared")
            .replace("java-platform", "plain-bom")
        )
        bad_doc = self.root / "drifted.md"
        bad_doc.write_text(mutated, encoding="utf-8")
        mismatches = ccm.check_compatibility_matrix(REPO_ROOT, bad_doc)
        joined = "\n".join(mismatches)
        for expected in (
            "Unexpected toolchain keys",
            "Unexpected artifact rows",
            "parchment-recyclerview",
            "parchment-adpf",
            "parchment-bom",
        ):
            self.assertIn(expected, joined)

        # In-process main(): pass, drift exit 1, missing repo error exit 1
        out = io.StringIO()
        with patch("sys.stdout", out):
            self.assertEqual(ccm.main(["--repo", str(REPO_ROOT)]), 0)
        self.assertIn("Verified docs/COMPATIBILITY_MATRIX.md", out.getvalue())

        err = io.StringIO()
        with patch("sys.stderr", err):
            self.assertEqual(ccm.main(["--repo", str(REPO_ROOT), "--matrix", str(bad_doc)]), 1)
        self.assertIn("drift detected", err.getvalue())

        err2 = io.StringIO()
        with patch("sys.stderr", err2):
            self.assertEqual(ccm.main(["--repo", str(self.root / "missing-repo")]), 1)
        self.assertIn("Compatibility matrix check error", err2.getvalue())
