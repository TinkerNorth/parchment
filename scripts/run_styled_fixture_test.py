import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class OriginalFixtureTest(unittest.TestCase):
    def test_old_runner_cannot_record_raw_adb_errors(self):
        wrapper = Path(__file__).with_name("run_styled_fixture.py")
        with tempfile.TemporaryDirectory() as temporary:
            runner = Path(temporary) / "scroll_benchmark.py"
            runner.write_text(
                "import subprocess\nfrom unittest.mock import patch\n"
                "def main():\n"
                "    failure = subprocess.CalledProcessError(7, ['adb', 'private'], stderr='private')\n"
                "    with patch('subprocess.Popen', side_effect=failure):\n"
                "        try:\n"
                "            Device('serial').trial('list', 'parchment', 'steady')\n"
                "        except (RuntimeError, subprocess.SubprocessError) as exc:\n"
                "            print(str(exc) + (getattr(exc, 'stderr', None) or ''))\n"
            )
            result = subprocess.run([sys.executable, str(wrapper), str(runner)],
                                    capture_output=True, text=True, check=True)
            self.assertEqual(result.stdout.strip(), "adb exited (7)")

    def test_original_comparison_and_arguments_run_with_only_the_device_transport_replaced(self):
        wrapper = Path(__file__).with_name("run_styled_fixture.py")
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            original = directory / "scroll_benchmark.py"
            original.write_text("class Device: pass\ndef compare(): return 'geometry and pixels'\n")
            fixture = directory / "paired_styled_prefetch.py"
            fixture.write_text(
                "import json, sys\nfrom scroll_benchmark import Device, compare\n"
                "print(json.dumps([compare(), Device.run.__module__, sys.argv[1:]]))\n"
            )
            result = subprocess.run([sys.executable, str(wrapper), str(fixture), "--workload", "reverse"],
                                    check=True, stdout=subprocess.PIPE, text=True)
            self.assertEqual(json.loads(result.stdout),
                             ["geometry and pixels", "parchment_live_capture", ["--workload", "reverse"]])

    def test_heavy_main_uses_live_device_and_returns_comparison_failure(self):
        wrapper = Path(__file__).with_name("run_styled_fixture.py")
        with tempfile.TemporaryDirectory() as temporary:
            runner = Path(temporary) / "scroll_benchmark.py"
            runner.write_text(
                "import sys\nclass Device: pass\n"
                "def main():\n print(Device.run.__module__, sys.argv[1])\n return 1\n"
            )
            result = subprocess.run([sys.executable, str(wrapper), str(runner), "jump"],
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode, 1)
            self.assertEqual(result.stdout.strip(), "parchment_live_capture jump")
