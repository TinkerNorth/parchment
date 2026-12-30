# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for scripts/verify_bom_consumer.py."""

from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))

from verify_bom_consumer import (
    BOM_ARTIFACT,
    EXPECTED_CONSTRAINTS,
    GROUP,
    REQUESTED_ADPF_CONSUMER_ARTIFACTS,
    REQUESTED_CONSUMER_ARTIFACTS,
    ROOT,
    parse_args,
    run_consumer_resolution,
    stage_bom_artifacts,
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
  <name>Parchment BOM</name>
  <description>Bill of Materials</description>
  <url>https://github.com/TinkerNorth/parchment</url>
  <licenses><license><name>Apache-2.0</name><url>https://apache.org</url></license></licenses>
  <developers><developer><id>dev</id><name>Developer</name></developer></developers>
  <scm><connection>git</connection><developerConnection>git</developerConnection><url>git</url></scm>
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
        "variants": [
            variant,
            {
                **variant,
                "name": "runtimeElements",
                "attributes": {"org.gradle.category": category, "org.gradle.usage": "java-runtime"},
            },
        ],
    }
    return json.dumps(payload, indent=2)


class VerifyBomConsumerTest(unittest.TestCase):
    def _stage_inputs(self, repo: Path, version: str) -> None:
        for artifact in (*EXPECTED_CONSTRAINTS, BOM_ARTIFACT):
            folder = repo / "mobi/parchment" / artifact / version
            folder.mkdir(parents=True)
            for suffix in (".module", ".pom", ".aar", ".jar", ".module.sha256", ".pom.sha256"):
                path = folder / f"{artifact}-{version}{suffix}"
                path.write_bytes(path.name.encode())
        # Real Maven POMs carry Gradle's redirection marker. The POM reader must ignore it.
        bom_dir = repo / "mobi/parchment" / BOM_ARTIFACT / version
        (bom_dir / f"{BOM_ARTIFACT}-{version}.pom").write_text(_valid_pom(version), encoding="utf-8")
        (bom_dir / f"{BOM_ARTIFACT}-{version}.module").write_text(_valid_module(version), encoding="utf-8")

    def test_mixed_readers_resolve_all_six_aars_and_compiler_separately(self) -> None:
        version = "0.0.0-bom-test"
        aars = tuple(a for a in EXPECTED_CONSTRAINTS if a != "parchment-layout-compiler")
        configurations = {
            "RESOLVED_PLATFORM": (),
            "RESOLVED": REQUESTED_CONSUMER_ARTIFACTS,
            "RESOLVED_ADPF": REQUESTED_ADPF_CONSUMER_ARTIFACTS,
            "RESOLVED_COMPILER": ("parchment-layout-compiler",),
            "RESOLVED_COMPILE": aars,
            "RESOLVED_RUNTIME": aars,
        }
        lines = [
            f"{prefix}\t{GROUP}\t{artifact}\t{version}"
            for prefix, artifacts in configurations.items()
            for artifact in (*artifacts, BOM_ARTIFACT)
        ]
        with tempfile.TemporaryDirectory() as tmp, patch("verify_bom_consumer._run_gradle") as gradle:
            repo = Path(tmp)
            self._stage_inputs(repo, version)

            def check_project(project: Path, offline: bool, *args: str) -> str:
                self.assertTrue(offline)
                self.assertIn("compileReleaseKotlin", args)
                self.assertIn(f"-PbomVersion={version}", args)
                self.assertEqual(project.name, "metadata" if mode == "module" else "pom")
                self.assertEqual(len(list((project / "src").rglob("Reader.kt"))), 3)
                staged = project / "consumer-maven"
                expected = {}
                for artifact in (*EXPECTED_CONSTRAINTS, BOM_ARTIFACT):
                    suffixes = [mode]
                    if artifact != BOM_ARTIFACT:
                        suffixes.append("aar" if artifact in aars else "jar")
                    for suffix in suffixes:
                        path = Path("mobi/parchment") / artifact / version / f"{artifact}-{version}.{suffix}"
                        expected[path] = (repo / path).read_bytes()
                self.assertEqual(
                    {p.relative_to(staged): p.read_bytes() for p in staged.rglob("*") if p.is_file()},
                    expected,
                )
                if mode == "pom":
                    settings = (project / "settings.gradle.kts").read_text(encoding="utf-8")
                    self.assertIn("ignoreGradleMetadataRedirection()", settings)
                return "\n".join(lines)

            gradle.side_effect = check_project
            for mode in ("module", "pom"):
                self.assertEqual(
                    set(run_consumer_resolution(repo, version, True, mode)),
                    {*EXPECTED_CONSTRAINTS, BOM_ARTIFACT},
                )
            for line in lines:
                with self.subTest(missing=line), self.assertRaisesRegex(ValueError, "missing"):
                    gradle.side_effect = None
                    gradle.return_value = "\n".join(other for other in lines if other != line)
                    run_consumer_resolution(repo, version, True, "module")

    def test_missing_metadata_cannot_be_replaced_by_the_other_format_or_a_checksum(self) -> None:
        version = "3.1.0"
        with tempfile.TemporaryDirectory() as tmp, patch("verify_bom_consumer._run_gradle") as gradle:
            repo = Path(tmp)
            self._stage_inputs(repo, version)
            for artifact in (BOM_ARTIFACT, *EXPECTED_CONSTRAINTS):
                for mode in ("module", "pom"):
                    path = repo / "mobi/parchment" / artifact / version / f"{artifact}-{version}.{mode}"
                    with self.subTest(missing=path.name):
                        original = path.read_bytes()
                        path.unlink()
                        try:
                            with self.assertRaises(FileNotFoundError) as missing:
                                run_consumer_resolution(repo, version, True, mode)
                            self.assertEqual(Path(missing.exception.filename), path)
                        finally:
                            path.write_bytes(original)
            gradle.assert_not_called()

    def test_pre_staged_consumer_checks_central_metadata_and_both_variants(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            pom = Path(tmp) / "bom.pom"
            pom.write_text(_valid_pom().replace("<name>Parchment BOM</name>", ""), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "name"):
                verify_bom_pom(pom, "3.1.0")
            module = Path(tmp) / "bom.module"
            metadata = json.loads(_valid_module())
            metadata["variants"].pop()
            module.write_text(json.dumps(metadata), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "runtimeElements"):
                verify_bom_module(module, "3.1.0")

    def test_consumers_reject_unrequested_companions_and_wrong_platform(self) -> None:
        lines = [f"RESOLVED\t{GROUP}\t{name}\t3.2.0" for name in REQUESTED_CONSUMER_ARTIFACTS]
        for extra, reason in (
            (["parchment-bom\t3.2.0", "parchment-compose\t3.2.0"], "leaked"),
            (["parchment-bom\t3.2.0", "parchment-other\t3.2.0"], "leaked"),
            (["parchment-bom\t3.1.0"], "BOM-aligned"),
            ([], "missing"),
        ):
            with self.subTest(extra=extra), self.assertRaisesRegex(ValueError, reason):
                verify_resolved_coordinates(
                    [*lines, *(f"RESOLVED\t{GROUP}\t{item}" for item in extra)],
                    REQUESTED_CONSUMER_ARTIFACTS,
                    "3.2.0",
                )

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
            expected_version="0.0.0-bom-test",
        )
        self.assertEqual(resolved["parchment"], "0.0.0-bom-test")
        self.assertEqual(resolved["parchment-recyclerview"], "0.0.0-bom-test")

        leaked_lines = [*good_lines, "RESOLVED\tmobi.parchment\tparchment-adpf\t0.0.0-bom-test"]
        with self.assertRaisesRegex(ValueError, "leaked"):
            verify_resolved_coordinates(
                leaked_lines,
                expected_artifacts=REQUESTED_CONSUMER_ARTIFACTS,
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
                expected_version="0.0.0-bom-test",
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
            expected_version="0.0.0-bom-test",
            prefix="RESOLVED_ADPF",
        )
        self.assertEqual(resolved["parchment-adpf"], "0.0.0-bom-test")
        self.assertEqual(resolved["parchment"], "0.0.0-bom-test")
        self.assertNotIn("parchment-recyclerview", resolved)

        with patch("verify_bom_consumer._run_gradle") as run_gradle:
            stage_bom_artifacts(Path("/tmp/repo"), "0.0.0-bom-test", True)
        self.assertEqual(run_gradle.call_count, 2)
        root, kotlin = run_gradle.call_args_list
        common = (True, "-Dmaven.repo.local=/tmp/repo", "-PVERSION_NAME=0.0.0-bom-test")
        self.assertEqual(root.args[:4], (ROOT, *common))
        self.assertEqual(kotlin.args[:4], (ROOT / "examples/compose", *common))
        self.assertCountEqual(
            root.args[4:],
            [f":{module}:publishToMavenLocal" for module in ("library", "adpf", "recyclerview", "layout-compiler", "bom")],
        )
        self.assertCountEqual(
            kotlin.args[4:],
            [f":parchment-{module}:publishToMavenLocal" for module in ("compose", "compose-native", "coroutines")],
        )


if __name__ == "__main__":
    unittest.main()
