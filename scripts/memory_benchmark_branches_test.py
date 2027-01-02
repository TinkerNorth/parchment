# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch coverage tests for scripts/memory_benchmark.py."""

from __future__ import annotations

import contextlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import memory_benchmark as mb


def _meminfo(pid: int = 1234, *, swap_label: str = "PSS") -> str:
    return (
        f"** MEMINFO in pid {pid} [{mb.PACKAGE}] **\n"
        "App Summary\n"
        "                       Pss(KB)                        Rss(KB)\n"
        "               ------                         ------\n"
        "  Java Heap:     1000                           2000\n"
        "Native Heap:     3000                           4000\n"
        f"  TOTAL PSS:     5000     TOTAL RSS:     9000     TOTAL SWAP {swap_label}:      200\n"
    )


def _trial(scene: str = "list", engine: str = "parchment", workload: str = "steady") -> dict[str, object]:
    return {
        "scene": scene,
        "engine": engine,
        "workload": workload,
        "start_px": 0,
        "end_px": 500,
        "travel_px": 500,
        "updates": 10,
        "frames": 60,
        "dropped_reports": 0,
        "invalid_reports": 0,
    }


class _FakeMemDevice:
    def __init__(
        self,
        *,
        launch: str = "Status: ok\nLaunchState: COLD\n",
        meminfo: str | None = None,
        logcats: list[str] | None = None,
        compile_out: str = "Success",
        raise_on_cmd: str | None = None,
    ) -> None:
        self._launch = launch
        self._meminfo = _meminfo() if meminfo is None else meminfo
        self._logcats = list(logcats or [])
        self._compile_out = compile_out
        self._raise_on_cmd = raise_on_cmd

    def run(self, *args: str) -> str:
        if self._raise_on_cmd and self._raise_on_cmd in args:
            raise subprocess.CalledProcessError(1, ["adb", *args], stderr="boom")
        if "start" in args:
            return self._launch
        if "dumpsys" in args:
            return self._meminfo
        if "logcat" in args:
            return self._logcats.pop(0) if self._logcats else ""
        if "compile" in args:
            return self._compile_out
        if "ro.build.fingerprint" in args:
            return "google/fake/14"
        if "ro.kernel.qemu" in args:
            return "0"
        return "ok"


class MemoryBenchmarkBranchTests(unittest.TestCase):
    def test_parse_meminfo_and_validation_errors(self) -> None:
        parsed_kb = mb.parse_meminfo(_meminfo(swap_label="(KB)"))
        self.assertEqual(parsed_kb["total_swap_kib"], 200)
        parsed_pss = mb.parse_meminfo(_meminfo(swap_label="PSS"))
        self.assertEqual(parsed_pss["total_swap_pss_kib"], 200)

        for raw, msg in (
            ("no process", "Expected one benchmark process"),
            (f"** MEMINFO in pid 1 [{mb.PACKAGE}] **\nno header", "Missing Pss"),
            (f"** MEMINFO in pid 1 [{mb.PACKAGE}] **\n Pss(KB) Rss(KB)\n", "Missing heap summary"),
            (
                f"** MEMINFO in pid 1 [{mb.PACKAGE}] **\n Pss(KB) Rss(KB)\n"
                "  Java Heap: 1 2\nNative Heap: 3 4\n",
                "Missing process totals",
            ),
        ):
            with self.assertRaisesRegex(ValueError, msg):
                mb.parse_meminfo(raw)

        # check_pair & aggregate errors
        with self.assertRaisesRegex(ValueError, "one capture from each engine"):
            mb.check_pair([{"engine": "parchment"}])
        with self.assertRaisesRegex(ValueError, "failed capture"):
            mb.check_pair([{"engine": "parchment", "error": "x"}, {"engine": "recycler"}])
        with self.assertRaisesRegex(ValueError, "Mismatched pair"):
            mb.check_pair(
                [
                    {"engine": "parchment", "trial": {"start_px": 0, "end_px": 1, "travel_px": 1, "updates": 1}},
                    {"engine": "recycler", "trial": {"start_px": 0, "end_px": 2, "travel_px": 1, "updates": 1}},
                ]
            )

        base_row = {"label": "a", "apk_sha256": "h", "serial": "s", "fingerprint": "f", "scene": "list", "iteration": -1}
        with self.assertRaisesRegex(ValueError, "one APK and device"):
            mb.aggregate([base_row, {**base_row, "label": "b"}])
        with self.assertRaisesRegex(ValueError, "No measured pairs"):
            mb.aggregate([base_row])
        with self.assertRaisesRegex(ValueError, "Missing or unexpected scene"):
            mb.aggregate([{**base_row, "iteration": 0}])

    def test_sample_all_paths(self) -> None:
        tid = "tok1"
        ok_line = f"RESULT {tid} {json.dumps(_trial())}"

        # 1) Happy path: first logcat empty, second has RESULT
        dev_ok = _FakeMemDevice(logcats=["", ok_line])
        with mock.patch.object(mb.time, "sleep"), mock.patch.object(mb, "check_motion", return_value=[]):
            row = mb.sample(dev_ok, "list", "parchment", tid)
        self.assertNotIn("error", row)
        self.assertEqual(row["total_pss_kib"], 5000)

        # 2) Non-cold launch
        dev_warm = _FakeMemDevice(launch="Status: ok\nLaunchState: WARM\n")
        with mock.patch.object(mb.time, "sleep"):
            self.assertIn("cold activity launch", mb.sample(dev_warm, "list", "parchment", tid)["error"])

        # 3) Already finished on first_log
        dev_early = _FakeMemDevice(logcats=[ok_line])
        with mock.patch.object(mb.time, "sleep"):
            self.assertIn("already finished", mb.sample(dev_early, "list", "parchment", tid)["error"])

        # 4) Wrong workload reported
        bad_w = f"RESULT {tid} {json.dumps(_trial(workload='jump'))}"
        dev_wrong = _FakeMemDevice(logcats=["", bad_w])
        with mock.patch.object(mb.time, "sleep"):
            self.assertIn("Wrong workload", mb.sample(dev_wrong, "list", "parchment", tid)["error"])

        # 5) Unexpected motion
        dev_motion = _FakeMemDevice(logcats=["", ok_line])
        with mock.patch.object(mb.time, "sleep"), mock.patch.object(mb, "check_motion", return_value=["bad"]):
            self.assertIn("Unexpected motion", mb.sample(dev_motion, "list", "parchment", tid)["error"])

        # 6) Timeout
        dev_timeout = _FakeMemDevice(logcats=[""])
        times = iter([0.0, 0.1, 0.2, 0.3, 100.0])
        with mock.patch.object(mb.time, "sleep"), mock.patch.object(mb.time, "monotonic", side_effect=lambda: next(times)):
            self.assertIn("Timed out", mb.sample(dev_timeout, "list", "parchment", tid)["error"])

        # 7) ValueError (bad meminfo) and SubprocessError
        dev_bad_mem = _FakeMemDevice(meminfo="corrupt")
        with mock.patch.object(mb.time, "sleep"):
            self.assertEqual(mb.sample(dev_bad_mem, "list", "parchment", tid)["error"], "Invalid benchmark result or memory report")

        dev_sub = _FakeMemDevice(raise_on_cmd="dumpsys")
        with mock.patch.object(mb.time, "sleep"):
            self.assertIn("error", mb.sample(dev_sub, "list", "parchment", tid))

    def test_main_summarize_and_collect_branches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk = root / "bench.apk"
            apk.write_bytes(b"apk")

            # 1) collect --pairs 0 -> parser.error
            with mock.patch.object(sys, "argv", ["memory_benchmark.py", "collect", "--serial", "s", "--apk", str(apk), "--label", "v1", "--output", str(root / "bad.jsonl"), "--pairs", "0"]):
                with self.assertRaises(SystemExit):
                    mb.main()

            # 2) collect precompilation failure
            with (
                mock.patch.object(mb, "Device", return_value=_FakeMemDevice(compile_out="Fail")),
                mock.patch.object(sys, "argv", ["memory_benchmark.py", "collect", "--serial", "s", "--apk", str(apk), "--label", "v1", "--output", str(root / "fail.jsonl"), "--pairs", "1"]),
                self.assertRaisesRegex(RuntimeError, "Precompilation failed"),
            ):
                mb.main()

            # 3) collect error row -> exit 1
            with (
                mock.patch.object(mb, "Device", return_value=_FakeMemDevice()),
                mock.patch.object(mb, "sample", return_value={"engine": "parchment", "error": "oops"}),
                mock.patch.object(sys, "argv", ["memory_benchmark.py", "collect", "--serial", "s", "--apk", str(apk), "--label", "v1", "--output", str(root / "err.jsonl"), "--pairs", "1"]),
            ):
                self.assertEqual(mb.main(), 1)

            # 4) collect happy path -> exit 0, then summarize that JSONL!
            out = root / "good.jsonl"

            def fake_sample(_dev, scene, engine, tid):
                return {
                    "scene": scene,
                    "engine": engine,
                    "trial_id": tid,
                    "total_pss_kib": 5000 if engine == "parchment" else 5200,
                    "total_rss_kib": 9000,
                    "java_heap_private_kib": 1000,
                    "native_heap_private_kib": 3000,
                    "trial": _trial(scene=scene, engine=engine),
                }

            with (
                mock.patch.object(mb, "Device", return_value=_FakeMemDevice()),
                mock.patch.object(mb, "sample", side_effect=fake_sample),
                mock.patch.object(sys, "argv", ["memory_benchmark.py", "collect", "--serial", "s", "--apk", str(apk), "--label", "v1", "--output", str(out), "--pairs", "1"]),
            ):
                self.assertEqual(mb.main(), 0)

            stdout = io.StringIO()
            with (
                contextlib.redirect_stdout(stdout),
                mock.patch.object(sys, "argv", ["memory_benchmark.py", "summarize", str(out)]),
            ):
                self.assertEqual(mb.main(), 0)
            self.assertIn("total_pss_kib", stdout.getvalue())


if __name__ == "__main__":
    unittest.main()
