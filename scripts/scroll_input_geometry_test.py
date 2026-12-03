# SPDX-License-Identifier: Apache-2.0
import unittest
from scroll_input_geometry import app_motion


def gesture(offsets, dense=False):
    actions = [[i, 100 + i * 10, -1, before, 103 + i * 10] for i, before in enumerate(offsets[:-1])]
    draws = [[i, px, i] for i, px in enumerate(offsets[1:])]
    row = dict(phase={"action": actions, "draw": draws}, start_px=0, end_px=offsets[-1],
               travel_px=offsets[-1], workload="systemDrag", hold_start_ns=800, up_ns=1000)
    if dense:
        row.update(input_measurement="coalesced_endpoint", requested_changing_moves=17,
                   delivered_changing_moves=len(actions))
    return row


class InputGeometryTest(unittest.TestCase):
    def test_isolated_geometry_requires_all_seventeen_exact_drawn_offsets(self):
        row = gesture([0] + [27 + 6 * i for i in range(17)])
        self.assertEqual(app_motion(row), dict(delivered_changing_moves=17, end_px=123,
                                                slop_crossing_px=27, post_slop_travel_px=96))
        row["phase"]["draw"].pop(10)
        with self.assertRaisesRegex(ValueError, "drawn targets"):
            app_motion(row)

    def test_dense_geometry_requires_the_settled_draw_after_the_last_delivered_change(self):
        row = gesture([0, 42, 102], dense=True)
        self.assertEqual(app_motion(row), dict(delivered_changing_moves=2, end_px=102))
        row["phase"]["draw"][-1][2] = 0
        with self.assertRaisesRegex(ValueError, "final draw"):
            app_motion(row)
        row["phase"]["draw"] = [[0, 50, 0], [1, 48, 1], [2, 102, 1]]
        with self.assertRaisesRegex(ValueError, "monotone"):
            app_motion(row)
