"""Compile an isolated shelf consumer using each Gradle repository metadata mode."""

import argparse
import hashlib
import io
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile

from check_maven_archives import _open_verified_zip


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-compose-test"
CORE = "parchment"
COMPANION = "parchment-compose"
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
        else:
            required.discard((scope, group, name))
    if expected or required:
        raise ValueError(f"Missing Parchment or Compose inputs {list(expected)} {sorted(required)}")


def classes(aar):
    with ZipFile(aar) as archive, ZipFile(io.BytesIO(archive.read("classes.jar"))) as jar:
        return set(jar.namelist())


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
           ":parchment-compose:publishVerificationPublicationToScratchRepository")
    base = repository / "mobi/parchment"
    staged = {name: base / name / VERSION / f"{name}-{VERSION}.aar" for name in (CORE, COMPANION)}
    verify_library(staged[COMPANION])
    return staged


def verify_library(library):
    package = "mobi/parchment/compose"
    names = classes(library)
    required = {f"{package}/{name}Kt.class" for name in ("ShelfState", "ParchmentShelf")}
    if not required <= names or not any(n.endswith(".kotlin_module") for n in names):
        raise ValueError("Compose AAR lacks the shelf, saver or Kotlin metadata")
    with ZipFile(library) as archive:
        if "res/layout/compose_shelf.xml" not in archive.namelist():
            raise ValueError("Compose AAR lacks the shelf layout")
    verify_sources(library.with_name(library.stem + "-sources.jar"))


def verify_sources(archive):
    expected = {}
    for folder in ("main/java", "main/kotlin", "release/java", "release/kotlin"):
        root = ROOT / "compose/src" / folder
        for source in root.rglob("*.kt"):
            name = source.relative_to(root).as_posix()
            if name in expected:
                raise ValueError(f"Duplicate Kotlin source path: {name}")
            expected[name] = source
    with _open_verified_zip(archive) as jar:
        archived = {name for name in jar.namelist() if name.endswith(".kt")}
        if not expected or archived != expected.keys():
            raise ValueError(f"Kotlin source list mismatch: {sorted(archived ^ expected.keys())}")
        for name, source in expected.items():
            if jar.read(name) != source.read_bytes():
                raise ValueError(f"Staged source differs from checkout: {name}")


def verify_reader(archive, mode):
    if "probe/shelf/ReaderKt.class" not in classes(archive):
        raise ValueError(f"Missing compiled {mode} shelf consumer")


def consume(project, staged, offline, mode):
    fixture = ROOT / "checks/compose"
    shutil.copytree(fixture / "src", project / "src")
    for name in ("settings.gradle.kts", "build.gradle.kts", "gradle.properties"):
        shutil.copy(fixture / name, project)
    catalogs = project / "gradle"
    catalogs.mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", catalogs)
    shutil.copy(ROOT / "examples/compose/gradle/libs.versions.toml", catalogs / "compose.versions.toml")
    flags = ["-PpomOnly=true"] if mode == "pom" else []
    gradle(project, offline, *flags, "recordInputs", "assembleRelease")
    build = project / "build"
    verify_inputs((build / "inputs.tsv").read_text(encoding="utf-8").splitlines(), staged)
    verify_reader(build / "outputs/aar/reader-release.aar", mode)
    print(f"Verified {mode} Compose client and compile/runtime inputs", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="parchment-compose-") as directory:
        root = Path(directory)
        artifacts = stage(root / "consumer-maven", args.offline)
        for mode in ("metadata", "pom"):
            consume(root / mode, artifacts, args.offline, mode)
