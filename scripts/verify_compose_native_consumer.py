# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Compile isolated :parchment-compose-native consumers with each metadata format."""

from __future__ import annotations

import argparse
from collections import Counter
import hashlib
import io
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import tomllib

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from check_aar_extras import extract_jar_class_methods  # noqa: E402
from check_companion_payloads import (  # noqa: E402
    AAR_METADATA,
    OPTIONAL_AAR_ENTRIES,
    verify_entries,
    verify_lint_jar,
    verify_manifest,
    verify_profile,
    verify_proguard,
)
from check_maven_archives import _open_verified_zip, _parse_classfile  # noqa: E402


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-compose-test"
CORE = "parchment"
COMPANION = "parchment-compose-native"
PACKAGE = "mobi.parchment.compose.lazy"
MIN_SDK = "24"
MIN_COMPILE_MINOR_SDK = 1
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")

REQUIRED_READER_CALLS = frozenset(
    (
        ("ParchmentStateKt", "rememberParchmentState"),
        ("LazyParchmentPatternKt", "LazyParchmentPattern"),
        ("LazyParchmentPatternKt", "LazyHorizontalParchmentPattern"),
        ("LazyParchmentListKt", "LazyParchmentList"),
        ("LazyParchmentListKt", "LazyParchmentShelf"),
        ("LazyParchmentGridKt", "LazyParchmentGrid"),
        ("LazyParchmentMasonryGridKt", "LazyParchmentMasonryGrid"),
        ("LazyParchmentMasonryGridKt", "LazyParchmentJustifiedGrid"),
        ("LazyParchmentCarouselKt", "LazyParchmentCarousel"),
        ("LazyParchmentPagerKt", "LazyParchmentPager"),
        ("ParchmentParallaxStageKt", "ParchmentParallaxStage"),
        ("ParchmentDepthBackdropKt", "ParchmentDepthBackdrop"),
        ("ParchmentMorphContainerKt", "ParchmentMorphContainer"),
        ("ParchmentSectionScrubberKt", "ParchmentSectionScrubber"),
    )
)

INVOKESTATIC_RE = re.compile(
    r'^\s*\d+:\s+invokestatic\s+#\d+\s+// Method mobi/parchment/compose/lazy/(\w+Kt)\."?(\w+)(?:-[A-Za-z0-9_-]+)?"?:',
    re.MULTILINE,
)


def digest(archive: Path) -> bytes:
    return hashlib.sha256(archive.read_bytes()).digest()


def kotlin_versions() -> dict[str, str]:
    catalog = ROOT / "examples/compose/gradle/libs.versions.toml"
    return tomllib.loads(catalog.read_text(encoding="utf-8"))["versions"]


def open_classes(aar: Path):
    with _open_verified_zip(aar) as archive:
        classes = io.BytesIO(archive.read("classes.jar"))
    classes.name = f"{aar.name}!/classes.jar"
    return _open_verified_zip(classes)


def verify_classes(data: bytes) -> frozenset[str]:
    inventory = ROOT / "checks/consumers/compose-native-classes.txt"
    classes = [line for line in inventory.read_text(encoding="utf-8").splitlines() if line]
    metadata = f"META-INF/{COMPANION}.kotlin_module"
    stream = io.BytesIO(data)
    stream.name = f"{COMPANION}.aar!/classes.jar"
    with _open_verified_zip(stream) as jar:
        verify_entries(jar, {*classes, metadata})
        if not jar.read(metadata):
            raise ValueError(f"Empty Kotlin metadata for {COMPANION}")
        for name in classes:
            owner, _, _ = _parse_classfile(jar.read(name))
            if f"{owner}.class" != name:
                raise ValueError(f"Wrong class in {name}: {owner}")
    return frozenset(name.removesuffix(".class") for name in classes if name.endswith(".class"))


def verify_payload(library: Path) -> None:
    with _open_verified_zip(library) as archive:
        required_entries = {"AndroidManifest.xml", "classes.jar", "R.txt", AAR_METADATA}
        if (ROOT / "compose-native/consumer-rules.pro").is_file():
            required_entries.add("proguard.txt")
        optional_present = verify_entries(
            archive,
            required_entries,
            optional=OPTIONAL_AAR_ENTRIES - required_entries,
        )
        verify_manifest(archive.read("AndroidManifest.xml"), "compose-native", PACKAGE, MIN_SDK)
        expected = (
            "aarFormatVersion=1.0",
            "aarMetadataVersion=1.0",
            "minCompileSdk=37",
            f"minCompileMinorSdk={MIN_COMPILE_MINOR_SDK}",
            "minCompileSdkExtension=0",
            "minAndroidGradlePluginVersion=1.0.0",
            "coreLibraryDesugaringEnabled=false",
        )
        if sorted(archive.read(AAR_METADATA).decode().splitlines()) != sorted(expected):
            raise ValueError("Unexpected compose-native AAR metadata")
        if archive.read("R.txt").decode().strip():
            raise ValueError("Unexpected compose-native resource symbols")
        classes_bytes = archive.read("classes.jar")
        known_classes = verify_classes(classes_bytes)
        if "proguard.txt" in required_entries or "proguard.txt" in optional_present:
            verify_proguard(archive.read("proguard.txt"), "compose-native")
        class_methods = (
            extract_jar_class_methods(classes_bytes, f"{COMPANION}.aar!/classes.jar")
            if any(name in optional_present for name in ("baseline-prof.txt", "startup-prof.txt"))
            else None
        )
        for profile_name in ("baseline-prof.txt", "startup-prof.txt"):
            if profile_name in optional_present:
                verify_profile(
                    archive.read(profile_name),
                    profile_name,
                    "compose-native",
                    known_classes,
                    class_methods=class_methods,
                    classes_jar_bytes=classes_bytes,
                )
        if "lint.jar" in optional_present:
            verify_lint_jar(archive.read("lint.jar"), "compose-native")


def verify_sources(archive: Path) -> None:
    expected: dict[str, Path] = {}
    for folder in ("main/java", "main/kotlin", "release/java", "release/kotlin"):
        root = ROOT / "compose-native/src" / folder
        for source in root.rglob("*.kt"):
            name = source.relative_to(root).as_posix()
            if name in expected:
                raise ValueError(f"Duplicate Kotlin source path: {name}")
            expected[name] = source
    with _open_verified_zip(archive) as jar:
        archived: set[str] = set()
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


def verify_sibling_zero_foundation() -> None:
    """Confirm :parchment-compose and :parchment-coroutines inventories remain free of Foundation."""
    for name in ("compose.tsv", "coroutines.tsv"):
        inventory = ROOT / "checks/consumers" / name
        for line in inventory.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            _, coordinate, *_ = line.split("\t")
            group, artifact, *_ = coordinate.split(":")
            if group == "androidx.compose.foundation" and artifact in {"foundation", "foundation-android"}:
                raise ValueError(f"Unexpected Foundation leak in {name}: {coordinate}")


def verify_inputs(lines: list[str], staged: dict[str, Path]) -> None:
    expected = {(scope, name, VERSION): digest(file) for name, file in staged.items() for scope in SCOPES}
    required = {
        (scope, group, module)
        for scope in SCOPES
        for group, module in (
            ("androidx.compose.runtime", "runtime-android"),
            ("androidx.compose.ui", "ui-android"),
            ("androidx.compose.foundation", "foundation-android"),
            ("androidx.compose.foundation", "foundation-layout-android"),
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
        else:
            required.discard((scope, group, name))
    if expected or required:
        raise ValueError(f"Missing Parchment or Compose Foundation inputs {list(expected)} {sorted(required)}")


def expected_graph(mode: str) -> dict[str, list[tuple[str, ...]]]:
    if mode not in ("metadata", "pom"):
        raise ValueError(f"Unknown reader mode {mode!r}")
    stdlib = kotlin_versions()["kotlin"]
    direct = (
        ("mobi.parchment", COMPANION, VERSION),
        ("org.jetbrains.kotlin", "kotlin-stdlib", stdlib),
    )
    reports: dict[str, list[tuple[str, ...]]] = {
        "direct": [(scope, *dep) for scope in SCOPES for dep in direct],
        "components": [],
        "inputs": [],
    }
    inventory = ROOT / "checks/consumers/compose-native.tsv"
    for line in inventory.read_text(encoding="utf-8").splitlines():
        kind, coordinate, *files = line.split("\t")
        if kind not in ("api", "compile", "runtime", "metadata-api") or not files:
            raise ValueError(f"Invalid row in {inventory.name}: {line}")
        if kind == "metadata-api" and mode == "pom":
            continue
        group, name, version = coordinate.split(":")
        if kind == "compile":
            scopes: tuple[str, ...] = ("releaseCompileClasspath",)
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


def verify_graph(build: Path, mode: str) -> None:
    for name, required in expected_graph(mode).items():
        lines = (build / f"{name}.tsv").read_text(encoding="utf-8").splitlines()
        rows = [tuple(line.split("\t")) for line in lines]
        if name == "inputs":
            rows = [(scope, group, module, version, Path(file).name) for scope, group, module, version, file in rows]
        expected, actual = Counter(required), Counter(rows)
        if expected != actual:
            raise ValueError(
                f"{mode} compose-native {name} mismatch. "
                f"Missing {expected - actual}. Unexpected {actual - expected}"
            )


def disassemble(archive: Path, reader: str, mode: str) -> str:
    with open_classes(archive) as jar, tempfile.TemporaryDirectory() as directory:
        if reader not in jar.namelist():
            raise ValueError(f"Missing compiled {mode} consumer {reader}")
        target = Path(directory) / "ReaderKt.class"
        target.write_bytes(jar.read(reader))
        home = os.environ.get("JAVA_HOME")
        javap = str(Path(home) / "bin/javap") if home else "javap"
        return subprocess.check_output([javap, "-c", "-v", str(target)], text=True)


def verify_reader(archive: Path, mode: str) -> None:
    code = disassemble(archive, "probe/lazy/ReaderKt.class", mode)
    called = set(INVOKESTATIC_RE.findall(code))
    if missing := REQUIRED_READER_CALLS.difference(called):
        formatted = sorted(f"{owner}.{fn}" for owner, fn in missing)
        raise ValueError(f"Compiled {mode} consumer lacks calls: {formatted}")


def gradle(project: Path, offline: bool, *tasks: str) -> None:
    flags = ["--offline"] if offline else []
    subprocess.run(
        [
            str(ROOT / "scripts/gradle-with-maven-retry.sh"),
            "--console=plain",
            "--no-configuration-cache",
            "-p",
            str(project),
            *flags,
            *tasks,
        ],
        cwd=ROOT,
        check=True,
    )


def stage(repository: Path, offline: bool) -> dict[str, Path]:
    gradle(
        ROOT,
        offline,
        f"-Dmaven.repo.local={repository}",
        f"-PVERSION_NAME={VERSION}",
        ":library:publishToMavenLocal",
    )
    gradle(
        ROOT / "examples/compose",
        offline,
        f"-PcomposeVerificationDirectory={repository}",
        ":parchment-compose-native:publishVerificationPublicationToScratchRepository",
    )
    base = repository / "mobi/parchment"
    staged = {name: base / name / VERSION / f"{name}-{VERSION}.aar" for name in (CORE, COMPANION)}
    release = ROOT / "compose-native/build/outputs/aar" / f"{COMPANION}-release.aar"
    if digest(staged[COMPANION]) != digest(release):
        raise ValueError("Staged compose-native AAR differs from the local release")
    verify_payload(staged[COMPANION])
    verify_sources(staged[COMPANION].with_name(staged[COMPANION].stem + "-sources.jar"))
    verify_sibling_zero_foundation()
    print("Verified compose-native AAR, sources, and sibling zero-Foundation boundary", flush=True)
    return staged


def consume(project: Path, staged: dict[str, Path], offline: bool, mode: str) -> None:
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

    fixture = ROOT / "checks/compose-native"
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
    verify_graph(build, mode)
    inputs = (build / "inputs.tsv").read_text(encoding="utf-8").splitlines()
    verify_inputs(inputs, staged)
    verify_reader(build / "outputs/aar/reader-release.aar", mode)
    print(f"Verified {mode} {COMPANION} client and compile/runtime inputs", flush=True)


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args(argv)
    with tempfile.TemporaryDirectory(prefix="parchment-compose-native-") as directory:
        root = Path(directory)
        staged = stage(root / "producer-maven", args.offline)
        for mode in ("metadata", "pom"):
            consume(root / "compose-native" / mode, staged, args.offline, mode)


if __name__ == "__main__":
    main()
