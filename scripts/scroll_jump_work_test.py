# SPDX-License-Identifier: Apache-2.0
import unittest
from scroll_jump_work import report


def arm(engine):
    offsets = [57600, 3840] * 8
    return dict(engine=engine, build="base", apk_sha256="same", fingerprint="emu", iteration=0, attempt=0,
                workload="jump", scene="carousel", styled=True, configured_cache=6, prefetch_enabled=False,
                start_px=76608, end_px=3840, travel_px=364608, visible_card_pixels_sha256="b" * 64,
                visible_accessible_cards=3, binds=6, creates=0, layouts=0, measures=0, comparable=False,
                phase={"ordinal": [[i, x, 3 if i < 2 else 0, 0, 0, 100, 100, 0] for i, x in enumerate(offsets)],
                       "draw": [[i * 10, x, i] for i, x in enumerate(offsets)]})


class JumpWorkTest(unittest.TestCase):
    def test_matching_app_work_can_be_checked_without_any_presentation_timestamps(self):
        pair, = report([arm("recycler"), arm("parchment")], 6)
        self.assertTrue(pair["app_work_matched"])
        self.assertEqual(pair["parchment"]["first_visits"]["binds"], 6)
        self.assertEqual(pair["recycler"]["revisits"]["binds"], 0)
        self.assertNotIn("visible_latency_ns", str(pair))

    def test_incomplete_pairs_and_mismatched_work_stay_excluded(self):
        missing, = report([arm("parchment")], 6)
        self.assertFalse(missing["app_work_matched"])
        for key, value in (("visible_card_pixels_sha256", "c" * 64), ("configured_cache", 2),
                           ("visible_accessible_cards", 2), ("end_px", 3839), ("binds", 7)):
            with self.subTest(key=key):
                pair, = report([arm("parchment"), dict(arm("recycler"), **{key: value})], 6)
                self.assertFalse(pair["app_work_matched"])
        recycler = arm("recycler")
        recycler["phase"]["draw"].pop()
        pair, = report([arm("parchment"), recycler], 6)
        self.assertFalse(pair["app_work_matched"])
