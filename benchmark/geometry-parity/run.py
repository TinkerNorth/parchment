#!/usr/bin/env python3
"""Compare viewport geometry in two independent Robolectric runs."""

import argparse
import difflib
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
BASELINE = "92cfb7a5afcb567c55c534e391060b3a3a56205b"
REPORT = ROOT / "build/reports/geometry-parity"
PACKAGE = Path("mobi/parchment/widget/adapterview")
PROBE = "ViewportGeometryProbe"
CLASS = ".".join((*PACKAGE.parts, PROBE))
CONTRACT = PACKAGE / "listview/FixedItemExtentProvider.java"
SNAPSHOTS = 480


def capture(revision, use_working_sources, offline):
    with TemporaryDirectory(prefix="parchment-geometry-") as directory:
        checkout = Path(directory)
        archive = checkout / "project.tar"
        subprocess.run(["git", "archive", "--output", archive, revision], cwd=ROOT, check=True)
        subprocess.run(["tar", "-xf", archive], cwd=checkout, check=True)
        archive.unlink()
        src = checkout / "library/src"
        if use_working_sources:
            shutil.rmtree(src / "main")
            shutil.copytree(ROOT / "library/src/main", src / "main")
        configurations = src / "test/res/xml"
        configurations.mkdir(parents=True, exist_ok=True)
        for resource in (HERE / "configurations").glob("*.xml"):
            shutil.copyfile(resource, configurations / resource.name)
        tests = src / "test/java"
        shutil.copyfile(HERE / f"{PROBE}.java", tests / PACKAGE / f"{PROBE}.java")
        if not (src / "main/java" / CONTRACT).is_file():
            # The baseline needs the interface only to compile the probe's opt-in list adapter.
            (tests / CONTRACT).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / "library/src/main/java" / CONTRACT, tests / CONTRACT)
        gradle = [str(checkout / "gradlew")]
        if offline:
            gradle.append("--offline")
        subprocess.run(
            [*gradle, ":library:testDebugUnitTest", "--tests", CLASS], cwd=checkout, check=True
        )
        report = checkout / "library/build/test-results/testDebugUnitTest" / f"TEST-{CLASS}.xml"
        stdout = ET.parse(report).findtext("system-out", "")
        frames = [line for line in stdout.splitlines() if line.startswith("viewport ")]
        if len(frames) != SNAPSHOTS:
            raise RuntimeError(f"Expected {SNAPSHOTS} geometry snapshots, found {len(frames)}")
        return frames


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", default=BASELINE, help="Git revision for the measured layout")
    parser.add_argument("--offline", action="store_true", help="Use preloaded Gradle dependencies")
    args = parser.parse_args()
    REPORT.mkdir(parents=True, exist_ok=True)
    baseline = capture(args.baseline, False, args.offline)
    (REPORT / "baseline.txt").write_text("\n".join(baseline) + "\n")
    candidate = capture(args.baseline, True, args.offline)
    (REPORT / "candidate.txt").write_text("\n".join(candidate) + "\n")
    if candidate != baseline:
        diff = difflib.unified_diff(baseline, candidate, "baseline", "candidate", lineterm="")
        print("\n".join(diff))
        raise SystemExit(1)
    print(f"{len(candidate)} geometry snapshots match. Captures are in {REPORT}")


if __name__ == "__main__":
    main()
