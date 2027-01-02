# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch coverage tests for parchment_verify.classfile."""

from __future__ import annotations

import io
import math
from pathlib import Path
import struct
import sys
import unittest
from zipfile import ZipFile

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from parchment_verify import classfile as cf


def _varint(value: int) -> bytes:
    out = bytearray()
    while True:
        chunk = value & 0x7F
        value >>= 7
        if value:
            out.append(chunk | 0x80)
        else:
            out.append(chunk)
            return bytes(out)


def _p_varint(field: int, value: int) -> bytes:
    return _varint((field << 3) | 0) + _varint(value)


def _p_bytes(field: int, payload: bytes) -> bytes:
    return _varint((field << 3) | 2) + _varint(len(payload)) + payload


def _encode_d1(raw: bytes) -> tuple[str, ...]:
    # Use marker 0 (raw byte escape) for exact round-trip in decode_bit_encoding.
    return ("\x00" + "".join(chr(b) for b in raw),)


def _encode_7bit(raw: bytes) -> str:
    # Pack 8-bit bytes into 7-bit Kotlin BitEncoding characters (+1 mod 128).
    chars: list[str] = []
    acc = 0
    bits = 0
    for byte in raw:
        acc |= byte << bits
        bits += 8
        while bits >= 7:
            val = acc & 0x7F
            chars.append(chr((val + 1) & 0x7F))
            acc >>= 7
            bits -= 7
    if bits:
        chars.append(chr(((acc & 0x7F) + 1) & 0x7F))
    return "".join(chars)


class _ConstPoolBuilder:
    def __init__(self) -> None:
        self._entries: list[bytes] = []
        self._count = 1
        self._utf8: dict[str, int] = {}
        self._classes: dict[str, int] = {}

    def add_raw(self, raw: bytes, slots: int = 1) -> int:
        idx = self._count
        self._entries.append(raw)
        self._count += slots
        return idx

    def utf8(self, text: str) -> int:
        if text not in self._utf8:
            encoded = text.encode("utf-8").replace(b"\x00", b"\xc0\x80")
            self._utf8[text] = self.add_raw(struct.pack(">BH", 1, len(encoded)) + encoded)
        return self._utf8[text]

    def cls(self, name: str) -> int:
        if name not in self._classes:
            self._classes[name] = self.add_raw(struct.pack(">BH", 7, self.utf8(name)))
        return self._classes[name]

    def integer(self, value: int) -> int:
        return self.add_raw(struct.pack(">Bi", 3, value))

    def flt(self, bits: int) -> int:
        return self.add_raw(struct.pack(">BI", 4, bits))

    def lng(self, value: int) -> int:
        return self.add_raw(struct.pack(">Bq", 5, value), slots=2)

    def dbl(self, bits: int) -> int:
        return self.add_raw(struct.pack(">BQ", 6, bits), slots=2)

    def string(self, text: str) -> int:
        return self.add_raw(struct.pack(">BH", 8, self.utf8(text)))

    def nat(self, name: str, desc: str) -> int:
        return self.add_raw(struct.pack(">BHH", 12, self.utf8(name), self.utf8(desc)))

    def methodref(self, owner: str, name: str, desc: str, *, iface: bool = False) -> int:
        tag = 11 if iface else 10
        return self.add_raw(struct.pack(">BHH", tag, self.cls(owner), self.nat(name, desc)))

    def to_bytes(self) -> bytes:
        return struct.pack(">IHHH", 0xCAFEBABE, 0, 55, self._count) + b"".join(self._entries)


def _attr(cp: _ConstPoolBuilder, name: str, payload: bytes) -> bytes:
    return struct.pack(">HI", cp.utf8(name), len(payload)) + payload


def _build_class(
    internal_name: str,
    *,
    access_flags: int = cf.ACC_PUBLIC,
    super_name: str | None = "java/lang/Object",
    interfaces: tuple[str, ...] = (),
    fields: list[tuple[int, str, str, list[tuple[str, bytes]]]] | None = None,
    methods: list[tuple[int, str, str, list[tuple[str, bytes]]]] | None = None,
    class_attrs: list[tuple[str, bytes]] | None = None,
    extra_cp: list[tuple[bytes, int]] | None = None,
    cp: _ConstPoolBuilder | None = None,
) -> bytes:
    cp = cp or _ConstPoolBuilder()
    this_idx = cp.cls(internal_name)
    super_idx = cp.cls(super_name) if super_name else 0
    iface_idxs = [cp.cls(i) for i in interfaces]
    for raw, slots in extra_cp or ():
        cp.add_raw(raw, slots=slots)

    field_chunks = []
    for f_flags, f_name, f_desc, f_attrs in fields or ():
        attr_bytes = b"".join(_attr(cp, a_name, a_val) for a_name, a_val in f_attrs)
        field_chunks.append(
            struct.pack(">HHHH", f_flags, cp.utf8(f_name), cp.utf8(f_desc), len(f_attrs)) + attr_bytes
        )

    method_chunks = []
    for m_flags, m_name, m_desc, m_attrs in methods or ():
        attr_bytes = b"".join(_attr(cp, a_name, a_val) for a_name, a_val in m_attrs)
        method_chunks.append(
            struct.pack(">HHHH", m_flags, cp.utf8(m_name), cp.utf8(m_desc), len(m_attrs)) + attr_bytes
        )

    cls_attr_bytes = b"".join(_attr(cp, a_name, a_val) for a_name, a_val in (class_attrs or ()))

    body = bytearray()
    body += struct.pack(">HHHH", access_flags, this_idx, super_idx, len(iface_idxs))
    for idx in iface_idxs:
        body += struct.pack(">H", idx)
    body += struct.pack(">H", len(field_chunks)) + b"".join(field_chunks)
    body += struct.pack(">H", len(method_chunks)) + b"".join(method_chunks)
    body += struct.pack(">H", len(class_attrs or ())) + cls_attr_bytes
    return cp.to_bytes() + bytes(body)


def _rva_kotlin_metadata(
    cp: _ConstPoolBuilder,
    *,
    kind: int = 1,
    mv: tuple[int, ...] = (2, 1, 0),
    d1: tuple[str, ...] = (),
    d2: tuple[str, ...] = (),
    xs: str | None = None,
    xi: int | None = None,
    extra_annotation: bool = False,
) -> bytes:
    anns: list[bytes] = []
    if extra_annotation:
        # Exercise extract=False branches across primitive, enum, nested annotation, and array.
        nested = struct.pack(">HH", cp.utf8("Ltest/Inner;"), 0)
        pairs = [
            struct.pack(">HBH", cp.utf8("p"), ord("I"), cp.integer(1)),
            struct.pack(">HBHH", cp.utf8("e"), ord("e"), cp.utf8("Ltest/E;"), cp.utf8("A")),
            struct.pack(">HB", cp.utf8("a"), ord("@")) + nested,
            struct.pack(">HBHBH", cp.utf8("arr"), ord("["), 1, ord("s"), cp.utf8("x")),
        ]
        anns.append(struct.pack(">HH", cp.utf8("Ltest/Other;"), len(pairs)) + b"".join(pairs))

    meta_pairs = [
        struct.pack(">HBH", cp.utf8("k"), ord("I"), cp.integer(kind)),
        struct.pack(">HBH", cp.utf8("mv"), ord("["), len(mv))
        + b"".join(struct.pack(">BH", ord("I"), cp.integer(v)) for v in mv),
        struct.pack(">HBH", cp.utf8("d1"), ord("["), len(d1))
        + b"".join(struct.pack(">BH", ord("s"), cp.utf8(s)) for s in d1),
        struct.pack(">HBH", cp.utf8("d2"), ord("["), len(d2))
        + b"".join(struct.pack(">BH", ord("s"), cp.utf8(s)) for s in d2),
        # Also include a non-s/I primitive tag 'c' under extract=True.
        struct.pack(">HBH", cp.utf8("other"), ord("c"), cp.utf8("Ljava/lang/String;")),
    ]
    if xs is not None:
        meta_pairs.append(struct.pack(">HBH", cp.utf8("xs"), ord("s"), cp.utf8(xs)))
    if xi is not None:
        meta_pairs.append(struct.pack(">HBH", cp.utf8("xi"), ord("I"), cp.integer(xi)))
    anns.append(
        struct.pack(">HH", cp.utf8(cf.KOTLIN_METADATA_DESCRIPTOR), len(meta_pairs))
        + b"".join(meta_pairs)
    )
    return struct.pack(">H", len(anns)) + b"".join(anns)


class ClassfileKotlinMetadataBranchTests(unittest.TestCase):
    def test_kotlin_metadata_helpers_and_bit_encoding(self) -> None:
        self.assertEqual(cf._decode_mutf8(b"a\xc0\x80b"), "a\x00b")
        self.assertEqual(cf.decode_bit_encoding(()), b"")
        self.assertEqual(cf.decode_bit_encoding(("\x00AB", "C")), b"ABC")
        payload = bytes(range(12))
        encoded = _encode_7bit(payload)
        self.assertEqual(cf.decode_bit_encoding(("\uffff" + encoded,)), payload)
        self.assertEqual(cf.decode_bit_encoding((encoded,)), payload)

        meta = cf.KotlinMetadata(
            kind=1,
            metadata_version=(2, 1, 0),
            class_visibility="public",
            module_name="my-mod.1",
            has_public_declarations=True,
            member_visibilities={("exactPub", "()V"): "public", ("exactInt", "()V"): "internal"},
            method_name_visibilities={"onlyInt": frozenset({"internal"}), "mixed": frozenset({"internal", "public"})},
            field_visibilities={("fPub", "I"): "public", ("fInt", "I"): "internal"},
            field_name_visibilities={"fnInt": frozenset({"internal"}), "fnPub": frozenset({"public"})},
            non_public_method_names=frozenset({"secret"}),
        )
        self.assertFalse(meta.is_synthetic_class)
        self.assertEqual(meta.mangled_module_suffix, "$my_mod_1")
        self.assertTrue(meta.is_class_public_api())
        self.assertFalse(meta.is_method_non_public("exactPub", "()V"))
        self.assertTrue(meta.is_method_non_public("exactInt", "()V"))
        self.assertTrue(meta.is_method_non_public("foo$my_mod_1", "()V"))
        self.assertTrue(meta.is_method_non_public("secret$default", "()V"))
        self.assertTrue(meta.is_method_non_public("onlyInt", "()I"))
        self.assertFalse(meta.is_method_non_public("mixed", "()I"))
        self.assertFalse(meta.is_method_non_public("unknown", "()I"))
        self.assertFalse(meta.is_field_non_public("fPub", "I"))
        self.assertTrue(meta.is_field_non_public("fInt", "I"))
        self.assertTrue(meta.is_field_non_public("fnInt", "J"))
        self.assertFalse(meta.is_field_non_public("fnPub", "J"))
        self.assertFalse(meta.is_field_non_public("missing", "J"))

        # Other metadata kinds and None module_name
        synth = cf.decode_kotlin_metadata(3, (2, 1), (), ())
        self.assertTrue(synth.is_synthetic_class)
        self.assertIsNone(synth.mangled_module_suffix)
        self.assertFalse(synth.is_class_public_api())
        multifile = cf.decode_kotlin_metadata(4, (2, 1), (), ())
        self.assertTrue(multifile.is_class_public_api())
        empty_raw = cf.decode_kotlin_metadata(1, (2, 1), ("\x00",), ())
        self.assertTrue(empty_raw.is_class_public_api())

    def test_protobuf_and_string_table_resolver_branches(self) -> None:
        with self.assertRaisesRegex(ValueError, "Malformed protobuf varint"):
            cf._read_varint(b"\x80" * 11, 0, 11)
        with self.assertRaisesRegex(ValueError, "Truncated protobuf varint"):
            cf._read_varint(b"\x80", 0, 1)

        # Wire types 0, 1, 2, 5 valid + truncated + unsupported
        valid = _p_varint(1, 7) + _varint((2 << 3) | 1) + b"12345678" + _p_bytes(3, b"hi") + _varint((4 << 3) | 5) + b"1234"
        fields = list(cf._iter_proto_fields(valid, 0, len(valid)))
        self.assertEqual([f[1] for f in fields], [0, 1, 2, 5])
        for bad, msg in (
            (_varint((1 << 3) | 1) + b"123", "64-bit"),
            (_varint((1 << 3) | 2) + _varint(5) + b"12", "length-delimited"),
            (_varint((1 << 3) | 5) + b"12", "32-bit"),
            (_varint((1 << 3) | 3), "Unsupported protobuf wire type"),
        ):
            with self.assertRaisesRegex(ValueError, msg):
                list(cf._iter_proto_fields(bad, 0, len(bad)))

        # StringTableTypes records exercising string, predefined (valid & invalid), fallback,
        # substring_index (unpacked & packed), replace_char (unpacked & packed), ops 1 & 2, range_count.
        rec0 = _p_bytes(6, b"Lfoo$Bar;") + _p_varint(3, 2)  # DESC_TO_CLASS_ID -> foo.Bar
        rec1 = _p_varint(2, 0) + _p_varint(4, 0) + _p_varint(4, 6) + _p_varint(5, ord("k")) + _p_varint(5, ord("K"))
        rec2 = _p_varint(2, 999) + _p_varint(3, 1)  # out-of-range predefined -> fallback to d2[2]
        rec3 = (
            _p_varint(1, 2)  # range_count = 2 -> indices 3 and 4
            + _p_bytes(4, _varint(0) + _varint(4))  # packed substring_index
            + _p_bytes(5, _varint(ord("a")) + _varint(ord("A")))  # packed replace_char
        )
        rec5 = _p_bytes(6, b"x") + _p_varint(3, 2)  # len < 2 with op 2
        st = b"".join(_p_bytes(1, r) for r in (rec0, rec1, rec2, rec3, rec5))
        d2 = ("d0", "d1", "a$b", "abcdZ", "efghZ", "x", "tail")
        resolver = cf._parse_string_table_types(st, 0, len(st), d2)
        self.assertEqual(resolver.get_string(0), "foo.Bar")
        self.assertEqual(resolver.get_string(1), "Kotlin")
        self.assertEqual(resolver.get_string(2), "a.b")
        self.assertEqual(resolver.get_string(3), "Abcd")
        self.assertEqual(resolver.get_string(4), "efgh")
        self.assertEqual(resolver.get_string(5), "x")
        self.assertEqual(resolver.get_string(6), "tail")
        self.assertEqual(resolver.get_string(99), "")

        with self.assertRaisesRegex(ValueError, "Truncated Kotlin StringTableTypes"):
            cf.decode_kotlin_metadata(1, (2, 1), _encode_d1(_varint(50) + b"\x00"), ())

    def test_decode_kotlin_class_and_package_metadata_branches(self) -> None:
        self.assertEqual(cf._default_getter_name("isActive"), "isActive")
        self.assertEqual(cf._default_getter_name("island"), "getIsland")
        self.assertEqual(cf._default_setter_name("isActive"), "setActive")
        self.assertEqual(cf._default_setter_name("count"), "setCount")

        d2 = (
            "mod",       # 0
            "()V",       # 1
            "fnKt",      # 2
            "fnJvm",     # 3
            "isReady",   # 4
            "myField",   # 5
            "I",         # 6
            "getCustom", # 7
            "()I",       # 8
            "setCustom", # 9
            "(I)V",      # 10
            "prop$annotations",  # 11
            "prop$delegate",     # 12
            "plainProp", # 13
        )
        st = b""
        # Constructor (internal: flags = 0 << 1 = 0)
        ctor_sig = _p_varint(2, 1)
        ctor = _p_varint(1, 0) + _p_bytes(100, ctor_sig)
        # Function with old_flags=0 (internal), kotlin_name != jvm_name
        fn_sig = _p_varint(1, 3) + _p_varint(2, 1)
        fn = _p_varint(1, 0) + _p_varint(2, 2) + _p_bytes(100, fn_sig)
        # Property 1 with all 5 jvm property signatures + non-wire-2 field + getter/setter flags
        prop_jvm = (
            _p_varint(9, 1)  # ignored non-wire-2
            + _p_bytes(1, _p_varint(1, 5) + _p_varint(2, 6))
            + _p_bytes(2, _p_varint(1, 11) + _p_varint(2, 1))
            + _p_bytes(3, _p_varint(1, 7) + _p_varint(2, 8))
            + _p_bytes(4, _p_varint(1, 9) + _p_varint(2, 10))
            + _p_bytes(5, _p_varint(1, 12) + _p_varint(2, 1))
        )
        prop1 = (
            _p_varint(11, 3 << 1)  # public
            + _p_varint(2, 4)
            + _p_varint(7, 3 << 1)  # public getter
            + _p_varint(8, 0)       # internal setter
            + _p_bytes(100, prop_jvm)
        )
        # Property 2 without jvm extension -> default field/getter/setter names, old_flags=internal
        prop2 = _p_varint(1, 0) + _p_varint(2, 13)
        cls_proto = (
            _p_varint(1, 3 << 1)
            + _p_bytes(8, ctor)
            + _p_bytes(9, fn)
            + _p_bytes(10, prop1)
            + _p_bytes(10, prop2)
            + _p_varint(101, 0)
        )
        raw_cls = _varint(len(st)) + st + cls_proto
        meta = cf.decode_kotlin_metadata(1, (2, 1), _encode_d1(raw_cls), d2)
        self.assertEqual(meta.module_name, "mod")
        self.assertTrue(meta.is_class_public_api())
        self.assertTrue(meta.is_method_non_public("<init>", "()V"))
        self.assertTrue(meta.is_method_non_public("fnJvm", "()V"))
        self.assertIn("fnKt", meta.non_public_method_names)
        self.assertFalse(meta.is_method_non_public("getCustom", "()I"))
        self.assertTrue(meta.is_method_non_public("setCustom", "(I)V"))
        self.assertFalse(meta.is_method_non_public("prop$annotations", "()V"))
        self.assertFalse(meta.is_method_non_public("prop$delegate", "()V"))
        self.assertTrue(meta.is_method_non_public("getPlainProp", "()I"))
        self.assertTrue(meta.is_method_non_public("setPlainProp", "(I)V"))
        self.assertTrue(meta.is_field_non_public("plainProp", "I"))
        self.assertFalse(meta.is_field_non_public("myField", "I"))

        # Package (kind=2) with no declarations -> has_public_declarations False
        empty_pkg = cf.decode_kotlin_metadata(2, (2, 1), _encode_d1(_varint(0)), d2)
        self.assertFalse(empty_pkg.is_class_public_api())

        # Package (kind=5) with public function and public property + module_name
        pub_fn = _p_varint(9, 3 << 1) + _p_varint(2, 2)
        pkg_proto = _p_bytes(3, pub_fn) + _p_bytes(4, prop1) + _p_varint(101, 0)
        pkg = cf.decode_kotlin_metadata(5, (2, 1), _encode_d1(_varint(0) + pkg_proto), d2)
        self.assertTrue(pkg.is_class_public_api())
        self.assertEqual(pkg.module_name, "mod")


class ClassfileBytecodeAndJarBranchTests(unittest.TestCase):
    def test_constant_pool_errors_and_constant_values(self) -> None:
        for bad, msg in (
            (b"\xca\xfe", "truncated"),
            (struct.pack(">IHHH", 0xDEADBEEF, 0, 55, 1), "Invalid Java classfile header"),
            (struct.pack(">IHHH", 0xCAFEBABE, 0, 55, 0), "invalid constant pool count"),
            (struct.pack(">IHHHBH", 0xCAFEBABE, 0, 55, 2, 1, 99), "truncated CONSTANT_Utf8"),
            (struct.pack(">IHHHBq", 0xCAFEBABE, 0, 55, 2, 5, 1), "two-slot constant"),
            (struct.pack(">IHHHBd", 0xCAFEBABE, 0, 55, 2, 6, 1.0), "two-slot constant"),
            (struct.pack(">IHHHB", 0xCAFEBABE, 0, 55, 2, 99), "Unsupported constant pool tag"),
            (struct.pack(">IHHHB", 0xCAFEBABE, 0, 55, 2, 15) + b"\x01", "extends past EOF"),
            (struct.pack(">IHHHB", 0xCAFEBABE, 0, 55, 2, 3), "truncated or malformed"),
        ):
            with self.assertRaisesRegex(ValueError, msg):
                cf._parse_constant_pool(bad, "bad.class")

        cp: list[tuple[object, ...] | None] = [
            None,
            ("Utf8", "hi"),
            (3, 1),
            (3, 0),
            (3, 65),
            (5, 42),
            (4, float("nan"), 0x7FC00000),
            (4, float("inf"), 0x7F800000),
            (4, float("-inf"), 0xFF800000),
            (4, -0.0, 0x80000000),
            (4, 1.5, struct.unpack(">I", struct.pack(">f", 1.5))[0]),
            (6, float("nan"), 0x7FF8000000000000),
            (6, float("inf"), 0x7FF0000000000000),
            (6, float("-inf"), 0xFFF0000000000000),
            (6, -0.0, 0x8000000000000000),
            (6, 2.25, struct.unpack(">Q", struct.pack(">d", 2.25))[0]),
            (8, 1),
            (7, 1),
        ]
        self.assertEqual(cf._format_constant_value(cp, 2, "Z", "x"), "true")
        self.assertEqual(cf._format_constant_value(cp, 3, "Z", "x"), "false")
        self.assertEqual(cf._format_constant_value(cp, 4, "C", "x"), '"A"')
        self.assertEqual(cf._format_constant_value(cp, 4, "I", "x"), "65")
        self.assertEqual(cf._format_constant_value(cp, 5, "J", "x"), "42L")
        self.assertEqual(cf._format_constant_value(cp, 6, "F", "x"), "Float.NaN")
        self.assertEqual(cf._format_constant_value(cp, 7, "F", "x"), "Float.POSITIVE_INFINITY")
        self.assertEqual(cf._format_constant_value(cp, 8, "F", "x"), "Float.NEGATIVE_INFINITY")
        self.assertEqual(cf._format_constant_value(cp, 9, "F", "x"), "-0.0f")
        self.assertEqual(cf._format_constant_value(cp, 10, "F", "x"), "1.5f")
        self.assertEqual(cf._format_constant_value(cp, 11, "D", "x"), "Double.NaN")
        self.assertEqual(cf._format_constant_value(cp, 12, "D", "x"), "Double.POSITIVE_INFINITY")
        self.assertEqual(cf._format_constant_value(cp, 13, "D", "x"), "Double.NEGATIVE_INFINITY")
        self.assertEqual(cf._format_constant_value(cp, 14, "D", "x"), "-0.0")
        self.assertEqual(cf._format_constant_value(cp, 15, "D", "x"), "2.25")
        self.assertEqual(cf._format_constant_value(cp, 16, "Ljava/lang/String;", "x"), '"hi"')
        with self.assertRaisesRegex(ValueError, "invalid ConstantValue index"):
            cf._format_constant_value(cp, 0, "I", "x")
        with self.assertRaisesRegex(ValueError, "unsupported ConstantValue"):
            cf._format_constant_value(cp, 17, "I", "x")

        # _cp_utf8 / _cp_class_name / _cp_int bounds & wrong-tag errors
        for fn in (cf._cp_utf8, cf._cp_class_name, cf._cp_int):
            with self.assertRaisesRegex(ValueError, "out of bounds"):
                fn(cp, 99, "x")
        with self.assertRaisesRegex(ValueError, "CONSTANT_Utf8"):
            cf._cp_utf8(cp, 2, "x")
        with self.assertRaisesRegex(ValueError, "CONSTANT_Class"):
            cf._cp_class_name(cp, 1, "x")
        with self.assertRaisesRegex(ValueError, "CONSTANT_Integer"):
            cf._cp_int(cp, 1, "x")

        # Unsupported element_value tag
        with self.assertRaisesRegex(ValueError, "unsupported annotation element_value tag"):
            cf._read_element_value(b"?", 0, cp, "x", extract=True)

    def test_scan_code_invokestatic_and_methodref_branches(self) -> None:
        cp: list[tuple[object, ...] | None] = [
            None,
            ("Utf8", "com/example/Util"),
            (7, 1),
            ("Utf8", "run"),
            ("Utf8", "()V"),
            (12, 3, 4),
            (10, 2, 5),
            (11, 2, 5),
            (10, 2, 1),  # bad NameAndType ref
        ]
        self.assertEqual(cf._resolve_methodref(cp, 7, "x"), "com/example/Util.run:()V")
        with self.assertRaisesRegex(ValueError, "invalid invokestatic"):
            cf._resolve_methodref(cp, 1, "x")
        with self.assertRaisesRegex(ValueError, "malformed method NameAndType"):
            cf._resolve_methodref(cp, 8, "x")

        # Valid sequence: tableswitch + lookupswitch + wide iinc + wide iload + invokestatic + return
        code = (
            b"\xaa\x00\x00\x00" + struct.pack(">iiiii", 0, 0, 1, 4, 8)
            + b"\xab" + struct.pack(">iiii", 0, 1, 10, 20)  # pc=24 -> base=28 (pad 3? wait: len above is 24, so pc=24 needs 3 pad bytes)
        )
        # Recompute exact padding: tableswitch is 4 + 20 = 24 bytes, so next pc=24 -> (24+1)%4=1 -> pad=3
        code = (
            b"\xaa\x00\x00\x00" + struct.pack(">iiiii", 0, 0, 1, 4, 8)
            + b"\xab\x00\x00\x00" + struct.pack(">iiii", 0, 1, 10, 20)
            + b"\xc4\x84\x00\x01\x00\x02"
            + b"\xc4\x15\x00\x01"
            + b"\xb8\x00\x06"
            + b"\xb1"
        )
        calls: set[str] = set()
        cf._scan_code_invokestatic(code, cp, calls, "x")
        self.assertEqual(calls, {"com/example/Util.run:()V"})

        for bad_code, msg in (
            (b"\xaa\x00\x00", "truncated tableswitch bytecode"),
            (b"\xaa\x00\x00\x00" + struct.pack(">iii", 0, 5, 2), "invalid tableswitch bounds"),
            (b"\xaa\x00\x00\x00" + struct.pack(">iii", 0, 0, 2), "truncated tableswitch jump table"),
            (b"\xab\x00\x00", "truncated lookupswitch bytecode"),
            (b"\xab\x00\x00\x00" + struct.pack(">ii", 0, -1), "invalid lookupswitch pair count"),
            (b"\xab\x00\x00\x00" + struct.pack(">ii", 0, 2), "truncated lookupswitch pairs"),
            (b"\xc4", "truncated wide bytecode"),
            (b"\xc4\xff\x00\x00", "unsupported wide sub-opcode"),
            (b"\xc4\x84\x00\x01", "truncated wide operand"),
            (b"\xfe", "unsupported JVM opcode"),
            (b"\xb8\x00", "truncated JVM instruction"),
        ):
            with self.assertRaisesRegex(ValueError, msg):
                cf._scan_code_invokestatic(bad_code, cp, set(), "x")

    def test_parse_classfile_helpers_and_jar_visibility(self) -> None:
        cp = _ConstPoolBuilder()
        const_idx = cp.integer(7)
        sig_idx = cp.utf8("Ljava/lang/String;")
        m_sig_idx = cp.utf8("()V")
        c_sig_idx = cp.utf8("<T:Ljava/lang/Object;>Ljava/lang/Object;")
        ex_idx = cp.cls("java/io/IOException")
        mref = cp.methodref("com/example/Helper", "call", "()V")
        code_bytes = struct.pack(">HHIBHB", 1, 1, 4, 0xB8, mref, 0xB1)
        rva = _rva_kotlin_metadata(cp, kind=1, xs="extra", xi=3, extra_annotation=True)
        inner_payload = struct.pack(
            ">HHHHH", 1, cp.cls("com/example/Full$Inner"), cp.cls("com/example/Full"), cp.utf8("Inner"), cf.ACC_PUBLIC
        )
        cls_bytes = _build_class(
            "com/example/Full",
            interfaces=("java/io/Serializable",),
            fields=[
                (
                    cf.ACC_PUBLIC | cf.ACC_STATIC | cf.ACC_FINAL,
                    "X",
                    "I",
                    [
                        ("Signature", struct.pack(">H", sig_idx)),
                        ("ConstantValue", struct.pack(">H", const_idx)),
                        ("Ignored", b""),
                    ],
                )
            ],
            methods=[
                (
                    cf.ACC_PUBLIC,
                    "work",
                    "()V",
                    [
                        ("Signature", struct.pack(">H", m_sig_idx)),
                        ("Exceptions", struct.pack(">HH", 1, ex_idx)),
                        ("Code", code_bytes),
                    ],
                )
            ],
            class_attrs=[
                ("Signature", struct.pack(">H", c_sig_idx)),
                ("RuntimeVisibleAnnotations", rva),
                ("InnerClasses", inner_payload),
            ],
            extra_cp=[
                (struct.pack(">BH", 16, cp.utf8("()V")), 1),  # MethodType
                (struct.pack(">BH", 15, 0) + b"\x00", 1),      # MethodHandle (3 bytes)
                (struct.pack(">BI", 4, 0x3F800000), 1),        # Float
                (struct.pack(">Bq", 5, 9), 2),                 # Long
                (struct.pack(">BQ", 6, struct.unpack(">Q", struct.pack(">d", math.pi))[0]), 2),
            ],
            cp=cp,
        )
        parsed = cf.parse_classfile(cls_bytes, "Full.class", parse_code=True)
        self.assertTrue(parsed.has_kotlin_metadata)
        self.assertIsNone(parsed.self_inner_entry)
        self.assertEqual(parsed.fields[0].constant_value, "7")
        self.assertEqual(parsed.methods[0].exceptions, ("java/io/IOException",))
        self.assertEqual(parsed.methods[0].invokestatic_calls, frozenset({"com/example/Helper.call:()V"}))
        self.assertEqual(cf.parse_classfile_header(cls_bytes), ("com/example/Full", cf.ACC_PUBLIC))
        name, flags, inners = cf.parse_class_structure(cls_bytes)
        self.assertEqual((name, flags, len(inners)), ("com/example/Full", cf.ACC_PUBLIC, 1))
        m_name, methods = cf.parse_class_methods(cls_bytes)
        self.assertEqual((m_name, methods), ("com/example/Full", frozenset({("work", "()V")})))
        self.assertEqual(cf.extract_invokestatic_calls(cls_bytes), {"com/example/Helper.call:()V"})

        # Truncated classfile header / attributes / Code / RVA errors
        with self.assertRaisesRegex(ValueError, "truncated classfile header"):
            cf.parse_classfile_header(struct.pack(">IHHH", 0xCAFEBABE, 0, 55, 1))
        with self.assertRaisesRegex(ValueError, "truncated or malformed"):
            cf.parse_classfile(struct.pack(">IHHH", 0xCAFEBABE, 0, 55, 1))

        # Truncated field, method, class attributes & truncated Code & truncated RVA
        cp2 = _ConstPoolBuilder()
        bad_code_cls = _build_class(
            "com/example/BadCode",
            methods=[(cf.ACC_PUBLIC, "m", "()V", [("Code", struct.pack(">HHI", 1, 1, 99))])],
            cp=cp2,
        )
        with self.assertRaisesRegex(ValueError, "truncated Code attribute"):
            cf.parse_classfile(bad_code_cls, parse_code=True)

        cp3 = _ConstPoolBuilder()
        bad_rva = _build_class(
            "com/example/BadRva",
            class_attrs=[("RuntimeVisibleAnnotations", struct.pack(">HH", 1, cp3.utf8("Ltest/A;")) + b"\x00\x00")],
            cp=cp3,
        )
        # Shrink attr_len by patching last attribute length to 2 bytes while keeping payload
        # Easier: directly test _parse_kotlin_metadata_from_rva with short length
        cp_list, _ = cf._parse_constant_pool(bad_rva, "BadRva")
        raw_rva = struct.pack(">HHH", 1, cp3.utf8("Ltest/A;"), 0)
        with self.assertRaisesRegex(ValueError, "truncated RuntimeVisibleAnnotations"):
            cf._parse_kotlin_metadata_from_rva(raw_rva, 0, 2, cp_list, "BadRva")

        # Build a jar testing all extract_public_classes_from_jar_bytes filters
        with self.assertRaisesRegex(ValueError, "not a valid zip archive"):
            cf.extract_public_classes_from_jar_bytes(b"not-a-zip")

        self.assertTrue(cf._is_anonymous_or_special("com/example/package-info"))
        self.assertTrue(cf._is_anonymous_or_special("com/example/Foo$1"))
        self.assertTrue(cf.is_generated_android_class("R$id"))

        # Internal Kotlin class
        cp_int = _ConstPoolBuilder()
        int_proto = _varint(0) + _p_varint(1, 0)  # internal class
        int_rva = _rva_kotlin_metadata(cp_int, kind=1, d1=_encode_d1(int_proto), d2=())
        internal_kt = _build_class("com/example/InternalKt", class_attrs=[("RuntimeVisibleAnnotations", int_rva)], cp=cp_int)

        # Public outer + public inner + private inner + synthetic inner + anonymous inner entry + cyclic inner
        def _inner_cls(name: str, outer: str | None, simple: str | None, iflags: int) -> bytes:
            icp = _ConstPoolBuilder()
            payload = struct.pack(
                ">HHHHH",
                1,
                icp.cls(name),
                icp.cls(outer) if outer else 0,
                icp.utf8(simple) if simple else 0,
                iflags,
            )
            return _build_class(name, class_attrs=[("InnerClasses", payload)], cp=icp)

        buf = io.BytesIO()
        with ZipFile(buf, "w") as zf:
            zf.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n")
            zf.writestr("com/example/package-info.class", b"ignored")
            zf.writestr("com/example/R.class", _build_class("com/example/R"))
            zf.writestr("com/example/Foo$1.class", _build_class("com/example/Foo$1"))
            zf.writestr("com/example/Synth.class", _build_class("com/example/Synth", access_flags=cf.ACC_PUBLIC | cf.ACC_SYNTHETIC))
            zf.writestr("com/example/PkgPriv.class", _build_class("com/example/PkgPriv", access_flags=0))
            zf.writestr("com/example/InternalKt.class", internal_kt)
            zf.writestr("com/example/Outer.class", _build_class("com/example/Outer"))
            zf.writestr("com/example/Outer$Pub.class", _inner_cls("com/example/Outer$Pub", "com/example/Outer", "Pub", cf.ACC_PUBLIC))
            zf.writestr("com/example/Outer$Priv.class", _inner_cls("com/example/Outer$Priv", "com/example/Outer", "Priv", cf.ACC_PRIVATE))
            zf.writestr("com/example/Outer$NoOuter.class", _inner_cls("com/example/Outer$NoOuter", None, None, cf.ACC_PUBLIC))
            zf.writestr("com/example/CycA.class", _inner_cls("com/example/CycA", "com/example/CycB", "CycA", cf.ACC_PUBLIC))
            zf.writestr("com/example/CycB.class", _inner_cls("com/example/CycB", "com/example/CycA", "CycB", cf.ACC_PUBLIC))
        public = cf.extract_public_classes_from_jar_bytes(buf.getvalue(), "test.jar")
        self.assertEqual(public, {"com/example/Outer", "com/example/Outer$Pub"})


if __name__ == "__main__":
    unittest.main()
