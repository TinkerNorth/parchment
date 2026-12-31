# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for the Android setup guide consumer project generator."""

import io
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

import check


class ConsumerGeneratorTest(unittest.TestCase):
    def setUp(self):
        self.manifest = check.load_manifest()
        artifacts = self.manifest["artifacts"]
        self.group = artifacts["group"]
        self.core = f"{self.group}:{artifacts['core']}"
        self.bridge = f"{self.group}:{artifacts['bridge']}"
        self.stable = self.manifest["stable"]["version"]
        self.local_version = self.manifest["next"]["localVersion"]

    def test_viewport_examples_match_both_staged_clients(self):
        stable, _, _ = check.guide_cases()
        for name in ("JavaViewportReader.java", "GuideTest.kt"):
            with self.subTest(client=name), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                check.examples(root)
                package = root / "app/src/test/java/com/example/coast"
                source = check.HERE / "app/src/test/java/com/example/coast" / name
                path = package / name
                self.assertEqual(source.read_bytes(), path.read_bytes())
                broken = path.read_text(encoding="utf-8").replace(
                    "removeOnViewportChangedListener", "addOnViewportChangedListener"
                )
                path.write_text(broken, encoding="utf-8")
                with self.assertRaisesRegex(ValueError, name):
                    check.verify_viewport_examples(package, stable)

    def test_versioned_viewport_examples_must_equal_the_staged_recipes(self):
        stable, preview, _ = check.guide_cases()
        usage = (check.ROOT / "docs/USAGE.md").read_text(encoding="utf-8")
        observers = usage.split("## Independent viewport observers")[1].split("## Scroll listener")[0]
        for language in ("java", "kotlin"):
            recipe, = check.blocks_from(observers, language)
            preview.blocks[f"viewport_{language}"] = {
                "kind": "fragment", "language": language, "source": recipe,
            }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            check.examples(root, preview=True, stable=stable, blocks=preview)
            self.assertTrue({"viewport_java", "viewport_kotlin"} <= preview.used)
            preview.blocks["viewport_java"]["source"] = "void stopObserving() {}"
            with self.assertRaisesRegex(ValueError, "JavaViewportReader.java"):
                check.examples(root, preview=True, stable=stable, blocks=preview)

    def test_stable_project_uses_rendered_manifest_coordinates(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            check.project(root)
            check.examples(root)
            app_build = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
            bridge_build = (root / "bridge/build.gradle.kts").read_text(encoding="utf-8")
            settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
            self.assertIn(f'implementation("{self.core}:{self.stable}")', app_build)
            self.assertIn(f'implementation("{self.bridge}:{self.stable}")', bridge_build)
            self.assertIn("mavenCentral()", settings)
            for content in (app_build, bridge_build, settings):
                self.assertNotIn("{{", content)

    def test_stable_project_with_local_repository_injects_scoped_maven_repo(self):
        with tempfile.TemporaryDirectory() as directory:
            tmp = Path(directory)
            repo = tmp / "staged-release"
            repo.mkdir()
            root = tmp / "project"
            check.project(root, repository=repo, preview=False)
            settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
            app_build = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
            bridge_build = (root / "bridge/build.gradle.kts").read_text(encoding="utf-8")
            self.assertIn(repo.resolve(strict=True).as_uri(), settings)
            self.assertIn(f'includeGroup("{self.group}")', settings)
            self.assertIn(f'implementation("{self.core}:{self.stable}")', app_build)
            self.assertIn(f'implementation("{self.bridge}:{self.stable}")', bridge_build)

    def test_preview_project_requires_repository(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaisesRegex(ValueError, "--preview requires --repository"):
                check.project(Path(directory), repository=None, preview=True)

    def test_preview_project_extracts_settings_and_coordinates_from_next_guide(self):
        with tempfile.TemporaryDirectory() as directory:
            tmp = Path(directory)
            repo = tmp / "dev-maven"
            repo.mkdir()
            root = tmp / "project"
            check.project(root, repository=repo, preview=True)
            settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
            app_build = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
            bridge_build = (root / "bridge/build.gradle.kts").read_text(encoding="utf-8")
            self.assertIn(repo.resolve(strict=True).as_uri(), settings)
            self.assertIn(f'includeGroup("{self.group}")', settings)
            self.assertNotIn(check.PREVIEW_REPO_PLACEHOLDER, settings)
            self.assertIn(f'implementation("{self.core}:{self.local_version}")', app_build)
            self.assertIn(f'implementation("{self.bridge}:{self.local_version}")', bridge_build)
            self.assertNotIn(self.stable, app_build)
            self.assertNotIn(self.stable, bridge_build)

    def test_preview_compiles_second_kotlin_block_verbatim_so_dsl_typos_surface(self):
        _, app, _ = check.blocks("start", "kotlin")
        bridge, _ = check.blocks("bridge", "kotlin")
        guide = check.tutorial("next", "start")
        marker = "    // verbatim preview block line"
        custom_guide = guide.replace(
            f'implementation("{self.core}:{self.local_version}")',
            f'implementation("{self.core}:{self.local_version}")\n{marker}',
        )
        with tempfile.TemporaryDirectory() as directory:
            _, updated_app, _ = check.configure_preview(app, bridge, custom_guide, Path(directory), self.manifest)
            self.assertIn(marker, updated_app)
            self.assertNotIn(self.stable, updated_app)

    def test_preview_regex_escapes_group_dots_and_rejects_broken_guides(self):
        _, app, _ = check.blocks("start", "kotlin")
        bridge, _ = check.blocks("bridge", "kotlin")
        guide = check.tutorial("next", "start")
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            # Dot in group must be escaped so mobiXparchment never matches mobi.parchment.
            mangled_group = self.group.replace(".", "X", 1)
            corrupted_core = guide.replace(
                f'implementation("{self.core}:{self.local_version}")',
                f'implementation("{mangled_group}:{self.manifest["artifacts"]["core"]}:{self.local_version}")',
            )
            with self.assertRaisesRegex(ValueError, "Missing preview core dependency"):
                check.configure_preview(app, bridge, corrupted_core, repo, self.manifest)

            corrupted_settings = guide.replace(check.PREVIEW_REPO_PLACEHOLDER, "/wrong/path")
            with self.assertRaisesRegex(ValueError, "placeholder"):
                check.configure_preview(app, bridge, corrupted_settings, repo, self.manifest)

            corrupted_bridge = guide.replace(
                f"`{self.bridge}:{self.local_version}`",
                f"`{mangled_group}:{self.manifest['artifacts']['bridge']}:{self.local_version}`",
            )
            with self.assertRaisesRegex(ValueError, "Missing preview bridge coordinate"):
                check.configure_preview(app, bridge, corrupted_bridge, repo, self.manifest)

            mangled_bridge = bridge.replace(self.group, mangled_group)
            with self.assertRaisesRegex(ValueError, "Expected one"):
                check.configure_preview(app, mangled_bridge, guide, repo, self.manifest)

            with self.assertRaisesRegex(ValueError, "dependencies block"):
                check.configure_preview("android { compileSdk = 37 }", bridge, guide, repo, self.manifest)

    def test_preview_script_uses_git_archive_instead_of_worktree(self):
        script = (Path(__file__).with_name("preview.mjs")).read_text(encoding="utf-8")
        self.assertIn('"archive"', script)
        self.assertIn('"--no-daemon"', script)
        self.assertIn("GIT_CONFIG_GLOBAL", script)
        self.assertNotIn("worktree", script)

    def _write_fake_aar(self, repo, version, abstract_bytes, viewport_bytes=None):
        artifacts = self.manifest["artifacts"]
        aar = repo / Path(*artifacts["group"].split(".")) / artifacts["core"] / version / f"{artifacts['core']}-{version}.aar"
        aar.parent.mkdir(parents=True, exist_ok=True)
        jar_buffer = io.BytesIO()
        with zipfile.ZipFile(jar_buffer, "w") as jar:
            jar.writestr("mobi/parchment/widget/adapterview/AbstractAdapterView.class", abstract_bytes)
            if viewport_bytes is not None:
                jar.writestr("mobi/parchment/widget/adapterview/ViewportState.class", viewport_bytes)
        with zipfile.ZipFile(aar, "w") as bundle:
            bundle.writestr("classes.jar", jar_buffer.getvalue())

    def test_strict_compiler_flags_and_conditional_annotation_stubs(self):
        with tempfile.TemporaryDirectory() as directory:
            tmp = Path(directory)
            stable_root = tmp / "stable"
            check.project(stable_root)
            stable_app = (stable_root / "app/build.gradle.kts").read_text(encoding="utf-8")
            stable_bridge = (stable_root / "bridge/build.gradle.kts").read_text(encoding="utf-8")
            self.assertNotIn("compileOnly(libs.androidx.annotation)", stable_app)
            self.assertNotIn("compileOnly(libs.androidx.annotation)", stable_bridge)
            for script in (stable_app, stable_bridge):
                self.assertIn("allWarningsAsErrors.set(true)", script)
                self.assertIn('"-Xlint:all", "-Werror"', script)

            pre_hygiene_stable_repo = tmp / "pre-hygiene-stable"
            self._write_fake_aar(
                pre_hygiene_stable_repo,
                self.stable,
                b"Landroidx/annotation/RequiresApi;",
            )
            pre_stable_root = tmp / "stable-pre"
            check.project(pre_stable_root, repository=pre_hygiene_stable_repo, preview=False)
            self.assertIn(
                "compileOnly(libs.androidx.annotation)",
                (pre_stable_root / "app/build.gradle.kts").read_text(encoding="utf-8"),
            )

            pre_hygiene_repo = tmp / "pre-hygiene"
            self._write_fake_aar(
                pre_hygiene_repo,
                self.local_version,
                b"Landroidx/annotation/RequiresApi;",
            )
            pre_root = tmp / "preview-pre"
            check.project(pre_root, repository=pre_hygiene_repo, preview=True)
            self.assertIn(
                "compileOnly(libs.androidx.annotation)",
                (pre_root / "app/build.gradle.kts").read_text(encoding="utf-8"),
            )

            viewport_repo = tmp / "viewport-hygiene"
            self._write_fake_aar(
                viewport_repo,
                self.local_version,
                b"clean",
                b"Landroidx/annotation/RestrictTo;",
            )
            self.assertTrue(
                check.aar_needs_annotation_stubs(viewport_repo, self.local_version, self.manifest["artifacts"])
            )

            clean_repo = tmp / "clean"
            self._write_fake_aar(clean_repo, self.local_version, b"clean", b"clean")
            clean_root = tmp / "preview-clean"
            check.project(clean_root, repository=clean_repo, preview=True)
            self.assertNotIn(
                "compileOnly(libs.androidx.annotation)",
                (clean_root / "app/build.gradle.kts").read_text(encoding="utf-8"),
            )

    def assert_recipe_and_consumer_fixtures(self, root, *, preview):
        recipes = check.HERE.parents[1] / "recipes"
        kotlin = recipes / "com/example/coast"
        pairs = {
            kotlin / java.name.replace("JavaActivity.java", "Activity.kt")
            for java in recipes.glob("*JavaActivity.java")
        }
        self.assertTrue(pairs)
        self.assertEqual(pairs, set(recipes.rglob("*.kt")))
        preview_only = {kotlin / f"{name}Activity.kt" for name in check.PREVIEW_MEDIA}
        self.assertTrue(preview_only <= pairs)
        expected_pairs = pairs if preview else pairs - preview_only
        activities = root / "app/src/main/java/com/example/coast"
        for source in sorted(expected_pairs):
            with self.subTest(recipe=source.name, preview=preview):
                self.assertEqual(source.read_bytes(), (activities / source.name).read_bytes())
        if not preview:
            for source in sorted(preview_only):
                self.assertFalse((activities / source.name).exists(), source.name)

        package = Path("src/test/java/com/example/coast")
        app_package = check.HERE / "app" / package
        app = {
            app_package / "GuideTest.kt",
            app_package / "JavaViewportReader.java",
            app_package / "MotionTest.kt",
            app_package / "PreviewMotionTest.kt",
        }
        bridge_package = check.HERE / "bridge" / package
        bridge = {bridge_package / "BridgeTest.kt", bridge_package / "PreviewBridgeTest.kt"}
        next_app = app_package / "NextGridTest.kt"
        next_bridge = bridge_package / "NextBridgeTest.kt"
        sources = app | bridge | {next_app, next_bridge}
        self.assertEqual(sources, set(check.HERE.rglob("*.kt")) | set(check.HERE.rglob("*.java")))
        if preview:
            app.add(next_app)
            bridge.add(next_bridge)
        for module, originals in (("app", app), ("bridge", bridge)):
            tests = root / module / "src/test"
            destination = root / module / package
            paths = {destination / source.name for source in originals}
            with self.subTest(module=module, preview=preview):
                self.assertEqual(paths, set(tests.rglob("*.kt")) | set(tests.rglob("*.java")))
                for source in sorted(originals):
                    self.assertEqual(source.read_bytes(), (destination / source.name).read_bytes(), source.name)

    def test_motion_examples_stages_stable_and_preview_recipes_and_next_grid_guide(self):
        with tempfile.TemporaryDirectory() as directory:
            tmp = Path(directory)
            stable_root = tmp / "stable"
            check.project(stable_root)
            check.examples(stable_root)
            check.motion_examples(stable_root, preview=False)
            self.assert_recipe_and_consumer_fixtures(stable_root, preview=False)
            stable_pkg = stable_root / "app/src/main/java/com/example/coast"
            stable_layouts = stable_root / "app/src/main/res/layout"
            self.assertTrue((stable_pkg / "DepthActivity.kt").is_file())
            self.assertTrue((stable_pkg / "MosaicJavaActivity.java").is_file())
            self.assertTrue((stable_pkg / "CarouselActivity.kt").is_file())
            self.assertTrue((stable_pkg / "StretchJavaActivity.java").is_file())
            self.assertTrue((stable_pkg / "PinnedActivity.kt").is_file())
            self.assertTrue((stable_layouts / "motion_carousel.xml").is_file())
            self.assertFalse((stable_layouts / "motion_coverflow.xml").exists())
            self.assertFalse((stable_layouts / "motion_carousel_m3.xml").exists())
            self.assertFalse((stable_layouts / "motion_tv_browse.xml").exists())
            self.assertFalse((stable_layouts / "motion_tv_card.xml").exists())
            self.assertFalse((stable_pkg / "CoverFlowActivity.kt").exists())
            self.assertFalse((stable_pkg / "TvBrowseActivity.kt").exists())
            self.assertFalse((stable_pkg / "NextGridActivity.kt").exists())

            repo = tmp / "dev-maven"
            repo.mkdir()
            preview_root = tmp / "preview"
            check.project(preview_root, repository=repo, preview=True)
            check.examples(preview_root, preview=True)
            check.motion_examples(preview_root, preview=True)
            self.assert_recipe_and_consumer_fixtures(preview_root, preview=True)
            snippets = check.HERE.parents[1] / "src/data/lab-snippets"
            for pattern, target in (
                ("java/*.java", "app/src/main/java/com/example/labs"),
                ("kotlin/*.kt", "compose-native/src/main/java/com/example/labs"),
                ("res/layout/*.xml", "app/src/main/res/layout"),
            ):
                files = list(snippets.glob(pattern))
                self.assertTrue(files, pattern)
                for source in files:
                    destination = Path(target) / source.name
                    self.assertFalse((stable_root / destination).exists())
                    staged = preview_root / destination
                    self.assertTrue(staged.is_file(), destination)
                    self.assertEqual(staged.read_bytes(), source.read_bytes())

            preview_pkg = preview_root / "app/src/main/java/com/example/coast"
            preview_layouts = preview_root / "app/src/main/res/layout"
            for name in (
                "CarouselActivity.kt",
                "StretchJavaActivity.java",
                "PinnedActivity.kt",
                "CoverFlowActivity.kt",
                "CoverFlowJavaActivity.java",
                "DeckActivity.kt",
                "DeckJavaActivity.java",
                "CubeActivity.kt",
                "CubeJavaActivity.java",
                "CarouselM3Activity.kt",
                "CarouselM3JavaActivity.java",
                "TvBrowseActivity.kt",
                "TvBrowseJavaActivity.java",
                "NextGridActivity.kt",
                "NextPatternActivity.kt",
                "NextGridJavaActivity.java",
                "NextPatternJavaActivity.java",
            ):
                self.assertTrue((preview_pkg / name).is_file(), name)
            for layout in (
                "motion_carousel.xml",
                "motion_coverflow.xml",
                "motion_deck.xml",
                "motion_cube.xml",
                "motion_carousel_m3.xml",
                "motion_tv_browse.xml",
                "motion_tv_card.xml",
                "next_place.xml",
                "next_coast_grid.xml",
                "next_coast_pattern.xml",
            ):
                self.assertTrue((preview_layouts / layout).is_file(), layout)
            self.assertIn(
                "R.layout.next_coast_grid",
                (preview_pkg / "NextGridActivity.kt").read_text(encoding="utf-8"),
            )

    def test_gradle_command_uses_maven_retry_wrapper_on_posix_and_gradlew_bat_on_windows(self):
        project_dir = Path("/tmp/parchment-guides-demo")
        posix_stable = check.gradle_command(project_dir, preview=False, offline=False, os_name="posix")
        self.assertEqual(
            ["bash", str(check.ROOT / "scripts/gradle-with-maven-retry.sh")],
            posix_stable[:2],
        )
        self.assertIn("--no-daemon", posix_stable)
        self.assertIn("-p", posix_stable)
        self.assertIn(project_dir, posix_stable)
        self.assertIn(":bridge:compileDebugAndroidTestJavaWithJavac", posix_stable)
        self.assertIn(":compose:assembleRelease", posix_stable)
        self.assertNotIn("--offline", posix_stable)

        posix_preview = check.gradle_command(project_dir, preview=True, offline=True, os_name="posix")
        self.assertEqual(
            ["bash", str(check.ROOT / "scripts/gradle-with-maven-retry.sh")],
            posix_preview[:2],
        )
        self.assertIn(":bridge:compileDebugAndroidTestJavaWithJavac", posix_preview)
        self.assertIn(":compose:assembleRelease", posix_preview)
        self.assertIn("--offline", posix_preview)

        win_stable = check.gradle_command(project_dir, preview=False, offline=False, os_name="nt")
        self.assertEqual(check.ROOT / "gradlew.bat", win_stable[0])
        self.assertNotIn("gradle-with-maven-retry.sh", " ".join(str(part) for part in win_stable))


if __name__ == "__main__":
    unittest.main()
