# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for parchment_verify.manifest validators, lookups, and CLI."""

from __future__ import annotations

import dataclasses
import io
import tempfile
import unittest
from unittest.mock import patch

from parchment_verify import manifest


class ManifestBranchesTest(unittest.TestCase):
    def test_validation_lookups_and_duplicate_guards(self) -> None:
        with self.assertRaisesRegex(ValueError, "at least one ArtifactSpec"):
            manifest.validate_manifest(())

        lib = manifest.artifact_for_module("library")
        rv = manifest.artifact_for_module("recyclerview")
        plugin = manifest.default_plugin_artifact()
        self.assertEqual(manifest.artifact_for_id(lib.artifact_id), lib)
        self.assertEqual(manifest.all_artifact_for_module("bom").packaging, "pom")
        self.assertEqual(manifest.all_artifact_for_id("parchment-bom").module, "bom")

        for fn, arg in (
            (manifest.artifact_for_module, "unknown"),
            (manifest.artifact_for_id, "unknown"),
            (manifest.all_artifact_for_module, "unknown"),
            (manifest.all_artifact_for_id, "unknown"),
        ):
            with self.subTest(fn=fn.__name__), self.assertRaises(ValueError):
                fn(arg)

        # Duplicate validation branches
        dup_mod = dataclasses.replace(rv, module=lib.module)
        with self.assertRaisesRegex(ValueError, "Duplicate module"):
            manifest.validate_manifest((lib, dup_mod))

        dup_id = dataclasses.replace(rv, artifact_id=lib.artifact_id)
        with self.assertRaisesRegex(ValueError, "Duplicate artifact_id"):
            manifest.validate_manifest((lib, dup_id))

        dup_prod = dataclasses.replace(rv, product_name=lib.product_name)
        with self.assertRaisesRegex(ValueError, "Duplicate product_name"):
            manifest.validate_manifest((lib, dup_prod))

        dup_task = dataclasses.replace(rv, build_dir=lib.build_dir, project_name=lib.module)
        with self.assertRaisesRegex(ValueError, "Duplicate Gradle publication project"):
            manifest.validate_manifest((lib, dup_task))

        dup_plugin = dataclasses.replace(
            rv,
            packaging="jar",
            primary_suffix=".jar",
            marker=plugin.marker,
        )
        with self.assertRaisesRegex(ValueError, "Duplicate plugin_id"):
            manifest.validate_manifest((plugin, dup_plugin))

        # Packaging rules, module/product names, cleanup globs, publish tasks
        self.assertIn(".aar", manifest.packaging_rules_by_suffix())
        self.assertIn("library", manifest.module_names())
        self.assertIn("library", manifest.product_names())
        self.assertTrue(manifest.local_publish_tasks_by_build())
        self.assertTrue(manifest.stage_cleanup_globs())

    def test_in_process_main_cli_modes(self) -> None:
        out_tasks = io.StringIO()
        with patch("sys.stdout", out_tasks):
            self.assertEqual(manifest.main(["--publish-local-tasks"]), 0)
        self.assertIn(":library:publishToMavenLocal", out_tasks.getvalue())

        out_globs = io.StringIO()
        with patch("sys.stdout", out_globs):
            self.assertEqual(manifest.main(["--cleanup-globs"]), 0)
        self.assertIn("parchment-*", out_globs.getvalue())

        with tempfile.TemporaryDirectory() as tmp:
            out_rows = io.StringIO()
            with patch("sys.stdout", out_rows):
                self.assertEqual(manifest.main(["--stage-rows", "--repo", tmp, "--version", "3.2.0"]), 0)
            self.assertEqual(len(out_rows.getvalue().splitlines()), len(manifest.ALL_ARTIFACTS))

        with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
            manifest.main(["--stage-rows"])
        self.assertEqual(ctx.exception.code, 2)
