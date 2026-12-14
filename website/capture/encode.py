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
from typing import Any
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
        if not isinstance(cid, str) or not _CLIP_ID_RE.match(cid):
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
        if kind == "swipe":
            x1 = _require_nonneg_int(action.get("x1"), f"gestureSwipes[{idx}].x1")
            y1 = _require_nonneg_int(action.get("y1"), f"gestureSwipes[{idx}].y1")
            x2 = _require_nonneg_int(action.get("x2"), f"gestureSwipes[{idx}].x2")
            y2 = _require_nonneg_int(action.get("y2"), f"gestureSwipes[{idx}].y2")
            dur = _require_pos_int(action.get("durationMs"), f"gestureSwipes[{idx}].durationMs")
            steps.append(f"input swipe {x1} {y1} {x2} {y2} {dur}")
        elif kind == "tap":
            x = _require_nonneg_int(action.get("x"), f"gestureSwipes[{idx}].x")
            y = _require_nonneg_int(action.get("y"), f"gestureSwipes[{idx}].y")
            steps.append(f"input tap {x} {y}")
        else:
            raise ValueError(f"Unsupported gesture action type: {kind!r}")
        pause_raw = action.get("pauseAfterSec")
        if pause_raw is not None:
            pause = _require_nonneg_float(pause_raw, f"gestureSwipes[{idx}].pauseAfterSec")
            if pause > 0:
                steps.append(f"sleep {pause:g}")
    return "; ".join(steps)


def build_capture_commands(
    manifest: dict[str, Any],
    clip: dict[str, Any],
    work_dir: Path,
    *,
    serial: str | None = None,
    app_id: str = DEFAULT_APP_ID,
) -> list[list[str]]:
    adb = _adb_prefix(serial)
    cid = clip["id"]
    scene = clip["scene"]
    device = clip["device"]
    component = f"{app_id}/{scene['activity']}"
    extra_key = scene["extraKey"]
    extra_val = scene["extraValue"]
    commands: list[list[str]] = [
        [*adb, "shell", "wm", "size", str(device["displayPx"])],
        [*adb, "shell", "wm", "density", str(device["densityDpi"])],
    ]

    kind = clip["captureKind"]
    if kind in {"scripted-reverse-loop", "scripted-loop"}:
        positions = ",".join(str(p) for p in clip["scrollPositions"])
        timing = clip["scrollTiming"]
        commands.append([*adb, "logcat", "-c"])
        commands.append(
            [
                *adb,
                "shell",
                "am",
                "start",
                "-S",
                "-n",
                component,
                "--es",
                extra_key,
                extra_val,
                "--es",
                "capture",
                cid,
                "--es",
                "positions",
                positions,
                "--ei",
                "steps",
                str(timing["steps"]),
                "--ei",
                "hold",
                str(timing["holdFrames"]),
            ]
        )
        commands.append(
            [
                *adb,
                "exec-out",
                "run-as",
                app_id,
                "tar",
                "-cf",
                "-",
                "-C",
                "files",
                cid,
            ]
        )
    elif kind == "released-gesture":
        sr = clip["screenrecord"]
        remote_mp4 = f"/sdcard/{cid}.mp4"
        commands.append(
            [
                *adb,
                "shell",
                "am",
                "start",
                "-S",
                "-n",
                component,
                "--es",
                extra_key,
                extra_val,
                "--es",
                "capture",
                f"live{cid}",
            ]
        )
        if sr.get("showTouches"):
            commands.append([*adb, "shell", "settings", "put", "system", "show_touches", "1"])
        commands.append(
            [
                *adb,
                "shell",
                "screenrecord",
                "--time-limit",
                str(sr["timeLimitSec"]),
                "--bit-rate",
                str(sr["bitRateBps"]),
                remote_mp4,
            ]
        )
        commands.append([*adb, "shell", _gesture_shell_script(clip["gestureSwipes"])])
        if sr.get("showTouches"):
            commands.append([*adb, "shell", "settings", "put", "system", "show_touches", "0"])
        commands.append([*adb, "pull", remote_mp4, str(work_dir / f"{cid}.mp4")])
        commands.append([*adb, "shell", "rm", "-f", remote_mp4])
    else:
        raise ValueError(f"Unsupported captureKind: {kind!r}")

    return commands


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
    poster_cfg = output_cfg["poster"]
    thumb_cfg = output_cfg["thumb"]

    mode = enc["mode"]
    fps = int(enc["fps"])
    width = int(enc["width"])
    height = int(enc["height"])
    pix_fmt = str(enc["pixelFormat"])
    poster_ts = str(clip["posterTimestampSec"])

    mp4_out = output_dir / f"{cid}.mp4"
    poster_out = output_dir / f"{cid}.webp"
    thumb_out = output_dir / f"{cid}-thumb.webp"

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
        vf = f"crop={clip['crop']},fps={fps},format={pix_fmt}"
    else:
        raise ValueError(f"Unsupported encode.mode {mode!r} for clip {cid!r}")

    encode_mp4 = [
        "ffmpeg",
        "-nostdin",
        "-v",
        "error",
        "-y",
        *input_args,
        "-filter_complex",
        vf,
        "-an",
        "-c:v",
        str(enc["codec"]),
        "-preset",
        str(enc["preset"]),
        "-s",
        f"{width}x{height}",
        "-sws_flags",
        "lanczos",
        "-crf",
        str(enc["crf"]),
        "-g",
        str(enc["gop"]),
        "-movflags",
        str(enc["movflags"]),
        str(mp4_out),
    ]
    encode_poster = [
        "ffmpeg",
        "-nostdin",
        "-v",
        "error",
        "-y",
        "-ss",
        poster_ts,
        "-i",
        str(mp4_out),
        "-frames:v",
        "1",
        "-vf",
        f"scale={poster_cfg['width']}:{poster_cfg['height']}:flags=lanczos",
        "-c:v",
        str(poster_cfg["codec"]),
        "-quality",
        str(poster_cfg["quality"]),
        str(poster_out),
    ]
    encode_thumb = [
        "ffmpeg",
        "-nostdin",
        "-v",
        "error",
        "-y",
        "-ss",
        poster_ts,
        "-i",
        str(mp4_out),
        "-frames:v",
        "1",
        "-vf",
        f"scale={thumb_cfg['width']}:{thumb_cfg['height']}:flags=lanczos",
        "-c:v",
        str(thumb_cfg["codec"]),
        "-quality",
        str(thumb_cfg["quality"]),
        str(thumb_out),
    ]
    return [encode_mp4, encode_poster, encode_thumb]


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
    app_id: str,
) -> None:
    adb = _adb_prefix(serial)
    cid = clip["id"]
    device = clip["device"]
    scene = clip["scene"]
    component = f"{app_id}/{scene['activity']}"
    _run_cmd([*adb, "shell", "wm", "size", str(device["displayPx"])])
    _run_cmd([*adb, "shell", "wm", "density", str(device["densityDpi"])])

    work_dir.mkdir(parents=True, exist_ok=True)
    if clip["captureKind"] == "released-gesture":
        sr = clip["screenrecord"]
        remote_mp4 = f"/sdcard/{cid}.mp4"
        _run_cmd(
            [
                *adb,
                "shell",
                "am",
                "start",
                "-S",
                "-n",
                component,
                "--es",
                scene["extraKey"],
                scene["extraValue"],
                "--es",
                "capture",
                f"live{cid}",
            ]
        )
        time.sleep(1.5)
        if sr.get("showTouches"):
            _run_cmd([*adb, "shell", "settings", "put", "system", "show_touches", "1"])
        rec: subprocess.Popen[bytes] | None = None
        try:
            rec = subprocess.Popen(
                [
                    *adb,
                    "shell",
                    "screenrecord",
                    "--time-limit",
                    str(sr["timeLimitSec"]),
                    "--bit-rate",
                    str(sr["bitRateBps"]),
                    remote_mp4,
                ]
            )
            time.sleep(1.0)
            _run_cmd([*adb, "shell", _gesture_shell_script(clip["gestureSwipes"])])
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
            if sr.get("showTouches"):
                _run_cmd([*adb, "shell", "settings", "put", "system", "show_touches", "0"])
        _run_cmd([*adb, "pull", remote_mp4, str(work_dir / f"{cid}.mp4")])
        _run_cmd([*adb, "shell", "rm", "-f", remote_mp4])
    else:
        positions = ",".join(str(p) for p in clip["scrollPositions"])
        timing = clip["scrollTiming"]
        _run_cmd([*adb, "logcat", "-c"])
        _run_cmd(
            [
                *adb,
                "shell",
                "am",
                "start",
                "-S",
                "-n",
                component,
                "--es",
                scene["extraKey"],
                scene["extraValue"],
                "--es",
                "capture",
                cid,
                "--es",
                "positions",
                positions,
                "--ei",
                "steps",
                str(timing["steps"]),
                "--ei",
                "hold",
                str(timing["holdFrames"]),
            ]
        )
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
            [*adb, "exec-out", "run-as", app_id, "tar", "-cf", "-", "-C", "files", cid],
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
    parser.add_argument("--app-id", default=DEFAULT_APP_ID, help="Temporary capture sample application ID.")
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
    except (OSError, ValueError) as exc:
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
