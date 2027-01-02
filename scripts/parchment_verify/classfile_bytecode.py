# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""JVM Code-attribute bytecode reference, BootstrapMethods, and annotation parsers."""

from __future__ import annotations

from dataclasses import dataclass
import struct

_FIXED_OPCODE_LENGTHS: dict[int, int] = {
    **{
        op: 1
        for r in (
            range(0x00, 0x10),
            range(0x1A, 0x36),
            range(0x3B, 0x84),
            range(0x85, 0x99),
            range(0xAC, 0xB2),
        )
        for op in r
    },
    **{op: 1 for op in (0xBE, 0xBF, 0xC2, 0xC3)},
    **{op: 2 for op in (0x10, 0x12, *range(0x15, 0x1A), *range(0x36, 0x3B), 0xA9, 0xBC)},
    **{
        op: 3
        for op in (
            0x11,
            0x13,
            0x14,
            0x84,
            *range(0x99, 0xA9),
            *range(0xB2, 0xB9),
            0xBB,
            0xBD,
            0xC0,
            0xC1,
            0xC6,
            0xC7,
        )
    },
    0xC5: 4,
    **{op: 5 for op in (0xB9, 0xBA, 0xC8, 0xC9)},
}
_WIDE_SUB_OPCODES = frozenset((*range(0x15, 0x1A), *range(0x36, 0x3B), 0xA9))


@dataclass(frozen=True)
class AnnotationEntry:
    """JVM annotation descriptor with extracted enum values and class references."""

    descriptor: str
    enum_values: tuple[tuple[str, str], ...] = ()
    class_refs: tuple[str, ...] = ()


@dataclass(frozen=True)
class BytecodeRefs:
    """Member and class references extracted from a method's Code attribute."""

    method_refs: frozenset[tuple[str, str, str]] = frozenset()
    field_reads: frozenset[tuple[str, str, str]] = frozenset()
    field_writes: frozenset[tuple[str, str, str]] = frozenset()
    class_refs: frozenset[str] = frozenset()

    @property
    def field_refs(self) -> frozenset[tuple[str, str, str]]:
        return self.field_reads | self.field_writes


EMPTY_BYTECODE_REFS = BytecodeRefs()


def _cp_utf8(cp: list[tuple[object, ...] | None], index: int, label: str) -> str:
    if not (0 < index < len(cp)):
        raise ValueError(f"{label} constant pool index {index} out of bounds")
    entry = cp[index]
    if entry is None or entry[0] != "Utf8":
        raise ValueError(f"{label} expected CONSTANT_Utf8 at constant pool index {index}")
    return str(entry[1])


def _cp_class_name(cp: list[tuple[object, ...] | None], index: int, label: str) -> str:
    if not (0 < index < len(cp)):
        raise ValueError(f"{label} constant pool index {index} out of bounds")
    entry = cp[index]
    if entry is None or entry[0] != 7:
        raise ValueError(f"{label} expected CONSTANT_Class at constant pool index {index}")
    return _cp_utf8(cp, int(entry[1]), label)  # type: ignore[arg-type]


def unwrap_class_name(raw_name: str) -> str | None:
    """Convert CONSTANT_Class name (possibly array descriptor '[Lfoo/Bar;') to internal class name."""
    if not raw_name:
        return None
    if raw_name.startswith("["):
        elem = raw_name.lstrip("[")
        if elem.startswith("L") and elem.endswith(";"):
            return elem[1:-1]
        return None
    return raw_name


def extract_descriptor_class_names(descriptor: str) -> frozenset[str]:
    """Extract every internal class name referenced by 'L...;' inside a JVM descriptor."""
    names: set[str] = set()
    pos = 0
    length = len(descriptor)
    while pos < length:
        if descriptor[pos] == "L":
            semi = descriptor.find(";", pos + 1)
            if semi < 0:
                break
            names.add(descriptor[pos + 1 : semi])
            pos = semi + 1
        else:
            pos += 1
    return frozenset(names)


def _add_unwrapped(class_refs: set[str], raw_name: str) -> None:
    unwrapped = unwrap_class_name(raw_name)
    if unwrapped:
        class_refs.add(unwrapped)


def _read_element_value_summary(
    data: bytes,
    pos: int,
    cp: list[tuple[object, ...] | None],
    label: str,
    enums_out: list[tuple[str, str]],
    classes_out: list[str],
) -> int:
    tag = chr(data[pos])
    pos += 1
    if tag in ("B", "C", "D", "F", "I", "J", "S", "Z", "s"):
        return pos + 2
    if tag == "c":
        (const_idx,) = struct.unpack_from(">H", data, pos)
        desc = _cp_utf8(cp, const_idx, label)
        classes_out.extend(sorted(extract_descriptor_class_names(desc)))
        return pos + 2
    if tag == "e":
        type_idx, const_idx = struct.unpack_from(">HH", data, pos)
        enums_out.append((_cp_utf8(cp, type_idx, label), _cp_utf8(cp, const_idx, label)))
        return pos + 4
    if tag == "@":
        _, pos = _read_annotation_entry(data, pos, cp, label)
        return pos
    if tag == "[":
        (count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        for _ in range(count):
            pos = _read_element_value_summary(data, pos, cp, label, enums_out, classes_out)
        return pos
    raise ValueError(f"{label} unsupported annotation element_value tag {tag!r}")


def _read_annotation_entry(
    data: bytes,
    pos: int,
    cp: list[tuple[object, ...] | None],
    label: str,
) -> tuple[AnnotationEntry, int]:
    type_index, num_pairs = struct.unpack_from(">HH", data, pos)
    pos += 4
    descriptor = _cp_utf8(cp, type_index, label)
    enums_out: list[tuple[str, str]] = []
    classes_out: list[str] = []
    for _ in range(num_pairs):
        pos += 2  # element_name_index
        pos = _read_element_value_summary(data, pos, cp, label, enums_out, classes_out)
    return (
        AnnotationEntry(
            descriptor=descriptor,
            enum_values=tuple(enums_out),
            class_refs=tuple(classes_out),
        ),
        pos,
    )


def parse_annotations_attribute(
    data: bytes,
    start: int,
    length: int,
    cp: list[tuple[object, ...] | None],
    label: str,
) -> tuple[AnnotationEntry, ...]:
    (num_annotations,) = struct.unpack_from(">H", data, start)
    pos = start + 2
    end = start + length
    entries: list[AnnotationEntry] = []
    for _ in range(num_annotations):
        entry, pos = _read_annotation_entry(data, pos, cp, label)
        entries.append(entry)
    if pos > end:
        raise ValueError(f"{label} truncated annotations attribute")
    return tuple(entries)


def _resolve_memberref(
    cp: list[tuple[object, ...] | None],
    index: int,
    expected_tags: tuple[int, ...],
    kind_label: str,
    label: str,
) -> tuple[str, str, str]:
    entry = cp[index] if 0 < index < len(cp) else None
    if entry is None or entry[0] not in expected_tags:
        raise ValueError(f"{label} invalid {kind_label} constant pool reference #{index}")
    owner = _cp_class_name(cp, int(entry[1]), label)  # type: ignore[arg-type]
    nat_idx = int(entry[2])  # type: ignore[arg-type]
    nat = cp[nat_idx] if 0 < nat_idx < len(cp) else None
    if nat is None or nat[0] != 12:
        raise ValueError(f"{label} malformed {kind_label} NameAndType reference #{index}")
    name = _cp_utf8(cp, int(nat[1]), label)  # type: ignore[arg-type]
    desc = _cp_utf8(cp, int(nat[2]), label)  # type: ignore[arg-type]
    return owner, name, desc


def resolve_fieldref(cp: list[tuple[object, ...] | None], index: int, label: str) -> tuple[str, str, str]:
    return _resolve_memberref(cp, index, (9,), "Fieldref", label)


def resolve_methodref_tuple(cp: list[tuple[object, ...] | None], index: int, label: str) -> tuple[str, str, str]:
    return _resolve_memberref(cp, index, (10, 11), "method", label)


def resolve_method_handle(
    cp: list[tuple[object, ...] | None],
    index: int,
    method_refs: set[tuple[str, str, str]],
    field_reads: set[tuple[str, str, str]],
    field_writes: set[tuple[str, str, str]],
    class_refs: set[str],
    label: str,
) -> None:
    entry = cp[index] if 0 < index < len(cp) else None
    if entry is None or entry[0] != 15:
        raise ValueError(f"{label} invalid MethodHandle constant pool reference #{index}")
    ref_kind = int(entry[1])  # type: ignore[arg-type]
    ref_index = int(entry[2])  # type: ignore[arg-type]
    if ref_kind in (1, 2):  # REF_getField, REF_getStatic
        owner, name, desc = resolve_fieldref(cp, ref_index, label)
        field_reads.add((owner, name, desc))
    elif ref_kind in (3, 4):  # REF_putField, REF_putStatic
        owner, name, desc = resolve_fieldref(cp, ref_index, label)
        field_writes.add((owner, name, desc))
    elif ref_kind in (5, 6, 7, 8, 9):
        owner, name, desc = resolve_methodref_tuple(cp, ref_index, label)
        method_refs.add((owner, name, desc))
    else:
        raise ValueError(f"{label} unsupported MethodHandle reference_kind {ref_kind}")
    _add_unwrapped(class_refs, owner)


def parse_bootstrap_methods(
    data: bytes,
    start: int,
    length: int,
    label: str,
) -> tuple[tuple[int, tuple[int, ...]], ...]:
    (count,) = struct.unpack_from(">H", data, start)
    pos = start + 2
    end = start + length
    methods: list[tuple[int, tuple[int, ...]]] = []
    for _ in range(count):
        bsm_ref, num_args = struct.unpack_from(">HH", data, pos)
        pos += 4
        args = struct.unpack_from(f">{num_args}H", data, pos)
        pos += 2 * num_args
        methods.append((bsm_ref, args))
    if pos > end:
        raise ValueError(f"{label} truncated BootstrapMethods attribute")
    return tuple(methods)


def _add_nat_descriptor_classes(
    cp: list[tuple[object, ...] | None],
    nat_idx: int,
    class_refs: set[str],
    label: str,
) -> None:
    nat = cp[nat_idx] if 0 < nat_idx < len(cp) else None
    if nat is not None and nat[0] == 12:
        class_refs.update(extract_descriptor_class_names(_cp_utf8(cp, int(nat[2]), label)))  # type: ignore[arg-type]


def resolve_bootstrap_method(
    bsm_index: int,
    bootstrap_methods: tuple[tuple[int, tuple[int, ...]], ...],
    cp: list[tuple[object, ...] | None],
    method_refs: set[tuple[str, str, str]],
    field_reads: set[tuple[str, str, str]],
    field_writes: set[tuple[str, str, str]],
    class_refs: set[str],
    label: str,
    seen: set[int],
) -> None:
    if bsm_index in seen:
        return
    if not (0 <= bsm_index < len(bootstrap_methods)):
        raise ValueError(f"{label} BootstrapMethods index {bsm_index} out of bounds")
    seen.add(bsm_index)
    bsm_ref, bsm_args = bootstrap_methods[bsm_index]
    resolve_method_handle(cp, bsm_ref, method_refs, field_reads, field_writes, class_refs, label)
    for arg_idx in bsm_args:
        arg = cp[arg_idx] if 0 < arg_idx < len(cp) else None
        if arg is None:
            continue
        tag = arg[0]
        if tag == 15:
            resolve_method_handle(cp, arg_idx, method_refs, field_reads, field_writes, class_refs, label)
        elif tag == 7:
            _add_unwrapped(class_refs, _cp_class_name(cp, arg_idx, label))
        elif tag == 16:  # MethodType
            class_refs.update(extract_descriptor_class_names(_cp_utf8(cp, int(arg[1]), label)))  # type: ignore[arg-type]
        elif tag == 17:  # CONSTANT_Dynamic
            _add_nat_descriptor_classes(cp, int(arg[2]), class_refs, label)  # type: ignore[arg-type]
            resolve_bootstrap_method(
                int(arg[1]),  # type: ignore[arg-type]
                bootstrap_methods,
                cp,
                method_refs,
                field_reads,
                field_writes,
                class_refs,
                label,
                seen,
            )


def _scan_ldc_operand(
    cp: list[tuple[object, ...] | None],
    cp_idx: int,
    method_refs: set[tuple[str, str, str]],
    field_reads: set[tuple[str, str, str]],
    field_writes: set[tuple[str, str, str]],
    class_refs: set[str],
    pending_bsm: set[int],
    label: str,
) -> None:
    cp_entry = cp[cp_idx] if 0 < cp_idx < len(cp) else None
    if cp_entry is None:
        return
    tag = cp_entry[0]
    if tag == 7:
        _add_unwrapped(class_refs, _cp_class_name(cp, cp_idx, label))
    elif tag == 15:
        resolve_method_handle(cp, cp_idx, method_refs, field_reads, field_writes, class_refs, label)
    elif tag == 16:
        class_refs.update(extract_descriptor_class_names(_cp_utf8(cp, int(cp_entry[1]), label)))  # type: ignore[arg-type]
    elif tag == 17:
        pending_bsm.add(int(cp_entry[1]))  # type: ignore[arg-type]
        _add_nat_descriptor_classes(cp, int(cp_entry[2]), class_refs, label)  # type: ignore[arg-type]


def scan_code_refs(
    data: bytes,
    attr_start: int,
    attr_end: int,
    cp: list[tuple[object, ...] | None],
    label: str,
) -> tuple[
    set[str],
    set[tuple[str, str, str]],
    set[tuple[str, str, str]],
    set[tuple[str, str, str]],
    set[str],
    set[int],
]:
    _max_stack, _max_locals, code_len = struct.unpack_from(">HHI", data, attr_start)
    code_start = attr_start + 8
    code_end = code_start + code_len
    if code_end > attr_end:
        raise ValueError(f"{label} truncated Code attribute")
    code = data[code_start:code_end]

    invokestatic_calls: set[str] = set()
    method_refs: set[tuple[str, str, str]] = set()
    field_reads: set[tuple[str, str, str]] = set()
    field_writes: set[tuple[str, str, str]] = set()
    class_refs: set[str] = set()
    pending_bsm: set[int] = set()

    pc = 0
    end = len(code)
    while pc < end:
        op = code[pc]
        if op == 0xAA:  # tableswitch
            base = pc + 1 + ((4 - ((pc + 1) % 4)) % 4)
            if base + 12 > end:
                raise ValueError(f"{label} truncated tableswitch bytecode")
            _, low, high = struct.unpack_from(">iii", code, base)
            if high < low:
                raise ValueError(f"{label} invalid tableswitch bounds {low}..{high}")
            pc = base + 12 + 4 * (high - low + 1)
            if pc > end:
                raise ValueError(f"{label} truncated tableswitch jump table")
            continue
        if op == 0xAB:  # lookupswitch
            base = pc + 1 + ((4 - ((pc + 1) % 4)) % 4)
            if base + 8 > end:
                raise ValueError(f"{label} truncated lookupswitch bytecode")
            _, npairs = struct.unpack_from(">ii", code, base)
            if npairs < 0:
                raise ValueError(f"{label} invalid lookupswitch pair count {npairs}")
            pc = base + 8 + 8 * npairs
            if pc > end:
                raise ValueError(f"{label} truncated lookupswitch pairs")
            continue
        if op == 0xC4:  # wide
            if pc + 2 > end:
                raise ValueError(f"{label} truncated wide bytecode")
            sub = code[pc + 1]
            if sub == 0x84:
                step = 6
            elif sub in _WIDE_SUB_OPCODES:
                step = 4
            else:
                raise ValueError(f"{label} unsupported wide sub-opcode 0x{sub:02x}")
            if pc + step > end:
                raise ValueError(f"{label} truncated wide operand")
            pc += step
            continue

        step = _FIXED_OPCODE_LENGTHS.get(op)
        if step is None:
            raise ValueError(f"{label} unsupported JVM opcode 0x{op:02x}")
        if pc + step > end:
            raise ValueError(f"{label} truncated JVM instruction 0x{op:02x}")
        if op in (0x12, 0x13, 0x14):  # ldc, ldc_w, ldc2_w
            cp_idx = code[pc + 1] if op == 0x12 else struct.unpack_from(">H", code, pc + 1)[0]
            _scan_ldc_operand(cp, cp_idx, method_refs, field_reads, field_writes, class_refs, pending_bsm, label)
        elif op in (0xB2, 0xB4):  # getstatic, getfield
            (field_ref,) = struct.unpack_from(">H", code, pc + 1)
            owner, name, desc = resolve_fieldref(cp, field_ref, label)
            field_reads.add((owner, name, desc))
            _add_unwrapped(class_refs, owner)
        elif op in (0xB3, 0xB5):  # putstatic, putfield
            (field_ref,) = struct.unpack_from(">H", code, pc + 1)
            owner, name, desc = resolve_fieldref(cp, field_ref, label)
            field_writes.add((owner, name, desc))
            _add_unwrapped(class_refs, owner)
        elif op in (0xB6, 0xB7, 0xB8, 0xB9):  # invokevirtual, invokespecial, invokestatic, invokeinterface
            (method_ref,) = struct.unpack_from(">H", code, pc + 1)
            owner, name, desc = resolve_methodref_tuple(cp, method_ref, label)
            method_refs.add((owner, name, desc))
            _add_unwrapped(class_refs, owner)
            if op == 0xB8:
                invokestatic_calls.add(f"{owner}.{name}:{desc}")
        elif op == 0xBA:  # invokedynamic
            (indy_idx,) = struct.unpack_from(">H", code, pc + 1)
            indy = cp[indy_idx] if 0 < indy_idx < len(cp) else None
            if indy is None or indy[0] != 18:
                raise ValueError(f"{label} invalid invokedynamic constant pool reference #{indy_idx}")
            pending_bsm.add(int(indy[1]))  # type: ignore[arg-type]
            _add_nat_descriptor_classes(cp, int(indy[2]), class_refs, label)  # type: ignore[arg-type]
        elif op in (0xBB, 0xBD, 0xC0, 0xC1, 0xC5):  # new, anewarray, checkcast, instanceof, multianewarray
            (cls_idx,) = struct.unpack_from(">H", code, pc + 1)
            _add_unwrapped(class_refs, _cp_class_name(cp, cls_idx, label))
        pc += step

    if code_end + 2 <= attr_end:
        (ex_table_len,) = struct.unpack_from(">H", data, code_end)
        ex_pos = code_end + 2
        if ex_pos + ex_table_len * 8 > attr_end:
            raise ValueError(f"{label} truncated Code exception_table")
        for _ in range(ex_table_len):
            _start_pc, _end_pc, _handler_pc, catch_type = struct.unpack_from(">HHHH", data, ex_pos)
            ex_pos += 8
            if catch_type:
                _add_unwrapped(class_refs, _cp_class_name(cp, catch_type, label))

    return invokestatic_calls, method_refs, field_reads, field_writes, class_refs, pending_bsm
