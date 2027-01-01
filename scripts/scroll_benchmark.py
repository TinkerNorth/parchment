#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Run matched Parchment and RecyclerView scrolling workloads on one Android device."""
import argparse
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import uuid

PACKAGE = "mobi.parchment.benchmark"
WORKLOADS = ("steady", "reverse", "fling", "change", "jump")
TOUCH_WORKLOADS = ("touchDrag", "touchReverse", "nestedTouchReverse")
PAGE_WORKLOADS = ("steady", "reverse", "change", "jump")
MINIMUM_FRAMES = {"short": 1, "singleChange": 1, "steady": 24, "reverse": 24,
                  "fling": 5, "change": 12, "jump": 8,
                  "touchDrag": 8, "touchReverse": 16, "nestedTouchReverse": 16}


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
    elif workload in TOUCH_WORKLOADS:
        turn = start + 96
        reverse = workload != "touchDrag"
        expected.update(input_dispatch="MotionEvent", travel_px=192 if reverse else 96,
                        turn_px=turn % circumference if carousel else turn,
                        end_px=start if reverse else turn)
        if workload == "nestedTouchReverse":
            expected.update(sibling_travel_px=0, parent_travel_px=0)
        if trial.get("prime_travel_px", 0) <= 0:
            return ["prime_travel_px"]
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
    return [key for key, value in expected.items() if trial.get(key) != value]


def compare(left, right):
    if "trial_error" in left or "trial_error" in right:
        return ["trial_error"]
    reasons = [key for key in ("scene", "workload", "start_px", "end_px", "travel_px", "updates")
               if left[key] != right[key]]
    if "page" in (left.get("engine"), right.get("engine")) and any(
        row.get("visible_accessible_cards") != 3 for row in (left, right)
    ):
        reasons.append("visible_accessible_cards")
    for row in (left, right):
        if row.get("requested_cache_size") is not None and row.get("cache_size") != row["requested_cache_size"]:
            reasons.append("cache_size")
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


@contextmanager
def live_log(command):
    # Separate file handles work on Windows and POSIX. adb continuously drains the device
    # during am start and during the trial, even when the host is busy processing results.
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "trial.log"
        with path.open("wb") as writer, path.open("rb") as reader:
            process = subprocess.Popen(command + ["logcat", "-v", "raw", "-b", "main",
                                       "-s", "ParchmentBench:I"],
                                       stdout=writer, stderr=subprocess.STDOUT)
            try:
                yield process, reader
            finally:
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=2)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=2)


class TrialError(RuntimeError):
    """Host-generated diagnostics safe to include in a capture."""


def check_trial_failure(line, token):
    marker = "FAILED " + token
    if line == marker or line.startswith(marker + " "):
        for stage in ("setup", "frame", "report", "inject"):
            if line == marker + " " + stage:
                raise TrialError(f"{marker} {stage}")
        # Legacy APKs may append the exception message to this line.
        raise TrialError(marker)


def trial_error(failure):
    if isinstance(failure, TrialError):
        return str(failure)
    if isinstance(failure, subprocess.TimeoutExpired):
        return "adb timed out"
    if isinstance(failure, subprocess.CalledProcessError):
        if (failure.stderr or "").strip() in ("device offline", "adb: device offline"):
            return "adb: device offline"
        return f"adb exited ({failure.returncode})"
    return "Trial failed"


def await_log(process, reader, token, deadline, *, ready=False):
    stage = "starting logcat" if ready else "waiting for result"
    offline = False
    phases = {}
    fragment = b""
    while time.monotonic() < deadline:
        chunk = reader.readline()
        if not chunk:
            if process.poll() is not None:
                reason = ": device offline" if offline else ""
                raise TrialError(f"logcat exited ({process.returncode}) for {token} while {stage}{reason}")
            time.sleep(min(.025, max(0, deadline - time.monotonic())))
            continue
        fragment += chunk
        if not fragment.endswith(b"\n"):
            continue
        line = fragment.decode("utf-8", errors="replace").rstrip("\r\n")
        fragment = b""
        offline = line in ("device offline", "adb: device offline")
        if ready and line == "READY-" + token:
            return
        check_trial_failure(line, token)
        phase = "PHASE " + token + " "
        if not ready and line.startswith(phase):
            try:
                key, payload = line[len(phase):].split(" ", 1)
                phases.setdefault(key, []).append(json.loads(payload))
            except ValueError:
                raise TrialError("Invalid phase for " + token) from None
        marker = "RESULT " + token + " "
        if not ready and line.startswith(marker):
            try:
                row = json.loads(line[len(marker):])
            except ValueError:
                raise TrialError("Invalid result for " + token) from None
            if not isinstance(row, dict):
                raise TrialError("Invalid result object for " + token)
            if phases:
                row["phase"] = phases
            return row
    raise TrialError(f"Trial {token} timed out {stage}")


class Device:
    def __init__(self, serial):
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        executable = shutil.which("adb") or str(Path(sdk or "") / "platform-tools" / "adb")
        self.command = [executable, "-s", serial]

    def run(self, *args, timeout=90):
        result = subprocess.run(self.command + list(args), check=True, capture_output=True, text=True,
                                timeout=timeout)
        return result.stdout.strip()

    def trial(self, scene, engine, workload, cache_size=None, page_control=False, *, timeout=30, extras=()):
        token = uuid.uuid4().hex
        options = list(extras)
        if cache_size is not None:
            options.extend(("--ei", "cache_size", str(cache_size)))
        if page_control:
            options.extend(("--ez", "page_control", "true"))
        deadline = time.monotonic() + timeout
        with live_log(self.command) as (process, reader):
            self.run("shell", "log", "-p", "i", "-t", "ParchmentBench", "READY-" + token,
                     timeout=max(.001, deadline - time.monotonic()))
            await_log(process, reader, token, deadline, ready=True)
            if workload == "systemDrag":
                self.run("shell", "am", "instrument", "-w", "-e", "engine", engine, "-e", "token", token,
                         *options, PACKAGE + "/.TouchInjector", timeout=max(.001, deadline - time.monotonic()))
                return await_log(process, reader, token, deadline)
            self.run("shell", "am", "start", "-n", PACKAGE + "/.BenchmarkActivity",
                     "--es", "engine", engine, "--es", "workload", workload,
                     "--es", "token", token, "--ez", "pattern", str(scene == "carousel").lower(),
                     *options, timeout=max(.001, deadline - time.monotonic()))
            return await_log(process, reader, token, deadline)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--label", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--repetitions", type=int, default=5)
    parser.add_argument("--warmups", type=int, default=1)
    parser.add_argument("--workload", choices=WORKLOADS + TOUCH_WORKLOADS + ("short", "singleChange"), action="append")
    parser.add_argument("--scene", choices=("list", "carousel"), action="append")
    parser.add_argument("--control", choices=("recycler", "page"), default="recycler")
    parser.add_argument("--cache-size", type=int, metavar="TILES",
                        help="Parchment bound tile capacity, candidate builds only (default: 2)")
    args = parser.parse_args()
    page_control = args.control == "page"
    if args.cache_size is not None and args.cache_size < 0:
        parser.error("cache-size must be nonnegative")
    scenes = args.scene or (("carousel",) if page_control else ("list", "carousel"))
    workloads = args.workload or (PAGE_WORKLOADS if page_control else WORKLOADS)
    if page_control and ("list" in scenes or any(case not in PAGE_WORKLOADS for case in workloads)):
        parser.error("the page control supports only carousel " + ", ".join(PAGE_WORKLOADS))
    if "list" not in scenes and any(case in ("short", "singleChange") for case in workloads):
        parser.error("short and singleChange require the list scene")
    if "touchDrag" in workloads and "list" not in scenes:
        parser.error("touchDrag requires the list scene")
    if "nestedTouchReverse" in workloads and "carousel" not in scenes:
        parser.error("nestedTouchReverse requires the carousel scene")
    if args.repetitions <= 0 or args.warmups < 0:
        parser.error("repetitions must be positive and warmups nonnegative")
    device = Device(args.serial)
    device.run("install", "-r", str(args.apk))
    compilation = device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE)
    if "Success" not in compilation:
        raise RuntimeError("Could not precompile benchmark APK")
    metadata = {"label": args.label, "serial": args.serial, "host_logical_cpus": os.cpu_count(),
                "apk_sha256": hashlib.sha256(args.apk.read_bytes()).hexdigest(),
                "fingerprint": device.run("shell", "getprop", "ro.build.fingerprint"),
                "emulator": device.run("shell", "getprop", "ro.kernel.qemu") == "1",
                "model": device.run("shell", "getprop", "ro.product.model")}
    all_matched = True
    # Refuse to overwrite evidence from an earlier run.
    with args.output.open("x", encoding="utf-8") as output:
        for scene in scenes:
            for workload in workloads:
                if workload == "nestedTouchReverse" and scene != "carousel":
                    continue
                if workload in ("short", "singleChange", "touchDrag") and scene != "list":
                    continue
                for iteration in range(-args.warmups, args.repetitions):
                    order = ("parchment", args.control) if iteration % 2 == 0 else (args.control, "parchment")
                    for attempt in range(3):
                        samples = []
                        for engine in order:
                            load = os.getloadavg()[0] if hasattr(os, "getloadavg") else None
                            try:
                                size = args.cache_size if engine == "parchment" else None
                                sample = device.trial(scene, engine, workload, size, page_control)
                                if size is not None:
                                    sample["requested_cache_size"] = size
                                sample["host_load_1min_at_start"] = load
                                samples.append(sample)
                            except (RuntimeError, subprocess.SubprocessError) as failure:
                                samples.append(dict(scene=scene, engine=engine, workload=workload,
                                                    trial_error=trial_error(failure)))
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
