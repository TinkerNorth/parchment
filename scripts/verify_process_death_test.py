# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for scripts/verify_process_death.py using a fully mocked adb runner."""

from __future__ import annotations

from collections.abc import Sequence
from pathlib import Path
import subprocess
import sys
import unittest

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from verify_process_death import (
    DEFAULT_TIMEOUT_SECONDS,
    LAUNCHER_CATEGORY,
    MAIN_ACTION,
    ensure_emulator,
    is_process_cached,
    kill_and_relaunch,
    parse_single_pid,
    verify_am_start_ok,
    verify_no_crash_in_logcat,
    verify_pid_transition,
)


def _ok(cmd: Sequence[str], stdout: str = "", stderr: str = "") -> subprocess.CompletedProcess[str]:
    return subprocess.CompletedProcess(list(cmd), 0, stdout=stdout, stderr=stderr)


class _Clock:
    def __init__(self) -> None:
        self.now = 0.0
        self.sleeps: list[float] = []

    def monotonic(self) -> float:
        return self.now

    def sleep(self, seconds: float) -> None:
        self.sleeps.append(seconds)
        self.now += seconds


class VerifyProcessDeathTest(unittest.TestCase):
    def test_parse_single_pid_accepts_positive_integer_and_rejects_malformed(self) -> None:
        self.assertEqual(parse_single_pid("12345\n", "pkg"), 12345)
        for bad in ("", "   ", "12 34", "abc", "0", "-5"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                parse_single_pid(bad, "pkg")

    def test_verify_pid_transition_requires_distinct_positive_pids(self) -> None:
        verify_pid_transition(1001, 2002, "pkg")
        with self.assertRaisesRegex(ValueError, "not killed"):
            verify_pid_transition(1001, 1001, "pkg")
        with self.assertRaisesRegex(ValueError, "positive"):
            verify_pid_transition(0, 2002, "pkg")

    def test_ensure_emulator_rejects_physical_devices_unless_explicitly_opted_in(self) -> None:
        calls: list[tuple[list[str], float]] = []

        def runner(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            calls.append((list(cmd), timeout))
            if cmd[-2:] == ["getprop", "ro.kernel.qemu"]:
                return _ok(cmd, stdout="1\n")
            return _ok(cmd, stdout="emulator-5554\n")

        self.assertEqual(ensure_emulator("emulator-5554", runner=runner), "emulator-5554")
        self.assertTrue(all(t == DEFAULT_TIMEOUT_SECONDS for _, t in calls))

        calls.clear()
        with self.assertRaisesRegex(ValueError, "non-emulator"):
            ensure_emulator("192.168.68.101:5555", runner=runner)
        self.assertEqual(calls, [], "Physical device must be rejected before issuing adb shell commands")

        with self.assertRaisesRegex(ValueError, "non-emulator"):
            ensure_emulator("R3CW10ABCDE", runner=runner)

        # Explicit opt-in permits physical serials.
        self.assertEqual(
            ensure_emulator("192.168.68.101:5555", allow_physical=True, runner=runner),
            "192.168.68.101:5555",
        )

        # Spoofed emulator serial with ro.kernel.qemu=0 must also be rejected.
        def non_qemu_runner(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            return _ok(cmd, stdout="0\n")

        with self.assertRaisesRegex(ValueError, "ro.kernel.qemu"):
            ensure_emulator("emulator-5554", runner=non_qemu_runner)

    def test_is_process_cached_parses_dumpsys_activity_processes(self) -> None:
        foreground = """
          *APP* UID 10200 ProcessRecord{abc 1001:mobi.parchment.showcase/u0a200}
            curProcState=2 curAdj=0 setAdj=0 state=TOP
        """
        self.assertFalse(is_process_cached(foreground, "mobi.parchment.showcase", 1001))

        cached_label = """
          *APP* UID 10200 ProcessRecord{abc 1001:mobi.parchment.showcase/u0a200}
            curProcState=16 curAdj=900 setAdj=900 state=cch-act
        """
        self.assertTrue(is_process_cached(cached_label, "mobi.parchment.showcase", 1001))

        cached_adj_only = """
          *APP* UID 10200 ProcessRecord{abc 1001:mobi.parchment.showcase/u0a200}
            oom_score_adj=905
        """
        self.assertTrue(is_process_cached(cached_adj_only, "mobi.parchment.showcase", 1001))

        other_pkg = """
          *APP* UID 10201 ProcessRecord{def 9999:com.other.app/u0a201}
            curAdj=900 state=CACHED
        """
        self.assertFalse(is_process_cached(other_pkg, "mobi.parchment.showcase", 1001))

    def test_cache_match_rejects_foreground_pid_collisions_and_isolated_processes(self) -> None:
        for marker in ("11001:mobi.parchment.showcase", "1001:mobi.parchment.showcase:remote",
                       "1001:mobi.parchment.showcase.test", "9999:mobi.parchment.showcase"):
            dump = (
                "  *APP* UID 101 ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} curAdj=0 TOP\n"
                f"  *APP* UID 102 ProcessRecord{{b {marker}/u0a2}} curAdj=950 client=1001"
            )
            self.assertFalse(is_process_cached(dump, "mobi.parchment.showcase", 1001), marker)

    def test_cache_match_rejects_cached_false_and_named_cached_field(self) -> None:
        record = "ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} cached=false curAdj=0 TOP"
        self.assertFalse(is_process_cached(record, "mobi.parchment.showcase", 1001))

    def test_android_35_previous_process_and_oom_adjustment(self) -> None:
        name = "mobi.parchment.showcase"
        header = "*APP* UID 10251 ProcessRecord{abc 8589:mobi.parchment.showcase/u0a251}\n"
        for adj, cached in ((700, False), (900, True)):
            record = header + f"    oom adj: max=1001 curRaw={adj} setRaw={adj} cur={adj} set={adj}"
            self.assertEqual(cached, is_process_cached(record, name, 8589))
        self.assertTrue(is_process_cached(header + "    cached=true empty=false", name, 8589))

    def test_verify_am_start_ok_and_logcat_crash_checks(self) -> None:
        verify_am_start_ok(
            "Starting: Intent { act=android.intent.action.MAIN }\nStatus: ok\nLaunchState: COLD\n",
            "mobi.parchment.showcase/.ShowcaseActivity",
        )
        with self.assertRaisesRegex(ValueError, "Status: ok"):
            verify_am_start_ok("Starting: Intent {}\nStatus: timeout\n", "pkg/.Act")
        with self.assertRaisesRegex(ValueError, "reported error"):
            verify_am_start_ok("Error: Activity class does not exist.\n", "pkg/.Act")

        verify_no_crash_in_logcat("--------- beginning of main\n", "mobi.parchment.showcase")
        with self.assertRaisesRegex(RuntimeError, "FATAL EXCEPTION"):
            verify_no_crash_in_logcat("E AndroidRuntime: FATAL EXCEPTION: main", "mobi.parchment.showcase")
        with self.assertRaisesRegex(RuntimeError, "ANR in mobi.parchment.showcase"):
            verify_no_crash_in_logcat("E ActivityManager: ANR in mobi.parchment.showcase", "mobi.parchment.showcase")

    def test_kill_and_relaunch_happy_path_polls_cached_and_verifies_resume(self) -> None:
        clock = _Clock()
        calls: list[tuple[list[str], float]] = []
        dumpsys_count = 0
        pidof_count = 0

        def runner(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            nonlocal dumpsys_count, pidof_count
            calls.append((list(cmd), timeout))
            tail = list(cmd[3:])  # strip adb -s emulator-5554
            if tail == ["shell", "getprop", "ro.kernel.qemu"]:
                return _ok(cmd, stdout="1\n")
            if tail == ["logcat", "-c"]:
                return _ok(cmd)
            if tail[:3] == ["shell", "am", "start"]:
                if "android.settings.SETTINGS" in tail:
                    return _ok(cmd, stdout="Status: ok\n")
                self.assertIn("0x10200000", tail)
                self.assertIn(MAIN_ACTION, tail)
                self.assertIn(LAUNCHER_CATEGORY, tail)
                return _ok(cmd, stdout="Status: ok\nLaunchState: COLD\n")
            if tail == ["shell", "pidof", "mobi.parchment.showcase"]:
                pidof_count += 1
                if pidof_count == 1:
                    return _ok(cmd, stdout="1001\n")
                if pidof_count == 2:
                    return _ok(cmd, stdout="1001\n")
                if pidof_count == 3:
                    return subprocess.CompletedProcess(list(cmd), 1, stdout="", stderr="")
                return _ok(cmd, stdout="2002\n")
            if tail == ["shell", "input", "keyevent", "KEYCODE_HOME"]:
                return _ok(cmd)
            if tail == ["shell", "dumpsys", "activity", "processes"]:
                dumpsys_count += 1
                if dumpsys_count == 1:
                    return _ok(cmd, stdout=(
                        "*APP* UID 1 ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} cached=false\n"
                        "mPreviousProcess: ProcessRecord{a 1001:mobi.parchment.showcase/u0a1}"
                    ))
                return _ok(cmd, stdout="ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} curAdj=900 cch-act")
            if tail == ["shell", "am", "kill", "mobi.parchment.showcase"]:
                return _ok(cmd)
            if tail[:2] == ["logcat", "-d"]:
                return _ok(cmd, stdout="--------- beginning of main\n")
            if tail[:2] == ["exec-out", "uiautomator"]:
                return _ok(cmd, stdout="<hierarchy><node text=\"Tidal atlas\"/></hierarchy>")
            raise AssertionError(f"Unexpected adb command: {cmd}")

        before, after = kill_and_relaunch(
            "mobi.parchment.showcase",
            "mobi.parchment.showcase/.ShowcaseActivity",
            "emulator-5554",
            expect_text="Tidal atlas",
            runner=runner,
            monotonic=clock.monotonic,
            sleep=clock.sleep,
        )
        self.assertEqual((before, after), (1001, 2002))
        self.assertEqual(dumpsys_count, 2)
        self.assertEqual(sum("android.settings.SETTINGS" in cmd for cmd, _ in calls), 1)
        self.assertTrue(all(t == DEFAULT_TIMEOUT_SECONDS for _, t in calls))

    def test_kill_and_relaunch_fails_on_timeout_cached_stall_noop_kill_and_crash(self) -> None:
        # 1. Subprocess timeout propagates cleanly.
        def timeout_runner(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            raise subprocess.TimeoutExpired(list(cmd), timeout)

        with self.assertRaises(subprocess.TimeoutExpired):
            kill_and_relaunch(
                "mobi.parchment.showcase",
                "mobi.parchment.showcase/.ShowcaseActivity",
                "emulator-5554",
                runner=timeout_runner,
            )

        # 2. Process never enters CACHED state.
        clock = _Clock()

        def never_cached(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            tail = list(cmd[3:])
            if tail == ["shell", "getprop", "ro.kernel.qemu"]:
                return _ok(cmd, stdout="1\n")
            if tail[:3] == ["shell", "am", "start"]:
                return _ok(cmd, stdout="Status: ok\n")
            if tail == ["shell", "pidof", "mobi.parchment.showcase"]:
                return _ok(cmd, stdout="1001\n")
            if tail == ["shell", "dumpsys", "activity", "processes"]:
                return _ok(cmd, stdout="ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} curAdj=0 TOP")
            return _ok(cmd)

        with self.assertRaisesRegex(RuntimeError, "CACHED"):
            kill_and_relaunch(
                "mobi.parchment.showcase",
                "mobi.parchment.showcase/.ShowcaseActivity",
                "emulator-5554",
                runner=never_cached,
                monotonic=clock.monotonic,
                sleep=clock.sleep,
            )

        # 3. `am kill` does not terminate process.
        clock2 = _Clock()

        def noop_kill(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            tail = list(cmd[3:])
            if tail == ["shell", "getprop", "ro.kernel.qemu"]:
                return _ok(cmd, stdout="1\n")
            if tail[:3] == ["shell", "am", "start"]:
                return _ok(cmd, stdout="Status: ok\n")
            if tail == ["shell", "pidof", "mobi.parchment.showcase"]:
                return _ok(cmd, stdout="1001\n")
            if tail == ["shell", "dumpsys", "activity", "processes"]:
                return _ok(cmd, stdout="ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} CACHED")
            return _ok(cmd)

        with self.assertRaisesRegex(RuntimeError, "did not terminate"):
            kill_and_relaunch(
                "mobi.parchment.showcase",
                "mobi.parchment.showcase/.ShowcaseActivity",
                "emulator-5554",
                runner=noop_kill,
                monotonic=clock2.monotonic,
                sleep=clock2.sleep,
            )

        # 4. Crash in logcat after relaunch fails verification.
        clock3 = _Clock()
        pid_calls = 0

        def crashing_relaunch(cmd: Sequence[str], timeout: float) -> subprocess.CompletedProcess[str]:
            nonlocal pid_calls
            tail = list(cmd[3:])
            if tail == ["shell", "getprop", "ro.kernel.qemu"]:
                return _ok(cmd, stdout="1\n")
            if tail[:3] == ["shell", "am", "start"]:
                return _ok(cmd, stdout="Status: ok\n")
            if tail == ["shell", "pidof", "mobi.parchment.showcase"]:
                pid_calls += 1
                if pid_calls == 1:
                    return _ok(cmd, stdout="1001\n")
                if pid_calls == 2:
                    return _ok(cmd, stdout="")
                return _ok(cmd, stdout="2002\n")
            if tail == ["shell", "dumpsys", "activity", "processes"]:
                return _ok(cmd, stdout="ProcessRecord{a 1001:mobi.parchment.showcase/u0a1} CACHED")
            if tail[:2] == ["logcat", "-d"]:
                return _ok(cmd, stdout="E AndroidRuntime: FATAL EXCEPTION: main\njava.lang.IllegalStateException")
            return _ok(cmd)

        with self.assertRaisesRegex(RuntimeError, "FATAL EXCEPTION"):
            kill_and_relaunch(
                "mobi.parchment.showcase",
                "mobi.parchment.showcase/.ShowcaseActivity",
                "emulator-5554",
                runner=crashing_relaunch,
                monotonic=clock3.monotonic,
                sleep=clock3.sleep,
            )


if __name__ == "__main__":
    unittest.main()
