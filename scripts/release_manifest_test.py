# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for the single-source release manifest and its consumer scripts."""
from __future__ import annotations

from dataclasses import FrozenInstanceError
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import check_maven_archives
import check_release_inventory
import maven_inventory
import pending_publications
import release_manifest
import verify_consumer_archives
from release_manifest import (
    ALL_ARTIFACTS,
    LAYOUT_COMPILER_MARKER,
    MAVEN_GROUP_ID,
    PUBLISHED_ARTIFACTS,
    ArtifactSpec,
    PluginMarkerSpec,
    artifact_for_id,
    artifact_for_module,
    default_plugin_artifact,
    module_names,
    product_names,
    stage_cleanup_globs,
    stage_rows,
    validate_manifest,
)

SCRIPTS_DIR = Path(__file__).resolve().parent


class ReleaseManifestTest(unittest.TestCase):
    def test_published_artifacts_have_unique_coordinates_and_expected_specs(self):
        self.assertEqual(
            module_names(),
            ("library", "recyclerview", "adpf", "layout-compiler", "compose", "compose-native", "coroutines", "bom"),
        )
        self.assertEqual(
            tuple(spec.artifact_id for spec in PUBLISHED_ARTIFACTS),
            (
                "parchment",
                "parchment-recyclerview",
                "parchment-adpf",
                "parchment-layout-compiler",
            ),
        )
        self.assertEqual(len({spec.module for spec in PUBLISHED_ARTIFACTS}), len(PUBLISHED_ARTIFACTS))
        self.assertEqual(
            len({(spec.group_id, spec.artifact_id) for spec in PUBLISHED_ARTIFACTS}),
            len(PUBLISHED_ARTIFACTS),
        )
        self.assertEqual(
            len({spec.product_name for spec in PUBLISHED_ARTIFACTS}),
            len(PUBLISHED_ARTIFACTS),
        )

        aar_specs = PUBLISHED_ARTIFACTS[:3]
        for spec in aar_specs:
            self.assertEqual(spec.group_id, MAVEN_GROUP_ID)
            self.assertEqual(spec.packaging, "aar")
            self.assertEqual(spec.primary_suffix, ".aar")
            self.assertEqual(spec.all_suffixes, (".aar", ".pom", ".module", "-sources.jar", "-javadoc.jar"))
            self.assertEqual(spec.runtime_classpath, "releaseRuntimeClasspath")
            self.assertEqual(spec.javadoc_variant, "releaseJavadocElements")
            self.assertIsNone(spec.marker)
            self.assertEqual(
                spec.purl("3.0.0"),
                f"pkg:maven/mobi.parchment/{spec.artifact_id}@3.0.0?type=aar",
            )

        plugin = default_plugin_artifact()
        self.assertEqual(plugin.module, "layout-compiler")
        self.assertEqual(plugin.group_id, MAVEN_GROUP_ID)
        self.assertEqual(plugin.artifact_id, "parchment-layout-compiler")
        self.assertEqual(plugin.packaging, "jar")
        self.assertEqual(plugin.primary_suffix, ".jar")
        self.assertEqual(plugin.all_suffixes, (".jar", ".pom", ".module", "-sources.jar", "-javadoc.jar"))
        self.assertEqual(plugin.runtime_classpath, "runtimeClasspath")
        self.assertEqual(plugin.javadoc_variant, "javadocElements")
        self.assertEqual(
            plugin.purl("3.0.0"),
            "pkg:maven/mobi.parchment/parchment-layout-compiler@3.0.0",
        )
        self.assertEqual(plugin.marker, LAYOUT_COMPILER_MARKER)
        self.assertEqual(LAYOUT_COMPILER_MARKER.plugin_id, "mobi.parchment.layout-compiler")
        self.assertEqual(LAYOUT_COMPILER_MARKER.group_id, "mobi.parchment.layout-compiler")
        self.assertEqual(
            LAYOUT_COMPILER_MARKER.artifact_id,
            "mobi.parchment.layout-compiler.gradle.plugin",
        )
        self.assertEqual(
            LAYOUT_COMPILER_MARKER.descriptor,
            "META-INF/gradle-plugins/mobi.parchment.layout-compiler.properties",
        )
        self.assertEqual(
            LAYOUT_COMPILER_MARKER.implementation_class,
            "mobi.parchment.layoutcompiler.ParchmentLayoutCompilerPlugin",
        )
        self.assertEqual(
            LAYOUT_COMPILER_MARKER.maven_repo_prefix,
            "mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin",
        )
        self.assertEqual(
            LAYOUT_COMPILER_MARKER.purl("3.0.0"),
            "pkg:maven/mobi.parchment.layout-compiler/mobi.parchment.layout-compiler.gradle.plugin@3.0.0?type=pom",
        )

    def test_dataclasses_are_frozen_and_lookups_reject_unknown_keys(self):
        with self.assertRaises(FrozenInstanceError):
            PUBLISHED_ARTIFACTS[0].artifact_id = "mutated"  # type: ignore[misc]
        with self.assertRaises(FrozenInstanceError):
            LAYOUT_COMPILER_MARKER.plugin_id = "mutated"  # type: ignore[misc]

        self.assertEqual(artifact_for_module("adpf").artifact_id, "parchment-adpf")
        self.assertEqual(artifact_for_id("parchment-recyclerview").module, "recyclerview")
        with self.assertRaisesRegex(ValueError, "Unknown release module"):
            artifact_for_module("compose")
        with self.assertRaisesRegex(ValueError, "Unknown release artifact"):
            artifact_for_id("parchment-compose")

    def test_validation_rejects_malformed_specs_and_collisions(self):
        with self.assertRaisesRegex(ValueError, "packaging"):
            ArtifactSpec(
                module="bad",
                group_id=MAVEN_GROUP_ID,
                artifact_id="parchment-bad",
                product_name="Parchment Bad",
                packaging="zip",
                primary_suffix=".zip",
                runtime_classpath="runtimeClasspath",
                javadoc_variant="javadocElements",
            )

        with self.assertRaisesRegex(ValueError, "primary_suffix"):
            ArtifactSpec(
                module="bad",
                group_id=MAVEN_GROUP_ID,
                artifact_id="parchment-bad",
                product_name="Parchment Bad",
                packaging="aar",
                primary_suffix=".jar",
                runtime_classpath="releaseRuntimeClasspath",
                javadoc_variant="releaseJavadocElements",
            )

        with self.assertRaisesRegex(ValueError, "marker"):
            ArtifactSpec(
                module="bad",
                group_id=MAVEN_GROUP_ID,
                artifact_id="parchment-bad",
                product_name="Parchment Bad",
                packaging="aar",
                primary_suffix=".aar",
                runtime_classpath="releaseRuntimeClasspath",
                javadoc_variant="releaseJavadocElements",
                marker=LAYOUT_COMPILER_MARKER,
            )

        with self.assertRaisesRegex(ValueError, "packaging"):
            PluginMarkerSpec(
                plugin_id="mobi.parchment.demo",
                group_id="mobi.parchment.demo",
                artifact_id="mobi.parchment.demo.gradle.plugin",
                descriptor="META-INF/gradle-plugins/mobi.parchment.demo.properties",
                implementation_class="mobi.parchment.demo.DemoPlugin",
                packaging="jar",
            )

        with self.assertRaisesRegex(ValueError, "at least one"):
            validate_manifest(())

        dup_module = (PUBLISHED_ARTIFACTS[0], PUBLISHED_ARTIFACTS[0])
        with self.assertRaisesRegex(ValueError, "Duplicate module"):
            validate_manifest(dup_module)

        dup_artifact = (
            PUBLISHED_ARTIFACTS[0],
            ArtifactSpec(
                module="other",
                group_id=MAVEN_GROUP_ID,
                artifact_id="parchment",
                product_name="Parchment Other",
                packaging="aar",
                primary_suffix=".aar",
                runtime_classpath="releaseRuntimeClasspath",
                javadoc_variant="releaseJavadocElements",
            ),
        )
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            validate_manifest(dup_artifact)

        dup_product = (
            PUBLISHED_ARTIFACTS[0],
            ArtifactSpec(
                module="other",
                group_id=MAVEN_GROUP_ID,
                artifact_id="parchment-other",
                product_name="Parchment",
                packaging="aar",
                primary_suffix=".aar",
                runtime_classpath="releaseRuntimeClasspath",
                javadoc_variant="releaseJavadocElements",
            ),
        )
        with self.assertRaisesRegex(ValueError, "Duplicate product"):
            validate_manifest(dup_product)

        colliding_marker = (
            PUBLISHED_ARTIFACTS[3],
            ArtifactSpec(
                module="collision",
                group_id=LAYOUT_COMPILER_MARKER.group_id,
                artifact_id=LAYOUT_COMPILER_MARKER.artifact_id,
                product_name="Parchment Collision",
                packaging="jar",
                primary_suffix=".jar",
                runtime_classpath="runtimeClasspath",
                javadoc_variant="javadocElements",
            ),
        )
        with self.assertRaisesRegex(ValueError, "Duplicate Maven coordinate"):
            validate_manifest(colliding_marker)

    def test_consumer_scripts_derive_all_metadata_from_release_manifest(self):
        self.assertEqual(check_maven_archives.PRODUCT_NAMES, product_names())
        self.assertEqual(check_maven_archives.MAVEN_GROUP_ID, MAVEN_GROUP_ID)
        plugin = default_plugin_artifact()
        self.assertEqual(check_maven_archives.LAYOUT_COMPILER_ARTIFACT_ID, plugin.artifact_id)
        self.assertEqual(check_maven_archives.LAYOUT_COMPILER_PLUGIN_ID, LAYOUT_COMPILER_MARKER.plugin_id)
        self.assertEqual(check_maven_archives.LAYOUT_COMPILER_DESCRIPTOR, LAYOUT_COMPILER_MARKER.descriptor)
        self.assertEqual(
            check_maven_archives.LAYOUT_COMPILER_IMPL_CLASS,
            LAYOUT_COMPILER_MARKER.implementation_class,
        )
        self.assertEqual(
            check_maven_archives.LAYOUT_COMPILER_MARKER_GROUP,
            LAYOUT_COMPILER_MARKER.group_id,
        )
        self.assertEqual(
            check_maven_archives.LAYOUT_COMPILER_MARKER_ARTIFACT,
            LAYOUT_COMPILER_MARKER.artifact_id,
        )

        self.assertEqual(maven_inventory.MARKER_GROUP, LAYOUT_COMPILER_MARKER.group_id)
        self.assertEqual(maven_inventory.MARKER_ARTIFACT, LAYOUT_COMPILER_MARKER.artifact_id)

        self.assertEqual(check_release_inventory.PLUGIN_DESCRIPTOR, LAYOUT_COMPILER_MARKER.descriptor)
        self.assertEqual(check_release_inventory.MARKER_GROUP, LAYOUT_COMPILER_MARKER.group_id)
        self.assertEqual(check_release_inventory.MARKER_ARTIFACT, LAYOUT_COMPILER_MARKER.artifact_id)
        self.assertEqual(
            check_release_inventory.ARTIFACTS,
            tuple(
                (
                    spec.artifact_id,
                    spec.primary_suffix,
                    (spec.marker.group_id, spec.marker.artifact_id) if spec.marker else None,
                )
                for spec in ALL_ARTIFACTS
            ),
        )

        self.assertEqual(
            pending_publications.PUBLICATIONS,
            tuple((spec.module, spec.publication_coordinates()) for spec in ALL_ARTIFACTS),
        )

        self.assertEqual(
            verify_consumer_archives.MODULES,
            tuple((spec.module, spec.artifact_id) for spec in ALL_ARTIFACTS),
        )

        stage_release = (SCRIPTS_DIR / "stage-release.sh").read_text(encoding="utf-8")
        self.assertIn("scripts/release_manifest.py", stage_release)
        self.assertNotIn("artifact_for_module()", stage_release)
        self.assertNotIn("parchment-recyclerview", stage_release)
        self.assertNotIn("parchment-adpf", stage_release)
        self.assertNotIn("parchment-layout-compiler", stage_release)

    def test_cli_outputs_match_python_helpers_and_work_under_isolated_python(self):
        script = SCRIPTS_DIR / "release_manifest.py"
        tasks = subprocess.run(
            [sys.executable, "-I", "-B", str(script), "--publish-local-tasks"],
            check=True,
            text=True,
            capture_output=True,
        ).stdout.splitlines()
        self.assertEqual(
            tasks,
            [f"{spec.build_dir}\t{spec.publish_local_task}" for spec in ALL_ARTIFACTS],
        )

        globs = subprocess.run(
            [sys.executable, "-I", "-B", str(script), "--cleanup-globs"],
            check=True,
            text=True,
            capture_output=True,
        ).stdout.splitlines()
        self.assertEqual(globs, list(stage_cleanup_globs()))
        self.assertIn("parchment-*", globs)
        self.assertIn("mobi.parchment.layout-compiler.gradle.plugin-*", globs)

        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = Path(tmp) / "m2"
            rows = subprocess.run(
                [
                    sys.executable,
                    "-I",
                    "-B",
                    str(script),
                    "--stage-rows",
                    "--repo",
                    str(repo_dir),
                    "--version",
                    "3.0.0",
                ],
                check=True,
                text=True,
                capture_output=True,
            ).stdout.splitlines()
            parsed_rows = tuple(tuple(line.split("\t")) for line in rows)
            self.assertEqual(parsed_rows, stage_rows(repo_dir, "3.0.0"))
            self.assertEqual(len(parsed_rows), 8)
            self.assertEqual(parsed_rows[-1][5], "-")
            self.assertEqual(parsed_rows[0][-1], "-")
            self.assertTrue(
                parsed_rows[3][-1].endswith(
                    "/mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/3.0.0/"
                    "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
                )
            )

    def test_ci_scripts_load_release_manifest_under_isolated_mode_without_sys_path_mutation(self):
        for script_name in (
            "check_release_inventory.py",
            "pending_publications.py",
            "maven_inventory.py",
            "check_maven_archives.py",
        ):
            with self.subTest(script=script_name):
                proc = subprocess.run(
                    [sys.executable, "-I", "-B", str(SCRIPTS_DIR / script_name), "--help"],
                    text=True,
                    capture_output=True,
                )
                self.assertEqual(proc.returncode, 0, proc.stderr)
                # Confirm isolated mode did not expose scripts/ on sys.path while loading manifest.
                check_proc = subprocess.run(
                    [
                        sys.executable,
                        "-I",
                        "-B",
                        "-c",
                        (
                            "import importlib.util, pathlib, sys\n"
                            f"p = pathlib.Path({str(SCRIPTS_DIR / script_name)!r})\n"
                            "spec = importlib.util.spec_from_file_location('tested', p)\n"
                            "mod = importlib.util.module_from_spec(spec)\n"
                            "spec.loader.exec_module(mod)\n"
                            "if str(p.parent) in sys.path:\n"
                            "    raise SystemExit(f'sys.path leaked: {sys.path}')\n"
                        ),
                    ],
                    text=True,
                    capture_output=True,
                )
                self.assertEqual(check_proc.returncode, 0, check_proc.stderr)

        # Verify decoy stdlib module in scripts dir cannot hijack -I execution.
        import shutil as _shutil

        with tempfile.TemporaryDirectory() as tmp:
            decoy_dir = Path(tmp)
            _shutil.copytree(SCRIPTS_DIR / "parchment_verify", decoy_dir / "parchment_verify")
            for name in ("release_manifest.py", "check_release_inventory.py", "pending_publications.py"):
                (decoy_dir / name).write_bytes((SCRIPTS_DIR / name).read_bytes())
            (decoy_dir / "json.py").write_text("raise RuntimeError('decoy json imported')\n", encoding="utf-8")
            (decoy_dir / "urllib.py").write_text("raise RuntimeError('decoy urllib imported')\n", encoding="utf-8")
            for name in ("check_release_inventory.py", "pending_publications.py"):
                proc = subprocess.run(
                    [sys.executable, "-I", "-B", str(decoy_dir / name), "--help"],
                    cwd=decoy_dir,
                    text=True,
                    capture_output=True,
                )
                self.assertEqual(proc.returncode, 0, proc.stderr)

        syntax = subprocess.run(
            ["bash", "-n", str(SCRIPTS_DIR / "stage-release.sh")],
            text=True,
            capture_output=True,
        )
        self.assertEqual(syntax.returncode, 0, syntax.stderr)
        self.assertIsNotNone(release_manifest.PUBLISHED_ARTIFACTS)

    def test_stage_release_fails_closed_when_version_name_is_empty(self):
        import shutil as _shutil

        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            scripts_dir = work / "scripts"
            scripts_dir.mkdir()
            _shutil.copytree(SCRIPTS_DIR / "parchment_verify", scripts_dir / "parchment_verify")
            for name in ("stage-release.sh", "gradle-with-maven-retry.sh", "release_manifest.py"):
                target = scripts_dir / name
                target.write_bytes((SCRIPTS_DIR / name).read_bytes())
                if name.endswith(".sh"):
                    target.chmod(0o755)
            (work / "gradle.properties").write_text("VERSION_NAME=\n", encoding="utf-8")
            gradlew = work / "gradlew"
            gradlew.write_text("#!/bin/sh\nexit 0\n", encoding="utf-8")
            gradlew.chmod(0o755)
            proc = subprocess.run(
                ["bash", str(scripts_dir / "stage-release.sh")],
                cwd=work,
                text=True,
                capture_output=True,
            )
            self.assertNotEqual(proc.returncode, 0)
            self.assertIn("--stage-rows requires both --repo and --version", proc.stderr)
