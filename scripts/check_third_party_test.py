# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Offline lockfile and license inventory checks."""

from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

import check_third_party as audit


class ThirdPartyTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.save("gradle/libs.versions.toml", """
[versions]
tools = "2"
[libraries]
plugin = { group = "org.tools", name = "plugin", version.ref = "tools" }
managed = { module = "org.ui:managed" }
library = { module = "mobi.parchment:parchment" }
""")
        self.save("docs/third-party/gradle-licenses.toml", """
"MIT" = ["org.tools:plugin:2"]
"Apache-2.0" = ["org.ui:managed:1", "org.ui:managed:3"]
""")
        self.save("settings-gradle.lockfile", "# Comment\nempty=incomingCatalogForLibs0\n")
        self.save("nested/app/gradle.lockfile", "org.ui:managed:1=debugRuntimeClasspath\nempty=\n")
        self.save("nested/test/gradle.lockfile", "org.ui:managed:3=debugUnitTestRuntimeClasspath\n")
        self.save("nested/build/fake/gradle.lockfile", "ignore:this:1=compileClasspath\n")
        self.packages = {
            "": {"dependencies": {"sharp": "1"}},
            "node_modules/sharp": {"version": "1", "license": "Apache-2.0"},
            "node_modules/sharp/node_modules/@img/lib": {
                "version": "2", "license": "Apache-2.0 AND LGPL-3.0-or-later", "optional": True,
            },
        }
        self.save("website/package.json", json.dumps(self.packages[""]))
        self.save_npm()

    def save(self, path, text):
        target = self.root / path
        target.parent.mkdir(exist_ok=True, parents=True)
        target.write_text(text, encoding="utf-8")

    def save_npm(self):
        self.save("website/package-lock.json", json.dumps({"packages": self.packages}))

    def test_catalog_only_and_multiple_resolutions_keep_their_scopes(self):
        output = audit.render(self.root)
        for expected in (
            "settings-gradle.lockfile", "incomingCatalogForLibs0",
            "org.ui:managed:1", "org.ui:managed:3", "org.tools:plugin:2",
            "nested/app", "nested/test", "@img/lib", "Apache-2.0 AND LGPL-3.0-or-later",
        ):
            self.assertIn(expected, output)
        self.assertNotIn("ignore:this", output)
        self.assertNotIn("mobi.parchment:parchment", output)

    def test_new_version_requires_its_own_review(self):
        self.save("nested/test/gradle.lockfile", "org.ui:managed:4=debugUnitTestRuntimeClasspath\n")
        with self.assertRaisesRegex(ValueError, "org.ui:managed:4"):
            audit.render(self.root)

    def test_removed_dependency_and_duplicate_reviews_are_rejected(self):
        self.save("nested/test/gradle.lockfile", "empty=debugUnitTestRuntimeClasspath\n")
        with self.assertRaisesRegex(ValueError, "org.ui:managed:3"):
            audit.render(self.root)
        self.save("docs/third-party/gradle-licenses.toml", """
"MIT" = ["org.ui:managed:1"]
"BSD-3-Clause" = ["org.ui:managed:1"]
""")
        with self.assertRaisesRegex(ValueError, "duplicate"):
            audit.render(self.root)

    def test_missing_npm_license_and_malformed_gradle_rows_are_rejected(self):
        del self.packages["node_modules/sharp"]["license"]
        self.save_npm()
        with self.assertRaisesRegex(ValueError, "sharp"):
            audit.render(self.root)
        self.save("nested/test/gradle.lockfile", "org.ui:managed:3\n")
        with self.assertRaisesRegex(ValueError, "gradle.lockfile"):
            audit.render(self.root)

    def test_manifest_and_locked_direct_dependencies_must_match(self):
        self.save("website/package.json", '{"dependencies": {"sharp": "3"}}')
        with self.assertRaisesRegex(ValueError, "package.json"):
            audit.render(self.root)
        self.save("website/package.json", json.dumps(self.packages[""]))
        del self.packages["node_modules/sharp"]
        self.save_npm()
        with self.assertRaisesRegex(ValueError, "sharp"):
            audit.render(self.root)

    def test_check_is_read_only_and_detects_stale_license(self):
        audit.check(self.root, write=True)
        audit.check(self.root, write=False)
        self.packages["node_modules/sharp"]["license"] = "MIT"
        self.save_npm()
        for _ in range(2):
            with self.assertRaisesRegex(ValueError, "stale"):
                audit.check(self.root, write=False)
        audit.check(self.root, write=True)
        audit.check(self.root, write=False)


if __name__ == "__main__":
    unittest.main()
