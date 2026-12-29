#!/usr/bin/env python3
"""Verify Parchment motion capture manifest, MP4/WebP/GIF decode, cadence, blank frames, seams, and posters."""
from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass, field
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import subprocess
import sys
from typing import Any

WEBSITE_DIR = Path(__file__).resolve().parent.parent
DEFAULT_MANIFEST = WEBSITE_DIR / "capture" / "manifest.json"
DEFAULT_MOTION_MJS = WEBSITE_DIR / "src" / "lib" / "motion.mjs"
DEFAULT_MOTION_DIR = WEBSITE_DIR / "public" / "motion"
DEFAULT_GIFS_DIR = WEBSITE_DIR / "public" / "gifs"
DEFAULT_CACHE_JSON = WEBSITE_DIR / ".astro" / "motion.json"

ALLOWED_CAPTURE_KINDS = frozenset({"scripted-reverse-loop", "scripted-loop", "released-gesture"})
ALLOWED_ENCODE_MODES = frozenset({"return", "loop", "live"})
ALLOWED_H264_PIX_FMTS = frozenset({"yuv420p", "yuvj420p"})

SAMPLE_WIDTH = 90
SAMPLE_HEIGHT = 60
SAMPLE_PIXELS = SAMPLE_WIDTH * SAMPLE_HEIGHT
SAMPLE_FRAME_BYTES = SAMPLE_PIXELS * 3

MIN_LUMA_MEAN = 16.0
MAX_LUMA_MEAN = 245.0
MIN_CHANNEL_STDDEV = 8.0
MAX_POSTER_MAD = 8.0
MAX_THUMB_MAD = 12.0
MAX_PTS_GAP_MULTIPLIER = 2.5
MIN_PTS_GAP_MULTIPLIER = 0.25

_SHOWINFO_RE = re.compile(
    r"\bn:\s*(?P<n>\d+)\s+"
    r"pts:\s*(?P<pts>-?\d+)\s+"
    r"pts_time:(?P<pts_time>[0-9.eE+-]+)"
    r".*?\bfmt:(?P<fmt>\S+)"
    r".*?\bs:(?P<w>\d+)x(?P<h>\d+)\b"
)
_DURATION_TIME_RE = re.compile(r"\bduration_time:(?P<dur_time>[0-9.eE+-]+)")
_SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
_GIT_SHA_RE = re.compile(r"^[0-9a-f]{40}$")
_FPS_RE = re.compile(r"\b([0-9]+(?:\.[0-9]+)?)\s+fps\b")
_TBR_RE = re.compile(r"\b([0-9]+(?:\.[0-9]+)?)\s+tbr\b")
_DIM_RE = re.compile(r"\b(\d+)x(\d+)\b")


@dataclass
class FrameInfo:
    index: int
    pts: int
    pts_time: float
    duration_time: float | None
    pix_fmt: str
    width: int
    height: int


@dataclass
class ProbeInfo:
    video_streams: list[dict[str, Any]]
    audio_streams: int
    subtitle_streams: int
    frames: list[FrameInfo]


@dataclass
class ClipReport:
    clip_id: str
    errors: list[str] = field(default_factory=list)
    frame_count: int = 0
    duration_sec: float = 0.0
    min_luma_mean: float = 0.0
    max_luma_mean: float = 0.0
    min_frame_stddev: float = 0.0
    seam_mad: float | None = None
    poster_mad: float | None = None
    thumb_mad: float | None = None
    faststart: bool = False
    gif_frame_count: int | None = None
    gif_duration_sec: float | None = None
    gif_effective_fps: float | None = None


def _split_top_level_commas(text: str) -> list[str]:
    parts: list[str] = []
    buf: list[str] = []
    depth = 0
    for ch in text:
        if ch in "([":
            depth += 1
        elif ch in ")]" and depth > 0:
            depth -= 1
        if ch == "," and depth == 0:
            parts.append("".join(buf).strip())
            buf = []
        else:
            buf.append(ch)
    if buf:
        parts.append("".join(buf).strip())
    return parts


def _sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def current_ffmpeg_encoder_identity() -> dict[str, str]:
    proc = subprocess.run(
        ["ffmpeg", "-version"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg -version failed ({proc.returncode}): {proc.stderr.strip()}")
    lines = [line.strip() for line in proc.stdout.replace("\r\n", "\n").split("\n") if line.strip()]
    header = lines[:2]
    if len(header) < 2 or not header[0].startswith("ffmpeg version "):
        raise RuntimeError("Unexpected ffmpeg -version output")
    libraries = [line for line in lines[2:] if re.match(r"^lib[a-z]+\s+\d+", line, re.IGNORECASE)]
    signature = "\n".join([*header, *libraries])
    return {
        "version": header[0],
        "build": header[1],
        "signature": signature,
        "digest": hashlib.sha256(signature.encode("utf-8")).hexdigest(),
    }


def parse_motion_mjs_demos(path: Path) -> list[dict[str, str]]:
    text = path.read_text(encoding="utf-8")
    block_match = re.search(
        r"export\s+const\s+demos\s*=\s*\[(?P<body>[\s\S]*?)\];",
        text,
    )
    if not block_match:
        block_match = re.search(
            r"const\s+rawDemos\s*=\s*\[(?P<body>[\s\S]*?)\];",
            text,
        )
    if not block_match:
        raise ValueError(f"Could not locate demos array in {path}")
    body = block_match.group("body")
    entries: list[dict[str, str]] = []
    for obj in re.finditer(r"\{([^{}]*)\}", body):
        chunk = obj.group(1)
        id_match = re.search(r'\bid\s*:\s*"([^"]+)"', chunk)
        sample_match = re.search(r'\bsample\s*:\s*"([^"]+)"', chunk)
        if id_match and sample_match:
            entries.append({"id": id_match.group(1), "sample": sample_match.group(1)})
    if not entries:
        raise ValueError(f"No demo entries parsed from {path}")
    return entries


def _is_int(val: Any) -> bool:
    return isinstance(val, int) and not isinstance(val, bool)


def _is_number(val: Any) -> bool:
    return isinstance(val, (int, float)) and not isinstance(val, bool) and math.isfinite(val)


def validate_manifest_schema(manifest: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    if not isinstance(manifest, dict):
        return ["Manifest root must be a JSON object"]
    schema_version = manifest.get("schemaVersion")
    if not _is_int(schema_version) or schema_version != 1:
        errors.append(f"Unsupported schemaVersion: {schema_version!r}")
    sample_ref = manifest.get("sampleRef")
    if not isinstance(sample_ref, str) or not _GIT_SHA_RE.match(sample_ref):
        errors.append(f"Invalid top-level sampleRef: {sample_ref!r}")
    if not isinstance(manifest.get("device"), dict):
        errors.append("Missing top-level device object")
    if not isinstance(manifest.get("crop"), str) or not re.match(r"^\d+:\d+:\d+:\d+$", manifest["crop"]):
        errors.append(f"Invalid top-level crop: {manifest.get('crop')!r}")
    output = manifest.get("output")
    if not isinstance(output, dict):
        errors.append("Missing top-level output object")
    else:
        for key in ("video", "poster", "thumb", "gif"):
            if not isinstance(output.get(key), dict):
                errors.append(f"Missing output.{key} object")

    clips = manifest.get("clips")
    if not isinstance(clips, list) or not clips:
        errors.append("Manifest clips must be a non-empty list")
        return errors

    seen_ids: set[str] = set()
    for idx, clip in enumerate(clips):
        prefix = f"clips[{idx}]"
        if not isinstance(clip, dict):
            errors.append(f"{prefix}: entry must be an object")
            continue
        cid = clip.get("id")
        if not isinstance(cid, str) or not re.match(r"^[a-z0-9-]+$", cid):
            errors.append(f"{prefix}: invalid id {cid!r}")
            continue
        prefix = f"clip '{cid}'"
        if cid in seen_ids:
            errors.append(f"{prefix}: duplicate clip id")
        seen_ids.add(cid)

        if not isinstance(clip.get("sample"), str) or not clip["sample"].strip():
            errors.append(f"{prefix}: missing sample slug")
        cref = clip.get("sampleRef")
        if not isinstance(cref, str) or not _GIT_SHA_RE.match(cref):
            errors.append(f"{prefix}: invalid sampleRef {cref!r}")

        scene = clip.get("scene")
        if not isinstance(scene, dict) or not scene.get("activity"):
            errors.append(f"{prefix}: missing scene.activity")

        kind = clip.get("captureKind")
        if kind not in ALLOWED_CAPTURE_KINDS:
            errors.append(f"{prefix}: invalid captureKind {kind!r}")
        label = clip.get("captureLabel")
        if not isinstance(label, str) or not label.strip():
            errors.append(f"{prefix}: missing captureLabel")

        device = clip.get("device")
        if not isinstance(device, dict):
            errors.append(f"{prefix}: device must be an object")
        else:
            form_factor = device.get("formFactor", "phone")
            api_level = device.get("apiLevel")
            content_area = device.get("contentAreaPx")
            density_scale = device.get("densityScale")
            if form_factor == "tv":
                if not _is_int(api_level) or api_level not in (35, 36):
                    errors.append(f"{prefix}: TV device must specify apiLevel in (35, 36)")
                elif content_area != "1920x1080" or not _is_int(density_scale) or density_scale != 2:
                    errors.append(
                        f"{prefix}: TV device must specify 1920x1080 contentAreaPx at densityScale=2"
                    )
            elif form_factor == "phone":
                if not _is_int(api_level) or api_level != 35:
                    errors.append(f"{prefix}: device must specify apiLevel=35")
                elif content_area != "960x640" or not _is_int(density_scale) or density_scale != 2:
                    errors.append(
                        f"{prefix}: device must specify 960x640 contentAreaPx at densityScale=2"
                    )
            else:
                errors.append(f"{prefix}: unsupported device.formFactor {form_factor!r}")

        crop = clip.get("crop")
        if not isinstance(crop, str) or not re.match(r"^\d+:\d+:\d+:\d+$", crop):
            errors.append(f"{prefix}: invalid crop {crop!r}")

        encode = clip.get("encode")
        if not isinstance(encode, dict):
            errors.append(f"{prefix}: missing encode object")
        else:
            mode = encode.get("mode")
            if mode not in ALLOWED_ENCODE_MODES:
                errors.append(f"{prefix}: invalid encode.mode {mode!r}")
            for num_key in ("width", "height", "fps", "crf", "gop"):
                val = encode.get(num_key)
                if not _is_int(val) or val <= 0:
                    errors.append(f"{prefix}: encode.{num_key} must be positive int")
            if encode.get("codec") != "libx264":
                errors.append(f"{prefix}: encode.codec must be libx264")
            if encode.get("pixelFormat") != "yuv420p":
                errors.append(f"{prefix}: encode.pixelFormat must be yuv420p")
            if encode.get("movflags") != "+faststart":
                errors.append(f"{prefix}: encode.movflags must be +faststart")

        if kind in {"scripted-reverse-loop", "scripted-loop"}:
            positions = clip.get("scrollPositions")
            if not isinstance(positions, list) or len(positions) < 2 or not all(
                _is_int(p) for p in positions
            ):
                errors.append(f"{prefix}: scripted clip requires scrollPositions list of >= 2 ints")
            timing = clip.get("scrollTiming")
            steps = timing.get("steps") if isinstance(timing, dict) else None
            if not isinstance(timing, dict) or not _is_int(steps) or steps <= 0:
                errors.append(f"{prefix}: scripted clip requires scrollTiming.steps > 0")
            expected_mode = "return" if kind == "scripted-reverse-loop" else "loop"
            if isinstance(encode, dict) and encode.get("mode") != expected_mode:
                errors.append(f"{prefix}: {kind} must use encode.mode={expected_mode!r}")
        elif kind == "released-gesture":
            swipes = clip.get("gestureSwipes")
            if not isinstance(swipes, list) or not swipes:
                errors.append(f"{prefix}: released-gesture clip requires non-empty gestureSwipes")
            if not isinstance(clip.get("screenrecord"), dict):
                errors.append(f"{prefix}: released-gesture clip requires screenrecord config")
            if isinstance(encode, dict) and encode.get("mode") != "live":
                errors.append(f"{prefix}: released-gesture must use encode.mode='live'")

        hold = clip.get("hold")
        if hold is not None:
            if (
                not isinstance(hold, dict)
                or not _is_int(hold.get("period"))
                or hold["period"] <= 0
                or not _is_int(hold.get("lead"))
                or hold["lead"] < 0
                or hold["lead"] >= hold["period"]
            ):
                errors.append(f"{prefix}: invalid hold specification {hold!r}")

        poster_ts = clip.get("posterTimestampSec")
        if not _is_number(poster_ts) or poster_ts < 0:
            errors.append(f"{prefix}: posterTimestampSec must be non-negative number")

        dur_range = clip.get("expectedDurationRangeSec")
        if (
            not isinstance(dur_range, list)
            or len(dur_range) != 2
            or not all(_is_number(v) and v > 0 for v in dur_range)
            or dur_range[0] > dur_range[1]
        ):
            errors.append(f"{prefix}: expectedDurationRangeSec must be [min, max] with 0 < min <= max")

        seam = clip.get("loopSeam")
        if not isinstance(seam, dict) or not isinstance(seam.get("required"), bool):
            errors.append(f"{prefix}: loopSeam must specify boolean 'required'")
        elif seam["required"]:
            max_mad = seam.get("maxMad")
            if not _is_number(max_mad) or max_mad <= 0:
                errors.append(f"{prefix}: loopSeam.required=true requires positive maxMad")

        ref = clip.get("approvedReference")
        if ref is not None:
            if not isinstance(ref, dict):
                errors.append(f"{prefix}: approvedReference must be an object")
            else:
                for hkey in ("mp4Sha256", "posterSha256", "thumbSha256"):
                    val = ref.get(hkey)
                    if not isinstance(val, str) or not _SHA256_RE.match(val):
                        errors.append(f"{prefix}: invalid approvedReference.{hkey}")

    return errors


def parse_mp4_atoms(path: Path) -> list[tuple[str, int, int]]:
    data_size = path.stat().st_size
    if data_size < 8:
        raise ValueError(f"MP4 file too small ({data_size} bytes)")
    atoms: list[tuple[str, int, int]] = []
    pos = 0
    with path.open("rb") as fh:
        while pos < data_size:
            if pos + 8 > data_size:
                raise ValueError(f"Truncated MP4 box header at offset {pos}")
            fh.seek(pos)
            header = fh.read(8)
            box_size, box_type = struct.unpack(">I4s", header)
            if box_size == 1:
                if pos + 16 > data_size:
                    raise ValueError(f"Truncated 64-bit MP4 box header at offset {pos}")
                box_size = struct.unpack(">Q", fh.read(8))[0]
                if box_size < 16:
                    raise ValueError(f"Invalid 64-bit MP4 box size {box_size} at offset {pos}")
            elif box_size == 0:
                box_size = data_size - pos
            elif box_size < 8:
                raise ValueError(f"Invalid MP4 box size {box_size} at offset {pos}")
            if pos + box_size > data_size:
                raise ValueError(
                    f"Truncated MP4 box {box_type!r} at offset {pos}: declared {box_size}, file size {data_size}"
                )
            atoms.append((box_type.decode("latin1"), pos, box_size))
            pos += box_size
    return atoms


def check_faststart(path: Path) -> tuple[bool, str]:
    try:
        atoms = parse_mp4_atoms(path)
    except ValueError as exc:
        return False, f"Invalid MP4 atom structure: {exc}"
    moov_offsets = [offset for name, offset, _ in atoms if name == "moov"]
    mdat_offsets = [offset for name, offset, _ in atoms if name == "mdat"]
    if not moov_offsets:
        return False, "Missing moov atom in MP4"
    if len(moov_offsets) != 1:
        return False, f"Expected exactly 1 moov atom in MP4, found {len(moov_offsets)} at offsets {moov_offsets}"
    if not mdat_offsets:
        return False, "Missing mdat atom in MP4"
    if moov_offsets[0] >= mdat_offsets[0]:
        return (
            False,
            f"Missing +faststart: moov atom at offset {moov_offsets[0]} appears after mdat at offset {mdat_offsets[0]}",
        )
    return True, f"moov@{moov_offsets[0]} < mdat@{mdat_offsets[0]}"


def _strict_decode(path: Path) -> str | None:
    proc = subprocess.run(
        ["ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", str(path), "-f", "null", "-"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0 or proc.stderr.strip():
        detail = proc.stderr.strip() or f"exit status {proc.returncode}"
        return f"Decode failed for {path.name}: {detail}"
    return None


def _probe_with_showinfo(path: Path) -> ProbeInfo:
    proc = subprocess.run(
        [
            "ffmpeg",
            "-nostdin",
            "-hide_banner",
            "-xerror",
            "-copyts",
            "-i",
            str(path),
            "-vf",
            "showinfo",
            "-f",
            "null",
            "-",
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg showinfo probe failed ({proc.returncode}): {proc.stderr.strip()}")

    video_streams: list[dict[str, Any]] = []
    audio_streams = 0
    subtitle_streams = 0
    frames: list[FrameInfo] = []
    in_input = False

    for line in proc.stderr.splitlines():
        if line.startswith("Input #0,"):
            in_input = True
            continue
        if in_input and (line.startswith("Stream mapping:") or line.startswith("Output #0,")):
            in_input = False
        if in_input and "Stream #0:" in line:
            if ": Video:" in line:
                spec = line.split(": Video:", 1)[1].strip()
                fields = _split_top_level_commas(spec)
                codec = fields[0].split()[0].lower() if fields else ""
                pix_fmt = fields[1].split("(")[0].strip().lower() if len(fields) > 1 else ""
                width = height = 0
                for fld in fields[2:]:
                    dim = _DIM_RE.search(fld)
                    if dim:
                        width, height = int(dim.group(1)), int(dim.group(2))
                        break
                fps_m = _FPS_RE.search(spec)
                tbr_m = _TBR_RE.search(spec)
                video_streams.append(
                    {
                        "codec": codec,
                        "pix_fmt": pix_fmt,
                        "width": width,
                        "height": height,
                        "fps": float(fps_m.group(1)) if fps_m else None,
                        "tbr": float(tbr_m.group(1)) if tbr_m else None,
                    }
                )
            elif ": Audio:" in line:
                audio_streams += 1
            elif ": Subtitle:" in line:
                subtitle_streams += 1

        if "Parsed_showinfo" in line:
            match = _SHOWINFO_RE.search(line)
            if match:
                dur_match = _DURATION_TIME_RE.search(line)
                frames.append(
                    FrameInfo(
                        index=int(match.group("n")),
                        pts=int(match.group("pts")),
                        pts_time=float(match.group("pts_time")),
                        duration_time=float(dur_match.group("dur_time")) if dur_match else None,
                        pix_fmt=match.group("fmt").lower(),
                        width=int(match.group("w")),
                        height=int(match.group("h")),
                    )
                )

    return ProbeInfo(
        video_streams=video_streams,
        audio_streams=audio_streams,
        subtitle_streams=subtitle_streams,
        frames=frames,
    )


def _decode_rgb_frames(args: list[str]) -> bytes:
    proc = subprocess.run(
        [
            "ffmpeg",
            "-nostdin",
            "-v",
            "error",
            "-xerror",
            *args,
            "-f",
            "rawvideo",
            "-pix_fmt",
            "rgb24",
            "pipe:1",
        ],
        capture_output=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg rawvideo decode failed: {proc.stderr.decode('utf-8', 'replace').strip()}")
    return proc.stdout


def _channel_mean_std(channel: bytes) -> tuple[float, float]:
    count = len(channel)
    s1 = sum(channel)
    mean = s1 / count
    s2 = sum(val * val * channel.count(val) for val in range(256))
    var = max(0.0, s2 / count - mean * mean)
    return mean, math.sqrt(var)


def _frame_luma_and_stddev(frame_rgb: bytes) -> tuple[float, float]:
    r_mean, r_std = _channel_mean_std(frame_rgb[0::3])
    g_mean, g_std = _channel_mean_std(frame_rgb[1::3])
    b_mean, b_std = _channel_mean_std(frame_rgb[2::3])
    luma_mean = 0.299 * r_mean + 0.587 * g_mean + 0.114 * b_mean
    return luma_mean, max(r_std, g_std, b_std)


def _rgb_mad(a: bytes, b: bytes) -> float:
    if len(a) != len(b) or not a:
        raise ValueError(f"Cannot compute MAD on mismatched frame sizes ({len(a)} vs {len(b)})")
    return sum(abs(x - y) for x, y in zip(a, b)) / len(a)


def _check_webp_asset(
    path: Path,
    *,
    label: str,
    expected_w: int,
    expected_h: int,
    reference_rgb: bytes | None,
    max_mad: float,
    errors: list[str],
) -> float | None:
    if not path.is_file():
        errors.append(f"Missing {label}: {path.name}")
        return None
    decode_err = _strict_decode(path)
    if decode_err:
        errors.append(decode_err)
        return None
    try:
        info = _probe_with_showinfo(path)
    except RuntimeError as exc:
        errors.append(f"Failed probing {label} {path.name}: {exc}")
        return None
    if len(info.video_streams) != 1 or info.audio_streams != 0:
        errors.append(f"{label} {path.name}: expected 1 video stream and 0 audio streams")
    else:
        vs = info.video_streams[0]
        if vs["codec"] != "webp":
            errors.append(f"{label} {path.name}: expected webp codec, got {vs['codec']!r}")
        if (vs["width"], vs["height"]) != (expected_w, expected_h):
            errors.append(
                f"{label} {path.name}: expected {expected_w}x{expected_h}, got {vs['width']}x{vs['height']}"
            )
    if len(info.frames) != 1:
        errors.append(f"{label} {path.name}: expected 1 decoded frame, got {len(info.frames)}")
    elif (info.frames[0].width, info.frames[0].height) != (expected_w, expected_h):
        errors.append(
            f"{label} {path.name}: decoded frame {info.frames[0].width}x{info.frames[0].height} != {expected_w}x{expected_h}"
        )

    if reference_rgb is None:
        return None
    try:
        asset_rgb = _decode_rgb_frames(
            ["-i", str(path), "-frames:v", "1", "-vf", f"scale={SAMPLE_WIDTH}:{SAMPLE_HEIGHT}:flags=area"]
        )
        mad_val = _rgb_mad(reference_rgb, asset_rgb)
    except (RuntimeError, ValueError) as exc:
        errors.append(f"{label} {path.name}: fidelity comparison failed: {exc}")
        return None
    if mad_val > max_mad:
        errors.append(
            f"{label} {path.name}: visual mismatch against MP4 poster frame (MAD={mad_val:.2f} > {max_mad:.2f})"
        )
    return mad_val


def _check_gif_asset(
    gif_path: Path,
    *,
    gif_spec: dict[str, Any],
    mp4_duration: float,
    errors: list[str],
) -> tuple[int | None, float | None, float | None]:
    if not gif_path.is_file():
        errors.append(f"Missing GIF: {gif_path.name}")
        return None, None, None
    raw = gif_path.read_bytes()
    if len(raw) < 13 or raw[:6] != b"GIF89a":
        errors.append(f"GIF {gif_path.name}: invalid GIF89a header")
        return None, None, None
    header_w, header_h = struct.unpack("<HH", raw[6:10])
    expected_w = int(gif_spec["width"])
    expected_h = int(gif_spec["height"])
    expected_fps = float(gif_spec["fps"])
    if (header_w, header_h) != (expected_w, expected_h):
        errors.append(
            f"GIF {gif_path.name}: header resolution {header_w}x{header_h} != expected {expected_w}x{expected_h}"
        )
    if int(gif_spec.get("loop", 0)) == 0 and b"NETSCAPE2.0\x03\x01\x00\x00" not in raw:
        errors.append(f"GIF {gif_path.name}: missing infinite-loop NETSCAPE2.0 extension")

    decode_err = _strict_decode(gif_path)
    if decode_err:
        errors.append(decode_err)
        return None, None, None

    try:
        info = _probe_with_showinfo(gif_path)
    except RuntimeError as exc:
        errors.append(f"GIF {gif_path.name}: probe failed: {exc}")
        return None, None, None

    if len(info.video_streams) != 1 or info.audio_streams != 0:
        errors.append(f"GIF {gif_path.name}: expected 1 video stream and 0 audio streams")
    if not info.frames:
        errors.append(f"GIF {gif_path.name}: zero decoded frames")
        return 0, 0.0, 0.0

    bad_sizes = {(f.width, f.height) for f in info.frames if (f.width, f.height) != (expected_w, expected_h)}
    if bad_sizes:
        errors.append(
            f"GIF {gif_path.name}: decoded frame resolution {sorted(bad_sizes)} != {expected_w}x{expected_h}"
        )

    pts_times = [f.pts_time for f in info.frames]
    gif_period = 1.0 / expected_fps
    if abs(pts_times[0]) > gif_period:
        errors.append(f"GIF {gif_path.name}: unexpected initial PTS {pts_times[0]:.4f}s (|pts[0]| > {gif_period:.4f}s)")
    max_gap = MAX_PTS_GAP_MULTIPLIER * gif_period
    for i in range(1, len(pts_times)):
        dt = pts_times[i] - pts_times[i - 1]
        if dt <= 0:
            errors.append(f"GIF {gif_path.name}: non-monotonic PTS at frame {i} ({pts_times[i-1]} -> {pts_times[i]})")
            break
        if dt > max_gap:
            errors.append(f"GIF {gif_path.name}: PTS stall/gap of {dt:.4f}s at frame {i} (> {max_gap:.4f}s)")
            break

    last_dur = info.frames[-1].duration_time
    if last_dur is None or last_dur <= 0:
        last_dur = (pts_times[-1] - pts_times[-2]) if len(pts_times) >= 2 else gif_period
    gif_duration = (pts_times[-1] - pts_times[0]) + last_dur
    eff_fps = len(info.frames) / gif_duration if gif_duration > 0 else 0.0
    if abs(eff_fps - expected_fps) > 0.6:
        errors.append(
            f"GIF {gif_path.name}: effective frame rate {eff_fps:.2f} fps != expected {expected_fps:.2f} fps"
        )
    if mp4_duration > 0 and abs(gif_duration - mp4_duration) > 0.2:
        errors.append(
            f"GIF {gif_path.name}: duration {gif_duration:.3f}s deviates from MP4 duration {mp4_duration:.3f}s"
        )
    return len(info.frames), gif_duration, eff_fps


def check_clip(
    manifest: dict[str, Any],
    clip: dict[str, Any],
    motion_dir: Path,
    *,
    gifs_dir: Path | None = None,
    check_gifs: bool = False,
    verify_reference_hashes: bool = True,
) -> ClipReport:
    cid = clip["id"]
    report = ClipReport(clip_id=cid)
    errors = report.errors

    mp4_path = motion_dir / f"{cid}.mp4"
    poster_path = motion_dir / f"{cid}.webp"
    thumb_path = motion_dir / f"{cid}-thumb.webp"

    enc = clip["encode"]
    expected_w = int(enc["width"])
    expected_h = int(enc["height"])
    expected_fps = float(enc["fps"])
    dur_min, dur_max = float(clip["expectedDurationRangeSec"][0]), float(clip["expectedDurationRangeSec"][1])
    poster_ts = float(clip["posterTimestampSec"])

    if not mp4_path.is_file():
        errors.append(f"Missing MP4: {mp4_path.name}")
        return report

    # 1. Faststart atom order check
    fs_ok, fs_msg = check_faststart(mp4_path)
    report.faststart = fs_ok
    if not fs_ok:
        errors.append(f"{cid}.mp4: {fs_msg}")

    # 2. Zero-error full decode check
    decode_err = _strict_decode(mp4_path)
    if decode_err:
        errors.append(decode_err)
        return report

    # 3. Stream metadata & per-frame PTS inspection
    try:
        info = _probe_with_showinfo(mp4_path)
    except RuntimeError as exc:
        errors.append(f"{cid}.mp4: probe failed: {exc}")
        return report

    if len(info.video_streams) != 1:
        errors.append(f"{cid}.mp4: expected exactly 1 video stream, found {len(info.video_streams)}")
    if info.audio_streams != 0:
        errors.append(f"{cid}.mp4: expected 0 audio streams, found {info.audio_streams}")
    if info.subtitle_streams != 0:
        errors.append(f"{cid}.mp4: expected 0 subtitle streams, found {info.subtitle_streams}")

    if info.video_streams:
        vs = info.video_streams[0]
        if vs["codec"] != "h264":
            errors.append(f"{cid}.mp4: expected h264 video codec, got {vs['codec']!r}")
        if vs["pix_fmt"] not in ALLOWED_H264_PIX_FMTS:
            errors.append(
                f"{cid}.mp4: expected 8-bit 4:2:0 pixel format ({sorted(ALLOWED_H264_PIX_FMTS)}), got {vs['pix_fmt']!r}"
            )
        if (vs["width"], vs["height"]) != (expected_w, expected_h):
            errors.append(
                f"{cid}.mp4: expected resolution {expected_w}x{expected_h}, got {vs['width']}x{vs['height']}"
            )
        if vs["fps"] is None or abs(vs["fps"] - expected_fps) > 0.05:
            errors.append(f"{cid}.mp4: expected {expected_fps:.2f} fps, got {vs['fps']!r}")

    frames = info.frames
    report.frame_count = len(frames)
    if not frames:
        errors.append(f"{cid}.mp4: zero decoded frames")
        return report

    bad_frame_dims = {(f.width, f.height) for f in frames if (f.width, f.height) != (expected_w, expected_h)}
    if bad_frame_dims:
        errors.append(
            f"{cid}.mp4: decoded frame resolution mismatch {sorted(bad_frame_dims)} != {expected_w}x{expected_h}"
        )
    bad_frame_fmts = {f.pix_fmt for f in frames if f.pix_fmt not in ALLOWED_H264_PIX_FMTS}
    if bad_frame_fmts:
        errors.append(f"{cid}.mp4: decoded frame pixel format mismatch {sorted(bad_frame_fmts)}")

    # 4. Per-frame PTS cadence & duration
    period = 1.0 / expected_fps
    max_gap = MAX_PTS_GAP_MULTIPLIER * period
    min_gap = MIN_PTS_GAP_MULTIPLIER * period
    pts_times = [f.pts_time for f in frames]
    if abs(pts_times[0]) > period:
        errors.append(
            f"{cid}.mp4: unexpected initial PTS {pts_times[0]:.4f}s (|pts[0]| > {period:.4f}s)"
        )
    for i in range(1, len(pts_times)):
        dt = pts_times[i] - pts_times[i - 1]
        if dt <= 0:
            errors.append(
                f"{cid}.mp4: non-monotonic PTS at frame {i} ({pts_times[i - 1]:.6f}s -> {pts_times[i]:.6f}s)"
            )
            break
        if dt > max_gap:
            errors.append(
                f"{cid}.mp4: PTS stall/gap of {dt:.4f}s between frame {i - 1} and {i} (> {max_gap:.4f}s)"
            )
            break
        if dt < min_gap:
            errors.append(
                f"{cid}.mp4: PTS cadence jump too short ({dt:.4f}s) between frame {i - 1} and {i} (< {min_gap:.4f}s)"
            )
            break

    last_dur = frames[-1].duration_time
    if last_dur is None or last_dur <= 0:
        last_dur = (pts_times[-1] - pts_times[-2]) if len(pts_times) >= 2 else period
    duration = (pts_times[-1] - pts_times[0]) + last_dur
    report.duration_sec = duration

    expected_frame_est = duration * expected_fps
    if abs(len(frames) - expected_frame_est) > 1.5:
        errors.append(
            f"{cid}.mp4: frame count {len(frames)} mismatches duration {duration:.3f}s * {expected_fps:.2f} fps ({expected_frame_est:.1f})"
        )
    if duration < dur_min or duration > dur_max:
        errors.append(
            f"{cid}.mp4: duration {duration:.3f}s outside manifest range [{dur_min:.2f}s, {dur_max:.2f}s]"
        )

    # 5. All-frame blank/black/white/flat detection + loop seam MAD
    try:
        raw_rgb = _decode_rgb_frames(
            ["-i", str(mp4_path), "-vf", f"scale={SAMPLE_WIDTH}:{SAMPLE_HEIGHT}:flags=area"]
        )
    except RuntimeError as exc:
        errors.append(f"{cid}.mp4: raw RGB frame decode failed: {exc}")
        return report

    expected_bytes = len(frames) * SAMPLE_FRAME_BYTES
    if len(raw_rgb) != expected_bytes:
        errors.append(
            f"{cid}.mp4: raw RGB byte count {len(raw_rgb)} != {expected_bytes} ({len(frames)} frames)"
        )
        return report

    min_luma = 255.0
    max_luma = 0.0
    min_std = 255.0
    blank_frames: list[tuple[int, float, float]] = []
    for i in range(len(frames)):
        chunk = raw_rgb[i * SAMPLE_FRAME_BYTES : (i + 1) * SAMPLE_FRAME_BYTES]
        luma, ch_std = _frame_luma_and_stddev(chunk)
        if luma < min_luma:
            min_luma = luma
        if luma > max_luma:
            max_luma = luma
        if ch_std < min_std:
            min_std = ch_std
        if luma < MIN_LUMA_MEAN or luma > MAX_LUMA_MEAN or ch_std < MIN_CHANNEL_STDDEV:
            blank_frames.append((i, luma, ch_std))

    report.min_luma_mean = min_luma
    report.max_luma_mean = max_luma
    report.min_frame_stddev = min_std
    if blank_frames:
        sample_desc = ", ".join(
            f"frame {idx} (luma={luma:.1f}, std={std:.1f})" for idx, luma, std in blank_frames[:5]
        )
        errors.append(
            f"{cid}.mp4: detected {len(blank_frames)} blank/flat frame(s): {sample_desc}"
        )

    # 6. Loop seam continuity
    first_rgb = raw_rgb[:SAMPLE_FRAME_BYTES]
    last_rgb = raw_rgb[(len(frames) - 1) * SAMPLE_FRAME_BYTES :]
    seam_mad = _rgb_mad(first_rgb, last_rgb)
    report.seam_mad = seam_mad
    seam_cfg = clip["loopSeam"]
    if seam_cfg["required"]:
        max_seam = float(seam_cfg["maxMad"])
        if seam_mad > max_seam:
            errors.append(
                f"{cid}.mp4: broken loop seam between first and last frame (MAD={seam_mad:.2f} > {max_seam:.2f})"
            )

    # 7. Poster & thumbnail fidelity
    poster_ref_rgb: bytes | None = None
    try:
        poster_ref_rgb = _decode_rgb_frames(
            [
                "-ss",
                str(poster_ts),
                "-i",
                str(mp4_path),
                "-frames:v",
                "1",
                "-vf",
                f"scale={SAMPLE_WIDTH}:{SAMPLE_HEIGHT}:flags=area",
            ]
        )
        if len(poster_ref_rgb) != SAMPLE_FRAME_BYTES:
            errors.append(
                f"{cid}.mp4: failed extracting poster timestamp {poster_ts}s (got {len(poster_ref_rgb)} bytes)"
            )
            poster_ref_rgb = None
    except RuntimeError as exc:
        errors.append(f"{cid}.mp4: failed extracting poster timestamp {poster_ts}s: {exc}")

    output_cfg = manifest["output"]
    report.poster_mad = _check_webp_asset(
        poster_path,
        label="poster",
        expected_w=int(output_cfg["poster"]["width"]),
        expected_h=int(output_cfg["poster"]["height"]),
        reference_rgb=poster_ref_rgb,
        max_mad=MAX_POSTER_MAD,
        errors=errors,
    )
    report.thumb_mad = _check_webp_asset(
        thumb_path,
        label="thumb",
        expected_w=int(output_cfg["thumb"]["width"]),
        expected_h=int(output_cfg["thumb"]["height"]),
        reference_rgb=poster_ref_rgb,
        max_mad=MAX_THUMB_MAD,
        errors=errors,
    )

    # 8. Optional GIF verification
    if check_gifs and gifs_dir is not None:
        gif_path = gifs_dir / f"{cid}.gif"
        g_frames, g_dur, g_fps = _check_gif_asset(
            gif_path,
            gif_spec=output_cfg["gif"],
            mp4_duration=duration,
            errors=errors,
        )
        report.gif_frame_count = g_frames
        report.gif_duration_sec = g_dur
        report.gif_effective_fps = g_fps

    # 9. Approved reference hash & byte-size verification
    ref = clip.get("approvedReference")
    if verify_reference_hashes and isinstance(ref, dict):
        checks = [
            (mp4_path, "mp4Sha256", "mp4Bytes"),
            (poster_path, "posterSha256", "posterBytes"),
            (thumb_path, "thumbSha256", "thumbBytes"),
        ]
        for asset, sha_key, size_key in checks:
            if not asset.is_file():
                continue
            actual_sha = _sha256_file(asset)
            if actual_sha != ref.get(sha_key):
                errors.append(
                    f"{asset.name}: SHA256 mismatch ({actual_sha} != manifest {ref.get(sha_key)})"
                )
            if size_key in ref and asset.stat().st_size != ref[size_key]:
                errors.append(
                    f"{asset.name}: byte size mismatch ({asset.stat().st_size} != manifest {ref[size_key]})"
                )
        if "frameCount" in ref and report.frame_count != int(ref["frameCount"]):
            errors.append(
                f"{cid}.mp4: frameCount {report.frame_count} != manifest approvedReference.frameCount {ref['frameCount']}"
            )

    return report


def _verify_gif_cache(
    cache_json_path: Path,
    clip_ids: list[str],
    gifs_dir: Path,
) -> list[str]:
    errors: list[str] = []
    if not cache_json_path.is_file():
        return [f"Missing GIF encoder cache manifest: {cache_json_path}"]
    try:
        cache = json.loads(cache_json_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"Invalid GIF cache manifest {cache_json_path}: {exc}"]

    if not isinstance(cache, dict):
        return [f"Invalid GIF cache manifest {cache_json_path}: root must be a JSON object"]

    encoder_meta = cache.get("encoder")
    if not isinstance(encoder_meta, dict) or not encoder_meta.get("digest") or not encoder_meta.get("signature"):
        errors.append(f"{cache_json_path.name}: missing encoder version metadata (signature/digest)")
        return errors

    live = current_ffmpeg_encoder_identity()
    if encoder_meta.get("digest") != live["digest"]:
        errors.append(
            f"{cache_json_path.name}: recorded encoder digest {encoder_meta.get('digest')} != installed ffmpeg digest {live['digest']}"
        )
    if encoder_meta.get("signature") != live["signature"]:
        errors.append(
            f"{cache_json_path.name}: recorded encoder signature does not match installed ffmpeg build"
        )

    for cid in clip_ids:
        gif_name = f"{cid}.gif"
        entry = cache.get(gif_name)
        if not isinstance(entry, dict):
            errors.append(f"{cache_json_path.name}: missing entry for {gif_name}")
            continue
        if entry.get("encoder") != live["digest"]:
            errors.append(
                f"{cache_json_path.name}: entry encoder digest for {gif_name} ({entry.get('encoder')!r}) != installed ffmpeg digest {live['digest']}"
            )
        key = entry.get("key")
        if not isinstance(key, str) or live["digest"] not in key:
            errors.append(f"{cache_json_path.name}: cache key for {gif_name} does not pin installed encoder digest")
        gif_path = gifs_dir / gif_name
        if gif_path.is_file() and entry.get("digest") != _sha256_file(gif_path):
            errors.append(f"{cache_json_path.name}: digest for {gif_name} does not match generated GIF on disk")
    return errors


def verify_all(
    manifest_path: Path = DEFAULT_MANIFEST,
    motion_mjs_path: Path | None = DEFAULT_MOTION_MJS,
    motion_dir: Path = DEFAULT_MOTION_DIR,
    *,
    gifs_dir: Path | None = None,
    check_gifs: bool = False,
    cache_json_path: Path | None = None,
    verify_reference_hashes: bool = True,
) -> tuple[list[str], list[ClipReport]]:
    errors: list[str] = []
    if not manifest_path.is_file():
        return [f"Missing capture manifest: {manifest_path}"], []

    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"Failed parsing manifest {manifest_path}: {exc}"], []

    errors.extend(validate_manifest_schema(manifest))
    if errors:
        return errors, []
    clips = manifest["clips"]

    clip_ids = [clip["id"] for clip in clips if isinstance(clip, dict) and isinstance(clip.get("id"), str)]

    # 1-to-1 match with website/src/lib/motion.mjs
    if motion_mjs_path is not None:
        if not motion_mjs_path.is_file():
            errors.append(f"Missing motion catalog: {motion_mjs_path}")
        else:
            try:
                catalog = parse_motion_mjs_demos(motion_mjs_path)
            except ValueError as exc:
                errors.append(str(exc))
            else:
                catalog_pairs = [(d["id"], d["sample"]) for d in catalog]
                manifest_pairs = [(c["id"], c["sample"]) for c in clips if "id" in c and "sample" in c]
                if catalog_pairs != manifest_pairs:
                    errors.append(
                        f"Manifest clips {manifest_pairs} do not match motion.mjs demos {catalog_pairs}"
                    )

    # 1-to-1 match with website/public/motion/
    if not motion_dir.is_dir():
        errors.append(f"Missing motion directory: {motion_dir}")
        return errors, []

    expected_motion_files = set()
    for cid in clip_ids:
        expected_motion_files.add(f"{cid}.mp4")
        expected_motion_files.add(f"{cid}.webp")
        expected_motion_files.add(f"{cid}-thumb.webp")
    actual_motion_files = {p.name for p in motion_dir.iterdir() if p.is_file() and not p.name.startswith(".")}
    missing_motion = sorted(expected_motion_files - actual_motion_files)
    extra_motion = sorted(actual_motion_files - expected_motion_files)
    if missing_motion:
        errors.append(f"Missing files in {motion_dir}: {missing_motion}")
    if extra_motion:
        errors.append(f"Unexpected files in {motion_dir}: {extra_motion}")

    # 1-to-1 match with website/public/gifs/ when requested
    if check_gifs:
        target_gifs = gifs_dir if gifs_dir is not None else DEFAULT_GIFS_DIR
        if not target_gifs.is_dir():
            errors.append(f"Missing GIF directory: {target_gifs}")
        else:
            expected_gifs = {f"{cid}.gif" for cid in clip_ids}
            actual_gifs = {
                p.name for p in target_gifs.iterdir() if p.is_file() and p.name.endswith(".gif")
            }
            missing_gifs = sorted(expected_gifs - actual_gifs)
            extra_gifs = sorted(actual_gifs - expected_gifs)
            if missing_gifs:
                errors.append(f"Missing GIFs in {target_gifs}: {missing_gifs}")
            if extra_gifs:
                errors.append(f"Unexpected GIFs in {target_gifs}: {extra_gifs}")
        if cache_json_path is not None:
            errors.extend(_verify_gif_cache(cache_json_path, clip_ids, target_gifs))

    reports: list[ClipReport] = []
    for clip in clips:
        report = check_clip(
            manifest,
            clip,
            motion_dir,
            gifs_dir=gifs_dir if gifs_dir is not None else (DEFAULT_GIFS_DIR if check_gifs else None),
            check_gifs=check_gifs,
            verify_reference_hashes=verify_reference_hashes,
        )
        reports.append(report)

    return errors, reports


def _format_summary(reports: list[ClipReport], check_gifs: bool) -> str:
    header = (
        f"{'clip':10s} {'frames':>6s} {'dur(s)':>7s} {'minStd':>6s} "
        f"{'seamMAD':>7s} {'postMAD':>7s} {'thmbMAD':>7s} {'fast':>5s}"
    )
    if check_gifs:
        header += f" {'gifFr':>6s} {'gifFps':>6s}"
    lines = [header, "-" * len(header)]
    for r in reports:
        seam = f"{r.seam_mad:7.2f}" if r.seam_mad is not None else "    n/a"
        post = f"{r.poster_mad:7.2f}" if r.poster_mad is not None else "    n/a"
        thmb = f"{r.thumb_mad:7.2f}" if r.thumb_mad is not None else "    n/a"
        line = (
            f"{r.clip_id:10s} {r.frame_count:6d} {r.duration_sec:7.3f} {r.min_frame_stddev:6.1f} "
            f"{seam} {post} {thmb} {'ok' if r.faststart else 'FAIL':>5s}"
        )
        if check_gifs:
            gf = f"{r.gif_frame_count:6d}" if r.gif_frame_count is not None else "   n/a"
            gfps = f"{r.gif_effective_fps:6.2f}" if r.gif_effective_fps is not None else "   n/a"
            line += f" {gf} {gfps}"
        lines.append(line)
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify Parchment motion showcase media integrity.")
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--motion-mjs", type=Path, default=DEFAULT_MOTION_MJS)
    parser.add_argument("--motion-dir", type=Path, default=DEFAULT_MOTION_DIR)
    parser.add_argument("--gifs-dir", type=Path, default=DEFAULT_GIFS_DIR)
    parser.add_argument("--cache-json", type=Path, default=DEFAULT_CACHE_JSON)
    parser.add_argument("--check-gifs", action="store_true", help="Also verify generated GIFs and encoder cache.")
    parser.add_argument("--skip-hashes", action="store_true", help="Skip manifest approvedReference SHA-256 checks.")
    parser.add_argument("--json", action="store_true", help="Emit machine-readable JSON report.")
    args = parser.parse_args(argv)

    top_errors, reports = verify_all(
        manifest_path=args.manifest,
        motion_mjs_path=args.motion_mjs,
        motion_dir=args.motion_dir,
        gifs_dir=args.gifs_dir if args.check_gifs else None,
        check_gifs=args.check_gifs,
        cache_json_path=args.cache_json if args.check_gifs else None,
        verify_reference_hashes=not args.skip_hashes,
    )

    clip_errors = [f"[{r.clip_id}] {err}" for r in reports for err in r.errors]
    all_errors = [*top_errors, *clip_errors]

    if args.json:
        payload = {
            "ok": not all_errors,
            "errors": all_errors,
            "reports": [asdict(r) for r in reports],
        }
        print(json.dumps(payload, indent=2))
    else:
        if reports:
            print(_format_summary(reports, args.check_gifs))
        if all_errors:
            print("\nIntegrity check FAILED:", file=sys.stderr)
            for err in all_errors:
                print(f"  - {err}", file=sys.stderr)
        else:
            total_mp4_frames = sum(r.frame_count for r in reports)
            total_gif_frames = sum(r.gif_frame_count or 0 for r in reports)
            summary = f"\nOK: verified {len(reports)} clips ({total_mp4_frames} MP4 frames"
            if args.check_gifs:
                summary += f", {total_gif_frames} GIF frames"
            summary += ")."
            print(summary)

    return 1 if all_errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
