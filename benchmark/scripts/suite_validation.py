# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Record validation, hardware honesty checks, and order balance verification for suite.py."""

from collections import defaultdict

from suite_spec import (
    ANDROID_MOTION_MODES,
    ANDROID_REQUIRED_NUMERIC_FIELDS,
    ARTIFACT_TRACKS,
    CONTENT_PROFILES,
    ENVIRONMENTS,
    HOST_JVM_NULL_ONLY_FIELDS,
    INPUT_MODES,
    LAYOUT_DIRECTIONS,
    MOTION_MODES,
    RUN_KINDS,
    VALID_REFRESH_RATES,
    WORKLOADS,
    _is_int,
    _is_number,
    classify_hardware_slot,
    refresh_rate_band,
    refresh_rate_matches_target,
)


def _baseline_limitation_reason(record, parity_field):
    if record.get("artifactTrack") != "baseline-2.4.0":
        return None
    caps = record.get("capabilities") or {}
    if (
        parity_field == "geometryParity"
        and record.get("layoutDirection") == "rtl"
        and caps.get("logicalRtlSupported") is False
    ):
        return "logicalRtlSupported=False"
    if (
        parity_field == "focusParity"
        and record.get("workload") == "resize-lane-boundary"
        and caps.get("adaptiveLanesSupported") is False
        and caps.get("focusPreservedAcrossResize") is False
    ):
        return "adaptiveLanesSupported=False (host recreation drops focus)"
    return None


def validate_records(records, *, expected_refresh_rate_hz=None):
    """Validate benchmark JSONL records, hardware honesty, parity flags, and order balance."""
    if expected_refresh_rate_hz is not None and expected_refresh_rate_hz not in VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported expected_refresh_rate_hz: {expected_refresh_rate_hz!r}")

    errors = []
    warnings = []
    order_groups = defaultdict(lambda: defaultdict(set))
    track_counts = defaultdict(lambda: defaultdict(int))
    iteration_orders = defaultdict(list)
    source_requested_rates = defaultdict(set)
    source_refresh_bands = defaultdict(set)
    input_modes = {}

    for index, record in enumerate(records):
        prefix = f"record[{index}]"
        env = record.get("environment")
        if env not in ENVIRONMENTS:
            errors.append(f"{prefix}: invalid environment {env!r}")
            continue

        source = record.get("_source", "<memory>")
        slot_key = classify_hardware_slot(record)
        if env != "host-jvm":
            # Older captures only ran in touch mode. Never aggregate those
            # frames with remote-control trials in the same hardware slot.
            mode = record.get("inputMode", "touch")
            if mode not in INPUT_MODES:
                errors.append(f"{prefix}: invalid inputMode {mode!r}")
            elif input_modes.setdefault(slot_key, mode) != mode:
                errors.append(f"{prefix}: mixed input modes for {slot_key}")

        workload = record.get("workload")
        if workload not in WORKLOADS:
            errors.append(f"{prefix}: unknown workload {workload!r}")

        run_kind = record.get("runKind")
        if run_kind not in RUN_KINDS:
            errors.append(f"{prefix}: invalid runKind {run_kind!r}")

        track = record.get("artifactTrack")
        if track not in ARTIFACT_TRACKS:
            errors.append(f"{prefix}: invalid artifactTrack {track!r}")

        content_profile = record.get("contentProfile")
        if content_profile not in CONTENT_PROFILES:
            errors.append(f"{prefix}: invalid contentProfile {content_profile!r}")

        direction = record.get("layoutDirection")
        if direction not in LAYOUT_DIRECTIONS:
            errors.append(f"{prefix}: invalid layoutDirection {direction!r}")

        font_scale = record.get("fontScale")
        if not _is_number(font_scale) or float(font_scale) <= 0.0:
            errors.append(f"{prefix}: fontScale must be positive, got {font_scale!r}")

        motion_mode = record.get("motionMode")
        if motion_mode not in MOTION_MODES:
            errors.append(f"{prefix}: invalid motionMode {motion_mode!r}")

        order_index = record.get("orderIndex")
        if not _is_int(order_index) or order_index < 0:
            errors.append(f"{prefix}: orderIndex must be a nonnegative int, got {order_index!r}")

        sdk_int = record.get("sdkInt")
        if not _is_int(sdk_int) or sdk_int < 21:
            errors.append(f"{prefix}: sdkInt must be an Android API level >= 21, got {sdk_int!r}")

        if not record.get("deviceModel"):
            errors.append(f"{prefix}: missing deviceModel")

        requested_refresh = record.get("requestedRefreshRateHz")

        if env == "host-jvm":
            for field in HOST_JVM_NULL_ONLY_FIELDS:
                if record.get(field) is not None:
                    errors.append(
                        f"{prefix}: host-jvm must report null for Android hardware metric "
                        f"'{field}', got {record.get(field)!r}"
                    )
            if requested_refresh is not None:
                errors.append(
                    f"{prefix}: host-jvm must not set requestedRefreshRateHz, "
                    f"got {requested_refresh!r}"
                )
            if expected_refresh_rate_hz is not None:
                errors.append(
                    f"{prefix}: host-jvm record has no display refreshRateHz to match "
                    f"requested {expected_refresh_rate_hz} Hz band"
                )
        else:
            if motion_mode not in ANDROID_MOTION_MODES:
                errors.append(
                    f"{prefix}: Android environment '{env}' requires motionMode in "
                    f"{ANDROID_MOTION_MODES}, got {motion_mode!r}"
                )
            refresh = record.get("refreshRateHz")
            refresh_valid = _is_number(refresh) and float(refresh) > 0.0
            if not refresh_valid:
                errors.append(
                    f"{prefix}: Android environment '{env}' requires positive refreshRateHz, "
                    f"got {refresh!r}"
                )
            else:
                source_refresh_bands[source].add(refresh_rate_band(refresh))
            if requested_refresh is not None:
                if not _is_int(requested_refresh) or requested_refresh not in VALID_REFRESH_RATES:
                    errors.append(
                        f"{prefix}: requestedRefreshRateHz must be in {VALID_REFRESH_RATES}, "
                        f"got {requested_refresh!r}"
                    )
                else:
                    source_requested_rates[source].add(requested_refresh)
                    if refresh_valid and not refresh_rate_matches_target(refresh, requested_refresh):
                        errors.append(
                            f"{prefix}: observed refreshRateHz {refresh!r} does not match "
                            f"requested {requested_refresh} Hz band"
                        )
            if (
                expected_refresh_rate_hz is not None
                and refresh_valid
                and not refresh_rate_matches_target(refresh, expected_refresh_rate_hz)
            ):
                errors.append(
                    f"{prefix}: observed refreshRateHz {refresh!r} does not match "
                    f"requested {expected_refresh_rate_hz} Hz band"
                )
            if _is_int(sdk_int) and sdk_int >= 29 and not record.get("thermalStatus"):
                errors.append(
                    f"{prefix}: Android API {sdk_int} requires thermalStatus, got "
                    f"{record.get('thermalStatus')!r}"
                )
            anim_scale = record.get("animationScale")
            if anim_scale is None or not _is_number(anim_scale):
                errors.append(
                    f"{prefix}: Android environment '{env}' requires numeric animationScale, "
                    f"got {anim_scale!r}"
                )
            elif motion_mode == "real-motion" and float(anim_scale) <= 0.0:
                errors.append(
                    f"{prefix}: real-motion run requires animationScale > 0, got {anim_scale!r}"
                )
            elif motion_mode == "ci-deterministic" and float(anim_scale) != 0.0:
                errors.append(
                    f"{prefix}: ci-deterministic run requires animationScale == 0.0, "
                    f"got {anim_scale!r}"
                )
            for field in ANDROID_REQUIRED_NUMERIC_FIELDS:
                val = record.get(field)
                if not _is_number(val) or float(val) < 0.0:
                    errors.append(
                        f"{prefix}: Android environment '{env}' requires nonnegative '{field}', "
                        f"got {val!r}"
                    )

        for count_field in ("binds", "measures", "layouts", "invalidations"):
            val = record.get(count_field)
            if not _is_int(val) or val < 0:
                errors.append(
                    f"{prefix}: '{count_field}' must be a nonnegative int, got {val!r}"
                )

        allocated_bytes = record.get("allocatedBytes")
        if allocated_bytes is not None and (not _is_int(allocated_bytes) or allocated_bytes < 0):
            errors.append(
                f"{prefix}: 'allocatedBytes' must be null or a nonnegative int, got "
                f"{allocated_bytes!r}"
            )

        for parity_field in ("geometryParity", "focusParity", "accessibilityParity", "settled"):
            val = record.get(parity_field)
            if not isinstance(val, bool):
                errors.append(f"{prefix}: '{parity_field}' must be a boolean, got {val!r}")
            elif not val:
                reason = _baseline_limitation_reason(record, parity_field)
                if reason is not None:
                    warnings.append(
                        f"{prefix}: expected baseline-2.4.0 limitation ({reason}) "
                        f"for {workload} ({direction})"
                    )
                else:
                    errors.append(
                        f"{prefix}: parity check '{parity_field}' failed for "
                        f"{track}/{workload} ({content_profile}, {direction}, {font_scale}x)"
                    )

        iteration = record.get("iteration")
        if _is_int(iteration) and _is_int(order_index):
            group_key = (
                source,
                slot_key,
                motion_mode,
                workload,
                content_profile,
                direction,
                float(font_scale) if _is_number(font_scale) else 0.0,
                run_kind,
            )
            order_groups[group_key][track].add(order_index)
            order_groups[group_key]["__iterations__"].add(iteration)
            track_counts[group_key][track] += 1
            iteration_orders[(group_key, iteration)].append(order_index)

    for source, requested_rates in sorted(source_requested_rates.items()):
        if len(requested_rates) > 1:
            errors.append(
                f"Mixed requestedRefreshRateHz {sorted(requested_rates)} within single run '{source}'"
            )
        observed_bands = source_refresh_bands.get(source, set())
        if len(observed_bands) > 1:
            errors.append(
                f"Mixed refresh rate bands {sorted(observed_bands)} within single run '{source}' "
                f"with requestedRefreshRateHz {sorted(requested_rates)}"
            )

    for (group_key, iteration), indices in sorted(iteration_orders.items()):
        if len(indices) != len(set(indices)):
            errors.append(
                f"duplicate orderIndex values {indices} in iteration {iteration} for {group_key}"
            )

    for group_key, track_orders in sorted(order_groups.items()):
        iterations_seen = track_orders.get("__iterations__", set())
        tracks_seen = [k for k in track_orders if k != "__iterations__"]
        if len(tracks_seen) >= 2:
            counts = {track_counts[group_key][t] for t in tracks_seen}
            if len(counts) > 1:
                errors.append(
                    f"Unbalanced sample counts across tracks in {group_key}: "
                    f"{dict(track_counts[group_key])}"
                )
        if len(tracks_seen) >= 2 and len(iterations_seen) >= 2:
            for track in tracks_seen:
                observed_positions = track_orders[track]
                if len(observed_positions) < 2:
                    errors.append(
                        f"Counterbalanced alternating order violated for {group_key}: "
                        f"track '{track}' only ran at orderIndex {sorted(observed_positions)} "
                        f"across {len(iterations_seen)} iterations"
                    )

    return {
        "valid": not errors,
        "recordCount": len(records),
        "errors": errors,
        "warnings": warnings,
    }
