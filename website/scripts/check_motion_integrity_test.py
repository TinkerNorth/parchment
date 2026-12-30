"""Empirical unit tests for motion media integrity checks and capture/encode helpers."""
import hashlib
import json
import os
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
WEBSITE_DIR = SCRIPTS_DIR.parent
CAPTURE_DIR = WEBSITE_DIR / "capture"

if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))
if str(CAPTURE_DIR) not in sys.path:
    sys.path.insert(0, str(CAPTURE_DIR))

import check_motion_integrity as integrity  # noqa: E402
import encode as capture_encode  # noqa: E402


def _run_ffmpeg(*args: str) -> None:
    proc = subprocess.run(
        ["ffmpeg", "-nostdin", "-v", "error", "-y", *args],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg failed ({proc.returncode}): {proc.stderr}")


def _make_seamless_mp4(
    dest: Path,
    *,
    width: int = 810,
    height: int = 540,
    fps: int = 30,
    pix_fmt: str = "yuv420p",
    faststart: bool = True,
    with_audio: bool = False,
    extra_vf: str = "",
) -> None:
    """Create a 1.0s synthetic loop-seamless H.264 clip with rich visual texture."""
    half_frames = max(2, fps // 2)
    base_vf = (
        f"testsrc2=size={width}x{height}:rate={fps}:duration=2,"
        f"trim=end_frame={half_frames + 1},setpts=PTS-STARTPTS,"
        f"split[fwd][rev];"
        f"[rev]trim=start_frame=1,reverse,trim=start_frame=1,setpts=PTS-STARTPTS[back];"
        f"[fwd][back]concat=n=2:v=1:a=0,settb=1/{fps},setpts=N,fps={fps}"
    )
    if extra_vf:
        base_vf = f"{base_vf},{extra_vf}"
    base_vf = f"{base_vf},format={pix_fmt}"
    cmd = ["-f", "lavfi", "-i", base_vf]
    if with_audio:
        cmd.extend(["-f", "lavfi", "-t", "1", "-i", "anullsrc=r=44100:cl=stereo"])
    cmd.extend(["-c:v", "libx264", "-preset", "ultrafast", "-crf", "23", "-g", str(fps)])
    if with_audio:
        cmd.extend(["-c:a", "aac", "-shortest"])
    else:
        cmd.append("-an")
    if faststart:
        cmd.extend(["-movflags", "+faststart"])
    cmd.append(str(dest))
    _run_ffmpeg(*cmd)


def _make_poster_and_thumb(mp4: Path, poster: Path, thumb: Path, ts: float = 0.0) -> None:
    _run_ffmpeg(
        "-ss",
        str(ts),
        "-i",
        str(mp4),
        "-frames:v",
        "1",
        "-vf",
        "scale=810:540:flags=lanczos",
        "-c:v",
        "libwebp",
        "-quality",
        "77",
        str(poster),
    )
    _run_ffmpeg(
        "-ss",
        str(ts),
        "-i",
        str(mp4),
        "-frames:v",
        "1",
        "-vf",
        "scale=180:120:flags=lanczos",
        "-c:v",
        "libwebp",
        "-quality",
        "75",
        str(thumb),
    )


def _make_gif(mp4: Path, gif: Path, *, width: int = 390, fps: int = 15, loop: int = 0) -> None:
    filt = (
        f"[0:v]fps={fps},scale={width}:-2:flags=lanczos,split[colors][frames];"
        "[colors]palettegen=max_colors=192[palette];"
        "[frames][palette]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle"
    )
    _run_ffmpeg("-i", str(mp4), "-filter_complex", filt, "-loop", str(loop), "-f", "gif", str(gif))


def _sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _synthetic_manifest(
    clip_id: str = "synth",
    *,
    capture_kind: str = "scripted-reverse-loop",
    mode: str = "return",
    loop_seam_required: bool = True,
    duration_range: list[float] | None = None,
    poster_ts: float = 0.0,
    approved_reference: dict | None = None,
) -> dict:
    clip: dict = {
        "id": clip_id,
        "sample": "synthetic-sample",
        "sampleRef": "0" * 40,
        "scene": {
            "activity": "mobi.parchment.DemoActivity",
            "extraKey": "preset",
            "extraValue": "synthetic",
            "shortLoop": False,
        },
        "captureKind": capture_kind,
        "captureLabel": (
            "Released touch gesture recording (API 35)"
            if capture_kind == "released-gesture"
            else "Deterministic layout walk (reverse loop)"
        ),
        "device": {
            "apiLevel": 35,
            "androidVersion": "15",
            "displayPx": "960x1440",
            "contentAreaPx": "960x640",
            "densityScale": 2,
            "densityDpi": 320,
            "orientation": "portrait",
        },
        "crop": "960:640:0:400",
        "hold": None,
        "encode": {
            "width": 810,
            "height": 540,
            "fps": 30,
            "codec": "libx264",
            "pixelFormat": "yuv420p",
            "preset": "slow",
            "crf": 23,
            "gop": 75,
            "movflags": "+faststart",
            "mode": mode,
        },
        "posterTimestampSec": poster_ts,
        "expectedDurationRangeSec": duration_range or [0.85, 1.2],
        "loopSeam": {
            "required": loop_seam_required,
            "maxMad": 5.0 if loop_seam_required else None,
        },
    }
    if capture_kind == "released-gesture":
        clip["screenrecord"] = {
            "timeLimitSec": 7,
            "bitRateBps": 26000000,
            "showTouches": False,
        }
        clip["gestureSwipes"] = [
            {"type": "swipe", "x1": 480, "y1": 900, "x2": 480, "y2": 500, "durationMs": 350}
        ]
    else:
        clip["scrollPositions"] = [0, 500]
        clip["scrollTiming"] = {"steps": 12, "holdFrames": 4, "rawFrameCount": 16}
    if approved_reference is not None:
        clip["approvedReference"] = approved_reference

    return {
        "schemaVersion": 1,
        "sampleRef": "0" * 40,
        "device": dict(clip["device"]),
        "crop": "960:640:0:400",
        "output": {
            "video": {
                "width": 810,
                "height": 540,
                "fps": 30,
                "codec": "libx264",
                "pixelFormat": "yuv420p",
                "preset": "slow",
                "crf": 23,
                "gop": 75,
                "movflags": "+faststart",
                "audioStreams": 0,
            },
            "poster": {"width": 810, "height": 540, "codec": "libwebp", "quality": 77},
            "thumb": {"width": 180, "height": 120, "codec": "libwebp", "quality": 75},
            "gif": {"width": 390, "height": 260, "fps": 15, "maxColors": 192, "loop": 0},
        },
        "clips": [clip],
    }


def _write_synthetic_demos(path: Path) -> None:
    path.write_text(json.dumps([{"id": "synth", "sample": "synthetic-sample"}]), encoding="utf-8")


class MotionIntegrityFailureDetectorTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.motion_dir = self.root / "motion"
        self.gifs_dir = self.root / "gifs"
        self.motion_dir.mkdir()
        self.gifs_dir.mkdir()
        self.manifest_path = self.root / "manifest.json"
        self.demos_path = self.root / "demos.json"
        _write_synthetic_demos(self.demos_path)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_catalog_preserves_order_and_allows_shared_samples(self) -> None:
        demos = [
            {"id": "second", "sample": "shared", "description": 'A "quoted" label with {braces}'},
            {"sample": "shared", "id": "first"},
        ]
        self.demos_path.write_text(json.dumps(demos), encoding="utf-8")
        self.assertEqual(integrity.read_demo_pairs(self.demos_path), [("second", "shared"), ("first", "shared")])

    def test_catalog_rejects_malformed_entries_and_duplicate_ids(self) -> None:
        demo = {"id": "synth", "sample": "synthetic-sample"}
        for catalog, problem in [
            ({}, "non-empty array"),
            ([], "non-empty array"),
            ([demo, None], "must be an object"),
            ([{"sample": "sample"}], "id must be a non-empty string"),
            ([{"id": "synth", "sample": "  "}], "sample must be a non-empty string"),
            ([{"id": 7, "sample": "sample"}], "id must be a non-empty string"),
            ([demo, {**demo, "sample": "other"}], "Duplicate demo id"),
        ]:
            with self.subTest(catalog=catalog):
                self.demos_path.write_text(json.dumps(catalog), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, problem):
                    integrity.read_demo_pairs(self.demos_path)

    def test_invalid_json_and_mismatched_samples_fail_integrity_check(self) -> None:
        self._create_valid_fixture()
        for text, problem in [
            ("[", "Invalid motion catalog"),
            (json.dumps([{"id": "synth", "sample": "other"}]), "do not match"),
        ]:
            with self.subTest(catalog=text):
                self.demos_path.write_text(text, encoding="utf-8")
                errors, _ = integrity.verify_all(self.manifest_path, self.demos_path, self.motion_dir)
                self.assertEqual(len(errors), 1, errors)
                self.assertIn(problem, errors[0])
                self.assertIn(str(self.demos_path), errors[0])

    def _create_valid_fixture(self) -> dict:
        mp4 = self.motion_dir / "synth.mp4"
        poster = self.motion_dir / "synth.webp"
        thumb = self.motion_dir / "synth-thumb.webp"
        gif = self.gifs_dir / "synth.gif"
        _make_seamless_mp4(mp4)
        _make_poster_and_thumb(mp4, poster, thumb, ts=0.0)
        _make_gif(mp4, gif)
        ref = {
            "frameCount": 30,
            "durationSec": 1.0,
            "mp4Bytes": mp4.stat().st_size,
            "mp4Sha256": _sha256(mp4),
            "posterBytes": poster.stat().st_size,
            "posterSha256": _sha256(poster),
            "thumbBytes": thumb.stat().st_size,
            "thumbSha256": _sha256(thumb),
        }
        manifest = _synthetic_manifest("synth", approved_reference=ref)
        self.manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        return manifest

    def test_valid_synthetic_clip_poster_thumb_and_gif_passes(self) -> None:
        self._create_valid_fixture()
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            gifs_dir=self.gifs_dir,
            check_gifs=True,
        )
        self.assertEqual(errors, [])
        self.assertEqual(len(reports), 1)
        report = reports[0]
        self.assertEqual(report.errors, [])
        self.assertEqual(report.frame_count, 30)
        self.assertTrue(report.faststart)
        self.assertIsNotNone(report.seam_mad)
        self.assertLess(report.seam_mad, 5.0)
        self.assertIsNotNone(report.poster_mad)
        self.assertLess(report.poster_mad, 5.0)
        self.assertIsNotNone(report.thumb_mad)
        self.assertLess(report.thumb_mad, 8.0)
        self.assertEqual(report.gif_frame_count, 15)

    def test_corrupt_truncated_mp4_fails_decode_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        raw = mp4.read_bytes()
        mp4.write_bytes(raw[: max(128, len(raw) // 3)])
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("decode" in e.lower() or "faststart" in e.lower() or "truncated" in e.lower() for e in all_errors),
            f"Expected decode failure, got: {all_errors}",
        )

    def test_corrupt_bitstream_with_intact_atoms_fails_strict_decode(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        atoms = integrity.parse_mp4_atoms(mp4)
        mdat_offset, mdat_size = next((off, sz) for name, off, sz in atoms if name == "mdat")
        data = bytearray(mp4.read_bytes())
        # Corrupt H.264 payload bytes inside mdat while leaving every ISO BMFF header intact.
        payload_start = mdat_offset + 8
        payload_end = mdat_offset + mdat_size
        for i in range(payload_start, payload_end):
            data[i] ^= 0xFF
        mp4.write_bytes(bytes(data))

        fs_ok, _ = integrity.check_faststart(mp4)
        self.assertTrue(fs_ok, "Atom structure and +faststart should remain intact")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("decode failed" in e.lower() for e in all_errors),
            f"Expected strict decode failure with intact atoms, got: {all_errors}",
        )

    def test_wrong_resolution_fails_resolution_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(mp4, width=640, height=480)
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("810x540" in e and "640x480" in e for e in all_errors),
            f"Expected resolution failure mentioning 640x480 vs 810x540, got: {all_errors}",
        )

    def test_audio_stream_present_fails_zero_audio_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(mp4, with_audio=True)
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("audio" in e.lower() for e in all_errors),
            f"Expected audio stream failure, got: {all_errors}",
        )

    def test_wrong_pixel_format_fails_pix_fmt_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(mp4, pix_fmt="yuv444p")
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("pixel format" in e.lower() or "yuv444p" in e.lower() for e in all_errors),
            f"Expected pixel format failure, got: {all_errors}",
        )

    def test_missing_faststart_fails_moov_before_mdat_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(mp4, faststart=False)
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("faststart" in e.lower() or "moov" in e.lower() for e in all_errors),
            f"Expected faststart failure, got: {all_errors}",
        )

    def test_wrong_fps_fails_cadence_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(mp4, fps=15)
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("fps" in e.lower() or "cadence" in e.lower() for e in all_errors),
            f"Expected FPS/cadence failure, got: {all_errors}",
        )

    def test_broken_pts_stall_fails_cadence_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        # Build VFR stream with an explicit 0.4s PTS gap at frame 15.
        _run_ffmpeg(
            "-f",
            "lavfi",
            "-i",
            "testsrc2=size=810x540:rate=30:duration=1",
            "-vf",
            "setpts=if(gte(N\\,15)\\,PTS+0.4/TB\\,PTS),format=yuv420p",
            "-fps_mode",
            "passthrough",
            "-an",
            "-c:v",
            "libx264",
            "-preset",
            "ultrafast",
            "-movflags",
            "+faststart",
            str(mp4),
        )
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("pts" in e.lower() or "gap" in e.lower() or "stall" in e.lower() for e in all_errors),
            f"Expected PTS stall/gap failure, got: {all_errors}",
        )

    def test_single_inserted_black_frame_fails_blank_frame_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(
            mp4,
            extra_vf="drawbox=x=0:y=0:w=iw:h=ih:color=black:t=fill:enable='eq(n,15)'",
        )
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("blank" in e.lower() and "15" in e for e in all_errors),
            f"Expected blank-frame failure citing frame 15, got: {all_errors}",
        )

    def test_single_inserted_flat_midgray_frame_fails_blank_frame_check(self) -> None:
        self._create_valid_fixture()
        mp4 = self.motion_dir / "synth.mp4"
        _make_seamless_mp4(
            mp4,
            extra_vf="drawbox=x=0:y=0:w=iw:h=ih:color=0x808080:t=fill:enable='eq(n,10)'",
        )
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("blank" in e.lower() and "10" in e for e in all_errors),
            f"Expected flat/blank-frame failure citing frame 10, got: {all_errors}",
        )

    def test_discontinuous_loop_seam_fails_when_required_and_passes_when_not_required(self) -> None:
        mp4 = self.motion_dir / "synth.mp4"
        poster = self.motion_dir / "synth.webp"
        thumb = self.motion_dir / "synth-thumb.webp"
        # First 15 frames = testsrc2, last 15 frames = smptehdbars (visually completely different).
        _run_ffmpeg(
            "-f",
            "lavfi",
            "-i",
            "testsrc2=size=810x540:rate=30:duration=0.5",
            "-f",
            "lavfi",
            "-i",
            "smptehdbars=size=810x540:rate=30:duration=0.5",
            "-filter_complex",
            "[0:v][1:v]concat=n=2:v=1:a=0,format=yuv420p",
            "-an",
            "-c:v",
            "libx264",
            "-preset",
            "ultrafast",
            "-movflags",
            "+faststart",
            str(mp4),
        )
        _make_poster_and_thumb(mp4, poster, thumb)

        # Required seam -> MUST fail.
        manifest_req = _synthetic_manifest("synth", loop_seam_required=True)
        self.manifest_path.write_text(json.dumps(manifest_req), encoding="utf-8")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("seam" in e.lower() for e in all_errors),
            f"Expected loop seam failure, got: {all_errors}",
        )

        # Gesture clip (seam not required) -> MUST pass.
        manifest_live = _synthetic_manifest(
            "synth",
            capture_kind="released-gesture",
            mode="live",
            loop_seam_required=False,
        )
        self.manifest_path.write_text(json.dumps(manifest_live), encoding="utf-8")
        errors_live, reports_live = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        self.assertEqual(errors_live, [])
        self.assertEqual(reports_live[0].errors, [])

    def test_mismatched_poster_and_thumb_fail_fidelity_checks(self) -> None:
        self._create_valid_fixture()
        # Replace poster with visually unrelated smptehdbars frame.
        _run_ffmpeg(
            "-f",
            "lavfi",
            "-i",
            "smptehdbars=size=810x540:rate=1:duration=1",
            "-frames:v",
            "1",
            "-c:v",
            "libwebp",
            "-quality",
            "77",
            str(self.motion_dir / "synth.webp"),
        )
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("poster" in e.lower() and "mad" in e.lower() for e in all_errors),
            f"Expected poster fidelity failure, got: {all_errors}",
        )

        # Restore valid poster, swap thumb instead.
        _make_poster_and_thumb(
            self.motion_dir / "synth.mp4",
            self.motion_dir / "synth.webp",
            self.motion_dir / "synth-thumb.webp",
        )
        _run_ffmpeg(
            "-f",
            "lavfi",
            "-i",
            "smptehdbars=size=180x120:rate=1:duration=1",
            "-frames:v",
            "1",
            "-c:v",
            "libwebp",
            "-quality",
            "75",
            str(self.motion_dir / "synth-thumb.webp"),
        )
        errors2, reports2 = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors2 = errors2 + [e for r in reports2 for e in r.errors]
        self.assertTrue(
            any("thumb" in e.lower() and "mad" in e.lower() for e in all_errors2),
            f"Expected thumbnail fidelity failure, got: {all_errors2}",
        )

    def test_gif_non_infinite_loop_and_wrong_size_fail(self) -> None:
        self._create_valid_fixture()
        _make_gif(self.motion_dir / "synth.mp4", self.gifs_dir / "synth.gif", width=300, loop=1)
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            gifs_dir=self.gifs_dir,
            check_gifs=True,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(any("390x260" in e for e in all_errors), f"Expected GIF size error: {all_errors}")
        self.assertTrue(
            any("loop" in e.lower() or "netscape" in e.lower() for e in all_errors),
            f"Expected GIF infinite-loop error: {all_errors}",
        )

    def test_manifest_and_directory_completeness_rejects_orphan_files(self) -> None:
        self._create_valid_fixture()
        (self.motion_dir / "orphan.mp4").write_bytes(b"not-declared")
        errors, _ = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
        )
        self.assertTrue(any("orphan.mp4" in e for e in errors), f"Expected orphan file error: {errors}")

    def test_reference_sha256_mismatch_fails_when_enforced(self) -> None:
        self._create_valid_fixture()
        manifest = json.loads(self.manifest_path.read_text(encoding="utf-8"))
        manifest["clips"][0]["approvedReference"]["mp4Sha256"] = "0" * 64
        self.manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=True,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(any("sha256" in e.lower() for e in all_errors), f"Expected sha256 error: {all_errors}")

    def test_out_of_range_duration_fails_duration_check(self) -> None:
        self._create_valid_fixture()
        manifest = json.loads(self.manifest_path.read_text(encoding="utf-8"))
        manifest["clips"][0]["expectedDurationRangeSec"] = [4.0, 5.0]
        self.manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("duration" in e.lower() and "outside" in e.lower() for e in all_errors),
            f"Expected duration range error, got: {all_errors}",
        )

    def test_gif_encoder_cache_rejects_stale_encoder_digest(self) -> None:
        self._create_valid_fixture()
        live = integrity.current_ffmpeg_encoder_identity()
        gif_sha = _sha256(self.gifs_dir / "synth.gif")
        cache_path = self.root / "motion.json"

        # Matching encoder digest passes
        cache_path.write_text(
            json.dumps(
                {
                    "encoder": live,
                    "synth.gif": {
                        "key": "recipe" + live["digest"] + "input",
                        "encoder": live["digest"],
                        "digest": gif_sha,
                        "duration": 1.0,
                    },
                }
            ),
            encoding="utf-8",
        )
        errors_ok, reports_ok = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            gifs_dir=self.gifs_dir,
            check_gifs=True,
            cache_json_path=cache_path,
        )
        self.assertEqual(errors_ok, [])
        self.assertEqual(reports_ok[0].errors, [])

        # Stale encoder digest fails loudly
        stale_digest = "f" * 64
        cache_path.write_text(
            json.dumps(
                {
                    "encoder": {**live, "digest": stale_digest},
                    "synth.gif": {
                        "key": "recipe" + stale_digest + "input",
                        "encoder": stale_digest,
                        "digest": gif_sha,
                        "duration": 1.0,
                    },
                }
            ),
            encoding="utf-8",
        )
        errors_stale, _ = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            gifs_dir=self.gifs_dir,
            check_gifs=True,
            cache_json_path=cache_path,
        )
        self.assertTrue(
            any("encoder digest" in e.lower() for e in errors_stale),
            f"Expected stale encoder digest failure, got: {errors_stale}",
        )

        # Mismatched encoder signature (even with matching digest), mismatched per-clip encoder, and key=None
        cache_path.write_text(
            json.dumps(
                {
                    "encoder": {**live, "signature": "ffmpeg version 0.0\nbuilt with spoof"},
                    "synth.gif": {
                        "key": None,
                        "encoder": "a" * 64,
                        "digest": gif_sha,
                        "duration": 1.0,
                    },
                }
            ),
            encoding="utf-8",
        )
        errors_bad_fields, _ = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            gifs_dir=self.gifs_dir,
            check_gifs=True,
            cache_json_path=cache_path,
        )
        self.assertTrue(
            any("signature" in e.lower() for e in errors_bad_fields),
            f"Expected encoder signature failure, got: {errors_bad_fields}",
        )
        self.assertTrue(
            any("entry encoder digest" in e.lower() for e in errors_bad_fields),
            f"Expected per-clip encoder digest failure, got: {errors_bad_fields}",
        )
        self.assertTrue(
            any("cache key" in e.lower() for e in errors_bad_fields),
            f"Expected cache key failure for key=None, got: {errors_bad_fields}",
        )

    def test_schema_errors_return_early_without_crashing_and_reject_booleans(self) -> None:
        bad_manifest = {
            "schemaVersion": True,
            "sampleRef": "0" * 40,
            "device": {"apiLevel": 35, "contentAreaPx": "960x640", "densityScale": 2},
            "crop": "960:640:0:400",
            "output": {"video": {}, "poster": {}, "thumb": {}, "gif": {}},
            "clips": [
                {
                    "id": "broken",
                    "sample": "synthetic-sample",
                    "sampleRef": "0" * 40,
                    "scene": {"activity": "mobi.parchment.DemoActivity"},
                    "captureKind": "scripted-reverse-loop",
                    "captureLabel": "Walk",
                    "device": {"apiLevel": 35, "contentAreaPx": "960x640", "densityScale": 2},
                    "crop": "960:640:0:400",
                    "scrollPositions": [False, True],
                    "scrollTiming": {"steps": True},
                    "posterTimestampSec": False,
                    "expectedDurationRangeSec": [True, 2.0],
                    # Intentionally omit encode and loopSeam to prove no KeyError occurs
                }
            ],
        }
        self.manifest_path.write_text(json.dumps(bad_manifest), encoding="utf-8")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
        )
        self.assertEqual(reports, [])
        self.assertTrue(any("schemaVersion" in e for e in errors), errors)
        self.assertTrue(any("scrollPositions" in e for e in errors), errors)
        self.assertTrue(any("scrollTiming.steps" in e for e in errors), errors)
        self.assertTrue(any("posterTimestampSec" in e for e in errors), errors)
        self.assertTrue(any("expectedDurationRangeSec" in e for e in errors), errors)
        self.assertTrue(any("missing encode" in e for e in errors), errors)

    def test_validate_manifest_schema_accepts_tv_profile_and_rejects_bad_tv_profiles(self) -> None:
        base_clip = {
            "id": "tv-browse",
            "sample": "coastal-shelves",
            "sampleRef": "0" * 40,
            "scene": {"activity": "mobi.parchment.MenuActivity"},
            "captureKind": "released-gesture",
            "captureLabel": "1080p Google TV D-pad browse loop (API 36)",
            "device": {
                "formFactor": "tv",
                "apiLevel": 36,
                "androidVersion": "16",
                "displayPx": "1920x1080",
                "contentAreaPx": "1920x1080",
                "densityScale": 2,
                "densityDpi": 320,
                "orientation": "landscape",
            },
            "crop": "1920:1080:0:0",
            "screenrecord": {"timeLimitSec": 16, "bitRateBps": 16000000, "showTouches": False},
            "gestureSwipes": [{"type": "key", "keycode": "KEYCODE_DPAD_RIGHT"}],
            "hold": None,
            "encode": {
                "width": 810,
                "height": 540,
                "fps": 30,
                "codec": "libx264",
                "pixelFormat": "yuv420p",
                "preset": "slow",
                "crf": 20,
                "gop": 30,
                "movflags": "+faststart",
                "mode": "live",
            },
            "posterTimestampSec": 0.0,
            "expectedDurationRangeSec": [8.7, 9.2],
            "loopSeam": {"required": True, "maxMad": 5.0},
        }
        manifest = {
            "schemaVersion": 1,
            "sampleRef": "0" * 40,
            "device": {"apiLevel": 35, "contentAreaPx": "960x640", "densityScale": 2},
            "crop": "960:640:0:400",
            "output": {"video": {}, "poster": {}, "thumb": {}, "gif": {}},
            "clips": [base_clip],
        }
        self.assertEqual(integrity.validate_manifest_schema(manifest), [])

        bad_api = json.loads(json.dumps(manifest))
        bad_api["clips"][0]["device"]["apiLevel"] = 34
        self.assertTrue(
            any("apiLevel in (35, 36)" in e for e in integrity.validate_manifest_schema(bad_api))
        )

        bad_size = json.loads(json.dumps(manifest))
        bad_size["clips"][0]["device"]["contentAreaPx"] = "1280x720"
        self.assertTrue(
            any("1920x1080" in e for e in integrity.validate_manifest_schema(bad_size))
        )

        bad_ff = json.loads(json.dumps(manifest))
        bad_ff["clips"][0]["device"]["formFactor"] = "watch"
        self.assertTrue(
            any("formFactor" in e for e in integrity.validate_manifest_schema(bad_ff))
        )

    def test_mp4_atom_parser_and_faststart_edge_cases(self) -> None:
        def box(fourcc: bytes, payload: bytes = b"") -> bytes:
            return struct.pack(">I4s", 8 + len(payload), fourcc) + payload

        def box64(fourcc: bytes, payload: bytes = b"") -> bytes:
            return struct.pack(">I4sQ", 1, fourcc, 16 + len(payload)) + payload

        # Valid 64-bit box + size=0 to EOF box + multi-mdat after moov
        valid_p = self.root / "valid_atoms.mp4"
        valid_p.write_bytes(
            box(b"ftyp", b"isom")
            + box64(b"moov", b"header")
            + box(b"mdat", b"part1")
            + struct.pack(">I4s", 0, b"mdat")
            + b"part2-to-eof"
        )
        atoms = integrity.parse_mp4_atoms(valid_p)
        self.assertEqual([a[0] for a in atoms], ["ftyp", "moov", "mdat", "mdat"])
        ok, _ = integrity.check_faststart(valid_p)
        self.assertTrue(ok)

        # Multi-mdat with first mdat BEFORE moov MUST fail (regression for dict overwrite bug!)
        multi_bad = self.root / "multi_mdat_bad.mp4"
        multi_bad.write_bytes(
            box(b"ftyp", b"isom") + box(b"mdat", b"early") + box(b"moov", b"mid") + box(b"mdat", b"late")
        )
        ok_multi, msg_multi = integrity.check_faststart(multi_bad)
        self.assertFalse(ok_multi, "ftyp -> mdat -> moov -> mdat must fail faststart")
        self.assertIn("faststart", msg_multi.lower())

        # Duplicate moov MUST fail
        dup_moov = self.root / "dup_moov.mp4"
        dup_moov.write_bytes(
            box(b"ftyp", b"isom") + box(b"moov", b"1") + box(b"moov", b"2") + box(b"mdat", b"data")
        )
        ok_dup, msg_dup = integrity.check_faststart(dup_moov)
        self.assertFalse(ok_dup)
        self.assertIn("moov", msg_dup.lower())

        # size < 8 MUST fail
        bad_sz = self.root / "bad_size.mp4"
        bad_sz.write_bytes(struct.pack(">I4s", 4, b"ftyp") + b"xxxx")
        with self.assertRaises(ValueError):
            integrity.parse_mp4_atoms(bad_sz)

        # Truncated box header MUST fail
        trunc_hdr = self.root / "trunc_hdr.mp4"
        trunc_hdr.write_bytes(box(b"ftyp", b"isom") + b"\x00\x00\x00")
        with self.assertRaises(ValueError):
            integrity.parse_mp4_atoms(trunc_hdr)

        # Truncated 64-bit header MUST fail
        trunc_64 = self.root / "trunc_64.mp4"
        trunc_64.write_bytes(struct.pack(">I4s", 1, b"mdat") + b"\x00\x00")
        with self.assertRaises(ValueError):
            integrity.parse_mp4_atoms(trunc_64)

        # Declared size extending past EOF MUST fail
        past_eof = self.root / "past_eof.mp4"
        past_eof.write_bytes(struct.pack(">I4s", 100, b"mdat") + b"short")
        with self.assertRaises(ValueError):
            integrity.parse_mp4_atoms(past_eof)

    def test_showinfo_regex_handles_pos_field_and_nonzero_initial_pts_fails(self) -> None:
        # FFmpeg 5/6/7/8 showinfo format with pos: between pts_time: and duration_time:
        line = (
            "[Parsed_showinfo_0 @ 0x1] n:   0 pts:      0 pts_time:0       pos:     4664 "
            "duration:    512 duration_time:0.0333333 fmt:yuv420p cl:left sar:1/1 s:810x540"
        )
        match = integrity._SHOWINFO_RE.search(line)
        dur_match = integrity._DURATION_TIME_RE.search(line)
        self.assertIsNotNone(match)
        self.assertIsNotNone(dur_match)
        self.assertAlmostEqual(float(dur_match.group("dur_time")), 0.0333333, places=6)

        # Non-zero initial PTS (> 1 frame period) fails check_clip
        self._create_valid_fixture()
        mkv = self.root / "shifted.mkv"
        mp4 = self.motion_dir / "synth.mp4"
        _run_ffmpeg(
            "-f",
            "lavfi",
            "-i",
            "testsrc2=size=810x540:rate=30:duration=1",
            "-vf",
            "format=yuv420p",
            "-output_ts_offset",
            "0.5",
            "-an",
            "-c:v",
            "libx264",
            "-preset",
            "ultrafast",
            str(mkv),
        )
        _run_ffmpeg(
            "-i",
            str(mkv),
            "-c",
            "copy",
            "-copyts",
            "-avoid_negative_ts",
            "disabled",
            "-movflags",
            "+faststart",
            str(mp4),
        )
        _make_poster_and_thumb(mp4, self.motion_dir / "synth.webp", self.motion_dir / "synth-thumb.webp")
        errors, reports = integrity.verify_all(
            manifest_path=self.manifest_path,
            demos_path=self.demos_path,
            motion_dir=self.motion_dir,
            verify_reference_hashes=False,
        )
        all_errors = errors + [e for r in reports for e in r.errors]
        self.assertTrue(
            any("initial pts" in e.lower() for e in all_errors),
            f"Expected non-zero initial PTS error, got: {all_errors}",
        )


class CaptureEncodeHelperTests(unittest.TestCase):
    def test_dry_run_all_clips_and_single_clip_is_portable(self) -> None:
        proc = subprocess.run(
            [sys.executable, "-B", str(CAPTURE_DIR / "encode.py"), "--dry-run"],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("depth", proc.stdout)
        self.assertIn("scenes", proc.stdout)
        self.assertNotIn("emulator-5570", proc.stdout)
        self.assertNotIn("/Users/", proc.stdout)

        proc_single = subprocess.run(
            [
                sys.executable,
                "-B",
                str(CAPTURE_DIR / "encode.py"),
                "--dry-run",
                "--capture",
                "--clip",
                "depth",
                "--clip",
                "loop",
                "--clip",
                "stretch",
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(proc_single.returncode, 0, proc_single.stderr)
        self.assertIn("adb logcat -c", proc_single.stdout)
        self.assertIn("shortLoop=true", proc_single.stdout)
        self.assertIn("screenrecord", proc_single.stdout)
        self.assertIn("input swipe 440 932 440 716 760", proc_single.stdout)
        self.assertNotIn("emulator-5570", proc_single.stdout)

    def test_unknown_clip_id_exits_nonzero(self) -> None:
        proc = subprocess.run(
            [sys.executable, "-B", str(CAPTURE_DIR / "encode.py"), "--dry-run", "--clip", "nonexistent"],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertNotEqual(proc.returncode, 0)

    def test_bundle_gifs_creates_verified_archive_with_checksums(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            gifs_dir = root / "gifs"
            gifs_dir.mkdir()
            mp4 = root / "mini.mp4"
            _make_seamless_mp4(mp4)
            gif_bytes = {}
            selected = ["depth", "stretch"]
            for cid in selected:
                target = gifs_dir / f"{cid}.gif"
                _make_gif(mp4, target)
                gif_bytes[cid] = target.read_bytes()

            archive = root / "parchment-gifs.zip"
            proc = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(CAPTURE_DIR / "encode.py"),
                    "--clip",
                    "depth",
                    "--clip",
                    "stretch",
                    "--gifs-dir",
                    str(gifs_dir),
                    "--bundle-gifs",
                    str(archive),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertTrue(archive.is_file())
            with zipfile.ZipFile(archive, "r") as zf:
                names = set(zf.namelist())
                self.assertIn("parchment-depth.gif", names)
                self.assertIn("parchment-stretch.gif", names)
                self.assertIn("SHA256SUMS.txt", names)
                self.assertEqual(zf.read("parchment-depth.gif"), gif_bytes["depth"])
                self.assertEqual(zf.read("parchment-stretch.gif"), gif_bytes["stretch"])
                sums = zf.read("SHA256SUMS.txt").decode("utf-8")
                self.assertIn(hashlib.sha256(gif_bytes["depth"]).hexdigest(), sums)
                self.assertIn(hashlib.sha256(gif_bytes["stretch"]).hexdigest(), sums)

    def test_end_to_end_encode_return_clip_passes_integrity_check(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            raw_dir = root / "raw"
            clip_frames = raw_dir / "synth"
            clip_frames.mkdir(parents=True)
            out_dir = root / "out"
            out_dir.mkdir()
            # Generate 16 synthetic 960x640 JPEG frames (0000.jpg..0015.jpg)
            _run_ffmpeg(
                "-f",
                "lavfi",
                "-i",
                "testsrc2=size=960x640:rate=30:duration=1",
                "-frames:v",
                "16",
                "-q:v",
                "2",
                "-start_number",
                "0",
                str(clip_frames / "%04d.jpg"),
            )
            manifest = _synthetic_manifest("synth", duration_range=[0.95, 1.15])
            manifest["clips"][0]["encode"]["preset"] = "ultrafast"
            manifest_path = root / "manifest.json"
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
            demos = root / "demos.json"
            _write_synthetic_demos(demos)

            proc = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(CAPTURE_DIR / "encode.py"),
                    "--manifest",
                    str(manifest_path),
                    "--input-dir",
                    str(raw_dir),
                    "--output-dir",
                    str(out_dir),
                    "--clip",
                    "synth",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            errors, reports = integrity.verify_all(
                manifest_path=manifest_path,
                demos_path=demos,
                motion_dir=out_dir,
                verify_reference_hashes=False,
            )
            self.assertEqual(errors, [])
            self.assertEqual(reports[0].errors, [])
            self.assertEqual(reports[0].frame_count, 30)
            self.assertTrue(reports[0].faststart)

            # Verify true 2N-2 palindrome symmetry without duplicated endpoints:
            # frame 29 mirrors frame 1 (not frame 0) and frame 16 mirrors frame 14 (not frame 15).
            raw_rgb = integrity._decode_rgb_frames(["-i", str(out_dir / "synth.mp4"), "-vf", "scale=160:106"])
            stride = 160 * 106 * 3
            self.assertEqual(len(raw_rgb), 30 * stride)
            frames = [raw_rgb[i * stride : (i + 1) * stride] for i in range(30)]
            self.assertLess(
                integrity._rgb_mad(frames[1], frames[29]),
                integrity._rgb_mad(frames[0], frames[29]),
            )
            self.assertLess(
                integrity._rgb_mad(frames[14], frames[16]),
                integrity._rgb_mad(frames[15], frames[16]),
            )

            # Return mode with fewer than 3 numbered frames fails cleanly before hold staging,
            # reporting the real input directory for both 0-frame and 2-frame+stray-jpg inputs.
            held_manifest = _synthetic_manifest("synth", duration_range=[0.95, 1.15])
            held_manifest["clips"][0]["hold"] = {"period": 6, "lead": 2}
            held_manifest_path = root / "manifest_held.json"
            held_manifest_path.write_text(json.dumps(held_manifest), encoding="utf-8")

            empty_raw = root / "empty_raw"
            empty_clip = empty_raw / "synth"
            empty_clip.mkdir(parents=True)
            empty_proc = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(CAPTURE_DIR / "encode.py"),
                    "--manifest",
                    str(held_manifest_path),
                    "--input-dir",
                    str(empty_raw),
                    "--output-dir",
                    str(root / "empty_out"),
                    "--clip",
                    "synth",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(empty_proc.returncode, 1)
            self.assertIn("at least 3 numbered JPEG frames", empty_proc.stderr)
            self.assertIn(str(empty_clip), empty_proc.stderr)
            self.assertNotIn("parchment-held-", empty_proc.stderr)

            short_raw = root / "short_raw"
            short_clip = short_raw / "synth"
            short_clip.mkdir(parents=True)
            for idx in range(2):
                (short_clip / f"{idx:04d}.jpg").write_bytes((clip_frames / f"{idx:04d}.jpg").read_bytes())
            (short_clip / "preview.jpg").write_bytes((clip_frames / "0000.jpg").read_bytes())
            short_proc = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(CAPTURE_DIR / "encode.py"),
                    "--manifest",
                    str(held_manifest_path),
                    "--input-dir",
                    str(short_raw),
                    "--output-dir",
                    str(root / "short_out"),
                    "--clip",
                    "synth",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(short_proc.returncode, 1)
            self.assertIn("at least 3 numbered JPEG frames", short_proc.stderr)
            self.assertIn(str(short_clip), short_proc.stderr)
            self.assertNotIn("parchment-held-", short_proc.stderr)

    def test_stage_held_frames_stabilizes_stops_and_enforces_invariant(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            src = root / "raw"
            stage = root / "held"
            src.mkdir()
            # period=6, lead=2: frame 4 and frame 6 match; frame 5 has jitter and gets replaced by frame 6.
            payloads = [b"f0", b"f1", b"f2", b"f3", b"STOP", b"JITTER", b"STOP", b"f7"]
            for i, data in enumerate(payloads):
                (src / f"{i:04d}.jpg").write_bytes(data)

            replaced = capture_encode.stage_held_frames(src, stage, period=6, lead=2)
            self.assertEqual(replaced, 1)
            self.assertEqual((stage / "0005.jpg").read_bytes(), b"STOP")
            self.assertEqual((stage / "0003.jpg").read_bytes(), b"f3")

            # Breaking the hold invariant (frame[stop-lead] != frame[stop]) must fail loudly.
            (src / "0004.jpg").write_bytes(b"DIFFERENT")
            with self.assertRaises(ValueError):
                capture_encode.stage_held_frames(src, root / "held_bad", period=6, lead=2)

            # Invalid period/lead bounds are rejected cleanly
            with self.assertRaises(ValueError):
                capture_encode.stage_held_frames(src, root / "held_zero", period=0, lead=0)
            with self.assertRaises(ValueError):
                capture_encode.stage_held_frames(src, root / "held_neg", period=6, lead=-1)
            with self.assertRaises(ValueError):
                capture_encode.stage_held_frames(src, root / "held_ge", period=6, lead=6)

            # Broken symlink at destination is replaced cleanly
            (src / "0004.jpg").write_bytes(b"STOP")
            dangling_dir = root / "held_symlink"
            dangling_dir.mkdir()
            os.symlink(root / "does-not-exist.jpg", dangling_dir / "0000.jpg")
            capture_encode.stage_held_frames(src, dangling_dir, period=6, lead=2)
            self.assertEqual((dangling_dir / "0000.jpg").read_bytes(), b"f0")

    def test_load_manifest_and_gesture_script_reject_invalid_ids_and_non_numeric_params(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            # Path-traversal clip id must be rejected
            bad_id = root / "bad_id.json"
            bad_id.write_text(
                json.dumps({"schemaVersion": 1, "clips": [{"id": "../escape"}]}),
                encoding="utf-8",
            )
            with self.assertRaises(ValueError):
                capture_encode.load_manifest(bad_id)

            # Duplicate clip id must be rejected
            dup_id = root / "dup_id.json"
            dup_id.write_text(
                json.dumps({"schemaVersion": 1, "clips": [{"id": "depth"}, {"id": "depth"}]}),
                encoding="utf-8",
            )
            with self.assertRaises(ValueError):
                capture_encode.load_manifest(dup_id)

        # Non-numeric / shell-metacharacter / boolean / negative gesture params must be rejected
        for bad_swipes in [
            [{"type": "swipe", "x1": "10; rm -rf /", "y1": 0, "x2": 10, "y2": 10, "durationMs": 100}],
            [{"type": "swipe", "x1": True, "y1": 0, "x2": 10, "y2": 10, "durationMs": 100}],
            [{"type": "swipe", "x1": 10, "y1": 0, "x2": 10, "y2": 10, "durationMs": 0}],
            [{"type": "swipe", "x1": 10, "y1": 0, "x2": 10, "y2": 10, "durationMs": 100, "pauseAfterSec": "1; id"}],
            [{"type": "swipe", "x1": 10, "y1": 0, "x2": 10, "y2": 10, "durationMs": 100, "pauseAfterSec": -0.5}],
            [{"type": "tap", "x": -1, "y": 0}],
            [{"type": "tap", "x": "0", "y": 0}],
        ]:
            with self.subTest(bad_swipes=bad_swipes):
                with self.assertRaises(ValueError):
                    capture_encode._gesture_shell_script(bad_swipes)


if __name__ == "__main__":
    unittest.main()
