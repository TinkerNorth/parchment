# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Compile isolated :parchment-compose-native consumers with each metadata format."""

from __future__ import annotations

import argparse
from collections import Counter
import importlib.util
import io
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile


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
    sha256_bytes as digest,
)
from parchment_verify.gradle_runner import (  # noqa: E402
    find_javap,
    read_kotlin_versions,
    run_gradle,
)

_check_companion_payloads = _load_sibling("check_companion_payloads")
_compose = _load_sibling("verify_compose_consumer")


ROOT = Path(__file__).resolve().parents[1]
VERSION = _compose.VERSION
CORE = "parchment"
COMPANION = "parchment-compose-native"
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


def kotlin_versions() -> dict[str, str]:
    return read_kotlin_versions(ROOT)


def open_classes(aar: Path):
    with _open_verified_zip(aar) as archive:
        classes = io.BytesIO(archive.read("classes.jar"))
    classes.name = f"{aar.name}!/classes.jar"
    return _open_verified_zip(classes)


def verify_repackaging(original: Path, release: Path) -> None:
    """Only the encoding of the nested JAR may change in the release transform."""
    for label, opener in (("AAR", _open_verified_zip), ("classes.jar", open_classes)):
        with opener(original) as before, opener(release) as after:
            if before.namelist() != after.namelist():
                raise ValueError(f"{label} entries or order changed during packaging")
            for entry in before.infolist():
                name = entry.filename
                packaged = after.getinfo(name)
                # The JDK writes POSIX mode bits but omits the redundant DOS directory flag.
                if (entry.date_time, entry.external_attr >> 16) != (
                    packaged.date_time, packaged.external_attr >> 16
                ):
                    raise ValueError(f"{label} metadata changed for {name}")
                if label == "AAR" and name == "classes.jar":
                    continue
                if before.read(name) != after.read(name):
                    raise ValueError(f"{label} payload changed for {name}")


def verify_classes(data: bytes) -> frozenset[str]:
    return _check_companion_payloads.verify_classes(data, "compose-native")


def verify_payload(library: Path) -> None:
    _check_companion_payloads.verify_payload(library, "compose-native")


def verify_sources(archive: Path) -> None:
    _compose.verify_sources(archive, "compose-native", repo_root=ROOT)


def verify_compose_native_metadata(library: Path, version: str = VERSION) -> None:
    versions = kotlin_versions()
    compile_deps = (
        ("mobi.parchment", CORE, version),
        ("androidx.compose.runtime", "runtime", None),
        ("androidx.compose.ui", "ui", None),
        ("androidx.compose.foundation", "foundation", None),
        ("org.jetbrains.kotlin", "kotlin-stdlib", versions["kotlin"]),
    )
    runtime_deps = (
        ("androidx.compose.runtime", "runtime-saveable", None),
        ("androidx.compose.animation", "animation", None),
    )
    _compose.verify_kotlin_metadata(
        library, COMPANION, version, compile_deps, runtime_deps, compose_bom=versions["composeBom"],
    )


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
        return subprocess.check_output([find_javap(), "-c", "-v", str(target)], text=True)


def verify_reader(archive: Path, mode: str) -> None:
    code = disassemble(archive, "probe/lazy/ReaderKt.class", mode)
    called = set(INVOKESTATIC_RE.findall(code))
    if missing := REQUIRED_READER_CALLS.difference(called):
        formatted = sorted(f"{owner}.{fn}" for owner, fn in missing)
        raise ValueError(f"Compiled {mode} consumer lacks calls: {formatted}")


def gradle(project: Path, offline: bool, *tasks: str) -> None:
    run_gradle(
        ROOT,
        project,
        tasks,
        offline=offline,
        no_configuration_cache=True,
    )


def stage(repository: Path, offline: bool) -> dict[str, Path]:
    flags = (f"-Dmaven.repo.local={repository}", f"-PVERSION_NAME={VERSION}")
    gradle(ROOT, offline, *flags, ":library:publishToMavenLocal")
    gradle(ROOT / "examples/compose", offline, *flags, ":parchment-compose-native:publishToMavenLocal")
    base = repository / "mobi/parchment"
    staged = {name: base / name / VERSION / f"{name}-{VERSION}.aar" for name in (CORE, COMPANION)}
    release = ROOT / "compose-native/build/outputs/aar" / f"{COMPANION}-release.aar"
    if digest(staged[COMPANION]) != digest(release):
        raise ValueError("Staged compose-native AAR differs from the local release")
    # The Android plugin keeps the input of the release transform under bundleReleaseAar.
    original = ROOT / "compose-native/build/intermediates/aar/release/bundleReleaseAar" / release.name
    verify_repackaging(original, release)
    verify_payload(staged[COMPANION])
    verify_sources(staged[COMPANION].with_name(staged[COMPANION].stem + "-sources.jar"))
    verify_compose_native_metadata(staged[COMPANION])
    verify_sibling_zero_foundation()
    print("Verified compose-native AAR, sources, HTML docs, metadata and sibling Foundation boundary", flush=True)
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
