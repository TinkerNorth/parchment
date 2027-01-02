#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for bytecode reachability, root classification, and Kotlin/Android rules."""

from __future__ import annotations

from pathlib import Path
import struct
import tempfile
import unittest

from check_unused_bytecode import analyze_bytecode, is_utility_private_ctor
from parchment_verify.classfile import (
    ACC_ABSTRACT,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_NATIVE,
    ACC_PRIVATE,
    ACC_PROTECTED,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SUPER,
    KOTLIN_FUNCTION_IS_INLINE_BIT,
    parse_classfile,
)
from parchment_verify.classfile_test import (
    _flags_with_visibility,
    _make_d1,
    _proto_bytes,
    _proto_varint,
)


class _SyntheticClassBuilder:
    """Minimal JVMS v61 classfile builder for deterministic bytecode reachability tests."""

    def __init__(
        self,
        internal_name: str,
        *,
        access_flags: int = ACC_PUBLIC | ACC_SUPER,
        super_name: str = "java/lang/Object",
        interfaces: tuple[str, ...] = (),
    ) -> None:
        self.internal_name = internal_name
        self.access_flags = access_flags
        self.super_name = super_name
        self.interfaces = interfaces
        self._pool: list[bytes] = []
        self._utf8: dict[str, int] = {}
        self._classes: dict[str, int] = {}
        self._fields: list[bytes] = []
        self._methods: list[bytes] = []
        self._class_attrs: list[bytes] = []
        self._bsms: list[tuple[int, tuple[int, ...]]] = []
        self._inners: list[tuple[int, int, int, int]] = []

    def utf8(self, text: str) -> int:
        if text in self._utf8:
            return self._utf8[text]
        raw = text.encode("utf-8").replace(b"\x00", b"\xc0\x80")
        self._pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        idx = len(self._pool)
        self._utf8[text] = idx
        return idx

    def int_const(self, value: int) -> int:
        self._pool.append(struct.pack(">Bi", 3, value))
        return len(self._pool)

    def cls(self, name: str) -> int:
        if name in self._classes:
            return self._classes[name]
        idx = self.utf8(name)
        self._pool.append(struct.pack(">BH", 7, idx))
        c_idx = len(self._pool)
        self._classes[name] = c_idx
        return c_idx

    def nat(self, name: str, desc: str) -> int:
        self._pool.append(struct.pack(">BHH", 12, self.utf8(name), self.utf8(desc)))
        return len(self._pool)

    def fieldref(self, owner: str, name: str, desc: str) -> int:
        self._pool.append(struct.pack(">BHH", 9, self.cls(owner), self.nat(name, desc)))
        return len(self._pool)

    def methodref(self, owner: str, name: str, desc: str, *, iface: bool = False) -> int:
        self._pool.append(struct.pack(">BHH", 11 if iface else 10, self.cls(owner), self.nat(name, desc)))
        return len(self._pool)

    def mh(self, kind: int, ref_idx: int) -> int:
        self._pool.append(struct.pack(">BBH", 15, kind, ref_idx))
        return len(self._pool)

    def indy(self, bsm_ref_mh: int, args: tuple[int, ...], name: str = "run", desc: str = "()Ljava/lang/Runnable;") -> int:
        bsm_idx = len(self._bsms)
        self._bsms.append((bsm_ref_mh, args))
        self._pool.append(struct.pack(">BHH", 18, bsm_idx, self.nat(name, desc)))
        return len(self._pool)

    def _encode_ann_attr(
        self,
        attr_name: str,
        anns: tuple[tuple[str, tuple[tuple[str, str, str], ...]], ...],
    ) -> bytes:
        payload = bytearray(struct.pack(">H", len(anns)))
        for desc, enums in anns:
            if not enums:
                payload.extend(struct.pack(">HH", self.utf8(desc), 0))
            else:
                payload.extend(struct.pack(">HH", self.utf8(desc), 1))
                payload.extend(struct.pack(">HBH", self.utf8("value"), ord("["), len(enums)))
                for enum_desc, const_name, _ in enums:
                    payload.extend(struct.pack(">BHH", ord("e"), self.utf8(enum_desc), self.utf8(const_name)))
        return struct.pack(">HI", self.utf8(attr_name), len(payload)) + bytes(payload)

    def add_class_annotations(
        self,
        anns: tuple[tuple[str, tuple[tuple[str, str, str], ...]], ...],
        *,
        visible: bool = False,
    ) -> None:
        name = "RuntimeVisibleAnnotations" if visible else "RuntimeInvisibleAnnotations"
        self._class_attrs.append(self._encode_ann_attr(name, anns))

    def add_kotlin_metadata(self, kind: int, d1: list[str], d2: list[str]) -> None:
        mv_vals = [self.int_const(2), self.int_const(4), self.int_const(0)]
        d1_vals = [self.utf8(s) for s in d1]
        d2_vals = [self.utf8(s) for s in d2]
        ann = bytearray(struct.pack(">HH", self.utf8("Lkotlin/Metadata;"), 4))
        ann.extend(struct.pack(">HBH", self.utf8("k"), ord("I"), self.int_const(kind)))
        ann.extend(struct.pack(">HBH", self.utf8("mv"), ord("["), len(mv_vals)))
        for v in mv_vals:
            ann.extend(struct.pack(">BH", ord("I"), v))
        ann.extend(struct.pack(">HBH", self.utf8("d1"), ord("["), len(d1_vals)))
        for v in d1_vals:
            ann.extend(struct.pack(">BH", ord("s"), v))
        ann.extend(struct.pack(">HBH", self.utf8("d2"), ord("["), len(d2_vals)))
        for v in d2_vals:
            ann.extend(struct.pack(">BH", ord("s"), v))
        payload = struct.pack(">H", 1) + bytes(ann)
        self._class_attrs.append(struct.pack(">HI", self.utf8("RuntimeVisibleAnnotations"), len(payload)) + payload)

    def add_inner(self, inner: str, outer: str, simple_name: str, flags: int) -> None:
        self._inners.append((self.cls(inner), self.cls(outer), self.utf8(simple_name), flags))

    def add_field(
        self,
        flags: int,
        name: str,
        desc: str,
        *,
        constant_int: int | None = None,
        anns: tuple[tuple[str, tuple[tuple[str, str, str], ...]], ...] = (),
    ) -> None:
        attrs: list[bytes] = []
        if constant_int is not None:
            cv_payload = struct.pack(">H", self.int_const(constant_int))
            attrs.append(struct.pack(">HI", self.utf8("ConstantValue"), len(cv_payload)) + cv_payload)
        if anns:
            attrs.append(self._encode_ann_attr("RuntimeInvisibleAnnotations", anns))
        entry = bytearray(struct.pack(">HHHH", flags, self.utf8(name), self.utf8(desc), len(attrs)))
        for a in attrs:
            entry.extend(a)
        self._fields.append(bytes(entry))

    def add_method(
        self,
        flags: int,
        name: str,
        desc: str,
        *,
        code: bytes | None = None,
        anns: tuple[tuple[str, tuple[tuple[str, str, str], ...]], ...] = (),
    ) -> None:
        attrs: list[bytes] = []
        if code is not None:
            code_payload = struct.pack(">HHI", 4, 4, len(code)) + code + struct.pack(">HH", 0, 0)
            attrs.append(struct.pack(">HI", self.utf8("Code"), len(code_payload)) + code_payload)
        if anns:
            attrs.append(self._encode_ann_attr("RuntimeInvisibleAnnotations", anns))
        entry = bytearray(struct.pack(">HHHH", flags, self.utf8(name), self.utf8(desc), len(attrs)))
        for a in attrs:
            entry.extend(a)
        self._methods.append(bytes(entry))

    def build(self) -> bytes:
        this_idx = self.cls(self.internal_name)
        super_idx = self.cls(self.super_name)
        iface_indices = [self.cls(i) for i in self.interfaces]
        class_attrs = list(self._class_attrs)
        if self._bsms:
            bsm_payload = bytearray(struct.pack(">H", len(self._bsms)))
            for ref_mh, args in self._bsms:
                bsm_payload.extend(struct.pack(">HH", ref_mh, len(args)))
                for a in args:
                    bsm_payload.extend(struct.pack(">H", a))
            class_attrs.append(struct.pack(">HI", self.utf8("BootstrapMethods"), len(bsm_payload)) + bytes(bsm_payload))
        if self._inners:
            in_payload = bytearray(struct.pack(">H", len(self._inners)))
            for i_idx, o_idx, n_idx, fl in self._inners:
                in_payload.extend(struct.pack(">HHHH", i_idx, o_idx, n_idx, fl))
            class_attrs.append(struct.pack(">HI", self.utf8("InnerClasses"), len(in_payload)) + bytes(in_payload))

        out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(self._pool) + 1))
        for p in self._pool:
            out.extend(p)
        out.extend(struct.pack(">HHHH", self.access_flags, this_idx, super_idx, len(iface_indices)))
        for i_idx in iface_indices:
            out.extend(struct.pack(">H", i_idx))
        out.extend(struct.pack(">H", len(self._fields)))
        for f in self._fields:
            out.extend(f)
        out.extend(struct.pack(">H", len(self._methods)))
        for m in self._methods:
            out.extend(m)
        out.extend(struct.pack(">H", len(class_attrs)))
        for a in class_attrs:
            out.extend(a)
        return bytes(out)


def _parsed(builder: _SyntheticClassBuilder):
    return parse_classfile(builder.build(), f"{builder.internal_name}.class", parse_code=True, parse_annotations=True)


class CheckUnusedBytecodeTest(unittest.TestCase):
    def test_detects_dead_write_only_field_dead_method_and_test_only_class(self) -> None:
        host = _SyntheticClassBuilder("demo/Host")
        host.add_field(ACC_PRIVATE, "mLive", "I")
        host.add_field(ACC_PRIVATE, "mAnchor", "J")
        host.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "CONST_VAL", "I", constant_int=42)
        f_live = host.fieldref("demo/Host", "mLive", "I")
        f_anchor = host.fieldref("demo/Host", "mAnchor", "J")
        bsm_mh = host.mh(6, host.methodref("java/lang/invoke/LambdaMetafactory", "metafactory", "()V"))
        target_mh = host.mh(6, host.methodref("demo/Host", "lambdaHelper", "()V"))
        indy_ref = host.indy(bsm_mh, (target_mh,))
        entry_bc = (
            struct.pack(">BH", 0xB4, f_live)
            + struct.pack(">BH", 0xB5, f_anchor)
            + struct.pack(">BHBB", 0xBA, indy_ref, 0, 0)
            + bytes([0xB1])
        )
        host.add_method(ACC_PUBLIC, "entry", "()V", code=entry_bc)
        host.add_method(ACC_PRIVATE, "lambdaHelper", "()V", code=bytes([0xB1]))
        host.add_method(ACC_PRIVATE, "deadHelper", "()V", code=bytes([0xB1]))
        host.add_method(ACC_PRIVATE, "peekForTest", "()I", code=bytes([0x03, 0xAC]))
        host.add_method(ACC_PRIVATE, "orphanedForTest", "()I", code=bytes([0x03, 0xAC]))

        hinge = _SyntheticClassBuilder("demo/VerticalHingeLayout", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        hinge.add_class_annotations((("Landroidx/annotation/RestrictTo;", (("Landroidx/annotation/RestrictTo$Scope;", "LIBRARY_GROUP", ""),)),))
        hinge_ctor = hinge.methodref("demo/VerticalHingeLayout", "<init>", "()V")
        hinge.add_method(ACC_PRIVATE, "<init>", "()V", code=bytes([0xB1]))
        hinge.add_method(
            ACC_PUBLIC | ACC_STATIC,
            "resolve",
            "()Ldemo/VerticalHingeLayout;",
            code=struct.pack(">BH", 0xBB, hinge.cls("demo/VerticalHingeLayout"))
            + struct.pack(">BH", 0xB7, hinge_ctor)
            + bytes([0xB0]),
        )

        consts = _SyntheticClassBuilder("demo/RemovalReason", access_flags=ACC_FINAL | ACC_SUPER)
        consts.add_field(ACC_STATIC | ACC_FINAL, "SCROLL_OFF", "I", constant_int=0)
        consts.add_method(ACC_PRIVATE, "<init>", "()V", code=bytes([0xB1]))

        test_cls = _SyntheticClassBuilder("demo/HostTest")
        test_bc = (
            struct.pack(">BH", 0xB8, test_cls.methodref("demo/VerticalHingeLayout", "resolve", "()Ldemo/VerticalHingeLayout;"))
            + struct.pack(">BH", 0xB6, test_cls.methodref("demo/Host", "peekForTest", "()I"))
            + bytes([0xB1])
        )
        test_cls.add_method(ACC_PUBLIC, "testIt", "()V", code=test_bc)

        result = analyze_bytecode(
            {
                "demo/Host": _parsed(host),
                "demo/VerticalHingeLayout": _parsed(hinge),
                "demo/RemovalReason": _parsed(consts),
            },
            test_classes={"demo/HostTest": _parsed(test_cls)},
        )
        self.assertEqual(
            result.dead,
            (
                "field demo/Host.mAnchor:J",
                "method demo/Host.deadHelper:()V",
                "method demo/Host.orphanedForTest:()I",
            ),
        )
        self.assertEqual(result.test_only, ("class demo/VerticalHingeLayout",))
        self.assertEqual(result.exempt_test_seams, ("method demo/Host.peekForTest:()I",))

    def test_kotlin_internal_inline_data_value_and_backing_field_rules(self) -> None:
        strings = ["demo/KtHost", "deadInternal", "()V", "inlinedInternal", "()I", "my-mod"]
        dead_fn = (
            _proto_varint(9, _flags_with_visibility(0))
            + _proto_varint(2, 1)
            + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
        )
        inline_fn = (
            _proto_varint(9, _flags_with_visibility(0) | KOTLIN_FUNCTION_IS_INLINE_BIT)
            + _proto_varint(2, 3)
            + _proto_bytes(100, _proto_varint(1, 3) + _proto_varint(2, 4))
        )
        proto_cls = (
            _proto_varint(1, _flags_with_visibility(3))
            + _proto_varint(3, 0)
            + _proto_bytes(9, dead_fn)
            + _proto_bytes(9, inline_fn)
            + _proto_varint(101, 5)
        )
        d1, d2 = _make_d1(proto_cls, strings=strings)
        kt = _SyntheticClassBuilder("demo/KtHost", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        kt.add_kotlin_metadata(1, d1, d2)
        kt.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "$stable", "I")
        kt.add_field(ACC_PRIVATE, "count", "I")
        f_count = kt.fieldref("demo/KtHost", "count", "I")
        kt.add_method(ACC_PUBLIC, "useCount", "()I", code=struct.pack(">BH", 0xB4, f_count) + bytes([0xAC]))
        kt.add_method(ACC_PUBLIC, "getCount$my_mod", "()I", code=struct.pack(">BH", 0xB4, f_count) + bytes([0xAC]))
        kt.add_method(ACC_PUBLIC, "deadInternal$my_mod", "()V", code=bytes([0xB1]))
        kt.add_method(ACC_PUBLIC, "inlinedInternal$my_mod", "()I", code=bytes([0x03, 0xAC]))
        kt.add_method(ACC_PUBLIC, "<init>", "(ILkotlin/jvm/internal/DefaultConstructorMarker;)V", code=bytes([0xB1]))
        kt.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))

        int_cls_proto = _proto_varint(1, _flags_with_visibility(0)) + _proto_varint(3, 0)
        d1_int, d2_int = _make_d1(int_cls_proto, strings=["demo/DeadInternalKt"])
        dead_kt = _SyntheticClassBuilder("demo/DeadInternalKt", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        dead_kt.add_kotlin_metadata(1, d1_int, d2_int)
        dead_kt.add_method(ACC_PUBLIC, "unused", "()V", code=bytes([0xB1]))

        data_proto = _proto_varint(1, _flags_with_visibility(0)) + _proto_varint(3, 0)
        d1_data, d2_data = _make_d1(data_proto, strings=["demo/LiveData"])
        live_data = _SyntheticClassBuilder("demo/LiveData", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        live_data.add_kotlin_metadata(1, d1_data, d2_data)
        live_data.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
        live_data.add_method(ACC_PUBLIC, "equals", "(Ljava/lang/Object;)Z", code=bytes([0x04, 0xAC]))
        live_data.add_method(ACC_PUBLIC, "hashCode", "()I", code=bytes([0x03, 0xAC]))
        live_data.add_method(ACC_PUBLIC, "component1-D9Ej5fM", "()F", code=bytes([0x0B, 0xAE]))
        live_data.add_method(ACC_PUBLIC, "copy-Md-fbLM", "(F)Ldemo/LiveData;", code=bytes([0x01, 0xB0]))

        kt_with_ref = _SyntheticClassBuilder("demo/KtCaller")
        kt_with_ref.add_method(
            ACC_PUBLIC,
            "make",
            "()V",
            code=struct.pack(">BH", 0xBB, kt_with_ref.cls("demo/LiveData"))
            + struct.pack(">BH", 0xB7, kt_with_ref.methodref("demo/LiveData", "<init>", "()V"))
            + bytes([0xB1]),
        )

        result = analyze_bytecode(
            {
                "demo/KtHost": _parsed(kt),
                "demo/DeadInternalKt": _parsed(dead_kt),
                "demo/LiveData": _parsed(live_data),
                "demo/KtCaller": _parsed(kt_with_ref),
            }
        )
        self.assertEqual(result.dead, ("class demo/DeadInternalKt", "method demo/KtHost.deadInternal$my_mod:()V"))

    def test_abi_proguard_manifest_layout_service_view_parcelable_and_virtual_dispatch_roots(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            abi_dir = root / "abi"
            abi_dir.mkdir()
            (abi_dir / "lib.api").write_text(
                "// header\n"
                "public class demo/AbiProtected extends java/lang/Object {\n"
                "    field public static final I KEPT\n"
                "    ctor public <init> ()V\n"
                "    method public keepMe ()V\n"
                "}\n",
                encoding="utf-8",
            )
            pg = root / "consumer-rules.pro"
            pg.write_text(
                "-keep class demo.PgKept { public static <methods>; }\n"
                "-keepclasseswithmembernames class demo.JniBridge { native <methods>; }\n",
                encoding="utf-8",
            )
            manifest = root / "AndroidManifest.xml"
            manifest.write_text(
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="demo">\n'
                '  <application><activity android:name=".MainActivity" /></application>\n'
                "</manifest>\n",
                encoding="utf-8",
            )
            res_dir = root / "res"
            (res_dir / "layout").mkdir(parents=True)
            (res_dir / "layout/main.xml").write_text("<demo.CustomView />\n", encoding="utf-8")
            svc_dir = root / "META-INF"
            (svc_dir / "services").mkdir(parents=True)
            (svc_dir / "services/demo.Svc").write_text("demo.SvcImpl\n", encoding="utf-8")
            (svc_dir / "gradle-plugins").mkdir(parents=True)
            (svc_dir / "gradle-plugins/demo.properties").write_text("implementation-class=demo.MyPlugin\n", encoding="utf-8")

            abi_cls = _SyntheticClassBuilder("demo/AbiProtected", access_flags=ACC_SUPER)
            abi_cls.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "KEPT", "I")
            abi_cls.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
            abi_cls.add_method(ACC_PUBLIC, "keepMe", "()V", code=bytes([0xB1]))

            pg_cls = _SyntheticClassBuilder("demo/PgKept", access_flags=ACC_SUPER)
            pg_cls.add_method(ACC_PUBLIC | ACC_STATIC, "hook", "()V", code=bytes([0xB1]))

            jni_cls = _SyntheticClassBuilder("demo/JniBridge", access_flags=ACC_SUPER)
            jni_cls.add_method(ACC_STATIC | ACC_NATIVE, "nativeTick", "()V")

            act = _SyntheticClassBuilder("demo/MainActivity", access_flags=ACC_SUPER, super_name="android/app/Activity")
            act.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
            act.add_method(ACC_PROTECTED, "onCreate", "()V", code=bytes([0xB1]))

            view = _SyntheticClassBuilder("demo/CustomView", access_flags=ACC_SUPER, super_name="android/view/View")
            view.add_method(ACC_PUBLIC, "<init>", "(Landroid/content/Context;Landroid/util/AttributeSet;)V", code=bytes([0xB1]))
            view.add_method(ACC_PROTECTED, "onMeasure", "(II)V", code=bytes([0xB1]))

            svc = _SyntheticClassBuilder("demo/SvcImpl", access_flags=ACC_SUPER)
            svc.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))

            plugin = _SyntheticClassBuilder("demo/MyPlugin", access_flags=ACC_SUPER, interfaces=("org/gradle/api/Plugin",))
            plugin.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
            plugin.add_method(ACC_PUBLIC, "apply", "(Ljava/lang/Object;)V", code=bytes([0xB1]))

            parcel = _SyntheticClassBuilder("demo/Saved", access_flags=ACC_SUPER, interfaces=("android/os/Parcelable",))
            parcel.add_class_annotations((("Landroidx/annotation/Keep;", ()),))
            parcel.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "CREATOR", "Landroid/os/Parcelable$Creator;")
            parcel.add_method(ACC_PUBLIC, "describeContents", "()I", code=bytes([0x03, 0xAC]))
            parcel.add_method(ACC_PUBLIC, "writeToParcel", "(Landroid/os/Parcel;I)V", code=bytes([0xB1]))

            enum_cls = _SyntheticClassBuilder("demo/Mode", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_ENUM | ACC_SUPER)
            enum_cls.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM, "FAST", "Ldemo/Mode;")
            enum_cls.add_method(ACC_PUBLIC | ACC_STATIC, "values", "()[Ldemo/Mode;", code=bytes([0x01, 0xB0]))

            iface = _SyntheticClassBuilder("demo/InternalOp", access_flags=ACC_INTERFACE | ACC_ABSTRACT)
            iface.add_method(ACC_PUBLIC | ACC_ABSTRACT, "exec", "()V")
            impl = _SyntheticClassBuilder("demo/InternalOpImpl", access_flags=ACC_SUPER, interfaces=("demo/InternalOp",))
            impl.add_method(ACC_PUBLIC, "<init>", "()V", code=bytes([0xB1]))
            impl.add_method(ACC_PUBLIC, "exec", "()V", code=bytes([0xB1]))
            caller = _SyntheticClassBuilder("demo/Dispatcher")
            caller.add_method(
                ACC_PUBLIC,
                "go",
                "()V",
                code=struct.pack(">BH", 0xBB, caller.cls("demo/InternalOpImpl"))
                + struct.pack(">BH", 0xB7, caller.methodref("demo/InternalOpImpl", "<init>", "()V"))
                + struct.pack(">BHBB", 0xB9, caller.methodref("demo/InternalOp", "exec", "()V", iface=True), 1, 0)
                + bytes([0xB1]),
            )

            classes = {
                c.internal_name: c
                for c in map(
                    _parsed,
                    (abi_cls, pg_cls, jni_cls, act, view, svc, plugin, parcel, enum_cls, iface, impl, caller),
                )
            }
            res = analyze_bytecode(
                classes,
                app_classes={"demo/MainActivity"},
                abi_dir=abi_dir,
                proguard_paths=(pg,),
                manifest_paths=(manifest,),
                layout_res_dirs=(res_dir,),
                service_dirs=(svc_dir,),
            )
            self.assertEqual(res.dead, ())
            self.assertEqual(res.test_only, ())

    def test_utility_ctor_protected_on_final_inherited_fields_and_test_seams(self) -> None:
        inst_f = _SyntheticClassBuilder("demo/HasField", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        inst_f.add_field(ACC_PRIVATE, "x", "I")
        inst_f.add_method(ACC_PRIVATE, "<init>", "()V", code=bytes([0xB1]))
        p_inst_f = _parsed(inst_f)
        self.assertFalse(is_utility_private_ctor(p_inst_f, p_inst_f.methods[0]))

        inst_m = _SyntheticClassBuilder("demo/HasMethod", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        inst_m.add_method(ACC_PRIVATE, "<init>", "()V", code=bytes([0xB1]))
        inst_m.add_method(ACC_PUBLIC, "work", "()V", code=bytes([0xB1]))
        p_inst_m = _parsed(inst_m)
        self.assertFalse(is_utility_private_ctor(p_inst_m, p_inst_m.methods[0]))

        base_f = _SyntheticClassBuilder("demo/BaseF", access_flags=ACC_PUBLIC | ACC_SUPER)
        base_f.add_field(ACC_PROTECTED, "inh", "I")
        base_f.add_field(ACC_PRIVATE, "testOnlyField", "I")
        base_f.add_field(ACC_PRIVATE, "seamFieldForTest", "I")
        base_f.add_method(ACC_PUBLIC, "pub", "()V", code=bytes([0xB1]))

        sub_f = _SyntheticClassBuilder("demo/SubF", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER, super_name="demo/BaseF")
        sub_f.add_field(ACC_PROTECTED, "protOnFinal", "I")
        sub_f.add_method(ACC_PROTECTED, "protMethodOnFinal", "()V", code=bytes([0xB1]))
        sub_f.add_method(
            ACC_PUBLIC,
            "readInh",
            "()I",
            code=struct.pack(">BH", 0xB4, sub_f.fieldref("demo/SubF", "inh", "I")) + bytes([0xAC]),
        )

        t_f = _SyntheticClassBuilder("demo/BaseFTest")
        t_f.add_method(
            ACC_PUBLIC,
            "t",
            "()I",
            code=struct.pack(">BH", 0xB4, t_f.fieldref("demo/BaseF", "testOnlyField", "I"))
            + struct.pack(">BH", 0xB4, t_f.fieldref("demo/BaseF", "seamFieldForTest", "I"))
            + bytes([0xAC]),
        )
        res_f = analyze_bytecode(
            {"demo/BaseF": _parsed(base_f), "demo/SubF": _parsed(sub_f)},
            test_classes={"demo/BaseFTest": _parsed(t_f)},
        )
        self.assertIn("field demo/SubF.protOnFinal:I", res_f.dead)
        self.assertIn("method demo/SubF.protMethodOnFinal:()V", res_f.dead)
        self.assertIn("field demo/BaseF.testOnlyField:I", res_f.test_only)
        self.assertIn("field demo/BaseF.seamFieldForTest:I", res_f.exempt_test_seams)

    def test_unused_bytecode_roots_helper_edge_branches(self) -> None:
        from parchment_verify.classfile import ACC_SYNTHETIC
        from parchment_verify.unused_bytecode_io import ProguardRule
        from parchment_verify.unused_bytecode_roots import (
            is_class_public_api,
            is_compile_time_inlined_container,
            is_compiler_synthetic_class,
            is_field_public_api,
            is_kotlin_backing_field_accessor_for_live_field,
            is_method_public_api,
            proguard_keeps_member,
        )

        # Synthetic Kotlin k=3 class
        synth_kt = _SyntheticClassBuilder("demo/SynthKt")
        synth_kt.add_kotlin_metadata(3, [], [])
        self.assertTrue(is_compiler_synthetic_class(_parsed(synth_kt)))

        # Compile-time inlined container with synthetic/$stable field and inline Kotlin function
        strings = ["demo/InlineOnlyKt", "helper", "()V"]
        in_fn = (
            _proto_varint(9, _flags_with_visibility(0) | KOTLIN_FUNCTION_IS_INLINE_BIT)
            + _proto_varint(2, 1)
            + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
        )
        proto = _proto_varint(1, _flags_with_visibility(0)) + _proto_varint(3, 0) + _proto_bytes(9, in_fn)
        d1, d2 = _make_d1(proto, strings=strings)
        in_cls = _SyntheticClassBuilder("demo/InlineOnlyKt", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        in_cls.add_kotlin_metadata(1, d1, d2)
        in_cls.add_field(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "$stable", "I")
        in_cls.add_method(ACC_PUBLIC | ACC_STATIC, "helper", "()V", code=bytes([0xB1]))
        self.assertTrue(is_compile_time_inlined_container(_parsed(in_cls)))

        # Kotlin $Companion backing-field accessor for outer class live field + non-accessor method
        comp = _SyntheticClassBuilder("demo/Owner$Companion", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
        comp.add_kotlin_metadata(1, [], [])
        f_outer = comp.fieldref("demo/Owner", "val", "I")
        comp.add_method(ACC_PUBLIC, "getVal", "()I", code=struct.pack(">BH", 0xB2, f_outer) + bytes([0xAC]))
        comp.add_method(
            ACC_PUBLIC,
            "getComputed",
            "()I",
            code=struct.pack(">BH", 0xB8, comp.methodref("demo/Owner", "calc", "()I")) + bytes([0xAC]),
        )
        comp_p = _parsed(comp)
        self.assertTrue(
            is_kotlin_backing_field_accessor_for_live_field(comp_p, comp_p.methods[0], {("demo/Owner", "val", "I")})
        )
        self.assertFalse(
            is_kotlin_backing_field_accessor_for_live_field(comp_p, comp_p.methods[1], {("demo/Owner", "val", "I")})
        )

        # is_class_public_api: missing class, private inner class, synthetic method/field
        priv_in = _SyntheticClassBuilder("demo/Outer$Priv", access_flags=ACC_SUPER)
        priv_in.add_inner("demo/Outer$Priv", "demo/Outer", "Priv", ACC_PRIVATE)
        priv_in.add_field(ACC_PUBLIC | ACC_SYNTHETIC, "sf", "I")
        priv_in.add_method(ACC_PUBLIC | ACC_SYNTHETIC, "sm", "()V", code=bytes([0xB1]))
        priv_p = _parsed(priv_in)
        self.assertFalse(is_class_public_api("demo/Missing", {}, set(), set(), {}))
        self.assertFalse(is_class_public_api("demo/Outer$Priv", {"demo/Outer$Priv": priv_p}, set(), set(), {}))
        self.assertFalse(is_method_public_api(priv_p, priv_p.methods[0], True, set()))
        self.assertFalse(is_field_public_api(priv_p, priv_p.fields[0], True, set()))

        # proguard_keeps_member: empty member_patterns with keep_class=True vs False, CREATOR field
        pg_target = _SyntheticClassBuilder("demo/PgTarget")
        pg_p = _parsed(pg_target)
        r_keep_all = ProguardRule("demo/PgTarget", None, True, ())
        r_keep_none = ProguardRule("demo/PgTarget", None, False, ())
        r_creator = ProguardRule("demo/PgTarget", None, False, ("public static final android.os.Parcelable$Creator CREATOR",))
        self.assertTrue(proguard_keeps_member(pg_p, "x", ACC_PUBLIC, is_field=False, proguard_rules=(r_keep_all,), ancestors={}))
        self.assertFalse(proguard_keeps_member(pg_p, "x", ACC_PUBLIC, is_field=False, proguard_rules=(r_keep_none,), ancestors={}))
        self.assertTrue(proguard_keeps_member(pg_p, "CREATOR", ACC_PUBLIC, is_field=True, proguard_rules=(r_creator,), ancestors={}))


if __name__ == "__main__":
    unittest.main()
