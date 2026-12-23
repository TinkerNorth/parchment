# SPDX-License-Identifier: Apache-2.0
"""Check a recorded adb command and Activity Manager reply against a planned telemetry launch."""

import re


PACKAGE = "mobi.parchment.measurement.mosaic"
COMPONENT = PACKAGE + "/.MosaicTrialActivity"
ACTIVITY = PACKAGE + ".MosaicTrialActivity"


def check_reply(stdout, force_stop):
    stopping = f"Stopping: {PACKAGE}\n" if force_stop else ""
    state = "COLD" if force_stop else "WARM"
    header = (
        f"{stopping}Starting: Intent {{ cmp={COMPONENT} (has extras) }}\n"
        f"Status: ok\nLaunchState: {state}\nActivity: {COMPONENT}\n"
    )
    pattern = re.escape(header) + r"TotalTime: [0-9]+\nWaitTime: ([0-9]+)\nComplete\n?"
    match = re.fullmatch(pattern, stdout) if isinstance(stdout, str) else None
    if not match:
        raise ValueError(f"expected a complete {state} start reply for {COMPONENT}")
    return match[1]


def read_start(serial, slot, record) -> tuple[str, str]:
    if not isinstance(serial, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.:-]*", serial):
        raise ValueError("expected an explicit adb serial")
    if not isinstance(record, dict) or record.keys() != {"nonce", "argv", "returncode", "stdout", "stderr"}:
        raise ValueError("expected the launch nonce, command and result")
    nonce = record["nonce"]
    if not isinstance(nonce, str) or not re.fullmatch(r"[0-9a-f]{32}", nonce):
        raise ValueError("expected a 32-digit lowercase hex nonce")
    stop = ["-S"] if slot["forceStop"] else []
    expected = [
        "adb", "-s", serial, "shell", "am", "start", *stop, "-W", "-n", COMPONENT,
        "--es", "renderer", slot["renderer"], "--es", "runId", slot["id"], "--ez", "telemetry", "true",
    ]
    if record["argv"] != expected:
        raise ValueError("expected the scheduled adb telemetry command")
    if type(record["returncode"]) is not int or record["returncode"] != 0 or record["stderr"] != "":
        raise ValueError("expected a successful adb command with empty stderr")
    return nonce, check_reply(record["stdout"], slot["forceStop"])


def check_start(serial, slot, record) -> str:
    nonce, _ = read_start(serial, slot, record)
    return nonce
