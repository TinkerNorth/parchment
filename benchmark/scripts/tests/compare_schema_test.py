#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Schema-2 trial metrics, stage bounds, and benchmark_schema contract tests."""

import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import bench32  # noqa: E402
import benchmark_schema  # noqa: E402
import compare_baseline as gate  # noqa: E402
from tests.test_helpers import (  # noqa: E402
    build_phase14_dataset,
    candidate_trials,
    make_abba_trials,
    make_bench32_sample,
)


class TrialMetricsTest(unittest.TestCase):
    def test_read_android_skips_blank_lines_and_handles_none(self):
        self.assertIsNone(benchmark_schema.read_android(None))
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "rows.jsonl"
            path.write_text('\n  \n{"a": 1}\n\n{"b": 2}\n', encoding="utf-8")
            self.assertEqual(benchmark_schema.read_android(path), [{"a": 1}, {"b": 2}])

    def test_save_layer_count_must_be_zero_when_present(self):
        row = make_bench32_sample(dict(engine="views", scenario=bench32.COVER, arm="coverflow"), "trial")
        gate.trial_metrics(dict(row, saveLayerCount=0), 2)
        with self.assertRaisesRegex(ValueError, "saveLayerCount"):
            gate.trial_metrics(dict(row, saveLayerCount=1), 2)

    def test_compose_fling_steps_and_cover_center_agree_with_success(self):
        for scenario, arm in ((bench32.COVER, "coverflow"), (bench32.CAROUSEL, "phone")):
            step = dict(engine="compose-native", scenario=scenario, arm=arm)
            row = make_bench32_sample(step, "trial")
            gate.trial_metrics(row, 2)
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
                row = make_bench32_sample(dict(engine=engine, scenario=scenario, arm=arm), "trial")
                for value in (0, 1, 2):
                    gate.trial_metrics(dict(row, **{field: value}), 2)
                for value in (-1, 0.5, True, 3):
                    with self.subTest(engine=engine, field=field, value=value), self.assertRaises(ValueError):
                        gate.trial_metrics(dict(row, **{field: value}), 2)

    def test_schema_two_success_cannot_report_a_failure(self):
        for engine, arm in (("compose-native", "phone"), ("views", "phone-outline")):
            row = make_bench32_sample(dict(engine=engine, scenario=bench32.CAROUSEL, arm=arm), "trial")
            del row["validationDetail"]
            gate.trial_metrics(row, 2)
            for detail in ("", "ok"):
                gate.trial_metrics(dict(row, validationDetail=detail), 2)
            for detail in ("Carousel missed focal slot", None, False):
                with self.subTest(engine=engine, detail=detail), self.assertRaisesRegex(ValueError, "validationDetail"):
                    gate.trial_metrics(dict(row, validationDetail=detail), 2)

    def test_failed_detail_is_rejected_by_live_and_saved_schema_two_paths(self):
        rows = make_abba_trials(("phone", "phone"), engine="compose-native")
        candidate = candidate_trials(rows)
        row = candidate[0]
        step = {k: row[k] for k in ("engine", "scenario", "arm", "block", "orderIndex")}
        row.update(validationDetail="Carousel missed focal slot")
        with self.assertRaisesRegex(ValueError, "validationDetail"):
            bench32.validate(row, step, row["trialId"], {}, 120)
        with self.assertRaisesRegex(ValueError, "validationDetail"):
            list(gate.android(rows, candidate))

    def test_both_schemas_require_consistent_deadline_counts_and_total_durations(self):
        for rows in (build_phase14_dataset(blocks=5), make_abba_trials()):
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
        row = make_abba_trials()[0]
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
        row = dict(make_abba_trials()[0], totalMsP50=10, totalMsP95=10, totalMsMax=10)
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
        row = make_abba_trials(("deck", "deck"), scenario=bench32.DECK)[0]
        gate.trial_metrics(row, 2)
        row.update(dragFrameCount=150, dragTotalMsP50=5, dragTotalMsP95=5, dragTotalMsP99=9,
                   dragTotalMsMax=12, settleFrameCount=50, settleTotalMsP50=4, settleTotalMsP95=8,
                   settleTotalMsP99=10, settleTotalMsMax=10)
        gate.trial_metrics(row, 2)
        for change in (
            dict(dragTotalMsP50=3),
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

    def test_allocation_ratios_views_reflow_and_empty_gallery_stages(self):
        row = make_abba_trials(("deck", "deck"), scenario=bench32.DECK)[0]
        for key in ("allocatedBytesPerFrame", "allocatedBytesPerCycle"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                gate.trial_metrics(dict(row, **{key: row[key] + 1e-8}), 2)

        row = make_abba_trials(("masonry", "masonry"), scenario=bench32.GALLERY)[0]
        with self.assertRaisesRegex(ValueError, "singleFrameMaxMs"):
            gate.trial_metrics(dict(row, singleFrameMaxMs=6), 2)
        row.update(reflowFrameCount=1, reflowTotalMsP50=7, reflowTotalMsP95=7,
                   reflowTotalMsP99=7, reflowTotalMsMax=7, singleFrameMaxMs=7)
        gate.trial_metrics(row, 2)
        with self.assertRaisesRegex(ValueError, "singleFrameMaxMs"):
            gate.trial_metrics(dict(row, singleFrameMaxMs=6), 2)

        crow = make_abba_trials(("masonry", "masonry"), scenario=bench32.GALLERY, engine="compose-native")[0]
        crow.update(recompositionCount=3, scrollFrameCount=199, scrollTotalMsP50=5, scrollTotalMsP95=8,
                    scrollTotalMsP99=10, scrollTotalMsMax=12, reflowFrameCount=1, reflowTotalMsP50=7,
                    reflowTotalMsP95=7, reflowTotalMsP99=7, reflowTotalMsMax=7, appendFrameCount=0,
                    appendTotalMsP50=None, appendTotalMsP95=None, appendTotalMsP99=None, appendTotalMsMax=None)
        gate.trial_metrics(crow, 2)
        for change in (dict(scrollFrameCount=200), dict(reflowTotalMsMax=8), dict(appendTotalMsMax=0)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                gate.trial_metrics(dict(crow, **change), 2)
        del crow["appendTotalMsP50"]
        with self.assertRaisesRegex(ValueError, "appendTotalMsP50"):
            gate.trial_metrics(crow, 2)

    def test_compose_counters_views_tv_and_core_tracker_attachment(self):
        for mode in ("touch", "dpad"):
            for step in bench32.plan(mode, "compose-native", smoke=True):
                row = make_bench32_sample(step, "trial")
                gate.trial_metrics(row, 2)
                for key in ("entryCount", "recompositionCount"):
                    for bad in (False, -1, 0.5, None):
                        with self.subTest(arm=step["arm"], key=key, bad=bad), self.assertRaisesRegex(ValueError, key):
                            gate.trial_metrics(dict(row, **{key: bad}), 2)
                if row["scenario"] == bench32.TV:
                    count = 600 if row["arm"] == "shelves" else 6
                    with self.subTest(arm=row["arm"]), self.assertRaisesRegex(ValueError, "itemCount"):
                        gate.trial_metrics(dict(row, itemCount=count), 2)

        tv_row = make_bench32_sample(dict(engine="views", scenario=bench32.TV, arm="shelves"), "trial")
        gate.trial_metrics(tv_row, 2)
        gate.trial_metrics(dict(tv_row, itemCount=2), 2)
        for count in (False, 0, 3.5):
            with self.subTest(count=count), self.assertRaisesRegex(ValueError, "itemCount"):
                gate.trial_metrics(dict(tv_row, itemCount=count), 2)

        bare, tracked = make_abba_trials(("list", "list-tracked"), scenario=bench32.CORE, engine="compose-native")[:2]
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
        self.assertIsInstance(json.dumps(tv_row), str)


if __name__ == "__main__":
    unittest.main()
