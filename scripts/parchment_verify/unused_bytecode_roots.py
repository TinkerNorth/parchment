# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Root symbol classifiers, Kotlin/Android/ProGuard exemptions, and class hierarchy helpers."""

from __future__ import annotations

from collections.abc import Sequence
import re

from parchment_verify.classfile import (
    ACC_BRIDGE,
    ACC_FINAL,
    ACC_MODULE,
    ACC_NATIVE,
    ACC_PRIVATE,
    ACC_PROTECTED,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
    AnnotationEntry,
    ParsedClass,
    ParsedField,
    ParsedMethod,
    is_generated_android_class,
)
from parchment_verify.unused_bytecode_io import ProguardRule, proguard_pattern_matches

RESTRICT_TO_DESC = "Landroidx/annotation/RestrictTo;"
INTERNAL_RESTRICT_SCOPES = frozenset({"LIBRARY", "LIBRARY_GROUP", "LIBRARY_GROUP_PREFIX"})
TEST_RESTRICT_SCOPES = frozenset({"TESTS"})
VISIBLE_FOR_TESTING_DESCS = frozenset(
    {
        "Landroidx/annotation/VisibleForTesting;",
        "Lcom/google/common/annotations/VisibleForTesting;",
        "Lorg/jetbrains/annotations/VisibleForTesting;",
    }
)
KEEP_DESCS = frozenset(
    {
        "Landroidx/annotation/Keep;",
        "Lcom/google/errorprone/annotations/Keep;",
    }
)
PREVIEW_DESCS = frozenset({"Landroidx/compose/ui/tooling/preview/Preview;"})
TEST_SEAM_NAME_RE = re.compile(r"(?:ForTest|ForTesting|TestingOnly)(?:\$[A-Za-z0-9_]+)?$")
DATA_CLASS_COMPONENT_RE = re.compile(r"^component[1-9]\d*(?:-[A-Za-z0-9_-]+)?$")
DATA_CLASS_COPY_RE = re.compile(r"^copy(?:\$default|-[A-Za-z0-9_-]+(?:\$default)?)?$")
DEFAULT_CTOR_MARKER_DESC = "Lkotlin/jvm/internal/DefaultConstructorMarker;"
SERIALIZATION_METHODS = frozenset(
    {
        ("writeObject", "(Ljava/io/ObjectOutputStream;)V"),
        ("readObject", "(Ljava/io/ObjectInputStream;)V"),
        ("readObjectNoData", "()V"),
        ("writeReplace", "()Ljava/lang/Object;"),
        ("readResolve", "()Ljava/lang/Object;"),
    }
)
OBJECT_OVERRIDE_SIGNATURES = frozenset(
    {
        ("equals", "(Ljava/lang/Object;)Z"),
        ("hashCode", "()I"),
        ("toString", "()Ljava/lang/String;"),
        ("clone", "()Ljava/lang/Object;"),
        ("finalize", "()V"),
    }
)
ENUM_SYNTHETIC_METHODS = frozenset({"values", "valueOf", "$values", "getEntries"})
KOTLIN_VALUE_CLASS_METHODS = frozenset(
    {
        "box-impl",
        "unbox-impl",
        "constructor-impl",
        "equals-impl",
        "equals-impl0",
        "hashCode-impl",
        "toString-impl",
    }
)
ANDROID_VIEW_XML_CTORS = frozenset(
    {
        "(Landroid/content/Context;)V",
        "(Landroid/content/Context;Landroid/util/AttributeSet;)V",
        "(Landroid/content/Context;Landroid/util/AttributeSet;I)V",
        "(Landroid/content/Context;Landroid/util/AttributeSet;II)V",
    }
)
PARCELABLE_METHODS = frozenset(
    {
        ("describeContents", "()I"),
        ("writeToParcel", "(Landroid/os/Parcel;I)V"),
    }
)
LINT_DETECTOR_SUPERS = frozenset(
    {
        "com/android/tools/lint/detector/api/Detector",
        "com/android/tools/lint/detector/api/ResourceXmlDetector",
        "com/android/tools/lint/detector/api/LayoutDetector",
        "com/android/tools/lint/detector/api/Category",
    }
)
GRADLE_ENTRY_SUPERS = frozenset(
    {
        "org/gradle/api/Plugin",
        "org/gradle/api/DefaultTask",
        "org/gradle/api/Task",
    }
)


def has_annotation(annotations: Sequence[AnnotationEntry], descriptors: frozenset[str]) -> bool:
    return any(ann.descriptor in descriptors for ann in annotations)


def restrict_to_scopes(annotations: Sequence[AnnotationEntry]) -> frozenset[str]:
    return frozenset(
        const_name
        for ann in annotations
        if ann.descriptor == RESTRICT_TO_DESC
        for _enum_desc, const_name in ann.enum_values
    )


def is_test_seam(name: str, annotations: Sequence[AnnotationEntry]) -> bool:
    return (
        has_annotation(annotations, VISIBLE_FOR_TESTING_DESCS)
        or bool(restrict_to_scopes(annotations) & TEST_RESTRICT_SCOPES)
        or bool(TEST_SEAM_NAME_RE.search(name))
    )


def is_compiler_synthetic_class(cls: ParsedClass) -> bool:
    name = cls.internal_name
    simple = name.rsplit("/", 1)[-1]
    if (
        is_generated_android_class(name)
        or simple in ("package-info", "module-info", "ComposableSingletons")
        or simple.startswith("ComposableSingletons$")
        or simple.endswith(("$WhenMappings", "$DefaultImpls"))
        or any(part[:1].isdigit() for part in simple.split("$")[1:])
        or (cls.access_flags & (ACC_SYNTHETIC | ACC_MODULE)) != 0
    ):
        return True
    if cls.kotlin_metadata is not None and cls.kotlin_metadata.is_synthetic_class:
        return True
    inner = cls.self_inner_entry
    return bool(inner is not None and (inner[2] & ACC_SYNTHETIC) != 0)


def is_utility_private_ctor(cls: ParsedClass, method: ParsedMethod) -> bool:
    if method.name != "<init>" or method.descriptor != "()V" or (method.access_flags & ACC_PRIVATE) == 0:
        return False
    if any((f.access_flags & ACC_STATIC) == 0 for f in cls.fields):
        return False
    return all(
        m.name in ("<init>", "<clinit>")
        or (m.access_flags & ACC_STATIC) != 0
        or (m.name, m.descriptor) in OBJECT_OVERRIDE_SIGNATURES
        for m in cls.methods
    )


def is_kotlin_data_class(cls: ParsedClass) -> bool:
    if not cls.has_kotlin_metadata:
        return False
    method_names = {m.name for m in cls.methods}
    return "equals" in method_names and "hashCode" in method_names and any(
        DATA_CLASS_COMPONENT_RE.match(name) for name in method_names
    )


def is_kotlin_value_class(cls: ParsedClass) -> bool:
    if not cls.has_kotlin_metadata:
        return False
    method_names = {m.name for m in cls.methods}
    return "box-impl" in method_names and "unbox-impl" in method_names


def is_compile_time_inlined_container(cls: ParsedClass) -> bool:
    """True when class only holds inlined static-final constants and/or Kotlin inline functions."""
    has_inlined_member = False
    for f in cls.fields:
        if (f.access_flags & ACC_SYNTHETIC) != 0 or f.name == "$stable":
            continue
        if (f.access_flags & (ACC_STATIC | ACC_FINAL)) == (ACC_STATIC | ACC_FINAL) and f.constant_value is not None:
            has_inlined_member = True
            continue
        return False
    for m in cls.methods:
        if (
            m.name == "<clinit>"
            or (m.access_flags & (ACC_SYNTHETIC | ACC_BRIDGE)) != 0
            or is_utility_private_ctor(cls, m)
        ):
            continue
        if cls.kotlin_metadata is not None and cls.kotlin_metadata.is_method_inline(m.name, m.descriptor):
            has_inlined_member = True
            continue
        return False
    return has_inlined_member or (
        cls.kotlin_metadata is not None and cls.kotlin_metadata.kind == 2 and not cls.methods and not cls.fields
    )


def is_kotlin_default_ctor_overload(cls: ParsedClass, method: ParsedMethod) -> bool:
    if not cls.has_kotlin_metadata or method.name != "<init>" or method.descriptor != "()V":
        return False
    return any(other.name == "<init>" and DEFAULT_CTOR_MARKER_DESC in other.descriptor for other in cls.methods)


def is_kotlin_backing_field_accessor_for_live_field(
    cls: ParsedClass,
    method: ParsedMethod,
    live_fields: set[tuple[str, str, str]],
) -> bool:
    if not cls.has_kotlin_metadata:
        return False
    name = method.name
    suffix = cls.kotlin_metadata.mangled_module_suffix if cls.kotlin_metadata else None
    if suffix and name.endswith(suffix):
        name = name[: -len(suffix)]
    name = name.split("-", 1)[0]
    if not (name.startswith(("get", "set", "is")) and len(name) > 2):
        return False
    refs = method.bytecode_refs
    accessed = refs.field_reads | refs.field_writes
    if refs.method_refs or len(accessed) != 1:
        return False
    owner, fname, fdesc = next(iter(accessed))
    allowed_owners = {cls.internal_name}
    if cls.internal_name.endswith("$Companion"):
        allowed_owners.add(cls.internal_name[: -len("$Companion")])
    return owner in allowed_owners and (owner, fname, fdesc) in live_fields


def is_class_public_api(
    cls_name: str,
    all_classes: dict[str, ParsedClass],
    abi_classes: set[str],
    app_classes: set[str],
    cache: dict[str, bool],
    trail: frozenset[str] = frozenset(),
) -> bool:
    if cls_name in cache:
        return cache[cls_name]
    if cls_name in trail or cls_name not in all_classes:
        return False
    if cls_name in abi_classes:
        cache[cls_name] = True
        return True
    cls = all_classes[cls_name]
    if (
        cls_name in app_classes
        or is_compiler_synthetic_class(cls)
        or bool(restrict_to_scopes(cls.annotations) & (INTERNAL_RESTRICT_SCOPES | TEST_RESTRICT_SCOPES))
        or has_annotation(cls.annotations, VISIBLE_FOR_TESTING_DESCS)
        or (cls.kotlin_metadata is not None and not cls.kotlin_metadata.is_class_public_api())
    ):
        cache[cls_name] = False
        return False
    inner = cls.self_inner_entry
    if inner is not None:
        outer_cls, inner_name, inner_flags = inner
        if (
            not outer_cls
            or not inner_name
            or (inner_flags & ACC_SYNTHETIC) != 0
            or (inner_flags & (ACC_PUBLIC | ACC_PROTECTED)) == 0
        ):
            cache[cls_name] = False
            return False
        ok = is_class_public_api(outer_cls, all_classes, abi_classes, app_classes, cache, trail | {cls_name})
        cache[cls_name] = ok
        return ok
    ok = (cls.access_flags & ACC_PUBLIC) != 0
    cache[cls_name] = ok
    return ok


def _is_member_restricted(
    cls: ParsedClass,
    flags: int,
    name: str,
    annotations: Sequence[AnnotationEntry],
    class_is_public_api: bool,
) -> bool:
    return (
        not class_is_public_api
        or (flags & (ACC_PUBLIC | ACC_PROTECTED)) == 0
        or ((cls.access_flags & ACC_FINAL) != 0 and (flags & ACC_PROTECTED) != 0)
        or bool(restrict_to_scopes(annotations) & (INTERNAL_RESTRICT_SCOPES | TEST_RESTRICT_SCOPES))
        or is_test_seam(name, annotations)
    )


def is_method_public_api(
    cls: ParsedClass,
    method: ParsedMethod,
    class_is_public_api: bool,
    abi_methods: set[tuple[str, str, str]],
) -> bool:
    if (cls.internal_name, method.name, method.descriptor) in abi_methods:
        return True
    if method.name == "<clinit>" or (method.access_flags & (ACC_SYNTHETIC | ACC_BRIDGE)) != 0:
        return False
    if _is_member_restricted(cls, method.access_flags, method.name, method.annotations, class_is_public_api):
        return False
    return not (
        cls.kotlin_metadata is not None and cls.kotlin_metadata.is_method_non_public(method.name, method.descriptor)
    )


def is_field_public_api(
    cls: ParsedClass,
    field: ParsedField,
    class_is_public_api: bool,
    abi_fields: set[tuple[str, str, str]],
) -> bool:
    if (cls.internal_name, field.name, field.descriptor) in abi_fields:
        return True
    if (field.access_flags & ACC_SYNTHETIC) != 0:
        return False
    if _is_member_restricted(cls, field.access_flags, field.name, field.annotations, class_is_public_api):
        return False
    return not (
        cls.kotlin_metadata is not None and cls.kotlin_metadata.is_field_non_public(field.name, field.descriptor)
    )


def build_hierarchy(
    class_map: dict[str, ParsedClass],
) -> tuple[dict[str, set[str]], dict[str, set[str]], dict[str, set[str]]]:
    parents: dict[str, set[str]] = {}
    children: dict[str, set[str]] = {}
    for name, cls in class_map.items():
        ps = set(cls.interfaces)
        if cls.super_name:
            ps.add(cls.super_name)
        parents[name] = ps
        for p in ps:
            children.setdefault(p, set()).add(name)

    ancestors: dict[str, set[str]] = {}
    for name in class_map:
        seen: set[str] = set()
        stack = list(parents.get(name, ()))
        while stack:
            cur = stack.pop()
            if cur not in seen:
                seen.add(cur)
                stack.extend(parents.get(cur, ()))
        ancestors[name] = seen
    return parents, children, ancestors


def matches_proguard_class(cls_name: str, rule: ProguardRule, ancestors: dict[str, set[str]]) -> bool:
    if not proguard_pattern_matches(rule.class_pattern, cls_name):
        return False
    if rule.extends_pattern is None:
        return True
    return any(proguard_pattern_matches(rule.extends_pattern, anc) for anc in ancestors.get(cls_name, ()))


def proguard_keeps_member(
    cls: ParsedClass,
    member_name: str,
    member_flags: int,
    *,
    is_field: bool,
    proguard_rules: Sequence[ProguardRule],
    ancestors: dict[str, set[str]],
) -> bool:
    for rule in proguard_rules:
        if not matches_proguard_class(cls.internal_name, rule, ancestors):
            continue
        if not rule.member_patterns:
            if rule.keep_class:
                return True
            continue
        for pat in rule.member_patterns:
            if is_field:
                if ("CREATOR" in pat and member_name == "CREATOR") or "<fields>" in pat:
                    return True
            elif (
                ("native <methods>" in pat and (member_flags & ACC_NATIVE) != 0)
                or (
                    "public static <methods>" in pat
                    and (member_flags & (ACC_PUBLIC | ACC_STATIC)) == (ACC_PUBLIC | ACC_STATIC)
                )
                or ("<methods>" in pat and "native" not in pat and "static" not in pat)
                or ("<init>" in pat and member_name == "<init>")
            ):
                return True
    return False
