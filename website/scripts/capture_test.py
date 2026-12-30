"""Test the checked-in capture recipes without touching a device."""
from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch
import zipfile

WEBSITE = Path(__file__).resolve().parents[1]
if str(WEBSITE / "capture") not in sys.path:
    sys.path.insert(0, str(WEBSITE / "capture"))
import encode


class CaptureRecipesTest(unittest.TestCase):
    def setUp(self):
        self.manifest = encode.load_manifest()
        self.clips = {clip["id"]: clip for clip in self.manifest["clips"]}

    def dry_run(self, *options):
        output = StringIO()
        with redirect_stdout(output), patch.object(encode, "subprocess") as processes:
            self.assertEqual(encode.main(["--dry-run", "--capture", *options]), 0)
            self.assertEqual(processes.mock_calls, [])
        return output.getvalue()

    def test_catalog_tracks_next_while_each_clip_keeps_its_sample_snapshot(self):
        versions = json.loads((WEBSITE / "versions.json").read_text(encoding="utf-8"))
        self.assertEqual(self.manifest["sampleRef"], versions["next"]["commit"])
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for cid in self.clips:
                (root / f"{cid}.gif").write_bytes(b"GIF89a" + bytes(7))
            archive = root / "clips.zip"
            with redirect_stdout(StringIO()):
                encode.bundle_gifs(self.manifest, self.manifest["clips"], root, archive)
            with zipfile.ZipFile(archive) as bundle:
                contents = json.loads(bundle.read("manifest.json"))
        self.assertEqual(contents["sampleRef"], versions["next"]["commit"])
        self.assertEqual(
            {item["id"]: item["sampleRef"] for item in contents["clips"]},
            {cid: item["sampleRef"] for cid, item in self.clips.items()},
        )
        self.assertEqual(len({item["sampleRef"] for item in contents["clips"]}), 3)

    def test_every_clip_has_a_complete_device_free_command_preview(self):
        output = self.dry_run("--serial", "test-device")
        self.assertEqual(output.count("adb -s test-device shell am start"), len(self.clips))
        self.assertEqual(output.count("ffmpeg -nostdin"), 3 * len(self.clips))
        for cid in self.clips:
            self.assertIn(f"=== {cid} (", output)

    def test_typed_carousel_and_short_loop_extras_and_application_override(self):
        output = self.dry_run("--clip", "carousel-m3", "--clip", "loop")
        self.assertIn("mobi.parchment.sample/mobi.parchment.DemoActivity", output)
        self.assertIn("--es carousel_preset CENTERED_HERO", output)
        self.assertIn("--ez carousel_circular true", output)
        self.assertIn("--es carousel_indicator EXPANDING_PILL", output)
        self.assertIn("--ez carousel_parallax true", output)
        self.assertIn("--ez shortLoop true", output)
        override = self.dry_run("--clip", "deck", "--app-id", "example.capture")
        self.assertIn("example.capture/mobi.parchment.SpatialGalleryActivity", override)
        self.assertIn("run-as example.capture", override)

    def test_television_replays_the_warmed_rails_and_preserves_the_recorded_framing(self):
        output = self.dry_run("--clip", "tv-browse", "--serial", "test")
        self.assertIn("-a android.intent.action.MAIN", output)
        self.assertIn("-c android.intent.category.LEANBACK_LAUNCHER", output)
        self.assertIn("mobi.parchment.sample/mobi.parchment.MenuActivity", output)
        self.assertNotIn("--es capture", output)
        warmup, recording = output.split("shell screenrecord")
        for stage in (warmup, recording):
            self.assertEqual(stage.count("input keyevent KEYCODE_DPAD_RIGHT"), 4)
            self.assertEqual(stage.count("input keyevent KEYCODE_DPAD_LEFT"), 4)
            self.assertEqual(stage.count("input keyevent KEYCODE_DPAD_UP"), 1)
            self.assertEqual(stage.count("input keyevent KEYCODE_DPAD_DOWN"), 1)
        self.assertIn("input keyevent KEYCODE_DPAD_DOWN && sleep 1.05", recording)
        self.assertIn("-vf crop=1920:1080:0:0", output)
        self.assertIn("fps=30,trim=start_frame=15:end_frame=284,setpts=PTS-STARTPTS", output)
        self.assertIn("scale=810:456:flags=lanczos,pad=810:540:0:42:color=0x2e3440", output)
        self.assertIn("-quality 90 -compression_level 6", output)
        self.assertIn("-quality 88 -compression_level 6", output)

    def test_live_capture_runs_previewed_commands_in_order(self):
        clip = self.clips["tv-browse"]
        with tempfile.TemporaryDirectory() as directory:
            preview = self.dry_run("--clip", "tv-browse", "--input-dir", directory, "--serial", "test")
            device = Mock()
            device.record.return_value.wait.return_value = 0
            device.record.return_value.poll.return_value = 0
            with patch.object(encode, "_run_cmd", device.command), patch.object(encode.subprocess, "Popen", device.record):
                encode._run_live_capture(self.manifest, clip, Path(directory), serial="test", app_id=None)
            self.assertEqual(
                [encode._format_cmd(call.args[0]) for call in device.method_calls],
                [line.strip() for line in preview.splitlines() if line.strip().startswith("adb ")],
            )

    def test_invalid_device_inputs_fail_before_any_command_runs(self):
        for bad_action in [
            {"type": "key", "keycode": "KEYCODE_DPAD_RIGHT; echo invalid"},
            {"type": "key", "keycode": "KEYCODE_POWER"},
            {"type": "key", "keycode": "KEYCODE_DPAD_UP", "count": True},
            {"type": "key", "keycode": "KEYCODE_DPAD_UP", "count": 0},
            {"type": "key", "keycode": "KEYCODE_DPAD_UP", "count": 1000000},
        ]:
            clip = {**self.clips["tv-browse"], "gestureSwipes": [bad_action]}
            with (
                self.subTest(action=bad_action),
                patch.object(encode, "_run_cmd") as command,
                patch.object(encode, "subprocess") as processes,
            ):
                with self.assertRaises(ValueError):
                    encode._run_live_capture(self.manifest, clip, Path("."), serial=None, app_id=None)
                command.assert_not_called()
                self.assertEqual(processes.mock_calls, [])

    def test_malformed_later_scene_prevents_the_entire_device_batch(self):
        self.clips["carousel-m3"]["scene"]["extraArgs"]["carousel_preset"] = "bad; echo invalid"
        error = StringIO()
        with (
            patch.object(encode, "load_manifest", return_value=self.manifest),
            patch.object(encode, "_run_live_capture") as capture,
            patch.object(encode, "_run_cmd") as command,
            redirect_stderr(error),
        ):
            result = encode.main(["--capture", "--clip", "depth", "--clip", "carousel-m3"])
        self.assertNotEqual(result, 0)
        self.assertIn("carousel-m3", error.getvalue())
        capture.assert_not_called()
        command.assert_not_called()


if __name__ == "__main__":
    unittest.main()
