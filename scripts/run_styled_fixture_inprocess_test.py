# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""In-process branch tests for scripts/run_styled_fixture.py."""

from __future__ import annotations

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import run_styled_fixture


class RunStyledFixtureInProcessTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def _run_with_clean_modules(self, argv: list[str]):
        orig_path = list(sys.path)
        orig_sb = sys.modules.pop("scroll_benchmark", None)
        try:
            with patch.object(sys, "argv", argv):
                return run_styled_fixture.main()
        finally:
            sys.path[:] = orig_path
            sys.modules.pop("scroll_benchmark", None)
            if orig_sb is not None:
                sys.modules["scroll_benchmark"] = orig_sb

    def test_missing_args_and_invalid_runner_name_exit(self) -> None:
        with self.assertRaisesRegex(SystemExit, "Usage:"):
            self._run_with_clean_modules(["run_styled_fixture.py"])

        bad_runner = self.root / "other.py"
        bad_runner.write_text("", encoding="utf-8")
        with self.assertRaisesRegex(SystemExit, "reconstructed paired, prepared or heavy"):
            self._run_with_clean_modules(["run_styled_fixture.py", str(bad_runner)])

    def test_mismatched_scroll_benchmark_module_exits(self) -> None:
        # Place runner in a directory WITHOUT scroll_benchmark.py so import resolves to scripts/scroll_benchmark.py
        runner = self.root / "paired_styled_prefetch.py"
        runner.write_text("", encoding="utf-8")
        with self.assertRaisesRegex(SystemExit, "must accompany its runner"):
            self._run_with_clean_modules(["run_styled_fixture.py", str(runner)])

    def test_dispatches_scroll_benchmark_directly_and_wraps_trial_errors(self) -> None:
        sb = self.root / "scroll_benchmark.py"
        sb.write_text(
            "import subprocess, sys\n"
            "Device = None\n"
            "def main():\n"
            "    class FakeLive(Device):\n"
            "        pass\n"
            "    return ('ran', list(sys.argv), Device)\n",
            encoding="utf-8",
        )
        result = self._run_with_clean_modules(["run_styled_fixture.py", str(sb), "--flag"])
        self.assertEqual(result[0], "ran")
        self.assertEqual(result[1], [str(sb.resolve()), "--flag"])
        device_cls = result[2]

        # Exercise FixtureDevice.trial success and RuntimeError/SubprocessError wrapping
        inst = object.__new__(device_cls)
        with patch.object(device_cls.__mro__[1], "trial", return_value="ok"):
            self.assertEqual(inst.trial("x"), "ok")
        with patch.object(
            device_cls.__mro__[1],
            "trial",
            side_effect=subprocess.CalledProcessError(1, ["adb"], stderr="device offline"),
        ):
            with self.assertRaises(Exception) as ctx:
                inst.trial("x")
            self.assertIn("device offline", str(ctx.exception))

    def test_dispatches_paired_runner_via_runpy(self) -> None:
        (self.root / "scroll_benchmark.py").write_text("Device = None\n", encoding="utf-8")
        marker = self.root / "ran.txt"
        runner = self.root / "paired_styled_prefetch.py"
        runner.write_text(
            "from pathlib import Path\nimport sys\n"
            f"Path({str(marker)!r}).write_text(' '.join(sys.argv[1:]), encoding='utf-8')\n",
            encoding="utf-8",
        )
        self._run_with_clean_modules(["run_styled_fixture.py", str(runner), "alpha", "beta"])
        self.assertEqual(marker.read_text(encoding="utf-8"), "alpha beta")
