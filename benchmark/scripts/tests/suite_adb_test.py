#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for suite_adb and suite CLI run-android execution paths."""

from contextlib import contextmanager, redirect_stderr, redirect_stdout
import io
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import suite  # noqa: E402
import suite_adb  # noqa: E402
from tests.test_helpers import FakeSuiteAdbDevice, make_android_record  # noqa: E402


class AdbDeviceAndLogcatTests(unittest.TestCase):
    def test_adb_device_resolves_binary_and_runs_commands(self):
        with mock.patch.object(suite_adb.shutil, "which", return_value="/usr/bin/adb"):
            device = suite_adb.AdbDevice("SER1")
            self.assertEqual(device.executable, "/usr/bin/adb")
            self.assertEqual(device.command, ["/usr/bin/adb", "-s", "SER1"])

        with mock.patch.object(suite_adb.shutil, "which", return_value=None), \
                mock.patch.dict(suite_adb.os.environ, {"ANDROID_HOME": "/sdk"}, clear=False):
            device = suite_adb.AdbDevice("SER2")
            self.assertEqual(device.executable, "/sdk/platform-tools/adb")

        fake_completed = mock.Mock(stdout="  ok-output \n")
        with mock.patch.object(suite_adb.subprocess, "run", return_value=fake_completed) as run_mock:
            out = device.run("shell", "echo", "hi", timeout=15)
        self.assertEqual(out, "ok-output")
        run_mock.assert_called_once_with(
            ["/sdk/platform-tools/adb", "-s", "SER2", "shell", "echo", "hi"],
            check=True,
            capture_output=True,
            text=True,
            timeout=15,
        )

    def test_format_adb_command_handles_missing_command_and_serial(self):
        bare = mock.Mock(spec=[])
        self.assertEqual(suite_adb._format_adb_command(bare, ("shell", "id")), "adb shell id")

    def test_live_suite_log_terminates_and_kills_hung_process(self):
        # Clean exit after terminate()
        proc_ok = mock.Mock()
        proc_ok.poll.return_value = None
        proc_ok.wait.return_value = 0
        with mock.patch.object(suite_adb.subprocess, "Popen", return_value=proc_ok):
            with suite_adb._live_suite_log(["adb", "-s", "S"]) as (proc, reader):
                self.assertIs(proc, proc_ok)
                self.assertTrue(hasattr(reader, "readline"))
        proc_ok.terminate.assert_called_once()
        proc_ok.kill.assert_not_called()

        # Timeout on wait() triggers kill()
        proc_hung = mock.Mock()
        proc_hung.poll.return_value = None
        proc_hung.wait.side_effect = [subprocess.TimeoutExpired("logcat", 2), 0]
        with mock.patch.object(suite_adb.subprocess, "Popen", return_value=proc_hung):
            with suite_adb._live_suite_log(["adb", "-s", "S"]):
                pass
        proc_hung.terminate.assert_called_once()
        proc_hung.kill.assert_called_once()

        # Already-exited process skips terminate()
        proc_done = mock.Mock()
        proc_done.poll.return_value = 0
        with mock.patch.object(suite_adb.subprocess, "Popen", return_value=proc_done):
            with suite_adb._live_suite_log(["adb", "-s", "S"]):
                pass
        proc_done.terminate.assert_not_called()

    def test_await_suite_log_handles_fragments_polling_ready_result_and_timeout(self):
        proc = mock.Mock()
        proc.poll.return_value = None
        reader = mock.Mock()
        reader.readline.side_effect = [b"", b"READY-", b"tok1\n"]
        with mock.patch.object(suite_adb.time, "sleep"):
            self.assertIsNone(
                suite_adb._await_suite_log(proc, reader, "tok1", time.monotonic() + 5.0, ready=True)
            )

        reader2 = mock.Mock()
        reader2.readline.side_effect = [b'SUITE_RESULT tok2 {"p50Ms": 3.5}\n']
        self.assertEqual(
            suite_adb._await_suite_log(proc, reader2, "tok2", time.monotonic() + 5.0),
            {"p50Ms": 3.5},
        )

        with self.assertRaisesRegex(RuntimeError, "timed out"):
            suite_adb._await_suite_log(proc, io.BytesIO(b""), "tok3", 0.0)

    def test_run_android_trial_executes_cold_and_warm_paths(self):
        def run_case(run_kind):
            commands = []
            step = {
                "workload": "drag-reversal",
                "contentProfile": "fixed",
                "layoutDirection": "ltr",
                "fontScale": 1.0,
                "runKind": run_kind,
                "iteration": 0,
                "orderIndex": 0,
                "track": "candidate",
            }
            reader = io.BytesIO()
            log_proc = mock.Mock()
            log_proc.poll.return_value = None

            @contextmanager
            def fake_log(_cmd):
                yield log_proc, reader

            class TrialDevice:
                command = ["adb", "-s", "SER"]

                def run(self, *args, timeout=90):
                    commands.append(args)
                    pos = reader.tell()
                    reader.seek(0, 2)
                    if args[:2] == ("shell", "log"):
                        reader.write((args[-1] + "\n").encode())
                    elif args[:3] == ("shell", "am", "start"):
                        tok = args[args.index("token") + 1]
                        reader.write(f'SUITE_RESULT {tok} {{"artifactTrack":"candidate"}}\n'.encode())
                    reader.seek(pos)
                    return ""

            with mock.patch.object(suite_adb, "_live_suite_log", side_effect=fake_log):
                return suite_adb._run_android_trial(TrialDevice(), step, motion_mode="real-motion"), commands

        for run_kind, expect_stop in (("cold", True), ("warm", False)):
            with self.subTest(run_kind=run_kind):
                row, commands = run_case(run_kind)
                self.assertEqual(row, {"artifactTrack": "candidate"})
                has_stop = any(cmd[:3] == ("shell", "am", "force-stop") for cmd in commands)
                self.assertEqual(has_stop, expect_stop)


class SettingsAndScreenReadinessTests(unittest.TestCase):
    def test_animation_scale_and_refresh_rate_contexts_and_partial_failures(self):
        commands = []

        class FlakyAnimDevice:
            def run(self, *args, timeout=90):
                commands.append(args)
                if args[:3] == ("shell", "settings", "get"):
                    return "0.5"
                if args == ("shell", "settings", "put", "global", "transition_animation_scale", "1.0"):
                    raise RuntimeError("transient adb failure")
                return ""

        with self.assertRaises(RuntimeError):
            with suite.configured_animation_scale(FlakyAnimDevice(), "real-motion"):
                pass
        restored = [c for c in commands if c[:4] == ("shell", "settings", "put", "global") and c[-1] == "0.5"]
        self.assertTrue(any(c[4] == "window_animation_scale" for c in restored))

        rate_cmds = []

        class MockRateDevice:
            def run(self, *args, timeout=90):
                rate_cmds.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "120.0"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "null"
                return ""

        with suite.configured_refresh_rate(MockRateDevice(), 60) as desired:
            self.assertEqual(desired, "60.0")
        self.assertIn(("shell", "settings", "put", "system", "peak_refresh_rate", "120.0"), rate_cmds)
        self.assertIn(("shell", "settings", "delete", "system", "min_refresh_rate"), rate_cmds)

        noop_cmds = []

        class NoopDevice:
            def run(self, *args, timeout=90):
                noop_cmds.append(args)
                return ""

        with suite.configured_refresh_rate(NoopDevice(), None) as desired_none:
            self.assertIsNone(desired_none)
        self.assertEqual(noop_cmds, [])

        with self.assertRaises(ValueError):
            with suite.configured_refresh_rate(NoopDevice(), 90):
                pass

    def test_refresh_rate_partial_write_failures(self):
        commands = []

        class FlakyDevice:
            def run(self, *args, timeout=90):
                commands.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "null"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "60.0"
                if args == ("shell", "settings", "put", "system", "min_refresh_rate", "120.0"):
                    raise RuntimeError("transient adb failure")
                return ""

        with self.assertRaises(RuntimeError):
            with suite.configured_refresh_rate(FlakyDevice(), 120):
                pass
        self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), commands)
        self.assertIn(("shell", "settings", "put", "system", "min_refresh_rate", "60.0"), commands)

        first_fail_commands = []

        class FirstPutFailsDevice:
            def run(self, *args, timeout=90):
                first_fail_commands.append(args)
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return ""
                if args == ("shell", "settings", "put", "system", "peak_refresh_rate", "60.0"):
                    raise RuntimeError("first put failed")
                return ""

        with self.assertRaises(RuntimeError):
            with suite.configured_refresh_rate(FirstPutFailsDevice(), 60):
                pass
        self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), first_fail_commands)
        self.assertFalse(any("min_refresh_rate" in cmd for cmd in first_fail_commands))

    def test_settings_disconnect_cleanup_and_error_precedence(self):
        attempts = []

        class DisconnectDevice:
            def __init__(self):
                self.serial = "PIXEL8SERIAL"
                self.command = ["adb", "-s", self.serial]
                self.disconnected = False

            def run(self, *args, timeout=90):
                attempts.append(args)
                if args == ("shell", "settings", "get", "global", "window_animation_scale"):
                    return "1.0"
                if args == ("shell", "settings", "get", "global", "transition_animation_scale"):
                    return "0.5"
                if args == ("shell", "settings", "get", "global", "animator_duration_scale"):
                    return "null"
                if args == ("shell", "settings", "get", "system", "peak_refresh_rate"):
                    return "120.0"
                if args == ("shell", "settings", "get", "system", "min_refresh_rate"):
                    return "null"
                if self.disconnected:
                    raise subprocess.CalledProcessError(1, self.command + list(args), stderr="not found")
                return ""

        device = DisconnectDevice()
        stderr = io.StringIO()
        with redirect_stderr(stderr), self.assertRaises(RuntimeError) as root_ctx:
            with suite.configured_animation_scale(device, "ci-deterministic"), \
                    suite.configured_refresh_rate(device, 60):
                device.disconnected = True
                raise RuntimeError("root failure")
        self.assertEqual(str(root_ctx.exception), "root failure")
        self.assertIn("adb -s PIXEL8SERIAL shell settings put system peak_refresh_rate 120.0", stderr.getvalue())

        # Clean body with cleanup failure surfaces inner failure and still restores all settings.
        inner_failure = subprocess.CalledProcessError(1, ["adb"], stderr="offline")
        clean_attempts = []

        class PartialDisconnectDevice:
            def __init__(self):
                self.serial = "PIXEL8SERIAL"
                self.command = ["adb", "-s", self.serial]
                self.in_cleanup = False

            def run(self, *args, timeout=90):
                clean_attempts.append(args)
                if args[:4] == ("shell", "settings", "get", "global"):
                    return "1.0" if args[4] != "animator_duration_scale" else "null"
                if args[:4] == ("shell", "settings", "get", "system"):
                    return "120.0" if args[4] == "peak_refresh_rate" else "null"
                if self.in_cleanup and args == ("shell", "settings", "put", "system", "peak_refresh_rate", "120.0"):
                    raise inner_failure
                if self.in_cleanup and args == ("shell", "settings", "put", "global", "transition_animation_scale", "1.0"):
                    raise subprocess.CalledProcessError(1, self.command + list(args), stderr="outer")
                return ""

        p_dev = PartialDisconnectDevice()
        with redirect_stderr(io.StringIO()), self.assertRaises(subprocess.CalledProcessError) as ctx:
            with suite.configured_animation_scale(p_dev, "ci-deterministic"), \
                    suite.configured_refresh_rate(p_dev, 60):
                p_dev.in_cleanup = True
        self.assertIs(ctx.exception, inner_failure)
        self.assertIn(("shell", "settings", "delete", "global", "animator_duration_scale"), clean_attempts)

        # KeyboardInterrupt and serial-only setup failure preserve root errors.
        class InterruptDevice:
            def __init__(self):
                self.serial = "SERIAL ONLY"
                self.disconnected = False

            def run(self, *args, timeout=90):
                if args[:4] == ("shell", "settings", "get", "global"):
                    return "1.0"
                if args[:4] == ("shell", "settings", "get", "system"):
                    return "null"
                if self.disconnected:
                    raise subprocess.CalledProcessError(1, ["adb", "-s", self.serial, *args])
                return ""

        i_dev = InterruptDevice()
        err2 = io.StringIO()
        with redirect_stderr(err2), self.assertRaises(KeyboardInterrupt):
            with suite.configured_animation_scale(i_dev, "ci-deterministic"), \
                    suite.configured_refresh_rate(i_dev, 120):
                i_dev.disconnected = True
                raise KeyboardInterrupt()
        self.assertIn("adb -s 'SERIAL ONLY' shell settings delete system peak_refresh_rate", err2.getvalue())

    def test_ensure_screen_ready_covers_all_power_trust_keyguard_and_window_states(self):
        def make_dev(power, trust, policy, window="  All tokens:\n  Display #0\n    mInTouchMode=true\n", serial="TESTSERIAL"):
            return FakeSuiteAdbDevice(
                serial,
                responses={
                    ("shell", "dumpsys", "power"): power,
                    ("shell", "dumpsys", "trust"): trust,
                    ("shell", "dumpsys", "window", "policy"): policy,
                    ("shell", "dumpsys", "window"): window,
                },
            )

        awake_unlocked = make_dev(
            power="Power Manager State:\n  mWakefulness=Awake\n  Display Power: state=ON\n",
            trust=(
                "Trust manager state:\n"
                ' User "Owner" (id=0) (current): trusted=0, trustManaged=0, deviceLocked=0\n'
                ' User "Work" (id=10): trusted=0, trustManaged=0, deviceLocked=1\n'
            ),
            policy="  KeyguardServiceDelegate\n\n    showing=false\n  StatusBar\n    showing=true\n",
        )
        suite.ensure_screen_ready(awake_unlocked)

        for power, expected in (("  mWakefulness=Dozing\n", "Dozing"), ("  mWakefulness=Asleep\n", "Asleep")):
            with self.assertRaisesRegex(RuntimeError, expected):
                suite.ensure_screen_ready(make_dev(power, ' User "Owner": deviceLocked=0\n', "  KeyguardServiceDelegate\n    showing=false\n"))

        with self.assertRaisesRegex(RuntimeError, "deviceLocked=1"):
            suite.ensure_screen_ready(make_dev("  mWakefulness=Awake\n", ' User "Owner" (current): deviceLocked=1\n', "  KeyguardServiceDelegate\n    showing=false\n"))

        for policy in (
            "  KeyguardServiceDelegate\n    showing=true\n",
            "  KeyguardServiceDelegate showing=true\n",
        ):
            with self.assertRaisesRegex(RuntimeError, "Keyguard"):
                suite.ensure_screen_ready(make_dev("  mWakefulness=Awake\n", ' User "Owner": deviceLocked=0\n', policy))

        # Blank line in window dump and non-touch / dpad / multi-display formats
        non_touch = make_dev(
            "  mWakefulness=Awake\n",
            ' User "Owner": deviceLocked=0\n',
            "  KeyguardServiceDelegate\n    showing=false\n",
            window="  All tokens:\n\n  Display #0\n    mInTouchMode=false\n",
            serial="PIXEL8SERIAL",
        )
        suite.ensure_screen_ready(non_touch, input_mode="dpad")
        with self.assertRaisesRegex(RuntimeError, "mInTouchMode=true"):
            suite.ensure_screen_ready(awake_unlocked, input_mode="dpad")
        with self.assertRaisesRegex(ValueError, "input"):
            suite.ensure_screen_ready(non_touch, input_mode="any")
        with self.assertRaisesRegex(RuntimeError, "adb -s PIXEL8SERIAL shell input tap 1 1"):
            suite.ensure_screen_ready(non_touch)

        for window in (
            "  Display #0\n    mInTouchMode=true\n  Display #1\n    mInTouchMode=false\n",
            "  Display #0 mInTouchMode=true\n  Display #1 mInTouchMode=false\n",
            "WINDOW MANAGER POLICY STATE:\n  mInTouchMode=true\n",
            "  Display: mDisplayId=1\n    mInTouchMode=false\n  Display: mDisplayId=0\n    mInTouchMode=true\n",
        ):
            suite.ensure_screen_ready(make_dev("  mWakefulness=Awake\n", ' User "Owner": deviceLocked=0\n', "  KeyguardServiceDelegate\n    showing=false\n", window=window))

        for window, expected in (
            ("  Display #0\n    mCurrentFocus=null\n", "mInTouchMode=unknown"),
            ("  Display #0\n    mInTouchMode=false\n  Display #1\n    mInTouchMode=true\n", "mInTouchMode=false"),
            ("  Display #0\n    mCurrentFocus=null\n  Display #1\n    mInTouchMode=true\n", "mInTouchMode=unknown"),
            ("  Display #1 mInTouchMode=true\n", "mInTouchMode=unknown"),
            ("  Display: mDisplayId=1\n    mInTouchMode=true\n  Display: mDisplayId=0\n    mInTouchMode=false\n", "mInTouchMode=false"),
        ):
            with self.assertRaisesRegex(RuntimeError, expected):
                suite.ensure_screen_ready(make_dev("  mWakefulness=Awake\n", ' User "Owner": deviceLocked=0\n', "  KeyguardServiceDelegate\n    showing=false\n", window=window, serial="PIXEL8SERIAL"))

        with self.assertRaisesRegex(RuntimeError, "unknown"):
            suite.ensure_screen_ready(make_dev("  mWakefulness=Awake\n", ' User "Owner": deviceLocked=0\n', "  KeyguardServiceDelegate\n    showing=false\n", window="  Display #0\n"), input_mode="dpad")

        for raw_serial, expected_arg in ((None, "<serial>"), ("", "<serial>"), ("my device 1", "'my device 1'")):
            with self.assertRaisesRegex(RuntimeError, f"adb -s {expected_arg} shell input tap 1 1"):
                suite.ensure_screen_ready(make_dev("  mWakefulness=Awake\n", ' User "Owner": deviceLocked=0\n', "  KeyguardServiceDelegate\n    showing=false\n", window="  Display #0\n    mInTouchMode=false\n", serial=raw_serial))


class RunAndroidCliTests(unittest.TestCase):
    def test_parser_exposes_axis_and_baseline_flags(self):
        parser = suite.build_parser()
        plan_args = parser.parse_args(
            ["plan", "--workload", "drag-reversal", "--content-profile", "variable-text", "--layout-direction", "rtl", "--font-scale", "1.5"]
        )
        self.assertEqual(plan_args.content_profile, ["variable-text"])
        self.assertEqual(plan_args.layout_direction, ["rtl"])
        self.assertEqual(plan_args.font_scale, [1.5])

        run_args = parser.parse_args(
            ["run-android", "--candidate-apk", "/tmp/a.apk", "--output", "/tmp/out.jsonl", "--include-axes"]
        )
        self.assertTrue(run_args.include_axes)
        self.assertEqual(run_args.input_mode, "touch")

        b310 = parser.parse_args(
            ["run-android", "--baseline-apk", "/tmp/b.apk", "--baseline-track", "baseline-3.1.0", "--input-mode", "dpad", "--refresh-rate", "60", "--output", "/tmp/o.jsonl"]
        )
        self.assertEqual(b310.baseline_track, "baseline-3.1.0")
        self.assertEqual(b310.input_mode, "dpad")
        self.assertEqual(b310.refresh_rate, 60)

    def test_run_android_auto_detects_serial_and_handles_missing_adb_or_devices(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "cand.apk"
            apk.write_bytes(b"apk")
            out_path = Path(tmp) / "out.jsonl"

            # Missing both APKs -> exit 2
            with redirect_stderr(io.StringIO()):
                self.assertEqual(suite.main(["run-android", "--output", str(out_path)]), 2)
                self.assertEqual(suite.main(["run-android", "--candidate-apk", str(apk), "--include-axes", "--release-axes", "--output", str(out_path)]), 2)

            # No adb on PATH -> exit 2
            err = io.StringIO()
            with mock.patch.object(suite.shutil, "which", return_value=None), redirect_stderr(err):
                rc = suite.main(["run-android", "--candidate-apk", str(apk), "--output", str(out_path)])
            self.assertEqual(rc, 2)
            self.assertIn("No adb binary found", err.getvalue())

            # Only emulator attached -> exit 2
            emu_proc = mock.Mock(stdout="List of devices attached\nemulator-5554 device model:sdk_gphone\n")
            err = io.StringIO()
            with mock.patch.object(suite.shutil, "which", return_value="/usr/bin/adb"), \
                    mock.patch.object(suite.subprocess, "run", return_value=emu_proc), redirect_stderr(err):
                rc = suite.main(["run-android", "--candidate-apk", str(apk), "--output", str(out_path)])
            self.assertEqual(rc, 2)
            self.assertIn("No physical Android devices", err.getvalue())

            # Physical device auto-selected without --refresh-rate
            phys_proc = mock.Mock(stdout="List of devices attached\nAUTO_SERIAL device model:Pixel_8\n")
            seen_serials = []

            def make_device(serial):
                seen_serials.append(serial)
                return FakeSuiteAdbDevice(serial)

            def fake_trial(device, step, *, motion_mode, timeout=45):
                return make_android_record(
                    refresh_rate_hz=120.0,
                    motion_mode=motion_mode,
                    workload=step["workload"],
                    artifact_track=step["track"],
                    engine="recycler" if step["track"] == "recycler-control" else "parchment",
                    run_kind=step["runKind"],
                    iteration=step["iteration"],
                    order_index=step["orderIndex"],
                )

            with mock.patch.object(suite.shutil, "which", return_value="/usr/bin/adb"), \
                    mock.patch.object(suite.subprocess, "run", return_value=phys_proc), \
                    mock.patch.object(suite, "AdbDevice", side_effect=make_device), \
                    mock.patch.object(suite, "_run_android_trial", side_effect=fake_trial), \
                    redirect_stdout(io.StringIO()):
                rc = suite.main([
                    "run-android", "--candidate-apk", str(apk),
                    "--workload", "drag-reversal", "--run-kind", "warm", "--iterations", "1",
                    "--output", str(out_path),
                ])
            self.assertEqual(rc, 0)
            self.assertEqual(seen_serials, ["AUTO_SERIAL"])
            rows = suite.load_jsonl([out_path])
            self.assertEqual(len(rows), 2)
            self.assertNotIn("requestedRefreshRateHz", rows[0])

    def test_run_android_baseline_only_release_axes_and_guardrails(self):
        with tempfile.TemporaryDirectory() as tmp:
            base_apk = Path(tmp) / "baseline.apk"
            base_apk.write_bytes(b"fake-baseline-apk")
            out_path = Path(tmp) / "physical-60hz-baseline.jsonl"
            commands = []

            def make_device(serial):
                return FakeSuiteAdbDevice(serial, commands=commands)

            def fake_trial(device, step, *, motion_mode, timeout=45):
                return make_android_record(
                    refresh_rate_hz=60.0,
                    motion_mode=motion_mode,
                    workload=step["workload"],
                    artifact_track=step["track"],
                    engine="recycler" if step["track"] == "recycler-control" else "parchment",
                    run_kind=step["runKind"],
                    iteration=step["iteration"],
                    order_index=step["orderIndex"],
                    content_profile=step["contentProfile"],
                    layout_direction=step["layoutDirection"],
                    font_scale=step["fontScale"],
                )

            with mock.patch.object(suite, "AdbDevice", side_effect=make_device), \
                    mock.patch.object(suite, "_run_android_trial", side_effect=fake_trial), \
                    redirect_stdout(io.StringIO()):
                rc = suite.main([
                    "run-android", "--serial", "PIXEL8SERIAL", "--baseline-apk", str(base_apk),
                    "--refresh-rate", "60", "--workload", "drag-reversal", "--run-kind", "warm",
                    "--iterations", "2", "--output", str(out_path),
                ])
            self.assertEqual(rc, 0)
            self.assertEqual(len([c for c in commands if c[:2] == ("install", "-r")]), 1)
            self.assertEqual(len([c for c in commands if c[:4] == ("shell", "cmd", "package", "compile")]), 1)
            self.assertIn(("shell", "settings", "put", "system", "peak_refresh_rate", "60.0"), commands)
            self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), commands)

            rows = suite.load_jsonl([out_path])
            self.assertEqual([r["artifactTrack"] for r in rows], ["baseline-2.4.0", "recycler-control", "recycler-control", "baseline-2.4.0"])
            self.assertTrue(suite.validate_records(rows, expected_refresh_rate_hz=60)["valid"])

            # Wrong refresh rate aborts and restores settings.
            commands.clear()
            with mock.patch.object(suite, "AdbDevice", side_effect=make_device), \
                    mock.patch.object(suite, "_run_android_trial", side_effect=lambda *a, **kw: {**fake_trial(*a, **kw), "refreshRateHz": 120.0}):
                with self.assertRaisesRegex(RuntimeError, "60 Hz"):
                    suite.main([
                        "run-android", "--serial", "PIXEL8SERIAL", "--baseline-apk", str(base_apk),
                        "--refresh-rate", "60", "--workload", "drag-reversal", "--run-kind", "warm",
                        "--iterations", "1", "--output", str(Path(tmp) / "bad-rate.jsonl"),
                    ])
            self.assertIn(("shell", "settings", "delete", "system", "peak_refresh_rate"), commands)

            # Mismatched artifactTrack aborts.
            with mock.patch.object(suite, "AdbDevice", side_effect=make_device), \
                    mock.patch.object(suite, "_run_android_trial", side_effect=lambda *a, **kw: {**fake_trial(*a, **kw), "artifactTrack": "candidate"}):
                with self.assertRaisesRegex(RuntimeError, "artifactTrack"):
                    suite.main([
                        "run-android", "--serial", "PIXEL8SERIAL", "--baseline-apk", str(base_apk),
                        "--refresh-rate", "60", "--workload", "drag-reversal", "--run-kind", "warm",
                        "--iterations", "1", "--output", str(Path(tmp) / "bad-track.jsonl"),
                    ])

            # Screen not ready fails before touching settings or output file.
            for bad_resp, snippet in (
                ({("shell", "dumpsys", "power"): "  mWakefulness=Dozing"}, "Dozing"),
                ({("shell", "dumpsys", "window"): "  Display #0\n    mInTouchMode=false\n"}, "mInTouchMode=false"),
            ):
                blocked_cmds = []
                blocked_out = Path(tmp) / f"blocked-{snippet}.jsonl"
                with mock.patch.object(
                    suite,
                    "AdbDevice",
                    side_effect=lambda s, c=blocked_cmds, r=bad_resp: FakeSuiteAdbDevice(s, commands=c, responses=r),
                ):
                    with self.assertRaisesRegex(RuntimeError, snippet):
                        suite.main([
                            "run-android", "--serial", "PIXEL8SERIAL", "--baseline-apk", str(base_apk),
                            "--refresh-rate", "60", "--output", str(blocked_out),
                        ])
                self.assertFalse(blocked_out.exists())
                self.assertFalse(any(c[:3] == ("shell", "settings", "put") for c in blocked_cmds))

            # Release-axes with baseline-3.0.0 at 120 Hz.
            run_out = Path(tmp) / "physical-120hz-b3.jsonl"
            with mock.patch.object(suite, "AdbDevice", side_effect=make_device), \
                    mock.patch.object(suite, "_run_android_trial", side_effect=lambda *a, **kw: {**fake_trial(*a, **kw), "refreshRateHz": 120.0}), \
                    redirect_stdout(io.StringIO()):
                rc = suite.main([
                    "run-android", "--serial", "PIXEL8SERIAL", "--baseline-apk", str(base_apk),
                    "--baseline-track", "baseline-3.0.0", "--refresh-rate", "120",
                    "--workload", "paged-release", "--run-kind", "warm", "--release-axes",
                    "--iterations", "2", "--output", str(run_out),
                ])
            self.assertEqual(rc, 0)
            b3_rows = suite.load_jsonl([run_out])
            self.assertEqual(len(b3_rows), 8)
            self.assertTrue(suite.validate_records(b3_rows, expected_refresh_rate_hz=120)["valid"])


if __name__ == "__main__":
    unittest.main()
