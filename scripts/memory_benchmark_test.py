# SPDX-License-Identifier: Apache-2.0
import copy
import json
import unittest
from unittest.mock import Mock, patch

from memory_benchmark import sample, parse_meminfo, aggregate
from scroll_benchmark import PACKAGE


# App Summary values from the Android Developers MemoryLab dumpsys meminfo example.
# https://developer.android.com/topic/performance/memory/guide/tools-overview
MEMINFO = '''** MEMINFO in pid 4562 [mobi.parchment.benchmark] **
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:       12                          32608
         Native Heap:      268                           4264
           TOTAL PSS:    33197            TOTAL RSS:   167776       TOTAL SWAP PSS:    21920'''


class MemoryCaptureTest(unittest.TestCase):
    def test_reads_totals_in_reported_units_and_both_heap_columns(self):
        self.assertEqual(parse_meminfo(MEMINFO), {
            'pid': 4562, 'total_pss_kib': 33197, 'total_rss_kib': 167776,
            'java_heap_private_kib': 12, 'java_heap_rss_kib': 32608,
            'native_heap_private_kib': 268, 'native_heap_rss_kib': 4264,
            'total_swap_pss_kib': 21920})

    def test_api35_example_reports_unweighted_swap_and_two_heap_columns(self):
        api35 = """** MEMINFO in pid 8539 [mobi.parchment.benchmark] **
 App Summary
                       Pss(KB)                        Rss(KB)
           Java Heap:     1132                          38012
         Native Heap:     7404                          11628
           TOTAL PSS:    20228            TOTAL RSS:   138712      TOTAL SWAP (KB):        0"""
        row = parse_meminfo(api35)
        self.assertEqual(0, row['total_swap_kib'])
        self.assertNotIn('total_swap_pss_kib', row)
        self.assertEqual(1132, row['java_heap_private_kib'])
        self.assertEqual(138712, row['total_rss_kib'])

    def test_rejects_wrong_process_missing_metrics_and_multiple_processes(self):
        for raw in (MEMINFO.replace(PACKAGE, 'other'), MEMINFO.replace('Java Heap:', 'Other:'),
                    MEMINFO + '\n' + MEMINFO, MEMINFO.replace('Pss(KB)', 'Pss(MB)')):
            with self.subTest(raw=raw), self.assertRaises(ValueError):
                parse_meminfo(raw)

    def run_sample(self, logs, launch='Status: ok\nLaunchState: COLD', meminfo=MEMINFO):
        device = Mock()
        device.run.side_effect = ['', launch, meminfo, *logs]
        with patch('memory_benchmark.time.sleep') as sleep:
            row = sample(device, 'list', 'parchment', 'token')
        self.assertEqual((.85,), sleep.call_args_list[0].args)
        self.assertEqual(('shell', 'am', 'force-stop', PACKAGE), device.run.call_args_list[0].args)
        self.assertEqual(('shell', 'dumpsys', 'meminfo', '--local', '-s', PACKAGE),
                         device.run.call_args_list[2].args)
        if meminfo == MEMINFO:
            self.assertEqual(MEMINFO, row['meminfo'])
        return row

    def test_fresh_foreground_capture_retains_raw_data_and_validates_motion(self):
        launch = 'Status: ok\nLaunchState: COLD\nTotalTime: 282\nWaitTime: 284\nComplete'
        row = self.run_sample(['', self.result()], launch)
        self.assertNotIn('error', row)
        self.assertEqual(launch, row['launch'])
        self.assertEqual('token', row['trial_id'])
        self.assertEqual(384, row['trial']['travel_px'])
        self.assertEqual(33197, row['total_pss_kib'])

    def test_preserves_and_flags_snapshot_taken_after_activity_reports_completion(self):
        self.assertIn('finished', self.run_sample([self.result()])['error'])

    def test_only_exact_trial_markers_count_and_failure_drops_the_log_tail(self):
        noise = 'FAILED token2\nnoise RESULT token {}\nRESULT stale {}'
        self.assertNotIn('error', self.run_sample([noise, self.result()]))
        for suffix, expected in ((' frame', 'FAILED token frame'), (' frame secret', 'FAILED token')):
            log = 'FAILED token' + suffix + '\nAndroidRuntime: secret stack trace'
            row = self.run_sample([log])
            self.assertEqual(expected, row['error'])
            self.assertNotIn('secret', json.dumps(row))

    def test_wrong_geometry_is_ineligible_even_if_completed(self):
        self.assertIn('travel_px', self.run_sample(['', self.result(travel_px=32)])['error'])

    def test_rejects_warm_process_report(self):
        self.assertIn('cold', self.run_sample(['', self.result()], 'Status: ok\nLaunchState: WARM')['error'])

    def test_failed_or_ambiguous_launch_output_is_not_persisted(self):
        for launch in ('Error: unrelated-secret', 'Status: okay\nLaunchState: COLD',
                       'Status: ok\nLaunchState: COLD unrelated-secret',
                       'Status: ok\nLaunchState: COLD\nLaunchState: WARM'):
            with self.subTest(launch=launch):
                row = self.run_sample(['', self.result()], launch)
                self.assertIn('cold', row['error'])
                self.assertNotIn('launch', row)
                self.assertNotIn('unrelated-secret', json.dumps(row))

    def test_invalid_memory_output_is_not_persisted(self):
        for report in ('Error: unrelated-secret', MEMINFO.replace(PACKAGE, 'unrelated-secret')):
            with self.subTest(report=report):
                row = self.run_sample([], meminfo=report)
                self.assertIn('error', row)
                self.assertNotIn('meminfo', row)
                self.assertNotIn('unrelated-secret', json.dumps(row))

    @staticmethod
    def result(**overrides):
        row = dict(scene='list', engine='parchment', workload='steady', start_px=0, end_px=384,
                   travel_px=384, updates=0)
        row.update(overrides)
        return 'RESULT token ' + json.dumps(row)


class SummaryTest(unittest.TestCase):
    def setUp(self):
        self.rows = []
        for scene in ('list', 'carousel'):
            for iteration, values in enumerate(((10, 11), (40, 19), (50, 49), (55, 18)), -1):
                for index, engine in enumerate(('parchment', 'recycler')):
                    self.rows.append(dict(scene=scene, iteration=iteration, engine=engine,
                                          label='candidate', apk_sha256='digest', serial='emulator',
                                          fingerprint='build', total_pss_kib=values[index],
                                          total_rss_kib=2 * values[index],
                                          java_heap_private_kib=2 * values[index],
                                          native_heap_private_kib=values[index],
                                          trial=dict(start_px=0, end_px=384, travel_px=384, updates=0)))

    def test_paired_delta_median_and_range_exclude_warmup(self):
        result = aggregate(self.rows)['list']['total_pss_kib']
        self.assertEqual((3, 50, 19, 21, 1, 37), result)

    def test_summarizes_private_java_and_native_heap_categories_separately(self):
        summary = aggregate(self.rows)['list']
        self.assertEqual(42, summary['java_heap_private_kib'][3])
        self.assertEqual(21, summary['native_heap_private_kib'][3])

    def test_missing_duplicate_mixed_build_bad_geometry_or_failed_capture_is_rejected(self):
        for variant in ('missing', 'duplicate', 'mixed', 'failed', 'geometry'):
            with self.subTest(variant=variant), self.assertRaises(ValueError):
                rows = copy.deepcopy(self.rows)
                if variant == 'missing':
                    rows.pop()
                elif variant == 'duplicate':
                    rows.append(rows[-1])
                elif variant == 'mixed':
                    rows[-1]['apk_sha256'] = 'another-build'
                elif variant == 'geometry':
                    rows[-1]['trial']['end_px'] = 8
                else:
                    rows[-1]['error'] = 'timed out'
                aggregate(rows)


if __name__ == '__main__':
    unittest.main()
