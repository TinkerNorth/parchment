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
import subprocess
import tempfile
import tomllib
import xml.etree.ElementTree as ET

from check_companion_payloads import HOST_LAYOUTS, verify_payload
from check_maven_archives import _open_verified_zip, _pom_text


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-compose-test"
CORE = "parchment"
COMPANION = "parchment-compose"
COROUTINES = "parchment-coroutines"
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")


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
    verify_coroutines(staged[COROUTINES])
    verify_coroutines_metadata(staged[COROUTINES])
    print("Verified Compose and coroutines AARs, sources and coroutines metadata", flush=True)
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
    required = {f"mobi/parchment/coroutines/{name}Kt.class" for name in ("ScrollAwait", "ViewportFlow")}
    if missing := required - names:
        raise ValueError(f"Coroutines AAR lacks classes: {sorted(missing)}")
    if not any(name.endswith(".kotlin_module") for name in names):
        raise ValueError("Coroutines AAR lacks Kotlin metadata")
    verify_sources(library.with_name(library.stem + "-sources.jar"), "coroutines")


def kotlin_versions():
    catalog = ROOT / "examples/compose/gradle/libs.versions.toml"
    return tomllib.loads(catalog.read_text(encoding="utf-8"))["versions"]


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
    module = library.with_suffix(".module")
    metadata = json.loads(module.read_text(encoding="utf-8"))
    if metadata.get("formatVersion") != "1.1":
        raise ValueError(f"Unexpected metadata format in {module.name}")
    if tuple(metadata["component"].get(key) for key in ("group", "module", "version")) != identity:
        raise ValueError(f"Wrong coordinates in {module.name}")
    variants = {
        ("library", "java-api", "aar"): (library, api),
        ("library", "java-runtime", "aar"): (library, (*api, dispatcher)),
        ("documentation", "java-runtime", "sources"): (library.with_name(library.stem + "-sources.jar"), ()),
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
        archive, required = variants.pop(role)
        actual = variant.get("dependencies", [])
        expected = [{"group": g, "module": m, "version": {"requires": v}} for g, m, v in required]
        if len(actual) != len(expected) or any(dep not in actual for dep in expected):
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
    code = disassemble(archive, "probe/shelf/ReaderKt.class", mode)
    required = {f"{name}Kt.{name}" for name in HOST_LAYOUTS}
    required.add("ShelfStateKt.rememberShelfStateStore")
    called = re.findall(
        r"^\s*\d+:\s+invokestatic\s+#\d+\s+// Method mobi/parchment/compose/(\w+Kt\.\w+):", code, re.MULTILINE
    )
    if missing := required.difference(called):
        raise ValueError(f"Compiled {mode} consumer lacks calls: {sorted(missing)}")


def verify_coroutines_reader(archive, compiler):
    code = disassemble(archive, "probe/nativeview/ReaderKt.class", compiler)
    metadata = re.findall(r"^\s*kotlin\.Metadata\(\s+mv=\[([\d,]+)\]$", code, re.MULTILINE)
    expected = {"bundled": "2,2,0", "current": "2,4,0"}
    if compiler not in expected or metadata != [expected[compiler]]:
        raise ValueError(f"Wrong {compiler} compiler metadata: {metadata}")
    view = "Lmobi/parchment/widget/adapterview/AbstractAdapterView;"
    required = {
        f"ViewportFlowKt.viewportStates:({view})Lkotlinx/coroutines/flow/Flow;",
        f"ScrollAwaitKt.awaitSmoothScrollToPosition:({view}ILkotlin/coroutines/Continuation;)Ljava/lang/Object;",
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
    direct = (
        ("mobi.parchment", companion, VERSION),
        ("org.jetbrains.kotlin", "kotlin-stdlib", stdlib),
    )
    reports = {
        "direct": [(scope, *dep) for scope in SCOPES for dep in direct],
        "components": [],
        "inputs": [],
    }
    inventory = ROOT / "checks/consumers" / ("compose.tsv" if compiler is None else "coroutines.tsv")
    for line in inventory.read_text(encoding="utf-8").splitlines():
        kind, coordinate, *files = line.replace("{stdlib}", stdlib).split("\t")
        if kind not in ("api", "runtime", "metadata-api") or not files:
            raise ValueError(f"Invalid row in {inventory.name}: {line}")
        if kind == "metadata-api" and mode == "pom":
            continue
        group, name, version = coordinate.split(":")
        scopes = ("releaseRuntimeClasspath",) if kind == "runtime" else SCOPES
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


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="parchment-compose-") as directory:
        root = Path(directory)
        artifacts = stage(root / "producer-maven", args.offline)
        compose = {name: artifacts[name] for name in (CORE, COMPANION)}
        coroutines = {name: artifacts[name] for name in (CORE, COROUTINES)}
        for mode in ("metadata", "pom"):
            for compiler in ("bundled", "current"):
                consume(root / compiler / mode, coroutines, args.offline, mode, compiler)
            consume(root / "compose" / mode, compose, args.offline, mode)
