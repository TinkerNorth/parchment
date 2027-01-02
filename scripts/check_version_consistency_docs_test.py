import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from check_version_consistency import (
    check_catalog_usage,
    check_dependabot_config,
    check_dependabot_gradle_ignores,
    check_documentation,
    check_version_catalog_usage,
    check_website,
    parse_artifacts,
    parse_dependabot_updates,
    resolve_tag_commit,
)


class DocumentationVersionTest(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[1]
        self.manifest = json.loads((root / "website/versions.json").read_text(encoding="utf-8"))
        self.artifacts = parse_artifacts(
            (root / "gradle.properties").read_text(encoding="utf-8"),
            (root / "recyclerview/build.gradle.kts").read_text(encoding="utf-8"),
            (root / "adpf/build.gradle.kts").read_text(encoding="utf-8"),
        )
        stable = self.manifest["stable"]
        self.release = stable["version"], stable["published"]
        self.catalog = {
            channel: [{"source": f"https://github.com/TinkerNorth/parchment/blob/{ref}/Source.java"}]
            for channel, ref in (("next", self.manifest["next"]["commit"]), ("stable", stable["version"]))
        }

    def test_rejects_incorrect_date_and_unpublished_version(self):
        for release in (("0.0.0", self.release[1]), (self.release[0], "1999-10-04")):
            with self.subTest(release=release), self.assertRaisesRegex(ValueError, "publication date"):
                check_documentation(self.manifest, release, [self.catalog], self.artifacts)

    def test_rejects_drift_in_any_artifact_coordinate_against_gradle_sources(self):
        for field in ("group", "core", "bridge", "adpf"):
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, "coordinates"):
                manifest = {**self.manifest, "artifacts": {**self.manifest["artifacts"], field: "other"}}
                check_documentation(manifest, self.release, [self.catalog], self.artifacts)
            with self.subTest(gradle_field=field), self.assertRaisesRegex(ValueError, "coordinates"):
                drifted = {**self.artifacts, field: "other"}
                check_documentation(self.manifest, self.release, [self.catalog], drifted)

    def test_rejects_unpinned_sources_and_publishable_preview_versions(self):
        for channel, field, value in (
            ("stable", "commit", "main"),
            ("stable", "commit", "0" * 40),
            ("next", "commit", "01234567"),
            ("next", "localVersion", "3.0.0"),
            ("next", "localVersion", "2.5.0-SNAPSHOT"),
        ):
            with self.subTest(channel=channel, field=field, value=value), self.assertRaises(ValueError):
                manifest = {**self.manifest, channel: {**self.manifest[channel], field: value}}
                check_documentation(manifest, self.release, [self.catalog], self.artifacts)

    def test_requires_next_local_version_strictly_greater_than_stable_version(self):
        major, minor, patch = map(int, self.manifest["stable"]["version"].split("."))
        for rejected in (
            f"{major}.{minor}.{patch}-local",
            f"{max(0, major - 1)}.9.0-local",
            f"{major}.{minor}.{max(0, patch - 1)}-local",
        ):
            with self.subTest(rejected=rejected), self.assertRaisesRegex(ValueError, "strictly greater"):
                manifest = {**self.manifest, "next": {**self.manifest["next"], "localVersion": rejected}}
                check_documentation(manifest, self.release, [self.catalog], self.artifacts)
        for accepted in (
            f"{major}.{minor}.{patch + 1}-local",
            f"{major}.{minor + 1}.0-local",
            f"{major}.{minor + 10}.0-local",
            f"{major + 1}.0.0-local",
        ):
            with self.subTest(accepted=accepted):
                manifest = {**self.manifest, "next": {**self.manifest["next"], "localVersion": accepted}}
                check_documentation(manifest, self.release, [self.catalog], self.artifacts)

    def test_validates_git_tag_commit_match_and_mismatch(self):
        expected = self.manifest["stable"]["commit"]
        check_documentation(self.manifest, self.release, [self.catalog], self.artifacts, tag_commit=expected)
        wrong = "a" * 40 if expected != "a" * 40 else "b" * 40
        with self.assertRaisesRegex(ValueError, "Git tag"):
            check_documentation(self.manifest, self.release, [self.catalog], self.artifacts, tag_commit=wrong)

    def test_check_website_verifies_git_tag_when_present_in_checkout(self):
        env = {
            **os.environ,
            "GIT_CONFIG_GLOBAL": os.devnull,
            "GIT_AUTHOR_NAME": "Test",
            "GIT_AUTHOR_EMAIL": "test@example.com",
            "GIT_COMMITTER_NAME": "Test",
            "GIT_COMMITTER_EMAIL": "test@example.com",
        }
        stable_version = self.manifest["stable"]["version"]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.assertIsNone(resolve_tag_commit(root, stable_version))
            subprocess.run(["git", "init", "-q"], cwd=root, env=env, check=True)
            (root / "README.md").write_text("hello\n", encoding="utf-8")
            subprocess.run(["git", "add", "README.md"], cwd=root, env=env, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "init"], cwd=root, env=env, check=True)
            commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, env=env, text=True).strip()
            self.assertIsNone(resolve_tag_commit(root, stable_version))

            subprocess.run(
                ["git", "tag", "-a", stable_version, "-m", f"Release {stable_version}"],
                cwd=root,
                env=env,
                check=True,
            )
            self.assertEqual(resolve_tag_commit(root, stable_version), commit)

            subprocess.run(["git", "tag", "-d", stable_version], cwd=root, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "tag", stable_version], cwd=root, env=env, check=True)
            self.assertEqual(resolve_tag_commit(root, stable_version), commit)

            site = root / "website"
            data = site / "src/data"
            data.mkdir(parents=True)
            matching_manifest = {
                **self.manifest,
                "stable": {**self.manifest["stable"], "commit": commit},
            }
            (site / "versions.json").write_text(json.dumps(matching_manifest), encoding="utf-8")
            for name in ("api.json", "samples.json"):
                (data / name).write_text(json.dumps(self.catalog), encoding="utf-8")
            check_website(root, self.release, self.artifacts)

            wrong_commit = "f" * 40 if commit != "f" * 40 else "e" * 40
            mismatched_manifest = {
                **self.manifest,
                "stable": {**self.manifest["stable"], "commit": wrong_commit},
            }
            (site / "versions.json").write_text(json.dumps(mismatched_manifest), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Git tag"):
                check_website(root, self.release, self.artifacts)

    def test_rejects_blank_track_labels(self):
        for channel, field in (("stable", "label"), ("next", "label"), ("next", "status")):
            with self.subTest(channel=channel, field=field), self.assertRaisesRegex(ValueError, field):
                manifest = {**self.manifest, channel: {**self.manifest[channel], field: "   "}}
                check_documentation(manifest, self.release, [self.catalog], self.artifacts)

    def test_rejects_stale_member_and_sample_links_even_if_other_catalog_matches(self):
        for channel in ("next", "stable"):
            for rows in ([], [{"source": self.catalog[channel][0]["source"].replace("/blob/", "/blob/old/")}]):
                with self.subTest(channel=channel, rows=rows), self.assertRaisesRegex(ValueError, channel):
                    check_documentation(
                        self.manifest, self.release, [self.catalog, {**self.catalog, channel: rows}], self.artifacts
                    )


class VersionCatalogUsageTest(unittest.TestCase):
    catalog = """
[versions]
agp = "9.5.3"
compileSdk = "37"
ktlint = "1.5.0"
junit = "4.13.2"

[libraries]
compose-ui = { module = "androidx.compose.ui:ui" }
compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
junit = { group = "junit", name = "junit", version.ref = "junit" }

[plugins]
android-library = { id = "com.android.library", version.ref = "agp" }
"""

    valid_sources = {
        "library/build.gradle.kts": (
            "plugins { alias(libs.plugins.android.library) }\n"
            "android { compileSdk = libs.versions.compileSdk\n    .get()\n    .toInt() }\n"
            "dependencies {\n"
            "    implementation(libs.compose.ui)\n"
            "    implementation(libs.compose.ui.tooling.preview)\n"
            "    testImplementation(libs.junit)\n"
            "}\n"
        ),
        "build-logic/src/main/kotlin/Plugin.kt": 'val v = libs.findVersion("ktlint").get().requiredVersion\n',
    }

    def test_accepts_catalog_when_every_version_library_and_plugin_is_referenced(self):
        check_catalog_usage(self.catalog, self.valid_sources)

    def test_rejects_unused_plugin_entry(self):
        catalog = self.catalog + 'ktlint = { id = "org.jlleitschuh.gradle.ktlint", version.ref = "ktlint" }\n'
        with self.assertRaisesRegex(ValueError, r"\[plugins\] ktlint"):
            check_catalog_usage(catalog, self.valid_sources)

    def test_rejects_unused_library_and_its_unreferenced_version(self):
        catalog = self.catalog.replace(
            'junit = "4.13.2"',
            'junit = "4.13.2"\nunusedVer = "1.0.0"',
        ).replace(
            'junit = { group = "junit", name = "junit", version.ref = "junit" }',
            'junit = { group = "junit", name = "junit", version.ref = "junit" }\n'
            'dead-lib = { module = "com.example:dead", version.ref = "unusedVer" }',
        )
        with self.assertRaisesRegex(ValueError, r"\[versions\] unusedVer.*\[libraries\] dead-lib"):
            check_catalog_usage(catalog, self.valid_sources)

    def test_rejects_unused_version_entry(self):
        catalog = self.catalog.replace('junit = "4.13.2"', 'junit = "4.13.2"\norphan = "1.2.3"')
        with self.assertRaisesRegex(ValueError, r"\[versions\] orphan"):
            check_catalog_usage(catalog, self.valid_sources)

    def test_child_accessor_does_not_falsely_mark_prefix_library_as_used(self):
        sources = {
            **self.valid_sources,
            "library/build.gradle.kts": self.valid_sources["library/build.gradle.kts"].replace(
                "    implementation(libs.compose.ui)\n", ""
            ),
        }
        with self.assertRaisesRegex(ValueError, r"\[libraries\] compose-ui\b"):
            check_catalog_usage(self.catalog, sources)

    def test_comments_and_string_literals_do_not_mask_unused_entries(self):
        catalog = self.catalog + 'dead-plugin = { id = "com.example.dead", version.ref = "agp" }\n'
        sources = {
            **self.valid_sources,
            "library/build.gradle.kts": (
                self.valid_sources["library/build.gradle.kts"]
                + '// alias(libs.plugins.dead.plugin)\n'
                + '/* alias(libs.plugins.dead.plugin) */\n'
                + 'val note = "libs.plugins.dead.plugin"\n'
            ),
        }
        with self.assertRaisesRegex(ValueError, r"\[plugins\] dead-plugin"):
            check_catalog_usage(catalog, sources)

    def test_find_library_find_plugin_and_bundle_references_keep_entries_alive(self):
        catalog = """
[versions]
agp = "9.5.3"
libVer = "2.0.0"

[libraries]
alpha-core = { module = "com.example:alpha", version.ref = "libVer" }
beta-core = { module = "com.example:beta", version.ref = "libVer" }

[bundles]
core-pack = ["alpha-core"]

[plugins]
custom-tool = { id = "com.example.tool", version.ref = "agp" }
"""
        sources = {
            "build-logic/src/main/kotlin/TestPlugin.kt": (
                'val b = libs.findLibrary("beta-core")\n'
                'val p = libs.findPlugin("custom-tool")\n'
            ),
            "app/build.gradle.kts": "dependencies { implementation(libs.bundles.core.pack) }\n",
        }
        check_catalog_usage(catalog, sources)

    def test_directory_check_ignores_work_and_build_directories(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "gradle").mkdir()
            (root / "work").mkdir()
            (root / "build").mkdir()
            (root / "gradle/libs.versions.toml").write_text(
                '[versions]\njunit = "4.13.2"\n\n'
                '[libraries]\njunit = { module = "junit:junit", version.ref = "junit" }\n'
                'unused-lib = { module = "com.example:unused" }\n',
                encoding="utf-8",
            )
            (root / "build.gradle.kts").write_text("dependencies { testImplementation(libs.junit) }\n", encoding="utf-8")
            (root / "work/decoy.gradle.kts").write_text("dependencies { implementation(libs.unused.lib) }\n", encoding="utf-8")
            (root / "build/decoy.gradle.kts").write_text("dependencies { implementation(libs.unused.lib) }\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, r"\[libraries\] unused-lib"):
                check_version_catalog_usage(root)


class DependabotGradleIgnoreSyncTest(unittest.TestCase):
    shared_ignore = (
        '    ignore:\n'
        '      - dependency-name: "org.jetbrains.kotlin.plugin.compose"\n'
        '        versions: ["2.5.0"]\n'
        '      - dependency-name: "org.jetbrains.kotlin.jvm"\n'
        '        versions: ["2.5.0"]\n'
        '      - dependency-name: "org.jetbrains.kotlin:kotlin-gradle-plugin"\n'
        '        versions: ["2.5.0"]\n'
        '      - dependency-name: "org.jetbrains.kotlin:kotlin-stdlib"\n'
        '        versions: [">= 2.3.0"]\n'
        '      - dependency-name: "com.github.bumptech.glide:glide"\n'
        '        versions: [">= 5.0.8"]\n'
    )

    sample_catalog = """
[versions]
kotlin = "2.4.21"
coroutinesStdlib = "2.2.21"
glide = "5.0.7"

[libraries]
kotlin-gradle-plugin = { module = "org.jetbrains.kotlin:kotlin-gradle-plugin", version.ref = "kotlin" }
coroutines-stdlib = { module = "org.jetbrains.kotlin:kotlin-stdlib", version.ref = "coroutinesStdlib" }
glide = { group = "com.github.bumptech.glide", name = "glide", version.ref = "glide" }

[plugins]
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
compose-compiler = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
"""

    def _dependabot(self, ignore_by_dir):
        lines = ["version: 2", "updates:"]
        for directory, ignore_block in ignore_by_dir.items():
            lines.append('  - package-ecosystem: "gradle"')
            lines.append(f'    directory: "{directory}"')
            lines.append("    schedule:")
            lines.append('      interval: "weekly"')
            if ignore_block:
                lines.append(ignore_block.rstrip("\n"))
        lines.append('  - package-ecosystem: "github-actions"')
        lines.append('    directory: "/"')
        lines.append("    schedule:")
        lines.append('      interval: "weekly"')
        return "\n".join(lines) + "\n"

    def test_accepts_identical_ignore_pins_across_all_four_gradle_ecosystems(self):
        yaml_text = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": self.shared_ignore,
                "/layout-compiler": self.shared_ignore,
                "/lint": self.shared_ignore,
            }
        )
        check_dependabot_config(yaml_text, self.sample_catalog)

    def test_accepts_block_style_versions_lists_as_equivalent_to_inline_lists(self):
        block_ignore = self.shared_ignore.replace(
            'versions: [">= 5.0.8"]',
            'versions:\n          - ">= 5.0.8"',
        )
        yaml_text = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": block_ignore,
                "/layout-compiler": self.shared_ignore,
                "/lint": self.shared_ignore,
            }
        )
        check_dependabot_config(yaml_text, self.sample_catalog)

    def test_rejects_missing_ignore_block_on_lint_or_any_gradle_directory(self):
        yaml_text = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": self.shared_ignore,
                "/layout-compiler": self.shared_ignore,
                "/lint": "",
            }
        )
        with self.assertRaisesRegex(ValueError, r"/lint.*missing"):
            check_dependabot_config(yaml_text, self.sample_catalog)

    def test_rejects_version_constraint_divergence_between_gradle_ecosystems(self):
        drifted = self.shared_ignore.replace('versions: ["2.5.0"]', 'versions: [">= 2.5.0"]', 1)
        yaml_text = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": drifted,
                "/layout-compiler": self.shared_ignore,
                "/lint": self.shared_ignore,
            }
        )
        with self.assertRaisesRegex(ValueError, r"/examples/compose"):
            check_dependabot_config(yaml_text, self.sample_catalog)

    def test_rejects_missing_sibling_coordinate_sharing_version_ref_in_catalog(self):
        catalog_with_extra_kotlin = self.sample_catalog.replace(
            'kotlin-gradle-plugin = { module = "org.jetbrains.kotlin:kotlin-gradle-plugin", version.ref = "kotlin" }',
            'kotlin-gradle-plugin = { module = "org.jetbrains.kotlin:kotlin-gradle-plugin", version.ref = "kotlin" }\n'
            'compose-compiler-gradle-plugin = { module = "org.jetbrains.kotlin:compose-compiler-gradle-plugin", version.ref = "kotlin" }',
        )
        yaml_text = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": self.shared_ignore,
                "/layout-compiler": self.shared_ignore,
                "/lint": self.shared_ignore,
            }
        )
        with self.assertRaisesRegex(ValueError, r"compose-compiler-gradle-plugin.*identical ignore pins"):
            check_dependabot_config(yaml_text, catalog_with_extra_kotlin)

    def test_rejects_missing_required_gradle_ecosystem_and_duplicate_directory(self):
        missing_lint = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": self.shared_ignore,
                "/layout-compiler": self.shared_ignore,
            }
        )
        with self.assertRaisesRegex(ValueError, r"missing required gradle ecosystems: /lint"):
            check_dependabot_config(missing_lint, self.sample_catalog)

        dup = self._dependabot(
            {
                "/": self.shared_ignore,
                "/examples/compose": self.shared_ignore,
                "/layout-compiler": self.shared_ignore,
                "/lint": self.shared_ignore,
            }
        ) + '  - package-ecosystem: "gradle"\n    directory: "/lint"\n'
        with self.assertRaisesRegex(ValueError, r"duplicate gradle directory '/lint'"):
            check_dependabot_config(dup, self.sample_catalog)

    def test_parses_real_repository_dependabot_file(self):
        root = Path(__file__).resolve().parents[1]
        updates = parse_dependabot_updates((root / ".github/dependabot.yml").read_text(encoding="utf-8"))
        gradle_dirs = {entry["directory"] for entry in updates if entry["package_ecosystem"] == "gradle"}
        self.assertEqual(gradle_dirs, {"/", "/examples/compose", "/layout-compiler", "/lint"})
        check_dependabot_gradle_ignores(root)
