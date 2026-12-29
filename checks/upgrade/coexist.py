#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Run a frozen 3.1.0 client with the BOM and all three versionless Kotlin companions."""

import argparse
import json
from pathlib import Path
import re
import shutil
import sys
import tempfile
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parents[1] / "scripts")]

import check
import device
from parchment_verify.archives import verify_bom_module, verify_bom_pom


BASELINE = "3.1.0"
CANDIDATE = "0.0.0-upgrade"
BOM = "parchment-bom"
COMPANIONS = ("parchment-compose", "parchment-compose-native", "parchment-coroutines")
LIBRARIES = ("parchment", *COMPANIONS)
CONSTRAINTS = (*LIBRARIES, "parchment-recyclerview", "parchment-adpf", "parchment-layout-compiler")
MODES = {"pom": "pom", "module": "metadata"}
APK_NAMES = tuple(f"{mode}-{variant}.apk" for mode in MODES for variant in check.TYPES)


def supplement(staged, repo, offline):
    """Stage only the Kotlin companions and platform alongside a private copy of core."""
    version, hashes, source = check.load_staged(staged)
    if version != CANDIDATE:
        raise ValueError(f"Expected staged candidate {CANDIDATE}, got {version}")
    core = artifact(repo, "parchment", version, "aar")
    core.parent.mkdir(parents=True)
    for suffix in ("aar", "pom", "module"):
        shutil.copy(artifact(source, "parchment", version, suffix), core.parent)
    args = (f"-Dmaven.repo.local={repo}", f"-PVERSION_NAME={version}")
    check.gradle(check.ROOT, offline, *args, ":bom:publishToMavenLocal")
    tasks = [f":{name}:publishToMavenLocal" for name in COMPANIONS]
    check.gradle(check.ROOT / "examples/compose", offline, *args, *tasks)
    if check.digest(core) != hashes["parchment"]:
        raise ValueError("Staged core changed during companion publication")
    return repo


def artifact(repo, name, version, suffix):
    return repo / "mobi/parchment" / name / version / f"{name}-{version}.{suffix}"


def prepare(work, repo, version, mode, frozen):
    """Only one format is present, even if a future settings change allows redirects."""
    project = work / MODES[mode]
    for name in (*LIBRARIES, BOM):
        source = artifact(repo, name, version, mode)
        destination = project / "consumer-maven" / source.parent.relative_to(repo)
        destination.mkdir(parents=True)
        shutil.copy(source, destination)
        if name != BOM:
            shutil.copy(artifact(repo, name, version, "aar"), destination)

    for filename in ("gradle.properties", "settings.gradle.kts"):
        shutil.copy(check.ROOT / "checks/consumers" / filename, project)
    (project / "gradle").mkdir()
    shutil.copy(check.ROOT / "gradle/libs.versions.toml", project / "gradle")
    shutil.copy(check.HERE / "coexist/build.gradle.kts", project)
    shutil.copytree(check.HERE / "coexist/src", project / "src")
    shutil.copy(check.HERE / "app/src/main/AndroidManifest.xml", project / "src/main")
    (project / "frozen").mkdir()
    shutil.copy(frozen, project / "frozen/core.aar")
    return project


def verify_inputs(records, version, hashes):
    expected = {}
    for variant in check.TYPES:
        for scope in ("Compile", "Runtime"):
            name = variant.lower() + scope + "Classpath"
            expected[name, BOM, version] = "-"
            for module in LIBRARIES:
                expected[name, module, version] = hashes[module]
            expected[name, "frozen", BASELINE] = hashes["frozen"]

    for line in records.splitlines():
        name, module, selected, path = line.split("\t")
        digest = "-" if path == "-" else check.digest(Path(path))
        if digest != expected.pop((name, module, selected), None):
            raise ValueError(f"Unexpected coexistence input in {name}: {module} {selected} at {path}")
    if expected:
        raise ValueError(f"Missing coexistence inputs: {sorted(expected)}")


def verify_host(path):
    suite = ET.parse(path).getroot()
    cases = suite.findall("testcase")
    expected = ["frozenClientAndCompanions" + sdk for sdk in ("", "[24]", "[35]")]
    if (
        suite.get("tests") != "3"
        or any(suite.get(key) != "0" for key in ("skipped", "errors", "failures"))
        or sorted(case.get("name", "") for case in cases) != expected
        or any(case.find(tag) is not None for case in cases for tag in ("skipped", "error", "failure"))
    ):
        raise ValueError(f"Incomplete coexistence tests on API 24, 35, 37 in {path}")


def apk_record(path):
    if not path.is_file() or not path.stat().st_size:
        raise ValueError(f"Missing or empty APK: {path}")
    return {"sha256": check.digest(path), "bytes": path.stat().st_size}


def unique_fields(pairs):
    result = dict(pairs)
    if len(result) != len(pairs):
        raise ValueError("Duplicate field in coexistence manifest")
    return result


def check_bundle(output, serial, api):
    if api < 24:
        raise ValueError(f"Kotlin companions require API 24 or higher, got {api}")
    if {p.name for p in output.glob("*.apk")} != set(APK_NAMES):
        raise ValueError("Unexpected coexistence APK inventory")
    data = (output / "results.json").read_text(encoding="utf-8")
    report = json.loads(data, object_pairs_hook=unique_fields)
    if not isinstance(report, dict) or set(report) != {"version", "inputs", "apks"}:
        raise ValueError("Malformed coexistence report")
    if report["version"] not in (CANDIDATE, "3.2.0"):
        raise ValueError("Unexpected candidate version")
    hashes = report["inputs"]
    if (
        not isinstance(hashes, dict)
        or set(hashes) != {*LIBRARIES, "frozen"}
        or not all(isinstance(h, str) and re.fullmatch(r"[0-9a-f]{64}", h) for h in hashes.values())
    ):
        raise ValueError("Invalid coexistence inputs")
    actual = {name: apk_record(output / name) for name in APK_NAMES}
    if report["apks"] != actual:
        raise ValueError("Missing, unexpected or tampered coexistence APK")
    for name in APK_NAMES:
        device.verify(serial, output / name, "coexist", api)


def run_project(project, version, hashes, output, offline):
    check.gradle(project, offline, f"-PparchmentVersion={version}",
                 "recordInputs", "testDebugUnitTest", "assembleDebug", "assembleRelease")
    build_dir = project / "build"
    verify_inputs((build_dir / "inputs.tsv").read_text(encoding="utf-8"), version, hashes)
    verify_host(build_dir / "test-results/testDebugUnitTest/TEST-test.parchment.runner.CoexistenceTest.xml")
    outputs = build_dir / "outputs"
    if not (outputs / "mapping/release/mapping.txt").stat().st_size:
        raise ValueError(f"Missing R8 mapping for {project.name}")
    mode = "module" if project.name == "metadata" else "pom"
    for variant in check.TYPES:
        (apk,) = (outputs / "apk" / variant.lower()).glob("*.apk")
        shutil.copy(apk, output / f"{mode}-{variant}.apk")


def build(work, repo, version, output, offline):
    constraints = verify_bom_pom(artifact(repo, BOM, version, "pom"), version, CONSTRAINTS, exact_artifacts=True)
    verify_bom_module(artifact(repo, BOM, version, "module"), version, constraints)
    hashes = {name: check.digest(artifact(repo, name, version, "aar")) for name in LIBRARIES}
    baseline = (BASELINE, check.BASELINE_BY_VERSION[BASELINE][2], None)
    frozen = check.compile_clients(work / "frozen", baseline, offline, BASELINE)["core"]
    hashes["frozen"] = check.digest(frozen)
    for mode in MODES:
        project = prepare(work, repo, version, mode, frozen)
        run_project(project, version, hashes, output, offline)
    apks = {name: apk_record(output / name) for name in APK_NAMES}
    report = {"version": version, "inputs": hashes, "apks": apks}
    (output / "results.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Verified frozen {BASELINE} with {version} Kotlin companions in POM and module modes.")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    inputs = parser.add_mutually_exclusive_group(required=True)
    inputs.add_argument("--staged-repo", type=Path, help="Upgrade stage containing staged.json and repo/")
    inputs.add_argument("--repo", type=Path, help="Complete pre-staged Maven repository, including BOM and Kotlin")
    inputs.add_argument("--bundle", type=Path, help="Replay the four verified APKs from a previous --output")
    parser.add_argument("--version", choices=(CANDIDATE, "3.2.0"), help=f"Version in --repo (default {CANDIDATE})")
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle artifacts")
    parser.add_argument("--output", type=Path, help="New directory for APKs and input digests")
    parser.add_argument("--serial")
    parser.add_argument("--api", type=int)
    args = parser.parse_args(argv)
    if args.version and args.repo is None:
        parser.error("--version requires --repo")
    if args.bundle is not None:
        if args.output is not None or args.offline or not args.serial or args.api is None:
            parser.error("--bundle requires --serial and --api, without --output or --offline")
        check_bundle(args.bundle, args.serial, args.api)
        return
    if args.output is None or args.serial is not None or args.api is not None:
        parser.error("Builds require --output, without --serial or --api")
    args.output.mkdir(parents=True)
    with tempfile.TemporaryDirectory(prefix="parchment-coexist-") as tmp:
        work = Path(tmp).resolve()
        repo = args.repo.resolve() if args.repo else supplement(args.staged_repo, work / "staged", args.offline)
        build(work, repo, args.version or CANDIDATE, args.output, args.offline)


if __name__ == "__main__":
    main()
