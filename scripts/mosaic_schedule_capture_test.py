# SPDX-License-Identifier: Apache-2.0
"""Match every planned mosaic launch, including the excluded warm primers."""

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_launches_test import launch
from check_mosaic_telemetry_test import run_rows
from mosaic_schedule import check_schedule, schedule


def observations(slots):
    rows = []
    for index, slot in enumerate(slots):
        if slot["forceStop"]:
            pid, start = 4100 + index, 60000 + 2000 * index
        rows.append(dict(runId=slot["id"], renderer=slot["renderer"], mode="telemetry",
                         uid=10209, pid=pid, processStartElapsedMs=start))
    return rows


def encode(slots):
    return [json.dumps(slot, sort_keys=True) for slot in slots]


def timed_rows(row, index, times=None, *, start=None):
    renderer = row["renderer"]
    body = run_rows(renderer) if times is None else run_rows(renderer, times)
    markers = body[-1]["markersNs"]
    offset = 2**60 + 100 * index if start is None else start - markers["start"]
    for frame in body[4:-1]:
        frame["intendedVsyncNs"] += offset
        frame["vsyncNs"] += offset
    body[-1]["markersNs"] = {key: value + offset for key, value in markers.items()}
    return body


def capture(rows, replacements=None):
    lines = []
    for index, row in enumerate(rows):
        body = (replacements or {}).get(index)
        if body is None and row["mode"] == "telemetry":
            body = timed_rows(row, index)
        lines.extend(launch(row, body))
    return lines


class MosaicScheduleCaptureTest(unittest.TestCase):
    def setUp(self):
        self.slots = list(schedule("test", 1, "60"))
        self.rows = observations(self.slots)
        self.plan = encode(self.slots)
        self.expected = encode(self.rows)
        self.lines = capture(self.rows)
        self.primer = next(i for i, slot in enumerate(self.slots) if slot["phase"] == "primer")

    def reject(self, plan=None, expected=None, lines=None):
        with self.assertRaises(ValueError):
            check_schedule("test", 1, "60", iter(self.plan if plan is None else plan),
                           iter(self.expected if expected is None else expected),
                           iter(self.lines if lines is None else lines))

    def test_both_rates_and_each_single_rate_cover_every_measurement_and_primer(self):
        for hz, count in (("60", 48), ("120", 48), ("both", 96)):
            slots = list(schedule("test", 1, hz))
            rows = observations(slots)
            with self.subTest(hz=hz):
                self.assertEqual(count, len(slots))
                self.assertEqual(count // 3, sum(slot["phase"] == "primer" for slot in slots))
                result = check_schedule("test", 1, hz, iter(encode(slots)), iter(encode(rows)), iter(capture(rows)))
                self.assertIsNone(result)

    def test_every_plan_field_must_match_in_value_and_type(self):
        first = self.slots[0]
        for key, value in first.items():
            if isinstance(value, bool):
                changes = (not value, int(value))
            elif isinstance(value, int):
                changes = (value + 1, float(value))
            else:
                changes = ("other", None)
            for replacement in changes:
                with self.subTest(field=key, replacement=replacement):
                    self.reject(plan=encode([first | {key: replacement}]) + self.plan[1:])
        for bad in ("", "null", '{"round": 1,' + self.plan[0][1:], json.dumps(first | {"extra": 1})):
            self.reject(plan=[bad, *self.plan[1:]])

    def test_missing_duplicate_reordered_and_trailing_rows_fail_on_each_input(self):
        for name, rows in (("plan", self.plan), ("expected", self.expected), ("lines", self.lines)):
            for label, changed in (
                ("missing", rows[1:]), ("duplicate", [rows[0], *rows]),
                ("reordered", [rows[1], rows[0], *rows[2:]]), ("trailing", [*rows, rows[-1]]),
            ):
                with self.subTest(input=name, change=label):
                    self.reject(**{name: changed})

    def test_matching_launches_cannot_change_the_frozen_order_or_substitute_an_arm(self):
        cold = [i for i, slot in enumerate(self.slots) if slot["process"] == "cold"]
        first, second = cold[:2]
        for key in ("id", "renderer"):
            changed = self.slots.copy()
            changed[first] = changed[first] | {key: self.slots[second][key]}
            changed[second] = changed[second] | {key: self.slots[first][key]}
            rows = observations(changed)
            with self.subTest(field=key):
                self.reject(expected=encode(rows), lines=capture(rows))
                self.reject(plan=encode(changed), expected=encode(rows), lines=capture(rows))

    def test_expectation_types_and_shared_identity_are_checked_with_matching_markers(self):
        for field, value in self.rows[0].items():
            with self.subTest(field=field):
                changed = self.rows[0] | {field: float(value) if isinstance(value, int) else None}
                self.reject(expected=encode([changed, *self.rows[1:]]))
        self.reject(expected=['{"uid": 10209,' + self.expected[0][1:], *self.expected[1:]])
        for change in (dict(mode="pixels"), dict(mode="work"), dict(uid=10210)):
            rows = [row | change for row in self.rows]
            if "uid" in change:
                rows[:8] = self.rows[:8]
            with self.subTest(change=change):
                self.reject(expected=encode(rows), lines=capture(rows))

    def test_excluded_primers_must_be_present_and_have_complete_movement_coverage(self):
        index = self.primer
        lines = capture(self.rows[:index] + self.rows[index + 1:])
        skipped = self.expected[:index] + self.expected[index + 1:]
        self.reject(lines=lines)
        self.reject(expected=skipped, lines=lines)
        self.reject(plan=self.plan[:index] + self.plan[index + 1:], expected=skipped, lines=lines)
        missing_restore = timed_rows(self.rows[index], index, (9, 10, 20, 40, 50))
        self.reject(lines=capture(self.rows, {index: missing_restore}))

    def test_warm_measurement_must_reuse_its_own_primer_process(self):
        for change in (dict(pid=8000), dict(processStartElapsedMs=10), dict(pid=8000, processStartElapsedMs=10)):
            rows = self.rows.copy()
            rows[self.primer + 1] = rows[self.primer + 1] | change
            with self.subTest(change=change):
                self.reject(expected=encode(rows), lines=capture(rows))

    def test_payload_diagnostics_name_the_damaged_slot_for_every_phase_and_period(self):
        for index, row in enumerate(self.rows):
            missing_restore = timed_rows(row, index, (9, 10, 20, 40, 50))
            wrong_tile = timed_rows(row, index)
            wrong_tile[1]["id"] = 1
            for damage, reason in ((missing_restore, "missing coverage"), (wrong_tile, "expected tile")):
                lines = capture(self.rows, {index: damage})
                with self.subTest(slot=row["runId"], reason=reason):
                    with self.assertRaisesRegex(ValueError, f"^{row['runId']}: .*{reason}"):
                        check_schedule("test", 1, "60", self.plan, self.expected, lines)

    def check_boundary(self, index, replacements, *, valid=False):
        lines = capture(self.rows, replacements)
        if valid:
            self.assertIsNone(check_schedule("test", 1, "60", self.plan, self.expected, lines))
        else:
            current = self.rows[index]["runId"]
            previous = self.rows[index - 1]["runId"]
            with self.assertRaisesRegex(ValueError, f"^{current}: .*{previous} "):
                check_schedule("test", 1, "60", self.plan, self.expected, lines)

    def test_warm_launch_cannot_replay_its_primer_inside_correct_run_markers(self):
        index = self.primer + 1
        primer = timed_rows(self.rows[self.primer], self.primer)
        stale_setup = timed_rows(self.rows[index], index)
        stale_setup[4] = primer[4]
        for part, body in (("whole payload", primer), ("setup only", stale_setup)):
            with self.subTest(part=part):
                self.check_boundary(index, {index: body})

    def test_order_continues_across_refresh_rates_and_rounds(self):
        slots = list(schedule("test", 2, "both"))
        rows = observations(slots)
        for field in ("hz", "round"):
            index = next(i for i in range(1, len(slots)) if slots[i][field] != slots[i - 1][field])
            replay = timed_rows(rows[index], index - 1)
            lines = capture(rows, {index: replay})
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, f"^{slots[index]['id']}:"):
                check_schedule("test", 2, "both", encode(slots), encode(rows), lines)

    def test_drain_must_precede_the_next_primers_adjusted_setup_frame(self):
        index = self.primer + 2
        setup = timed_rows(self.rows[index], index)[4]["vsyncNs"]
        for gap in (-1, 0, 1):
            previous = timed_rows(self.rows[index - 1], index - 1)
            previous[-2]["vsyncNs"] = setup - gap
            with self.subTest(gap=gap):
                self.check_boundary(index, {index - 1: previous}, valid=gap > 0)

    def test_start_and_end_bound_cold_launches_without_setup_or_drain(self):
        index = next(i for i, slot in enumerate(self.slots) if slot["process"] == "cold") + 1
        frames = (11, 20, 39)
        previous = timed_rows(self.rows[index - 1], index - 1, frames)
        end = previous[-1]["markersNs"]["end"]
        for gap in (-1, 0, 1):
            current = timed_rows(self.rows[index], index, frames, start=end + gap)
            with self.subTest(gap=gap):
                self.check_boundary(index, {index - 1: previous, index: current}, valid=gap > 0)

    def test_cold_measurement_cannot_reuse_an_earlier_process(self):
        rows = self.rows.copy()
        cold = [i for i, slot in enumerate(self.slots) if slot["process"] == "cold"]
        rows[cold[-1]] = rows[cold[-1]] | {key: rows[cold[0]][key] for key in ("pid", "processStartElapsedMs")}
        self.reject(expected=encode(rows), lines=capture(rows))

    def test_a_new_primer_cannot_reuse_the_previous_warm_process(self):
        rows = self.rows.copy()
        previous = {key: rows[self.primer][key] for key in ("pid", "processStartElapsedMs")}
        for index in (self.primer + 2, self.primer + 3):
            rows[index] = rows[index] | previous
        self.reject(expected=encode(rows), lines=capture(rows))

    def test_cli_checks_an_existing_plan_without_rewriting_it(self):
        with tempfile.TemporaryDirectory() as directory:
            plan, expected, log = (Path(directory) / name for name in ("plan.jsonl", "expected.jsonl", "capture.log"))
            script = Path(__file__).with_name("mosaic_schedule.py")
            command = [sys.executable, "-B", script, "--session", "test", "--squares", "1", "--hz", "60",
                       plan, "--check", expected, log]
            frozen = "\n".join(self.plan) + "\n"
            plan.write_text(frozen, encoding="utf-8")
            expected.write_text("\n".join(self.expected) + "\n", encoding="utf-8")
            for lines, status in ((self.lines, 0), (self.lines[:-1], 2)):
                log.write_text("\n".join(lines) + "\n", encoding="utf-8")
                result = subprocess.run(command, capture_output=True)
                self.assertEqual(status, result.returncode, result.stderr)
                self.assertEqual(frozen, plan.read_text(encoding="utf-8"))
