"""Validate the packaged, unminified mosaic trial using the Android SDK."""
import argparse
import shutil
import subprocess
from pathlib import Path
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "mobi.parchment.measurement.mosaic"
ACTIVITY = PACKAGE + ".MosaicTrialActivity"
GRID = "mobi.parchment.widget.adapterview.gridpatternview."


def verify_manifest(text):
    manifest = ElementTree.fromstring(text)
    app = manifest.find("application")
    if manifest.get("package") != PACKAGE or app is None:
        raise ValueError("Expected the private mosaic application")
    if manifest.find("instrumentation") is not None or app.get(ANDROID + "debuggable", "false") != "false":
        raise ValueError("Instrumented or debuggable application")
    profiling = app.find("profileable")
    if (profiling is None or profiling.get(ANDROID + "shell") != "true"
            or profiling.get(ANDROID + "enabled", "true") != "true"):
        raise ValueError("Shell profiling is unavailable")
    exported = [a.get(ANDROID + "name") for a in app.findall("activity") if a.get(ANDROID + "exported") == "true"]
    if exported != [ACTIVITY]:
        raise ValueError(f"Unexpected exported activities {exported}")


def verify_classes(classes):
    renderers = ("GridPatternView", "VerticalMosaic", "SparseWorkload", "SparseRenderer")
    expected = {ACTIVITY, PACKAGE + ".MosaicTelemetry", PACKAGE + ".SettledNavigation"}
    expected.update(GRID + name for name in renderers)
    if expected - classes:
        raise ValueError(f"Missing trial classes {sorted(expected - classes)}")
    excluded = (
        "org.junit.", "junit.", "org.hamcrest.", "org.robolectric.", "androidx.test.", "androidx.compose.ui.test.",
        "androidx.recyclerview.", "mobi.parchment.compose.Gallery", "mobi.parchment.compose.ShelfConsumerActivity",
        GRID + "SparseMosaicTest",
    )
    for name in sorted(classes):
        if name.startswith(excluded):
            raise ValueError(f"Unexpected class in trial {name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    analyzer = shutil.which("apkanalyzer")
    if analyzer is None:
        parser.error("Add the Android SDK cmdline-tools bin directory to PATH")

    def analyze(*command):
        return subprocess.check_output([analyzer, *command, args.apk], text=True)

    verify_manifest(analyze("manifest", "print"))
    packages = analyze("dex", "packages", "--defined-only")
    classes = {row.split()[-1] for row in packages.splitlines() if row.startswith("C ")}
    verify_classes(classes)
    print(f"Verified the mosaic trial manifest and {len(classes)} defined classes.")


if __name__ == "__main__":
    main()
