#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Extract paired mosaic blocks and deterministic offline summaries from a verified UTC recording."""

from __future__ import annotations

import argparse
from collections.abc import Sequence
from dataclasses import dataclass
from fractions import Fraction
import math
from pathlib import Path

from check_mosaic_activities import ValidatedRun, frame_window_stats, records
from check_mosaic_launches import IDENTITY, fields, launch, payload
from check_mosaic_processes import ProcessArchive
from check_mosaic_recording import Recording, check_recording, is_verified_recording, lines
from check_mosaic_telemetry import TelemetryRun, telemetry_runs
from check_mosaic_trial import RENDERERS
from mosaic_schedule import RATES, schedule
from mosaic_snapshot import Device


CONTRASTS: tuple[tuple[str, str], ...] = (
    ("items", "groups"),
    ("AndroidView", "View"),
    ("items", "View"),
)
SUMMARY_METRICS: tuple[str, ...] = (
    "navigation_delta_ns",
    "restore_span_delta_ns",
    "deadline_miss_delta",
)
APP_TAGS = frozenset({"MosaicRun", "MosaicTrial", "MosaicTelemetry"})


@dataclass(frozen=True)
class MeasuredRun:
    run_id: str
    renderer: str
    period: int
    first_ns: int
    last_ns: int
    navigation_start_ns: int
    jump_ns: int
    return_ns: int
    restore_ns: int
    navigation_end_ns: int
    navigation_ns: int
    restore_span_ns: int
    art_bytes_delta: int | None
    pss_after_drain_kib: int | None
    deadline_misses: int
    frames_in_window: int
    intended_before_start: int


@dataclass(frozen=True)
class PairedContrast:
    treatment: str
    reference: str
    navigation_delta_ns: int
    restore_span_delta_ns: int
    art_bytes_delta_diff: int | None
    pss_after_drain_kib_diff: int | None
    deadline_miss_delta: int
    treatment_deadline_misses: int
    treatment_frames_in_window: int
    reference_deadline_misses: int
    reference_frames_in_window: int


@dataclass(frozen=True)
class PairedBlock:
    session: str
    device: Device
    hz: int
    process: str
    round: int
    block: int
    runs: tuple[MeasuredRun, ...]
    contrasts: tuple[PairedContrast, ...]

    def run_for(self, renderer: str) -> MeasuredRun:
        for run in self.runs:
            if run.renderer == renderer:
                return run
        raise KeyError(renderer)

    def contrast_for(self, treatment: str, reference: str) -> PairedContrast:
        for contrast in self.contrasts:
            if (contrast.treatment, contrast.reference) == (treatment, reference):
                return contrast
        raise KeyError((treatment, reference))


@dataclass(frozen=True)
class PairedSession:
    session: str
    squares: int
    hz: str
    device: Device
    primer_count: int
    measured_count: int
    blocks: tuple[PairedBlock, ...]


@dataclass(frozen=True)
class PairedEffectSummary:
    treatment: str
    reference: str
    metric: str
    count: int
    median: float
    q1: float
    q3: float
    iqr: float
    minimum: int
    maximum: int
    margin: int | float
    classification: str


def _optional_diff(left: int | None, right: int | None) -> int | None:
    if left is None or right is None:
        return None
    return left - right


def _build_measured_run(run: ValidatedRun) -> MeasuredRun:
    telemetry = run.telemetry
    return MeasuredRun(
        run_id=run.run_id,
        renderer=run.renderer,
        period=run.period,
        first_ns=telemetry.first_ns,
        last_ns=telemetry.last_ns,
        navigation_start_ns=telemetry.navigation_start_ns,
        jump_ns=telemetry.jump_ns,
        return_ns=telemetry.return_ns,
        restore_ns=telemetry.restore_ns,
        navigation_end_ns=telemetry.navigation_end_ns,
        navigation_ns=run.navigation_ns,
        restore_span_ns=run.restore_span_ns,
        art_bytes_delta=telemetry.art_bytes_delta,
        pss_after_drain_kib=telemetry.pss_after_drain_kib,
        deadline_misses=run.deadline_misses,
        frames_in_window=run.frames_in_window,
        intended_before_start=run.intended_before_start,
    )


def _build_contrast(treatment: MeasuredRun, reference: MeasuredRun) -> PairedContrast:
    return PairedContrast(
        treatment=treatment.renderer,
        reference=reference.renderer,
        navigation_delta_ns=treatment.navigation_ns - reference.navigation_ns,
        restore_span_delta_ns=treatment.restore_span_ns - reference.restore_span_ns,
        art_bytes_delta_diff=_optional_diff(treatment.art_bytes_delta, reference.art_bytes_delta),
        pss_after_drain_kib_diff=_optional_diff(
            treatment.pss_after_drain_kib, reference.pss_after_drain_kib
        ),
        deadline_miss_delta=treatment.deadline_misses - reference.deadline_misses,
        treatment_deadline_misses=treatment.deadline_misses,
        treatment_frames_in_window=treatment.frames_in_window,
        reference_deadline_misses=reference.deadline_misses,
        reference_frames_in_window=reference.frames_in_window,
    )


def _extract_span_slices(recording: Recording, expected_count: int) -> tuple[tuple[str, ...], ...]:
    if len(recording.spans) != expected_count:
        raise ValueError("recording spans do not match the frozen schedule")
    extract_lines = lines(recording.extract, "events.log")
    first_line = recording.spans[0][0]
    slices = []
    offset = 0
    for start, stop in recording.spans:
        if type(start) is not int or type(stop) is not int or start < first_line or stop <= start:
            raise ValueError("invalid recording span bounds")
        relative_start = start - first_line
        relative_stop = stop - first_line
        if relative_stop > len(extract_lines):
            raise ValueError("recording span exceeds verified extract")
        length = stop - start
        from_activity = recording.activity_lines[offset:offset + length]
        from_extract = extract_lines[relative_start:relative_stop]
        if len(from_activity) != length or from_activity != from_extract:
            raise ValueError("activity lines differ from the verified recording extract")
        slices.append(from_activity)
        offset += length
    if offset != len(recording.activity_lines):
        raise ValueError("unexpected trailing activity lines")
    return tuple(slices)


def _verify_run_against_utc_span(run: ValidatedRun, span_lines: tuple[str, ...]) -> None:
    try:
        events = tuple(records(span_lines, utc=True))
    except ValueError as error:
        raise ValueError(f"{run.run_id}: validated span failed UTC verification: {error}") from error
    app_events = [event for event in events if event.tag in APP_TAGS]
    if not app_events or app_events[0].tag != "MosaicRun":
        raise ValueError(f"{run.run_id}: missing UTC MosaicRun markers in verified span")
    begin_row = fields(app_events[0].message)
    if begin_row.keys() != IDENTITY | {"event"} or begin_row["event"] != "begin":
        raise ValueError(f"{run.run_id}: invalid UTC MosaicRun begin marker")
    identity = {name: begin_row[name] for name in IDENTITY}
    expected_launch = launch(identity | {"uid": run.device.uid})
    if (expected_launch.run_id, expected_launch.renderer, expected_launch.mode) != (
        run.run_id, run.renderer, "telemetry"
    ):
        raise ValueError(f"{run.run_id}: validated run differs from immutable UTC recording")
    stream = iter((event.number, event.raw) for event in app_events)
    body = payload(stream, expected_launch, utc=True)
    if next(stream, None) is not None:
        raise ValueError(f"{run.run_id}: unexpected app records in verified UTC span")
    (checked_telemetry,) = telemetry_runs(body, only_renderer=run.renderer)
    if checked_telemetry != run.telemetry:
        raise ValueError(f"{run.run_id}: validated telemetry differs from immutable UTC recording")
    stats = frame_window_stats(body, checked_telemetry)
    actual_stats = (run.deadline_misses, run.frames_in_window, run.intended_before_start)
    if stats != actual_stats:
        raise ValueError(f"{run.run_id}: validated frame counts differ from immutable UTC recording")


def extract_paired_blocks(recording: Recording) -> PairedSession:
    """Validate and pair measured blocks directly from a verified UTC Recording."""
    if not isinstance(recording, Recording):
        raise ValueError("expected a Recording from check_recording")
    if not is_verified_recording(recording):
        raise ValueError("recording has not completed full process, clock, and telemetry verification")
    if not isinstance(recording.validated_runs, tuple) or type(recording.device) is not Device:
        raise ValueError("recording lacks immutable validated runs")

    expected_slots = tuple(schedule(recording.session, recording.squares, recording.hz))
    if len(recording.validated_runs) != len(expected_slots):
        raise ValueError("validated runs do not cover the complete frozen schedule")
    span_slices = _extract_span_slices(recording, len(expected_slots))

    slot_by_id = {slot["id"]: (index, slot) for index, slot in enumerate(expected_slots)}
    allowed_rates = (60, 120) if recording.hz == "both" else (int(recording.hz),)
    block_order: list[tuple[int, int, str, int]] = []
    block_runs: dict[tuple[int, int, str, int], dict[str, MeasuredRun]] = {}
    for slot in expected_slots:
        if slot["phase"] == "measure":
            key = (slot["round"], slot["hz"], slot["process"], slot["block"])
            if key not in block_runs:
                block_runs[key] = {}
                block_order.append(key)

    seen_ids: set[str] = set()
    seen_spans: set[int] = set()
    primer_count = 0
    measured_count = 0

    for run in recording.validated_runs:
        if type(run) is not ValidatedRun:
            raise ValueError("expected immutable ValidatedRun records")
        if type(run.device) is not Device or type(run.telemetry) is not TelemetryRun:
            raise ValueError("invalid validated run record")
        if run.session != recording.session:
            raise ValueError("mixed sessions in validated runs")
        if run.device != recording.device:
            raise ValueError("mixed devices in validated runs")
        if run.hz not in allowed_rates:
            raise ValueError(f"{run.run_id}: unexpected refresh rate {run.hz}")
        if run.run_id not in slot_by_id:
            raise ValueError(f"{run.run_id}: unexpected run outside frozen schedule")
        if run.run_id in seen_ids:
            raise ValueError(f"{run.run_id}: duplicate validated run")
        seen_ids.add(run.run_id)

        expected_index, slot = slot_by_id[run.run_id]
        if type(run.span_index) is not int or run.span_index != expected_index or run.span_index in seen_spans:
            raise ValueError(f"{run.run_id}: span index does not match frozen schedule")
        seen_spans.add(run.span_index)

        actual_slot = (run.round, run.hz, run.process, run.block, run.period, run.phase, run.renderer)
        expected_slot = (
            slot["round"], slot["hz"], slot["process"], slot["block"],
            slot["period"], slot["phase"], slot["renderer"],
        )
        if actual_slot != expected_slot or run.telemetry.renderer != run.renderer:
            raise ValueError(f"{run.run_id}: validated run differs from scheduled slot assignment")

        _verify_run_against_utc_span(run, span_slices[run.span_index])

        if run.phase == "primer":
            primer_count += 1
        elif run.phase == "measure":
            measured_count += 1
            key = (run.round, run.hz, run.process, run.block)
            if run.renderer in block_runs[key]:
                raise ValueError(f"{run.run_id}: duplicate renderer in paired block")
            block_runs[key][run.renderer] = _build_measured_run(run)
        else:
            raise ValueError(f"{run.run_id}: unexpected phase {run.phase!r}")

    expected_primers = sum(slot["phase"] == "primer" for slot in expected_slots)
    expected_measured = len(expected_slots) - expected_primers
    if (len(seen_ids) != len(expected_slots) or primer_count != expected_primers
            or measured_count != expected_measured):
        raise ValueError("incomplete validated schedule or unchecked primers")

    blocks = []
    for round_num, rate, process, block_num in block_order:
        arms = block_runs[(round_num, rate, process, block_num)]
        if set(arms) != set(RENDERERS):
            raise ValueError(f"incomplete paired block {(round_num, rate, process, block_num)}")
        ordered_runs = tuple(arms[renderer] for renderer in RENDERERS)
        contrasts = tuple(_build_contrast(arms[treatment], arms[reference]) for treatment, reference in CONTRASTS)
        blocks.append(PairedBlock(
            session=recording.session,
            device=recording.device,
            hz=rate,
            process=process,
            round=round_num,
            block=block_num,
            runs=ordered_runs,
            contrasts=contrasts,
        ))
    return PairedSession(
        session=recording.session,
        squares=recording.squares,
        hz=recording.hz,
        device=recording.device,
        primer_count=primer_count,
        measured_count=measured_count,
        blocks=tuple(blocks),
    )


def _quartile(ordered: tuple[int, ...], quarters: int) -> Fraction:
    count = len(ordered)
    if count == 1:
        return Fraction(ordered[0])
    low, rem = divmod((count - 1) * quarters, 4)
    if rem == 0:
        return Fraction(ordered[low])
    return Fraction(4 * ordered[low] + rem * (ordered[low + 1] - ordered[low]), 4)


def _validate_margin(margin: int | float) -> Fraction:
    if isinstance(margin, bool) or not isinstance(margin, (int, float)):
        raise ValueError("margin must be a finite non-negative number")
    if isinstance(margin, float) and not math.isfinite(margin):
        raise ValueError("margin must be a finite non-negative number")
    exact = Fraction(margin)
    if exact < 0:
        raise ValueError("margin must be a finite non-negative number")
    return exact


def summarize_deltas(
    deltas: Sequence[int],
    *,
    margin: int | float,
    treatment: str = "",
    reference: str = "",
    metric: str = "delta",
) -> PairedEffectSummary:
    """Summarize paired integer deltas against a caller-supplied non-negative margin.

    This is an offline descriptive helper only and proposes no hardware decision margin.
    """
    margin_exact = _validate_margin(margin)
    values = tuple(deltas)
    if not values:
        raise ValueError("expected at least one paired difference")
    if any(type(value) is not int for value in values):
        raise ValueError("paired differences must be exact integers")
    ordered = tuple(sorted(values))
    q1 = _quartile(ordered, 1)
    med = _quartile(ordered, 2)
    q3 = _quartile(ordered, 3)
    iqr = q3 - q1
    if len(ordered) < 2:
        classification = "inconclusive"
    elif q3 < margin_exact:
        classification = "pass"
    elif q1 > margin_exact:
        classification = "regression"
    else:
        classification = "inconclusive"
    return PairedEffectSummary(
        treatment=treatment,
        reference=reference,
        metric=metric,
        count=len(ordered),
        median=float(med),
        q1=float(q1),
        q3=float(q3),
        iqr=float(iqr),
        minimum=ordered[0],
        maximum=ordered[-1],
        margin=margin,
        classification=classification,
    )


def summarize_paired_effects(
    source: PairedSession | Sequence[PairedBlock],
    *,
    contrast: tuple[str, str],
    margin: int | float,
    metric: str = "navigation_delta_ns",
    hz: int | None = None,
    process: str | None = None,
) -> PairedEffectSummary:
    """Summarize one paired contrast across validated blocks using a caller-supplied margin."""
    _validate_margin(margin)
    if contrast not in CONTRASTS:
        raise ValueError(f"unsupported paired contrast {contrast!r}")
    if metric not in SUMMARY_METRICS:
        raise ValueError(f"unsupported summary metric {metric!r}")
    if hz is not None and (type(hz) is not int or hz not in (60, 120)):
        raise ValueError(f"unsupported refresh rate filter hz={hz!r}")
    if process is not None and process not in ("cold", "warm"):
        raise ValueError(f"unsupported process filter process={process!r}")

    if isinstance(source, PairedSession):
        blocks = source.blocks
    else:
        blocks = tuple(source)
        if not blocks or any(type(block) is not PairedBlock for block in blocks):
            raise ValueError("expected a PairedSession or non-empty sequence of PairedBlock records")

    if len({block.device for block in blocks}) != 1:
        raise ValueError("mixed devices in paired blocks")

    selected = tuple(
        block for block in blocks
        if (hz is None or block.hz == hz) and (process is None or block.process == process)
    )
    if not selected:
        raise ValueError("no paired blocks match the selected stratum")

    treatment, reference = contrast
    deltas = tuple(getattr(block.contrast_for(treatment, reference), metric) for block in selected)
    return summarize_deltas(
        deltas,
        margin=margin,
        treatment=treatment,
        reference=reference,
        metric=metric,
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--session", required=True)
    parser.add_argument("--squares", type=int, required=True)
    parser.add_argument("--hz", choices=RATES, default="both")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--sampler", type=Path, required=True)
    parser.add_argument("--frozen-sha256", required=True)
    parser.add_argument("--processes", nargs=2, required=True, metavar=("DEVICE_ID", "DIRECTORY"),
                        help="Verify ro.serialno and process records before pairing measured blocks")
    parser.add_argument("--preflight-receipts", action="extend", nargs=2, metavar=("FREEZE_NS", "SHA256"),
                        help="Also match preflight command receipts against an independent pin")
    parser.add_argument("folder", type=Path)
    args = parser.parse_args()
    if args.preflight_receipts and len(args.preflight_receipts) > 2:
        parser.error("--preflight-receipts may only be used once")
    try:
        processes = ProcessArchive(args.processes[0], Path(args.processes[1]))
        recording = check_recording(
            args.session, args.squares, args.hz, args.serial,
            args.folder, args.sampler, args.frozen_sha256,
            processes=processes, preflight_receipts=args.preflight_receipts,
        )
        paired = extract_paired_blocks(recording)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(
        f"Extracted {len(paired.blocks)} paired blocks ({paired.measured_count} measured runs, "
        f"{paired.primer_count} checked primers excluded). No hardware decision or performance claim was made."
    )


if __name__ == "__main__":
    main()
