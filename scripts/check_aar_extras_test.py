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
)

SCRIPT_PATH = Path(__file__).resolve().with_name("check_aar_extras.py")


def _minimal_class_bytes() -> bytes:
    return struct.pack(">IHHH", 0xCAFEBABE, 0, 61, 1) + b"\x00" * 16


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
        classes: tuple[str, ...] = (
            "mobi/parchment/widget/adapterview/ListView.class",
            "mobi/parchment/widget/adapterview/GridPatternView.class",
            "mobi/parchment/widget/adapterview/ListView$SavedState.class",
        ),
        baseline_prof: str | None = None,
        startup_prof: str | None = None,
        lint_entries: dict[str, bytes | str] | None = None,
        raw_lint_bytes: bytes | None = None,
        include_classes_jar: bool = True,
    ) -> Path:
        aar_path = self.root / name
        with ZipFile(aar_path, "w") as aar:
            aar.writestr("AndroidManifest.xml", "<manifest package='mobi.parchment'/>")
            if include_classes_jar:
                aar.writestr(
                    "classes.jar",
                    _make_jar_bytes({cls: _minimal_class_bytes() for cls in classes}),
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
