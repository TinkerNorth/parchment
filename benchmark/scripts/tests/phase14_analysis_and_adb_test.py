#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for phase14_analysis, phase14_adb, and phase14_ab CLI commands."""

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
import phase14_ab  # noqa: E402
import phase14_adb  # noqa: E402
from tests.test_helpers import (  # noqa: E402
    FakeSuiteAdbDevice,
    build_phase14_dataset,
    make_phase14_trial,
)
from tests.phase14_validation_test import SAMPLE_SF_DUMP_ACTIVE_DEVICE, SAMPLE_SF_DUMP_DEVICE  # noqa: E402


class FakeInstrProc:
    def __init__(self, *, returncode=0, stdout="INSTRUMENTATION_CODE: -1\n", stderr="", hang=False):
        self.returncode = None if hang else returncode
        self._final_rc = returncode
        self._stdout = stdout
        self._stderr = stderr
        self._hang = hang
        self.killed = False
        self.communicated = False

    def poll(self):
        return self.returncode

    def kill(self):
        self.killed = True
        self.returncode = -9

    def communicate(self, timeout=None):
        self.communicated = True
        if self._hang and not self.killed:
            raise subprocess.TimeoutExpired(cmd="am instrument", timeout=timeout)
        if self.returncode is None:
            self.returncode = self._final_rc
        return self._stdout, self._stderr


class Phase14AnalysisTest(unittest.TestCase):
    def test_paired_abba_block_delta_requires_complete_blocks_and_cancels_drift(self):
        records = []
        for block in range(3):
            base = 10.0 + block * 1.0
            for order_index, arm in enumerate(phase14_ab.ABBA_ORDER):
                drift = 2.0 * order_index
                effect = -5.0 if arm == "treatment" else 0.0
                records.append(
                    make_phase14_trial("downsampled-blur", arm, block, order_index, gpuMsP50=base + drift + effect)
                )
        records.append(make_phase14_trial("downsampled-blur", "control", 3, 0, gpuMsP50=100.0))
        records.append(make_phase14_trial("downsampled-blur", "treatment", 3, 1, gpuMsP50=1.0))
        records.append(make_phase14_trial("downsampled-blur", "treatment", 3, 2, gpuMsP50=1.0))

        deltas = phase14_ab.compute_paired_block_deltas(records, "gpuMsP50")
        self.assertEqual(len(deltas), 3)
        for delta in deltas:
            self.assertAlmostEqual(delta, -5.0, places=9)

    def test_analysis_and_markdown_handle_subsets_missing_metrics_and_formatting(self):
        # Subset with only downsampled-blur + unknown scenario + incomplete block (pairedBlockDelta=None)
        # + missing primary metric + fractional KB value.
        ctrl = make_phase14_trial("downsampled-blur", "control", 0, 0, pssKb=62000.5)
        del ctrl["gpuMsP50"]
        treat = make_phase14_trial("downsampled-blur", "treatment", 0, 1, pssKb=61000.25)
        del treat["gpuMsP50"]
        unknown = {"scenario": "unknown-scenario"}

        summary = phase14_ab.analyze_records([ctrl, treat, unknown])
        self.assertIn("downsampled-blur", summary["scenarios"])
        self.assertEqual(len(summary["scenarios"]), 1)
        self.assertNotIn("gpuMsP50", summary["scenarios"]["downsampled-blur"]["metrics"])

        markdown = phase14_ab.render_markdown(summary)
        self.assertIn("N/A", markdown)
        self.assertIn("62,000.5 KB", markdown)

        # Empty metrics and empty structural proof still render cleanly.
        summary["scenarios"]["downsampled-blur"]["metrics"] = {}
        summary["scenarios"]["downsampled-blur"]["structuralProof"] = {}
        summary["metadata"]["refreshRateMedianHz"] = None
        md_empty = phase14_ab.render_markdown(summary)
        self.assertIn("Observed Display Refresh Rate**: N/A", md_empty)
        self.assertNotIn("Structural Verification", md_empty)


class Phase14AdbTest(unittest.TestCase):
    def test_live_logcat_delegates_to_suite(self):
        with mock.patch.object(phase14_adb.suite, "_live_suite_log", return_value="ctx") as mock_log:
            self.assertEqual(phase14_adb._live_logcat(["adb"]), "ctx")
        mock_log.assert_called_once_with(["adb"])

    def test_capture_surfaceflinger_hwc_prefers_hwclayers_and_falls_back_on_empty_or_error(self):
        fast_device = mock.MagicMock()
        fast_device.run.return_value = SAMPLE_SF_DUMP_ACTIVE_DEVICE
        fast_res = phase14_ab._capture_surfaceflinger_hwc(fast_device)
        self.assertTrue(fast_res["sfLayerPresent"])
        self.assertEqual(fast_res["sfCompositionType"], "DEVICE")
        fast_device.run.assert_called_once_with("shell", "dumpsys", "SurfaceFlinger", "--hwclayers", timeout=15)

        fallback_device = mock.MagicMock()
        fallback_device.run.side_effect = ["", SAMPLE_SF_DUMP_DEVICE]
        self.assertTrue(phase14_ab._capture_surfaceflinger_hwc(fallback_device)["sfLayerPresent"])

        err_device = mock.MagicMock()
        err_device.run.side_effect = [RuntimeError("unsupported flag"), SAMPLE_SF_DUMP_DEVICE]
        self.assertTrue(phase14_ab._capture_surfaceflinger_hwc(err_device)["sfLayerPresent"])

    def test_query_thermal_status_and_cool_down_if_warm(self):
        dev = mock.MagicMock()
        dev.run.return_value = "Thermal Status: 1"
        self.assertEqual(phase14_adb._query_thermal_status(dev), "LIGHT")

        dev.run.side_effect = RuntimeError("adb error")
        self.assertIsNone(phase14_adb._query_thermal_status(dev))

        # Safe or None status returns immediately without sleeping.
        with mock.patch.object(phase14_adb.time, "sleep") as sleep_mock:
            phase14_adb._cool_down_if_warm(dev, "NONE")
            phase14_adb._cool_down_if_warm(dev, None)
        sleep_mock.assert_not_called()

        # Elevated status cools down until SAFE thermal status returns.
        err = io.StringIO()
        with mock.patch.object(phase14_adb.time, "sleep"), \
                mock.patch.object(phase14_adb, "_query_thermal_status", side_effect=["MODERATE", "LIGHT"]), \
                redirect_stderr(err):
            phase14_adb._cool_down_if_warm(dev, "MODERATE", max_wait_sec=10.0)
        self.assertIn("recovered to LIGHT", err.getvalue())

        # Elevated status exits loop cleanly when deadline expires.
        times = iter([100.0, 100.5, 102.0])
        with mock.patch.object(phase14_adb.time, "sleep"), \
                mock.patch.object(phase14_adb.time, "monotonic", side_effect=lambda: next(times)), \
                mock.patch.object(phase14_adb, "_query_thermal_status", return_value="SEVERE"), \
                redirect_stderr(io.StringIO()):
            phase14_adb._cool_down_if_warm(dev, "SEVERE", max_wait_sec=1.0)

    def test_reap_instrument_proc_handles_force_kill_and_timeout(self):
        hung = FakeInstrProc(returncode=1, stdout="out", stderr="err", hang=True)
        out, err = phase14_adb._reap_instrument_proc(hung, timeout=0.1, force_kill=False)
        self.assertTrue(hung.killed)
        self.assertEqual((out, err), ("out", "err"))

    def test_instrumentation_activity_and_hwc_trials(self):
        fake_device = mock.MagicMock()
        fake_device.command = ["adb", "-s", "TEST"]

        @contextmanager
        def fake_logcat(_cmd):
            log_proc = mock.MagicMock()
            log_proc.poll.return_value = None
            yield log_proc, io.BytesIO(b"")

        instr_step = {"scenario": "touch-prediction", "arm": "treatment", "block": 0, "orderIndex": 1, "warmup": False}

        # 1. Primary exception preserved while hung proc is killed.
        hung_proc = FakeInstrProc(returncode=1, stdout="", hang=True)
        with mock.patch.object(phase14_adb, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_adb.subprocess, "Popen", return_value=hung_proc), \
                mock.patch.object(phase14_adb, "_await_phase14_log", side_effect=[(None, None), RuntimeError("FAILED tok boom")]):
            with self.assertRaisesRegex(RuntimeError, "FAILED tok boom"):
                phase14_adb._run_phase14_trial(fake_device, instr_step, timeout=10)
        self.assertTrue(hung_proc.killed)
        self.assertTrue(hung_proc.communicated)

        # 2. Missing INSTRUMENTATION_CODE: -1 fails loudly without leaking stdout/stderr.
        bad_code_proc = FakeInstrProc(returncode=0, stdout="private-output\nINSTRUMENTATION_CODE: 0\n", stderr="private-error")
        with mock.patch.object(phase14_adb, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_adb.subprocess, "Popen", return_value=bad_code_proc), \
                mock.patch.object(phase14_adb, "_await_phase14_log", side_effect=[(None, None), ({"scenarioValid": True}, (False, None))]):
            with self.assertRaisesRegex(RuntimeError, "Phase14AbInjector failed") as error:
                phase14_adb._run_phase14_trial(fake_device, instr_step, timeout=10)
            self.assertNotIn("private", str(error.exception))

        # 3. Clean instrumentation exit succeeds.
        ok_proc = FakeInstrProc(returncode=0, stdout="INSTRUMENTATION_CODE: -1\n")
        with mock.patch.object(phase14_adb, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_adb.subprocess, "Popen", return_value=ok_proc), \
                mock.patch.object(phase14_adb, "_await_phase14_log", side_effect=[(None, None), ({"scenarioValid": True}, (False, None))]):
            self.assertEqual(phase14_adb._run_phase14_trial(fake_device, instr_step, timeout=10), {"scenarioValid": True})

        # 4. Non-instrumentation HWC scenario invokes Activity start + on_active callback.
        hwc_step = {"scenario": "hwc-parallax-plane", "arm": "treatment", "block": 0, "orderIndex": 1, "warmup": False}
        fake_device.run.return_value = SAMPLE_SF_DUMP_ACTIVE_DEVICE

        def fake_await(_proc, _reader, _token, _deadline, *, ready=False, on_active=None, **_kw):
            if ready:
                return None, None
            return {"scenarioValid": True}, (True, on_active())

        with mock.patch.object(phase14_adb, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_adb, "_await_phase14_log", side_effect=fake_await):
            hwc_row = phase14_adb._run_phase14_trial(fake_device, hwc_step, timeout=10)
        self.assertTrue(hwc_row["sfLayerPresent"])
        self.assertEqual(hwc_row["sfCompositionType"], "DEVICE")

        # 5. Missing PHASE14_ACTIVE marker on HWC scenario fails loudly.
        with mock.patch.object(phase14_adb, "_live_logcat", side_effect=fake_logcat), \
                mock.patch.object(phase14_adb, "_await_phase14_log", side_effect=[(None, None), ({"scenarioValid": True}, (False, None))]):
            with self.assertRaisesRegex(RuntimeError, "PHASE14_ACTIVE"):
                phase14_adb._run_phase14_trial(fake_device, hwc_step, timeout=10)

    def test_await_phase14_log_covers_ready_active_fragments_premature_exit_and_timeout(self):
        # Premature instrumentation exit
        crashed_proc = FakeInstrProc(returncode=139, stdout="")
        log_proc = mock.MagicMock()
        log_proc.poll.return_value = None
        with self.assertRaisesRegex(RuntimeError, r"exited prematurely \(rc=139\)"):
            phase14_ab._await_phase14_log(
                log_proc, io.BytesIO(b""), "tok-crash", time.monotonic() + 10.0,
                instrument_proc=crashed_proc, instrument_exit_grace_sec=0.05,
            )

        # Ready + fragmented lines + PHASE14_ACTIVE callback + valid result
        reader_ready = mock.Mock()
        reader_ready.readline.side_effect = [b"READY-", b"tok1\n"]
        self.assertEqual(
            phase14_ab._await_phase14_log(log_proc, reader_ready, "tok1", time.monotonic() + 5.0, ready=True),
            (None, None),
        )

        reader_active = io.BytesIO(
            b"PHASE14_ACTIVE tok2\n"
            b'PHASE14_RESULT tok2 {"trialId":"tok2"}\n'
        )
        payload, active_info = phase14_ab._await_phase14_log(
            log_proc, reader_active, "tok2", time.monotonic() + 5.0,
            on_active=lambda: {"sfLayerPresent": True},
        )
        self.assertEqual(payload, {"trialId": "tok2"})
        self.assertEqual(active_info, (True, {"sfLayerPresent": True}))

        # Timeout
        with self.assertRaisesRegex(RuntimeError, "timed out"):
            phase14_ab._await_phase14_log(log_proc, io.BytesIO(b""), "tok-to", 0.0)

        # Stale logs and legacy error details are never leaked.
        exited = mock.Mock(returncode=7)
        exited.poll.return_value = 7
        for read in (phase14_ab._await_phase14_log, phase14_ab.suite._await_suite_log):
            for line, expected in ((b"FAILED abc private\n", "FAILED abc"),
                                   (b"FAILED abc setup\n", "FAILED abc setup"),
                                   (b"FAILED abcd private\n", "logcat exited (7)")):
                stream = io.BytesIO(b"AndroidRuntime: private\nRESULT stale private\n" + line)
                with self.subTest(read=read, line=line), self.assertRaises(RuntimeError) as error:
                    read(exited, stream, "abc", time.monotonic() + 1)
                self.assertTrue(str(error.exception).startswith(expected))
                self.assertNotIn("private", str(error.exception))

        # Body token validation & malformed payloads.
        def read_payload(raw):
            stream = io.BytesIO(f"PHASE14_RESULT abc {raw}\n".encode())
            return phase14_ab._await_phase14_log(mock.Mock(), stream, "abc", time.monotonic() + 1)[0]

        self.assertEqual({"trialId": "abc"}, read_payload('{"trialId":"abc"}'))
        for raw in ('{"trialId":"private"}', '{"trialId":"private","trialId":"abc"}',
                    '{"trialId":"abc","overrunCount":NaN}', "[]", "{}"):
            with self.subTest(raw=raw), self.assertRaisesRegex(RuntimeError, "PHASE14_RESULT") as error:
                read_payload(raw)
            self.assertNotIn("private", str(error.exception))

    def test_select_device_serial_covers_explicit_missing_adb_emulator_only_and_physical(self):
        self.assertEqual(phase14_adb._select_device_serial("EXPLICIT"), "EXPLICIT")
        with mock.patch.object(phase14_adb.shutil, "which", return_value=None):
            with self.assertRaisesRegex(RuntimeError, "No adb binary found"):
                phase14_adb._select_device_serial(None)

        emu_proc = mock.Mock(stdout="List of devices attached\nemulator-5554 device model:sdk_gphone\n")
        with mock.patch.object(phase14_adb.shutil, "which", return_value="/usr/bin/adb"), \
                mock.patch.object(phase14_adb.subprocess, "run", return_value=emu_proc):
            with self.assertRaisesRegex(RuntimeError, "No physical Android device"):
                phase14_adb._select_device_serial(None)

        phys_proc = mock.Mock(stdout="List of devices attached\nPHYS1 device model:Pixel_8\n")
        with mock.patch.object(phase14_adb.shutil, "which", return_value="/usr/bin/adb"), \
                mock.patch.object(phase14_adb.subprocess, "run", return_value=phys_proc):
            self.assertEqual(phase14_adb._select_device_serial(None), "PHYS1")


class Phase14CliTest(unittest.TestCase):
    def test_cli_validate_analyze_and_duplicate_member_rejection(self):
        records = build_phase14_dataset(blocks=2)
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            jsonl_path = tmp_path / "phase14.jsonl"
            md_path = tmp_path / "README.md"
            json_path = tmp_path / "summary.json"
            jsonl_path.write_text("\n".join(json.dumps(r) for r in records) + "\n", encoding="utf-8")

            buf = io.StringIO()
            with redirect_stdout(buf):
                self.assertEqual(phase14_ab.main(["validate", "--refresh-rate", "120", str(jsonl_path)]), 0)
            self.assertTrue(json.loads(buf.getvalue())["valid"])

            self.assertEqual(
                phase14_ab.main([
                    "analyze", str(jsonl_path), "--refresh-rate", "120",
                    "--markdown-out", str(md_path), "--json-out", str(json_path), "--strict",
                ]),
                0,
            )
            md_text = md_path.read_text(encoding="utf-8")
            self.assertIn("Phase 14 Opt-In Capabilities", md_text)
            for scenario in phase14_ab.SCENARIOS:
                self.assertIn(f"`{scenario}`", md_text)
            summary_json = json.loads(json_path.read_text(encoding="utf-8"))
            self.assertEqual(len(summary_json["scenarios"]), 7)
            self.assertEqual(summary_json["scenarios"]["hwc-parallax-plane"]["structuralProof"]["treatmentSfCompositionCounts"], {"DEVICE": 4})

            # analyze stdout without --markdown-out
            stdout = io.StringIO()
            with redirect_stdout(stdout):
                self.assertEqual(phase14_ab.main(["analyze", str(jsonl_path)]), 0)
            self.assertIn("Executive Summary", stdout.getvalue())

            # analyze --strict returns 1 on validation failure
            bad_path = tmp_path / "bad.jsonl"
            bad_path.write_text(json.dumps(records[0]) + "\n", encoding="utf-8")
            err = io.StringIO()
            with redirect_stdout(io.StringIO()), redirect_stderr(err):
                self.assertEqual(phase14_ab.main(["analyze", str(bad_path), "--strict"]), 1)
            self.assertIn("ABBA order violated", err.getvalue())

            # Duplicate JSON member rejected with exit code 2
            dup_lines = [json.dumps(row) for row in records[:4]]
            dup_lines[0] = '{"trialId":"' + records[1]["trialId"] + '",' + dup_lines[0][1:]
            dup_path = tmp_path / "dup.jsonl"
            dup_path.write_text("\n".join(dup_lines), encoding="utf-8")
            for command in ("validate", "analyze"):
                err = io.StringIO()
                with redirect_stdout(io.StringIO()), redirect_stderr(err):
                    self.assertEqual(2, phase14_ab.main([command, str(dup_path)]))
                self.assertIn("Duplicate JSON field 'trialId'", err.getvalue())

    def test_cli_run_end_to_end_and_error_paths(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk = tmp_path / "bench.apk"
            apk.write_bytes(b"fake-apk")
            out_path = tmp_path / "trials.jsonl"

            # Invalid blocks -> exit 2
            with redirect_stderr(io.StringIO()):
                self.assertEqual(phase14_ab.main(["run", "--serial", "S", "--apk", str(apk), "--blocks", "0", "--output", str(out_path)]), 2)

            # Missing APK -> exit 2
            with redirect_stderr(io.StringIO()):
                self.assertEqual(phase14_ab.main(["run", "--serial", "S", "--apk", str(tmp_path / "missing.apk"), "--output", str(out_path)]), 2)

            # Successful run with warmup + measured block + ADPF cooldown branch.
            commands = []
            sleeps = []

            def fake_trial(_dev, step, *, timeout=60):
                row = make_phase14_trial(step["scenario"], step["arm"], max(0, step["block"]), step["orderIndex"])
                row["warmup"] = step["warmup"]
                row["block"] = step["block"]
                return row

            with mock.patch.object(phase14_ab.suite, "AdbDevice", side_effect=lambda s: FakeSuiteAdbDevice(s, commands=commands)), \
                    mock.patch.object(phase14_ab, "_run_phase14_trial", side_effect=fake_trial), \
                    mock.patch.object(phase14_ab, "_cool_down_if_warm"), \
                    mock.patch.object(phase14_ab.time, "sleep", side_effect=sleeps.append), \
                    redirect_stdout(io.StringIO()):
                rc = phase14_ab.main([
                    "run", "--serial", "PIXEL8", "--apk", str(apk),
                    "--scenario", "adpf-workload-hints", "--blocks", "1", "--warmup-pairs", "1",
                    "--cooldown-sec", "1.0", "--output", str(out_path),
                ])
            self.assertEqual(rc, 0)
            # 1 warmup pair (2 trials, discarded) + 1 ABBA block (4 measured trials) -> 4 lines written, 5 sleeps of 4.0s
            written = [json.loads(line) for line in out_path.read_text(encoding="utf-8").splitlines()]
            self.assertEqual(len(written), 4)
            self.assertEqual(sleeps, [4.0] * 5)
            self.assertIn(("shell", "am", "force-stop", phase14_ab.PACKAGE), commands)

            # Mismatched refresh rate aborts and still force-stops package.
            bad_out = tmp_path / "bad-hz.jsonl"
            with mock.patch.object(phase14_ab.suite, "AdbDevice", side_effect=lambda s: FakeSuiteAdbDevice(s)), \
                    mock.patch.object(phase14_ab, "_run_phase14_trial", side_effect=lambda *a, **kw: {**fake_trial(*a, **kw), "refreshRateHz": 60.0}), \
                    mock.patch.object(phase14_ab, "_cool_down_if_warm"), \
                    mock.patch.object(phase14_ab.time, "sleep"):
                with self.assertRaisesRegex(RuntimeError, "120 Hz band"):
                    phase14_ab.main([
                        "run", "--serial", "PIXEL8", "--apk", str(apk),
                        "--scenario", "downsampled-blur", "--blocks", "1", "--warmup-pairs", "0",
                        "--cooldown-sec", "0.0", "--output", str(bad_out),
                    ])


if __name__ == "__main__":
    unittest.main()
