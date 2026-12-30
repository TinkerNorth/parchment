#!/usr/bin/env python3
"""Portable capture, hold-stabilization, MP4/WebP encoding, and on-demand GIF bundling helper."""
from __future__ import annotations

import argparse
import contextlib
import hashlib
import json
import math
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time
from typing import Any, NamedTuple
import zipfile

CAPTURE_DIR = Path(__file__).resolve().parent
WEBSITE_DIR = CAPTURE_DIR.parent
DEFAULT_MANIFEST = CAPTURE_DIR / "manifest.json"
DEFAULT_OUTPUT_DIR = WEBSITE_DIR / "public" / "motion"
DEFAULT_GIFS_DIR = WEBSITE_DIR / "public" / "gifs"
DEFAULT_APP_ID = "mobi.parchment.motiondemo"
_CLIP_ID_RE = re.compile(r"^[a-z0-9-]+$")
_NUMBERED_FRAME_RE = re.compile(r"^\d{4}\.jpg$")


def _is_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _require_nonneg_int(value: Any, field: str) -> int:
    if not _is_int(value) or value < 0:
        raise ValueError(f"{field} must be a non-negative integer, got {value!r}")
    return int(value)


def _require_pos_int(value: Any, field: str) -> int:
    if not _is_int(value) or value <= 0:
        raise ValueError(f"{field} must be a positive integer, got {value!r}")
    return int(value)


def _require_nonneg_float(value: Any, field: str) -> float:
    if not isinstance(value, (int, float)) or isinstance(value, bool) or not math.isfinite(value) or value < 0:
        raise ValueError(f"{field} must be a finite non-negative number, got {value!r}")
    return float(value)


def load_manifest(path: Path = DEFAULT_MANIFEST) -> dict[str, Any]:
    if not path.is_file():
        raise FileNotFoundError(f"Capture manifest not found: {path}")
    data = json.loads(path.read_text(encoding="utf-8"))
    if (
        not isinstance(data, dict)
        or not _is_int(data.get("schemaVersion"))
        or data.get("schemaVersion") != 1
        or not isinstance(data.get("clips"), list)
        or not data["clips"]
    ):
        raise ValueError(f"Invalid capture manifest schema in {path}")
    seen: set[str] = set()
    for idx, clip in enumerate(data["clips"]):
        if not isinstance(clip, dict):
            raise ValueError(f"Invalid clip entry at index {idx} in {path}: expected object")
        cid = clip.get("id")
        if not isinstance(cid, str) or not _CLIP_ID_RE.fullmatch(cid):
            raise ValueError(f"Invalid clip id {cid!r} in {path}: must match ^[a-z0-9-]+$")
        if cid in seen:
            raise ValueError(f"Duplicate clip id {cid!r} in {path}")
        seen.add(cid)
    return data


def select_clips(manifest: dict[str, Any], clip_ids: list[str] | None) -> list[dict[str, Any]]:
    clips = manifest["clips"]
    if not clip_ids:
        return list(clips)
    by_id = {clip["id"]: clip for clip in clips}
    missing = [cid for cid in clip_ids if cid not in by_id]
    if missing:
        known = ", ".join(by_id)
        raise ValueError(f"Unknown clip id(s): {', '.join(missing)} (known: {known})")
    selected: list[dict[str, Any]] = []
    seen: set[str] = set()
    for cid in clip_ids:
        if cid not in seen:
            selected.append(by_id[cid])
            seen.add(cid)
    return selected


def _adb_prefix(serial: str | None) -> list[str]:
    if serial:
        return ["adb", "-s", serial]
    return ["adb"]


def _display_path(path: Path) -> str:
    try:
        return str(path.resolve().relative_to(WEBSITE_DIR.resolve()))
    except ValueError:
        return str(path)


def _format_cmd(cmd: list[str]) -> str:
    return " ".join(shlex.quote(part) for part in cmd)


def _gesture_shell_script(swipes: list[dict[str, Any]]) -> str:
    steps: list[str] = []
    for idx, action in enumerate(swipes):
        if not isinstance(action, dict):
            raise ValueError(f"gestureSwipes[{idx}] must be an object")
        kind = action.get("type")
        count = 1
        if kind == "swipe":
            x1 = _require_nonneg_int(action.get("x1"), f"gestureSwipes[{idx}].x1")
            y1 = _require_nonneg_int(action.get("y1"), f"gestureSwipes[{idx}].y1")
            x2 = _require_nonneg_int(action.get("x2"), f"gestureSwipes[{idx}].x2")
            y2 = _require_nonneg_int(action.get("y2"), f"gestureSwipes[{idx}].y2")
            dur = _require_pos_int(action.get("durationMs"), f"gestureSwipes[{idx}].durationMs")
            command = f"input swipe {x1} {y1} {x2} {y2} {dur}"
        elif kind == "tap":
            x = _require_nonneg_int(action.get("x"), f"gestureSwipes[{idx}].x")
            y = _require_nonneg_int(action.get("y"), f"gestureSwipes[{idx}].y")
            command = f"input tap {x} {y}"
        elif kind == "key":
            key = action.get("keycode")
            if key not in ("KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_UP", "KEYCODE_DPAD_DOWN"):
                raise ValueError(f"Unsupported D-pad keycode: {key!r}")
            count = _require_pos_int(action.get("count", 1), f"gestureSwipes[{idx}].count")
            if count > 64:
                raise ValueError(f"gestureSwipes[{idx}].count exceeds 64")
            command = f"input keyevent {key}"
        else:
            raise ValueError(f"Unsupported gesture action type: {kind!r}")
        pause = _require_nonneg_float(action.get("pauseAfterSec", 0), f"gestureSwipes[{idx}].pauseAfterSec")
        if pause:
            command += f" && sleep {pause:g}"
        steps.extend([command] * count)
    return " && ".join(steps)


class _Recording(NamedTuple):
    start: list[str]
    actions: list[str]
    remove: list[str]
    touches_on: list[str] | None
    touches_off: list[str] | None


class _CapturePlan(NamedTuple):
    setup: list[list[str]]
    transfer: list[str]
    recording: _Recording | None = None


def _launch_command(adb: list[str], clip: dict[str, Any], package: str) -> list[str]:
    cid = clip["id"]
    scene = clip["scene"]
    component = f"{package}/{scene['activity']}"
    launch = [*adb, "shell", "am", "start", "-W", "-S", "-n", component]
    if "category" in scene:
        launch.extend(["-a", scene["action"], "-c", scene["category"]])
    else:
        launch.extend(["--es", scene["extraKey"], scene["extraValue"]])
    for key, value in scene.get("extraArgs", {}).items():
        if isinstance(value, bool):
            launch.extend(["--ez", key, str(value).lower()])
        elif isinstance(value, str):
            launch.extend(["--es", key, value])
        else:
            raise ValueError(f"Unsupported activity extra {key!r}: {value!r}")
    if scene.get("shortLoop"):
        launch.extend(["--ez", "shortLoop", "true"])

    kind = clip["captureKind"]
    if kind in {"scripted-reverse-loop", "scripted-loop"}:
        positions = ",".join(str(p) for p in clip["scrollPositions"])
        timing = clip["scrollTiming"]
        launch.extend([
            "--es", "capture", cid,
            "--es", "positions", positions,
            "--ei", "steps", str(_require_pos_int(timing["steps"], "steps")),
            "--ei", "hold", str(_require_nonneg_int(timing["holdFrames"], "holdFrames")),
        ])
    elif kind != "released-gesture":
        raise ValueError(f"Unsupported captureKind: {kind!r}")
    elif "category" not in scene:
        launch.extend(["--es", "capture", f"live{cid}"])

    # adb shell joins arguments into a remote shell command. Restrict scene
    # and component values to the simple Android identifiers used here.
    if not all(isinstance(arg, str) and re.fullmatch(r"[a-zA-Z0-9_.,/-]+", arg) for arg in launch[len(adb):]):
        raise ValueError(f"Invalid Android launch arguments for {cid}")
    return launch


def _capture_plan(
    manifest: dict[str, Any], clip: dict[str, Any], work_dir: Path, serial: str | None, app_id: str | None
) -> _CapturePlan:
    """Resolve and validate the same commands for inspection and device execution."""
    adb = _adb_prefix(serial)
    cid = clip["id"]
    device = clip["device"]
    package = app_id or clip["scene"].get("appId", manifest.get("appId", DEFAULT_APP_ID))
    launch = _launch_command(adb, clip, package)
    if not re.fullmatch(r"[1-9][0-9]*x[1-9][0-9]*", device["displayPx"]):
        raise ValueError(f"Invalid display size for {cid}")
    setup = [
        [*adb, "shell", "wm", "size", device["displayPx"]],
        [*adb, "shell", "wm", "density", str(_require_pos_int(device["densityDpi"], "densityDpi"))],
    ]
    if clip["captureKind"] != "released-gesture":
        setup.extend([[*adb, "logcat", "-c"], launch])
        return _CapturePlan(setup, [*adb, "exec-out", "run-as", package, "tar", "-cf", "-", "-C", "files", cid])

    sr = clip["screenrecord"]
    setup.append(launch)
    launch_wait = _require_nonneg_float(sr.get("launchWaitSec", 1.5), "launchWaitSec")
    setup.append([*adb, "shell", "sleep", f"{launch_wait:g}"])
    if sr.get("warmup"):
        setup.append([*adb, "shell", _gesture_shell_script(sr["warmup"])])
        settle = _require_nonneg_float(sr["settleSec"], "settleSec")
        setup.append([*adb, "shell", "sleep", f"{settle:g}"])
    lead = _require_nonneg_float(sr.get("leadInSec", 1), "leadInSec")
    script = _gesture_shell_script(clip["gestureSwipes"])
    touches = [*adb, "shell", "settings", "put", "system", "show_touches"]
    remote = f"/sdcard/{cid}.mp4"
    recording = _Recording(
        start=[
            *adb, "shell", "screenrecord",
            "--time-limit", str(_require_pos_int(sr["timeLimitSec"], "timeLimitSec")),
            "--bit-rate", str(_require_pos_int(sr["bitRateBps"], "bitRateBps")),
            remote,
        ],
        actions=[*adb, "shell", f"sleep {lead:g} && {script}"],
        remove=[*adb, "shell", "rm", "-f", remote],
        touches_on=[*touches, "1"] if sr.get("showTouches") else None,
        touches_off=[*touches, "0"] if sr.get("showTouches") else None,
    )
    return _CapturePlan(setup, [*adb, "pull", remote, str(work_dir / f"{cid}.mp4")], recording)


def build_capture_commands(
    manifest: dict[str, Any],
    clip: dict[str, Any],
    work_dir: Path,
    *,
    serial: str | None = None,
    app_id: str | None = None,
) -> list[list[str]]:
    plan = _capture_plan(manifest, clip, work_dir, serial, app_id)
    rec = plan.recording
    if rec is None:
        return [*plan.setup, plan.transfer]
    steps = [*plan.setup, rec.touches_on, rec.start, rec.actions, rec.touches_off, plan.transfer, rec.remove]
    return [command for command in steps if command is not None]


def stage_held_frames(source_dir: Path, stage_dir: Path, period: int, lead: int) -> int:
    period = _require_pos_int(period, "period")
    lead = _require_nonneg_int(lead, "lead")
    if lead >= period:
        raise ValueError(f"lead ({lead}) must be strictly less than period ({period})")
    frames = sorted(source_dir.glob("*.jpg"))
    if not frames:
        raise FileNotFoundError(f"No JPEG frames found in {source_dir}")
    stage_dir.mkdir(parents=True, exist_ok=True)
    replaced = 0
    for index, frame in enumerate(frames):
        stop = ((index // period) + 1) * period
        if stop - lead < index < stop and stop < len(frames):
            if frames[stop - lead].read_bytes() != frames[stop].read_bytes():
                raise ValueError(
                    f"Hold invariant mismatch in {source_dir.name} at stop {stop} (lead {lead})"
                )
            src = frames[stop]
            replaced += 1
        else:
            src = frame
        dest = stage_dir / frame.name
        if dest.exists() or dest.is_symlink():
            dest.unlink()
        try:
            os.link(src, dest)
        except OSError:
            shutil.copy2(src, dest)
    return replaced


def build_encode_commands(
    manifest: dict[str, Any],
    clip: dict[str, Any],
    input_dir: Path,
    output_dir: Path,
    *,
    staged_source: Path | None = None,
) -> list[list[str]]:
    cid = clip["id"]
    enc = clip["encode"]
    output_cfg = manifest["output"]

    mode = enc["mode"]
    fps = int(enc["fps"])
    width = int(enc["width"])
    height = int(enc["height"])
    pix_fmt = str(enc["pixelFormat"])
    poster_ts = str(clip["posterTimestampSec"])

    mp4_out = output_dir / f"{cid}.mp4"
    poster_out = output_dir / f"{cid}.webp"
    thumb_out = output_dir / f"{cid}-thumb.webp"

    video_options = ["-s", f"{width}x{height}", "-sws_flags", "lanczos"]
    if mode == "return":
        src_dir = staged_source if staged_source is not None else (input_dir / cid)
        input_args = ["-framerate", str(fps), "-i", str(src_dir / "%04d.jpg")]
        vf = (
            f"format={pix_fmt},split[forward][other];"
            "[other]trim=start_frame=1,reverse,trim=start_frame=1,setpts=PTS-STARTPTS[back];"
            f"[forward][back]concat=n=2:v=1:a=0,settb=1/{fps},setpts=N,fps={fps}"
        )
    elif mode == "loop":
        src_dir = staged_source if staged_source is not None else (input_dir / cid)
        input_args = ["-framerate", str(fps), "-i", str(src_dir / "%04d.jpg")]
        trim_end = enc.get("trimEndFrame")
        if trim_end is not None:
            vf = f"trim=end_frame={int(trim_end)},format={pix_fmt}"
        else:
            vf = f"format={pix_fmt}"
    elif mode == "live":
        input_args = ["-i", str(input_dir / f"{cid}.mp4")]
        vf = f"crop={clip['crop']},fps={fps}"
        if "trimStartFrame" in enc:
            start = _require_nonneg_int(enc["trimStartFrame"], "trimStartFrame")
            end = _require_pos_int(enc["trimEndFrame"], "trimEndFrame")
            if end <= start:
                raise ValueError("trimEndFrame must follow trimStartFrame")
            vf += f",trim=start_frame={start}:end_frame={end},setpts=PTS-STARTPTS"
        if clip["device"].get("formFactor") == "tv":
            # Preserve the full 16:9 display inside the 3:2 player.
            content = _require_pos_int(enc["contentHeight"], "contentHeight")
            inset = (height - content) // 2
            if inset < 1 or inset * 2 + content != height:
                raise ValueError("TV contentHeight must leave equal bands above and below")
            vf += (
                f",scale={width}:{content}:flags=lanczos,pad={width}:{height}:0:{inset}:color=0x2e3440"
                f",drawbox=x=0:y={inset - 1}:w={width}:h=1:color=0x4c566a@0.75:t=fill"
                f",drawbox=x=0:y={height - inset}:w={width}:h=1:color=0x4c566a@0.75:t=fill"
            )
            video_options = [
                "-profile:v", "high", "-level", "4.0", "-pix_fmt", pix_fmt,
                "-keyint_min", str(enc["gop"]), "-sc_threshold", "0", "-r", str(fps),
            ]
        else:
            vf += f",format={pix_fmt}"
    else:
        raise ValueError(f"Unsupported encode.mode {mode!r} for clip {cid!r}")

    encode_mp4 = [
        "ffmpeg",
        "-nostdin",
        "-v",
        "error",
        "-y",
        *input_args,
        # Simple filtering retains the original live recording's stream tags.
        "-vf" if mode == "live" and clip["device"].get("formFactor") == "tv" else "-filter_complex",
        vf,
        "-an",
        "-c:v",
        str(enc["codec"]),
        "-preset",
        str(enc["preset"]),
        *video_options,
        "-crf",
        str(enc["crf"]),
        "-g",
        str(enc["gop"]),
        "-movflags",
        str(enc["movflags"]),
        str(mp4_out),
    ]

    def webp(kind: str, destination: Path) -> list[str]:
        cfg = output_cfg[kind]
        size = f"scale={cfg['width']}:{cfg['height']}:flags=lanczos"
        quality = enc.get(f"{kind}Quality", cfg["quality"])
        compression = ["-compression_level", str(enc["webpCompression"])] if "webpCompression" in enc else []
        return [
            "ffmpeg", "-nostdin", "-v", "error", "-y", "-ss", poster_ts, "-i", str(mp4_out),
            "-frames:v", "1", "-vf", size, "-c:v", str(cfg["codec"]), "-quality", str(quality),
            *compression, str(destination),
        ]

    return [encode_mp4, webp("poster", poster_out), webp("thumb", thumb_out)]


def _run_cmd(cmd: list[str]) -> None:
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        raise RuntimeError(
            f"Command failed ({proc.returncode}): {_format_cmd(cmd)}\n{proc.stderr.strip()}"
        )


def _deterministic_zip_write(zf: zipfile.ZipFile, arcname: str, data: bytes) -> None:
    info = zipfile.ZipInfo(filename=arcname, date_time=(2026, 1, 1, 0, 0, 0))
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = 0o644 << 16
    zf.writestr(info, data)


def bundle_gifs(
    manifest: dict[str, Any],
    clips: list[dict[str, Any]],
    gifs_dir: Path,
    archive_path: Path,
    *,
    dry_run: bool = False,
) -> dict[str, Any]:
    entries: list[dict[str, Any]] = []
    missing: list[str] = []
    for clip in clips:
        cid = clip["id"]
        gif_path = gifs_dir / f"{cid}.gif"
        if not gif_path.is_file():
            missing.append(str(gif_path))
            continue
        raw = gif_path.read_bytes()
        if len(raw) < 13 or raw[:6] != b"GIF89a":
            raise ValueError(f"Invalid GIF89a header in {gif_path}")
        entries.append(
            {
                "id": cid,
                "archiveName": f"parchment-{cid}.gif",
                "sampleRef": clip["sampleRef"],
                "captureKind": clip["captureKind"],
                "captureLabel": clip["captureLabel"],
                "bytes": len(raw),
                "sha256": hashlib.sha256(raw).hexdigest(),
                "data": raw,
            }
        )
    if missing:
        raise FileNotFoundError(
            "Missing generated GIF(s) — run `npm run prebuild` in website/ first: " + ", ".join(missing)
        )

    summary = {
        "schemaVersion": manifest["schemaVersion"],
        "sampleRef": manifest["sampleRef"],
        "clipCount": len(entries),
        "totalBytes": sum(e["bytes"] for e in entries),
        "clips": [
            {
                "id": e["id"],
                "file": e["archiveName"],
                "sampleRef": e["sampleRef"],
                "captureKind": e["captureKind"],
                "captureLabel": e["captureLabel"],
                "bytes": e["bytes"],
                "sha256": e["sha256"],
            }
            for e in entries
        ],
    }

    if dry_run:
        print(f"[dry-run] Would write GIF archive {archive_path} ({len(entries)} clips, {summary['totalBytes']} bytes)")
        for item in entries:
            print(f"  + {item['archiveName']} ({item['bytes']} bytes, sha256={item['sha256'][:12]}...)")
        return summary

    archive_path.parent.mkdir(parents=True, exist_ok=True)
    sums_lines = [f"{item['sha256']}  {item['archiveName']}" for item in entries]
    sums_bytes = ("\n".join(sums_lines) + "\n").encode("utf-8")
    summary_bytes = (json.dumps(summary, indent=2) + "\n").encode("utf-8")

    with zipfile.ZipFile(archive_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for item in entries:
            _deterministic_zip_write(zf, item["archiveName"], item["data"])
        _deterministic_zip_write(zf, "SHA256SUMS.txt", sums_bytes)
        _deterministic_zip_write(zf, "manifest.json", summary_bytes)

    print(
        f"Created GIF archive {archive_path} ({len(entries)} clips, {archive_path.stat().st_size} bytes compressed)"
    )
    return summary


def _run_live_capture(
    manifest: dict[str, Any],
    clip: dict[str, Any],
    work_dir: Path,
    *,
    serial: str | None,
    app_id: str | None,
) -> None:
    plan = _capture_plan(manifest, clip, work_dir, serial, app_id)
    adb = _adb_prefix(serial)
    cid = clip["id"]
    work_dir.mkdir(parents=True, exist_ok=True)
    for command in plan.setup:
        _run_cmd(command)
    recording = plan.recording
    if recording is not None:
        if recording.touches_on:
            _run_cmd(recording.touches_on)
        rec: subprocess.Popen[bytes] | None = None
        try:
            rec = subprocess.Popen(recording.start)
            _run_cmd(recording.actions)
            if rec.wait() != 0:
                raise RuntimeError(f"adb screenrecord failed for clip {cid}")
        finally:
            if rec is not None and rec.poll() is None:
                rec.terminate()
                try:
                    rec.wait(timeout=5.0)
                except subprocess.TimeoutExpired:
                    rec.kill()
                    rec.wait()
            if recording.touches_off:
                _run_cmd(recording.touches_off)
        _run_cmd(plan.transfer)
        _run_cmd(recording.remove)
    else:
        deadline = time.monotonic() + 60.0
        while time.monotonic() < deadline:
            log = subprocess.run(
                [*adb, "logcat", "-d", "-t", "260", "CAP:I", "AndroidRuntime:E", "*:S"],
                capture_output=True,
                text=True,
                check=False,
            )
            if f"DONE {cid} " in log.stdout:
                break
            time.sleep(0.36)
        else:
            raise TimeoutError(f"Timed out waiting for PixelCopy capture DONE {cid}")
        tar_proc = subprocess.run(
            plan.transfer,
            capture_output=True,
            check=False,
        )
        if tar_proc.returncode != 0:
            raise RuntimeError(f"Failed pulling frame archive for {cid}")
        extract = subprocess.run(
            ["tar", "-xf", "-", "-C", str(work_dir)],
            input=tar_proc.stdout,
            capture_output=True,
            check=False,
        )
        if extract.returncode != 0:
            raise RuntimeError(f"Failed extracting frames for {cid}: {extract.stderr.decode('utf-8', 'replace')}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Portable motion capture, encoding, and on-demand GIF bundling tool."
    )
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument(
        "--clip",
        action="append",
        dest="clips",
        help="Clip ID to process (repeatable; defaults to all clips in manifest).",
    )
    parser.add_argument("--capture", action="store_true", help="Include ADB device capture steps.")
    parser.add_argument(
        "--serial",
        default=os.environ.get("ANDROID_SERIAL") or None,
        help="Optional ADB device serial (defaults to ANDROID_SERIAL or sole connected device).",
    )
    parser.add_argument("--app-id", help="Override the application ID specified by each capture scene.")
    parser.add_argument(
        "--input-dir",
        type=Path,
        default=None,
        help="Directory holding raw frame folders (<id>/%%04d.jpg) or gesture recordings (<id>.mp4).",
    )
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT_DIR)
    parser.add_argument("--gifs-dir", type=Path, default=DEFAULT_GIFS_DIR)
    parser.add_argument(
        "--bundle-gifs",
        type=Path,
        default=None,
        help="Create an on-demand ZIP archive of generated GIFs at this path (never commit to Git).",
    )
    parser.add_argument("--skip-holds", action="store_true", help="Skip hold-frame stop stabilization.")
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Print validated capture/encode/bundle commands without executing or writing files.",
    )
    args = parser.parse_args(argv)

    try:
        manifest = load_manifest(args.manifest)
        clips = select_clips(manifest, args.clips)
        # Validate the entire selection before changing the first device setting.
        if args.capture:
            for clip in clips:
                _capture_plan(manifest, clip, Path("."), args.serial, args.app_id)
                build_encode_commands(manifest, clip, Path("."), args.output_dir)
    except (OSError, KeyError, TypeError, ValueError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1

    if args.bundle_gifs is not None:
        try:
            bundle_gifs(manifest, clips, args.gifs_dir, args.bundle_gifs, dry_run=args.dry_run)
        except (OSError, ValueError) as exc:
            print(f"Error: {exc}", file=sys.stderr)
            return 1
        if not args.capture and args.input_dir is None:
            return 0

    if args.dry_run:
        in_display = args.input_dir if args.input_dir is not None else Path("<raw-capture-dir>")
        out_display = Path(_display_path(args.output_dir))
        for clip in clips:
            cid = clip["id"]
            print(f"=== {cid} ({clip['captureKind']}: {clip['captureLabel']}) ===")
            if clip.get("scene", {}).get("shortLoop"):
                print("  # scene note: shortLoop=true (6-print circular wrap)")
            if args.capture:
                for cmd in build_capture_commands(
                    manifest, clip, in_display, serial=args.serial, app_id=args.app_id
                ):
                    print("  " + _format_cmd(cmd))
            hold = clip.get("hold")
            staged: Path | None = None
            if hold and not args.skip_holds and clip["encode"]["mode"] in {"return", "loop"}:
                staged = Path("<staged-held-dir>") / cid
                print(
                    f"  # stage held frames: period={hold['period']}, lead={hold['lead']} -> {staged}"
                )
            for cmd in build_encode_commands(
                manifest, clip, in_display, out_display, staged_source=staged
            ):
                print("  " + _format_cmd(cmd))
        return 0

    if args.input_dir is None and not args.capture:
        print(
            "Error: specify --dry-run, --bundle-gifs <out.zip>, --input-dir <raw-dir>, or --capture.",
            file=sys.stderr,
        )
        return 1

    args.output_dir.mkdir(parents=True, exist_ok=True)

    with contextlib.ExitStack() as stack:
        if args.input_dir is not None:
            work_dir = args.input_dir
        else:
            work_dir = Path(
                stack.enter_context(tempfile.TemporaryDirectory(prefix="parchment-capture-"))
            )
        held_base = Path(
            stack.enter_context(tempfile.TemporaryDirectory(prefix="parchment-held-"))
        )
        for clip in clips:
            cid = clip["id"]
            if args.capture:
                _run_live_capture(manifest, clip, work_dir, serial=args.serial, app_id=args.app_id)
            raw_source = work_dir / cid
            if clip["encode"]["mode"] == "return":
                frame_count = (
                    sum(1 for p in raw_source.iterdir() if p.is_file() and _NUMBERED_FRAME_RE.match(p.name))
                    if raw_source.is_dir()
                    else 0
                )
                if frame_count < 3:
                    print(
                        f"Error: return mode for clip {cid!r} requires at least 3 numbered JPEG frames (%04d.jpg) in {raw_source} (found {frame_count}).",
                        file=sys.stderr,
                    )
                    return 1
            staged_source: Path | None = None
            hold = clip.get("hold")
            if hold and not args.skip_holds and clip["encode"]["mode"] in {"return", "loop"}:
                staged_source = held_base / cid
                stage_held_frames(raw_source, staged_source, int(hold["period"]), int(hold["lead"]))
            for cmd in build_encode_commands(
                manifest, clip, work_dir, args.output_dir, staged_source=staged_source
            ):
                _run_cmd(cmd)
            print(f"Encoded {cid} -> {args.output_dir / (cid + '.mp4')}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
