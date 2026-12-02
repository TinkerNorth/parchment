#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Check paired styled-jump geometry, final rendered tiles and application work without timing."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import re

from scroll_benchmark import check_motion


DESTINATIONS = [900 * 64, 60 * 64] * 8
COUNTERS = {"binds": 2, "measures": 3, "layouts": 4, "creates": 7}


def check_arm(row, capacity):
    if (row["workload"] != "jump" or row["scene"] != "carousel" or not row["styled"]
            or check_motion(row) or row["visible_accessible_cards"] != 3):
        raise ValueError("jump geometry or accessibility")
    if (row["configured_cache"] != capacity or row["prefetch_enabled"] is not False
            or "layout_cache_capacity" in row):
        raise ValueError("view cache or prefetch configuration")
    if not re.fullmatch(r"[0-9a-f]{64}", row["visible_card_pixels_sha256"]):
        raise ValueError("missing rendered-pixel digest")
    expected = list(enumerate(DESTINATIONS))
    ordinals = row["phase"]["ordinal"]
    draws = {(ordinal, offset) for _, offset, ordinal in row["phase"]["draw"]}
    if [(o[0], o[1]) for o in ordinals] != expected or not set(expected) <= draws:
        raise ValueError("missing exact application draw for a requested destination")
    for name, col in COUNTERS.items():
        if any(o[col] < 0 for o in ordinals) or sum(o[col] for o in ordinals) != row[name]:
            raise ValueError("inconsistent application counter " + name)
    return {group: {name: sum(o[col] for o in subset) for name, col in COUNTERS.items()}
            for group, subset in (("first_visits", ordinals[:2]), ("revisits", ordinals[2:]))}


def report(rows, capacity):
    groups = defaultdict(list)
    for row in rows:
        groups[row["iteration"], row["attempt"]].append(row)
    result = []
    for (iteration, attempt), pair in sorted(groups.items()):
        record = {"iteration": iteration, "attempt": attempt, "app_work_matched": False}
        try:
            if len(pair) != 2 or {r["engine"] for r in pair} != {"parchment", "recycler"}:
                raise ValueError("incomplete engine pair")
            fields = ("apk_sha256", "fingerprint", "start_px", "end_px", "travel_px", "visible_card_pixels_sha256")
            if any(pair[0][key] != pair[1][key] for key in fields):
                raise ValueError("application pair differs in build, device, travel or final pixels")
            arms = {r["engine"]: check_arm(r, capacity) for r in pair}
            record.update(arms, app_work_matched=True)
        except (KeyError, IndexError, ValueError) as error:
            record["failure"] = str(error)
        result.append(record)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, help="public view-budget JSONL for one APK and capacity")
    parser.add_argument("--cache", type=int, required=True)
    args = parser.parse_args()
    with args.input.open() as stream:
        for pair in report(map(json.loads, stream), args.cache):
            print(json.dumps(pair, sort_keys=True))


if __name__ == "__main__":
    main()
