import io
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import Mock, patch

from scroll_benchmark import Device, await_log


class StreamingDevice(Device):
    def __init__(self, root, outcome):
        self.root = root
        self.log = root / "emissions"
        self.log.touch()
        self.outcome = outcome
        self.launched = False
        source = (
            "import pathlib,sys,time\n"
            "root=pathlib.Path(sys.argv[1]); args=sys.argv[2:]\n"
            "assert args[:2]==['logcat','-v'] and 'raw' in args and '-s' in args\n"
            "assert 'AndroidRuntime:E' not in args and 'crash' not in args\n"
            "assert '-d' not in args and '-t' not in args\n"
            "with open(root/'emissions') as stream:\n"
            " while True:\n"
            "  line=stream.readline()\n"
            "  if not line: time.sleep(.005); continue\n"
            "  if line.startswith('DISCONNECT'): print('device offline',flush=True); sys.exit(7)\n"
            "  print(line,end='',flush=True)\n"
        )
        self.command = [sys.executable, "-u", "-c", source, str(root)]

    def run(self, *args, timeout=90):
        if args[:2] == ("shell", "log"):
            self.emit(args[-1])
            return ""
        if args[:3] != ("shell", "am", "start"):
            raise AssertionError("unexpected adb call: " + str(args))
        self.launched = True
        self.launch_args = args
        token = args[args.index("token") + 1]
        if self.outcome == "launch_error":
            raise subprocess.CalledProcessError(1, ["am"])
        # A matching prefix, nested marker and another trial must all be ignored.
        self.emit(f'FAILED {token}x\nnoise RESULT {token} {{"bad":1}}\nRESULT stale {{}}')
        if self.outcome == "success":
            self.emit(f'RESULT {token} {{"frames":48}}')
            self.emit("noise\n" * 1500)
        elif self.outcome == "failed":
            self.emit(f'FAILED {token}')
        elif self.outcome == "malformed":
            self.emit(f'RESULT {token} {{')
        elif self.outcome == "disconnect":
            self.emit('DISCONNECT')
        return ""

    def emit(self, line):
        with self.log.open("a") as output:
            output.write(line + "\n")


class LiveTrialLogTest(unittest.TestCase):
    def run_trial(self, outcome, timeout=5):
        with tempfile.TemporaryDirectory() as temporary:
            device = StreamingDevice(Path(temporary), outcome)
            started = time.monotonic()
            spawn = subprocess.Popen
            children = []

            def track(*args, **kwargs):
                process = spawn(*args, **kwargs)
                children.append(process)
                return process

            with patch("scroll_benchmark.subprocess.Popen", side_effect=track):
                try:
                    return device.trial("list", "parchment", "steady", timeout=timeout)
                finally:
                    self.assertTrue(device.launched)
                    self.assertEqual(len(children), 1)
                    self.assertIsNotNone(children[0].poll(), "logcat must be reaped before returning")
                    self.assertLess(time.monotonic() - started, timeout + 3)

    def test_current_result_survives_noise_and_is_collected_after_stream_ready(self):
        self.assertEqual({"frames": 48}, self.run_trial("success"))

    def test_styled_extras_and_normal_cache_options_reach_the_original_activity(self):
        with tempfile.TemporaryDirectory() as temporary:
            device = StreamingDevice(Path(temporary), "success")
            extras = ("--ei", "prefetch_count", "2", "--ez", "prepared_content", "true")
            device.trial("carousel", "parchment", "reverse", 3, extras=extras)
            self.assertEqual(device.launch_args[-9:], (*extras, "--ei", "cache_size", "3"))

    def test_current_failure_and_malformed_json_are_reported(self):
        for outcome, message in (("failed", "FAILED"), ("malformed", "Invalid result")):
            with self.subTest(outcome=outcome), self.assertRaisesRegex(RuntimeError, message):
                self.run_trial(outcome)

    def test_disconnect_includes_adb_diagnostic(self):
        with self.assertRaisesRegex(RuntimeError, "device offline"):
            self.run_trial("disconnect")

    def test_failure_malformed_result_and_disconnect_never_include_raw_logs(self):
        for payload, expected in ((b'FAILED abc private\n', 'FAILED abc'),
                                  (b'FAILED abc inject\n', 'FAILED abc inject'),
                                  (b'RESULT abc {private\n', 'Invalid result for abc'),
                                  (b'private fragment', 'logcat exited (7) for abc while waiting for result')):
            reader = io.BytesIO(b'RESULT stale private\nAndroidRuntime: private\n' + payload)
            process = Mock(returncode=7)
            process.poll.return_value = 7
            with self.subTest(payload=payload), self.assertRaises(RuntimeError) as error:
                await_log(process, reader, 'abc', time.monotonic() + 1)
            self.assertEqual(expected, str(error.exception))

    def test_no_result_times_out_and_a_failed_launch_exits_promptly(self):
        with self.assertRaisesRegex(RuntimeError, "timed out"):
            self.run_trial("silence", 1.0)
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_trial("launch_error")
