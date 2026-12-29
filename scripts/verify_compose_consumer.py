# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Compile isolated Compose and coroutines consumers with each metadata format."""

from __future__ import annotations

import argparse
from collections import Counter
import importlib.util
import io
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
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
    open_verified_zip as _open_verified_zip,
    pom_child_text as _pom_text,
    sha256_bytes as digest,
)
from parchment_verify.classfile import extract_invokestatic_calls  # noqa: E402
from parchment_verify.gradle_runner import (  # noqa: E402
    find_javap,
    read_kotlin_versions,
    run_gradle,
)

check_compose_apk = _load_sibling("check_compose_apk")
_check_companion_payloads = _load_sibling("check_companion_payloads")
HOST_LAYOUTS = _check_companion_payloads.HOST_LAYOUTS
verify_payload = _check_companion_payloads.verify_payload


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-compose-test"
CORE = "parchment"
COMPANION = "parchment-compose"
COROUTINES = "parchment-coroutines"
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")
# Direct kotlin-stdlib version injected by AGP 9.5.3's built-in Kotlin support;
# conflict resolution with parchment-coroutines + kotlinx-coroutines selects coroutinesStdlib.
BUNDLED_DIRECT_STDLIB = "2.2.10"


def verify_inputs(lines, staged):
    expected = {(scope, name, VERSION): digest(file) for name, file in staged.items() for scope in SCOPES}
    required = {
        (scope, group, module)
        for scope in SCOPES
        for group, module in (
            ("androidx.compose.runtime", "runtime-android"),
            ("androidx.compose.ui", "ui-android"),
        )
    }
    required.add(("releaseRuntimeClasspath", "androidx.compose.runtime", "runtime-saveable-android"))
    for line in lines:
        scope, group, name, version, file = line.split("\t")
        if group == "mobi.parchment":
            key = (scope, name, version)
            if key not in expected:
                raise ValueError(f"Unexpected Parchment input {key}")
            if digest(Path(file)) != expected.pop(key):
                raise ValueError(f"Wrong bytes for {key}")
        elif group == "androidx.recyclerview":
            raise ValueError(f"Unexpected RecyclerView dependency in {scope}")
        elif group == "androidx.paging":
            raise ValueError(f"Unexpected Paging dependency in {scope}")
        elif group == "androidx.compose.foundation" and name in {"foundation", "foundation-android"}:
            raise ValueError(f"Unexpected Foundation dependency in {scope}")
        else:
            required.discard((scope, group, name))
    if expected or required:
        raise ValueError(f"Missing Parchment or Compose inputs {list(expected)} {sorted(required)}")


def open_classes(aar, layouts=()):
    with _open_verified_zip(aar) as archive:
        if missing := set(layouts).difference(archive.namelist()):
            raise ValueError(f"Compose AAR lacks layouts: {sorted(missing)}")
        classes = io.BytesIO(archive.read("classes.jar"))
    classes.name = f"{aar.name}!/classes.jar"
    return _open_verified_zip(classes)


def gradle(project, offline, *tasks):
    run_gradle(
        ROOT,
        project,
        tasks,
        offline=offline,
        no_configuration_cache=True,
    )


def stage(repository, offline):
    gradle(ROOT, offline, f"-Dmaven.repo.local={repository}", f"-PVERSION_NAME={VERSION}",
           ":library:publishToMavenLocal")
    gradle(ROOT / "examples/compose", offline, f"-PcomposeVerificationDirectory={repository}",
           ":parchment-compose:publishVerificationPublicationToScratchRepository",
           ":parchment-coroutines:publishVerificationPublicationToScratchRepository")
    base = repository / "mobi/parchment"
    staged = {name: base / name / VERSION / f"{name}-{VERSION}.aar" for name in (CORE, COMPANION, COROUTINES)}
    for name, module in ((COMPANION, "compose"), (COROUTINES, "coroutines")):
        release = ROOT / module / "build/outputs/aar" / f"{name}-release.aar"
        if digest(staged[name]) != digest(release):
            raise ValueError(f"Staged {module} AAR differs from the local release")
        verify_payload(staged[name], module)
    verify_library(staged[COMPANION])
    verify_compose_metadata(staged[COMPANION])
    verify_coroutines(staged[COROUTINES])
    verify_coroutines_metadata(staged[COROUTINES])
    print("Verified Compose and coroutines AARs, sources and metadata", flush=True)
    return staged


def verify_library(library):
    layouts = [f"res/layout/{name}.xml" for name in HOST_LAYOUTS.values() if name is not None]
    with open_classes(library, layouts) as jar:
        names = set(jar.namelist())
    required = {f"mobi/parchment/compose/{name}Kt.class" for name in (*HOST_LAYOUTS, "ShelfState")}
    required.update(f"mobi/parchment/compose/{name}.class" for name in ("CarouselStyle", "ParallaxLayers"))
    if missing := required - names:
        raise ValueError(f"Compose AAR lacks classes: {sorted(missing)}")
    if not any(n.endswith(".kotlin_module") for n in names):
        raise ValueError("Compose AAR lacks Kotlin metadata")
    verify_sources(library.with_name(library.stem + "-sources.jar"))


def verify_coroutines(library):
    with open_classes(library) as jar:
        names = set(jar.namelist())
    required = {
        f"mobi/parchment/coroutines/{name}Kt.class"
        for name in (
            "AsyncListAdapterAwait",
            "CheckedItemsFlow",
            "ScrollAwait",
            "ViewportFlow",
            "WorkingRangeFlow",
        )
    }
    required.add("mobi/parchment/coroutines/WorkingRangeEvent.class")
    if missing := required - names:
        raise ValueError(f"Coroutines AAR lacks classes: {sorted(missing)}")
    if not any(name.endswith(".kotlin_module") for name in names):
        raise ValueError("Coroutines AAR lacks Kotlin metadata")
    verify_sources(library.with_name(library.stem + "-sources.jar"), "coroutines")


def kotlin_versions():
    return read_kotlin_versions(ROOT)


def _reject_forbidden_compose_dep(group, artifact, label):
    if group == "androidx.recyclerview":
        raise ValueError(f"Unexpected RecyclerView dependency in {label}: {group}:{artifact}")
    if group == "androidx.paging":
        raise ValueError(f"Unexpected Paging dependency in {label}: {group}:{artifact}")
    if group == "androidx.compose.foundation":
        raise ValueError(f"Unexpected Foundation dependency in {label}: {group}:{artifact}")


def _pom_dep_key(entry):
    return (entry[0], entry[1], entry[2] or "", entry[3])


def verify_compose_metadata(library):
    versions = kotlin_versions()
    identity = ("mobi.parchment", COMPANION, VERSION)
    bom = ("androidx.compose", "compose-bom", versions["composeBom"])
    compile_deps = (
        ("mobi.parchment", CORE, VERSION),
        ("androidx.compose.runtime", "runtime", None),
        ("androidx.compose.ui", "ui", None),
        ("org.jetbrains.kotlin", "kotlin-stdlib", versions["kotlin"]),
    )
    runtime_deps = (
        ("androidx.compose.runtime", "runtime-saveable", None),
        ("androidx.core", "core", versions["androidxCore"]),
        ("androidx.customview", "customview-poolingcontainer", versions["poolingContainer"]),
    )
    verify_compose_pom(library.with_suffix(".pom"), identity, bom, compile_deps, runtime_deps)
    api_entries = (
        {"group": "mobi.parchment", "module": CORE, "version": {"requires": VERSION}},
        {
            "group": bom[0],
            "module": bom[1],
            "version": {"requires": bom[2]},
            "attributes": {"org.gradle.category": "platform"},
        },
        {"group": "androidx.compose.runtime", "module": "runtime"},
        {"group": "androidx.compose.ui", "module": "ui"},
        {"group": "org.jetbrains.kotlin", "module": "kotlin-stdlib", "version": {"requires": versions["kotlin"]}},
    )
    runtime_entries = (
        *api_entries,
        {"group": "androidx.compose.runtime", "module": "runtime-saveable"},
        {"group": "androidx.core", "module": "core", "version": {"requires": versions["androidxCore"]}},
        {
            "group": "androidx.customview",
            "module": "customview-poolingcontainer",
            "version": {"requires": versions["poolingContainer"]},
        },
    )
    verify_module_variants(
        library,
        identity,
        api_entries,
        runtime_entries,
        check_dependency=_reject_forbidden_compose_dep,
    )


def verify_compose_pom(pom, identity, bom, compile_deps, runtime_deps):
    project = ET.parse(pom).getroot()
    pom_ns = "{http://maven.apache.org/POM/4.0.0}"

    def require_tags(node, names):
        if sorted(child.tag for child in node) != sorted(pom_ns + name for name in names):
            raise ValueError(f"Unexpected fields on {node.tag} in {pom.name}")

    require_tags(
        project,
        ("modelVersion", "groupId", "artifactId", "version", "packaging", "dependencyManagement", "dependencies"),
    )
    actual_identity = tuple(_pom_text(project, key, pom.name) for key in ("groupId", "artifactId", "version", "packaging"))
    if actual_identity != (*identity, "aar"):
        raise ValueError(f"Wrong coordinates or packaging in {pom.name}")

    mgmt = project.find(f"{pom_ns}dependencyManagement")
    require_tags(mgmt, ("dependencies",))
    managed_actual = []
    for dep in mgmt.find(f"{pom_ns}dependencies"):
        if dep.tag != f"{pom_ns}dependency":
            raise ValueError(f"Unexpected element {dep.tag} in dependencyManagement of {pom.name}")
        require_tags(dep, ("groupId", "artifactId", "version", "type", "scope"))
        entry = tuple(_pom_text(dep, key, pom.name) for key in ("groupId", "artifactId", "version", "type", "scope"))
        _reject_forbidden_compose_dep(entry[0], entry[1], pom.name)
        managed_actual.append(entry)
    if managed_actual != [(*bom, "pom", "import")]:
        raise ValueError(f"Wrong dependencyManagement BOM in {pom.name}")

    versioned_tags = sorted(pom_ns + key for key in ("groupId", "artifactId", "version", "scope"))
    unversioned_tags = sorted(pom_ns + key for key in ("groupId", "artifactId", "scope"))
    actual = []
    for dep in project.find(f"{pom_ns}dependencies"):
        if dep.tag != f"{pom_ns}dependency":
            raise ValueError(f"Unexpected element {dep.tag} in dependencies of {pom.name}")
        child_tags = sorted(child.tag for child in dep)
        if child_tags == versioned_tags:
            version_text = _pom_text(dep, "version", pom.name)
        elif child_tags == unversioned_tags:
            version_text = None
        else:
            raise ValueError(f"Unexpected fields on {dep.tag} in {pom.name}")
        group = _pom_text(dep, "groupId", pom.name)
        artifact = _pom_text(dep, "artifactId", pom.name)
        scope = _pom_text(dep, "scope", pom.name)
        _reject_forbidden_compose_dep(group, artifact, pom.name)
        actual.append((group, artifact, version_text, scope))

    expected = [(*entry, "compile") for entry in compile_deps] + [(*entry, "runtime") for entry in runtime_deps]
    if sorted(actual, key=_pom_dep_key) != sorted(expected, key=_pom_dep_key):
        raise ValueError(f"Wrong dependencies or scopes in {pom.name}")


def verify_coroutines_metadata(library):
    versions = kotlin_versions()
    identity = ("mobi.parchment", COROUTINES, VERSION)
    api = (
        ("mobi.parchment", CORE, VERSION),
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-core", versions["coroutines"]),
        ("org.jetbrains.kotlin", "kotlin-stdlib", versions["coroutinesStdlib"]),
    )
    dispatcher = ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", versions["coroutines"])
    verify_coroutines_pom(library.with_suffix(".pom"), identity, api, dispatcher)
    verify_coroutines_variants(library, identity, api, dispatcher)


def verify_coroutines_pom(pom, identity, api, dispatcher):
    project = ET.parse(pom).getroot()

    def fields(node, last, *extra):
        required = ("groupId", "artifactId", "version", last)
        tags = [f"{{http://maven.apache.org/POM/4.0.0}}{key}" for key in (*required, *extra)]
        if sorted(child.tag for child in node) != sorted(tags):
            raise ValueError(f"Unexpected fields on {node.tag} in {pom.name}")
        return tuple(_pom_text(node, key, pom.name) for key in required)

    if fields(project, "packaging", "modelVersion", "dependencies") != (*identity, "aar"):
        raise ValueError(f"Wrong coordinates or packaging in {pom.name}")
    dependencies = project.findall("{*}dependencies/{*}dependency")
    expected = [(*entry, "compile") for entry in api] + [(*dispatcher, "runtime")]
    if sorted(fields(dep, "scope") for dep in dependencies) != sorted(expected):
        raise ValueError(f"Wrong dependencies or scopes in {pom.name}")


def verify_coroutines_variants(library, identity, api, dispatcher):
    api_entries = [{"group": g, "module": m, "version": {"requires": v}} for g, m, v in api]
    runtime_entries = [
        *api_entries,
        {"group": dispatcher[0], "module": dispatcher[1], "version": {"requires": dispatcher[2]}},
    ]
    verify_module_variants(library, identity, api_entries, runtime_entries)


def verify_module_variants(library, identity, api_entries, runtime_entries, *, check_dependency=None):
    module = library.with_suffix(".module")
    metadata = json.loads(module.read_text(encoding="utf-8"))
    if metadata.get("formatVersion") != "1.1":
        raise ValueError(f"Unexpected metadata format in {module.name}")
    if tuple(metadata["component"].get(key) for key in ("group", "module", "version")) != identity:
        raise ValueError(f"Wrong coordinates in {module.name}")
    variants = {
        ("library", "java-api", "aar"): (library, list(api_entries)),
        ("library", "java-runtime", "aar"): (library, list(runtime_entries)),
        ("documentation", "java-runtime", "sources"): (library.with_name(library.stem + "-sources.jar"), []),
    }
    names = set()
    for variant in metadata["variants"]:
        name = variant.get("name")
        if not isinstance(name, str) or not name.strip() or name in names:
            raise ValueError(f"Missing or duplicate variant name in {module.name}")
        names.add(name)
        attributes = variant["attributes"]
        if attributes.get("org.gradle.dependency.bundling") != "external":
            raise ValueError(f"Unexpected dependency bundling in {module.name}: {name}")
        kind = attributes.get("org.gradle.category")
        key = "org.gradle.docstype" if kind == "documentation" else "org.gradle.libraryelements"
        role = (kind, attributes.get("org.gradle.usage"), attributes.get(key))
        if role not in variants:
            raise ValueError(f"Unexpected or duplicate variant in {module.name}: {role}")
        archive, expected = variants.pop(role)
        actual = variant.get("dependencies", [])
        if check_dependency is not None:
            for dep in actual:
                check_dependency(dep.get("group"), dep.get("module"), f"{module.name}: {role}")
        if len(actual) != len(expected) or any(actual.count(dep) != expected.count(dep) for dep in expected):
            raise ValueError(f"Wrong dependencies in {module.name}: {role}")
        verify_variant_file(archive, variant.get("files", []))
    if variants:
        raise ValueError(f"Missing variants in {module.name}: {list(variants)}")


def verify_variant_file(archive, files):
    artifact = {
        "name": archive.name,
        "url": archive.name,
        "size": archive.stat().st_size,
        "sha256": digest(archive).hex(),
    }
    if len(files) != 1 or any(files[0].get(key) != value for key, value in artifact.items()):
        raise ValueError(f"Gradle metadata does not identify {archive.name}")


def verify_sources(archive, module="compose"):
    expected = {}
    for folder in ("main/java", "main/kotlin", "release/java", "release/kotlin"):
        root = ROOT / module / "src" / folder
        for source in root.rglob("*.kt"):
            name = source.relative_to(root).as_posix()
            if name in expected:
                raise ValueError(f"Duplicate Kotlin source path: {name}")
            expected[name] = source
    with _open_verified_zip(archive) as jar:
        archived = set()
        for entry in jar.infolist():
            name = entry.filename
            if name != entry.orig_filename:
                raise ValueError(f"Invalid source archive path: {entry.orig_filename!r}")
            if entry.is_dir():
                parts = name[:-1].split("/")
                if (
                    entry.file_size
                    or "\\" in name
                    or ":" in name
                    or not name.isprintable()
                    or any(part in ("", ".", "..") for part in parts)
                ):
                    raise ValueError(f"Invalid source directory: {name!r}")
            elif name == "META-INF/MANIFEST.MF":
                if not re.fullmatch(rb"Manifest-Version: 1\.0(?:\r?\n){1,2}", jar.read(entry)):
                    raise ValueError("Unexpected source JAR manifest contents")
            else:
                archived.add(name)
        if not expected or archived != expected.keys():
            raise ValueError(f"Kotlin source list mismatch: {sorted(archived ^ expected.keys())}")
        for name, source in expected.items():
            if jar.read(name) != source.read_bytes():
                raise ValueError(f"Staged source differs from checkout: {name}")


_STORE = "Lmobi/parchment/widget/adapterview/ShelfStateStore;"
_MODIFIER = "Landroidx/compose/ui/Modifier;"
_COMPOSER = "Landroidx/compose/runtime/Composer;"
_ADAPTER = "Landroid/widget/Adapter;"

COMPOSE_READER_CALLS = {
    "ShelfStateKt.rememberShelfStateStore": f"({_COMPOSER}I){_STORE}",
    "ParchmentShelfKt.ParchmentShelf": f"(J{_ADAPTER}{_STORE}{_MODIFIER}{_COMPOSER}II)V",
    "ParchmentListKt.ParchmentList": f"(J{_ADAPTER}{_STORE}{_MODIFIER}{_COMPOSER}II)V",
    "ParchmentGridKt.ParchmentGrid": f"(J{_ADAPTER}I{_STORE}{_MODIFIER}{_COMPOSER}II)V",
    "ParchmentPatternGridKt.ParchmentPatternGrid": (
        f"(J{_ADAPTER}Lmobi/parchment/widget/adapterview/gridpatternview/SectionLayout;"
        f"{_STORE}{_MODIFIER}{_COMPOSER}II)V"
    ),
    "ParchmentMasonryGridKt.ParchmentMasonryGrid": f"(J{_ADAPTER}I{_STORE}{_MODIFIER}{_COMPOSER}II)V",
    "ParchmentJustifiedGridKt.ParchmentJustifiedGrid": f"(J{_ADAPTER}I{_STORE}{_MODIFIER}{_COMPOSER}II)V",
    "ParchmentCarouselKt.ParchmentCarousel": (
        f"(J{_ADAPTER}Lmobi/parchment/compose/CarouselStyle;{_STORE}{_MODIFIER}{_COMPOSER}II)V"
    ),
    "ParchmentParallaxKt.ParchmentParallax": (
        f"(JLmobi/parchment/compose/ParallaxLayers;{_STORE}{_MODIFIER}{_COMPOSER}II)V"
    ),
}


def verify_expected_calls(calls, required_calls, *, owner_prefix, label):
    """Verify every required 'Class.method -> descriptor' appears in calls under owner_prefix."""
    by_symbol = {}
    for call in calls:
        if not call.startswith(owner_prefix):
            continue
        symbol, sep, descriptor = call[len(owner_prefix) :].partition(":")
        if sep:
            by_symbol.setdefault(symbol, set()).add(descriptor)
    missing = []
    mismatched = []
    for symbol, expected_desc in sorted(required_calls.items()):
        found = by_symbol.get(symbol)
        if not found:
            missing.append(f"{symbol}:{expected_desc}")
        elif expected_desc not in found:
            mismatched.append(f"{symbol} (expected {expected_desc}, found {sorted(found)})")
    if mismatched and missing:
        raise ValueError(f"{label} descriptor mismatch: {mismatched}; lacks calls: {missing}")
    if mismatched:
        raise ValueError(f"{label} descriptor mismatch: {mismatched}")
    if missing:
        raise ValueError(f"{label} lacks calls: {missing}")


def disassemble(archive, reader, mode):
    with open_classes(archive) as jar, tempfile.TemporaryDirectory() as directory:
        if reader not in jar.namelist():
            raise ValueError(f"Missing compiled {mode} consumer {reader}")
        target = Path(directory) / "ReaderKt.class"
        target.write_bytes(jar.read(reader))
        return subprocess.check_output([find_javap(), "-c", "-v", str(target)], text=True)


def verify_reader(archive, mode):
    reader = "probe/shelf/ReaderKt.class"
    with open_classes(archive) as jar:
        if reader not in jar.namelist():
            raise ValueError(f"Missing compiled {mode} consumer {reader}")
        bytecode = jar.read(reader)
    calls = extract_invokestatic_calls(bytecode)
    verify_expected_calls(
        calls,
        COMPOSE_READER_CALLS,
        owner_prefix="mobi/parchment/compose/",
        label=f"Compiled {mode} consumer",
    )


def verify_coroutines_reader(archive, compiler):
    code = disassemble(archive, "probe/nativeview/ReaderKt.class", compiler)
    metadata = re.findall(r"^\s*kotlin\.Metadata\(\s+mv=\[([\d,]+)\]$", code, re.MULTILINE)
    expected = {"bundled": "2,2,0", "current": "2,4,0"}
    if compiler not in expected or metadata != [expected[compiler]]:
        raise ValueError(f"Wrong {compiler} compiler metadata: {metadata}")
    view = "Lmobi/parchment/widget/adapterview/AbstractAdapterView;"
    list_view = "Lmobi/parchment/widget/adapterview/listview/ListView;"
    grid_view = "Lmobi/parchment/widget/adapterview/gridview/GridView;"
    pattern_view = "Lmobi/parchment/widget/adapterview/gridpatternview/GridPatternView;"
    alignment = "Lmobi/parchment/widget/adapterview/SnapAlignment;"
    adapter = "Lmobi/parchment/widget/adapterview/AsyncListAdapter;"
    cont = "Lkotlin/coroutines/Continuation;"
    required = {
        f"ViewportFlowKt.viewportStates:({view})Lkotlinx/coroutines/flow/Flow;",
        f"CheckedItemsFlowKt.checkedItemIds:({view})Lkotlinx/coroutines/flow/Flow;",
        f"WorkingRangeFlowKt.workingRangeSnapshots:({view})Lkotlinx/coroutines/flow/Flow;",
        f"WorkingRangeFlowKt.workingRangeEvents:({view})Lkotlinx/coroutines/flow/Flow;",
        "AsyncListAdapterAwaitKt.asDiffExecutor:(Lkotlinx/coroutines/CoroutineDispatcher;)Ljava/util/concurrent/Executor;",
        f"AsyncListAdapterAwaitKt.submitListAndAwait:({adapter}Ljava/util/List;{cont})Ljava/lang/Object;",
        f"ScrollAwaitKt.awaitSmoothScrollToPosition:({view}I{cont})Ljava/lang/Object;",
        f"ScrollAwaitKt.awaitSmoothScrollToItemId:({list_view}J{alignment}{cont})Ljava/lang/Object;",
        f"ScrollAwaitKt.awaitSmoothScrollToItemId:({grid_view}J{alignment}{cont})Ljava/lang/Object;",
        f"ScrollAwaitKt.awaitSmoothScrollToItemId:({pattern_view}J{alignment}{cont})Ljava/lang/Object;",
    }
    called = re.findall(
        r"^\s*\d+:\s+invokestatic\s+#\d+\s+// Method mobi/parchment/coroutines/(\S+)$", code, re.MULTILINE
    )
    if missing := required.difference(called):
        raise ValueError(f"Compiled {compiler} consumer lacks calls: {sorted(missing)}")


def expected_graph(mode, compiler):
    if mode not in ("metadata", "pom") or compiler not in (None, "bundled", "current"):
        raise ValueError(f"Unknown reader {mode!r} and compiler {compiler!r}")
    companion = COMPANION if compiler is None else COROUTINES
    versions = kotlin_versions()
    stdlib = versions["coroutinesStdlib" if compiler == "bundled" else "kotlin"]
    direct_stdlib = BUNDLED_DIRECT_STDLIB if compiler == "bundled" else stdlib
    direct = (
        ("mobi.parchment", companion, VERSION),
        ("org.jetbrains.kotlin", "kotlin-stdlib", direct_stdlib),
    )
    reports = {
        "direct": [(scope, *dep) for scope in SCOPES for dep in direct],
        "components": [],
        "inputs": [],
    }
    inventory = ROOT / "checks/consumers" / ("compose.tsv" if compiler is None else "coroutines.tsv")
    for line in inventory.read_text(encoding="utf-8").splitlines():
        kind, coordinate, *files = line.replace("{stdlib}", stdlib).split("\t")
        if kind not in ("api", "compile", "runtime", "metadata-api") or not files:
            raise ValueError(f"Invalid row in {inventory.name}: {line}")
        if kind == "metadata-api" and mode == "pom":
            continue
        group, name, version = coordinate.split(":")
        if kind == "compile":
            scopes = ("releaseCompileClasspath",)
        elif kind == "runtime":
            scopes = ("releaseRuntimeClasspath",)
        else:
            scopes = SCOPES
        for scope in scopes:
            row = (scope, group, name, version)
            reports["components"].append(row)
            if files != ["-"]:
                reports["inputs"].extend((*row, file) for file in files)
    return reports


def verify_graph(build, mode, compiler=None):
    for name, required in expected_graph(mode, compiler).items():
        lines = (build / f"{name}.tsv").read_text(encoding="utf-8").splitlines()
        rows = [tuple(line.split("\t")) for line in lines]
        if name == "inputs":
            rows = [(scope, group, module, version, Path(file).name) for scope, group, module, version, file in rows]
        expected, actual = Counter(required), Counter(rows)
        if expected != actual:
            raise ValueError(
                f"{mode} {compiler or 'Compose'} {name} mismatch. "
                f"Missing {expected - actual}. Unexpected {actual - expected}"
            )


def verify_coroutines_inputs(lines, staged, compiler, mode="metadata"):
    if staged.keys() != {CORE, COROUTINES} or compiler not in ("bundled", "current"):
        raise ValueError(f"Invalid coroutines consumer: {compiler}, {list(staged)}")
    expected = {entry[:4] for entry in expected_graph(mode, compiler)["inputs"]}
    for line in lines:
        scope, group, name, version, file = line.split("\t")
        key = (scope, group, name, version)
        if key not in expected:
            raise ValueError(f"Unexpected {compiler} input {key}")
        expected.remove(key)
        if group == "mobi.parchment" and digest(Path(file)) != digest(staged[name]):
            raise ValueError(f"Wrong bytes for {key}")
    if expected:
        raise ValueError(f"Missing {compiler} inputs: {sorted(expected)}")


def consume(project, staged, offline, mode, compiler=None):
    suffix = {"metadata": ".module", "pom": ".pom"}.get(mode)
    if suffix is None or project.name != mode:
        raise ValueError(f"Invalid reader mode {mode!r} for {project}")
    if compiler is not None and (compiler not in ("bundled", "current") or project.parent.name != compiler):
        raise ValueError(f"Invalid compiler {compiler!r} for {project}")
    companion = COMPANION if compiler is None else COROUTINES
    if staged.keys() != {CORE, companion}:
        raise ValueError(f"Unexpected artifacts for {companion}: {list(staged)}")
    repository = project / "consumer-maven"
    repository.mkdir(parents=True)
    for name, archive in staged.items():
        destination = repository / "mobi/parchment" / name / VERSION
        destination.mkdir(parents=True)
        shutil.copy(archive, destination)
        shutil.copy(archive.with_suffix(suffix), destination)

    fixture = ROOT / "checks" / ("compose" if compiler is None else "coroutines")
    shutil.copytree(fixture / "src", project / "src")
    shutil.copy(fixture / "build.gradle.kts", project)
    for name in ("settings.gradle.kts", "record-inputs.gradle.kts", "gradle.properties"):
        shutil.copy(ROOT / "checks/consumers" / name, project)
    catalogs = project / "gradle"
    catalogs.mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", catalogs)
    shutil.copy(ROOT / "examples/compose/gradle/libs.versions.toml", catalogs / "compose.versions.toml")
    gradle(project, offline, "recordInputs", "assembleRelease")
    build = project / "build"
    verify_graph(build, mode, compiler)
    inputs = (build / "inputs.tsv").read_text(encoding="utf-8").splitlines()
    archive = build / "outputs/aar/reader-release.aar"
    if compiler is None:
        verify_inputs(inputs, staged)
        verify_reader(archive, mode)
    else:
        verify_coroutines_inputs(inputs, staged, compiler, mode)
        verify_coroutines_reader(archive, compiler)
    print(f"Verified {mode} {companion} client ({compiler or 'Compose'}) and compile/runtime inputs", flush=True)


def consume_apk(project, staged, offline, mode):
    suffix = {"metadata": ".module", "pom": ".pom"}.get(mode)
    if suffix is None or project.name != mode:
        raise ValueError(f"Invalid reader mode {mode!r} for {project}")
    if staged.keys() != {CORE, COMPANION}:
        raise ValueError(f"Unexpected artifacts for {COMPANION}: {list(staged)}")
    repository = project / "consumer-maven"
    repository.mkdir(parents=True)
    for name, archive in staged.items():
        destination = repository / "mobi/parchment" / name / VERSION
        destination.mkdir(parents=True)
        shutil.copy(archive, destination)
        shutil.copy(archive.with_suffix(suffix), destination)

    fixture = ROOT / "checks/compose/apk"
    shutil.copytree(fixture / "src", project / "src")
    shutil.copy(fixture / "build.gradle.kts", project)
    for name in ("settings.gradle.kts", "gradle.properties"):
        shutil.copy(ROOT / "checks/consumers" / name, project)
    catalogs = project / "gradle"
    catalogs.mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", catalogs)
    shutil.copy(ROOT / "examples/compose/gradle/libs.versions.toml", catalogs / "compose.versions.toml")

    gradle(project, offline, "assembleDebug")
    apk = project / "build/outputs/apk/debug/reader-debug.apk"
    check_compose_apk.verify_apk(apk)
    print(f"Verified {mode} {COMPANION} APK consumer and DEX purity", flush=True)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args(argv)
    with tempfile.TemporaryDirectory(prefix="parchment-compose-") as directory:
        root = Path(directory)
        artifacts = stage(root / "producer-maven", args.offline)
        compose = {name: artifacts[name] for name in (CORE, COMPANION)}
        coroutines = {name: artifacts[name] for name in (CORE, COROUTINES)}
        for mode in ("metadata", "pom"):
            for compiler in ("bundled", "current"):
                consume(root / compiler / mode, coroutines, args.offline, mode, compiler)
            consume(root / "compose" / mode, compose, args.offline, mode)
        consume_apk(root / "compose-apk/metadata", compose, args.offline, "metadata")


if __name__ == "__main__":
    main()
