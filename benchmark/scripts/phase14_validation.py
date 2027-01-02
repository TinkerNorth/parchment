# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""SurfaceFlinger/thermal parsing and ABBA record validation for Phase 14 A/B runs."""

from collections import Counter, defaultdict
import re

from benchmark_schema import (
    check_apk,
    check_stage_bounds,
    check_totals,
    check_trial_id,
    expect_fields,
    frame_metrics,
    number,
    require,
)
from phase14_spec import (
    ABBA_ORDER,
    ADPF_RESULT_NAMES,
    ARMS,
    PARALLAX_LAYER_PREFIX,
    SAFE_THERMAL_STATUSES,
    SCENARIOS,
)
from suite_spec import (
    VALID_REFRESH_RATES,
    _is_int,
    _is_number,
    refresh_rate_band,
    refresh_rate_matches_target,
)


def parse_surfaceflinger_hwc_layer(dump_text, *, layer_prefix=PARALLAX_LAYER_PREFIX):
    """Parse `dumpsys SurfaceFlinger` HWC composition table for a target layer name prefix."""
    lines = dump_text.splitlines()
    in_hwc_table = False
    pending_layer_name = None

    def _extract_comp_type(columns):
        # Standard Android HWC table columns:
        # Z | Window Type | Comp Type | Transform | Disp Frame (LTRB) | Source Crop (LTRB) | ...
        if len(columns) >= 3:
            candidate = columns[2].strip()
            if candidate and re.match(r"^[A-Z][A-Z0-9_]*$", candidate):
                return candidate
        for token in columns:
            cleaned = token.strip()
            if cleaned in (
                "DEVICE",
                "CLIENT",
                "SOLID_COLOR",
                "CURSOR",
                "SIDEBAND",
                "DISPLAY_DECORATION",
                "SKIP_CLIENT_COLOR_TRANSFORM",
            ):
                return cleaned
        return "UNKNOWN"

    for raw_line in lines:
        stripped = raw_line.strip()
        if re.match(r"^Display\s+\S+(?:\s+\([^)]*\))*\s+HWC layers\b", stripped):
            in_hwc_table = True
            pending_layer_name = None
            continue
        if not in_hwc_table:
            continue
        if not stripped:
            in_hwc_table = False
            pending_layer_name = None
            continue
        if stripped.startswith("Window Infos:") or stripped.startswith("Displays ("):
            in_hwc_table = False
            pending_layer_name = None
            continue
        if set(stripped) <= {"-"}:
            pending_layer_name = None
            continue
        if stripped == "Layer name" or ("Comp Type" in stripped and "|" in stripped):
            pending_layer_name = None
            continue

        if "|" in stripped:
            cols = [part.strip() for part in stripped.split("|")]
            if pending_layer_name is not None:
                comp_type = _extract_comp_type(cols)
                return {
                    "sfLayerPresent": True,
                    "sfCompositionType": comp_type,
                    "sfMatchedRow": f"{pending_layer_name} | {stripped}",
                }
            # Fallback for single-line HWC table formats where layer name is in column 0.
            if cols and (
                cols[0].startswith(layer_prefix)
                or re.search(rf"\b{re.escape(layer_prefix)}(?:#|\b)", cols[0])
            ):
                comp_type = _extract_comp_type(cols[1:] if len(cols) >= 4 else cols)
                return {
                    "sfLayerPresent": True,
                    "sfCompositionType": comp_type,
                    "sfMatchedRow": stripped,
                }
            continue

        if stripped.startswith(layer_prefix) or re.search(
            rf"\b{re.escape(layer_prefix)}(?:#|\b)", stripped
        ):
            pending_layer_name = stripped
        else:
            pending_layer_name = None

    return {
        "sfLayerPresent": False,
        "sfCompositionType": "NONE",
        "sfMatchedRow": None,
    }


def parse_thermal_status(output):
    """Parse Android `dumpsys thermalservice` status code into a canonical thermal status name."""
    match = re.search(r"(?:Thermal|Current)\s+Status:\s*(\d+)", output or "")
    if not match:
        return None
    code = int(match.group(1))
    names = {
        0: "NONE",
        1: "LIGHT",
        2: "MODERATE",
        3: "SEVERE",
        4: "CRITICAL",
        5: "EMERGENCY",
        6: "SHUTDOWN",
    }
    return names.get(code, f"UNKNOWN_{code}")


def check_adpf_hints(record, treatment):
    """Check accounting independently of the driver's scenarioValid flag."""
    api36 = number(record, "sdkInt", integer=True, minimum=31) >= 36
    active = api36 and treatment
    expect_fields(record, adpfEnabled=treatment, adpfAvailable=api36, adpfSessionActive=active)
    number(record, "scrollDistancePx", integer=True, minimum=1)
    dispatched = number(record, "adpfDispatchedHints", integer=True)
    accepted = number(record, "adpfAcceptedHints", integer=True)
    limited = number(record, "adpfRateLimitedHints", integer=True)
    last = number(record, "adpfLastResultCode", integer=True, minimum=min(ADPF_RESULT_NAMES))
    if active:
        require(dispatched >= 5, "treatment requires adpfDispatchedHints >= 5")
    else:
        require(dispatched == 0, "inactive session requires adpfDispatchedHints == 0")
        require(last == -1, "inactive session requires adpfLastResultCode == -1")
    other = dispatched - accepted - limited
    require(other >= 0, "ADPF accepted and rate-limited hints exceed dispatches")
    if active:
        # Every dispatched hint has one result. Other errors are valid observations.
        require(last in ADPF_RESULT_NAMES, "Unknown adpfLastResultCode")
        outcomes = {0: accepted, -3: limited}
        require(outcomes.get(last, other) > 0, "adpfLastResultCode contradicts hint counts")


def check_burst_slice(record):
    # Five disjoint ADPF bursts contribute at most their first six valid frames each.
    expect_fields(record, burstCycleCount=5)
    count = number(record, "burstFirst6FrameCount", integer=True, minimum=1)
    require(count <= min(record["frameCount"], 6 * record["burstCycleCount"]), "Invalid burstFirst6FrameCount")
    overruns = number(record, "burstFirst6Overruns", integer=True)
    require(overruns <= min(count, record["overrunCount"]) and
            count - overruns <= record["frameCount"] - record["overrunCount"], "Invalid burstFirst6Overruns")
    ranks = (("P50Ms", 50), ("P95Ms", 95), ("MaxMs", 100))
    samples = check_totals(record, "burstFirst6Frames", count, ranks)
    check_stage_bounds(record, [(count, samples)])


def _validate_scenario_invariants(record, prefix, scenario, arm, errors):
    is_treatment = arm == "treatment"
    if scenario == "touch-prediction":
        if record.get("touchPredictionEnabled") is not is_treatment:
            errors.append(f"{prefix}: touchPredictionEnabled mismatch for {arm}")
        residual = record.get("holdResidualPredictionPx")
        if not _is_number(residual) or float(residual) != 0.0:
            errors.append(
                f"{prefix}: holdResidualPredictionPx must be 0.0, got {residual!r}"
            )
        if not _is_int(record.get("rawMoveEventsDelivered")) or record["rawMoveEventsDelivered"] <= 0:
            errors.append(f"{prefix}: rawMoveEventsDelivered must be > 0")
        if not _is_int(record.get("steadyDragFrames")) or record["steadyDragFrames"] < 20:
            errors.append(
                f"{prefix}: steadyDragFrames must be >= 20, got {record.get('steadyDragFrames')!r}"
            )
        if is_treatment:
            lead = record.get("effectiveVisualLeadP50Px")
            if not _is_number(lead) or float(lead) <= 0.0:
                errors.append(
                    f"{prefix}: treatment effectiveVisualLeadP50Px must be > 0, got {lead!r}"
                )
    elif scenario == "agsl-carousel-mask":
        if record.get("agslMaskActive") is not is_treatment:
            errors.append(
                f"{prefix}: agslMaskActive={record.get('agslMaskActive')!r} expected {is_treatment}"
            )
    elif scenario == "downsampled-blur":
        draws = record.get("downsampledDrawCount")
        if is_treatment:
            if not _is_int(draws) or draws <= 0:
                errors.append(f"{prefix}: treatment downsampledDrawCount must be > 0, got {draws!r}")
        else:
            if draws != 0:
                errors.append(f"{prefix}: control downsampledDrawCount must be 0, got {draws!r}")
            if record.get("fullResBlurApplied") is not True:
                errors.append(f"{prefix}: control fullResBlurApplied must be True")
    elif scenario == "fling-layer-cache":
        peak = record.get("peakCachedLayers")
        post = record.get("postSettleCachedLayers")
        if post != 0:
            errors.append(f"{prefix}: postSettleCachedLayers must be 0, got {post!r}")
        if is_treatment:
            if not _is_int(peak) or peak <= 0:
                errors.append(f"{prefix}: treatment peakCachedLayers must be > 0, got {peak!r}")
        else:
            if peak != 0:
                errors.append(f"{prefix}: control peakCachedLayers must be 0, got {peak!r}")
        if not _is_number(record.get("scrollDistancePx")) or record["scrollDistancePx"] <= 0:
            errors.append(f"{prefix}: scrollDistancePx must be > 0")
    elif scenario == "hwc-parallax-plane":
        if record.get("hardwarePlaneActive") is not is_treatment:
            errors.append(
                f"{prefix}: hardwarePlaneActive={record.get('hardwarePlaneActive')!r} "
                f"expected {is_treatment}"
            )
        sf_present = record.get("sfLayerPresent")
        sf_comp = record.get("sfCompositionType")
        if is_treatment:
            if sf_present is not True:
                errors.append(
                    f"{prefix}: treatment requires sfLayerPresent=True for {PARALLAX_LAYER_PREFIX}"
                )
            if sf_comp != "DEVICE":
                errors.append(
                    f"{prefix}: treatment requires sfCompositionType='DEVICE', got {sf_comp!r}"
                )
        elif sf_present is not False or sf_comp != "NONE":
            errors.append(
                f"{prefix}: control requires sfLayerPresent=False & sfCompositionType='NONE', "
                f"got present={sf_present!r} comp={sf_comp!r}"
            )
    elif scenario == "adpf-workload-hints":
        try:
            check_adpf_hints(record, is_treatment)
        except ValueError as error:
            errors.append(f"{prefix}: {error}")
    else:
        if record.get("structuralParity") is not True:
            errors.append(f"{prefix}: compiled-layout-factory structuralParity must be True")
        if not _is_number(record.get("inflateCpuUsPerCard")) or record["inflateCpuUsPerCard"] <= 0:
            errors.append(f"{prefix}: inflateCpuUsPerCard must be > 0")
        if not _is_int(record.get("createViewCount")) or record["createViewCount"] < 40:
            errors.append(
                f"{prefix}: createViewCount must be >= 40, got {record.get('createViewCount')!r}"
            )


def validate_records(records, *, expected_refresh_rate_hz=None):
    """Validate Phase 14 A/B JSONL records, ABBA balance, and per-scenario structural invariants."""
    if expected_refresh_rate_hz is not None and expected_refresh_rate_hz not in VALID_REFRESH_RATES:
        raise ValueError(f"Unsupported expected_refresh_rate_hz: {expected_refresh_rate_hz!r}")

    errors = []
    warnings = []
    scenario_counts = Counter()
    trial_ids = set()
    apk = None
    # scenario -> block -> list of (orderIndex, arm)
    block_orders = defaultdict(lambda: defaultdict(list))
    observed_refresh_bands = set()

    if not records:
        errors.append("No Phase 14 A/B records found")

    for index, record in enumerate(records):
        prefix = f"record[{index}]"
        if not _is_int(record.get("schemaVersion")) or record["schemaVersion"] != 1:
            errors.append(f"{prefix}: expected schemaVersion=1, got {record.get('schemaVersion')!r}")

        scenario = record.get("scenario")
        if scenario not in SCENARIOS:
            errors.append(f"{prefix}: unknown scenario {scenario!r}")
            continue
        scenario_counts[scenario] += 1

        arm = record.get("arm")
        if arm not in ARMS:
            errors.append(f"{prefix}: invalid arm {arm!r}")

        if record.get("warmup") is not False:
            errors.append(f"{prefix}: measured JSONL must not include warmup records")

        if record.get("artifactTrack") != "candidate":
            errors.append(
                f"{prefix}: expected artifactTrack='candidate', got {record.get('artifactTrack')!r}"
            )

        block = record.get("block")
        order_index = record.get("orderIndex")
        if not _is_int(block) or block < 0:
            errors.append(f"{prefix}: block must be nonnegative int, got {block!r}")
        if not _is_int(order_index) or order_index not in (0, 1, 2, 3):
            errors.append(f"{prefix}: orderIndex must be in 0..3 for ABBA, got {order_index!r}")
        if _is_int(block) and block >= 0 and _is_int(order_index) and arm in ARMS:
            block_orders[scenario][block].append((order_index, arm))

        if record.get("scenarioValid") is not True:
            errors.append(
                f"{prefix}: scenarioValid is not True for {scenario}/{arm} "
                f"(detail={record.get('validationDetail')!r})"
            )

        env = record.get("environment")
        if env not in ("emulator", "physical-hardware"):
            errors.append(f"{prefix}: Phase 14 A/B requires Android hardware/emulator, got {env!r}")

        sdk = record.get("sdkInt")
        if not _is_int(sdk) or sdk < 31:
            errors.append(f"{prefix}: sdkInt must be an integer >= 31, got {sdk!r}")

        refresh = record.get("refreshRateHz")
        refresh_valid = _is_number(refresh) and float(refresh) > 0.0
        if not refresh_valid:
            errors.append(f"{prefix}: missing/invalid refreshRateHz {refresh!r}")
        else:
            observed_refresh_bands.add(refresh_rate_band(refresh))
            requested = record.get("requestedRefreshRateHz")
            if requested is not None:
                if not _is_int(requested) or requested not in VALID_REFRESH_RATES:
                    errors.append(f"{prefix}: invalid requestedRefreshRateHz {requested!r}")
                elif not refresh_rate_matches_target(refresh, requested):
                    errors.append(
                        f"{prefix}: refreshRateHz {refresh!r} does not match requested {requested} Hz"
                    )
            if expected_refresh_rate_hz is not None and not refresh_rate_matches_target(
                refresh, expected_refresh_rate_hz
            ):
                errors.append(
                    f"{prefix}: refreshRateHz {refresh!r} does not match expected "
                    f"{expected_refresh_rate_hz} Hz"
                )

        anim_scale = record.get("animationScale")
        if not _is_number(anim_scale) or float(anim_scale) <= 0.0:
            errors.append(f"{prefix}: requires positive animationScale, got {anim_scale!r}")

        for thermal_key in ("thermalStatusBefore", "thermalStatusAfter"):
            status = record.get(thermal_key)
            if not status:
                errors.append(f"{prefix}: missing {thermal_key}")
            elif status not in SAFE_THERMAL_STATUSES:
                warnings.append(f"{prefix}: elevated {thermal_key}={status} in {scenario}/{arm}")

        try:
            check_trial_id(record, trial_ids)
            apk = check_apk(record, apk)
            frame_metrics(record, 1)
            if scenario == "adpf-workload-hints":
                check_burst_slice(record)
        except ValueError as error:
            errors.append(f"{prefix}: {error}")

        _validate_scenario_invariants(record, prefix, scenario, arm, errors)

    if len(observed_refresh_bands) > 1:
        errors.append(f"Mixed refresh rate bands in dataset: {sorted(observed_refresh_bands)}")

    # Verify strict ABBA block counterbalancing per scenario
    expected_abba_pairs = [(idx, arm) for idx, arm in enumerate(ABBA_ORDER)]
    for scenario, blocks_map in sorted(block_orders.items()):
        block_ids = sorted(blocks_map.keys())
        if block_ids != list(range(len(block_ids))):
            errors.append(
                f"{scenario}: non-contiguous ABBA block indices {block_ids}"
            )
        for block_id, pairs in sorted(blocks_map.items()):
            sorted_pairs = sorted(pairs)
            if sorted_pairs != expected_abba_pairs:
                errors.append(
                    f"{scenario} block {block_id}: ABBA order violated, expected "
                    f"{expected_abba_pairs}, got {sorted_pairs}"
                )

    return {
        "valid": not errors,
        "recordCount": len(records),
        "scenarioCounts": dict(sorted(scenario_counts.items())),
        "errors": errors,
        "warnings": warnings,
    }
