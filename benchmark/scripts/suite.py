#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Expanded release benchmark runner, validator, and comparative analyzer."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
from suite_adb import (  # noqa: E402
    AdbDevice as AdbDevice,
    _await_suite_log as _await_suite_log,
    _format_adb_command as _format_adb_command,
    _keyguard_is_showing as _keyguard_is_showing,
    _live_suite_log as _live_suite_log,
    _restore_setting_args as _restore_setting_args,
    _restore_settings as _restore_settings,
    _run_android_trial as _run_android_trial,
    _trust_device_locked as _trust_device_locked,
    _window_touch_mode as _window_touch_mode,
    check_trial_failure as check_trial_failure,
    configured_animation_scale as configured_animation_scale,
    configured_refresh_rate as configured_refresh_rate,
    ensure_screen_ready as ensure_screen_ready,
)
from suite_analysis import (  # noqa: E402
    _append_scenario_table as _append_scenario_table,
    _fmt_int_disp as _fmt_int_disp,
    _fmt_ms_disp as _fmt_ms_disp,
    _fmt_parity as _fmt_parity,
    _ordered_tracks as _ordered_tracks,
    _resolve_display_tracks as _resolve_display_tracks,
    analyze_records as analyze_records,
    render_markdown as render_markdown,
    serialize_summary_json as serialize_summary_json,
)
from suite_validation import (  # noqa: E402
    _baseline_limitation_reason as _baseline_limitation_reason,
    validate_records as validate_records,
)
from suite_spec import (  # noqa: E402
    ANDROID_MOTION_MODES as ANDROID_MOTION_MODES,
    ANDROID_REQUIRED_NUMERIC_FIELDS as ANDROID_REQUIRED_NUMERIC_FIELDS,
    ANDROID_TIMING_FIELDS as ANDROID_TIMING_FIELDS,
    ANIMATION_SETTINGS as ANIMATION_SETTINGS,
    ARTIFACT_TRACKS as ARTIFACT_TRACKS,
    BASELINE_TRACKS as BASELINE_TRACKS,
    CONTENT_PROFILES as CONTENT_PROFILES,
    DEFAULT_AXIS_MATRIX as DEFAULT_AXIS_MATRIX,
    ENVIRONMENTS as ENVIRONMENTS,
    HARDWARE_SLOTS as HARDWARE_SLOTS,
    HOST_JVM_NULL_ONLY_FIELDS as HOST_JVM_NULL_ONLY_FIELDS,
    HOST_TIMING_FIELDS as HOST_TIMING_FIELDS,
    INPUT_MODES as INPUT_MODES,
    LAYOUT_DIRECTIONS as LAYOUT_DIRECTIONS,
    MOTION_MODES as MOTION_MODES,
    PACKAGE as PACKAGE,
    REFRESH_120HZ_THRESHOLD_HZ as REFRESH_120HZ_THRESHOLD_HZ,
    REFRESH_RATE_SETTINGS as REFRESH_RATE_SETTINGS,
    RELEASE_AXIS_SCENARIOS as RELEASE_AXIS_SCENARIOS,
    RUN_KINDS as RUN_KINDS,
    SLOT_LABELS as SLOT_LABELS,
    VALID_REFRESH_RATES as VALID_REFRESH_RATES,
    WORK_METRIC_FIELDS as WORK_METRIC_FIELDS,
    WORKLOADS as WORKLOADS,
    _is_int as _is_int,
    _is_number as _is_number,
    _percentile_linear as _percentile_linear,
    build_execution_plan as build_execution_plan,
    classify_android_environment as classify_android_environment,
    classify_hardware_slot as classify_hardware_slot,
    compute_dispersion as compute_dispersion,
    load_jsonl as load_jsonl,
    parse_adb_devices as parse_adb_devices,
    refresh_rate_band as refresh_rate_band,
    refresh_rate_matches_target as refresh_rate_matches_target,
    resolve_android_tracks as resolve_android_tracks,
    resolve_axes as resolve_axes,
    target_animation_scale as target_animation_scale,
)


def _cmd_validate(args):
    records = load_jsonl(args.inputs)
    report = validate_records(records, expected_refresh_rate_hz=args.refresh_rate)
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0 if report["valid"] else 1


def _cmd_analyze(args):
    records = load_jsonl(args.inputs)
    summary = analyze_records(records)
    markdown = render_markdown(summary)
    if args.markdown_out:
        args.markdown_out.parent.mkdir(parents=True, exist_ok=True)
        args.markdown_out.write_text(markdown, encoding="utf-8")
    else:
        print(markdown)
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(
            json.dumps(serialize_summary_json(summary), indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    if args.strict and not summary["validation"]["valid"]:
        return 1
    return 0


def _validate_axis_args(args):
    if args.release_axes and (
        args.include_axes
        or args.content_profile
        or args.layout_direction
        or args.font_scale
    ):
        raise ValueError(
            "--release-axes cannot be combined with --include-axes or explicit "
            "--content-profile / --layout-direction / --font-scale filters"
        )


def _cmd_plan(args):
    try:
        _validate_axis_args(args)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 2
    tracks = args.track or ["candidate", "recycler-control"]
    workloads = args.workload or list(WORKLOADS)
    axes = resolve_axes(
        content_profiles=args.content_profile,
        layout_directions=args.layout_direction,
        font_scales=args.font_scale,
        include_default_axes=args.include_axes,
    )
    plan = build_execution_plan(
        tracks=tracks,
        workloads=workloads,
        iterations=args.iterations,
        run_kinds=tuple(args.run_kind or RUN_KINDS),
        axes=axes,
        include_release_axes=args.release_axes,
    )
    print(json.dumps(plan, indent=2, sort_keys=True))
    return 0


def _cmd_run_android(args):
    try:
        _validate_axis_args(args)
        tracks, apk_map = resolve_android_tracks(
            candidate_apk=args.candidate_apk,
            baseline_apk=args.baseline_apk,
            baseline_track=args.baseline_track,
        )
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 2

    if not args.serial:
        adb = shutil.which("adb")
        if not adb:
            print(
                "No adb binary found and no --serial supplied. Physical 60 Hz / 120 Hz "
                "hardware slots remain PENDING.",
                file=sys.stderr,
            )
            return 2
        proc = subprocess.run([adb, "devices", "-l"], capture_output=True, text=True, check=False)
        devices = parse_adb_devices(proc.stdout)
        physical = [d for d in devices if not d["emulator"]]
        if not physical:
            print(
                "No physical Android devices attached in `adb devices -l`. "
                "Physical 60 Hz / 120 Hz hardware slots remain PENDING. "
                "Pass --serial <emulator-id> explicitly to run on an emulator.",
                file=sys.stderr,
            )
            return 2
        args.serial = physical[0]["serial"]

    device = AdbDevice(args.serial)
    is_qemu = device.run("shell", "getprop", "ro.kernel.qemu") == "1"
    model = device.run("shell", "getprop", "ro.product.model")
    environment = classify_android_environment(is_qemu=is_qemu, model=model)
    fingerprint = device.run("shell", "getprop", "ro.build.fingerprint")
    ensure_screen_ready(device, input_mode=args.input_mode)

    apk_hashes = {
        track: hashlib.sha256(Path(path).read_bytes()).hexdigest()
        for track, path in apk_map.items()
    }
    workloads = args.workload or list(WORKLOADS)
    axes = resolve_axes(
        content_profiles=args.content_profile,
        layout_directions=args.layout_direction,
        font_scales=args.font_scale,
        include_default_axes=args.include_axes,
    )
    plan = build_execution_plan(
        tracks=tracks,
        workloads=workloads,
        iterations=args.iterations,
        run_kinds=tuple(args.run_kind or RUN_KINDS),
        axes=axes,
        include_release_axes=args.release_axes,
    )

    installed_apk = None
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with configured_animation_scale(device, args.motion_mode), configured_refresh_rate(
        device, args.refresh_rate
    ), args.output.open("x", encoding="utf-8") as output:
        for step in plan:
            apk_path = apk_map[step["track"]]
            if installed_apk != apk_path:
                device.run("install", "-r", str(apk_path))
                device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE)
                installed_apk = apk_path
            row = _run_android_trial(device, step, motion_mode=args.motion_mode)
            observed_track = row.get("artifactTrack")
            if observed_track != step["track"]:
                raise RuntimeError(
                    f"APK emitted artifactTrack={observed_track!r} for planned track "
                    f"{step['track']!r}; verify --candidate-apk / --baseline-apk paths"
                )
            if args.refresh_rate is not None:
                observed_hz = row.get("refreshRateHz")
                if not refresh_rate_matches_target(observed_hz, args.refresh_rate):
                    raise RuntimeError(
                        f"Display refresh rate did not lock to requested {args.refresh_rate} Hz "
                        f"band: observed refreshRateHz={observed_hz!r} for "
                        f"{step['workload']} ({step['track']})"
                    )
                row["requestedRefreshRateHz"] = args.refresh_rate
            row["environment"] = environment
            row["inputMode"] = args.input_mode
            row["fingerprint"] = fingerprint
            row["apkSha256"] = apk_hashes[step["track"]]
            output.write(json.dumps(row, sort_keys=True) + "\n")
            output.flush()
            print(
                f"{environment} {step['runKind']} {step['workload']} "
                f"{step['contentProfile']}/{step['layoutDirection']}/{step['fontScale']}x "
                f"{step['track']} iter={step['iteration']} order={step['orderIndex']}",
                flush=True,
            )
    return 0


def _add_axis_arguments(subparser):
    subparser.add_argument("--content-profile", choices=CONTENT_PROFILES, action="append")
    subparser.add_argument("--layout-direction", choices=LAYOUT_DIRECTIONS, action="append")
    subparser.add_argument("--font-scale", type=float, action="append")
    subparser.add_argument(
        "--include-axes",
        action="store_true",
        help="Include the default variable-text, RTL, and 1.5x/2.0x large-font axis matrix",
    )
    subparser.add_argument(
        "--release-axes",
        action="store_true",
        help=(
            "Append the 7 warm release axis scenarios matching ReleaseSuiteExportTest "
            "alongside core workloads in one pass"
        ),
    )


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    val_p = subparsers.add_parser("validate", help="Validate benchmark JSONL files")
    val_p.add_argument("inputs", nargs="+", type=Path)
    val_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=VALID_REFRESH_RATES,
        help="Require every record to match the specified display refresh rate band (60 or 120 Hz)",
    )
    val_p.set_defaults(func=_cmd_validate)

    ana_p = subparsers.add_parser("analyze", help="Analyze JSONL files and render comparison tables")
    ana_p.add_argument("inputs", nargs="+", type=Path)
    ana_p.add_argument("--markdown-out", type=Path)
    ana_p.add_argument("--json-out", type=Path)
    ana_p.add_argument("--strict", action="store_true", help="Exit nonzero if validation fails")
    ana_p.set_defaults(func=_cmd_analyze)

    plan_p = subparsers.add_parser("plan", help="Print counterbalanced execution plan")
    plan_p.add_argument("--track", choices=ARTIFACT_TRACKS, action="append")
    plan_p.add_argument("--workload", choices=WORKLOADS, action="append")
    plan_p.add_argument("--run-kind", choices=RUN_KINDS, action="append")
    plan_p.add_argument("--iterations", type=int, default=5)
    _add_axis_arguments(plan_p)
    plan_p.set_defaults(func=_cmd_plan)

    run_p = subparsers.add_parser("run-android", help="Run suite on an Android emulator or device")
    run_p.add_argument(
        "--input-mode", choices=INPUT_MODES, default="touch",
        help="Require touch or D-pad input mode on the target display before collecting samples",
    )
    run_p.add_argument("--serial", help="ADB device serial (optional; fails cleanly if no device)")
    run_p.add_argument(
        "--candidate-apk",
        type=Path,
        help="Candidate benchmark release APK (runs counterbalanced candidate vs recycler-control)",
    )
    run_p.add_argument(
        "--baseline-apk",
        type=Path,
        help=(
            "Parchment baseline APK (alone runs baseline vs recycler-control with one install; "
            "combined runs all 3 tracks)"
        ),
    )
    run_p.add_argument(
        "--baseline-track",
        choices=BASELINE_TRACKS,
        default="baseline-2.4.0",
        help="Artifact track expected from --baseline-apk (default: baseline-2.4.0)",
    )
    run_p.add_argument(
        "--motion-mode",
        choices=ANDROID_MOTION_MODES,
        default="real-motion",
        help="Separate real-motion (animationScale=1.0) from deterministic CI (0.0)",
    )
    run_p.add_argument(
        "--refresh-rate",
        type=int,
        choices=VALID_REFRESH_RATES,
        help="Lock Android display peak/min refresh rate to 60 or 120 Hz and restore on exit",
    )
    run_p.add_argument("--workload", choices=WORKLOADS, action="append")
    run_p.add_argument("--run-kind", choices=RUN_KINDS, action="append")
    run_p.add_argument("--iterations", type=int, default=5)
    _add_axis_arguments(run_p)
    run_p.add_argument("--output", type=Path, required=True)
    run_p.set_defaults(func=_cmd_run_android)

    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
