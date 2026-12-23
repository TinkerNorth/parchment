# SPDX-License-Identifier: Apache-2.0
"""Controls for matching ordered MosaicRun boundaries to a four-launch plan."""

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_launches import check_launches, launch as planned_launch, record
from check_mosaic_telemetry import check_telemetry
from check_mosaic_telemetry_test import run_rows
from check_mosaic_trial_test import sequence


def plan(mode="telemetry"):
    return [
        dict(runId=f"warm_{i}-A", renderer=renderer, mode=mode, pid=4151 + i,
             processStartElapsedMs=61834 + i, uid=10209)
        for i, renderer in enumerate(("items", "View", "AndroidView", "groups"))
    ]


def launch(slot, rows=None):
    marker = slot.copy()
    uid = marker.pop("uid")
    pid = marker["pid"]
    prefix = f"12-22 04:12:58.339 {uid}  {pid}  {pid} I "
    renderer = marker["renderer"]
    lines = ["MosaicRun: " + json.dumps(marker | {"event": "begin"})]
    if marker["mode"] == "pixels":
        lines.append(f"MosaicPixels: Verified {renderer} at four stops")
    else:
        if rows is None:
            rows = run_rows(renderer) if marker["mode"] == "telemetry" else sequence(renderer)
        for index, row in enumerate(rows):
            tag = "MosaicTrial" if index < 4 else "MosaicTelemetry"
            lines.append(f"{tag}: {json.dumps(row)}")
    lines.append("MosaicRun: " + json.dumps(marker | {"event": "end"}))
    return [prefix + line for line in lines]


def capture(slots):
    return [line for slot in slots for line in launch(slot)]


class MosaicLaunchTest(unittest.TestCase):
    def reject(self, expected, lines):
        with self.assertRaises(ValueError):
            check_launches(iter(expected), iter(lines))

    def test_app_record_uses_only_the_requested_threadtime_format(self):
        row = plan()[0]
        slot = planned_launch(row)
        legacy = launch(row)[0]
        utc = legacy.replace("58.339 ", "58.339 +0000 ", 1)
        expected = record(enumerate([legacy], 1), slot)
        self.assertEqual(expected, record(enumerate([utc], 1), slot, utc=True))
        with self.assertRaisesRegex(ValueError, "line 1: "):
            record(enumerate([utc], 1), slot)
        for malformed in (legacy, utc.replace("+0000", "-0100")):
            with self.subTest(line=malformed), self.assertRaisesRegex(ValueError, "line 1: "):
                record(enumerate([malformed], 1), slot, utc=True)

    def test_three_modes_accept_complete_runs_in_the_planned_order(self):
        for mode in ("pixels", "work", "telemetry"):
            slots = plan(mode)
            slots[0]["runId"] = "A" * 64
            with self.subTest(mode=mode):
                self.assertIsNone(check_launches(map(json.dumps, slots), iter(capture(slots))))

    def test_prior_warm_run_passes_without_boundaries_but_fails_the_planned_id(self):
        slots = plan()
        stale = capture([slots[0] | {"runId": "previous-items"}, *slots[1:]])
        stripped = [line.split(": ", 1)[1] for line in stale if " I MosaicRun: " not in line]
        self.assertEqual((4, 4), check_telemetry(stripped))
        self.reject(map(json.dumps, slots), stale)

    def test_plan_requires_four_distinct_renderers_and_ids_with_one_mode_and_uid(self):
        slots = plan()
        for change in (
            dict(renderer="View"), dict(runId=slots[1]["runId"]), dict(uid=10210), dict(mode="pixels"),
            dict(runId=""), dict(runId="_bad"), dict(runId="café"), dict(runId="x" * 65),
        ):
            changed = [slots[0] | change, *slots[1:]]
            with self.subTest(change=change):
                self.reject(map(json.dumps, changed), capture(changed))
        for changed in ([], slots[:-1], slots + slots[:1]):
            with self.subTest(length=len(changed)):
                self.reject(map(json.dumps, changed), capture(changed))

    def test_plan_requires_exact_fields_types_and_unique_keys(self):
        slots = plan()
        expected = list(map(json.dumps, slots))
        lines = capture(slots)
        first = slots[0]
        invalid = [{k: v for k, v in first.items() if k != missing} for missing in first]
        invalid.extend(first | change for change in (
            dict(extra=1), dict(uid=10209.0), dict(uid=True), dict(pid=4151.0),
            dict(processStartElapsedMs=61834.0), dict(runId=1), dict(renderer=[]), dict(mode=None),
        ))
        for bad in ("", "null", "{", '{"uid": 1,' + expected[0][1:], *map(json.dumps, invalid)):
            with self.subTest(bad=bad):
                self.reject([bad, *expected[1:]], lines)
        for uid in (0, -1):
            changed = [slot | {"uid": uid} for slot in slots]
            self.reject(map(json.dumps, changed), capture(changed))

    def test_swapped_or_interleaved_launches_fail(self):
        slots = plan()
        slots[1].update(pid=slots[0]["pid"], processStartElapsedMs=slots[0]["processStartElapsedMs"])
        check_launches(map(json.dumps, slots), capture(slots))
        first, second, *rest = map(launch, slots)
        for pair in (
            second + first,
            first[:2] + second + first[2:],
            first[:1] + second[1:-1] + first[-1:] + second[:1] + first[1:-1] + second[-1:],
        ):
            self.reject(map(json.dumps, slots), pair + rest[0] + rest[1])

    def test_work_and_telemetry_require_their_own_payloads_inside_matching_markers(self):
        for mode, payload in (("work", run_rows("items")), ("telemetry", list(sequence("items")))):
            slots = plan(mode)
            with self.subTest(mode=mode):
                self.reject(map(json.dumps, slots), launch(slots[0], payload) + capture(slots[1:]))

    def test_no_missing_or_duplicate_record_is_allowed_in_any_mode(self):
        for mode in ("work", "pixels", "telemetry"):
            slots = plan(mode)
            lines = capture(slots)
            expected = list(map(json.dumps, slots))
            self.reject(expected, [])
            for index, line in enumerate(lines):
                with self.subTest(mode=mode, index=index):
                    self.reject(expected, lines[:index] + lines[index + 1:])
                    self.reject(expected, lines[:index] + [line] + lines[index:])

    def test_both_markers_and_payload_types_must_match_the_plan(self):
        slots = plan()
        expected = list(map(json.dumps, slots))
        for change in (
            dict(mode="work"), dict(renderer="groups"), dict(pid=4152), dict(processStartElapsedMs=61600),
        ):
            with self.subTest(change=change):
                self.reject(expected, capture([slots[0] | change, *slots[1:]]))
        lines = capture(slots)
        for index in (0, len(launch(slots[0])) - 1):
            prefix, raw = lines[index].split(": ", 1)
            marker = json.loads(raw)
            for change in (
                dict(event="other"), dict(runId="stale"), dict(renderer="View"), dict(mode="work"),
                dict(pid=4151.0), dict(processStartElapsedMs=61834.0), dict(uid=10209),
            ):
                with self.subTest(index=index, change=change):
                    changed = prefix + ": " + json.dumps(marker | change)
                    self.reject(expected, lines[:index] + [changed] + lines[index + 1:])

    def test_bad_headers_tags_and_duplicate_json_keys_cannot_be_stripped_away(self):
        slots = plan()
        expected = list(map(json.dumps, slots))
        lines = capture(slots)
        for old, new in (
            ("12-22 ", ""), ("12-22", "13-32"), ("04:12:58.339", "04:12:58"), ("10209", "u0_a209"),
            ("10209", "10210"), ("4151  4151", "4152  4151"), ("4151  4151", "4151  4152"),
            (" I ", " E "), ("MosaicTrial:", "MosaicTelemetry:"), ("MosaicTrial:", "Other:"),
        ):
            with self.subTest(new=new):
                self.reject(expected, [lines[0], lines[1].replace(old, new), *lines[2:]])
        for index, old, new in (
            (0, "MosaicRun:", "MosaicTrial:"), (5, "MosaicTelemetry:", "MosaicTrial:"),
            (0, '"pid":', '"pid": 4151, "pid":'), (1, '"id":', '"id": 0, "id":'),
            (5, '"sequence":', '"sequence": 0, "sequence":'), (11, '"jump":', '"jump": 20, "jump":'),
        ):
            with self.subTest(index=index, new=new):
                changed = lines[index].replace(old, new)
                self.reject(expected, lines[:index] + [changed] + lines[index + 1:])
        error = "12-22 04:12:58.339 10209  4151  4151 E MosaicTrialError: timeout"
        for extra in ("", "--------- beginning of main", error):
            for index in (0, 1, len(lines)):
                self.reject(expected, lines[:index] + [extra] + lines[index:])

    def test_pixels_need_the_exact_four_stop_confirmation(self):
        slots = plan("pixels")
        lines = capture(slots)
        for old, new in (("four", "three"), ("items", "View"), ("MosaicPixels", "MosaicTrial")):
            self.reject(map(json.dumps, slots), [lines[0], lines[1].replace(old, new), *lines[2:]])

    def test_trial_errors_identify_the_slot_even_after_a_valid_begin(self):
        slots = plan("work")
        lines = capture(slots)
        lines[1] = "12-22 04:12:58.339 10209  4151  4151 E MosaicTrialError: timeout"
        with self.assertRaisesRegex(ValueError, "warm_0-A.*MosaicTrialError"):
            check_launches(map(json.dumps, slots), lines)

    def test_bracket_accepts_all_retained_frames_up_to_capacity(self):
        slots = plan()
        remainder = capture(slots[1:])
        full = launch(slots[0], run_rows("items", range(3, 2051)))
        check_launches(map(json.dumps, slots), full + remainder)
        overflow = launch(slots[0], run_rows("items", range(3, 2052)))
        self.reject(map(json.dumps, slots), overflow + remainder)

    def test_yearless_log_timestamps_allow_leap_day_and_reject_impossible_dates(self):
        slots = plan("pixels")
        lines = capture(slots)
        check_launches(map(json.dumps, slots), [line.replace("12-22", "02-29") for line in lines])
        for old, new in (("12-22", "02-30"), ("04:12", "25:12"), ("04:12", "04:60")):
            self.reject(map(json.dumps, slots), [line.replace(old, new) for line in lines])

    def test_complete_markers_cannot_excuse_bad_work_or_lost_frame_coverage(self):
        work = plan("work")
        rows = list(sequence("items"))
        rows[0]["draws"] = 0
        self.reject(map(json.dumps, work), launch(work[0], rows) + capture(work[1:]))
        telemetry = plan()
        missing_restore = run_rows("items", (9, 10, 20, 40, 50))
        self.reject(map(json.dumps, telemetry), launch(telemetry[0], missing_restore) + capture(telemetry[1:]))

    def test_cli_rejects_a_truncated_capture(self):
        slots = plan("work")
        with tempfile.TemporaryDirectory() as directory:
            expected = Path(directory) / "expected.jsonl"
            log = Path(directory) / "capture.log"
            expected.write_text("\n".join(map(json.dumps, slots)) + "\n", encoding="utf-8")
            for lines, status in ((capture(slots), 0), (capture(slots)[:-1], 2)):
                log.write_text("\n".join(lines) + "\n", encoding="utf-8")
                script = Path(__file__).with_name("check_mosaic_launches.py")
                result = subprocess.run([sys.executable, "-B", script, expected, log], capture_output=True)
                self.assertEqual(status, result.returncode, result.stderr)
