#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Android-side ABBA comparison, budget ceiling, and CLI tests for compare_baseline.py."""

from contextlib import redirect_stderr, redirect_stdout
from copy import deepcopy
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import bench32  # noqa: E402
import compare_baseline as gate  # noqa: E402
from tests.test_helpers import (  # noqa: E402
    BASELINE_PATH,
    BENCHMARK_DIR,
    build_phase14_dataset,
    candidate_trials,
    make_abba_trials,
    make_bench32_sample,
    with_pss,
)


class CompareBaselineAndroidTest(unittest.TestCase):
    def setUp(self):
        self.before = json.loads(BASELINE_PATH.read_text(encoding="utf-8"))
        self.after = deepcopy(self.before)
        self.after["compose_compiler_metrics"]["parchment_compose_native"]["check_compose_metrics_exit_code"] = 0
        for probe in self.after["pure_jvm_allocation_probes"]["benchmarks"]:
            if probe["name"] in gate.ZERO_MEDIAN_PROBES:
                probe.update(min_bytes_per_op=0, median_bytes_per_op=0, max_bytes_per_op=0)

    def compare(self, *android):
        return gate.compare(self.before, self.after, *android)

    def test_phase14_archive_layout_p99_and_disjoint_trial_ids(self):
        data = BENCHMARK_DIR / "results/phase-14-ab/pixel8-120hz-phase14-ab.jsonl"
        rows = gate.read_android(data)
        runs, _ = gate.android_runs(rows)
        self.assertEqual(len(rows), sum(map(len, runs.values())))
        with self.assertRaisesRegex(ValueError, "trial ID"):
            self.compare(rows, rows)
        rows[0]["holdResidualPredictionPx"] = 5
        with self.assertRaisesRegex(ValueError, "holdResidualPredictionPx"):
            gate.android_runs(rows)

        before = build_phase14_dataset(blocks=5)
        after = candidate_trials(before)
        key = "layoutMeasureMsP99"
        self.assertNotIn(key, {row["metric"] for row in gate.android(before, after)})
        for row in after:
            row[key] = 2.0
        with self.assertRaisesRegex(ValueError, "Unmatched Android metrics"):
            self.compare(before, after)
        for row in before:
            row[key] = 1.0
        report = self.compare(before, after)
        expected = {f"phase14/{r['scenario']}/{r['arm']}" for r in before}
        failures = {r["subject"] for r in report["rows"] if r["metric"] == key and r["status"] == "FAIL"}
        self.assertEqual(expected, failures)

        for capture in (before, after):
            value = capture[-1].pop(key)
            with self.assertRaisesRegex(ValueError, "Unmatched Android metrics"):
                self.compare(before, after)
            capture[-1][key] = value

        for base in (build_phase14_dataset(blocks=5), make_abba_trials()):
            with self.subTest(schema=base[0]["schemaVersion"]):
                cand = candidate_trials(base)
                self.assertEqual("PASS", self.compare(base, cand)["status"])
                cand[-1]["trialId"] = base[1]["trialId"]
                with self.assertRaisesRegex(ValueError, "trial ID"):
                    self.compare(base, cand)
                cand[-1]["trialId"] = cand[1]["trialId"]
                with self.assertRaisesRegex(ValueError, "trial ID"):
                    gate.android_runs(cand)
                with self.assertRaisesRegex(ValueError, "trial ID"):
                    list(gate.android(iter(base), iter(base)))

    def test_copied_rows_cannot_hide_failures_in_same_apk_control(self):
        folder = BENCHMARK_DIR / "results/paired-carousel/draw-change"
        before = gate.read_android(folder / "pairafter-tv.jsonl")
        after = gate.read_android(folder / "pairafter-tv-reverse.jsonl")
        failures = [r["metric"] for r in gate.android(before, after) if r["status"] == "FAIL"]
        self.assertIn("overrunRatePct", failures)
        with self.assertRaisesRegex(ValueError, "missedDeadlineFraction"):
            list(gate.android(before, [dict(r, overrunCount=0) for r in after]))
        for i in (14, 18, 19):
            after[i] = before[i]
        with self.assertRaisesRegex(ValueError, "trial ID"):
            list(gate.android(before, after))

    def test_android_frame_thresholds_decimal_boundaries_and_paired_block_stats(self):
        before = make_abba_trials()
        after = candidate_trials(before)
        for key, cases in (
            ("totalMsP99", [(10.3, "PASS"), (10.7, "WARN"), (10.71, "FAIL")]),
            ("gpuMsP50", [(5.15, "PASS"), (5.35, "WARN"), (5.36, "FAIL")]),
            ("layoutMeasureMsP95", [(8.24, "PASS"), (8.56, "WARN"), (8.57, "FAIL")]),
            ("pssKb", [(102000, "PASS"), (105000, "WARN"), (105001, "FAIL")]),
            ("overrunCount", [(2, "PASS"), (3, "FAIL")]),
        ):
            for value, expected in cases:
                with self.subTest(key=key, value=value):
                    for row in after:
                        if row["arm"] == "phone-outline":
                            row[key] = value
                            if key == "pssKb":
                                row["pssDeltaKb"] = value - row["coldPssKb"]
                            if key == "overrunCount":
                                row["missedDeadlineFraction"] = value / row["frameCount"]
                    report = self.compare(before, after)
                    self.assertEqual(expected, report["status"])
                    result = next(r for r in report["rows"] if r["metric"] == key and r["delta"])
                    self.assertAlmostEqual(value - before[0][key], result["block_mean_delta"])
                    self.assertEqual(1, result["cliffs_delta"])
            after = candidate_trials(before)

        before_dec = [dict(r, totalMsP99=9.0) for r in make_abba_trials()]
        after_dec = [dict(r, totalMsP99=9.63) for r in candidate_trials(before_dec)]
        report = self.compare(before_dec, after_dec)
        self.assertEqual("WARN", report["status"])
        self.assertIn("Cliff", gate.render_markdown(report))

        def capture_vals(values, blocks):
            steps = bench32.plan("touch", "views", [bench32.CAROUSEL], blocks)
            rows = []
            for i, step in enumerate(steps):
                index = step["orderIndex"] // 2 if blocks == 5 else step["block"] // 3
                rows.append(dict(make_bench32_sample(step, str(i)), totalMsP50=1, totalMsP95=values[index]))
            return rows

        for blocks in (5, 6):
            for b_vals, a_vals, expected in (
                ((8.35, 8.37), (8.6107, 8.6109), "PASS"),
                ((8.35, 8.37), (8.6107, 8.610901), "WARN"),
                ((3.58, 3.60), (3.8412, 3.8414), "WARN"),
                ((3.58, 3.60), (3.8412, 3.841401), "FAIL"),
            ):
                with self.subTest(blocks=blocks, after=a_vals):
                    rep = self.compare(capture_vals(b_vals, blocks), candidate_trials(capture_vals(a_vals, blocks)))
                    self.assertEqual(expected, rep["status"])
                    json.dumps(rep, allow_nan=False)

    def test_drag_and_fling_travel_and_hardware_consistency(self):
        for scenario, arms in ((bench32.CORE, ("list", "list-tracked")),
                               (bench32.GALLERY, ("masonry", "masonry"))):
            rows = make_abba_trials(arms, engine="compose-native", scenario=scenario)
            other = candidate_trials(rows)
            other[1]["scrollDistancePx"] -= 1
            with self.subTest(scenario=scenario), self.assertRaisesRegex(ValueError, "Unmatched scrollDistancePx"):
                self.compare(rows, other)

        for scenario, arms in ((bench32.CAROUSEL, ("phone-outline", "phone-agsl")),
                               (bench32.COVER, ("coverflow", "coverflow"))):
            rows = make_abba_trials(arms, scenario=scenario)
            after = [dict(r, scrollDistancePx=r["scrollDistancePx"] + 12) for r in candidate_trials(rows)]
            report = self.compare(rows, after)
            travel = [r for r in report["rows"] if r["section"] == "android" and r["metric"] == "scrollDistancePx"]
            self.assertEqual([("INFO", 12)] * len(set(arms)), [(r["status"], r["delta"]) for r in travel])
            after[0]["scrollDistancePx"] = rows[0]["dragFrames"] * 47
            with self.subTest(scenario=scenario), self.assertRaisesRegex(ValueError, "scrollDistancePx"):
                self.compare(rows, after)

        rows = make_abba_trials()
        for row in rows:
            if row["arm"] == "phone-agsl":
                row["refreshRateHz"] = 60
        with self.assertRaises(ValueError):
            gate.android_runs(rows)

        rows2 = make_abba_trials(("phone-agsl", "phone-agsl"))
        rows2[0]["arm"] = "phone-outline"
        with self.assertRaises(ValueError):
            gate.android_runs(rows2)

    def test_pss_tv_ceilings_overruns_and_contract_rechecks(self):
        before = [with_pss(r, 10000) for r in make_abba_trials()]
        after = [with_pss(r, 11024) for r in candidate_trials(before)]
        self.assertEqual("PASS", self.compare(before, after)["status"])

        tv_before = [dict(r, lowRamTv=True, inputMode="dpad", refreshRateHz=60)
                     for r in make_abba_trials(("tv-outline", "tv-agsl"))]
        tv_after = candidate_trials(tv_before)
        tv_after[0] = with_pss(tv_after[0], 122881)
        self.assertEqual("FAIL", self.compare(tv_before, tv_after)["status"])

        core_before = make_abba_trials(("list", "list-tracked"), engine="compose-native", scenario=bench32.CORE)
        for cold, final, expected in ((83000, 100000, "PASS"), (97000, 107000, "FAIL")):
            core_after = [dict(r, coldPssKb=cold, pssKb=final, pssDeltaKb=final - cold)
                          for r in candidate_trials(core_before)]
            rows = list(gate.android(core_before, core_after))
            for key in ("coldPssKb", "pssDeltaKb", "pssKb"):
                status = expected if key == "pssKb" else "INFO"
                self.assertEqual([status] * 2, [r["status"] for r in rows if r["metric"] == key])

        single_before = make_abba_trials(("tv", "tv"), engine="compose-native")
        for row in single_before:
            row.update(lowRamTv=True, inputMode="dpad", refreshRateHz=60,
                       totalMsP50=1.0, pssKb=122880, pssDeltaKb=32880)
        for value, expected in ((1.15, "PASS"), (1.25, "WARN"), (1.26, "FAIL")):
            self.assertEqual(expected, self.compare(single_before, [dict(r, totalMsP50=value) for r in candidate_trials(single_before)])["status"])
        self.assertEqual("FAIL", self.compare(single_before, [with_pss(r, 122881) for r in candidate_trials(single_before)])["status"])

        overrun_before = [dict(r, frameCount=50, totalMsMax=r["totalMsP99"], allocatedBytesPerFrame=160) for r in make_abba_trials()]
        overrun_after = candidate_trials(overrun_before)
        overrun_after[0].update(overrunCount=1, missedDeadlineFraction=1 / 50)
        self.assertEqual("FAIL", self.compare(overrun_before, overrun_after)["status"])

        deck_before = make_abba_trials(("deck", "deck"), engine="compose-native", scenario=bench32.DECK)
        deck_after = candidate_trials(deck_before)
        for i, (frames, old, new) in enumerate(((1500, 20, 35), (1300, 15, 29), (1440, 48, 48))):
            for row, misses in ((deck_before[i], old), (deck_after[i], new)):
                row.update(frameCount=frames, allocatedBytesPerFrame=row["allocatedBytes"] / frames,
                           overrunCount=misses, missedDeadlineFraction=misses / frames)
        metrics = {r["metric"]: r for r in gate.android(deck_before, reversed(deck_after))}
        self.assertEqual(("FAIL", 20, 35), (metrics["overrunCount"]["status"], metrics["overrunCount"]["baseline"], metrics["overrunCount"]["candidate"]))
        self.assertEqual("FAIL", metrics["overrunRatePct"]["status"])
        self.assertAlmostEqual(100 * 15 / 1300, metrics["overrunRatePct"]["baseline"])

        # Rejected crossed arms & rechecked contract fields
        for bad_rows in (
            make_abba_trials(("phone-outline", "phone-outline")),
            make_abba_trials(("phone-agsl", "phone-outline")),
            make_abba_trials(("list", "grid-tracked"), engine="compose-native", scenario=bench32.CORE),
            make_abba_trials(("list", "list-tracked"), scenario=bench32.CORE),
            make_abba_trials(("list", "other"), engine="compose-native", scenario=bench32.CORE),
            make_abba_trials(("masonry", "justified"), scenario=bench32.GALLERY),
        ):
            with self.assertRaises(ValueError):
                gate.android_runs(bad_rows)

        for change in (
            dict(thermalStatusBefore="MODERATE"), dict(thermalStatusAfter="SEVERE"),
            dict(droppedFrames=1), dict(invalidFrameReports=1), dict(agslMaskActive=True),
            dict(allocatedBytesPerFrame=123), dict(pssDeltaKb=4), dict(totalMsP50=0),
            dict(drawMsP95=None), dict(artifactTrack="other"), dict(allocatedBytes=-1),
            dict(trialId=make_abba_trials()[1]["trialId"]), dict(apkSha256="b" * 64),
            dict(targetSdk=36), dict(fingerprint="other"),
        ):
            with self.subTest(change=change), self.assertRaises(ValueError):
                rows = make_abba_trials()
                rows[0].update(change)
                gate.android_runs(rows)
        for key in ("apkSha256", "trialId", "fingerprint", "viewportWidthPx", "densityDpi",
                    "targetSdk", "allocatedBytes", "thermalStatusBefore", "drawMsP99"):
            with self.subTest(missing=key), self.assertRaises(ValueError):
                rows = make_abba_trials()
                for row in rows:
                    del row[key]
                gate.android_runs(rows)

    def test_tv_replay_tracker_budgets_exact_fractions_and_cli(self):
        a = make_abba_trials()
        b = [dict(row, apkSha256="c" * 64) for row in candidate_trials(a)]
        self.assertEqual("PASS", self.compare(a, b)["status"])
        with self.assertRaises(ValueError):
            self.compare(a, [dict(row, targetSdk=36) for row in b])

        tv_rows = [make_bench32_sample(step, str(i)) for i, step in enumerate(bench32.plan("dpad", scenarios=[bench32.TV]))]
        self.assertEqual("PASS", self.compare(tv_rows, candidate_trials(tv_rows))["status"])
        for trial in tv_rows[::20]:
            with self.assertRaises(ValueError):
                trial["lastRepeatedIndex"] += 1
                gate.android_runs(tv_rows)
            trial["lastRepeatedIndex"] -= 1
        with self.assertRaises(ValueError):
            gate.android_runs([dict(row, refreshRateHz=120) for row in tv_rows])

        tv_diag_before = make_abba_trials(("grid", "grid"), engine="compose-native", scenario=bench32.TV)
        tv_diag_after = [dict(r, keyEventToFocusSettleMsP95=40, drawMsP95=8) for r in candidate_trials(tv_diag_before)]
        diag_metrics = {r["metric"]: r for r in gate.android(tv_diag_before, tv_diag_after)}
        for name in ("keyEventToFocusSettleMsP95", "drawMsP95"):
            self.assertEqual("INFO", diag_metrics[name]["status"])
        for change in (dict(sdkInt=30), dict(gpuMsP50=None), dict(missedDeadlineFraction=None)):
            with self.assertRaises(ValueError):
                gate.android_runs([dict(r, **change) for r in tv_diag_after])

        # Tracker overhead median per layout + per-launch rate averaging + legacy disclosure + exact fractions.
        for layout in ("list", "grid", "pattern"):
            base = make_abba_trials((layout, layout + "-tracked"), engine="compose-native", scenario=bench32.CORE)
            for extra, expected in ((0, "PASS"), (1, "FAIL")):
                cand = candidate_trials(base)
                for row in cand:
                    offset = row["block"]
                    cost = (1, 900, 2, 900, 2)[offset] + 40
                    if row["arm"].endswith("-tracked"):
                        cost += (40, 35, 128, 129, 130)[offset] + extra
                        cost += 4 if row["orderIndex"] == 1 else -4
                    row.update(allocatedBytes=cost * row["frameCount"], allocatedBytesPerFrame=cost)
                rep = self.compare(base, cand)
                self.assertEqual(expected, rep["status"])
                res = next(r for r in rep["rows"] if r["metric"] == "trackerOverheadBytesPerFrame")
                self.assertEqual(128 + extra, res["candidate"])

        pat_before = make_abba_trials(("pattern", "pattern-tracked"), engine="compose-native", scenario=bench32.CORE)
        for first, second, extra, expected in ((0, 256, 0, "PASS"), (256, 0, 1, "FAIL")):
            pat_after = candidate_trials(pat_before)
            for row in pat_after:
                index = row["orderIndex"]
                frames = (562, 562, 564, 564)[index]
                size = frames * (10000 + (0, first, second, 0)[index]) + (extra if index == 2 else 0)
                row.update(frameCount=frames, allocatedBytes=size, allocatedBytesPerFrame=size / frames)
            res = next(r for r in gate.android(pat_before, pat_after) if r["metric"] == "trackerOverheadBytesPerFrame")
            self.assertEqual(expected, res["status"])

        leg_before = make_abba_trials(("list", "list-tracked"), engine="compose-native", scenario=bench32.CORE)
        leg_after = candidate_trials(leg_before)
        self.assertNotIn("lifetime", gate.render_markdown(self.compare(leg_before, leg_after)))
        for row in leg_before:
            del row["trackerWindowMeasured"]
        with self.assertRaisesRegex(ValueError, "trackerWindowMeasured"):
            self.compare(leg_before, leg_after)
        for row in leg_after:
            row["apkSha256"] = "b" * 64
        leg_rep = self.compare(iter(leg_before), iter(leg_after))
        self.assertEqual({"baseline": False, "candidate": True}, leg_rep.get("tracker_window_measured"))
        self.assertIn("lifetime", gate.render_markdown(leg_rep))
        for index in (0, 1):
            mixed = deepcopy(leg_after)
            del mixed[index]["trackerWindowMeasured"]
            with self.assertRaisesRegex(ValueError, "trackerWindowMeasured"):
                gate.android_runs(mixed)

        # Exact fraction boundaries
        exact_rows = make_abba_trials(("list", "list-tracked"), engine="compose-native", scenario=bench32.CORE)
        for row in exact_rows:
            size = 12816 + (12800 if row["trackersAttached"] else 0)
            row.update(frameCount=100, allocatedBytes=size, allocatedBytesPerFrame=size / 100)
        self.assertEqual("PASS", self.compare(exact_rows, candidate_trials(exact_rows))["status"])
        ea = [dict(row, frameCount=150, overrunCount=1, missedDeadlineFraction=1 / 150, allocatedBytesPerFrame=8000 / 150) for row in make_abba_trials()]
        eb = [dict(row, frameCount=120, overrunCount=2, missedDeadlineFraction=2 / 120, allocatedBytesPerFrame=8000 / 120) for row in candidate_trials(ea)]
        self.assertEqual("PASS", self.compare(ea, eb)["status"])

        # Incomplete/mismatched pairs
        rows = make_abba_trials()
        after = candidate_trials(rows)
        for other in (None, [], after[1:], after[:-4], after + [after[0]]):
            with self.assertRaises(ValueError):
                self.compare(rows, other)
        for key, value in (("environment", "emulator"), ("environment", "host-jvm"),
                           ("deviceModel", "different"), ("inputMode", "dpad"),
                           ("sdkInt", 31), ("refreshRateHz", 60), ("animationScale", 0),
                           ("scenarioValid", False), ("frameCount", 0), ("warmup", True),
                           ("layoutMeasureMsP99", None), ("block", 5), ("orderIndex", 3)):
            other = candidate_trials(rows)
            other[0][key] = value
            with self.assertRaises(ValueError):
                self.compare(rows, other)

        # CLI checks
        with tempfile.TemporaryDirectory() as temp:
            candidate = Path(temp) / "candidate.json"
            android_file = Path(temp) / "observations.jsonl"
            md = Path(temp) / "report.md"
            result = Path(temp) / "report.json"
            candidate.write_text(json.dumps(self.after), encoding="utf-8")
            android_file.write_text("\n".join(map(json.dumps, make_abba_trials())), encoding="utf-8")
            paths = [str(BASELINE_PATH), str(candidate)]
            with redirect_stderr(io.StringIO()), redirect_stdout(io.StringIO()):
                self.assertEqual(2, gate.main([*paths, "--markdown", str(candidate)]))
                paths.extend(["--baseline-android", str(android_file)])
                self.assertEqual(2, gate.main(paths))
                self.assertEqual(2, gate.main([*paths, "--candidate-android", str(android_file)]))
                other_file = Path(temp) / "candidate.jsonl"
                other_file.write_text(android_file.read_text(encoding="utf-8"), encoding="utf-8")
                self.assertEqual(2, gate.main([*paths, "--candidate-android", str(other_file)]))
                other_file.write_text("\n".join(map(json.dumps, candidate_trials(make_abba_trials()))), encoding="utf-8")
                self.assertEqual(0, gate.main([*paths, "--candidate-android", str(other_file)]))

                base_args = [str(BASELINE_PATH), str(candidate), "--json", str(result), "--markdown", str(md)]
                self.assertEqual(0, gate.main(base_args))
                self.assertIn("PASS", md.read_text(encoding="utf-8"))
                self.assertEqual("PASS", json.loads(result.read_text(encoding="utf-8"))["status"])
                candidate.write_text(json.dumps(self.before), encoding="utf-8")
                self.assertEqual(1, gate.main(base_args))
                for content in ('{"x":1,"x":2}', "[]", "{", '{"v":NaN}'):
                    candidate.write_text(content, encoding="utf-8")
                    self.assertEqual(2, gate.main(base_args))


if __name__ == "__main__":
    unittest.main()
