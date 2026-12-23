# SPDX-License-Identifier: Apache-2.0
"""Check the developer-facing shelf APK built from the standalone Compose project."""

import argparse
from pathlib import Path
import shutil
import subprocess
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "mobi.parchment.starter"
ACTIVITY = PACKAGE + ".StarterActivity"
MAIN = "android.intent.action.MAIN"
LAUNCHER = "android.intent.category.LAUNCHER"
SHELF = "mobi.parchment.compose.ParchmentShelfKt"
LIST = "mobi.parchment.widget.adapterview.listview.ListView"


def verify_manifest(xml):
    manifest = ElementTree.fromstring(xml)
    app = manifest.find("application")
    if manifest.get("package") != PACKAGE or app is None:
        raise ValueError("Expected the shelf starter application")
    if (app.get(ANDROID + "enabled", "true") != "true" or app.get(ANDROID + "permission")
            or app.get(ANDROID + "debuggable") != "true" or app.get(ANDROID + "testOnly") == "true"
            or manifest.find("instrumentation") is not None):
        raise ValueError("The debug starter must install and launch without a test runner")
    if any(tag.get(ANDROID + "name") == "android.permission.INTERNET"
           for tag in manifest if tag.tag.startswith("uses-permission")):
        raise ValueError("The local prints must work without network access")
    sdk = manifest.find("uses-sdk")
    if sdk is None or sdk.get(ANDROID + "minSdkVersion") != "24":
        raise ValueError("Expected the same API 24 minimum as the Compose wrapper")
    exported = [child for child in app if child.tag in ("activity", "activity-alias")
                and child.get(ANDROID + "exported") == "true"]
    if (len(exported) != 1 or exported[0].tag != "activity"
            or exported[0].get(ANDROID + "name") != ACTIVITY
            or exported[0].get(ANDROID + "permission")
            or exported[0].get(ANDROID + "enabled", "true") != "true"):
        raise ValueError("Expected only StarterActivity to be exported and enabled")
    if not any(
        any(node.get(ANDROID + "name") == MAIN for node in intent.findall("action"))
        and any(node.get(ANDROID + "name") == LAUNCHER for node in intent.findall("category"))
        and intent.find("data") is None
        for intent in exported[0].findall("intent-filter")
    ):
        raise ValueError("MAIN and LAUNCHER must share a filter without data requirements")


def verify_classes(classes):
    missing = {ACTIVITY, SHELF, LIST} - classes
    if missing:
        raise ValueError(f"Missing shelf starter classes {sorted(missing)}")
    excluded = (
        "org.junit.", "junit.", "org.hamcrest.", "org.robolectric.", "androidx.test.",
        "androidx.compose.ui.test.", "androidx.recyclerview.", "androidx.paging.",
        "androidx.compose.foundation.", "mobi.parchment.measurement.",
        "mobi.parchment.compose.Gallery", "mobi.parchment.compose.ShelfConsumerActivity",
        "mobi.parchment.compose.LazyMosaic", "mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic",
    )
    for name in sorted(classes):
        if name.startswith(excluded):
            raise ValueError(f"Unexpected starter class {name}")


def verify_apk(apk):
    analyzer = shutil.which("apkanalyzer")
    if not analyzer:
        raise ValueError("Add the Android SDK cmdline-tools bin directory to PATH")
    manifest = subprocess.check_output([analyzer, "manifest", "print", apk], text=True)
    verify_manifest(manifest)
    packages = subprocess.check_output([analyzer, "dex", "packages", "--defined-only", apk], text=True)
    classes = {row.split()[-1] for row in packages.splitlines() if row.startswith("C ")}
    verify_classes(classes)
    print(f"Verified the starter launcher and {len(classes)} defined classes.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    verify_apk(parser.parse_args().apk)
