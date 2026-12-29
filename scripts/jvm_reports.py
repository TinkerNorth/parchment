"""Require a passing Gradle result for each test in the standalone Android project's JVM suites."""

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


PROJECTS = ("compose", "coroutines", "compose-native", "checks/paging", "checks/mosaic-trial")


def robolectric_sdks(file, config):
    options = _split_top_level_commas(config or "")
    selectors = [option for option in options if re.match(r"\s*(?:sdk|minSdk|maxSdk)\b", option)]
    if len(selectors) != 1:
        raise ValueError(f"Expected one explicit Robolectric SDK list in {file}")
    match = re.fullmatch(r"\s*sdk\s*=\s*\[\s*([1-9]\d*(?:\s*,\s*[1-9]\d*)*)\s*,?\s*\]\s*", selectors[0])
    if not match:
        raise ValueError(f"Unsupported Robolectric SDK list in {file}: {selectors[0]}")
    sdks = tuple(int(value) for value in match.group(1).split(","))
    if tuple(sorted(set(sdks))) != sdks:
        raise ValueError(f"Expected unique ascending Robolectric SDKs in {file}")
    return sdks


def jvm_names(file, class_annotations, method_annotations, method):
    if any(name in CONFIG_NAMES | RUN_WITH_NAMES for name, _ in method_annotations):
        raise ValueError(f"Unexpected per-method runner configuration in {file}")
    if any(name in SDK_SUPPRESS_NAMES for name, _ in class_annotations + method_annotations):
        raise ValueError(f"Unexpected SDK suppression in {file}")
    runners = [args for name, args in class_annotations if name in RUN_WITH_NAMES]
    configs = [args for name, args in class_annotations if name in CONFIG_NAMES]
    if not runners and not configs:
        return (method,)
    if len(runners) != 1 or len(configs) != 1 or not re.fullmatch(
        r"\s*(?:org\.robolectric\.)?RobolectricTestRunner\s*::\s*class\s*", runners[0] or ""
    ):
        raise ValueError(f"Unsupported JVM test runner or missing configuration in {file}")
    sdks = robolectric_sdks(file, configs[0])
    return tuple(f"{method}[{sdk}]" for sdk in sdks[:-1]) + (method,)


def verify_project(project):
    spec = discover_source_tests(project / "src/test", jvm_names)
    if spec.ignored:
        raise ValueError(f"Ignored JVM tests in {project}: {sorted(spec.ignored)}")
    reports = project / "build/test-results/testDebugUnitTest"
    expected = {reports / f"TEST-{key.split('#', 1)[0]}.xml" for key in spec.active}
    actual = set(reports.rglob("*.xml"))
    if actual != expected:
        raise ValueError(f"JVM report mismatch in {project}: {sorted(str(p) for p in actual ^ expected)}")

    seen = set()
    for path in sorted(expected):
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
    if seen != spec.active:
        raise ValueError(
            f"JVM test mismatch in {project}: missing {sorted(spec.active - seen)}, unexpected {sorted(seen - spec.active)}"
        )
    return len(seen)


if __name__ == "__main__":
    for directory in PROJECTS:
        try:
            count = verify_project(Path(directory))
        except (OSError, ValueError, ET.ParseError) as error:
            sys.exit(f"JVM report check failed: {error}")
        print(f"Verified {count} JVM tests in {directory}")
