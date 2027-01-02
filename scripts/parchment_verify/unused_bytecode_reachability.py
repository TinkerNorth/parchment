# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Fixed-point bytecode reachability engine for dead-symbol and test-only bloat detection."""

from __future__ import annotations

from collections import deque
from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from pathlib import Path

from parchment_verify.classfile import (
    ACC_ABSTRACT,
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_NATIVE,
    ACC_PRIVATE,
    ACC_STATIC,
    ACC_SYNTHETIC,
    AnnotationEntry,
    ParsedClass,
    ParsedField,
    ParsedMethod,
    extract_descriptor_class_names,
)
from parchment_verify.unused_bytecode_io import (
    ProguardRule,
    load_abi_roots,
    parse_layout_xml_classes,
    parse_manifest_classes,
    parse_proguard_rules,
    parse_service_and_plugin_roots,
)
from parchment_verify.unused_bytecode_roots import (
    ANDROID_VIEW_XML_CTORS,
    DATA_CLASS_COMPONENT_RE,
    DATA_CLASS_COPY_RE,
    ENUM_SYNTHETIC_METHODS,
    GRADLE_ENTRY_SUPERS,
    KEEP_DESCS,
    KOTLIN_VALUE_CLASS_METHODS,
    LINT_DETECTOR_SUPERS,
    OBJECT_OVERRIDE_SIGNATURES,
    PARCELABLE_METHODS,
    PREVIEW_DESCS,
    SERIALIZATION_METHODS,
    build_hierarchy,
    has_annotation,
    is_class_public_api,
    is_compile_time_inlined_container,
    is_compiler_synthetic_class,
    is_field_public_api,
    is_kotlin_backing_field_accessor_for_live_field,
    is_kotlin_data_class,
    is_kotlin_default_ctor_overload,
    is_kotlin_value_class,
    is_method_public_api,
    is_test_seam,
    is_utility_private_ctor,
    matches_proguard_class,
    proguard_keeps_member,
)


@dataclass(frozen=True)
class AuditResult:
    audited_classes: int
    dead: tuple[str, ...]
    test_only: tuple[str, ...]
    exempt_test_seams: tuple[str, ...]


def _run_reachability(
    class_map: dict[str, ParsedClass],
    parents_map: dict[str, set[str]],
    children_map: dict[str, set[str]],
    ancestors_map: dict[str, set[str]],
    methods_by_class: dict[str, dict[tuple[str, str], ParsedMethod]],
    fields_by_class: dict[str, dict[tuple[str, str], ParsedField]],
    proguard_rules: Sequence[ProguardRule],
    seed_classes: set[str],
    seed_methods: set[tuple[str, str, str]],
    seed_fields: set[tuple[str, str, str]],
) -> tuple[set[str], set[tuple[str, str, str]], set[tuple[str, str, str]]]:
    live_classes: set[str] = set()
    live_methods: set[tuple[str, str, str]] = set()
    live_fields: set[tuple[str, str, str]] = set()
    dispatched_sigs: dict[str, set[tuple[str, str]]] = {}

    class_queue: deque[str] = deque()
    method_queue: deque[tuple[str, str, str]] = deque()

    def mark_class(cls_name: str) -> None:
        if cls_name not in live_classes and cls_name in class_map:
            live_classes.add(cls_name)
            class_queue.append(cls_name)

    def mark_method(cls_name: str, m_name: str, m_desc: str) -> None:
        key = (cls_name, m_name, m_desc)
        if key not in live_methods and cls_name in class_map and (m_name, m_desc) in methods_by_class[cls_name]:
            live_methods.add(key)
            method_queue.append(key)
            mark_class(cls_name)

    def mark_field(cls_name: str, f_name: str, f_desc: str) -> None:
        visited: set[str] = set()
        stack = [cls_name]
        while stack:
            cur = stack.pop()
            if cur in visited or cur not in class_map:
                continue
            visited.add(cur)
            if (f_name, f_desc) in fields_by_class[cur]:
                live_fields.add((cur, f_name, f_desc))
                mark_class(cur)
                return
            stack.extend(parents_map.get(cur, ()))

    def dispatch_method_ref(owner: str, m_name: str, m_desc: str) -> None:
        mark_class(owner)
        visited_up: set[str] = set()
        up_stack = [owner]
        declaring_owners: list[str] = []
        while up_stack:
            cur = up_stack.pop()
            if cur in visited_up or cur not in class_map:
                continue
            visited_up.add(cur)
            if (m_name, m_desc) in methods_by_class[cur]:
                mark_method(cur, m_name, m_desc)
                declaring_owners.append(cur)
            up_stack.extend(parents_map.get(cur, ()))
        if m_name in ("<init>", "<clinit>"):
            return
        for target in (owner, *declaring_owners):
            sigs = dispatched_sigs.setdefault(target, set())
            if (m_name, m_desc) in sigs:
                continue
            sigs.add((m_name, m_desc))
            sub_seen: set[str] = set()
            sub_stack = list(children_map.get(target, ()))
            while sub_stack:
                sub = sub_stack.pop()
                if sub in sub_seen:
                    continue
                sub_seen.add(sub)
                if sub in live_classes and (m_name, m_desc) in methods_by_class.get(sub, ()):
                    mark_method(sub, m_name, m_desc)
                sub_stack.extend(children_map.get(sub, ()))

    for c in seed_classes:
        mark_class(c)
    for c, mn, md in seed_methods:
        mark_method(c, mn, md)
    for c, fn, fd in seed_fields:
        mark_field(c, fn, fd)

    while class_queue or method_queue:
        while class_queue:
            cls_name = class_queue.popleft()
            cls = class_map[cls_name]
            ancs = ancestors_map.get(cls_name, set())
            if cls.super_name:
                mark_class(cls.super_name)
            for iface in cls.interfaces:
                mark_class(iface)
            for ann in cls.annotations:
                for ref_cls in ann.class_refs:
                    mark_class(ref_cls)
            parcelable = "android/os/Parcelable" in ancs
            for fld in cls.fields:
                for ref_cls in extract_descriptor_class_names(fld.descriptor):
                    mark_class(ref_cls)
                if (fld.name == "CREATOR" and parcelable) or proguard_keeps_member(
                    cls,
                    fld.name,
                    fld.access_flags,
                    is_field=True,
                    proguard_rules=proguard_rules,
                    ancestors=ancestors_map,
                ):
                    live_fields.add((cls_name, fld.name, fld.descriptor))

            has_ext_super = any(anc != "java/lang/Object" and anc not in class_map for anc in ancs)
            view_sub = any(
                anc.startswith(("android/view/", "android/widget/")) or anc.endswith(("ViewGroup", "Layout", "View"))
                for anc in ancs
            )
            detector = bool(ancs & LINT_DETECTOR_SUPERS)
            is_enum = (cls.access_flags & ACC_ENUM) != 0
            is_data = is_kotlin_data_class(cls)
            is_value = is_kotlin_value_class(cls)
            is_synth = is_compiler_synthetic_class(cls)
            mangled_suffix = cls.kotlin_metadata.mangled_module_suffix if cls.kotlin_metadata else None

            for m in cls.methods:
                sig = (m.name, m.descriptor)
                is_ext_override = (
                    has_ext_super
                    and m.name != "<init>"
                    and (m.access_flags & (ACC_PRIVATE | ACC_STATIC)) == 0
                    and not (mangled_suffix and m.name.endswith(mangled_suffix))
                )
                if (
                    m.name == "<clinit>"
                    or sig in OBJECT_OVERRIDE_SIGNATURES
                    or sig in SERIALIZATION_METHODS
                    or (is_enum and m.name in ENUM_SYNTHETIC_METHODS)
                    or (is_data and (DATA_CLASS_COPY_RE.match(m.name) or DATA_CLASS_COMPONENT_RE.match(m.name)))
                    or (is_value and m.name in KOTLIN_VALUE_CLASS_METHODS)
                    or (cls.has_kotlin_metadata and m.name.endswith("$delegate"))
                    or (cls.kotlin_metadata is not None and cls.kotlin_metadata.is_method_inline(m.name, m.descriptor))
                    or (view_sub and m.name == "<init>" and m.descriptor in ANDROID_VIEW_XML_CTORS)
                    or (parcelable and (sig in PARCELABLE_METHODS or sig == ("<init>", "(Landroid/os/Parcel;)V")))
                    or (detector and sig == ("<init>", "()V"))
                    or proguard_keeps_member(
                        cls,
                        m.name,
                        m.access_flags,
                        is_field=False,
                        proguard_rules=proguard_rules,
                        ancestors=ancestors_map,
                    )
                    or is_ext_override
                    or (is_synth and (m.access_flags & ACC_PRIVATE) == 0)
                ):
                    mark_method(cls_name, m.name, m.descriptor)

            for anc in ancs:
                for mn, md in dispatched_sigs.get(anc, ()):
                    if (mn, md) in methods_by_class[cls_name]:
                        mark_method(cls_name, mn, md)

        while method_queue:
            cls_name, m_name, m_desc = method_queue.popleft()
            m = methods_by_class[cls_name][(m_name, m_desc)]
            for ref_cls in extract_descriptor_class_names(m.descriptor):
                mark_class(ref_cls)
            for ex_cls in m.exceptions:
                mark_class(ex_cls)
            for ann in m.annotations:
                for ref_cls in ann.class_refs:
                    mark_class(ref_cls)
            refs = m.bytecode_refs
            for ref_cls in refs.class_refs:
                mark_class(ref_cls)
            for owner, fn, fd in refs.field_reads:
                mark_field(owner, fn, fd)
            for owner, _fn, _fd in refs.field_writes:
                mark_class(owner)
            for owner, mn, md in refs.method_refs:
                dispatch_method_ref(owner, mn, md)

    return live_classes, live_methods, live_fields


def analyze_bytecode(
    main_classes: dict[str, ParsedClass],
    *,
    app_classes: set[str] | None = None,
    extra_main_classes: dict[str, ParsedClass] | None = None,
    test_classes: dict[str, ParsedClass] | None = None,
    abi_dir: Path | None = None,
    proguard_paths: Sequence[Path] = (),
    manifest_paths: Sequence[Path] = (),
    layout_res_dirs: Sequence[Path] = (),
    service_dirs: Sequence[Path] = (),
    extra_root_classes: Iterable[str] = (),
) -> AuditResult:
    """Compute production and test reachability and return dead + test-only symbols."""
    app_set = set(app_classes or ())
    extra_main = dict(extra_main_classes or {})
    tests = dict(test_classes or {})
    prod_classes: dict[str, ParsedClass] = {**extra_main, **main_classes}
    all_classes: dict[str, ParsedClass] = {**tests, **prod_classes}

    abi_classes, abi_methods, abi_fields = load_abi_roots(abi_dir)
    proguard_rules = parse_proguard_rules(proguard_paths)
    manifest_roots = parse_manifest_classes(manifest_paths, prod_classes.keys())
    layout_roots = parse_layout_xml_classes(layout_res_dirs)
    service_roots = parse_service_and_plugin_roots(service_dirs)
    explicit_root_classes = set(extra_root_classes) | manifest_roots | layout_roots | service_roots

    prod_parents, prod_children, prod_ancestors = build_hierarchy(prod_classes)
    all_parents, all_children, all_ancestors = build_hierarchy(all_classes)
    methods_by_class = {name: {(m.name, m.descriptor): m for m in cls.methods} for name, cls in all_classes.items()}
    fields_by_class = {name: {(f.name, f.descriptor): f for f in cls.fields} for name, cls in all_classes.items()}

    pub_api_cache: dict[str, bool] = {}
    root_classes: set[str] = set()
    root_methods: set[tuple[str, str, str]] = set()
    root_fields: set[tuple[str, str, str]] = set()

    for cls_name, cls in prod_classes.items():
        if cls_name not in main_classes:
            root_classes.add(cls_name)
            root_methods.update((cls_name, m.name, m.descriptor) for m in cls.methods)
            root_fields.update((cls_name, f.name, f.descriptor) for f in cls.fields)
            continue

        is_pub_cls = is_class_public_api(cls_name, prod_classes, abi_classes, app_set, pub_api_cache)
        is_gradle = bool(prod_ancestors.get(cls_name, set()) & GRADLE_ENTRY_SUPERS)
        is_explicit_root = (
            cls_name in explicit_root_classes
            or has_annotation(cls.annotations, KEEP_DESCS)
            or any(m.access_flags & ACC_NATIVE for m in cls.methods)
            or is_gradle
            or any(rule.keep_class and matches_proguard_class(cls_name, rule, prod_ancestors) for rule in proguard_rules)
        )
        if is_pub_cls or is_explicit_root:
            root_classes.add(cls_name)

        for m in cls.methods:
            if has_annotation(m.annotations, KEEP_DESCS | PREVIEW_DESCS) or (m.access_flags & ACC_NATIVE) != 0:
                root_classes.add(cls_name)
                root_methods.add((cls_name, m.name, m.descriptor))
            elif (
                is_method_public_api(cls, m, is_pub_cls, abi_methods)
                or (is_explicit_root and m.name == "<init>" and m.descriptor == "()V")
                or (
                    is_explicit_root
                    and (cls_name in manifest_roots or is_gradle)
                    and (m.access_flags & (ACC_PRIVATE | ACC_STATIC)) == 0
                )
                or (cls_name in layout_roots and m.name == "<init>" and m.descriptor in ANDROID_VIEW_XML_CTORS)
            ):
                root_methods.add((cls_name, m.name, m.descriptor))

        for f in cls.fields:
            if has_annotation(f.annotations, KEEP_DESCS):
                root_classes.add(cls_name)
                root_fields.add((cls_name, f.name, f.descriptor))
            elif is_field_public_api(cls, f, is_pub_cls, abi_fields):
                root_fields.add((cls_name, f.name, f.descriptor))

    prod_live_classes, prod_live_methods, prod_live_fields = _run_reachability(
        prod_classes,
        prod_parents,
        prod_children,
        prod_ancestors,
        methods_by_class,
        fields_by_class,
        proguard_rules,
        root_classes,
        root_methods,
        root_fields,
    )
    test_live_classes, test_live_methods, test_live_fields = _run_reachability(
        all_classes,
        all_parents,
        all_children,
        all_ancestors,
        methods_by_class,
        fields_by_class,
        proguard_rules,
        set(prod_live_classes) | set(tests.keys()),
        set(prod_live_methods) | {(cn, m.name, m.descriptor) for cn, c in tests.items() for m in c.methods},
        set(prod_live_fields) | {(cn, f.name, f.descriptor) for cn, c in tests.items() for f in c.fields},
    )

    dead: list[str] = []
    test_only: list[str] = []
    exempt_test_seams: list[str] = []

    def classify(sym: str, name: str, anns: Sequence[AnnotationEntry], in_tests: bool) -> None:
        if in_tests:
            (exempt_test_seams if is_test_seam(name, anns) else test_only).append(sym)
        else:
            dead.append(sym)

    for cls_name in sorted(main_classes):
        cls = main_classes[cls_name]
        if is_compiler_synthetic_class(cls) or is_compile_time_inlined_container(cls):
            continue
        if cls_name not in prod_live_classes:
            inner = cls.self_inner_entry
            if inner is not None and inner[0] in main_classes and inner[0] not in prod_live_classes:
                continue
            classify(f"class {cls_name}", cls_name.rsplit("/", 1)[-1], cls.annotations, cls_name in test_live_classes)
            continue

        for m in sorted(cls.methods, key=lambda item: (item.name, item.descriptor)):
            key = (cls_name, m.name, m.descriptor)
            if (
                key in prod_live_methods
                or m.name == "<clinit>"
                or (m.access_flags & (ACC_SYNTHETIC | ACC_BRIDGE | ACC_ABSTRACT)) != 0
                or is_utility_private_ctor(cls, m)
                or is_kotlin_default_ctor_overload(cls, m)
                or is_kotlin_backing_field_accessor_for_live_field(cls, m, prod_live_fields)
            ):
                continue
            classify(f"method {cls_name}.{m.name}:{m.descriptor}", m.name, m.annotations, key in test_live_methods)

        is_iface = (cls.access_flags & ACC_INTERFACE) != 0
        for f in sorted(cls.fields, key=lambda item: (item.name, item.descriptor)):
            key = (cls_name, f.name, f.descriptor)
            is_static_final = (f.access_flags & (ACC_STATIC | ACC_FINAL)) == (ACC_STATIC | ACC_FINAL)
            if (
                key in prod_live_fields
                or is_iface
                or (f.access_flags & (ACC_SYNTHETIC | ACC_ENUM)) != 0
                or f.name in ("serialVersionUID", "$stable")
                or (is_static_final and f.constant_value is not None)
                or (
                    is_static_final
                    and (f.name == "Companion" or (f.name == "INSTANCE" and f.descriptor == f"L{cls_name};"))
                )
            ):
                continue
            classify(f"field {cls_name}.{f.name}:{f.descriptor}", f.name, f.annotations, key in test_live_fields)

    return AuditResult(
        audited_classes=len(main_classes),
        dead=tuple(sorted(dead)),
        test_only=tuple(sorted(test_only)),
        exempt_test_seams=tuple(sorted(exempt_test_seams)),
    )
