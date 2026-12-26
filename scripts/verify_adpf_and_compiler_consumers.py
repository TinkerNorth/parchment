# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Verify isolated Kotlin ADPF (B02a) and Layout-Compiler Kotlin DSL (B02b) consumers."""

from __future__ import annotations

import argparse
import hashlib
import io
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-consumer-test"
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")
ADPF_ALLOWED_NON_PARCHMENT = frozenset(
    {
        ("org.jetbrains.kotlin", "kotlin-stdlib"),
        ("org.jetbrains.kotlin", "kotlin-stdlib-common"),
        ("org.jetbrains.kotlin", "kotlin-stdlib-jdk7"),
        ("org.jetbrains.kotlin", "kotlin-stdlib-jdk8"),
        ("org.jetbrains", "annotations"),
    }
)
ADPF_REQUIRED_BYTECODE = (
    "mobi/parchment/adpf/AdpfWorkloadHintSink.isAvailable:()Z",
    "mobi/parchment/adpf/AdpfWorkloadHintSink.create:()Lmobi/parchment/adpf/AdpfWorkloadHintSink;",
    "mobi/parchment/adpf/AdpfWorkloadHintSink.notifyWorkloadIncrease:",
    "mobi/parchment/adpf/AdpfWorkloadHintSink.close:()V",
    "mobi/parchment/widget/adapterview/AbstractAdapterView.setWorkloadHintSink:",
)
COMPILER_REQUIRED_CLASSES = (
    "probe/compiler/generated/CompiledCardRowFactory.class",
    "probe/compiler/CompiledRowHolder.class",
    "probe/compiler/CompiledRowReaderKt.class",
)
COMPILER_REQUIRED_BYTECODE = (
    "probe/compiler/generated/CompiledCardRowFactory",
    "mobi/parchment/widget/adapterview/TypedViewFactory.createView:",
)


def sha256_bytes(path: Path) -> bytes:
    return hashlib.sha256(path.read_bytes()).digest()


def verify_plugin_marker(repository: Path, version: str = VERSION) -> None:
    marker_pom = (
        repository
        / "mobi/parchment/layout-compiler"
        / "mobi.parchment.layout-compiler.gradle.plugin"
        / version
        / f"mobi.parchment.layout-compiler.gradle.plugin-{version}.pom"
    )
    if not marker_pom.is_file():
        raise ValueError(f"Missing Gradle plugin marker POM: {marker_pom}")
    project = ET.parse(marker_pom).getroot()
    deps = project.findall("{*}dependencies/{*}dependency")
    coords = {
        (
            (dep.findtext("{*}groupId") or "").strip(),
            (dep.findtext("{*}artifactId") or "").strip(),
            (dep.findtext("{*}version") or "").strip(),
        )
        for dep in deps
    }
    expected = {("mobi.parchment", "parchment-layout-compiler", version)}
    if coords != expected:
        raise ValueError(f"Unexpected plugin marker dependencies in {marker_pom}: {sorted(coords)}")


def verify_adpf_inputs(lines: list[str], staged: dict[str, Path], version: str = VERSION) -> None:
    if set(staged.keys()) != {"parchment", "parchment-adpf"}:
        raise ValueError(f"Unexpected ADPF staged artifacts: {sorted(staged)}")
    expected = {(scope, name, version): sha256_bytes(path) for name, path in staged.items() for scope in SCOPES}
    for line in lines:
        scope, group, name, resolved_version, file_path = line.split("\t")
        if group == "mobi.parchment":
            key = (scope, name, resolved_version)
            if key not in expected:
                raise ValueError(f"Unexpected Parchment input {key}")
            if sha256_bytes(Path(file_path)) != expected.pop(key):
                raise ValueError(f"Swapped or corrupted bytes for {key}")
        elif (group, name) not in ADPF_ALLOWED_NON_PARCHMENT:
            raise ValueError(f"Unexpected transitive dependency in ADPF consumer ({scope}): {group}:{name}:{resolved_version}")
    if expected:
        raise ValueError(f"Missing required Parchment inputs: {sorted(expected)}")


def verify_adpf_bytecode(javap_output: str) -> None:
    missing = [token for token in ADPF_REQUIRED_BYTECODE if token not in javap_output]
    if missing:
        raise ValueError(f"ADPF Kotlin consumer bytecode missing calls: {missing}")


def verify_compiler_aar_classes(aar: Path) -> set[str]:
    with zipfile.ZipFile(aar, "r") as archive:
        if "classes.jar" not in archive.namelist():
            raise ValueError(f"Missing classes.jar in {aar}")
        jar_bytes = archive.read("classes.jar")
    with zipfile.ZipFile(io.BytesIO(jar_bytes), "r") as jar:
        names = set(jar.namelist())
    missing = [entry for entry in COMPILER_REQUIRED_CLASSES if entry not in names]
    if missing:
        raise ValueError(f"Layout-compiler consumer AAR missing classes: {missing}")
    return names


def verify_compiler_bytecode(javap_output: str) -> None:
    missing = [token for token in COMPILER_REQUIRED_BYTECODE if token not in javap_output]
    if missing:
        raise ValueError(f"Layout-compiler consumer bytecode missing references: {missing}")


def disassemble_aar_class(aar: Path, class_entry: str) -> str:
    with zipfile.ZipFile(aar, "r") as archive:
        jar_bytes = archive.read("classes.jar")
    with zipfile.ZipFile(io.BytesIO(jar_bytes), "r") as jar, tempfile.TemporaryDirectory() as tmp:
        if class_entry not in jar.namelist():
            raise ValueError(f"Missing class {class_entry} in {aar}!/classes.jar")
        target = Path(tmp) / Path(class_entry).name
        target.write_bytes(jar.read(class_entry))
        java_home = os.environ.get("JAVA_HOME")
        javap = str(Path(java_home) / "bin/javap") if java_home else "javap"
        return subprocess.check_output([javap, "-c", "-v", str(target)], text=True)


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


def stage_artifacts(repository: Path, offline: bool) -> dict[str, Path]:
    gradle(
        ROOT,
        offline,
        f"-Dmaven.repo.local={repository}",
        f"-PVERSION_NAME={VERSION}",
        ":library:publishToMavenLocal",
        ":adpf:publishToMavenLocal",
    )
    gradle(
        ROOT / "layout-compiler",
        offline,
        f"-Dmaven.repo.local={repository}",
        f"-PVERSION_NAME={VERSION}",
        "publishToMavenLocal",
    )
    verify_plugin_marker(repository, VERSION)
    base = repository / "mobi/parchment"
    staged = {
        "parchment": base / "parchment" / VERSION / f"parchment-{VERSION}.aar",
        "parchment-adpf": base / "parchment-adpf" / VERSION / f"parchment-adpf-{VERSION}.aar",
    }
    for name, path in staged.items():
        if not path.is_file():
            raise ValueError(f"Missing staged AAR {name}: {path}")
    print("Verified staged library, ADPF, and layout-compiler plugin marker artifacts", flush=True)
    return staged


def verify_adpf_consumer(work: Path, repository: Path, staged: dict[str, Path], offline: bool) -> None:
    project = work / "metadata"
    project.mkdir(parents=True)
    shutil.copytree(ROOT / "checks/adpf-consumer/src", project / "src")
    shutil.copy(ROOT / "checks/adpf-consumer/build.gradle.kts", project)
    for name in ("settings.gradle.kts", "record-inputs.gradle.kts", "gradle.properties"):
        shutil.copy(ROOT / "checks/consumers" / name, project)
    catalogs = project / "gradle"
    catalogs.mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", catalogs)
    shutil.copy(ROOT / "examples/compose/gradle/libs.versions.toml", catalogs / "compose.versions.toml")
    shutil.copytree(repository / "mobi", project / "consumer-maven/mobi")

    gradle(project, offline, "recordInputs", "assembleRelease")
    inputs = (project / "build/inputs.tsv").read_text(encoding="utf-8").splitlines()
    verify_adpf_inputs(inputs, staged)
    aar = project / "build/outputs/aar/reader-release.aar"
    code = disassemble_aar_class(aar, "probe/adpf/AdpfReaderKt.class")
    verify_adpf_bytecode(code)
    print("Verified B02a ADPF Kotlin consumer (zero transitive bloat + exact bytecode)", flush=True)


def verify_layout_compiler_consumer(work: Path, repository: Path, offline: bool) -> None:
    project = work / "layout-compiler-consumer"
    shutil.copytree(ROOT / "checks/layout-compiler-consumer", project)
    shutil.copy(ROOT / "checks/consumers/gradle.properties", project)
    catalogs = project / "gradle"
    catalogs.mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", catalogs)
    shutil.copytree(repository / "mobi", project / "consumer-maven/mobi")

    gradle(project, offline, "assembleRelease")
    aar = project / "build/outputs/aar/layout-compiler-consumer-release.aar"
    verify_compiler_aar_classes(aar)
    java_code = disassemble_aar_class(aar, "probe/compiler/CompiledRowHolder.class")
    kotlin_code = disassemble_aar_class(aar, "probe/compiler/CompiledRowReaderKt.class")
    verify_compiler_bytecode(java_code + "\n" + kotlin_code)
    print("Verified B02b Layout-Compiler Kotlin DSL consumer (plugin marker + Java/Kotlin compilation)", flush=True)


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--only", choices=("all", "adpf", "layout-compiler"), default="all")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    with tempfile.TemporaryDirectory(prefix="parchment-b02ab-") as directory:
        root = Path(directory)
        repo = root / "producer-maven"
        staged = stage_artifacts(repo, args.offline)
        if args.only in ("all", "adpf"):
            verify_adpf_consumer(root / "adpf-run", repo, staged, args.offline)
        if args.only in ("all", "layout-compiler"):
            verify_layout_compiler_consumer(root / "compiler-run", repo, args.offline)
    return 0


if __name__ == "__main__":
    sys.exit(main())
