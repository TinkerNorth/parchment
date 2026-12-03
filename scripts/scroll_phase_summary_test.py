# SPDX-License-Identifier: Apache-2.0
import unittest
from scroll_phase_summary import metrics, summarize


class SummaryTest(unittest.TestCase):
    def test_touch_splits_independent_source_delivery_and_after_slop_latency(self):
        row = dict(workload="systemDrag", p95_ms=5, frames=3, missed_deadline=0,
                   end_px=102, travel_px=102, visible_latency_ns=[50_000_000, 20_000_000, None],
                   phase={"action": [[0, 0, -1, 0, 5_000_000], [1, 50_000_000, -1, 6, 53_000_000],
                                     [2, 100_000_000, -1, 12, 104_000_000]]})
        trial = metrics(row)
        self.assertEqual(trial["observed_targets"], 2)
        self.assertEqual(trial["changing_inputs"], 3)
        self.assertEqual(trial["after_slop_event_present_p50_ms"], 20)
        self.assertEqual(trial["after_slop_dispatch_present_p50_ms"], 17)
        self.assertEqual(trial["first_event_present_ms"], 50)

    def test_warmups_and_rejections_never_enter_trial_medians(self):
        def row(i, ok, p95):
            return dict(iteration=i, comparable=ok, build="base", engine="recycler", workload="change",
                        frames=24, p95_ms=p95, missed_deadline=0, travel_px=0, end_px=0,
                        phase={}, updates=24, binds=24, payload_binds=0)
        result = summarize([row(-1, True, 100), row(0, True, 5), row(1, False, 99), row(2, True, 9)])
        self.assertEqual(result["change/base/recycler"]["window_p95_ms"], 7)
        self.assertEqual(result["change/base/recycler"]["accepted_trials"], 2)
        self.assertEqual(result["change/base/recycler"]["excluded_measured_trials"], 1)

    def test_update_frames_keep_their_layout_draw_and_gpu_phase_timings(self):
        row = dict(workload="payloadChange", p95_ms=4, frames=1, missed_deadline=0,
                   end_px=0, travel_px=0, phase={"frame": [[0, 1, 0, 4_000_000, 16_000_000,
                   300_000, 500_000, 80_000, 200_000, 700_000, 10_000]]})
        result = metrics(row)
        self.assertEqual(result["update_layout_measure_p50_ms"], .3)
        self.assertEqual(result["update_draw_p50_ms"], .5)
        self.assertEqual(result["update_gpu_p50_ms"], .7)
