"""Check that consumer verification catches missing, swapped, and stale artifacts."""

import io
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from verify_compose_consumer import ROOT, VERSION, verify_inputs, verify_library, verify_reader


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

    def test_changed_bytes_fail_even_at_matching_coordinates(self):
        wrong = self.root / "wrong.aar"
        wrong.write_bytes(b"another release")
        first = self.lines[0].replace(str(self.staged["parchment"]), str(wrong))
        with self.assertRaisesRegex(ValueError, "bytes"):
            verify_inputs([first] + self.lines[1:], self.staged)


class ComposeArchiveTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.library = self.root / "test.aar"
        self.filenames = [
            "mobi/parchment/compose/ShelfStateKt.class",
            "mobi/parchment/compose/ParchmentShelfKt.class",
            "META-INF/test.kotlin_module",
        ]

    def write_aar(self, names, layout=True):
        output = io.BytesIO()
        with ZipFile(output, "w") as jar:
            for name in names:
                jar.writestr(name, b"fixture")
        with ZipFile(self.library, "w") as aar:
            aar.writestr("classes.jar", output.getvalue())
            if layout:
                aar.writestr("res/layout/compose_shelf.xml", b"layout")

    def test_missing_bytecode_or_kotlin_metadata_fails(self):
        for missing in self.filenames:
            self.write_aar(set(self.filenames) - {missing})
            with self.subTest(missing=missing), self.assertRaisesRegex(ValueError, "Compose AAR"):
                verify_library(self.library)

    def test_missing_layout_fails_even_with_valid_bytecode(self):
        self.write_aar(self.filenames, layout=False)
        with self.assertRaisesRegex(ValueError, "layout"):
            verify_library(self.library)

    def test_each_staged_source_must_match_the_checkout(self):
        self.write_aar(self.filenames)
        directory = "mobi/parchment/compose"
        sources = ["ShelfState.kt", "ParchmentShelf.kt"]
        for changed in (*sources, None):
            with self.subTest(changed=changed):
                with ZipFile(self.root / "test-sources.jar", "w") as jar:
                    for name in sources:
                        source = ROOT / "compose/src/main/java" / directory / name
                        content = b"obsolete" if name == changed else source.read_bytes()
                        jar.writestr(f"{directory}/{name}", content)
                if changed:
                    with self.assertRaisesRegex(ValueError, "source"):
                        verify_library(self.library)
                else:
                    verify_library(self.library)

    def test_empty_android_project_does_not_count_as_a_consumer(self):
        self.write_aar([])
        with self.assertRaisesRegex(ValueError, "compiled"):
            verify_reader(self.library, "metadata")
        self.write_aar(["probe/shelf/ReaderKt.class"])
        verify_reader(self.library, "pom")
