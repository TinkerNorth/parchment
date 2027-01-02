# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Bytecode-level test-hygiene audits (shadowed JUnit lifecycle, dead helpers, Android reachability)."""

from __future__ import annotations

from collections import defaultdict, deque
from collections.abc import Sequence
from pathlib import Path
import re

from parchment_verify.classfile import (
    ACC_ABSTRACT,
    ACC_BRIDGE,
    ACC_FINAL,
    ACC_PRIVATE,
    ACC_STATIC,
    ACC_SYNTHETIC,
    AnnotationEntry,
    ParsedClass,
    ParsedMethod,
    extract_descriptor_class_names,
    is_generated_android_class,
    parse_classfile,
)

DEFAULT_BYTECODE_MODULES: tuple[str, ...] = (
    "library",
    "recyclerview",
    "adpf",
    "layout-compiler",
    "lint",
    "sample",
    "benchmark",
    "compose",
    "compose-native",
    "coroutines",
    "examples/compose/showcase",
    "examples/compose/benchmark-compose",
    "checks/paging",
    "checks/mosaic-trial",
    "examples/compose",
)

_JUNIT_LIFECYCLE_DESCS = frozenset(
    {
        "Lorg/junit/Test;",
        "Lorg/junit/Before;",
        "Lorg/junit/After;",
        "Lorg/junit/BeforeClass;",
        "Lorg/junit/AfterClass;",
    }
)
_JUNIT_AND_ROBO_EXEMPT_METHOD_DESCS = _JUNIT_LIFECYCLE_DESCS | frozenset(
    {
        "Lorg/junit/Rule;",
        "Lorg/junit/ClassRule;",
        "Lorg/junit/runners/Parameterized$Parameters;",
        "Lorg/robolectric/annotation/Implementation;",
        "Lorg/robolectric/annotation/Resetter;",
        "Lorg/junit/jupiter/api/Test;",
        "Lorg/junit/jupiter/api/BeforeEach;",
        "Lorg/junit/jupiter/api/AfterEach;",
        "Lorg/junit/jupiter/api/BeforeAll;",
        "Lorg/junit/jupiter/api/AfterAll;",
    }
)
_TEST_FIELD_EXEMPT_DESCS = frozenset(
    {
        "Lorg/junit/Rule;",
        "Lorg/junit/ClassRule;",
        "Lorg/robolectric/annotation/RealObject;",
        "Lorg/mockito/Mock;",
        "Lorg/mockito/Captor;",
        "Lorg/mockito/InjectMocks;",
    }
)
_SERIALIZATION_METHODS = frozenset(
    {
        ("writeObject", "(Ljava/io/ObjectOutputStream;)V"),
        ("readObject", "(Ljava/io/ObjectInputStream;)V"),
        ("readObjectNoData", "()V"),
        ("writeReplace", "()Ljava/lang/Object;"),
        ("readResolve", "()Ljava/lang/Object;"),
    }
)
_DATA_CLASS_COMPONENT_RE = re.compile(r"^component[1-9]\d*(?:-[A-Za-z0-9_-]+)?$")
_DATA_CLASS_COPY_RE = re.compile(r"^copy(?:\$default|-[A-Za-z0-9_-]+(?:\$default)?)?$")
_ANDROID_RUNTIME_PREFIXES = ("android/", "dalvik/", "org/robolectric/", "androidx/")
_NON_ANDROID_RUNTIME_EXACT = frozenset(
    {
        "org/robolectric/RobolectricTestRunner",
        "org/robolectric/annotation/Config",
        "androidx/test/ext/junit/runners/AndroidJUnit4",
        "androidx/compose/runtime/internal/StabilityInferred",
        "androidx/compose/runtime/Immutable",
        "androidx/compose/runtime/Stable",
    }
)


def discover_repo_bytecode_dirs(repo_root: Path) -> tuple[list[Path], list[Path]]:
    """Discover compiled main and test class directories produced by android-gates.sh."""
    main_dirs: list[Path] = []
    test_dirs: list[Path] = []
    for mod in DEFAULT_BYTECODE_MODULES:
        mod_dir = repo_root / mod
        if not mod_dir.is_dir():
            continue
        for rel in (
            "build/intermediates/javac/debug/compileDebugJavaWithJavac/classes",
            "build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes",
            "build/tmp/kotlin-classes/debug",
            "build/classes/java/main",
            "build/classes/kotlin/main",
        ):
            p = mod_dir / rel
            if p.is_dir():
                main_dirs.append(p)
        for rel in (
            "build/intermediates/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes",
            "build/intermediates/built_in_kotlinc/debugUnitTest/compileDebugUnitTestKotlin/classes",
            "build/tmp/kotlin-classes/debugUnitTest",
            "build/classes/java/test",
            "build/classes/kotlin/test",
            "build/intermediates/built_in_kotlinc/debugAndroidTest/compileDebugAndroidTestKotlin/classes",
            "build/tmp/kotlin-classes/debugAndroidTest",
        ):
            p = mod_dir / rel
            if p.is_dir():
                test_dirs.append(p)
    return main_dirs, test_dirs


def load_classes_from_dirs(dirs: Sequence[Path]) -> dict[str, ParsedClass]:
    loaded: dict[str, ParsedClass] = {}
    for directory in dirs:
        if not directory.is_dir():
            continue
        for cls_file in sorted(directory.rglob("*.class")):
            if cls_file.name in ("package-info.class", "module-info.class"):
                continue
            parsed = parse_classfile(cls_file.read_bytes(), str(cls_file), parse_code=True, parse_annotations=True)
            loaded[parsed.internal_name] = parsed
    return loaded


def _has_ann(anns: Sequence[AnnotationEntry], descriptors: frozenset[str]) -> bool:
    return any(ann.descriptor in descriptors for ann in anns)


def _is_android_runtime_class(internal_name: str) -> bool:
    if internal_name in _NON_ANDROID_RUNTIME_EXACT or internal_name.startswith("androidx/annotation/"):
        return False
    return internal_name.startswith(_ANDROID_RUNTIME_PREFIXES)


def compute_classes_touching_android(
    test_classes: dict[str, ParsedClass],
    main_classes: dict[str, ParsedClass],
) -> set[str]:
    """Compute which test classes transitively reference Android/Robolectric/AndroidX runtime classes."""
    universe: dict[str, ParsedClass] = {**main_classes, **test_classes}
    direct_android: set[str] = set()
    edges: dict[str, set[str]] = {}
    for cls_name, cls in universe.items():
        refs: set[str] = set(cls.interfaces)
        if cls.super_name:
            refs.add(cls.super_name)
        for ann in cls.annotations:
            if ann.descriptor not in ("Lorg/junit/runner/RunWith;", "Lorg/robolectric/annotation/Config;"):
                refs.update(extract_descriptor_class_names(ann.descriptor))
                refs.update(ann.class_refs)
        for f in cls.fields:
            refs.update(extract_descriptor_class_names(f.descriptor))
            for ann in f.annotations:
                refs.update(extract_descriptor_class_names(ann.descriptor))
                refs.update(ann.class_refs)
        for m in cls.methods:
            refs.update(extract_descriptor_class_names(m.descriptor))
            refs.update(m.exceptions)
            for ann in m.annotations:
                refs.update(extract_descriptor_class_names(ann.descriptor))
                refs.update(ann.class_refs)
            refs.update(m.bytecode_refs.class_refs)
            for owner, _mn, md in m.bytecode_refs.method_refs:
                refs.add(owner)
                refs.update(extract_descriptor_class_names(md))
            for owner, _fn, fd in m.bytecode_refs.field_refs:
                refs.add(owner)
                refs.update(extract_descriptor_class_names(fd))

        if any(_is_android_runtime_class(r) for r in refs):
            direct_android.add(cls_name)
        edges[cls_name] = {r for r in refs if r in universe}

    for cls_name, cls in universe.items():
        if "$" in cls_name:
            outer = cls_name.split("$", 1)[0]
            if outer in edges:
                edges[outer].add(cls_name)
        inner = cls.self_inner_entry
        if inner is not None and inner[0] and inner[0] in edges:
            edges[inner[0]].add(cls_name)

    reverse_edges: dict[str, set[str]] = defaultdict(set)
    for src, dsts in edges.items():
        for dst in dsts:
            reverse_edges[dst].add(src)

    touches_android: set[str] = set(direct_android)
    queue = deque(direct_android)
    while queue:
        cur = queue.popleft()
        for caller in reverse_edges.get(cur, ()):
            if caller not in touches_android:
                touches_android.add(caller)
                queue.append(caller)
    return touches_android


def audit_shadowed_junit_methods(
    test_classes: dict[str, ParsedClass],
    main_classes: dict[str, ParsedClass],
) -> tuple[str, ...]:
    universe = {**main_classes, **test_classes}
    methods_by_class = {name: {(m.name, m.descriptor): m for m in cls.methods} for name, cls in universe.items()}
    findings: list[str] = []
    for cls_name in sorted(test_classes):
        cls = test_classes[cls_name]
        if is_generated_android_class(cls_name) or (cls.access_flags & ACC_SYNTHETIC) != 0:
            continue
        ancestors: list[str] = []
        seen: set[str] = {cls_name}
        cur = cls.super_name
        while cur and cur in universe and cur not in seen:
            seen.add(cur)
            ancestors.append(cur)
            cur = universe[cur].super_name
        if not ancestors:
            continue
        for m in sorted(cls.methods, key=lambda item: (item.name, item.descriptor)):
            if m.name in ("<init>", "<clinit>") or (m.access_flags & (ACC_SYNTHETIC | ACC_BRIDGE | ACC_ABSTRACT)) != 0:
                continue
            sub_is_junit = _has_ann(m.annotations, _JUNIT_LIFECYCLE_DESCS)
            for anc in ancestors:
                base_m = methods_by_class[anc].get((m.name, m.descriptor))
                if base_m is None or (base_m.access_flags & ACC_ABSTRACT) != 0:
                    continue
                if sub_is_junit or _has_ann(base_m.annotations, _JUNIT_LIFECYCLE_DESCS):
                    findings.append(f"{cls_name}.{m.name}:{m.descriptor} shadows {anc}")
                    break
    return tuple(sorted(findings))


def _is_kotlin_test_backing_field_accessor(
    cls: ParsedClass,
    method: ParsedMethod,
    read_fields: set[tuple[str, str, str]],
) -> bool:
    if not cls.has_kotlin_metadata:
        return False
    name = method.name.split("-", 1)[0]
    if not (name.startswith(("get", "set", "is")) and len(name) > 2):
        return False
    refs = method.bytecode_refs
    accessed = refs.field_reads | refs.field_writes
    if refs.method_refs or len(accessed) != 1:
        return False
    owner, fn, fd = next(iter(accessed))
    return owner == cls.internal_name and (owner, fn, fd) in read_fields


def audit_dead_test_bytecode(test_classes: dict[str, ParsedClass]) -> list[str]:
    """Find private helper methods and private non-constant fields in test bytecode with 0 call/read sites."""
    method_callers: dict[tuple[str, str, str], set[tuple[str, str, str]]] = defaultdict(set)
    field_readers: set[tuple[str, str, str]] = set()
    for cls_name, cls in test_classes.items():
        for m in cls.methods:
            caller = (cls_name, m.name, m.descriptor)
            for ref in m.bytecode_refs.method_refs:
                method_callers[ref].add(caller)
            field_readers.update(m.bytecode_refs.field_reads)

    dead: list[str] = []
    for cls_name in sorted(test_classes):
        cls = test_classes[cls_name]
        if (
            is_generated_android_class(cls_name)
            or (cls.access_flags & ACC_SYNTHETIC) != 0
            or (cls.kotlin_metadata is not None and cls.kotlin_metadata.is_synthetic_class)
        ):
            continue
        simple = cls_name.rsplit("/", 1)[-1]
        if any(part[:1].isdigit() for part in simple.split("$")[1:]):
            continue
        is_data = (
            cls.has_kotlin_metadata
            and any(_DATA_CLASS_COMPONENT_RE.match(m.name) for m in cls.methods)
            and any(m.name == "equals" for m in cls.methods)
        )

        for m in sorted(cls.methods, key=lambda item: (item.name, item.descriptor)):
            if (
                (m.access_flags & ACC_PRIVATE) == 0
                or m.name in ("<init>", "<clinit>")
                or (m.access_flags & (ACC_SYNTHETIC | ACC_BRIDGE)) != 0
                or (m.name, m.descriptor) in _SERIALIZATION_METHODS
                or _has_ann(m.annotations, _JUNIT_AND_ROBO_EXEMPT_METHOD_DESCS)
                or (cls.kotlin_metadata is not None and cls.kotlin_metadata.is_method_inline(m.name, m.descriptor))
                or (cls.has_kotlin_metadata and m.name.endswith("$delegate"))
                or (is_data and (_DATA_CLASS_COMPONENT_RE.match(m.name) or _DATA_CLASS_COPY_RE.match(m.name)))
                or _is_kotlin_test_backing_field_accessor(cls, m, field_readers)
            ):
                continue
            key = (cls_name, m.name, m.descriptor)
            if not (method_callers.get(key, set()) - {key}):
                dead.append(f"method {cls_name}.{m.name}:{m.descriptor}")

        for f in sorted(cls.fields, key=lambda item: (item.name, item.descriptor)):
            is_const = (f.access_flags & (ACC_STATIC | ACC_FINAL)) == (ACC_STATIC | ACC_FINAL) and f.constant_value is not None
            if (
                (f.access_flags & ACC_PRIVATE) == 0
                or (f.access_flags & ACC_SYNTHETIC) != 0
                or f.name in ("serialVersionUID", "$stable", "Companion")
                or is_const
                or _has_ann(f.annotations, _TEST_FIELD_EXEMPT_DESCS)
            ):
                continue
            if (cls_name, f.name, f.descriptor) not in field_readers:
                dead.append(f"field {cls_name}.{f.name}:{f.descriptor}")
    return dead
