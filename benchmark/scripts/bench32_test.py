#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Host-only tests for the installed candidate workload runner."""

from contextlib import contextmanager, redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bench32
import compare_baseline


def sample(step, token):
    scenario, arm, engine = step["scenario"], step["arm"], step["engine"]
    tv = scenario == bench32.TV or arm.startswith("tv")
    row = dict(
        step, trialId=token, schemaVersion=2, artifactTrack="candidate", scenarioValid=True,
        validationDetail="", warmup=False, environment="emulator", deviceModel="sdk_gphone",
        sdkInt=36, targetSdk=37, lowRamTv=False, inputMode="dpad" if tv else "touch", refreshRateHz=59.94,
        fingerprint="test/sdk/fingerprint", apkSha256="a" * 64,
        densityDpi=420, viewportWidthPx=1080, viewportHeightPx=2400, animationScale=1,
        frameCount=200, invalidFrameReports=0, droppedFrames=0, firstDrawFrames=0,
        overrunCount=1, missedDeadlineFraction=1 / 200, totalMsMax=12,
        thermalStatusBefore="NONE", thermalStatusAfter="LIGHT", allocatedBytes=8000,
        allocatedBytesPerFrame=40, pssKb=100000, coldPssKb=90000, pssDeltaKb=10000,
        itemCount=120, warmupFrames=20, dragFrames=120, topZMatchesCenter=True, flingSettled=True,
        scrollDistancePx=6200,
    )
    if engine == "compose-native":
        row.update(entryCount=0, recompositionCount=0)
    if scenario == bench32.TV:
        accepted = 50 if engine == "views" else 100
        if engine == "views":
            del row["itemCount"]
        else:
            row["itemCount"] = 6 if arm == "shelves" else 600
        row.update(repeatCount=100, focusMoves=accepted, focusLossCount=0, pageAdvanced=True,
                   lastRepeatedIndex=accepted * (3 if arm == "grid" else 1), pivotErrorPx=0,
                   beyondBoundsRemeasureCount=4,
                   keyEventToFocusSettleMsP50=17, keyEventToFocusSettleMsP95=32,
                   restoreCount=5 if arm == "shelves" else 0, arrVoteHz=None)
    elif scenario == bench32.CAROUSEL:
        shader = arm.endswith("-agsl")
        row.update(itemCount=60, warmupFrames=18, dragFrames=96, heroExpanded=True,
                   symmetricPreviews=True, focalErrorPx=0, shaderInstanceCount=int(shader),
                   agslMaskActive=shader, agslMaskEnabled=shader)
    elif scenario == bench32.DECK:
        row.update(itemCount=60, cycleCount=10, dismissCount=10, undoCount=10, dragFrames=380,
                   topIndex=0, residualOffsetPx=0, allocatedBytesPerCycle=800)
    elif scenario == bench32.CORE:
        tracked = arm.endswith("-tracked")
        row.update(itemCount=10000, scrollFrames=180, scrollDistancePx=8460, trackersAttached=tracked,
                   trackerWindowMeasured=True, viewabilityEvents=20 if tracked else 0,
                   playbackIndex=50 if tracked else None,
                   jumpCount=3, flingCount=3, maxJumpFrames=1)
    elif scenario == bench32.GALLERY:
        row.update(itemCount=11000, scrollFrames=180, scrollDistancePx=8460, reflowCount=2,
                   anchorDriftPx=0, unchangedTileLayouts=0)
    for phase in ("totalMs", "gpuMs", "drawMs", "layoutMeasureMs"):
        row.update({phase + "P50": 3.0, phase + "P95": 6.5, phase + "P99": 9.0})
    return row


class FakeDevice:
    command = ["adb", "-s", "emulator-test"]
    serial = "emulator-test"

    def __init__(self):
        self.commands = []
        self.emitted = []
        self.overrides = {}
        self.invalid = {}
        self.omit = set()
        self.launch = None
        self.digest = "a" * 64
        self.tracker_cost = 0
        self.process = mock.Mock()
        self.process.poll.return_value = None

    @contextmanager
    def logs(self, command):
        assert command == self.command
        self.reader = io.BytesIO()
        yield self.process, self.reader

    def write(self, text):
        pos = self.reader.tell()
        self.reader.seek(0, 2)
        self.reader.write((text + "\n").encode())
        self.reader.seek(pos)

    def run(self, *args, timeout=90):
        self.commands.append(args)
        assert 0 < timeout <= 90
        cmd = " ".join(args)
        if cmd in self.overrides:
            return self.overrides[cmd]
        if args[:2] == ("shell", "getprop"):
            return {"ro.product.model": "sdk_gphone", "ro.kernel.qemu": "1",
                    "ro.build.version.sdk": "36", "ro.build.fingerprint": "test/sdk/fingerprint"}[args[2]]
        if args[:3] == ("shell", "pm", "path"):
            return "package:/data/app/~~Test-3==/app/base.apk"
        if args[:2] == ("shell", "sha256sum"):
            return self.digest + "  " + args[2]
        if args[:3] == ("shell", "am", "force-stop"):
            return ""
        if args[:2] == ("shell", "log"):
            self.write(args[-1])
            return ""
        if args[:3] == ("shell", "am", "start"):
            if isinstance(self.launch, Exception):
                raise self.launch
            if self.launch:
                return self.launch

            def value(name):
                return args[args.index(name) + 1]

            engine = "compose-native" if ".compose/" in value("-n") else "views"
            token = value("token")
            step = dict(engine=engine, scenario=value("scenario"), arm=value("arm"),
                        block=int(value("block")), orderIndex=int(value("order_index")))
            row = sample(step, token)
            if step["arm"] == "grid-tracked":
                row["allocatedBytes"] += self.tracker_cost * row["frameCount"]
                row["allocatedBytesPerFrame"] += self.tracker_cost
            row.update(self.invalid)
            for key in self.omit:
                del row[key]
            self.emitted.append(row)
            self.write("BENCH32_ACTIVE " + token)
            self.write("BENCH32_RESULT " + token + " " + json.dumps(row))
            return "Status: ok\nActivity: " + value("-n")
        return {
            "get-state": "device", "shell pm list features": "feature:android.hardware.touchscreen",
            "shell dumpsys power": "mWakefulness=Awake", "shell dumpsys trust": "deviceLocked=0",
            "shell dumpsys window policy": "KeyguardServiceDelegate showing=false",
            "shell dumpsys window": "Display #0 mInTouchMode=true",
        }[cmd]


class RunnerTest(unittest.TestCase):
    def setUp(self):
        self.fake = FakeDevice()
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.path = Path(self.directory.name) / "out.jsonl"

    def invoke(self, *args):
        self.err = io.StringIO()
        with mock.patch.object(bench32.suite, "AdbDevice", return_value=self.fake) as create, \
                mock.patch.object(bench32.suite, "_live_suite_log", self.fake.logs), \
                redirect_stdout(io.StringIO()), redirect_stderr(self.err):
            status = bench32.main(["run", "--serial", self.fake.serial, "--output", str(self.path), *args])
        if create.called:
            create.assert_called_once_with(self.fake.serial)
        return status

    def test_plan_covers_both_profiles_and_passes_real_comparison_grouping(self):
        seen = set()
        for mode in ("touch", "dpad"):
            plan = bench32.plan(mode)
            seen.update(step["scenario"] for step in plan)
            groups = {}
            for step in plan:
                groups.setdefault((step["engine"], step["scenario"], step["arm"]), []).append(step)
            self.assertEqual(5, len({step["block"] for step in plan}))
            for (engine, scenario, arm), trials in groups.items():
                indices = [step["orderIndex"] for step in trials]
                if scenario == bench32.CORE:
                    self.assertEqual("compose-native", engine)
                if scenario == bench32.CORE or scenario == bench32.CAROUSEL and engine == "views":
                    self.assertEqual(([1, 2] if arm.endswith(("-tracked", "-agsl")) else [0, 3]) * 5, indices)
                else:
                    self.assertEqual([0, 1, 2, 3] * 5, indices)
            records = [sample(step, str(index)) for index, step in enumerate(plan)]
            for row in records:
                row["inputMode"] = mode
            compare_baseline.android_runs(records)
        self.assertEqual(set(compare_baseline.SCENARIOS), seen)

    def test_plan_rejects_unavailable_duplicate_and_ambiguous_filters(self):
        for kwargs in ({"blocks": 0}, {"blocks": 4}, {"scenarios": [bench32.TV]},
                       {"scenarios": [bench32.CORE], "engine": "views"},
                       {"scenarios": [bench32.DECK] * 2}, {"scenarios": ["wrong"]}):
            with self.subTest(kwargs=kwargs), self.assertRaises(ValueError):
                bench32.plan("touch", **kwargs)
        with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            bench32.main(["run", "--input-mode", "touch", "--output", "missing-serial"])

    def test_cold_installed_apks_full_blocks_tokens_and_comparable_metadata(self):
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.COVER),
                         self.err.getvalue())
        rows = compare_baseline.read_android(self.path)
        self.assertEqual(40, len(rows))
        self.assertEqual(40, len({row["trialId"] for row in rows}))
        compare_baseline.android_runs(rows)
        self.assertEqual({"views", "compose-native"}, {row["engine"] for row in rows})
        for row in rows:
            self.assertEqual("a" * 64, row["apkSha256"])
            self.assertEqual("test/sdk/fingerprint", row["fingerprint"])
            self.assertEqual(59.94, row["refreshRateHz"])
        launches = [cmd for cmd in self.fake.commands if cmd[:3] == ("shell", "am", "start")]
        self.assertEqual(40, len(launches))
        for launch in launches:
            self.assertEqual("--ei", launch[launch.index("block") - 1])
            self.assertEqual("--ez", launch[launch.index("warmup") - 1])
            self.assertIn(launch[launch.index("-n") + 1], bench32.COMPONENTS.values())

    def test_smoke_rejects_missing_drag_travel_and_rounds_half_pixels_up(self):
        # At 200 dpi an 18 dp scroll step is 22.5 px, rounded to 23 px.
        for engine, distance in (("views", 4140), ("compose-native", 3960)):
            self.fake.invalid = dict(densityDpi=200, scrollDistancePx=distance - 1)
            with self.subTest(engine=engine):
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke",
                                                "--scenario", bench32.GALLERY, "--engine", engine))
                self.assertIn("scrollDistancePx", self.err.getvalue())
                self.assertFalse(self.path.exists())
                row = sample(dict(engine=engine, scenario=bench32.GALLERY, arm="masonry"), "trial")
                bench32.check_outcome(dict(row, densityDpi=200, scrollDistancePx=distance))

    def test_tv_rejects_skipped_cards_even_if_every_accepted_press_moved_focus(self):
        for engine, accepted in (("views", 50), ("compose-native", 100)):
            row = dict(engine=engine, arm="carousel", scenario=bench32.TV, repeatCount=100,
                       focusMoves=accepted, focusLossCount=0, pageAdvanced=True,
                       restoreCount=0, pivotErrorPx=0, lastRepeatedIndex=accepted)
            bench32.check_outcome(row)
            with self.subTest(engine=engine), self.assertRaises(ValueError):
                bench32.check_outcome({**row, "lastRepeatedIndex": accepted + 1})

    def test_tv_allows_only_the_matched_binary32_rounding_of_a_sixty_hz_panel(self):
        measured = 60.0 + 2 ** -18
        row = dict(engine="views", arm="list", scenario=bench32.TV, repeatCount=100, focusMoves=50,
                   lastRepeatedIndex=50,
                   focusLossCount=0, pageAdvanced=True, restoreCount=0, pivotErrorPx=0,
                   refreshRateHz=measured, arrVoteHz=measured)
        bench32.check_outcome(row)
        bench32.check_outcome({**row, "arrVoteHz": 60.000004})
        for vote, panel in ((measured, 60), (60.001, 60.001), (90, 90), (-4, measured)):
            with self.subTest(vote=vote, panel=panel), self.assertRaises(ValueError):
                bench32.check_outcome({**row, "arrVoteHz": vote, "refreshRateHz": panel})

    def test_dpad_smoke_runs_each_arm_once_and_is_not_comparable(self):
        self.fake.overrides.update({
            "shell pm list features": "feature:android.hardware.type.television",
            "shell dumpsys window": "Display #0 mInTouchMode=false",
        })
        self.assertEqual(0, self.invoke("--input-mode", "dpad", "--scenario", bench32.TV,
                                        "--smoke"), self.err.getvalue())
        rows = compare_baseline.read_android(self.path)
        self.assertEqual(8, len(rows))
        with self.assertRaises(ValueError):
            compare_baseline.android_runs(rows)

    def test_physical_tracker_budget_retains_valid_trials_but_fails_after_capture(self):
        self.fake.overrides["shell getprop ro.kernel.qemu"] = "0"
        self.fake.overrides["shell getprop ro.product.model"] = "phone"
        self.fake.invalid = dict(deviceModel="phone", environment="physical-hardware")
        self.fake.tracker_cost = 129
        self.assertEqual(1, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE),
                         self.err.getvalue())
        self.assertIn("grid", self.err.getvalue())
        self.assertIn("129", self.err.getvalue())
        self.assertEqual(60, len(compare_baseline.read_android(self.path)))

    def test_emulator_smoke_does_not_claim_hardware_budget(self):
        self.fake.tracker_cost = 10000
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE,
                                        "--smoke"), self.err.getvalue())
        self.assertEqual(6, len(compare_baseline.read_android(self.path)))
        self.assertNotIn("trackerOverheadBytesPerFrame", self.err.getvalue())
        self.assertNotIn("lifetime", self.err.getvalue())

    def test_old_core_apks_disclose_lifetime_activity_during_capture(self):
        self.fake.omit.add("trackerWindowMeasured")
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE,
                                        "--smoke"), self.err.getvalue())
        self.assertIn("lifetime", self.err.getvalue())

    def test_smoke_rejects_inconsistent_tracker_windows(self):
        original = sample

        def mixed_sample(step, token):
            row = original(step, token)
            if row["trackersAttached"]:
                del row["trackerWindowMeasured"]
            return row

        with mock.patch(__name__ + ".sample", mixed_sample):
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE, "--smoke"))
        self.assertIn("trackerWindowMeasured", self.err.getvalue())
        self.assertFalse(self.path.exists())

    def test_emulated_full_runs_report_tracker_cost_without_a_hardware_verdict(self):
        self.fake.tracker_cost = 129
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE),
                         self.err.getvalue())
        self.assertIn("INFO compose-native/compose-native-core-10k/grid-tracked", self.err.getvalue())
        self.assertIn("trackerOverheadBytesPerFrame=129", self.err.getvalue())

    def test_core_rejects_trackers_that_did_not_observe_any_items_and_recompositions(self):
        for invalid in ({"viewabilityEvents": 0}, {"recompositionCount": 1}, {"itemCount": 10},
                        {"trackerWindowMeasured": False}, {"playbackIndex": None}):
            self.fake = FakeDevice()
            self.fake.invalid = invalid
            with self.subTest(invalid=invalid):
                self.path = self.path.with_name(next(iter(invalid)) + ".jsonl")
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE,
                                                "--smoke"), self.err.getvalue())
                self.assertFalse(self.path.exists())

    def test_low_ram_tv_budget_counts_peak_only_on_full_physical_runs(self):
        self.fake.overrides.update({
            "shell getprop ro.kernel.qemu": "0", "shell getprop ro.product.model": "Television",
            "shell pm list features": "feature:android.hardware.type.television",
            "shell dumpsys window": "Display #0 mInTouchMode=false",
        })
        self.fake.invalid = dict(deviceModel="Television", environment="physical-hardware",
                                 lowRamTv=True, pssKb=122881, pssDeltaKb=32881)
        self.assertEqual(1, self.invoke("--input-mode", "dpad", "--scenario", bench32.TV),
                         self.err.getvalue())
        self.assertIn("122881", self.err.getvalue())
        self.assertEqual(160, len(compare_baseline.read_android(self.path)))

    def test_bad_rows_abort_before_publishing_and_never_change_device_settings(self):
        for bad in ({"schemaVersion": 1}, {"trialId": "stale"}, {"engine": "unknown"},
                    {"orderIndex": False}, {"warmup": 0}, {"environment": "physical-hardware"},
                    {"scenarioValid": False}, {"frameCount": 0}, {"invalidFrameReports": 1},
                    {"droppedFrames": 1}, {"gpuMsP95": None}, {"layoutMeasureMsP99": 0},
                    {"thermalStatusAfter": "SEVERE"}, {"inputMode": "dpad"}, {"refreshRateHz": 90},
                    {"allocatedBytes": None}, {"pssKb": 0}, {"topZMatchesCenter": False},
                    {"missedDeadlineFraction": 0}, {"totalMsMax": 8}, {"firstDrawFrames": False}):
            with self.subTest(bad=bad):
                self.fake = FakeDevice()
                self.fake.invalid = bad
                self.path = self.path.with_name(next(iter(bad)) + ".jsonl")
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke",
                                                "--scenario", bench32.COVER), self.err.getvalue())
                self.assertFalse(self.path.exists())
                self.assertEqual(1, len(self.fake.emitted))
                self.assertFalse(any("settings" in args or "install" in args for args in self.fake.commands))

    def test_dropped_grid_report_excludes_even_the_completed_list_blocks(self):
        original = sample

        def drop_during_grid(step, token):
            row = original(step, token)
            if len(self.fake.emitted) == 26:
                row["droppedFrames"] = 2
            return row

        args = ("--input-mode", "touch", "--scenario", bench32.CORE)
        with mock.patch(__name__ + ".sample", drop_during_grid):
            self.assertEqual(2, self.invoke(*args), self.err.getvalue())
        self.assertIn("droppedFrames", self.err.getvalue())
        self.assertEqual(27, len(self.fake.emitted))
        self.assertEqual("grid-tracked", self.fake.emitted[-1]["arm"])
        self.assertFalse(self.path.exists())
        self.assertNotIn("trackerOverheadBytesPerFrame", self.err.getvalue())

        rejected = {row["trialId"] for row in self.fake.emitted}
        self.assertEqual(0, self.invoke(*args), self.err.getvalue())
        accepted = compare_baseline.read_android(self.path)
        self.assertEqual(60, len(accepted))
        self.assertTrue(rejected.isdisjoint(row["trialId"] for row in accepted))

    def test_preflight_fails_before_launch_on_missing_apk_or_wrong_device_state(self):
        for key, value in (("get-state", "offline"), ("shell dumpsys power", "mWakefulness=Asleep"),
                           ("shell dumpsys window", "mInTouchMode=false"),
                           ("shell pm list features", "feature:android.hardware.type.television"),
                           ("shell pm path mobi.parchment.benchmark", ""),
                           ("shell pm path mobi.parchment.benchmark", "package:/data/app/bad;no/base.apk")):
            with self.subTest(key=key):
                self.fake.overrides = {key: value}
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke"))
                self.assertFalse(self.fake.emitted)
                self.assertFalse(self.path.exists())
        self.path.write_text("existing", encoding="utf-8")
        self.assertEqual(2, self.invoke("--input-mode", "touch"))
        self.assertEqual("existing", self.path.read_text(encoding="utf-8"))

    def test_marker_requires_order_exact_token_and_strict_json_even_with_fragmented_lines(self):
        def read(*chunks):
            reader = mock.Mock()
            reader.readline.side_effect = [x.encode() for x in chunks] + [b""]
            proc = mock.Mock()
            proc.poll.return_value = 1
            return bench32.read_result(proc, reader, "abc", time.monotonic() + 1)
        active = "BENCH32_ACTIVE abc\n"
        prefix = "BENCH32_RESULT abc "
        self.assertEqual({"ok": 1}, read("BENCH32_RESULT abc2 {}\n", active,
                                         prefix, '{"ok":', "1}\n"))
        with self.assertRaisesRegex(RuntimeError, "^FAILED abc$"):
            read("FAILED abc private error\n")
        with self.assertRaisesRegex(RuntimeError, "^FAILED abc report$"):
            read("FAILED abc report\n")
        for parts in ((prefix + "{}\n",), (active, active), ("FAILED abc bad\n",),
                      (active, prefix + '{"x":1,"x":2}\n'), (active, prefix + '{"x":NaN}\n'),
                      (active, prefix + "[]\n"), (active, prefix + "{truncated")):
            with self.subTest(parts=parts), self.assertRaises((RuntimeError, ValueError)):
                read(*parts)
        with self.assertRaisesRegex(RuntimeError, "timed out"):
            bench32.read_result(None, None, "abc", 0)

    def test_workload_invariants_and_tracker_pairing_are_checked_even_if_apk_reports_valid(self):
        for scenario, arm, expected, invalid in (
            (bench32.CAROUSEL, "phone-agsl", dict(symmetricPreviews=True, focalErrorPx=1,
             dragFrames=96, agslMaskActive=True, agslMaskEnabled=True, shaderInstanceCount=1),
             {"shaderInstanceCount": 3}),
            (bench32.GALLERY, "justified", dict(scrollFrames=180, reflowCount=2, itemCount=11000,
             anchorDriftPx=2, unchangedTileLayouts=0), {"anchorDriftPx": 3}),
            (bench32.CORE, "pattern-tracked", dict(scrollFrames=180, trackersAttached=True,
             jumpCount=3, flingCount=3, maxJumpFrames=1), {"trackersAttached": False}),
            (bench32.DECK, "deck", dict(cycleCount=10, dismissCount=10, undoCount=10, dragFrames=380,
             topIndex=0, residualOffsetPx=0.0), {"residualOffsetPx": 1.5}),
        ):
            with self.subTest(scenario=scenario):
                step = dict(engine="compose-native" if scenario == bench32.CORE else "views",
                            scenario=scenario, arm=arm, block=0, orderIndex=0)
                row = sample(step, "abc")
                row.update(expected)
                bench32.check_outcome(row)
                row.update(invalid)
                with self.assertRaises(ValueError):
                    bench32.check_outcome(row)

    def test_abort_on_installed_apk_or_device_changes_between_trials(self):
        original = bench32.run_trial

        def take_then_replace(device, step, token, timeout):
            row = original(device, step, token, timeout)
            if len(device.emitted) == 1:
                device.digest = "b" * 64
            return row

        with mock.patch.object(bench32, "run_trial", side_effect=take_then_replace):
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--scenario", bench32.COVER))
        self.assertIn("APK changed", self.err.getvalue())
        self.assertFalse(self.path.exists())
        self.fake = FakeDevice()
        self.fake.invalid = {"refreshRateHz": 60}
        self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--refresh-rate", "120",
                                        "--scenario", bench32.COVER))
        self.assertIn("120 Hz", self.err.getvalue())
        self.assertFalse(self.path.exists())

    def test_invalid_trials_cannot_smuggle_zero_durations_pss_drift_or_clipped_gallery(self):
        for bad in ({"totalMsP50": 0}, {"pssDeltaKb": -99}, {"allocatedBytesPerFrame": 900},
                    {"lowRamTv": True}):
            with self.subTest(bad=bad):
                self.fake = FakeDevice()
                self.fake.invalid = bad
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke",
                                                "--scenario", bench32.COVER))
                self.assertFalse(self.path.exists())
        self.fake = FakeDevice()
        self.fake.invalid = dict(viewportWidthPx=720, scrollFrames=180, reflowCount=2, itemCount=11000,
                                 anchorDriftPx=2, unchangedTileLayouts=0)
        self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke",
                                        "--scenario", bench32.GALLERY, "--engine", "views"))
        self.assertFalse(self.path.exists())

    def test_failed_launch_and_timeout_use_exit_two(self):
        for failure in ("Error: private launch detail", subprocess.TimeoutExpired(["adb", "private"], 1)):
            self.fake = FakeDevice()
            self.fake.launch = failure
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke"))
            self.assertNotIn("private", self.err.getvalue())
            self.assertFalse(self.path.exists())
            self.assertEqual(("shell", "am", "force-stop", bench32.suite.PACKAGE), self.fake.commands[-1])


if __name__ == "__main__":
    unittest.main()
