# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Check the developer-facing showcase APK built from the standalone Compose project."""

import argparse
import importlib.util
import os  # noqa: F401 - kept for unittest monkeypatching compatibility
from pathlib import Path
import shutil  # noqa: F401 - kept for unittest monkeypatching compatibility
import subprocess  # noqa: F401 - kept for unittest monkeypatching compatibility
import sys
from xml.etree import ElementTree
from zipfile import ZipFile


def _bootstrap_parchment_verify():
    if "parchment_verify" in sys.modules:
        return
    try:
        import parchment_verify  # noqa: F401
        return
    except ModuleNotFoundError:
        pass
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load parchment_verify from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


_bootstrap_parchment_verify()

from parchment_verify.archives import (  # noqa: E402
    read_apk_manifest_and_classes,
    verify_apk_classes,
)
from parchment_verify.gradle_runner import find_apkanalyzer  # noqa: E402, F401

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
# Minified release APKs keep manifest entry points un-obfuscated; :parchment-compose
# instantiates ListView programmatically without XML layout AAPT keep rules, so R8
# legitimately minifies ListView alongside Compose helpers.
RELEASE_REQUIRED_CLASSES = frozenset({ACTIVITY})
DEFAULT_APK = Path("examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk")
DEFAULT_RELEASE_APK = Path(
    "examples/compose/showcase/build/outputs/apk/release/showcase-release-unsigned.apk"
)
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


ROOT = Path(__file__).resolve().parents[1]
LICENSES = ("Inter-OFL.txt", "RobotoMono-OFL.txt", "Nord-MIT.txt")


def verify_licenses(apk):
    with ZipFile(apk) as archive:
        entries = archive.namelist()
        for name in LICENSES:
            path = f"assets/licenses/{name}"
            source = ROOT / "sample/src/main" / path
            if entries.count(path) != 1 or archive.read(path) != source.read_bytes():
                raise ValueError(f"Showcase requires one unmodified copy of {name}")


def verify_manifest(xml, *, release=False):
    manifest = ElementTree.fromstring(xml)
    app = manifest.find("application")
    if manifest.get("package") != PACKAGE or app is None:
        raise ValueError("Expected the Parchment showcase application")
    expected = next(line.split("=", 1)[1].strip() for line in
                    (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines()
                    if line.startswith("VERSION_NAME="))
    if manifest.get(ANDROID + "versionName") != expected:
        raise ValueError(f"Expected showcase versionName {expected}")
    debuggable = app.get(ANDROID + "debuggable")
    if release:
        if debuggable == "true":
            raise ValueError("The release showcase APK must not be debuggable")
    elif debuggable != "true":
        raise ValueError("The debug showcase must install and launch without a test runner")
    if (
        app.get(ANDROID + "enabled", "true") != "true"
        or app.get(ANDROID + "permission")
        or app.get(ANDROID + "testOnly") == "true"
        or manifest.find("instrumentation") is not None
    ):
        kind = "release" if release else "debug"
        raise ValueError(f"The {kind} showcase must install and launch without a test runner")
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


def verify_classes(classes, *, release=False):
    required = RELEASE_REQUIRED_CLASSES if release else REQUIRED_CLASSES
    verify_apk_classes(classes, required, FORBIDDEN_PREFIXES, label="showcase")


def verify_apk(apk, *, release=False):
    analyzer = find_apkanalyzer()
    manifest, classes = read_apk_manifest_and_classes(apk, analyzer=analyzer)
    verify_manifest(manifest, release=release)
    verify_licenses(apk)
    verify_classes(classes, release=release)
    mode = "release" if release else "debug"
    print(f"Verified the {mode} showcase launcher and {len(classes)} defined classes.")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", action="store_true", help="Verify a minified non-debuggable release APK")
    parser.add_argument("apk", nargs="?", default=None, type=Path)
    args = parser.parse_args(argv)
    apk = args.apk if args.apk is not None else (DEFAULT_RELEASE_APK if args.release else DEFAULT_APK)
    verify_apk(apk, release=args.release)


if __name__ == "__main__":
    main()
