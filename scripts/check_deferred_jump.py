# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Check a pending list jump across process death in the installed Compose test APK."""

import argparse
from functools import partial
from pathlib import Path
import re
import sys
import time

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import verify_process_death as death  # noqa: E402

PACKAGE = "mobi.parchment.compose.test"
COMPONENT = PACKAGE + "/mobi.parchment.compose.lazy.DeferredJumpActivity"
COVER = PACKAGE + "/android.app.Activity"
PENDING = "pending key=102 consumed=5.0 delta=5 index=2"
RESTORED = "restored key=103 y=-12.0 index=3"


def wait_for_marker(shell, expected, attempts=40):
    observed = []
    for _ in range(attempts):
        raw = shell("dumpsys", "activity", COMPONENT).stdout
        observed = re.findall(r"(?m)^\s*DeferredJump ([^\r\n]+)$", raw)
        if observed == [expected]:
            return
        time.sleep(0.25)
    raise RuntimeError(f"Expected a single {expected!r} marker, got {observed!r}")


def verify(serial, *, allow_physical=False, runner=death._default_runner):
    """Start with a freshly installed, idle test package. Leave installation and cleanup to the caller."""
    serial = death.ensure_emulator(serial, allow_physical=allow_physical, runner=runner)
    shell = partial(death.run_adb, serial, "shell", runner=runner)

    def launch():
        result = shell(
            "am", "start", "-W", "-f", "0x10200000",
            "-a", death.MAIN_ACTION, "-c", death.LAUNCHER_CATEGORY, "-n", COMPONENT,
        )
        death.verify_am_start_ok(result.stdout, COMPONENT)
        return death.parse_single_pid(shell("pidof", PACKAGE).stdout, PACKAGE)

    if shell("pidof", PACKAGE, check=False).stdout.strip():
        raise RuntimeError("The Compose test package is already running")
    before = launch()
    wait_for_marker(shell, PENDING)
    shell("input", "keyevent", "KEYCODE_HOME")
    # Recent Android versions protect the previous foreground process from am kill.
    # Use our own empty activity in a different process, then background it as well.
    cover = shell("am", "start", "-W", "-n", COVER)
    death.verify_am_start_ok(cover.stdout, COVER)
    shell("input", "keyevent", "KEYCODE_HOME")
    death.wait_for_process_cached(serial, PACKAGE, before, runner=runner)
    if death.parse_single_pid(shell("pidof", PACKAGE).stdout, PACKAGE) != before:
        raise RuntimeError("Test process changed before the kill")
    shell("am", "kill", "--user", "current", PACKAGE)
    death.wait_for_process_exit(serial, PACKAGE, runner=runner)
    after = launch()
    death.verify_pid_transition(before, after, PACKAGE)
    wait_for_marker(shell, RESTORED)
    return before, after


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--allow-physical", action="store_true")
    args = parser.parse_args()
    old, new = verify(args.serial, allow_physical=args.allow_physical)
    print(f"PID {old} -> {new}. Verified {PENDING} then {RESTORED}.")
