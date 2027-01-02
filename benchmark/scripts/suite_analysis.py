# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Multi-slot aggregation, Markdown rendering, and JSON serialization for suite.py."""

from collections import defaultdict

from suite_spec import (
    ANDROID_TIMING_FIELDS,
    BASELINE_TRACKS,
    ENVIRONMENTS,
    HARDWARE_SLOTS,
    HOST_TIMING_FIELDS,
    RUN_KINDS,
    SLOT_LABELS,
    WORK_METRIC_FIELDS,
    WORKLOADS,
    _is_number,
    classify_hardware_slot,
    compute_dispersion,
)
from suite_validation import validate_records


def _resolve_display_tracks(records):
    """Keep recycler-control separate per paired capture source within a hardware slot."""
    sources_with_recycler = {
        r.get("_source", "<memory>")
        for r in records
        if r.get("artifactTrack") == "recycler-control"
    }
    if len(sources_with_recycler) <= 1:
        return {}
    partner_by_source = {}
    for source in sources_with_recycler:
        partners = sorted(
            {
                r.get("artifactTrack")
                for r in records
                if r.get("_source", "<memory>") == source
                and r.get("artifactTrack") != "recycler-control"
            }
        )
        if len(partners) == 1:
            partner_by_source[source] = f"recycler-control ({partners[0]} pair)"
        else:
            partner_by_source[source] = f"recycler-control ({source})"
    return partner_by_source


def analyze_records(records):
    """Aggregate records by hardware slot, runKind, scenario key, and display track."""
    validation = validate_records(records)
    records_by_slot = defaultdict(list)
    for record in records:
        if record.get("environment") not in ENVIRONMENTS:
            continue
        records_by_slot[classify_hardware_slot(record)].append(record)

    recycler_labels_by_slot = {
        slot_key: _resolve_display_tracks(slot_records)
        for slot_key, slot_records in records_by_slot.items()
    }

    grouped = defaultdict(lambda: defaultdict(lambda: defaultdict(lambda: defaultdict(list))))
    slot_meta = {}
    slot_accumulators = {
        slot_key: {
            "samples": 0,
            "models": set(),
            "sdks": set(),
            "rates": set(),
            "thermals": set(),
            "scales": set(),
        }
        for slot_key in HARDWARE_SLOTS
    }

    for slot_key in HARDWARE_SLOTS:
        slot_records = records_by_slot.get(slot_key, [])
        if not slot_records:
            continue
        recycler_labels = recycler_labels_by_slot[slot_key]
        meta = slot_meta.setdefault(
            slot_key,
            {
                "deviceModels": set(),
                "sdkInts": set(),
                "refreshRatesHz": set(),
                "animationScales": set(),
                "thermalStatuses": set(),
                "motionModes": set(),
                "samples": 0,
            },
        )
        acc = slot_accumulators[slot_key]
        for record in slot_records:
            run_kind = record["runKind"]
            scenario_key = (
                record["workload"],
                record["contentProfile"],
                record["layoutDirection"],
                float(record["fontScale"]),
            )
            track = record["artifactTrack"]
            if track == "recycler-control":
                source = record.get("_source", "<memory>")
                display_track = recycler_labels.get(source, track)
            else:
                display_track = track
            grouped[slot_key][run_kind][scenario_key][display_track].append(record)

            meta["deviceModels"].add(record.get("deviceModel"))
            meta["sdkInts"].add(record.get("sdkInt"))
            if record.get("refreshRateHz") is not None:
                meta["refreshRatesHz"].add(round(float(record["refreshRateHz"]), 2))
            if record.get("animationScale") is not None:
                meta["animationScales"].add(round(float(record["animationScale"]), 2))
            if record.get("thermalStatus") is not None:
                meta["thermalStatuses"].add(record["thermalStatus"])
            if record.get("motionMode") is not None:
                meta["motionModes"].add(record["motionMode"])
            meta["samples"] += 1

            acc["samples"] += 1
            if record.get("deviceModel"):
                acc["models"].add(record["deviceModel"])
            if record.get("sdkInt") is not None:
                acc["sdks"].add(int(record["sdkInt"]))
            if record.get("refreshRateHz") is not None:
                acc["rates"].add(round(float(record["refreshRateHz"]), 1))
            if record.get("thermalStatus"):
                acc["thermals"].add(record["thermalStatus"])
            if record.get("animationScale") is not None:
                acc["scales"].add(round(float(record["animationScale"]), 2))

    pending_messages = {
        "host-jvm": "No host-jvm records present",
        "emulator-ci-deterministic": (
            "Deterministic CI emulator suite (animationScale=0.0) not captured in this input"
        ),
        "emulator-real-motion": (
            "Real-motion emulator suite (animationScale=1.0) not captured in this input"
        ),
        "physical-hardware-60hz": "No physical 60 Hz Android device attached / captured",
        "physical-hardware-120hz": "No physical 120 Hz Android device attached / captured",
    }
    hardware_slots = {}
    for slot_key in HARDWARE_SLOTS:
        acc = slot_accumulators[slot_key]
        if acc["samples"] == 0:
            hardware_slots[slot_key] = {
                "status": "PENDING",
                "samples": 0,
                "details": pending_messages[slot_key],
            }
        else:
            models_str = ", ".join(sorted(acc["models"]))
            sdks_str = ", ".join(f"API {s}" for s in sorted(acc["sdks"]))
            if slot_key == "host-jvm":
                details = (
                    f"Robolectric {sdks_str} ({models_str}); "
                    "deterministic work counts & host wall timings only (no Android FrameMetrics/PSS)"
                )
            else:
                rates_str = ", ".join(f"{r:.1f} Hz" for r in sorted(acc["rates"]))
                thermals_str = ", ".join(sorted(acc["thermals"])) or "unknown"
                scales_str = ", ".join(str(s) for s in sorted(acc["scales"])) or "unknown"
                details = (
                    f"{models_str} ({sdks_str}; {rates_str}; "
                    f"animationScale={scales_str}; thermal={thermals_str})"
                )
            hardware_slots[slot_key] = {
                "status": "CAPTURED",
                "samples": acc["samples"],
                "details": details,
            }

    environments_summary = {}
    for slot_key in HARDWARE_SLOTS:
        if slot_key not in grouped:
            continue
        by_run_kind = grouped[slot_key]
        environments_summary[slot_key] = {}
        timing_fields = HOST_TIMING_FIELDS if slot_key == "host-jvm" else ANDROID_TIMING_FIELDS
        metric_fields = WORK_METRIC_FIELDS + timing_fields
        for run_kind, by_scenario in by_run_kind.items():
            scenarios_out = {}
            for scenario_key, by_track in by_scenario.items():
                tracks_out = {}
                for track, rows in by_track.items():
                    track_metrics = {"samples": len(rows)}
                    for field in metric_fields:
                        values = [r[field] for r in rows if _is_number(r.get(field))]
                        if values:
                            track_metrics[field] = compute_dispersion(values)
                    track_metrics["geometryParity"] = all(bool(r["geometryParity"]) for r in rows)
                    track_metrics["focusParity"] = all(bool(r["focusParity"]) for r in rows)
                    track_metrics["accessibilityParity"] = all(
                        bool(r["accessibilityParity"]) for r in rows
                    )
                    track_metrics["settled"] = all(bool(r["settled"]) for r in rows)
                    track_metrics["orderIndices"] = sorted({r["orderIndex"] for r in rows})
                    caps = {}
                    for r in rows:
                        for k, v in (r.get("capabilities") or {}).items():
                            caps[k] = v
                    track_metrics["capabilities"] = caps
                    tracks_out[track] = track_metrics
                scenarios_out[scenario_key] = tracks_out
            environments_summary[slot_key][run_kind] = scenarios_out

    serialized_env_meta = {}
    for slot_key in HARDWARE_SLOTS:
        if slot_key not in slot_meta:
            continue
        meta = slot_meta[slot_key]
        serialized_env_meta[slot_key] = {
            "deviceModels": sorted(m for m in meta["deviceModels"] if m is not None),
            "sdkInts": sorted(s for s in meta["sdkInts"] if s is not None),
            "refreshRatesHz": sorted(meta["refreshRatesHz"]),
            "animationScales": sorted(meta["animationScales"]),
            "thermalStatuses": sorted(meta["thermalStatuses"]),
            "motionModes": sorted(meta["motionModes"]),
            "samples": meta["samples"],
        }

    return {
        "validation": validation,
        "hardwareSlots": hardware_slots,
        "environmentMetadata": serialized_env_meta,
        "environments": environments_summary,
    }


def _fmt_int_disp(metric):
    if not metric:
        return "—"
    if metric["iqr"] == 0.0 and metric["min"] == metric["max"]:
        return f"{int(round(metric['median']))}"
    return (
        f"{metric['median']:.1f} [IQR {metric['iqr']:.1f}, "
        f"{int(round(metric['min']))}..{int(round(metric['max']))}]"
    )


def _fmt_ms_disp(metric):
    if not metric:
        return "—"
    return f"{metric['median']:.2f} [IQR {metric['iqr']:.2f}]"


def _fmt_parity(track_metrics):
    g = "G" if track_metrics["geometryParity"] else "!G"
    f = "F" if track_metrics["focusParity"] else "!F"
    a = "A" if track_metrics["accessibilityParity"] else "!A"
    s = "S" if track_metrics["settled"] else "!S"
    return f"{g}/{f}/{a}/{s}"


def _ordered_tracks(tracks_dict):
    priority = {
        "candidate": 0,
        "recycler-control (candidate pair)": 1,
        "recycler-control": 2,
    }
    for index, baseline in enumerate(reversed(BASELINE_TRACKS)):
        priority[baseline] = 3 + 2 * index
        priority[f"recycler-control ({baseline} pair)"] = 4 + 2 * index
    return sorted(tracks_dict.keys(), key=lambda name: (priority.get(name, 99), name))


def render_markdown(summary):
    """Render a clear Markdown comparative benchmark report."""
    lines = [
        "# Parchment Release Benchmark Suite Summary",
        "",
        "## Capture Environments & Hardware Status",
        "",
        "| Environment Slot | Status | Samples | Details |",
        "| --- | --- | ---: | --- |",
    ]
    for slot_key in HARDWARE_SLOTS:
        slot = summary["hardwareSlots"][slot_key]
        lines.append(
            f"| {SLOT_LABELS[slot_key]} | **{slot['status']}** | {slot['samples']} | {slot['details']} |"
        )

    validation = summary["validation"]
    lines.extend(
        [
            "",
            "## Validation & Methodology Checks",
            "",
            f"- Records validated: **{validation['recordCount']}**",
            f"- Schema, hardware honesty, counterbalanced order & parity valid: "
            f"**{'PASS' if validation['valid'] else 'FAIL'}**",
        ]
    )
    if validation["warnings"]:
        lines.append(f"- Expected capability notes ({len(validation['warnings'])}):")
        for warning in sorted(set(validation["warnings"])):
            lines.append(f"  - {warning}")
    if validation["errors"]:
        lines.append(f"- Validation errors ({len(validation['errors'])}):")
        for err in validation["errors"]:
            lines.append(f"  - {err}")

    for slot_key in HARDWARE_SLOTS:
        if slot_key not in summary["environments"]:
            continue
        meta = summary["environmentMetadata"][slot_key]
        slot_label = SLOT_LABELS[slot_key]
        is_host = slot_key == "host-jvm"
        fallback = "N/A (host-jvm)" if is_host else "unknown"
        lines.extend(
            [
                "",
                f"## Environment: {slot_label}",
                "",
                f"- Device models: `{', '.join(meta['deviceModels']) or 'unknown'}`",
                f"- Android SDK: `{', '.join(str(s) for s in meta['sdkInts'])}`",
                f"- Refresh rate (Hz): "
                f"`{', '.join(str(r) for r in meta['refreshRatesHz']) or fallback}`",
                f"- Animation scale: "
                f"`{', '.join(str(a) for a in meta['animationScales']) or fallback}`",
                f"- Thermal status: "
                f"`{', '.join(meta['thermalStatuses']) or fallback}`",
                f"- Android FrameMetrics / Process PSS: "
                f"{'N/A (host-jvm) — deterministic work counts and JVM wall timings only' if is_host else 'Captured via FrameMetrics and Debug.getPss()'}",
            ]
        )

        for run_kind in RUN_KINDS:
            if run_kind not in summary["environments"][slot_key]:
                continue
            run_title = "Cold Runs" if run_kind == "cold" else "Warm Runs"
            scenarios = summary["environments"][slot_key][run_kind]
            baseline_scenarios = {
                k: v for k, v in scenarios.items() if (k[1], k[2], k[3]) == ("fixed", "ltr", 1.0)
            }
            axis_scenarios = {
                k: v for k, v in scenarios.items() if (k[1], k[2], k[3]) != ("fixed", "ltr", 1.0)
            }

            lines.extend(["", f"### {run_title} — Core Workload Matrix (fixed / LTR / 1.0x font)", ""])
            _append_scenario_table(lines, slot_key, baseline_scenarios)

            if axis_scenarios:
                lines.extend(
                    [
                        "",
                        f"### {run_title} — Content, Locale & Accessibility Axes "
                        "(variable-text / RTL / large font)",
                        "",
                    ]
                )
                _append_scenario_table(lines, slot_key, axis_scenarios, include_axes=True)

    lines.append("")
    return "\n".join(lines)


def _append_scenario_table(lines, env, scenarios, *, include_axes=False):
    if not scenarios:
        lines.append("_No samples recorded for this slice._")
        return
    if env == "host-jvm":
        if include_axes:
            lines.append(
                "| Workload | Axis | Track | N | Binds | Measures | Layouts | Inval | "
                "Host Settle ms | FrameMetrics / PSS | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | ---: | --- |"
            )
        else:
            lines.append(
                "| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | "
                "Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | ---: | --- |"
            )
    else:
        if include_axes:
            lines.append(
                "| Workload | Axis | Track | N | P50 ms | P95 ms | P99 ms | Overruns | "
                "Binds | Measures | PSS KiB | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |"
            )
        else:
            lines.append(
                "| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | "
                "Binds | Measures | Layouts | PSS KiB | allocatedBytes | Parity (G/F/A/S) |"
            )
            lines.append(
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |"
            )

    workload_order = {name: idx for idx, name in enumerate(WORKLOADS)}
    ordered_keys = sorted(
        scenarios.keys(),
        key=lambda k: (workload_order.get(k[0], 999), k[1], k[2], k[3]),
    )
    for key in ordered_keys:
        workload, content_profile, direction, font_scale = key
        axis_label = f"{content_profile} / {direction} / {font_scale:.1f}x"
        tracks = scenarios[key]
        for track in _ordered_tracks(tracks):
            m = tracks[track]
            parity = _fmt_parity(m)
            if env == "host-jvm":
                if include_axes:
                    lines.append(
                        f"| `{workload}` | {axis_label} | `{track}` | {m['samples']} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('layouts'))} | "
                        f"{_fmt_int_disp(m.get('invalidations'))} | "
                        f"{_fmt_ms_disp(m.get('timeToSettleMs'))} | N/A (host-jvm) | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )
                else:
                    lines.append(
                        f"| `{workload}` | `{track}` | {m['samples']} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('layouts'))} | "
                        f"{_fmt_int_disp(m.get('invalidations'))} | "
                        f"{_fmt_int_disp(m.get('creates'))} | "
                        f"{_fmt_ms_disp(m.get('hostStepP95Ms'))} | "
                        f"{_fmt_ms_disp(m.get('timeToSettleMs'))} | N/A (host-jvm) | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )
            else:
                if include_axes:
                    lines.append(
                        f"| `{workload}` | {axis_label} | `{track}` | {m['samples']} | "
                        f"{_fmt_ms_disp(m.get('p50Ms'))} | {_fmt_ms_disp(m.get('p95Ms'))} | "
                        f"{_fmt_ms_disp(m.get('p99Ms'))} | "
                        f"{_fmt_int_disp(m.get('overrunCount'))} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('pssKb'))} | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )
                else:
                    lines.append(
                        f"| `{workload}` | `{track}` | {m['samples']} | "
                        f"{_fmt_ms_disp(m.get('p50Ms'))} | {_fmt_ms_disp(m.get('p95Ms'))} | "
                        f"{_fmt_ms_disp(m.get('p99Ms'))} | "
                        f"{_fmt_int_disp(m.get('overrunCount'))} | "
                        f"{_fmt_int_disp(m.get('droppedFrames'))} | "
                        f"{_fmt_int_disp(m.get('binds'))} | {_fmt_int_disp(m.get('measures'))} | "
                        f"{_fmt_int_disp(m.get('layouts'))} | "
                        f"{_fmt_int_disp(m.get('pssKb'))} | "
                        f"{_fmt_int_disp(m.get('allocatedBytes'))} | {parity} |"
                    )


def serialize_summary_json(summary):
    """Convert tuple scenario keys to JSON-safe strings."""
    serializable = {
        "validation": summary["validation"],
        "hardwareSlots": summary["hardwareSlots"],
        "environmentMetadata": summary["environmentMetadata"],
        "environments": {},
    }
    for slot_key, by_run_kind in summary["environments"].items():
        serializable["environments"][slot_key] = {}
        for run_kind, scenarios in by_run_kind.items():
            serializable["environments"][slot_key][run_kind] = {
                f"{w}|{c}|{d}|{f:.1f}": tracks for (w, c, d, f), tracks in scenarios.items()
            }
    return serializable
