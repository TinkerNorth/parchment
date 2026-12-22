# SPDX-License-Identifier: Apache-2.0
"""Controls for the four untimed mosaic stop sequences."""

import itertools
import json
import unittest

from check_mosaic_trial import check_trial


def sequence(renderer):
    native = renderer in ("View", "AndroidView")
    for stop, position, edge in (
        ("start", 0, 0),
        ("jump", 64037, -13),
        ("return", 0, 0),
        ("restore", 64037, -13),
    ):
        yield {
            "renderer": renderer,
            "stop": stop,
            "id": (1 << 32) + position,
            "boundsPx": [0, edge, 96, edge + 96],
            "idReads": 2,
            "viewCreates": int(native and stop == "start"),
            "viewBinds": int(native),
            "tileApplies": int(not native),
            "activeEffects": int(not native),
            "measures": int(stop == "start"),
            "placements": 1,
            "draws": int(stop == "start"),
        }


ORDER = ("AndroidView", "items", "groups", "View")


def trial(order=ORDER):
    return [row for renderer in order for row in sequence(renderer)]


class MosaicTrialTest(unittest.TestCase):
    def test_whole_sequences_may_rotate_and_reused_tiles_need_no_new_draw(self):
        for order in itertools.permutations(ORDER):
            with self.subTest(order=order):
                check_trial(map(json.dumps, trial(order)))

    def test_each_renderer_must_draw_before_the_first_stop(self):
        for index, row in enumerate(trial()):
            if row["stop"] == "start":
                with self.subTest(renderer=row["renderer"]):
                    self.reject(index, draws=0)

    def test_every_record_is_required_exactly_once(self):
        lines = list(map(json.dumps, trial()))
        for index, line in enumerate(lines):
            with self.subTest(index=index):
                with self.assertRaises(ValueError):
                    check_trial(lines[:index] + lines[index + 1:])
                with self.assertRaises(ValueError):
                    check_trial(lines[:index] + [line] + lines[index:])

    def test_incomplete_or_mixed_sequences_fail_even_with_sixteen_records(self):
        lines = list(map(json.dumps, trial()))
        for invalid in (
            lines[:12] + lines[:4],
            lines[:1] + lines[2:3] + lines[1:2] + lines[3:],
            lines[:1] + lines[5:6] + lines[2:5] + lines[1:2] + lines[6:],
        ):
            with self.assertRaises(ValueError):
                check_trial(invalid)

    def test_the_report_uses_exact_visible_identity_and_unclipped_edges(self):
        for index, row in enumerate(trial()):
            with self.subTest(index=index):
                self.reject(index, id=row["id"] + 1)
                self.reject(index, id=float(row["id"]))
                self.reject(index, boundsPx=[0, 0, 96, 48])
                self.reject(index, boundsPx=[False, *row["boundsPx"][1:]])
                for axis in range(4):
                    moved = row["boundsPx"].copy()
                    moved[axis] += 1
                    self.reject(index, boundsPx=moved)

    def test_counts_are_complete_nonnegative_integers_for_the_correct_renderer(self):
        for key in trial()[0].keys() - {"renderer", "stop", "id", "boundsPx"}:
            for value in (-1, False, "1", None, 1.0):
                with self.subTest(key=key, value=value):
                    self.reject(0, **{key: value})
        self.reject(0, tileApplies=1)
        self.reject(0, activeEffects=1)
        self.reject(0, viewBinds=0)
        self.reject(0, viewCreates=0)
        self.reject(4, tileApplies=0)
        self.reject(4, viewCreates=1)
        self.reject(4, viewBinds=1)
        self.reject(4, activeEffects=0)
        self.reject(5, placements=0)

    def test_work_counters_fit_a_nonnegative_kotlin_int(self):
        rows = trial()
        for index, names in (
            (0, ("idReads", "viewBinds", "viewCreates", "measures", "placements", "draws")),
            (4, ("tileApplies", "activeEffects")),
        ):
            rows[index].update(dict.fromkeys(names, 2**31 - 1))
            for name in names:
                with self.subTest(counter=name):
                    changed = [*rows[:index], rows[index] | {name: 2**31}, *rows[index + 1:]]
                    with self.assertRaisesRegex(ValueError, f"invalid counter {name}"):
                        check_trial(map(json.dumps, changed))
        check_trial(map(json.dumps, rows))

    def test_adapter_creations_cannot_exceed_binds_or_binds_exceed_reads_at_any_stop(self):
        for index, row in enumerate(trial()):
            if row["renderer"] in ("View", "AndroidView"):
                for changes in ({"viewCreates": 2}, {"viewBinds": 3}):
                    with self.subTest(renderer=row["renderer"], stop=row["stop"], changes=changes):
                        self.reject(index, **changes)

    def test_reuse_can_skip_measure_and_draw_without_new_adapter_work(self):
        rows = trial()
        for row in rows:
            if row["stop"] != "start":
                row.update(idReads=0, viewBinds=0, viewCreates=0, measures=0, draws=0)
        check_trial(map(json.dumps, rows))

    def test_reject_empty_and_surplus_runs_with_specific_diagnostics(self):
        with self.assertRaisesRegex(ValueError, "expected 16 observations, got 0"):
            check_trial([])
        with self.assertRaisesRegex(ValueError, "line 17: unexpected renderer 'AndroidView'"):
            check_trial(map(json.dumps, trial() + trial()))

    def test_missing_unknown_and_duplicate_fields_and_malformed_records_fail(self):
        original = trial()[0]
        lines = list(map(json.dumps, trial()))
        for key in original:
            partial = original.copy()
            del partial[key]
            with self.assertRaises(ValueError):
                check_trial([json.dumps(partial), *lines[1:]])
        self.reject(0, sdk=35)
        self.reject(0, renderer="views")
        self.reject(0, renderer=[])
        for invalid in ('{"id": 0,' + lines[0][1:], "null", "[]", "", "MosaicTrialError", "{"):
            with self.subTest(invalid=invalid):
                with self.assertRaises(ValueError):
                    check_trial([invalid, *lines[1:]])

    def reject(self, index, **changes):
        rows = trial()
        rows[index].update(changes)
        with self.assertRaises(ValueError):
            check_trial(map(json.dumps, rows))


if __name__ == "__main__":
    unittest.main()
