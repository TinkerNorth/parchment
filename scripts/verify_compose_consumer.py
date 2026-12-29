"""Compile isolated Compose and coroutines consumers with each metadata format."""

import argparse
from collections import Counter
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
import tomllib
import xml.etree.ElementTree as ET

import check_compose_apk
from check_companion_payloads import HOST_LAYOUTS, verify_payload
from check_maven_archives import _open_verified_zip, _pom_text


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-compose-test"
CORE = "parchment"
COMPANION = "parchment-compose"
COROUTINES = "parchment-coroutines"
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")
# Direct kotlin-stdlib version injected by AGP 9.5.3's built-in Kotlin support;
# conflict resolution with parchment-coroutines + kotlinx-coroutines selects coroutinesStdlib.
BUNDLED_DIRECT_STDLIB = "2.2.10"


def digest(archive):
    return hashlib.sha256(archive.read_bytes()).digest()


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
    flags = ["--offline"] if offline else []
    subprocess.run(
        [str(ROOT / "scripts/gradle-with-maven-retry.sh"), "--console=plain",
         "--no-configuration-cache", "-p", str(project), *flags, *tasks],
        cwd=ROOT, check=True,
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
    catalog = ROOT / "examples/compose/gradle/libs.versions.toml"
    return tomllib.loads(catalog.read_text(encoding="utf-8"))["versions"]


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
        "name": archive.name, "url": archive.name, "size": archive.stat().st_size,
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
                if (entry.file_size or "\\" in name or ":" in name or not name.isprintable()
                        or any(part in ("", ".", "..") for part in parts)):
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

_FIXED_OPCODE_LENGTHS = {
    **{op: 1 for r in (range(0x00, 0x10), range(0x1A, 0x36), range(0x3B, 0x84), range(0x85, 0x99), range(0xAC, 0xB2)) for op in r},
    **{op: 1 for op in (0xBE, 0xBF, 0xC2, 0xC3)},
    **{op: 2 for op in (0x10, 0x12, *range(0x15, 0x1A), *range(0x36, 0x3B), 0xA9, 0xBC)},
    **{op: 3 for op in (0x11, 0x13, 0x14, 0x84, *range(0x99, 0xA9), *range(0xB2, 0xB9), 0xBB, 0xBD, 0xC0, 0xC1, 0xC6, 0xC7)},
    0xC5: 4,
    **{op: 5 for op in (0xB9, 0xBA, 0xC8, 0xC9)},
}
_WIDE_SUB_OPCODES = frozenset((*range(0x15, 0x1A), *range(0x36, 0x3B), 0xA9))


def _read_u(data, pos, fmt):
    size = struct.calcsize(fmt)
    if pos + size > len(data):
        raise ValueError("Truncated JVM classfile")
    return struct.unpack_from(fmt, data, pos), pos + size


def _parse_constant_pool(data, pos, cp_count):
    pool = {}
    index = 1
    while index < cp_count:
        (tag,), pos = _read_u(data, pos, ">B")
        if tag == 1:
            (length,), pos = _read_u(data, pos, ">H")
            if pos + length > len(data):
                raise ValueError("Truncated CONSTANT_Utf8 entry in JVM classfile")
            pool[index] = (1, data[pos : pos + length].decode("utf-8", errors="replace"))
            pos += length
        elif tag in (3, 4):
            _, pos = _read_u(data, pos, ">4s")
        elif tag in (5, 6):
            _, pos = _read_u(data, pos, ">8s")
            index += 2
            continue
        elif tag == 7:
            (name_idx,), pos = _read_u(data, pos, ">H")
            pool[index] = (7, name_idx)
        elif tag in (8, 16, 19, 20):
            _, pos = _read_u(data, pos, ">H")
        elif tag in (9, 10, 11):
            (cls_idx, nat_idx), pos = _read_u(data, pos, ">HH")
            pool[index] = (tag, cls_idx, nat_idx)
        elif tag == 12:
            (name_idx, desc_idx), pos = _read_u(data, pos, ">HH")
            pool[index] = (12, name_idx, desc_idx)
        elif tag == 15:
            _, pos = _read_u(data, pos, ">BH")
        elif tag in (17, 18):
            _, pos = _read_u(data, pos, ">HH")
        else:
            raise ValueError(f"Unsupported JVM constant pool tag {tag}")
        index += 1
    return pool, pos


def _resolve_methodref(pool, index):
    entry = pool.get(index)
    if entry is None or entry[0] not in (10, 11):
        raise ValueError(f"Invalid invokestatic constant pool reference #{index}")
    cls = pool.get(entry[1])
    nat = pool.get(entry[2])
    if cls is None or cls[0] != 7 or nat is None or nat[0] != 12:
        raise ValueError(f"Malformed method reference #{index}")
    owner = pool.get(cls[1])
    name = pool.get(nat[1])
    desc = pool.get(nat[2])
    if any(item is None or item[0] != 1 for item in (owner, name, desc)):
        raise ValueError(f"Unresolved UTF-8 entry for method reference #{index}")
    return f"{owner[1]}.{name[1]}:{desc[1]}"


def _scan_code_invokestatic(code, pool, calls):
    pc = 0
    end = len(code)
    while pc < end:
        op = code[pc]
        if op == 0xAA:  # tableswitch
            base = pc + 1 + ((4 - ((pc + 1) % 4)) % 4)
            if base + 12 > end:
                raise ValueError("Truncated tableswitch bytecode")
            _, low, high = struct.unpack_from(">iii", code, base)
            if high < low:
                raise ValueError(f"Invalid tableswitch bounds {low}..{high}")
            pc = base + 12 + 4 * (high - low + 1)
            if pc > end:
                raise ValueError("Truncated tableswitch jump table")
        elif op == 0xAB:  # lookupswitch
            base = pc + 1 + ((4 - ((pc + 1) % 4)) % 4)
            if base + 8 > end:
                raise ValueError("Truncated lookupswitch bytecode")
            _, npairs = struct.unpack_from(">ii", code, base)
            if npairs < 0:
                raise ValueError(f"Invalid lookupswitch pair count {npairs}")
            pc = base + 8 + 8 * npairs
            if pc > end:
                raise ValueError("Truncated lookupswitch pairs")
        elif op == 0xC4:  # wide
            if pc + 2 > end:
                raise ValueError("Truncated wide bytecode")
            sub = code[pc + 1]
            if sub == 0x84:
                step = 6
            elif sub in _WIDE_SUB_OPCODES:
                step = 4
            else:
                raise ValueError(f"Unsupported wide sub-opcode 0x{sub:02x}")
            if pc + step > end:
                raise ValueError("Truncated wide operand")
            pc += step
        else:
            step = _FIXED_OPCODE_LENGTHS.get(op)
            if step is None:
                raise ValueError(f"Unsupported JVM opcode 0x{op:02x}")
            if pc + step > end:
                raise ValueError(f"Truncated JVM instruction 0x{op:02x}")
            if op == 0xB8:  # invokestatic
                (method_ref,) = struct.unpack_from(">H", code, pc + 1)
                calls.add(_resolve_methodref(pool, method_ref))
            pc += step


def extract_invokestatic_calls(classfile):
    """Return every 'owner/Class.method:descriptor' invoked via invokestatic in classfile."""
    (magic, _minor, _major, cp_count), pos = _read_u(classfile, 0, ">IHHH")
    if magic != 0xCAFEBABE:
        raise ValueError(f"Invalid JVM classfile magic 0x{magic:08x}")
    pool, pos = _parse_constant_pool(classfile, pos, cp_count)
    (_flags, _this_cls, _super_cls, iface_count), pos = _read_u(classfile, pos, ">HHHH")
    if pos + 2 * iface_count > len(classfile):
        raise ValueError("Truncated JVM interfaces table")
    pos += 2 * iface_count

    (field_count,), pos = _read_u(classfile, pos, ">H")
    for _ in range(field_count):
        (_, _, _, attr_count), pos = _read_u(classfile, pos, ">HHHH")
        for _ in range(attr_count):
            (_attr_name, attr_len), pos = _read_u(classfile, pos, ">HI")
            if pos + attr_len > len(classfile):
                raise ValueError("Truncated JVM field attribute")
            pos += attr_len

    calls = set()
    (method_count,), pos = _read_u(classfile, pos, ">H")
    for _ in range(method_count):
        (_, _, _, attr_count), pos = _read_u(classfile, pos, ">HHHH")
        for _ in range(attr_count):
            (attr_name_idx, attr_len), pos = _read_u(classfile, pos, ">HI")
            if pos + attr_len > len(classfile):
                raise ValueError("Truncated JVM method attribute")
            attr_end = pos + attr_len
            if pool.get(attr_name_idx) == (1, "Code"):
                (_max_stack, _max_locals, code_len), code_start = _read_u(classfile, pos, ">HHI")
                if code_start + code_len > attr_end:
                    raise ValueError("Truncated JVM Code attribute")
                _scan_code_invokestatic(classfile[code_start : code_start + code_len], pool, calls)
            pos = attr_end
    return calls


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
        home = os.environ.get("JAVA_HOME")
        javap = Path(home) / "bin/javap" if home else "javap"
        return subprocess.check_output([javap, "-c", "-v", target], text=True)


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
