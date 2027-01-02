# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for check_public_abi extractor, snapshot parser, compat rules, and CLI."""

from __future__ import annotations

import io
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import check_public_abi as abi
from check_public_abi import (
    ACC_ABSTRACT,
    ACC_ANNOTATION,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_NATIVE,
    ACC_PROTECTED,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
    ACC_TRANSIENT,
    ACC_VARARGS,
    ACC_VOLATILE,
    ClassAbi,
    FieldAbi,
    MethodAbi,
    check_archive_abi,
    check_binary_compatibility,
    discover_repo_targets,
    extract_archive_abi,
    format_abi_snapshot,
    load_abi_surface,
    module_archive_path,
    parse_abi_snapshot,
)
from check_public_abi_test import _classfile_with_kotlin_metadata, _write_aar, _write_jar


def _minimal_classfile(
    internal_name: str,
    access_flags: int,
    *,
    super_name: str = "java/lang/Object",
    interfaces: tuple[str, ...] = (),
    fields: tuple[tuple[int, str, str], ...] = (),
    methods: tuple[tuple[int, str, str], ...] = (),
    inner_entries: tuple[tuple[str | None, str | None, str | None, int], ...] = (),
) -> bytes:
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
    super_idx = add_class(super_name)
    iface_idxs = [add_class(iface) for iface in interfaces]

    field_buf = bytearray()
    for fflags, fname, fdesc in fields:
        field_buf.extend(struct.pack(">HHHH", fflags, add_utf8(fname), add_utf8(fdesc), 0))

    method_buf = bytearray()
    for mflags, mname, mdesc in methods:
        method_buf.extend(struct.pack(">HHHH", mflags, add_utf8(mname), add_utf8(mdesc), 0))

    attrs = bytearray()
    attr_count = 0
    if inner_entries:
        attr_name = add_utf8("InnerClasses")
        inner_buf = bytearray(struct.pack(">H", len(inner_entries)))
        for inner_cls, outer_cls, inner_name, inner_flags in inner_entries:
            inner_idx = add_class(inner_cls) if inner_cls else 0
            outer_idx = add_class(outer_cls) if outer_cls else 0
            name_idx = add_utf8(inner_name) if inner_name else 0
            inner_buf.extend(struct.pack(">HHHH", inner_idx, outer_idx, name_idx, inner_flags))
        attrs.extend(struct.pack(">HI", attr_name, len(inner_buf)))
        attrs.extend(inner_buf)
        attr_count = 1

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHH", access_flags, this_idx, super_idx, len(iface_idxs)))
    for idx in iface_idxs:
        out.extend(struct.pack(">H", idx))
    out.extend(struct.pack(">H", len(fields)))
    out.extend(field_buf)
    out.extend(struct.pack(">H", len(methods)))
    out.extend(method_buf)
    out.extend(struct.pack(">H", attr_count))
    out.extend(attrs)
    return bytes(out)


class PublicAbiBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def test_modifier_and_header_formatters_cover_all_flags_and_kinds(self) -> None:
        self.assertEqual(
            abi._format_field_modifiers(
                ACC_PROTECTED | ACC_STATIC | ACC_FINAL | ACC_VOLATILE | ACC_TRANSIENT | ACC_ENUM
            ),
            "protected static final volatile transient enum",
        )
        self.assertEqual(
            abi._format_method_modifiers(ACC_PROTECTED | ACC_STATIC | ACC_ABSTRACT | ACC_FINAL | ACC_NATIVE | ACC_VARARGS),
            "protected static abstract final native varargs",
        )
        self.assertEqual(
            abi._format_class_header("p/Ann", ACC_PUBLIC | ACC_ANNOTATION | ACC_INTERFACE, None, ("java/lang/annotation/Annotation",)),
            "public @interface p/Ann extends java/lang/annotation/Annotation",
        )
        self.assertEqual(
            abi._format_class_header("p/Kind", ACC_PROTECTED | ACC_ENUM | ACC_FINAL, "java/lang/Enum", ()),
            "protected final enum p/Kind extends java/lang/Enum",
        )
        self.assertEqual(
            abi._format_class_header("p/Abs", ACC_PUBLIC | ACC_ABSTRACT, "java/lang/Object", ()),
            "public abstract class p/Abs extends java/lang/Object",
        )

    def test_extract_archive_abi_handles_hidden_interfaces_cycles_and_errors(self) -> None:
        # Hidden package-private interface hierarchy merged into public implementing class,
        # plus package-info.class, synthetic field/method/class, and non-class zip entry.
        hidden_iface = _minimal_classfile(
            "demo/HiddenIface",
            ACC_INTERFACE | ACC_ABSTRACT,
            interfaces=("demo/PublicIface", "demo/HiddenIface"),
            fields=((ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "H_CONST", "I"),),
            methods=((ACC_PUBLIC | ACC_ABSTRACT, "fromHidden", "()V"),),
        )
        public_iface = _minimal_classfile("demo/PublicIface", ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT)
        impl_cls = _minimal_classfile(
            "demo/Impl",
            ACC_PUBLIC,
            interfaces=("demo/HiddenIface",),
            fields=(
                (ACC_PUBLIC | ACC_SYNTHETIC, "$synth", "I"),
                (ACC_PUBLIC, "own", "I"),
            ),
            methods=(
                (ACC_STATIC, "<clinit>", "()V"),
                (ACC_PUBLIC | ACC_SYNTHETIC, "$synthM", "()V"),
                (ACC_PUBLIC, "fromHidden", "()V"),
                (ACC_PUBLIC, "ownMethod", "()V"),
            ),
        )
        synth_cls = _minimal_classfile("demo/SynthCls", ACC_PUBLIC | ACC_SYNTHETIC)
        pkg_info = _minimal_classfile("demo/package-info", ACC_INTERFACE | ACC_ABSTRACT | ACC_SYNTHETIC)
        # Hidden superclass cycle guard + synthetic inner class
        cycle_a = _minimal_classfile("demo/CycleA", 0, super_name="demo/CycleB")
        cycle_b = _minimal_classfile("demo/CycleB", 0, super_name="demo/CycleA")
        cycle_pub = _minimal_classfile("demo/CyclePub", ACC_PUBLIC, super_name="demo/CycleA")
        synth_inner = _minimal_classfile(
            "demo/Impl$SynthInner",
            ACC_PUBLIC,
            inner_entries=(("demo/Impl$SynthInner", "demo/Impl", "SynthInner", ACC_PUBLIC | ACC_SYNTHETIC),),
        )
        jar = _write_jar(
            self.root / "edges.jar",
            [
                ("META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\n"),
                ("demo/package-info.class", pkg_info),
                ("demo/HiddenIface.class", hidden_iface),
                ("demo/PublicIface.class", public_iface),
                ("demo/Impl.class", impl_cls),
                ("demo/SynthCls.class", synth_cls),
                ("demo/CycleA.class", cycle_a),
                ("demo/CycleB.class", cycle_b),
                ("demo/CyclePub.class", cycle_pub),
                ("demo/Impl$SynthInner.class", synth_inner),
            ],
        )
        classes = extract_archive_abi(jar)
        by_name = {c.internal_name: c for c in classes}
        self.assertIn("demo/Impl", by_name)
        self.assertIn("H_CONST", [f.name for f in by_name["demo/Impl"].fields])
        self.assertIn("implements demo/PublicIface", by_name["demo/Impl"].header)
        self.assertNotIn("demo/SynthCls", by_name)
        self.assertNotIn("demo/Impl$SynthInner", by_name)

        # Error branches in extract_archive_abi and load_abi_surface
        with self.assertRaises(FileNotFoundError):
            extract_archive_abi(self.root / "missing.jar")
        with self.assertRaises(FileNotFoundError):
            load_abi_surface(self.root / "missing.api")
        bad_suffix = self.root / "data.zip"
        bad_suffix.write_bytes(b"zip")
        with self.assertRaisesRegex(ValueError, "Unsupported archive suffix"):
            extract_archive_abi(bad_suffix)
        empty_aar = self.root / "empty.aar"
        with ZipFile(empty_aar, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"<manifest/>")
        with self.assertRaisesRegex(ValueError, "missing classes.jar"):
            extract_archive_abi(empty_aar)
        with self.assertRaisesRegex(ValueError, "Missing ABI snapshot"):
            check_archive_abi(jar, self.root / "no-snap.api")

    def test_snapshot_parser_covers_roundtrip_clauses_and_malformed_inputs(self) -> None:
        sample = (
            "// header\n\n"
            "@kotlin.Metadata\n"
            "public class demo/Full implements demo/I1, demo/I2 {\n"
            "    signature <T:Ljava/lang/Object;>Ljava/lang/Object;\n"
            "    field public final items Ljava/util/List; signature Ljava/util/List<TT;>; = 42\n"
            "    ctor public <init> (Ljava/util/List;)V signature (Ljava/util/List<TT;>;)V throws java/io/IOException\n"
            "    method public run ()V throws java/io/IOException, java/lang/Exception\n"
            "}\n"
            "public interface demo/Iface extends demo/Parent {\n"
            "}\n"
        )
        parsed = parse_abi_snapshot(sample)
        rendered = format_abi_snapshot(parsed)
        self.assertEqual(parse_abi_snapshot(rendered), parsed)

        for bad_header in (
            "public demo/MissingKind",
            "public interface demo/BadIface implements demo/Other",
            "public class demo/BadClass bogus demo/Other",
        ):
            with self.subTest(header=bad_header), self.assertRaises(ValueError):
                abi._parse_class_header(bad_header)

        for bad_field in (
            "field public onlyName",
            "field public x I trailing garbage",
        ):
            with self.subTest(field=bad_field), self.assertRaises(ValueError):
                abi._parse_field_line(bad_field)

        for bad_method in (
            "method public onlyName",
            "method public m ()V trailing garbage",
        ):
            with self.subTest(method=bad_method), self.assertRaises(ValueError):
                abi._parse_method_line(bad_method, is_constructor=False)

        for bad_snapshot in (
            "not a class header\n",
            "public class demo/A {\n    bogus line\n}\n",
            "public class demo/Unclosed {\n",
        ):
            with self.subTest(snapshot=bad_snapshot), self.assertRaises(ValueError):
                parse_abi_snapshot(bad_snapshot)

    def test_check_binary_compatibility_covers_all_remaining_breaking_and_addition_rules(self) -> None:
        self.assertEqual(abi._visibility_of("static final"), "")
        base = (
            ClassAbi(
                internal_name="p/Target",
                header="protected class p/Target extends p/SuperA implements p/If1",
                signature=None,
                has_kotlin_metadata=True,
                fields=(
                    FieldAbi("public", "fVis", "I", "LI;", None),
                    FieldAbi("public", "fStatic", "I", None, None),
                    FieldAbi("public", "fMut", "I", None, None),
                ),
                constructors=(
                    MethodAbi(True, "public varargs", "<init>", "([I)V", "([I)V", ()),
                ),
                methods=(
                    MethodAbi(False, "public", "mStatic", "()V", None, ()),
                    MethodAbi(False, "public", "mConc", "()V", None, ()),
                ),
            ),
            ClassAbi(
                internal_name="p/KindSwitch",
                header="public class p/KindSwitch extends java/lang/Object",
                signature=None,
                has_kotlin_metadata=False,
                fields=(),
                constructors=(),
                methods=(),
            ),
        )
        cand = (
            ClassAbi(
                internal_name="p/Target",
                header="public abstract class p/Target extends p/SuperB implements p/If2",
                signature=None,
                has_kotlin_metadata=False,
                fields=(
                    FieldAbi("protected", "fVis", "I", "LJ;", None),
                    FieldAbi("public static", "fStatic", "I", None, None),
                    FieldAbi("public final", "fMut", "I", None, None),
                ),
                constructors=(
                    MethodAbi(True, "protected", "<init>", "([I)V", "([J)V", ()),
                    MethodAbi(True, "public", "<init>", "(I)V", None, ()),
                ),
                methods=(
                    MethodAbi(False, "public static", "mStatic", "()V", None, ()),
                    MethodAbi(False, "public abstract", "mConc", "()V", None, ()),
                ),
            ),
            ClassAbi(
                internal_name="p/KindSwitch",
                header="protected interface p/KindSwitch",
                signature=None,
                has_kotlin_metadata=True,
                fields=(),
                constructors=(),
                methods=(),
            ),
        )
        report = check_binary_compatibility(base, cand)
        breaking_cats = {i.category for i in report.breaking}
        addition_cats = {i.category for i in report.additions}
        for expected_break in (
            "class-kind-changed",
            "class-visibility-narrowed",
            "class-abstracted",
            "class-superclass-changed",
            "class-interface-removed",
            "kotlin-metadata-removed",
            "field-visibility-narrowed",
            "field-static-changed",
            "field-final-added",
            "field-signature-changed",
            "constructor-visibility-narrowed",
            "constructor-varargs-removed",
            "constructor-signature-changed",
            "method-static-changed",
            "method-abstract-added",
        ):
            self.assertIn(expected_break, breaking_cats)
        for expected_add in (
            "class-visibility-widened",
            "class-interface-added",
            "kotlin-metadata-added",
            "added-constructor",
        ):
            self.assertIn(expected_add, addition_cats)
        formatted = report.format_report(strict_exact=True)
        self.assertIn("Breaking ABI changes", formatted)
        self.assertIn("Unreviewed ABI additions", formatted)

    def test_module_archive_path_discover_repo_targets_and_in_process_main(self) -> None:
        repo = self.root / "repo"
        repo.mkdir()
        (repo / "gradle.properties").write_text("VERSION_NAME=3.2.0\n", encoding="utf-8")
        self.assertEqual(
            module_archive_path(repo, "layout-compiler"),
            repo / "layout-compiler/build/libs/parchment-layout-compiler-3.2.0.jar",
        )
        self.assertEqual(
            module_archive_path(repo, "compose"),
            repo / "compose/build/outputs/aar/parchment-compose-release.aar",
        )
        self.assertEqual(
            module_archive_path(repo, "coroutines"),
            repo / "coroutines/build/outputs/aar/parchment-coroutines-release.aar",
        )
        with self.assertRaisesRegex(ValueError, "Unknown Parchment module"):
            module_archive_path(repo, "bogus")
        with self.assertRaisesRegex(ValueError, "Missing ABI snapshot directory"):
            discover_repo_targets(repo)
        (repo / "checks/abi").mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, r"No \.api snapshot files"):
            discover_repo_targets(repo)

        # In-process main() across --write, --check, --check --compat, --check-compat, and parser errors
        aar = _write_aar(
            repo / "library/build/outputs/aar/library-release.aar",
            [("demo/Host.class", _classfile_with_kotlin_metadata("demo/Host", include_metadata=True))],
        )
        snap = repo / "checks/abi/library.api"
        with patch("sys.stdout", io.StringIO()):
            abi.main(["--write", "--archive", str(aar), "--snapshot", str(snap)])
            abi.main(["--check", "--archive", str(aar), "--snapshot", str(snap)])
            abi.main(["--check", "--repo", str(repo)])
            abi.main(["--check", "--compat", "--repo", str(repo)])
            abi.main(["--check-compat", str(snap), str(aar)])

        # Incompatible candidate triggers parser.exit(1)
        aar_broken = _write_aar(
            self.root / "broken.aar",
            [("demo/Host.class", _classfile_with_kotlin_metadata("demo/Host", include_metadata=False))],
        )
        with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
            abi.main(["--check-compat", str(snap), str(aar_broken)])
        self.assertEqual(ctx.exception.code, 1)

        with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
            abi.main(["--check", "--compat", "--archive", str(aar_broken), "--snapshot", str(snap)])
        self.assertEqual(ctx.exception.code, 1)

        # Invalid flag combinations
        for bad_argv in (
            ["--check-compat", str(snap), str(aar), "--repo", str(repo)],
            ["--check", "--archive", str(aar)],
            ["--check"],
            ["--check", "--archive", str(self.root / "missing.aar"), "--snapshot", str(snap)],
        ):
            with patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit) as ctx:
                abi.main(bad_argv)
            self.assertNotEqual(ctx.exception.code, 0)
