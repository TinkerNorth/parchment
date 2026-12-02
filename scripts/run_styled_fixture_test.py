import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class OriginalFixtureTest(unittest.TestCase):
    def test_original_comparison_and_arguments_run_with_only_the_device_transport_replaced(self):
        wrapper = Path(__file__).with_name("run_styled_fixture.py")
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            original = directory / "scroll_benchmark.py"
            original.write_text("class Device: pass\ndef compare(): return 'geometry and pixels'\n")
            fixture = directory / "paired_styled_prefetch.py"
            fixture.write_text(
                "import json, sys\nfrom scroll_benchmark import Device, compare\n"
                "print(json.dumps([compare(), Device.__module__, sys.argv[1:]]))\n"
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
                "def main():\n print(Device.__module__, sys.argv[1])\n return 1\n"
            )
            result = subprocess.run([sys.executable, str(wrapper), str(runner), "jump"],
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode, 1)
            self.assertEqual(result.stdout.strip(), "parchment_live_capture jump")
