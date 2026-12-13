"""Run one standalone upgrade probe on an explicitly selected Android test device."""

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
from pathlib import Path


def passed(output):
    lines = output.splitlines()
    return ("INSTRUMENTATION_RESULT: upgrade=passed" in lines
            and "INSTRUMENTATION_CODE: -1" in lines
            and "INSTRUMENTATION_FAILED" not in output)


def verify(serial, apk, surface, expected_api=None):
    adb = shutil.which("adb")
    if not adb:
        sdk = os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]
        adb = Path(sdk) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")

    def run(*args):
        result = subprocess.run([adb, "-s", serial, *args], check=True, text=True,
                                timeout=120, stdout=subprocess.PIPE)
        return result.stdout.strip()

    package = "test.parchment.runner." + surface
    installed = run("shell", "pm", "list", "packages", package)
    if "package:" + package in installed.splitlines():
        raise RuntimeError(f"{package} already installed on {serial}, refusing to replace it")
    api = run("shell", "getprop", "ro.build.version.sdk")
    if not re.fullmatch(r"[0-9]+", api):
        raise RuntimeError(f"Could not determine Android SDK for {serial}")
    if expected_api is not None and int(api) != expected_api:
        raise RuntimeError(f"Expected API {expected_api} on {serial}, got {api}")
    result = run("install", "--no-streaming", apk)
    if "Success" not in result.splitlines():
        raise RuntimeError(f"Install failed on {serial}: {result}")
    try:
        name = package + "/test.parchment.runner.UpgradeInstrumentation"
        output = run("shell", "am", "instrument", "-w", name)
        if not passed(output):
            raise RuntimeError(f"Probe failed on {serial}, API {api}: {output}")
    finally:
        run("uninstall", package)
    print(f"Android {api} passed {apk.name}", flush=True)
    return int(api)


def check_bundle(directory, serial, sdk):
    results = json.loads((directory / "results.json").read_text(encoding="utf-8"))
    for phase in ("control", "binary", "source"):
        for surface in ("core", "bridge"):
            for variant in ("Debug", "Release"):
                key = surface + variant
                apk = directory / f"{phase}-{key}.apk"
                sha = hashlib.sha256(apk.read_bytes()).hexdigest()
                if sha != results[phase][key]["sha256"]:
                    raise ValueError(f"Unexpected digest for {apk}")
                verify(serial, apk, surface, sdk)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--api", type=int, required=True)
    args = parser.parse_args()
    check_bundle(args.directory, args.serial, args.api)
