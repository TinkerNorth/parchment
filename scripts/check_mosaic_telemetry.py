#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Check one four-renderer mosaic telemetry capture offline.

Save raw JSON objects from MosaicTrial and MosaicTelemetry in emission order,
one per line. Keep each renderer's four work observations, frame records and
final summary together. The four runs can appear in any order.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import json
from pathlib import Path

from check_mosaic_trial import FIELDS, RENDERERS, STOPS, check_trial, unique_fields

FRAME_CAPACITY = 2048
MARKERS = tuple(stop for stop, _ in STOPS) + ("end",)
FRAME = {
    "renderer", "sequence", "intendedVsyncNs", "vsyncNs", "durationNs", "deadlineNs", "droppedReports", "inWindow",
}
SUMMARY = {
    "renderer", "markersNs", "retainedReports", "framesInWindow", "invalidReports", "droppedReports",
    "overflowReports", "frameDataComplete", "artBytesBefore", "artBytesAfter", "artBytesDelta", "pssAfterDrainKiB",
}


@dataclass(frozen=True)
class TelemetryRun:
    renderer: str
    first_ns: int
    last_ns: int
    navigation_start_ns: int
    jump_ns: int
    return_ns: int
    restore_ns: int
    navigation_end_ns: int
    art_bytes_delta: int | None
    pss_after_drain_kib: int | None


def integer(row, name, minimum=0):
    value = row[name]
    if type(value) is not int or not minimum <= value < 2**63:
        raise ValueError(f"invalid {name}")
    return value


def check_memory(summary):
    for name in ("artBytesBefore", "artBytesAfter", "artBytesDelta", "pssAfterDrainKiB"):
        if summary[name] is not None:
            integer(summary, name, minimum=1 if name == "pssAfterDrainKiB" else 0)
    before, after = summary["artBytesBefore"], summary["artBytesAfter"]
    expected = after - before if before is not None and after is not None and after >= before else None
    if summary["artBytesDelta"] != expected:
        raise ValueError("inconsistent artBytesDelta")


def check_frames(frames, summary):
    markers = summary["markersNs"]
    if not isinstance(markers, dict) or markers.keys() != set(MARKERS):
        raise ValueError("unexpected marker fields")
    times = [integer(markers, marker, 1) for marker in MARKERS]
    if any(left >= right for left, right in zip(times, times[1:], strict=False)):
        raise ValueError("markers must increase")
    if integer(summary, "retainedReports") != len(frames):
        raise ValueError("retainedReports does not match the captured frames")
    for name in ("invalidReports", "droppedReports", "overflowReports"):
        if integer(summary, name):
            raise ValueError(f"nonzero {name}")

    previous = 0
    included = []
    for index, frame in enumerate(frames):
        if integer(frame, "sequence") != index or integer(frame, "droppedReports"):
            raise ValueError(f"missing or dropped report at frame {index}")
        vsync = integer(frame, "vsyncNs", 1)
        if vsync <= previous or vsync < integer(frame, "intendedVsyncNs", 1):
            raise ValueError(f"invalid vsync at frame {index}")
        previous = vsync
        integer(frame, "durationNs", 1)
        integer(frame, "deadlineNs", 1)
        in_window = times[0] <= vsync < times[-1]
        if frame["inWindow"] is not in_window:
            raise ValueError(f"incorrect inWindow at frame {index}")
        if in_window:
            included.append(vsync)
    if integer(summary, "framesInWindow") != len(included):
        raise ValueError("framesInWindow does not match adjusted vsync timestamps")
    # The optional traversal after restore cannot cover the move to restore.
    for index, (stop, _) in enumerate(STOPS[1:]):
        if not any(times[index] <= vsync < times[index + 1] for vsync in included):
            raise ValueError(f"missing coverage for the move to {stop}")
    if summary["frameDataComplete"] is not True:
        raise ValueError("incomplete frame data")
    return min(times[0], frames[0]["vsyncNs"]), max(times[-1], previous)


def telemetry_runs(lines, *, only_renderer=None):
    observations = []
    limit = len(STOPS) if only_renderer is not None else len(RENDERERS) * len(STOPS)
    run = []
    runs = []
    for number, line in enumerate(lines, 1):
        try:
            row = json.loads(line, object_pairs_hook=unique_fields)
            if not isinstance(row, dict) or row.get("renderer") not in RENDERERS:
                raise ValueError("expected an object with a known renderer")
            if run and row["renderer"] != run[0]["renderer"]:
                raise ValueError("renderer changed before the summary")
            if len(run) < len(STOPS):
                if row.keys() != FIELDS or len(observations) >= limit:
                    raise ValueError("unexpected work observation")
                observations.append(line)
            elif row.keys() == SUMMARY:
                first, last = check_frames(run[len(STOPS):], row)
                check_memory(row)
                markers = row["markersNs"]
                runs.append(TelemetryRun(
                    renderer=row["renderer"],
                    first_ns=first,
                    last_ns=last,
                    navigation_start_ns=markers["start"],
                    jump_ns=markers["jump"],
                    return_ns=markers["return"],
                    restore_ns=markers["restore"],
                    navigation_end_ns=markers["end"],
                    art_bytes_delta=row["artBytesDelta"],
                    pss_after_drain_kib=row["pssAfterDrainKiB"],
                ))
                run.clear()
                continue
            elif row.keys() != FRAME or len(run) >= len(STOPS) + FRAME_CAPACITY:
                raise ValueError("expected a frame within capacity or a final summary")
            run.append(row)
        except ValueError as error:
            raise ValueError(f"telemetry line {number}: {error}") from error
    if run:
        raise ValueError("missing final summary")
    try:
        check_trial(observations, only_renderer=only_renderer)
    except ValueError as error:
        raise ValueError(f"work observations only, {error}") from error
    return tuple(runs)


def check_telemetry(lines, *, only_renderer=None):
    """Require complete frame coverage and count available process memory readings."""
    runs = telemetry_runs(lines, only_renderer=only_renderer)
    return (
        sum(run.art_bytes_delta is not None for run in runs),
        sum(run.pss_after_drain_kib is not None for run in runs),
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path)
    args = parser.parse_args()
    try:
        with args.capture.open(encoding="utf-8") as lines:
            deltas, pss = check_telemetry(lines)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(f"Verified four mosaic runs. Available ART deltas {deltas}/4, PSS samples {pss}/4.")


if __name__ == "__main__":
    main()
