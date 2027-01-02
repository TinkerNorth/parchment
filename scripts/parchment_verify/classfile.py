# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Pure-Python JVM .class / constant-pool / invokestatic / Kotlin @Metadata visibility parser."""

from __future__ import annotations

from collections.abc import Iterator, Mapping, Sequence
from dataclasses import dataclass
import io
import json
import math
import posixpath
import re
import struct
from types import MappingProxyType
from zipfile import BadZipFile, ZipFile

from parchment_verify.classfile_bytecode import (
    EMPTY_BYTECODE_REFS,  # noqa: F401
    AnnotationEntry,  # noqa: F401
    BytecodeRefs,  # noqa: F401
    extract_descriptor_class_names,  # noqa: F401
    parse_annotations_attribute,
    parse_bootstrap_methods,
    resolve_bootstrap_method,
    resolve_methodref_tuple,
    scan_code_refs,
    unwrap_class_name,  # noqa: F401
)

ACC_PUBLIC = 0x0001
ACC_PRIVATE = 0x0002
ACC_PROTECTED = 0x0004
ACC_STATIC = 0x0008
ACC_FINAL = 0x0010
ACC_SUPER = 0x0020
ACC_VOLATILE = 0x0040
ACC_BRIDGE = 0x0040
ACC_TRANSIENT = 0x0080
ACC_VARARGS = 0x0080
ACC_NATIVE = 0x0100
ACC_INTERFACE = 0x0200
ACC_ABSTRACT = 0x0400
ACC_SYNTHETIC = 0x1000
ACC_ANNOTATION = 0x2000
ACC_ENUM = 0x4000
ACC_MODULE = 0x8000

KOTLIN_METADATA_DESCRIPTOR = "Lkotlin/Metadata;"

# org.jetbrains.kotlin.metadata.ProtoBuf$Visibility enum values (Flags.VISIBILITY = bits [3:1])
# org.jetbrains.kotlin.metadata.deserialization.Flags.IS_INLINE for ProtoBuf.Function (bit 10)
KOTLIN_FUNCTION_IS_INLINE_BIT = 1 << 10

KOTLIN_VISIBILITY_BY_CODE: Mapping[int, str] = MappingProxyType(
    {
        0: "internal",
        1: "private",
        2: "protected",
        3: "public",
        4: "private_to_this",
        5: "local",
    }
)
PUBLIC_KOTLIN_VISIBILITIES = frozenset(("public", "protected"))

# org.jetbrains.kotlin.metadata.jvm.deserialization.JvmNameResolverBase.PREDEFINED_STRINGS
_KOTLIN_PREDEFINED_STRINGS: tuple[str, ...] = (
    "kotlin/Any",
    "kotlin/Nothing",
    "kotlin/Unit",
    "kotlin/Throwable",
    "kotlin/Number",
    "kotlin/Byte",
    "kotlin/Double",
    "kotlin/Float",
    "kotlin/Int",
    "kotlin/Long",
    "kotlin/Short",
    "kotlin/Boolean",
    "kotlin/Char",
    "kotlin/CharSequence",
    "kotlin/String",
    "kotlin/Comparable",
    "kotlin/Enum",
    "kotlin/Array",
    "kotlin/ByteArray",
    "kotlin/DoubleArray",
    "kotlin/FloatArray",
    "kotlin/IntArray",
    "kotlin/LongArray",
    "kotlin/ShortArray",
    "kotlin/BooleanArray",
    "kotlin/CharArray",
    "kotlin/Cloneable",
    "kotlin/Annotation",
    "kotlin/collections/Iterable",
    "kotlin/collections/MutableIterable",
    "kotlin/collections/Collection",
    "kotlin/collections/MutableCollection",
    "kotlin/collections/List",
    "kotlin/collections/MutableList",
    "kotlin/collections/Set",
    "kotlin/collections/MutableSet",
    "kotlin/collections/Map",
    "kotlin/collections/MutableMap",
    "kotlin/collections/Map.Entry",
    "kotlin/collections/MutableMap.MutableEntry",
    "kotlin/collections/Iterator",
    "kotlin/collections/MutableIterator",
    "kotlin/collections/ListIterator",
    "kotlin/collections/MutableListIterator",
)


@dataclass(frozen=True)
class KotlinMetadata:
    """Decoded @kotlin.Metadata visibility and member-signature summary."""

    kind: int
    metadata_version: tuple[int, ...]
    class_visibility: str | None
    module_name: str | None
    has_public_declarations: bool
    member_visibilities: Mapping[tuple[str, str], str]
    method_name_visibilities: Mapping[str, frozenset[str]]
    field_visibilities: Mapping[tuple[str, str], str]
    field_name_visibilities: Mapping[str, frozenset[str]]
    non_public_method_names: frozenset[str]
    extra_string: str | None = None
    extra_int: int = 0
    inline_methods: frozenset[tuple[str, str]] = frozenset()
    inline_method_names: frozenset[str] = frozenset()

    @property
    def is_synthetic_class(self) -> bool:
        return self.kind == 3

    def is_method_inline(self, name: str, descriptor: str) -> bool:
        if (name, descriptor) in self.inline_methods:
            return True
        if name in self.inline_method_names:
            return True
        suffix = self.mangled_module_suffix
        if suffix and name.endswith(suffix):
            base = name[: -len(suffix)]
            if (base, descriptor) in self.inline_methods or base in self.inline_method_names:
                return True
        if "-" in name:
            base = name.split("-", 1)[0]
            if base in self.inline_method_names:
                return True
        return False

    @property
    def mangled_module_suffix(self) -> str | None:
        if not self.module_name:
            return None
        sanitized = re.sub(r"[^A-Za-z0-9_]", "_", self.module_name)
        return f"${sanitized}"

    def is_class_public_api(self) -> bool:
        if self.kind == 3:
            return False
        if self.kind == 1:
            return self.class_visibility is None or self.class_visibility in PUBLIC_KOTLIN_VISIBILITIES
        if self.kind in (2, 5):
            return self.has_public_declarations
        return True

    def is_method_non_public(self, name: str, descriptor: str) -> bool:
        vis = self.member_visibilities.get((name, descriptor))
        if vis is not None:
            return vis not in PUBLIC_KOTLIN_VISIBILITIES
        suffix = self.mangled_module_suffix
        if suffix and name.endswith(suffix):
            return True
        if "$" in name:
            base = name.split("$", 1)[0]
            if base in self.non_public_method_names:
                return True
        name_vis = self.method_name_visibilities.get(name)
        return name_vis is not None and not (name_vis & PUBLIC_KOTLIN_VISIBILITIES)

    def is_field_non_public(self, name: str, descriptor: str) -> bool:
        vis = self.field_visibilities.get((name, descriptor))
        if vis is not None:
            return vis not in PUBLIC_KOTLIN_VISIBILITIES
        name_vis = self.field_name_visibilities.get(name)
        return name_vis is not None and not (name_vis & PUBLIC_KOTLIN_VISIBILITIES)


@dataclass(frozen=True)
class ParsedField:
    access_flags: int
    name: str
    descriptor: str
    signature: str | None
    constant_value: str | None
    annotations: tuple[AnnotationEntry, ...] = ()


@dataclass(frozen=True)
class ParsedMethod:
    access_flags: int
    name: str
    descriptor: str
    signature: str | None
    exceptions: tuple[str, ...]
    invokestatic_calls: frozenset[str] = frozenset()
    bytecode_refs: BytecodeRefs = EMPTY_BYTECODE_REFS
    annotations: tuple[AnnotationEntry, ...] = ()


@dataclass(frozen=True)
class InnerClassEntry:
    inner_class: str | None
    outer_class: str | None
    inner_name: str | None
    access_flags: int


@dataclass(frozen=True)
class ParsedClass:
    internal_name: str
    access_flags: int
    super_name: str | None
    interfaces: tuple[str, ...]
    signature: str | None
    kotlin_metadata: KotlinMetadata | None
    inner_classes: tuple[InnerClassEntry, ...]
    fields: tuple[ParsedField, ...]
    methods: tuple[ParsedMethod, ...]
    annotations: tuple[AnnotationEntry, ...] = ()

    @property
    def has_kotlin_metadata(self) -> bool:
        return self.kotlin_metadata is not None

    @property
    def self_inner_entry(self) -> tuple[str | None, str | None, int] | None:
        for entry in self.inner_classes:
            if entry.inner_class == self.internal_name:
                return (entry.outer_class, entry.inner_name, entry.access_flags)
        return None


def _decode_mutf8(raw: bytes) -> str:
    if b"\xc0\x80" in raw:
        raw = raw.replace(b"\xc0\x80", b"\x00")
    return raw.decode("utf-8", "surrogatepass")


def decode_bit_encoding(d1: Sequence[str]) -> bytes:
    """Decode Kotlin @Metadata d1 string array using BitEncoding.decodeBytes semantics."""
    if not d1:
        return b""
    strings = list(d1)
    if strings[0]:
        marker = ord(strings[0][0])
        if marker == 0:
            strings[0] = strings[0][1:]
            return bytes(ord(ch) & 0xFF for part in strings for ch in part)
        if marker == 0xFFFF:
            strings[0] = strings[0][1:]

    raw = bytearray(((ord(ch) & 0xFF) + 127) & 0x7F for part in strings for ch in part)
    out_len = (7 * len(raw)) // 8
    out = bytearray(out_len)
    byte_idx = 0
    bit_offset = 0
    for out_idx in range(out_len):
        first = (raw[byte_idx] & 0xFF) >> bit_offset
        byte_idx += 1
        second = (raw[byte_idx] & ((1 << (bit_offset + 1)) - 1)) << (7 - bit_offset)
        out[out_idx] = (first + second) & 0xFF
        if bit_offset == 6:
            byte_idx += 1
            bit_offset = 0
        else:
            bit_offset += 1
    return bytes(out)


def _read_varint(buf: bytes, pos: int, end: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while pos < end:
        byte = buf[pos]
        pos += 1
        result |= (byte & 0x7F) << shift
        if (byte & 0x80) == 0:
            return result, pos
        shift += 7
        if shift > 70:
            raise ValueError("Malformed protobuf varint (>10 bytes)")
    raise ValueError("Truncated protobuf varint")


def _iter_proto_fields(buf: bytes, start: int, end: int) -> Iterator[tuple[int, int, object]]:
    pos = start
    while pos < end:
        tag, pos = _read_varint(buf, pos, end)
        field_num = tag >> 3
        wire_type = tag & 0x7
        if wire_type == 0:
            val, pos = _read_varint(buf, pos, end)
            yield field_num, wire_type, val
        elif wire_type == 1:
            if pos + 8 > end:
                raise ValueError("Truncated protobuf 64-bit field")
            yield field_num, wire_type, buf[pos : pos + 8]
            pos += 8
        elif wire_type == 2:
            length, pos = _read_varint(buf, pos, end)
            if pos + length > end:
                raise ValueError("Truncated protobuf length-delimited field")
            yield field_num, wire_type, (pos, pos + length)
            pos += length
        elif wire_type == 5:
            if pos + 4 > end:
                raise ValueError("Truncated protobuf 32-bit field")
            yield field_num, wire_type, buf[pos : pos + 4]
            pos += 4
        else:
            raise ValueError(f"Unsupported protobuf wire type {wire_type}")


def _decode_packed_varints(buf: bytes, start: int, end: int) -> list[int]:
    values: list[int] = []
    pos = start
    while pos < end:
        val, pos = _read_varint(buf, pos, end)
        values.append(val)
    return values


class _JvmNameResolver:
    """Pure-Python JvmNameResolverBase implementing JvmProtoBuf.StringTableTypes decoding."""

    def __init__(self, strings: Sequence[str], records: list[dict[str, object]]) -> None:
        self._strings = tuple(strings)
        self._records = records

    def get_string(self, index: int) -> str:
        if 0 <= index < len(self._records):
            rec = self._records[index]
            if "string" in rec:
                result = str(rec["string"])
            elif "predefined_index" in rec:
                pre_idx = int(rec["predefined_index"])  # type: ignore[arg-type]
                if 0 <= pre_idx < len(_KOTLIN_PREDEFINED_STRINGS):
                    result = _KOTLIN_PREDEFINED_STRINGS[pre_idx]
                else:
                    result = self._strings[index] if 0 <= index < len(self._strings) else ""
            else:
                result = self._strings[index] if 0 <= index < len(self._strings) else ""

            sub = rec.get("substring_index")
            if isinstance(sub, list) and len(sub) >= 2:
                s0, s1 = int(sub[0]), int(sub[1])
                if 0 <= s0 <= s1 <= len(result):
                    result = result[s0:s1]

            rep = rec.get("replace_char")
            if isinstance(rep, list) and len(rep) >= 2:
                old_ch = chr(int(rep[0]))
                new_ch = chr(int(rep[1]))
                result = result.replace(old_ch, new_ch)

            op = int(rec.get("operation", 0))  # type: ignore[arg-type]
            if op == 1:  # INTERNAL_TO_CLASS_ID
                result = result.replace("$", ".")
            elif op == 2:  # DESC_TO_CLASS_ID
                if len(result) >= 2:
                    result = result[1:-1]
                result = result.replace("$", ".")
            return result
        if 0 <= index < len(self._strings):
            return self._strings[index]
        return ""


def _parse_string_table_types(buf: bytes, start: int, end: int, d2: Sequence[str]) -> _JvmNameResolver:
    expanded: list[dict[str, object]] = []
    for field_num, wire_type, val in _iter_proto_fields(buf, start, end):
        if field_num == 1 and wire_type == 2:
            r_start, r_end = val  # type: ignore[misc]
            rec: dict[str, object] = {}
            range_count = 1
            sub_indices: list[int] = []
            replace_chars: list[int] = []
            for r_field, r_wire, r_val in _iter_proto_fields(buf, r_start, r_end):
                if r_field == 1 and r_wire == 0:
                    range_count = max(1, int(r_val))  # type: ignore[arg-type]
                elif r_field == 2 and r_wire == 0:
                    rec["predefined_index"] = int(r_val)  # type: ignore[arg-type]
                elif r_field == 3 and r_wire == 0:
                    rec["operation"] = int(r_val)  # type: ignore[arg-type]
                elif r_field == 4:
                    if r_wire == 0:
                        sub_indices.append(int(r_val))  # type: ignore[arg-type]
                    elif r_wire == 2:
                        s_a, s_b = r_val  # type: ignore[misc]
                        sub_indices.extend(_decode_packed_varints(buf, s_a, s_b))
                elif r_field == 5:
                    if r_wire == 0:
                        replace_chars.append(int(r_val))  # type: ignore[arg-type]
                    elif r_wire == 2:
                        s_a, s_b = r_val  # type: ignore[misc]
                        replace_chars.extend(_decode_packed_varints(buf, s_a, s_b))
                elif r_field == 6 and r_wire == 2:
                    s_a, s_b = r_val  # type: ignore[misc]
                    rec["string"] = buf[s_a:s_b].decode("utf-8", "replace")
            if sub_indices:
                rec["substring_index"] = sub_indices
            if replace_chars:
                rec["replace_char"] = replace_chars
            for _ in range(range_count):
                expanded.append(rec)
    return _JvmNameResolver(d2, expanded)


def _decode_visibility(flags: int) -> str:
    code = (flags >> 1) & 0x7
    return KOTLIN_VISIBILITY_BY_CODE.get(code, "public")


def _parse_jvm_signature(
    buf: bytes, start: int, end: int, resolver: _JvmNameResolver
) -> tuple[str | None, str | None]:
    name: str | None = None
    desc: str | None = None
    for f_num, w_type, val in _iter_proto_fields(buf, start, end):
        if f_num == 1 and w_type == 0:
            name = resolver.get_string(int(val))  # type: ignore[arg-type]
        elif f_num == 2 and w_type == 0:
            desc = resolver.get_string(int(val))  # type: ignore[arg-type]
    return name, desc


def _capitalize_property(name: str) -> str:
    return name[:1].upper() + name[1:] if name else name


def _default_getter_name(prop_name: str) -> str:
    if prop_name.startswith("is") and len(prop_name) > 2 and not prop_name[2].islower():
        return prop_name
    return f"get{_capitalize_property(prop_name)}"


def _default_setter_name(prop_name: str) -> str:
    if prop_name.startswith("is") and len(prop_name) > 2 and not prop_name[2].islower():
        return f"set{prop_name[2:]}"
    return f"set{_capitalize_property(prop_name)}"


def _record_member_vis(
    exact: dict[tuple[str, str], str],
    by_name: dict[str, set[str]],
    non_public_names: set[str],
    jvm_name: str | None,
    jvm_desc: str | None,
    visibility: str,
) -> None:
    if not jvm_name:
        return
    if jvm_desc:
        exact[(jvm_name, jvm_desc)] = visibility
    by_name.setdefault(jvm_name, set()).add(visibility)
    if visibility not in PUBLIC_KOTLIN_VISIBILITIES:
        non_public_names.add(jvm_name)


def _parse_function_proto(
    buf: bytes,
    start: int,
    end: int,
    resolver: _JvmNameResolver,
    exact_methods: dict[tuple[str, str], str],
    method_names: dict[str, set[str]],
    non_public_names: set[str],
    inline_methods: set[tuple[str, str]],
    inline_names: set[str],
) -> bool:
    flags: int | None = None
    old_flags: int | None = None
    kotlin_name: str | None = None
    jvm_name: str | None = None
    jvm_desc: str | None = None
    for f_num, w_type, val in _iter_proto_fields(buf, start, end):
        if f_num == 9 and w_type == 0:
            flags = int(val)  # type: ignore[arg-type]
        elif f_num == 1 and w_type == 0:
            old_flags = int(val)  # type: ignore[arg-type]
        elif f_num == 2 and w_type == 0:
            kotlin_name = resolver.get_string(int(val))  # type: ignore[arg-type]
        elif f_num == 100 and w_type == 2:
            s_a, s_b = val  # type: ignore[misc]
            jvm_name, jvm_desc = _parse_jvm_signature(buf, s_a, s_b, resolver)
    effective_flags = flags if flags is not None else (old_flags if old_flags is not None else 6)
    vis = _decode_visibility(effective_flags)
    resolved_name = jvm_name or kotlin_name
    _record_member_vis(exact_methods, method_names, non_public_names, resolved_name, jvm_desc, vis)
    if kotlin_name and kotlin_name != resolved_name and vis not in PUBLIC_KOTLIN_VISIBILITIES:
        non_public_names.add(kotlin_name)
    if (effective_flags & KOTLIN_FUNCTION_IS_INLINE_BIT) != 0:
        if resolved_name:
            if jvm_desc:
                inline_methods.add((resolved_name, jvm_desc))
            inline_names.add(resolved_name)
        if kotlin_name:
            inline_names.add(kotlin_name)
    return vis in PUBLIC_KOTLIN_VISIBILITIES


def _parse_constructor_proto(
    buf: bytes,
    start: int,
    end: int,
    resolver: _JvmNameResolver,
    exact_methods: dict[tuple[str, str], str],
    method_names: dict[str, set[str]],
    non_public_names: set[str],
) -> None:
    flags = 6
    jvm_desc: str | None = None
    for f_num, w_type, val in _iter_proto_fields(buf, start, end):
        if f_num == 1 and w_type == 0:
            flags = int(val)  # type: ignore[arg-type]
        elif f_num == 100 and w_type == 2:
            s_a, s_b = val  # type: ignore[misc]
            _, jvm_desc = _parse_jvm_signature(buf, s_a, s_b, resolver)
    vis = _decode_visibility(flags)
    _record_member_vis(exact_methods, method_names, non_public_names, "<init>", jvm_desc, vis)


def _parse_property_proto(
    buf: bytes,
    start: int,
    end: int,
    resolver: _JvmNameResolver,
    exact_methods: dict[tuple[str, str], str],
    method_names: dict[str, set[str]],
    non_public_names: set[str],
    exact_fields: dict[tuple[str, str], str],
    field_names: dict[str, set[str]],
) -> bool:
    flags: int | None = None
    old_flags: int | None = None
    getter_flags: int | None = None
    setter_flags: int | None = None
    prop_name: str | None = None
    field_sig: tuple[str | None, str | None] | None = None
    getter_sig: tuple[str | None, str | None] | None = None
    setter_sig: tuple[str | None, str | None] | None = None
    synth_sig: tuple[str | None, str | None] | None = None
    delegate_sig: tuple[str | None, str | None] | None = None

    for f_num, w_type, val in _iter_proto_fields(buf, start, end):
        if f_num == 11 and w_type == 0:
            flags = int(val)  # type: ignore[arg-type]
        elif f_num == 1 and w_type == 0:
            old_flags = int(val)  # type: ignore[arg-type]
        elif f_num == 2 and w_type == 0:
            prop_name = resolver.get_string(int(val))  # type: ignore[arg-type]
        elif f_num == 7 and w_type == 0:
            getter_flags = int(val)  # type: ignore[arg-type]
        elif f_num == 8 and w_type == 0:
            setter_flags = int(val)  # type: ignore[arg-type]
        elif f_num == 100 and w_type == 2:
            p_start, p_end = val  # type: ignore[misc]
            for pf_num, pw_type, p_val in _iter_proto_fields(buf, p_start, p_end):
                if pw_type != 2:
                    continue
                sa, sb = p_val  # type: ignore[misc]
                if pf_num == 1:
                    field_sig = _parse_jvm_signature(buf, sa, sb, resolver)
                elif pf_num == 2:
                    synth_sig = _parse_jvm_signature(buf, sa, sb, resolver)
                elif pf_num == 3:
                    getter_sig = _parse_jvm_signature(buf, sa, sb, resolver)
                elif pf_num == 4:
                    setter_sig = _parse_jvm_signature(buf, sa, sb, resolver)
                elif pf_num == 5:
                    delegate_sig = _parse_jvm_signature(buf, sa, sb, resolver)

    effective_flags = flags if flags is not None else (old_flags if old_flags is not None else 518)
    prop_vis = _decode_visibility(effective_flags)
    getter_vis = _decode_visibility(getter_flags) if getter_flags is not None else prop_vis
    setter_vis = _decode_visibility(setter_flags) if setter_flags is not None else prop_vis

    if field_sig is not None:
        f_name = field_sig[0] or prop_name
        f_desc = field_sig[1]
        if f_name:
            if f_desc:
                exact_fields[(f_name, f_desc)] = prop_vis
            field_names.setdefault(f_name, set()).add(prop_vis)
    elif prop_name:
        field_names.setdefault(prop_name, set()).add(prop_vis)

    if getter_sig is not None:
        g_name = getter_sig[0] or (_default_getter_name(prop_name) if prop_name else None)
        _record_member_vis(exact_methods, method_names, non_public_names, g_name, getter_sig[1], getter_vis)
    elif prop_name:
        default_g = _default_getter_name(prop_name)
        _record_member_vis(exact_methods, method_names, non_public_names, default_g, None, getter_vis)

    if setter_sig is not None:
        s_name = setter_sig[0] or (_default_setter_name(prop_name) if prop_name else None)
        _record_member_vis(exact_methods, method_names, non_public_names, s_name, setter_sig[1], setter_vis)
    elif prop_name:
        default_s = _default_setter_name(prop_name)
        _record_member_vis(exact_methods, method_names, non_public_names, default_s, None, setter_vis)

    if synth_sig is not None and synth_sig[0]:
        _record_member_vis(exact_methods, method_names, non_public_names, synth_sig[0], synth_sig[1], prop_vis)
    if delegate_sig is not None and delegate_sig[0]:
        _record_member_vis(
            exact_methods, method_names, non_public_names, delegate_sig[0], delegate_sig[1], prop_vis
        )

    return prop_vis in PUBLIC_KOTLIN_VISIBILITIES or getter_vis in PUBLIC_KOTLIN_VISIBILITIES


def decode_kotlin_metadata(
    kind: int,
    metadata_version: tuple[int, ...],
    d1: Sequence[str],
    d2: Sequence[str],
    *,
    extra_string: str | None = None,
    extra_int: int = 0,
) -> KotlinMetadata:
    """Decode @kotlin.Metadata d1/d2 protobuf into class & member visibility tables."""
    if kind == 3:
        return KotlinMetadata(
            kind=kind,
            metadata_version=metadata_version,
            class_visibility=None,
            module_name=None,
            has_public_declarations=False,
            member_visibilities=MappingProxyType({}),
            method_name_visibilities=MappingProxyType({}),
            field_visibilities=MappingProxyType({}),
            field_name_visibilities=MappingProxyType({}),
            non_public_method_names=frozenset(),
            extra_string=extra_string,
            extra_int=extra_int,
        )

    if not d1 or kind not in (1, 2, 5):
        return KotlinMetadata(
            kind=kind,
            metadata_version=metadata_version,
            class_visibility=None,
            module_name=None,
            has_public_declarations=True,
            member_visibilities=MappingProxyType({}),
            method_name_visibilities=MappingProxyType({}),
            field_visibilities=MappingProxyType({}),
            field_name_visibilities=MappingProxyType({}),
            non_public_method_names=frozenset(),
            extra_string=extra_string,
            extra_int=extra_int,
        )

    raw = decode_bit_encoding(d1)
    if not raw:
        return KotlinMetadata(
            kind=kind,
            metadata_version=metadata_version,
            class_visibility=None,
            module_name=None,
            has_public_declarations=True,
            member_visibilities=MappingProxyType({}),
            method_name_visibilities=MappingProxyType({}),
            field_visibilities=MappingProxyType({}),
            field_name_visibilities=MappingProxyType({}),
            non_public_method_names=frozenset(),
            extra_string=extra_string,
            extra_int=extra_int,
        )

    total_len = len(raw)
    st_len, st_start = _read_varint(raw, 0, total_len)
    st_end = st_start + st_len
    if st_end > total_len:
        raise ValueError("Truncated Kotlin StringTableTypes protobuf message")
    resolver = _parse_string_table_types(raw, st_start, st_end, d2)

    exact_methods: dict[tuple[str, str], str] = {}
    method_names: dict[str, set[str]] = {}
    non_public_names: set[str] = set()
    inline_methods: set[tuple[str, str]] = set()
    inline_names: set[str] = set()
    exact_fields: dict[tuple[str, str], str] = {}
    field_names: dict[str, set[str]] = {}
    module_name: str | None = None
    class_visibility: str | None = None
    has_public = False

    if kind == 1:
        class_flags = 6
        for f_num, w_type, val in _iter_proto_fields(raw, st_end, total_len):
            if f_num == 1 and w_type == 0:
                class_flags = int(val)  # type: ignore[arg-type]
            elif f_num == 8 and w_type == 2:
                sa, sb = val  # type: ignore[misc]
                _parse_constructor_proto(raw, sa, sb, resolver, exact_methods, method_names, non_public_names)
            elif f_num == 9 and w_type == 2:
                sa, sb = val  # type: ignore[misc]
                _parse_function_proto(
                    raw,
                    sa,
                    sb,
                    resolver,
                    exact_methods,
                    method_names,
                    non_public_names,
                    inline_methods,
                    inline_names,
                )
            elif f_num == 10 and w_type == 2:
                sa, sb = val  # type: ignore[misc]
                _parse_property_proto(
                    raw,
                    sa,
                    sb,
                    resolver,
                    exact_methods,
                    method_names,
                    non_public_names,
                    exact_fields,
                    field_names,
                )
            elif f_num == 101 and w_type == 0:
                module_name = resolver.get_string(int(val))  # type: ignore[arg-type]
        class_visibility = _decode_visibility(class_flags)
        has_public = class_visibility in PUBLIC_KOTLIN_VISIBILITIES
    else:
        # kind == 2 (file facade) or kind == 5 (multi-file class part): ProtoBuf.Package
        saw_decl = False
        for f_num, w_type, val in _iter_proto_fields(raw, st_end, total_len):
            if f_num == 3 and w_type == 2:
                saw_decl = True
                sa, sb = val  # type: ignore[misc]
                if _parse_function_proto(
                    raw,
                    sa,
                    sb,
                    resolver,
                    exact_methods,
                    method_names,
                    non_public_names,
                    inline_methods,
                    inline_names,
                ):
                    has_public = True
            elif f_num == 4 and w_type == 2:
                saw_decl = True
                sa, sb = val  # type: ignore[misc]
                if _parse_property_proto(
                    raw,
                    sa,
                    sb,
                    resolver,
                    exact_methods,
                    method_names,
                    non_public_names,
                    exact_fields,
                    field_names,
                ):
                    has_public = True
            elif f_num == 101 and w_type == 0:
                module_name = resolver.get_string(int(val))  # type: ignore[arg-type]
        if not saw_decl:
            has_public = False

    return KotlinMetadata(
        kind=kind,
        metadata_version=metadata_version,
        class_visibility=class_visibility,
        module_name=module_name,
        has_public_declarations=has_public,
        member_visibilities=MappingProxyType(exact_methods),
        method_name_visibilities=MappingProxyType({k: frozenset(v) for k, v in method_names.items()}),
        field_visibilities=MappingProxyType(exact_fields),
        field_name_visibilities=MappingProxyType({k: frozenset(v) for k, v in field_names.items()}),
        non_public_method_names=frozenset(non_public_names),
        extra_string=extra_string,
        extra_int=extra_int,
        inline_methods=frozenset(inline_methods),
        inline_method_names=frozenset(inline_names),
    )


def _cp_utf8(cp: list[tuple[object, ...] | None], index: int, label: str = "<class>") -> str:
    if not (0 < index < len(cp)):
        raise ValueError(f"{label} constant pool index {index} out of bounds")
    entry = cp[index]
    if entry is None or entry[0] != "Utf8":
        raise ValueError(f"{label} expected CONSTANT_Utf8 at constant pool index {index}")
    return str(entry[1])


def _cp_class_name(cp: list[tuple[object, ...] | None], index: int, label: str = "<class>") -> str:
    if not (0 < index < len(cp)):
        raise ValueError(f"{label} constant pool index {index} out of bounds")
    entry = cp[index]
    if entry is None or entry[0] != 7:
        raise ValueError(f"{label} expected CONSTANT_Class at constant pool index {index}")
    return _cp_utf8(cp, int(entry[1]), label)  # type: ignore[arg-type]


def _cp_int(cp: list[tuple[object, ...] | None], index: int, label: str = "<class>") -> int:
    if not (0 < index < len(cp)):
        raise ValueError(f"{label} constant pool index {index} out of bounds")
    entry = cp[index]
    if entry is None or entry[0] != 3:
        raise ValueError(f"{label} expected CONSTANT_Integer at constant pool index {index}")
    return int(entry[1])  # type: ignore[arg-type]


def _parse_constant_pool(data: bytes, label: str) -> tuple[list[tuple[object, ...] | None], int]:
    if len(data) < 10:
        raise ValueError(f"{label} is truncated ({len(data)} bytes)")
    magic, _, _, cp_count = struct.unpack_from(">IHHH", data, 0)
    if magic != 0xCAFEBABE:
        raise ValueError(f"Invalid Java classfile header in {label} (magic 0x{magic:08x})")
    if cp_count < 1:
        raise ValueError(f"{label} invalid constant pool count {cp_count}")

    pos = 10
    cp: list[tuple[object, ...] | None] = [None] * cp_count
    index = 1
    try:
        while index < cp_count:
            tag = data[pos]
            pos += 1
            if tag == 1:  # CONSTANT_Utf8
                (length,) = struct.unpack_from(">H", data, pos)
                pos += 2
                end = pos + length
                if end > len(data):
                    raise ValueError(f"{label} truncated CONSTANT_Utf8 at cp[{index}]")
                cp[index] = ("Utf8", _decode_mutf8(data[pos:end]))
                pos = end
            elif tag == 3:  # Integer
                (value,) = struct.unpack_from(">i", data, pos)
                cp[index] = (3, value)
                pos += 4
            elif tag == 4:  # Float
                (value,) = struct.unpack_from(">f", data, pos)
                (bits,) = struct.unpack_from(">I", data, pos)
                cp[index] = (4, value, bits)
                pos += 4
            elif tag == 5:  # Long
                (value,) = struct.unpack_from(">q", data, pos)
                cp[index] = (5, value)
                pos += 8
                if index + 1 >= cp_count:
                    raise ValueError(f"{label} two-slot constant extends past cp_count at cp[{index}]")
                index += 1
            elif tag == 6:  # Double
                (value,) = struct.unpack_from(">d", data, pos)
                (bits,) = struct.unpack_from(">Q", data, pos)
                cp[index] = (6, value, bits)
                pos += 8
                if index + 1 >= cp_count:
                    raise ValueError(f"{label} two-slot constant extends past cp_count at cp[{index}]")
                index += 1
            elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
                (ref,) = struct.unpack_from(">H", data, pos)
                cp[index] = (tag, ref)
                pos += 2
            elif tag in (9, 10, 11, 12, 17, 18):  # Fieldref, Methodref, InterfaceMethodref, NameAndType, Dynamic
                ref1, ref2 = struct.unpack_from(">HH", data, pos)
                cp[index] = (tag, ref1, ref2)
                pos += 4
            elif tag == 15:  # MethodHandle
                if pos + 3 > len(data):
                    raise ValueError(f"{label} constant pool extends past EOF at cp[{index}]")
                ref_kind, ref_index = struct.unpack_from(">BH", data, pos)
                cp[index] = (15, ref_kind, ref_index)
                pos += 3
            else:
                raise ValueError(f"Unsupported constant pool tag {tag} in {label} at cp[{index}]")
            if pos > len(data):
                raise ValueError(f"{label} constant pool extends past EOF at cp[{index}]")
            index += 1
    except (IndexError, struct.error) as error:
        raise ValueError(f"{label} truncated or malformed Java bytecode") from error
    return cp, pos


def _format_constant_value(cp: list[tuple[object, ...] | None], index: int, descriptor: str, label: str) -> str:
    if not (0 < index < len(cp)) or cp[index] is None:
        raise ValueError(f"{label} invalid ConstantValue index {index}")
    entry = cp[index]
    assert entry is not None
    tag = entry[0]
    if tag == 3:
        value = int(entry[1])  # type: ignore[arg-type]
        if descriptor == "Z":
            return "true" if value != 0 else "false"
        if descriptor == "C":
            return json.dumps(chr(value & 0xFFFF), ensure_ascii=True)
        return str(value)
    if tag == 5:
        return f"{entry[1]}L"
    if tag == 4:
        fval = float(entry[1])  # type: ignore[arg-type]
        bits = int(entry[2])  # type: ignore[arg-type]
        if math.isnan(fval):
            return "Float.NaN"
        if math.isinf(fval):
            return "Float.POSITIVE_INFINITY" if fval > 0 else "Float.NEGATIVE_INFINITY"
        if bits == 0x80000000:
            return "-0.0f"
        return f"{fval!r}f"
    if tag == 6:
        dval = float(entry[1])  # type: ignore[arg-type]
        bits = int(entry[2])  # type: ignore[arg-type]
        if math.isnan(dval):
            return "Double.NaN"
        if math.isinf(dval):
            return "Double.POSITIVE_INFINITY" if dval > 0 else "Double.NEGATIVE_INFINITY"
        if bits == 0x8000000000000000:
            return "-0.0"
        return repr(dval)
    if tag == 8:
        return json.dumps(_cp_utf8(cp, int(entry[1]), label), ensure_ascii=True)  # type: ignore[arg-type]
    raise ValueError(f"{label} unsupported ConstantValue constant pool tag {tag}")


def _read_element_value(
    data: bytes, pos: int, cp: list[tuple[object, ...] | None], label: str, *, extract: bool
) -> tuple[object, int]:
    tag = chr(data[pos])
    pos += 1
    if tag in ("B", "C", "D", "F", "I", "J", "S", "Z", "s", "c"):
        (const_idx,) = struct.unpack_from(">H", data, pos)
        pos += 2
        if not extract:
            return None, pos
        if tag == "s":
            return _cp_utf8(cp, const_idx, label), pos
        if tag == "I":
            return _cp_int(cp, const_idx, label), pos
        return const_idx, pos
    if tag == "e":
        return None, pos + 4
    if tag == "@":
        _, _, pos = _read_annotation(data, pos, cp, label, extract_descriptor=None)
        return None, pos
    if tag == "[":
        (count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        if not extract:
            for _ in range(count):
                _, pos = _read_element_value(data, pos, cp, label, extract=False)
            return None, pos
        items = []
        for _ in range(count):
            val, pos = _read_element_value(data, pos, cp, label, extract=True)
            items.append(val)
        return tuple(items), pos
    raise ValueError(f"{label} unsupported annotation element_value tag {tag!r}")


def _read_annotation(
    data: bytes,
    pos: int,
    cp: list[tuple[object, ...] | None],
    label: str,
    *,
    extract_descriptor: str | None,
) -> tuple[str, dict[str, object] | None, int]:
    type_index, num_pairs = struct.unpack_from(">HH", data, pos)
    pos += 4
    descriptor = _cp_utf8(cp, type_index, label)
    want = extract_descriptor is not None and descriptor == extract_descriptor
    values: dict[str, object] | None = {} if want else None
    for _ in range(num_pairs):
        (elem_name_idx,) = struct.unpack_from(">H", data, pos)
        pos += 2
        elem_val, pos = _read_element_value(data, pos, cp, label, extract=want)
        if values is not None:
            values[_cp_utf8(cp, elem_name_idx, label)] = elem_val
    return descriptor, values, pos


def _parse_kotlin_metadata_from_rva(
    data: bytes, start: int, length: int, cp: list[tuple[object, ...] | None], label: str
) -> KotlinMetadata | None:
    (num_annotations,) = struct.unpack_from(">H", data, start)
    pos = start + 2
    end = start + length
    metadata: KotlinMetadata | None = None
    for _ in range(num_annotations):
        desc, values, pos = _read_annotation(
            data, pos, cp, label, extract_descriptor=KOTLIN_METADATA_DESCRIPTOR
        )
        if desc == KOTLIN_METADATA_DESCRIPTOR and values is not None:
            kind = int(values.get("k", 1))  # type: ignore[arg-type]
            raw_mv = values.get("mv", ())
            mv = tuple(int(v) for v in raw_mv) if isinstance(raw_mv, tuple) else ()
            raw_d1 = values.get("d1", ())
            d1 = tuple(str(v) for v in raw_d1) if isinstance(raw_d1, tuple) else ()
            raw_d2 = values.get("d2", ())
            d2 = tuple(str(v) for v in raw_d2) if isinstance(raw_d2, tuple) else ()
            xs = str(values["xs"]) if "xs" in values else None
            xi = int(values.get("xi", 0))  # type: ignore[arg-type]
            metadata = decode_kotlin_metadata(kind, mv, d1, d2, extra_string=xs, extra_int=xi)
    if pos > end:
        raise ValueError(f"{label} truncated RuntimeVisibleAnnotations attribute")
    return metadata


def _resolve_methodref(cp: list[tuple[object, ...] | None], index: int, label: str) -> str:
    if not (0 < index < len(cp)) or cp[index] is None or cp[index][0] not in (10, 11):
        raise ValueError(f"{label} invalid invokestatic reference #{index}")
    owner, name, desc = resolve_methodref_tuple(cp, index, label)
    return f"{owner}.{name}:{desc}"


def _scan_code_invokestatic(
    code: bytes, cp: list[tuple[object, ...] | None], calls: set[str], label: str
) -> None:
    payload = struct.pack(">HHI", 0, 0, len(code)) + code
    invokestatic_calls, *_ = scan_code_refs(payload, 0, len(payload), cp, label)
    calls.update(invokestatic_calls)


def parse_classfile(
    data: bytes,
    label: str = "<class>",
    *,
    parse_code: bool = False,
    parse_annotations: bool = False,
) -> ParsedClass:
    """Parse JVM classfile bytes into full structural + Kotlin @Metadata representation."""
    cp, pos = _parse_constant_pool(data, label)
    try:
        access_flags, this_idx, super_idx, iface_count = struct.unpack_from(">HHHH", data, pos)
        pos += 8
        internal_name = _cp_class_name(cp, this_idx, label)
        super_name = _cp_class_name(cp, super_idx, label) if super_idx else None
        interfaces: list[str] = []
        for _ in range(iface_count):
            (iface_idx,) = struct.unpack_from(">H", data, pos)
            pos += 2
            interfaces.append(_cp_class_name(cp, iface_idx, label))

        (field_count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        fields_out: list[ParsedField] = []
        for _ in range(field_count):
            f_flags, name_idx, desc_idx, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            f_name = _cp_utf8(cp, name_idx, label)
            f_desc = _cp_utf8(cp, desc_idx, label)
            f_sig: str | None = None
            f_const: str | None = None
            f_anns: list[AnnotationEntry] = []
            for _ in range(attr_count):
                attr_name_idx, attr_len = struct.unpack_from(">HI", data, pos)
                pos += 6
                if pos + attr_len > len(data):
                    raise ValueError(f"{label} field attribute extends past EOF")
                attr_name = _cp_utf8(cp, attr_name_idx, label)
                if attr_name == "Signature":
                    (sig_idx,) = struct.unpack_from(">H", data, pos)
                    f_sig = _cp_utf8(cp, sig_idx, label)
                elif attr_name == "ConstantValue":
                    (const_idx,) = struct.unpack_from(">H", data, pos)
                    f_const = _format_constant_value(cp, const_idx, f_desc, label)
                elif parse_annotations and attr_name in (
                    "RuntimeVisibleAnnotations",
                    "RuntimeInvisibleAnnotations",
                ):
                    f_anns.extend(parse_annotations_attribute(data, pos, attr_len, cp, label))
                pos += attr_len
            fields_out.append(
                ParsedField(
                    access_flags=f_flags,
                    name=f_name,
                    descriptor=f_desc,
                    signature=f_sig,
                    constant_value=f_const,
                    annotations=tuple(f_anns),
                )
            )

        (method_count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        raw_methods: list[
            tuple[
                int,
                str,
                str,
                str | None,
                tuple[str, ...],
                set[str],
                set[tuple[str, str, str]],
                set[tuple[str, str, str]],
                set[tuple[str, str, str]],
                set[str],
                set[int],
                tuple[AnnotationEntry, ...],
            ]
        ] = []
        for _ in range(method_count):
            m_flags, name_idx, desc_idx, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            m_name = _cp_utf8(cp, name_idx, label)
            m_desc = _cp_utf8(cp, desc_idx, label)
            m_sig: str | None = None
            m_exceptions: list[str] = []
            m_calls: set[str] = set()
            m_method_refs: set[tuple[str, str, str]] = set()
            m_field_reads: set[tuple[str, str, str]] = set()
            m_field_writes: set[tuple[str, str, str]] = set()
            m_class_refs: set[str] = set()
            m_pending_bsm: set[int] = set()
            m_anns: list[AnnotationEntry] = []
            for _ in range(attr_count):
                attr_name_idx, attr_len = struct.unpack_from(">HI", data, pos)
                pos += 6
                attr_end = pos + attr_len
                if attr_end > len(data):
                    raise ValueError(f"{label} method attribute extends past EOF")
                attr_name = _cp_utf8(cp, attr_name_idx, label)
                if attr_name == "Signature":
                    (sig_idx,) = struct.unpack_from(">H", data, pos)
                    m_sig = _cp_utf8(cp, sig_idx, label)
                elif attr_name == "Exceptions":
                    (ex_count,) = struct.unpack_from(">H", data, pos)
                    cursor = pos + 2
                    for _ in range(ex_count):
                        (ex_idx,) = struct.unpack_from(">H", data, cursor)
                        cursor += 2
                        m_exceptions.append(_cp_class_name(cp, ex_idx, label))
                elif parse_code and attr_name == "Code":
                    calls, mrefs, freads, fwrites, crefs, pbsm = scan_code_refs(
                        data, pos, attr_end, cp, label
                    )
                    m_calls.update(calls)
                    m_method_refs.update(mrefs)
                    m_field_reads.update(freads)
                    m_field_writes.update(fwrites)
                    m_class_refs.update(crefs)
                    m_pending_bsm.update(pbsm)
                elif parse_annotations and attr_name in (
                    "RuntimeVisibleAnnotations",
                    "RuntimeInvisibleAnnotations",
                ):
                    m_anns.extend(parse_annotations_attribute(data, pos, attr_len, cp, label))
                pos = attr_end
            raw_methods.append(
                (
                    m_flags,
                    m_name,
                    m_desc,
                    m_sig,
                    tuple(sorted(m_exceptions)),
                    m_calls,
                    m_method_refs,
                    m_field_reads,
                    m_field_writes,
                    m_class_refs,
                    m_pending_bsm,
                    tuple(m_anns),
                )
            )

        (class_attr_count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        class_sig: str | None = None
        kotlin_metadata: KotlinMetadata | None = None
        inner_classes: list[InnerClassEntry] = []
        bootstrap_methods: tuple[tuple[int, tuple[int, ...]], ...] = ()
        class_anns: list[AnnotationEntry] = []
        for _ in range(class_attr_count):
            attr_name_idx, attr_len = struct.unpack_from(">HI", data, pos)
            pos += 6
            if pos + attr_len > len(data):
                raise ValueError(f"{label} class attribute extends past EOF")
            attr_name = _cp_utf8(cp, attr_name_idx, label)
            if attr_name == "Signature":
                (sig_idx,) = struct.unpack_from(">H", data, pos)
                class_sig = _cp_utf8(cp, sig_idx, label)
            elif attr_name == "RuntimeVisibleAnnotations":
                parsed_meta = _parse_kotlin_metadata_from_rva(data, pos, attr_len, cp, label)
                if parsed_meta is not None:
                    kotlin_metadata = parsed_meta
                if parse_annotations:
                    class_anns.extend(parse_annotations_attribute(data, pos, attr_len, cp, label))
            elif parse_annotations and attr_name == "RuntimeInvisibleAnnotations":
                class_anns.extend(parse_annotations_attribute(data, pos, attr_len, cp, label))
            elif parse_code and attr_name == "BootstrapMethods":
                bootstrap_methods = parse_bootstrap_methods(data, pos, attr_len, label)
            elif attr_name == "InnerClasses":
                (num,) = struct.unpack_from(">H", data, pos)
                cursor = pos + 2
                for _ in range(num):
                    inner_idx, outer_idx, inner_name_idx, inner_flags = struct.unpack_from(">HHHH", data, cursor)
                    cursor += 8
                    inner_cls = _cp_class_name(cp, inner_idx, label) if inner_idx else None
                    outer_cls = _cp_class_name(cp, outer_idx, label) if outer_idx else None
                    inner_name = _cp_utf8(cp, inner_name_idx, label) if inner_name_idx else None
                    inner_classes.append(
                        InnerClassEntry(
                            inner_class=inner_cls,
                            outer_class=outer_cls,
                            inner_name=inner_name,
                            access_flags=inner_flags,
                        )
                    )
            pos += attr_len

        methods_out: list[ParsedMethod] = []
        for (
            m_flags,
            m_name,
            m_desc,
            m_sig,
            m_exceptions,
            m_calls,
            m_method_refs,
            m_field_reads,
            m_field_writes,
            m_class_refs,
            m_pending_bsm,
            m_anns,
        ) in raw_methods:
            if parse_code and m_pending_bsm:
                seen_bsm: set[int] = set()
                for bsm_idx in m_pending_bsm:
                    resolve_bootstrap_method(
                        bsm_idx,
                        bootstrap_methods,
                        cp,
                        m_method_refs,
                        m_field_reads,
                        m_field_writes,
                        m_class_refs,
                        label,
                        seen_bsm,
                    )
            refs = (
                BytecodeRefs(
                    method_refs=frozenset(m_method_refs),
                    field_reads=frozenset(m_field_reads),
                    field_writes=frozenset(m_field_writes),
                    class_refs=frozenset(m_class_refs),
                )
                if parse_code
                else EMPTY_BYTECODE_REFS
            )
            methods_out.append(
                ParsedMethod(
                    access_flags=m_flags,
                    name=m_name,
                    descriptor=m_desc,
                    signature=m_sig,
                    exceptions=m_exceptions,
                    invokestatic_calls=frozenset(m_calls),
                    bytecode_refs=refs,
                    annotations=m_anns,
                )
            )
    except (IndexError, struct.error) as error:
        raise ValueError(f"{label} truncated or malformed Java bytecode") from error

    return ParsedClass(
        internal_name=internal_name,
        access_flags=access_flags,
        super_name=super_name,
        interfaces=tuple(sorted(interfaces)),
        signature=class_sig,
        kotlin_metadata=kotlin_metadata,
        inner_classes=tuple(inner_classes),
        fields=tuple(fields_out),
        methods=tuple(methods_out),
        annotations=tuple(class_anns),
    )


def parse_classfile_header(data: bytes, label: str = "<class>") -> tuple[str, int]:
    """Fast header-only extraction of (internal_name, access_flags)."""
    cp, pos = _parse_constant_pool(data, label)
    try:
        access_flags, this_idx = struct.unpack_from(">HH", data, pos)
    except struct.error as error:
        raise ValueError(f"{label} truncated classfile header") from error
    return _cp_class_name(cp, this_idx, label), access_flags


def parse_class_structure(
    data: bytes, label: str = "<class>"
) -> tuple[str, int, list[tuple[str | None, str | None, str | None, int]]]:
    """Extract (internal_name, access_flags, inner_classes) tuple list."""
    parsed = parse_classfile(data, label)
    inners = [
        (entry.inner_class, entry.outer_class, entry.inner_name, entry.access_flags)
        for entry in parsed.inner_classes
    ]
    return parsed.internal_name, parsed.access_flags, inners


def parse_class_methods(
    data: bytes, label: str = "<class>"
) -> tuple[str, frozenset[tuple[str, str]]]:
    """Extract (internal_name, frozenset[(method_name, descriptor)]) from classfile bytes."""
    parsed = parse_classfile(data, label)
    return parsed.internal_name, frozenset((m.name, m.descriptor) for m in parsed.methods)


def extract_invokestatic_calls(data: bytes, label: str = "<class>") -> set[str]:
    """Return every 'owner/Class.method:descriptor' invoked via invokestatic in classfile."""
    parsed = parse_classfile(data, label, parse_code=True)
    calls: set[str] = set()
    for method in parsed.methods:
        calls.update(method.invokestatic_calls)
    return calls


def is_generated_android_class(internal_name: str) -> bool:
    return (
        internal_name == "R"
        or internal_name.endswith("/R")
        or "/R$" in internal_name
        or internal_name.startswith("R$")
        or internal_name == "BuildConfig"
        or internal_name.endswith("/BuildConfig")
    )


def _is_anonymous_or_special(internal_name: str) -> bool:
    simple = internal_name.rsplit("/", 1)[-1]
    if simple in ("package-info", "module-info"):
        return True
    return any(part.isdigit() for part in simple.split("$")[1:])


def extract_public_classes_from_jar_bytes(jar_bytes: bytes, label: str = "classes.jar") -> set[str]:
    """Extract public non-synthetic class internal names respecting Kotlin @Metadata visibility."""
    parsed_by_name: dict[str, ParsedClass] = {}
    try:
        with ZipFile(io.BytesIO(jar_bytes)) as jar:
            for entry in jar.namelist():
                if not entry.endswith(".class"):
                    continue
                base = posixpath.basename(entry)
                if base in ("package-info.class", "module-info.class"):
                    continue
                cls = parse_classfile(jar.read(entry), f"{label}!{entry}")
                parsed_by_name[cls.internal_name] = cls
    except BadZipFile as error:
        raise ValueError(f"{label} is not a valid zip archive") from error

    cache: dict[str, bool] = {}

    def is_public(name: str, trail: frozenset[str] = frozenset()) -> bool:
        if name in cache:
            return cache[name]
        if name in trail or name not in parsed_by_name:
            return False
        cls = parsed_by_name[name]
        if (
            is_generated_android_class(name)
            or _is_anonymous_or_special(name)
            or (cls.access_flags & (ACC_SYNTHETIC | ACC_MODULE)) != 0
        ):
            cache[name] = False
            return False
        if cls.kotlin_metadata is not None and not cls.kotlin_metadata.is_class_public_api():
            cache[name] = False
            return False
        inner = cls.self_inner_entry
        if inner is not None:
            outer_cls, inner_name, inner_flags = inner
            if not outer_cls or not inner_name or (inner_flags & ACC_SYNTHETIC) != 0:
                cache[name] = False
                return False
            if (inner_flags & ACC_PUBLIC) == 0:
                cache[name] = False
                return False
            ok = is_public(outer_cls, trail | {name})
            cache[name] = ok
            return ok
        ok = (cls.access_flags & ACC_PUBLIC) != 0
        cache[name] = ok
        return ok

    return {name for name in parsed_by_name if is_public(name)}
