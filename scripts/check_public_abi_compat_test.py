# SPDX-License-Identifier: Apache-2.0
"""Binary compatibility and repo-mode tests for the public JVM ABI gate."""

from __future__ import annotations

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

from check_public_abi import (
    check_binary_compatibility,
    extract_archive_abi,
    format_abi_snapshot,
    parse_abi_snapshot,
    write_archive_abi,
)
import check_public_abi
from check_public_abi_test import _compile_sources, _write_aar


COMPAT_SOURCES = {
    "compat/PackageRoot.java": (
        "package compat;\n"
        "abstract class PackageRoot {\n"
        "    public static final int ANCESTOR_FLAG = 42;\n"
        "    public int rootId() { return 1; }\n"
        "    protected void onAncestorHook(int index) {}\n"
        "    public void overriddenByChild() {}\n"
        "    void packagePrivateHidden() {}\n"
        "}\n"
    ),
    "compat/PackageMid.java": (
        "package compat;\n"
        "abstract class PackageMid extends PackageRoot {\n"
        "    protected int midDepth() { return 2; }\n"
        "}\n"
    ),
    "compat/PublicWidget.java": (
        "package compat;\n"
        "import java.util.List;\n"
        "public class PublicWidget<T extends CharSequence> extends PackageMid {\n"
        "    public static final int INVALID_POSITION = -1;\n"
        "    public static final String TAG = \"widget\";\n"
        "    protected int count;\n"
        "    public PublicWidget() {}\n"
        "    protected PublicWidget(int initial) { this.count = initial; }\n"
        "    @Override public void overriddenByChild() {}\n"
        "    public void setChapters(int... chapters) {}\n"
        "    public T firstItem(List<T> items) { return items.get(0); }\n"
        "    protected void onMeasureChild(int width) {}\n"
        "    public void scrollTo(int pos) {}\n"
        "}\n"
    ),
    "compat/ExtensibleBase.java": (
        "package compat;\n"
        "public abstract class ExtensibleBase {\n"
        "    public abstract int itemCount();\n"
        "    protected void onBind(int position) {}\n"
        "}\n"
    ),
    "compat/ScrollCallback.java": (
        "package compat;\n"
        "public interface ScrollCallback {\n"
        "    void onScroll(int offset);\n"
        "}\n"
    ),
}


class BinaryCompatibilityGateTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.base_aar = self._compile_aar("base", COMPAT_SOURCES)
        self.base_surface = extract_archive_abi(self.base_aar)
        self.base_api = self.root / "base.api"
        self.base_text = write_archive_abi(self.base_aar, self.base_api)

    def _compile_aar(self, name: str, overrides: dict[str, str], *, remove: tuple[str, ...] = ()) -> Path:
        merged = dict(COMPAT_SOURCES)
        for key in remove:
            merged.pop(key, None)
        merged.update(overrides)
        classes = _compile_sources(self.root / name, merged)
        return _write_aar(self.root / f"{name}.aar", list(classes.items()))

    def test_inherits_public_and_protected_members_from_package_private_ancestors(self):
        self.assertNotIn("class compat/PackageRoot", self.base_text)
        self.assertNotIn("class compat/PackageMid", self.base_text)
        self.assertNotIn("packagePrivateHidden", self.base_text)
        self.assertIn("public class compat/PublicWidget extends java/lang/Object", self.base_text)
        self.assertIn("field public static final ANCESTOR_FLAG I = 42", self.base_text)
        self.assertIn("method public rootId ()I", self.base_text)
        self.assertIn("method protected onAncestorHook (I)V", self.base_text)
        self.assertIn("method protected midDepth ()I", self.base_text)
        self.assertIn("method public varargs setChapters ([I)V", self.base_text)
        self.assertEqual(self.base_text.count("method public overriddenByChild ()V"), 1)

        reparsed = parse_abi_snapshot(self.base_text)
        self.assertEqual(format_abi_snapshot(reparsed), self.base_text)

        broken_root = COMPAT_SOURCES["compat/PackageRoot.java"].replace(
            "    protected void onAncestorHook(int index) {}\n", ""
        )
        cand = extract_archive_abi(self._compile_aar("ancestor-drop", {"compat/PackageRoot.java": broken_root}))
        report = check_binary_compatibility(self.base_surface, cand)
        self.assertFalse(report.is_compatible())
        self.assertTrue(
            any(i.category == "removed-method" and "onAncestorHook" in i.symbol for i in report.breaking),
            report.breaking,
        )

    def test_breaking_compatibility_controls_all_fail_with_structured_categories(self):
        cases = (
            ("removed-class", {}, ("compat/ScrollCallback.java",), "removed-class", "compat/ScrollCallback"),
            (
                "removed-method",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "    public void scrollTo(int pos) {}\n", ""
                    )
                },
                (),
                "removed-method",
                "scrollTo",
            ),
            (
                "removed-ctor",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "    protected PublicWidget(int initial) { this.count = initial; }\n", ""
                    )
                },
                (),
                "removed-constructor",
                "<init>",
            ),
            (
                "removed-field",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"]
                    .replace("    protected int count;\n", "")
                    .replace("this.count = initial;", "")
                },
                (),
                "removed-field",
                "count",
            ),
            (
                "visibility-narrowed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "public void scrollTo(int pos)", "protected void scrollTo(int pos)"
                    )
                },
                (),
                "method-visibility-narrowed",
                "scrollTo",
            ),
            (
                "descriptor-changed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "public void scrollTo(int pos) {}", "public boolean scrollTo(int pos) { return true; }"
                    )
                },
                (),
                "removed-method",
                "scrollTo",
            ),
            (
                "field-descriptor-changed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "protected int count;", "protected long count;"
                    )
                },
                (),
                "field-descriptor-changed",
                "count",
            ),
            (
                "added-abstract-to-interface",
                {
                    "compat/ScrollCallback.java": (
                        "package compat;\n"
                        "public interface ScrollCallback {\n"
                        "    void onScroll(int offset);\n"
                        "    void onSettled();\n"
                        "}\n"
                    )
                },
                (),
                "added-abstract-method",
                "onSettled",
            ),
            (
                "added-abstract-to-abstract-class",
                {
                    "compat/ExtensibleBase.java": (
                        "package compat;\n"
                        "public abstract class ExtensibleBase {\n"
                        "    public abstract int itemCount();\n"
                        "    public abstract long stableId(int position);\n"
                        "    protected void onBind(int position) {}\n"
                        "}\n"
                    )
                },
                (),
                "added-abstract-method",
                "stableId",
            ),
            (
                "constant-value-changed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "INVALID_POSITION = -1;", "INVALID_POSITION = -7;"
                    )
                },
                (),
                "constant-value-changed",
                "INVALID_POSITION",
            ),
            (
                "varargs-removed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "setChapters(int... chapters)", "setChapters(int[] chapters)"
                    )
                },
                (),
                "method-varargs-removed",
                "setChapters",
            ),
            (
                "generic-signature-changed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "public T firstItem(List<T> items)", "public T firstItem(List<? extends T> items)"
                    )
                },
                (),
                "method-signature-changed",
                "firstItem",
            ),
            (
                "class-generic-bound-changed",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "PublicWidget<T extends CharSequence>", "PublicWidget<T extends String>"
                    )
                },
                (),
                "class-signature-changed",
                "PublicWidget",
            ),
            (
                "class-finalized",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "public class PublicWidget", "public final class PublicWidget"
                    )
                },
                (),
                "class-finalized",
                "PublicWidget",
            ),
            (
                "method-finalized",
                {
                    "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                        "protected void onMeasureChild(int width)", "protected final void onMeasureChild(int width)"
                    )
                },
                (),
                "method-final-added",
                "onMeasureChild",
            ),
        )
        for label, overrides, remove, expected_category, expected_symbol in cases:
            with self.subTest(case=label):
                cand_surface = extract_archive_abi(self._compile_aar(label, overrides, remove=remove))
                report = check_binary_compatibility(self.base_surface, cand_surface)
                self.assertFalse(report.is_compatible(), f"Expected breaking change for {label}")
                self.assertTrue(
                    any(
                        issue.category == expected_category and expected_symbol in issue.symbol
                        for issue in report.breaking
                    ),
                    f"{label}: expected ({expected_category}, {expected_symbol}), got {report.breaking}",
                )

    def test_backwards_compatible_additions_pass_compat_and_fail_strict_exact(self):
        additions = {
            "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                "    public void scrollTo(int pos) {}\n",
                "    public static final int NEW_CONST = 9;\n"
                "    public void scrollTo(int pos) {}\n"
                "    public void newConcreteMethod() {}\n",
            ).replace(
                "protected void onMeasureChild(int width)", "public void onMeasureChild(int width)"
            ),
            "compat/ScrollCallback.java": (
                "package compat;\n"
                "public interface ScrollCallback {\n"
                "    void onScroll(int offset);\n"
                "    default void onIdle() {}\n"
                "}\n"
            ),
            "compat/BrandNewApi.java": "package compat;\npublic final class BrandNewApi { public int ok() { return 1; } }\n",
        }
        cand_aar = self._compile_aar("compat-additions", additions)
        cand_api = self.root / "cand.api"
        write_archive_abi(cand_aar, cand_api)
        report = check_binary_compatibility(parse_abi_snapshot(self.base_text), extract_archive_abi(cand_aar))
        self.assertTrue(report.is_compatible(), report.format_report())
        self.assertGreaterEqual(len(report.additions), 4)
        self.assertFalse(report.is_compatible(strict_exact=True))

        script = str(Path(check_public_abi.__file__))
        ok_proc = subprocess.run(
            [sys.executable, "-I", "-B", script, "--check-compat", str(self.base_api), str(cand_api)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, ok_proc.returncode, ok_proc.stderr)
        self.assertIn("Compatible ABI", ok_proc.stdout)

        strict_proc = subprocess.run(
            [
                sys.executable, "-I", "-B", script,
                "--check-compat", str(self.base_api), str(cand_api), "--strict-exact",
            ],
            capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(0, strict_proc.returncode)
        self.assertIn("BrandNewApi", strict_proc.stderr)

        breaking_aar = self._compile_aar(
            "cli-break",
            {
                "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                    "INVALID_POSITION = -1;", "INVALID_POSITION = -7;"
                )
            },
        )
        breaking_api = self.root / "breaking.api"
        write_archive_abi(breaking_aar, breaking_api)
        break_proc = subprocess.run(
            [sys.executable, "-I", "-B", script, "--check-compat", str(self.base_api), str(breaking_api)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(0, break_proc.returncode)
        self.assertIn("constant-value-changed", break_proc.stderr)

    def test_compose_native_module_is_known_and_resolves_release_aar_path(self) -> None:
        self.assertIn("compose-native", check_public_abi.KNOWN_MODULES)
        expected = self.root / "compose-native/build/outputs/aar/parchment-compose-native-release.aar"
        self.assertEqual(check_public_abi.module_archive_path(self.root, "compose-native"), expected)
        abi_dir = self.root / "checks/abi"
        abi_dir.mkdir(parents=True)
        snapshot = abi_dir / "compose-native.api"
        snapshot.write_text(check_public_abi.SNAPSHOT_HEADER, encoding="utf-8")
        targets = check_public_abi.discover_repo_targets(self.root, abi_dir=abi_dir, modules=("compose-native",))
        self.assertEqual(targets, (("compose-native", expected, snapshot),))

    def test_cli_check_compat_repo_mode_validates_all_baselines_in_abi_dir(self) -> None:
        script = str(Path(check_public_abi.__file__))
        fake_repo = self.root / "compat-repo"
        (fake_repo / "gradle.properties").parent.mkdir(parents=True)
        (fake_repo / "gradle.properties").write_text("VERSION_NAME=3.1.0\n", encoding="utf-8")
        abi_dir = fake_repo / "checks/abi/3.1.0"
        abi_dir.mkdir(parents=True)
        (abi_dir / "library.api").write_text(self.base_text, encoding="utf-8")

        added = {
            "compat/BrandNewApi.java": "package compat;\npublic final class BrandNewApi { public int ok() { return 1; } }\n"
        }
        cand_aar = self._compile_aar("repo-compat-add", added)
        built_aar = fake_repo / "library/build/outputs/aar/library-release.aar"
        built_aar.parent.mkdir(parents=True)
        shutil.copyfile(cand_aar, built_aar)

        ok_res = subprocess.run(
            [
                sys.executable, "-I", "-B", script,
                "--check", "--compat", "--repo", str(fake_repo), "--abi-dir", str(abi_dir),
            ],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, ok_res.returncode, ok_res.stderr)
        self.assertIn("Verified compatible ABI library", ok_res.stdout)

        breaking_aar = self._compile_aar(
            "repo-compat-break",
            {
                "compat/PublicWidget.java": COMPAT_SOURCES["compat/PublicWidget.java"].replace(
                    "INVALID_POSITION = -1;", "INVALID_POSITION = -7;"
                )
            },
        )
        shutil.copyfile(breaking_aar, built_aar)
        fail_res = subprocess.run(
            [
                sys.executable, "-I", "-B", script,
                "--check", "--compat", "--repo", str(fake_repo), "--abi-dir", str(abi_dir),
            ],
            capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(0, fail_res.returncode)
        self.assertIn("constant-value-changed", fail_res.stderr)


if __name__ == "__main__":
    unittest.main()
