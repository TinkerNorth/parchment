#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Measure four candidate Parchment configurations on one explicitly selected Android target."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile

from scroll_benchmark import Device, MINIMUM_FRAMES, PACKAGE, check_motion
from scroll_phase_export import FAILURES, public_trial
from scroll_phases import capture, decoder, validate

ARMS = ("foreground", "static", "strip", "isolated")
WORKLOADS = ("steady", "reverse", "jump")


def check_art(trial):
    arm = trial["paired_arm"]
    if arm == "foreground":
        return
    if arm == "static":
        ordinal, start = 0, 0
    elif arm == "isolated":
        ordinal = (trial["end_px"] + (480 - 64) // 2 + 32) // 64
        start = (480 - 96) // 2
    else:
        scroll = ((trial["end_px"] + (480 - 64) // 2) * 96 + 32) // 64 - (480 - 96) // 2
        ordinal, inset = divmod(scroll, 96)
        start = -inset
    actual = (trial["background_first"], trial["background_first_start"])
    if actual != (ordinal, start):
        raise ValueError(f"{arm} background {actual} expected {(ordinal, start)}")


def input_trials(device, output, metadata, repetitions, gap):
    with decoder() as parse:
        for iteration in range(repetitions):
            for order in range(len(ARMS)):
                arm = ARMS[(iteration + order) % len(ARMS)]
                with tempfile.TemporaryDirectory() as tmp:
                    directory = Path(tmp)
                    try:
                        row = capture(device, parse, directory, "parchment", "systemDrag", 2, 1, gap,
                                      None, paired_arm=arm)
                        errors = validate(row)
                    except ValueError as error:
                        row = json.loads((directory / "trial.json").read_text())
                        errors = [str(error)]
                    check_art(row)
                    row.update(metadata, iteration=iteration, order=order, comparable=not errors,
                               comparison_failures=[])
                    actual = parse(directory / "raw.pftrace")
                    public = public_trial(row, actual, 0)
                    categories = [next((reason for reason in FAILURES if error.startswith(reason)), error)
                                  for error in errors]
                    public.update(paired_arm=arm, comparison_failures=categories, producer_gap_ms=gap,
                                  logical_display_size=metadata["logical_display_size"])
                    for key in ("foreground_cache", "background_cache", "background_attached"):
                        if key in row:
                            public[key] = row[key]
                    if row.get("hold_start_ns") and row.get("up_ns"):
                        offset = row["boot_minus_monotonic_ns"]
                        draws = row.get("phase", {}).get("draw", [])
                        public["application_draws_during_hold"] = sum(
                            row["hold_start_ns"] <= draw[0] + offset <= row["up_ns"] for draw in draws
                        )
                    output.write(json.dumps(public, sort_keys=True) + "\n")
                    output.flush()
                    print("systemDrag", iteration, arm, errors or "matched", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--repetitions", type=int, default=4)
    parser.add_argument("--warmups", type=int, default=1)
    parser.add_argument("--input", action="store_true",
                        help="capture independent MOVE-to-virtual-presentation and idle frames on API 36+")
    parser.add_argument("--input-gap", type=int, default=47, help="milliseconds between changing MOVEs")
    parser.add_argument("--workload", choices=WORKLOADS, action="append")
    args = parser.parse_args()
    if args.repetitions < 1 or args.warmups < 0:
        parser.error("repetitions must be positive and warmups nonnegative")
    device = Device(args.serial)
    device.run("install", "-r", str(args.apk))
    compilation = device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE)
    if "Success" not in compilation:
        raise RuntimeError(compilation)
    display = device.run("shell", "dumpsys", "display")
    modes = next((line.strip() for line in display.splitlines()
                  if "supportedModes" in line and "DisplayDeviceInfo" in line), "")
    refresh_rates = re.findall(r"fps=([0-9.]+)", modes)
    metadata = {
        "apk_sha256": hashlib.sha256(args.apk.read_bytes()).hexdigest(),
        "fingerprint": device.run("shell", "getprop", "ro.build.fingerprint"),
        "logical_display_size": device.run("shell", "wm", "size"),
        "model": device.run("shell", "getprop", "ro.product.model"),
        "emulator": device.run("shell", "getprop", "ro.kernel.qemu") == "1",
        "display_refresh_rates_hz": sorted({float(rate) for rate in refresh_rates}),
        "animator_duration_scale": device.run("shell", "settings", "get", "global", "animator_duration_scale"),
    }
    if metadata["animator_duration_scale"] not in ("null", "") and float(metadata["animator_duration_scale"]) <= 0:
        parser.error("Enable animator duration scale on the test device to measure continuous strip motion")
    with args.output.open("x", encoding="utf-8") as output:
        if args.input:
            input_trials(device, output, metadata, args.repetitions, args.input_gap)
            return
        for workload in args.workload or WORKLOADS:
            for iteration in range(-args.warmups, args.repetitions):
                rotation = iteration % len(ARMS)
                arms = ARMS[rotation:] + ARMS[:rotation]
                for order, arm in enumerate(arms):
                    device.run("shell", "am", "force-stop", PACKAGE)
                    trial = device.trial("list", "parchment", workload,
                                         extras=("--es", "paired_arm", arm))
                    errors = check_motion(trial)
                    if errors:
                        raise ValueError(f"{workload} geometry {errors}")
                    check_art(trial)
                    trial.update(metadata, iteration=iteration, order=order,
                                 host_load_1min=os.getloadavg()[0])
                    trial["complete_timing"] = (
                        trial["frames"] >= MINIMUM_FRAMES[workload]
                        and not trial["dropped_reports"] and not trial["invalid_reports"]
                    )
                    output.write(json.dumps(trial, sort_keys=True) + "\n")
                    output.flush()
                    print(workload, iteration, arm, trial["frames"], trial["complete_timing"], flush=True)


if __name__ == "__main__":
    main()
