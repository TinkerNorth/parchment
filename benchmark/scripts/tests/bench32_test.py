#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Host-only tests for the installed candidate workload runner (bench32.py)."""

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

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import bench32  # noqa: E402
import compare_baseline  # noqa: E402
from tests.test_helpers import make_bench32_sample  # noqa: E402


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
            row = make_bench32_sample(step, token)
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

    def test_plan_covers_both_profiles_views_skip_and_cli_plan_output(self):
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
            records = [make_bench32_sample(step, str(index)) for index, step in enumerate(plan)]
            for row in records:
                row["inputMode"] = mode
            compare_baseline.android_runs(records)
        self.assertEqual(set(compare_baseline.SCENARIOS), seen)

        # Views-only touch plan omits compose-native CORE scenario cleanly.
        views_touch = bench32.plan("touch", engine="views", smoke=True)
        self.assertNotIn(bench32.CORE, {s["scenario"] for s in views_touch})

        # CLI plan subcommand emits valid JSON steps.
        out = io.StringIO()
        with redirect_stdout(out):
            self.assertEqual(0, bench32.main(["plan", "--input-mode", "dpad", "--smoke"]))
        self.assertGreater(len(json.loads(out.getvalue())), 0)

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

    def test_smoke_rejects_missing_drag_travel_and_rounds_half_pixels_up(self):
        for engine, distance in (("views", 4140), ("compose-native", 3960)):
            self.fake.invalid = dict(densityDpi=200, scrollDistancePx=distance - 1)
            with self.subTest(engine=engine):
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke",
                                                "--scenario", bench32.GALLERY, "--engine", engine))
                self.assertIn("scrollDistancePx", self.err.getvalue())
                self.assertFalse(self.path.exists())
                row = make_bench32_sample(dict(engine=engine, scenario=bench32.GALLERY, arm="masonry"), "trial")
                bench32.check_outcome(dict(row, densityDpi=200, scrollDistancePx=distance))

    def test_tv_rejects_skipped_cards_and_validates_binary32_sixty_hz_rounding(self):
        for engine, accepted in (("views", 50), ("compose-native", 100)):
            row = dict(engine=engine, arm="carousel", scenario=bench32.TV, repeatCount=100,
                       focusMoves=accepted, focusLossCount=0, pageAdvanced=True,
                       restoreCount=0, pivotErrorPx=0, lastRepeatedIndex=accepted)
            bench32.check_outcome(row)
            with self.subTest(engine=engine), self.assertRaises(ValueError):
                bench32.check_outcome({**row, "lastRepeatedIndex": accepted + 1})

        measured = 60.0 + 2 ** -18
        row = dict(engine="views", arm="list", scenario=bench32.TV, repeatCount=100, focusMoves=50,
                   lastRepeatedIndex=50, focusLossCount=0, pageAdvanced=True, restoreCount=0, pivotErrorPx=0,
                   refreshRateHz=measured, arrVoteHz=measured)
        bench32.check_outcome(row)
        bench32.check_outcome({**row, "arrVoteHz": 60.000004})
        for vote, panel in ((measured, 60), (60.001, 60.001), (90, 90), (-4, measured)):
            with self.subTest(vote=vote, panel=panel), self.assertRaises(ValueError):
                bench32.check_outcome({**row, "arrVoteHz": vote, "refreshRateHz": panel})

    def test_dpad_smoke_and_budget_enforcement(self):
        self.fake.overrides.update({
            "shell pm list features": "feature:android.hardware.type.television",
            "shell dumpsys window": "Display #0 mInTouchMode=false",
        })
        self.assertEqual(0, self.invoke("--input-mode", "dpad", "--scenario", bench32.TV, "--smoke"), self.err.getvalue())
        rows = compare_baseline.read_android(self.path)
        self.assertEqual(8, len(rows))
        with self.assertRaises(ValueError):
            compare_baseline.android_runs(rows)

        # Physical tracker budget failure retains valid trials and exits 1.
        self.fake = FakeDevice()
        self.fake.overrides["shell getprop ro.kernel.qemu"] = "0"
        self.fake.overrides["shell getprop ro.product.model"] = "phone"
        self.fake.invalid = dict(deviceModel="phone", environment="physical-hardware")
        self.fake.tracker_cost = 129
        self.path = self.path.with_name("phys-core.jsonl")
        self.assertEqual(1, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE), self.err.getvalue())
        self.assertIn("129", self.err.getvalue())
        self.assertEqual(60, len(compare_baseline.read_android(self.path)))

        # Low-RAM TV peak budget fails full physical run.
        self.fake = FakeDevice()
        self.fake.overrides.update({
            "shell getprop ro.kernel.qemu": "0", "shell getprop ro.product.model": "Television",
            "shell pm list features": "feature:android.hardware.type.television",
            "shell dumpsys window": "Display #0 mInTouchMode=false",
        })
        self.fake.invalid = dict(deviceModel="Television", environment="physical-hardware",
                                 lowRamTv=True, pssKb=122881, pssDeltaKb=32881)
        self.path = self.path.with_name("tv-full.jsonl")
        self.assertEqual(1, self.invoke("--input-mode", "dpad", "--scenario", bench32.TV), self.err.getvalue())
        self.assertEqual(160, len(compare_baseline.read_android(self.path)))

    def test_emulator_smoke_legacy_tracker_disclosure_and_core_validations(self):
        self.fake.tracker_cost = 10000
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE, "--smoke"), self.err.getvalue())
        self.assertNotIn("trackerOverheadBytesPerFrame", self.err.getvalue())
        self.assertNotIn("lifetime", self.err.getvalue())

        self.fake = FakeDevice()
        self.fake.omit.add("trackerWindowMeasured")
        self.path = self.path.with_name("old-core.jsonl")
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE, "--smoke"), self.err.getvalue())
        self.assertIn("lifetime", self.err.getvalue())

        original = make_bench32_sample

        def mixed_sample(step, token):
            row = original(step, token)
            if row["trackersAttached"]:
                del row["trackerWindowMeasured"]
            return row

        self.fake = FakeDevice()
        self.path = self.path.with_name("mixed-core.jsonl")
        with mock.patch(__name__ + ".make_bench32_sample", mixed_sample):
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE, "--smoke"))
        self.assertIn("trackerWindowMeasured", self.err.getvalue())

        self.fake = FakeDevice()
        self.fake.tracker_cost = 129
        self.path = self.path.with_name("emu-full.jsonl")
        self.assertEqual(0, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE), self.err.getvalue())
        self.assertIn("INFO compose-native/compose-native-core-10k/grid-tracked", self.err.getvalue())

        for invalid in ({"viewabilityEvents": 0}, {"recompositionCount": 1}, {"itemCount": 10},
                        {"trackerWindowMeasured": False}, {"playbackIndex": None}):
            self.fake = FakeDevice()
            self.fake.invalid = invalid
            self.path = self.path.with_name(next(iter(invalid)) + ".jsonl")
            with self.subTest(invalid=invalid):
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--scenario", bench32.CORE, "--smoke"))
                self.assertFalse(self.path.exists())

    def test_bad_rows_and_dropped_grid_report_abort_before_publishing(self):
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
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--scenario", bench32.COVER))
                self.assertFalse(self.path.exists())
                self.assertFalse(any("settings" in args or "install" in args for args in self.fake.commands))

        original = make_bench32_sample

        def drop_during_grid(step, token):
            row = original(step, token)
            if len(self.fake.emitted) == 26:
                row["droppedFrames"] = 2
            return row

        self.fake = FakeDevice()
        self.path = self.path.with_name("drop-grid.jsonl")
        args = ("--input-mode", "touch", "--scenario", bench32.CORE)
        with mock.patch(__name__ + ".make_bench32_sample", drop_during_grid):
            self.assertEqual(2, self.invoke(*args))
        self.assertFalse(self.path.exists())
        rejected = {row["trialId"] for row in self.fake.emitted}
        self.assertEqual(0, self.invoke(*args), self.err.getvalue())
        accepted = compare_baseline.read_android(self.path)
        self.assertTrue(rejected.isdisjoint(row["trialId"] for row in accepted))

    def test_preflight_markers_polling_and_cleanup_error_paths(self):
        for key, value in (("get-state", "offline"), ("shell dumpsys power", "mWakefulness=Asleep"),
                           ("shell dumpsys window", "mInTouchMode=false"),
                           ("shell pm list features", "feature:android.hardware.type.television"),
                           ("shell pm path mobi.parchment.benchmark", ""),
                           ("shell pm path mobi.parchment.benchmark", "package:/data/app/bad;no/base.apk")):
            with self.subTest(key=key):
                self.fake.overrides = {key: value}
                self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke"))
                self.assertFalse(self.fake.emitted)
        self.path.write_text("existing", encoding="utf-8")
        self.assertEqual(2, self.invoke("--input-mode", "touch"))

        # Fragmented lines, polling sleep on empty chunk while alive, and invalid payloads.
        def read(*chunks, poll_values=(1,)):
            reader = mock.Mock()
            reader.readline.side_effect = [x.encode() for x in chunks] + [b""]
            proc = mock.Mock()
            proc.poll.side_effect = list(poll_values)
            return bench32.read_result(proc, reader, "abc", time.monotonic() + 1)

        active = "BENCH32_ACTIVE abc\n"
        prefix = "BENCH32_RESULT abc "
        with mock.patch.object(bench32.time, "sleep"):
            self.assertEqual({"ok": 1}, read("", "BENCH32_RESULT abc2 {}\n", active, prefix, '{"ok":', "1}\n", poll_values=(None,)))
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

        # run_trial immediate timeout during launch & force-stop failure during cleanup.
        step = {"engine": "views", "scenario": bench32.COVER, "arm": "coverflow", "block": 0, "orderIndex": 0}
        with self.assertRaisesRegex(RuntimeError, "timed out during launch"):
            bench32.run_trial(mock.Mock(command=["adb", "-s", "X"]), step, "tok", timeout=0.0)

        failing_stop_dev = mock.Mock(command=self.fake.command)
        failing_stop_dev.run.side_effect = ["", RuntimeError("boom"), subprocess.SubprocessError("cannot stop")]
        err = io.StringIO()
        with mock.patch.object(bench32.suite, "_live_suite_log", self.fake.logs), \
                redirect_stderr(err), self.assertRaisesRegex(RuntimeError, "boom"):
            bench32.run_trial(failing_stop_dev, step, "tok", timeout=10.0)
        self.assertIn("Could not stop", err.getvalue())

    def test_workload_invariants_apk_change_and_launch_failures(self):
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
                row = make_bench32_sample(step, "abc")
                row.update(expected)
                bench32.check_outcome(row)
                row.update(invalid)
                with self.assertRaises(ValueError):
                    bench32.check_outcome(row)

        original = bench32.run_trial

        def take_then_replace(device, step, token, timeout):
            row = original(device, step, token, timeout)
            if len(device.emitted) == 1:
                device.digest = "b" * 64
            return row

        with mock.patch.object(bench32, "run_trial", side_effect=take_then_replace):
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--scenario", bench32.COVER))
        self.assertIn("APK changed", self.err.getvalue())

        for bad in ({"totalMsP50": 0}, {"pssDeltaKb": -99}, {"allocatedBytesPerFrame": 900}, {"lowRamTv": True}):
            self.fake = FakeDevice()
            self.fake.invalid = bad
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--scenario", bench32.COVER))

        self.fake = FakeDevice()
        self.fake.invalid = dict(refreshRateHz=60)
        self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--refresh-rate", "120", "--scenario", bench32.COVER))

        self.fake = FakeDevice()
        self.fake.invalid = dict(viewportWidthPx=720, scrollFrames=180, reflowCount=2, itemCount=11000,
                                 anchorDriftPx=2, unchangedTileLayouts=0)
        self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke", "--scenario", bench32.GALLERY, "--engine", "views"))

        for failure in ("Error: private launch detail", subprocess.TimeoutExpired(["adb", "private"], 1)):
            self.fake = FakeDevice()
            self.fake.launch = failure
            self.assertEqual(2, self.invoke("--input-mode", "touch", "--smoke"))
            self.assertNotIn("private", self.err.getvalue())
            self.assertEqual(("shell", "am", "force-stop", bench32.suite.PACKAGE), self.fake.commands[-1])

        # SubprocessError caught by main() maps cleanly to exit code 2 without leaking.
        with mock.patch.object(bench32, "capture", side_effect=subprocess.SubprocessError("adb broke")), \
                redirect_stderr(io.StringIO()) as err:
            self.assertEqual(2, bench32.main(["run", "--input-mode", "touch", "--serial", "S", "--output", str(self.path)]))
            self.assertIn("adb command failed", err.getvalue())


if __name__ == "__main__":
    unittest.main()
