"""Find active JUnit cases in host, API 35 and isolated consumer suites."""

import argparse
from collections import Counter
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


def render(root, terms, stream, *, classes=False, cases=False):
    """Use the same literal filters for individual results and counts by test class."""
    if classes:
        print("Project\tLayer\tClass\tMatching results", file=stream)
    elif not terms and not cases:
        print("Project\tLayer\tClasses\tExpected results", file=stream)
    needles = [term.casefold() for term in terms]
    for project, layer, names in sorted(suites(root)):
        if not needles and not classes and not cases:
            count = len({name.partition("#")[0] for name in names})
            print(project, layer, count, len(names), sep="\t", file=stream)
            continue
        counts = Counter()
        for name in sorted(names):
            row = f"{project}\t{layer}\t{name}"
            folded = row.casefold()
            if all(needle in folded for needle in needles):
                if classes:
                    counts[name.partition("#")[0]] += 1
                else:
                    print(row, file=stream)
        for owner, count in sorted(counts.items()):
            print(project, layer, owner, count, sep="\t", file=stream)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--classes", action="store_true", help="Group matching results by test class")
    group.add_argument("--cases", action="store_true", help="List every matching result, even without terms")
    parser.add_argument("terms", nargs="*", help="Match every term in project, layer, class or method")
    args = parser.parse_args()
    try:
        render(Path(__file__).resolve().parents[1], args.terms, sys.stdout, classes=args.classes, cases=args.cases)
    except (OSError, ValueError) as error:
        sys.exit(f"Test discovery failed: {error}")
