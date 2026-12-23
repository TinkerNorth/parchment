# SPDX-License-Identifier: Apache-2.0
"""Verify a fresh launch of the starter on the disposable Android CI emulator."""

from functools import partial
from pathlib import Path
import re
import subprocess
import time
from xml.etree import ElementTree

from check_starter_apk import ACTIVITY, LAUNCHER, MAIN, PACKAGE, verify_apk

APK = Path("examples/compose/starter/build/outputs/apk/debug/starter-debug.apk")
INTENT = ("-a", MAIN, "-c", LAUNCHER, "-p", PACKAGE)
COMPONENTS = {f"{PACKAGE}/{ACTIVITY}", f"{PACKAGE}/.StarterActivity"}


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=90).strip()


def launcher_component(resolution):
    if not resolution or resolution.splitlines()[-1] not in COMPONENTS:
        raise ValueError(f"Wrong launcher activity: {resolution}")
    return resolution.splitlines()[-1]


def verify_start(launch):
    fields = dict(line.split(": ", 1) for line in launch.splitlines() if ": " in line)
    if (fields.get("Status") != "ok" or fields.get("LaunchState") != "COLD"
            or fields.get("Activity") not in COMPONENTS):
        raise ValueError(f"Expected a cold launcher start: {launch}")


def starter_visible(dump):
    xml, end, _ = dump.partition("</hierarchy>")
    if not end:
        return False
    root = ElementTree.fromstring(xml + end)
    visible = set()
    for node in root.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        bounds = re.fullmatch(r"\[(\d+),(\d+)]\[(\d+),(\d+)]", node.get("bounds", ""))
        if bounds:
            left, top, right, bottom = map(int, bounds.groups())
            if left < right and top < bottom:
                visible.add((node.get("resource-id"), node.get("text")))
    return {
        (PACKAGE + ":id/print_title", "Print shelf"),
        (PACKAGE + ":id/print_card", "Print 01"),
    } <= visible


def check_launcher():
    serial = adb("get-serialno")
    device = partial(adb, "-s", serial)
    if not re.fullmatch(r"emulator-\d+", serial) or device("shell", "getprop", "ro.kernel.qemu") != "1":
        raise ValueError("Use the disposable CI emulator for the starter check")
    verify_apk(APK)
    installed = device("install", "-R", APK)
    if "Success" not in installed.splitlines():
        raise ValueError(f"Starter installation failed: {installed}")
    try:
        resolution = device("shell", "cmd", "package", "resolve-activity", "--brief", *INTENT)
        component = launcher_component(resolution)
        launch = device("shell", "am", "start", "-W", "-a", MAIN, "-c", LAUNCHER, "-n", component)
        verify_start(launch)
        for _ in range(5):
            if starter_visible(device("exec-out", "uiautomator", "dump", "/dev/tty")):
                print(f"Verified a cold launcher start of {ACTIVITY} with Print 01 visible.")
                return
            time.sleep(1)
        raise ValueError("The launcher never showed Print shelf and Print 01 together")
    finally:
        if "Success" not in device("uninstall", PACKAGE).splitlines():
            raise ValueError("Could not remove the starter from the emulator")


if __name__ == "__main__":
    check_launcher()
