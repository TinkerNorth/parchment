# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Bytecode loading, root metadata parsers, and repo scope discovery."""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from dataclasses import dataclass
import io
from pathlib import Path
import posixpath
import re
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile

from parchment_verify.classfile import ParsedClass, parse_classfile

DEFAULT_ABI_DIR = Path("checks/abi/3.1.0")
DEFAULT_LEDGER = Path("checks/budgets/unused-bytecode-ledger.json")

_ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
_MANIFEST_COMPONENT_TAGS = frozenset(
    {
        "application",
        "activity",
        "activity-alias",
        "service",
        "receiver",
        "provider",
        "instrumentation",
    }
)

CORE_AUDITED_LIBRARY_MODULES: tuple[str, ...] = (
    "library",
    "recyclerview",
    "adpf",
    "layout-compiler",
    "lint",
)
COMPOSE_AUDITED_LIBRARY_MODULES: tuple[str, ...] = (
    "compose",
    "compose-native",
    "coroutines",
)
COMPOSE_AUDITED_APP_MODULES: tuple[str, ...] = ("examples/compose/showcase",)
CORE_EXTRA_CONSUMER_MODULES: tuple[str, ...] = ("sample", "benchmark")
COMPOSE_EXTRA_CONSUMER_MODULES: tuple[str, ...] = (
    "examples/compose/benchmark-compose",
    "checks/mosaic-trial",
    "examples/compose",
)
CORE_TEST_MODULES: tuple[str, ...] = (
    "library",
    "recyclerview",
    "adpf",
    "layout-compiler",
    "lint",
    "sample",
    "benchmark",
)
COMPOSE_TEST_MODULES: tuple[str, ...] = (
    "compose",
    "compose-native",
    "coroutines",
    "examples/compose/showcase",
    "examples/compose/benchmark-compose",
    "checks/paging",
    "checks/mosaic-trial",
    "examples/compose",
)

DEFAULT_AUDITED_LIBRARY_MODULES: tuple[str, ...] = (
    CORE_AUDITED_LIBRARY_MODULES + COMPOSE_AUDITED_LIBRARY_MODULES
)
DEFAULT_AUDITED_APP_MODULES: tuple[str, ...] = COMPOSE_AUDITED_APP_MODULES
DEFAULT_EXTRA_CONSUMER_MODULES: tuple[str, ...] = (
    CORE_EXTRA_CONSUMER_MODULES + COMPOSE_EXTRA_CONSUMER_MODULES
)
DEFAULT_TEST_MODULES: tuple[str, ...] = CORE_TEST_MODULES + COMPOSE_TEST_MODULES

VALID_SCOPES = frozenset({"all", "core", "compose"})


@dataclass(frozen=True)
class ProguardRule:
    class_pattern: str
    extends_pattern: str | None
    keep_class: bool
    member_patterns: tuple[str, ...]


def load_abi_roots(
    abi_dir: Path | None,
) -> tuple[set[str], set[tuple[str, str, str]], set[tuple[str, str, str]]]:
    abi_classes: set[str] = set()
    abi_methods: set[tuple[str, str, str]] = set()
    abi_fields: set[tuple[str, str, str]] = set()
    if abi_dir is None or not abi_dir.is_dir():
        return abi_classes, abi_methods, abi_fields

    field_mods = frozenset({"public", "protected", "static", "final", "volatile", "transient", "enum"})
    method_mods = frozenset({"public", "protected", "static", "abstract", "final", "native", "varargs"})
    for api_file in sorted(abi_dir.glob("*.api")):
        current_class: str | None = None
        for raw_line in api_file.read_text(encoding="utf-8").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("//") or line == "@kotlin.Metadata":
                continue
            if line == "}":
                current_class = None
                continue
            if line.endswith(" {"):
                tokens = line[:-2].split()
                for idx, tok in enumerate(tokens):
                    if tok in ("class", "interface", "@interface", "enum") and idx + 1 < len(tokens):
                        current_class = tokens[idx + 1]
                        abi_classes.add(current_class)
                        break
                continue
            if current_class is None:
                continue
            if line.startswith("field "):
                parts = line[6:].split()
                idx = 0
                while idx < len(parts) and parts[idx] in field_mods:
                    idx += 1
                if idx + 1 < len(parts):
                    abi_fields.add((current_class, parts[idx], parts[idx + 1]))
            elif line.startswith(("ctor ", "method ")):
                parts = line.split(" ", 1)[1].split()
                idx = 0
                while idx < len(parts) and parts[idx] in method_mods:
                    idx += 1
                if idx + 1 < len(parts):
                    abi_methods.add((current_class, parts[idx], parts[idx + 1]))
    return abi_classes, abi_methods, abi_fields


def parse_proguard_rules(paths: Sequence[Path]) -> list[ProguardRule]:
    rules: list[ProguardRule] = []
    rule_re = re.compile(
        r"-(keep(?:classeswithmembernames|classeswithmembers|classmembers|classmembernames|names)?)\b"
        r"[^\n{;]*?\b(?:class|interface|enum)\s+([A-Za-z0-9_.$*?]+)"
        r"(?:\s+(?:extends|implements)\s+([A-Za-z0-9_.$*?]+))?"
        r"(?:\s*\{([^}]*)\})?",
        re.DOTALL,
    )
    for path in paths:
        if not path.is_file():
            continue
        lines = [ln for ln in path.read_text(encoding="utf-8").splitlines() if not ln.lstrip().startswith("#")]
        for match in rule_re.finditer("\n".join(lines)):
            directive = match.group(1)
            cls_pat = match.group(2).replace(".", "/")
            ext_pat = match.group(3).replace(".", "/") if match.group(3) else None
            members = tuple(stmt.strip() for stmt in (match.group(4) or "").split(";") if stmt.strip())
            rules.append(
                ProguardRule(
                    class_pattern=cls_pat,
                    extends_pattern=ext_pat,
                    keep_class=(directive in ("keep", "keepclasseswithmembers", "keepclasseswithmembernames")),
                    member_patterns=members,
                )
            )
    return rules


def proguard_pattern_matches(pattern: str, internal_name: str) -> bool:
    regex_parts: list[str] = ["^"]
    i = 0
    while i < len(pattern):
        if pattern.startswith("**", i):
            regex_parts.append(".*")
            i += 2
        elif pattern[i] == "*":
            regex_parts.append("[^/]*")
            i += 1
        elif pattern[i] == "?":
            regex_parts.append("[^/]")
            i += 1
        else:
            regex_parts.append(re.escape(pattern[i]))
            i += 1
    regex_parts.append("$")
    return bool(re.match("".join(regex_parts), internal_name))


def parse_manifest_classes(paths: Sequence[Path], known_classes: Iterable[str]) -> set[str]:
    known_list = sorted(set(known_classes))
    roots: set[str] = set()
    for path in paths:
        if not path.is_file():
            continue
        try:
            root_elem = ET.parse(path).getroot()
        except ET.ParseError:
            continue
        pkg = (root_elem.get("package") or "").strip()
        for elem in root_elem.iter():
            if elem.tag.rsplit("}", 1)[-1] not in _MANIFEST_COMPONENT_TAGS:
                continue
            raw_name = (elem.get(f"{_ANDROID_NS}name") or elem.get("name") or "").strip()
            if not raw_name:
                continue
            if raw_name.startswith("."):
                clean = raw_name.lstrip(".").replace(".", "/")
                if pkg:
                    roots.add(f"{pkg.replace('.', '/')}/{clean}")
                else:
                    suffix = f"/{clean}"
                    roots.update(c for c in known_list if c.endswith(suffix))
            elif "." in raw_name:
                roots.add(raw_name.replace(".", "/"))
            elif pkg:
                roots.add(f"{pkg.replace('.', '/')}/{raw_name}")
            else:
                suffix = f"/{raw_name}"
                roots.update(c for c in known_list if c.endswith(suffix))
    return roots


def parse_layout_xml_classes(res_dirs: Sequence[Path]) -> set[str]:
    roots: set[str] = set()
    for res_dir in res_dirs:
        if not res_dir.is_dir():
            continue
        for xml_file in sorted(res_dir.rglob("*.xml")):
            try:
                root_elem = ET.parse(xml_file).getroot()
            except ET.ParseError:
                continue
            for elem in root_elem.iter():
                tag = elem.tag.rsplit("}", 1)[-1]
                if "." in tag and not tag.startswith(("android.", "androidx.")):
                    roots.add(tag.replace(".", "/"))
                cls_attr = elem.get("class")
                if cls_attr and "." in cls_attr and not cls_attr.startswith(("android.", "androidx.")):
                    roots.add(cls_attr.replace(".", "/"))
    return roots


def parse_service_and_plugin_roots(service_dirs: Sequence[Path]) -> set[str]:
    roots: set[str] = set()
    for meta_dir in service_dirs:
        if not meta_dir.is_dir():
            continue
        services = meta_dir / "services"
        if services.is_dir():
            for svc_file in sorted(p for p in services.iterdir() if p.is_file()):
                for raw_line in svc_file.read_text(encoding="utf-8").splitlines():
                    line = raw_line.split("#", 1)[0].strip()
                    if line:
                        roots.add(line.replace(".", "/"))
        plugins = meta_dir / "gradle-plugins"
        if plugins.is_dir():
            for prop_file in sorted(plugins.glob("*.properties")):
                for raw_line in prop_file.read_text(encoding="utf-8").splitlines():
                    line = raw_line.strip()
                    if line.startswith("implementation-class="):
                        impl = line.split("=", 1)[1].strip()
                        if impl:
                            roots.add(impl.replace(".", "/"))
    return roots


def _extract_jar_metadata_roots(zf: ZipFile) -> set[str]:
    roots: set[str] = set()
    for name in zf.namelist():
        if name == "META-INF/MANIFEST.MF":
            for raw_line in zf.read(name).decode("utf-8", "replace").splitlines():
                for prefix in ("Lint-Registry-v2:", "Main-Class:"):
                    if raw_line.startswith(prefix):
                        val = raw_line[len(prefix) :].strip()
                        if val:
                            roots.add(val.replace(".", "/"))
        elif name.startswith("META-INF/services/") and not name.endswith("/"):
            for raw_line in zf.read(name).decode("utf-8", "replace").splitlines():
                line = raw_line.split("#", 1)[0].strip()
                if line:
                    roots.add(line.replace(".", "/"))
        elif name.startswith("META-INF/gradle-plugins/") and name.endswith(".properties"):
            for raw_line in zf.read(name).decode("utf-8", "replace").splitlines():
                line = raw_line.strip()
                if line.startswith("implementation-class="):
                    impl = line.split("=", 1)[1].strip()
                    if impl:
                        roots.add(impl.replace(".", "/"))
    return roots


def _load_classes_from_zip(zf: ZipFile, label_prefix: str) -> tuple[dict[str, ParsedClass], set[str]]:
    classes: dict[str, ParsedClass] = {}
    roots = _extract_jar_metadata_roots(zf)
    for entry in zf.namelist():
        if not entry.endswith(".class") or posixpath.basename(entry) in ("package-info.class", "module-info.class"):
            continue
        parsed = parse_classfile(zf.read(entry), f"{label_prefix}!{entry}", parse_code=True, parse_annotations=True)
        classes[parsed.internal_name] = parsed
    return classes, roots


def load_classes_from_path(path: Path) -> tuple[dict[str, ParsedClass], set[str]]:
    """Load all .class files from a directory, .jar, or .aar along with embedded entrypoint roots."""
    if not path.exists():
        raise FileNotFoundError(f"Bytecode input not found: {path}")
    if path.is_dir():
        classes: dict[str, ParsedClass] = {}
        for cls_file in sorted(path.rglob("*.class")):
            if cls_file.name in ("package-info.class", "module-info.class"):
                continue
            parsed = parse_classfile(cls_file.read_bytes(), str(cls_file), parse_code=True, parse_annotations=True)
            classes[parsed.internal_name] = parsed
        return classes, set()
    if path.suffix == ".jar":
        try:
            with ZipFile(path) as zf:
                return _load_classes_from_zip(zf, str(path))
        except BadZipFile as error:
            raise ValueError(f"{path} is not a valid JAR archive") from error
    if path.suffix == ".aar":
        try:
            with ZipFile(path) as aar:
                if "classes.jar" not in aar.namelist():
                    raise ValueError(f"{path} is missing classes.jar")
                jar_bytes = aar.read("classes.jar")
            with ZipFile(io.BytesIO(jar_bytes)) as zf:
                return _load_classes_from_zip(zf, f"{path}!classes.jar")
        except BadZipFile as error:
            raise ValueError(f"{path} is not a valid AAR archive") from error
    raise ValueError(f"Unsupported bytecode input path: {path}")


def load_many(paths: Sequence[Path]) -> tuple[dict[str, ParsedClass], set[str]]:
    merged: dict[str, ParsedClass] = {}
    roots: set[str] = set()
    for p in paths:
        classes, embedded = load_classes_from_path(p)
        merged.update(classes)
        roots.update(embedded)
    return merged, roots


def _discover_module_class_dirs(repo_root: Path, module: str, *, tests: bool) -> list[Path]:
    mod_dir = repo_root / module
    if not mod_dir.is_dir():
        return []
    rels = (
        (
            "build/intermediates/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes",
            "build/intermediates/built_in_kotlinc/debugUnitTest/compileDebugUnitTestKotlin/classes",
            "build/tmp/kotlin-classes/debugUnitTest",
            "build/classes/java/test",
            "build/classes/kotlin/test",
            "build/intermediates/built_in_kotlinc/debugAndroidTest/compileDebugAndroidTestKotlin/classes",
            "build/tmp/kotlin-classes/debugAndroidTest",
        )
        if tests
        else (
            "build/intermediates/javac/debug/compileDebugJavaWithJavac/classes",
            "build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes",
            "build/tmp/kotlin-classes/debug",
            "build/classes/java/main",
            "build/classes/kotlin/main",
        )
    )
    candidates = [mod_dir / rel for rel in rels if (mod_dir / rel).is_dir()]
    if not tests and not candidates:
        for rel in (
            "build/intermediates/compile_library_classes_jar/debug/bundleLibCompileToJarDebug/classes.jar",
            "build/intermediates/compile_app_classes_jar/debug/bundleDebugClassesToCompileJar/classes.jar",
        ):
            if (mod_dir / rel).is_file():
                candidates.append(mod_dir / rel)
    return candidates


def scope_modules(scope: str) -> tuple[tuple[str, ...], tuple[str, ...], tuple[str, ...], tuple[str, ...]]:
    if scope not in VALID_SCOPES:
        raise ValueError(f"Unknown scope {scope!r}; expected one of: all, core, compose")
    if scope == "core":
        return CORE_AUDITED_LIBRARY_MODULES, (), CORE_EXTRA_CONSUMER_MODULES, CORE_TEST_MODULES
    if scope == "compose":
        return (
            COMPOSE_AUDITED_LIBRARY_MODULES,
            COMPOSE_AUDITED_APP_MODULES,
            COMPOSE_EXTRA_CONSUMER_MODULES,
            COMPOSE_TEST_MODULES,
        )
    return (
        DEFAULT_AUDITED_LIBRARY_MODULES,
        DEFAULT_AUDITED_APP_MODULES,
        DEFAULT_EXTRA_CONSUMER_MODULES,
        DEFAULT_TEST_MODULES,
    )


def discover_repo_metadata(repo_root: Path) -> tuple[list[Path], list[Path], list[Path], list[Path]]:
    """Return existing (proguard, manifests, res_dirs, service_dirs) across the repo."""
    proguard_paths = [
        p
        for p in (
            repo_root / "library/consumer-rules.pro",
            repo_root / "recyclerview/consumer-rules.pro",
            repo_root / "adpf/consumer-rules.pro",
            repo_root / "compose/consumer-rules.pro",
            repo_root / "compose-native/consumer-rules.pro",
            repo_root / "coroutines/consumer-rules.pro",
            repo_root / "sample/proguard-rules.pro",
            repo_root / "examples/compose/showcase/proguard-rules.pro",
        )
        if p.is_file()
    ]
    manifest_paths = [
        p
        for p in (
            repo_root / "library/src/main/AndroidManifest.xml",
            repo_root / "recyclerview/src/main/AndroidManifest.xml",
            repo_root / "adpf/src/main/AndroidManifest.xml",
            repo_root / "compose/src/main/AndroidManifest.xml",
            repo_root / "compose-native/src/main/AndroidManifest.xml",
            repo_root / "coroutines/src/main/AndroidManifest.xml",
            repo_root / "sample/src/main/AndroidManifest.xml",
            repo_root / "benchmark/src/main/AndroidManifest.xml",
            repo_root / "examples/compose/showcase/src/main/AndroidManifest.xml",
        )
        if p.is_file()
    ]
    layout_dirs = [
        p
        for p in (
            repo_root / "library/src/main/res",
            repo_root / "recyclerview/src/main/res",
            repo_root / "sample/src/main/res",
            repo_root / "examples/compose/showcase/src/main/res",
        )
        if p.is_dir()
    ]
    service_dirs = [
        p
        for p in (
            repo_root / "lint/src/main/resources/META-INF",
            repo_root / "lint/build/resources/main/META-INF",
            repo_root / "layout-compiler/src/main/resources/META-INF",
            repo_root / "layout-compiler/build/resources/main/META-INF",
            repo_root / "layout-compiler/build/pluginDescriptors",
        )
        if p.is_dir()
    ]
    return proguard_paths, manifest_paths, layout_dirs, service_dirs


def discover_repo_inputs(
    repo_root: Path,
    *,
    scope: str = "all",
    require_all_modules: bool = False,
) -> tuple[list[Path], list[Path], list[Path], list[Path], list[Path], list[Path], list[Path], list[Path]]:
    """Auto-discover main/app/consumer/test classes plus proguard/manifest/res/META-INF metadata."""
    lib_mods, app_mods, extra_mods, test_mods = scope_modules(scope)
    library_paths: list[Path] = []
    app_paths: list[Path] = []
    missing_modules: list[str] = []
    for mod in lib_mods:
        found = _discover_module_class_dirs(repo_root, mod, tests=False)
        if not found:
            missing_modules.append(mod)
        library_paths.extend(found)
    for mod in app_mods:
        found = _discover_module_class_dirs(repo_root, mod, tests=False)
        if not found:
            missing_modules.append(mod)
        app_paths.extend(found)
    if require_all_modules and missing_modules:
        raise FileNotFoundError("Missing compiled bytecode for audited module(s): " + ", ".join(missing_modules))

    extra_consumer_paths = [p for mod in extra_mods for p in _discover_module_class_dirs(repo_root, mod, tests=False)]
    test_paths = [p for mod in test_mods for p in _discover_module_class_dirs(repo_root, mod, tests=True)]
    pg_paths, mf_paths, layout_dirs, service_dirs = discover_repo_metadata(repo_root)
    return library_paths, app_paths, extra_consumer_paths, test_paths, pg_paths, mf_paths, layout_dirs, service_dirs
