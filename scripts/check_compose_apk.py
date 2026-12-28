# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Verify manifest and DEX purity for the internal non-launcher Compose probe APK."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "probe.shelf.apk"
ACTIVITY = PACKAGE + ".ShelfProbeActivity"
MAIN = "android.intent.action.MAIN"
LAUNCHER = "android.intent.category.LAUNCHER"
SHELF = "mobi.parchment.compose.ParchmentShelfKt"
SHELF_STATE = "mobi.parchment.compose.ShelfStateKt"
LIST = "mobi.parchment.widget.adapterview.listview.ListView"
REQUIRED_CLASSES = frozenset({ACTIVITY, SHELF, SHELF_STATE, LIST})
COMPONENT_TAGS = ("activity", "activity-alias", "receiver", "provider", "service")
FORBIDDEN_PREFIXES = (
    "org.junit.",
    "junit.",
    "org.hamcrest.",
    "org.robolectric.",
    "androidx.test.",
    "androidx.compose.ui.test.",
    "androidx.recyclerview.",
    "androidx.paging.",
    "androidx.compose.foundation.",
    "mobi.parchment.compose.lazy.",
    "mobi.parchment.measurement.",
    "mobi.parchment.compose.Gallery",
    "mobi.parchment.compose.ShelfConsumerActivity",
    "mobi.parchment.compose.LazyMosaic",
    "mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic",
)


def find_apkanalyzer():
    analyzer = shutil.which("apkanalyzer")
    if analyzer:
        return analyzer
    for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk = os.environ.get(env_var)
        if not sdk:
            continue
        bin_dir = Path(sdk) / "cmdline-tools/latest/bin"
        for name in ("apkanalyzer", "apkanalyzer.bat"):
            candidate = bin_dir / name
            if candidate.is_file():
                return str(candidate)
    raise ValueError("Add the Android SDK cmdline-tools bin directory to PATH or set ANDROID_HOME/ANDROID_SDK_ROOT")


def verify_manifest(xml):
    manifest = ElementTree.fromstring(xml)
    app = manifest.find("application")
    if manifest.get("package") != PACKAGE or app is None:
        raise ValueError(f"Expected the {PACKAGE} probe application")
    if (
        app.get(ANDROID + "debuggable") != "true"
        or app.get(ANDROID + "testOnly") == "true"
        or manifest.find("instrumentation") is not None
    ):
        raise ValueError("The Compose probe APK must be a non-testOnly debug build without instrumentation")
    if any(
        tag.get(ANDROID + "name") == "android.permission.INTERNET"
        for tag in manifest
        if tag.tag.startswith("uses-permission")
    ):
        raise ValueError("The Compose probe APK must not request INTERNET permission")
    sdk = manifest.find("uses-sdk")
    if sdk is None or sdk.get(ANDROID + "minSdkVersion") != "24":
        raise ValueError("Expected minSdkVersion 24 for the Compose probe APK")

    probe_activities = []
    for child in app:
        if child.tag not in COMPONENT_TAGS:
            continue
        exported = child.get(ANDROID + "exported")
        if exported == "true":
            raise ValueError(
                f"Compose probe APK must not export {child.tag} {child.get(ANDROID + 'name') or '<unnamed>'}"
            )
        if exported is None and child.find("intent-filter") is not None:
            raise ValueError(
                f"Compose probe APK component {child.tag} has an intent-filter without exported=\"false\""
            )
        for intent in child.findall("intent-filter"):
            if any(node.get(ANDROID + "name") == MAIN for node in intent.findall("action")) or any(
                node.get(ANDROID + "name") == LAUNCHER for node in intent.findall("category")
            ):
                raise ValueError("Compose probe APK must not declare a MAIN/LAUNCHER intent-filter")
        if child.tag == "activity" and child.get(ANDROID + "name") == ACTIVITY and exported == "false":
            probe_activities.append(child)

    if len(probe_activities) != 1:
        raise ValueError(f"Expected non-exported {ACTIVITY} in the Compose probe manifest")


def verify_classes(classes):
    missing = REQUIRED_CLASSES - set(classes)
    if missing:
        raise ValueError(f"Missing Compose probe classes {sorted(missing)}")
    for name in sorted(classes):
        if name.startswith(FORBIDDEN_PREFIXES):
            raise ValueError(f"Unexpected Compose probe class {name}")


def verify_apk(apk):
    analyzer = find_apkanalyzer()
    manifest = subprocess.check_output([analyzer, "manifest", "print", str(apk)], text=True)
    verify_manifest(manifest)
    packages = subprocess.check_output([analyzer, "dex", "packages", "--defined-only", str(apk)], text=True)
    classes = {row.split()[-1] for row in packages.splitlines() if row.startswith("C ")}
    verify_classes(classes)
    print(f"Verified the Compose probe APK ({PACKAGE}) and {len(classes)} defined classes.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    verify_apk(parser.parse_args().apk)
