# SPDX-License-Identifier: Apache-2.0
"""Offline synthetic controls for UTC-validated paired mosaic block extraction."""

from __future__ import annotations

from dataclasses import FrozenInstanceError, fields, replace
import inspect
from itertools import permutations
import json
from pathlib import Path
from statistics import median
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_activities import ValidatedRun, check_activities
from check_mosaic_launches import fields as parse_fields, launch
from check_mosaic_processes import ProcessArchive
from check_mosaic_recording import Recording, check_recording, is_verified_recording
from check_mosaic_recording_test import DEVICE, SERIAL, Fixture
from check_mosaic_settled import check_motion
from mosaic_clock_test import shift
from mosaic_pairs import (
    CONTRASTS,
    MeasuredRun,
    PairedBlock,
    PairedContrast,
    PairedEffectSummary,
    PairedSession,
    extract_paired_blocks,
    summarize_deltas,
    summarize_paired_effects,
)
import mosaic_pairs


def combined(fixture: Fixture) -> Recording:
    fixture.write()
    return check_recording(
        "test", 1, fixture.hz, SERIAL, fixture.folder,
        fixture.sampler, fixture.frozen,
        processes=ProcessArchive(DEVICE, fixture.folder),
    )


def edit_telemetry_summary(row: bytes, mutate) -> bytes:
    head, sep, payload = row.decode().partition(": ")
    summary = parse_fields(payload)
    mutate(summary)
    return (head + sep + json.dumps(summary) + "\n").encode()


def edit_telemetry_frame(row: bytes, mutate) -> bytes:
    head, sep, payload = row.decode().partition(": ")
    frame = parse_fields(payload)
    mutate(frame)
    return (head + sep + json.dumps(frame) + "\n").encode()


def effect(slot: dict) -> int:
    sign = 1 if slot["process"] == "warm" else -1
    return sign * (slot["block"] - 2) + slot["round"] + slot["hz"] // 60 - 2


def _set_equal_deadline(frame: dict) -> None:
    frame["durationNs"] = frame["deadlineNs"]


def _set_long_duration(frame: dict) -> None:
    frame["durationNs"] = 1_000_000


def _push_drain_frame(frame: dict) -> None:
    frame["vsyncNs"] += 30
    frame["intendedVsyncNs"] += 30


def _shift_end_by_four(summary: dict) -> None:
    summary["markersNs"]["end"] += 4


def _match_intended_to_vsync(frame: dict) -> None:
    frame["intendedVsyncNs"] = frame["vsyncNs"]


def customize_fixture(fixture: Fixture) -> None:
    """Apply deterministic synthetic marker, frame, and memory differences inside valid bounds."""
    slot_index = -1
    for i, raw in enumerate(fixture.rows):
        if b"ParchmentCheck: begin-" in raw:
            slot_index += 1
            continue
        if b" I MosaicTelemetry: " not in raw:
            continue
        slot = fixture.slots[slot_index]
        _, _, body = raw.decode().partition(": ")
        data = parse_fields(body)
        if "sequence" in data:
            seq = data["sequence"]
            if seq == 2:
                # durationNs == deadlineNs is NOT a deadline miss.
                fixture.rows[i] = edit_telemetry_frame(raw, _set_equal_deadline)
            elif seq == 3:
                fixture.rows[i] = edit_telemetry_frame(raw, _set_long_duration)
            elif seq == 5:
                # Push drain frame out to +85 ns so shifted end markers stay strictly before drain.
                fixture.rows[i] = edit_telemetry_frame(raw, _push_drain_frame)
        elif "markersNs" in data:
            delta_end = {"View": 0, "AndroidView": -4, "items": 7 + effect(slot), "groups": 7}[slot["renderer"]]
            delta_restore = {"View": 0, "AndroidView": 1, "items": 3, "groups": 2}[slot["renderer"]]

            def update_summary(summary, slot=slot, delta_end=delta_end, delta_restore=delta_restore):
                markers = summary["markersNs"]
                if slot["phase"] == "primer":
                    markers["end"] -= 4
                else:
                    markers["restore"] += delta_restore
                    markers["end"] += slot["block"] + delta_end + 8
                if slot["renderer"] == "items":
                    summary.update(artBytesAfter=None, artBytesDelta=None)
                elif slot["renderer"] == "groups":
                    summary.update(artBytesAfter=10, artBytesDelta=0, pssAfterDrainKiB=None)

            fixture.rows[i] = edit_telemetry_summary(raw, update_summary)
    fixture.update()


class MosaicPairsTest(unittest.TestCase):
    def sample(self, hz: str = "60") -> Fixture:
        return Fixture(Path(self.enterContext(tempfile.TemporaryDirectory())), hz)

    def test_extracts_all_contrasts_both_spans_all_five_markers_memory_and_frame_denominators(self):
        fixture = self.sample("both")
        customize_fixture(fixture)
        recording = combined(fixture)
        self.assertTrue(is_verified_recording(recording))
        self.assertIsNotNone(recording.validated_runs)
        self.assertEqual(96, len(recording.validated_runs))

        paired = extract_paired_blocks(recording)
        self.assertIsInstance(paired, PairedSession)
        self.assertEqual(("test", 1, "both", recording.device),
                         (paired.session, paired.squares, paired.hz, paired.device))
        self.assertEqual(32, paired.primer_count)
        self.assertEqual(64, paired.measured_count)
        self.assertEqual(16, len(paired.blocks))

        primer_ids = {slot["id"] for slot in fixture.slots if slot["phase"] == "primer"}
        measured_ids = []
        slots_by_id = {slot["id"]: slot for slot in fixture.slots}
        for block in paired.blocks:
            self.assertIsInstance(block, PairedBlock)
            self.assertEqual(("test", recording.device), (block.session, block.device))
            slot_meta = {
                "round": block.round, "hz": block.hz, "process": block.process, "block": block.block,
            }
            delta = effect(slot_meta)
            self.assertEqual(
                CONTRASTS,
                tuple((c.treatment, c.reference) for c in block.contrasts),
            )
            self.assertEqual(
                (delta, -4, 7 + delta),
                tuple(c.navigation_delta_ns for c in block.contrasts),
            )
            self.assertEqual(
                (1, 1, 3),
                tuple(c.restore_span_delta_ns for c in block.contrasts),
            )

            items_groups = block.contrast_for("items", "groups")
            android_view = block.contrast_for("AndroidView", "View")
            items_view = block.contrast_for("items", "View")
            self.assertIsNone(items_groups.art_bytes_delta_diff)
            self.assertIsNone(items_groups.pss_after_drain_kib_diff)
            self.assertEqual(0, android_view.art_bytes_delta_diff)
            self.assertEqual(0, android_view.pss_after_drain_kib_diff)
            self.assertIsNone(items_view.art_bytes_delta_diff)
            self.assertEqual(0, items_view.pss_after_drain_kib_diff)
            for contrast in block.contrasts:
                self.assertIsInstance(contrast, PairedContrast)
                self.assertEqual(0, contrast.deadline_miss_delta)
                self.assertEqual(
                    (3, 4, 3, 4),
                    (
                        contrast.treatment_deadline_misses,
                        contrast.treatment_frames_in_window,
                        contrast.reference_deadline_misses,
                        contrast.reference_frames_in_window,
                    ),
                )

            for run in block.runs:
                self.assertIsInstance(run, MeasuredRun)
                self.assertNotIn(run.run_id, primer_ids)
                measured_ids.append(run.run_id)
                slot = slots_by_id[run.run_id]
                self.assertEqual((slot["renderer"], slot["period"]), (run.renderer, run.period))
                self.assertEqual(run.navigation_ns, run.navigation_end_ns - run.navigation_start_ns)
                self.assertEqual(run.restore_span_ns, run.restore_ns - run.navigation_start_ns)
                self.assertLess(run.navigation_start_ns, run.jump_ns)
                self.assertLess(run.jump_ns, run.return_ns)
                self.assertLess(run.return_ns, run.restore_ns)
                self.assertLess(run.restore_ns, run.navigation_end_ns)
                self.assertEqual((3, 4, 1), (run.deadline_misses, run.frames_in_window, run.intended_before_start))

            self.assertIsNone(block.run_for("items").art_bytes_delta)
            self.assertEqual(128, block.run_for("items").pss_after_drain_kib)
            self.assertEqual(0, block.run_for("groups").art_bytes_delta)
            self.assertIsNone(block.run_for("groups").pss_after_drain_kib)
            self.assertEqual(48 + block.block, block.run_for("View").navigation_ns)
            self.assertEqual(30, block.run_for("View").restore_span_ns)
            self.assertEqual(33, block.run_for("items").restore_span_ns)
        self.assertCountEqual(measured_ids, [s["id"] for s in fixture.slots if s["phase"] == "measure"])

    def test_single_rate_recordings_extract_exact_blocks_and_immutability(self):
        for hz in ("60", "120"):
            with self.subTest(hz=hz):
                fixture = self.sample(hz)
                recording = combined(fixture)
                paired = extract_paired_blocks(recording)
                self.assertEqual((16, 32, 8), (paired.primer_count, paired.measured_count, len(paired.blocks)))
                self.assertEqual({int(hz)}, {block.hz for block in paired.blocks})
                for record in (
                    paired,
                    paired.blocks[0],
                    paired.blocks[0].runs[0],
                    paired.blocks[0].contrasts[0],
                    recording.validated_runs[0],
                ):
                    for item in fields(record):
                        with self.assertRaises(FrozenInstanceError):
                            setattr(record, item.name, None)

    def test_invariance_to_all_within_block_presentation_orders_after_assignment(self):
        fixture = self.sample("60")
        customize_fixture(fixture)
        recording = combined(fixture)
        original = extract_paired_blocks(recording)
        runs = list(recording.validated_runs)
        cold_first = next(i for i, run in enumerate(runs) if run.process == "cold")
        warm_first = next(i for i, run in enumerate(runs) if run.process == "warm" and run.phase == "measure")
        for order in permutations(range(4)):
            reordered = runs.copy()
            for first, step in ((cold_first, 1), (warm_first, 2)):
                for i, j in enumerate(order):
                    reordered[first + i * step] = runs[first + j * step]
            candidate = replace(recording, validated_runs=tuple(reordered))
            self.assertEqual(original, extract_paired_blocks(candidate))

    def test_rejects_unvalidated_recordings_non_recordings_and_forged_records(self):
        fixture = self.sample("60")
        unvalidated = fixture.check()
        self.assertIsNone(unvalidated.validated_runs)
        self.assertFalse(is_verified_recording(unvalidated))
        with self.assertRaisesRegex(ValueError, "verification"):
            extract_paired_blocks(unvalidated)

        validated = combined(fixture)
        forged = Recording(
            extract=validated.extract,
            spans=validated.spans,
            activity_lines=validated.activity_lines,
            gap_count=validated.gap_count,
            validated_runs=validated.validated_runs,
            session=validated.session,
            squares=validated.squares,
            hz=validated.hz,
            device=validated.device,
        )
        self.assertFalse(is_verified_recording(forged))
        with self.assertRaisesRegex(ValueError, "verification"):
            extract_paired_blocks(forged)

        for non_recording in (None, (), [], {}, ("test-00001", "after", [])):
            with self.subTest(value=non_recording), self.assertRaisesRegex(ValueError, "Recording"):
                extract_paired_blocks(non_recording)

    def test_rejects_detached_mutations_without_changing_verified_recording(self):
        fixture = self.sample("60")
        recording = combined(fixture)
        original = extract_paired_blocks(recording)
        runs = list(recording.validated_runs)
        target = next(i for i, run in enumerate(runs) if run.phase == "measure" and run.renderer == "items")

        # Mutate telemetry end marker on a detached copy of ValidatedRun.
        edited_run = replace(
            runs[target],
            telemetry=replace(runs[target].telemetry, navigation_end_ns=runs[target].telemetry.navigation_end_ns + 4),
        )
        mutated_runs = tuple(runs[:target] + [edited_run] + runs[target + 1:])
        with self.assertRaisesRegex(ValueError, "UTC recording"):
            extract_paired_blocks(replace(recording, validated_runs=mutated_runs))

        # Mutate deadline miss count on a detached copy.
        edited_misses = replace(runs[target], deadline_misses=runs[target].deadline_misses + 1)
        with self.assertRaisesRegex(ValueError, "UTC recording"):
            extract_paired_blocks(replace(recording, validated_runs=tuple(runs[:target] + [edited_misses] + runs[target + 1:])))

        # Mutate extract bytes AND activity_lines AND validated_runs together -> verification seal rejects it.
        edited_extract = recording.extract.replace(b'"artBytesDelta": 17', b'"artBytesDelta": 18', 1)
        self.assertNotEqual(recording.extract, edited_extract)
        with self.assertRaisesRegex(ValueError, "verification"):
            extract_paired_blocks(replace(recording, extract=edited_extract))

        # Strip UTC +0000 from activity_lines -> rejected.
        stripped_lines = tuple(line.replace(" +0000 ", " ", 1) for line in recording.activity_lines)
        with self.assertRaisesRegex(ValueError, "extract|UTC"):
            extract_paired_blocks(replace(recording, activity_lines=stripped_lines))

        # Coordinated device spoofing across both Recording and every ValidatedRun -> rejected by seal.
        spoofed_device = replace(recording.device, serial="SPOOFED")
        spoofed_runs = tuple(replace(run, device=spoofed_device) for run in runs)
        spoofed = replace(recording, device=spoofed_device, validated_runs=spoofed_runs)
        self.assertFalse(is_verified_recording(spoofed))
        with self.assertRaisesRegex(ValueError, "verification"):
            extract_paired_blocks(spoofed)

        # Stripping UTC +0000 in raw.log fails recording verification before pairing.
        fixture.rows = [row.replace(b" +0000 ", b" ", 1) for row in fixture.rows]
        fixture.update()
        with self.assertRaisesRegex(ValueError, "UTC"):
            combined(fixture)

        # Original verified recording remains completely unchanged.
        self.assertEqual(original, extract_paired_blocks(recording))

    def test_rejects_missing_pairs_missing_primers_swapped_arms_mixed_devices_and_mixed_rates(self):
        fixture = self.sample("60")
        recording = combined(fixture)
        runs = list(recording.validated_runs)
        primer_index = next(i for i, r in enumerate(runs) if r.phase == "primer")
        cold_indices = [i for i, r in enumerate(runs) if r.process == "cold"]

        # Missing primer or missing measured arm.
        for index in (primer_index, cold_indices[0], len(runs) - 1):
            short = tuple(runs[:index] + runs[index + 1:])
            with self.subTest(missing=index), self.assertRaisesRegex(ValueError, "schedule"):
                extract_paired_blocks(replace(recording, validated_runs=short))

        # Primers stripped before extraction -> rejected.
        measured_only = tuple(r for r in runs if r.phase == "measure")
        with self.assertRaisesRegex(ValueError, "schedule"):
            extract_paired_blocks(replace(recording, validated_runs=measured_only))

        # Duplicate run replacing another run in same block.
        dup = runs.copy()
        dup[cold_indices[1]] = dup[cold_indices[0]]
        with self.assertRaisesRegex(ValueError, "duplicate"):
            extract_paired_blocks(replace(recording, validated_runs=tuple(dup)))

        # Swapped arms inside a block.
        i, j = cold_indices[:2]
        swapped = runs.copy()
        swapped[i] = replace(runs[i], renderer=runs[j].renderer)
        swapped[j] = replace(runs[j], renderer=runs[i].renderer)
        with self.assertRaisesRegex(ValueError, "scheduled slot"):
            extract_paired_blocks(replace(recording, validated_runs=tuple(swapped)))

        # Mixed device on one validated run.
        other_device = replace(recording.device, serial="OTHER_SERIAL")
        mixed_device = runs.copy()
        mixed_device[cold_indices[0]] = replace(runs[cold_indices[0]], device=other_device)
        with self.assertRaisesRegex(ValueError, "mixed devices"):
            extract_paired_blocks(replace(recording, validated_runs=tuple(mixed_device)))

        # Mixed refresh rate on one validated run.
        mixed_rate = runs.copy()
        mixed_rate[cold_indices[0]] = replace(runs[cold_indices[0]], hz=120)
        with self.assertRaisesRegex(ValueError, "refresh rate"):
            extract_paired_blocks(replace(recording, validated_runs=tuple(mixed_rate)))

    def test_counterexamples_moved_clock_or_drain_intervals_swapped_snapshots_and_bad_wait(self):
        # Ported from evidence_test.py: moved clock (+1.1 s) and drain (+0.8 s) on primer, warm, and last cold.
        fixture = self.sample("60")
        original = [row.decode() for row in fixture.rows]
        for phase, index in (("primer", 0), ("warm", 1), ("last cold", 47)):
            for delta, error in ((800_000_000, "telemetry drain"), (1_100_000_000, "shell markers")):
                with self.subTest(phase=phase, failure=error):
                    fixture.rows = [row.encode() for row in shift(original, index, delta)]
                    fixture.update()
                    with self.assertRaisesRegex(ValueError, fixture.slots[index]["id"] + ".*" + error):
                        combined(fixture)

        # Ported from evidence_test.py: same-PID primer/warm snapshots are not interchangeable.
        fixture = self.sample("60")
        first = fixture.folder / "test-00001.after"
        second = fixture.folder / "test-00002.after"
        a, b = first.read_bytes(), second.read_bytes()
        first.write_bytes(b)
        second.write_bytes(a)
        with self.assertRaisesRegex(ValueError, "elapsed observations|snapshots out of order"):
            combined(fixture)

        # Ported from evidence_test.py: last launch WaitTime failure rejects whole session.
        fixture = self.sample("60")
        fixture.starts[-1]["stdout"] = fixture.starts[-1]["stdout"].replace("WaitTime: 104", "WaitTime: 1100")
        fixture.update()
        with self.assertRaisesRegex(ValueError, "test-00048.*WaitTime"):
            combined(fixture)

    def test_telemetry_only_tail_moves_primary_delta_with_zero_restore_span_delta(self):
        # Ported from evidence_test.py: observer tail shifts full navigation without changing shared restore work.
        fixture = self.sample("both")
        for index, raw in enumerate(fixture.rows):
            if b'"markersNs"' in raw and b'"renderer": "items"' in raw:
                fixture.rows[index] = edit_telemetry_summary(raw, _shift_end_by_four)
        fixture.update()
        paired = extract_paired_blocks(combined(fixture))
        self.assertEqual(16, len(paired.blocks))
        self.assertEqual(
            ((4, 0),) * 16,
            tuple(
                (b.contrast_for("items", "groups").navigation_delta_ns,
                 b.contrast_for("items", "groups").restore_span_delta_ns)
                for b in paired.blocks
            ),
        )
        nav_summary = summarize_paired_effects(paired, contrast=("items", "groups"), margin=3)
        restore_summary = summarize_paired_effects(
            paired, contrast=("items", "groups"), margin=3, metric="restore_span_delta_ns"
        )
        self.assertEqual(("regression", 4.0, 0.0), (nav_summary.classification, nav_summary.median, nav_summary.iqr))
        self.assertEqual(("pass", 0.0, 0.0), (restore_summary.classification, restore_summary.median, restore_summary.iqr))

    def test_zero_in_window_early_intentions_can_still_hide_setup_overrun(self):
        # Ported from evidence_test.py: ordinary recording passes with intended_before_start == 0 while settled check rejects.
        fixture = self.sample("60")
        for index, raw in enumerate(fixture.rows):
            if b'"sequence": 1,' in raw:
                fixture.rows[index] = edit_telemetry_frame(raw, _match_intended_to_vsync)
        fixture.update()
        paired = extract_paired_blocks(combined(fixture))
        self.assertEqual([0] * 32, [run.intended_before_start for block in paired.blocks for run in block.runs])
        expected_rows = fixture.files["expected.jsonl"].decode().splitlines()
        run_lines = []
        for raw in fixture.rows:
            if b" I MosaicRun:" in raw and b'"begin"' in raw:
                run_lines.append([])
            elif b" I MosaicTrial:" in raw or b" I MosaicTelemetry:" in raw:
                run_lines[-1].append(raw.decode().partition(": ")[2])
        for body, expected in zip(run_lines, expected_rows, strict=True):
            start = parse_fields(body[-1])["markersNs"]["start"]
            with self.assertRaisesRegex(ValueError, "setup overran motion"):
                check_motion(body, launch(parse_fields(expected)), start)

    def test_paired_effect_summary_statistics_boundaries_and_no_hardcoded_margin(self):
        # Require explicit caller-supplied margin on both summary functions.
        self.assertIs(inspect.signature(summarize_deltas).parameters["margin"].default, inspect.Parameter.empty)
        self.assertIs(inspect.signature(summarize_paired_effects).parameters["margin"].default, inspect.Parameter.empty)

        # Deterministic median, q1, q3, IQR, min, max and explicit pass/regression/inconclusive rules.
        cases = (
            ((0, 0, 0, 0), 5, "pass", 0.0, 0.0, 0.0, 0.0),
            ((-10, -8, -6, -4), 0, "pass", -7.0, -8.5, -5.5, 3.0),
            ((0, 0, 0, 0), 0, "inconclusive", 0.0, 0.0, 0.0, 0.0),
            ((4, 4, 4, 4), 4, "inconclusive", 4.0, 4.0, 4.0, 0.0),
            ((4, 4, 4, 4), 3, "regression", 4.0, 4.0, 4.0, 0.0),
            ((4, 4, 4, 4), 5, "pass", 4.0, 4.0, 4.0, 0.0),
            ((-10, 0, 0, 10), 5, "pass", 0.0, -2.5, 2.5, 5.0),
            ((-10, -10, 10, 10), 5, "inconclusive", 0.0, -10.0, 10.0, 20.0),
            ((5, 10, 15, 20), 10, "inconclusive", 12.5, 8.75, 16.25, 7.5),
            ((12, 14, 16, 18), 10, "regression", 15.0, 13.5, 16.5, 3.0),
            ((10, 10, 15, 20), 10, "inconclusive", 12.5, 10.0, 16.25, 6.25),
            ((0, 5, 10, 10), 10, "inconclusive", 7.5, 3.75, 10.0, 6.25),
            ((0,), 5, "inconclusive", 0.0, 0.0, 0.0, 0.0),
        )
        for deltas, margin, expected_class, med, q1, q3, iqr in cases:
            with self.subTest(deltas=deltas, margin=margin):
                summary = summarize_deltas(deltas, margin=margin, treatment="items", reference="groups")
                self.assertIsInstance(summary, PairedEffectSummary)
                self.assertEqual(
                    (len(deltas), expected_class, med, q1, q3, iqr, min(deltas), max(deltas), margin),
                    (
                        summary.count,
                        summary.classification,
                        summary.median,
                        summary.q1,
                        summary.q3,
                        summary.iqr,
                        summary.minimum,
                        summary.maximum,
                        summary.margin,
                    ),
                )
                with self.assertRaises(FrozenInstanceError):
                    summary.classification = "pass"

        # Paired median can reverse the sign of difference of arm medians (ported from interval_test.py).
        treatment = (9, 19, 29, 99)
        reference = (10, 20, 30, 1)
        paired_deltas = tuple(t - r for t, r in zip(treatment, reference, strict=True))
        summary = summarize_deltas(paired_deltas, margin=0)
        self.assertEqual(-1.0, summary.median)
        self.assertEqual(9, median(treatment) - median(reference))

        # Invalid margins and inputs rejected.
        for bad_margin in (-1, -0.1, float("nan"), float("inf"), float("-inf"), True, False, "5", None):
            with self.subTest(bad_margin=bad_margin), self.assertRaises(ValueError):
                summarize_deltas((1, 2, 3), margin=bad_margin)
        with self.assertRaises(ValueError):
            summarize_deltas((), margin=5)
        for bad_deltas in ((1.5, 2), (True, 2), ("1", 2)):
            with self.subTest(bad_deltas=bad_deltas), self.assertRaises(ValueError):
                summarize_deltas(bad_deltas, margin=5)

    def test_stratum_filtering_and_mixed_device_block_rejection_in_summary(self):
        fixture = self.sample("both")
        customize_fixture(fixture)
        paired = extract_paired_blocks(combined(fixture))

        cold_60 = summarize_paired_effects(paired, contrast=("items", "groups"), margin=10, hz=60, process="cold")
        warm_120 = summarize_paired_effects(paired, contrast=("items", "groups"), margin=10, hz=120, process="warm")
        self.assertEqual(4, cold_60.count)
        self.assertEqual(4, warm_120.count)
        self.assertEqual("pass", cold_60.classification)
        self.assertEqual("pass", warm_120.classification)

        with self.assertRaisesRegex(ValueError, "contrast"):
            summarize_paired_effects(paired, contrast=("View", "items"), margin=10)
        with self.assertRaisesRegex(ValueError, "metric"):
            summarize_paired_effects(paired, contrast=("items", "groups"), margin=10, metric="unknown")
        with self.assertRaisesRegex(ValueError, "hz"):
            summarize_paired_effects(paired, contrast=("items", "groups"), margin=10, hz=90)
        with self.assertRaisesRegex(ValueError, "process"):
            summarize_paired_effects(paired, contrast=("items", "groups"), margin=10, process="hot")

        # Mixed devices across blocks passed directly to summarize_paired_effects are rejected.
        other_block = replace(paired.blocks[0], device=replace(paired.device, serial="OTHER"))
        with self.assertRaisesRegex(ValueError, "mixed devices"):
            summarize_paired_effects((paired.blocks[0], other_block), contrast=("items", "groups"), margin=10)

    def test_cli_verifies_recording_and_reports_paired_counts_without_hardware_decision(self):
        fixture = self.sample("60")
        fixture.write()
        command = [
            sys.executable, "-B", str(Path(mosaic_pairs.__file__)),
            "--session", "test", "--squares", "1", "--hz", "60",
            "--serial", SERIAL, "--sampler", str(fixture.sampler),
            "--frozen-sha256", fixture.frozen,
            "--processes", DEVICE, str(fixture.folder),
            str(fixture.folder),
        ]
        result = subprocess.run(command, capture_output=True, text=True, timeout=30)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        self.assertIn("8 paired blocks", result.stdout)
        self.assertIn("16 checked primers excluded", result.stdout)
        self.assertIn("No hardware decision", result.stdout)

        # Missing frame causes CLI exit 2 with no paired output.
        fixture.rows.pop(fixture.find("MosaicTelemetry:"))
        fixture.update()
        fixture.write()
        failed = subprocess.run(command, capture_output=True, text=True, timeout=30)
        self.assertEqual(2, failed.returncode)
        self.assertEqual("", failed.stdout)
        self.assertNotIn("Traceback", failed.stderr)

    def test_check_activities_collects_runs_only_after_trailing_and_process_count_checks(self):
        fixture = self.sample("60")
        fixture.write()
        unvalidated = fixture.check()
        plan = fixture.files["plan.jsonl"].decode().splitlines(True)
        expected = fixture.files["expected.jsonl"].decode().splitlines(True)
        starts = fixture.files["starts.jsonl"].decode().splitlines(True)
        clocks = fixture.files["clocks.jsonl"].decode().splitlines(True)
        processes = ProcessArchive(DEVICE, fixture.folder)

        runs = check_activities(
            "test", 1, "60", SERIAL, plan, expected, starts, unvalidated.activity_lines,
            processes=processes, clocks=(fixture.sampler, clocks),
            line_numbers=unvalidated.activity_numbers(), return_runs=True,
        )
        self.assertEqual(48, len(runs))
        self.assertTrue(all(isinstance(run, ValidatedRun) for run in runs))

        # Trailing clock line or extra process archive file aborts without returning runs.
        with self.assertRaisesRegex(ValueError, "unexpected sampler evidence"):
            check_activities(
                "test", 1, "60", SERIAL, plan, expected, starts, unvalidated.activity_lines,
                processes=processes, clocks=(fixture.sampler, [*clocks, clocks[-1]]),
                line_numbers=unvalidated.activity_numbers(), return_runs=True,
            )

        extra_stat = fixture.folder / "extra.stat"
        extra_stat.write_bytes((fixture.folder / "test-00001.stat").read_bytes())
        try:
            with self.assertRaisesRegex(ValueError, "unexpected process records"):
                check_activities(
                    "test", 1, "60", SERIAL, plan, expected, starts, unvalidated.activity_lines,
                    processes=processes, clocks=(fixture.sampler, clocks),
                    line_numbers=unvalidated.activity_numbers(), return_runs=True,
                )
        finally:
            extra_stat.unlink()

        # Without clocks, return_runs is rejected even when processes is supplied.
        with self.assertRaisesRegex(ValueError, "return_runs"):
            check_activities(
                "test", 1, "60", SERIAL, plan, expected, starts, unvalidated.activity_lines,
                processes=processes, return_runs=True,
            )


if __name__ == "__main__":
    unittest.main()
