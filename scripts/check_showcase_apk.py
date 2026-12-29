# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Check the developer-facing showcase APK built from the standalone Compose project."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "mobi.parchment.showcase"
ACTIVITY = PACKAGE + ".ShowcaseActivity"
MAIN = "android.intent.action.MAIN"
LAUNCHER = "android.intent.category.LAUNCHER"
LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER"
FEATURE_LEANBACK = "android.software.leanback"
FEATURE_TOUCHSCREEN = "android.hardware.touchscreen"
SHELF = "mobi.parchment.compose.ParchmentShelfKt"
LAZY_STATE = "mobi.parchment.compose.lazy.ParchmentStateKt"
LIST = "mobi.parchment.widget.adapterview.listview.ListView"
REQUIRED_CLASSES = frozenset({ACTIVITY, SHELF, LAZY_STATE, LIST})
DEFAULT_APK = Path("examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk")
FORBIDDEN_PREFIXES = (
    "org.junit.",
    "junit.",
    "org.hamcrest.",
    "org.robolectric.",
    "androidx.test.",
    "androidx.compose.ui.test.",
    "androidx.recyclerview.",
    "androidx.paging.",
    "mobi.parchment.measurement.",
    "mobi.parchment.compose.Gallery",
    "mobi.parchment.compose.ShelfConsumerActivity",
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
        raise ValueError("Expected the Parchment showcase application")
    if (
        app.get(ANDROID + "enabled", "true") != "true"
        or app.get(ANDROID + "permission")
        or app.get(ANDROID + "debuggable") != "true"
        or app.get(ANDROID + "testOnly") == "true"
        or manifest.find("instrumentation") is not None
    ):
        raise ValueError("The debug showcase must install and launch without a test runner")
    if any(
        tag.get(ANDROID + "name") == "android.permission.INTERNET"
        for tag in manifest
        if tag.tag.startswith("uses-permission")
    ):
        raise ValueError("The offline showcase must work without network access")
    sdk = manifest.find("uses-sdk")
    if sdk is None or sdk.get(ANDROID + "minSdkVersion") != "24":
        raise ValueError("Expected the same API 24 minimum as the Compose libraries")
    exported = [
        child
        for child in app
        if child.tag in ("activity", "activity-alias") and child.get(ANDROID + "exported") == "true"
    ]
    if (
        len(exported) != 1
        or exported[0].tag != "activity"
        or exported[0].get(ANDROID + "name") != ACTIVITY
        or exported[0].get(ANDROID + "permission")
        or exported[0].get(ANDROID + "enabled", "true") != "true"
    ):
        raise ValueError("Expected only ShowcaseActivity to be exported and enabled")
    if not any(
        any(node.get(ANDROID + "name") == MAIN for node in intent.findall("action"))
        and any(node.get(ANDROID + "name") == LAUNCHER for node in intent.findall("category"))
        and intent.find("data") is None
        for intent in exported[0].findall("intent-filter")
    ):
        raise ValueError("MAIN and LAUNCHER must share a filter without data requirements")
    if not any(
        any(node.get(ANDROID + "name") == MAIN for node in intent.findall("action"))
        and any(node.get(ANDROID + "name") == LEANBACK_LAUNCHER for node in intent.findall("category"))
        and intent.find("data") is None
        for intent in exported[0].findall("intent-filter")
    ):
        raise ValueError("MAIN and LEANBACK_LAUNCHER must share a filter without data requirements")
    if not app.get(ANDROID + "banner"):
        raise ValueError("Expected android:banner on application for Google TV launcher discovery")
    features = {
        tag.get(ANDROID + "name"): tag.get(ANDROID + "required", "true")
        for tag in manifest.findall("uses-feature")
    }
    if features.get(FEATURE_LEANBACK) != "false":
        raise ValueError("Expected optional android.software.leanback uses-feature (required=\"false\")")
    if features.get(FEATURE_TOUCHSCREEN) != "false":
        raise ValueError("Expected optional android.hardware.touchscreen uses-feature (required=\"false\")")


def verify_classes(classes):
    missing = REQUIRED_CLASSES - set(classes)
    if missing:
        raise ValueError(f"Missing showcase classes {sorted(missing)}")
    for name in sorted(classes):
        if name.startswith(FORBIDDEN_PREFIXES):
            raise ValueError(f"Unexpected showcase class {name}")


def verify_apk(apk):
    analyzer = find_apkanalyzer()
    manifest = subprocess.check_output([analyzer, "manifest", "print", str(apk)], text=True)
    verify_manifest(manifest)
    packages = subprocess.check_output([analyzer, "dex", "packages", "--defined-only", str(apk)], text=True)
    classes = {row.split()[-1] for row in packages.splitlines() if row.startswith("C ")}
    verify_classes(classes)
    print(f"Verified the showcase launcher and {len(classes)} defined classes.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="?", default=DEFAULT_APK, type=Path)
    verify_apk(parser.parse_args().apk)
