# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Build and verify an R8-minified APK consuming all six Parchment AARs with -repackageclasses."""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.0.0-compose-test"
ARTIFACTS = {
    "parchment": "library",
    "parchment-recyclerview": "recyclerview",
    "parchment-adpf": "adpf",
    "parchment-coroutines": "coroutines",
    "parchment-compose": "compose",
    "parchment-compose-native": "compose-native",
}
REQUIRED_MAPPING_KEEPS = (
    "mobi.parchment.adpf.AdpfNativeBridge -> mobi.parchment.adpf.AdpfNativeBridge:",
    "mobi.parchment.widget.adapterview.CarouselGeometry -> mobi.parchment.widget.adapterview.CarouselGeometry:",
    "mobi.parchment.widget.adapterview.JustifiedIndex -> mobi.parchment.widget.adapterview.JustifiedIndex:",
    "mobi.parchment.widget.adapterview.MasonryIndex -> mobi.parchment.widget.adapterview.MasonryIndex:",
    "mobi.parchment.widget.adapterview.ParallaxProjection -> mobi.parchment.widget.adapterview.ParallaxProjection:",
    "mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex -> "
    "mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex:",
    "mobi.parchment.widget.adapterview.gridpatternview.PatternGeometry -> "
    "mobi.parchment.widget.adapterview.gridpatternview.PatternGeometry:",
)
REQUIRED_DEX_MARKERS = (
    b"R8_SMOKE_OK",
    b"R8_COMPOSE_NATIVE_OK",
    b"Lmobi/parchment/adpf/AdpfNativeBridge;",
    b"Lmobi/parchment/widget/adapterview/MasonryIndex;",
    b"Lmobi/parchment/widget/adapterview/JustifiedIndex;",
    b"Lmobi/parchment/widget/adapterview/CarouselGeometry;",
    b"Lmobi/parchment/widget/adapterview/ParallaxProjection;",
    b"Lmobi/parchment/widget/adapterview/gridpatternview/PatternChapterIndex;",
    b"Lmobi/parchment/widget/adapterview/gridpatternview/PatternGeometry;",
)
REPACKAGE_RE = re.compile(r"^\S+ -> obf\.[A-Za-z0-9_$]+:$", re.MULTILINE)


def verify_aar_proguard(aar: Path, module_dir: str, repo_root: Path = ROOT) -> None:
    expected = (repo_root / module_dir / "consumer-rules.pro").read_bytes()
    with zipfile.ZipFile(aar, "r") as archive:
        if "proguard.txt" not in archive.namelist():
            raise ValueError(f"Missing proguard.txt in {aar}")
        actual = archive.read("proguard.txt")
    if actual != expected:
        raise ValueError(f"Staged proguard.txt in {aar} differs from {module_dir}/consumer-rules.pro")


def verify_r8_outputs(mapping_dir: Path, apk: Path) -> None:
    missing_rules = mapping_dir / "missing_rules.txt"
    if missing_rules.is_file():
        lines = [line.strip() for line in missing_rules.read_text(encoding="utf-8").splitlines() if line.strip()]
        non_comments = [line for line in lines if not line.startswith("#")]
        if non_comments:
            raise ValueError(f"R8 reported missing rules in {missing_rules}: {non_comments[:5]}")

    mapping = mapping_dir / "mapping.txt"
    if not mapping.is_file():
        raise ValueError(f"Missing R8 mapping file: {mapping}")
    mapping_text = mapping.read_text(encoding="utf-8")
    if not REPACKAGE_RE.search(mapping_text):
        raise ValueError("R8 mapping.txt lacks -repackageclasses 'obf' entries")
    missing_keeps = [entry for entry in REQUIRED_MAPPING_KEEPS if entry not in mapping_text]
    if missing_keeps:
        raise ValueError(f"R8 mapping.txt lost required keep contracts: {missing_keeps}")

    if not apk.is_file():
        raise ValueError(f"Missing minified APK: {apk}")
    with zipfile.ZipFile(apk, "r") as archive:
        dex_entries = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
        if not dex_entries:
            raise ValueError(f"No DEX files in {apk}")
        dex_bytes = b"".join(archive.read(name) for name in dex_entries)
    missing_markers = [marker.decode("ascii") for marker in REQUIRED_DEX_MARKERS if marker not in dex_bytes]
    if missing_markers:
        raise ValueError(f"Minified DEX stripped required live markers: {missing_markers}")


def gradle(project: Path, offline: bool, *tasks: str) -> None:
    flags = ["--offline"] if offline else []
    subprocess.run(
        [
            str(ROOT / "scripts/gradle-with-maven-retry.sh"),
            "--console=plain",
            "--no-configuration-cache",
            "-p",
            str(project),
            *flags,
            *tasks,
        ],
        cwd=ROOT,
        check=True,
    )


def stage_all(repository: Path, offline: bool) -> dict[str, Path]:
    gradle(
        ROOT,
        offline,
        f"-Dmaven.repo.local={repository}",
        f"-PVERSION_NAME={VERSION}",
        ":library:publishToMavenLocal",
        ":recyclerview:publishToMavenLocal",
        ":adpf:publishToMavenLocal",
    )
    gradle(
        ROOT / "examples/compose",
        offline,
        f"-PcomposeVerificationDirectory={repository}",
        ":parchment-compose:publishVerificationPublicationToScratchRepository",
        ":parchment-compose-native:publishVerificationPublicationToScratchRepository",
        ":parchment-coroutines:publishVerificationPublicationToScratchRepository",
    )
    base = repository / "mobi/parchment"
    staged = {name: base / name / VERSION / f"{name}-{VERSION}.aar" for name in ARTIFACTS}
    for name, module_dir in ARTIFACTS.items():
        verify_aar_proguard(staged[name], module_dir)
    print(f"Verified consumer ProGuard rules in all {len(staged)} staged Parchment AARs", flush=True)
    return staged


def build_minified_consumer(work: Path, repository: Path, offline: bool) -> Path:
    project = work / "r8-consumer"
    shutil.copytree(ROOT / "checks/r8-consumer", project)
    catalogs = project / "gradle"
    catalogs.mkdir()
    shutil.copy(ROOT / "gradle/libs.versions.toml", catalogs)
    shutil.copy(ROOT / "examples/compose/gradle/libs.versions.toml", catalogs / "compose.versions.toml")
    shutil.copytree(repository / "mobi", project / "consumer-maven/mobi")
    gradle(project, offline, "assembleRelease")
    mapping_dir = project / "build/outputs/mapping/release"
    apk = project / "build/outputs/apk/release/r8-consumer-release.apk"
    verify_r8_outputs(mapping_dir, apk)
    print(f"Verified R8 full-mode -repackageclasses 'obf' APK: {apk.name} ({apk.stat().st_size} bytes)", flush=True)
    return apk


def smoke_on_device(apk: Path, serial: str | None) -> None:
    adb = ["adb"]
    if serial:
        adb.extend(["-s", serial])
    subprocess.run([*adb, "install", "-r", str(apk)], check=True)
    try:
        for mode in (0, 3, 7, 8, 9):
            subprocess.run([*adb, "logcat", "-c"], check=True)
            subprocess.run(
                [*adb, "shell", "am", "force-stop", "probe.r8"],
                check=True,
            )
            subprocess.run(
                [
                    *adb,
                    "shell",
                    "am",
                    "start",
                    "-W",
                    "-n",
                    "probe.r8/.R8SmokeActivity",
                    "--ei",
                    "mode",
                    str(mode),
                ],
                check=True,
            )
            deadline = time.monotonic() + 15.0
            matched = ""
            while time.monotonic() < deadline:
                log = subprocess.check_output(
                    [*adb, "logcat", "-d", "-s", "ParchmentR8Smoke:I", "AndroidRuntime:E"],
                    text=True,
                )
                if "FATAL EXCEPTION" in log:
                    raise RuntimeError(f"Minified APK crashed in mode {mode}:\n{log}")
                if "R8_SMOKE_OK" in log:
                    matched = log.strip().splitlines()[-1]
                    break
                time.sleep(0.3)
            if not matched:
                raise RuntimeError(f"Timed out waiting for R8_SMOKE_OK in mode {mode}")
            print(f"Device R8 smoke mode={mode}: {matched}", flush=True)
    finally:
        subprocess.run([*adb, "uninstall", "probe.r8"], check=False)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--device", action="store_true", help="Install and smoke-launch the minified APK via adb.")
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL"))
    args = parser.parse_args(argv)
    with tempfile.TemporaryDirectory(prefix="parchment-r8-") as directory:
        root = Path(directory)
        repo = root / "producer-maven"
        stage_all(repo, args.offline)
        apk = build_minified_consumer(root, repo, args.offline)
        if args.device:
            smoke_on_device(apk, args.serial)
    return 0


if __name__ == "__main__":
    sys.exit(main())
