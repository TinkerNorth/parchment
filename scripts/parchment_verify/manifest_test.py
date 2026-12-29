# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for parchment_verify.manifest BOM and companion extensions."""

from __future__ import annotations

import unittest

from parchment_verify.manifest import (
    ALL_ARTIFACTS,
    BOM_ARTIFACT,
    BOM_CONSTRAINT_ARTIFACTS,
    COMPANION_ARTIFACTS,
    MAVEN_GROUP_ID,
    PUBLISHED_ARTIFACTS,
    ArtifactSpec,
    all_artifact_for_id,
    all_artifact_for_module,
)


class ManifestExtensionsTest(unittest.TestCase):
    def test_bom_artifact_uses_pom_packaging_and_derives_constraints_from_published(self) -> None:
        self.assertEqual(BOM_ARTIFACT.module, "bom")
        self.assertEqual(BOM_ARTIFACT.artifact_id, "parchment-bom")
        self.assertEqual(BOM_ARTIFACT.packaging, "pom")
        self.assertEqual(BOM_ARTIFACT.primary_suffix, ".pom")
        self.assertEqual(BOM_ARTIFACT.all_suffixes, (".pom", ".module"))
        self.assertEqual(BOM_ARTIFACT.purl("3.1.0"), "pkg:maven/mobi.parchment/parchment-bom@3.1.0?type=pom")
        self.assertFalse(BOM_ARTIFACT.published)
        self.assertEqual(
            BOM_CONSTRAINT_ARTIFACTS,
            ("parchment", "parchment-recyclerview", "parchment-adpf", "parchment-layout-compiler"),
        )
        self.assertEqual(BOM_CONSTRAINT_ARTIFACTS, tuple(spec.artifact_id for spec in PUBLISHED_ARTIFACTS))

    def test_companion_and_all_artifact_lookups(self) -> None:
        self.assertEqual(
            {spec.module for spec in COMPANION_ARTIFACTS},
            {"compose", "compose-native", "coroutines", "bom"},
        )
        self.assertEqual(len(ALL_ARTIFACTS), len(PUBLISHED_ARTIFACTS) + len(COMPANION_ARTIFACTS))
        self.assertEqual(all_artifact_for_module("bom"), BOM_ARTIFACT)
        self.assertEqual(all_artifact_for_id("parchment-compose-native").module, "compose-native")
        with self.assertRaisesRegex(ValueError, "Unknown Parchment module"):
            all_artifact_for_module("nonexistent")
        with self.assertRaisesRegex(ValueError, "Unknown Parchment artifact"):
            all_artifact_for_id("parchment-nonexistent")

    def test_pom_packaging_rejects_mismatched_suffix_or_plugin_marker(self) -> None:
        with self.assertRaisesRegex(ValueError, "primary_suffix"):
            ArtifactSpec(
                module="bad-bom",
                group_id=MAVEN_GROUP_ID,
                artifact_id="parchment-bad-bom",
                product_name="Bad BOM",
                packaging="pom",
                primary_suffix=".jar",
                companion_suffixes=(".module",),
            )


if __name__ == "__main__":
    unittest.main()
