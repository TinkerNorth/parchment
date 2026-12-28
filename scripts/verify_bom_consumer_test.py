# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for scripts/verify_bom_consumer.py."""

from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from verify_bom_consumer import (
    BOM_ARTIFACT,
    EXPECTED_CONSTRAINTS,
    FORBIDDEN_ADPF_CONSUMER_ARTIFACTS,
    FORBIDDEN_CONSUMER_ARTIFACTS,
    GROUP,
    REQUESTED_ADPF_CONSUMER_ARTIFACTS,
    REQUESTED_CONSUMER_ARTIFACTS,
    parse_args,
    stage_bom_artifacts,
    strip_module_metadata,
    verify_bom_module,
    verify_bom_pom,
    verify_resolved_coordinates,
)


def _valid_pom(
    version: str = "3.1.0",
    *,
    packaging: str = "pom",
    artifacts: tuple[str, ...] = EXPECTED_CONSTRAINTS,
    direct_dependency: str | None = None,
) -> str:
    managed_xml = "\n".join(
        f"""      <dependency>
        <groupId>{GROUP}</groupId>
        <artifactId>{artifact}</artifactId>
        <version>{version}</version>
      </dependency>"""
        for artifact in artifacts
    )
    direct_xml = ""
    if direct_dependency is not None:
        direct_xml = f"""
  <dependencies>
    <dependency>
      <groupId>{GROUP}</groupId>
      <artifactId>{direct_dependency}</artifactId>
      <version>{version}</version>
    </dependency>
  </dependencies>"""
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>{GROUP}</groupId>
  <artifactId>{BOM_ARTIFACT}</artifactId>
  <version>{version}</version>
  <packaging>{packaging}</packaging>
  <!-- do_not_remove: published-with-gradle-metadata -->
  <dependencyManagement>
    <dependencies>
{managed_xml}
    </dependencies>
  </dependencyManagement>{direct_xml}
</project>
"""


def _valid_module(
    version: str = "3.1.0",
    *,
    category: str = "platform",
    artifacts: tuple[str, ...] = EXPECTED_CONSTRAINTS,
    direct_deps: list[dict[str, object]] | None = None,
) -> str:
    constraints = [
        {"group": GROUP, "module": artifact, "version": {"requires": version}}
        for artifact in artifacts
    ]
    variant: dict[str, object] = {
        "name": "apiElements",
        "attributes": {"org.gradle.category": category, "org.gradle.usage": "java-api"},
        "dependencyConstraints": constraints,
    }
    if direct_deps:
        variant["dependencies"] = direct_deps
    payload = {
        "formatVersion": "1.1",
        "component": {"group": GROUP, "module": BOM_ARTIFACT, "version": version},
        "variants": [variant],
    }
    return json.dumps(payload, indent=2)


class VerifyBomConsumerTest(unittest.TestCase):
    def test_verify_bom_pom_accepts_valid_constraints_only_platform(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            pom = Path(tmp) / "parchment-bom-3.1.0.pom"
            pom.write_text(_valid_pom("3.1.0"), encoding="utf-8")
            self.assertEqual(verify_bom_pom(pom, "3.1.0"), tuple(sorted(EXPECTED_CONSTRAINTS)))

    def test_verify_bom_pom_rejects_non_pom_packaging(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            pom = Path(tmp) / "parchment-bom-3.1.0.pom"
            pom.write_text(_valid_pom("3.1.0", packaging="jar"), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "packaging"):
                verify_bom_pom(pom, "3.1.0")

    def test_verify_bom_pom_rejects_direct_dependencies(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            pom = Path(tmp) / "parchment-bom-3.1.0.pom"
            pom.write_text(_valid_pom("3.1.0", direct_dependency="parchment"), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "direct <dependencies>"):
                verify_bom_pom(pom, "3.1.0")

    def test_verify_bom_pom_rejects_missing_or_mismatched_constraints(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            pom_missing = Path(tmp) / "missing.pom"
            pom_missing.write_text(
                _valid_pom("3.1.0", artifacts=("parchment", "parchment-recyclerview")),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "constraint mismatch"):
                verify_bom_pom(pom_missing, "3.1.0")

            pom_drift = Path(tmp) / "drift.pom"
            pom_drift.write_text(_valid_pom("3.0.0"), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "expected '3.1.0'"):
                verify_bom_pom(pom_drift, "3.1.0")

    def test_verify_bom_module_accepts_valid_platform_metadata(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            module_file = Path(tmp) / "parchment-bom-3.1.0.module"
            module_file.write_text(_valid_module("3.1.0"), encoding="utf-8")
            self.assertEqual(verify_bom_module(module_file, "3.1.0"), tuple(sorted(EXPECTED_CONSTRAINTS)))

    def test_verify_bom_module_rejects_wrong_category_or_direct_deps(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            wrong_cat = Path(tmp) / "wrong-cat.module"
            wrong_cat.write_text(_valid_module("3.1.0", category="library"), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "category"):
                verify_bom_module(wrong_cat, "3.1.0")

            with_deps = Path(tmp) / "with-deps.module"
            with_deps.write_text(
                _valid_module(
                    "3.1.0",
                    direct_deps=[{"group": GROUP, "module": "parchment", "version": {"requires": "3.1.0"}}],
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "direct dependencies"):
                verify_bom_module(with_deps, "3.1.0")

    def test_verify_resolved_coordinates_enforces_alignment_and_no_leak(self) -> None:
        good_lines = [
            "RESOLVED\tmobi.parchment\tparchment-bom\t0.0.0-bom-test",
            "RESOLVED\tmobi.parchment\tparchment\t0.0.0-bom-test",
            "RESOLVED\tmobi.parchment\tparchment-recyclerview\t0.0.0-bom-test",
            "RESOLVED\tandroidx.recyclerview\trecyclerview\t1.4.0",
        ]
        resolved = verify_resolved_coordinates(
            good_lines,
            expected_artifacts=REQUESTED_CONSUMER_ARTIFACTS,
            forbidden_artifacts=FORBIDDEN_CONSUMER_ARTIFACTS,
            expected_version="0.0.0-bom-test",
        )
        self.assertEqual(resolved["parchment"], "0.0.0-bom-test")
        self.assertEqual(resolved["parchment-recyclerview"], "0.0.0-bom-test")

        leaked_lines = [*good_lines, "RESOLVED\tmobi.parchment\tparchment-adpf\t0.0.0-bom-test"]
        with self.assertRaisesRegex(ValueError, "leaked"):
            verify_resolved_coordinates(
                leaked_lines,
                expected_artifacts=REQUESTED_CONSUMER_ARTIFACTS,
                forbidden_artifacts=FORBIDDEN_CONSUMER_ARTIFACTS,
                expected_version="0.0.0-bom-test",
            )

        drifted_lines = [
            "RESOLVED\tmobi.parchment\tparchment\t3.0.0",
            "RESOLVED\tmobi.parchment\tparchment-recyclerview\t0.0.0-bom-test",
        ]
        with self.assertRaisesRegex(ValueError, "expected BOM-aligned"):
            verify_resolved_coordinates(
                drifted_lines,
                expected_artifacts=REQUESTED_CONSUMER_ARTIFACTS,
                forbidden_artifacts=FORBIDDEN_CONSUMER_ARTIFACTS,
                expected_version="0.0.0-bom-test",
            )

    def test_strip_module_metadata_removes_module_files_and_marker(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "src"
            dst = Path(tmp) / "dst"
            bom_dir = src / "mobi" / "parchment" / BOM_ARTIFACT / "3.1.0"
            bom_dir.mkdir(parents=True)
            (bom_dir / "parchment-bom-3.1.0.pom").write_text(_valid_pom("3.1.0"), encoding="utf-8")
            (bom_dir / "parchment-bom-3.1.0.module").write_text(_valid_module("3.1.0"), encoding="utf-8")
            (bom_dir / "parchment-bom-3.1.0.module.sha256").write_text("abc", encoding="utf-8")

            strip_module_metadata(src, dst)
            out_dir = dst / "mobi" / "parchment" / BOM_ARTIFACT / "3.1.0"
            self.assertTrue((out_dir / "parchment-bom-3.1.0.pom").is_file())
            self.assertFalse((out_dir / "parchment-bom-3.1.0.module").exists())
            self.assertFalse((out_dir / "parchment-bom-3.1.0.module.sha256").exists())
            self.assertNotIn(
                "published-with-gradle-metadata",
                (out_dir / "parchment-bom-3.1.0.pom").read_text(encoding="utf-8"),
            )

    def test_parse_args_supports_offline_and_custom_version(self) -> None:
        args = parse_args(["--version", "3.2.0", "--offline"])
        self.assertEqual(args.version, "3.2.0")
        self.assertTrue(args.offline)
        self.assertIsNone(args.repo_dir)

    def test_adpf_bom_resolution_prefix_and_stage_includes_layout_compiler(self) -> None:
        adpf_lines = [
            "RESOLVED\tmobi.parchment\tparchment\t0.0.0-bom-test",
            "RESOLVED\tmobi.parchment\tparchment-recyclerview\t0.0.0-bom-test",
            "RESOLVED_ADPF\tmobi.parchment\tparchment-bom\t0.0.0-bom-test",
            "RESOLVED_ADPF\tmobi.parchment\tparchment\t0.0.0-bom-test",
            "RESOLVED_ADPF\tmobi.parchment\tparchment-adpf\t0.0.0-bom-test",
        ]
        resolved = verify_resolved_coordinates(
            adpf_lines,
            expected_artifacts=REQUESTED_ADPF_CONSUMER_ARTIFACTS,
            forbidden_artifacts=FORBIDDEN_ADPF_CONSUMER_ARTIFACTS,
            expected_version="0.0.0-bom-test",
            prefix="RESOLVED_ADPF",
        )
        self.assertEqual(resolved["parchment-adpf"], "0.0.0-bom-test")
        self.assertEqual(resolved["parchment"], "0.0.0-bom-test")
        self.assertNotIn("parchment-recyclerview", resolved)

        from unittest.mock import patch

        with patch("verify_bom_consumer._run_gradle") as run_gradle:
            stage_bom_artifacts(Path("/tmp/repo"), "0.0.0-bom-test", True)
        called_args = run_gradle.call_args[0]
        self.assertIn(":layout-compiler:publishToMavenLocal", called_args)
        self.assertIn(":adpf:publishToMavenLocal", called_args)


if __name__ == "__main__":
    unittest.main()
