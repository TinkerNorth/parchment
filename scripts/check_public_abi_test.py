# SPDX-License-Identifier: Apache-2.0
"""Offline controls for the deterministic public and protected JVM ABI snapshot gate."""

from __future__ import annotations

import io
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

from check_public_abi import (
    check_archive_abi,
    extract_archive_abi,
    format_abi_snapshot,
    write_archive_abi,
)
import check_public_abi


def _javac_binary() -> str:
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = Path(java_home) / "bin" / "javac"
        if candidate.is_file():
            return str(candidate)
    found = shutil.which("javac")
    if not found:
        raise RuntimeError("javac is required for check_public_abi_test.py")
    return found


def _compile_sources(root: Path, sources: dict[str, str]) -> dict[str, bytes]:
    src_dir = root / "src"
    out_dir = root / "classes"
    src_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)
    java_files = []
    for rel_path, content in sources.items():
        path = src_dir / rel_path
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        java_files.append(str(path))
    subprocess.run(
        [_javac_binary(), "-g:none", "-d", str(out_dir), *java_files],
        check=True,
        capture_output=True,
        text=True,
    )
    return {
        path.relative_to(out_dir).as_posix(): path.read_bytes()
        for path in sorted(out_dir.rglob("*.class"))
    }


def _write_jar(path: Path, entries: list[tuple[str, bytes]]) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as jar:
        for name, data in entries:
            jar.writestr(name, data)
    return path


def _write_aar(path: Path, class_entries: list[tuple[str, bytes]]) -> Path:
    buf = io.BytesIO()
    with ZipFile(buf, "w") as jar:
        for name, data in class_entries:
            jar.writestr(name, data)
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as aar:
        aar.writestr("classes.jar", buf.getvalue())
    return path


def _classfile_with_kotlin_metadata(internal_name: str, *, include_metadata: bool) -> bytes:
    """Build a minimal v61 classfile with optional @kotlin.Metadata RuntimeVisibleAnnotation."""
    pool: list[bytes] = []

    def add_utf8(text: str) -> int:
        raw = text.encode("utf-8")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_class(name: str) -> int:
        idx = add_utf8(name)
        pool.append(struct.pack(">BH", 7, idx))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")
    attrs = bytearray()
    attr_count = 0
    if include_metadata:
        rva_idx = add_utf8("RuntimeVisibleAnnotations")
        meta_desc_idx = add_utf8("Lkotlin/Metadata;")
        payload = struct.pack(">HHH", 1, meta_desc_idx, 0)
        attrs.extend(struct.pack(">HI", rva_idx, len(payload)))
        attrs.extend(payload)
        attr_count = 1

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHHHHH", 0x0011, this_idx, super_idx, 0, 0, 0, attr_count))
    out.extend(attrs)
    return bytes(out)


BASE_SOURCES = {
    "demo/Marker.java": "package demo;\npublic interface Marker {}\n",
    "demo/Base.java": (
        "package demo;\n"
        "public class Base<T> {\n"
        "    public T getValue() { return null; }\n"
        "}\n"
    ),
    "demo/Api.java": (
        "package demo;\n"
        "import java.io.IOException;\n"
        "import java.util.List;\n"
        "public class Api<T extends CharSequence> extends Base<T> implements Marker {\n"
        "    public static final int VERSION = 7;\n"
        "    public static final String LABEL = \"parchment\";\n"
        "    protected long state;\n"
        "    private int secret = 1;\n"
        "    int packageCounter = 2;\n"
        "    public Api() {}\n"
        "    protected Api(int seed) { this.secret = seed; }\n"
        "    public T echo(List<T> items) throws IOException { return items.get(0); }\n"
        "    @Override public T getValue() { return null; }\n"
        "    protected void onReset() {}\n"
        "    private void helper() {}\n"
        "    void packageHelper() {}\n"
        "    public static final class Nested {\n"
        "        public int code() { return 1; }\n"
        "    }\n"
        "    protected static class ProtectedNested {\n"
        "        protected void hook() {}\n"
        "    }\n"
        "    private static final class SecretNested {\n"
        "        public int leaked() { return 0; }\n"
        "    }\n"
        "    public Runnable anonymousDemo() {\n"
        "        return new Runnable() { @Override public void run() {} };\n"
        "    }\n"
        "}\n"
    ),
    "demo/InternalOnly.java": (
        "package demo;\n"
        "class InternalOnly {\n"
        "    public static final class HiddenPublic {}\n"
        "    public void invisible() {}\n"
        "}\n"
    ),
    "demo/R.java": (
        "package demo;\n"
        "public final class R { public static final class attr { public static final int a = 1; } }\n"
    ),
    "demo/BuildConfig.java": (
        "package demo;\n"
        "public final class BuildConfig { public static final boolean DEBUG = false; }\n"
    ),
}


class PublicAbiSnapshotTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.base_classes = _compile_sources(self.root / "base", BASE_SOURCES)
        self.base_aar = _write_aar(self.root / "base.aar", list(self.base_classes.items()))
        self.snapshot = self.root / "demo.api"
        self.base_text = write_archive_abi(self.base_aar, self.snapshot)

    def _compile_variant(self, name: str, overrides: dict[str, str]) -> Path:
        merged = dict(BASE_SOURCES)
        merged.update(overrides)
        classes = _compile_sources(self.root / name, merged)
        return _write_aar(self.root / f"{name}.aar", list(classes.items()))

    def test_baseline_snapshot_matches_and_excludes_internal_synthetic_r_and_buildconfig(self):
        check_archive_abi(self.base_aar, self.snapshot)
        self.assertIn("public class demo/Api extends demo/Base implements demo/Marker", self.base_text)
        self.assertIn("public static final class demo/Api$Nested", self.base_text)
        self.assertIn("protected static class demo/Api$ProtectedNested", self.base_text)
        self.assertIn("field public static final VERSION I = 7", self.base_text)
        self.assertIn('field public static final LABEL Ljava/lang/String; = "parchment"', self.base_text)
        self.assertIn("throws java/io/IOException", self.base_text)
        for forbidden in (
            "secret", "packageCounter", "helper", "packageHelper",
            "SecretNested", "InternalOnly", "HiddenPublic", "Api$1",
            "demo/R", "BuildConfig",
        ):
            self.assertNotIn(forbidden, self.base_text)

    def test_removed_public_method_fails_with_unified_diff(self):
        removed = BASE_SOURCES["demo/Api.java"].replace(
            "public T echo(List<T> items) throws IOException { return items.get(0); }\n",
            "",
        )
        aar = self._compile_variant("removed-method", {"demo/Api.java": removed})
        with self.assertRaisesRegex(ValueError, r"-    method public echo"):
            check_archive_abi(aar, self.snapshot)

    def test_narrowed_visibility_public_to_protected_or_package_private_fails(self):
        to_protected = BASE_SOURCES["demo/Api.java"].replace("public T echo(", "protected T echo(")
        aar_prot = self._compile_variant("narrow-protected", {"demo/Api.java": to_protected})
        with self.assertRaisesRegex(ValueError, r"method protected echo"):
            check_archive_abi(aar_prot, self.snapshot)

        to_pkg = BASE_SOURCES["demo/Api.java"].replace("public T echo(", "T echo(")
        aar_pkg = self._compile_variant("narrow-pkg", {"demo/Api.java": to_pkg})
        with self.assertRaisesRegex(ValueError, r"-    method public echo"):
            check_archive_abi(aar_pkg, self.snapshot)

    def test_changed_descriptor_or_generic_signature_fails(self):
        changed_desc = BASE_SOURCES["demo/Api.java"].replace(
            "protected void onReset() {}", "protected int onReset() { return 0; }"
        )
        aar_desc = self._compile_variant("changed-desc", {"demo/Api.java": changed_desc})
        with self.assertRaisesRegex(ValueError, r"onReset \(\)I"):
            check_archive_abi(aar_desc, self.snapshot)

        changed_sig = BASE_SOURCES["demo/Api.java"].replace(
            "public T echo(List<T> items)", "public T echo(List<? extends T> items)"
        )
        aar_sig = self._compile_variant("changed-sig", {"demo/Api.java": changed_sig})
        with self.assertRaisesRegex(ValueError, r"List<\+TT;>"):
            check_archive_abi(aar_sig, self.snapshot)

    def test_changed_compile_time_constant_value_fails(self):
        changed_int = BASE_SOURCES["demo/Api.java"].replace("VERSION = 7;", "VERSION = 8;")
        aar_int = self._compile_variant("changed-const-int", {"demo/Api.java": changed_int})
        with self.assertRaisesRegex(ValueError, r"VERSION I = 8"):
            check_archive_abi(aar_int, self.snapshot)

        changed_str = BASE_SOURCES["demo/Api.java"].replace('"parchment"', '"changed"')
        aar_str = self._compile_variant("changed-const-str", {"demo/Api.java": changed_str})
        with self.assertRaisesRegex(ValueError, r'LABEL Ljava/lang/String; = "changed"'):
            check_archive_abi(aar_str, self.snapshot)

    def test_changed_superclass_or_removed_interface_fails(self):
        removed_iface = BASE_SOURCES["demo/Api.java"].replace(" implements Marker", "")
        aar_iface = self._compile_variant("removed-iface", {"demo/Api.java": removed_iface})
        with self.assertRaisesRegex(ValueError, r"implements demo/Marker"):
            check_archive_abi(aar_iface, self.snapshot)

        changed_super = BASE_SOURCES["demo/Api.java"].replace(
            "extends Base<T> ", ""
        ).replace("@Override public T getValue() { return null; }\n", "")
        aar_super = self._compile_variant("changed-super", {"demo/Api.java": changed_super})
        with self.assertRaisesRegex(ValueError, r"extends java/lang/Object"):
            check_archive_abi(aar_super, self.snapshot)

    def test_unreviewed_new_public_method_fails(self):
        added = BASE_SOURCES["demo/Api.java"].replace(
            "protected void onReset() {}\n",
            "protected void onReset() {}\n    public void newApi() {}\n",
        )
        aar_added = self._compile_variant("added-method", {"demo/Api.java": added})
        with self.assertRaisesRegex(ValueError, r"\+    method public newApi \(\)V"):
            check_archive_abi(aar_added, self.snapshot)

    def test_private_and_package_private_refactors_produce_identical_snapshot(self):
        refactored_api = BASE_SOURCES["demo/Api.java"].replace(
            "private int secret = 1;", "private long renamedSecret = 99L;"
        ).replace(
            "this.secret = seed;", "this.renamedSecret = seed;"
        ).replace(
            "int packageCounter = 2;", "String packageLabel = \"internal\";"
        ).replace(
            "private void helper() {}", "private int renamedHelper(String x) { return x.length(); }"
        ).replace(
            "void packageHelper() {}", "void anotherPackageHelper(int a, int b) {}"
        )
        refactored_internal = "package demo;\nfinal class InternalOnly { public void changedInternal(int x) {} }\n"
        aar_refactored = self._compile_variant(
            "internal-refactor",
            {"demo/Api.java": refactored_api, "demo/InternalOnly.java": refactored_internal},
        )
        check_archive_abi(aar_refactored, self.snapshot)

    def test_exact_determinism_across_zip_entry_permutations_for_jar_and_aar(self):
        items = list(self.base_classes.items())
        reversed_items = list(reversed(items))
        jar_forward = _write_jar(self.root / "forward.jar", items)
        jar_reverse = _write_jar(self.root / "reverse.jar", reversed_items)
        aar_reverse = _write_aar(self.root / "reverse.aar", reversed_items)
        expected = format_abi_snapshot(extract_archive_abi(self.base_aar))
        self.assertEqual(expected, format_abi_snapshot(extract_archive_abi(jar_forward)))
        self.assertEqual(expected, format_abi_snapshot(extract_archive_abi(jar_reverse)))
        self.assertEqual(expected, format_abi_snapshot(extract_archive_abi(aar_reverse)))

    def test_kotlin_metadata_presence_is_tracked_deterministically(self):
        with_meta = _write_jar(
            self.root / "kt-with.jar",
            [("demo/KtHost.class", _classfile_with_kotlin_metadata("demo/KtHost", include_metadata=True))],
        )
        without_meta = _write_jar(
            self.root / "kt-without.jar",
            [("demo/KtHost.class", _classfile_with_kotlin_metadata("demo/KtHost", include_metadata=False))],
        )
        snap = self.root / "kt.api"
        text = write_archive_abi(with_meta, snap)
        self.assertIn("@kotlin.Metadata\npublic final class demo/KtHost", text)
        check_archive_abi(with_meta, snap)
        with self.assertRaisesRegex(ValueError, r"-@kotlin\.Metadata"):
            check_archive_abi(without_meta, snap)

    def test_kotlin_metadata_internal_classes_and_mangled_methods_are_excluded_from_abi(self):
        from parchment_verify.classfile_test import (
            _build_kotlin_classfile,
            _flags_with_visibility,
            _make_d1,
            _proto_bytes,
            _proto_varint,
        )

        int_proto = _proto_varint(1, _flags_with_visibility(0)) + _proto_varint(3, 0)
        int_d1, int_d2 = _make_d1(int_proto, strings=["demo/InternalCache"])
        internal_cls = _build_kotlin_classfile(
            "demo/InternalCache",
            kind=1,
            d1=int_d1,
            d2=int_d2,
            methods=((0x0001, "flush", "()V"),),
        )

        strings = ["demo/PublicEntry", "show", "()V", "hidden", "()I", "parchment-mod"]
        pub_fn = (
            _proto_varint(9, _flags_with_visibility(3))
            + _proto_varint(6, 1)
            + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
        )
        int_fn = (
            _proto_varint(9, _flags_with_visibility(0))
            + _proto_varint(6, 3)
            + _proto_bytes(100, _proto_varint(1, 3) + _proto_varint(2, 4))
        )
        pub_proto = (
            _proto_varint(1, _flags_with_visibility(3))
            + _proto_varint(3, 0)
            + _proto_bytes(9, pub_fn)
            + _proto_bytes(9, int_fn)
            + _proto_varint(101, 5)
        )
        pub_d1, pub_d2 = _make_d1(pub_proto, strings=strings)
        public_cls = _build_kotlin_classfile(
            "demo/PublicEntry",
            kind=1,
            d1=pub_d1,
            d2=pub_d2,
            methods=(
                (0x0001, "show", "()V"),
                (0x0001, "hidden$parchment_mod", "()I"),
            ),
        )

        jar = _write_jar(
            self.root / "kt-vis.jar",
            [
                ("demo/InternalCache.class", internal_cls),
                ("demo/PublicEntry.class", public_cls),
            ],
        )
        text = format_abi_snapshot(extract_archive_abi(jar))
        self.assertIn("public final class demo/PublicEntry", text)
        self.assertIn("method public show ()V", text)
        self.assertNotIn("InternalCache", text)
        self.assertNotIn("hidden$parchment_mod", text)

    def test_cli_write_and_check_single_archive_and_repo_mode(self):
        script = str(Path(check_public_abi.__file__))
        snap = self.root / "cli.api"
        write_res = subprocess.run(
            [sys.executable, "-B", script, "--write", "--archive", str(self.base_aar), "--snapshot", str(snap)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, write_res.returncode, write_res.stderr)
        self.assertEqual(self.base_text, snap.read_text(encoding="utf-8"))

        ok_res = subprocess.run(
            [sys.executable, "-B", script, "--check", "--archive", str(self.base_aar), "--snapshot", str(snap)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, ok_res.returncode, ok_res.stderr)

        fake_repo = self.root / "fake-repo"
        (fake_repo / "gradle.properties").parent.mkdir(parents=True)
        (fake_repo / "gradle.properties").write_text("VERSION_NAME=3.1.0\n", encoding="utf-8")
        built_aar = fake_repo / "library/build/outputs/aar/library-release.aar"
        built_aar.parent.mkdir(parents=True)
        shutil.copyfile(self.base_aar, built_aar)
        repo_snap = fake_repo / "checks/abi/library.api"
        repo_snap.parent.mkdir(parents=True)
        repo_snap.write_text(self.base_text, encoding="utf-8")

        repo_ok = subprocess.run(
            [sys.executable, "-B", script, "--check", "--repo", str(fake_repo)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, repo_ok.returncode, repo_ok.stderr)

        repo_snap.write_text(self.base_text.replace("VERSION I = 7", "VERSION I = 999"), encoding="utf-8")
        repo_fail = subprocess.run(
            [sys.executable, "-B", script, "--check", "--repo", str(fake_repo)],
            capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(0, repo_fail.returncode)
        self.assertIn("VERSION I = 7", repo_fail.stderr)


if __name__ == "__main__":
    unittest.main()
