# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import patch

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import check_deferred_jump as probe  # noqa: E402


class Restart(unittest.TestCase):
    def setUp(self):
        self.pids = iter(["", "121", "121", "", "122"])
        self.markers = iter([probe.PENDING, probe.RESTORED])
        self.calls = []

    def device(self, command, timeout):
        self.assertGreater(timeout, 0)
        self.assertEqual(["adb", "-s", "emulator-5554", "shell"], command[:4])
        action = tuple(command[4:])
        self.calls.append(action)
        if action == ("getprop", "ro.kernel.qemu"):
            result = "1"
        elif action == ("pidof", probe.PACKAGE):
            result = next(self.pids)
        elif action[:2] == ("am", "start"):
            self.assertIn(action[-1], (probe.COMPONENT, probe.COVER))
            result = "Status: ok"
        elif action == ("dumpsys", "activity", probe.COMPONENT):
            result = "  DeferredJump " + next(self.markers)
        elif action == ("dumpsys", "activity", "processes"):
            result = "ProcessRecord{abc 121:" + probe.PACKAGE + "/u0a22} cached=true"
        elif action in [("input", "keyevent", "KEYCODE_HOME"), ("am", "kill", "--user", "current", probe.PACKAGE)]:
            result = ""
        else:
            self.fail(action)
        return subprocess.CompletedProcess(command, 0, result, "")

    def check(self):
        return probe.verify("emulator-5554", runner=self.device)

    def test_restart(self):
        self.assertEqual((121, 122), self.check())
        launches = [call[-1] for call in self.calls if call[:2] == ("am", "start")]
        self.assertEqual([probe.COMPONENT, probe.COVER, probe.COMPONENT], launches)
        self.assertEqual(1, sum(call[:2] == ("am", "kill") for call in self.calls))

    def test_rejects_other_target(self):
        with self.assertRaises(ValueError):
            probe.verify("physical", runner=self.device)
        self.assertFalse(self.calls)

    def test_preserves_running_or_changed_process(self):
        for pids in [["120"], ["", "121", "125"]]:
            self.pids = iter(pids)
            with self.assertRaises(RuntimeError):
                self.check()
            self.assertFalse(any(call[:2] == ("am", "kill") for call in self.calls))

    def test_pid_must_change(self):
        self.pids = iter(["", "121", "121", "", "121"])
        with self.assertRaisesRegex(ValueError, "remained"):
            self.check()

    @patch("check_deferred_jump.time.sleep")
    def test_stale_ambiguous_or_rounded_position_is_not_a_restore(self, _):
        for marker in [probe.PENDING, probe.RESTORED + "\nDeferredJump " + probe.RESTORED,
                       probe.RESTORED.replace("-12.0", "-7.0"), probe.RESTORED.replace("103", "102")]:
            self.markers = iter([marker])
            with self.assertRaises(RuntimeError):
                probe.wait_for_marker(
                    lambda *args: self.device(["adb", "-s", "emulator-5554", "shell", *args], 1),
                    probe.RESTORED, attempts=1,
                )


if __name__ == "__main__":
    unittest.main()
