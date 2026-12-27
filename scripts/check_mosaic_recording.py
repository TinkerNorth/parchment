#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Check a saved mosaic reader session and optionally verify its scheduled Android launches."""

from __future__ import annotations

import argparse
from dataclasses import dataclass, field, replace
import hashlib
from io import BytesIO
from itertools import accumulate
import json
from pathlib import Path
import re

from check_mosaic_activities import (
    CALLBACK_TAGS, PROCESS_EVENTS, ValidatedRun, check_activities, creation, host_marker,
    other_callback, other_process, records,
)
from check_mosaic_launches import fields
from check_mosaic_processes import ProcessArchive
from mosaic_clock import sample, verify_install
from mosaic_schedule import RATES, match_launch, schedule
from mosaic_snapshot import Device
from mosaic_start import check_start


TAGS = (
    "ParchmentCheck:I", "MosaicRun:I", "MosaicTrial:I", "MosaicPixels:I", "MosaicTelemetry:I",
    "MosaicTrialError:E", "AndroidRuntime:E", "am_proc_start:I", "am_proc_bound:I",
    "am_proc_died:I", "am_kill:I", "wm_create_activity:I", "wm_finish_activity:I",
    "wm_on_create_called:I", "wm_on_destroy_called:I", "*:S",
)
INFO_TAGS = {item[:-2] for item in TAGS if item.endswith(":I")}
BANNER = "--------- beginning of "
_VERIFICATION_TOKEN = object()


@dataclass(frozen=True)
class Recording:
    extract: bytes
    spans: tuple[tuple[int, int], ...]
    activity_lines: tuple[str, ...]
    gap_count: int
    validated_runs: tuple[ValidatedRun, ...] | None = None
    session: str | None = None
    squares: int | None = None
    hz: str | None = None
    device: Device | None = None
    _verification: tuple[object, str] | None = field(default=None, repr=False, compare=False)

    def activity_numbers(self):
        for start, stop in self.spans:
            yield from range(start + 1, stop + 1)


def _seal(recording: Recording) -> tuple[object, str, int, str, Device, tuple[tuple[int, int], ...], str]:
    return (
        _VERIFICATION_TOKEN,
        recording.session,
        recording.squares,
        recording.hz,
        recording.device,
        recording.spans,
        digest(recording.extract),
    )


def is_verified_recording(recording: Recording) -> bool:
    if not isinstance(recording, Recording):
        return False
    if (recording.validated_runs is None or recording.session is None
            or recording.squares is None or recording.hz is None or recording.device is None):
        return False
    return recording._verification == _seal(recording)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def canonical(value):
    return json.dumps(value, sort_keys=True).encode()


def original(folder, name):
    path = folder / name
    if folder.is_symlink() or path.is_symlink() or not path.is_file():
        raise ValueError(f"missing original {name}")
    return path.read_bytes()


def iter_lines(data, name):
    if not data:
        raise ValueError(f"{name}: expected complete LF records")
    for row in BytesIO(data):
        if not row.endswith(b"\n") or b"\r" in row:
            raise ValueError(f"{name}: expected complete LF records")
        if b"\x00" in row:
            raise ValueError(f"{name}: unexpected NUL in record")
        try:
            yield row.decode("utf-8")
        except UnicodeDecodeError as error:
            raise ValueError(f"{name}: expected UTF-8") from error


def lines(data, name):
    return tuple(iter_lines(data, name))


def freeze(session, squares, hz, serial, folder):
    """Read the three pre-dispatch files and return their binding for independent retention."""
    slots = tuple(schedule(session, squares, hz))
    files = {name: original(folder, name) for name in ("plan.jsonl", "nonces.json", "reader.json")}
    if files["plan.jsonl"] != b"".join(canonical(slot) + b"\n" for slot in slots):
        raise ValueError("frozen plan differs from this schedule")
    argv = ["adb", "-s", serial, "logcat", "-b", "main", "-b", "events", "-T", "1",
            "-v", "threadtime", "-v", "uid", "-v", "UTC", *TAGS]
    if (not isinstance(serial, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.:-]*", serial)
            or json.loads(files["reader.json"].decode("utf-8")) != argv):
        raise ValueError("expected the serial-scoped UTC reader command")
    nonces = json.loads(files["nonces.json"].decode("utf-8"))
    if (not isinstance(nonces, list) or len(nonces) != len(slots)
            or not all(isinstance(n, str) and re.fullmatch(r"[0-9a-f]{32}", n) for n in nonces)
            or len(set(nonces)) != len(nonces)):
        raise ValueError("expected a distinct frozen nonce for every slot")
    binding = digest(canonical({name: digest(data) for name, data in files.items()}))
    return slots, nonces, argv, binding


def log_events(raw_lines):
    entries = []
    numbers = []
    banners = {}
    for number, line in enumerate(raw_lines, 1):
        if line.startswith("---------"):
            if line not in (BANNER + "main\n", BANNER + "events\n") or line in banners:
                raise ValueError(f"line {number}: unexpected or repeated reader banner")
            banners[line] = number
        else:
            entries.append(line)
            numbers.append(number)
    if len(banners) != 2:
        raise ValueError("expected one main and one events banner")
    seen = set()
    for event in records(entries, utc=True, line_numbers=numbers):
        number = event.number
        if event.tag not in INFO_TAGS:
            raise ValueError(f"line {number}: unexpected reader tag")
        buffer = "events" if event.tag.startswith(("am_", "wm_")) else "main"
        if buffer not in seen:
            if banners[BANNER + buffer + "\n"] != number - 1:
                raise ValueError(f"line {number}: misplaced {buffer} banner")
            seen.add(buffer)
        yield event
    if len(seen) != 2:
        raise ValueError("reader banner without a matching record")


def check_gap(event, neighbors):
    for actual, server, token in neighbors:
        try:
            if event.tag in PROCESS_EVENTS and other_process(event, actual, server):
                continue
            if event.tag in CALLBACK_TAGS and other_callback(event, actual, token, server):
                continue
        except ValueError as error:
            raise ValueError(f"recording gap: {error}") from error
        raise ValueError(f"line {event.number}: unexpected {event.tag} in recording gap")


def reconstruct(folder, raw, launches):
    raw_lines = lines(raw, "raw.log")
    offsets = tuple(accumulate((len(row.encode()) for row in raw_lines), initial=0))
    events = tuple(log_events(raw_lines))
    endpoints = [i for i, event in enumerate(events) if event.tag == "ParchmentCheck"]
    if len(endpoints) != 2 * len(launches):
        raise ValueError("missing or duplicate reader marker")
    spans = []
    acknowledgements = []
    neighbors = []
    gaps = []
    previous = 0
    for index, (launch, nonce) in enumerate(launches):
        left, right = endpoints[2 * index:2 * index + 2]
        begin, end = events[left], events[right]
        for phase, marker in (("begin", begin), ("end", end)):
            host_marker(marker, f"{phase}-{launch.run_id}-{nonce}")
            if not marker.raw.endswith(f" I ParchmentCheck: {marker.message}\n"):
                raise ValueError(f"line {marker.number}: expected the exact reader marker suffix")
            acknowledgements.append((marker, offsets[marker.number]))
        spans.append((begin.number - 1, end.number))
        gaps.append(events[previous:left])
        previous = right + 1
        server, token, _ = creation(events[left + 1:right])
        if neighbors and neighbors[-1][1] != server:
            raise ValueError("system server changed during the recording")
        neighbors.append((launch, server, token))
    gaps.append(events[previous:])
    first, stop = spans[0][0], spans[-1][1]
    bounds = json.loads(original(folder, "bounds.json").decode("utf-8"))
    if canonical(bounds) != canonical([first, stop]):
        raise ValueError("saved bounds differ from raw endpoints")
    extract = raw[offsets[first]:offsets[stop]]
    if original(folder, "events.log") != extract:
        raise ValueError("saved extract differs from the complete raw byte range")
    for index, gap in enumerate(gaps):
        for event in gap:
            check_gap(event, neighbors[max(0, index - 1):index + 1])
    activity = tuple(line for start, end in spans for line in raw_lines[start:end])
    recording = Recording(extract, tuple(spans), activity, sum(map(len, gaps)))
    return recording, acknowledgements


def calls(argv, binding, starts, clocks, acknowledgements, raw):
    yield dict(event="open", frozen=binding, argv=argv)
    for index, start in enumerate(starts):
        begin, end = acknowledgements[2 * index:2 * index + 2]
        slot = ((clocks[2 * index + 1], begin), (start, None), (clocks[2 * index + 2], end))
        for record, acknowledgement in slot:
            yield dict(event="invoke", argv=fields(record)["argv"])
            yield dict(event="result", sha256=digest(record.encode()))
            if acknowledgement is not None:
                marker, offset = acknowledgement
                yield dict(event="ack", label=marker.message, offset=offset)
    yield dict(event="terminate", reason="final marker acknowledged")
    yield dict(event="closed", exit=-15, sha256=digest(raw), stderrBytes=0)


def read_journal(folder):
    data = original(folder, "reader.jsonl")
    journal = []
    # A partially written close must not obscure an earlier recorded failure.
    for number, line in enumerate(iter_lines(data, "reader.jsonl"), 1):
        row = fields(line)
        if row.get("event") == "failure":
            reason = row.get("reason")
            if reason not in ("interrupted", "reader EOF", "timeout", "command failed"):
                reason = "unrecognized failure"
            raise ValueError(f"reader journal row {number}: {reason}")
        journal.append(row)
    return iter(journal)


def check_journal(journal, expected):
    pid = opened = None
    previous = 0
    for number, fields_expected in enumerate(expected, 1):
        event = fields_expected["event"]
        row = next(journal, None)
        if row is None:
            raise ValueError(f"reader journal ended before {event} at row {number}")
        current = row.pop("pid", None)
        ns = row.pop("ns", None)
        if type(current) is not int or current <= 0 or (pid is not None and current != pid):
            raise ValueError(f"reader journal row {number}: missing or changed reader PID")
        if type(ns) is not int or ns <= previous:
            raise ValueError(f"reader journal row {number}: host times out of order")
        if canonical(row) != canonical({"exit": None} | fields_expected):
            raise ValueError(f"reader journal row {number}: expected {event} for this session")
        if event == "open":
            opened = ns
        pid, previous = current, ns
    if next(journal, None) is not None:
        raise ValueError("unexpected reader journal records after exit")
    return opened


def check_preflight_receipts(folder, serial, device, binding, opened, frozen_ns, pin, *, expected_sdk="35"):
    """Match the six command receipts only. Review dump contents independently."""
    commands = (
        ("device", "getprop", "ro.serialno"),
        ("boot", "cat", "/proc/sys/kernel/random/boot_id"),
        ("sdk", "getprop", "ro.build.version.sdk"),
        ("display", "dumpsys", "display"),
        ("thermalservice", "dumpsys", "thermalservice"),
        ("battery", "dumpsys", "battery"),
    )
    if not re.fullmatch(r"[1-9][0-9]*", str(expected_sdk)):
        raise ValueError("invalid expected SDK version")
    raw = original(folder, "calls.jsonl")
    if not re.fullmatch(r"[1-9][0-9]{0,18}", frozen_ns):
        raise ValueError("invalid preflight freeze time")
    if digest(f"{binding}\n{frozen_ns}\n".encode() + raw) != pin:
        raise ValueError("preflight receipts differ from the independent pin")
    rows = lines(raw, "calls.jsonl")
    names = {name + suffix for name, *_ in commands for suffix in ("", ".err")}
    if len(rows) != len(commands) or {p.name for p in folder.iterdir()} != names | {"calls.jsonl"}:
        raise ValueError("unexpected preflight files or receipt count")
    identity = {"device": device.serial, "boot": device.boot_id, "sdk": str(expected_sdk)}
    previous = int(frozen_ns)
    for (name, *args), line in zip(commands, rows, strict=True):
        output = original(folder, name)
        if original(folder, name + ".err"):
            raise ValueError(f"{name}: unexpected preflight stderr")
        if not "".join(iter_lines(output, name)).strip():
            raise ValueError(f"{name}: empty preflight output")
        if name in identity and output != (identity[name] + "\n").encode():
            raise ValueError(f"{name}: preflight identity differs from the API {expected_sdk} recording")
        row = fields(line)
        begin, end = row.pop("begin", None), row.pop("end", None)
        if type(begin) is not int or type(end) is not int or not previous < begin < end < opened < 2**63:
            raise ValueError(f"{name}: preflight host times out of order")
        argv = ["adb", "-s", serial, "shell", *args]
        expected = dict(name=name, argv=argv, exit=0, bytes=len(output), sha256=digest(output))
        if canonical(row) != canonical(expected):
            raise ValueError(f"{name}: unexpected preflight command or result")
        previous = end


def check_recording(session, squares, hz, serial, folder, sampler, frozen_sha256, *,
                    processes=None, preflight_receipts=None, expected_sdk="35"):
    slots, nonces, argv, binding = freeze(session, squares, hz, serial, folder)
    if binding != frozen_sha256:
        raise ValueError("reader, plan or nonces differ from the frozen inputs")
    journal = read_journal(folder)
    if original(folder, "reader.stderr"):
        raise ValueError("unexpected reader stderr")
    stop = fields(original(folder, "stop.json").decode("utf-8"))
    complete = dict(exit=-15, reason="collector termination", dispatches=len(slots), stderrBytes=0)
    if canonical(stop) != canonical(complete):
        raise ValueError("expected a complete collector stop and SIGTERM exit")
    starts, clocks, expected = (lines(original(folder, name), name)
                                for name in ("starts.jsonl", "clocks.jsonl", "expected.jsonl"))
    if (len(starts), len(clocks), len(expected)) != (len(slots), 2 * len(slots) + 1, len(slots)):
        raise ValueError("unexpected command or expectation count")
    launches = []
    for slot, nonce, start, observed in zip(slots, nonces, starts, expected, strict=True):
        if check_start(serial, slot, fields(start)) != nonce:
            raise ValueError(f"{slot['id']}: start differs from the frozen nonce")
        launches.append((match_launch(slot, canonical(slot).decode(), observed), nonce))
    raw = original(folder, "raw.log")
    result, acknowledgements = reconstruct(folder, raw, launches)
    commands = iter(clocks)
    sampler_argv = verify_install(serial, session, sampler, commands)
    for marker, _ in acknowledgements:
        sample(commands, sampler_argv, marker)
    opened = check_journal(journal, calls(argv, binding, starts, clocks, acknowledgements, raw))
    if processes is not None:
        if processes.folder.is_symlink():
            raise ValueError("expected an original process directory")
        plan = (canonical(slot).decode() + "\n" for slot in slots)
        try:
            device, validated_runs = check_activities(
                session, squares, hz, serial, plan, expected, starts, result.activity_lines,
                processes=processes, clocks=(sampler, clocks), line_numbers=result.activity_numbers(),
                return_device=True, return_runs=True,
            )
        except (OSError, ValueError) as error:
            raise ValueError(f"Activity check: {error}") from error
    if preflight_receipts is not None:
        if processes is None:
            raise ValueError("--preflight-receipts requires --processes")
        check_preflight_receipts(
            folder / "preflight", serial, device, binding, opened, *preflight_receipts,
            expected_sdk=expected_sdk,
        )
    if processes is not None:
        result = replace(
            result,
            validated_runs=validated_runs,
            session=session,
            squares=squares,
            hz=hz,
            device=device,
        )
        result = replace(result, _verification=_seal(result))
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--session", required=True)
    parser.add_argument("--squares", type=int, required=True)
    parser.add_argument("--hz", choices=RATES, default="both")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--sampler", type=Path, required=True)
    parser.add_argument("--frozen-sha256", required=True)
    parser.add_argument("--processes", "--pr", "--p", nargs=2, metavar=("DEVICE_ID", "DIRECTORY"),
                        help="Also require process, Activity, clock and frame evidence for every interval")
    parser.add_argument("--preflight-receipts", action="extend", nargs=2, metavar=("FREEZE_NS", "SHA256"),
                        help="Also match preflight command receipts against an independent pin (requires --processes)")
    parser.add_argument("--expected-sdk", default="35",
                        help="Expected Android API level recorded in preflight/sdk (default: 35)")
    parser.add_argument("folder", type=Path)
    args = parser.parse_args()
    if args.preflight_receipts and len(args.preflight_receipts) > 2:
        parser.error("--preflight-receipts may only be used once")
    try:
        processes = ProcessArchive(args.processes[0], Path(args.processes[1])) if args.processes else None
        result = check_recording(args.session, args.squares, args.hz, args.serial,
                                 args.folder, args.sampler, args.frozen_sha256, processes=processes,
                                 preflight_receipts=args.preflight_receipts,
                                 expected_sdk=args.expected_sdk)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(f"Matched {len(result.spans)} intervals and retained {result.gap_count} gap records.")
    if processes is None:
        print("Activity and performance remain unverified.")
    else:
        print("Verified Activity lifecycles, processes, clocks and scheduled telemetry. "
              "Performance remains unverified.")
    if args.preflight_receipts:
        print("Matched six preflight receipts. Display, thermal and power conditions remain unverified.")


if __name__ == "__main__":
    main()
