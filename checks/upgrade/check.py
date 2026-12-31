#!/usr/bin/env python3
"""Run published Android clients unchanged and recompiled against staged Parchment artifacts."""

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
COMPILER = "parchment-layout-compiler"
ADPF = "parchment-adpf"
ARTIFACTS = {"parchment": "aar", "parchment-recyclerview": "aar", ADPF: "aar", COMPILER: "jar"}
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
            ADPF: "1f9eaa9aeb26de457d54385c3d0bd5d1c161b4674c5e57951af8348ec75e9a25",
            COMPILER: "db3d69dc10845539ae70d92be639e46a24ab32758a0ae250850dfd0d262af5ae",
        },
    ),
)
SURFACES = {
    "core": ("parchment",),
    "bridge": ("parchment", "parchment-recyclerview"),
    "adpf": ("parchment", ADPF),
}
GROUPS = ("2.4.0", "3.0.0", "3.1.0", "source")
BASELINE_BY_VERSION = {
    version: (version, api_level, digests) for version, api_level, digests in BASELINES
}
EXPECTED_GROUP_PHASES = {
    **{version: (f"control-{version}", f"binary-{version}") for version, _, _ in BASELINES},
    "source": ("source",),
}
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
    "UpgradeTest": (
        "configurationRotationPreservesVisibleAnchor",
        "layoutAndRestorationSurviveRecreation",
    ),
    "RecreationTrackerTest": (
        "clearsResumedReplacementIfDestroyedBeforeOriginalDestroys",
        "discardsReplacementDestroyedBeforeResumeAndAcceptsNext",
        "failsFastWhenRecreatedWithNullSavedState",
        "ignoresDestroyedForUnrelatedInstanceOfTrackedType",
        "ignoresOriginalActivityCreatedEvent",
        "ignoresOriginalActivityEventsAndWaitsForDistinctResumedInstance",
        "ignoresResumedForUntrackedInstanceOfTrackedType",
        "ignoresUnrelatedActivityClasses",
        "propagatesInterruptionAndPreservesInterruptFlag",
        "rejectsNonPositiveTimeout",
        "timeoutIncludesDiagnosticLifecycleState",
        "tracksRealRobolectricRecreation",
        "waitsForOriginalDestroyEvenWhenReplacementResumesFirst",
        "wakesBlockedWaiterFastWhenRecreatedWithNullSavedState",
    ),
}
EXPECTED_BENCHMARK_SUITES = {
    "mobi.parchment.benchmark.BenchmarkActivityDrainTest": (
        "aValidFrameCannotHideAnInvalidDeadlineInsideTheWindow",
        "destroyingTheActivityCancelsLatePublication",
        "inputWaiterReceivesSuccessAfterPublication",
        "inputWaiterRejectsACompletedDrainWhoseReportFailed",
        "pairedReportIncludesTheLastQueuedLoss",
        "releaseSuiteWaitsForTheLastQueuedCallback",
        "stalledReleaseSuiteDoesNotPublish",
    ),
    "mobi.parchment.benchmark.BenchmarkCacheReportTest": (
        "countingEveryScrapPoolLeavesBothTypesAvailableForReuse",
        "eachLayerReportsItsOwnRetainedCardsAfterScrolling",
        "nativeAndRecyclerPagesReportCachesInCards",
    ),
}
MAX_GRADLE_ATTEMPTS = 5
RETRY_BASE_DELAY_SECONDS = 30
MAX_RETRY_DELAY_SECONDS = 60
MAVEN_CENTRAL_URL = "https://repo.maven.apache.org/maven2/"
PROBES_310 = {
    "core": (
        "AdapterSwapKt", "AttachedInputs", "StandaloneInputs", "WorkingRangeOwnershipKt",
        "CompiledRowFactory", "LegacySink", "RenderingProbe",
    ),
    "bridge": ("HardwarePlaneKt",),
    "adpf": ("AdpfProbeKt",),
}
PROBES_CANDIDATE = {
    "core": ("CandidateCallbacks",),
    "bridge": ("CandidateCallbacks", "PredictiveProbe"),
    "adpf": ("CandidateCallbacks",),
}
COMMON_CLIENT_CLASSES = (
    "Rows", "Parcels", "Touches", "UpgradeActivity", "JavaContractProbe",
    "CandidateProbes", "CandidateSurfaceProbes",
)
CLIENT_CLASSES = {
    "core": (*COMMON_CLIENT_CLASSES, "GridKt"),
    "bridge": (*COMMON_CLIENT_CLASSES, "GalleryKt", "BridgeContractProbe"),
    "adpf": COMMON_CLIENT_CLASSES,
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
        "--max-workers=4",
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


def artifact_path(repo, artifact, version):
    filename = f"{artifact}-{version}.{ARTIFACTS[artifact]}"
    return repo / "mobi/parchment" / artifact / version / filename


def candidate_version(local, tag=None):
    """Keep private upgrade coordinates identical to the publication rehearsal."""
    if not isinstance(local, str) or not re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}-local", local):
        raise ValueError(f"Invalid preview version: {local!r}")
    version = local.removesuffix("-local")
    newest = max(tuple(map(int, name.split("."))) for name in BASELINE_BY_VERSION)
    if tuple(map(int, version.split("."))) <= newest:
        raise ValueError(f"Upgrade version {version} must follow the published baselines")
    if tag is not None and tag != version:
        raise ValueError(f"Upgrade version {version} does not match the release tag {tag!r}")
    return version


def rehearsal_version():
    versions = json.loads((ROOT / "website/versions.json").read_text(encoding="utf-8"))
    tag = os.environ["GITHUB_REF_NAME"] if os.environ.get("GITHUB_REF_TYPE") == "tag" else None
    return candidate_version(versions["next"]["localVersion"], tag)


def stage(work, offline, repo=None):
    repo = (work / "staged" if repo is None else Path(repo)).resolve()
    version = rehearsal_version()
    gradle(ROOT, offline, f"-Dmaven.repo.local={repo}", f"-PVERSION_NAME={version}",
           ":library:publishToMavenLocal", ":recyclerview:publishToMavenLocal",
           ":adpf:publishToMavenLocal", ":layout-compiler:publishToMavenLocal")
    hashes = {name: digest(artifact_path(repo, name, version)) for name in ARTIFACTS}
    return version, hashes, repo


def stage_only(output, offline):
    output = Path(output).resolve()
    repo = output / "repo"
    version, hashes, repo = stage(output, offline, repo=repo)
    manifest = {"version": version, "hashes": hashes}
    (output / "staged.json").write_text(
        json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8"
    )
    print(f"Staged {version} artifacts into {repo}: {hashes}", flush=True)
    return version, hashes, repo


def load_staged(staged_dir):
    staged_dir = Path(staged_dir).resolve()
    manifest_path = staged_dir / "staged.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if not isinstance(manifest, dict) or set(manifest.keys()) != {"version", "hashes"}:
        raise ValueError(f"Malformed staged manifest in {manifest_path}")
    version = manifest["version"]
    hashes = manifest["hashes"]
    if (
        not isinstance(version, str)
        or not version.strip()
        or "/" in version
        or "\\" in version
        or ".." in version
    ):
        raise ValueError(f"Invalid staged version in {manifest_path}: {version!r}")
    if version != rehearsal_version():
        raise ValueError(f"Unexpected staged candidate in {manifest_path}: {version!r}")
    if not isinstance(hashes, dict) or set(hashes.keys()) != set(ARTIFACTS):
        raise ValueError(f"Unexpected staged artifacts in {manifest_path}: expected {list(ARTIFACTS)}")
    repo = staged_dir / "repo"
    if not repo.is_dir():
        raise ValueError(f"Missing staged Maven repository directory: {repo}")
    verified = {}
    for artifact in ARTIFACTS:
        expected_sha = hashes[artifact]
        if not isinstance(expected_sha, str) or not re.fullmatch(r"[0-9a-f]{64}", expected_sha):
            raise ValueError(f"Invalid SHA-256 for {artifact} in {manifest_path}: {expected_sha!r}")
        path = artifact_path(repo, artifact, version)
        kind = ARTIFACTS[artifact].upper()
        if not path.is_file():
            raise ValueError(f"Missing staged {kind}: {path}")
        actual_sha = digest(path)
        if actual_sha != expected_sha:
            raise ValueError(
                f"Staged {kind} digest mismatch for {artifact}: expected {expected_sha}, got {actual_sha}"
            )
        verified[artifact] = actual_sha
    return version, verified, repo


def includes_adpf(hashes, clients):
    return ADPF in hashes if clients is None else "adpf" in clients


def verify_inputs(records, library, clients=None):
    version, hashes, _ = library
    expected = {}
    for surface in device.surfaces(includes_adpf(hashes, clients)):
        modules = SURFACES[surface]
        for variant in TYPES:
            for scope in ("Compile", "Runtime"):
                name = surface + variant + scope + "Classpath"
                for module in modules:
                    expected[(name, module, version)] = hashes[module]
                if clients is not None:
                    expected[(name, "frozen", surface)] = clients[surface]
    core = None
    for line in records.splitlines():
        name, module, selected, file = line.split("\t")
        if digest(Path(file)) != expected.pop((name, module, selected), None):
            raise ValueError(f"Unexpected artifact in {name}: {module} {selected} at {file}")
        if (name, module) == ("coreDebugRuntimeClasspath", "parchment"):
            core = Path(file)
    if expected:
        raise ValueError(f"Missing inputs: {sorted(expected)}")
    return core


def project(work, module, library, offline, clients=None, api_level=None):
    version, hashes, repo = library
    (work / "gradle").mkdir(parents=True)
    shutil.copy(ROOT / "gradle/libs.versions.toml", work / "gradle")
    settings = (HERE / "settings.gradle.kts").read_text(encoding="utf-8")
    (work / "settings.gradle.kts").write_text(settings + f'include(":{module}")\n', encoding="utf-8")
    with_adpf = includes_adpf(hashes, clients)
    properties = ["android.useAndroidX=true", "org.gradle.jvmargs=-Xmx2g"]
    if with_adpf:
        properties.append("withAdpf=true")
        if module == "client":
            properties.append(f"compilerSha256={hashes[COMPILER]}")
        elif repo:
            properties.append("probeGpu=true")
    (work / "gradle.properties").write_text("\n".join(properties) + "\n", encoding="utf-8")
    target = work / module
    shutil.copytree(HERE / module / "src", target / "src")
    shutil.copy(HERE / module / "build.gradle.kts", target)
    shutil.copy(HERE / "artifacts.gradle.kts", target)
    if module == "client" and with_adpf:
        shutil.copy(HERE / "client/compiler.gradle.kts", target)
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
        args.append(":app:assembleDebug")
        args.extend(f":app:test{surface.capitalize()}DebugUnitTest" for surface in clients)
    gradle(work, offline, *args)
    build = target / "build"
    core = verify_inputs((build / "inputs.tsv").read_text(encoding="utf-8"), library, frozen)
    if module == "app" and repo is None:
        verify_benchmark(version, core, offline)
    print(f"{work.name} verified {version} artifacts {hashes}", flush=True)
    return build


def compile_clients(work, library, offline, api_level="2.4.0"):
    build = project(work, "client", library, offline, api_level=api_level)
    clients = {}
    extended = api_level in ("3.1.0", "candidate")
    for surface in device.surfaces(extended):
        archive = build / f"outputs/aar/client-{surface}-release.aar"
        with ZipFile(archive) as aar, ZipFile(io.BytesIO(aar.read("classes.jar"))) as jar:
            required = CLIENT_CLASSES[surface]
            if extended:
                required += PROBES_310[surface]
            if api_level == "candidate":
                required += PROBES_CANDIDATE[surface]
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


def verify_adpf_payload(apk, records, key):
    rows = (row.split("\t") for row in records.splitlines())
    (runtime,) = (
        path for config, name, _, path in rows if config == key + "RuntimeClasspath" and name == ADPF
    )
    with ZipFile(runtime) as aar, ZipFile(apk) as packaged:
        abis = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        names = sorted(f"{abi}/libparchment_adpf.so" for abi in abis)
        for archive, prefix in ((aar, "jni/"), (packaged, "lib/")):
            # Keep duplicates visible before reading ZIP entries by name.
            files = sorted(
                entry.filename.removeprefix(prefix) for entry in archive.infolist()
                if entry.filename.startswith(prefix) and not entry.is_dir()
            )
            if files != names:
                raise ValueError(f"Unexpected ADPF native files in {archive.filename}: {files}")
        for name in names:
            expected = aar.read("jni/" + name)
            if not expected or packaged.read("lib/" + name) != expected:
                raise ValueError(f"Unexpected ADPF native library {name} in {apk}")


def verify_suite(path, classname, expected, label):
    suite = ET.parse(path).getroot()
    cases = suite.findall("testcase")
    if (
        suite.tag != "testsuite"
        or suite.get("name") != classname
        or suite.get("tests") != str(len(expected))
        or any(suite.get(key) != "0" for key in ("skipped", "errors", "failures"))
        or sorted(case.get("name", "") for case in cases) != sorted(expected)
        or any(case.get("classname") != classname for case in cases)
        or any(case.find(tag) is not None for case in cases for tag in ("skipped", "error", "failure"))
    ):
        raise ValueError(f"Incomplete {label} suite in {path}")


def verify_host_suite(path, suite_name):
    # Robolectric omits the suffix for the last configured SDK (37).
    expected = [method + sdk for method in EXPECTED_HOST_SUITES[suite_name] for sdk in ("[24]", "[35]", "")]
    verify_suite(path, f"test.parchment.runner.{suite_name}", expected, "API 24, 35, 37")


def verify_benchmark(version, core, offline):
    track = f"baseline-{version}"
    reports = ROOT / "benchmark/build/upgrade" / track / "test-results/testDebugUnitTest"
    suites = {reports / f"TEST-{name}.xml": name for name in EXPECTED_BENCHMARK_SUITES}
    filters = []
    for xml, name in suites.items():
        # A skipped Gradle task never runs its normal report cleanup.
        xml.unlink(missing_ok=True)
        filters.extend(("--tests", name))
    gradle(ROOT, offline, "-PbenchmarkUpgrade", f"-PbenchmarkTrack={track}", f"-PbenchmarkAar={core}",
           ":benchmark:testDebugUnitTest", "--rerun", *filters)
    if set(reports.rglob("*.xml")) != set(suites):
        raise ValueError(f"Unexpected or missing benchmark reports for {track}")
    for xml, name in suites.items():
        verify_suite(xml, name, EXPECTED_BENCHMARK_SUITES[name], track)
    count = sum(map(len, EXPECTED_BENCHMARK_SUITES.values()))
    print(f"Verified {count} benchmark tests for {track}", flush=True)


def run_apps(work, library, clients, args):
    expected = device.phase_surfaces(work.name)
    if set(clients) != set(expected):
        raise ValueError(f"Unexpected clients for {work.name}: {sorted(clients)}")
    build = project(work, "app", library, args.offline, clients)
    results = {"versions": library[1], "clients": {s: digest(a) for s, a in clients.items()}}
    for surface in expected:
        task = f"test{surface.capitalize()}DebugUnitTest"
        for suite_name in EXPECTED_HOST_SUITES:
            path = build / "test-results" / task / f"TEST-test.parchment.runner.{suite_name}.xml"
            verify_host_suite(path, suite_name)
        for variant in TYPES:
            key = surface + variant
            outputs = build / "outputs"
            (apk,) = (outputs / "apk" / surface / variant.lower()).glob("*.apk")
            if variant == "Release" and not (outputs / "mapping" / key / "mapping.txt").stat().st_size:
                raise ValueError(f"Missing R8 mapping for {key}")
            if surface == "adpf":
                verify_adpf_payload(apk, (build / "inputs.tsv").read_text(encoding="utf-8"), key)
            if args.output:
                shutil.copy(apk, args.output / f"{work.name}-{key}.apk")
            devices = [device.verify(serial, apk, surface) for serial in args.serial]
            results[key] = {"bytes": apk.stat().st_size, "device_apis": devices, "sha256": digest(apk)}
    return results


def verify_compiler_swap(work, candidate):
    version, hashes, repo = candidate
    compiler = artifact_path(repo, COMPILER, version)
    if digest(compiler) != hashes[COMPILER]:
        raise ValueError(f"Compiler JAR digest mismatch: {compiler}")
    client = work / "client"
    classes = client / "build/compiler/classes"
    frozen = classes / "test/parchment/compiler/CompileRow.class"
    before = digest(frozen)
    output = client / "build/compiler/swapped/CompiledRowFactory.java"
    java = "java.exe" if os.name == "nt" else "java"
    if os.environ.get("JAVA_HOME"):
        java = Path(os.environ["JAVA_HOME"]) / "bin" / java
    subprocess.run(
        [
            java, "-cp", os.pathsep.join(map(str, (classes, compiler))),
            "test.parchment.compiler.CompileRow", client / "src/v31Core/res/layout/compiled_row.xml", output,
        ],
        check=True,
    )
    if before != digest(frozen) or not output.is_file():
        raise ValueError("Missing generated factory or changed compiler client during binary swap")
    print(f"Ran frozen 3.1.0 compiler client {before} against {version} JAR {hashes[COMPILER]}", flush=True)


def run_group(work, candidate, group, args):
    if group in BASELINE_BY_VERSION:
        version, api_level, digests = BASELINE_BY_VERSION[group]
        baseline = (version, digests, None)
        clients = compile_clients(
            work / f"published-clients-{version}",
            baseline,
            args.offline,
            api_level=api_level,
        )
        if version == "3.1.0":
            verify_compiler_swap(work / f"published-clients-{version}", candidate)
        control_phase = f"control-{version}"
        binary_phase = f"binary-{version}"
        control_result = run_apps(work / control_phase, baseline, clients, args)
        binary_result = run_apps(work / binary_phase, candidate, clients, args)
        if binary_result["clients"] != control_result["clients"]:
            raise ValueError(f"The {version} client changed during the runtime swap")
        return {control_phase: control_result, binary_phase: binary_result}
    if group == "source":
        rebuilt = compile_clients(
            work / "rebuilt-clients", candidate, args.offline, api_level="candidate"
        )
        source_result = run_apps(work / "source", candidate, rebuilt, args)
        verify_nullability(work / "rebuilt-clients", candidate[2], candidate[0], args.offline)
        return {"source": source_result}
    raise ValueError(f"Unknown upgrade group: {group!r}")


def _validate_candidate_block(candidate, label):
    if not isinstance(candidate, dict) or set(candidate.keys()) != {"version", "hashes"}:
        raise ValueError(f"Malformed candidate metadata in {label}")
    version = candidate["version"]
    hashes = candidate["hashes"]
    if version != rehearsal_version():
        raise ValueError(f"Unexpected candidate version in {label}: {version!r}")
    if not isinstance(hashes, dict) or set(hashes.keys()) != set(ARTIFACTS):
        raise ValueError(f"Unexpected candidate artifacts in {label}")
    for artifact, sha in hashes.items():
        if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-f]{64}", sha):
            raise ValueError(f"Invalid candidate SHA-256 for {artifact} in {label}: {sha!r}")
    return {"version": version, "hashes": dict(hashes)}


def merge_parts(parts_dir, output_dir):
    if not parts_dir.is_dir():
        raise ValueError(f"Parts directory does not exist: {parts_dir}")
    entries = list(parts_dir.iterdir())
    names = {entry.name for entry in entries}
    if names != set(GROUPS) or any(not entry.is_dir() for entry in entries):
        raise ValueError(
            f"Unexpected or missing group directories in {parts_dir}: "
            f"expected {list(GROUPS)}, got {sorted(names)}"
        )

    merged = {}
    expected_candidate = None
    for group in GROUPS:
        part_dir = parts_dir / group
        part_path = part_dir / "part.json"
        if not part_path.is_file():
            raise ValueError(f"Missing part manifest: {part_path}")
        part = json.loads(part_path.read_text(encoding="utf-8"))
        if not isinstance(part, dict) or set(part.keys()) != {"group", "candidate", "phases"}:
            raise ValueError(f"Malformed part manifest: {part_path}")
        if part["group"] != group:
            raise ValueError(f"Mismatched group in {part_path}: expected {group!r}, got {part['group']!r}")
        candidate = _validate_candidate_block(part["candidate"], part_path)
        if expected_candidate is None:
            expected_candidate = candidate
        elif candidate != expected_candidate:
            raise ValueError(
                f"Candidate mismatch across parts in {part_path}: "
                f"expected {expected_candidate}, got {candidate}"
            )

        phases = part["phases"]
        expected_phases = EXPECTED_GROUP_PHASES[group]
        if not isinstance(phases, dict) or set(phases.keys()) != set(expected_phases):
            raise ValueError(
                f"Unexpected phases in {part_path}: expected {list(expected_phases)}, "
                f"got {sorted(phases) if isinstance(phases, dict) else type(phases).__name__}"
            )

        expected_files = {"part.json"}
        for phase in expected_phases:
            for surface in device.phase_surfaces(phase):
                for variant in TYPES:
                    expected_files.add(f"{phase}-{surface}{variant}.apk")
        actual_entries = list(part_dir.iterdir())
        actual_names = {entry.name for entry in actual_entries}
        if actual_names != expected_files or any(not entry.is_file() for entry in actual_entries):
            raise ValueError(
                f"Unexpected or missing files in {part_dir}: "
                f"missing {sorted(expected_files - actual_names)}, "
                f"unexpected {sorted(actual_names - expected_files)}"
            )

        for phase in expected_phases:
            if not isinstance(phases[phase], dict):
                raise ValueError(f"Malformed phase {phase!r} in {part_path}")

            clients = phases[phase].get("clients")
            if (
                not isinstance(clients, dict)
                or set(clients) != set(device.phase_surfaces(phase))
                or any(not isinstance(sha, str) or not re.fullmatch(r"[0-9a-f]{64}", sha)
                       for sha in clients.values())
            ):
                raise ValueError(f"Unexpected clients for {phase!r} in {part_path}")

        if group in BASELINE_BY_VERSION:
            if phases[f"control-{group}"]["clients"] != phases[f"binary-{group}"]["clients"]:
                raise ValueError(f"The {group} client changed during the runtime swap in {part_path}")

        for phase in expected_phases:
            phase_result = phases[phase]
            if phase.startswith("control-"):
                baseline_ver = phase.removeprefix("control-")
                expected_versions = BASELINE_BY_VERSION[baseline_ver][2]
            else:
                expected_versions = expected_candidate["hashes"]
            if phase_result.get("versions") != expected_versions:
                raise ValueError(
                    f"Unexpected artifact digests for phase {phase!r} in {part_path}: "
                    f"expected {expected_versions}, got {phase_result.get('versions')}"
                )
            for surface in device.phase_surfaces(phase):
                for variant in TYPES:
                    key = surface + variant
                    entry = phase_result.get(key)
                    expected_sha = entry.get("sha256") if isinstance(entry, dict) else None
                    if not isinstance(expected_sha, str) or not re.fullmatch(r"[0-9a-f]{64}", expected_sha):
                        raise ValueError(f"Missing or invalid APK sha256 for {phase}-{key} in {part_path}")
                    src_apk = part_dir / f"{phase}-{key}.apk"
                    actual_sha = digest(src_apk)
                    if actual_sha != expected_sha:
                        raise ValueError(
                            f"APK digest mismatch for {src_apk}: expected {expected_sha}, got {actual_sha}"
                        )
                    shutil.copy2(src_apk, output_dir / src_apk.name)
            merged[phase] = phase_result

    if tuple(merged.keys()) != PHASES:
        raise ValueError(f"Unexpected upgrade phases: expected {PHASES}, got {tuple(merged.keys())}")
    report = json.dumps(merged, indent=2, sort_keys=True)
    (output_dir / "results.json").write_text(report + "\n", encoding="utf-8")
    return merged


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    parser.add_argument("--serial", action="append", default=[],
                        help="Install, exercise and remove each APK on this test device. Repeat for more devices.")
    parser.add_argument("--output", type=Path, help="Store outputs and digest manifest in a new directory")
    parser.add_argument("--stage-only", action="store_true",
                        help="Stage candidate Android libraries and layout compiler plus staged.json into --output")
    parser.add_argument("--staged-repo", type=Path,
                        help="Directory produced by --stage-only containing repo/ and staged.json")
    parser.add_argument("--group", choices=GROUPS,
                        help="Run a single upgrade group against --staged-repo")
    parser.add_argument("--merge-parts", type=Path,
                        help="Verify and merge four per-group part directories into --output")
    args = parser.parse_args(argv)

    group_mode = args.staged_repo is not None or args.group is not None
    active_modes = sum(bool(flag) for flag in (args.stage_only, group_mode, args.merge_parts is not None))
    if active_modes > 1:
        parser.error("Choose at most one of --stage-only, --staged-repo/--group, or --merge-parts")
    if args.stage_only:
        if args.output is None:
            parser.error("--stage-only requires --output")
        if args.serial:
            parser.error("--stage-only cannot be combined with --serial")
    if group_mode:
        if args.staged_repo is None or args.group is None:
            parser.error("--staged-repo and --group must be supplied together")
    if args.merge_parts is not None:
        if args.output is None:
            parser.error("--merge-parts requires --output")
        if args.serial or args.offline:
            parser.error("--merge-parts cannot be combined with --serial or --offline")

    if args.output:
        args.output.mkdir(parents=True)

    if args.stage_only:
        stage_only(args.output, args.offline)
        return

    if args.merge_parts is not None:
        merged = merge_parts(args.merge_parts, args.output)
        print(json.dumps(merged, indent=2, sort_keys=True))
        print("Merged and verified all 4 upgrade groups (7 phases, 34 APKs).")
        return

    build = HERE / "build"
    build.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="trial-", dir=build) as scratch:
        work = Path(scratch)
        if group_mode:
            candidate = load_staged(args.staged_repo)
            group_results = run_group(work, candidate, args.group, args)
            part_payload = {
                "group": args.group,
                "candidate": {"version": candidate[0], "hashes": candidate[1]},
                "phases": group_results,
            }
            report = json.dumps(part_payload, indent=2, sort_keys=True)
            if args.output:
                (args.output / "part.json").write_text(report + "\n", encoding="utf-8")
            print(report)
            if not args.serial:
                print("No devices selected. APK installation and minified runtime checks were skipped.")
            print(f"Verified upgrade group {args.group}.")
            return

        results = {}
        candidate = stage(work, args.offline)
        for group in GROUPS:
            results.update(run_group(work, candidate, group, args))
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
