# SPDX-License-Identifier: Apache-2.0
"""Check one bounded experimental settled-navigation trial offline."""

import argparse
from pathlib import Path

from check_mosaic_launches import IDENTITY, fields, launch, record
from check_mosaic_telemetry import FRAME_CAPACITY, check_telemetry, integer
from check_mosaic_trial import STOPS, check_trial


QUIET_NS = 50_000_000
WATCHDOG_NS = 10_000_000_000
NS_PER_MS = 1_000_000
CONTEXT = {"runId", "renderer", "pid"}
READY = CONTEXT | {
    "committedNs", "firstCallbackNs", "firstStableNs", "lastStableNs", "quietNs", "readyMs", "readyNs",
}
RELEASE = CONTEXT | {"deviceId", "downMs", "upMs", "downReceiptNs", "releasedNs"}
START = CONTEXT | {"startNs"}


def check_times(ready, release, start):
    commit = integer(ready, "committedNs", 1)
    callback = integer(ready, "firstCallbackNs", 1)
    first = integer(ready, "firstStableNs", 1)
    last = integer(ready, "lastStableNs", 1)
    ready_ns = integer(ready, "readyNs", 1)
    down_ns = integer(release, "downReceiptNs", 1)
    up_ns = integer(release, "releasedNs", 1)
    start_ns = integer(start, "startNs", 1)
    if not commit < first < last < ready_ns < down_ns < up_ns < start_ns:
        raise ValueError("unordered readiness, release or start")
    if start_ns - commit >= WATCHDOG_NS:
        raise ValueError("motion cannot start after the trial watchdog")
    if callback > commit and callback != first:
        raise ValueError("inconsistent first callback")
    if integer(ready, "quietNs") != QUIET_NS or last - first < QUIET_NS:
        raise ValueError("missing quiet interval")
    ready_ms = integer(ready, "readyMs", 1)
    down_ms = integer(release, "downMs", 1)
    up_ms = integer(release, "upMs", 1)
    if not last // NS_PER_MS <= ready_ms <= ready_ns // NS_PER_MS:
        raise ValueError("impossible ready uptime")
    if not ready_ns // NS_PER_MS < down_ms <= up_ms:
        raise ValueError("key does not follow both readiness samples")
    if down_ms > down_ns // NS_PER_MS or up_ms > up_ns // NS_PER_MS:
        raise ValueError("stale or impossible key uptime")
    if integer(release, "deviceId", -(2**31)) >= 2**31:
        raise ValueError("invalid device ID")
    return start_ns


def check_boundary(lines, slot):
    def marker(tag, names):
        actual, text = record(lines, slot)
        if actual != tag:
            raise ValueError(f"expected {tag}")
        row = fields(text)
        if row.keys() != names:
            raise ValueError(f"unexpected fields for {tag}")
        if (row["runId"], row["renderer"], integer(row, "pid", 1)) != (slot.run_id, slot.renderer, slot.pid):
            raise ValueError(f"wrong identity for {tag}")
        return row

    bracket(lines, slot, "begin")
    ready = marker("MosaicReady", READY)
    release = marker("MosaicRelease", RELEASE)
    start = marker("MosaicStart", START)
    return check_times(ready, release, start)


def bracket(lines, slot, event):
    tag, text = record(lines, slot)
    row = fields(text)
    if tag != "MosaicRun" or row.keys() != IDENTITY | {"event", "navigation"}:
        raise ValueError(f"expected settled {event}")
    if row.pop("navigation") != "settled" or row.pop("event") != event or launch(row | {"uid": slot.uid}) != slot:
        raise ValueError(f"wrong settled {event}")


def check_motion(rows, slot, start):
    check_telemetry(rows, only_renderer=slot.renderer)
    if fields(rows[-1])["markersNs"]["start"] != start:
        raise ValueError("motion start differs from the recorded callback")
    setup = False
    for text in rows[len(STOPS):-1]:
        frame = fields(text)
        if frame["vsyncNs"] < start:
            setup = True
            if frame["intendedVsyncNs"] + frame["durationNs"] > start:
                raise ValueError("setup overran motion")
        elif frame["intendedVsyncNs"] < start:
            raise ValueError("motion overlaps startup")
    if not setup:
        raise ValueError("missing setup report")


def check_settled(expected, capture):
    if expected.get("navigation") != "settled" or "quietNs" not in expected or integer(expected, "quietNs") != QUIET_NS:
        raise ValueError("expected a settled launch with a 50 ms quiet interval")
    slot = launch({k: v for k, v in expected.items() if k not in ("navigation", "quietNs")})
    lines = enumerate(capture, 1)
    start = check_boundary(lines, slot)
    if slot.mode == "pixels":
        if record(lines, slot) != ("MosaicPixels", f"Verified {slot.renderer} at four stops"):
            raise ValueError("expected pixel confirmation")
    else:
        rows = []
        while len(rows) < len(STOPS):
            tag, text = record(lines, slot)
            if tag != "MosaicTrial":
                raise ValueError("expected work observation")
            rows.append(text)
        if slot.mode == "work":
            check_trial(rows, only_renderer=slot.renderer)
        else:
            for _ in range(FRAME_CAPACITY + 1):
                tag, text = record(lines, slot)
                if tag != "MosaicTelemetry":
                    raise ValueError("expected frame or summary")
                rows.append(text)
                if "markersNs" in fields(text):
                    break
            check_motion(rows, slot, start)
        if fields(rows[0])["measures"] == 0:
            raise ValueError("no initial tile measurement")
    bracket(lines, slot, "end")
    if next(lines, None) is not None:
        raise ValueError("extra records")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("expectation", type=Path)
    parser.add_argument("capture", type=Path)
    args = parser.parse_args()
    try:
        expected = fields(args.expectation.read_text(encoding="utf-8"))
        with args.capture.open(encoding="utf-8") as lines:
            check_settled(expected, lines)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print("One settled trial matched the expected format.")


if __name__ == "__main__":
    main()
