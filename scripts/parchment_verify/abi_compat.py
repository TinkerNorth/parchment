# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""JVM binary compatibility comparison between baseline and candidate ABI surfaces."""

from __future__ import annotations

from collections.abc import Sequence

from parchment_verify.abi_extract import ClassAbi, CompatibilityReport, CompatIssue
from parchment_verify.abi_snapshot import _ParsedHeader, _parse_class_header


def _visibility_of(modifiers: str) -> str:
    tokens = modifiers.split()
    if "public" in tokens:
        return "public"
    if "protected" in tokens:
        return "protected"
    return ""


def _visibility_narrowed(old_vis: str, new_vis: str) -> bool:
    return old_vis == "public" and new_vis != "public"


def _visibility_widened(old_vis: str, new_vis: str) -> bool:
    return old_vis == "protected" and new_vis == "public"


def _compare_fields(
    cls_name: str,
    base_cls: ClassAbi,
    cand_cls: ClassAbi,
    breaking: list[CompatIssue],
    additions: list[CompatIssue],
) -> None:
    base_fields = {field.name: field for field in base_cls.fields}
    cand_fields = {field.name: field for field in cand_cls.fields}
    for field_name in sorted(base_fields):
        bf = base_fields[field_name]
        cf = cand_fields.get(field_name)
        sym = f"{cls_name}#{field_name}"
        if cf is None:
            breaking.append(
                CompatIssue("removed-field", "breaking", sym, f"Removed field {bf.modifiers} {bf.descriptor}")
            )
            continue
        b_mods = set(bf.modifiers.split())
        c_mods = set(cf.modifiers.split())
        if _visibility_narrowed(_visibility_of(bf.modifiers), _visibility_of(cf.modifiers)):
            breaking.append(
                CompatIssue(
                    "field-visibility-narrowed",
                    "breaking",
                    sym,
                    f"Visibility narrowed from {bf.modifiers!r} to {cf.modifiers!r}",
                )
            )
        if bf.descriptor != cf.descriptor:
            breaking.append(
                CompatIssue(
                    "field-descriptor-changed",
                    "breaking",
                    sym,
                    f"Descriptor changed from {bf.descriptor} to {cf.descriptor}",
                )
            )
        if ("static" in b_mods) != ("static" in c_mods):
            breaking.append(
                CompatIssue(
                    "field-static-changed",
                    "breaking",
                    sym,
                    f"Static modifier changed ({bf.modifiers!r} -> {cf.modifiers!r})",
                )
            )
        if "final" not in b_mods and "final" in c_mods:
            breaking.append(CompatIssue("field-final-added", "breaking", sym, "Mutable field became final"))
        if bf.signature != cf.signature:
            breaking.append(
                CompatIssue(
                    "field-signature-changed",
                    "breaking",
                    sym,
                    f"Generic signature changed from {bf.signature!r} to {cf.signature!r}",
                )
            )
        if bf.constant_value != cf.constant_value and bf.constant_value is not None:
            breaking.append(
                CompatIssue(
                    "constant-value-changed",
                    "breaking",
                    sym,
                    f"Compile-time ConstantValue changed from {bf.constant_value!r} to {cf.constant_value!r}",
                )
            )
    for field_name in sorted(set(cand_fields) - set(base_fields)):
        cf = cand_fields[field_name]
        additions.append(
            CompatIssue(
                "added-field",
                "addition",
                f"{cls_name}#{field_name}",
                f"Added field {cf.modifiers} {cf.descriptor}",
            )
        )


def _compare_constructors(
    cls_name: str,
    base_cls: ClassAbi,
    cand_cls: ClassAbi,
    breaking: list[CompatIssue],
    additions: list[CompatIssue],
) -> None:
    base_ctors = {(c.name, c.descriptor): c for c in base_cls.constructors}
    cand_ctors = {(c.name, c.descriptor): c for c in cand_cls.constructors}
    for key in sorted(base_ctors):
        bc = base_ctors[key]
        cc = cand_ctors.get(key)
        sym = f"{cls_name}#{bc.name}{bc.descriptor}"
        if cc is None:
            breaking.append(
                CompatIssue("removed-constructor", "breaking", sym, f"Removed constructor {bc.modifiers}")
            )
            continue
        b_mods = set(bc.modifiers.split())
        c_mods = set(cc.modifiers.split())
        if _visibility_narrowed(_visibility_of(bc.modifiers), _visibility_of(cc.modifiers)):
            breaking.append(
                CompatIssue(
                    "constructor-visibility-narrowed",
                    "breaking",
                    sym,
                    f"Visibility narrowed from {bc.modifiers!r} to {cc.modifiers!r}",
                )
            )
        if "varargs" in b_mods and "varargs" not in c_mods:
            breaking.append(CompatIssue("constructor-varargs-removed", "breaking", sym, "Removed ACC_VARARGS flag"))
        if bc.signature != cc.signature:
            breaking.append(
                CompatIssue(
                    "constructor-signature-changed",
                    "breaking",
                    sym,
                    f"Generic signature changed from {bc.signature!r} to {cc.signature!r}",
                )
            )
    for key in sorted(set(cand_ctors) - set(base_ctors)):
        cc = cand_ctors[key]
        additions.append(
            CompatIssue(
                "added-constructor",
                "addition",
                f"{cls_name}#{cc.name}{cc.descriptor}",
                f"Added constructor {cc.modifiers}",
            )
        )


def _compare_methods(
    cls_name: str,
    base_hdr: _ParsedHeader,
    base_cls: ClassAbi,
    cand_cls: ClassAbi,
    breaking: list[CompatIssue],
    additions: list[CompatIssue],
) -> None:
    base_methods = {(m.name, m.descriptor): m for m in base_cls.methods}
    cand_methods = {(m.name, m.descriptor): m for m in cand_cls.methods}
    cand_by_name: dict[str, list[str]] = {}
    for m in cand_cls.methods:
        cand_by_name.setdefault(m.name, []).append(m.descriptor)
    base_class_overridable = base_hdr.kind == "class" and "final" not in base_hdr.modifiers

    for key in sorted(base_methods):
        bm = base_methods[key]
        cm = cand_methods.get(key)
        sym = f"{cls_name}#{bm.name}{bm.descriptor}"
        if cm is None:
            alts = cand_by_name.get(bm.name)
            hint = f" (candidate descriptors: {', '.join(alts)})" if alts else ""
            breaking.append(
                CompatIssue("removed-method", "breaking", sym, f"Removed method {bm.modifiers}{hint}")
            )
            continue
        b_mods = set(bm.modifiers.split())
        c_mods = set(cm.modifiers.split())
        if _visibility_narrowed(_visibility_of(bm.modifiers), _visibility_of(cm.modifiers)):
            breaking.append(
                CompatIssue(
                    "method-visibility-narrowed",
                    "breaking",
                    sym,
                    f"Visibility narrowed from {bm.modifiers!r} to {cm.modifiers!r}",
                )
            )
        elif _visibility_widened(_visibility_of(bm.modifiers), _visibility_of(cm.modifiers)):
            additions.append(
                CompatIssue(
                    "method-visibility-widened",
                    "addition",
                    sym,
                    f"Visibility widened from {bm.modifiers!r} to {cm.modifiers!r}",
                )
            )
        if ("static" in b_mods) != ("static" in c_mods):
            breaking.append(
                CompatIssue(
                    "method-static-changed",
                    "breaking",
                    sym,
                    f"Static modifier changed ({bm.modifiers!r} -> {cm.modifiers!r})",
                )
            )
        if base_class_overridable and "static" not in b_mods and "final" not in b_mods and "final" in c_mods:
            breaking.append(
                CompatIssue("method-final-added", "breaking", sym, "Overridable method became final")
            )
        if "abstract" not in b_mods and "abstract" in c_mods:
            breaking.append(
                CompatIssue("method-abstract-added", "breaking", sym, "Concrete method became abstract")
            )
        if "varargs" in b_mods and "varargs" not in c_mods:
            breaking.append(CompatIssue("method-varargs-removed", "breaking", sym, "Removed ACC_VARARGS flag"))
        if bm.signature != cm.signature:
            breaking.append(
                CompatIssue(
                    "method-signature-changed",
                    "breaking",
                    sym,
                    f"Generic signature changed from {bm.signature!r} to {cm.signature!r}",
                )
            )

    extensible_for_abstract = base_hdr.kind in ("interface", "@interface") or (
        base_hdr.kind == "class" and "final" not in base_hdr.modifiers
    )
    for key in sorted(set(cand_methods) - set(base_methods)):
        cm = cand_methods[key]
        sym = f"{cls_name}#{cm.name}{cm.descriptor}"
        c_mods = set(cm.modifiers.split())
        if extensible_for_abstract and "abstract" in c_mods and "static" not in c_mods:
            breaking.append(
                CompatIssue(
                    "added-abstract-method",
                    "breaking",
                    sym,
                    f"Added new abstract method to existing {base_hdr.kind} {cls_name}",
                )
            )
        else:
            additions.append(CompatIssue("added-method", "addition", sym, f"Added method {cm.modifiers}"))


def check_binary_compatibility(
    baseline_surface: Sequence[ClassAbi],
    candidate_surface: Sequence[ClassAbi],
) -> CompatibilityReport:
    """Compare baseline and candidate ABI surfaces and separate breaking changes from additions."""
    base_map = {cls.internal_name: cls for cls in baseline_surface}
    cand_map = {cls.internal_name: cls for cls in candidate_surface}
    breaking: list[CompatIssue] = []
    additions: list[CompatIssue] = []

    for cls_name in sorted(base_map):
        base_cls = base_map[cls_name]
        cand_cls = cand_map.get(cls_name)
        if cand_cls is None:
            breaking.append(CompatIssue("removed-class", "breaking", cls_name, "Public/protected type removed"))
            continue

        base_hdr = _parse_class_header(base_cls.header)
        cand_hdr = _parse_class_header(cand_cls.header)

        if base_hdr.kind != cand_hdr.kind:
            breaking.append(
                CompatIssue(
                    "class-kind-changed",
                    "breaking",
                    cls_name,
                    f"Kind changed from {base_hdr.kind} to {cand_hdr.kind}",
                )
            )
        if _visibility_narrowed(base_hdr.visibility, cand_hdr.visibility):
            breaking.append(
                CompatIssue(
                    "class-visibility-narrowed",
                    "breaking",
                    cls_name,
                    f"Visibility narrowed from {base_hdr.visibility} to {cand_hdr.visibility}",
                )
            )
        elif _visibility_widened(base_hdr.visibility, cand_hdr.visibility):
            additions.append(
                CompatIssue(
                    "class-visibility-widened",
                    "addition",
                    cls_name,
                    f"Visibility widened from {base_hdr.visibility} to {cand_hdr.visibility}",
                )
            )

        if base_hdr.kind == "class":
            if "final" not in base_hdr.modifiers and "final" in cand_hdr.modifiers:
                breaking.append(
                    CompatIssue(
                        "class-finalized",
                        "breaking",
                        cls_name,
                        "Non-final class became final (breaks external subclassing)",
                    )
                )
            if "abstract" not in base_hdr.modifiers and "abstract" in cand_hdr.modifiers:
                breaking.append(
                    CompatIssue(
                        "class-abstracted",
                        "breaking",
                        cls_name,
                        "Concrete class became abstract (breaks direct instantiation)",
                    )
                )
            if base_hdr.super_name != cand_hdr.super_name:
                breaking.append(
                    CompatIssue(
                        "class-superclass-changed",
                        "breaking",
                        cls_name,
                        f"Superclass changed from {base_hdr.super_name} to {cand_hdr.super_name}",
                    )
                )

        for removed_iface in sorted(base_hdr.interfaces - cand_hdr.interfaces):
            breaking.append(
                CompatIssue(
                    "class-interface-removed",
                    "breaking",
                    cls_name,
                    f"Removed superinterface {removed_iface}",
                )
            )
        for added_iface in sorted(cand_hdr.interfaces - base_hdr.interfaces):
            additions.append(
                CompatIssue(
                    "class-interface-added",
                    "addition",
                    cls_name,
                    f"Added superinterface {added_iface}",
                )
            )

        if base_cls.signature != cand_cls.signature:
            breaking.append(
                CompatIssue(
                    "class-signature-changed",
                    "breaking",
                    cls_name,
                    f"Generic signature changed from {base_cls.signature!r} to {cand_cls.signature!r}",
                )
            )
        if base_cls.has_kotlin_metadata and not cand_cls.has_kotlin_metadata:
            breaking.append(
                CompatIssue(
                    "kotlin-metadata-removed",
                    "breaking",
                    cls_name,
                    "Removed @kotlin.Metadata annotation",
                )
            )
        elif not base_cls.has_kotlin_metadata and cand_cls.has_kotlin_metadata:
            additions.append(
                CompatIssue(
                    "kotlin-metadata-added",
                    "addition",
                    cls_name,
                    "Added @kotlin.Metadata annotation",
                )
            )

        _compare_fields(cls_name, base_cls, cand_cls, breaking, additions)
        _compare_constructors(cls_name, base_cls, cand_cls, breaking, additions)
        _compare_methods(cls_name, base_hdr, base_cls, cand_cls, breaking, additions)

    for cls_name in sorted(set(cand_map) - set(base_map)):
        additions.append(CompatIssue("added-class", "addition", cls_name, f"Added {cand_map[cls_name].header}"))

    return CompatibilityReport(
        baseline_classes=len(base_map),
        candidate_classes=len(cand_map),
        breaking=tuple(breaking),
        additions=tuple(additions),
    )
