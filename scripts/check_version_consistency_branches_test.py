# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for check_version_consistency builds, catalog, dependabot, and CLI."""

from __future__ import annotations

import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

import check_version_consistency as cvc
from check_version_consistency import (
    _catalog_version_ref_groups,
    _format_ignore_rule,
    _parse_yaml_inline_list,
    _split_yaml_key_value,
    _strip_yaml_comment,
    _unquote_yaml_scalar,
    check_bom_build,
    check_catalog_usage,
    check_dependabot_config,
    check_sample_version,
    check_version_catalog_usage,
    extract_coordinates_calls,
    parse_dependabot_updates,
    split_named_kotlin_arg,
)


class VersionConsistencyBranchesTest(unittest.TestCase):
    def test_kotlin_arg_coordinate_bom_and_sample_branches(self) -> None:
        # Escaped quotes, nested parens, comparison operators in split_named_kotlin_arg & extract_coordinates_calls
        self.assertEqual(split_named_kotlin_arg('x == "a\\"b"'), (None, 'x == "a\\"b"'))
        self.assertEqual(split_named_kotlin_arg('key = fn("a=b", (1))'), ("key", 'fn("a=b", (1))'))
        self.assertEqual(
            extract_coordinates_calls('coordinates("a\\")b", (1 + 2), v)'),
            ['"a\\")b", (1 + 2), v'],
        )

        # Positional hardcoded group/version & BOM malformed constraint / hardcoded literal checks
        valid_bom = (
            'val g = providers.gradleProperty("GROUP").get()\n'
            'val v = providers.gradleProperty("VERSION_NAME").get()\n'
            'dependencies { constraints {\n'
            + "".join(f'    api("$g:{art}:$v")\n' for art in cvc.BOM_EXPECTED_ARTIFACTS)
            + '} }\n'
            'mavenPublishing { coordinates(g, "parchment-bom", v) }\n'
        )
        check_bom_build(valid_bom)

        for bad_bom, pattern in (
            (valid_bom.replace('coordinates(g, "parchment-bom", v)', 'coordinates("mobi.parchment", "parchment-bom", v)'), "hardcode a group"),
            (valid_bom.replace('coordinates(g, "parchment-bom", v)', 'coordinates(g, "parchment-bom", "1.0.0")'), "hardcode a version"),
            (valid_bom.replace('coordinates(g, "parchment-bom", v)', 'coordinates(groupId = "mobi.parchment", artifactId = "parchment-bom")'), "hardcode a group"),
            (valid_bom.replace('api("$g:parchment:$v")', 'api("malformed-coord")'), "malformed BOM constraint"),
            (valid_bom + 'val x = "ok"; version = "1.0"\n', "hardcode a version"),
            (valid_bom + 'group = "bad"\n', "hardcode a group"),
        ):
            with self.subTest(pattern=pattern), self.assertRaisesRegex(ValueError, pattern):
                check_bom_build(bad_bom)

        check_sample_version('    versionName = providers.gradleProperty("VERSION_NAME").get() // comment\n')
        with self.assertRaisesRegex(ValueError, "versionName"):
            check_sample_version('versionName = "1.0.0"\n')

    def test_catalog_usage_edge_branches(self) -> None:
        catalog = """
[versions]
verA = "1.0.0"

[libraries]
foo-bar = { module = "com.example:foo", version.ref = "verA" }

[bundles]
pack-one = ["foo-bar"]

[plugins]
my-plug = { id = "com.example.plug", version.ref = "verA" }
"""
        sources = {
            "app/build.gradle.kts": (
                'val x = libs.findBundle("pack-one")\n'
                'val y = libs.findVersion("unknown")\n'
                'val z = libs.findLibrary("unknown")\n'
                'val p = libs.findPlugin("my-plug")\n'
                'val q = libs.findPlugin("unknown")\n'
                'val b = libs.findBundle("unknown")\n'
                'val unusedChain = libs.versions.unknown.get()\n'
                'val unusedPlug = libs.plugins.unknown.pluginId\n'
                'val unusedBundle = libs.bundles.unknown\n'
                'val propAccess = libs.foo.bar.module\n'
                'val nonProp = libs.foo.bar.somethingElse\n'
            )
        }
        check_catalog_usage(catalog, sources)

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "gradle").mkdir()
            (root / "gradle/libs.versions.toml").write_text("[versions]\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "No Gradle build scripts"):
                check_version_catalog_usage(root)

    def test_dependabot_yaml_helpers_and_error_branches(self) -> None:
        # _strip_yaml_comment with double escapes, single quotes & doubled single quotes
        self.assertEqual(_strip_yaml_comment('key: "val \\" # inside" # trailing'), 'key: "val \\" # inside"')
        self.assertEqual(_strip_yaml_comment("key: 'it''s # inside' # trailing"), "key: 'it''s # inside'")
        self.assertEqual(_unquote_yaml_scalar("'a''b'"), "a'b")
        self.assertEqual(_unquote_yaml_scalar('"a\\"b\\\\c"'), 'a"b\\c')
        self.assertEqual(_split_yaml_key_value("no-colon"), (None, ""))

        # _parse_yaml_inline_list valid & error cases
        self.assertEqual(_parse_yaml_inline_list("[]"), [])
        self.assertEqual(_parse_yaml_inline_list('["a,\\"b", \'c\'\'d\']'), ['a,"b', "c'd"])
        for bad_list in ("not-a-list", '["a", ]', '[, "a"]'):
            with self.subTest(bad_list=bad_list), self.assertRaises(ValueError):
                _parse_yaml_inline_list(bad_list)

        # _format_ignore_rule with versions and update-types
        self.assertEqual(
            _format_ignore_rule(("dep:a", ("1.0",), ("version-update:semver-major",))),
            "dep:a versions=['1.0'] update-types=['version-update:semver-major']",
        )

        # _catalog_version_ref_groups handles non-dict entries and missing refs
        groups = _catalog_version_ref_groups(
            '[libraries]\nplain = "a:b:1"\nnoRef = { module = "x:y" }\n'
            'withRef = { group = "g", name = "n", version.ref = "v1" }\n'
            '[plugins]\nplainPlug = "id:1"\nplugRef = { id = "p.id", version.ref = "v1" }\n'
        )
        self.assertEqual(groups, {"v1": {"g:n", "p.id"}})

        # parse_dependabot_updates valid alternative field orders (directory first, update-types block & inline, extra top-level section)
        valid_yaml = (
            "version: 2\n"
            "updates:\n"
            "  - directory: '/'\n"
            "    package-ecosystem: 'gradle'\n"
            "    ignore:\n"
            "      - versions: ['1.0']\n"
            "        dependency-name: 'dep:a'\n"
            "      - update-types: ['version-update:semver-major']\n"
            "        dependency-name: 'dep:b'\n"
            "      - dependency-name: 'dep:c'\n"
            "        update-types:\n"
            "          - 'version-update:semver-minor'\n"
            "        extra-field: ignored\n"
            "registries:\n"
            "  other: value\n"
        )
        parsed = parse_dependabot_updates(valid_yaml)
        self.assertEqual(len(parsed), 1)
        self.assertEqual(len(parsed[0]["ignores"]), 3)

        # Malformed dependabot YAML error branches
        bad_yamls = (
            ("no-updates", "version: 2\n", "top-level updates"),
            ("empty-updates", "version: 2\nupdates:\n", "must not be empty"),
            ("non-seq-updates", "updates:\n  foo: bar\n", "YAML sequence"),
            ("bad-indent-updates", "updates:\n  - directory: '/'\n    package-ecosystem: gradle\n  bad: x\n", "Unexpected indentation"),
            ("inline-ignore", "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n    ignore: foo\n", "Unsupported inline ignore"),
            ("non-seq-ignore", "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n    ignore:\n      bad: x\n", "YAML sequence"),
            ("bad-indent-ignore", "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n    ignore:\n      - dependency-name: a\n      bad: x\n", "Unexpected indentation"),
            ("bad-block-list", "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n    ignore:\n      - dependency-name: a\n        versions:\n          bad: x\n", "Expected list item"),
            ("missing-dep-name", "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n    ignore:\n      - versions: ['1.0']\n", "missing dependency-name"),
            ("missing-dir", "updates:\n  - package-ecosystem: gradle\n", "both package-ecosystem and directory"),
        )
        for label, body, pattern in bad_yamls:
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, pattern):
                parse_dependabot_updates(body)

        # check_dependabot_config duplicate ignore, no gradle ecosystem, extra ignore in divergence
        no_gradle = "updates:\n  - package-ecosystem: github-actions\n    directory: '/'\n"
        with self.assertRaisesRegex(ValueError, "at least one gradle ecosystem"):
            check_dependabot_config(no_gradle)

        dup_ignore = (
            "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n    ignore:\n"
            "      - dependency-name: a\n      - dependency-name: a\n"
        )
        with self.assertRaisesRegex(ValueError, "duplicate ignore entries"):
            check_dependabot_config(dup_ignore, required_gradle_dirs=("/",))

        extra_ignore = (
            "updates:\n  - package-ecosystem: gradle\n    directory: '/'\n"
            "  - package-ecosystem: gradle\n    directory: '/lint'\n    ignore:\n"
            "      - dependency-name: extra\n        update-types: ['version-update:semver-major']\n"
        )
        with self.assertRaisesRegex(ValueError, "extra:.*update-types"):
            check_dependabot_config(extra_ignore, required_gradle_dirs=("/", "/lint"))

    def test_in_process_main_passes_on_repo_and_exits_on_bad_tag(self) -> None:
        cvc.main([])
        with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
            cvc.main(["0.0.0"])
        self.assertEqual(ctx.exception.code, 1)
