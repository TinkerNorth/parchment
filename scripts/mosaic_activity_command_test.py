# SPDX-License-Identifier: Apache-2.0
"""Exercise the documented offline Activity check without invoking adb."""

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_activities_test import activity_inputs


class MosaicActivityCommandTest(unittest.TestCase):
    def test_both_rates_pass_only_with_the_complete_original_inputs(self):
        with tempfile.TemporaryDirectory() as folder:
            paths = [Path(folder) / name for name in ("plan", "expectations", "starts", "events")]
            inputs = activity_inputs(hz="both")
            for path, lines in zip(paths, inputs, strict=True):
                path.write_bytes("".join(lines).encode())
            command = [sys.executable, "-B", Path(__file__).with_name("check_mosaic_activities.py"),
                       "--serial", "emulator-5578", "--session", "test", "--squares", "1", *paths]
            for missing in (None, *paths):
                with self.subTest(missing=missing):
                    if missing:
                        previous = missing.read_bytes()
                        missing.write_bytes(previous.rsplit(b"\n", 2)[0] + b"\n")
                    before = [path.read_bytes() for path in paths]
                    result = subprocess.run(command, capture_output=True, text=True)
                    self.assertEqual(2 if missing else 0, result.returncode, result.stderr)
                    if missing:
                        self.assertNotIn("Traceback", result.stderr)
                        self.assertEqual("", result.stdout)
                    else:
                        self.assertIn("Verified", result.stdout)
                    self.assertEqual(before, [path.read_bytes() for path in paths])
                    if missing:
                        missing.write_bytes(previous)


if __name__ == "__main__":
    unittest.main()
