# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for parchment_verify.classfile_bytecode and Kotlin inline metadata decoding."""

from __future__ import annotations

import struct
import unittest

from parchment_verify.classfile import (
    ACC_PRIVATE,
    ACC_PUBLIC,
    ACC_SUPER,
    KOTLIN_FUNCTION_IS_INLINE_BIT,
    AnnotationEntry,
    BytecodeRefs,
    extract_descriptor_class_names,
    parse_classfile,
    unwrap_class_name,
)
from parchment_verify.classfile_bytecode import (
    _read_element_value_summary,
    parse_annotations_attribute,
    parse_bootstrap_methods,
    resolve_bootstrap_method,
    resolve_fieldref,
    resolve_method_handle,
    resolve_methodref_tuple,
    scan_code_refs,
)
from parchment_verify.classfile_test import (
    _build_kotlin_classfile,
    _flags_with_visibility,
    _make_d1,
    _proto_bytes,
    _proto_varint,
)


class ClassfileBytecodeTest(unittest.TestCase):
    def test_unwrap_and_descriptor_class_extraction(self) -> None:
        self.assertEqual(unwrap_class_name("demo/Foo"), "demo/Foo")
        self.assertEqual(unwrap_class_name("[Ldemo/Foo;"), "demo/Foo")
        self.assertEqual(unwrap_class_name("[[Ldemo/Bar;"), "demo/Bar")
        self.assertIsNone(unwrap_class_name("[I"))
        self.assertIsNone(unwrap_class_name(""))
        self.assertEqual(
            extract_descriptor_class_names("(Ldemo/A;[Ldemo/B;I)Ldemo/C;"),
            frozenset({"demo/A", "demo/B", "demo/C"}),
        )

    def test_kotlin_inline_function_metadata_decoding(self) -> None:
        strings = [
            "demo/InlineHost",
            "inlinedHelper",
            "(I)V",
            "regularHelper",
            "()V",
            "parchment-compose",
        ]
        inline_fn = (
            _proto_varint(9, _flags_with_visibility(0) | KOTLIN_FUNCTION_IS_INLINE_BIT)
            + _proto_varint(2, 1)
            + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
        )
        regular_fn = (
            _proto_varint(9, _flags_with_visibility(0))
            + _proto_varint(2, 3)
            + _proto_bytes(100, _proto_varint(1, 3) + _proto_varint(2, 4))
        )
        proto_cls = (
            _proto_varint(1, _flags_with_visibility(0))
            + _proto_varint(3, 0)
            + _proto_bytes(9, inline_fn)
            + _proto_bytes(9, regular_fn)
            + _proto_varint(101, 5)
        )
        d1, d2 = _make_d1(proto_cls, strings=strings)
        raw = _build_kotlin_classfile(
            "demo/InlineHost",
            kind=1,
            d1=d1,
            d2=d2,
            methods=(
                (ACC_PUBLIC, "inlinedHelper$parchment_compose", "(I)V"),
                (ACC_PUBLIC, "regularHelper$parchment_compose", "()V"),
            ),
        )
        parsed = parse_classfile(raw, "demo/InlineHost.class")
        assert parsed.kotlin_metadata is not None
        self.assertTrue(parsed.kotlin_metadata.is_method_inline("inlinedHelper", "(I)V"))
        self.assertTrue(parsed.kotlin_metadata.is_method_inline("inlinedHelper$parchment_compose", "(I)V"))
        self.assertTrue(parsed.kotlin_metadata.is_method_inline("inlinedHelper-abc123", "(I)V"))
        self.assertFalse(parsed.kotlin_metadata.is_method_inline("regularHelper", "()V"))

    def test_parse_full_bytecode_refs_invokedynamic_and_annotations(self) -> None:
        pool: list[bytes] = []

        def add_utf8(text: str) -> int:
            raw_b = text.encode("utf-8")
            pool.append(struct.pack(">BH", 1, len(raw_b)) + raw_b)
            return len(pool)

        def add_class(name: str) -> int:
            pool.append(struct.pack(">BH", 7, add_utf8(name)))
            return len(pool)

        def add_nat(name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 12, add_utf8(name), add_utf8(desc)))
            return len(pool)

        def add_fieldref(owner: str, name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 9, add_class(owner), add_nat(name, desc)))
            return len(pool)

        def add_methodref(owner: str, name: str, desc: str, *, iface: bool = False) -> int:
            pool.append(struct.pack(">BHH", 11 if iface else 10, add_class(owner), add_nat(name, desc)))
            return len(pool)

        def add_mh(kind: int, ref_idx: int) -> int:
            pool.append(struct.pack(">BBH", 15, kind, ref_idx))
            return len(pool)

        def add_method_type(desc: str) -> int:
            pool.append(struct.pack(">BH", 16, add_utf8(desc)))
            return len(pool)

        def add_indy(bsm_idx: int, name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 18, bsm_idx, add_nat(name, desc)))
            return len(pool)

        def add_condy(bsm_idx: int, name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 17, bsm_idx, add_nat(name, desc)))
            return len(pool)

        this_idx = add_class("demo/Caller")
        super_idx = add_class("java/lang/Object")
        f_read_ref = add_fieldref("demo/Target", "readField", "I")
        f_write_ref = add_fieldref("demo/Target", "writeField", "I")
        f_static_read = add_fieldref("demo/Target", "staticRead", "J")
        f_static_write = add_fieldref("demo/Target", "staticWrite", "J")
        m_virt = add_methodref("demo/Target", "virt", "()V")
        m_spec = add_methodref("demo/Target", "<init>", "()V")
        m_stat = add_methodref("demo/Target", "stat", "()V")
        m_iface = add_methodref("demo/Iface", "ifaceCall", "()V", iface=True)
        c_new = add_class("demo/NewCls")
        c_arr = add_class("[Ldemo/ArrElem;")
        c_cast = add_class("demo/CastCls")
        c_inst = add_class("demo/InstCls")
        c_multi = add_class("[[Ldemo/MultiElem;")
        c_ldc = add_class("demo/LdcCls")
        c_catch = add_class("demo/CatchEx")

        bsm_factory = add_mh(6, add_methodref("java/lang/invoke/LambdaMetafactory", "metafactory", "()V"))
        mh_lambda_target = add_mh(6, add_methodref("demo/Caller", "lambdaBody", "()V"))
        mh_field_get = add_mh(1, add_fieldref("demo/MhOwner", "mhRead", "I"))
        mh_field_put = add_mh(3, add_fieldref("demo/MhOwner", "mhWrite", "I"))
        mt_arg = add_method_type("(Ldemo/MtParam;)V")
        cls_bsm_arg = add_class("demo/BsmArgCls")
        indy_ref = add_indy(0, "run", "()Ldemo/SamIface;")
        condy_ref = add_condy(1, "dyn", "Ldemo/CondyType;")

        bc = bytearray()
        bc.extend(struct.pack(">BH", 0xB4, f_read_ref))
        bc.extend(struct.pack(">BH", 0xB5, f_write_ref))
        bc.extend(struct.pack(">BH", 0xB2, f_static_read))
        bc.extend(struct.pack(">BH", 0xB3, f_static_write))
        bc.extend(struct.pack(">BH", 0xB6, m_virt))
        bc.extend(struct.pack(">BH", 0xB7, m_spec))
        bc.extend(struct.pack(">BH", 0xB8, m_stat))
        bc.extend(struct.pack(">BHBB", 0xB9, m_iface, 1, 0))
        bc.extend(struct.pack(">BHBB", 0xBA, indy_ref, 0, 0))
        bc.extend(struct.pack(">BH", 0xBB, c_new))
        bc.extend(struct.pack(">BH", 0xBD, c_arr))
        bc.extend(struct.pack(">BH", 0xC0, c_cast))
        bc.extend(struct.pack(">BH", 0xC1, c_inst))
        bc.extend(struct.pack(">BHB", 0xC5, c_multi, 2))
        bc.extend(struct.pack(">BH", 0x13, c_ldc))
        bc.extend(struct.pack(">BH", 0x13, mh_field_get))
        bc.extend(struct.pack(">BH", 0x13, mt_arg))
        bc.extend(struct.pack(">BH", 0x13, condy_ref))
        bc.append(0xB1)

        code_name = add_utf8("Code")
        code_payload = (
            struct.pack(">HHI", 4, 4, len(bc))
            + bytes(bc)
            + struct.pack(">H", 1)
            + struct.pack(">HHHH", 0, len(bc) - 1, 0, c_catch)
            + struct.pack(">H", 0)
        )
        code_attr = struct.pack(">HI", code_name, len(code_payload)) + code_payload

        ria_name = add_utf8("RuntimeInvisibleAnnotations")
        rva_name = add_utf8("RuntimeVisibleAnnotations")
        restrict_desc = add_utf8("Landroidx/annotation/RestrictTo;")
        value_name = add_utf8("value")
        scope_desc = add_utf8("Landroidx/annotation/RestrictTo$Scope;")
        scope_const = add_utf8("LIBRARY_GROUP")
        ria_ann = (
            struct.pack(">HH", restrict_desc, 1)
            + struct.pack(">HBH", value_name, ord("["), 1)
            + struct.pack(">BHH", ord("e"), scope_desc, scope_const)
        )
        ria_payload = struct.pack(">H", 1) + ria_ann
        ria_attr = struct.pack(">HI", ria_name, len(ria_payload)) + ria_payload

        runwith_desc = add_utf8("Lorg/junit/runner/RunWith;")
        runner_cls_desc = add_utf8("Ldemo/FakeRunner;")
        rva_ann = struct.pack(">HH", runwith_desc, 1) + struct.pack(">HBH", value_name, ord("c"), runner_cls_desc)
        rva_payload = struct.pack(">H", 1) + rva_ann
        rva_attr = struct.pack(">HI", rva_name, len(rva_payload)) + rva_payload

        bsm_name = add_utf8("BootstrapMethods")
        bsm_payload = (
            struct.pack(">H", 2)
            + struct.pack(">HH", bsm_factory, 3)
            + struct.pack(">HHH", mh_lambda_target, mt_arg, cls_bsm_arg)
            + struct.pack(">HH", bsm_factory, 1)
            + struct.pack(">H", mh_field_put)
        )
        bsm_attr = struct.pack(">HI", bsm_name, len(bsm_payload)) + bsm_payload

        m_name_idx = add_utf8("runAll")
        m_desc_idx = add_utf8("()V")
        f_name_idx = add_utf8("holder")
        f_desc_idx = add_utf8("I")

        out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
        for entry in pool:
            out.extend(entry)
        out.extend(struct.pack(">HHHH", ACC_PUBLIC | ACC_SUPER, this_idx, super_idx, 0))
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", ACC_PRIVATE, f_name_idx, f_desc_idx, 1))
        out.extend(ria_attr)
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", ACC_PUBLIC, m_name_idx, m_desc_idx, 2))
        out.extend(code_attr)
        out.extend(rva_attr)
        out.extend(struct.pack(">H", 2))
        out.extend(ria_attr)
        out.extend(bsm_attr)

        parsed = parse_classfile(bytes(out), "demo/Caller.class", parse_code=True, parse_annotations=True)
        self.assertEqual(
            parsed.annotations,
            (
                AnnotationEntry(
                    descriptor="Landroidx/annotation/RestrictTo;",
                    enum_values=(("Landroidx/annotation/RestrictTo$Scope;", "LIBRARY_GROUP"),),
                ),
            ),
        )
        self.assertEqual(len(parsed.fields), 1)
        self.assertEqual(parsed.fields[0].annotations[0].descriptor, "Landroidx/annotation/RestrictTo;")
        self.assertEqual(len(parsed.methods), 1)
        method = parsed.methods[0]
        self.assertEqual(
            method.annotations,
            (AnnotationEntry(descriptor="Lorg/junit/runner/RunWith;", class_refs=("demo/FakeRunner",)),),
        )
        self.assertEqual(method.invokestatic_calls, frozenset({"demo/Target.stat:()V"}))
        refs: BytecodeRefs = method.bytecode_refs
        self.assertIn(("demo/Target", "virt", "()V"), refs.method_refs)
        self.assertIn(("demo/Target", "<init>", "()V"), refs.method_refs)
        self.assertIn(("demo/Target", "stat", "()V"), refs.method_refs)
        self.assertIn(("demo/Iface", "ifaceCall", "()V"), refs.method_refs)
        self.assertIn(("demo/Caller", "lambdaBody", "()V"), refs.method_refs)
        self.assertIn(("demo/Target", "readField", "I"), refs.field_reads)
        self.assertIn(("demo/Target", "staticRead", "J"), refs.field_reads)
        self.assertIn(("demo/MhOwner", "mhRead", "I"), refs.field_reads)
        self.assertIn(("demo/Target", "writeField", "I"), refs.field_writes)
        self.assertIn(("demo/Target", "staticWrite", "J"), refs.field_writes)
        self.assertIn(("demo/MhOwner", "mhWrite", "I"), refs.field_writes)
        self.assertEqual(refs.field_refs, refs.field_reads | refs.field_writes)
        for expected_cls in (
            "demo/NewCls",
            "demo/ArrElem",
            "demo/CastCls",
            "demo/InstCls",
            "demo/MultiElem",
            "demo/LdcCls",
            "demo/CatchEx",
            "demo/MtParam",
            "demo/BsmArgCls",
            "demo/SamIface",
            "demo/CondyType",
        ):
            self.assertIn(expected_cls, refs.class_refs)

    def test_scan_code_switch_wide_ldc_nested_annotation_and_error_paths(self) -> None:
        pool: list[bytes] = []

        def add_utf8(text: str) -> int:
            raw_b = text.encode("utf-8")
            pool.append(struct.pack(">BH", 1, len(raw_b)) + raw_b)
            return len(pool)

        def add_int(val: int) -> int:
            pool.append(struct.pack(">Bi", 3, val))
            return len(pool)

        def add_class(name: str) -> int:
            pool.append(struct.pack(">BH", 7, add_utf8(name)))
            return len(pool)

        def add_nat(name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 12, add_utf8(name), add_utf8(desc)))
            return len(pool)

        def add_methodref(owner: str, name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 10, add_class(owner), add_nat(name, desc)))
            return len(pool)

        def add_mh(kind: int, ref_idx: int) -> int:
            pool.append(struct.pack(">BBH", 15, kind, ref_idx))
            return len(pool)

        def add_condy(bsm_idx: int, name: str, desc: str) -> int:
            pool.append(struct.pack(">BHH", 17, bsm_idx, add_nat(name, desc)))
            return len(pool)

        this_idx = add_class("demo/Complex")
        super_idx = add_class("java/lang/Object")
        ldc_cls_idx = add_class("demo/ShortLdc")
        bsm_mh = add_mh(6, add_methodref("demo/Bsm", "boot", "()V"))
        nested_condy = add_condy(0, "nested", "Ldemo/NestedDyn;")
        top_condy = add_condy(1, "top", "Ldemo/TopDyn;")

        bc = bytearray()
        bc.extend(struct.pack(">BB", 0x12, ldc_cls_idx))
        bc.extend(struct.pack(">BH", 0x14, top_condy))
        bc.extend(struct.pack(">BBHH", 0xC4, 0x84, 1, 1))
        bc.extend(struct.pack(">BBH", 0xC4, 0x15, 1))
        bc.append(0xAA)
        while len(bc) % 4 != 0:
            bc.append(0)
        bc.extend(struct.pack(">iiii", 0, 0, 0, 0))
        bc.append(0xAB)
        while len(bc) % 4 != 0:
            bc.append(0)
        bc.extend(struct.pack(">iiii", 0, 1, 42, 0))
        bc.append(0xB1)

        code_name = add_utf8("Code")
        code_payload = struct.pack(">HHI", 4, 4, len(bc)) + bytes(bc) + struct.pack(">HH", 0, 0)
        code_attr = struct.pack(">HI", code_name, len(code_payload)) + code_payload

        rva_name = add_utf8("RuntimeVisibleAnnotations")
        outer_ann_desc = add_utf8("Ldemo/OuterAnn;")
        inner_ann_desc = add_utf8("Ldemo/InnerAnn;")
        k_num = add_utf8("num")
        k_str = add_utf8("text")
        k_nested = add_utf8("nested")
        v_num = add_int(7)
        v_str = add_utf8("hello")
        ann_body = (
            struct.pack(">HH", outer_ann_desc, 3)
            + struct.pack(">HBH", k_num, ord("I"), v_num)
            + struct.pack(">HBH", k_str, ord("s"), v_str)
            + struct.pack(">HBHH", k_nested, ord("@"), inner_ann_desc, 0)
        )
        rva_payload = struct.pack(">H", 1) + ann_body
        rva_attr = struct.pack(">HI", rva_name, len(rva_payload)) + rva_payload

        bsm_name = add_utf8("BootstrapMethods")
        bsm_payload = (
            struct.pack(">H", 2)
            + struct.pack(">HH", bsm_mh, 1)
            + struct.pack(">H", nested_condy)
            + struct.pack(">HH", bsm_mh, 1)
            + struct.pack(">H", nested_condy)
        )
        bsm_attr = struct.pack(">HI", bsm_name, len(bsm_payload)) + bsm_payload

        m_name = add_utf8("switches")
        m_desc = add_utf8("()V")
        out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
        for entry in pool:
            out.extend(entry)
        out.extend(struct.pack(">HHHH", ACC_PUBLIC | ACC_SUPER, this_idx, super_idx, 0))
        out.extend(struct.pack(">H", 0))
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", ACC_PUBLIC, m_name, m_desc, 2))
        out.extend(code_attr)
        out.extend(rva_attr)
        out.extend(struct.pack(">H", 2))
        out.extend(rva_attr)
        out.extend(bsm_attr)

        parsed = parse_classfile(bytes(out), "demo/Complex.class", parse_code=True, parse_annotations=True)
        refs = parsed.methods[0].bytecode_refs
        self.assertIn("demo/ShortLdc", refs.class_refs)
        self.assertIn("demo/TopDyn", refs.class_refs)
        self.assertIn("demo/NestedDyn", refs.class_refs)
        self.assertIn(("demo/Bsm", "boot", "()V"), refs.method_refs)
        self.assertEqual(parsed.annotations[0].descriptor, "Ldemo/OuterAnn;")

    def test_bytecode_and_annotation_malformed_error_branches(self) -> None:
        cp: list[tuple[object, ...] | None] = [
            None,
            ("Utf8", "demo/Owner"),
            (7, 1),
            ("Utf8", "bad"),
            (9, 2, 1),
            (10, 2, 1),
            (15, 99, 4),
        ]
        with self.assertRaisesRegex(ValueError, "invalid Fieldref"):
            resolve_fieldref(cp, 1, "t")
        with self.assertRaisesRegex(ValueError, "malformed Fieldref NameAndType"):
            resolve_fieldref(cp, 4, "t")
        with self.assertRaisesRegex(ValueError, "invalid method"):
            resolve_methodref_tuple(cp, 1, "t")
        with self.assertRaisesRegex(ValueError, "malformed method NameAndType"):
            resolve_methodref_tuple(cp, 5, "t")
        with self.assertRaisesRegex(ValueError, "invalid MethodHandle"):
            resolve_method_handle(cp, 1, set(), set(), set(), set(), "t")
        with self.assertRaisesRegex(ValueError, "unsupported MethodHandle"):
            resolve_method_handle(cp, 6, set(), set(), set(), set(), "t")
        with self.assertRaisesRegex(ValueError, "out of bounds"):
            resolve_bootstrap_method(5, (), cp, set(), set(), set(), set(), "t", set())
        with self.assertRaisesRegex(ValueError, "truncated BootstrapMethods"):
            parse_bootstrap_methods(struct.pack(">HHHH", 1, 1, 1, 1), 0, 6, "t")
        with self.assertRaisesRegex(ValueError, "unsupported annotation element_value"):
            _read_element_value_summary(b"?", 0, cp, "t", [], [])
        with self.assertRaisesRegex(ValueError, "truncated annotations"):
            parse_annotations_attribute(struct.pack(">HHH", 1, 1, 0), 0, 4, cp, "t")
        with self.assertRaisesRegex(ValueError, "truncated Code"):
            scan_code_refs(struct.pack(">HHI", 1, 1, 99), 0, 8, cp, "t")
        for bad_bc, msg in (
            (bytes([0xAA, 0, 0]), "truncated tableswitch"),
            (bytes([0xAA, 0, 0, 0]) + struct.pack(">iii", 0, 5, 1), "invalid tableswitch bounds"),
            (bytes([0xAA, 0, 0, 0]) + struct.pack(">iii", 0, 0, 5), "truncated tableswitch jump"),
            (bytes([0xAB, 0, 0]), "truncated lookupswitch"),
            (bytes([0xAB, 0, 0, 0]) + struct.pack(">ii", 0, -1), "invalid lookupswitch"),
            (bytes([0xAB, 0, 0, 0]) + struct.pack(">ii", 0, 5), "truncated lookupswitch pairs"),
            (bytes([0xC4]), "truncated wide bytecode"),
            (bytes([0xC4, 0xFF]), "unsupported wide sub-opcode"),
            (bytes([0xC4, 0x84, 0]), "truncated wide operand"),
            (bytes([0xFE]), "unsupported JVM opcode"),
            (bytes([0xB6]), "truncated JVM instruction"),
            (struct.pack(">BHBB", 0xBA, 1, 0, 0), "invalid invokedynamic"),
        ):
            payload = struct.pack(">HHI", 1, 1, len(bad_bc)) + bad_bc
            with self.assertRaisesRegex(ValueError, msg):
                scan_code_refs(payload, 0, len(payload), cp, "t")
        bad_ex = struct.pack(">HHI", 1, 1, 1) + bytes([0xB1]) + struct.pack(">H", 2)
        with self.assertRaisesRegex(ValueError, "truncated Code exception_table"):
            scan_code_refs(bad_ex, 0, len(bad_ex), cp, "t")
        self.assertEqual(extract_descriptor_class_names("Lbroken_no_semi"), frozenset())


if __name__ == "__main__":
    unittest.main()
