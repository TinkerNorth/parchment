# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for the Compose compiler stability and skippability metrics gate."""
from __future__ import annotations

from dataclasses import FrozenInstanceError
import io
import json
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

from check_compose_metrics import (
    check_metrics,
    discover_reports,
    load_allowlist,
    load_public_classes,
    load_public_classes_from_archive,
    parse_classes_report,
    parse_composables_report,
)

SCRIPT_PATH = Path(__file__).resolve().with_name("check_compose_metrics.py")

CLEAN_CLASSES_TXT = """\
stable class CarouselStyle {
  stable val itemSpacingDp: Float
  stable val peekFraction: Float
  <runtime stability> = Stable
}
stable class ShelfState {
  stable val firstVisibleIndex: Int
  <runtime stability> = Stable
}
internal unstable class InternalBridgeHolder {
  unstable val rawViews: MutableList<Any>
  <runtime stability> = Unstable
}
private unstable class PrivateScratchCache {
  unstable val entries: HashMap<Int, String>
  <runtime stability> = Unstable
}
"""

CLEAN_COMPOSABLES_TXT = """\
restartable skippable scheme("[androidx.compose.ui.UiComposable]") fun ParchmentList(
  stable items: List<String>
  stable modifier: Modifier? = @static Companion
  stable content: Function2<String, Composer, Int, Unit>
)
restartable skippable scheme("[androidx.compose.ui.UiComposable]") fun <T> ParchmentGrid(
  stable items: List<T>
  stable columns: Int
  unused stable debugTag: String? = @static null
)
inline fun ParchmentInlineHelper(
  stable count: Int
)
internal restartable fun InternalUnoptimizedPreview(
  unstable holder: InternalBridgeHolder
)
private restartable fun PrivatePreviewHelper(
  unstable raw: MutableList<String>
)
"""


class ComposeMetricsTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def _write_reports(self, classes_text=CLEAN_CLASSES_TXT, composables_text=CLEAN_COMPOSABLES_TXT):
        report_dir = self.root / "compose_metrics"
        report_dir.mkdir(parents=True, exist_ok=True)
        if classes_text is not None:
            (report_dir / "compose_release-classes.txt").write_text(classes_text, encoding="utf-8")
        if composables_text is not None:
            (report_dir / "compose_release-composables.txt").write_text(composables_text, encoding="utf-8")
        return report_dir

    def test_clean_reports_pass_and_ignore_non_public_unstable_declarations_by_default(self):
        report_dir = self._write_reports()
        report = discover_reports(report_dir)
        result = check_metrics(report)
        self.assertEqual(result.violations, ())
        self.assertEqual(len(result.public_classes), 2)
        self.assertEqual(len(result.unstable_classes), 0)
        self.assertEqual(len(result.public_composables), 3)
        self.assertEqual(len(result.restartable_public_composables), 2)
        self.assertEqual(
            result.summary(),
            "Public declarations | classes 2 (0 unstable) | composables 3 | skippable among restartable 2/2 (100%)",
        )
        with self.assertRaises(FrozenInstanceError):
            result.violations = ()  # type: ignore[misc]

    def test_wrong_compilation_reports_cannot_pass_an_archive_gate(self):
        report = discover_reports(self._write_reports())
        for kind in ("classes", "composables"):
            with self.subTest(kind=kind):
                result = check_metrics(report, **{"public_" + kind: frozenset({"only.in.release"})})
                self.assertEqual(1, len(result.violations))
                self.assertIn(f"no matching public {kind}", result.violations[0])

    def test_include_non_public_catches_internal_and_private_instability(self):
        report_dir = self._write_reports()
        report = discover_reports(report_dir)
        result = check_metrics(report, include_non_public=True)
        self.assertEqual(
            result.summary(),
            "All named declarations | classes 4 (2 unstable) | composables 5 | skippable among restartable 2/4 (50%)",
        )
        self.assertGreaterEqual(len(result.violations), 4)
        joined = "\n".join(result.violations)
        self.assertIn("InternalBridgeHolder", joined)
        self.assertIn("PrivateScratchCache", joined)
        self.assertIn("InternalUnoptimizedPreview", joined)
        self.assertIn("PrivatePreviewHelper", joined)

    def test_no_restartable_composables_has_no_percentage(self):
        report = discover_reports(self._write_reports(composables_text="fun rememberState(): ShelfState\n"))
        result = check_metrics(report)
        self.assertEqual(result.violations, ())
        self.assertEqual(
            result.summary(),
            "Public declarations | classes 2 (0 unstable) | composables 1 | skippable among restartable 0/0 (n/a)",
        )

    def test_empty_or_incomplete_report_directory_fails_closed(self):
        empty_dir = self.root / "empty"
        empty_dir.mkdir()
        with self.assertRaisesRegex(ValueError, "classes.txt"):
            discover_reports(empty_dir)

        missing_dir = self.root / "does-not-exist"
        with self.assertRaisesRegex(ValueError, "directory"):
            discover_reports(missing_dir)

        only_classes = self._write_reports(classes_text=CLEAN_CLASSES_TXT, composables_text=None)
        with self.assertRaisesRegex(ValueError, "composables.txt"):
            discover_reports(only_classes)

        only_composables_dir = self.root / "only_composables"
        only_composables_dir.mkdir()
        (only_composables_dir / "mod-composables.txt").write_text(CLEAN_COMPOSABLES_TXT, encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "classes.txt"):
            discover_reports(only_composables_dir)

        blank_composables = self._write_reports(classes_text=CLEAN_CLASSES_TXT, composables_text="\n  \n")
        with self.assertRaisesRegex(ValueError, "zero composables"):
            discover_reports(blank_composables)

    def test_unstable_public_class_fails_unless_explicitly_allowlisted(self):
        unstable_classes = CLEAN_CLASSES_TXT + (
            "unstable class MutableAdapterState {\n"
            "  unstable val items: MutableList<String>\n"
            "  <runtime stability> = Unstable\n"
            "}\n"
        )
        report_dir = self._write_reports(classes_text=unstable_classes)
        report = discover_reports(report_dir)
        result = check_metrics(report)
        self.assertEqual(len(result.unstable_classes), 1)
        self.assertEqual(len(result.violations), 1)
        self.assertIn("MutableAdapterState", result.violations[0])
        self.assertIn("unstable val items", result.violations[0])
        self.assertEqual(
            result.summary(),
            "Public declarations | classes 3 (1 unstable) | composables 3 | skippable among restartable 2/2 (100%)",
        )

        allowlist_file = self.root / "allowlist.txt"
        allowlist_file.write_text("# Documented Java interop\nMutableAdapterState\n", encoding="utf-8")
        allowlist = load_allowlist(allowlist_file)
        allowed_result = check_metrics(report, allowlist=allowlist)
        self.assertEqual(allowed_result.violations, ())

    def test_unskippable_public_composable_fails(self):
        composables = CLEAN_COMPOSABLES_TXT + (
            'restartable scheme("[androidx.compose.ui.UiComposable]") fun ParchmentBrokenRow(\n'
            "  stable title: String\n"
            ")\n"
        )
        report_dir = self._write_reports(composables_text=composables)
        report = discover_reports(report_dir)
        result = check_metrics(report)
        self.assertEqual(len(result.violations), 1)
        self.assertIn("ParchmentBrokenRow", result.violations[0])
        self.assertIn("non-skippable", result.violations[0])
        self.assertIn("skippable among restartable 2/3 (66.7%)", result.summary())

    def test_unstable_parameter_on_public_composable_fails_even_when_strong_skipping_marks_skippable(self):
        composables = CLEAN_COMPOSABLES_TXT + (
            'restartable skippable scheme("[androidx.compose.ui.UiComposable]") fun ParchmentStrongSkipped(\n'
            "  stable title: String\n"
            "  unstable items: MutableList<String>\n"
            ")\n"
        )
        report_dir = self._write_reports(composables_text=composables)
        report = discover_reports(report_dir)
        result = check_metrics(report)
        self.assertEqual(len(result.violations), 1)
        self.assertIn("ParchmentStrongSkipped", result.violations[0])
        self.assertIn("items", result.violations[0])

    def test_single_line_generic_and_malformed_reports_are_parsed_strictly(self):
        composables = parse_composables_report(
            'restartable skippable scheme("[androidx.compose.ui.UiComposable]") '
            "fun SingleLine(stable a: Map<String, List<Int>>, unstable b: MutableList<String>): Unit\n"
            "restartable skippable fun NoArgs()\n"
            'restartable skippable scheme("[androidx.compose.ui.UiComposable]") fun WithReceiverAndDefaults(\n'
            "  stable <this>: ParchmentScope\n"
            "  stable state: ShelfState? = @dynamic rememberShelfState(0, 0, %composer, 0, 3)\n"
            "  unused viewType: Int\n"
            ")\n"
        )
        self.assertEqual(len(composables), 3)
        self.assertEqual([p.name for p in composables[0].params], ["a", "b"])
        self.assertEqual([p.stability for p in composables[0].params], ["stable", "unstable"])
        self.assertEqual(composables[0].return_type, "Unit")
        self.assertEqual(composables[1].params, ())
        self.assertEqual([p.name for p in composables[2].params], ["<this>", "state", "viewType"])
        self.assertTrue(composables[2].params[2].unused)
        self.assertEqual(composables[2].params[2].stability, "unused")

        with self.assertRaisesRegex(ValueError, "Unclosed class block"):
            parse_classes_report("stable class Truncated {\n  stable val x: Int\n")
        with self.assertRaisesRegex(ValueError, "Unclosed composable"):
            parse_composables_report("restartable skippable fun Truncated(\n  stable x: Int\n")
        with self.assertRaisesRegex(ValueError, "Unrecognized class report line"):
            parse_classes_report("garbage line here\n")
        with self.assertRaisesRegex(ValueError, "Unrecognized composable report line"):
            parse_composables_report("garbage line here\n")

    def test_cli_exit_codes_and_isolated_execution(self):
        clean_dir = self._write_reports()
        ok_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(SCRIPT_PATH), str(clean_dir)],
            text=True,
            capture_output=True,
        )
        self.assertEqual(ok_proc.returncode, 0, ok_proc.stderr)
        self.assertEqual(
            ok_proc.stdout.strip(),
            "Public declarations | classes 2 (0 unstable) | composables 3 | skippable among restartable 2/2 (100%)",
        )

        bad_dir = self._write_reports(
            classes_text="unstable class BadPublic {\n  unstable val x: Any\n}\n",
        )
        bad_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(SCRIPT_PATH), str(bad_dir)],
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(bad_proc.returncode, 0)
        self.assertIn("BadPublic", bad_proc.stderr)

        empty_dir = self.root / "cli_empty"
        empty_dir.mkdir()
        empty_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(SCRIPT_PATH), str(empty_dir)],
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(empty_proc.returncode, 0)
        self.assertIn("classes.txt", empty_proc.stderr)

    def test_kotlin_24_open_override_final_composables_and_blank_runtime_stability(self):
        classes_text = (
            "stable class EmptyRuntimeStability {\n"
            "  stable val id: Int\n"
            "  <runtime stability> = \n"
            "}\n"
            "stable class BareEqualsRuntimeStability {\n"
            "  <runtime stability> =\n"
            "}\n"
        )
        composables_text = (
            'restartable skippable open scheme("[androidx.compose.ui.UiComposable]") fun OpenHost(\n'
            "  stable count: Int\n"
            ")\n"
            'restartable skippable override fun OverrideHost(stable title: String)\n'
            'restartable skippable final fun FinalHost(stable flag: Boolean)\n'
        )
        classes = parse_classes_report(classes_text)
        self.assertEqual(len(classes), 2)
        self.assertEqual(classes[0].fields, ("stable val id: Int",))
        self.assertIsNone(classes[0].runtime_stability)
        self.assertEqual(classes[1].fields, ())
        self.assertIsNone(classes[1].runtime_stability)

        composables = parse_composables_report(composables_text)
        self.assertEqual([c.name for c in composables], ["OpenHost", "OverrideHost", "FinalHost"])
        self.assertTrue(all(c.restartable and c.skippable for c in composables))

        report_dir = self._write_reports(classes_text=classes_text, composables_text=composables_text)
        result = check_metrics(discover_reports(report_dir))
        self.assertEqual(result.violations, ())
        self.assertEqual(
            result.summary(),
            "Public declarations | classes 2 (0 unstable) | composables 3 | skippable among restartable 3/3 (100%)",
        )

    def _minimal_classfile(self, internal_name: str, access_flags: int) -> bytes:
        name_bytes = internal_name.encode("utf-8")
        out = bytearray()
        out.extend(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, 3))
        # #1 CONSTANT_Utf8
        out.extend(struct.pack(">BH", 1, len(name_bytes)))
        out.extend(name_bytes)
        # #2 CONSTANT_Class -> #1
        out.extend(struct.pack(">BH", 7, 1))
        # access_flags, this_class=#2, super_class=0, interfaces=0, fields=0, methods=0, attrs=0
        out.extend(struct.pack(">HHHHHHH", access_flags, 2, 0, 0, 0, 0, 0))
        return bytes(out)

    def test_public_classes_file_and_archive_filter_unqualified_internal_classes(self):
        # Kotlin 2.4.21 omits `internal` on classes in *-classes.txt.
        classes_text = (
            "stable class CarouselStyle {\n"
            "  stable val itemSpacingDp: Float\n"
            "  <runtime stability> = Stable\n"
            "}\n"
            "unstable class InternalScrollEngine {\n"
            "  unstable val scratch: MutableList<Int>\n"
            "  <runtime stability> = \n"
            "}\n"
        )
        report_dir = self._write_reports(classes_text=classes_text)
        report = discover_reports(report_dir)

        # Without public-class filter or allowlist, fail closed on unqualified unstable class.
        unfiltered = check_metrics(report)
        self.assertEqual(len(unfiltered.violations), 1)
        self.assertIn("InternalScrollEngine", unfiltered.violations[0])

        # With --public-classes file containing only the real public API class, passes cleanly.
        pub_file = self.root / "public-classes.txt"
        pub_file.write_text("# Public Compose API\nmobi.parchment.compose.CarouselStyle\n", encoding="utf-8")
        public_set = load_public_classes(pub_file)
        filtered = check_metrics(report, public_classes=public_set)
        self.assertEqual(filtered.violations, ())
        self.assertEqual(
            filtered.summary(),
            "Public declarations | classes 1 (0 unstable) | composables 3 | skippable among restartable 2/2 (100%)",
        )

        # Empty or missing public-classes file fails closed.
        empty_pub = self.root / "empty-public.txt"
        empty_pub.write_text("# comment only\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "zero class"):
            load_public_classes(empty_pub)
        with self.assertRaisesRegex(ValueError, "does not exist"):
            load_public_classes(self.root / "missing-public.txt")

        # --archive filters against compiled non-synthetic ACC_PUBLIC classes in AAR classes.jar.
        classes_jar_buf = io.BytesIO()
        with ZipFile(classes_jar_buf, "w") as jar:
            jar.writestr(
                "mobi/parchment/compose/CarouselStyle.class",
                self._minimal_classfile("mobi/parchment/compose/CarouselStyle", 0x0021),
            )
            jar.writestr(
                "mobi/parchment/compose/InternalScrollEngine.class",
                self._minimal_classfile("mobi/parchment/compose/InternalScrollEngine", 0x0020),
            )
            jar.writestr(
                "mobi/parchment/compose/SyntheticHelper.class",
                self._minimal_classfile("mobi/parchment/compose/SyntheticHelper", 0x1021),
            )
        aar_path = self.root / "compose-release.aar"
        with ZipFile(aar_path, "w") as aar:
            aar.writestr("classes.jar", classes_jar_buf.getvalue())
        archive_public = load_public_classes_from_archive(aar_path)
        self.assertIn("CarouselStyle", archive_public)
        self.assertNotIn("InternalScrollEngine", archive_public)
        self.assertNotIn("SyntheticHelper", archive_public)
        archive_filtered = check_metrics(report, public_classes=archive_public)
        self.assertEqual(archive_filtered.violations, ())

        # CLI smoke checks for --public-classes and --archive under python3 -I -B.
        for extra_args in (["--public-classes", str(pub_file)], ["--archive", str(aar_path)]):
            proc = subprocess.run(
                [sys.executable, "-I", "-B", str(SCRIPT_PATH), str(report_dir), *extra_args],
                text=True,
                capture_output=True,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertEqual(
                proc.stdout.strip(),
                "Public declarations | classes 1 (0 unstable) | composables 3 | skippable among restartable 2/2 (100%)",
            )

    def test_strong_skipping_unqualified_runtime_param_fails_unless_allowlisted(self):
        composables_text = (
            'restartable skippable scheme("[androidx.compose.ui.UiComposable]") '
            "fun mobi.parchment.compose.lazy.LazyParchmentCardDeck(\n"
            "  stable count: Int\n"
            "  allowedDirections: Set<ParchmentCardSwipeDirection>? = @dynamic <expression>\n"
            "  unused debugLabel: String? = @static null\n"
            ")\n"
        )
        composables = parse_composables_report(composables_text)
        self.assertEqual(len(composables), 1)
        self.assertEqual(composables[0].params[0].stability, "stable")
        self.assertEqual(composables[0].params[1].stability, "runtime")
        self.assertEqual(composables[0].params[1].name, "allowedDirections")
        self.assertTrue(composables[0].params[2].unused)

        report_dir = self._write_reports(composables_text=composables_text)
        report = discover_reports(report_dir)
        failed = check_metrics(report)
        self.assertEqual(len(failed.violations), 1)
        self.assertIn("LazyParchmentCardDeck", failed.violations[0])
        self.assertIn("allowedDirections", failed.violations[0])

        allowlist_path = Path(__file__).resolve().parents[1] / "checks/compose-metrics/allowlist.txt"
        self.assertTrue(allowlist_path.is_file())
        checked_in_allowlist = load_allowlist(allowlist_path)
        deck = "mobi.parchment.compose.lazy.LazyParchmentCardDeck"
        self.assertEqual(frozenset(), checked_in_allowlist)
        self.assertEqual(failed.violations, check_metrics(report, allowlist=checked_in_allowlist).violations)
        passed = check_metrics(report, allowlist=frozenset({deck}))
        self.assertEqual(passed.violations, ())


def _compose_class(name: str, *, public: bool) -> bytes:
    """Minimal Kotlin class with a Compose stability field and two overloads on the public type."""
    pool: list[bytes] = []

    def utf8(value: str) -> int:
        raw = value.encode("utf-8")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    pool.append(struct.pack(">BH", 7, utf8(name)))
    members = bytearray(struct.pack(">HHHHH", 1, 0x19, utf8("$stable"), utf8("I"), 0))
    methods = ("", "[ILjava/lang/String;") if public else ()
    members.extend(struct.pack(">H", len(methods)))
    for args in methods:
        desc = f"({args}Landroidx/compose/runtime/Composer;I)V"
        members.extend(struct.pack(">HHHH", 0x09, utf8("Tile-abc"), utf8(desc), 0))
    attr = utf8("RuntimeVisibleAnnotations")
    annotation = utf8("Lkotlin/Metadata;")
    members.extend(struct.pack(">HHIHHH", 1, attr, 6, 1, annotation, 0))
    return (
        struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1)
        + b"".join(pool)
        + struct.pack(">HHHH", 0x21 if public else 0x20, 2, 0, 0)
        + members
    )


class CompleteComposeMetricsTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.archive = self.root / "compose-native.aar"
        classes = io.BytesIO()
        with ZipFile(classes, "w") as jar:
            for name in ("demo/Style", "demo/Scratch"):
                jar.writestr(f"{name}.class", _compose_class(name, public=name == "demo/Style"))
        with ZipFile(self.archive, "w") as aar:
            aar.writestr("classes.jar", classes.getvalue())

        self.classes = self.root / "parchment-compose-native-classes.txt"
        self.composables = self.root / "parchment-compose-native-composables.txt"
        self.csv = self.root / "parchment-compose-native-composables.csv"
        self.module = self.root / "release/parchment-compose-native-module.json"
        self.module.parent.mkdir()
        self.class_text = "stable class demo.Style {\n}\nunstable class demo.Scratch {\n}\n"
        self.first = "restartable skippable fun demo.Style.Tile()\n"
        self.second = "fun demo.Style.Tile(stable ids: IntArray, stable title: String)\n"
        self.classes.write_text(self.class_text, encoding="utf-8")
        self.composables.write_text(self.first + self.second, encoding="utf-8")
        self.csv.write_text(
            "package,name,composable,skippable,restartable,readonly,inline,isLambda,\n"
            "demo.Style.Tile,Tile,1,1,1,0,0,0,\n"
            "demo.Style.Tile,Tile,1,0,0,0,0,0,\n", encoding="utf-8",
        )
        self.totals = {
            "totalClasses": 2, "effectivelyStableClasses": 1,
            "inferredUnstableClasses": 1, "inferredUncertainClasses": 0,
            "totalComposables": 3,  # Includes lambdas absent from the named reports.
            "skippableComposables": 1, "restartableComposables": 2, "readonlyComposables": 0,
        }
        self.module.write_text(json.dumps(self.totals), encoding="utf-8")

    def run_checker(self, *extra, complete=True, archive=True):
        command = [sys.executable, "-I", "-B", str(SCRIPT_PATH), str(self.root)]
        if archive:
            command.extend(["--archive", str(self.archive)])
        if complete:
            command.append("--require-complete")
        return subprocess.run([*command, *extra], text=True, capture_output=True, timeout=15)

    def assert_incomplete(self, reason, *args, **kwargs):
        process = self.run_checker(*args, **kwargs)
        self.assertEqual(process.returncode, 1, process.stderr)
        self.assertIn(reason, process.stderr)

    def test_complete_report_checks_all_class_names_and_public_overloads(self):
        process = self.run_checker()
        self.assertEqual(process.returncode, 0, process.stderr)
        self.assertIn("classes 1 (0 unstable) | composables 2", process.stdout)

    def test_partial_reports_only_pass_without_complete_mode(self):
        self.classes.write_text("stable class demo.Style {\n}\n", encoding="utf-8")
        self.composables.write_text(self.first, encoding="utf-8")
        process = self.run_checker(complete=False)
        self.assertEqual(process.returncode, 0, process.stderr)
        self.assert_incomplete("totalClasses")

    def test_release_metadata_must_match_actual_class_counts(self):
        for key, value in (
            ("totalClasses", 2.0), ("totalClasses", 3), ("effectivelyStableClasses", True),
            ("inferredUnstableClasses", 0), ("inferredUncertainClasses", -1),
        ):
            with self.subTest(key=key, value=value):
                self.module.write_text(json.dumps({**self.totals, key: value}), encoding="utf-8")
                self.assert_incomplete(key)
        for value in (True, 1, 3.0):
            with self.subTest(totalComposables=value):
                metrics = {**self.totals, "totalComposables": value}
                self.module.write_text(json.dumps(metrics), encoding="utf-8")
                self.assert_incomplete("totalComposables")
        self.module.rename(self.root / self.module.name)
        self.assert_incomplete("release")

    def test_composable_flags_must_be_possible_with_unnamed_lambdas(self):
        for key, value in (
            ("skippableComposables", 0), ("skippableComposables", 3),
            ("restartableComposables", 0), ("readonlyComposables", 2),
            ("readonlyComposables", False), ("restartableComposables", None),
        ):
            with self.subTest(key=key, value=value):
                self.module.write_text(json.dumps({**self.totals, key: value}), encoding="utf-8")
                self.assert_incomplete(key)

    def test_replaced_duplicate_and_hidden_class_entries_fail(self):
        for replacement in ("demo.Other", "demo.Style"):
            with self.subTest(replacement=replacement):
                self.classes.write_text(self.class_text.replace("demo.Scratch", replacement), encoding="utf-8")
                self.assert_incomplete("demo.Scratch")
        self.classes.write_text("private " + self.class_text, encoding="utf-8")
        self.assert_incomplete("demo.Style")

    def test_missing_overload_or_same_name_replacement_fails_even_when_csv_agrees(self):
        self.composables.write_text(self.first, encoding="utf-8")
        self.csv.write_text("\n".join(self.csv.read_text(encoding="utf-8").splitlines()[:2]), encoding="utf-8")
        self.assert_incomplete("demo.Style.Tile")
        self.composables.write_text(self.first + "fun demo.Style.Tile()\n", encoding="utf-8")
        with self.csv.open("a", encoding="utf-8") as output:
            output.write("\ndemo.Style.Tile,Tile,1,0,0,0,0,0,\n")
        self.assert_incomplete("demo.Style.Tile")

    def test_wrong_named_report_or_csv_is_rejected(self):
        self.csv.write_text(self.csv.read_text(encoding="utf-8").replace("1,1,1", "1,0,1"), encoding="utf-8")
        self.assert_incomplete("csv")
        self.classes.rename(self.root / "showcase-classes.txt")
        self.assert_incomplete("parchment-compose-native-classes.txt")

    def test_complete_mode_cannot_narrow_or_omit_archive_checks(self):
        self.assert_incomplete("--archive", archive=False)
        self.assert_incomplete("--public-classes", "--public-classes", str(self.classes))
        self.assert_incomplete("--include-non-public", "--include-non-public")
