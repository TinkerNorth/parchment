# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Check the release AAR payload and package purity of Kotlin companion modules."""

from __future__ import annotations

import importlib.util
import io
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET


def _bootstrap_parchment_verify() -> None:
    if "parchment_verify" in sys.modules:
        return
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise ImportError(f"Cannot load parchment_verify package from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


def _load_sibling(module_name: str):
    if module_name in sys.modules:
        return sys.modules[module_name]
    path = Path(__file__).resolve().with_name(f"{module_name}.py")
    spec = importlib.util.spec_from_file_location(module_name, path)
    if spec is None or spec.loader is None:
        raise ImportError(f"Cannot load {module_name} from {path}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules[module_name] = mod
    spec.loader.exec_module(mod)
    return mod


_bootstrap_parchment_verify()

from parchment_verify.archives import (  # noqa: E402
    FORBIDDEN_LINT_PREFIXES,
    ISSUE_REGISTRY_SERVICE,
    open_verified_zip as _open_verified_zip,
    verify_lint_jar_bytes,
    verify_zip_entries,
)
from parchment_verify.classfile import (  # noqa: E402
    extract_public_classes_from_jar_bytes,
    parse_class_structure as _parse_classfile,
)

_check_aar_extras = _load_sibling("check_aar_extras")
_wildcard_to_regex = _check_aar_extras._wildcard_to_regex
extract_jar_class_methods = _check_aar_extras.extract_jar_class_methods
parse_hrf_profile = _check_aar_extras.parse_hrf_profile
verify_profile_rules_against_bytecode = _check_aar_extras.verify_profile_rules_against_bytecode


ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
AAR_METADATA = "META-INF/com/android/build/gradle/aar-metadata.properties"
OPTIONAL_AAR_ENTRIES = frozenset({"proguard.txt", "baseline-prof.txt", "startup-prof.txt", "lint.jar"})
SETTINGS = {
    "compose": ("mobi.parchment.compose.library", "24", 1),
    "compose-native": ("mobi.parchment.compose.lazy", "24", 1),
    "coroutines": ("mobi.parchment.coroutines", "21", 0),
}
ALLOWED_PACKAGE_PREFIXES = {
    "compose": ("mobi/parchment/compose/",),
    "compose-native": ("mobi/parchment/compose/lazy/",),
    "coroutines": ("mobi/parchment/coroutines/",),
}
FORBIDDEN_CLASS_PREFIXES = {
    "compose": (
        "mobi/parchment/compose/lazy/",
        "mobi/parchment/compose/Gallery",
        "mobi/parchment/compose/ShelfConsumerActivity",
        "mobi/parchment/compose/LazyMosaic",
    ),
    "compose-native": (
        "mobi/parchment/compose/Gallery",
        "mobi/parchment/compose/ShelfConsumerActivity",
        "mobi/parchment/measurement/",
    ),
    "coroutines": (),
}
REQUIRED_PUBLIC_CLASSES = {
    "compose": frozenset(
        {
            "mobi/parchment/compose/CarouselStyle",
            "mobi/parchment/compose/ParallaxLayers",
            "mobi/parchment/compose/ParchmentCarouselKt",
            "mobi/parchment/compose/ParchmentGridKt",
            "mobi/parchment/compose/ParchmentJustifiedGridKt",
            "mobi/parchment/compose/ParchmentListKt",
            "mobi/parchment/compose/ParchmentMasonryGridKt",
            "mobi/parchment/compose/ParchmentParallaxKt",
            "mobi/parchment/compose/ParchmentPatternGridKt",
            "mobi/parchment/compose/ParchmentShelfKt",
            "mobi/parchment/compose/ShelfStateKt",
        }
    ),
    "compose-native": frozenset(
        {
            "mobi/parchment/compose/lazy/LazyParchmentCarouselKt",
            "mobi/parchment/compose/lazy/LazyParchmentGridKt",
            "mobi/parchment/compose/lazy/LazyParchmentListKt",
            "mobi/parchment/compose/lazy/LazyParchmentMasonryGridKt",
            "mobi/parchment/compose/lazy/LazyParchmentPagerKt",
            "mobi/parchment/compose/lazy/LazyParchmentPatternKt",
            "mobi/parchment/compose/lazy/ParchmentState",
            "mobi/parchment/compose/lazy/ParchmentStateKt",
        }
    ),
    "coroutines": frozenset(
        {
            "mobi/parchment/coroutines/AsyncListAdapterAwaitKt",
            "mobi/parchment/coroutines/CheckedItemsFlowKt",
            "mobi/parchment/coroutines/ScrollAwaitKt",
            "mobi/parchment/coroutines/ViewportFlowKt",
            "mobi/parchment/coroutines/WorkingRangeEvent",
            "mobi/parchment/coroutines/WorkingRangeFlowKt",
        }
    ),
}
_FORBIDDEN_TEST_SEGMENTS = frozenset({"test", "androidTest", "testing"})
_FORBIDDEN_CLASS_SIMPLE_RE = re.compile(r"^(?:R|BuildConfig|.*(?:Test|Probe))$")
HOST_LAYOUTS = {
    "ParchmentShelf": "compose_shelf",
    "ParchmentList": "parchment_compose_list",
    "ParchmentGrid": "parchment_compose_grid",
    "ParchmentPatternGrid": "parchment_compose_pattern_grid",
    "ParchmentMasonryGrid": None,
    "ParchmentJustifiedGrid": None,
    "ParchmentCarousel": None,
    "ParchmentParallax": "parchment_compose_pair",
}


def verify_entries(archive, expected, optional=()):
    return verify_zip_entries(archive, expected, optional)


def verify_manifest(data, module, package, minimum):
    root = ET.fromstring(data)
    if root.tag != "manifest" or root.attrib != {"package": package}:
        raise ValueError(f"Unexpected {module} manifest attributes")
    if len(root) != 1 or root[0].tag != "uses-sdk" or len(root[0]):
        raise ValueError(f"Unexpected {module} manifest contents")
    if any(text.strip() for text in root.itertext()):
        raise ValueError(f"Unexpected {module} manifest text")
    if root[0].attrib != {ANDROID + "minSdkVersion": minimum}:
        raise ValueError(f"Unexpected {module} SDK requirements")


def _validate_companion_class_owner(owner: str, module: str) -> None:
    allowed = ALLOWED_PACKAGE_PREFIXES[module]
    if not any(owner.startswith(prefix) for prefix in allowed):
        raise ValueError(f"Class {owner!r} in {module} is outside allowed packages {allowed}")
    forbidden = FORBIDDEN_CLASS_PREFIXES[module]
    if any(owner.startswith(prefix) for prefix in forbidden):
        raise ValueError(f"Class {owner!r} in {module} matches forbidden prefix")
    parts = owner.split("/")
    if any(seg in _FORBIDDEN_TEST_SEGMENTS for seg in parts[:-1]):
        raise ValueError(f"Class {owner!r} in {module} belongs to a forbidden test package")
    outer_simple = parts[-1].split("$", 1)[0]
    if _FORBIDDEN_CLASS_SIMPLE_RE.fullmatch(outer_simple):
        raise ValueError(f"Class {owner!r} in {module} is a forbidden generated/test/probe class")


def verify_classes(data, module):
    """Verify package purity, bytecode owner alignment, Kotlin metadata, and public API anchors."""
    if module not in SETTINGS:
        raise ValueError(f"Unknown companion: {module}")
    metadata = f"META-INF/parchment-{module}.kotlin_module"
    label = f"parchment-{module}.aar!/classes.jar"
    stream = io.BytesIO(data)
    stream.name = label
    class_entries: list[str] = []
    known_classes: set[str] = set()
    has_metadata = False

    with _open_verified_zip(stream, label) as jar:
        for item in jar.infolist():
            name = item.filename
            if item.is_dir():
                if item.file_size:
                    raise ValueError(f"Non-empty directory entry in {label}: {name!r}")
                parts = name[:-1].split("/")
                if "\\" in name or ":" in name or any(part in ("", ".", "..") for part in parts):
                    raise ValueError(f"Malformed directory entry in {label}: {name!r}")
                continue
            if name == metadata:
                has_metadata = True
                if not jar.read(metadata):
                    raise ValueError(f"Empty Kotlin metadata for {module}")
            elif name.endswith(".class"):
                class_entries.append(name)
            else:
                raise ValueError(f"Unexpected non-class file in {label}: {name!r}")

        if not has_metadata:
            raise ValueError(f"Missing Kotlin metadata {metadata!r} in {label}")
        if not class_entries:
            raise ValueError(f"No .class entries found in {label}")

        for name in class_entries:
            owner, _, _ = _parse_classfile(jar.read(name), f"{label}!/{name}")
            if f"{owner}.class" != name:
                raise ValueError(f"Wrong class in {name}: {owner}")
            _validate_companion_class_owner(owner, module)
            known_classes.add(owner)

    public_classes = extract_public_classes_from_jar_bytes(data, label=label)
    if not public_classes:
        raise ValueError(f"No public classes found in {label}")
    missing_anchors = REQUIRED_PUBLIC_CLASSES[module] - public_classes
    if missing_anchors:
        raise ValueError(
            f"Missing required public anchor classes in {label}: {sorted(missing_anchors)}"
        )
    return frozenset(known_classes)


def verify_proguard(data, module):
    if b"\x00" in data:
        raise ValueError(f"{module} proguard.txt contains NUL bytes")
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{module} proguard.txt is not valid UTF-8") from error
    directives = [
        line.strip()
        for line in text.splitlines()
        if line.strip() and not line.strip().startswith("#")
    ]
    if not directives:
        raise ValueError(f"{module} proguard.txt contains no active ProGuard/R8 rules")
    if not directives[0].startswith("-"):
        raise ValueError(f"{module} proguard.txt does not start with a ProGuard option: {directives[0]!r}")
    checkout_rules = ROOT / module / "consumer-rules.pro"
    if checkout_rules.is_file() and data != checkout_rules.read_bytes():
        raise ValueError(f"Staged {module} consumer ProGuard rules differ from checkout")


def verify_profile(data, filename, module, known_classes, *, class_methods=None, classes_jar_bytes=None):
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{module} {filename} is not valid UTF-8") from error
    rules = parse_hrf_profile(text, source_file=f"{module} {filename}")
    classes_label = f"parchment-{module}.aar!/classes.jar"
    if class_methods is None and classes_jar_bytes is not None:
        class_methods = extract_jar_class_methods(classes_jar_bytes, classes_label)
    if class_methods is not None:
        verify_profile_rules_against_bytecode(
            rules,
            class_methods,
            classes_label=classes_label,
        )
        return
    for rule in rules:
        if not rule.class_descriptor.startswith("Lmobi/parchment/"):
            raise ValueError(
                f"{rule.source_file}:{rule.line_number}: Profile rule targets disallowed package "
                f"{rule.class_descriptor!r}"
            )
        if rule.is_wildcard:
            pattern = _wildcard_to_regex(rule.internal_name)
            if not any(pattern.fullmatch(cls_name) for cls_name in known_classes):
                raise ValueError(
                    f"{rule.source_file}:{rule.line_number}: Wildcard rule "
                    f"{rule.class_descriptor!r} matched zero classes in {classes_label}"
                )
        elif rule.internal_name not in known_classes:
            raise ValueError(
                f"{rule.source_file}:{rule.line_number}: Stale profile rule references missing "
                f"class {rule.internal_name!r}"
            )


def verify_lint_jar(data, module):
    verify_lint_jar_bytes(data, f"{module} lint.jar")


def _parse_values_xml(data: bytes, label: str) -> dict[tuple[str, str], object]:
    root = ET.fromstring(data)
    if root.tag != "resources":
        raise ValueError(f"Unexpected root tag in {label}: {root.tag!r}")
    entries: dict[tuple[str, str], object] = {}
    for child in root:
        kind = child.tag
        name = child.get("name", "")
        if kind not in ("string", "plurals") or not name:
            raise ValueError(f"Unexpected resource element <{kind} name={name!r}> in {label}")
        if not name.startswith("parchment_"):
            raise ValueError(f"Unprefixed resource {kind}/{name} in {label} (must start with 'parchment_')")
        key = (kind, name)
        if key in entries:
            raise ValueError(f"Duplicate resource {kind}/{name} in {label}")
        if kind == "string":
            entries[key] = child.text or ""
        else:
            items = tuple(sorted((item.get("quantity", ""), item.text or "") for item in child))
            entries[key] = items
    return entries


def verify_resources(archive, module, layouts, values_source: Path | None = None):
    symbols = set()
    for name in layouts:
        source = ROOT / module / "src/main" / name
        data = archive.read(name)
        if data != source.read_bytes():
            raise ValueError(f"Staged layout differs from checkout: {name}")
        symbols.add(f"int layout {source.stem} 0x0")
        for element in ET.fromstring(data).iter():
            identifier = element.get(ANDROID + "id", "")
            if identifier.startswith("@+id/"):
                symbols.add(f"int id {identifier.removeprefix('@+id/')} 0x0")
    if values_source is not None:
        expected_values = _parse_values_xml(values_source.read_bytes(), str(values_source))
        actual_values = _parse_values_xml(archive.read("res/values/values.xml"), f"{module} res/values/values.xml")
        if actual_values != expected_values:
            raise ValueError(f"Staged {module} res/values/values.xml differs from checkout")
        for kind, name in expected_values:
            symbols.add(f"int {kind} {name} 0x0")
    if sorted(archive.read("R.txt").decode().splitlines()) != sorted(symbols):
        raise ValueError(f"Unexpected {module} resource symbols")


def verify_payload(library, module):
    if module not in SETTINGS:
        raise ValueError(f"Unknown companion: {module}")
    layouts = {f"res/layout/{name}.xml" for name in HOST_LAYOUTS.values() if name and module == "compose"}
    strings_xml = ROOT / module / "src/main/res/values/strings.xml"
    values_source = strings_xml if strings_xml.is_file() else None
    with _open_verified_zip(library) as archive:
        required_entries = {"AndroidManifest.xml", "classes.jar", "R.txt", AAR_METADATA, *layouts}
        if values_source is not None:
            required_entries.add("res/values/values.xml")
        if (ROOT / module / "consumer-rules.pro").is_file():
            required_entries.add("proguard.txt")
        optional_present = verify_entries(
            archive,
            required_entries,
            optional=OPTIONAL_AAR_ENTRIES - required_entries,
        )
        package, minimum, minor = SETTINGS[module]
        verify_manifest(archive.read("AndroidManifest.xml"), module, package, minimum)
        expected = (
            "aarFormatVersion=1.0",
            "aarMetadataVersion=1.0",
            "minCompileSdk=37",
            f"minCompileMinorSdk={minor}",
            "minCompileSdkExtension=0",
            "minAndroidGradlePluginVersion=1.0.0",
            "coreLibraryDesugaringEnabled=false",
        )
        if sorted(archive.read(AAR_METADATA).decode().splitlines()) != sorted(expected):
            raise ValueError(f"Unexpected {module} AAR metadata")
        verify_resources(archive, module, layouts, values_source=values_source)
        classes_bytes = archive.read("classes.jar")
        known_classes = verify_classes(classes_bytes, module)
        if "proguard.txt" in required_entries or "proguard.txt" in optional_present:
            verify_proguard(archive.read("proguard.txt"), module)
        class_methods = (
            extract_jar_class_methods(classes_bytes, f"parchment-{module}.aar!/classes.jar")
            if any(name in optional_present for name in ("baseline-prof.txt", "startup-prof.txt"))
            else None
        )
        for profile_name in ("baseline-prof.txt", "startup-prof.txt"):
            if profile_name in optional_present:
                verify_profile(
                    archive.read(profile_name),
                    profile_name,
                    module,
                    known_classes,
                    class_methods=class_methods,
                    classes_jar_bytes=classes_bytes,
                )
        if "lint.jar" in optional_present:
            verify_lint_jar(archive.read("lint.jar"), module)
