#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Replay the four-arm, fresh-process comparison of the original styled carousel."""
import argparse
import hashlib
import importlib.util
import json
import math
from pathlib import Path
import subprocess
import zipfile

ARMS = ("old/parchment", "old/recycler", "new/parchment", "new/recycler")
# One Williams square balances within-block position and first-order carryover.
SQUARE = ((0, 1, 3, 2), (1, 2, 0, 3), (2, 3, 1, 0), (3, 0, 2, 1))
ORDERS = (SQUARE[-1], *SQUARE, *SQUARE)  # one warmup, eight measured blocks
PAYLOAD_SHA256 = {
    "old": "d7f3cc3f29ee102153a05ded4a2cc73a35505f38da6083a4d2b6cb3901596029",
    "new": "ff6028591c7a23fdc7edeb43c213cf49f0bb2dc2a0f495e62dbe9fe7c9a82c39",
}
ENDPOINT = {
    "scene": "carousel", "workload": "jump", "attached": 3, "start_px": 76608,
    "end_px": 3840, "travel_px": 364608,
    "visible_card_pixels_sha256": "6e71eb002c0509c2b18b1b0419b452b9fd8c94b15bb0faa656556f7923fc7d11",
}


def runner(path):
    spec = importlib.util.spec_from_file_location("scroll_benchmark", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def verify_apk(build, path):
    # Re-signing changes the archive hash. All ZIP entry names and contents must match.
    with zipfile.ZipFile(path) as archive:
        entries = {entry.filename: hashlib.sha256(archive.read(entry)).hexdigest()
                   for entry in archive.infolist()}
        if len(entries) != len(archive.infolist()):
            raise ValueError(f"Duplicate ZIP entry in {build} APK")
    manifest = json.dumps(entries, sort_keys=True, separators=(",", ":")).encode()
    if hashlib.sha256(manifest).hexdigest() != PAYLOAD_SHA256[build]:
        raise ValueError(f"Unexpected {build} APK payload")
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check(block, compare):
    reasons = []
    for arm, row in block.items():
        if "trial_error" in row:
            reasons.append(f"{arm}: trial_error")
            continue
        for key, value in {**ENDPOINT, "engine": arm.split("/")[1]}.items():
            if row.get(key) != value:
                reasons.append(f"{arm}: {key}")
        if not 0 <= row.get("missed_deadline", -1) <= row.get("frames", -1):
            reasons.append(f"{arm}: missed_deadline")
        if not 0 < row.get("p95_ms", 0) < math.inf:
            reasons.append(f"{arm}: p95_ms")
        if not 0 < row.get("rich_text_build_max_ns", 0) <= row.get("rich_text_build_ns", 0):
            reasons.append(f"{arm}: rich_text_build_ns")
        for key, value in row.items():
            if "cpu" in key and key.endswith(("_ms", "_ns")) and not 0 <= value < math.inf:
                reasons.append(f"{arm}: {key}")
    for left, right in ((ARMS[0], ARMS[1]), (ARMS[2], ARMS[3]),
                        (ARMS[0], ARMS[2]), (ARMS[1], ARMS[3])):
        try:
            differences = compare(block[left], block[right])
        except (TypeError, KeyError, ValueError) as error:
            differences = [f"invalid result: {error}"]
        reasons.extend(f"{left} vs {right}: {key}" for key in differences)
    return reasons


def collect(device, fixture, apks, hashes, out):
    metadata = {key: device.run("shell", "getprop", prop) for key, prop in
                (("model", "ro.product.model"), ("fingerprint", "ro.build.fingerprint"))}
    all_matched = True
    for iteration, order in enumerate(ORDERS, start=-1):
        block = {}
        for index, arm_index in enumerate(order):
            arm = ARMS[arm_index]
            build, engine = arm.split("/")
            try:
                install = device.run("install", "-r", str(apks[build]))
                if "Success" not in install.splitlines():
                    raise RuntimeError("APK install failed")
                compilation = device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", fixture.PACKAGE)
                if "Success" not in compilation.splitlines():
                    raise RuntimeError("Speed compilation failed")
                device.run("shell", "am", "force-stop", fixture.PACKAGE)
                row = device.trial("carousel", engine, "jump", 2 if engine == "parchment" else None)
                if engine == "parchment":
                    row["requested_cache_size"] = 2
            except (OSError, RuntimeError, subprocess.SubprocessError) as error:
                row = dict(scene="carousel", workload="jump", engine=engine,
                           trial_error=type(error).__name__)
            row.update(metadata, iteration=iteration, order=index, arm=arm, build=build,
                       apk_sha256=hashes[build])
            block[arm] = row
        reasons = check(block, fixture.compare)
        for row in block.values():
            row.update(comparable=not reasons, comparison_failures=reasons)
            print(json.dumps(row, sort_keys=True), file=out)
        out.flush()
        print(f"Block {iteration} {', '.join(block)}: " + (", ".join(reasons) or "matched"), flush=True)
        all_matched = all_matched and not reasons
    return 0 if all_matched else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixture", required=True, type=Path, help="output from reproduce-heavy.sh")
    parser.add_argument("--old-apk", required=True, type=Path)
    parser.add_argument("--new-apk", required=True, type=Path)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    apks = {"old": args.old_apk, "new": args.new_apk}
    hashes = {build: verify_apk(build, path) for build, path in apks.items()}
    fixture = runner(args.fixture / "work/scripts/scroll_benchmark.py")
    live = runner(args.fixture / "core/scripts/scroll_benchmark.py")
    with args.output.open("x", encoding="utf-8") as out:
        return collect(live.Device(args.serial), fixture, apks, hashes, out)


if __name__ == "__main__":
    raise SystemExit(main())
