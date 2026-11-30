#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Run matched Parchment and RecyclerView scrolling workloads on one Android device."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import time
import uuid

PACKAGE = "mobi.parchment.benchmark"
WORKLOADS = ("steady", "reverse", "fling", "change", "jump")
MINIMUM_FRAMES = {"short": 1, "singleChange": 1, "steady": 24, "reverse": 24,
                  "fling": 5, "change": 12, "jump": 8}


def check_motion(trial):
    carousel = trial["scene"] == "carousel"
    workload = trial["workload"]
    start = trial["start_px"]
    circumference = 1200 * 64
    expected = {}
    if workload in ("steady", "short"):
        travel = 384 if workload == "steady" else 8
        end = start + travel
        expected.update(travel_px=travel, end_px=end % circumference if carousel else end)
        if workload == "short":
            expected["attached"] = 5
    elif workload == "reverse":
        turn = start + 192
        expected.update(travel_px=384, end_px=start, turn_px=turn % circumference if carousel else turn)
    elif workload in ("change", "singleChange"):
        expected.update(travel_px=0, end_px=start, updates=24 if workload == "change" else 1)
    elif workload == "jump":
        previous = start
        travel = 0
        for index in range(16):
            target = 64 * (900 if index % 2 == 0 else 60)
            distance = abs(target - previous)
            travel += min(distance, circumference - distance) if carousel else distance
            previous = target
        expected.update(travel_px=travel, end_px=previous)
    elif workload == "fling":
        travel = trial["travel_px"]
        end = trial["end_px"]
        delta = end - start
        if carousel:
            delta %= circumference
        minimum = 192 if carousel else 64
        failed = []
        if travel < minimum:
            failed.append("travel_px")
        if delta < minimum or delta != travel or (carousel and end % 192 != 0):
            failed.append("end_px")
        return failed
    return [key for key, value in expected.items() if trial[key] != value]


def compare(left, right):
    if "trial_error" in left or "trial_error" in right:
        return ["trial_error"]
    reasons = [key for key in ("scene", "workload", "start_px", "end_px", "travel_px", "updates")
               if left[key] != right[key]]
    for error in check_motion(left) + check_motion(right):
        if error not in reasons:
            reasons.append(error)
    if left["workload"] == "reverse" and "turn_px" not in reasons and left["turn_px"] != right["turn_px"]:
        reasons.append("turn_px")
    if min(left["frames"], right["frames"]) < MINIMUM_FRAMES[left["workload"]]:
        reasons.append("frames")
    if max(left["dropped_reports"], right["dropped_reports"]):
        reasons.append("dropped_reports")
    if max(left["invalid_reports"], right["invalid_reports"]):
        reasons.append("invalid_reports")
    return reasons


class Device:
    def __init__(self, serial):
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        executable = shutil.which("adb") or str(Path(sdk or "") / "platform-tools" / "adb")
        self.command = [executable, "-s", serial]

    def run(self, *args):
        result = subprocess.run(self.command + list(args), check=True, capture_output=True, text=True,
                                timeout=90)
        return result.stdout.strip()

    def trial(self, scene, engine, workload):
        token = uuid.uuid4().hex
        self.run("shell", "am", "start", "-n", PACKAGE + "/.BenchmarkActivity",
                 "--es", "engine", engine, "--es", "workload", workload,
                 "--es", "token", token, "--ez", "pattern", str(scene == "carousel").lower())
        until = time.monotonic() + 30
        marker = "RESULT " + token + " "
        while time.monotonic() < until:
            time.sleep(.2)
            log = self.run("logcat", "-d", "-t", "1000", "-s", "ParchmentBench", "AndroidRuntime")
            if "FAILED " + token in log:
                raise RuntimeError(log[log.index("FAILED " + token):][-5000:])
            for line in reversed(log.splitlines()):
                if marker in line:
                    return json.loads(line.split(marker, 1)[1])
        raise RuntimeError(f"Trial {token} timed out: {scene} {engine} {workload}\n{log[-3000:]}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--label", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--repetitions", type=int, default=5)
    parser.add_argument("--warmups", type=int, default=1)
    parser.add_argument("--workload", choices=WORKLOADS + ("short", "singleChange"), action="append")
    parser.add_argument("--scene", choices=("list", "carousel"), action="append")
    args = parser.parse_args()
    if args.repetitions <= 0 or args.warmups < 0:
        parser.error("repetitions must be positive and warmups nonnegative")
    device = Device(args.serial)
    device.run("install", "-r", str(args.apk))
    compilation = device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE)
    if "Success" not in compilation:
        raise RuntimeError("Could not precompile benchmark APK: " + compilation)
    metadata = {"label": args.label, "serial": args.serial, "host_logical_cpus": os.cpu_count(),
                "apk_sha256": hashlib.sha256(args.apk.read_bytes()).hexdigest(),
                "fingerprint": device.run("shell", "getprop", "ro.build.fingerprint"),
                "emulator": device.run("shell", "getprop", "ro.kernel.qemu") == "1",
                "model": device.run("shell", "getprop", "ro.product.model")}
    all_matched = True
    # Refuse to overwrite evidence from an earlier run.
    with args.output.open("x", encoding="utf-8") as output:
        for scene in args.scene or ("list", "carousel"):
            for workload in args.workload or WORKLOADS:
                if workload in ("short", "singleChange") and scene != "list":
                    continue
                for iteration in range(-args.warmups, args.repetitions):
                    order = ("parchment", "recycler") if iteration % 2 == 0 else ("recycler", "parchment")
                    for attempt in range(3):
                        samples = []
                        for engine in order:
                            load = os.getloadavg()[0] if hasattr(os, "getloadavg") else None
                            try:
                                sample = device.trial(scene, engine, workload)
                                sample["host_load_1min_at_start"] = load
                                samples.append(sample)
                            except RuntimeError as failure:
                                samples.append(dict(scene=scene, engine=engine, workload=workload,
                                                    trial_error=str(failure)))
                        reasons = compare(*samples)
                        for order_index, trial in enumerate(samples):
                            trial.update(metadata, iteration=iteration, attempt=attempt, order=order_index,
                                         comparable=not reasons, comparison_failures=reasons)
                            output.write(json.dumps(trial, sort_keys=True) + "\n")
                        output.flush()
                        print(f"{scene}/{workload} {iteration} (attempt {attempt + 1}): " +
                              ("matched" if not reasons else "unmatched " + ", ".join(reasons)), flush=True)
                        if not reasons:
                            break
                        if any(reason not in ("frames", "dropped_reports", "invalid_reports")
                               for reason in reasons):
                            break
                    if reasons:
                        all_matched = False

    return 0 if all_matched else 1


if __name__ == "__main__":
    raise SystemExit(main())
