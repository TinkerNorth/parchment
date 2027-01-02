#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Dedicated Phase 14 opt-in A/B benchmark runner, validator, and analyzer."""

import argparse
import contextlib
import hashlib
import json
from pathlib import Path
import subprocess as subprocess
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parent))
from benchmark_schema import read_android  # noqa: E402
from phase14_adb import (  # noqa: E402
    _await_phase14_log as _await_phase14_log,
    _capture_surfaceflinger_hwc as _capture_surfaceflinger_hwc,
    _cool_down_if_warm as _cool_down_if_warm,
    _live_logcat as _live_logcat,
    _query_thermal_status as _query_thermal_status,
    _reap_instrument_proc as _reap_instrument_proc,
    _run_phase14_trial as _run_phase14_trial,
    _select_device_serial as _select_device_serial,
)
from phase14_analysis import (  # noqa: E402
    _fmt_disp as _fmt_disp,
    _fmt_pct as _fmt_pct,
    _fmt_value as _fmt_value,
    _summarize_structural_proof as _summarize_structural_proof,
    analyze_records as analyze_records,
    compute_paired_block_deltas as compute_paired_block_deltas,
    render_markdown as render_markdown,
)
from phase14_spec import (  # noqa: E402
    ABBA_ORDER as ABBA_ORDER,
    ACTIVITY_COMPONENT as ACTIVITY_COMPONENT,
    ADPF_RESULT_NAMES as ADPF_RESULT_NAMES,
    ARMS as ARMS,
    INJECTOR_COMPONENT as INJECTOR_COMPONENT,
    INSTRUMENTATION_SCENARIOS as INSTRUMENTATION_SCENARIOS,
    PACKAGE as PACKAGE,
    PARALLAX_LAYER_PREFIX as PARALLAX_LAYER_PREFIX,
    SAFE_THERMAL_STATUSES as SAFE_THERMAL_STATUSES,
    SCENARIO_META as SCENARIO_META,
    SCENARIO_METRICS as SCENARIO_METRICS,
    SCENARIOS as SCENARIOS,
    WARMUP_ORDER as WARMUP_ORDER,
    build_abba_plan as build_abba_plan,
)
from phase14_validation import (  # noqa: E402
    check_adpf_hints as check_adpf_hints,
    check_burst_slice as check_burst_slice,
    parse_surfaceflinger_hwc_layer as parse_surfaceflinger_hwc_layer,
    parse_thermal_status as parse_thermal_status,
    validate_records as validate_records,
)
import suite  # noqa: E402


def _cmd_run(args):
    try:
        plan = build_abba_plan(
            scenarios=args.scenario,
            blocks=args.blocks,
            warmup_pairs=args.warmup_pairs,
        )
        serial = _select_device_serial(args.serial)
    except (ValueError, RuntimeError) as exc:
        print(str(exc), file=sys.stderr)
        return 2

    if not args.apk.is_file():
        print(f"Missing candidate APK: {args.apk}", file=sys.stderr)
        return 2

    device = suite.AdbDevice(serial)
    is_qemu = device.run("shell", "getprop", "ro.kernel.qemu") == "1"
    model = device.run("shell", "getprop", "ro.product.model")
    environment = suite.classify_android_environment(is_qemu=is_qemu, model=model)
    fingerprint = device.run("shell", "getprop", "ro.build.fingerprint")
    suite.ensure_screen_ready(device)

    apk_sha256 = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    device.run("install", "-r", str(args.apk), timeout=120)
    device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE, timeout=180)

    args.output.parent.mkdir(parents=True, exist_ok=True)
    last_thermal = None
    first_trial = True

    with suite.configured_animation_scale(device, "real-motion"), suite.configured_refresh_rate(
        device, args.refresh_rate
    ):
        try:
            with args.output.open("x", encoding="utf-8") as output:
                for idx, step in enumerate(plan, start=1):
                    if not first_trial:
                        cooldown = (
                            max(4.0, args.cooldown_sec)
                            if step["scenario"] == "adpf-workload-hints"
                            else args.cooldown_sec
                        )
                        if cooldown > 0.0:
                            time.sleep(cooldown)
                    first_trial = False
                    _cool_down_if_warm(device, last_thermal)

                    row = _run_phase14_trial(device, step, timeout=args.trial_timeout)
                    observed_hz = row.get("refreshRateHz")
                    if not suite.refresh_rate_matches_target(observed_hz, args.refresh_rate):
                        raise RuntimeError(
                            f"Display refresh rate did not lock to {args.refresh_rate} Hz band: "
                            f"observed refreshRateHz={observed_hz!r} for "
                            f"{step['scenario']}/{step['arm']}"
                        )
                    row["requestedRefreshRateHz"] = args.refresh_rate
                    row["environment"] = environment
                    row["fingerprint"] = fingerprint
                    row["apkSha256"] = apk_sha256
                    last_thermal = row.get("thermalStatusAfter")

                    kind = "WARMUP" if step["warmup"] else f"block={step['block']} order={step['orderIndex']}"
                    print(
                        f"[{idx}/{len(plan)}] {step['scenario']} {step['arm']} ({kind}) "
                        f"valid={row.get('scenarioValid')} frames={row.get('frameCount')} "
                        f"p50={row.get('totalMsP50')}ms thermal={last_thermal}",
                        flush=True,
                    )
                    if not step["warmup"]:
                        output.write(json.dumps(row, sort_keys=True) + "\n")
                        output.flush()
        finally:
            with contextlib.suppress(Exception):
                device.run("shell", "am", "force-stop", PACKAGE, timeout=15)
    return 0


def _cmd_validate(args):
    records = [row for path in args.inputs for row in read_android(path)]
    report = validate_records(records, expected_refresh_rate_hz=args.refresh_rate)
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0 if report["valid"] else 1


def _cmd_analyze(args):
    records = [row for path in args.inputs for row in read_android(path)]
    summary = analyze_records(records, expected_refresh_rate_hz=args.refresh_rate)
    markdown = render_markdown(summary)
    if args.markdown_out:
        args.markdown_out.parent.mkdir(parents=True, exist_ok=True)
        args.markdown_out.write_text(markdown, encoding="utf-8")
    else:
        print(markdown, end="")
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(
            json.dumps(summary, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    if args.strict and not summary["validation"]["valid"]:
        print(
            json.dumps(summary["validation"], indent=2, sort_keys=True),
            file=sys.stderr,
        )
        return 1
    return 0


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    run_p = subparsers.add_parser("run", help="Run Phase 14 ABBA A/B benchmarks on Android")
    run_p.add_argument("--serial", help="ADB device serial (optional; defaults to first physical device)")
    run_p.add_argument("--apk", type=Path, required=True, help="Candidate benchmark release APK")
    run_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=suite.VALID_REFRESH_RATES,
        default=120,
        help="Target display refresh rate in Hz (default: 120)",
    )
    run_p.add_argument(
        "--blocks",
        type=int,
        default=5,
        help="Number of ABBA blocks per scenario (4 measured trials per block, default: 5)",
    )
    run_p.add_argument(
        "--warmup-pairs",
        type=int,
        default=1,
        help="Number of discarded (control, treatment) warmup pairs per scenario (default: 1)",
    )
    run_p.add_argument(
        "--scenario",
        choices=SCENARIOS,
        action="append",
        help="Run only specific scenario(s); repeatable (default: all 7 scenarios)",
    )
    run_p.add_argument(
        "--cooldown-sec",
        type=float,
        default=2.0,
        help="Inter-trial cooldown seconds (ADPF uses at least 4.0s; default: 2.0)",
    )
    run_p.add_argument(
        "--trial-timeout",
        type=float,
        default=60.0,
        help="Per-trial timeout in seconds (default: 60)",
    )
    run_p.add_argument("--output", type=Path, required=True, help="Output JSONL path (exclusive create)")
    run_p.set_defaults(func=_cmd_run)

    val_p = subparsers.add_parser("validate", help="Validate Phase 14 A/B JSONL files")
    val_p.add_argument("inputs", nargs="+", type=Path)
    val_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=suite.VALID_REFRESH_RATES,
        help="Require every record to match the specified display refresh rate band (60 or 120 Hz)",
    )
    val_p.set_defaults(func=_cmd_validate)

    ana_p = subparsers.add_parser("analyze", help="Analyze Phase 14 A/B JSONL files and render reports")
    ana_p.add_argument("inputs", nargs="+", type=Path)
    ana_p.add_argument("--markdown-out", type=Path)
    ana_p.add_argument("--json-out", type=Path)
    ana_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=suite.VALID_REFRESH_RATES,
        help="Optional refresh rate band assertion during validation",
    )
    ana_p.add_argument("--strict", action="store_true", help="Exit nonzero if validation fails")
    ana_p.set_defaults(func=_cmd_analyze)

    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except (OSError, ValueError, OverflowError) as error:
        print(f"Cannot process Phase 14 capture: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
