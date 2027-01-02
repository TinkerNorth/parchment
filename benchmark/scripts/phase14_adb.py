# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""ADB logcat streaming, thermal cooldown, HWC capture, and trial execution for Phase 14."""

import shutil
import subprocess
import sys
import time
import uuid

from benchmark_schema import expect_fields, parse, require
from phase14_spec import (
    ACTIVITY_COMPONENT,
    INJECTOR_COMPONENT,
    INSTRUMENTATION_SCENARIOS,
    PACKAGE,
    PARALLAX_LAYER_PREFIX,
    SAFE_THERMAL_STATUSES,
)
from phase14_validation import parse_surfaceflinger_hwc_layer, parse_thermal_status
import suite


def _live_logcat(command):
    return suite._live_suite_log(command)


def _await_phase14_log(
    process,
    reader,
    token,
    deadline,
    *,
    ready=False,
    on_active=None,
    instrument_proc=None,
    instrument_exit_grace_sec=1.5,
):
    stage = "starting logcat" if ready else "waiting for PHASE14_RESULT"
    fragment = b""
    active_result = None
    active_seen = False
    instrument_exited_at = None
    while time.monotonic() < deadline:
        chunk = reader.readline()
        if not chunk:
            if process.poll() is not None:
                raise RuntimeError(f"logcat exited ({process.returncode}) for {token} while {stage}")
            if instrument_proc is not None:
                rc = instrument_proc.poll()
                if rc is not None:
                    now = time.monotonic()
                    if instrument_exited_at is None:
                        instrument_exited_at = now
                    elif now - instrument_exited_at >= instrument_exit_grace_sec:
                        raise RuntimeError(
                            f"Phase14AbInjector exited prematurely (rc={rc}) for {token} while {stage}"
                        )
            time.sleep(min(0.02, max(0.0, deadline - time.monotonic())))
            continue
        fragment += chunk
        if not fragment.endswith(b"\n"):
            continue
        line = fragment.decode("utf-8", errors="replace").rstrip("\r\n")
        fragment = b""
        if ready and line == "READY-" + token:
            return None, None
        suite.check_trial_failure(line, token)
        if not ready and on_active is not None and line == "PHASE14_ACTIVE " + token:
            active_seen = True
            active_result = on_active()
            continue
        marker = "PHASE14_RESULT " + token + " "
        if not ready and line.startswith(marker):
            try:
                payload = parse(line[len(marker) :])
                require(isinstance(payload, dict), "Expected a result object")
                expect_fields(payload, trialId=token)
            except ValueError:
                raise RuntimeError(f"Invalid PHASE14_RESULT for {token}") from None
            return payload, (active_seen, active_result)
    raise RuntimeError(f"Phase 14 trial {token} timed out {stage}")


def _query_thermal_status(device):
    try:
        output = device.run("shell", "dumpsys", "thermalservice", timeout=10)
    except Exception:
        return None
    return parse_thermal_status(output)


def _capture_surfaceflinger_hwc(device, *, layer_prefix=PARALLAX_LAYER_PREFIX):
    """Capture HWC layers via `--hwclayers` fast path, falling back to full SurfaceFlinger dump."""
    sf_dump = ""
    try:
        candidate = device.run("shell", "dumpsys", "SurfaceFlinger", "--hwclayers", timeout=15)
        if candidate and "HWC layers" in candidate:
            sf_dump = candidate
    except Exception:
        sf_dump = ""
    if not sf_dump:
        sf_dump = device.run("shell", "dumpsys", "SurfaceFlinger", timeout=15)
    return parse_surfaceflinger_hwc_layer(sf_dump, layer_prefix=layer_prefix)


def _reap_instrument_proc(proc, *, timeout=5.0, force_kill=False):
    if force_kill and proc.poll() is None:
        proc.kill()
    try:
        stdout, stderr = proc.communicate(timeout=max(0.1, timeout))
    except subprocess.TimeoutExpired:
        proc.kill()
        stdout, stderr = proc.communicate()
    return stdout or "", stderr or ""


def _cool_down_if_warm(device, last_thermal_status, *, max_wait_sec=20.0):
    if last_thermal_status in SAFE_THERMAL_STATUSES or last_thermal_status is None:
        return
    print(
        f"WARNING: Thermal status reached {last_thermal_status}; pausing up to "
        f"{max_wait_sec:.0f}s to cool down...",
        file=sys.stderr,
        flush=True,
    )
    deadline = time.monotonic() + max_wait_sec
    while time.monotonic() < deadline:
        time.sleep(2.0)
        current = _query_thermal_status(device)
        if current in SAFE_THERMAL_STATUSES:
            print(f"Thermal status recovered to {current}; resuming.", file=sys.stderr, flush=True)
            return


def _run_phase14_trial(device, step, *, timeout=60):
    token = uuid.uuid4().hex
    scenario = step["scenario"]
    device.run("shell", "am", "force-stop", PACKAGE)
    deadline = time.monotonic() + timeout

    def capture_surfaceflinger():
        return _capture_surfaceflinger_hwc(device, layer_prefix=PARALLAX_LAYER_PREFIX)

    on_active = capture_surfaceflinger if scenario == "hwc-parallax-plane" else None
    instrument_proc = None

    with _live_logcat(device.command) as (log_proc, reader):
        device.run(
            "shell",
            "log",
            "-p",
            "i",
            "-t",
            "ParchmentBench",
            "READY-" + token,
            timeout=max(1.0, deadline - time.monotonic()),
        )
        _await_phase14_log(log_proc, reader, token, deadline, ready=True)

        if scenario in INSTRUMENTATION_SCENARIOS:
            instrument_cmd = device.command + [
                "shell",
                "am",
                "instrument",
                "-w",
                "-e",
                "scenario",
                scenario,
                "-e",
                "arm",
                step["arm"],
                "-e",
                "token",
                token,
                "-e",
                "block",
                str(step["block"]),
                "-e",
                "order_index",
                str(step["orderIndex"]),
                "-e",
                "warmup",
                "true" if step["warmup"] else "false",
                INJECTOR_COMPONENT,
            ]
            instrument_proc = subprocess.Popen(
                instrument_cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
            )
        else:
            device.run(
                "shell",
                "am",
                "start",
                "-n",
                ACTIVITY_COMPONENT,
                "--es",
                "scenario",
                scenario,
                "--es",
                "arm",
                step["arm"],
                "--es",
                "token",
                token,
                "--ei",
                "block",
                str(step["block"]),
                "--ei",
                "order_index",
                str(step["orderIndex"]),
                "--ez",
                "warmup",
                "true" if step["warmup"] else "false",
                timeout=max(1.0, deadline - time.monotonic()),
            )

        primary_error = None
        try:
            row, active_info = _await_phase14_log(
                log_proc,
                reader,
                token,
                deadline,
                on_active=on_active,
                instrument_proc=instrument_proc,
            )
        except BaseException as exc:
            primary_error = exc
            raise
        finally:
            if instrument_proc is not None:
                stdout, _ = _reap_instrument_proc(
                    instrument_proc,
                    timeout=max(2.0, min(10.0, deadline - time.monotonic())),
                    force_kill=(primary_error is not None),
                )
                if primary_error is None and (
                    instrument_proc.returncode != 0
                    or "INSTRUMENTATION_CODE: -1" not in stdout
                ):
                    raise RuntimeError(
                        f"Phase14AbInjector failed (rc={instrument_proc.returncode}) for "
                        f"{scenario}/{step['arm']}"
                    )

    if scenario == "hwc-parallax-plane":
        active_seen, sf_info = active_info
        if not active_seen or sf_info is None:
            raise RuntimeError(
                f"Did not observe PHASE14_ACTIVE marker for live SurfaceFlinger capture on "
                f"{scenario}/{step['arm']}"
            )
        row.update(sf_info)

    return row


def _select_device_serial(requested_serial):
    if requested_serial:
        return requested_serial
    adb = shutil.which("adb")
    if not adb:
        raise RuntimeError("No adb binary found and no --serial supplied")
    proc = subprocess.run([adb, "devices", "-l"], capture_output=True, text=True, check=False)
    devices = suite.parse_adb_devices(proc.stdout)
    physical = [d for d in devices if not d["emulator"]]
    if not physical:
        raise RuntimeError(
            "No physical Android device attached in `adb devices -l`; pass --serial explicitly"
        )
    return physical[0]["serial"]
