"""Find active JUnit cases in host, API 35 and isolated consumer suites."""

import argparse
from pathlib import Path
import sys

from android_reports import PROJECTS as DEVICE, discover_tests
from jvm_reports import HOST_PROJECTS, PROJECTS, jvm_cases, suite_options


JVM = PROJECTS + HOST_PROJECTS
FIXTURES = (
    "checks/upgrade/app", "checks/upgrade/coexist",
    "website/tests/consumer/app", "website/tests/consumer/bridge",
)


def suites(root):
    for project in JVM:
        yield project, "JVM", jvm_cases(root / project, **suite_options(project))
    for project in FIXTURES:
        yield project, "Consumer", jvm_cases(root / project)
    for project, _ in DEVICE.values():
        yield project, "Android", discover_tests(root / project).active


def render(root, terms, stream):
    """Count expected results per module or print each matching test for literal search terms."""
    if not terms:
        print("Project\tLayer\tClasses\tExpected results", file=stream)
    needles = [term.casefold() for term in terms]
    for project, layer, cases in sorted(suites(root)):
        if not terms:
            classes = {case.split("#", 1)[0] for case in cases}
            print(project, layer, len(classes), len(cases), sep="\t", file=stream)
            continue
        for case in sorted(cases):
            row = f"{project}\t{layer}\t{case}"
            folded = row.casefold()
            if all(needle in folded for needle in needles):
                print(row, file=stream)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("terms", nargs="*", help="Match every term in project, layer, class or method")
    args = parser.parse_args()
    try:
        render(Path(__file__).resolve().parents[1], args.terms, sys.stdout)
    except (OSError, ValueError) as error:
        sys.exit(f"Test discovery failed: {error}")
