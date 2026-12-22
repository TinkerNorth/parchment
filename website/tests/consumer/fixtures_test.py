# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for guide block classification, shell validation, templates, and R8 checks."""

from pathlib import Path
import re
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

CAROUSEL_HOST = r"""adb shell am instrument -w -e class mobi.parchment.compose.CarouselHostTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner"""
SCROLLED_MASONRY = r"""adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner"""


class ComposeConsumerTest(unittest.TestCase):
    def test_compose_reads_state_from_the_same_revision_as_the_wrapper(self):
        blocks = fixtures.Cases({
            "composable": {"kind": "fragment", "language": "kotlin", "source": "fun PrintShelf() {}"},
            "core": {"kind": "declaration", "language": "kotlin", "source": "dependencies {}"},
        })
        package = Path("src/main/java/mobi/parchment/compose")
        wrapper = package / "ParchmentShelf.kt"
        state = package / "ShelfState.kt"
        layout = Path("src/main/res/layout/compose_shelf.xml")
        for ref in ("single-file", "split", "library"):
            with self.subTest(ref=ref), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                objects = {}
                if ref != "single-file":
                    objects[f"{ref}:compose"] = "tree"
                if ref == "library":
                    objects[f"{ref}:compose/{wrapper}"] = "blob"
                with patch.object(fixtures, "git_object_type", side_effect=objects.get):
                    with patch.object(fixtures, "git_show", side_effect=self.source_at):
                        fixtures.compose(root, blocks, ref)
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
        for cases, count in ((stable, 62), (preview, 58)):
            self.assertIn(cases.blocks.keys() & viewport, (set(), viewport))
            self.assertEqual(count, len(cases.blocks.keys() - viewport))
        self.assertEqual(60, len(preview.blocks))
        self.assertEqual(3, len(stable.keys_of_kind("command")))
        self.assertEqual(8, len(preview.keys_of_kind("command")))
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


class ComposeDeviceCommandChecks:
    @property
    def source(self):
        return f"src/androidTest/java/mobi/parchment/compose/{self.test_class}.kt"

    def test_pinned_class_selects_three_active_device_tests(self):
        with patch.object(sys, "path", [str(fixtures.ROOT / "scripts"), *sys.path]):
            from android_reports import expected_tests

        ref = fixtures.load_manifest()["next"]["commit"]
        with tempfile.TemporaryDirectory() as directory:
            source = fixtures.git_show(ref, "examples/compose/" + self.source)
            fixtures.put(Path(directory) / self.source, source)
            names = expected_tests(Path(directory))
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

    def test_companion_verifier_must_be_a_file_at_the_pinned_revision(self):
        ref = self.meta["next"]["ref"]
        command = "python3 -B scripts/verify_compose_consumer.py"
        for kind in (None, "tree"):
            with self.subTest(kind=kind), patch.object(fixtures, "git_object_type", return_value=kind) as lookup:
                with self.assertRaisesRegex(ValueError, "expected git blob"):
                    fixtures.validate_shell_command("verify_companions", command, ref)
                lookup.assert_called_once_with(f"{ref}:scripts/verify_compose_consumer.py")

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
            fixtures.validate_shell_command(
                "usb",
                "adb shell am start -n mobi.parchment.sample/mobi.parchment.GhostActivity",
                ref,
            )
        with self.assertRaisesRegex(ValueError, "applicationId"):
            fixtures.validate_shell_command(
                "usb",
                "adb shell am start -n com.wrong.sample/mobi.parchment.MenuActivity",
                ref,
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
