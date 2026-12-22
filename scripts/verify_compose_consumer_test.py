"""Check that consumer verification catches missing, swapped, and stale artifacts."""

import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

from verify_compose_consumer import (
    VERSION, consume, stage, verify_coroutines, verify_inputs, verify_library, verify_reader, verify_sources,
)


class ComposeInputsTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.staged = {}
        for module in ("parchment", "parchment-compose"):
            archive = self.root / (module + ".aar")
            archive.write_bytes(module.encode())
            self.staged[module] = archive
        self.lines = []
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for module, archive in self.staged.items():
                self.lines.append(f"{scope}\tmobi.parchment\t{module}\t{VERSION}\t{archive}")
            self.lines.append(f"{scope}\tandroidx.compose.ui\tui-android\t1\tunused")
            self.lines.append(f"{scope}\tandroidx.compose.runtime\truntime-android\t1\tunused")
        self.lines.append("releaseRuntimeClasspath\tandroidx.compose.runtime\truntime-saveable-android\t1\tunused")

    def test_fresh_inputs_resolve_both_staged_artifacts(self):
        verify_inputs(self.lines, self.staged)

    @patch.dict("os.environ", {"ORG_GRADLE_PROJECT_pomOnly": "false"})
    @patch("verify_compose_consumer.gradle", side_effect=InterruptedError)
    def test_readers_receive_only_the_requested_metadata_and_exact_aars(self, gradle):
        for archive in self.staged.values():
            for suffix in (".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
            project = self.root / mode
            with self.subTest(mode=mode):
                with self.assertRaises(InterruptedError):
                    consume(project, self.staged, True, mode)
                gradle.assert_called_with(project, True, "recordInputs", "assembleRelease")
                for name, archive in self.staged.items():
                    directory = project / "consumer-maven/mobi/parchment" / name / VERSION
                    expected = (archive, archive.with_suffix(suffix))
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.glob("*")},
                        {p.name: p.read_bytes() for p in expected},
                    )

    @patch("verify_compose_consumer.gradle")
    def test_missing_metadata_cannot_fall_back_to_the_other_format(self, gradle):
        for mode, other in (("metadata", ".pom"), ("pom", ".module")):
            with self.subTest(mode=mode):
                for archive in self.staged.values():
                    archive.with_suffix(other).write_bytes(b"available")
                with self.assertRaisesRegex(FileNotFoundError, "parchment"):
                    consume(self.root / mode, self.staged, True, mode)
                for archive in self.staged.values():
                    archive.with_suffix(other).unlink()
        gradle.assert_not_called()

    @patch("verify_compose_consumer.gradle")
    def test_unknown_or_mismatched_reader_mode_cannot_run_gradle(self, gradle):
        for directory, mode in (("unknown", "unknown"), ("pom", "metadata"), ("metadata", "pom")):
            with self.subTest(directory=directory, mode=mode), self.assertRaisesRegex(ValueError, "mode"):
                consume(self.root / directory, self.staged, True, mode)
        gradle.assert_not_called()

    @patch("verify_compose_consumer.gradle", side_effect=InterruptedError)
    def test_coroutines_projects_only_see_the_requested_module_and_format(self, gradle):
        staged = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        for archive in staged.values():
            for suffix in (".aar", ".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for compiler in ("bundled", "current"):
            for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
                project = self.root / compiler / mode
                with self.subTest(compiler=compiler, mode=mode), self.assertRaises(InterruptedError):
                    consume(project, staged, True, mode, compiler)
                gradle.assert_called_with(project, True, "recordInputs", "assembleRelease")
                repository = project / "consumer-maven/mobi/parchment"
                self.assertEqual({path.name for path in repository.iterdir()}, staged.keys())
                for name, archive in staged.items():
                    directory = repository / name / VERSION
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.iterdir()},
                        {p.name: p.read_bytes() for p in (archive, archive.with_suffix(suffix))},
                    )

    @patch("verify_compose_consumer.gradle")
    def test_wrong_compiler_directory_or_compose_artifact_fails_before_gradle(self, gradle):
        staged = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        for folder, compiler in (("bundled", "other"), ("bundled", "current")):
            with self.subTest(folder=folder, compiler=compiler), self.assertRaisesRegex(ValueError, "compiler"):
                consume(self.root / folder / "metadata", staged, True, "metadata", compiler)
        with self.assertRaisesRegex(ValueError, "artifacts"):
            consume(self.root / "current/metadata", self.staged, True, "metadata", "current")
        gradle.assert_not_called()

    def test_missing_duplicate_wrong_version_and_foreign_inputs_fail(self):
        for index, line in enumerate(self.lines):
            with self.subTest(missing=line), self.assertRaises(ValueError):
                verify_inputs(self.lines[:index] + self.lines[index + 1:], self.staged)
        first = self.lines[0]
        for bad in (first.replace(VERSION, "older"), first.replace("parchment\t", "other\t")):
            with self.subTest(changed=bad), self.assertRaises(ValueError):
                verify_inputs([bad] + self.lines[1:], self.staged)
        with self.assertRaises(ValueError):
            verify_inputs(self.lines + [first], self.staged)

    def test_unrequested_recycler_dependency_fails(self):
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            row = f"{scope}\tandroidx.recyclerview\trecyclerview\t1\tunused"
            with self.subTest(scope=scope), self.assertRaisesRegex(ValueError, "RecyclerView"):
                verify_inputs(self.lines + [row], self.staged)

    def test_example_and_test_dependencies_fail_in_both_scopes(self):
        extras = (
            ("androidx.paging", "paging-common-android", "Paging"),
            ("androidx.compose.foundation", "foundation", "Foundation"),
            ("androidx.compose.foundation", "foundation-android", "Foundation"),
        )
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for group, name, label in extras:
                row = f"{scope}\t{group}\t{name}\t1\tunused"
                with self.subTest(scope=scope, name=name), self.assertRaisesRegex(ValueError, label):
                    verify_inputs(self.lines + [row], self.staged)

    def test_layout_primitives_do_not_imply_full_foundation(self):
        row = "releaseRuntimeClasspath\tandroidx.compose.foundation\tfoundation-layout-android\t1\tunused"
        verify_inputs(self.lines + [row], self.staged)

    def test_changed_bytes_fail_even_at_matching_coordinates(self):
        wrong = self.root / "wrong.aar"
        wrong.write_bytes(b"another release")
        first = self.lines[0].replace(str(self.staged["parchment"]), str(wrong))
        with self.assertRaisesRegex(ValueError, "bytes"):
            verify_inputs([first] + self.lines[1:], self.staged)


class StagedArchivesTest(unittest.TestCase):
    def test_each_staged_companion_must_match_the_release_output(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(patch("verify_compose_consumer.ROOT", root))
        for function in ("gradle", "verify_payload", "verify_library", "verify_coroutines", "verify_coroutines_metadata"):
            self.enterContext(patch(f"verify_compose_consumer.{function}"))
        repository = root / "repository"
        for module in ("compose", "coroutines"):
            name = f"parchment-{module}"
            output = root / module / "build/outputs/aar" / f"{name}-release.aar"
            staged = repository / "mobi/parchment" / name / VERSION / f"{name}-{VERSION}.aar"
            for path in (output, staged):
                path.parent.mkdir(parents=True)
                path.write_bytes(name.encode())
        artifacts = stage(repository, True)
        for module in ("compose", "coroutines"):
            name = f"parchment-{module}"
            artifacts[name].write_bytes(b"wrong release")
            with self.subTest(module=module), self.assertRaisesRegex(ValueError, module):
                stage(repository, True)
            artifacts[name].write_bytes(name.encode())


class ArchiveFixture(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.library = self.root / "test.aar"
        self.layouts = set()

    def write_aar(self, names, omit_layout=None):
        output = io.BytesIO()
        with ZipFile(output, "w") as jar:
            for name in names:
                jar.writestr(name, b"fixture")
        with ZipFile(self.library, "w") as aar:
            aar.writestr("classes.jar", output.getvalue())
            for layout in self.layouts - {omit_layout}:
                aar.writestr(layout, b"layout")

    def write_sources(self, entries, manifest=b"Manifest-Version: 1.0\n"):
        with ZipFile(self.root / "test-sources.jar", "w") as jar:
            jar.writestr("META-INF/MANIFEST.MF", manifest)
            for name, content in entries:
                jar.writestr(name, content)


class CompanionSourcesTest(ArchiveFixture):
    modules = ("compose", "coroutines")

    def setUp(self):
        super().setUp()
        self.enterContext(patch("verify_compose_consumer.ROOT", self.root))
        self.archive = self.root / "test-sources.jar"
        self.source = ("pkg/Host.kt", b"package pkg\n")
        for module in self.modules:
            path = self.root / module / "src/main/kotlin" / self.source[0]
            path.parent.mkdir(parents=True)
            path.write_bytes(self.source[1])

    def test_gradle_manifest_and_empty_directories_are_allowed(self):
        self.write_sources([self.source, ("META-INF/", b""), ("pkg/", b"")], b"Manifest-Version: 1.0\r\n\r\n")
        for module in self.modules:
            with self.subTest(module=module):
                verify_sources(self.archive, module)

    def test_extra_files_and_nonempty_directories_fail(self):
        for name in ("pkg/Host.class", "pkg/Test.java", "META-INF/services/demo", "extra.jar", "pkg/"):
            self.write_sources([self.source, (name, b"binary")])
            for module in self.modules:
                with self.subTest(module=module, name=name), self.assertRaises(ValueError):
                    verify_sources(self.archive, module)

    def test_malformed_directory_names_fail_even_when_empty(self):
        for name in ("/pkg/", "./pkg/", "pkg/../", "pkg//", "pkg\\other/", "C:/pkg/"):
            self.write_sources([self.source, (name, b"")])
            for module in self.modules:
                with self.subTest(module=module, name=name), self.assertRaises(ValueError):
                    verify_sources(self.archive, module)

    def test_manifest_cannot_hide_extra_content(self):
        self.write_sources([self.source], b"Manifest-Version: 1.0\r\n\r\nPK\x03\x04")
        for module in self.modules:
            with self.subTest(module=module), self.assertRaises(ValueError):
                verify_sources(self.archive, module)

    def test_duplicate_directory_or_manifest_fails(self):
        for name in ("pkg/", "META-INF/MANIFEST.MF"):
            with self.assertWarnsRegex(UserWarning, "Duplicate name"):
                self.write_sources([self.source, ("pkg/", b""), (name, b"")])
            for module in self.modules:
                with self.subTest(module=module, name=name), self.assertRaisesRegex(ValueError, "Duplicate"):
                    verify_sources(self.archive, module)


class CoroutinesArchiveTest(ArchiveFixture):
    def setUp(self):
        super().setUp()
        self.enterContext(patch("verify_compose_consumer.ROOT", self.root))
        self.filenames = {
            "mobi/parchment/coroutines/ScrollAwaitKt.class",
            "mobi/parchment/coroutines/ViewportFlowKt.class",
            "META-INF/test.kotlin_module",
        }
        self.entries = {}
        for folder, file in (("java", "ScrollAwait.kt"), ("kotlin", "ViewportFlow.kt")):
            name = f"mobi/parchment/coroutines/{file}"
            source = self.root / "coroutines/src/main" / folder / name
            source.parent.mkdir(parents=True)
            source.write_bytes(name.encode())
            self.entries[name] = source.read_bytes()

    def test_coroutines_archive_needs_no_compose_layouts(self):
        self.write_aar(self.filenames)
        self.write_sources(self.entries.items())
        verify_coroutines(self.library)

    def test_missing_function_class_or_kotlin_metadata_fails(self):
        self.write_sources(self.entries.items())
        for missing in self.filenames:
            self.write_aar(self.filenames - {missing})
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                verify_coroutines(self.library)

    def test_sources_match_both_kotlin_source_roots_exactly(self):
        self.write_aar(self.filenames)
        for name in self.entries:
            self.write_sources((key, data) for key, data in self.entries.items() if key != name)
            with self.subTest(missing=name), self.assertRaisesRegex(ValueError, "source"):
                verify_coroutines(self.library)
            self.write_sources((self.entries | {name: b"old"}).items())
            with self.subTest(stale=name), self.assertRaisesRegex(ValueError, "source"):
                verify_coroutines(self.library)
        self.write_sources((self.entries | {"Unexpected.kt": b"extra"}).items())
        with self.assertRaisesRegex(ValueError, "Unexpected.kt"):
            verify_coroutines(self.library)


class ComposeArchiveTest(ArchiveFixture):
    def setUp(self):
        super().setUp()
        self.filenames = [
            "mobi/parchment/compose/ShelfStateKt.class",
            "mobi/parchment/compose/ParchmentShelfKt.class",
            "mobi/parchment/compose/ParchmentListKt.class",
            "mobi/parchment/compose/ParchmentGridKt.class",
            "mobi/parchment/compose/ParchmentPatternGridKt.class",
            "mobi/parchment/compose/ParchmentMasonryGridKt.class",
            "mobi/parchment/compose/ParchmentJustifiedGridKt.class",
            "mobi/parchment/compose/ParchmentCarouselKt.class",
            "mobi/parchment/compose/ParchmentParallaxKt.class",
            "mobi/parchment/compose/CarouselStyle.class",
            "mobi/parchment/compose/ParallaxLayers.class",
            "META-INF/test.kotlin_module",
        ]
        self.layouts = {
            "res/layout/compose_shelf.xml",
            "res/layout/parchment_compose_list.xml",
            "res/layout/parchment_compose_grid.xml",
            "res/layout/parchment_compose_pattern_grid.xml",
            "res/layout/parchment_compose_pair.xml",
        }

    def test_missing_bytecode_or_kotlin_metadata_fails(self):
        self.write_sources(self.checkout_sources().items())
        for missing in self.filenames:
            self.write_aar(set(self.filenames) - {missing})
            with self.subTest(missing=missing), self.assertRaisesRegex(ValueError, "Compose AAR"):
                verify_library(self.library)

    def test_duplicate_entries_in_either_archive_fail(self):
        self.write_sources(self.checkout_sources().items())
        for name in ("classes.jar", *self.layouts):
            with self.subTest(name=name):
                self.write_aar(self.filenames)
                with ZipFile(self.library, "a") as archive, self.assertWarnsRegex(UserWarning, "Duplicate name"):
                    archive.writestr(name, archive.read(name))
                with self.assertRaisesRegex(ValueError, "Duplicate"):
                    verify_library(self.library)
        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            self.write_aar([*self.filenames, self.filenames[0]])
        with self.assertRaisesRegex(ValueError, "Duplicate.*classes.jar"):
            verify_library(self.library)

    def test_corrupt_unused_entry_fails_before_resolution(self):
        self.write_sources(self.checkout_sources().items())
        with ZipFile(self.library, "a") as archive:
            archive.writestr("extra", b"original-payload")
        self.library.write_bytes(self.library.read_bytes().replace(b"original-payload", b"modified-payload"))
        with self.assertRaisesRegex(ValueError, "corrupt"):
            verify_library(self.library)

    @patch("verify_compose_consumer.subprocess.check_output", return_value="")
    def test_duplicate_reader_fails_before_javap(self, javap):
        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            self.write_aar(["probe/shelf/ReaderKt.class"] * 2)
        with self.assertRaisesRegex(ValueError, "Duplicate.*classes.jar"):
            verify_reader(self.library, "metadata")
        javap.assert_not_called()

    def test_missing_layout_fails_even_with_valid_bytecode(self):
        self.write_sources(self.checkout_sources().items())
        for missing in self.layouts:
            self.write_aar(self.filenames, omit_layout=missing)
            with self.subTest(missing=missing), self.assertRaisesRegex(ValueError, "layout"):
                verify_library(self.library)

    def checkout_sources(self):
        self.enterContext(patch("verify_compose_consumer.ROOT", self.root))
        self.write_aar(self.filenames)
        checkout = self.root / "compose/src"
        entries = {}
        for folder, name in (
            ("main/java", "mobi/parchment/compose/ShelfState.kt"),
            ("main/java", "mobi/parchment/compose/ParchmentShelf.kt"),
            ("main/kotlin", "other/NewHost.kt"),
            ("release/kotlin", "other/ReleaseOnly.kt"),
            ("release/java", "other/ReleaseHost.kt"),
            ("test/java", "other/UnitTest.kt"),
        ):
            source = checkout / folder / name
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_bytes(name.encode())
            if not folder.startswith("test/"):
                entries[name] = source.read_bytes()

        return entries

    def test_release_sources_have_exact_paths_and_bytes(self):
        entries = self.checkout_sources()
        self.write_sources(entries.items())
        verify_library(self.library)
        for name in entries:
            with self.subTest(stale=name):
                self.write_sources((entries | {name: b"old"}).items())
                with self.assertRaisesRegex(ValueError, "source"):
                    verify_library(self.library)
            with self.subTest(missing=name):
                self.write_sources((key, data) for key, data in entries.items() if key != name)
                with self.assertRaisesRegex(ValueError, "source"):
                    verify_library(self.library)

    def test_extra_or_duplicate_source_jar_entry_fails(self):
        entries = self.checkout_sources()
        self.write_sources((entries | {"Unexpected.kt": b"extra"}).items())
        with self.subTest(extra=True), self.assertRaisesRegex(ValueError, "Unexpected.kt"):
            verify_library(self.library)
        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            self.write_sources([*entries.items(), ("other/NewHost.kt", entries["other/NewHost.kt"])])
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            verify_library(self.library)

    def test_checkout_collision_fails_even_when_jar_contains_one_copy(self):
        entries = self.checkout_sources()
        self.write_sources(entries.items())
        source = self.root / "compose/src/main/java/other/NewHost.kt"
        source.parent.mkdir(parents=True)
        source.write_bytes(b"another file")
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            verify_library(self.library)

    def test_empty_source_tree_and_empty_jar_do_not_pass(self):
        self.write_aar(self.filenames)
        self.write_sources([])
        with patch("verify_compose_consumer.ROOT", self.root), self.assertRaisesRegex(ValueError, "source"):
            verify_library(self.library)

    def test_empty_android_project_does_not_count_as_a_consumer(self):
        self.write_aar([])
        with self.assertRaisesRegex(ValueError, "compiled"):
            verify_reader(self.library, "metadata")

    @patch("verify_compose_consumer.subprocess.check_output")
    def test_compiled_reader_must_call_every_host_and_saver(self, javap):
        self.write_aar(["probe/shelf/ReaderKt.class"])
        calls = {
            "ShelfStateKt.rememberShelfStateStore",
            "ParchmentShelfKt.ParchmentShelf",
            "ParchmentListKt.ParchmentList",
            "ParchmentGridKt.ParchmentGrid",
            "ParchmentPatternGridKt.ParchmentPatternGrid",
            "ParchmentMasonryGridKt.ParchmentMasonryGrid",
            "ParchmentJustifiedGridKt.ParchmentJustifiedGrid",
            "ParchmentCarouselKt.ParchmentCarousel",
            "ParchmentParallaxKt.ParchmentParallax",
        }
        for missing in [None, *calls]:
            javap.return_value = "\n".join(
                f"  24: invokestatic #81   // Method mobi/parchment/compose/{call}:()V"
                for call in calls - {missing}
            )
            if missing is not None:
                javap.return_value += (
                    f"\n  50: ldc #87  // String invokestatic #17  // Method mobi/parchment/compose/{missing}:()V"
                )
            for mode in ("metadata", "pom"):
                with self.subTest(mode=mode, missing=missing):
                    if missing is None:
                        verify_reader(self.library, mode)
                    else:
                        with self.assertRaisesRegex(ValueError, missing):
                            verify_reader(self.library, mode)
