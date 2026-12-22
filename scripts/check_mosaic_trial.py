#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify the four untimed sparse mosaic runs in one JSON Lines capture."""

import argparse
import json
from pathlib import Path

RENDERERS = ("View", "AndroidView", "groups", "items")
HOME = (4_294_967_296, [0, 0, 96, 96])
DISTANT = (4_295_031_333, [0, -13, 96, 83])
STOPS = (("start", HOME), ("jump", DISTANT), ("return", HOME), ("restore", DISTANT))
COUNTERS = ("idReads", "viewCreates", "viewBinds", "tileApplies", "activeEffects", "measures", "placements", "draws")
FIELDS = {"renderer", "stop", "id", "boundsPx", *COUNTERS}


def unique_fields(pairs):
    row = {}
    for name, value in pairs:
        if name in row:
            raise ValueError(f"duplicate field {name}")
        row[name] = value
    return row


def check_tile(row, expected):
    item_id, bounds = expected
    if type(row["id"]) is not int or row["id"] != item_id:
        raise ValueError(f"expected tile {item_id}")
    if row["boundsPx"] != bounds or any(type(n) is not int for n in row["boundsPx"]):
        raise ValueError(f"expected full tile bounds {bounds}")
    for name in COUNTERS:
        if type(row[name]) is not int or not 0 <= row[name] < 2**31:
            raise ValueError(f"invalid counter {name}")
    if not row["placements"]:
        raise ValueError("no placement at stop")
    if row["stop"] == "start" and not row["draws"]:
        raise ValueError("no initial tile draw")
    if row["renderer"] in ("View", "AndroidView"):
        if not row["viewCreates"] <= row["viewBinds"] <= row["idReads"]:
            raise ValueError("expected viewCreates <= viewBinds <= idReads")
        if row["tileApplies"] or row["activeEffects"]:
            raise ValueError("adapter tiles cannot report Compose effects")
        if row["stop"] == "start" and not (row["viewCreates"] and row["viewBinds"]):
            raise ValueError("expected initial tile creation and binding")
    elif row["viewBinds"] or row["viewCreates"] or not row["activeEffects"]:
        raise ValueError("expected live Compose tiles without adapter work")
    elif row["stop"] == "start" and not row["tileApplies"]:
        raise ValueError("no initial Compose tile applied")


def check_trial(lines, *, only_renderer=None):
    """Accept complete renderer runs in any order, preserving each stop sequence."""
    renderers = RENDERERS if only_renderer is None else (only_renderer,)
    seen = set()
    expected = len(renderers) * len(STOPS)
    count = 0
    renderer = None
    for count, line in enumerate(lines, start=1):
        try:
            row = json.loads(line, object_pairs_hook=unique_fields)
            if not isinstance(row, dict) or row.keys() != FIELDS:
                raise ValueError("expected the exact mosaic observation fields")
            phase = (count - 1) % len(STOPS)
            if phase == 0:
                renderer = row["renderer"]
                if renderer not in RENDERERS or renderer not in renderers or renderer in seen:
                    raise ValueError(f"unexpected renderer {renderer!r}")
                seen.add(renderer)
            stop, tile = STOPS[phase]
            if row["renderer"] != renderer or row["stop"] != stop:
                raise ValueError(f"expected {renderer} {stop}")
            check_tile(row, tile)
        except ValueError as error:
            raise ValueError(f"line {count}: {error}") from error
    if count != expected:
        raise ValueError(f"expected {expected} observations, got {count}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path)
    args = parser.parse_args()
    try:
        with args.capture.open(encoding="utf-8") as lines:
            check_trial(lines)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print("Verified 16 mosaic observations across four renderers.")


if __name__ == "__main__":
    main()
