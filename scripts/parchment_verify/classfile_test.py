# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for parchment_verify.classfile, including Kotlin @Metadata visibility decoding."""

from __future__ import annotations

import io
from pathlib import Path
import struct
import unittest
from zipfile import ZipFile

from parchment_verify.classfile import (
    ACC_FINAL,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SUPER,
    decode_bit_encoding,
    decode_kotlin_metadata,
    extract_invokestatic_calls,
    extract_public_classes_from_jar_bytes,
    parse_classfile,
)


REPO_ROOT = Path(__file__).resolve().parents[2]


def _encode_varint(value: int) -> bytes:
    out = bytearray()
    v = value
    while True:
        byte = v & 0x7F
        v >>= 7
        if v:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def _proto_varint(field_num: int, value: int) -> bytes:
    return _encode_varint((field_num << 3) | 0) + _encode_varint(value)


def _proto_bytes(field_num: int, payload: bytes) -> bytes:
    return _encode_varint((field_num << 3) | 2) + _encode_varint(len(payload)) + payload


def _proto_delimited_message(payload: bytes) -> bytes:
    return _encode_varint(len(payload)) + payload


def _bit_encode_7bit(raw: bytes) -> list[str]:
    """Encode raw bytes using Kotlin BitEncoding 7-bit-per-char packing."""
    if not raw:
        return []
    bit_buf = 0
    bit_count = 0
    chars: list[str] = []
    for b in raw:
        bit_buf |= b << bit_count
        bit_count += 8
        while bit_count >= 7:
            val = bit_buf & 0x7F
            chars.append(chr((val + 1) & 0x7F))
            bit_buf >>= 7
            bit_count -= 7
    if bit_count > 0:
        val = bit_buf & 0x7F
        chars.append(chr((val + 1) & 0x7F))
    return ["".join(chars)]


def _make_d1(proto_payload: bytes, *, strings: list[str], use_7bit: bool = True) -> tuple[list[str], list[str]]:
    # First delimited message: JvmProtoBuf.StringTableTypes (empty records -> falls back to d2).
    raw = _proto_delimited_message(b"") + proto_payload
    if use_7bit:
        return _bit_encode_7bit(raw), strings
    return ["\x00" + "".join(chr(b) for b in raw)], strings


def _flags_with_visibility(visibility_code: int) -> int:
    # ProtoBuf visibility bits sit at (flags >> 1) & 0x7: 0=internal, 1=private, 2=protected, 3=public
    return (visibility_code & 0x7) << 1


def _build_kotlin_classfile(
    internal_name: str,
    *,
    kind: int,
    d1: list[str],
    d2: list[str],
    methods: tuple[tuple[int, str, str], ...] = (),
    fields: tuple[tuple[int, str, str], ...] = (),
    class_flags: int = ACC_PUBLIC | ACC_FINAL | ACC_SUPER,
) -> bytes:
    """Build a valid JVMS v61 classfile carrying @kotlin.Metadata(k, mv, d1, d2)."""
    pool: list[bytes] = []

    def add_utf8(text: str) -> int:
        # Encode using MUTF-8 so \x00 is encoded as C0 80.
        raw = text.encode("utf-8").replace(b"\x00", b"\xc0\x80")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_int(value: int) -> int:
        pool.append(struct.pack(">Bi", 3, value))
        return len(pool)

    def add_class(name: str) -> int:
        idx = add_utf8(name)
        pool.append(struct.pack(">BH", 7, idx))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")

    rva_name = add_utf8("RuntimeVisibleAnnotations")
    meta_desc = add_utf8("Lkotlin/Metadata;")
    k_name = add_utf8("k")
    k_val = add_int(kind)
    mv_name = add_utf8("mv")
    mv_vals = [add_int(2), add_int(4), add_int(0)]
    d1_name = add_utf8("d1")
    d1_vals = [add_utf8(part) for part in d1]
    d2_name = add_utf8("d2")
    d2_vals = [add_utf8(part) for part in d2]

    # Encode fields & methods
    field_bytes = bytearray()
    for f_flags, f_name, f_desc in fields:
        field_bytes.extend(struct.pack(">HHHH", f_flags, add_utf8(f_name), add_utf8(f_desc), 0))

    method_bytes = bytearray()
    for m_flags, m_name, m_desc in methods:
        method_bytes.extend(struct.pack(">HHHH", m_flags, add_utf8(m_name), add_utf8(m_desc), 0))

    # Build @kotlin.Metadata annotation payload
    ann = bytearray()
    ann.extend(struct.pack(">HH", meta_desc, 4))
    # k = int
    ann.extend(struct.pack(">HBH", k_name, ord("I"), k_val))
    # mv = int[]
    ann.extend(struct.pack(">HBH", mv_name, ord("["), len(mv_vals)))
    for idx in mv_vals:
        ann.extend(struct.pack(">BH", ord("I"), idx))
    # d1 = String[]
    ann.extend(struct.pack(">HBH", d1_name, ord("["), len(d1_vals)))
    for idx in d1_vals:
        ann.extend(struct.pack(">BH", ord("s"), idx))
    # d2 = String[]
    ann.extend(struct.pack(">HBH", d2_name, ord("["), len(d2_vals)))
    for idx in d2_vals:
        ann.extend(struct.pack(">BH", ord("s"), idx))

    rva_payload = struct.pack(">H", 1) + bytes(ann)
    rva_attr = struct.pack(">HI", rva_name, len(rva_payload)) + rva_payload

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHH", class_flags, this_idx, super_idx, 0))
    out.extend(struct.pack(">H", len(fields)))
    out.extend(field_bytes)
    out.extend(struct.pack(">H", len(methods)))
    out.extend(method_bytes)
    out.extend(struct.pack(">H", 1))
    out.extend(rva_attr)
    return bytes(out)


class ClassfileAndKotlinMetadataTest(unittest.TestCase):
    def test_bit_encoding_round_trip_for_7bit_and_raw_prefix_modes(self) -> None:
        sample = bytes(range(256)) + b"parchment-metadata-test"
        encoded_7bit = _bit_encode_7bit(sample)
        self.assertEqual(decode_bit_encoding(encoded_7bit), sample)
        encoded_raw = ["\x00" + "".join(chr(b) for b in sample)]
        self.assertEqual(decode_bit_encoding(encoded_raw), sample)

    def test_internal_kotlin_class_is_excluded_even_when_jvm_acc_public(self) -> None:
        # ProtoBuf.Class: flags (field 1) = internal (vis=0), fq_name (field 3) = 0
        proto_cls = _proto_varint(1, _flags_with_visibility(0)) + _proto_varint(3, 0)
        d1, d2 = _make_d1(proto_cls, strings=["demo/InternalEngine"])
        raw = _build_kotlin_classfile(
            "demo/InternalEngine",
            kind=1,
            d1=d1,
            d2=d2,
            methods=((ACC_PUBLIC, "tick", "()V"),),
        )
        parsed = parse_classfile(raw, "demo/InternalEngine.class")
        self.assertIsNotNone(parsed.kotlin_metadata)
        assert parsed.kotlin_metadata is not None
        self.assertEqual(parsed.kotlin_metadata.class_visibility, "internal")
        self.assertFalse(parsed.kotlin_metadata.is_class_public_api())

        # Archive public class extraction must also exclude it.
        jar_buf = io.BytesIO()
        with ZipFile(jar_buf, "w") as zf:
            zf.writestr("demo/InternalEngine.class", raw)
        self.assertEqual(extract_public_classes_from_jar_bytes(jar_buf.getvalue()), frozenset())

    def test_public_kotlin_class_filters_internal_and_module_mangled_methods(self) -> None:
        # Strings table: 0=fqName, 1="publicApi", 2="()V", 3="secretHelper", 4="()I", 5="parchment-compose"
        strings = [
            "demo/PublicHost",
            "publicApi",
            "()V",
            "secretHelper",
            "()I",
            "parchment-compose",
        ]
        # Function 1: publicApi (vis=3) with JvmProtoBuf.methodSignature (ext 100): name=1, desc=2
        pub_fn = (
            _proto_varint(9, _flags_with_visibility(3))
            + _proto_varint(6, 1)
            + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
        )
        # Function 2: secretHelper (vis=0 = internal) with JvmProtoBuf.methodSignature: name=3, desc=4
        int_fn = (
            _proto_varint(9, _flags_with_visibility(0))
            + _proto_varint(6, 3)
            + _proto_bytes(100, _proto_varint(1, 3) + _proto_varint(2, 4))
        )
        # ProtoBuf.Class: flags=public (vis=3), fqName=0, function (field 9) x2, classModuleName (ext 101)=5
        proto_cls = (
            _proto_varint(1, _flags_with_visibility(3))
            + _proto_varint(3, 0)
            + _proto_bytes(9, pub_fn)
            + _proto_bytes(9, int_fn)
            + _proto_varint(101, 5)
        )
        d1, d2 = _make_d1(proto_cls, strings=strings)
        raw = _build_kotlin_classfile(
            "demo/PublicHost",
            kind=1,
            d1=d1,
            d2=d2,
            methods=(
                (ACC_PUBLIC, "publicApi", "()V"),
                (ACC_PUBLIC, "secretHelper$parchment_compose", "()I"),
                (ACC_PUBLIC, "anotherInternal$parchment_compose", "()V"),
            ),
        )
        parsed = parse_classfile(raw, "demo/PublicHost.class")
        assert parsed.kotlin_metadata is not None
        self.assertTrue(parsed.kotlin_metadata.is_class_public_api())
        self.assertEqual(parsed.kotlin_metadata.module_name, "parchment-compose")
        self.assertFalse(parsed.kotlin_metadata.is_method_non_public("publicApi", "()V"))
        self.assertTrue(parsed.kotlin_metadata.is_method_non_public("secretHelper", "()I"))
        self.assertTrue(parsed.kotlin_metadata.is_method_non_public("secretHelper$parchment_compose", "()I"))
        self.assertTrue(parsed.kotlin_metadata.is_method_non_public("anotherInternal$parchment_compose", "()V"))

    def test_file_facade_with_only_internal_functions_and_synthetic_k3_are_excluded(self) -> None:
        # k=2 Package with a single internal top-level function -> has_public_declarations == False
        strings = ["internalOnly", "()V", "parchment-compose"]
        int_fn = (
            _proto_varint(9, _flags_with_visibility(0))
            + _proto_varint(6, 0)
            + _proto_bytes(100, _proto_varint(1, 0) + _proto_varint(2, 1))
        )
        proto_pkg = _proto_bytes(3, int_fn) + _proto_varint(101, 2)
        d1, d2 = _make_d1(proto_pkg, strings=strings, use_7bit=False)
        facade_raw = _build_kotlin_classfile(
            "demo/InternalHelpersKt",
            kind=2,
            d1=d1,
            d2=d2,
            methods=((ACC_PUBLIC | ACC_STATIC, "internalOnly", "()V"),),
        )
        parsed_facade = parse_classfile(facade_raw, "demo/InternalHelpersKt.class")
        assert parsed_facade.kotlin_metadata is not None
        self.assertFalse(parsed_facade.kotlin_metadata.has_public_declarations)
        self.assertFalse(parsed_facade.kotlin_metadata.is_class_public_api())

        # k=3 synthetic class (lambda) -> excluded
        synth_meta = decode_kotlin_metadata(kind=3, metadata_version=(2, 4, 0), d1=(), d2=())
        self.assertTrue(synth_meta.is_synthetic_class)
        self.assertFalse(synth_meta.is_class_public_api())

    def test_real_compiled_compose_native_and_compose_aars_exclude_internal_symbols(self) -> None:
        aars = [
            (
                "compose-native",
                REPO_ROOT / "compose-native/build/outputs/aar/parchment-compose-native-release.aar",
                "$parchment_compose_native",
            ),
            (
                "compose",
                REPO_ROOT / "compose/build/outputs/aar/parchment-compose-release.aar",
                "$parchment_compose",
            ),
        ]
        checked = 0
        for label, aar_path, mangled_suffix in aars:
            if not aar_path.is_file():
                continue
            checked += 1
            with ZipFile(aar_path) as aar:
                jar_bytes = aar.read("classes.jar")
            public_classes = extract_public_classes_from_jar_bytes(jar_bytes, label=label)
            self.assertGreater(len(public_classes), 0)
            with ZipFile(io.BytesIO(jar_bytes)) as jar:
                internal_class_count = 0
                internal_method_count = 0
                for entry in jar.namelist():
                    if not entry.endswith(".class"):
                        continue
                    parsed = parse_classfile(jar.read(entry), entry)
                    km = parsed.kotlin_metadata
                    if km is None:
                        continue
                    if not km.is_class_public_api():
                        self.assertNotIn(parsed.internal_name, public_classes)
                        internal_class_count += 1
                    else:
                        for method in parsed.methods:
                            if mangled_suffix in method.name:
                                self.assertTrue(
                                    km.is_method_non_public(method.name, method.descriptor),
                                    f"Mangled internal method {parsed.internal_name}.{method.name} leaked as public!",
                                )
                                internal_method_count += 1
                self.assertGreater(internal_class_count, 0, f"Expected internal classes in {label}")
                self.assertGreater(internal_method_count, 0, f"Expected internal methods in {label}")
        if checked == 0:
            self.skipTest("Built compose/compose-native release AARs not present in this checkout")

    def test_extract_invokestatic_rejects_corrupt_magic(self) -> None:
        with self.assertRaisesRegex(ValueError, "Invalid Java classfile header"):
            extract_invokestatic_calls(b"\xde\xad\xbe\xef" + b"\x00" * 20)


if __name__ == "__main__":
    unittest.main()
