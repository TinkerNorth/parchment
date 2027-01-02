# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for guide block classification, shell validation, templates, and R8 checks."""

from collections import Counter
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

import check
import fixtures

MOSAIC_SCHEDULE = "python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl"
COMPOSE_SHOWCASE = """./gradlew -p examples/compose :showcase:assembleDebug
adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk
adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity"""
COROUTINES_ASSEMBLE = "./gradlew -p examples/compose :parchment-coroutines:assembleRelease"
COMPOSE_NATIVE_ASSEMBLE = "./gradlew -p examples/compose :parchment-compose-native:assembleRelease"
VERIFY_COMPOSE_NATIVE = "python3 -B scripts/verify_compose_native_consumer.py --offline"
COMPOSE_NATIVE_METRICS = r"""./gradlew -p examples/compose :parchment-compose-native:compileReleaseKotlin \
  :parchment-compose-native:assembleRelease -PparchmentComposeMetrics=true --rerun-tasks
python3 -B scripts/check_compose_metrics.py compose-native/build/compose-metrics \
  --archive compose-native/build/outputs/aar/parchment-compose-native-release.aar \
  --allowlist checks/compose-metrics/allowlist.txt"""
SAMPLE_LAUNCH = """./gradlew -PparchmentUsbArtwork=true :sample:assembleDebug
adb install -r sample/build/outputs/apk/debug/sample-debug.apk
adb shell am start -n mobi.parchment.sample/mobi.parchment.MenuActivity"""
CAROUSEL_HOST = r"""adb shell am instrument -w -e class mobi.parchment.compose.CarouselHostTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner"""
SCROLLED_MASONRY = r"""adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner"""


class ComposeConsumerTest(unittest.TestCase):
    def test_native_resources_use_the_namespace_from_the_source_revision(self):
        for namespace in ("mobi.parchment.compose.lazy", "mobi.parchment.compose.lazy.library"):
            with self.subTest(namespace=namespace):
                build = f'android {{\n    namespace = "{namespace}"\n}}'
                with patch.object(fixtures, "git_show", return_value=build) as show:
                    self.assertEqual(namespace, fixtures.compose_native_namespace("preview-pin"))
                    show.assert_called_once_with("preview-pin", "compose-native/build.gradle.kts")
        valid = 'namespace = "mobi.parchment.compose.lazy"'
        for build in ("", 'namespace = "other.library"', valid + "\n" + valid):
            with self.subTest(build=build), patch.object(fixtures, "git_show", return_value=build):
                with self.assertRaisesRegex(ValueError, "namespace"):
                    fixtures.compose_native_namespace("preview-pin")

    def test_compose_reads_state_from_the_same_revision_as_the_wrapper(self):
        blocks = fixtures.Cases({
            "composable": {"kind": "fragment", "language": "kotlin", "source": "fun PrintShelf() {}"},
            "core": {"kind": "declaration", "language": "kotlin", "source": "dependencies {}"},
        })
        package = Path("src/main/java/mobi/parchment/compose")
        wrapper = package / "ParchmentShelf.kt"
        state = package / "ShelfState.kt"
        host_helper = package / "CollectionHost.kt"
        layout = Path("src/main/res/layout/compose_shelf.xml")
        for ref in ("single-file", "split", "library"):
            with self.subTest(ref=ref), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                objects = {}
                catalog = "gradle/libs.versions.toml"
                if ref != "library":
                    catalog = "examples/compose/" + catalog
                    objects[f"{ref}:{catalog}"] = "blob"
                if ref != "single-file":
                    objects[f"{ref}:compose"] = "tree"
                if ref == "library":
                    objects[f"{ref}:compose/{wrapper}"] = "blob"
                tree_files = [
                    f"compose/{wrapper.as_posix()}",
                    f"compose/{state.as_posix()}",
                    f"compose/{host_helper.as_posix()}",
                    f"compose/{layout.as_posix()}",
                ]
                with patch.object(fixtures, "git_object_type", side_effect=objects.get):
                    with patch.object(fixtures, "git_list_tree", return_value=tree_files):
                        with patch.object(fixtures, "git_show", side_effect=self.source_at):
                            fixtures.compose(root, blocks, ref)
                self.assertEqual(
                    (root / "gradle/compose.versions.toml").read_text(encoding="utf-8"),
                    f"{ref}:{catalog}\n",
                )
                origin = "compose" if ref == "library" else "examples/compose"
                module = root / "compose"
                for path in (wrapper, layout):
                    self.assertEqual(
                        (module / path).read_text(encoding="utf-8"),
                        f"{ref}:{origin}/{path}\n",
                    )
                namespace = "mobi.parchment.compose.library" if ref == "library" else "mobi.parchment.compose"
                self.assertIn(f'namespace = "{namespace}"', (module / "build.gradle.kts").read_text(encoding="utf-8"))
                if ref != "single-file":
                    self.assertEqual(
                        (module / state).read_text(encoding="utf-8"),
                        f"{ref}:compose/{state.as_posix()}\n",
                    )
                else:
                    self.assertFalse((module / state).exists())
                if ref == "library":
                    self.assertEqual(
                        (module / host_helper).read_text(encoding="utf-8"),
                        f"{ref}:compose/{host_helper.as_posix()}\n",
                    )
                else:
                    self.assertFalse((module / host_helper).exists())

    def test_companion_examples_keep_imports_and_declarations_verbatim(self):
        with tempfile.TemporaryDirectory() as directory:
            pkg = Path(directory)
            snippet = "import kotlin.Unit\n\ninternal fun watch() = Unit"
            blocks = fixtures.Cases({"watch": {"kind": "example", "language": "kotlin", "source": snippet}})
            fixtures.write_kotlin_examples(pkg, "com.example.test", blocks, {"watch": "Watch"})
            text = (pkg / "Watch.kt").read_text(encoding="utf-8")
            self.assertTrue(text.endswith("package com.example.test\n\n" + snippet + "\n"))
            self.assertEqual({"watch"}, blocks.used)
            with self.assertRaisesRegex(KeyError, "missing"):
                fixtures.write_kotlin_examples(pkg, "com.example.test", blocks, {"missing": "Lost"})

    @staticmethod
    def source_at(ref, path):
        return f"{ref}:{path}"


class CasesKindEnforcementTest(unittest.TestCase):
    def test_rejects_unknown_kind_missing_language_and_empty_source(self):
        with self.assertRaisesRegex(ValueError, "Unknown block kind"):
            fixtures.Cases({"a": {"kind": "prose", "language": "java", "source": "x;"}})
        with self.assertRaisesRegex(ValueError, "Missing language"):
            fixtures.Cases({"a": {"kind": "fragment", "language": "", "source": "x;"}})
        with self.assertRaisesRegex(ValueError, "Empty source"):
            fixtures.Cases({"a": {"kind": "fragment", "language": "java", "source": ""}})

    def test_enforces_kind_and_language_on_retrieval(self):
        cases = fixtures.Cases(
            {
                "cmd": {"kind": "command", "language": "sh", "source": "echo ok"},
                "decl": {"kind": "declaration", "language": "kotlin", "source": "dependencies {}"},
                "ex": {"kind": "example", "language": "xml", "source": "<View />"},
                "frag": {"kind": "fragment", "language": "java", "source": "int x = 1;"},
            }
        )
        with self.assertRaisesRegex(ValueError, "has kind 'command', expected 'fragment'"):
            cases.fragment("cmd")
        with self.assertRaisesRegex(ValueError, "has kind 'declaration', expected 'example'"):
            cases.example("decl")
        with self.assertRaisesRegex(ValueError, "has language 'java', expected 'kotlin'"):
            cases.fragment("frag", "kotlin")

        self.assertEqual("echo ok", cases.command("cmd"))
        self.assertEqual("dependencies {}", cases.declaration("decl"))
        self.assertEqual("<View />", cases.example("ex", "xml"))
        with self.assertRaisesRegex(ValueError, "Missing consumer fixtures for \\['frag'\\]"):
            cases.check()

        self.assertEqual("int x = 1;", cases.fragment("frag", "java"))
        cases.check()

    def test_inventory_loads_exact_block_counts_for_both_tracks(self):
        stable, preview, meta = fixtures.guide_cases()
        viewport = {"viewport_kotlin", "viewport_java"}
        for cases, count in ((stable, 62), (preview, 108)):
            self.assertIn(cases.blocks.keys() & viewport, (set(), viewport))
            self.assertEqual(count, len(cases.blocks.keys() - viewport))
        self.assertEqual(110, len(preview.blocks))
        self.assertEqual(3, len(stable.keys_of_kind("command")))
        self.assertEqual(16, len(preview.keys_of_kind("command")))
        self.assertNotIn("jetpack_stage", stable.blocks)
        self.assertEqual(2, preview.command("jetpack_stage").count("./gradlew "))
        self.assertNotIn("coroutines_assemble", stable.blocks)
        self.assertEqual(COROUTINES_ASSEMBLE, preview.command("coroutines_assemble"))
        for key in (*fixtures.NATIVE_SAMPLES, *fixtures.COROUTINE_SAMPLES):
            self.assertTrue(preview.example(key, "kotlin").startswith("import "), key)
        self.assertNotIn("mosaic_schedule", stable.blocks)
        self.assertEqual(MOSAIC_SCHEDULE, preview.command("mosaic_schedule"))
        self.assertNotIn("compose_showcase", stable.blocks)
        self.assertEqual(COMPOSE_SHOWCASE, preview.command("compose_showcase"))
        self.assertNotIn("tutorial_compose_native_showcase", stable.blocks)
        self.assertEqual(COMPOSE_SHOWCASE, preview.command("tutorial_compose_native_showcase"))
        self.assertNotIn("compose_native_assemble", stable.blocks)
        self.assertEqual(COMPOSE_NATIVE_ASSEMBLE, preview.command("compose_native_assemble"))
        self.assertNotIn("verify_compose_native", stable.blocks)
        self.assertEqual(VERIFY_COMPOSE_NATIVE, preview.command("verify_compose_native"))
        self.assertNotIn("compose_native_metrics", stable.blocks)
        self.assertEqual(COMPOSE_NATIVE_METRICS, preview.command("compose_native_metrics"))
        self.assertNotIn("verify_companions", stable.blocks)
        self.assertEqual("python3 -B scripts/verify_compose_consumer.py", preview.command("verify_companions"))
        self.assertNotIn("carousel_host", stable.blocks)
        self.assertEqual(CAROUSEL_HOST, preview.command("carousel_host"))
        self.assertNotIn("scrolled_masonry", stable.blocks)
        self.assertEqual(SCROLLED_MASONRY, preview.command("scrolled_masonry"))
        self.assertEqual(4, len(stable.keys_of_kind("declaration")))
        self.assertEqual(3, len(preview.keys_of_kind("declaration")))
        manifest = check.load_manifest()
        self.assertEqual(manifest["stable"]["version"], meta["stable"]["version"])
        self.assertEqual(manifest["next"]["localVersion"], meta["next"]["version"])
        self.assertEqual(manifest["artifacts"], meta["artifacts"])


def pinned_android_tests(project, source, track="next"):
    with patch.object(sys, "path", [str(fixtures.ROOT / "scripts"), *sys.path]):
        from android_reports import expected_tests

    ref = fixtures.load_manifest()[track]["commit"]
    with tempfile.TemporaryDirectory() as directory:
        text = fixtures.git_show(ref, f"{project}/{source}")
        fixtures.put(Path(directory) / source, text)
        return expected_tests(Path(directory))


class ShelfConsumerTest(unittest.TestCase):
    def test_pinned_shelves_cover_recreation_and_distinguish_hiding_from_forgetting(self):
        source = "src/androidTest/java/mobi/parchment/compose/StatefulShelfTest.kt"
        shared = (
            "switchedAndRecreatedShelvesRetainTheirOwnSelectionAndPixel",
            "removingTheShelfReleasesTheAdapterAndRestoresItsHistoryOnReturn",
        )
        lifecycle = (
            "prependingShiftsStableIdsAndSurvivesActivityRecreation",
            "hidingAndRecreatingWhileHiddenPreservesScrollOffsetAndSelection",
            "forgettingShelfAndRecreatingResetsToFreshState",
        )
        for track, methods in (("stable", shared), ("next", shared + lifecycle)):
            active = pinned_android_tests("examples/compose", source, track)
            for method in methods:
                with self.subTest(track=track, method=method):
                    self.assertIn(f"mobi.parchment.compose.StatefulShelfTest#{method}", active)


class ShowcaseActivityTest(unittest.TestCase):
    def test_pinned_showcase_checks_stages_engines_and_editorial_parity(self):
        screens_source = "src/androidTest/java/mobi/parchment/showcase/ShowcaseScreensTest.kt"
        active_screens = pinned_android_tests("examples/compose/showcase", screens_source)
        for test in (
            "g1SocialMoveDeleteReactAndEngineSwitch",
            "g2PhotosCarouselPresetsIndicatorAndAutoPlay",
            "g6SpatialGalleryModesCardDeckUndoAndEngineSwitch",
            "activityRecreationPreservesSelectedScreenAndEngine",
        ):
            with self.subTest(test=test):
                self.assertIn(f"mobi.parchment.showcase.ShowcaseScreensTest#{test}", active_screens)

        parity_source = "src/androidTest/java/mobi/parchment/showcase/ShowcaseEditorialParityTest.kt"
        active_parity = pinned_android_tests("examples/compose/showcase", parity_source)
        for test in (
            "coldLaunchLandsOnCoastalHomeAndNavigatesAllStages",
            "g6AccordionFoldNativeAndViewHostAndInteractivePin",
            "g7CustomStudioLiveLayoutAndAxisSwitching",
        ):
            with self.subTest(test=test):
                self.assertIn(
                    f"mobi.parchment.showcase.ShowcaseEditorialParityTest#{test}", active_parity
                )


class GalleryTest(unittest.TestCase):
    def test_pinned_masonry_accessibility_command_runs_both_renderers_in_both_directions(self):
        source = "src/androidTest/java/mobi/parchment/compose/MasonryAccessibilityTest.kt"
        self.assertEqual(
            {
                f"mobi.parchment.compose.MasonryAccessibilityTest#androidRevealsTheFifthPrintAndReturnsIn{variant}"
                for variant in ("Views", "Compose", "RtlViews", "RtlCompose")
            },
            pinned_android_tests("examples/compose", source),
        )

    def test_pinned_justified_command_runs_one_replay(self):
        source = "src/androidTest/java/mobi/parchment/compose/ScrolledJustifiedTest.kt"
        self.assertEqual(
            {"mobi.parchment.compose.ScrolledJustifiedTest#matchingRowsReverseJumpAndAlignTheLastPrintToTheReadingEdge"},
            pinned_android_tests("examples/compose", source),
        )

    def test_pinned_gallery_checks_are_active(self):
        checks = {
            "compose.GalleryLaunchTest": (
                "bothLaunchFormsOpenTheSameMasonryPrintsInEachRenderer",
                "recreationKeepsTheLatestSelection",
                "recreationKeepsTheEditedLayoutAndAlbumAfterAnExtraLaunch",
                "missingInvalidAndConflictingSelectionsKeepTheOriginalPatternGrid",
            ),
            "compose.MasonryResizeTest": (
                "onePixelResizeReturnsToTheSameClippedPrintInCompose",
                "onePixelResizeReturnsToTheSameClippedPrintInViews",
                "composeKeepsTheClippedPrintThroughLaneChangesAndZeroSize",
                "viewsKeepTheClippedPrintThroughLaneChangesAndZeroSize",
            ),
            "compose.GalleryControlsTest": ("narrowWindowDisplaysEveryLayoutNameAtDoubleTextSize",),
            "widget.adapterview.gridpatternview.SparseMosaicTest": ("sparseJumpRestoresTheClippedTileWithBoundedWork",),
        }
        for name, methods in checks.items():
            source = f"src/androidTest/java/mobi/parchment/{name.replace('.', '/')}.kt"
            active = pinned_android_tests("examples/compose", source)
            for method in methods:
                with self.subTest(method=method):
                    self.assertIn(f"mobi.parchment.{name}#{method}", active)


class ComposeDeviceCommandChecks:
    @property
    def source(self):
        return f"src/androidTest/java/mobi/parchment/compose/{self.test_class}.kt"

    def test_pinned_class_selects_three_active_device_tests(self):
        names = pinned_android_tests("examples/compose", self.source)
        self.assertEqual(3, len(names), names)
        self.assertTrue(all(name.startswith(f"mobi.parchment.compose.{self.test_class}#") for name in names), names)

    def test_requires_pinned_android_test_source(self):
        for kind in (None, "tree"):
            with self.subTest(kind=kind), patch.object(fixtures, "git_object_type", return_value=kind) as lookup:
                with self.assertRaisesRegex(ValueError, "expected git blob"):
                    fixtures.validate_shell_command(self.key, self.command, "pinned")
                lookup.assert_called_once_with(f"pinned:examples/compose/{self.source}")

    @patch.object(fixtures, "git_object_type", return_value="blob")
    def test_rejects_changed_class_runner_flags_continuation_and_extra_commands(self, lookup):
        for script in (
            self.command.replace(self.test_class, "GalleryComparisonTest"),
            self.command.replace("compose.test/", "compose/"),
            self.command.replace("AndroidJUnitRunner", "OtherRunner"),
            self.command.replace("-w ", ""),
            self.command.replace("\\\n  ", ""),
            self.command + "\n",
            self.command + " && echo done",
            self.command + "\nadb shell echo done",
        ):
            with self.subTest(script=script), self.assertRaisesRegex(ValueError, self.key):
                fixtures.validate_shell_command(self.key, script, "pinned")
        lookup.assert_not_called()


class CarouselHostCommandTest(ComposeDeviceCommandChecks, unittest.TestCase):
    key = "carousel_host"
    test_class = "CarouselHostTest"
    command = CAROUSEL_HOST


class ScrolledMasonryCommandTest(ComposeDeviceCommandChecks, unittest.TestCase):
    key = "scrolled_masonry"
    test_class = "ScrolledMasonryTest"
    command = SCROLLED_MASONRY


class ShellCommandValidationTest(unittest.TestCase):
    def setUp(self):
        self.stable, self.preview, self.meta = fixtures.guide_cases()

    def test_all_documented_shell_commands_pass_against_pinned_git_revisions(self):
        fixtures.shell_commands(self.stable, False, self.meta)
        fixtures.shell_commands(self.preview, True, self.meta)

    def test_showcase_rejects_changed_flags_formatting_and_extra_commands(self):
        ref = self.meta["next"]["ref"]
        for key in ("compose_showcase", "tutorial_compose_native_showcase"):
            for script in (
                COMPOSE_SHOWCASE.replace(" -W", ""),
                COMPOSE_SHOWCASE.replace(" -r", ""),
                COMPOSE_SHOWCASE.replace(" -p", "  -p"),
                COMPOSE_SHOWCASE + "\necho done",
            ):
                with self.subTest(key=key, script=script):
                    with self.assertRaisesRegex(ValueError, f"Review the shell commands for {key}"):
                        fixtures.validate_shell_command(key, script, ref)

    def test_preview_rejects_the_sample_launcher_or_a_missing_showcase_root(self):
        for script in (SAMPLE_LAUNCH, COMPOSE_SHOWCASE.replace("-p examples/compose ", "")):
            with self.subTest(script=script):
                self.preview.blocks["compose_showcase"]["source"] = script
                with self.assertRaisesRegex(ValueError, "Review the shell commands for compose_showcase"):
                    fixtures.shell_commands(self.preview, True, self.meta)

    def test_showcase_requires_the_activity_source_in_the_installed_module(self):
        ref = self.meta["next"]["ref"]
        path = "examples/compose/showcase/src/main/java/mobi/parchment/showcase/ShowcaseActivity"
        lookup = fixtures.git_object_type

        def without_activity(spec):
            if spec in {f"{ref}:{path}.kt", f"{ref}:{path}.java"}:
                return None
            return lookup(spec)

        with patch.object(fixtures, "git_object_type", side_effect=without_activity):
            with self.assertRaisesRegex(ValueError, f"activity source {path}"):
                fixtures.validate_shell_command("compose_showcase", COMPOSE_SHOWCASE, ref)

    def test_launcher_checks_build_install_and_start_independently_of_exact_text(self):
        ref = self.meta["next"]["ref"]
        for script, other in ((COMPOSE_SHOWCASE, SAMPLE_LAUNCH), (SAMPLE_LAUNCH, COMPOSE_SHOWCASE)):
            build, install, _ = script.splitlines()
            _, other_install, other_start = other.splitlines()
            with self.subTest(build=build):
                fixtures.validate_shell_command("launcher", script, ref)
                with self.assertRaisesRegex(ValueError, "applicationId"):
                    fixtures.validate_shell_command("launcher", "\n".join([build, install, other_start]), ref)
                with self.assertRaisesRegex(ValueError, "adb install"):
                    fixtures.validate_shell_command("launcher", "\n".join([build, other_install, other_start]), ref)

    def test_launcher_rejects_missing_or_ambiguous_module(self):
        ref = self.meta["next"]["ref"]
        build, install, start = COMPOSE_SHOWCASE.splitlines()
        sample_build, sample_install, sample_start = SAMPLE_LAUNCH.splitlines()
        for script, error in (
            (COMPOSE_SHOWCASE.replace("-p examples/compose ", ""), "showcase/build.gradle.kts"),
            (COMPOSE_SHOWCASE.replace(":showcase:", ":sample:"), "examples/compose/sample/build.gradle.kts"),
            (COMPOSE_SHOWCASE.replace(":showcase:", ""), "module"),
            (COMPOSE_SHOWCASE.replace(":showcase:", ":nested:showcase:"), "module:task"),
            (COMPOSE_SHOWCASE.replace("-p ", "-p examples/compose -p "), "-p"),
            (COMPOSE_SHOWCASE.replace("/build/outputs/apk/", "/outputs/apk/"), "adb install"),
            (f"{sample_build}\n{COMPOSE_SHOWCASE}", "module"),
            (f"{sample_build} :library:assembleDebug\n{sample_install}\n{sample_start}", "module"),
            (f"{build}\n{install} {install.split()[-1]}\n{start}", "adb install"),
            (f"{build}\n{install}\n{install}\n{start}", "adb install"),
            (f"{build}\n{install}", "adb start"),
            (f"{COMPOSE_SHOWCASE}\n{start}", "adb start"),
            (f"{COMPOSE_SHOWCASE} -n {sample_start.split()[-1]}", "component"),
            (COMPOSE_SHOWCASE.replace(" -n ", " "), "component"),
            (COMPOSE_SHOWCASE.replace("showcase/.ShowcaseActivity", "showcase"), "component"),
            (f"{install}\n{start}", "module"),
            (f"{build}\n{start}", "adb install"),
            (start, "adb install"),
        ):
            with self.subTest(script=script), self.assertRaisesRegex(ValueError, error):
                fixtures.validate_shell_command("launcher", script, ref)

    def test_jetpack_staging_uses_the_pinned_commands_and_shared_publication_version(self):
        ref = self.meta["next"]["ref"]
        command = self.preview.command("jetpack_stage")
        for changed in (
            command.replace(":bom:", ":library:"),
            command.replace(self.meta["next"]["version"], "other"),
            command.replace(":parchment-compose:", ":parchment-coroutines:"),
            command + "\necho extra",
        ):
            with self.subTest(command=changed), self.assertRaisesRegex(ValueError, "jetpack_stage"):
                fixtures.validate_shell_command("jetpack_stage", changed, ref)
        original = fixtures.git_show

        def without_property(revision, path):
            content = original(revision, path)
            if path == "coroutines/build.gradle.kts":
                return content.replace('property("VERSION_NAME")', 'property("OTHER")')
            return content

        with patch.object(fixtures, "git_show", side_effect=without_property):
            with self.assertRaisesRegex(ValueError, "VERSION_NAME"):
                fixtures.validate_shell_command("jetpack_stage", command, ref)

    def test_preview_commands_require_files_at_the_pinned_revision(self):
        ref = self.meta["next"]["ref"]
        for key, source in (
            ("jetpack_stage", "docs/guides/jetpack.md"),
            ("verify_companions", "scripts/verify_compose_consumer.py"),
            ("mosaic_schedule", "scripts/mosaic_schedule.py"),
            ("compose_showcase", "examples/compose/README.md"),
            ("tutorial_compose_native_showcase", "examples/compose/README.md"),
            ("coroutines_assemble", "coroutines/build.gradle.kts"),
            ("compose_native_assemble", "compose-native/build.gradle.kts"),
            ("verify_compose_native", "scripts/verify_compose_native_consumer.py"),
            ("compose_native_metrics", "scripts/check_compose_metrics.py"),
        ):
            command = self.preview.command(key)
            for kind in (None, "tree"):
                with self.subTest(key=key, kind=kind):
                    with patch.object(fixtures, "git_object_type", return_value=kind) as lookup:
                        with self.assertRaisesRegex(ValueError, "expected git blob"):
                            fixtures.validate_shell_command(key, command, ref)
                        lookup.assert_called_once_with(f"{ref}:{source}")

    def test_metrics_flag_on_compose_convention_is_checked_at_the_requested_revision(self):
        fixtures.validate_shell_command("compose_native_metrics", COMPOSE_NATIVE_METRICS, "HEAD")
        original = fixtures.git_show

        def without_flag(ref, path):
            content = original(ref, path)
            if path.endswith("ParchmentKotlinAndroidPlugin.kt"):
                return content.replace('gradleProperty("parchmentComposeMetrics")', 'gradleProperty("other")')
            return content

        with patch.object(fixtures, "git_show", side_effect=without_flag):
            with self.assertRaisesRegex(ValueError, "parchmentComposeMetrics"):
                fixtures.validate_shell_command("compose_native_metrics", COMPOSE_NATIVE_METRICS, "HEAD")

    def test_coroutines_command_rejects_extra_flags_and_wrong_targets(self):
        fixtures.validate_shell_command("coroutines_assemble", COROUTINES_ASSEMBLE, "HEAD")
        for command in (
            COROUTINES_ASSEMBLE + " --stacktrace",
            COROUTINES_ASSEMBLE.replace(":parchment-coroutines:", ":parchment-compose:"),
            COROUTINES_ASSEMBLE.replace("assembleRelease", "assembleDebug"),
        ):
            with self.subTest(command=command), self.assertRaisesRegex(ValueError, "coroutines_assemble"):
                fixtures.validate_shell_command("coroutines_assemble", command, "HEAD")

    def test_compose_native_commands_reject_altered_arguments_and_unknown_properties(self):
        ref = self.meta["next"]["ref"]
        for key, script in (
            ("compose_native_assemble", COMPOSE_NATIVE_ASSEMBLE.replace("assembleRelease", "assembleDebug")),
            ("verify_compose_native", VERIFY_COMPOSE_NATIVE.replace(" --offline", "")),
            ("compose_native_metrics", COMPOSE_NATIVE_METRICS.replace("--rerun-tasks", "")),
            ("compose_native_metrics", COMPOSE_NATIVE_METRICS.replace("--archive", "--input")),
            ("compose_native_metrics", COMPOSE_NATIVE_METRICS.replace("allowlist.txt", "other.txt")),
        ):
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, key):
                fixtures.validate_shell_command(key, script, ref)
        with self.assertRaisesRegex(ValueError, "Gradle property 'noSuchComposeFlag'"):
            fixtures.validate_shell_command(
                "metrics_probe",
                "./gradlew -p examples/compose :parchment-compose-native:compileReleaseKotlin -PnoSuchComposeFlag=true",
                ref,
            )

    def test_mosaic_schedule_command_creates_the_documented_plan_from_pinned_sources(self):
        ref = self.meta["next"]["ref"]
        script = self.preview.command("mosaic_schedule")
        self.assertEqual(MOSAIC_SCHEDULE, script)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for module in (
                "mosaic_schedule", "check_mosaic_launches", "check_mosaic_telemetry", "check_mosaic_trial",
            ):
                source = f"scripts/{module}.py"
                fixtures.put(root / source, fixtures.git_show(ref, source))
            command = shlex.split(script)
            subprocess.run(command, cwd=root, check=True, timeout=10)
            plan = root / "plan.jsonl"
            rows = [json.loads(line) for line in plan.read_bytes().splitlines()]
            self.assertEqual(Counter(measure=64, primer=32), Counter(row["phase"] for row in rows))
            measured = Counter(
                (row["hz"], row["process"], row["renderer"])
                for row in rows if row["phase"] == "measure"
            )
            expected = {
                (rate, process, renderer): 4
                for rate in (60, 120)
                for process in ("cold", "warm")
                for renderer in ("View", "AndroidView", "groups", "items")
            }
            self.assertEqual(expected, measured)
            plan.write_bytes(b"existing plan")
            rerun = subprocess.run(command, cwd=root, capture_output=True, timeout=10)
            self.assertNotEqual(0, rerun.returncode)
            self.assertEqual(b"existing plan", plan.read_bytes())

    def test_mosaic_schedule_rejects_changed_rates_and_targets(self):
        for script in (
            MOSAIC_SCHEDULE.replace("both", "60"),
            MOSAIC_SCHEDULE.replace("plan.jsonl", "archive.jsonl"),
            MOSAIC_SCHEDULE + " --check expected.jsonl capture.log",
        ):
            with self.subTest(script=script), self.assertRaisesRegex(ValueError, "mosaic_schedule"):
                fixtures.validate_shell_command("mosaic_schedule", script, self.meta["next"]["ref"])

    def test_companion_command_rejects_wrong_targets_and_arguments(self):
        for script in (
            "python3 -B", "python3 scripts/verify_compose_consumer.py",
            "python3 -B scripts/check_maven_archives.py",
            "python3 -B scripts/verify_compose_consumer.py --offline",
            "python3 -B scripts/verify_compose_consumer.py\necho done",
        ):
            with self.subTest(script=script), self.assertRaisesRegex(ValueError, "verify_companions"):
                fixtures.validate_shell_command("verify_companions", script, self.meta["next"]["ref"])

    def test_rejects_broken_shell_syntax(self):
        ref = self.meta["stable"]["ref"]
        with self.assertRaisesRegex(ValueError, "shell syntax check failed"):
            fixtures.validate_shell_command("bad", "if then", ref)

    def test_rejects_nonexistent_directory_argument(self):
        ref = self.meta["stable"]["ref"]
        script = "python3 -m http.server 8734 --bind 127.0.0.1 --directory sample/does-not-exist"
        with self.assertRaisesRegex(ValueError, "expected git tree"):
            fixtures.validate_shell_command("server", script, ref)

    def test_rejects_nonexistent_gradle_project_and_module(self):
        ref = self.meta["next"]["ref"]
        with self.assertRaisesRegex(ValueError, "expected git tree"):
            fixtures.validate_shell_command(
                "compose_test", "./gradlew -p examples/missing connectedDebugAndroidTest", ref
            )
        with self.assertRaisesRegex(ValueError, "expected git blob"):
            fixtures.validate_shell_command("stage", "./gradlew :ghost:assembleDebug", ref)

    def test_rejects_undeclared_gradle_property(self):
        ref = self.meta["stable"]["ref"]
        with self.assertRaisesRegex(ValueError, "Gradle property 'noSuchFlag'"):
            fixtures.validate_shell_command(
                "usb", "./gradlew -PnoSuchFlag=true :sample:assembleDebug", ref
            )

    def test_rejects_nonexistent_activity_and_wrong_application_id(self):
        ref = self.meta["stable"]["ref"]
        with self.assertRaisesRegex(ValueError, "not declared"):
            fixtures.validate_shell_command("usb", SAMPLE_LAUNCH.replace("MenuActivity", "GhostActivity"), ref)
        with self.assertRaisesRegex(ValueError, "applicationId"):
            fixtures.validate_shell_command(
                "usb", SAMPLE_LAUNCH.replace("mobi.parchment.sample/", "com.wrong.sample/"), ref
            )

    def test_rejects_wrong_git_checkout_ref(self):
        ref = self.meta["next"]["ref"]
        with self.assertRaisesRegex(ValueError, "does not match"):
            fixtures.validate_shell_command(
                "checkout",
                "git checkout --detach 0000000000000000000000000000000000000000",
                ref,
            )

    def test_rejects_trailing_flag_without_value(self):
        ref = self.meta["stable"]["ref"]
        with self.assertRaisesRegex(ValueError, "missing directory after --directory"):
            fixtures.validate_shell_command(
                "server",
                "python3 -m http.server 8734 --directory",
                ref,
            )
        with self.assertRaisesRegex(ValueError, "missing component after -n"):
            fixtures.validate_shell_command(
                "usb",
                "adb shell am start -n",
                ref,
            )
        with self.assertRaisesRegex(ValueError, "missing directory after -p"):
            fixtures.validate_shell_command(
                "compose_test",
                "./gradlew -p",
                ref,
            )


class TemplatesCoordinatesAndR8Test(unittest.TestCase):
    def test_preview_bridge_coordinate_verified_from_next_start_guide(self):
        manifest = check.load_manifest()
        artifacts = manifest["artifacts"]
        local_version = manifest["next"]["localVersion"]
        bridge_coord = f"{artifacts['group']}:{artifacts['bridge']}"
        self.assertEqual(
            f"{bridge_coord}:{local_version}",
            fixtures.preview_bridge_coordinate(local_version, artifacts),
        )
        with self.assertRaisesRegex(ValueError, rf"Expected {re.escape(bridge_coord)}:9\.9\.9"):
            fixtures.preview_bridge_coordinate("9.9.9", artifacts)

    def test_local_maven_uri_uses_file_scheme_and_encodes_spaces(self):
        manifest = check.load_manifest()
        group = manifest["artifacts"]["group"]
        with tempfile.TemporaryDirectory(prefix="parchment repo ") as directory:
            repo_dir = Path(directory)
            uri = check.local_maven_uri(repo_dir)
            self.assertTrue(uri.startswith("file:///"), uri)
            self.assertIn("%20", uri)

            settings = f'maven {{ url = uri("{fixtures.DEV_MAVEN_PLACEHOLDER}") }}'
            rewritten = check.configure_repositories(settings, repo_dir, preview=True)
            self.assertIn(f'uri("{uri}")', rewritten)
            self.assertNotIn(fixtures.DEV_MAVEN_PLACEHOLDER, rewritten)

            stable_settings = "repositories { mavenCentral() }"
            stable_rewritten = check.configure_repositories(
                stable_settings, repo_dir, preview=False, artifacts=manifest["artifacts"]
            )
            self.assertIn(f'uri("{uri}")', stable_rewritten)
            self.assertIn(f'includeGroup("{group}")', stable_rewritten)

            with self.assertRaisesRegex(ValueError, "placeholder"):
                check.configure_repositories("repositories { mavenCentral() }", repo_dir, preview=True)

    def test_java_templates_expand_cleanly_without_wildcards_or_suppressions(self):
        stable, preview, _ = fixtures.guide_cases()
        for track, blocks in (("stable", stable), ("next", preview)):
            guide_java = fixtures.fill_template(
                "GuideFragments",
                blocks,
                {"listener": ("listener_type", "listener_bind", "listView.setOnScrollListener(")},
            )
            preview_java = fixtures.fill_template(
                "PreviewFragments",
                blocks,
                {
                    "layouts": ("layouts_type", "layouts_bind", "gallery.setSectionLayoutLookup("),
                    "scrub": ("scrub_type", "scrub_bind", "scrubber.setOnSectionScrubListener("),
                    "tail": ("tail_follow", "tail_clear", "// When the reader turns off following:"),
                },
            )
            bridge_java = fixtures.fill_template("BridgeFragments", blocks, {})
            for name, rendered in (
                (f"{track}/GuideFragments", guide_java),
                (f"{track}/PreviewFragments", preview_java),
                (f"{track}/BridgeFragments", bridge_java),
            ):
                self.assertTrue(rendered.startswith("// SPDX-License-Identifier: Apache-2.0\n"), name)
                self.assertNotIn("import mobi.parchment.widget.adapterview.*;", rendered, name)
                self.assertNotIn(".*", rendered, name)
                self.assertNotIn("@Suppress", rendered, name)
                self.assertNotIn("{{", rendered, name)

        manager_java = fixtures.fill_template(
            "NextBridgeManager",
            preview,
            {"manager": ("manager_imports", "manager_body", "GridPatternGroupDefinition group =")},
        )
        self.assertTrue(manager_java.startswith("// SPDX-License-Identifier: Apache-2.0\n"))
        self.assertNotIn(".*", manager_java)
        self.assertNotIn("@Suppress", manager_java)
        self.assertNotIn("{{", manager_java)

        feature_java = fixtures.next_feature_fragments(preview)
        self.assertTrue(feature_java.startswith("// SPDX-License-Identifier: Apache-2.0\n"))
        self.assertNotIn(".*", feature_java)
        self.assertNotIn("@Suppress", feature_java)
        for token in (
            "CarouselAutoPlayController",
            "CardTransformPresets.coverFlow3D()",
            "CardDeckTouchController",
            "ImageCropParallax",
            "FoldHingeBounds",
            "SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER",
            "CollapsingChromeTracker.attach(",
            "HapticDetentConfig.Builder()",
            "DragRangeSelectController.attach(",
            "GridPinchZoomController.attach(",
            "PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR",
            "PlaybackFocusConfig.Builder()",
            "setKeyboardControlEnabled(true)",
            "setPauseOnFocus(true)",
            "import mobi.parchment.widget.foldable.FoldHingeBounds;",
            "import mobi.parchment.widget.haptics.HapticDetentConfig;",
        ):
            self.assertIn(token, feature_java)
        self.assertNotIn("import mobi.parchment.widget.adapterview.FoldHingeBounds;", feature_java)
        self.assertNotIn("import mobi.parchment.widget.adapterview.HapticDetentConfig;", feature_java)

        tutorial_java = fixtures.next_tutorial_fragments(preview)
        self.assertTrue(tutorial_java.startswith("// SPDX-License-Identifier: Apache-2.0\n"))
        self.assertNotIn(".*", tutorial_java)
        self.assertNotIn("@Suppress", tutorial_java)
        for token in (
            "CardTransformPresets.coverFlow3D()",
            "CardTransformPresets.cylindricalWheel()",
            "CardTransformPresets.cardCube()",
            "CardTransformPresets.bookFlip()",
            "CardTransformPresets.accordionFold()",
            "CardTransformPresets.helixDepthWheel()",
            "CardTransformPresets.cardDeckStack()",
            "setTapBackgroundToFocusEnabled(true)",
            "undoLastDismiss()",
            "deck.saveState()",
            "deck.restoreState(",
            "setItemMaskParallaxFactor(0.5f)",
            "setTapToFocusEnabled(true)",
            "CarouselIndicatorView.Style.SEGMENTED_BAR",
            "CarouselAutoPlayController",
            "SnapAlignment.keyline(0.16, 0)",
            "preferFocusedItem(true)",
        ):
            self.assertIn(token, tutorial_java)
        self.assertIn("final CardDeckTouchController deck,", tutorial_java)
        self.assertNotIn("interface DeckStateController", tutorial_java)

    def test_full_consumer_staging_consumes_every_block_for_both_tracks(self):
        for is_preview in (False, True):
            with self.subTest(preview=is_preview), tempfile.TemporaryDirectory() as directory:
                tmp = Path(directory)
                repo = tmp / "dev-maven"
                repo.mkdir()
                root = tmp / "project"
                stable, preview_blocks, meta = fixtures.guide_cases()
                active = preview_blocks if is_preview else stable
                check.project(
                    root,
                    repository=repo if is_preview else None,
                    preview=is_preview,
                    stable=stable,
                    blocks=active,
                    meta=meta,
                )
                check.examples(root, preview=is_preview, stable=stable, blocks=active)
                check.motion_examples(root, preview=is_preview, blocks=active)
                fixtures.fragments(root, active, is_preview, meta)
                active.check()
                settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
                cmd = check.gradle_command(root, preview=is_preview)
                if is_preview:
                    self.assertIn('include(":compose-native", ":coroutines")', settings)
                    self.assertIn(":compose-native:assembleRelease", cmd)
                    self.assertIn(":coroutines:assembleRelease", cmd)
                    self.assertTrue(
                        (root / "app/src/main/java/com/example/coast/NextFeatureFragments.java").is_file()
                    )
                    self.assertTrue(
                        (root / "app/src/main/java/com/example/coast/NextTutorialFragments.java").is_file()
                    )
                    for layout_name in (
                        "tutorial_spatial_xml.xml",
                        "tutorial_deck_xml.xml",
                        "tutorial_carousel_xml.xml",
                        "tutorial_tv_rail_xml.xml",
                    ):
                        self.assertTrue(
                            (root / "app/src/main/res/layout" / layout_name).is_file(),
                            layout_name,
                        )
                    self.assertTrue(
                        (root / "compose-native/src/main/java/com/example/coast/lazy/NativePatternSample.kt").is_file()
                    )
                    tutorials = (
                        root / "compose-native/src/main/java/com/example/coast/lazy/NativeTutorialSamples.kt"
                    ).read_text(encoding="utf-8")
                    self.assertEqual(tutorials.count("fun PrintTile(print: PrintItem, modifier: Modifier)"), 1)
                    for name in (
                        "ParchmentCardSwipeDirections", "ParchmentCarouselPreset",
                        "ParchmentPinchColumnTiers",
                    ):
                        self.assertIn(f"import mobi.parchment.compose.lazy.{name}\n", tutorials)
                    for obsolete in ("MaskedCarouselView", "parchmentTvFocusGroup", "parchmentFocusToAlign"):
                        self.assertNotIn(obsolete, tutorials)
                    self.assertTrue(
                        (root / "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentPattern.kt").is_file()
                    )
                    for key, name in fixtures.NATIVE_SAMPLES.items():
                        sample = root / "compose-native/src/main/java/com/example/coast/lazy" / (name + ".kt")
                        self.assertIn(active.example(key, "kotlin"), sample.read_text(encoding="utf-8"))
                    for key, name in fixtures.COROUTINE_SAMPLES.items():
                        sample = root / "coroutines/src/main/java/com/example/coast/coroutines" / (name + ".kt")
                        self.assertIn(active.example(key, "kotlin"), sample.read_text(encoding="utf-8"))
                    dependencies = (root / "coroutines/build.gradle.kts").read_text(encoding="utf-8")
                    self.assertNotIn("ui.compose", dependencies)
                    self.assertIn("androidx.lifecycle:lifecycle-runtime", dependencies)
                    self.assertTrue(
                        (root / "coroutines/src/main/java/mobi/parchment/coroutines/ViewportFlow.kt").is_file()
                    )
                else:
                    self.assertNotIn(":compose-native", settings)
                    self.assertNotIn(":coroutines", settings)
                    self.assertNotIn(":compose-native:assembleRelease", cmd)
                    self.assertNotIn(":coroutines:assembleRelease", cmd)

    def test_manifest_xml_registers_all_activities_as_valid_xml(self):
        xml_text = check.manifest_xml("MainActivity", check.app_activities(preview=True))
        root = ET.fromstring(xml_text)
        attr = f"{{{fixtures.ANDROID_NS_URI}}}name"
        names = [el.attrib[attr] for el in root.findall(".//activity")]
        self.assertIn(".MainActivity", names)
        self.assertIn(".NextGridActivity", names)
        self.assertIn(".PreviewFragments", names)
        self.assertEqual(len(names), len(set(names)))

    def test_verify_r8_mapping_checks_exact_kept_and_retained_symbols(self):
        mapping = (
            "com.example.coast.MainActivity -> com.example.coast.MainActivity:\r\n"
            "mobi.parchment.widget.adapterview.listview.ListView -> "
            "mobi.parchment.widget.adapterview.listview.ListView:\n"
            "mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager -> a.b.c:\n"
        )
        check.verify_r8_mapping(
            mapping,
            [
                "com.example.coast.MainActivity",
                "mobi.parchment.widget.adapterview.listview.ListView",
            ],
            ["mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager"],
            "app",
        )
        for bad_kept in (
            "com.example.coast.MainActivity -> a.a:\n",
            "# com.example.coast.MainActivity -> com.example.coast.MainActivity:\n",
            "x.com.example.coast.MainActivity -> x.com.example.coast.MainActivity:\n",
            "    com.example.coast.MainActivity -> com.example.coast.MainActivity:\n",
            "com.example.coast.MainActivity -> com.example.coast.MainActivity\n",
        ):
            with self.assertRaisesRegex(ValueError, "un-obfuscated", msg=bad_kept):
                check.verify_r8_mapping(
                    bad_kept,
                    ["com.example.coast.MainActivity"],
                    [],
                    "app",
                )
        for bad_retained in (
            mapping,
            "# mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper -> a.b:\n",
            "x.mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper -> a.b:\n",
            "    mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper -> a.b:\n",
            "mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper -> \n",
            "mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper -> a.b\n",
        ):
            with self.assertRaisesRegex(ValueError, "stripped", msg=bad_retained):
                check.verify_r8_mapping(
                    bad_retained,
                    [],
                    ["mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper"],
                    "bridge",
                )


if __name__ == "__main__":
    unittest.main()
