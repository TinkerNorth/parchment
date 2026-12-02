# SPDX-License-Identifier: Apache-2.0
import unittest

from scroll_phases import presentations, attribute


class PhaseTest(unittest.TestCase):
    def test_dropped_tokens_and_unrelated_display_ends_are_excluded(self):
        raw = """a 4 1 100 1 11 51 1
a 4 2 101 1 12 52 4
d 4 3 102 51 1
e 3 3 111
e 4 3 140"""
        self.assertEqual(presentations(raw), {11: 140, 12: None})

    def test_missing_or_ambiguous_presentations_fail(self):
        for ending in ("", "e 4 3 140\ne 4 3 141"):
            actual = presentations(f"a 4 1 100 1 11 51 1\nd 4 3 102 51 1\n{ending}")
            with self.assertRaises(ValueError):
                attribute({"action": [[0, 100, 6, 0]], "draw": [[11, 6, 0]],
                           "frame": [[11, 11]]}, actual)

    def test_changed_geometry_and_exact_frame_tokens_required(self):
        # Rendering in the input's callback may still show the previous offset.
        # Two target draws with one dropped buffer use the first actual presentation.
        phases = {"action": [[0, 100, 6, 0], [1, 200, 12, 0]],
                  "draw": [[11, 0, 0], [12, 6, 0], [13, 6, 0], [14, 12, 1]],
                  "frame": [[11, 41], [12, 42], [13, 43], [14, 44]]}
        actual = {41: 118, 42: None, 43: 152, 44: 244}
        self.assertEqual(attribute(phases, actual), [52, 44])
        del actual[43]
        with self.assertRaises(ValueError):
            attribute(phases, actual)

    def test_reversal_does_not_match_a_target_from_an_earlier_action(self):
        phases = {"action": [[0, 80, 6, 0], [1, 140, 12, 0], [2, 230, 6, 0]],
                  "draw": [[11, 6, 0], [12, 12, 1], [13, 6, 2]],
                  "frame": [[11, 41], [12, 42], [13, 43]]}
        self.assertEqual(attribute(phases, {41: 100, 42: 200, 43: 300}), [20, 60, 70])

    def test_one_callback_late_offsets_match_the_dispatched_distance(self):
        phases = {"action": [[0, 80, 6, 0], [1, 140, 12, 0], [2, 230, 6, 6]],
                  "draw": [[11, 0, 0], [12, 6, 1], [13, 12, 2], [14, 6, 2]],
                  "frame": [[11, 41], [12, 42], [13, 43], [14, 44]]}
        self.assertEqual(attribute(phases, {41: 100, 42: 190, 43: 250, 44: 300}), [110, 110, 70])

    def test_stationary_hold_counts_actual_buffers_and_separates_trailing_changed_frame(self):
        from scroll_phases import hold_frames
        row = {"phase": {"frame": [[100, 1], [150, 2], [200, 3], [250, 4], [300, 5]]},
               "hold_start_ns": 1450, "up_ns": 1750}
        self.assertEqual(hold_frames(row, {1: 1400, 2: 1480, 3: None, 4: 1700, 5: 1800}, 1480),
                         {"presentations_during_hold": 2, "after_final_change_during_hold": 1})

    def test_missing_destination_and_unattributed_motion_are_visible_in_rejections(self):
        from scroll_phases import validate
        jump = dict(workload="jump", scene="carousel", start_px=76608, end_px=3840,
                    travel_px=364608, frames=16, visible_accessible_cards=3,
                    visible_latency_ns=[10] * 15 + [None], phase={"ordinal": [[0]] * 16})
        self.assertIn("unattributed geometry", validate(jump))
        independent = dict(workload="systemDrag", frames=17, hold_start_ns=1000, up_ns=2000,
                           travel_px=102, visible_latency_ns=[10] * 16, phase={"action": [[0]] * 16})
        self.assertIn("independent move count", validate(independent))

    def test_layout_control_counts_every_full_bind_and_respects_budget(self):
        from scroll_phases import validate
        row = dict(workload="jump", scene="carousel", start_px=76608, end_px=3840,
                   travel_px=364608, frames=16, visible_accessible_cards=3, visible_latency_ns=[10] * 16,
                   binds=20, layout_cache_capacity=6, layout_cache_size=6, layout_cache_hits=14,
                   layout_cache_builds=6, phase={"ordinal": [[0]] * 16})
        self.assertEqual(validate(row), [])
        self.assertIn("layout cache accounting", validate(dict(row, layout_cache_hits=15)))
        self.assertIn("layout cache accounting", validate(dict(row, layout_cache_size=7)))

    def test_either_slop_behavior_is_accepted_only_with_the_same_sixteen_subsequent_steps(self):
        from scroll_phases import validate
        for crossing in (6, 27):
            offsets = [0] + [crossing + 6 * i for i in range(16)]
            row = dict(workload="systemDrag", frames=17, hold_start_ns=1000, up_ns=2000,
                       end_px=crossing + 96, travel_px=crossing + 96, visible_latency_ns=[10] * 17,
                       phase={"action": [[i, 0, -1, px] for i, px in enumerate(offsets)]})
            self.assertEqual(validate(row), [])
            self.assertIn("post-slop movement", validate(dict(row, end_px=row["end_px"] + 7)))
