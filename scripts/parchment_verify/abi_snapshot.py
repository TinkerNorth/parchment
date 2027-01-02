# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Deterministic .api snapshot serialization, parsing, diffing, and file I/O."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
import difflib
from pathlib import Path

from parchment_verify.abi_extract import (
    SNAPSHOT_HEADER,
    ClassAbi,
    FieldAbi,
    MethodAbi,
    _class_sort_key,
    _field_sort_key,
    _method_sort_key,
    extract_archive_abi,
)


_FIELD_MOD_TOKENS = frozenset(("public", "protected", "static", "final", "volatile", "transient", "enum"))
_METHOD_MOD_TOKENS = frozenset(("public", "protected", "static", "abstract", "final", "native", "varargs"))
_CLASS_KINDS = frozenset(("class", "interface", "@interface", "enum"))


@dataclass(frozen=True)
class _ParsedHeader:
    visibility: str
    modifiers: frozenset[str]
    kind: str
    internal_name: str
    super_name: str | None
    interfaces: frozenset[str]


def format_abi_snapshot(classes: Sequence[ClassAbi]) -> str:
    """Render deterministic, human-readable ABI snapshot text."""
    lines = [SNAPSHOT_HEADER.rstrip("\n")]
    for cls in sorted(classes, key=_class_sort_key):
        lines.append("")
        if cls.has_kotlin_metadata:
            lines.append("@kotlin.Metadata")
        lines.append(f"{cls.header} {{")
        if cls.signature is not None:
            lines.append(f"    signature {cls.signature}")
        for field in cls.fields:
            line = f"    field {field.modifiers} {field.name} {field.descriptor}"
            if field.signature is not None:
                line += f" signature {field.signature}"
            if field.constant_value is not None:
                line += f" = {field.constant_value}"
            lines.append(line)
        for ctor in cls.constructors:
            line = f"    ctor {ctor.modifiers} {ctor.name} {ctor.descriptor}"
            if ctor.signature is not None:
                line += f" signature {ctor.signature}"
            if ctor.exceptions:
                line += f" throws {', '.join(ctor.exceptions)}"
            lines.append(line)
        for method in cls.methods:
            line = f"    method {method.modifiers} {method.name} {method.descriptor}"
            if method.signature is not None:
                line += f" signature {method.signature}"
            if method.exceptions:
                line += f" throws {', '.join(method.exceptions)}"
            lines.append(line)
        lines.append("}")
    return "\n".join(lines) + "\n"


def _parse_class_header(header: str) -> _ParsedHeader:
    tokens = header.split()
    kind_index = -1
    for idx, token in enumerate(tokens):
        if token in _CLASS_KINDS:
            kind_index = idx
            break
    if kind_index < 0 or kind_index + 1 >= len(tokens):
        raise ValueError(f"Malformed ABI class header: {header!r}")
    mod_tokens = tokens[:kind_index]
    kind = tokens[kind_index]
    internal_name = tokens[kind_index + 1]
    visibility = "public" if "public" in mod_tokens else ("protected" if "protected" in mod_tokens else "")
    modifiers = frozenset(mod_tokens)

    super_name: str | None = None
    interfaces: set[str] = set()
    rest = " ".join(tokens[kind_index + 2 :])
    if rest:
        if kind in ("interface", "@interface"):
            if not rest.startswith("extends "):
                raise ValueError(f"Malformed interface header clause: {header!r}")
            interfaces.update(part.strip() for part in rest[len("extends ") :].split(",") if part.strip())
        else:
            impl_part = ""
            if " implements " in rest:
                before_impl, impl_part = rest.split(" implements ", 1)
            elif rest.startswith("implements "):
                before_impl, impl_part = "", rest[len("implements ") :]
            else:
                before_impl = rest
            if before_impl.startswith("extends "):
                super_name = before_impl[len("extends ") :].strip()
            elif before_impl:
                raise ValueError(f"Malformed class extends clause: {header!r}")
            if impl_part:
                interfaces.update(part.strip() for part in impl_part.split(",") if part.strip())
    return _ParsedHeader(
        visibility=visibility,
        modifiers=modifiers,
        kind=kind,
        internal_name=internal_name,
        super_name=super_name,
        interfaces=frozenset(interfaces),
    )


def _parse_field_line(line: str) -> FieldAbi:
    body = line[len("field ") :]
    parts = body.split(" ")
    idx = 0
    while idx < len(parts) and parts[idx] in _FIELD_MOD_TOKENS:
        idx += 1
    if idx + 1 >= len(parts):
        raise ValueError(f"Malformed ABI field line: {line!r}")
    modifiers = " ".join(parts[:idx])
    name = parts[idx]
    descriptor = parts[idx + 1]
    rest = " ".join(parts[idx + 2 :])
    signature: str | None = None
    constant_value: str | None = None
    if rest.startswith("signature "):
        after_sig = rest[len("signature ") :]
        sig_token, _, remainder = after_sig.partition(" ")
        signature = sig_token
        rest = remainder.strip()
    if rest.startswith("= "):
        constant_value = rest[2:]
    elif rest:
        raise ValueError(f"Unexpected trailing tokens in ABI field line: {line!r}")
    return FieldAbi(
        modifiers=modifiers,
        name=name,
        descriptor=descriptor,
        signature=signature,
        constant_value=constant_value,
    )


def _parse_method_line(line: str, *, is_constructor: bool) -> MethodAbi:
    prefix = "ctor " if is_constructor else "method "
    body = line[len(prefix) :]
    parts = body.split(" ")
    idx = 0
    while idx < len(parts) and parts[idx] in _METHOD_MOD_TOKENS:
        idx += 1
    if idx + 1 >= len(parts):
        raise ValueError(f"Malformed ABI method line: {line!r}")
    modifiers = " ".join(parts[:idx])
    name = parts[idx]
    descriptor = parts[idx + 1]
    rest = " ".join(parts[idx + 2 :])
    signature: str | None = None
    exceptions: tuple[str, ...] = ()
    if rest.startswith("signature "):
        after_sig = rest[len("signature ") :]
        sig_token, _, remainder = after_sig.partition(" ")
        signature = sig_token
        rest = remainder.strip()
    if rest.startswith("throws "):
        exceptions = tuple(part.strip() for part in rest[len("throws ") :].split(",") if part.strip())
    elif rest:
        raise ValueError(f"Unexpected trailing tokens in ABI method line: {line!r}")
    return MethodAbi(
        is_constructor=is_constructor,
        modifiers=modifiers,
        name=name,
        descriptor=descriptor,
        signature=signature,
        exceptions=exceptions,
    )


def parse_abi_snapshot(text: str) -> tuple[ClassAbi, ...]:
    """Parse deterministic .api snapshot text back into structured ClassAbi records."""
    classes: list[ClassAbi] = []
    lines = text.replace("\r\n", "\n").splitlines()
    index = 0
    pending_kotlin_metadata = False
    while index < len(lines):
        raw = lines[index].strip()
        index += 1
        if not raw or raw.startswith("//"):
            continue
        if raw == "@kotlin.Metadata":
            pending_kotlin_metadata = True
            continue
        if not raw.endswith(" {"):
            raise ValueError(f"Line {index}: expected class header ending with ' {{', got {raw!r}")
        header = raw[:-2]
        parsed_header = _parse_class_header(header)
        class_sig: str | None = None
        fields: list[FieldAbi] = []
        ctors: list[MethodAbi] = []
        methods: list[MethodAbi] = []
        closed = False
        while index < len(lines):
            member_raw = lines[index].strip()
            index += 1
            if not member_raw:
                continue
            if member_raw == "}":
                closed = True
                break
            if member_raw.startswith("signature "):
                class_sig = member_raw[len("signature ") :].strip()
            elif member_raw.startswith("field "):
                fields.append(_parse_field_line(member_raw))
            elif member_raw.startswith("ctor "):
                ctors.append(_parse_method_line(member_raw, is_constructor=True))
            elif member_raw.startswith("method "):
                methods.append(_parse_method_line(member_raw, is_constructor=False))
            else:
                raise ValueError(f"Line {index}: unrecognized ABI member line {member_raw!r}")
        if not closed:
            raise ValueError(f"Unclosed ABI class block for {parsed_header.internal_name!r}")
        classes.append(
            ClassAbi(
                internal_name=parsed_header.internal_name,
                header=header,
                signature=class_sig,
                has_kotlin_metadata=pending_kotlin_metadata,
                fields=tuple(sorted(fields, key=_field_sort_key)),
                constructors=tuple(sorted(ctors, key=_method_sort_key)),
                methods=tuple(sorted(methods, key=_method_sort_key)),
            )
        )
        pending_kotlin_metadata = False
    return tuple(sorted(classes, key=_class_sort_key))


def load_abi_surface(path: Path) -> tuple[ClassAbi, ...]:
    """Load a ClassAbi surface from either an .api snapshot file or an .aar/.jar archive."""
    if not path.is_file():
        raise FileNotFoundError(f"ABI input not found: {path}")
    if path.suffix in (".aar", ".jar"):
        return extract_archive_abi(path)
    return parse_abi_snapshot(path.read_text(encoding="utf-8"))


def diff_abi_snapshots(
    expected: str,
    actual: str,
    *,
    expected_label: str = "expected",
    actual_label: str = "actual",
) -> str:
    return "".join(
        difflib.unified_diff(
            expected.splitlines(keepends=True),
            actual.splitlines(keepends=True),
            fromfile=expected_label,
            tofile=actual_label,
        )
    )


def write_archive_abi(archive_path: Path, snapshot_path: Path) -> str:
    text = format_abi_snapshot(extract_archive_abi(archive_path))
    snapshot_path.parent.mkdir(parents=True, exist_ok=True)
    snapshot_path.write_text(text, encoding="utf-8", newline="\n")
    return text


def check_archive_abi(archive_path: Path, snapshot_path: Path) -> None:
    if not snapshot_path.is_file():
        raise ValueError(f"Missing ABI snapshot {snapshot_path}")
    expected = snapshot_path.read_text(encoding="utf-8").replace("\r\n", "\n")
    actual = format_abi_snapshot(extract_archive_abi(archive_path))
    if expected != actual:
        delta = diff_abi_snapshots(
            expected, actual, expected_label=str(snapshot_path), actual_label=str(archive_path)
        )
        raise ValueError(f"Public/protected ABI drift detected for {archive_path.name}:\n{delta}")
