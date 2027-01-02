import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from check_version_consistency import (
    check_bom_build,
    check_catalog_usage,
    check_dependabot_config,
    check_dependabot_gradle_ignores,
    check_documentation,
    check_layout_compiler_build,
    check_lint_build,
    check_version_catalog_usage,
    check_versions,
    check_website,
    parse_artifacts,
    parse_dependabot_updates,
    resolve_tag_commit,
)


class VersionConsistencyTest(unittest.TestCase):
    properties = "GROUP=mobi.parchment\nVERSION_NAME=2.3.0\nPOM_ARTIFACT_ID=parchment\n"
    recyclerview_build = 'mavenPublishing {\n    coordinates(artifactId = "parchment-recyclerview")\n}\n'
    adpf_build = 'mavenPublishing {\n    coordinates(artifactId = "parchment-adpf")\n}\n'
    layout_compiler_build = (
        'val rootProps = Properties().apply {\n'
        '    providers.fileContents(layout.projectDirectory.file("../gradle.properties")).asText.get().reader().use(::load)\n'
        '}\n'
        'fun releaseProperty(key: String): String =\n'
        '    providers.gradleProperty(key).orNull ?: requireNotNull(rootProps.getProperty(key))\n'
        'val groupId = releaseProperty("GROUP")\n'
        'val versionName = releaseProperty("VERSION_NAME")\n'
        'group = groupId\n'
        'version = versionName\n'
        'base.archivesName.set("parchment-layout-compiler")\n'
        'gradlePlugin {\n'
        '    plugins {\n'
        '        register("parchmentLayoutCompiler") {\n'
        '            id = "mobi.parchment.layout-compiler"\n'
        '            implementationClass = "mobi.parchment.layoutcompiler.ParchmentLayoutCompilerPlugin"\n'
        '        }\n'
        '    }\n'
        '}\n'
        'mavenPublishing {\n'
        '    coordinates(groupId = groupId, artifactId = "parchment-layout-compiler", version = versionName)\n'
        '}\n'
    )
    candidate = "## [2.3.0] - In preparation\n## [2.2.0] - 2026-09-17\n"
    released = "## [2.3.0] - 2026-12-01\n## [2.2.0] - 2026-09-17\n"

    def snippets(self, direct, catalog, bridge_direct=None, bridge_catalog=None, prose_version=None):
        bridge_direct = direct if bridge_direct is None else bridge_direct
        bridge_catalog = catalog if bridge_catalog is None else bridge_catalog
        prose_version = direct if prose_version is None else prose_version
        return (
            f"The documentation opens on the published {prose_version} release.\n"
            f'implementation("mobi.parchment:parchment:{direct}")\n'
            f'implementation("mobi.parchment:parchment-recyclerview:{bridge_direct}")\n'
            f'parchment = {{ group = "mobi.parchment", name = "parchment", version = "{catalog}" }}\n'
            f'parchment-recyclerview = {{ group = "mobi.parchment", name = "parchment-recyclerview", version = "{bridge_catalog}" }}\n'
        )

    def bridge_readme(self, version):
        return f'implementation("mobi.parchment:parchment-recyclerview:{version}")\n'

    def adpf_readme(self, version):
        return f'implementation("mobi.parchment:parchment-adpf:{version}")\n'

    def layout_compiler_readme(self, version):
        return f'id("mobi.parchment.layout-compiler") version "{version}"\n'

    def test_candidate_build_and_published_install_can_have_different_versions(self):
        readme = self.snippets("2.2.0", "2.2.0")
        published, release_date, artifacts = check_versions(
            self.properties,
            self.candidate,
            readme,
            self.recyclerview_build,
            self.bridge_readme("2.2.0"),
            self.adpf_build,
            "2.3.0",
            adpf_readme=self.adpf_readme("2.2.0"),
            layout_compiler_readme=self.layout_compiler_readme("2.2.0"),
        )
        self.assertEqual((published, release_date), ("2.2.0", "2026-09-17"))
        self.assertEqual(
            artifacts,
            {
                "group": "mobi.parchment",
                "core": "parchment",
                "bridge": "parchment-recyclerview",
                "adpf": "parchment-adpf",
            },
        )

    def test_dated_release_supplies_both_install_versions(self):
        readme = self.snippets("2.3.0", "2.3.0")
        published, release_date, _ = check_versions(
            self.properties,
            self.released,
            readme,
            self.recyclerview_build,
            self.bridge_readme("2.3.0"),
            self.adpf_build,
            adpf_readme=self.adpf_readme("2.3.0"),
            layout_compiler_readme=self.layout_compiler_readme("2.3.0"),
        )
        self.assertEqual((published, release_date), ("2.3.0", "2026-12-01"))

    def test_unreleased_notes_may_precede_the_latest_version(self):
        log = "## [Unreleased]\n" + self.released
        check_versions(
            self.properties,
            log,
            self.snippets("2.3.0", "2.3.0"),
            self.recyclerview_build,
            self.bridge_readme("2.3.0"),
            self.adpf_build,
            adpf_readme=self.adpf_readme("2.3.0"),
            layout_compiler_readme=self.layout_compiler_readme("2.3.0"),
        )

    def test_rejects_a_tag_other_than_the_build_version(self):
        with self.assertRaisesRegex(ValueError, "tag"):
            check_versions(
                self.properties,
                self.candidate,
                self.snippets("2.2.0", "2.2.0"),
                self.recyclerview_build,
                self.bridge_readme("2.2.0"),
                self.adpf_build,
                "2.2.0",
            )

    def test_each_install_example_must_point_at_the_published_version(self):
        cases = [
            ("2.3.0", "2.2.0", "2.2.0", "2.2.0", "2.2.0"),
            ("2.2.0", "2.3.0", "2.2.0", "2.2.0", "2.2.0"),
            ("2.2.0", "2.2.0", "2.3.0", "2.2.0", "2.2.0"),
            ("2.2.0", "2.2.0", "2.2.0", "2.3.0", "2.2.0"),
            ("2.2.0", "2.2.0", "2.2.0", "2.2.0", "2.3.0"),
        ]
        for versions in cases:
            with self.subTest(versions=versions), self.assertRaisesRegex(ValueError, "README"):
                check_versions(
                    self.properties,
                    self.candidate,
                    self.snippets(*versions),
                    self.recyclerview_build,
                    self.bridge_readme("2.2.0"),
                    self.adpf_build,
                )

    def test_rejects_stale_or_missing_published_release_prose_in_readme(self):
        stale = self.snippets("2.2.0", "2.2.0", prose_version="2.1.0")
        with self.assertRaisesRegex(ValueError, "published 2.2.0 release"):
            check_versions(
                self.properties,
                self.candidate,
                stale,
                self.recyclerview_build,
                self.bridge_readme("2.2.0"),
                self.adpf_build,
            )
        missing = "\n".join(self.snippets("2.2.0", "2.2.0").splitlines()[1:])
        with self.assertRaisesRegex(ValueError, "published 2.2.0 release"):
            check_versions(
                self.properties,
                self.candidate,
                missing,
                self.recyclerview_build,
                self.bridge_readme("2.2.0"),
                self.adpf_build,
            )

    def test_rejects_mismatched_or_missing_bridge_readme_coordinate(self):
        for bridge_doc in ("", self.bridge_readme("2.3.0"), self.bridge_readme("2.2.0") + self.bridge_readme("2.2.0")):
            with self.subTest(bridge_doc=bridge_doc), self.assertRaisesRegex(ValueError, "recyclerview/README.md"):
                check_versions(
                    self.properties,
                    self.candidate,
                    self.snippets("2.2.0", "2.2.0"),
                    self.recyclerview_build,
                    bridge_doc,
                    self.adpf_build,
                )

    def test_rejects_mismatched_or_missing_adpf_and_layout_compiler_readme_coordinates(self):
        for adpf_doc in ("", self.adpf_readme("2.3.0"), self.adpf_readme("2.2.0") + self.adpf_readme("2.2.0")):
            with self.subTest(adpf_doc=adpf_doc), self.assertRaisesRegex(ValueError, "adpf/README.md"):
                check_versions(
                    self.properties,
                    self.candidate,
                    self.snippets("2.2.0", "2.2.0"),
                    self.recyclerview_build,
                    self.bridge_readme("2.2.0"),
                    self.adpf_build,
                    adpf_readme=adpf_doc,
                )
        for compiler_doc in (
            "",
            self.layout_compiler_readme("2.3.0"),
            self.layout_compiler_readme("2.2.0") + self.layout_compiler_readme("2.2.0"),
            self.layout_compiler_readme("2.2.0") + "\nOld: mobi.parchment:parchment-layout-compiler:2.1.0\n",
            self.layout_compiler_readme("2.2.0")
            + "\nOld: mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin:2.1.0\n",
        ):
            with self.subTest(compiler_doc=compiler_doc), self.assertRaisesRegex(
                ValueError, "layout-compiler/README.md"
            ):
                check_versions(
                    self.properties,
                    self.candidate,
                    self.snippets("2.2.0", "2.2.0"),
                    self.recyclerview_build,
                    self.bridge_readme("2.2.0"),
                    self.adpf_build,
                    layout_compiler_readme=compiler_doc,
                )

    def test_prose_coordinate_punctuation_is_trimmed_while_stale_prose_versions_fail(self):
        check_versions(
            self.properties,
            self.candidate,
            self.snippets("2.2.0", "2.2.0") + "\n(see mobi.parchment:parchment-recyclerview:2.2.0).\n",
            self.recyclerview_build,
            self.bridge_readme("2.2.0") + "\nUse mobi.parchment:parchment:2.2.0.\n",
            self.adpf_build,
            adpf_readme=self.adpf_readme("2.2.0") + "\nUse mobi.parchment:parchment:2.2.0.\n",
            layout_compiler_readme=(
                self.layout_compiler_readme("2.2.0")
                + "\nMarker: mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin:2.2.0.\n"
            ),
        )
        with self.assertRaisesRegex(ValueError, "README"):
            check_versions(
                self.properties,
                self.candidate,
                self.snippets("2.2.0", "2.2.0") + "\n(see mobi.parchment:parchment-recyclerview:2.1.0).\n",
                self.recyclerview_build,
                self.bridge_readme("2.2.0"),
                self.adpf_build,
            )
        with self.assertRaisesRegex(ValueError, "recyclerview/README.md"):
            check_versions(
                self.properties,
                self.candidate,
                self.snippets("2.2.0", "2.2.0"),
                self.recyclerview_build,
                self.bridge_readme("2.2.0") + "\nOld: mobi.parchment:parchment:2.1.0.\n",
                self.adpf_build,
            )
        with self.assertRaisesRegex(ValueError, "adpf/README.md"):
            check_versions(
                self.properties,
                self.candidate,
                self.snippets("2.2.0", "2.2.0"),
                self.recyclerview_build,
                self.bridge_readme("2.2.0"),
                self.adpf_build,
                adpf_readme=self.adpf_readme("2.2.0") + "\nOld: mobi.parchment:parchment:2.1.0.\n",
            )

    def test_missing_install_examples_are_detected(self):
        lines = self.snippets("2.2.0", "2.2.0").splitlines()
        for omitted in range(len(lines)):
            partial = "\n".join(line for idx, line in enumerate(lines) if idx != omitted)
            with self.subTest(omitted=lines[omitted]), self.assertRaisesRegex(ValueError, "README"):
                check_versions(
                    self.properties,
                    self.candidate,
                    partial,
                    self.recyclerview_build,
                    self.bridge_readme("2.2.0"),
                    self.adpf_build,
                )

    def test_requires_one_valid_build_version_and_a_matching_top_entry(self):
        base = "GROUP=mobi.parchment\nPOM_ARTIFACT_ID=parchment\n"
        for properties in [
            base,
            base + "VERSION_NAME=broken\n",
            base + "VERSION_NAME=2.4.0\n",
            base + "VERSION_NAME=2.3.0\nVERSION_NAME=3.0.0\n",
        ]:
            with self.subTest(properties=properties), self.assertRaises(ValueError):
                check_versions(
                    properties,
                    self.candidate,
                    self.snippets("2.2.0", "2.2.0"),
                    self.recyclerview_build,
                    self.bridge_readme("2.2.0"),
                    self.adpf_build,
                )

    def test_parse_artifacts_derives_coordinates_dynamically_from_gradle_files(self):
        build_script = (
            '// coordinates(artifactId = "ignored-line")\n'
            '/* coordinates(artifactId = "ignored-block") /* nested coordinates(artifactId = "ignored-nested") */ */\n'
            'val scm = "https://github.com/TinkerNorth/parchment"; '
            'coordinates(groupId = providers.gradleProperty("GROUP").get(), artifactId = "scroll-bridge")\n'
        )
        adpf_script = (
            '// coordinates(artifactId = "ignored-adpf")\n'
            'coordinates(artifactId = "scroll-adpf")\n'
        )
        artifacts = parse_artifacts(
            "GROUP=com.example.ui\nPOM_ARTIFACT_ID=scroll-core\nVERSION_NAME=1.0.0\n",
            build_script,
            adpf_script,
        )
        self.assertEqual(
            artifacts,
            {"group": "com.example.ui", "core": "scroll-core", "bridge": "scroll-bridge", "adpf": "scroll-adpf"},
        )
        for bad_props in ("POM_ARTIFACT_ID=parchment\n", "GROUP=mobi.parchment\n"):
            with self.subTest(bad_props=bad_props), self.assertRaises(ValueError):
                parse_artifacts(bad_props, self.recyclerview_build, self.adpf_build)
        for bad_build in ("", 'coordinates(artifactId = "a")\ncoordinates(artifactId = "b")\n'):
            with self.subTest(bad_build=bad_build), self.assertRaises(ValueError):
                parse_artifacts(self.properties, bad_build, self.adpf_build)
            with self.subTest(bad_adpf_build=bad_build), self.assertRaises(ValueError):
                parse_artifacts(self.properties, self.recyclerview_build, bad_build)

    def test_candidate_needs_a_published_predecessor(self):
        with self.assertRaisesRegex(ValueError, "published"):
            check_versions(
                self.properties,
                "## [2.3.0] - In preparation",
                "",
                self.recyclerview_build,
                "",
                self.adpf_build,
            )

    def test_rejects_malformed_or_out_of_order_changelog_entries(self):
        for log in [
            "",
            self.candidate.replace("2.2.0", "2.4.0"),
            self.candidate.replace("2026-09-17", "In preparation"),
            self.candidate.replace("In preparation", "unknown"),
            self.candidate.replace("2.2.0", "2.3.0"),
            self.released + "## [Unreleased]",
        ]:
            with self.subTest(log=log), self.assertRaises(ValueError):
                check_versions(
                    self.properties,
                    log,
                    self.snippets("2.2.0", "2.2.0"),
                    self.recyclerview_build,
                    self.bridge_readme("2.2.0"),
                    self.adpf_build,
                )

    def test_impossible_release_dates_cannot_mark_a_version_as_published(self):
        for invalid in ("2026-99-99", "2026-02-29"):
            with self.subTest(date=invalid), self.assertRaisesRegex(ValueError, "date"):
                check_versions(
                    self.properties,
                    self.released.replace("2026-12-01", invalid),
                    self.snippets("2.3.0", "2.3.0"),
                    self.recyclerview_build,
                    self.bridge_readme("2.3.0"),
                    self.adpf_build,
                )

    def test_real_leap_day_can_mark_a_published_version(self):
        check_versions(
            self.properties,
            self.released.replace("2026-12-01", "2028-02-29"),
            self.snippets("2.3.0", "2.3.0"),
            self.recyclerview_build,
            self.bridge_readme("2.3.0"),
            self.adpf_build,
        )

    def test_cli_refuses_a_sample_with_a_missing_or_independent_version(self):
        source = Path(__file__).with_name("check_version_consistency.py")
        binding = 'versionName = providers.gradleProperty("VERSION_NAME").get()'
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for subdir in ("scripts", "sample", "recyclerview", "adpf", "layout-compiler"):
                (root / subdir).mkdir()
            script = root / "scripts/check_version_consistency.py"
            shutil.copyfile(source, script)
            shutil.copytree(source.with_name("parchment_verify"), root / "scripts/parchment_verify")
            (root / "gradle.properties").write_text(self.properties, encoding="utf-8")
            (root / "CHANGELOG.md").write_text(self.candidate, encoding="utf-8")
            (root / "README.md").write_text(self.snippets("2.2.0", "2.2.0"), encoding="utf-8")
            (root / "recyclerview/build.gradle.kts").write_text(self.recyclerview_build, encoding="utf-8")
            (root / "recyclerview/README.md").write_text(self.bridge_readme("2.2.0"), encoding="utf-8")
            (root / "adpf/build.gradle.kts").write_text(self.adpf_build, encoding="utf-8")
            (root / "adpf/README.md").write_text(self.adpf_readme("2.2.0"), encoding="utf-8")
            (root / "layout-compiler/README.md").write_text(self.layout_compiler_readme("2.2.0"), encoding="utf-8")
            for sample in (
                "",
                'versionName = "2.3.0"',
                'versionName = "2.0.0-SNAPSHOT"',
                binding + '\nversionName = "2.0.0-SNAPSHOT"',
            ):
                with self.subTest(sample=sample):
                    (root / "sample/build.gradle.kts").write_text(sample, encoding="utf-8")
                    result = subprocess.run(
                        [sys.executable, str(script), "2.3.0"],
                        capture_output=True,
                        text=True,
                        check=False,
                    )
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn("sample", result.stderr)

    def test_layout_compiler_build_requires_shared_root_properties_and_exact_coordinates(self):
        check_layout_compiler_build(self.layout_compiler_build)
        # Direct inline releaseProperty(...) and comments with decoy literals also pass.
        check_layout_compiler_build(
            '// version = "9.9.9"\n'
            'val p = layout.projectDirectory.file("../gradle.properties")\n'
            'group = releaseProperty("GROUP")\n'
            'version = releaseProperty("VERSION_NAME")\n'
            'base { archivesName = "parchment-layout-compiler" }\n'
            'gradlePlugin { plugins { register("p") { id = "mobi.parchment.layout-compiler" } } }\n'
            'mavenPublishing { coordinates(group.toString(), "parchment-layout-compiler", version.toString()) }\n'
        )
        check_layout_compiler_build(
            'val p = layout.projectDirectory.file("../gradle.properties")\n'
            'group = releaseProperty("GROUP")\n'
            'version = releaseProperty("VERSION_NAME")\n'
            'base { archivesName = "parchment-layout-compiler" }\n'
            'gradlePlugin { plugins { register("p") { id = "mobi.parchment.layout-compiler" } } }\n'
            'mavenPublishing {\n'
            '    coordinates(releaseProperty("GROUP"), "parchment-layout-compiler", releaseProperty("VERSION_NAME"))\n'
            '}\n'
        )
        cases = (
            (
                "missing-root-props",
                self.layout_compiler_build.replace('"../gradle.properties"', '"gradle.properties"'),
                "../gradle.properties",
            ),
            (
                "missing-version-prop",
                self.layout_compiler_build.replace('"VERSION_NAME"', '"OTHER"'),
                "VERSION_NAME",
            ),
            (
                "missing-group-prop",
                self.layout_compiler_build.replace('"GROUP"', '"OTHER"'),
                "GROUP",
            ),
            (
                "hardcoded-version",
                self.layout_compiler_build.replace("version = versionName", 'version = "3.0.0"'),
                "hardcode a version",
            ),
            (
                "hardcoded-coord-version",
                self.layout_compiler_build.replace(
                    "version = versionName)", 'version = "3.0.0")'
                ),
                "hardcode a version",
            ),
            (
                "hardcoded-positional-coord-group",
                self.layout_compiler_build.replace(
                    'coordinates(groupId = groupId, artifactId = "parchment-layout-compiler", version = versionName)',
                    'coordinates("com.hardcoded", "parchment-layout-compiler", versionName)',
                ),
                "hardcode a group",
            ),
            (
                "hardcoded-positional-coord-version",
                self.layout_compiler_build.replace(
                    'coordinates(groupId = groupId, artifactId = "parchment-layout-compiler", version = versionName)',
                    'coordinates(groupId, "parchment-layout-compiler", "9.9.9")',
                ),
                "hardcode a version",
            ),
            (
                "hardcoded-mixed-positional-coord-group",
                self.layout_compiler_build.replace(
                    'coordinates(groupId = groupId, artifactId = "parchment-layout-compiler", version = versionName)',
                    'coordinates("com.hardcoded", artifactId = "parchment-layout-compiler", version = versionName)',
                ),
                "hardcode a group",
            ),
            (
                "hardcoded-group",
                self.layout_compiler_build.replace("group = groupId", 'group = "mobi.parchment"'),
                "hardcode a group",
            ),
            (
                "missing-version-assignment",
                self.layout_compiler_build.replace("version = versionName\n", ""),
                "assign version",
            ),
            (
                "missing-group-assignment",
                self.layout_compiler_build.replace("group = groupId\n", ""),
                "assign group",
            ),
            (
                "wrong-coordinates-artifact",
                self.layout_compiler_build.replace(
                    'artifactId = "parchment-layout-compiler"', 'artifactId = "wrong-artifact"'
                ),
                "coordinates",
            ),
            (
                "missing-archives-name",
                self.layout_compiler_build.replace('base.archivesName.set("parchment-layout-compiler")\n', ""),
                "archivesName",
            ),
            (
                "wrong-plugin-id",
                self.layout_compiler_build.replace(
                    'id = "mobi.parchment.layout-compiler"', 'id = "mobi.parchment.other"'
                ),
                "mobi.parchment.layout-compiler",
            ),
        )
        for label, build_script, pattern in cases:
            with self.subTest(case=label):
                with self.assertRaisesRegex(ValueError, pattern):
                    check_layout_compiler_build(build_script)

    def test_cli_refuses_a_layout_compiler_with_hardcoded_or_missing_version_binding(self):
        source = Path(__file__).with_name("check_version_consistency.py")
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for subdir in ("scripts", "sample", "recyclerview", "adpf", "layout-compiler"):
                (root / subdir).mkdir()
            script = root / "scripts/check_version_consistency.py"
            shutil.copyfile(source, script)
            shutil.copytree(source.with_name("parchment_verify"), root / "scripts/parchment_verify")
            (root / "gradle.properties").write_text(self.properties, encoding="utf-8")
            (root / "CHANGELOG.md").write_text(self.candidate, encoding="utf-8")
            (root / "README.md").write_text(self.snippets("2.2.0", "2.2.0"), encoding="utf-8")
            (root / "recyclerview/build.gradle.kts").write_text(self.recyclerview_build, encoding="utf-8")
            (root / "recyclerview/README.md").write_text(self.bridge_readme("2.2.0"), encoding="utf-8")
            (root / "adpf/build.gradle.kts").write_text(self.adpf_build, encoding="utf-8")
            (root / "adpf/README.md").write_text(self.adpf_readme("2.2.0"), encoding="utf-8")
            (root / "layout-compiler/README.md").write_text(self.layout_compiler_readme("2.2.0"), encoding="utf-8")
            (root / "sample/build.gradle.kts").write_text(
                'versionName = providers.gradleProperty("VERSION_NAME").get()\n', encoding="utf-8"
            )
            for bad_build in (
                'plugins { `java-gradle-plugin` }\n',
                self.layout_compiler_build.replace("version = versionName", 'version = "2.3.0"'),
            ):
                with self.subTest(bad_build=bad_build[:40]):
                    (root / "layout-compiler/build.gradle.kts").write_text(bad_build, encoding="utf-8")
                    result = subprocess.run(
                        [sys.executable, str(script), "2.3.0"],
                        capture_output=True,
                        text=True,
                        check=False,
                    )
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn("layout-compiler/build.gradle.kts", result.stderr)

    def test_repository_declares_its_build_and_install_versions_consistently(self):
        root = Path(__file__).resolve().parents[1]
        published, release_date, artifacts = check_versions(
            (root / "gradle.properties").read_text(encoding="utf-8"),
            (root / "CHANGELOG.md").read_text(encoding="utf-8"),
            (root / "README.md").read_text(encoding="utf-8"),
            (root / "recyclerview/build.gradle.kts").read_text(encoding="utf-8"),
            (root / "recyclerview/README.md").read_text(encoding="utf-8"),
            (root / "adpf/build.gradle.kts").read_text(encoding="utf-8"),
            adpf_readme=(root / "adpf/README.md").read_text(encoding="utf-8"),
            layout_compiler_readme=(root / "layout-compiler/README.md").read_text(encoding="utf-8"),
        )
        check_bom_build((root / "bom/build.gradle.kts").read_text(encoding="utf-8"))
        check_lint_build((root / "lint/build.gradle.kts").read_text(encoding="utf-8"))
        check_website(root, (published, release_date), artifacts)
        check_version_catalog_usage(root)
        check_dependabot_gradle_ignores(root)

    def test_bom_build_requires_dynamic_properties_and_exact_constraints(self):
        valid_bom = (
            'val groupId = providers.gradleProperty("GROUP").get()\n'
            'val versionName = providers.gradleProperty("VERSION_NAME").get()\n'
            'dependencies {\n'
            '    constraints {\n'
            '        api("$groupId:parchment:$versionName")\n'
            '        api("$groupId:parchment-recyclerview:$versionName")\n'
            '        api("$groupId:parchment-adpf:$versionName")\n'
            '        api("$groupId:parchment-layout-compiler:$versionName")\n'
            '        api("$groupId:parchment-compose:$versionName")\n'
            '        api("$groupId:parchment-compose-native:$versionName")\n'
            '        api("$groupId:parchment-coroutines:$versionName")\n'
            '    }\n'
            '}\n'
            'mavenPublishing {\n'
            '    coordinates(artifactId = "parchment-bom")\n'
            '}\n'
        )
        check_bom_build(valid_bom)
        cases = (
            ("missing-group-prop", valid_bom.replace('"GROUP"', '"OTHER"'), "GROUP"),
            ("missing-version-prop", valid_bom.replace('"VERSION_NAME"', '"OTHER"'), "VERSION_NAME"),
            (
                "hardcoded-constraint-version",
                valid_bom.replace("$versionName", "2.3.0", 1),
                "interpolate VERSION_NAME",
            ),
            (
                "hardcoded-constraint-group",
                valid_bom.replace("$groupId", "mobi.parchment", 1),
                "interpolate GROUP",
            ),
            (
                "missing-constraint",
                valid_bom.replace('        api("$groupId:parchment-adpf:$versionName")\n', ""),
                "constraints",
            ),
            (
                "missing-companion-constraint",
                valid_bom.replace('        api("$groupId:parchment-coroutines:$versionName")\n', ""),
                "constraints",
            ),
            (
                "wrong-companion-version",
                valid_bom.replace("parchment-compose:$versionName", "parchment-compose:$otherVersion"),
                "interpolate VERSION_NAME",
            ),
            (
                "wrong-bom-artifact",
                valid_bom.replace('artifactId = "parchment-bom"', 'artifactId = "other-bom"'),
                "parchment-bom",
            ),
            (
                "hardcoded-coord-version",
                valid_bom.replace('coordinates(artifactId = "parchment-bom")', 'coordinates(artifactId = "parchment-bom", version = "2.3.0")'),
                "hardcode a version",
            ),
        )
        for label, build_script, pattern in cases:
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, pattern):
                check_bom_build(build_script)

    def test_lint_build_requires_shared_root_properties_and_registry_manifest(self):
        valid_lint = (
            'val rootProps = Properties().apply {\n'
            '    providers.fileContents(layout.projectDirectory.file("../gradle.properties")).asText.get().reader().use(::load)\n'
            '}\n'
            'val groupId = releaseProperty("GROUP")\n'
            'val versionName = releaseProperty("VERSION_NAME")\n'
            'group = groupId\n'
            'version = versionName\n'
            'tasks.named<Jar>("jar") {\n'
            '    manifest {\n'
            '        attributes("Lint-Registry-v2" to "mobi.parchment.lint.ParchmentIssueRegistry")\n'
            '    }\n'
            '}\n'
        )
        check_lint_build(valid_lint)
        cases = (
            ("missing-root-props", valid_lint.replace('"../gradle.properties"', '"gradle.properties"'), "../gradle.properties"),
            ("missing-group-prop", valid_lint.replace('"GROUP"', '"OTHER"'), "GROUP"),
            ("missing-version-prop", valid_lint.replace('"VERSION_NAME"', '"OTHER"'), "VERSION_NAME"),
            ("hardcoded-version", valid_lint.replace("version = versionName", 'version = "2.3.0"'), "hardcode a version"),
            ("hardcoded-group", valid_lint.replace("group = groupId", 'group = "mobi.parchment"'), "hardcode a group"),
            ("missing-version-assign", valid_lint.replace("version = versionName\n", ""), "assign version"),
            ("missing-group-assign", valid_lint.replace("group = groupId\n", ""), "assign group"),
            ("missing-registry", valid_lint.replace("ParchmentIssueRegistry", "OtherRegistry"), "Lint-Registry-v2"),
        )
        for label, build_script, pattern in cases:
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, pattern):
                check_lint_build(build_script)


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
            # Decoy references under work/ and build/ must be ignored.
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
        lines.append('    schedule:')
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
