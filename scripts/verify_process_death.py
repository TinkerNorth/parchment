# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Verify real Android process death (distinct PID after `am kill`) and state recovery."""

from __future__ import annotations

import argparse
from collections.abc import Callable, Sequence
import os
import re
import subprocess
import sys
import time

DEFAULT_TIMEOUT_SECONDS: float = 15.0
MAIN_ACTION: str = "android.intent.action.MAIN"
LAUNCHER_CATEGORY: str = "android.intent.category.LAUNCHER"

_EMULATOR_SERIAL_RE = re.compile(r"emulator-\d+")
_CACHED_STATE_RE = re.compile(
    r"\b(?:cached=true|CACHED(?!\s*[=:])|cch(?:-[a-z-]+)?|cached\s*empty|cached\s*activity)\b",
    re.IGNORECASE,
)
_OOM_ADJ_RE = re.compile(r"(?:curAdj|setAdj|oom_score_adj|oom adj:[^\n]*?\bcur)\s*[=:]\s*(\d+)")
_CACHED_ADJ_THRESHOLD = 900

CommandRunner = Callable[[Sequence[str], float], subprocess.CompletedProcess[str]]


def _default_runner(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        list(cmd),
        capture_output=True,
        text=True,
        timeout=timeout,
        check=False,
    )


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


def run_adb(
    serial: str | None,
    *args: str,
    timeout: float = DEFAULT_TIMEOUT_SECONDS,
    check: bool = True,
    runner: CommandRunner = _default_runner,
) -> subprocess.CompletedProcess[str]:
    cmd = ["adb"]
    if serial:
        cmd.extend(["-s", serial])
    cmd.extend(args)
    completed = runner(cmd, timeout)
    if check and completed.returncode != 0:
        detail = (completed.stderr or completed.stdout or "").strip()
        raise RuntimeError(
            f"adb command failed (exit {completed.returncode}): {' '.join(cmd)}"
            + (f": {detail}" if detail else "")
        )
    return completed


def ensure_emulator(
    serial: str | None,
    *,
    allow_physical: bool = False,
    timeout: float = DEFAULT_TIMEOUT_SECONDS,
    runner: CommandRunner = _default_runner,
) -> str:
    """Resolve the target adb serial and enforce emulator-only safety unless opted in."""
    resolved = serial.strip() if serial else ""
    if not resolved:
        resolved = run_adb(None, "get-serialno", timeout=timeout, runner=runner).stdout.strip()
    if not resolved or resolved == "unknown":
        raise ValueError("Unable to resolve an online adb target serial")
    if allow_physical:
        return resolved
    if not _EMULATOR_SERIAL_RE.fullmatch(resolved):
        raise ValueError(
            f"Refusing to run process-death kill against non-emulator target {resolved!r}; "
            "pass --allow-physical to opt in explicitly."
        )
    qemu = run_adb(
        resolved,
        "shell",
        "getprop",
        "ro.kernel.qemu",
        timeout=timeout,
        runner=runner,
    ).stdout.strip()
    if qemu != "1":
        raise ValueError(
            f"Target {resolved!r} reported ro.kernel.qemu={qemu!r} (expected '1' for an emulator); "
            "pass --allow-physical to opt in explicitly."
        )
    return resolved


def is_process_cached(dumpsys_output: str, package: str, pid: int) -> bool:
    """Return True iff `dumpsys activity processes` shows package/pid in a CACHED OOM state."""
    # Examine the identifying record only. Other processes can mention our UID,
    # PID or package in their service/client lists or share a package prefix.
    header = re.compile(rf"ProcessRecord\{{\S+\s+{pid}:{re.escape(package)}(?:/|\}})")
    blocks = re.split(r"(?m)(?=^\s*(?:\*(?:APP|PERS)\*[^\n]*?)?ProcessRecord\{)", dumpsys_output)
    for block in blocks:
        if not header.search(block.lstrip().partition("\n")[0]):
            continue
        if _CACHED_STATE_RE.search(block):
            return True
        for match in _OOM_ADJ_RE.finditer(block):
            if int(match.group(1)) >= _CACHED_ADJ_THRESHOLD:
                return True
    return False


def wait_for_process_cached(
    serial: str,
    package: str,
    pid: int,
    *,
    wait_seconds: float = 10.0,
    poll_interval: float = 0.2,
    timeout: float = DEFAULT_TIMEOUT_SECONDS,
    runner: CommandRunner = _default_runner,
    monotonic: Callable[[], float] = time.monotonic,
    sleep: Callable[[float], None] = time.sleep,
) -> None:
    deadline = monotonic() + wait_seconds
    displaced_previous = False
    previous = re.compile(rf"mPreviousProcess:\s*ProcessRecord\{{\S+\s+{pid}:{re.escape(package)}/")
    while True:
        dumpsys = run_adb(
            serial,
            "shell",
            "dumpsys",
            "activity",
            "processes",
            timeout=timeout,
            runner=runner,
        ).stdout
        if is_process_cached(dumpsys, package, pid):
            return
        # Android 35 retains the previous app at OOM adj 700 after Home.
        # Displace it once with Settings on the emulator, without changing a setting.
        if not displaced_previous and _EMULATOR_SERIAL_RE.fullmatch(serial) and previous.search(dumpsys):
            displaced_previous = True
            settings = run_adb(
                serial, "shell", "am", "start", "-W", "-a", "android.settings.SETTINGS",
                timeout=timeout, runner=runner,
            )
            verify_am_start_ok(settings.stdout, "android.settings.SETTINGS")
            run_adb(serial, "shell", "input", "keyevent", "KEYCODE_HOME", timeout=timeout, runner=runner)
        if monotonic() >= deadline:
            raise RuntimeError(
                f"Process {package} (pid={pid}) did not reach CACHED state within {wait_seconds:.1f}s"
            )
        sleep(poll_interval)


def wait_for_process_exit(
    serial: str,
    package: str,
    *,
    wait_seconds: float = 10.0,
    poll_interval: float = 0.2,
    timeout: float = DEFAULT_TIMEOUT_SECONDS,
    runner: CommandRunner = _default_runner,
    monotonic: Callable[[], float] = time.monotonic,
    sleep: Callable[[float], None] = time.sleep,
) -> None:
    deadline = monotonic() + wait_seconds
    while True:
        check = run_adb(
            serial,
            "shell",
            "pidof",
            package,
            timeout=timeout,
            check=False,
            runner=runner,
        )
        if not check.stdout.strip():
            return
        if monotonic() >= deadline:
            raise RuntimeError(
                f"Process {package} did not terminate after `am kill` within {wait_seconds:.1f}s "
                f"(remaining pidof={check.stdout.strip()!r})"
            )
        sleep(poll_interval)


def verify_am_start_ok(output: str, component: str) -> None:
    fields: dict[str, str] = {}
    for line in output.splitlines():
        if ": " in line:
            key, value = line.split(": ", 1)
            fields[key.strip()] = value.strip()
    if fields.get("Error"):
        raise ValueError(f"Activity start for {component} reported error: {fields['Error']}")
    if fields.get("Status") != "ok":
        raise ValueError(f"Expected `Status: ok` launching {component}, got:\n{output}")


def verify_no_crash_in_logcat(logcat_output: str, package: str) -> None:
    if "FATAL EXCEPTION" in logcat_output:
        raise RuntimeError(f"Detected FATAL EXCEPTION during process-death recovery:\n{logcat_output}")
    if f"ANR in {package}" in logcat_output:
        raise RuntimeError(f"Detected ANR in {package} during process-death recovery:\n{logcat_output}")
    if re.search(rf"Force finishing activity\b.*{re.escape(package)}", logcat_output):
        raise RuntimeError(
            f"ActivityManager force-finished {package} during process-death recovery:\n{logcat_output}"
        )


def kill_and_relaunch(
    package: str,
    component: str,
    serial: str | None,
    *,
    allow_physical: bool = False,
    expect_text: str | None = None,
    timeout: float = DEFAULT_TIMEOUT_SECONDS,
    runner: CommandRunner = _default_runner,
    monotonic: Callable[[], float] = time.monotonic,
    sleep: Callable[[float], None] = time.sleep,
) -> tuple[int, int]:
    resolved_serial = ensure_emulator(
        serial,
        allow_physical=allow_physical,
        timeout=timeout,
        runner=runner,
    )
    run_adb(resolved_serial, "logcat", "-c", timeout=timeout, runner=runner)
    initial_launch = run_adb(
        resolved_serial,
        "shell",
        "am",
        "start",
        "-W",
        "-f",
        "0x10200000",  # NEW_TASK | RESET_TASK_IF_NEEDED, as sent by the launcher
        "-a",
        MAIN_ACTION,
        "-c",
        LAUNCHER_CATEGORY,
        "-n",
        component,
        timeout=timeout,
        runner=runner,
    ).stdout
    verify_am_start_ok(initial_launch, component)
    before_pid = parse_single_pid(
        run_adb(resolved_serial, "shell", "pidof", package, timeout=timeout, runner=runner).stdout,
        package,
    )

    # Background the activity and poll dumpsys until the process is genuinely CACHED so
    # `am kill` terminates it deterministically rather than racing a fixed sleep().
    run_adb(resolved_serial, "shell", "input", "keyevent", "KEYCODE_HOME", timeout=timeout, runner=runner)
    wait_for_process_cached(
        resolved_serial,
        package,
        before_pid,
        timeout=timeout,
        runner=runner,
        monotonic=monotonic,
        sleep=sleep,
    )
    run_adb(resolved_serial, "shell", "am", "kill", package, timeout=timeout, runner=runner)
    wait_for_process_exit(
        resolved_serial,
        package,
        timeout=timeout,
        runner=runner,
        monotonic=monotonic,
        sleep=sleep,
    )

    # Resume the killed task via MAIN/LAUNCHER so Android restores saved instance state.
    run_adb(resolved_serial, "logcat", "-c", timeout=timeout, runner=runner)
    resume_launch = run_adb(
        resolved_serial,
        "shell",
        "am",
        "start",
        "-W",
        "-f",
        "0x10200000",  # NEW_TASK | RESET_TASK_IF_NEEDED, as sent by the launcher
        "-a",
        MAIN_ACTION,
        "-c",
        LAUNCHER_CATEGORY,
        "-n",
        component,
        timeout=timeout,
        runner=runner,
    ).stdout
    verify_am_start_ok(resume_launch, component)
    after_pid = parse_single_pid(
        run_adb(resolved_serial, "shell", "pidof", package, timeout=timeout, runner=runner).stdout,
        package,
    )
    verify_pid_transition(before_pid, after_pid, package)

    logcat = run_adb(
        resolved_serial,
        "logcat",
        "-d",
        "-s",
        "AndroidRuntime:E",
        "ActivityManager:E",
        timeout=timeout,
        runner=runner,
    ).stdout
    verify_no_crash_in_logcat(logcat, package)

    if expect_text:
        ui_dump = run_adb(
            resolved_serial,
            "exec-out",
            "uiautomator",
            "dump",
            "/dev/tty",
            timeout=timeout,
            runner=runner,
        ).stdout
        if expect_text not in ui_dump:
            raise RuntimeError(
                f"Expected post-kill UI marker {expect_text!r} not found in uiautomator hierarchy"
            )

    return before_pid, after_pid


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--package", required=True)
    parser.add_argument("--component", required=True)
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL"))
    parser.add_argument(
        "--allow-physical",
        action="store_true",
        help="Explicitly allow targeting a non-emulator physical Android device.",
    )
    parser.add_argument(
        "--expect-text",
        default=None,
        help="Optional visible text marker verified via uiautomator dump after task resume.",
    )
    args = parser.parse_args(argv)
    before_pid, after_pid = kill_and_relaunch(
        args.package,
        args.component,
        args.serial,
        allow_physical=args.allow_physical,
        expect_text=args.expect_text,
    )
    print(f"Verified process death for {args.package}: PID {before_pid} -> {after_pid}", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
