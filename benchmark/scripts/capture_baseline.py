#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Capture schema-1 release evidence from already-built artifacts. Requires Python 3.11+."""

import argparse
from datetime import datetime, timezone
import hashlib
import json
import math
from pathlib import Path
import platform
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from zipfile import BadZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
BASELINE = HERE.parent / "results/baselines/pre_overhaul_baseline.json"
sys.path[:0] = [str(HERE), str(ROOT / "scripts")]
import compare_baseline as comparison  # noqa: E402
from compare_baseline import require  # noqa: E402
import suite  # noqa: E402

APP_PACKAGES = {
    "mobi.parchment.sample.": "sample_app",
    "mobi.parchment.showcase.": "showcase_app",
    "probe.r8.": "r8_consumer_app",
}
# The original R8 consumer packaged these probes inside the library namespace.
# Keep that convention for both engine package locations, without counting R classes.
ENGINE_PROBES = {
    "mobi.parchment.widget.adapterview.R8GeometrySpiProbe",
    "mobi.parchment.widget.adapterview.gridpatternview.R8PatternSpiProbe",
    "mobi.parchment.engine.R8GeometrySpiProbe",
    "mobi.parchment.engine.R8PatternSpiProbe",
}


def load_json(path):
    data = comparison.parse(path.read_text(encoding="utf-8"))
    require(isinstance(data, dict), f"Expected JSON object in {path}")
    return data


def run(*args):
    proc = subprocess.run(args, cwd=ROOT, text=True, capture_output=True, timeout=180)
    if proc.returncode:
        raise ValueError(f"{args[0]} exited {proc.returncode}: {proc.stderr.strip()}")
    return proc.stdout


def only_file(directory, pattern):
    matches = [p for p in directory.glob(pattern) if p.is_file()]
    require(len(matches) == 1, f"Expected one {pattern} under {directory}, found {len(matches)}")
    return matches[0]


def aar_payload(path):
    """Compare files inside the AAR and its JARs, independent of ZIP packaging."""
    from parchment_verify.archives import open_verified_zip
    payload = {}
    with open_verified_zip(path) as archive:
        for entry in archive.infolist():
            if entry.is_dir():
                continue
            name = entry.filename
            data = archive.read(entry)
            if name.endswith(".jar"):
                with open_verified_zip(data, f"{path}!{name}") as jar:
                    payload[name] = {p.filename: jar.read(p) for p in jar.infolist() if not p.is_dir()}
            else:
                payload[name] = data
    return payload


def consumer_archives(consumer):
    import check_footprint_budgets as fp
    from check_maven_archives import check_sources
    from parchment_verify.archives import open_verified_zip
    from parchment_verify.manifest import all_artifact_for_module
    from verify_r8_consumers import ARTIFACTS, VERSION, verify_aar_proguard
    repo = consumer / "consumer-maven/mobi/parchment"
    releases = {b.module: ROOT / b.archive for b in fp.load_budgets(ROOT / fp.DEFAULT_CONFIG)
                if b.max_dex_methods is not None}
    archives = {}
    for name, module in ARTIFACTS.items():
        staged = only_file(repo / name, "*/*.aar")
        expected = repo / name / VERSION / f"{name}-{VERSION}.aar"
        require(staged == expected, f"Expected fixture AAR {expected}, found {staged}")
        require(aar_payload(staged) == aar_payload(releases[module]),
                f"Staged {module} AAR differs from project release {releases[module]}")
        verify_aar_proguard(staged, module, ROOT)
        # Both AARs can predate a checkout edit. The same publication includes
        # its Java or Kotlin sources, which can be checked without rebuilding.
        with open_verified_zip(staged.with_name(staged.stem + "-sources.jar")) as sources:
            check_sources(sources, ROOT / module / "src/main/java",
                          source_lang=all_artifact_for_module(module).source_lang)
        archives[module] = staged
    return archives


def class_index(archives):
    from parchment_verify.archives import open_verified_zip
    index = {}
    for module, aar in archives.items():
        with open_verified_zip(aar) as archive, open_verified_zip(
                archive.read("classes.jar"), f"{aar}!classes.jar") as jar:
            classes = [p[:-6].replace("/", ".") for p in jar.namelist() if p.endswith(".class")]
            require(classes, f"No classes in {aar}")
            for name in classes:
                require(name not in index, f"Ambiguous AAR ownership for {name}")
                index[name] = module
    return index


def attribute_dex(packages, mapping, index, app=None, *, app_classes=None):
    """Sum apkanalyzer defined-class rows once, mapped back to pre-R8 owners."""
    names = {}
    for source, target in re.findall(r"^(\S+) -> (\S+):$", mapping, re.MULTILINE):
        require(target not in names, f"Duplicate R8 target {target}")
        names[target] = source
    require(names, "Missing R8 class mappings")
    renamed_packages = {target.rpartition(".")[0] for target, source in names.items()
                        if target != source}
    modules = {}
    seen = set()
    total_methods = None
    defined_methods = 0
    retained_app = False
    namespace = {"defined_classes": 0, "defined_methods": 0, "dex_bytes": 0}
    library = dict(namespace)
    for line in packages.splitlines():
        parts = line.split()
        if parts[:2] == ["P", "d"] and parts[-1] == "<TOTAL>":
            require(total_methods is None and len(parts) == 6, "Malformed apkanalyzer total")
            total_methods = int(parts[2])
        if parts[:1] != ["C"]:
            continue
        require(len(parts) == 6 and parts[1] == "d", f"Malformed defined class row: {line}")
        methods, references, size = map(int, parts[2:5])
        target = parts[5]
        require(0 <= methods <= references and size > 0, f"Invalid class counts for {target}")
        require(target not in seen, f"Duplicate APK class {target}")
        # Standalone mapping excerpts may omit untouched third-party packages.
        # A release APK must provide a complete mapping for all defined classes.
        if target not in names:
            package = target.rpartition(".")[0]
            require(app is None and package and package not in renamed_packages,
                    f"Missing R8 mapping for APK class {target}")
        seen.add(target)
        defined_methods += methods
        owner = names.get(target, target)
        original = owner.partition("$$ExternalSynthetic")[0]
        module = index.get(owner) or index.get(original)
        compiled_app = app_classes is not None and (owner in app_classes or original in app_classes)
        if owner.partition("$")[0] in ENGINE_PROBES and (app_classes is None or compiled_app):
            module = "library"
            compiled_app = False
        is_library = module is not None
        if compiled_app:
            require(not is_library, f"Ambiguous application and library owner: {owner}")
            module = app
            retained_app = True
        elif not is_library and app_classes is None:
            # Only standalone mapping excerpts lack the compiler's class inventory.
            module = next((name for prefix, name in APP_PACKAGES.items()
                           if owner.startswith(prefix)), None)
        # AGP creates resource classes in the application, outside the AAR classes.jar.
        if owner == "mobi.parchment.R" or owner.startswith("mobi.parchment.R$"):
            module = app
        if app is not None and owner.startswith(("mobi.parchment.", "probe.r8.")):
            require(is_library or module == app, f"No matching release input for {owner}")
        buckets = []
        if owner.startswith("mobi.parchment."):
            buckets.append(namespace)
        if is_library:
            buckets.append(library)
        if module:
            buckets.append(modules.setdefault(module, {
                "defined_classes": 0, "defined_methods": 0, "dex_bytes": 0,
                "is_parchment_library": is_library,
            }))
        for bucket in buckets:
            bucket["defined_classes"] += 1
            bucket["defined_methods"] += methods
            bucket["dex_bytes"] += size
    require(library["defined_classes"] > 0, "No retained library classes found")
    require(app_classes is None or retained_app, "No compiled application class retained")
    require(app is None or total_methods is not None, "Missing apkanalyzer total")
    require(total_methods is None or total_methods == defined_methods, "Incomplete defined methods")
    return {
        "apk_defined_classes": len(seen), "apk_defined_methods": defined_methods,
        "by_module": modules,
        **{f"parchment_library_{key}": value for key, value in library.items()},
        **{f"parchment_namespace_{key}": value for key, value in namespace.items()},
    }


def dex_info(name, data):
    from check_footprint_budgets import parse_dex_header
    stats = parse_dex_header(data, name)
    return {
        "name": name, "dex_bytes": len(data), "method_ids_size": stats.method_ids_size,
        "field_ids_size": stats.field_ids_size, "string_ids_size": stats.string_ids_size,
        "class_defs_size": stats.class_defs_size, "type_ids_size": stats.type_ids_size,
        "proto_ids_size": stats.proto_ids_size,
    }


def dex_totals(files):
    if not files:
        return {"dex_methods": None, "dex_bytes": None}
    fields = {
        "bytes": "dex_bytes", "methods": "method_ids_size", "field_ids": "field_ids_size",
        "string_ids": "string_ids_size", "class_defs": "class_defs_size",
        "type_ids": "type_ids_size", "proto_ids": "proto_ids_size",
    }
    return {"dex_file_count": len(files), **{
        f"dex_{key}": sum(row[source] for row in files) for key, source in fields.items()
    }}


def release_mapping(path):
    # R8 hashes the mapping body. Its pg_map_id is a separate value embedded in
    # each DEX, and can differ from pg_map_hash when the build repackages classes.
    mapping = path.read_bytes()
    ids = re.findall(rb"^# pg_map_id: (\S+)$", mapping, re.MULTILINE)
    hashes = list(re.finditer(rb"^# pg_map_hash: SHA-256 ([0-9a-f]{64})\n", mapping, re.MULTILINE))
    require(len(ids) == len(hashes) == 1, f"Missing or ambiguous R8 mapping identity in {path}")
    body = mapping[hashes[0].end():]
    require(hashlib.sha256(body).hexdigest().encode() == hashes[0].group(1),
            f"R8 mapping hash mismatch in {path}")
    return body.decode("utf-8"), ids[0]


def apk_report(project, index, app):
    from parchment_verify.archives import open_verified_zip
    from parchment_verify.gradle_runner import find_apkanalyzer
    outputs = project / "build/outputs"
    apk = only_file(outputs / "apk/release", "*.apk")
    mapping, map_id = release_mapping(outputs / "mapping/release/mapping.txt")
    files = []
    with open_verified_zip(apk) as archive:
        for name in sorted(archive.namelist()):
            if re.fullmatch(r"classes\d*\.dex", name):
                data = archive.read(name)
                ids = re.findall(rb'~~R8\{[^{}]*"pg-map-id":"([^"]+)"', data)
                require(ids == [map_id], f"R8 mapping does not match {apk}!{name}")
                files.append(dex_info(name, data))
    require(files and files[0]["name"] == "classes.dex", f"Missing classes.dex in {apk}")
    for row in files:
        del row["proto_ids_size"], row["type_ids_size"]
    totals = {f"total_{key}": sum(row[key] for row in files) for key in files[0] if key != "name"}
    packages = run(find_apkanalyzer(repo_root=ROOT), "dex", "packages", "--defined-only", str(apk))
    # The Views sample shares the library namespace. Showcase has both Java and Kotlin.
    intermediates = project / "build/intermediates"
    roots = (intermediates / "javac/release/compileReleaseJavaWithJavac/classes",
             intermediates / "built_in_kotlinc/release/compileReleaseKotlin/classes")
    app_classes = {p.relative_to(root).with_suffix("").as_posix().replace("/", ".")
                   for root in roots for p in root.rglob("*.class")}
    require(app_classes, f"Missing release application classes under {intermediates}")
    retained = attribute_dex(packages, mapping, index, app, app_classes=app_classes)
    require(app in retained["by_module"], f"Wrong application mapping for {apk}")
    require(retained["apk_defined_classes"] == totals["total_class_defs_size"]
            and retained["apk_defined_methods"] <= totals["total_method_ids_size"],
            f"Incomplete apkanalyzer output for {apk}")
    return {"apk_name": apk.name, "apk_bytes": apk.stat().st_size,
            "dex_file_count": len(files), "dex_files": files, **totals, **retained}


def aar_dex(archive, d8):
    from parchment_verify.archives import open_verified_zip
    with tempfile.TemporaryDirectory(prefix="parchment-capture-") as tmp:
        directory = Path(tmp)
        jar = directory / "classes.jar"
        with open_verified_zip(archive) as aar:
            jar.write_bytes(aar.read("classes.jar"))
        run(str(d8), "--min-api", "21", "--output", tmp, str(jar))
        files = sorted(directory.glob("classes*.dex"))
        require(files and files[0].name == "classes.dex", f"No D8 output for {archive}")
        return dex_totals([dex_info(p.name, p.read_bytes()) for p in files])


def footprints(archives, version):
    import check_footprint_budgets as fp
    d8 = fp.find_d8(repo_root=ROOT)
    require(d8 is not None, "Android SDK d8 is required")
    result = {}
    for budget in fp.load_budgets(ROOT / fp.DEFAULT_CONFIG):
        is_aar = budget.max_dex_methods is not None
        if is_aar:
            path = archives[budget.module]
            dex = aar_dex(path, d8)
            require(dex["dex_methods"] > 0, f"Empty D8 method table for {path}")
            headroom = budget.max_dex_methods - dex["dex_methods"]
        else:
            path = ROOT / budget.archive.format(version=version)
            dex = dex_totals([])
            with fp.open_verified_zip(path) as jar:
                count = sum(name.endswith(".class") for name in jar.namelist())
            require(count, f"No classes in {path}")
            dex["jar_class_count"] = count
            headroom = None
        size, native = fp.measure_archive_footprint(path)
        deps = fp.count_locked_dependencies(ROOT / budget.lockfile, budget.lockfile_configuration)
        result[budget.module] = {
            "archive": budget.archive, "archive_bytes": size,
            "archive_headroom_bytes": budget.max_archive_bytes - size,
            "dex_methods_headroom": headroom, "runtime_deps": len(deps),
            "so_bytes_per_abi": native, "max_archive_bytes": budget.max_archive_bytes,
            "max_dex_methods": budget.max_dex_methods, "max_runtime_deps": budget.max_runtime_deps,
            "max_so_bytes_per_abi": budget.max_so_bytes_per_abi, **dex,
        }
    return result


def compiler_module(directory, class_files, composable_files, class_count, composable_count):
    # The compiler shares named declaration reports between variants, but writes
    # a separate module summary under each variant. Reject stale test reports.
    module = only_file(directory / "release", "*-module.json")
    base = module.name.removesuffix("-module.json")
    require(class_files == (directory / (base + "-classes.txt"),)
            and composable_files == (directory / (base + "-composables.txt"),),
            f"Mixed Compose reports under {directory}")
    compiler = load_json(module)
    require(comparison.number(compiler, "totalClasses", integer=True) == class_count > 0
            and comparison.number(compiler, "totalComposables", integer=True) >= composable_count > 0,
            f"Inconsistent Compose compiler metrics in {directory}")
    return compiler


def compose_metrics(project, archive=None):
    import check_compose_metrics as metrics
    directory = project / "build/compose-metrics"
    report = metrics.discover_reports(directory)
    classes = report.classes
    composables = report.composables
    compiler = compiler_module(directory, report.class_files, report.composable_files,
                               len(classes), len(composables))
    if archive:
        public_classes, public_functions = metrics.load_public_api_from_archive(archive)
        require(public_functions, f"Missing Kotlin public API metadata in {archive}")
        result = metrics.check_metrics(
            report, public_classes=public_classes, public_composables=public_functions,
            allowlist=metrics.load_allowlist(ROOT / "checks/compose-metrics/allowlist.txt"))
    else:
        result = metrics.check_metrics(report, include_non_public=True)
    require(result.public_classes and result.public_composables,
            f"Reports do not describe the compiled public API in {directory}")

    def class_details(stability):
        return [{
            "name": cls.name, "stability": cls.stability,
            "non_stable_fields": [f for f in cls.fields if not f.startswith("stable ")],
            "runtime_stability": cls.runtime_stability,
            "kotlin_public_api": cls in result.public_classes,
        } for cls in classes if cls.stability == stability]

    non_stable = []
    for comp in composables:
        params = [{"name": p.name, "type": p.param_type, "stability": p.stability, "unused": p.unused}
                  for p in comp.params if p.stability != "stable"]
        if params:
            non_stable.append({
                "name": comp.name, "kotlin_public_api": comp in result.public_composables,
                "restartable": comp.restartable, "skippable": comp.skippable,
                "non_stable_params": params,
            })
    return {
        "check_compose_metrics_exit_code": int(bool(result.violations)),
        "check_compose_metrics_output": "\n".join(
            [result.summary(), *(f"  - {v}" for v in result.violations)]),
        "compiler_module_json": compiler,
        "named_classes_total": len(classes),
        "named_classes_stable": sum(c.stability == "stable" for c in classes),
        "named_classes_runtime": sum(c.stability == "runtime" for c in classes),
        "named_classes_unstable": sum(c.stability == "unstable" for c in classes),
        "public_api_classes_total": len(result.public_classes),
        "public_api_classes_unstable": len(result.unstable_classes),
        "public_api_classes_runtime": sum(c.stability == "runtime" for c in result.public_classes),
        "named_composables_total": len(composables),
        "named_composables_restartable": sum(c.restartable for c in composables),
        "named_composables_skippable": sum(c.skippable for c in composables),
        "named_composables_restartable_non_skippable": [
            c.name for c in composables if c.restartable and not c.skippable],
        "runtime_classes": class_details("runtime"), "unstable_classes": class_details("unstable"),
        "composables_with_non_stable_params": non_stable,
    }


def junit_group(folder, expected, *, include_all=False):
    files = {p.name[5:-4]: p for p in folder.glob("TEST-*.xml")}
    expected = set(expected)
    require(expected and expected <= files.keys(),
            f"Missing test reports under {folder}: {sorted(expected - files.keys())}")
    result = {}
    for name in sorted(files if include_all else expected):
        xml = ET.parse(files[name]).getroot()
        require(xml.tag == "testsuite" and xml.get("name") == name, f"Invalid report for {name}")
        cases = xml.findall("testcase")
        counts = {key: int(xml.attrib[key]) for key in ("tests", "failures", "errors", "skipped")}
        elapsed = float(xml.attrib["time"])
        require(cases and len(cases) == counts["tests"] and math.isfinite(elapsed) and elapsed >= 0
                and all(case.get("classname") == name and case.get("name") for case in cases),
                f"Invalid test inventory for {name}")
        for key, tag in (("errors", "error"), ("failures", "failure"), ("skipped", "skipped")):
            require(sum(case.find(tag) is not None for case in cases) == counts[key],
                    f"Inconsistent {key} in {name}")
        result[name] = {**counts, "time_sec": elapsed}
    return result


def junit_verification(reference):
    groups = {
        "benchmark_debug_unit_tests": "benchmark",
        "library_targeted_perf_tests": "library",
        "compose_native_targeted_perf_tests": "compose-native",
    }
    return {
        name: junit_group(ROOT / project / "build/test-results/testDebugUnitTest",
                          reference[name], include_all=project == "benchmark")
        for name, project in groups.items()
    }


def validate_plan(records):
    plan = suite.build_execution_plan(
        tracks=("candidate", "recycler-control"), workloads=suite.WORKLOADS,
        iterations=5, include_release_axes=True)
    require(len(records) == len(plan) == 270, "Expected exactly 270 host release rows")
    for n, (record, step) in enumerate(zip(records, plan), 1):
        require(isinstance(record, dict), f"Expected JSON object at row {n}")
        step["artifactTrack"] = step.pop("track")
        require(all(record.get(key) == value for key, value in step.items()),
                f"Host row {n} does not match the expected plan: {step}")


def host_suite(path):
    records = [comparison.parse(line) for line in path.read_text(encoding="utf-8").splitlines()]
    validate_plan(records)
    for row in records:
        engine = "parchment" if row["artifactTrack"] == "candidate" else "recycler"
        require(comparison.number(row, "schemaVersion", integer=True) == 1
                and row.get("environment") == "host-jvm" and row.get("engine") == engine,
                "Expected host release rows from the matching engine")
        for field in suite.WORK_METRIC_FIELDS:
            comparison.number(row, field, integer=True)
        for field in suite.HOST_TIMING_FIELDS:
            comparison.number(row, field)
    validation = suite.validate_records(records)
    require(validation["valid"], f"Invalid host suite: {validation['errors'][:3]}")
    summary = suite.serialize_summary_json(suite.analyze_records(records))
    comparison.host_records(summary)
    return summary


def validate_allocation(data, reference, java_version):
    require(f'"{comparison.label(data, "java_version")}"' in java_version,
            "Allocation JVM does not match java -version")
    expected = comparison.probes(reference)
    require(data.get("jvm_flags") == reference["jvm_flags"], "Allocation JVM flags mismatch")
    actual = comparison.probes(data)
    require(list(actual) == list(expected), "Allocation inventory differs from the reference")
    for name, row in actual.items():
        require(all(row[key] == expected[name][key] for key in ("iters", "trials")),
                f"Allocation trial counts differ for {name}")


def metadata():
    from parchment_verify.gradle_runner import read_version_name
    commit = run("git", "rev-parse", "HEAD").strip()
    require(re.fullmatch("[0-9a-f]{40,64}", commit), "Cannot determine git HEAD")
    dirty = bool(run("git", "status", "--porcelain").strip())
    java = subprocess.run(["java", "-version"], cwd=ROOT, text=True, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, check=True, timeout=30)
    version = next((line for line in java.stdout.splitlines()
                    if re.match(r'^(?:java|openjdk) version "[^"]+"', line)), None)
    require(version, "Missing java -version output")
    return {
        "captured_utc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "git_commit": commit, "git_short": commit[:8], "git_dirty": dirty,
        "version_name": read_version_name(ROOT),
        "host_os": f"{platform.system()} {platform.release()} ({platform.machine()})",
        "java_version": version, "physical_devices_touched": False,
        "notes": [
            "Host capture only. FrameMetrics and PSS require separate Android trials.",
            "Staged AARs match project release payloads. Published sources and consumer rules "
            "match the checkout.",
            "Git metadata describes the checkout at capture time. Rebuild all inputs after edits.",
            "Standalone DEX uses d8 --min-api 21. APK class sizes use apkanalyzer dex packages "
            "--defined-only and the release R8 mappings.",
        ],
    }


def capture(consumer, allocation, host_path):
    reference = load_json(BASELINE)
    probes = load_json(allocation)
    meta = metadata()
    for key in ("host_os", "java_version"):
        previous = reference["capture_metadata"][key]
        if meta[key] != previous:
            print(f"Warning: {key} differs from reference ({meta[key]} vs {previous}). "
                  "Matched comparison is unavailable.", file=sys.stderr)
    validate_allocation(probes, reference["pure_jvm_allocation_probes"], meta["java_version"])
    host = host_suite(host_path)
    tests = junit_verification(reference["junit_verification"])
    archives = consumer_archives(consumer)
    index = class_index(archives)
    showcase = ROOT / "examples/compose/showcase"
    result = {
        "schema_version": 1, "capture_metadata": meta,
        "host_jvm_release_suite": host, "junit_verification": tests,
        "pure_jvm_allocation_probes": probes,
        "compose_compiler_metrics": {
            "parchment_compose_native": compose_metrics(
                ROOT / "compose-native", archives["compose-native"]),
            "showcase": compose_metrics(showcase),
        },
        "r8_release_apks": {
            "r8_consumer_release": apk_report(consumer, index, "r8_consumer_app"),
            "sample_release": apk_report(ROOT / "sample", index, "sample_app"),
            "showcase_release": apk_report(showcase, index, "showcase_app"),
        },
        "module_footprints": footprints(archives, meta["version_name"]),
    }
    # Check the output contract even when the host differs from the reference.
    # Budgets and regression verdicts belong to compare_baseline.py.
    comparison.compare(result, result)
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--consumer", type=Path, required=True,
                        help="Built r8-consumer directory with consumer-maven, build/outputs "
                             "and release classes under build/intermediates")
    parser.add_argument("--allocation", type=Path, default=HERE.parent / "build/reports/allocation.json",
                        help="allocBenchmark report (default: benchmark/build/reports/allocation.json)")
    parser.add_argument("--host-suite", type=Path, required=True,
                        help="ReleaseSuiteExportTest JSONL with five iterations and the release axes")
    parser.add_argument("--output", type=Path, required=True, help="Destination JSON capture")
    args = parser.parse_args(argv)
    try:
        require(sys.version_info >= (3, 11), "Capture needs Python 3.11 or newer")
        output = args.output.resolve()
        require(output not in {BASELINE.resolve(), args.allocation.resolve(), args.host_suite.resolve()},
                "Output must be distinct from the reference and input files")
        result = capture(args.consumer.resolve(), args.allocation, args.host_suite)
        text = json.dumps(result, indent=2, sort_keys=True, allow_nan=False) + "\n"
        output.parent.mkdir(exist_ok=True, parents=True)
        with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
            path = Path(tmp) / "capture.json"
            path.write_text(text, encoding="utf-8")
            path.replace(output)
        print(f"Captured {result['capture_metadata']['git_short']} host and release evidence in {output}")
        return 0
    except (OSError, ValueError, KeyError, TypeError, ET.ParseError, BadZipFile,
            subprocess.SubprocessError) as error:
        print(f"Capture failed: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
