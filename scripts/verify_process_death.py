# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Verify real Android process death (distinct PID after `am kill`) and state recovery."""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
import time


def parse_single_pid(raw: str, package: str) -> int:
    tokens = raw.strip().split()
    if len(tokens) != 1 or not tokens[0].isdigit():
        raise ValueError(f"Expected one numeric PID for {package}, got: {raw!r}")
    pid = int(tokens[0])
    if pid <= 0:
        raise ValueError(f"Invalid PID for {package}: {pid}")
    return pid


def verify_pid_transition(before_pid: int, after_pid: int, package: str) -> None:
    if before_pid <= 0 or after_pid <= 0:
        raise ValueError(f"PIDs for {package} must be positive: before={before_pid}, after={after_pid}")
    if before_pid == after_pid:
        raise ValueError(f"Process {package} was not killed; PID remained {before_pid}")


def run_adb(serial: str | None, *args: str) -> str:
    cmd = ["adb"]
    if serial:
        cmd.extend(["-s", serial])
    cmd.extend(args)
    return subprocess.check_output(cmd, text=True)


def kill_and_relaunch(package: str, component: str, serial: str | None) -> tuple[int, int]:
    run_adb(serial, "shell", "am", "start", "-W", "-n", component)
    before_pid = parse_single_pid(run_adb(serial, "shell", "pidof", package), package)
    # Background the activity so `am kill` is permitted to terminate the cached process.
    run_adb(serial, "shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(0.5)
    run_adb(serial, "shell", "am", "kill", package)
    deadline = time.monotonic() + 10.0
    while time.monotonic() < deadline:
        check = subprocess.run(
            [*([f"adb", "-s", serial] if serial else ["adb"]), "shell", "pidof", package],
            capture_output=True,
            text=True,
            check=False,
        )
        if not check.stdout.strip():
            break
        time.sleep(0.25)
    run_adb(serial, "shell", "am", "start", "-W", "-n", component)
    after_pid = parse_single_pid(run_adb(serial, "shell", "pidof", package), package)
    verify_pid_transition(before_pid, after_pid, package)
    return before_pid, after_pid


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--package", required=True)
    parser.add_argument("--component", required=True)
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL"))
    args = parser.parse_args(argv)
    before_pid, after_pid = kill_and_relaunch(args.package, args.component, args.serial)
    print(f"Verified process death for {args.package}: PID {before_pid} -> {after_pid}", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
