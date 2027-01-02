#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Plan or capture schema-2 Android workloads using already installed candidate APKs."""

import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import time
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_baseline as gate  # noqa: E402
import suite  # noqa: E402
from benchmark_schema import (  # noqa: E402
    CAROUSEL as CAROUSEL,
    CORE,
    COVER as COVER,
    DECK as DECK,
    GALLERY as GALLERY,
    MIN_BLOCKS,
    PROFILES,
    TV as TV,
    arm_groups,
    check_outcome as check_outcome,
    check_tracker_window,
    expect_fields,
    trial_metrics,
)


COMPONENTS = {
    "views": suite.PACKAGE + "/.BenchmarkViewsActivity",
    "compose-native": suite.PACKAGE + ".compose/.BenchmarkComposeActivity",
}


def plan(mode, engine="both", scenarios=None, blocks=MIN_BLOCKS, smoke=False):
    gate.require(mode in PROFILES and engine in (*COMPONENTS, "both"), "Invalid device mode or engine")
    gate.require(blocks >= MIN_BLOCKS, "Comparison requires at least five blocks. Use --smoke for a short run.")
    selected = PROFILES[mode] if scenarios is None else scenarios
    gate.require(selected and len(set(selected)) == len(selected), "Empty or duplicate scenario filter")
    engines = COMPONENTS if engine == "both" else (engine,)
    steps = []
    for scenario in selected:
        gate.require(scenario in PROFILES[mode], f"{scenario} is unavailable in {mode} mode")
        if scenario == CORE and engine == "views":
            gate.require(scenarios is None, f"{CORE} requires compose-native")
            continue
        for target in engines:
            for group in arm_groups(scenario, target, mode):
                order = group if smoke else (group[0], group[-1], group[-1], group[0])
                for block in range(1 if smoke else blocks):
                    for index, arm in enumerate(order):
                        steps.append(dict(engine=target, scenario=scenario, arm=arm,
                                          block=block, orderIndex=index))
    return steps


def installed_hash(device, engine):
    package = COMPONENTS[engine].split("/")[0]
    path = device.run("shell", "pm", "path", package)
    apk = re.fullmatch(r"package:(/[a-zA-Z0-9_./=+~-]+\.apk)", path)
    gate.require(apk, f"Expected an installed, single-APK candidate for {package}")
    digest = device.run("shell", "sha256sum", apk.group(1))
    gate.require(re.fullmatch(r"[a-f0-9]{64}\s+" + re.escape(apk.group(1)), digest),
                 f"Unable to identify installed APK for {package}")
    return digest[:64]


def preflight(device, mode, steps):
    gate.require(device.run("get-state") == "device", "The requested Android device is not online")
    suite.ensure_screen_ready(device, input_mode=mode)
    features = set(device.run("shell", "pm", "list", "features").splitlines())
    gate.require(any(name.startswith("feature:android.") for name in features), "Missing Android features")
    tv = bool(features & {"feature:android.hardware.type.television", "feature:android.software.leanback_only"})
    gate.require(tv == (mode == "dpad"), f"Device features do not match the {mode} profile")

    def prop(key):
        return device.run("shell", "getprop", key)

    sdk = int(prop("ro.build.version.sdk"))
    gate.require(sdk >= 31, "Benchmark APKs require API 31 or later")
    if any(step["arm"].endswith("-agsl") for step in steps):
        gate.require(sdk >= 33, "AGSL trials require API 33 or later")
    model = prop("ro.product.model")
    fingerprint = prop("ro.build.fingerprint")
    gate.require(model and fingerprint, "Missing device model or build fingerprint")
    environment = suite.classify_android_environment(is_qemu=prop("ro.kernel.qemu") == "1", model=model)
    identity = dict(environment=environment, deviceModel=model, sdkInt=sdk, inputMode=mode)
    hashes = {engine: installed_hash(device, engine) for engine in dict.fromkeys(s["engine"] for s in steps)}
    return identity, fingerprint, hashes


def read_result(process, reader, token, deadline):
    """Consume only this trial's ordered pair of complete ACTIVE and RESULT log lines."""
    active = False
    pending = b""
    marker = "BENCH32_RESULT " + token + " "
    while time.monotonic() < deadline:
        chunk = reader.readline()
        if not chunk:
            if process.poll() is not None:
                raise RuntimeError(f"logcat exited before BENCH32_RESULT for {token}")
            time.sleep(min(0.025, max(0.0, deadline - time.monotonic())))
            continue
        pending += chunk
        if not pending.endswith(b"\n"):
            continue
        line = pending.rstrip(b"\r\n").decode("utf-8", errors="replace")
        pending = b""
        suite.check_trial_failure(line, token)
        if line == "BENCH32_ACTIVE " + token:
            gate.require(not active, f"Duplicate ACTIVE for {token}")
            active = True
        if line.startswith(marker):
            gate.require(active, f"RESULT before ACTIVE for {token}")
            try:
                row = gate.parse(line[len(marker):])
            except ValueError:
                raise ValueError(f"Invalid BENCH32_RESULT for {token}") from None
            gate.require(isinstance(row, dict), f"Expected a JSON object for {token}")
            return row
    raise RuntimeError(f"Trial {token} timed out waiting for BENCH32_{'RESULT' if active else 'ACTIVE'}")


def run_trial(device, step, token, timeout):
    component = COMPONENTS[step["engine"]]
    package = component.split("/")[0]
    deadline = time.monotonic() + timeout

    def shell(*args):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise RuntimeError(f"Trial {token} timed out during launch")
        return device.run("shell", *args, timeout=remaining)

    shell("am", "force-stop", package)
    try:
        with suite._live_suite_log(device.command) as (process, reader):
            shell("log", "-p", "i", "-t", "ParchmentBench", "READY-" + token)
            suite._await_suite_log(process, reader, token, deadline, ready=True)
            started = shell(
                "am", "start", "-W", "-n", component,
                "--es", "scenario", step["scenario"], "--es", "arm", step["arm"],
                "--es", "token", token, "--ei", "block", str(step["block"]),
                "--ei", "order_index", str(step["orderIndex"]), "--ez", "warmup", "false",
            )
            gate.require("Status: ok" in started.splitlines(), f"Cannot start {component}")
            return read_result(process, reader, token, deadline)
    except (KeyboardInterrupt, OSError, subprocess.SubprocessError, RuntimeError, ValueError):
        try:
            device.run("shell", "am", "force-stop", package, timeout=5)
        except (OSError, subprocess.SubprocessError):
            print(f"Could not stop {package}", file=sys.stderr)
        raise


def validate(row, step, token, identity, refresh):
    gate.require(row.get("scenarioValid") is True, f"Trial {token} failed scenario validation")
    expect_fields(row, **step, **identity, trialId=token)
    trial_metrics(row, 2)
    observed = gate.number(row, "refreshRateHz", minimum=1)
    if refresh is not None:
        gate.require(round(observed) == refresh, f"Expected {refresh} Hz, observed {observed}")
        row["requestedRefreshRateHz"] = refresh
    return gate.android_configuration(row, 2)


def capture(args, steps):
    gate.require(args.serial.strip(), "A nonempty --serial is required")
    gate.require(0 < args.timeout <= 300, "Use a trial timeout in (0, 300] seconds")
    gate.require(not args.output.exists(), f"Output already exists: {args.output}")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    device = suite.AdbDevice(args.serial)
    identity, fingerprint, hashes = preflight(device, args.input_mode, steps)
    refresh = 60 if args.input_mode == "dpad" else args.refresh_rate
    rows = []
    tracker_windows = {}
    config = None
    for index, step in enumerate(steps, 1):
        if index > 1:
            suite.ensure_screen_ready(device, input_mode=args.input_mode)
        token = uuid.uuid4().hex
        print(f"[{index}/{len(steps)}] {step['engine']} {step['scenario']}/{step['arm']} {token}",
              file=sys.stderr, flush=True)
        row = run_trial(device, step, token, args.timeout)
        row.update(fingerprint=fingerprint, apkSha256=hashes[step["engine"]])
        current = validate(row, step, token, identity, refresh)
        check_tracker_window(row, tracker_windows)
        gate.require(config is None or config == current, "Device configuration changed during capture")
        config = current
        rows.append(row)
    for engine, digest in hashes.items():
        gate.require(installed_hash(device, engine) == digest, f"{engine} APK changed during capture")
    if False in tracker_windows.values():
        print("INFO Core tracker counts cover the scene's lifetime. Activity during measurement is unverified.",
              file=sys.stderr)
    budgets = [] if args.smoke else list(gate.device_budgets(*gate.android_runs(rows)))
    with args.output.open("x", encoding="utf-8") as stream:
        for row in rows:
            stream.write(json.dumps(row, sort_keys=True, allow_nan=False) + "\n")
    failed = False
    for group, metric, value, ceiling, status in budgets:
        print(f"{status} {'/'.join(group[1:])} {metric}={value:.9g} (ceiling {ceiling})", file=sys.stderr)
        failed |= status == "FAIL"
    return int(failed)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for command in ("plan", "run"):
        sub = commands.add_parser(command)
        sub.add_argument("--input-mode", choices=suite.INPUT_MODES, required=True)
        sub.add_argument("--engine", choices=("both", *COMPONENTS), default="both")
        sub.add_argument("--scenario", action="append", choices=gate.SCENARIOS)
        count = sub.add_mutually_exclusive_group()
        count.add_argument("--blocks", type=int, default=MIN_BLOCKS)
        count.add_argument("--smoke", action="store_true", help="One trial per selected arm")
        if command == "run":
            sub.add_argument("--serial", required=True)
            sub.add_argument("--output", required=True, type=Path)
            sub.add_argument("--refresh-rate", type=int, choices=suite.VALID_REFRESH_RATES)
            sub.add_argument("--timeout", type=float, default=60.0, help="Seconds per launch and result")
    args = parser.parse_args(argv)
    try:
        steps = plan(args.input_mode, args.engine, args.scenario, args.blocks, args.smoke)
        if args.command == "plan":
            print(json.dumps(steps, indent=2))
        else:
            gate.require(args.input_mode != "dpad" or args.refresh_rate in (None, 60), "TV requires 60 Hz")
            return capture(args, steps)
        return 0
    except subprocess.SubprocessError:
        print("Cannot capture Android benchmark: adb command failed", file=sys.stderr)
        return 2
    except (ValueError, RuntimeError, OSError, OverflowError) as error:
        print(f"Cannot capture Android benchmark: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
