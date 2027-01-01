#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Capture window frame phases and join drawn geometry to compositor display-frame ends."""
import argparse
from collections import defaultdict
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time

from scroll_benchmark import Device, PACKAGE, check_motion

FAILURES = ("missing FrameMetrics for draw", "missing actual presentation for token",
            "missing display frame for hold classification", "frame reports", "independent move count",
            "post-slop movement", "unattributed geometry", "dense final offset", "missing presented final offset",
            "final offset predates the last changing MOVE", "final offset presented after pointer up",
            "missing changing MotionEvent", "jump ordinals or labels",
            "layout cache accounting", "layout cache capacity", "updates or displacement",
            "payload bind", "independent gesture")


def phase_failure(detail):
    """Keep only known categories from live errors or archived failure descriptions."""
    return next((failure for failure in FAILURES if detail == failure or
                 detail.startswith((failure + " ", failure + ": "))), "trial error")


def presentations(text):
    buffers = {}
    displays = defaultdict(set)
    ends = defaultdict(set)
    for line in text.splitlines():
        if not line:
            continue
        kind, *columns = line.split()
        seq, cookie, timestamp, *values = map(int, columns)
        if kind == "a":
            layer, token, display, present_type = values
            identity = layer, display, present_type
            if buffers.setdefault(token, identity) != identity:
                raise ValueError(f"conflicting app buffer {token}")
        elif kind == "d":
            token, present_type = values
            if 1 <= present_type <= 3:
                displays[token].add((seq, cookie, timestamp))
        elif kind == "e":
            ends[seq, cookie].add(timestamp)
    result = {}
    for token, (_, display, kind) in buffers.items():
        if kind == 4:
            result[token] = None
            continue
        resolved = {end for seq, cookie, start in displays[display]
                    for end in ends[seq, cookie] if end > start}
        # Traces may begin/end mid-frame. Do not allow unresolved tokens in a measured draw.
        if kind not in (1, 2, 3) or len(resolved) != 1:
            result[token] = "unresolved"
        else:
            result[token] = resolved.pop()
    return result


def draw_frames(phases):
    frames = {}
    for frame in phases.get("frame", []):
        stamp, token = frame[:2]
        for t in {stamp, frame[2] if len(frame) > 2 else stamp}:
            if t in frames and frames[t][1] != token:
                raise ValueError(f"conflicting window frames at {t}")
            frames[t] = frame
    for ts, offset, ordinal in phases.get("draw", []):
        if ts not in frames:
            raise ValueError(f"missing FrameMetrics for draw {ts}")
        yield ordinal, offset, frames[ts]


def attribute(phases, actual, settled_offset=None):
    actions = phases["action"]
    if any(i != action[0] for i, action in enumerate(actions)):
        raise ValueError("discontinuous action ordinals")
    # For independently delivered MOVEs, the next pre-dispatch observation gives
    # the exact offset reached by this MOVE. The trial supplies the last offset.
    settled = [a[3] for a in actions[1:]] + [settled_offset]
    targets = [a[2] if a[2] != -1 else settled[i] for i, a in enumerate(actions)]
    latency = [None] * len(actions)
    next_action = 0
    last_offset = None
    for latest, offset, frame in draw_frames(phases):
        token = frame[1]
        if token not in actual or actual[token] == "unresolved":
            raise ValueError(f"missing actual presentation for token {token}")
        present = actual[token]
        if present is None or last_offset == offset:
            continue
        last_offset = offset
        # The old widget can draw a previous MOVE's exact target on the next callback.
        # Reappearing offsets on reversal must not reuse a prior presentation.
        candidates = [i for i in range(next_action, latest + 1)
                      if targets[i] == offset and (actions[i][2] != -1 or offset != actions[i][3])]
        if len(candidates) == 1:
            index = candidates[0]
            delay = present - actions[index][1]
            if delay < 0:
                raise ValueError("presentation before input")
            latency[index] = delay
            next_action = index + 1
    return latency


def dense_endpoint(row, actual):
    actions = row["phase"]["action"]
    if not actions:
        raise ValueError("missing changing MotionEvent")
    # At rates above display refresh, a changed frame can contain several source events.
    # Only the first presentation of the settled, exact offset has an unambiguous target.
    candidates = []
    for ordinal, offset, frame in draw_frames(row["phase"]):
        if offset != row["end_px"]:
            continue
        token = frame[1]
        if token not in actual or actual[token] == "unresolved":
            raise ValueError(f"missing actual presentation for token {token}")
        if actual[token] is not None:
            candidates.append((actual[token], ordinal))
    if not candidates:
        raise ValueError("missing presented final offset")
    presented, ordinal = min(candidates)
    last = actions[-1]
    if ordinal != len(actions) - 1 or presented < last[4] or last[4] < last[1]:
        raise ValueError("final offset predates the last changing MOVE")
    if presented >= row["up_ns"]:
        raise ValueError("final offset presented after pointer up")
    return {"requested_changing_moves": 17, "delivered_changing_moves": len(actions),
            "final_event_present_ns": presented - last[1],
            "final_dispatch_present_ns": presented - last[4]}


def hold_frames(row, actual, final_change):
    times = set()
    for frame in row["phase"]["frame"]:
        token = frame[1]
        if token not in actual or actual[token] == "unresolved":
            raise ValueError(f"missing display frame for hold classification: {token}")
        time_ns = actual[token]
        if time_ns is not None and row["hold_start_ns"] <= time_ns < row["up_ns"]:
            times.add(time_ns)
    return {"presentations_during_hold": len(times),
            "after_final_change_during_hold": None if final_change is None else
            sum(time_ns > final_change for time_ns in times)}


@contextmanager
def decoder():
    studio = Path(os.environ.get("STUDIO_CONTENTS", "/Applications/Android Studio.app/Contents"))
    jars = os.pathsep.join(str(studio / "plugins/android/lib" / name)
                           for name in ("perfetto-protos.jar", "studio-proto.jar"))
    jdk = studio / "jbr/Contents/Home/bin"
    source = Path(__file__).resolve().parents[1] / "benchmark/phase-trace/Decode.java"
    with tempfile.TemporaryDirectory() as directory:
        subprocess.run([jdk / "javac", "-cp", jars, "-d", directory, source], check=True)
        def parse(path):
            output = subprocess.check_output([jdk / "java", "-cp", directory + os.pathsep + jars,
                                              "Decode", path], text=True, stderr=subprocess.PIPE)
            return presentations(output)
        yield parse


CONFIG = b'''buffers { size_kb: 4096 fill_policy: RING_BUFFER }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
duration_ms: 5600
'''


def capture(device, parse, directory, engine, workload, cache, prefetch, gap, layout_capacity, paired_arm=None):
    system = workload == "systemDrag"
    extras = ("-e", "gap_ms", str(gap), "-e", "cache_size", str(cache), "-e", "prefetch_count", str(prefetch)) if system else (
        "--ez", "phase_probe", "true", "--ez", "styled", str(workload == "jump").lower(),
        "--ei", "cache_size", str(cache), "--ei", "prefetch_count", str(prefetch))
    if paired_arm is not None:
        extras += ("-e" if system else "--es", "paired_arm", paired_arm)
    if layout_capacity is not None:
        extras += ("--ei", "layout_cache", str(layout_capacity))
    scene = "carousel" if workload == "jump" or workload == "nestedTouchReverse" else "list"
    device.run("shell", "am", "force-stop", PACKAGE)
    path = directory / "raw.pftrace"
    with (
        path.open("wb") as trace,
        (directory / "perfetto.log").open("wb") as log,
        subprocess.Popen(
            device.command + ["shell", "-T", "perfetto", "--txt", "-c", "-", "-o", "-"],
            stdin=subprocess.PIPE,
            stdout=trace,
            stderr=log,
        ) as capture_process,
    ):
        config = CONFIG if paired_arm is None else CONFIG.replace(b"duration_ms: 5600", b"duration_ms: 11000")
        capture_process.stdin.write(config)
        capture_process.stdin.close()
        time.sleep(.5)
        row = device.trial(scene, engine, workload, extras=extras)
        if system and gap * row["refresh_hz"] < 1000:
            row["input_measurement"] = "coalesced_endpoint"
            row["requested_changing_moves"] = 17
            row["delivered_changing_moves"] = len(row.get("phase", {}).get("action", []))
        (directory / "trial.json").write_text(json.dumps(row))
        if capture_process.wait(timeout=12) != 0:
            raise ValueError("Perfetto capture failed")
    phases = row.get("phase", {})
    if not phases:
        raise ValueError("No phase records")
    if phases.get("action"):
        actual = parse(path)
        if row.get("input_measurement") == "coalesced_endpoint":
            row.update(dense_endpoint(row, actual))
            final = phases["action"][-1][1] + row["final_event_present_ns"]
        else:
            row["visible_latency_ns"] = attribute(phases, actual, row["end_px"])
            last = row["visible_latency_ns"][-1]
            final = None if last is None else phases["action"][-1][1] + last
        if row.get("hold_start_ns"):
            row.update(hold_frames(row, actual, final))
    return row


def validate(row):
    workload = row["workload"]
    if row.get("dropped_reports") or row.get("invalid_reports") or not row.get("frames"):
        return ["frame reports"]
    if workload in ("jump", "touchDrag", "touchReverse", "nestedTouchReverse"):
        failed = check_motion(row)
        if workload == "jump" and (
            len(row["phase"].get("ordinal", [])) != 16 or row.get("visible_accessible_cards") != 3
        ):
            failed.append("jump ordinals or labels")
        if workload == "jump" and (len(row.get("visible_latency_ns", [])) != 16 or
                                   None in row["visible_latency_ns"]):
            failed.append("unattributed geometry")
        if "layout_cache_capacity" in row and (
            not 0 <= row["layout_cache_size"] <= row["layout_cache_capacity"]
            or row["layout_cache_hits"] + row["layout_cache_builds"] != row["binds"]
        ):
            failed.append("layout cache accounting")
        return failed
    if workload in ("change", "payloadChange"):
        if row["updates"] != 24 or row["travel_px"] != 0:
            return ["updates or displacement"]
        if workload == "payloadChange" and (row["payload_binds"] != 24 or row["binds"] != 0):
            return ["payload bind"]
    if workload == "systemDrag":
        if row.get("input_measurement") == "coalesced_endpoint":
            if (row.get("delivered_changing_moves", 0) < 1 or row["travel_px"] != row["end_px"] - row["start_px"]
                    or row.get("final_dispatch_present_ns", -1) < 0):
                return ["dense final offset"]
        else:
            if len(row["phase"].get("action", [])) != 17:
                return ["independent move count"]
            after_slop = [action[3] for action in row["phase"]["action"][1:]] + [row["end_px"]]
            if any(right - left != 6 for left, right in zip(after_slop, after_slop[1:], strict=False)):
                return ["post-slop movement"]
            if len(row.get("visible_latency_ns", [])) != 17 or None in row["visible_latency_ns"]:
                return ["unattributed geometry"]
        if row["hold_start_ns"] <= 0 or row["up_ns"] <= row["hold_start_ns"] or row["travel_px"] <= 0:
            return ["independent gesture"]
    return []


def iterations(start, warmups, repetitions):
    yield from range(-warmups, 0)
    yield from range(start, start + repetitions)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path, required=True, help="baseline release probe")
    variants = parser.add_mutually_exclusive_group()
    variants.add_argument("--candidate-apk", type=Path)
    variants.add_argument("--layout-cache-crossover", type=int, metavar="ENTRIES",
                          help="four-arm immutable layout cache disabled vs enabled, same APK")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--traces", type=Path, help="new local directory to retain raw traces")
    parser.add_argument("--workload", choices=("jump", "touchDrag", "touchReverse", "nestedTouchReverse",
                                               "systemDrag", "change", "payloadChange"), action="append")
    parser.add_argument("--start-iteration", type=int, default=0,
                        help="repeat a specific measured order in a supplemental output file")
    parser.add_argument("--repetitions", type=int, default=4)
    parser.add_argument("--warmups", type=int, default=1)
    parser.add_argument("--cache", type=int, default=2)
    parser.add_argument("--prefetch", type=int, choices=(0, 1), default=1)
    parser.add_argument("--gap-ms", type=int, default=47, help="independent producer spacing")
    args = parser.parse_args()
    if args.start_iteration < 0 or args.repetitions < 1 or args.warmups < 0 or args.gap_ms < 1 or args.cache < 0:
        parser.error("invalid counts")
    if args.layout_cache_crossover is not None:
        if args.layout_cache_crossover < 1 or args.workload not in (None, ["jump"]):
            parser.error("a layout cache crossover requires a positive capacity and only jump")
        args.workload = ["jump"]
    if args.traces:
        args.traces.mkdir(mode=0o700)
    device = Device(args.serial)
    builds = {"base": args.apk}
    if args.candidate_apk:
        builds["candidate"] = args.candidate_apk
    capacities = {}
    if args.layout_cache_crossover:
        capacities = {"cache0": 0, f"cache{args.layout_cache_crossover}": args.layout_cache_crossover}
        builds = {k: args.apk for k in capacities}
    hashes = {k: hashlib.sha256(path.read_bytes()).hexdigest() for k, path in builds.items()}
    arms = [(k, engine) for k in builds for engine in ("parchment", "recycler")]
    square = ((0, 1), (1, 0)) if len(arms) == 2 else ((0, 1, 3, 2), (1, 2, 0, 3),
                                                       (2, 3, 1, 0), (3, 0, 2, 1))
    fingerprint = device.run("shell", "getprop", "ro.build.fingerprint")
    installed = None
    valid = True
    with decoder() as parse, args.output.open("x") as output:
        for workload in args.workload or ("systemDrag", "jump"):
            for iteration in iterations(args.start_iteration, args.warmups, args.repetitions):
                block = []
                reasons = []
                for order, index in enumerate(square[iteration % len(square)]):
                    build, engine = arms[index]
                    row = {}
                    if installed != hashes[build]:
                        device.run("install", "-r", str(builds[build]))
                        if "Success" not in device.run("shell", "cmd", "package", "compile", "-f", "-m", "speed", PACKAGE):
                            raise RuntimeError("Speed compilation failed")
                        installed = hashes[build]
                    name = f"{workload}-{iteration}-{order}-{build}-{engine}"
                    with tempfile.TemporaryDirectory() as tmp:
                        directory = Path(tmp)
                        if args.traces:
                            directory = args.traces / name
                            directory.mkdir(mode=0o700)
                        try:
                            row = capture(device, parse, directory, engine, workload, args.cache, args.prefetch, args.gap_ms, capacities.get(build))
                            reasons.extend(f"{build}/{engine}: {error}" for error in validate(row))
                            if build in capacities and row.get("layout_cache_capacity") != capacities[build]:
                                reasons.append(f"{build}/{engine}: layout cache capacity")
                        except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as exc:
                            captured = directory / "trial.json"
                            if captured.is_file():
                                row = json.loads(captured.read_text())
                            reasons.append(f"{build}/{engine}: {phase_failure(str(exc))}")
                    row.update(engine=engine, workload=workload, build=build, iteration=iteration,
                               order=order, apk_sha256=hashes[build], fingerprint=fingerprint,
                               producer_gap_ms=args.gap_ms if workload == "systemDrag" else None)
                    block.append(row)
                if workload == "jump" and len({r.get("visible_card_pixels_sha256") for r in block}) != 1:
                    reasons.append("visible pixel parity")
                for row in block:
                    row.update(comparable=not reasons, comparison_failures=reasons)
                    print(json.dumps(row, separators=(",", ":")), file=output)
                output.flush()
                print(workload, iteration, reasons or "matched", flush=True)
                valid &= not reasons
    return 0 if valid else 1


if __name__ == "__main__":
    raise SystemExit(main())
