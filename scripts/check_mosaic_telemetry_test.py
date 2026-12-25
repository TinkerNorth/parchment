# SPDX-License-Identifier: Apache-2.0
"""Controls for the private mosaic telemetry capture."""

from dataclasses import FrozenInstanceError, fields
import itertools
import json
import unittest

from check_mosaic_telemetry import check_telemetry, telemetry_runs
from check_mosaic_trial_test import sequence


MARKER_FIELDS = (
    ("start", "navigation_start_ns"),
    ("jump", "jump_ns"),
    ("return", "return_ns"),
    ("restore", "restore_ns"),
    ("end", "navigation_end_ns"),
)
INTERVAL_FRAMES = (5, 15, 20, 25, 30, 35, 40, 70)


def run_rows(renderer, times=(9, 10, 20, 39, 40, 50)):
    rows = list(sequence(renderer))
    for index, time in enumerate(times):
        rows.append(dict(renderer=renderer, sequence=index, intendedVsyncNs=time - 2, vsyncNs=time,
                         durationNs=9, deadlineNs=8, droppedReports=0, inWindow=10 <= time < 50))
    rows.append(dict(renderer=renderer, markersNs={"start": 10, "jump": 20, "return": 30, "restore": 40, "end": 50},
                     retainedReports=len(times), framesInWindow=sum(10 <= t < 50 for t in times),
                     droppedReports=0, overflowReports=0, invalidReports=0, frameDataComplete=True,
                     artBytesBefore=10, artBytesAfter=27, artBytesDelta=17, pssAfterDrainKiB=128))
    return rows


def capture(first=None):
    items = run_rows("items") if first is None else first
    return items + run_rows("View") + run_rows("groups") + run_rows("AndroidView")


def verify(rows):
    return check_telemetry(map(json.dumps, rows))


def checked_interval(markers, *, offset=0, reverse_keys=False):
    rows = run_rows("items", INTERVAL_FRAMES)
    if offset:
        for frame in rows[4:-1]:
            frame["intendedVsyncNs"] += offset
            frame["vsyncNs"] += offset
    values = rows[-1]["markersNs"] | markers
    names = tuple(name for name, _ in MARKER_FIELDS)
    if reverse_keys:
        names = tuple(reversed(names))
    rows[-1]["markersNs"] = {name: values[name] + offset for name in names}
    run, = telemetry_runs(map(json.dumps, rows), only_renderer="items")
    return run


class MosaicTelemetryTest(unittest.TestCase):
    def test_each_callback_time_survives_unchanged_outer_bounds(self):
        base = (10, 20, 30, 40, 50)
        for offset in (0, 2**60, 2**63 - 72):
            for reverse_keys in (False, True):
                original = checked_interval({}, offset=offset, reverse_keys=reverse_keys)
                for index, (name, field_name) in enumerate(MARKER_FIELDS):
                    with self.subTest(offset=offset, reverse_keys=reverse_keys, marker=name):
                        later = base[index] + 1
                        run = checked_interval({name: later}, offset=offset, reverse_keys=reverse_keys)
                        expected = tuple(
                            (later if i == index else value) + offset for i, value in enumerate(base)
                        )
                        self.assertEqual(
                            (offset + 5, offset + 70, 17, 128),
                            (run.first_ns, run.last_ns, run.art_bytes_delta, run.pss_after_drain_kib),
                        )
                        self.assertEqual(later + offset, getattr(run, field_name))
                        self.assertEqual(
                            expected,
                            (
                                run.navigation_start_ns,
                                run.jump_ns,
                                run.return_ns,
                                run.restore_ns,
                                run.navigation_end_ns,
                            ),
                        )
                        for other_index, (_, other_field) in enumerate(MARKER_FIELDS):
                            if other_index != index:
                                self.assertEqual(getattr(original, other_field), getattr(run, other_field))
                        self.assertNotEqual(original, run)

    def test_equal_durations_can_cover_different_return_frames(self):
        cases = (
            ((10, 20, 30, 40, 50), (20, 25)),
            ((10, 21, 31, 40, 50), (25, 30)),
            ((11, 21, 31, 41, 51), (25, 30)),
        )
        for times, expected in cases:
            with self.subTest(times=times):
                markers = dict(zip((name for name, _ in MARKER_FIELDS), times, strict=True))
                run = checked_interval(markers)
                self.assertEqual(
                    times,
                    (
                        run.navigation_start_ns,
                        run.jump_ns,
                        run.return_ns,
                        run.restore_ns,
                        run.navigation_end_ns,
                    ),
                )
                self.assertEqual(40, run.navigation_end_ns - run.navigation_start_ns)
                self.assertEqual(10, run.return_ns - run.jump_ns)
                self.assertEqual(expected, tuple(ns for ns in (20, 25, 30) if run.jump_ns <= ns < run.return_ns))
        shifted = checked_interval(dict(zip((name for name, _ in MARKER_FIELDS), (10, 21, 31, 41, 50), strict=True)))
        intervals = (
            (shifted.navigation_start_ns, shifted.jump_ns, (15, 20)),
            (shifted.jump_ns, shifted.return_ns, (25, 30)),
            (shifted.return_ns, shifted.restore_ns, (35, 40)),
            (shifted.restore_ns, shifted.navigation_end_ns, ()),
        )
        for start, end, expected in intervals:
            with self.subTest(start=start, end=end):
                self.assertEqual(expected, tuple(ns for ns in INTERVAL_FRAMES if start <= ns < end))

    def test_telemetry_run_record_is_frozen_across_all_ten_fields(self):
        run = checked_interval({})
        run_fields = fields(run)
        self.assertEqual(10, len(run_fields))
        for field in run_fields:
            with self.subTest(field=field.name), self.assertRaises(FrozenInstanceError):
                setattr(run, field.name, 12)

    def test_per_run_bounds_include_setup_and_drain_without_losing_memory_availability(self):
        first = run_rows("items", (5, 10, 20, 30, 70))
        first[-1].update(artBytesAfter=10, artBytesDelta=0, pssAfterDrainKiB=None)
        second = run_rows("View", (11, 21, 31))
        second[-1].update(artBytesBefore=None, artBytesDelta=None)
        rows = first + second + run_rows("groups") + run_rows("AndroidView")
        runs = telemetry_runs(map(json.dumps, rows))
        self.assertEqual(
            (("items", 5, 70, 0, None), ("View", 10, 50, None, 128),
             ("groups", 9, 50, 17, 128), ("AndroidView", 9, 50, 17, 128)),
            tuple((r.renderer, r.first_ns, r.last_ns, r.art_bytes_delta, r.pss_after_drain_kib) for r in runs),
        )
        self.assertEqual((3, 3), verify(rows))

    def test_one_planned_renderer_requires_exactly_its_own_complete_run(self):
        rows = run_rows("View")
        self.assertEqual((1, 1), check_telemetry(map(json.dumps, rows), only_renderer="View"))
        with self.assertRaises(ValueError):
            verify(rows)
        for damaged in ([], rows[:-1], run_rows("items"), rows + rows, capture()):
            with self.subTest(records=len(damaged)), self.assertRaises(ValueError):
                check_telemetry(map(json.dumps, damaged), only_renderer="View")

    def test_whole_runs_can_rotate_and_post_restore_traversal_is_optional(self):
        for order in itertools.permutations(("View", "AndroidView", "groups", "items")):
            rows = [row for renderer in order for row in run_rows(renderer, (10, 20, 30))]
            self.assertEqual((4, 4), verify(rows))
        self.assertEqual((4, 4), verify(capture()))

    def test_coincident_restore_markers_fail_even_with_consistent_counts_and_a_forged_complete_flag(self):
        for restore in (30, 50):
            rows = run_rows("items", (9, 10, 20, 30, 50))
            rows[-1]["markersNs"]["restore"] = restore
            with self.subTest(restore=restore), self.assertRaisesRegex(ValueError, "markers must increase"):
                verify(capture(rows))

    def test_frame_at_return_cannot_also_cover_the_move_to_return(self):
        for renderer, setup, restore in (("View", 6, 14), ("items", 3, 16)):
            for intended_return in (12, 11):
                rows = run_rows(renderer, (setup, 10, 12))
                for frame, intended in zip(rows[4:-1], (setup, setup + 1, intended_return), strict=True):
                    frame["intendedVsyncNs"] = intended
                rows[-1]["markersNs"] = {"start": 10, "jump": 11, "return": 12, "restore": restore, "end": restore + 1}
                with self.subTest(renderer=renderer, intended=intended_return):
                    with self.assertRaisesRegex(ValueError, "missing coverage for the move to return"):
                        check_telemetry(map(json.dumps, rows), only_renderer=renderer)

    def test_every_movement_must_be_covered_before_arrival_even_with_a_tail(self):
        for missing in (10, 20, 39):
            times = [t for t in (9, 10, 20, 39, 40, 50) if t != missing]
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                verify(capture(run_rows("items", times)))

    def test_mosaic_identity_and_whole_renderer_boundaries_are_required(self):
        self.reject(0, draws=0)
        self.reject(1, id=4294967296)
        self.reject(4, renderer="View")
        self.reject(-1, renderer="groups")
        valid = capture()
        for rows in ([], valid[1:], valid[:-1], valid + [valid[-1]], capture([]), capture(run_rows("View"))):
            with self.assertRaises(ValueError):
                verify(rows)

    def test_complete_frames_cannot_hide_impossible_work_counts(self):
        self.reject(2, measures=2**31)
        rows = capture()
        jump = next(row for row in rows if row["renderer"] == "View" and row.get("stop") == "jump")
        jump["idReads"] = 0
        with self.assertRaises(ValueError):
            verify(rows)

    def test_exact_fields_and_unique_keys_including_nested_markers(self):
        for index in (0, 4, 10):
            for key in capture()[index]:
                rows = capture()
                del rows[index][key]
                with self.subTest(key=key), self.assertRaises(ValueError):
                    verify(rows)
            self.reject(index, extra=0)
        lines = list(map(json.dumps, capture()))
        for index, bad in ((4, ""), (4, "null"), (4, '{"sequence": 0,' + lines[4][1:]),
                           (10, lines[10].replace('"jump":', '"jump": 20, "jump":'))):
            with self.assertRaises(ValueError):
                check_telemetry(lines[:index] + [bad] + lines[index + 1:])

    def test_actual_vsync_membership_and_raw_callback_integrity(self):
        self.reject(5, inWindow=False)  # intended 8, adjusted 10
        self.reject(9, inWindow=True)  # exclusive end
        self.reject(5, sequence=0)
        self.reject(7, sequence=4)
        self.reject(6, vsyncNs=10, intendedVsyncNs=9)
        self.reject(6, intendedVsyncNs=21)
        for field, values in (("sequence", (False, 0.0, 1)), ("durationNs", (0, -1, 9.0)),
                              ("deadlineNs", (0, None, True)), ("inWindow", (0, "false")),
                              ("droppedReports", (1, False)), ("intendedVsyncNs", (0, -1, 2**63))):
            for value in values:
                self.reject(4, **{field: value})

    def test_markers_and_summary_cannot_override_the_raw_data(self):
        for key in ("droppedReports", "invalidReports", "overflowReports"):
            self.reject(-1, **{key: 1})
            self.reject(-1, **{key: False})
        self.reject(-1, retainedReports=5)
        self.reject(-1, framesInWindow=3)
        self.reject(-1, frameDataComplete=1)
        self.reject(-1, frameDataComplete=False)
        self.reject(-1, markersNs=None)
        for key, value in (("end", 40), ("start", False), ("jump", 30.0), ("extra", 60)):
            markers = run_rows("items")[-1]["markersNs"]
            self.reject(-1, markersNs={**markers, key: value})

    def test_capacity_limits_the_complete_stream_including_drain(self):
        self.assertEqual((4, 4), verify(capture(run_rows("items", range(3, 2051)))))
        with self.assertRaises(ValueError):
            verify(capture(run_rows("items", range(3, 2052))))

    def test_unavailable_memory_is_explicit_and_never_an_invented_zero(self):
        for after in (None, 9):
            rows = run_rows("items")
            rows[-1].update(artBytesAfter=after, artBytesDelta=None, pssAfterDrainKiB=None)
            self.assertEqual((3, 3), verify(capture(rows)))
            self.reject(-1, artBytesAfter=after, artBytesDelta=0)
        self.reject(-1, artBytesDelta=None)
        self.reject(-1, artBytesDelta=18)
        self.reject(-1, artBytesAfter=27.0)
        self.reject(-1, artBytesBefore=-1)
        self.reject(-1, pssAfterDrainKiB=0)
        rows = run_rows("items")
        rows[-1].update(artBytesAfter=10, artBytesDelta=0)
        self.assertEqual((4, 4), verify(capture(rows)))

    def reject(self, index, **changes):
        rows = run_rows("items")
        rows[index].update(changes)
        with self.subTest(index=index, changes=changes), self.assertRaises(ValueError):
            verify(capture(rows))


if __name__ == "__main__":
    unittest.main()
