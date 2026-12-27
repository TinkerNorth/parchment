#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Match scheduled mosaic launches to adb replies, Activity events and tagged telemetry offline."""

from __future__ import annotations

import argparse
from contextlib import ExitStack
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
import re

from check_mosaic_launches import fields, payload, threadtime_patterns
from check_mosaic_processes import ProcessArchive
from check_mosaic_telemetry import TelemetryRun
from check_mosaic_trial import STOPS
from mosaic_clock import check_window, verify_install
from mosaic_schedule import RATES, check_planned_runs
from mosaic_snapshot import Device
from mosaic_start import ACTIVITY, COMPONENT, PACKAGE, read_start


FIRST_APPLICATION_UID = 10000
LAST_APPLICATION_UID = 19999
THREADTIME, UTC_THREADTIME = threadtime_patterns(
    r"(shell|[1-9]\d*) +([1-9]\d*) +([1-9]\d*) I ([A-Za-z_]+) *: (.+)"
)
CREATE = re.compile(r"\[0,([1-9][0-9]*),([1-9][0-9]*)," + re.escape(COMPONENT) + r",NULL,NULL,NULL,268435456\]")
KILL = re.compile(
    r"\[0,([1-9][0-9]*)," + re.escape(PACKAGE) + r",[0-9]+,stop "
    + re.escape(PACKAGE) + r" due to from pid ([1-9][0-9]*),[0-9]+\]"
)
QUALIFIED_NAME = r"(?:[A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$][A-Za-z0-9_$]*"
CALLBACK = re.compile(rf"\[([1-9][0-9]*),({QUALIFIED_NAME}),perform(Create|Destroy),[0-9]+\]")
CALLBACK_TAGS = ("wm_on_create_called", "wm_on_destroy_called")
PROCESS_EVENTS = {
    "am_proc_start": re.compile(
        rf"\[0,([1-9][0-9]*),([1-9][0-9]*),(?P<package>{QUALIFIED_NAME}),"
        rf"(?:content provider|bound-service),\{{(?P=package)/{QUALIFIED_NAME}\}}\]"
    ),
    "am_proc_bound": re.compile(rf"\[0,([1-9][0-9]*),({QUALIFIED_NAME})\]"),
    "am_proc_died": re.compile(rf"\[0,([1-9][0-9]*),({QUALIFIED_NAME}),[0-9]+,[0-9]+\]"),
    "am_kill": re.compile(rf"\[0,([1-9][0-9]*),({QUALIFIED_NAME}),[0-9]+,[^,\[\]]+,[0-9]+\]"),
}


@dataclass(frozen=True)
class Event:
    number: int
    raw: str
    time: datetime
    uid: str
    pid: int
    tid: int
    tag: str
    message: str

    def require(self, tag, message):
        if self.tag != tag or self.message != message:
            raise ValueError(f"line {self.number}: expected {tag} for the planned launch")

    def system(self, server):
        if self.uid != "1000" or self.pid != server:
            raise ValueError(f"line {self.number}: expected the same system server")


@dataclass(frozen=True)
class ActivityPayload:
    body: tuple[str, ...]
    killed_pid: int | None
    first: Event
    destroy: Event


@dataclass(frozen=True)
class ValidatedRun:
    span_index: int
    session: str
    device: Device
    run_id: str
    hz: int
    process: str
    phase: str
    round: int
    block: int
    period: int
    renderer: str
    telemetry: TelemetryRun
    deadline_misses: int
    frames_in_window: int
    intended_before_start: int

    @property
    def navigation_ns(self) -> int:
        return self.telemetry.navigation_end_ns - self.telemetry.navigation_start_ns

    @property
    def restore_span_ns(self) -> int:
        return self.telemetry.restore_ns - self.telemetry.navigation_start_ns


def frame_window_stats(body: tuple[str, ...], run: TelemetryRun) -> tuple[int, int, int]:
    frames = [frame for frame in map(fields, body[len(STOPS):-1]) if frame["inWindow"]]
    misses = sum(frame["durationNs"] > frame["deadlineNs"] for frame in frames)
    intended_before_start = sum(frame["intendedVsyncNs"] < run.navigation_start_ns for frame in frames)
    return misses, len(frames), intended_before_start


def records(lines, *, utc=False, line_numbers=None):
    numbered = enumerate(lines, 1) if line_numbers is None else zip(line_numbers, lines, strict=True)
    pattern = UTC_THREADTIME if utc else THREADTIME
    previous = None
    for position, (number, line) in enumerate(numbered, 1):
        if position == 2 and line.removesuffix("\n") == "--------- beginning of events":
            continue
        match = pattern.fullmatch(line.removesuffix("\n"))
        if not match:
            zone = " with UTC +0000" if utc else ""
            raise ValueError(f"line {number}: expected an INFO threadtime record{zone}")
        stamp, uid, pid, tid, tag, message = match.groups()
        time = datetime.strptime("2000-" + stamp, "%Y-%m-%d %H:%M:%S.%f")
        if previous is not None and time < previous:
            raise ValueError(f"line {number}: log timestamp moved backward")
        previous = time
        if max(int(pid), int(tid)) >= 2**31 or (uid != "shell" and int(uid) >= 2**31):
            raise ValueError(f"line {number}: invalid Android identifier")
        yield Event(number, line, time, uid, int(pid), int(tid), tag, message)


def take(events):
    event = next(events, None)
    if event is None:
        raise ValueError("unexpected end of Activity log")
    return event


def host_marker(event, name):
    if event.uid != "shell" or event.pid != event.tid:
        raise ValueError(f"line {event.number}: expected a shell marker")
    event.require("ParchmentCheck", name)


def interval(stream, label):
    begin = take(stream)
    host_marker(begin, "begin-" + label)
    rows = []
    for event in stream:
        if event.tag == "ParchmentCheck":
            host_marker(event, "end-" + label)
            return begin, tuple(rows), event
        rows.append(event)
    raise ValueError("missing host end marker")


def creation(rows):
    creations = [row for row in rows if row.tag == "wm_create_activity"]
    if len(creations) != 1:
        raise ValueError("expected one new trial Activity")
    event = creations[0]
    created = CREATE.fullmatch(event.message)
    if not created or max(map(int, created.groups())) >= 2**31:
        raise ValueError(f"line {event.number}: invalid trial Activity creation")
    return event.pid, *created.groups()


def process_start(events, actual, server):
    start = take(events)
    start.system(server)
    component = "{" + PACKAGE + "/" + ACTIVITY + "}"
    start.require("am_proc_start", f"[0,{actual.pid},{actual.uid},{PACKAGE},next-top-activity,{component}]")
    bound = take(events)
    bound.system(server)
    bound.require("am_proc_bound", f"[0,{actual.pid},{PACKAGE}]")


def other_process(event, actual, server):
    event.system(server)
    if PACKAGE in event.message:
        return False
    match = PROCESS_EVENTS[event.tag].fullmatch(event.message)
    if not match:
        raise ValueError(f"line {event.number}: unrecognized process event")
    pid = int(match[1])
    if pid in (actual.pid, server) or pid >= 2**31:
        raise ValueError(f"line {event.number}: conflicting process ID")
    if event.tag == "am_proc_start" and (int(match[2]) == actual.uid or int(match[2]) >= 2**31):
        raise ValueError(f"line {event.number}: conflicting process UID")
    return True


def other_callback(event, actual, token, server):
    match = CALLBACK.fullmatch(event.message)
    if not match or int(match[1]) >= 2**31 or event.tag != f"wm_on_{match[3].lower()}_called":
        raise ValueError(f"line {event.number}: invalid Activity callback")
    if event.pid == server or event.pid != event.tid or event.uid in ("shell", "1000", "2000"):
        raise ValueError(f"line {event.number}: expected the main thread of an application")
    sender = (event.uid, event.pid, match[1], match[2])
    if sender == (str(actual.uid), actual.pid, token, ACTIVITY):
        return False
    same_app = event.uid == str(actual.uid) or event.pid == actual.pid
    if same_app or match[1] == token or match[2].startswith(PACKAGE + "."):
        raise ValueError(f"line {event.number}: mismatched Activity callback")
    return True


def trial_events(events, actual, token, server):
    for event in events:
        if event.tag in PROCESS_EVENTS and other_process(event, actual, server):
            continue
        if event.tag in CALLBACK_TAGS and other_callback(event, actual, token, server):
            continue
        yield event


def app_records(events):
    begin = take(events)
    yield begin.number, begin.raw
    created = take(events)
    if created.tag != "wm_on_create_called":
        raise ValueError(f"line {created.number}: expected the app's create callback")
    for event in events:
        yield event.number, event.raw


def force_stop_victim(rows, event, server):
    killed = KILL.fullmatch(event.message)
    if (not killed or str(server) in killed.groups()
            or killed[1] == killed[2] or max(map(int, killed.groups())) >= 2**31):
        raise ValueError(f"line {event.number}: invalid force-stop event")
    victim = int(killed[1])
    for prior in rows:
        if prior == event:
            break
        if prior.pid == victim or (prior.tag in PROCESS_EVENTS and prior.message.startswith(f"[0,{victim},")):
            raise ValueError(f"line {prior.number}: conflicting identity before force-stop")
    return victim


def activity_payload(rows, forced, actual, server, token, task, *, utc=False):
    target = trial_events(rows, actual, token, server)
    killed_pid = None
    first = take(target)
    first.system(server)
    created = first
    if forced and first.tag == "am_kill":
        killed_pid = force_stop_victim(rows, first, server)
        created = take(target)
        created.system(server)
    if created.tag != "wm_create_activity":
        raise ValueError(f"line {created.number}: expected Activity creation")
    if forced:
        process_start(target, actual, server)
    body = payload(app_records(target), actual, utc=utc)
    finish = take(target)
    finish.system(server)
    finish.require("wm_finish_activity", f"[0,{token},{task},{COMPONENT},app-request]")
    destroy = take(target)
    if destroy.tag != "wm_on_destroy_called" or next(target, None) is not None:
        raise ValueError("expected the app's destroy callback to finish the launch")
    return ActivityPayload(body, killed_pid, first, destroy)


def check_activities(session, squares, hz, serial, plan, expectations, starts, events, *,
                     processes=None, clocks=None, line_numbers=None,
                     return_device=False, return_runs=False):
    if return_runs and (processes is None or clocks is None):
        raise ValueError("return_runs requires both processes and clocks")
    replies = iter(starts)
    utc = clocks is not None
    stream = records(events, utc=utc, line_numbers=line_numbers)
    nonces, tokens = set(), set()
    server = previous = window = current = None
    validated = []
    span_index = 0
    if clocks is not None:
        if processes is None:
            raise ValueError("--clocks requires --processes")
        sampler, lines = clocks
        commands = iter(lines)
        argv = verify_install(serial, session, sampler, commands)

    def read_activity(slot, actual):
        nonlocal server, previous, window, current, span_index
        if not FIRST_APPLICATION_UID <= actual.uid <= LAST_APPLICATION_UID:
            raise ValueError("expected a user-zero application UID")
        reply = next(replies, None)
        if reply is None:
            raise ValueError("missing recorded start")
        nonce, wait_ms = read_start(serial, slot, fields(reply))
        if nonce in nonces:
            raise ValueError("reused host nonce")
        nonces.add(nonce)
        begin, rows, end = interval(stream, f"{actual.run_id}-{nonce}")
        pid, token, task = creation(rows)
        if pid in (begin.pid, actual.pid, end.pid) or (server is not None and pid != server):
            raise ValueError("conflicting system server PID")
        server = pid
        if token in tokens:
            raise ValueError("reused Activity token")
        tokens.add(token)
        activity = activity_payload(rows, slot["forceStop"], actual, server, token, task, utc=utc)
        live_before = activity.killed_pid if slot["forceStop"] else actual.pid
        if begin.pid == live_before or end.pid == actual.pid:
            raise ValueError("shell marker conflicts with the live trial process")
        if processes is not None:
            previous = processes.check(previous, slot, actual, server, activity.killed_pid)
        if clocks is not None:
            window = check_window(window, commands, argv, begin, activity, end, previous, slot["forceStop"])
            window.check_wait(wait_ms)
        device = previous.before.device if previous is not None else None
        current = (span_index, dict(slot), actual, activity.body, device)
        span_index += 1
        return activity.body

    def check_run(run):
        if window is not None:
            window.check(run)
        if return_runs:
            index, slot, actual, body, device = current
            misses, frames_in_window, intended_before_start = frame_window_stats(body, run)
            validated.append(ValidatedRun(
                span_index=index,
                session=session,
                device=device,
                run_id=actual.run_id,
                hz=slot["hz"],
                process=slot["process"],
                phase=slot["phase"],
                round=slot["round"],
                block=slot["block"],
                period=slot["period"],
                renderer=run.renderer,
                telemetry=run,
                deadline_misses=misses,
                frames_in_window=frames_in_window,
                intended_before_start=intended_before_start,
            ))

    check_planned_runs(session, squares, hz, plan, expectations, read_activity, check_run=check_run)
    if clocks is not None and next(commands, None) is not None:
        raise ValueError("unexpected sampler evidence after the last launch")
    if next(replies, None) is not None or next(stream, None) is not None:
        raise ValueError("unexpected evidence after the last launch")
    if processes is not None:
        processes.check_count(len(nonces))
        if return_device and return_runs:
            return previous.before.device, tuple(validated)
        if return_runs:
            return tuple(validated)
        if return_device:
            return previous.before.device


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--session", required=True)
    parser.add_argument("--squares", required=True, type=int)
    parser.add_argument("--hz", choices=RATES, default="both")
    parser.add_argument("--processes", nargs=2, metavar=("DEVICE_ID", "DIRECTORY"),
                        help="Verify ro.serialno and the four process records for every launch")
    parser.add_argument("--clocks", type=Path, nargs=2, metavar=("SAMPLER", "COMMANDS"),
                        help="Require UTC +0000 threadtime records and match independent device clocks")
    for name in ("plan", "expectations", "starts", "events"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    processes = ProcessArchive(args.processes[0], Path(args.processes[1])) if args.processes else None
    try:
        with ExitStack() as stack:
            paths = (args.plan, args.expectations, args.starts, args.events)
            inputs = [stack.enter_context(path.open(encoding="utf-8")) for path in paths]
            clocks = None
            if args.clocks:
                sampler, commands = args.clocks
                clocks = sampler, stack.enter_context(commands.open(encoding="utf-8"))
            check_activities(args.session, args.squares, args.hz, args.serial, *inputs,
                             processes=processes, clocks=clocks)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    extra = ", process identities" if processes is not None else ""
    if args.clocks:
        extra += ", device clocks"
    print(f"Verified recorded commands, Activity lifecycles{extra} and scheduled telemetry.")


if __name__ == "__main__":
    main()
