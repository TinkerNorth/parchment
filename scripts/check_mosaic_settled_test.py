# SPDX-License-Identifier: Apache-2.0
"""Controls for experimental settled navigation and preserved frame coverage."""

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_launches import bracket, launch as expected_launch, record
from check_mosaic_launches_test import launch, plan as original_plan
from check_mosaic_settled import check_settled
from check_mosaic_telemetry import check_telemetry
from check_mosaic_telemetry_test import run_rows


START_NS = 54_000_000


def plan(mode="telemetry"):
    return [s | {"navigation": "settled", "quietNs": 50_000_000} for s in original_plan(mode)]


def motion(renderer, times=(9, 10, 20, 39, 40, 50)):
    rows = run_rows(renderer, times)
    for frame in rows[4:-1]:
        frame["vsyncNs"] += START_NS - 10
        frame["intendedVsyncNs"] = frame["vsyncNs"]
        frame["durationNs"] = 1
    for stop in rows[-1]["markersNs"]:
        rows[-1]["markersNs"][stop] += START_NS - 10
    return rows


def capture(expected, rows=None):
    if rows is None and expected["mode"] == "telemetry":
        rows = motion(expected["renderer"])
    lines = launch({k: v for k, v in expected.items() if k != "quietNs"}, rows)
    header = lines[0].split("MosaicRun:")[0]
    meta = {key: expected[key] for key in ("runId", "renderer", "pid")}
    ready = dict(meta, committedNs=1_000_000, firstCallbackNs=2_000_000, firstStableNs=2_000_000,
                 lastStableNs=52_000_000, quietNs=50_000_000, readyMs=52, readyNs=52_100_000)
    release = dict(meta, deviceId=-1, downMs=53, upMs=53, downReceiptNs=53_500_000, releasedNs=53_900_000)
    start = dict(meta, startNs=START_NS)
    for index, (tag, row) in enumerate((("Ready", ready), ("Release", release), ("Start", start)), 1):
        lines.insert(index, f"{header}Mosaic{tag}: {json.dumps(row)}")
    return lines


def changed(lines, index, **delta):
    altered = lines.copy()
    head, text = lines[index].split(": ", 1)
    altered[index] = head + ": " + json.dumps(json.loads(text) | delta)
    return altered


class MosaicSettledTest(unittest.TestCase):
    def reject(self, expected, lines):
        with self.assertRaises(ValueError):
            check_settled(expected, iter(lines))

    def test_each_renderer_accepts_only_the_explicit_settled_protocol(self):
        for mode in ("pixels", "work", "telemetry"):
            for slot, legacy in zip(plan(mode), original_plan(mode), strict=True):
                lines = capture(slot)
                with self.subTest(renderer=slot["renderer"], mode=mode):
                    check_settled(slot, lines)
                    self.reject(slot, launch(legacy))
                    self.reject(legacy, lines)
                    self.reject(slot | {"quietNs": 50_000_000.0}, lines)
                    self.reject(slot | {"navigation": "other"}, lines)
                    self.reject(slot, changed(lines, 0, navigation="other"))
                    self.reject(slot, changed(lines, -1, navigation="other"))
                    with self.assertRaises(ValueError):
                        expected = expected_launch(legacy)
                        bracket(*record(enumerate(lines), expected), expected, "begin")

    def test_capture_requires_every_record_once_and_no_unrecognized_records(self):
        for mode in ("pixels", "work", "telemetry"):
            slot = plan(mode)[0]
            lines = capture(slot)
            for i, line in enumerate(lines):
                with self.subTest(mode=mode, index=i):
                    self.reject(slot, lines[:i] + lines[i+1:])
                    self.reject(slot, lines[:i] + [line] + lines[i:])
                    self.reject(slot, lines[:i] + ["unexpected line"] + lines[i:])
            self.reject(slot, lines + ["unexpected line"])

    def test_every_marker_matches_the_planned_launch_and_requires_an_exact_schema(self):
        slot = plan()[0]
        lines = capture(slot)
        for i in (0, 1, 2, 3, -1):
            for delta in (dict(pid=float(slot["pid"])), dict(runId="stale"), dict(renderer="View"), dict(extra=0)):
                with self.subTest(index=i, delta=delta):
                    self.reject(slot, changed(lines, i, **delta))
            for old, new in (("10209", "10210"), ("12-22 ", ""), (" I ", " E "), ('"pid":', '"pid":1,"pid":')):
                altered = lines.copy()
                altered[i] = lines[i].replace(old, new)
                self.reject(slot, altered)
        self.reject(slot, changed(lines, 0, processStartElapsedMs=0))
        self.reject(slot, changed(lines, -1, processStartElapsedMs=0))

    def test_first_callback_may_be_early_but_only_a_later_frame_starts_the_quiet_interval(self):
        slot = plan()[0]
        lines = capture(slot)
        for callback in (999_999, 1_000_000, 2_000_000):
            check_settled(slot, changed(lines, 1, firstCallbackNs=callback))
        for callback in (None, False, 0, 1_000_001, 1_999_999, 2_000_001):
            self.reject(slot, changed(lines, 1, firstCallbackNs=callback))

    def test_inconsistent_quiet_interval_uptime_or_input_fails(self):
        slot = plan()[0]
        lines = capture(slot)
        for change in (dict(committedNs=2_000_000), dict(lastStableNs=51_999_999), dict(quietNs=49_999_999),
                       dict(readyNs=52_000_000), dict(readyMs=51), dict(readyMs=53)):
            with self.subTest(ready=change):
                self.reject(slot, changed(lines, 1, **change))
        for change in (dict(downMs=52), dict(downMs=54, upMs=54), dict(upMs=52), dict(upMs=54),
                       dict(downReceiptNs=53_900_000), dict(releasedNs=START_NS), dict(deviceId=True),
                       dict(deviceId=2**31), dict(deviceId=-(2**31)-1)):
            with self.subTest(release=change):
                self.reject(slot, changed(lines, 2, **change))
        self.reject(slot, changed(lines, 3, startNs=START_NS+1))

    def test_key_must_be_after_both_ready_observations(self):
        slot = plan("work")[0]
        lines = capture(slot)
        check_settled(slot, changed(lines, 1, readyNs=52_999_999))
        self.reject(slot, changed(lines, 1, readyNs=53_000_000))
        self.reject(slot, changed(lines, 1, readyNs=53_000_001))

    def test_late_motion_cannot_pass_a_work_only_run(self):
        slot = plan("work")[0]
        lines = capture(slot)
        self.reject(slot, changed(lines, 3, startNs=10_001_000_000))

    def test_cli_rejects_a_partial_capture(self):
        expected = plan("work")[0]
        lines = capture(expected)
        with tempfile.TemporaryDirectory() as directory:
            plan_file = Path(directory) / "plan.json"
            capture_file = Path(directory) / "capture.log"
            plan_file.write_text(json.dumps(expected), encoding="utf-8")
            for rows, status in ((lines, 0), (lines[:-1], 2)):
                capture_file.write_text("\n".join(rows) + "\n", encoding="utf-8")
                script = Path(__file__).with_name("check_mosaic_settled.py")
                result = subprocess.run([sys.executable, "-B", script, plan_file, capture_file], capture_output=True)
                self.assertEqual(status, result.returncode, result.stderr)

    def test_initial_measurement_is_required_even_when_later_stops_reuse_tiles(self):
        for mode in ("work", "telemetry"):
            for slot in plan(mode):
                with self.subTest(renderer=slot["renderer"], mode=mode):
                    lines = capture(slot)
                    for index in (5, 6, 7):
                        lines = changed(lines, index, measures=0)
                    check_settled(slot, lines)
                    check_settled(slot, changed(lines, 4, measures=2))
                    with self.assertRaisesRegex(ValueError, "^no initial tile measurement$"):
                        check_settled(slot, changed(lines, 4, measures=0))

    def test_setup_and_delayed_startup_frames_are_distinct_from_legacy_coverage(self):
        slot = plan()[0]
        edge = motion("items")
        edge[4].update(intendedVsyncNs=START_NS - 3, durationNs=3)
        check_settled(slot, capture(slot, edge))
        for variant in ("missing setup", "overrun", "intended before motion", "intended before motion in tail"):
            rows = motion("items", (10, 20, 39)) if variant == "missing setup" else motion("items")
            if variant == "overrun":
                rows[4]["durationNs"] += 1
            if variant.startswith("intended"):
                rows[-2 if variant.endswith("tail") else 5]["intendedVsyncNs"] = START_NS - 1
            with self.subTest(variant=variant):
                check_telemetry(map(json.dumps, rows), only_renderer="items")
                self.reject(slot, capture(slot, rows))

    def test_missing_moves_and_equal_markers_remain_rejected_with_a_forged_complete_flag(self):
        slot = plan()[0]
        for missing in (10, 20, 39):
            rows = motion("items", [n for n in (9, 10, 20, 39, 40, 50) if n != missing])
            self.reject(slot, capture(slot, rows))
        for edge in ("return", "end"):
            rows = motion("items")
            rows[-1]["markersNs"]["restore"] = rows[-1]["markersNs"][edge]
            self.reject(slot, capture(slot, rows))
