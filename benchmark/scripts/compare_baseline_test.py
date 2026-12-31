#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Regression and input-integrity tests for the pre-overhaul comparison."""

from contextlib import redirect_stderr, redirect_stdout
from copy import deepcopy
import hashlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
BASELINE = HERE.parent / "results/baselines/pre_overhaul_baseline.json"
sys.path.insert(0, str(HERE))
import compare_baseline as gate  # noqa: E402
import bench32  # noqa: E402
from bench32_test import sample  # noqa: E402
from phase14_ab_test import build_complete_dataset  # noqa: E402


def abba(arms=("phone-outline", "phone-agsl"), *, engine="views", scenario=bench32.CAROUSEL):
    rows = []
    for block in range(5):
        for position, arm in enumerate((*arms, *reversed(arms))):
            row = sample(dict(engine=engine, scenario=scenario, arm=arm, block=block, orderIndex=position),
                         f"{scenario}-{arm}-{block}-{position}")
            row.update(environment="physical-hardware", deviceModel="phone", overrunCount=0, missedDeadlineFraction=0,
                       refreshRateHz=60 if row["inputMode"] == "dpad" else 120)
            for metric in ("totalMs", "gpuMs", "layoutMeasureMs"):
                row.update({metric + "P50": 5.0, metric + "P95": 8.0, metric + "P99": 10.0})
            rows.append(row)
    return rows


def candidate_trials(rows):
    """Give the second set of synthetic observations its own launch IDs."""
    return [dict(row, trialId=f"candidate.{i}") for i, row in enumerate(rows)]


def with_pss(row, pss):
    return dict(row, pssKb=pss, pssDeltaKb=pss - row["coldPssKb"])


class TrialMetricsTest(unittest.TestCase):
    def test_compose_fling_steps_and_cover_center_agree_with_success(self):
        for scenario, arm in ((bench32.COVER, "coverflow"), (bench32.CAROUSEL, "phone")):
            step = dict(engine="compose-native", scenario=scenario, arm=arm)
            row = sample(step, "trial")
            gate.trial_metrics(row, 2)  # Earlier rows can omit the extra driver fields.
            row["scrollFrames"] = row["dragFrames"]
            if scenario == bench32.COVER:
                row["centerErrorPx"] = 2
            gate.trial_metrics(row, 2)
            for value in (0, row["dragFrames"] - 1, float(row["dragFrames"]), True):
                with self.subTest(arm=arm, steps=value), self.assertRaisesRegex(ValueError, "scrollFrames"):
                    gate.trial_metrics(dict(row, scrollFrames=value), 2)
            if scenario == bench32.COVER:
                for error in (-1, 3, 0.5, True):
                    with self.subTest(error=error), self.assertRaisesRegex(ValueError, "centerErrorPx"):
                        bench32.validate(dict(row, centerErrorPx=error), step, "trial", {}, None)

    def test_measured_placement_errors_count_whole_pixels(self):
        cases = (
            (bench32.CAROUSEL, "phone-outline", "phone", "focalErrorPx"),
            (bench32.GALLERY, "masonry", "masonry", "anchorDriftPx"),
            (bench32.TV, "grid", "grid", "pivotErrorPx"),
        )
        for scenario, views, compose, field in cases:
            for engine, arm in (("views", views), ("compose-native", compose)):
                row = sample(dict(engine=engine, scenario=scenario, arm=arm), "trial")
                for value in (0, 1, 2):
                    gate.trial_metrics(dict(row, **{field: value}), 2)
                for value in (-1, 0.5, True, 3):
                    with self.subTest(engine=engine, field=field, value=value), self.assertRaises(ValueError):
                        gate.trial_metrics(dict(row, **{field: value}), 2)

    def test_schema_two_success_cannot_report_a_failure(self):
        for engine, arm in (("compose-native", "phone"), ("views", "phone-outline")):
            row = sample(dict(engine=engine, scenario=bench32.CAROUSEL, arm=arm), "trial")
            del row["validationDetail"]
            gate.trial_metrics(row, 2)
            for detail in ("", "ok"):
                gate.trial_metrics(dict(row, validationDetail=detail), 2)
            for detail in ("Carousel missed focal slot", None, False):
                with self.subTest(engine=engine, detail=detail), self.assertRaisesRegex(ValueError, "validationDetail"):
                    gate.trial_metrics(dict(row, validationDetail=detail), 2)

    def test_failed_detail_is_rejected_by_live_and_saved_schema_two_paths(self):
        rows = abba(("phone", "phone"), engine="compose-native")
        candidate = candidate_trials(rows)
        row = candidate[0]
        step = {k: row[k] for k in ("engine", "scenario", "arm", "block", "orderIndex")}
        row.update(validationDetail="Carousel missed focal slot")
        with self.assertRaisesRegex(ValueError, "validationDetail"):
            bench32.validate(row, step, row["trialId"], {}, 120)
        with self.assertRaisesRegex(ValueError, "validationDetail"):
            list(gate.android(rows, candidate))

    def test_both_schemas_require_consistent_deadline_counts_and_total_durations(self):
        for rows in (build_complete_dataset(blocks=5), abba()):
            first = rows[0]
            for key in ("missedDeadlineFraction", "firstDrawFrames", "totalMsMax"):
                incomplete = first.copy()
                del incomplete[key]
                with self.subTest(missing=key), self.assertRaisesRegex(ValueError, key):
                    gate.android_runs([incomplete, *rows[1:]])
            for change in (
                dict(overrunCount=first["frameCount"] + 1), dict(overrunCount=0.0),
                dict(missedDeadlineFraction=False), dict(missedDeadlineFraction=0.2),
                dict(missedDeadlineFraction=float("nan")), dict(totalMsMax=float("inf")),
                dict(totalMsMax=first["totalMsP99"] - 0.01), dict(totalMsMax=True),
                dict(firstDrawFrames=False), dict(firstDrawFrames=0.5), dict(firstDrawFrames=-1),
            ):
                with self.subTest(schema=first["schemaVersion"], change=change), self.assertRaises(ValueError):
                    gate.android_runs([dict(first, **change), *rows[1:]])
            all_late = dict(first, firstDrawFrames=1, overrunCount=first["frameCount"], missedDeadlineFraction=1)
            gate.android_runs([all_late, *rows[1:]])

    def test_only_equal_nearest_ranks_require_equal_total_durations(self):
        row = abba()[0]
        for phase in ("gpuMs", "drawMs", "layoutMeasureMs"):
            row[phase + "P99"] = row[phase + "P95"] = row[phase + "P50"]
        for frames, p50, p95, p99, maximum in (
            (1, 7, 7, 7, 7), (2, 3, 7, 7, 7), (19, 3, 7, 7, 7),
            (20, 3, 5, 7, 7), (99, 3, 5, 7, 7), (100, 3, 5, 7, 8),
        ):
            with self.subTest(frames=frames):
                trial = dict(row, frameCount=frames, allocatedBytesPerFrame=row["allocatedBytes"] / frames,
                             totalMsP50=p50, totalMsP95=p95, totalMsP99=p99, totalMsMax=maximum)
                gate.trial_metrics(trial, 2)
                for key in ("totalMsP50", "totalMsP95", "totalMsMax"):
                    if trial[key] == p99:
                        wrong = p99 + 1 if key == "totalMsMax" else p99 - 1
                        with self.assertRaisesRegex(ValueError, "totalMs"):
                            gate.trial_metrics(dict(trial, **{key: wrong}), 2)

    def test_phase_sample_counts_cannot_exceed_the_measured_window(self):
        row = dict(abba()[0], totalMsP50=10, totalMsP95=10, totalMsMax=10)
        for phase in ("gpuMs", "drawMs", "layoutMeasureMs"):
            row[phase + "P99"] = row[phase + "P95"] = row[phase + "P50"]
        for frames, suffix, offset in ((1, "P50", -1), (19, "P99", 1)):
            trial = dict(row, frameCount=frames, allocatedBytesPerFrame=row["allocatedBytes"] / frames)
            gate.trial_metrics(trial, 2)
            for phase in ("gpuMs", "drawMs", "layoutMeasureMs"):
                key = phase + suffix
                with self.subTest(key=key), self.assertRaisesRegex(ValueError, phase):
                    gate.trial_metrics(dict(trial, **{key: trial[key] + offset}), 2)

    def test_optional_stage_reports_are_complete_disjoint_and_within_the_frame_window(self):
        row = abba(("deck", "deck"), scenario=bench32.DECK)[0]
        gate.trial_metrics(row, 2)
        row.update(dragFrameCount=150, dragTotalMsP50=5, dragTotalMsP95=5, dragTotalMsP99=9,
                   dragTotalMsMax=12, settleFrameCount=50, settleTotalMsP50=4, settleTotalMsP95=8,
                   settleTotalMsP99=10, settleTotalMsMax=10)
        gate.trial_metrics(row, 2)
        for change in (
            # The stage medians together put at least 100 frames strictly below the global median.
            dict(dragTotalMsP50=3),
            # At least 8 drag and 3 settle samples would exceed P95, which permits only 10.
            dict(dragTotalMsP95=9, settleTotalMsP95=9),
            dict(dragFrameCount=151), dict(dragFrameCount=-1), dict(dragFrameCount=True),
            dict(dragTotalMsP50=0), dict(dragTotalMsP95=10), dict(dragTotalMsMax=13),
            dict(settleFrameCount=0), dict(settleFrameCount=1), dict(settleTotalMsMax=11),
            dict(settleTotalMsP99=None), dict(settleTotalMsMax=9),
        ):
            with self.subTest(change=change), self.assertRaises(ValueError):
                gate.trial_metrics(dict(row, **change), 2)
        for field in ("dragFrameCount", "settleTotalMsP50"):
            incomplete = row.copy()
            del incomplete[field]
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, field):
                gate.trial_metrics(incomplete, 2)

    def test_allocation_ratios_and_views_reflow_peak_match_the_measured_inputs(self):
        row = abba(("deck", "deck"), scenario=bench32.DECK)[0]
        for key in ("allocatedBytesPerFrame", "allocatedBytesPerCycle"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                gate.trial_metrics(dict(row, **{key: row[key] + 1e-8}), 2)
        row = abba(("masonry", "masonry"), scenario=bench32.GALLERY)[0]
        with self.assertRaisesRegex(ValueError, "singleFrameMaxMs"):
            gate.trial_metrics(dict(row, singleFrameMaxMs=6), 2)
        row.update(reflowFrameCount=1, reflowTotalMsP50=7, reflowTotalMsP95=7,
                   reflowTotalMsP99=7, reflowTotalMsMax=7, singleFrameMaxMs=7)
        gate.trial_metrics(row, 2)
        with self.assertRaisesRegex(ValueError, "singleFrameMaxMs"):
            gate.trial_metrics(dict(row, singleFrameMaxMs=6), 2)

    def test_empty_gallery_stages_require_explicit_null_durations(self):
        row = abba(("masonry", "masonry"), scenario=bench32.GALLERY, engine="compose-native")[0]
        row.update(recompositionCount=3, scrollFrameCount=199, scrollTotalMsP50=5, scrollTotalMsP95=8,
                   scrollTotalMsP99=10, scrollTotalMsMax=12, reflowFrameCount=1, reflowTotalMsP50=7,
                   reflowTotalMsP95=7, reflowTotalMsP99=7, reflowTotalMsMax=7, appendFrameCount=0,
                   appendTotalMsP50=None, appendTotalMsP95=None, appendTotalMsP99=None, appendTotalMsMax=None)
        gate.trial_metrics(row, 2)
        for change in (dict(scrollFrameCount=200), dict(reflowTotalMsMax=8), dict(appendTotalMsMax=0)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                gate.trial_metrics(dict(row, **change), 2)
        del row["appendTotalMsP50"]
        with self.assertRaisesRegex(ValueError, "appendTotalMsP50"):
            gate.trial_metrics(row, 2)

    def test_compose_counters_are_nonnegative_integers_and_tv_counts_outer_rows(self):
        for mode in ("touch", "dpad"):
            for step in bench32.plan(mode, "compose-native", smoke=True):
                row = sample(step, "trial")
                gate.trial_metrics(row, 2)
                for key in ("entryCount", "recompositionCount"):
                    for bad in (False, -1, 0.5, None):
                        with self.subTest(arm=step["arm"], key=key, bad=bad), self.assertRaisesRegex(ValueError, key):
                            gate.trial_metrics(dict(row, **{key: bad}), 2)
                if row["scenario"] == bench32.TV:
                    count = 600 if row["arm"] == "shelves" else 6
                    with self.subTest(arm=row["arm"]), self.assertRaisesRegex(ValueError, "itemCount"):
                        gate.trial_metrics(dict(row, itemCount=count), 2)

    def test_views_tv_allows_an_omitted_item_count_and_checks_a_reported_count(self):
        row = sample(dict(engine="views", scenario=bench32.TV, arm="shelves"), "trial")
        gate.trial_metrics(row, 2)
        gate.trial_metrics(dict(row, itemCount=2), 2)
        for count in (False, 0, 3.5):
            with self.subTest(count=count), self.assertRaisesRegex(ValueError, "itemCount"):
                gate.trial_metrics(dict(row, itemCount=count), 2)

    def test_core_activity_and_playback_match_tracker_attachment(self):
        bare, tracked = abba(("list", "list-tracked"), scenario=bench32.CORE, engine="compose-native")[:2]
        for index in (-1, 0, 9999):
            gate.trial_metrics(dict(tracked, playbackIndex=index, viewabilityEvents=1), 2)
        for index in (None, False, -2, 10000, 1.5):
            with self.subTest(index=index), self.assertRaisesRegex(ValueError, "playbackIndex"):
                gate.trial_metrics(dict(tracked, playbackIndex=index), 2)
        with self.assertRaisesRegex(ValueError, "playbackIndex"):
            gate.trial_metrics(dict(bare, playbackIndex=0), 2)
        for row, wrong_events in ((bare, 1), (tracked, 0)):
            with self.assertRaisesRegex(ValueError, "activity"):
                gate.trial_metrics(dict(row, viewabilityEvents=wrong_events), 2)
            for marker in (False, 1, None):
                with self.subTest(marker=marker), self.assertRaisesRegex(ValueError, "trackerWindowMeasured"):
                    gate.trial_metrics(dict(row, trackerWindowMeasured=marker), 2)
            del row["playbackIndex"]
            with self.assertRaisesRegex(ValueError, "playbackIndex"):
                gate.trial_metrics(row, 2)


class CompareBaselineTest(unittest.TestCase):
    def setUp(self):
        self.before = json.loads(BASELINE.read_text(encoding="utf-8"))
        self.after = deepcopy(self.before)
        self.native = self.after["compose_compiler_metrics"]["parchment_compose_native"]
        self.native["check_compose_metrics_exit_code"] = 0
        self.host = self.after["host_jvm_release_suite"]
        self.probes = self.after["pure_jvm_allocation_probes"]["benchmarks"]
        for probe in self.probes:
            if probe["name"] in gate.ZERO_MEDIAN_PROBES:
                probe.update(min_bytes_per_op=0, median_bytes_per_op=0, max_bytes_per_op=0)

    def compare(self, *android):
        return gate.compare(self.before, self.after, *android)

    def test_pinned_reference_replay_retains_compose_failure_and_uses_current_budgets(self):
        self.assertEqual(
            "5549802df9d3f966aa5e6d1c397d91177532537f9fa76bb3f0c3395ebf03706e",
            hashlib.sha256(BASELINE.read_bytes()).hexdigest(),
        )
        replay = gate.compare(self.before, self.before)
        self.assertEqual("FAIL", replay["status"])
        failures = {(r["subject"], r["metric"]) for r in replay["rows"] if r["status"] == "FAIL"}
        expected = {(name, metric) for name in gate.ZERO_MEDIAN_PROBES
                    for metric in ("median_bytes_per_op", "max_bytes_per_op")}
        expected.add(("parchment_compose_native", "check_compose_metrics_exit_code"))
        self.assertEqual(expected, failures)
        self.probes.reverse()
        report = self.compare()
        self.assertEqual("PASS", report["status"])
        self.assertEqual("NOT_CAPTURED", report["android"])
        self.assertIn("NOT_CAPTURED", gate.render_markdown(report))

    def test_comparison_discloses_dirty_checkout_and_missing_historical_git_status(self):
        self.after["capture_metadata"]["git_dirty"] = True
        report = self.compare()
        self.assertIsNone(report["baseline"]["git_dirty"])
        self.assertIs(report["candidate"]["git_dirty"], True)
        self.assertIn("dirty", gate.render_markdown(report))
        self.after["capture_metadata"]["git_dirty"] = False
        self.assertIn("clean", gate.render_markdown(self.compare()))
        for value in ("false", 0, None):
            self.after["capture_metadata"]["git_dirty"] = value
            with self.assertRaises(ValueError):
                self.compare()

    def test_gate_all_host_work_counters_in_both_tracks_even_one_outlier(self):
        warm = self.host["environments"]["host-jvm"]["warm"]
        for track in ("candidate", "recycler-control"):
            for metric in ("creates", "binds", "measures", "layouts", "invalidations"):
                with self.subTest(track=track, metric=metric):
                    values = warm["drag-reversal|variable-text|rtl|1.0"][track][metric]
                    values["max"] += 1
                    self.assertEqual("FAIL", self.compare()["status"])
                    values["max"] -= 1

    def test_host_allocated_bytes_and_time_are_diagnostics_with_quartiles(self):
        cold = self.host["environments"]["host-jvm"]["cold"]
        stats = cold["drag-reversal|fixed|ltr|1.0"]["candidate"]["allocatedBytes"]
        for key in ("min", "q1", "median", "q3", "max"):
            stats[key] *= 2
        stats["iqr"] *= 2
        report = self.compare()
        self.assertEqual("PASS", report["status"])
        row = next(r for r in report["rows"] if r["metric"] == "allocatedBytes" and r["delta"])
        self.assertEqual(100, row["percent"])
        self.assertFalse(row["iqr_overlap"])

    def test_invalid_or_unpaired_host_sample_is_rejected(self):
        rows = self.host["environments"]["host-jvm"]["warm"]
        entry = rows["variable-height-jump|fixed|ltr|1.0"]
        for fields, key, value in (
            (self.host["validation"], "valid", False),
            (self.host["validation"], "recordCount", 1),
            (self.host["hardwareSlots"]["host-jvm"], "status", "PENDING"),
            (self.host["hardwareSlots"]["physical-hardware-60hz"], "samples", 1),
            (entry["candidate"], "orderIndices", [False, True]),
            (self.host["environmentMetadata"]["host-jvm"], "sdkInts", [31]),
            (self.host["environmentMetadata"]["host-jvm"], "animationScales", [0]),
            (entry["candidate"], "settled", False),
            (entry["candidate"], "samples", 4),
            (entry["candidate"]["creates"], "median", True),
            (entry["candidate"]["allocatedBytes"], "count", 0),
            (entry, "recycler-control", None),
        ):
            with self.subTest(key=key):
                original = fields[key]
                fields[key] = value
                with self.assertRaises(ValueError):
                    self.compare()
                fields[key] = original
        del rows["drag-reversal|variable-text|rtl|1.0"]
        with self.assertRaises(ValueError):
            self.compare()

    def test_shorter_host_scroll_cannot_win_the_work_comparison(self):
        rows = self.host["environments"]["host-jvm"]["warm"]
        distance = rows["variable-height-jump|fixed|ltr|1.0"]["candidate"]["scrollDistancePx"]
        for field in ("min", "q1", "median", "q3", "max"):
            distance[field] = 0
        with self.assertRaisesRegex(ValueError, "scroll"):
            self.compare()

    def test_zero_alloc_probes_fail_any_positive_trial(self):
        self.probes[0]["max_bytes_per_op"] = 0.01
        self.assertEqual("FAIL", self.compare()["status"])

    def test_raw_allocation_peak_fails_against_summary_only_reference(self):
        self.probes[0].update(allocated_bytes_by_trial=[0, 360, 0, 0, 0], max_bytes_per_op=0.036)
        self.assertEqual("FAIL", self.compare()["status"])

    def test_raw_allocation_trials_must_be_complete_nonnegative_integer_counts(self):
        for counts in (None, "00000", [0] * 4, [0] * 6, [False, 0, 0, 0, 0],
                       [0.0, 0, 0, 0, 0], [0, 0, -1, 0, 0], [0, 0, 0, 0, 2**63]):
            self.probes[0]["allocated_bytes_by_trial"] = counts
            with self.subTest(counts=counts), self.assertRaisesRegex(ValueError, "allocated_bytes_by_trial"):
                self.compare()

    def test_each_allocation_summary_must_match_raw_trials(self):
        probe = self.probes[0]
        probe.update(allocated_bytes_by_trial=[3, 10, 1, 4, 2], min_bytes_per_op=0.0001,
                     median_bytes_per_op=0.0003, max_bytes_per_op=0.001)
        for key, value in (("min_bytes_per_op", 0), ("median_bytes_per_op", 0.0002),
                           ("max_bytes_per_op", 0.0009)):
            original = probe[key]
            probe[key] = value
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, key):
                self.compare()
            probe[key] = original

    def test_all_newly_zero_medians_fail_even_for_one_byte_per_trial(self):
        section = "pure_jvm_allocation_probes"
        reference = gate.probes(self.before[section])
        capture = json.loads(BASELINE.with_name("overhaul_host.json").read_text(encoding="utf-8"))
        measured = gate.probes(capture[section])
        optimized = {name for name, probe in measured.items()
                     if reference[name]["median_bytes_per_op"] > 0 and probe["median_bytes_per_op"] == 0}
        self.assertEqual(6, len(optimized))
        self.assertEqual(optimized, gate.ZERO_MEDIAN_PROBES)
        measured_rows = gate.allocations(self.before[section], capture[section])
        self.assertEqual(["PASS"] * 28, [r["status"] for r in measured_rows
                                         if r["metric"] != "median_ns_per_op"])
        for probe in self.probes:
            if probe["name"] in optimized:
                for key in ("min_bytes_per_op", "median_bytes_per_op", "max_bytes_per_op"):
                    probe[key] = 1 / probe["iters"]
        failures = [r for r in self.compare()["rows"] if r["status"] == "FAIL"]
        self.assertCountEqual(optimized, [r["subject"] for r in failures])
        for row in failures:
            self.assertEqual("median_bytes_per_op", row["metric"])
            self.assertEqual(0, row["ceiling"])
            self.assertLess(row["delta"], 0)

    def test_optimized_maxima_allow_isolated_vm_noise_but_keep_stricter_reference_limits(self):
        name = "compose_native.playback_focus_12items_same_window"
        probe = next(p for p in self.probes if p["name"] == name)
        for peak, expected in ((0.0896, "PASS"), (1, "PASS"), (1.0002, "WARN"),
                               (16, "WARN"), (16.0002, "FAIL")):
            with self.subTest(peak=peak):
                probe["max_bytes_per_op"] = peak
                self.assertEqual(expected, self.compare()["status"])
        reference = gate.probes(self.before["pure_jvm_allocation_probes"])[name]
        reference.update(min_bytes_per_op=0, median_bytes_per_op=0, max_bytes_per_op=0.0896)
        probe["max_bytes_per_op"] = 0.0898
        self.assertEqual("FAIL", self.compare()["status"])

    def test_matched_inventories_cannot_rename_an_optimized_probe(self):
        name = "compose_native.projected_bounds_12cards"
        for capture in (self.before, self.after):
            gate.probes(capture["pure_jvm_allocation_probes"])[name]["name"] = "replacement"
        with self.assertRaisesRegex(ValueError, "Missing allocation probes"):
            self.compare()

    def test_positive_alloc_baseline_warns_through_sixteen_bytes(self):
        probe = self.probes[-1]
        for value, expected in ((0, "PASS"), (24, "PASS"), (40, "WARN"), (40.01, "FAIL")):
            for key in ("min_bytes_per_op", "median_bytes_per_op", "max_bytes_per_op"):
                probe[key] = value
            self.assertEqual(expected, self.compare()["status"])

    def test_duplicate_or_missing_probe_and_invalid_measurements_are_rejected(self):
        for replacement in (self.probes[1:], self.probes + [self.probes[0]]):
            self.after["pure_jvm_allocation_probes"]["benchmarks"] = replacement
            with self.assertRaises(ValueError):
                self.compare()
        self.after["pure_jvm_allocation_probes"]["benchmarks"] = self.probes
        for field, value in (("trials", 1), ("iters", 0), ("median_bytes_per_op", float("nan")),
                             ("min_bytes_per_op", -1), ("max_bytes_per_op", float("inf"))):
            original = self.probes[0][field]
            self.probes[0][field] = value
            with self.assertRaises(ValueError):
                self.compare()
            self.probes[0][field] = original
        self.after["pure_jvm_allocation_probes"]["jvm_flags"] = []
        with self.assertRaises(ValueError):
            self.compare()

    def test_paired_comparison_requires_the_same_jvm_options_as_the_reference(self):
        section = "pure_jvm_allocation_probes"
        self.after[section]["jvm_flags"].append("-Xbatch")
        with self.assertRaisesRegex(ValueError, "JVM flags mismatch"):
            self.compare()
        # The unpaired CI budget check can run with synchronous compilation.
        rows = list(gate.allocations(self.before[section], self.after[section]))
        self.assertEqual(28, sum(row["status"] == "PASS" for row in rows))

    def test_probe_runtime_must_match_the_capture_metadata_when_recorded(self):
        self.after["pure_jvm_allocation_probes"]["java_version"] = "25.0.4.1"
        self.assertEqual("PASS", self.compare()["status"])
        self.after["pure_jvm_allocation_probes"]["java_version"] = "21"
        with self.assertRaisesRegex(ValueError, "JVM"):
            self.compare()

    def test_repository_ceilings_override_snapshot_budgets(self):
        adpf = self.after["module_footprints"]["adpf"]
        for key in ("archive_bytes", "dex_methods", "runtime_deps"):
            original = adpf[key]
            adpf["max_" + key] = 10000000
            adpf[key] = 9000000
            self.assertEqual("FAIL", self.compare()["status"])
            adpf[key] = original
        abi = next(iter(adpf["so_bytes_per_abi"]))
        adpf["so_bytes_per_abi"][abi] = 16385
        self.assertEqual("FAIL", self.compare()["status"])
        del adpf["so_bytes_per_abi"][abi]
        with self.assertRaises(ValueError):
            self.compare()

    def test_all_three_r8_targets_enforce_retained_library_dex(self):
        for row in self.after["r8_release_apks"].values():
            original = row["parchment_library_dex_bytes"]
            owner = row["by_module"]["library"]
            for growth, expected in ((1.02, "PASS"), (1.05, "WARN"), (1.051, "FAIL")):
                change = int(original * growth) - original
                row["parchment_library_dex_bytes"] += change
                row["parchment_namespace_dex_bytes"] += change
                owner["dex_bytes"] += change
                self.assertEqual(expected, self.compare()["status"])
                row["parchment_library_dex_bytes"] -= change
                row["parchment_namespace_dex_bytes"] -= change
                owner["dex_bytes"] -= change

    def test_missing_or_contradictory_r8_owners_and_incomplete_dex_are_rejected(self):
        for change in (
            lambda row: row["by_module"].pop("library"),
            lambda row: row["by_module"]["library"].update(is_parchment_library=False),
            lambda row: row["by_module"]["library"].update(dex_bytes=1),
            lambda row: row.update(parchment_library_dex_bytes=1),
            lambda row: row.update(parchment_library_defined_methods=1),
            lambda row: row.update(apk_defined_classes=1),
            lambda row: row.update(total_dex_bytes=9000000),
            lambda row: row["dex_files"].pop(),
        ):
            self.after["r8_release_apks"] = deepcopy(self.before["r8_release_apks"])
            change(self.after["r8_release_apks"]["sample_release"])
            with self.assertRaises(ValueError):
                self.compare()

    def test_new_compose_violations_and_junit_failures_fail(self):
        for key, value in (("public_api_classes_unstable", 1), ("public_api_classes_runtime", 1),
                           ("named_composables_restartable_non_skippable", ["Regressed"])):
            original = self.native[key]
            self.native[key] = value
            self.assertEqual("FAIL", self.compare()["status"])
            self.native[key] = original
        tests = self.after["junit_verification"]["benchmark_debug_unit_tests"]
        next(iter(tests.values()))["skipped"] = 1
        self.assertEqual("FAIL", self.compare()["status"])

    def test_missing_sections_or_rows_fail_closed(self):
        for key in ("module_footprints", "r8_release_apks", "compose_compiler_metrics",
                    "junit_verification", "capture_metadata", "pure_jvm_allocation_probes"):
            data = self.after.pop(key)
            with self.assertRaises(ValueError):
                self.compare()
            self.after[key] = data
        for key in ("module_footprints", "r8_release_apks", "compose_compiler_metrics",
                    "junit_verification"):
            name, value = self.after[key].popitem()
            with self.assertRaises(ValueError):
                self.compare()
            self.after[key][name] = value

    def test_schema_or_host_mismatch_rejected(self):
        for version in (2, True, None):
            self.after["schema_version"] = version
            with self.assertRaises(ValueError):
                self.compare()
        self.after["schema_version"] = 1
        for key in ("host_os", "java_version"):
            meta = self.after["capture_metadata"]
            original = meta[key]
            meta[key] = "changed"
            with self.assertRaises(ValueError):
                self.compare()
            meta[key] = original

    def test_phase14_archive_without_layout_p99_is_one_valid_capture(self):
        data = HERE.parent / "results/phase-14-ab/pixel8-120hz-phase14-ab.jsonl"
        rows = gate.read_android(data)
        runs, _ = gate.android_runs(rows)
        self.assertEqual(len(rows), sum(map(len, runs.values())))
        with self.assertRaisesRegex(ValueError, "trial ID"):
            self.compare(rows, rows)
        rows[0]["holdResidualPredictionPx"] = 5
        with self.assertRaisesRegex(ValueError, "holdResidualPredictionPx"):
            gate.android_runs(rows)

    def test_phase14_layout_p99_is_optional_only_when_the_paired_trials_agree(self):
        before = build_complete_dataset(blocks=5)
        after = candidate_trials(before)
        key = "layoutMeasureMsP99"
        self.assertNotIn(key, {row["metric"] for row in gate.android(before, after)})

        for row in after:
            row[key] = 2.0
        with self.assertRaisesRegex(ValueError, "Unmatched Android metrics"):
            self.compare(before, after)
        for row in before:
            row[key] = 1.0
        report = self.compare(before, after)
        expected = {f"phase14/{r['scenario']}/{r['arm']}" for r in before}
        failures = {r["subject"] for r in report["rows"] if r["metric"] == key and r["status"] == "FAIL"}
        self.assertEqual(expected, failures)

        for capture in (before, after):
            with self.subTest(trial=capture[-1]["trialId"]):
                value = capture[-1].pop(key)
                with self.assertRaisesRegex(ValueError, "Unmatched Android metrics"):
                    self.compare(before, after)
                capture[-1][key] = value

    def test_matching_legacy_and_current_captures_must_have_disjoint_ids(self):
        for before in (build_complete_dataset(blocks=5), abba()):
            with self.subTest(schema=before[0]["schemaVersion"]):
                after = candidate_trials(before)
                self.assertEqual("PASS", self.compare(before, after)["status"])
                after[-1]["trialId"] = before[1]["trialId"]
                with self.assertRaisesRegex(ValueError, "trial ID"):
                    self.compare(before, after)
                after[-1]["trialId"] = after[1]["trialId"]
                with self.assertRaisesRegex(ValueError, "trial ID"):
                    gate.android_runs(after)

    def test_copied_rows_cannot_hide_failures_in_a_same_apk_control(self):
        folder = HERE.parent / "results/paired-carousel/draw-change"
        before = gate.read_android(folder / "pairafter-tv.jsonl")
        after = gate.read_android(folder / "pairafter-tv-reverse.jsonl")
        failures = [r["metric"] for r in gate.android(before, after) if r["status"] == "FAIL"]
        self.assertIn("overrunRatePct", failures)
        with self.subTest("counts"), self.assertRaisesRegex(ValueError, "missedDeadlineFraction"):
            list(gate.android(before, [dict(r, overrunCount=0) for r in after]))
        for i in (14, 18, 19):
            after[i] = before[i]
        with self.subTest("rows"), self.assertRaisesRegex(ValueError, "trial ID"):
            list(gate.android(before, after))

    def test_single_pass_inputs_cannot_bypass_the_shared_trial_check(self):
        for rows in (build_complete_dataset(blocks=5), abba()):
            with self.subTest(schema=rows[0]["schemaVersion"]), self.assertRaisesRegex(ValueError, "trial ID"):
                list(gate.android(iter(rows), iter(rows)))

    def test_android_frame_thresholds_pss_and_paired_block_statistics(self):
        before = abba()
        after = candidate_trials(before)
        for key, cases in (
            ("totalMsP99", [(10.3, "PASS"), (10.7, "WARN"), (10.71, "FAIL")]),
            ("gpuMsP50", [(5.15, "PASS"), (5.35, "WARN"), (5.36, "FAIL")]),
            ("layoutMeasureMsP95", [(8.24, "PASS"), (8.56, "WARN"), (8.57, "FAIL")]),
            ("pssKb", [(102000, "PASS"), (105000, "WARN"), (105001, "FAIL")]),
            ("overrunCount", [(2, "PASS"), (3, "FAIL")]),
        ):
            for value, expected in cases:
                with self.subTest(key=key, value=value):
                    for row in after:
                        if row["arm"] == "phone-outline":
                            row[key] = value
                            if key == "pssKb":
                                row["pssDeltaKb"] = value - row["coldPssKb"]
                            if key == "overrunCount":
                                row["missedDeadlineFraction"] = value / row["frameCount"]
                    report = self.compare(before, after)
                    self.assertEqual(expected, report["status"])
                    result = next(r for r in report["rows"] if r["metric"] == key and r["delta"])
                    self.assertAlmostEqual(value - before[0][key], result["block_mean_delta"])
                    self.assertEqual(1, result["cliffs_delta"])
            after = candidate_trials(before)

    def test_decimal_frame_boundary_is_inclusive(self):
        before = [dict(r, totalMsP99=9.0) for r in abba()]
        after = [dict(r, totalMsP99=9.63) for r in candidate_trials(before)]
        report = self.compare(before, after)
        self.assertEqual("WARN", report["status"])
        self.assertIn("Cliff", gate.render_markdown(report))

    def test_decimal_frame_boundaries_survive_averaging_and_even_block_medians(self):
        def capture(values, blocks):
            # For five blocks each arm sees both samples in every block.
            # For six blocks the median itself must average the two values.
            steps = bench32.plan("touch", "views", [bench32.CAROUSEL], blocks)
            rows = []
            for i, step in enumerate(steps):
                index = step["orderIndex"] // 2 if blocks == 5 else step["block"] // 3
                rows.append(dict(sample(step, str(i)), totalMsP50=1, totalMsP95=values[index]))
            return rows

        for blocks in (5, 6):
            for before, after, expected in (
                ((8.35, 8.37), (8.6107, 8.6109), "PASS"),       # Exactly +3%.
                ((8.35, 8.37), (8.6107, 8.610901), "WARN"),
                ((3.58, 3.60), (3.8412, 3.8414), "WARN"),       # Exactly +7%.
                ((3.58, 3.60), (3.8412, 3.841401), "FAIL"),
            ):
                with self.subTest(blocks=blocks, after=after):
                    report = self.compare(capture(before, blocks), candidate_trials(capture(after, blocks)))
                    self.assertEqual(expected, report["status"])
                    json.dumps(report, allow_nan=False)

    def test_fixed_drag_travel_must_match_even_when_both_distances_are_plausible(self):
        for scenario, arms in ((bench32.CORE, ("list", "list-tracked")),
                               (bench32.GALLERY, ("masonry", "masonry"))):
            rows = abba(arms, engine="compose-native", scenario=scenario)
            other = candidate_trials(rows)
            other[1]["scrollDistancePx"] -= 1
            with self.subTest(scenario=scenario), self.assertRaisesRegex(ValueError, "Unmatched scrollDistancePx"):
                self.compare(rows, other)

    def test_fling_travel_must_exceed_drag_but_can_vary_between_runs(self):
        for scenario, arms in ((bench32.CAROUSEL, ("phone-outline", "phone-agsl")),
                               (bench32.COVER, ("coverflow", "coverflow"))):
            rows = abba(arms, scenario=scenario)
            after = [dict(r, scrollDistancePx=r["scrollDistancePx"] + 12) for r in candidate_trials(rows)]
            report = self.compare(rows, after)
            travel = [r for r in report["rows"] if r["section"] == "android" and r["metric"] == "scrollDistancePx"]
            self.assertEqual([("INFO", 12)] * len(set(arms)), [(r["status"], r["delta"]) for r in travel])
            after[0]["scrollDistancePx"] = rows[0]["dragFrames"] * 47
            with self.subTest(scenario=scenario), self.assertRaisesRegex(ValueError, "scrollDistancePx"):
                self.compare(rows, after)

    def test_complete_blocks_require_the_same_hardware_across_arms(self):
        rows = abba()
        for row in rows:
            if row["arm"] == "phone-agsl":
                row["refreshRateHz"] = 60
        with self.assertRaises(ValueError):
            gate.android_runs(rows)

    def test_four_equal_arms_cannot_become_a_pair_by_switching_rows_mid_block(self):
        rows = abba(("phone-agsl", "phone-agsl"))
        rows[0]["arm"] = "phone-outline"
        with self.assertRaises(ValueError):
            gate.android_runs(rows)

    def test_android_memory_absolute_tolerance_and_rare_tv_peak(self):
        before = [with_pss(r, 10000) for r in abba()]
        after = [with_pss(r, 11024) for r in candidate_trials(before)]
        self.assertEqual("PASS", self.compare(before, after)["status"])
        before = [dict(r, lowRamTv=True, inputMode="dpad", refreshRateHz=60)
                  for r in abba(("tv-outline", "tv-agsl"))]
        after = candidate_trials(before)
        after[0] = with_pss(after[0], 122881)
        self.assertEqual("FAIL", self.compare(before, after)["status"])

    def test_final_pss_gate_is_independent_of_cold_start_and_growth(self):
        before = abba(("list", "list-tracked"), engine="compose-native", scenario=bench32.CORE)
        for cold, final, expected in ((83000, 100000, "PASS"), (97000, 107000, "FAIL")):
            # A 7,000 KiB shift can appear in growth alone or in both endpoint readings.
            after = [dict(r, coldPssKb=cold, pssKb=final, pssDeltaKb=final - cold)
                     for r in candidate_trials(before)]
            with self.subTest(cold=cold, final=final):
                rows = list(gate.android(before, after))
                for key in ("coldPssKb", "pssDeltaKb", "pssKb"):
                    status = expected if key == "pssKb" else "INFO"
                    self.assertEqual([status] * 2, [r["status"] for r in rows if r["metric"] == key])

    def test_single_arm_noise_and_low_ram_tv_ceiling(self):
        before = abba(("tv", "tv"), engine="compose-native")
        for row in before:
            row.update(lowRamTv=True, inputMode="dpad", refreshRateHz=60,
                       totalMsP50=1.0, pssKb=122880, pssDeltaKb=32880)
        for value, expected in ((1.15, "PASS"), (1.25, "WARN"), (1.26, "FAIL")):
            after = [dict(r, totalMsP50=value) for r in candidate_trials(before)]
            self.assertEqual(expected, self.compare(before, after)["status"])
        after = [with_pss(r, 122881) for r in candidate_trials(before)]
        self.assertEqual("FAIL", self.compare(before, after)["status"])

    def test_one_overrun_greater_than_one_percentage_point_fails(self):
        before = [dict(r, frameCount=50, totalMsMax=r["totalMsP99"], allocatedBytesPerFrame=160) for r in abba()]
        after = candidate_trials(before)
        after[0].update(overrunCount=1, missedDeadlineFraction=1 / 50)
        self.assertEqual("FAIL", self.compare(before, after)["status"])

    def test_deck_worst_deadline_count_and_rate_can_come_from_different_launches(self):
        before = abba(("deck", "deck"), engine="compose-native", scenario=bench32.DECK)
        after = candidate_trials(before)
        # The first pair adds 15 misses at exactly +1 point. The second adds 14
        # at more than +1 point. The highest absolute count is unchanged.
        for i, (frames, old, new) in enumerate(((1500, 20, 35), (1300, 15, 29), (1440, 48, 48))):
            for row, misses in ((before[i], old), (after[i], new)):
                row.update(frameCount=frames, allocatedBytesPerFrame=row["allocatedBytes"] / frames,
                           overrunCount=misses, missedDeadlineFraction=misses / frames)
        metrics = {r["metric"]: r for r in gate.android(before, reversed(after))}
        count = metrics["overrunCount"]
        rate = metrics["overrunRatePct"]
        self.assertEqual(("FAIL", 20, 35), (count["status"], count["baseline"], count["candidate"]))
        self.assertEqual("FAIL", rate["status"])
        self.assertAlmostEqual(100 * 15 / 1300, rate["baseline"])
        self.assertAlmostEqual(100 * 29 / 1300, rate["candidate"])

    def test_rejects_invented_or_crossed_arms_even_when_balanced(self):
        for rows in (
            abba(("phone-outline", "phone-outline")), abba(("phone-agsl", "phone-outline")),
            abba(("list", "grid-tracked"), engine="compose-native", scenario=bench32.CORE),
            abba(("list", "list-tracked"), scenario=bench32.CORE),
            abba(("list", "other"), engine="compose-native", scenario=bench32.CORE),
            abba(("masonry", "justified"), scenario=bench32.GALLERY),
        ):
            with self.subTest(arms=(rows[0]["arm"], rows[1]["arm"])), self.assertRaises(ValueError):
                gate.android_runs(rows)

    def test_rechecks_full_trial_contract_on_import_without_trusting_scenario_valid(self):
        for change in (
            dict(thermalStatusBefore="MODERATE"), dict(thermalStatusAfter="SEVERE"),
            dict(droppedFrames=1), dict(invalidFrameReports=1), dict(agslMaskActive=True),
            dict(allocatedBytesPerFrame=123), dict(pssDeltaKb=4), dict(totalMsP50=0),
            dict(drawMsP95=None), dict(artifactTrack="other"), dict(allocatedBytes=-1),
            dict(trialId=abba()[1]["trialId"]), dict(apkSha256="b" * 64),
            dict(targetSdk=36), dict(fingerprint="other"),
        ):
            with self.subTest(change=change), self.assertRaises(ValueError):
                rows = abba()
                rows[0].update(change)
                gate.android_runs(rows)
        for key in ("apkSha256", "trialId", "fingerprint", "viewportWidthPx", "densityDpi",
                    "targetSdk", "allocatedBytes", "thermalStatusBefore", "drawMsP99"):
            with self.subTest(missing=key), self.assertRaises(ValueError):
                rows = abba()
                for row in rows:
                    del row[key]
                gate.android_runs(rows)

    def test_different_apks_between_runs_are_allowed_but_target_sdk_changes_are_not(self):
        a = abba()
        b = [dict(row, apkSha256="c" * 64) for row in candidate_trials(a)]
        self.assertEqual("PASS", self.compare(a, b)["status"])
        with self.assertRaises(ValueError):
            self.compare(a, [dict(row, targetSdk=36) for row in b])

    def test_replay_rechecks_all_eight_tv_targets_and_rejects_a_120_hz_dpad_profile(self):
        rows = [sample(step, str(i)) for i, step in enumerate(bench32.plan("dpad", scenarios=[bench32.TV]))]
        self.assertEqual("PASS", self.compare(rows, candidate_trials(rows))["status"])
        for trial in rows[::20]:
            with self.subTest(engine=trial["engine"], arm=trial["arm"]), self.assertRaises(ValueError):
                trial["lastRepeatedIndex"] += 1
                gate.android_runs(rows)
            trial["lastRepeatedIndex"] -= 1
        with self.assertRaises(ValueError):
            gate.android_runs([dict(row, refreshRateHz=120) for row in rows])

    def test_tv_key_and_draw_diagnostics_cannot_replace_gpu_or_deadline_measurements(self):
        before = abba(("grid", "grid"), engine="compose-native", scenario=bench32.TV)
        after = [dict(r, keyEventToFocusSettleMsP95=40, drawMsP95=8) for r in candidate_trials(before)]
        metrics = {r["metric"]: r for r in gate.android(before, after)}
        for name in ("keyEventToFocusSettleMsP95", "drawMsP95"):
            self.assertEqual("INFO", metrics[name]["status"])
            self.assertGreater(metrics[name]["delta"], 0)
        for change in (dict(sdkInt=30), dict(gpuMsP50=None), dict(missedDeadlineFraction=None)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                gate.android_runs([dict(r, **change) for r in after])

    def test_tracker_overhead_is_median_of_paired_block_differences_per_layout(self):
        for layout in ("list", "grid", "pattern"):
            a = abba((layout, layout + "-tracked"), engine="compose-native", scenario=bench32.CORE)
            for extra, expected in ((0, "PASS"), (1, "FAIL")):
                b = candidate_trials(a)
                for row in b:
                    offset = row["block"]
                    cost = (1, 900, 2, 900, 2)[offset] + 40
                    if row["arm"].endswith("-tracked"):
                        cost += (40, 35, 128, 129, 130)[offset] + extra
                        cost += 4 if row["orderIndex"] == 1 else -4
                    row.update(allocatedBytes=cost * row["frameCount"], allocatedBytesPerFrame=cost)
                report = self.compare(a, b)
                self.assertEqual(expected, report["status"])
                result = next(r for r in report["rows"] if r["metric"] == "trackerOverheadBytesPerFrame")
                self.assertIn(layout, result["subject"])
                self.assertEqual(128 + extra, result["candidate"])
                self.assertEqual(128, result["ceiling"])
                self.assertEqual(2, sum(r["metric"] == "allocatedBytesPerFrame" for r in report["rows"]))

    def test_tracker_budget_averages_each_launch_rate_before_subtraction(self):
        before = abba(("pattern", "pattern-tracked"), engine="compose-native", scenario=bench32.CORE)
        # Pooling bytes and frames would fail the exact boundary and pass the
        # one-byte breach when the more expensive launch is the shorter one.
        for first, second, extra, expected in ((0, 256, 0, "PASS"), (256, 0, 1, "FAIL")):
            after = candidate_trials(before)
            for row in after:
                index = row["orderIndex"]
                frames = (562, 562, 564, 564)[index]
                size = frames * (10000 + (0, first, second, 0)[index])
                if index == 2:
                    size += extra
                row.update(frameCount=frames, allocatedBytes=size, allocatedBytesPerFrame=size / frames)
            with self.subTest(extra=extra):
                result = next(r for r in gate.android(before, after)
                              if r["metric"] == "trackerOverheadBytesPerFrame")
                self.assertEqual(expected, result["status"])
                self.assertAlmostEqual(128 + extra / (2 * 564), result["candidate"])

    def test_legacy_core_counts_are_disclosed_without_claiming_activity_during_measurement(self):
        before = abba(("list", "list-tracked"), engine="compose-native", scenario=bench32.CORE)
        after = candidate_trials(before)
        current = self.compare(before, after)
        self.assertEqual({"baseline": True, "candidate": True}, current.get("tracker_window_measured"))
        self.assertNotIn("lifetime", gate.render_markdown(current))
        for row in before:
            del row["trackerWindowMeasured"]
        with self.assertRaisesRegex(ValueError, "trackerWindowMeasured"):
            self.compare(before, after)
        for row in after:
            row["apkSha256"] = "b" * 64
        report = self.compare(iter(before), iter(after))
        self.assertEqual("PASS", report["status"])
        self.assertEqual({"baseline": False, "candidate": True}, report.get("tracker_window_measured"))
        self.assertIn("lifetime", gate.render_markdown(report))
        for index in (0, 1):
            mixed = deepcopy(after)
            del mixed[index]["trackerWindowMeasured"]
            with self.subTest(index=index), self.assertRaisesRegex(ValueError, "trackerWindowMeasured"):
                gate.android_runs(mixed)

    def test_exact_allocation_and_overrun_rate_boundaries_do_not_round_up_to_failures(self):
        # Floating subtraction would turn 256.16 - 128.16 into 128.00000000000003.
        rows = abba(("list", "list-tracked"), engine="compose-native", scenario=bench32.CORE)
        for row in rows:
            size = 12816 + (12800 if row["trackersAttached"] else 0)
            row.update(frameCount=100, allocatedBytes=size, allocatedBytesPerFrame=size / 100)
        self.assertEqual("PASS", self.compare(rows, candidate_trials(rows))["status"])
        a = [dict(row, frameCount=150, overrunCount=1, missedDeadlineFraction=1 / 150,
                  allocatedBytesPerFrame=8000 / 150) for row in abba()]
        b = [dict(row, frameCount=120, overrunCount=2, missedDeadlineFraction=2 / 120,
                  allocatedBytesPerFrame=8000 / 120) for row in candidate_trials(a)]
        self.assertEqual("PASS", self.compare(a, b)["status"])
        json.dumps(self.compare(a, b), allow_nan=False)

    def test_android_incomplete_duplicate_invalid_or_mismatched_pair_rejected(self):
        rows = abba()
        after = candidate_trials(rows)
        for other in (None, [], after[1:], after[:-4], after + [after[0]]):
            with self.assertRaises(ValueError):
                self.compare(rows, other)
        for key, value in (("environment", "emulator"), ("environment", "host-jvm"),
                           ("deviceModel", "different"), ("inputMode", "dpad"),
                           ("sdkInt", 31), ("refreshRateHz", 60), ("animationScale", 0),
                           ("scenarioValid", False), ("frameCount", 0), ("warmup", True),
                           ("layoutMeasureMsP99", None), ("block", 5), ("orderIndex", 3)):
            with self.subTest(field=key):
                other = candidate_trials(rows)
                other[0][key] = value
                with self.assertRaises(ValueError):
                    self.compare(rows, other)

    def test_cli_forbids_overwriting_inputs_and_requires_paired_jsonl(self):
        with tempfile.TemporaryDirectory() as temp:
            candidate = Path(temp) / "candidate.json"
            android = Path(temp) / "observations.jsonl"
            candidate.write_text(json.dumps(self.after), encoding="utf-8")
            android.write_text("\n".join(map(json.dumps, abba())), encoding="utf-8")
            paths = [str(BASELINE), str(candidate)]
            with redirect_stderr(io.StringIO()), redirect_stdout(io.StringIO()):
                self.assertEqual(2, gate.main([*paths, "--markdown", str(candidate)]))
                paths.extend(["--baseline-android", str(android)])
                self.assertEqual(2, gate.main(paths))
                self.assertEqual(2, gate.main([*paths, "--candidate-android", str(android)]))
                other = Path(temp) / "candidate.jsonl"
                other.write_text(android.read_text(encoding="utf-8"), encoding="utf-8")
                args = [*paths, "--candidate-android", str(other)]
                self.assertEqual(2, gate.main(args))
                other.write_text("\n".join(map(json.dumps, candidate_trials(abba()))), encoding="utf-8")
                self.assertEqual(0, gate.main(args))

    def test_cli_writes_markdown_and_json_and_handles_bad_input(self):
        with tempfile.TemporaryDirectory() as temp:
            candidate = Path(temp) / "candidate.json"
            md = Path(temp) / "report.md"
            result = Path(temp) / "report.json"
            args = [str(BASELINE), str(candidate), "--json", str(result), "--markdown", str(md)]
            with redirect_stderr(io.StringIO()), redirect_stdout(io.StringIO()):
                candidate.write_text(json.dumps(self.after), encoding="utf-8")
                self.assertEqual(0, gate.main(args))
                self.assertIn("PASS", md.read_text(encoding="utf-8"))
                self.assertEqual("PASS", json.loads(result.read_text(encoding="utf-8"))["status"])
                candidate.write_text(json.dumps(self.before), encoding="utf-8")
                self.assertEqual(1, gate.main(args))
                for content in ('{"x":1,"x":2}', '[]', '{', '{"v":NaN}'):
                    candidate.write_text(content, encoding="utf-8")
                    self.assertEqual(2, gate.main(args))


if __name__ == "__main__":
    unittest.main()
