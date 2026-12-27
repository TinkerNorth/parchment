# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for the pure-Python AAR baseline-prof.txt and lint.jar verifier."""
from __future__ import annotations

from dataclasses import FrozenInstanceError
import io
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_aar_extras import (
    ISSUE_REGISTRY_SERVICE,
    check_baseline_profile,
    check_embedded_lint_jar,
    parse_class_methods,
)

SCRIPT_PATH = Path(__file__).resolve().with_name("check_aar_extras.py")


def _utf8_cp(text: str) -> bytes:
    raw = text.encode("utf-8")
    return struct.pack(">BH", 1, len(raw)) + raw


def _class_bytes(
    internal_name: str,
    methods: tuple[tuple[str, str], ...] = (("<init>", "()V"),),
) -> bytes:
    """Build a valid JVMS v61 classfile declaring the given (name, descriptor) methods."""
    pool: list[bytes] = []

    def add_utf8(value: str) -> int:
        pool.append(_utf8_cp(value))
        return len(pool)

    def add_class(name: str) -> int:
        name_idx = add_utf8(name)
        pool.append(struct.pack(">BH", 7, name_idx))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")
    encoded_methods = bytearray()
    for method_name, method_desc in methods:
        name_idx = add_utf8(method_name)
        desc_idx = add_utf8(method_desc)
        encoded_methods.extend(struct.pack(">HHHH", 0x0001, name_idx, desc_idx, 0))

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHH", 0x0021, this_idx, super_idx, 0))  # flags, this, super, ifaces=0
    out.extend(struct.pack(">H", 0))  # fields=0
    out.extend(struct.pack(">H", len(methods)))
    out.extend(encoded_methods)
    out.extend(struct.pack(">H", 0))  # class attrs=0
    return bytes(out)


def _minimal_class_bytes(internal_name: str = "mobi/parchment/Stub") -> bytes:
    return _class_bytes(internal_name)


def _make_jar_bytes(entries: dict[str, bytes | str]) -> bytes:
    buf = io.BytesIO()
    with ZipFile(buf, "w") as jar:
        for name, content in entries.items():
            jar.writestr(name, content)
    return buf.getvalue()


class CheckAarExtrasTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def _write_aar(
        self,
        name: str = "parchment-release.aar",
        *,
        classes: tuple[str, ...] | dict[str, tuple[tuple[str, str], ...]] | None = None,
        baseline_prof: str | None = None,
        startup_prof: str | None = None,
        lint_entries: dict[str, bytes | str] | None = None,
        raw_lint_bytes: bytes | None = None,
        include_classes_jar: bool = True,
    ) -> Path:
        if classes is None:
            class_map: dict[str, tuple[tuple[str, str], ...]] = {
                "mobi/parchment/widget/adapterview/ListView.class": (
                    ("<init>", "(Landroid/content/Context;)V"),
                    ("onMeasure", "(II)V"),
                    ("onLayout", "(ZIIII)V"),
                ),
                "mobi/parchment/widget/adapterview/GridPatternView.class": (
                    ("<init>", "(Landroid/content/Context;)V"),
                    ("onLayout", "(ZIIII)V"),
                ),
                "mobi/parchment/widget/adapterview/ListView$SavedState.class": (
                    ("<init>", "()V"),
                ),
            }
        elif isinstance(classes, dict):
            class_map = classes
        else:
            class_map = {
                cls: (
                    ("<init>", "(Landroid/content/Context;)V"),
                    ("onMeasure", "(II)V"),
                    ("onLayout", "(ZIIII)V"),
                )
                for cls in classes
            }
        aar_path = self.root / name
        with ZipFile(aar_path, "w") as aar:
            aar.writestr("AndroidManifest.xml", "<manifest package='mobi.parchment'/>")
            if include_classes_jar:
                aar.writestr(
                    "classes.jar",
                    _make_jar_bytes(
                        {
                            cls: _class_bytes(cls.removesuffix(".class"), methods)
                            for cls, methods in class_map.items()
                        }
                    ),
                )
            if baseline_prof is not None:
                aar.writestr("baseline-prof.txt", baseline_prof)
            if startup_prof is not None:
                aar.writestr("startup-prof.txt", startup_prof)
            if raw_lint_bytes is not None:
                aar.writestr("lint.jar", raw_lint_bytes)
            elif lint_entries is not None:
                aar.writestr("lint.jar", _make_jar_bytes(lint_entries))
        return aar_path

    def _valid_profile(self) -> str:
        return (
            "# Generated Parchment baseline profile\n"
            "\n"
            "Lmobi/parchment/widget/adapterview/ListView;\n"
            "Lmobi/parchment/widget/adapterview/ListView$SavedState;\n"
            "HSPLmobi/parchment/widget/adapterview/ListView;->onLayout(ZIIII)V\n"
            "PLmobi/parchment/widget/adapterview/GridPatternView;-><init>(Landroid/content/Context;)V\n"
            "HSLmobi/parchment/widget/adapterview/GridPatternView;->**(**)**\n"
            "Lmobi/parchment/widget/adapterview/**;\n"
        )

    def _valid_lint_entries(self) -> dict[str, bytes | str]:
        return {
            ISSUE_REGISTRY_SERVICE: (
                "# Parchment lint checks\n"
                "mobi.parchment.lint.ParchmentIssueRegistry\n"
            ),
            "mobi/parchment/lint/ParchmentIssueRegistry.class": _minimal_class_bytes(),
            "mobi/parchment/lint/AdapterStabilityDetector.class": _minimal_class_bytes(),
        }

    def test_valid_baseline_and_startup_profiles_pass_and_are_frozen(self) -> None:
        aar = self._write_aar(
            baseline_prof=self._valid_profile(),
            startup_prof="SLmobi/parchment/widget/adapterview/ListView;->onMeasure(II)V\n",
        )
        result = check_baseline_profile(aar, require_present=True)
        self.assertTrue(result.present)
        self.assertEqual(result.files, ("baseline-prof.txt", "startup-prof.txt"))
        self.assertEqual(result.rule_count, 7)
        self.assertEqual(result.class_count, 3)
        self.assertEqual(result.method_count, 4)
        with self.assertRaises(FrozenInstanceError):
            result.rule_count = 0  # type: ignore[misc]

    def test_missing_profile_passes_when_optional_and_fails_when_required(self) -> None:
        aar = self._write_aar()
        optional = check_baseline_profile(aar, require_present=False)
        self.assertFalse(optional.present)
        self.assertEqual(optional.rule_count, 0)

        with self.assertRaisesRegex(ValueError, "baseline-prof.txt"):
            check_baseline_profile(aar, require_present=True)

    def test_profile_rejects_invalid_hrf_syntax_and_empty_profile(self) -> None:
        bad_profiles = (
            ("empty", "# only comments\n\n"),
            ("dot-separator", "Lmobi.parchment.widget.adapterview.ListView;\n"),
            ("missing-semicolon", "Lmobi/parchment/widget/adapterview/ListView\n"),
            ("unknown-flag", "XLmobi/parchment/widget/adapterview/ListView;->foo()V\n"),
            ("duplicate-flag", "HHLmobi/parchment/widget/adapterview/ListView;->foo()V\n"),
            ("flags-on-class-rule", "HSPLmobi/parchment/widget/adapterview/ListView;\n"),
            ("missing-flags-on-method-rule", "Lmobi/parchment/widget/adapterview/ListView;->foo()V\n"),
            ("bad-method-descriptor", "HSLmobi/parchment/widget/adapterview/ListView;->foo\n"),
            ("unclosed-method-params", "HSLmobi/parchment/widget/adapterview/ListView;->foo(I\n"),
        )
        for label, content in bad_profiles:
            with self.subTest(case=label):
                aar = self._write_aar(f"bad-{label}.aar", baseline_prof=content)
                with self.assertRaises(ValueError):
                    check_baseline_profile(aar, require_present=True)

    def test_profile_rejects_leaked_non_parchment_packages(self) -> None:
        leaked_rules = (
            "Landroidx/recyclerview/widget/RecyclerView;\n",
            "HSPLkotlin/collections/CollectionsKt;->emptyList()Ljava/util/List;\n",
            "Lmobi/other/Demo;\n",
        )
        for rule in leaked_rules:
            with self.subTest(rule=rule.strip()):
                aar = self._write_aar(
                    baseline_prof=self._valid_profile() + rule,
                    classes=(
                        "mobi/parchment/widget/adapterview/ListView.class",
                        "mobi/parchment/widget/adapterview/GridPatternView.class",
                        "mobi/parchment/widget/adapterview/ListView$SavedState.class",
                        "androidx/recyclerview/widget/RecyclerView.class",
                        "kotlin/collections/CollectionsKt.class",
                        "mobi/other/Demo.class",
                    ),
                )
                with self.assertRaisesRegex(ValueError, "disallowed package"):
                    check_baseline_profile(aar, require_present=True)

    def test_profile_rejects_stale_rules_for_deleted_or_renamed_classes(self) -> None:
        stale_exact = self._valid_profile() + "Lmobi/parchment/widget/adapterview/DeletedView;\n"
        aar = self._write_aar("stale-exact.aar", baseline_prof=stale_exact)
        with self.assertRaisesRegex(ValueError, "DeletedView"):
            check_baseline_profile(aar, require_present=True)

        stale_method = (
            self._valid_profile()
            + "HSPLmobi/parchment/widget/adapterview/RenamedAdapter;->bind()V\n"
        )
        aar_method = self._write_aar("stale-method.aar", baseline_prof=stale_method)
        with self.assertRaisesRegex(ValueError, "RenamedAdapter"):
            check_baseline_profile(aar_method, require_present=True)

        stale_wildcard = self._valid_profile() + "Lmobi/parchment/removedpkg/**;\n"
        aar_wild = self._write_aar("stale-wildcard.aar", baseline_prof=stale_wildcard)
        with self.assertRaisesRegex(ValueError, "matched zero classes"):
            check_baseline_profile(aar_wild, require_present=True)

    def test_profile_verifies_exact_and_mangled_methods_against_bytecode(self) -> None:
        controller_classes = {
            "mobi/parchment/compose/lazy/ListLayoutController.class": (
                ("<init>", "()V"),
                (
                    "measure-0kLqBqw",
                    "(Landroidx/compose/foundation/lazy/layout/LazyLayoutMeasureScope;J)"
                    "Landroidx/compose/ui/layout/MeasureResult;",
                ),
                ("sync", "([I[Ljava/lang/String;)Z"),
            ),
            "mobi/parchment/compose/lazy/EmptyFacadeKt.class": (),
        }

        # Exact mangled descriptor and ** argument wildcard both pass.
        exact_profile = (
            "Lmobi/parchment/compose/lazy/ListLayoutController;\n"
            "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure-0kLqBqw"
            "(Landroidx/compose/foundation/lazy/layout/LazyLayoutMeasureScope;J)"
            "Landroidx/compose/ui/layout/MeasureResult;\n"
            "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure-0kLqBqw(**)"
            "Landroidx/compose/ui/layout/MeasureResult;\n"
            "HSPLmobi/parchment/compose/lazy/ListLayoutController;->sync([I[Ljava/lang/String;)Z\n"
            "HSPLmobi/parchment/compose/lazy/ListLayoutController;->sync([*[*)*\n"
            "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure-*(**)"
            "Landroidx/compose/ui/layout/MeasureResult;\n"
            "Lmobi/parchment/compose/lazy/EmptyFacadeKt;\n"
        )
        ok_aar = self._write_aar(
            "exact-methods.aar",
            classes=controller_classes,
            baseline_prof=exact_profile,
        )
        result = check_baseline_profile(ok_aar, require_present=True)
        self.assertEqual(result.class_count, 2)
        self.assertEqual(result.method_count, 5)

        # Dead unmangled method rule (measure vs measure-0kLqBqw) MUST FAIL loudly!
        dead_unmangled = (
            "Lmobi/parchment/compose/lazy/ListLayoutController;\n"
            "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure(**)"
            "Landroidx/compose/ui/layout/MeasureResult;\n"
        )
        dead_aar = self._write_aar(
            "dead-unmangled.aar",
            classes=controller_classes,
            baseline_prof=dead_unmangled,
        )
        with self.assertRaisesRegex(
            ValueError,
            r"baseline-prof\.txt:2:.*Unmatched HRF method rule.*measure\(\*\*\)Landroidx/compose/ui/layout/MeasureResult;",
        ):
            check_baseline_profile(dead_aar, require_present=True)

        # Wrong return type, wrong arg type, wrong single-star arity, and 0-method class all fail.
        bad_method_rules = (
            (
                "wrong-return",
                "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure-0kLqBqw(**)V\n",
            ),
            (
                "wrong-param-type",
                "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure-0kLqBqw"
                "(Landroidx/compose/foundation/lazy/layout/LazyLayoutMeasureScope;I)"
                "Landroidx/compose/ui/layout/MeasureResult;\n",
            ),
            (
                "wrong-single-star-arity",
                "HSPLmobi/parchment/compose/lazy/ListLayoutController;->measure-0kLqBqw(*)"
                "Landroidx/compose/ui/layout/MeasureResult;\n",
            ),
            (
                "wrong-array-element",
                "HSPLmobi/parchment/compose/lazy/ListLayoutController;->sync([J[Ljava/lang/String;)Z\n",
            ),
            (
                "zero-method-class-wildcard",
                "HSPLmobi/parchment/compose/lazy/EmptyFacadeKt;->**(**)**\n",
            ),
        )
        for label, bad_rule in bad_method_rules:
            with self.subTest(case=label):
                bad_aar = self._write_aar(
                    f"bad-{label}.aar",
                    classes=controller_classes,
                    baseline_prof=bad_rule,
                )
                with self.assertRaisesRegex(ValueError, "Unmatched HRF method rule"):
                    check_baseline_profile(bad_aar, require_present=True)

        # startup-prof.txt method rules are verified just like baseline-prof.txt.
        bad_startup_aar = self._write_aar(
            "bad-startup-method.aar",
            classes=controller_classes,
            baseline_prof="Lmobi/parchment/compose/lazy/ListLayoutController;\n",
            startup_prof=(
                "SLmobi/parchment/compose/lazy/ListLayoutController;->measure(**)"
                "Landroidx/compose/ui/layout/MeasureResult;\n"
            ),
        )
        with self.assertRaisesRegex(ValueError, r"startup-prof\.txt:1:.*Unmatched HRF method rule"):
            check_baseline_profile(bad_startup_aar, require_present=True)

    def test_profile_wildcard_class_method_rules_match_and_fail_when_unmatched(self) -> None:
        pkg_classes = {
            "mobi/parchment/pkg/Empty.class": (),
            "mobi/parchment/pkg/sub/Worker.class": (
                ("compute", "(I)I"),
                ("reset", "()V"),
            ),
        }
        # Wildcard across subpackages matches Worker.reset()V.
        ok_aar = self._write_aar(
            "wild-ok.aar",
            classes=pkg_classes,
            baseline_prof="HSPLmobi/parchment/pkg/**;->*(**)V\n",
        )
        result = check_baseline_profile(ok_aar, require_present=True)
        self.assertEqual(result.method_count, 1)

        # Wildcard with no matching return type across all matched classes MUST FAIL.
        no_match_aar = self._write_aar(
            "wild-nomatch.aar",
            classes=pkg_classes,
            baseline_prof="HSPLmobi/parchment/pkg/**;->*(**)F\n",
        )
        with self.assertRaisesRegex(ValueError, "Unmatched HRF method rule"):
            check_baseline_profile(no_match_aar, require_present=True)

        # Single-star class wildcard does NOT cross subpackage boundary (only matches Empty).
        single_star_aar = self._write_aar(
            "wild-single-star.aar",
            classes=pkg_classes,
            baseline_prof="HSPLmobi/parchment/pkg/*;->*(**)V\n",
        )
        with self.assertRaisesRegex(ValueError, "Unmatched HRF method rule"):
            check_baseline_profile(single_star_aar, require_present=True)

    def test_parse_class_methods_handles_all_jvms_cp_tags_and_rejects_corrupt_bytes(self) -> None:
        slots: list[bytes | None] = []

        def add_entry(raw: bytes, two_slot: bool = False) -> int:
            slots.append(raw)
            idx = len(slots)
            if two_slot:
                slots.append(None)
            return idx

        def add_utf8(text: str) -> int:
            return add_entry(_utf8_cp(text))

        def add_class(name: str) -> int:
            return add_entry(struct.pack(">BH", 7, add_utf8(name)))

        super_idx = add_class("java/lang/Object")
        iface_idx = add_class("java/lang/Runnable")
        utf8_run = add_utf8("run")
        utf8_void = add_utf8("()V")
        utf8_field = add_utf8("COUNT")
        utf8_int = add_utf8("I")
        utf8_cv = add_utf8("ConstantValue")
        utf8_code = add_utf8("Code")
        int_idx = add_entry(struct.pack(">Bi", 3, 7))
        add_entry(struct.pack(">Bf", 4, 1.5))
        add_entry(struct.pack(">Bq", 5, 999999999999), two_slot=True)
        add_entry(struct.pack(">Bd", 6, 3.14159), two_slot=True)
        add_entry(struct.pack(">BH", 8, utf8_run))
        nat_idx = add_entry(struct.pack(">BHH", 12, utf8_run, utf8_void))
        add_entry(struct.pack(">BHH", 9, super_idx, nat_idx))
        mref_idx = add_entry(struct.pack(">BHH", 10, super_idx, nat_idx))
        add_entry(struct.pack(">BHH", 11, iface_idx, nat_idx))
        add_entry(struct.pack(">BBH", 15, 6, mref_idx))
        add_entry(struct.pack(">BH", 16, utf8_void))
        add_entry(struct.pack(">BHH", 17, 0, nat_idx))
        add_entry(struct.pack(">BHH", 18, 0, nat_idx))
        add_entry(struct.pack(">BH", 19, add_utf8("mobi.parchment")))
        add_entry(struct.pack(">BH", 20, add_utf8("mobi/parchment")))
        this_idx = add_class("mobi/parchment/Complex")
        utf8_mangled = add_utf8("measure-0kLqBqw")
        utf8_mangled_desc = add_utf8("(J)I")

        out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 65, len(slots) + 1))
        for entry in slots:
            if entry is not None:
                out.extend(entry)
        out.extend(struct.pack(">HHHHH", 0x0021, this_idx, super_idx, 1, iface_idx))
        # 1 field with ConstantValue attr
        out.extend(struct.pack(">HHHHHHIH", 1, 0x0019, utf8_field, utf8_int, 1, utf8_cv, 2, int_idx))
        # 2 methods, first with a 4-byte Code attribute
        out.extend(struct.pack(">H", 2))
        out.extend(struct.pack(">HHHH", 0x0001, utf8_run, utf8_void, 1))
        out.extend(struct.pack(">HI4s", utf8_code, 4, b"\x00\x00\x00\x00"))
        out.extend(struct.pack(">HHHH", 0x0001, utf8_mangled, utf8_mangled_desc, 0))
        out.extend(struct.pack(">H", 0))

        owner, methods = parse_class_methods(bytes(out), "Complex.class")
        self.assertEqual(owner, "mobi/parchment/Complex")
        self.assertEqual(methods, frozenset({("run", "()V"), ("measure-0kLqBqw", "(J)I")}))

        for bad in (b"", b"NOTCLASS1234", bytes(out)[:15]):
            with self.subTest(size=len(bad)), self.assertRaises(ValueError):
                parse_class_methods(bad, "bad.class")

    def test_valid_lint_jar_passes_and_missing_lint_honors_require_present(self) -> None:
        aar_no_lint = self._write_aar()
        optional = check_embedded_lint_jar(aar_no_lint, require_present=False)
        self.assertFalse(optional.present)
        self.assertEqual(optional.class_count, 0)
        with self.assertRaisesRegex(ValueError, "lint.jar"):
            check_embedded_lint_jar(aar_no_lint, require_present=True)

        aar = self._write_aar(lint_entries=self._valid_lint_entries())
        result = check_embedded_lint_jar(aar, require_present=True)
        self.assertTrue(result.present)
        self.assertEqual(result.service_classes, ("mobi.parchment.lint.ParchmentIssueRegistry",))
        self.assertEqual(result.class_count, 2)
        with self.assertRaises(FrozenInstanceError):
            result.class_count = 0  # type: ignore[misc]

    def test_lint_jar_rejects_missing_service_missing_class_bad_magic_and_bundled_deps(self) -> None:
        # Missing IssueRegistry service descriptor.
        no_service = self._write_aar(
            "no-service.aar",
            lint_entries={"mobi/parchment/lint/Detector.class": _minimal_class_bytes()},
        )
        with self.assertRaisesRegex(ValueError, "IssueRegistry"):
            check_embedded_lint_jar(no_service, require_present=True)

        # Empty IssueRegistry service descriptor.
        empty_service = self._write_aar(
            "empty-service.aar",
            lint_entries={
                ISSUE_REGISTRY_SERVICE: "# comment only\n",
                "mobi/parchment/lint/Detector.class": _minimal_class_bytes(),
            },
        )
        with self.assertRaisesRegex(ValueError, "declares no IssueRegistry"):
            check_embedded_lint_jar(empty_service, require_present=True)

        # IssueRegistry service pointing to absent .class.
        missing_cls = self._write_aar(
            "missing-cls.aar",
            lint_entries={
                ISSUE_REGISTRY_SERVICE: "mobi.parchment.lint.MissingRegistry\n",
                "mobi/parchment/lint/Other.class": _minimal_class_bytes(),
            },
        )
        with self.assertRaisesRegex(ValueError, "MissingRegistry"):
            check_embedded_lint_jar(missing_cls, require_present=True)

        # Invalid .class magic header inside lint.jar.
        bad_magic = self._write_aar(
            "bad-magic.aar",
            lint_entries={
                ISSUE_REGISTRY_SERVICE: "mobi.parchment.lint.ParchmentIssueRegistry\n",
                "mobi/parchment/lint/ParchmentIssueRegistry.class": b"NOT_A_CLASS_FILE",
            },
        )
        with self.assertRaisesRegex(ValueError, "0xCAFEBABE"):
            check_embedded_lint_jar(bad_magic, require_present=True)

        # Bundled kotlin-stdlib class inside lint.jar.
        bundled_kotlin = self._valid_lint_entries()
        bundled_kotlin["kotlin/Unit.class"] = _minimal_class_bytes()
        aar_kotlin = self._write_aar("bundled-kotlin.aar", lint_entries=bundled_kotlin)
        with self.assertRaisesRegex(ValueError, "kotlin/Unit.class"):
            check_embedded_lint_jar(aar_kotlin, require_present=True)

        # Bundled Android lint API class inside lint.jar.
        bundled_lint_api = self._valid_lint_entries()
        bundled_lint_api["com/android/tools/lint/detector/api/Detector.class"] = _minimal_class_bytes()
        aar_lint_api = self._write_aar("bundled-lint-api.aar", lint_entries=bundled_lint_api)
        with self.assertRaisesRegex(ValueError, "com/android/tools/lint/"):
            check_embedded_lint_jar(aar_lint_api, require_present=True)

        # Corrupt non-zip lint.jar.
        corrupt_lint = self._write_aar("corrupt-lint.aar", raw_lint_bytes=b"not-a-zip")
        with self.assertRaisesRegex(ValueError, "not a valid zip"):
            check_embedded_lint_jar(corrupt_lint, require_present=True)

    def test_cli_exit_codes_under_isolated_python(self) -> None:
        clean_aar = self._write_aar(
            "clean.aar",
            baseline_prof=self._valid_profile(),
            lint_entries=self._valid_lint_entries(),
        )
        ok_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(SCRIPT_PATH),
                "--aar",
                str(clean_aar),
                "--require-profile",
                "--require-lint",
            ],
            text=True,
            capture_output=True,
        )
        self.assertEqual(ok_proc.returncode, 0, ok_proc.stderr)
        self.assertIn("baseline-prof.txt", ok_proc.stdout)
        self.assertIn("lint.jar", ok_proc.stdout)

        bare_aar = self._write_aar("bare.aar")
        optional_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(SCRIPT_PATH), "--aar", str(bare_aar)],
            text=True,
            capture_output=True,
        )
        self.assertEqual(optional_proc.returncode, 0, optional_proc.stderr)

        fail_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(SCRIPT_PATH),
                "--aar",
                str(bare_aar),
                "--require-profile",
            ],
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(fail_proc.returncode, 0)
        self.assertIn("baseline-prof.txt", fail_proc.stderr)
