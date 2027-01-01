#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Check per-arm independent input and application-drawn displacement without display timing."""
import argparse
import json
from pathlib import Path


def app_motion(row):
    actions = row["phase"]["action"]
    draws = row["phase"]["draw"]
    start, end = row["start_px"], row["end_px"]
    if row["workload"] != "systemDrag" or not actions or row["up_ns"] <= row["hold_start_ns"]:
        raise ValueError("missing independent gesture")
    if any(a[0] != i or a[2] != -1 or a[4] < a[1] for i, a in enumerate(actions)):
        raise ValueError("changing event records")
    offsets = [start] + [d[1] for d in draws] + [end]
    if end <= start or row["travel_px"] != end - start or offsets != sorted(offsets):
        raise ValueError("nonmonotone drawn travel")
    seen = {(d[2], d[1]) for d in draws}
    if (len(actions) - 1, end) not in seen:
        raise ValueError("missing exact final draw after the last changing MOVE")
    result = {"delivered_changing_moves": len(actions), "end_px": end}
    if row.get("input_measurement") == "coalesced_endpoint":
        if row["requested_changing_moves"] != 17 or row["delivered_changing_moves"] != len(actions):
            raise ValueError("changing event counts")
        return result
    if len(actions) != 17:
        raise ValueError("sparse input did not deliver 17 changing MOVEs")
    targets = [a[3] for a in actions[1:]] + [end]
    if actions[0][3] != start or targets[0] <= start or any(b - a != 6 for a, b in zip(targets, targets[1:], strict=False)):
        raise ValueError("sparse post-slop displacement")
    if not set(enumerate(targets)) <= seen:
        raise ValueError("missing exact individually drawn targets")
    result.update(slop_crossing_px=targets[0] - start, post_slop_travel_px=end - targets[0])
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    args = parser.parse_args()
    with args.input.open() as stream:
        for row in map(json.loads, stream):
            result = {k: row[k] for k in ("iteration", "attempt", "build", "engine")}
            try:
                result.update(app_motion(row), app_geometry_matched=True)
            except (KeyError, IndexError, ValueError) as error:
                result.update(app_geometry_matched=False, failure=str(error))
            print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
