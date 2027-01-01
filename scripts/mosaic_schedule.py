#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Plan a balanced mosaic trial or check the planned launches against a capture."""

import argparse
from contextlib import ExitStack
import hashlib
import json
from pathlib import Path

from check_mosaic_launches import RUN_ID, fields, launch, payload
from check_mosaic_telemetry import telemetry_runs
from check_mosaic_trial import RENDERERS


WILLIAMS = ((0, 1, 3, 2), (1, 2, 0, 3), (2, 3, 1, 0), (3, 0, 2, 1))
RATES = ("60", "120", "both")


def order(values, seed):
    def rank(value):
        return hashlib.sha256(f"{seed}|{value}".encode()).digest()

    return sorted(values, key=rank)


def schedule(session, squares, hz):
    if type(squares) is not int or squares < 1:
        raise ValueError("expected a positive number of complete squares")
    if hz not in RATES:
        raise ValueError("expected 60, 120 or both")
    if not isinstance(session, str) or not RUN_ID.fullmatch(session):
        raise ValueError("expected a session label like d01-pilot")
    rates = (60, 120) if hz == "both" else (int(hz),)
    positions = squares * len(rates) * len(WILLIAMS) * len(RENDERERS)
    if not RUN_ID.fullmatch(f"{session}-{3 * positions:05d}"):
        raise ValueError("schedule IDs must fit the 64-character Android launch marker")
    strata = order([(rate, kind) for rate in rates for kind in ("cold", "warm")], session)
    return slots(session, squares, strata)


def periods(session, squares, strata):
    rotation = WILLIAMS if len(strata) == 4 else ((0, 1), (1, 0))
    for index in range(squares):
        for position in rotation[index % len(rotation)]:
            rate, process = strata[position]
            labels = order(RENDERERS, f"{session}|{index}|{rate}|{process}")
            for block, row in enumerate(WILLIAMS, 1):
                for period, arm in enumerate(row, 1):
                    yield {
                        "round": index + 1, "hz": rate, "process": process,
                        "block": block, "period": period, "renderer": labels[arm],
                    }


def slots(session, squares, strata):
    number = 0
    for period in periods(session, squares, strata):
        warm = period["process"] == "warm"
        for phase in (("primer", "measure") if warm else ("measure",)):
            number += 1
            yield period | {
                "id": f"{session}-{number:05d}", "phase": phase, "forceStop": not warm or phase == "primer",
            }


def match_launch(slot, frozen, observation):
    if frozen.removesuffix("\n") != json.dumps(slot, sort_keys=True):
        raise ValueError("frozen plan differs from this session")
    actual = launch(fields(observation))
    if (actual.run_id, actual.renderer, actual.mode) != (slot["id"], slot["renderer"], "telemetry"):
        raise ValueError("expected the scheduled renderer, launch ID and telemetry mode")
    return actual


def check_schedule(session, squares, hz, plan, expectations, capture):
    lines = enumerate(capture, 1)

    def read_payload(_slot, actual):
        return payload(lines, actual)

    check_planned_runs(session, squares, hz, plan, expectations, read_payload)
    if next(lines, None) is not None:
        raise ValueError("unexpected records after the final planned launch")


def check_planned_runs(session, squares, hz, plan, expectations, read_payload, *, check_run=None):
    expected = schedule(session, squares, hz)
    processes = set()
    previous = previous_end = None
    for slot, frozen, observed in zip(expected, plan, expectations, strict=True):
        try:
            actual = match_launch(slot, frozen, observed)
            if previous is not None and actual.uid != previous.uid:
                raise ValueError("app UID changed during the session")
            process = (actual.pid, actual.process_start_ms)
            if slot["forceStop"]:
                if process in processes:
                    raise ValueError("expected a fresh process")
                processes.add(process)
            elif previous is None or process != (previous.pid, previous.process_start_ms):
                raise ValueError("expected the preceding primer's process")

            (run,) = telemetry_runs(read_payload(slot, actual), only_renderer=slot["renderer"])
            if previous is not None and run.first_ns <= previous_end:
                raise ValueError(
                    f"expected first timestamp {run.first_ns} ns after "
                    f"{previous.run_id} ended at {previous_end} ns"
                )
            if check_run is not None:
                check_run(run)
            previous, previous_end = actual, run.last_ns
        except ValueError as error:
            raise ValueError(f"{slot['id']}: {error}") from error


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--session", required=True)
    parser.add_argument("--squares", type=int, required=True, help="Complete squares per stratum")
    parser.add_argument("--hz", choices=RATES, default="both")
    parser.add_argument("plan", type=Path)
    parser.add_argument("--check", nargs=2, type=Path, metavar=("EXPECTATIONS", "CAPTURE"))
    args = parser.parse_args(argv)
    try:
        if args.check:
            with ExitStack() as stack:
                sources = [stack.enter_context(path.open(encoding="utf-8")) for path in (args.plan, *args.check)]
                check_schedule(args.session, args.squares, args.hz, *sources)
            print("Verified the frozen plan, measured launches and excluded primers.")
        else:
            planned = schedule(args.session, args.squares, args.hz)
            with args.plan.open("x", encoding="utf-8", newline="\n") as output:
                for slot in planned:
                    print(json.dumps(slot, sort_keys=True), file=output)
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
