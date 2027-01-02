# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Compact JSON index serialization for cross-job bytecode auditing."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
import gzip
import json
from pathlib import Path
from types import MappingProxyType

from parchment_verify.classfile import (
    AnnotationEntry,
    BytecodeRefs,
    InnerClassEntry,
    KotlinMetadata,
    ParsedClass,
    ParsedField,
    ParsedMethod,
)


@dataclass(frozen=True)
class BytecodeSnapshot:
    """Serialized bytecode slice emitted by host-core / host-compose for merged auditing."""

    audited_classes: dict[str, ParsedClass]
    app_classes: set[str]
    extra_main_classes: dict[str, ParsedClass]
    test_classes: dict[str, ParsedClass]
    extra_root_classes: set[str]


def _serialize_anns(anns: Sequence[AnnotationEntry]) -> list[list[object]]:
    return [[a.descriptor, [list(ev) for ev in a.enum_values], list(a.class_refs)] for a in anns]


def _deserialize_anns(raw: Sequence[Sequence[object]]) -> tuple[AnnotationEntry, ...]:
    return tuple(
        AnnotationEntry(
            descriptor=str(item[0]),
            enum_values=tuple((str(ev[0]), str(ev[1])) for ev in item[1]),  # type: ignore[index]
            class_refs=tuple(str(c) for c in item[2]),  # type: ignore[index]
        )
        for item in raw
    )


def _serialize_class(cls: ParsedClass) -> dict[str, object]:
    kt = cls.kotlin_metadata
    kt_obj: dict[str, object] | None = None
    if kt is not None:
        kt_obj = {
            "k": kt.kind,
            "cv": kt.class_visibility,
            "mn": kt.module_name,
            "pub": kt.has_public_declarations,
            "mv": [[k[0], k[1], v] for k, v in sorted(kt.member_visibilities.items())],
            "mnv": {k: sorted(v) for k, v in sorted(kt.method_name_visibilities.items())},
            "fv": [[k[0], k[1], v] for k, v in sorted(kt.field_visibilities.items())],
            "fnv": {k: sorted(v) for k, v in sorted(kt.field_name_visibilities.items())},
            "npm": sorted(kt.non_public_method_names),
            "im": [list(x) for x in sorted(kt.inline_methods)],
            "imn": sorted(kt.inline_method_names),
        }
    return {
        "n": cls.internal_name,
        "f": cls.access_flags,
        "s": cls.super_name,
        "i": list(cls.interfaces),
        "kt": kt_obj,
        "ic": [[e.inner_class, e.outer_class, e.inner_name, e.access_flags] for e in cls.inner_classes],
        "a": _serialize_anns(cls.annotations),
        "fl": [
            [fl.access_flags, fl.name, fl.descriptor, fl.constant_value, _serialize_anns(fl.annotations)]
            for fl in cls.fields
        ],
        "mt": [
            [
                m.access_flags,
                m.name,
                m.descriptor,
                list(m.exceptions),
                _serialize_anns(m.annotations),
                [list(x) for x in sorted(m.bytecode_refs.method_refs)],
                [list(x) for x in sorted(m.bytecode_refs.field_reads)],
                [list(x) for x in sorted(m.bytecode_refs.field_writes)],
                sorted(m.bytecode_refs.class_refs),
            ]
            for m in cls.methods
        ],
    }


def _deserialize_class(raw: dict[str, object]) -> ParsedClass:
    kt_raw = raw.get("kt")
    kt: KotlinMetadata | None = None
    if isinstance(kt_raw, dict):
        kt = KotlinMetadata(
            kind=int(kt_raw["k"]),  # type: ignore[arg-type]
            metadata_version=(),
            class_visibility=kt_raw["cv"],  # type: ignore[arg-type]
            module_name=kt_raw["mn"],  # type: ignore[arg-type]
            has_public_declarations=bool(kt_raw["pub"]),
            member_visibilities=MappingProxyType(
                {(str(x[0]), str(x[1])): str(x[2]) for x in kt_raw["mv"]}  # type: ignore[index]
            ),
            method_name_visibilities=MappingProxyType(
                {str(k): frozenset(str(v) for v in vs) for k, vs in kt_raw["mnv"].items()}  # type: ignore[union-attr]
            ),
            field_visibilities=MappingProxyType(
                {(str(x[0]), str(x[1])): str(x[2]) for x in kt_raw["fv"]}  # type: ignore[index]
            ),
            field_name_visibilities=MappingProxyType(
                {str(k): frozenset(str(v) for v in vs) for k, vs in kt_raw["fnv"].items()}  # type: ignore[union-attr]
            ),
            non_public_method_names=frozenset(str(x) for x in kt_raw["npm"]),  # type: ignore[arg-type]
            inline_methods=frozenset((str(x[0]), str(x[1])) for x in kt_raw["im"]),  # type: ignore[index]
            inline_method_names=frozenset(str(x) for x in kt_raw["imn"]),  # type: ignore[arg-type]
        )
    return ParsedClass(
        internal_name=str(raw["n"]),
        access_flags=int(raw["f"]),  # type: ignore[arg-type]
        super_name=raw["s"],  # type: ignore[arg-type]
        interfaces=tuple(str(i) for i in raw["i"]),  # type: ignore[arg-type]
        signature=None,
        kotlin_metadata=kt,
        inner_classes=tuple(
            InnerClassEntry(e[0], e[1], e[2], int(e[3]))  # type: ignore[index]
            for e in raw["ic"]  # type: ignore[arg-type]
        ),
        fields=tuple(
            ParsedField(
                access_flags=int(fl[0]),
                name=str(fl[1]),
                descriptor=str(fl[2]),
                signature=None,
                constant_value=fl[3],
                annotations=_deserialize_anns(fl[4]),
            )
            for fl in raw["fl"]  # type: ignore[arg-type]
        ),
        methods=tuple(
            ParsedMethod(
                access_flags=int(m[0]),
                name=str(m[1]),
                descriptor=str(m[2]),
                signature=None,
                exceptions=tuple(str(e) for e in m[3]),
                bytecode_refs=BytecodeRefs(
                    method_refs=frozenset((str(x[0]), str(x[1]), str(x[2])) for x in m[5]),
                    field_reads=frozenset((str(x[0]), str(x[1]), str(x[2])) for x in m[6]),
                    field_writes=frozenset((str(x[0]), str(x[1]), str(x[2])) for x in m[7]),
                    class_refs=frozenset(str(x) for x in m[8]),
                ),
                annotations=_deserialize_anns(m[4]),
            )
            for m in raw["mt"]  # type: ignore[arg-type]
        ),
        annotations=_deserialize_anns(raw["a"]),  # type: ignore[arg-type]
    )


def write_bytecode_index(path: Path, snapshot: BytecodeSnapshot) -> None:
    """Serialize a scoped BytecodeSnapshot to compact JSON for cross-job CI merging."""
    payload = {
        "schema_version": 1,
        "audited_classes": [
            _serialize_class(cls) for cls in sorted(snapshot.audited_classes.values(), key=lambda c: c.internal_name)
        ],
        "app_classes": sorted(snapshot.app_classes),
        "extra_main_classes": [
            _serialize_class(cls) for cls in sorted(snapshot.extra_main_classes.values(), key=lambda c: c.internal_name)
        ],
        "test_classes": [
            _serialize_class(cls) for cls in sorted(snapshot.test_classes.values(), key=lambda c: c.internal_name)
        ],
        "extra_root_classes": sorted(snapshot.extra_root_classes),
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    encoded = json.dumps(payload, separators=(",", ":"))
    if path.suffix == ".gz":
        with gzip.open(path, "wt", encoding="utf-8", compresslevel=5) as handle:
            handle.write(encoded)
    else:
        path.write_text(encoded, encoding="utf-8")


def load_and_merge_indices(paths: Sequence[Path]) -> BytecodeSnapshot:
    """Load and merge one or more serialized BytecodeSnapshot JSON (or .json.gz) indices."""
    audited: dict[str, ParsedClass] = {}
    app_classes: set[str] = set()
    extra_main: dict[str, ParsedClass] = {}
    tests: dict[str, ParsedClass] = {}
    extra_roots: set[str] = set()
    for path in paths:
        if not path.is_file():
            raise FileNotFoundError(f"Bytecode index not found: {path}")
        if path.suffix == ".gz":
            with gzip.open(path, "rt", encoding="utf-8") as handle:
                raw = json.load(handle)
        else:
            raw = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(raw, dict) or raw.get("schema_version") != 1:
            raise ValueError(f"{path}: expected bytecode index with schema_version == 1")
        for entry in raw.get("audited_classes", ()):
            cls = _deserialize_class(entry)
            audited[cls.internal_name] = cls
        app_classes.update(str(c) for c in raw.get("app_classes", ()))
        for entry in raw.get("extra_main_classes", ()):
            cls = _deserialize_class(entry)
            extra_main[cls.internal_name] = cls
        for entry in raw.get("test_classes", ()):
            cls = _deserialize_class(entry)
            tests[cls.internal_name] = cls
        extra_roots.update(str(c) for c in raw.get("extra_root_classes", ()))
    return BytecodeSnapshot(
        audited_classes=audited,
        app_classes=app_classes,
        extra_main_classes=extra_main,
        test_classes=tests,
        extra_root_classes=extra_roots,
    )
