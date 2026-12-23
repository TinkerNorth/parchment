#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Match four tagged mosaic launches to their expected identities before checking payloads."""

import argparse
from dataclasses import dataclass
from datetime import datetime
import json
from pathlib import Path
import re

from check_mosaic_telemetry import FRAME_CAPACITY, check_telemetry, integer
from check_mosaic_trial import RENDERERS, STOPS, check_trial, unique_fields


IDENTITY = frozenset({"runId", "renderer", "mode", "pid", "processStartElapsedMs"})
RUN_ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9_-]{0,63}")


def threadtime_patterns(columns):
    stamp = r"(\d\d-\d\d \d\d:\d\d:\d\d\.\d{3})"
    legacy = re.compile(stamp + " +" + columns, re.ASCII)
    utc = re.compile(stamp + r" \+0000 +" + columns, re.ASCII)
    return legacy, utc


THREADTIME, UTC_THREADTIME = threadtime_patterns(
    r"([1-9]\d*) +([1-9]\d*) +([1-9]\d*) +([A-Z]) +([A-Za-z]+): (.+)"
)


def fields(message):
    row = json.loads(message, object_pairs_hook=unique_fields)
    if not isinstance(row, dict):
        raise ValueError("expected a JSON object")
    return row


@dataclass(frozen=True)
class Launch:
    run_id: str
    renderer: str
    mode: str
    pid: int
    process_start_ms: int
    uid: int


def launch(row):
    if row.keys() != IDENTITY | {"uid"}:
        raise ValueError("expected launch identity and numeric UID")
    if not isinstance(row["runId"], str) or not RUN_ID.fullmatch(row["runId"]):
        raise ValueError("invalid runId")
    if row["mode"] not in ("pixels", "work", "telemetry") or row["renderer"] not in RENDERERS:
        raise ValueError("unexpected launch mode or renderer")
    pid = integer(row, "pid", 1)
    uid = integer(row, "uid", 1)
    if max(pid, uid) >= 2**31:
        raise ValueError("invalid Android process ID or UID")
    return Launch(row["runId"], row["renderer"], row["mode"], pid, integer(row, "processStartElapsedMs"), uid)


def planned_launches(lines):
    slots = []
    for number, line in enumerate(lines, 1):
        if number > len(RENDERERS):
            raise ValueError("extra launch expectation")
        try:
            slots.append(launch(fields(line)))
        except ValueError as error:
            raise ValueError(f"expectation {number}: {error}") from error
    if {slot.renderer for slot in slots} != set(RENDERERS):
        raise ValueError("expected exactly one launch per renderer")
    if len({slot.run_id for slot in slots}) != len(RENDERERS):
        raise ValueError("duplicate runId")
    if len({(slot.mode, slot.uid) for slot in slots}) != 1:
        raise ValueError("all four launches must share one mode and UID")
    return tuple(slots)


def record(lines, slot, *, utc=False):
    line = next(lines, None)
    if line is None:
        raise ValueError("unexpected end of capture")
    number, text = line
    pattern = UTC_THREADTIME if utc else THREADTIME
    match = pattern.fullmatch(text.removesuffix("\n").removesuffix("\r"))
    if not match:
        raise ValueError(f"line {number}: expected a threadtime record with a numeric UID")
    stamp, uid, pid, tid, level, tag, message = match.groups()
    if tag == "MosaicTrialError" or level != "I":
        raise ValueError(f"line {number}: unexpected {level}/{tag}")
    datetime.strptime("2000-" + stamp, "%Y-%m-%d %H:%M:%S.%f")
    if (int(uid), int(pid), int(tid)) != (slot.uid, slot.pid, slot.pid):
        raise ValueError(f"line {number}: unexpected UID, PID or main thread")
    return tag, message


def bracket(tag, message, slot, event):
    if tag != "MosaicRun":
        raise ValueError(f"expected MosaicRun {event}")
    row = fields(message)
    if row.keys() != IDENTITY | {"event"} or row["event"] != event:
        raise ValueError(f"invalid MosaicRun {event} fields")
    identity = {name: row[name] for name in IDENTITY}
    if launch(identity | {"uid": slot.uid}) != slot:
        raise ValueError(f"MosaicRun {event} differs from the expected launch")


def payload(lines, slot, *, utc=False):
    def read():
        return record(lines, slot, utc=utc)

    bracket(*read(), slot, "begin")
    if slot.mode == "pixels":
        if read() != ("MosaicPixels", f"Verified {slot.renderer} at four stops"):
            raise ValueError("expected one pixel confirmation for the planned renderer")
        bracket(*read(), slot, "end")
        return ()

    rows = []
    while True:
        tag, message = read()
        if tag == "MosaicRun":
            bracket(tag, message, slot, "end")
            break
        expected = "MosaicTrial" if len(rows) < len(STOPS) else "MosaicTelemetry"
        if tag != expected or fields(message).get("renderer") != slot.renderer:
            raise ValueError(f"expected {expected} for {slot.renderer}")
        rows.append(message)
        if len(rows) > len(STOPS) + FRAME_CAPACITY + 1:
            raise ValueError("too many payload records")
    if slot.mode == "work" and len(rows) != len(STOPS):
        raise ValueError("expected exactly four work observations")
    if slot.mode == "telemetry" and len(rows) <= len(STOPS):
        raise ValueError("missing telemetry")
    return tuple(rows)


def check_launches(expectations, capture):
    slots = planned_launches(expectations)
    lines = enumerate(capture, 1)
    rows = []
    for slot in slots:
        try:
            rows.extend(payload(lines, slot))
        except ValueError as error:
            raise ValueError(f"{slot.run_id}: {error}") from error
    if next(lines, None) is not None:
        raise ValueError("unexpected records after the last launch")
    if slots[0].mode == "work":
        check_trial(rows)
    elif slots[0].mode == "telemetry":
        check_telemetry(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("expectations", type=Path)
    parser.add_argument("capture", type=Path)
    args = parser.parse_args()
    try:
        with args.expectations.open(encoding="utf-8") as plan, args.capture.open(encoding="utf-8") as capture:
            check_launches(plan, capture)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print("Verified four tagged mosaic launches and their payloads.")


if __name__ == "__main__":
    main()
