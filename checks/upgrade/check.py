#!/usr/bin/env python3
"""Run published Android clients unchanged and recompiled against staged Parchment AARs."""

import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from zipfile import ZipFile

import device


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
ARTIFACTS = ("parchment", "parchment-recyclerview")
BASELINES = (
    (
        "2.4.0",
        "2.4.0",
        {
            "parchment": "3785e72f3e6dfc2f1d878b0f7fe7d4be94cdeda780bd5d0cbdd021b46f166df7",
            "parchment-recyclerview": "31601a8be19eff47f57d7e02512f74ae985040f522fb9368c32c03fbc0d880e9",
        },
    ),
    (
        "3.0.0",
        "3.0.0",
        {
            "parchment": "98a4db2a13d6bf7a89dd4c17b9792b2ac1b00051df8de6bcb9d72a2352a607c9",
            "parchment-recyclerview": "66fc6d2e7f05ac957a788ccc7f5f9e6f24fb94ff7fbfd9b0a4541af07991a569",
        },
    ),
    (
        "3.1.0",
        "3.1.0",
        {
            "parchment": "90c5c28d38b1a577b757c3ebd8fa29b2b682a8ab565cb72bdec1baa02d7d7dd9",
            "parchment-recyclerview": "9354ef59e2a0734d07ffb70475b6e50d53cda7611e506b6047ed569b8812441c",
        },
    ),
)
SURFACES = {"core": ["parchment"], "bridge": list(ARTIFACTS)}
PHASES = (
    "control-2.4.0",
    "binary-2.4.0",
    "control-3.0.0",
    "binary-3.0.0",
    "control-3.1.0",
    "binary-3.1.0",
    "source",
)
TYPES = ("Debug", "Release")
EXPECTED_HOST_SUITES = {
    "UpgradeTest": 6,
    "RecreationTrackerTest": 42,
}
MAX_GRADLE_ATTEMPTS = 5
RETRY_BASE_DELAY_SECONDS = 30
MAX_RETRY_DELAY_SECONDS = 60
MAVEN_CENTRAL_URL = "https://repo.maven.apache.org/maven2/"
PROBES_310 = {
    "core": ("AdapterSwapKt", "AttachedInputs", "StandaloneInputs", "WorkingRangeOwnershipKt"),
    "bridge": ("HardwarePlaneKt",),
}
CLIENT_CLASSES = {
    "core": (
        "Rows",
        "Parcels",
        "Touches",
        "UpgradeActivity",
        "JavaContractProbe",
        "CandidateProbes",
        "CandidateSurfaceProbes",
        "GridKt",
    ),
    "bridge": (
        "Rows",
        "Parcels",
        "Touches",
        "UpgradeActivity",
        "JavaContractProbe",
        "CandidateProbes",
        "CandidateSurfaceProbes",
        "GalleryKt",
        "BridgeContractProbe",
    ),
}


def digest(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()


def is_maven_central_rate_limit(output):
    in_failure = False
    failures = 0
    block_maven = False
    block_limited = False
    unrelated = False

    def close_block():
        nonlocal unrelated, block_maven, block_limited
        if not block_limited or block_maven:
            unrelated = True
        block_maven = False
        block_limited = False

    for line in output.splitlines():
        if line.startswith("* What went wrong:"):
            if in_failure:
                close_block()
            in_failure = True
            failures += 1
            block_maven = False
            block_limited = False
        elif line.startswith("* Try:"):
            if in_failure:
                close_block()
                in_failure = False
        elif in_failure:
            if re.search(r"Could not (GET|HEAD) ", line):
                if block_maven:
                    unrelated = True
                block_maven = MAVEN_CENTRAL_URL in line
                if not block_maven:
                    unrelated = True
            if "Received status code" in line:
                if block_maven and "Received status code 429 from server:" in line:
                    block_limited = True
                else:
                    unrelated = True
                block_maven = False
            if "There were failing tests" in line or "Compilation failed" in line:
                unrelated = True

    if in_failure:
        close_block()
    return failures > 0 and not unrelated


def _run_gradle_once(command, directory):
    with subprocess.Popen(
        command,
        cwd=directory,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
    ) as process:
        chunks = []
        assert process.stdout is not None
        for line in process.stdout:
            sys.stdout.write(line)
            sys.stdout.flush()
            chunks.append(line)
        return process.wait(), "".join(chunks)


def gradle(directory, offline, *args):
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    command = [
        wrapper,
        "--no-daemon",
        "--max-workers=2",
        "--console=plain",
        "--no-configuration-cache",
    ]
    if offline:
        command.append("--offline")
    full = [*command, *args]
    for attempt in range(1, MAX_GRADLE_ATTEMPTS + 1):
        returncode, output = _run_gradle_once(full, directory)
        if returncode == 0:
            return
        if (
            offline
            or attempt == MAX_GRADLE_ATTEMPTS
            or returncode < 0
            or returncode >= 128
            or not is_maven_central_rate_limit(output)
        ):
            raise subprocess.CalledProcessError(returncode, full, output=output)
        delay = min(RETRY_BASE_DELAY_SECONDS * attempt, MAX_RETRY_DELAY_SECONDS)
        print(
            f"Maven Central rate-limited the Gradle build. "
            f"Starting attempt {attempt + 1} of {MAX_GRADLE_ATTEMPTS} in {delay}s.",
            file=sys.stderr,
            flush=True,
        )
        time.sleep(delay)


def stage(work, offline):
    repo = work / "staged"
    version = "0.0.0-upgrade"
    gradle(ROOT, offline, f"-Dmaven.repo.local={repo}", f"-PVERSION_NAME={version}",
           ":library:publishToMavenLocal", ":recyclerview:publishToMavenLocal")
    hashes = {}
    for artifact in ARTIFACTS:
        folder = repo / "mobi/parchment" / artifact / version
        hashes[artifact] = digest(folder / f"{artifact}-{version}.aar")
    return version, hashes, repo


def verify_inputs(records, library, clients=None):
    version, hashes, _ = library
    expected = {}
    for surface, modules in SURFACES.items():
        for variant in TYPES:
            for scope in ("Compile", "Runtime"):
                name = surface + variant + scope + "Classpath"
                for module in modules:
                    expected[(name, module, version)] = hashes[module]
                if clients is not None:
                    expected[(name, "frozen", surface)] = clients[surface]
    for line in records.splitlines():
        name, module, selected, file = line.split("\t")
        if digest(Path(file)) != expected.pop((name, module, selected), None):
            raise ValueError(f"Unexpected artifact in {name}: {module} {selected} at {file}")
    if expected:
        raise ValueError(f"Missing inputs: {sorted(expected)}")


def project(work, module, library, offline, clients=None, api_level=None):
    version, hashes, repo = library
    (work / "gradle").mkdir(parents=True)
    shutil.copy(ROOT / "gradle/libs.versions.toml", work / "gradle")
    settings = (HERE / "settings.gradle.kts").read_text(encoding="utf-8")
    (work / "settings.gradle.kts").write_text(settings + f'include(":{module}")\n', encoding="utf-8")
    (work / "gradle.properties").write_text("android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2g\n",
                                           encoding="utf-8")
    target = work / module
    shutil.copytree(HERE / module / "src", target / "src")
    shutil.copy(HERE / module / "build.gradle.kts", target)
    shutil.copy(HERE / "artifacts.gradle.kts", target)
    args = [f"-PparchmentVersion={version}", f":{module}:recordInputs", f":{module}:assembleRelease"]
    if api_level:
        args.append(f"-PparchmentApi={api_level}")
    if repo:
        args.append(f"-Pstaged={repo.as_uri()}")
    frozen = None
    if clients:
        (target / "frozen").mkdir()
        frozen = {}
        for surface, archive in clients.items():
            frozen[surface] = digest(archive)
            shutil.copy(archive, target / "frozen" / f"{surface}.aar")
        args += [":app:assembleDebug", ":app:testCoreDebugUnitTest", ":app:testBridgeDebugUnitTest"]
    gradle(work, offline, *args)
    build = target / "build"
    verify_inputs((build / "inputs.tsv").read_text(encoding="utf-8"), library, frozen)
    print(f"{work.name} verified {version} artifacts {hashes}", flush=True)
    return build


def compile_clients(work, library, offline, api_level="2.4.0"):
    build = project(work, "client", library, offline, api_level=api_level)
    clients = {}
    for surface in SURFACES:
        archive = build / f"outputs/aar/client-{surface}-release.aar"
        with ZipFile(archive) as aar, ZipFile(io.BytesIO(aar.read("classes.jar"))) as jar:
            required = CLIENT_CLASSES[surface]
            if api_level in ("3.1.0", "candidate"):
                required += PROBES_310[surface]
            for name in required:
                jar.getinfo("test/parchment/upgrade/" + name + ".class")
        clients[surface] = archive
    return clients


def verify_nullability(work, repo, version, offline):
    fixture = HERE / "contracts/test/parchment/upgrade/InvalidNulls.kt"
    source = work / "client/src/core/java" / fixture.name
    shutil.copy(fixture, source)
    try:
        gradle(work, offline, f"-PparchmentVersion={version}", "-PparchmentApi=candidate",
               f"-Pstaged={repo.as_uri()}", ":client:compileCoreReleaseKotlin")
    except subprocess.CalledProcessError as error:
        task = "Execution failed for task ':client:compileCoreReleaseKotlin'"
        if error.returncode != 1 or error.output.count("* What went wrong:") != 1:
            raise
        if task not in error.output:
            raise
        actual = sorted(line for line in error.output.splitlines() if line.startswith("e:"))
        prefix = f"e: {source.as_uri()}"
        expected = (
            (f"{prefix}:10:5 [RETURN_TYPE_MISMATCH] ", "'WorkloadHintSink?'"),
            (f"{prefix}:13:30 [NULL_FOR_NONNULL_TYPE] ", "'WorkingRangeSpec'"),
        )
        if len(actual) != len(expected):
            raise
        for line, (start, type_name) in zip(actual, expected):
            if not line.startswith(start) or type_name not in line:
                raise
        print("Kotlin rejected the unchecked workload sink and null working range as expected.")
    else:
        raise ValueError("The staged core accepted invalid Kotlin nullability calls")


def run_apps(work, library, clients, args):
    build = project(work, "app", library, args.offline, clients)
    results = {"versions": library[1], "clients": {s: digest(a) for s, a in clients.items()}}
    for surface in SURFACES:
        task = f"test{surface.capitalize()}DebugUnitTest"
        for suite_name, expected_cases in EXPECTED_HOST_SUITES.items():
            path = build / "test-results" / task / f"TEST-test.parchment.runner.{suite_name}.xml"
            suite = ET.parse(path).getroot()
            cases = suite.findall("testcase")
            if len(cases) != expected_cases or any(
                int(suite.get(k)) for k in ("skipped", "errors", "failures")
            ):
                raise ValueError(f"Incomplete API 24, 35, 37 suite in {path}")
        for variant in TYPES:
            key = surface + variant
            outputs = build / "outputs"
            (apk,) = (outputs / "apk" / surface / variant.lower()).glob("*.apk")
            if variant == "Release" and not (outputs / "mapping" / key / "mapping.txt").stat().st_size:
                raise ValueError(f"Missing R8 mapping for {key}")
            if args.output:
                shutil.copy(apk, args.output / f"{work.name}-{key}.apk")
            devices = [device.verify(serial, apk, surface) for serial in args.serial]
            results[key] = {"bytes": apk.stat().st_size, "device_apis": devices, "sha256": digest(apk)}
    return results


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    parser.add_argument("--serial", action="append", default=[],
                        help="Install, exercise and remove each APK on this test device. Repeat for more devices.")
    parser.add_argument("--output", type=Path, help="Store 28 APKs and a digest manifest in a new directory")
    args = parser.parse_args(argv)
    if args.output:
        args.output.mkdir(parents=True)
    build = HERE / "build"
    build.mkdir(exist_ok=True)
    results = {}
    with tempfile.TemporaryDirectory(prefix="trial-", dir=build) as scratch:
        work = Path(scratch)
        candidate = stage(work, args.offline)
        for version, api_level, digests in BASELINES:
            baseline = (version, digests, None)
            clients = compile_clients(
                work / f"published-clients-{version}",
                baseline,
                args.offline,
                api_level=api_level,
            )
            control_phase = f"control-{version}"
            binary_phase = f"binary-{version}"
            results[control_phase] = run_apps(work / control_phase, baseline, clients, args)
            results[binary_phase] = run_apps(work / binary_phase, candidate, clients, args)
            if results[binary_phase]["clients"] != results[control_phase]["clients"]:
                raise ValueError(f"The {version} client changed during the runtime swap")
        rebuilt = compile_clients(
            work / "rebuilt-clients", candidate, args.offline, api_level="candidate"
        )
        results["source"] = run_apps(work / "source", candidate, rebuilt, args)
        verify_nullability(work / "rebuilt-clients", candidate[2], candidate[0], args.offline)
    if tuple(results.keys()) != PHASES:
        raise ValueError(f"Unexpected upgrade phases: expected {PHASES}, got {tuple(results.keys())}")
    report = json.dumps(results, indent=2, sort_keys=True)
    if args.output:
        (args.output / "results.json").write_text(report + "\n", encoding="utf-8")
    print(report)
    if not args.serial:
        print("No devices selected. APK installation and minified runtime checks were skipped.")
    print("Verified 2.4.0, 3.0.0, and 3.1.0 published, binary-swap, and recompiled clients.")


if __name__ == "__main__":
    main()
