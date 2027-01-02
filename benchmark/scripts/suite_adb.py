# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Android ADB device controls, screen checks, logcat streaming, and trial execution."""

from contextlib import contextmanager
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time
import uuid

from suite_spec import (
    ANIMATION_SETTINGS,
    INPUT_MODES,
    PACKAGE,
    REFRESH_RATE_SETTINGS,
    VALID_REFRESH_RATES,
    target_animation_scale,
)


class AdbDevice:
    def __init__(self, serial):
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        executable = shutil.which("adb") or str(Path(sdk or "") / "platform-tools" / "adb")
        self.executable = executable
        self.serial = serial
        self.command = [executable, "-s", serial]

    def run(self, *args, timeout=90):
        result = subprocess.run(
            self.command + list(args),
            check=True,
            capture_output=True,
            text=True,
            timeout=timeout,
        )
        return result.stdout.strip()


def _restore_setting_args(namespace, setting, prior):
    if prior is None:
        return ("shell", "settings", "delete", namespace, setting)
    return ("shell", "settings", "put", namespace, setting, prior)


def _format_adb_command(device, args):
    prefix = getattr(device, "command", None)
    if not prefix:
        serial = getattr(device, "serial", None)
        prefix = ["adb", "-s", serial] if serial else ["adb"]
    return shlex.join(str(part) for part in (*prefix, *args))


def _restore_settings(device, namespace, previous, *, root_error):
    failures = []
    for setting, prior in previous.items():
        restore_args = _restore_setting_args(namespace, setting, prior)
        try:
            device.run(*restore_args)
        except Exception as exc:
            failures.append((setting, _format_adb_command(device, restore_args), exc))
    if not failures:
        return
    lines = [
        f"WARNING: Failed to restore Android {namespace} settings during cleanup "
        f"({len(failures)} of {len(previous)} failed):"
    ]
    for setting, recovery_cmd, exc in failures:
        lines.append(f"  - {setting}: {exc}")
        lines.append(f"    Recovery: {recovery_cmd}")
    print("\n".join(lines), file=sys.stderr, flush=True)
    if root_error is None:
        raise failures[0][2]


@contextmanager
def configured_animation_scale(device, motion_mode):
    desired = target_animation_scale(motion_mode)
    previous = {}
    root_error = None
    try:
        for setting in ANIMATION_SETTINGS:
            current = (device.run("shell", "settings", "get", "global", setting) or "").strip()
            previous[setting] = None if current in ("", "null") else current
            device.run("shell", "settings", "put", "global", setting, desired)
        yield desired
    except BaseException as exc:
        root_error = exc
        raise
    finally:
        _restore_settings(device, "global", previous, root_error=root_error)


@contextmanager
def configured_refresh_rate(device, refresh_rate_hz):
    if refresh_rate_hz is None:
        yield None
        return
    if refresh_rate_hz not in VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported refresh rate: {refresh_rate_hz!r}")
    desired = f"{refresh_rate_hz}.0"
    previous = {}
    root_error = None
    try:
        for setting in REFRESH_RATE_SETTINGS:
            current = (device.run("shell", "settings", "get", "system", setting) or "").strip()
            previous[setting] = None if current in ("", "null") else current
            device.run("shell", "settings", "put", "system", setting, desired)
        yield desired
    except BaseException as exc:
        root_error = exc
        raise
    finally:
        _restore_settings(device, "system", previous, root_error=root_error)


def _trust_device_locked(trust_dump):
    lock_lines = [line for line in trust_dump.splitlines() if "deviceLocked=" in line]
    current_lines = [line for line in lock_lines if "(current)" in line]
    candidates = current_lines or lock_lines
    return any(re.search(r"\bdeviceLocked=1\b", line) for line in candidates)


def _keyguard_is_showing(window_policy_dump):
    in_keyguard_block = False
    block_indent = -1
    for raw_line in window_policy_dump.splitlines():
        stripped = raw_line.strip()
        if not stripped:
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if stripped.startswith("KeyguardServiceDelegate"):
            in_keyguard_block = True
            block_indent = indent
            if "showing=true" in stripped:
                return True
            continue
        if in_keyguard_block:
            if indent <= block_indent:
                in_keyguard_block = False
            elif stripped == "showing=true" or stripped.startswith("showing=true "):
                return True
    return False


def _window_touch_mode(window_dump):
    active_display = None
    display_indent = -1
    fallback = None
    for raw_line in window_dump.splitlines():
        stripped = raw_line.strip()
        if not stripped:
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if active_display is not None and indent <= display_indent:
            active_display = None
        display_match = re.match(
            r"^Display(?:\s+#|:\s+mDisplayId=)(\d+)\b", stripped
        )
        if display_match:
            display_id = int(display_match.group(1))
            inline = re.search(r"\bmInTouchMode=(true|false)\b", stripped)
            if inline and display_id == 0:
                return inline.group(1) == "true"
            active_display = display_id
            display_indent = indent
            continue
        match = re.search(r"\bmInTouchMode=(true|false)\b", stripped)
        if not match:
            continue
        if active_display == 0:
            return match.group(1) == "true"
        if active_display is None and fallback is None:
            fallback = match.group(1) == "true"
    return fallback


def ensure_screen_ready(device, input_mode="touch"):
    """Require an awake, unlocked device with known display-zero input mode."""
    if input_mode not in INPUT_MODES:
        raise ValueError(f"Unsupported input mode: {input_mode!r}")
    power_dump = device.run("shell", "dumpsys", "power")
    wake_match = re.search(r"\bmWakefulness=(\w+)", power_dump)
    wakefulness = wake_match.group(1) if wake_match else "unknown"
    if wakefulness != "Awake":
        raise RuntimeError(
            f"Android device screen is not awake (mWakefulness={wakefulness}). "
            "Wake and unlock the device before running benchmarks."
        )

    trust_dump = device.run("shell", "dumpsys", "trust")
    if _trust_device_locked(trust_dump):
        raise RuntimeError(
            "Android device is locked (dumpsys trust reports deviceLocked=1). "
            "Wake and unlock the device before running benchmarks."
        )

    policy_dump = device.run("shell", "dumpsys", "window", "policy")
    if _keyguard_is_showing(policy_dump):
        raise RuntimeError(
            "Android device keyguard is showing (dumpsys window policy reports "
            "KeyguardServiceDelegate showing=true). "
            "Wake and unlock the device before running benchmarks."
        )

    window_dump = device.run("shell", "dumpsys", "window")
    touch_mode = _window_touch_mode(window_dump)
    if touch_mode is not (input_mode == "touch"):
        reported = "unknown" if touch_mode is None else str(touch_mode).lower()
        if input_mode == "dpad":
            raise RuntimeError(
                f"Android device is not in D-pad mode (dumpsys window reports "
                f"mInTouchMode={reported}). Use the directional pad before running benchmarks."
            )
        serial = getattr(device, "serial", None)
        serial_arg = shlex.quote(str(serial)) if serial else "<serial>"
        raise RuntimeError(
            f"Android device is not in touch mode (dumpsys window reports "
            f"mInTouchMode={reported}). Tap the device screen or run "
            f"`adb -s {serial_arg} shell input tap 1 1` before running benchmarks."
        )


@contextmanager
def _live_suite_log(command):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "suite.log"
        with path.open("wb") as writer, path.open("rb") as reader:
            process = subprocess.Popen(
                command
                + [
                    "logcat",
                    "-v",
                    "raw",
                    "-b",
                    "main",
                    "-s",
                    "ParchmentBench:I",
                ],
                stdout=writer,
                stderr=subprocess.STDOUT,
            )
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


def check_trial_failure(line, token):
    """Only export known stages. Older APKs appended arbitrary exception messages."""
    marker = "FAILED " + token
    if line == marker or line.startswith(marker + " "):
        for stage in ("setup", "frame", "report", "inject"):
            if line == marker + " " + stage:
                raise RuntimeError(f"{marker} {stage}")
        raise RuntimeError(marker)


def _await_suite_log(process, reader, token, deadline, *, ready=False):
    stage = "starting logcat" if ready else "waiting for SUITE_RESULT"
    fragment = b""
    while time.monotonic() < deadline:
        chunk = reader.readline()
        if not chunk:
            if process.poll() is not None:
                raise RuntimeError(f"logcat exited ({process.returncode}) for {token} while {stage}")
            time.sleep(min(0.025, max(0.0, deadline - time.monotonic())))
            continue
        fragment += chunk
        if not fragment.endswith(b"\n"):
            continue
        line = fragment.decode("utf-8", errors="replace").rstrip("\r\n")
        fragment = b""
        if ready and line == "READY-" + token:
            return None
        check_trial_failure(line, token)
        marker = "SUITE_RESULT " + token + " "
        if not ready and line.startswith(marker):
            return json.loads(line[len(marker) :])
    raise RuntimeError(f"Suite trial {token} timed out {stage}")


def _run_android_trial(device, step, *, motion_mode, timeout=45):
    token = uuid.uuid4().hex
    engine = "recycler" if step["track"] == "recycler-control" else "parchment"
    if step["runKind"] == "cold":
        device.run("shell", "am", "force-stop", PACKAGE)
    deadline = time.monotonic() + timeout
    with _live_suite_log(device.command) as (process, reader):
        device.run(
            "shell",
            "log",
            "-p",
            "i",
            "-t",
            "ParchmentBench",
            "READY-" + token,
            timeout=max(0.001, deadline - time.monotonic()),
        )
        _await_suite_log(process, reader, token, deadline, ready=True)
        device.run(
            "shell",
            "am",
            "start",
            "-n",
            PACKAGE + "/.BenchmarkActivity",
            "--ez",
            "suite_mode",
            "true",
            "--es",
            "engine",
            engine,
            "--es",
            "workload",
            step["workload"],
            "--es",
            "content_profile",
            step["contentProfile"],
            "--es",
            "layout_direction",
            step["layoutDirection"],
            "--ef",
            "font_scale",
            str(step["fontScale"]),
            "--es",
            "run_kind",
            step["runKind"],
            "--ei",
            "iteration",
            str(step["iteration"]),
            "--ei",
            "order_index",
            str(step["orderIndex"]),
            "--es",
            "motion_mode",
            motion_mode,
            "--es",
            "token",
            token,
            timeout=max(0.001, deadline - time.monotonic()),
        )
        return _await_suite_log(process, reader, token, deadline)
