# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Verify a fresh cold launch of the showcase app on the disposable Android CI emulator."""

import argparse
from functools import partial
from pathlib import Path
import re
import subprocess
import sys
import time
from xml.etree import ElementTree

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from check_showcase_apk import ACTIVITY, LAUNCHER, MAIN, PACKAGE, verify_apk  # noqa: E402

from verify_process_death import kill_and_relaunch  # noqa: E402

APK = Path("examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk")
INTENT = ("-a", MAIN, "-c", LAUNCHER, "-p", PACKAGE)
COMPONENTS = {f"{PACKAGE}/{ACTIVITY}", f"{PACKAGE}/.ShowcaseActivity"}
HEADER_RESOURCE_ID = "home:header"
HEADER_MARKER = "Parchment"
HERO_RESOURCE_ID = "home:hero_atlas"
HERO_MARKER = "Tidal atlas"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=90).strip()


def launcher_component(resolution):
    if not resolution or resolution.splitlines()[-1] not in COMPONENTS:
        raise ValueError(f"Wrong launcher activity: {resolution}")
    return resolution.splitlines()[-1]


def verify_start(launch):
    fields = dict(line.split(": ", 1) for line in launch.splitlines() if ": " in line)
    if (
        fields.get("Status") != "ok"
        or fields.get("LaunchState") != "COLD"
        or fields.get("Activity") not in COMPONENTS
    ):
        raise ValueError(f"Expected a cold launcher start: {launch}")


def _has_visible_bounds(node):
    bounds = re.fullmatch(r"\[(\d+),(\d+)]\[(\d+),(\d+)]", node.get("bounds", ""))
    if not bounds:
        return False
    left, top, right, bottom = map(int, bounds.groups())
    return left < right and top < bottom


def _node_text(node):
    texts = [
        elem.get("text", "")
        for elem in node.iter("node")
        if elem.get("package") in (None, "", PACKAGE) and elem.get("text") and _has_visible_bounds(elem)
    ]
    return " ".join(texts)


def showcase_visible(dump):
    xml, end, _ = dump.partition("</hierarchy>")
    if not end:
        return False
    root = ElementTree.fromstring(xml + end)
    has_header = False
    has_hero = False
    for node in root.iter("node"):
        if node.get("package") != PACKAGE or not _has_visible_bounds(node):
            continue
        resource_id = node.get("resource-id")
        if resource_id == HEADER_RESOURCE_ID and HEADER_MARKER in _node_text(node):
            has_header = True
        elif resource_id == HERO_RESOURCE_ID and HERO_MARKER in _node_text(node):
            has_hero = True
    return has_header and has_hero


def _matches_engine(node, expected):
    # Compose can expose the label, the accessibility description or both.
    # If both are present, a stale one must not certify the restored selection.
    description = node.get("content-desc", "")
    label = _node_text(node)
    return (
        bool(description or label)
        and description in ("", f"Engine {expected}. Tap to switch")
        and label in ("", expected)
    )


def _wait_for_engine(device, expected):
    for attempt in range(5):
        dump = device("exec-out", "uiautomator", "dump", "/dev/tty")
        xml, end, _ = dump.partition("</hierarchy>")
        if end:
            for node in ElementTree.fromstring(xml + end).iter("node"):
                if (
                    node.get("package") == PACKAGE
                    and node.get("resource-id") == "home:engine_pill"
                    and _has_visible_bounds(node)
                    and _matches_engine(node, expected)
                ):
                    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                    return str((left + right) // 2), str((top + bottom) // 2)
        if attempt < 4:
            time.sleep(1)
    raise ValueError(f"The visible engine selection never reached {expected}")


def _verify_restored_engine(device, serial, component):
    # The launcher intent never specifies an engine. A fresh activity would
    # silently reset to Native, even if the PID changed and the app did not crash.
    x, y = _wait_for_engine(device, "Native")
    device("shell", "input", "tap", x, y)
    _wait_for_engine(device, "View Host")
    before, after = kill_and_relaunch(PACKAGE, component, serial)
    _wait_for_engine(device, "View Host")
    print(f"Verified restored View Host selection across process death (PID {before} -> {after}).")


def check_launcher(*, verify_process_death=False):
    serial = adb("get-serialno")
    device = partial(adb, "-s", serial)
    if not re.fullmatch(r"emulator-\d+", serial) or device("shell", "getprop", "ro.kernel.qemu") != "1":
        raise ValueError("Use the disposable CI emulator for the showcase check")
    verify_apk(APK)
    installed = device("install", "-R", APK)
    if "Success" not in installed.splitlines():
        raise ValueError(f"Showcase installation failed: {installed}")
    try:
        resolution = device("shell", "cmd", "package", "resolve-activity", "--brief", *INTENT)
        component = launcher_component(resolution)
        launch = device("shell", "am", "start", "-W", "-a", MAIN, "-c", LAUNCHER, "-n", component)
        verify_start(launch)
        for _ in range(5):
            if showcase_visible(device("exec-out", "uiautomator", "dump", "/dev/tty")):
                print(
                    f"Verified a cold launcher start of {ACTIVITY} with "
                    f"{HEADER_MARKER} and {HERO_MARKER} visible."
                )
                if verify_process_death:
                    _verify_restored_engine(device, serial, component)
                return
            time.sleep(1)
        raise ValueError(
            f"The launcher never showed {HEADER_RESOURCE_ID} ({HEADER_MARKER}) "
            f"and {HERO_RESOURCE_ID} ({HERO_MARKER}) together"
        )
    finally:
        if "Success" not in device("uninstall", PACKAGE).splitlines():
            raise ValueError("Could not remove the showcase from the emulator")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify-process-death", action="store_true")
    check_launcher(verify_process_death=parser.parse_args().verify_process_death)
