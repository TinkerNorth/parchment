# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Paired ABBA statistics, structural proof aggregation, and Markdown rendering for Phase 14."""

from collections import Counter, defaultdict

from phase14_spec import (
    ADPF_RESULT_NAMES,
    ARMS,
    SCENARIO_META,
    SCENARIO_METRICS,
    SCENARIOS,
)
from phase14_validation import validate_records
from suite_spec import _is_int, _is_number, compute_dispersion


def compute_paired_block_deltas(records, metric_field):
    """Compute per-ABBA-block paired delta: mean(B_block) - mean(A_block) for each complete block."""
    by_block = defaultdict(lambda: {"control": [], "treatment": []})
    for record in records:
        block = record.get("block")
        arm = record.get("arm")
        val = record.get(metric_field)
        if _is_int(block) and block >= 0 and arm in ARMS and _is_number(val):
            by_block[block][arm].append(float(val))
    deltas = []
    for block_id in sorted(by_block.keys()):
        ctrl = by_block[block_id]["control"]
        treat = by_block[block_id]["treatment"]
        if len(ctrl) == 2 and len(treat) == 2:
            mean_ctrl = sum(ctrl) / len(ctrl)
            mean_treat = sum(treat) / len(treat)
            deltas.append(mean_treat - mean_ctrl)
    return deltas


def _proof_touch_prediction(ctrl_records, treat_records):
    all_residuals = [
        float(r["holdResidualPredictionPx"])
        for r in ctrl_records + treat_records
        if _is_number(r.get("holdResidualPredictionPx"))
    ]
    return {
        "maxHoldResidualPredictionPx": max(all_residuals) if all_residuals else None,
        "treatmentEnabledCount": sum(
            1 for r in treat_records if r.get("touchPredictionEnabled") is True
        ),
        "controlDisabledCount": sum(
            1 for r in ctrl_records if r.get("touchPredictionEnabled") is False
        ),
    }


def _proof_agsl_carousel_mask(ctrl_records, treat_records):
    return {
        "treatmentAgslActiveCount": sum(
            1 for r in treat_records if r.get("agslMaskActive") is True
        ),
        "controlAgslActiveCount": sum(
            1 for r in ctrl_records if r.get("agslMaskActive") is True
        ),
        "treatmentTotal": len(treat_records),
        "controlTotal": len(ctrl_records),
    }


def _proof_downsampled_blur(ctrl_records, treat_records):
    draws = [r["downsampledDrawCount"] for r in treat_records if _is_int(r.get("downsampledDrawCount"))]
    return {
        "controlFullResAppliedCount": sum(
            1 for r in ctrl_records if r.get("fullResBlurApplied") is True
        ),
        "treatmentDownsampledDrawsMedian": (
            compute_dispersion(draws)["median"] if draws else None
        ),
    }


def _proof_fling_layer_cache(ctrl_records, treat_records):
    peaks = [r["peakCachedLayers"] for r in treat_records if _is_int(r.get("peakCachedLayers"))]
    post_max = max(
        (r.get("postSettleCachedLayers", 0) for r in ctrl_records + treat_records),
        default=0,
    )
    return {
        "treatmentPeakCachedLayersMedian": (
            compute_dispersion(peaks)["median"] if peaks else None
        ),
        "maxPostSettleCachedLayers": post_max,
    }


def _proof_hwc_parallax_plane(ctrl_records, treat_records):
    comp_counts = Counter(r.get("sfCompositionType", "NONE") for r in treat_records)
    ctrl_comp_counts = Counter(r.get("sfCompositionType", "NONE") for r in ctrl_records)
    sample_row = next(
        (r.get("sfMatchedRow") for r in treat_records if r.get("sfMatchedRow")), None
    )
    return {
        "treatmentActiveCount": sum(
            1 for r in treat_records if r.get("hardwarePlaneActive") is True
        ),
        "treatmentSfCompositionCounts": dict(sorted(comp_counts.items())),
        "controlSfCompositionCounts": dict(sorted(ctrl_comp_counts.items())),
        "sampleSfMatchedRow": sample_row,
    }


def _proof_adpf_workload_hints(_ctrl_records, treat_records):
    dispatched = [
        r["adpfDispatchedHints"]
        for r in treat_records
        if _is_int(r.get("adpfDispatchedHints"))
    ]
    accepted = [
        r["adpfAcceptedHints"] for r in treat_records if _is_int(r.get("adpfAcceptedHints"))
    ]
    rate_limited = [
        r["adpfRateLimitedHints"]
        for r in treat_records
        if _is_int(r.get("adpfRateLimitedHints"))
    ]
    result_codes = Counter(
        ADPF_RESULT_NAMES.get(code, str(code)) if _is_int(code) else "INVALID"
        for code in (r.get("adpfLastResultCode") for r in treat_records)
    )
    return {
        "adpfAvailableCount": sum(1 for r in treat_records if r.get("adpfAvailable") is True),
        "adpfSessionActiveCount": sum(
            1 for r in treat_records if r.get("adpfSessionActive") is True
        ),
        "dispatchedHintsMedian": (
            compute_dispersion(dispatched)["median"] if dispatched else None
        ),
        "dispatchedHintsTotal": sum(dispatched),
        "acceptedHintsTotal": sum(accepted),
        "rateLimitedHintsTotal": sum(rate_limited),
        "lastResultCodeCounts": dict(sorted(result_codes.items())),
    }


def _proof_compiled_layout_factory(ctrl_records, treat_records):
    return {
        "structuralParityPassedCount": sum(
            1 for r in ctrl_records + treat_records if r.get("structuralParity") is True
        ),
        "totalTrials": len(ctrl_records) + len(treat_records),
        "cardViewCount": next(
            (r.get("cardViewCount") for r in treat_records if _is_int(r.get("cardViewCount"))),
            None,
        ),
    }


_PROOF_SUMMARIZERS = {
    "touch-prediction": _proof_touch_prediction,
    "agsl-carousel-mask": _proof_agsl_carousel_mask,
    "downsampled-blur": _proof_downsampled_blur,
    "fling-layer-cache": _proof_fling_layer_cache,
    "hwc-parallax-plane": _proof_hwc_parallax_plane,
    "adpf-workload-hints": _proof_adpf_workload_hints,
    "compiled-layout-factory": _proof_compiled_layout_factory,
}


def _summarize_structural_proof(scenario, ctrl_records, treat_records):
    return _PROOF_SUMMARIZERS[scenario](ctrl_records, treat_records)


def analyze_records(records, *, expected_refresh_rate_hz=None):
    """Validate and compute paired ABBA A/B statistics across all scenarios."""
    validation = validate_records(records, expected_refresh_rate_hz=expected_refresh_rate_hz)
    by_scenario = defaultdict(list)
    for record in records:
        scenario = record.get("scenario")
        if scenario in SCENARIOS:
            by_scenario[scenario].append(record)

    device_models = sorted({r.get("deviceModel", "unknown") for r in records if r.get("deviceModel")})
    sdks = sorted({r.get("sdkInt") for r in records if _is_int(r.get("sdkInt"))})
    fingerprints = sorted({r.get("fingerprint") for r in records if r.get("fingerprint")})
    refresh_rates = [
        float(r["refreshRateHz"]) for r in records if _is_number(r.get("refreshRateHz"))
    ]
    thermal_before = Counter(r.get("thermalStatusBefore", "UNKNOWN") for r in records)
    thermal_after = Counter(r.get("thermalStatusAfter", "UNKNOWN") for r in records)

    metadata = {
        "deviceModels": device_models,
        "sdkInts": sdks,
        "fingerprints": fingerprints,
        "refreshRateMedianHz": (
            compute_dispersion(refresh_rates)["median"] if refresh_rates else None
        ),
        "totalTrials": len(records),
        "thermalBeforeCounts": dict(sorted(thermal_before.items())),
        "thermalAfterCounts": dict(sorted(thermal_after.items())),
    }

    scenarios_summary = {}
    for scenario in SCENARIOS:
        sc_records = by_scenario.get(scenario, [])
        if not sc_records:
            continue
        ctrl_records = [r for r in sc_records if r.get("arm") == "control"]
        treat_records = [r for r in sc_records if r.get("arm") == "treatment"]
        blocks = sorted({r["block"] for r in sc_records if _is_int(r.get("block")) and r["block"] >= 0})

        metrics_out = {}
        for field, label, unit, lower_is_better in SCENARIO_METRICS[scenario]:
            ctrl_vals = [float(r[field]) for r in ctrl_records if _is_number(r.get(field))]
            treat_vals = [float(r[field]) for r in treat_records if _is_number(r.get(field))]
            if not ctrl_vals or not treat_vals:
                continue
            ctrl_disp = compute_dispersion(ctrl_vals)
            treat_disp = compute_dispersion(treat_vals)
            block_deltas = compute_paired_block_deltas(sc_records, field)
            delta_disp = compute_dispersion(block_deltas) if block_deltas else None
            pct_change = (
                ((treat_disp["median"] - ctrl_disp["median"]) / ctrl_disp["median"]) * 100.0
                if ctrl_disp["median"] != 0.0
                else None
            )
            paired_pct = (
                (delta_disp["median"] / ctrl_disp["median"]) * 100.0
                if delta_disp is not None and ctrl_disp["median"] != 0.0
                else None
            )
            metrics_out[field] = {
                "label": label,
                "unit": unit,
                "lowerIsBetter": lower_is_better,
                "control": ctrl_disp,
                "treatment": treat_disp,
                "pairedBlockDelta": delta_disp,
                "percentChange": pct_change,
                "pairedPercentChange": paired_pct,
            }

        scenarios_summary[scenario] = {
            "meta": SCENARIO_META[scenario],
            "blocks": len(blocks),
            "controlCount": len(ctrl_records),
            "treatmentCount": len(treat_records),
            "metrics": metrics_out,
            "structuralProof": _summarize_structural_proof(scenario, ctrl_records, treat_records),
        }

    return {
        "schemaVersion": 1,
        "validation": validation,
        "metadata": metadata,
        "scenarios": scenarios_summary,
    }


def _fmt_value(value, unit, *, signed=False):
    sign = "+" if signed and value > 0 else ""
    if unit in ("count", "bytes", "KB", "px") and abs(value - round(value)) < 1e-6:
        return f"{sign}{int(round(value)):,}"
    if unit in ("bytes", "KB"):
        return f"{sign}{value:,.1f}"
    if unit == "us":
        return f"{sign}{value:.2f}"
    if unit == "ms":
        return f"{sign}{value:.3f}"
    return f"{sign}{value:.2f}"


def _fmt_disp(disp, unit, *, signed=False):
    if disp is None:
        return "N/A"
    med = _fmt_value(disp["median"], unit, signed=signed)
    q1 = _fmt_value(disp["q1"], unit, signed=signed)
    q3 = _fmt_value(disp["q3"], unit, signed=signed)
    suffix = f" {unit}" if unit not in ("count",) else ""
    return f"{med}{suffix} [{q1}..{q3}]"


def _fmt_pct(pct):
    if pct is None:
        return "N/A"
    sign = "+" if pct > 0 else ""
    return f"{sign}{pct:.1f}%"


def render_markdown(summary):
    """Render a publication-grade Markdown report from an analyzed Phase 14 A/B summary."""
    meta = summary["metadata"]
    val = summary["validation"]
    lines = [
        "# Phase 14 Opt-In Capabilities — Dedicated A/B Benchmark Report",
        "",
        "## Hardware & Experimental Controls",
        "",
        f"- **Device(s)**: {', '.join(meta['deviceModels']) or 'unknown'} "
        f"(API {', '.join(str(s) for s in meta['sdkInts']) or 'unknown'})",
        f"- **Observed Display Refresh Rate (median)**: "
        f"{meta['refreshRateMedianHz']:.1f} Hz" if meta["refreshRateMedianHz"] else "- **Observed Display Refresh Rate**: N/A",
        f"- **Total Measured Trials**: {meta['totalTrials']}",
        f"- **Validation Status**: {'PASS' if val['valid'] else 'FAIL'} "
        f"({len(val['errors'])} errors, {len(val['warnings'])} warnings)",
        "- **Counterbalancing**: Paired ABBA blocks (`control, treatment, treatment, control`; "
        "mean within-block order index = `1.5` for both arms)",
        "- **Isolation**: `am force-stop mobi.parchment.benchmark` before every trial, "
        "non-debuggable `<profileable/>` release APK precompiled via `cmd package compile -f -m speed`",
        f"- **Thermal Status (Before / After)**: "
        f"`{meta['thermalBeforeCounts']}` / `{meta['thermalAfterCounts']}`",
        "",
        "## Executive Summary",
        "",
        "| Scenario | PR | Trials (A/B) | Primary Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Delta [Q1..Q3] | % Change |",
        "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ]

    for scenario in SCENARIOS:
        sc = summary["scenarios"].get(scenario)
        if not sc:
            continue
        sc_meta = sc["meta"]
        primary_key = sc_meta["primaryMetric"]
        metric = sc["metrics"].get(primary_key)
        if metric is None and sc["metrics"]:
            metric = next(iter(sc["metrics"].values()))
        if metric is None:
            continue
        unit = metric["unit"]
        lines.append(
            f"| `{scenario}` | {sc_meta['pr']} | {sc['controlCount']}/{sc['treatmentCount']} | "
            f"{metric['label']} | {_fmt_disp(metric['control'], unit)} | "
            f"{_fmt_disp(metric['treatment'], unit)} | "
            f"{_fmt_disp(metric['pairedBlockDelta'], unit, signed=True)} | "
            f"{_fmt_pct(metric['pairedPercentChange'])} |"
        )

    lines.append("")
    lines.append("## Detailed Per-Scenario Results")
    lines.append("")

    for idx, scenario in enumerate(SCENARIOS, start=1):
        sc = summary["scenarios"].get(scenario)
        if not sc:
            continue
        sc_meta = sc["meta"]
        lines.append(f"### {idx}. `{scenario}` — {sc_meta['title']} ({sc_meta['pr']})")
        lines.append("")
        lines.append(f"- **Control (A)**: {sc_meta['controlLabel']}")
        lines.append(f"- **Treatment (B)**: {sc_meta['treatmentLabel']}")
        lines.append(
            f"- **Design**: {sc['blocks']} ABBA block(s) "
            f"({sc['controlCount']} Control + {sc['treatmentCount']} Treatment measured trials)"
        )
        proof = sc["structuralProof"]
        if proof:
            proof_parts = [f"`{k}={v}`" for k, v in proof.items() if v is not None]
            lines.append(f"- **Structural Verification**: {', '.join(proof_parts)}")
        lines.append(f"- **Notes**: {sc_meta['note']}")
        lines.append("")
        lines.append(
            "| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | "
            "Paired ABBA Block Delta [Q1..Q3] | % Change |"
        )
        lines.append("| --- | --- | --- | --- | --- |")
        for field, _, _, _ in SCENARIO_METRICS[scenario]:
            m = sc["metrics"].get(field)
            if not m:
                continue
            unit = m["unit"]
            lines.append(
                f"| {m['label']} | {_fmt_disp(m['control'], unit)} | "
                f"{_fmt_disp(m['treatment'], unit)} | "
                f"{_fmt_disp(m['pairedBlockDelta'], unit, signed=True)} | "
                f"{_fmt_pct(m['pairedPercentChange'])} |"
            )
        lines.append("")

    return "\n".join(lines).rstrip() + "\n"
