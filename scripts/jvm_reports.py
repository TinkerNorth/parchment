"""Require a passing Gradle result for each test in the selected JVM suites."""

import argparse
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

from android_reports import (
    CONFIG_NAMES,
    RUN_WITH_NAMES,
    SDK_SUPPRESS_NAMES,
    _split_top_level_commas,
    discover_source_tests,
    read_report,
)


CORE_PROJECTS = ("library", "recyclerview", "adpf", "sample", "benchmark", "layout-compiler", "lint")
COMPOSE_PROJECTS = (
    "compose",
    "coroutines",
    "compose-native",
    "checks/paging",
    "checks/mosaic-trial",
    "examples/compose",
    "examples/compose/showcase",
    "examples/compose/benchmark-compose",
)
PROJECTS = ("compose", "coroutines", "compose-native", "checks/paging", "checks/mosaic-trial")
HOST_PROJECTS = (
    "library", "recyclerview", "adpf", "sample", "benchmark", "layout-compiler", "lint",
    "examples/compose", "examples/compose/showcase", "examples/compose/benchmark-compose",
)
ALLOCATION_LAW_PROJECTS = frozenset({"library", "compose-native"})
ALLOCATION_LAW_TASK = "testDebugAllocationLaws"
JAVA_LEVELS = {"N": 24, "N_MR1": 25, "S": 31, "VANILLA_ICE_CREAM": 35, "BAKLAVA": 36}


def _selectors(config):
    options = _split_top_level_commas(config or "")
    return [option for option in options if re.match(r"\s*(?:sdk|minSdk|maxSdk)\b", option)]


def _java_level(token):
    token = token.strip()
    if re.fullmatch(r"[1-9]\d*", token):
        return int(token)
    named = re.fullmatch(r"Build\.VERSION_CODES\.(\w+)", token)
    if named and named[1] in JAVA_LEVELS:
        return JAVA_LEVELS[named[1]]
    raise ValueError(f"Unknown Robolectric SDK {token!r}")


def robolectric_sdks(file, config):
    selectors = _selectors(config)
    if len(selectors) != 1:
        raise ValueError(f"Expected one explicit Robolectric SDK list in {file}")
    if file.suffix == ".java":
        match = re.fullmatch(r"\s*sdk\s*=\s*(?:\{([^{}]+)\}|([\w.]+))\s*", selectors[0])
        if not match:
            raise ValueError(f"Unsupported Java SDK selector in {file}: {selectors[0]}")
        values = match[1].rstrip().removesuffix(",") if match[1] else match[2]
        sdks = tuple(_java_level(value) for value in values.split(","))
    else:
        match = re.fullmatch(r"\s*sdk\s*=\s*\[\s*([1-9]\d*(?:\s*,\s*[1-9]\d*)*)\s*,?\s*\]\s*", selectors[0])
        if not match:
            raise ValueError(f"Unsupported Robolectric SDK list in {file}: {selectors[0]}")
        sdks = tuple(int(value) for value in match.group(1).split(","))
    if tuple(sorted(set(sdks))) != sdks:
        raise ValueError(f"Expected unique ascending Robolectric SDKs in {file}")
    return sdks


def jvm_names(file, class_annotations, method_annotations, method, *, benchmark=False, lint=False):
    java = file.suffix == ".java"
    if any(name in RUN_WITH_NAMES for name, _ in method_annotations):
        raise ValueError(f"Unexpected per-method runner in {file}")
    if any(name in SDK_SUPPRESS_NAMES for name, _ in class_annotations + method_annotations):
        raise ValueError(f"Unexpected SDK suppression in {file}")
    runners = [args for name, args in class_annotations if name in RUN_WITH_NAMES]
    configs = [args for name, args in class_annotations if name in CONFIG_NAMES]
    overrides = [args for name, args in method_annotations if name in CONFIG_NAMES]
    if lint and file.name == "ParchmentLintDetectorsTest.java":
        if runners != ["Parameterized.class"] or configs or overrides:
            raise ValueError(f"Expected parameterized lint language tests in {file}")
        return (f"{method}[kotlin=1.9]", f"{method}[kotlin=2.0]")
    if not runners and not configs and not overrides:
        return (method,)
    # The source scanner replaces a qualifier string with an empty literal.
    qualifier_only = len(overrides) == 1 and re.fullmatch(r'\s*qualifiers\s*=\s*""\s*,?\s*', overrides[0] or "")
    if overrides and not (java or benchmark or qualifier_only):
        raise ValueError(f"Unexpected per-method runner configuration in {file}")
    suffix = r"\.class" if java else r"\s*::\s*class"
    if len(runners) != 1 or not re.fullmatch(
        r"\s*(?:org\.robolectric\.)?RobolectricTestRunner" + suffix + r"\s*", runners[0] or ""
    ):
        raise ValueError(f"Unsupported JVM test runner in {file}")
    if len(configs) > 1 or len(overrides) > 1:
        raise ValueError(f"Ambiguous Robolectric configuration in {file}")
    config = configs[0] if configs else None
    sdks = () if java and not _selectors(config) else robolectric_sdks(file, config)
    # A method that only changes qualifiers inherits the class SDKs.
    if overrides and _selectors(overrides[0]):
        sdks = robolectric_sdks(file, overrides[0])
    return tuple(f"{method}[{sdk}]" for sdk in sdks[:-1]) + (method,)


# The benchmark Gradle build runs this export only with -PbenchmarkSuiteOutput.
EXPORT_CASE = (
    "mobi.parchment.benchmark.ReleaseSuiteExportTest#"
    "exportHostJvmComparativeSuiteWhenOutputPathIsProvided"
)


def jvm_cases(project, *, lint=False, benchmark=False, phase14=False):
    def case_names(*args):
        return jvm_names(*args, lint=lint, benchmark=benchmark)

    source = project / "src/test"
    detector = source / "java/mobi/parchment/lint/ParchmentLintDetectorsTest.java" if lint else None
    spec = discover_source_tests(source, case_names, parameterized_suite=detector)
    active, ignored = spec.active, spec.ignored
    if phase14:
        extra = discover_source_tests(project / "src/phase14Test", case_names)
        duplicate = (active | ignored) & (extra.active | extra.ignored)
        if duplicate:
            raise ValueError(f"Duplicate benchmark declarations: {sorted(duplicate)}")
        active = (active - {EXPORT_CASE}) | extra.active
        ignored = ignored | extra.ignored
    if ignored:
        raise ValueError(f"Ignored JVM tests in {project}: {sorted(ignored)}")
    return active


def suite_options(directory):
    return {
        "phase14": directory == "benchmark",
        "lint": directory == "lint",
        "benchmark": directory == "examples/compose/benchmark-compose",
    }


def verify_project(project, *, task="testDebugUnitTest", extra_tasks=(), **options):
    active = jvm_cases(project, **options)
    expected_names = {f"TEST-{key.split('#', 1)[0]}.xml" for key in active}
    tasks = (task, *extra_tasks)
    seen_names = set()
    seen = set()
    report_paths = []
    for task_name in tasks:
        reports = project / "build/test-results" / task_name
        actual = set(reports.rglob("*.xml")) if reports.is_dir() else set()
        if not actual:
            raise ValueError(f"Missing JVM test reports in {reports}")
        for path in sorted(actual):
            if path.parent != reports:
                raise ValueError(f"Unexpected nested JVM report in {project}: {path}")
            if path.name in seen_names:
                raise ValueError(
                    f"Duplicate JVM test suite {path.name} across tasks {tasks} in {project}"
                )
            seen_names.add(path.name)
            report_paths.append(path)

    if seen_names != expected_names:
        raise ValueError(
            f"JVM report mismatch in {project}: {sorted(seen_names ^ expected_names)}"
        )

    for path in sorted(report_paths):
        suites = read_report(path)
        if len(suites) != 1 or path.name != f"TEST-{suites[0].get('name')}.xml":
            raise ValueError(f"Wrong JVM test suite in {path}")
        suite = suites[0]
        if suite.find(".//skipped") is not None:
            raise ValueError(f"Skipped JVM test in {path}")
        for case in suite.findall("testcase"):
            key = f"{case.get('classname')}#{case.get('name')}"
            if case.get("classname") != suite.get("name") or key in seen:
                raise ValueError(f"Misplaced or duplicate JVM test {key} in {path}")
            seen.add(key)
    if seen != active:
        raise ValueError(
            f"JVM test mismatch in {project}: missing {sorted(active - seen)}, unexpected {sorted(seen - active)}"
        )
    return len(seen)


def selected_projects(*, host=False, core=False, compose=False):
    if core and compose:
        return CORE_PROJECTS + COMPOSE_PROJECTS
    if core:
        return CORE_PROJECTS
    if compose:
        return COMPOSE_PROJECTS
    return PROJECTS + (HOST_PROJECTS if host else ())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", action="store_true", help="Include the root build, Showcase and Compose benchmark")
    parser.add_argument("--core", action="store_true", help="Verify only root Gradle host projects")
    parser.add_argument("--compose", action="store_true", help="Verify only standalone Compose host projects")
    parser.add_argument(
        "--coverage",
        action="store_true",
        help="Verify disjoint union of testDebugUnitTest and testDebugAllocationLaws for coverage runs",
    )
    args = parser.parse_args()
    for directory in selected_projects(host=args.host, core=args.core, compose=args.compose):
        extra = (ALLOCATION_LAW_TASK,) if args.coverage and directory in ALLOCATION_LAW_PROJECTS else ()
        try:
            count = verify_project(
                Path(directory),
                task="test" if directory in ("lint", "layout-compiler") else "testDebugUnitTest",
                extra_tasks=extra,
                **suite_options(directory),
            )
        except (OSError, ValueError, ET.ParseError) as error:
            sys.exit(f"JVM report check failed: {error}")
        suffix = f" (+ {ALLOCATION_LAW_TASK})" if extra else ""
        print(f"Verified {count} JVM tests in {directory}{suffix}")
