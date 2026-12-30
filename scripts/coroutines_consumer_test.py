"""Check the bytecode and release classpaths of both plain Kotlin consumers."""

from pathlib import Path
import tempfile
import tomllib
import unittest
from unittest.mock import patch

from verify_compose_consumer import VERSION, verify_coroutines_inputs, verify_coroutines_reader
from verify_compose_consumer_test import ArchiveFixture


CATALOG = Path(__file__).resolve().parents[1] / "gradle/libs.versions.toml"
VERSIONS = tomllib.loads(CATALOG.read_text(encoding="utf-8"))["versions"]
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")
METADATA = {"bundled": "2,2,0", "current": "2,4,0"}
VIEW = "Lmobi/parchment/widget/adapterview/AbstractAdapterView;"
LIST_VIEW = "Lmobi/parchment/widget/adapterview/listview/ListView;"
GRID_VIEW = "Lmobi/parchment/widget/adapterview/gridview/GridView;"
PATTERN_VIEW = "Lmobi/parchment/widget/adapterview/gridpatternview/GridPatternView;"
ALIGNMENT = "Lmobi/parchment/widget/adapterview/SnapAlignment;"
ADAPTER = "Lmobi/parchment/widget/adapterview/AsyncListAdapter;"
CONT = "Lkotlin/coroutines/Continuation;"
CALLS = (
    "       7: invokestatic  #21     // Method mobi/parchment/coroutines/ViewportFlowKt.viewportStates:"
    f"({VIEW})Lkotlinx/coroutines/flow/Flow;",
    "       8: invokestatic  #22     // Method mobi/parchment/coroutines/CheckedItemsFlowKt.checkedItemIds:"
    f"({VIEW})Lkotlinx/coroutines/flow/Flow;",
    "       9: invokestatic  #23     // Method mobi/parchment/coroutines/WorkingRangeFlowKt.workingRangeSnapshots:"
    f"({VIEW})Lkotlinx/coroutines/flow/Flow;",
    "      10: invokestatic  #24     // Method mobi/parchment/coroutines/WorkingRangeFlowKt.workingRangeEvents:"
    f"({VIEW})Lkotlinx/coroutines/flow/Flow;",
    "      11: invokestatic  #25     // Method mobi/parchment/coroutines/AsyncListAdapterAwaitKt.asDiffExecutor:"
    "(Lkotlinx/coroutines/CoroutineDispatcher;)Ljava/util/concurrent/Executor;",
    "      12: invokestatic  #26     // Method mobi/parchment/coroutines/AsyncListAdapterAwaitKt.submitListAndAwait:"
    f"({ADAPTER}Ljava/util/List;{CONT})Ljava/lang/Object;",
    "       3: invokestatic  #31     // Method mobi/parchment/coroutines/ScrollAwaitKt.awaitSmoothScrollToPosition:"
    f"({VIEW}I{CONT})Ljava/lang/Object;",
    "      13: invokestatic  #32     // Method mobi/parchment/coroutines/ScrollAwaitKt.awaitSmoothScrollToItemId:"
    f"({LIST_VIEW}J{ALIGNMENT}{CONT})Ljava/lang/Object;",
    "      14: invokestatic  #33     // Method mobi/parchment/coroutines/ScrollAwaitKt.awaitSmoothScrollToItemId:"
    f"({GRID_VIEW}J{ALIGNMENT}{CONT})Ljava/lang/Object;",
    "      15: invokestatic  #34     // Method mobi/parchment/coroutines/ScrollAwaitKt.awaitSmoothScrollToItemId:"
    f"({PATTERN_VIEW}J{ALIGNMENT}{CONT})Ljava/lang/Object;",
)


def disassembly(version):
    annotation = f"      mv=[{version}]" if version else ""
    return "\n".join((*CALLS, "    kotlin.Metadata(", annotation, "    )"))


class CoroutinesReaderTest(ArchiveFixture):
    def setUp(self):
        super().setUp()
        self.write_aar(["probe/nativeview/ReaderKt.class"])
        self.javap = self.enterContext(patch("verify_compose_consumer.subprocess.check_output"))

    def test_requires_the_native_reader_class_before_javap(self):
        self.write_aar(["probe/shelf/ReaderKt.class"])
        with self.assertRaises(ValueError):
            verify_coroutines_reader(self.library, "bundled")
        self.javap.assert_not_called()

    def test_requires_the_requested_compiler_metadata(self):
        for compiler, expected in METADATA.items():
            for version in (*METADATA.values(), None):
                with self.subTest(compiler=compiler, version=version):
                    self.javap.return_value = disassembly(version)
                    if version == expected:
                        verify_coroutines_reader(self.library, compiler)
                    else:
                        with self.assertRaises(ValueError):
                            verify_coroutines_reader(self.library, compiler)

    def test_requires_all_static_calls_with_exact_owners_and_descriptors(self):
        for call in CALLS:
            mutated = call.replace("(", "(I", 1)
            for replacement in (
                "",
                call.replace("coroutines/", "other/", 1),
                mutated,
                f"       1: ldc  #10    // String {call.strip()}",
            ):
                self.javap.return_value = disassembly(METADATA["bundled"]).replace(call, replacement)
                with self.subTest(call=call, replacement=replacement), self.assertRaises(ValueError):
                    verify_coroutines_reader(self.library, "bundled")

    def test_erased_receivers_and_duplicate_scroll_overloads_cannot_replace_required_calls(self):
        for compiler, metadata in METADATA.items():
            for receiver, substitute in (
                (VIEW, "Ljava/lang/Object;"),
                (ADAPTER, "Ljava/lang/Object;"),
                (LIST_VIEW, GRID_VIEW),
                (GRID_VIEW, PATTERN_VIEW),
                (PATTERN_VIEW, LIST_VIEW),
            ):
                for call in CALLS:
                    if receiver not in call:
                        continue
                    changed = call.replace(receiver, substitute)
                    self.javap.return_value = disassembly(metadata).replace(call, changed)
                    with self.subTest(compiler=compiler, call=call), self.assertRaisesRegex(ValueError, "lacks calls"):
                        verify_coroutines_reader(self.library, compiler)


class CoroutinesInputsTest(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.staged = {}
        for module in ("parchment", "parchment-coroutines"):
            archive = root / f"{module}.aar"
            archive.write_bytes(module.encode())
            self.staged[module] = archive

    def inputs(self, compiler):
        stdlib = VERSIONS["coroutinesStdlib" if compiler == "bundled" else "kotlin"]
        coroutines = VERSIONS["coroutines"]
        lines = []
        for scope in SCOPES:
            for module, archive in self.staged.items():
                lines.append(f"{scope}\tmobi.parchment\t{module}\t{VERSION}\t{archive}")
            lines.extend((
                f"{scope}\torg.jetbrains\tannotations\t23.0.0\tunused",
                f"{scope}\torg.jetbrains.kotlin\tkotlin-stdlib\t{stdlib}\tunused",
                f"{scope}\torg.jetbrains.kotlinx\tkotlinx-coroutines-core-jvm\t{coroutines}\tunused",
            ))
        lines.append(f"releaseRuntimeClasspath\torg.jetbrains.kotlinx\tkotlinx-coroutines-android\t{coroutines}\tunused")
        return lines

    def test_each_compiler_resolves_its_own_stdlib(self):
        for compiler in METADATA:
            lines = self.inputs(compiler)
            verify_coroutines_inputs(lines, self.staged, compiler)
            other = "current" if compiler == "bundled" else "bundled"
            with self.subTest(compiler=other), self.assertRaises(ValueError):
                verify_coroutines_inputs(lines, self.staged, other)

    def test_both_classpaths_are_required(self):
        for scope in SCOPES:
            lines = [line for line in self.inputs("current") if line.startswith(scope)]
            with self.subTest(only=scope), self.assertRaises(ValueError):
                verify_coroutines_inputs(lines, self.staged, "current")

    def test_incomplete_staging_cannot_shrink_the_expected_inputs(self):
        for missing in self.staged:
            staged = self.staged.copy()
            del staged[missing]
            lines = [line for line in self.inputs("bundled") if line.split("\t")[2] != missing]
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                verify_coroutines_inputs(lines, staged, "bundled")

    def test_each_dependency_is_required_once_at_its_exact_version_in_each_scope(self):
        lines = self.inputs("bundled")
        for index, line in enumerate(lines):
            wrong = line.split("\t")
            wrong[3] = "older"
            for replacement in ([], [line, line], ["\t".join(wrong)]):
                with self.subTest(line=line, replacement=replacement), self.assertRaises(ValueError):
                    verify_coroutines_inputs(lines[:index] + replacement + lines[index + 1:], self.staged, "bundled")

    def test_swapped_archives_fail_even_at_matching_coordinates(self):
        lines = self.inputs("current")
        for index, line in enumerate(lines):
            scope, group, module, _, path = line.split("\t")
            if group == "mobi.parchment":
                other = next(archive for name, archive in self.staged.items() if name != module)
                changed = lines.copy()
                changed[index] = line.replace(path, str(other))
                with self.subTest(scope=scope, module=module), self.assertRaises(ValueError):
                    verify_coroutines_inputs(changed, self.staged, "current")

    def test_dispatcher_is_runtime_only_and_unrequested_dependencies_fail(self):
        lines = self.inputs("bundled")
        extras = [lines[-1].replace("releaseRuntimeClasspath", "releaseCompileClasspath")]
        for scope in SCOPES:
            for group, name in (
                ("androidx.lifecycle", "lifecycle-runtime-android"),
                ("androidx.compose.ui", "ui-android"),
                ("androidx.recyclerview", "recyclerview"),
                ("androidx.paging", "paging-common-android"),
                ("other", "unknown"),
            ):
                extras.append(f"{scope}\t{group}\t{name}\t1\tunused")
        for extra in extras:
            with self.subTest(extra=extra), self.assertRaises(ValueError):
                verify_coroutines_inputs(lines + [extra], self.staged, "bundled")
