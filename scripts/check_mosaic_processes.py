# SPDX-License-Identifier: Apache-2.0
"""Compare independent API 35 process observations across scheduled mosaic launches."""

from dataclasses import dataclass
from pathlib import Path

from mosaic_process import ProcessIdentity, process_identity
from mosaic_snapshot import Snapshot, snapshot


SUFFIXES = (".before", ".after", ".identity", ".stat")


@dataclass(frozen=True)
class ProcessState:
    before: Snapshot
    after: Snapshot
    identity: ProcessIdentity
    start_ms: int


def check_order(first, second):
    if first.device != second.device:
        raise ValueError("device, boot, trial UID or system server changed")
    if first.last_cs > second.first_cs or first.epoch_ns >= second.epoch_ns:
        raise ValueError("device snapshots out of order")


def check_process(previous, slot, actual, server, killed_pid, device_id, before, after, dump, stat) -> ProcessState:
    pre, post = snapshot(before), snapshot(after)
    check_order(pre, post)
    if (pre.device.serial, pre.device.uid, pre.device.server) != (device_id, actual.uid, server):
        raise ValueError("expected the selected device, app UID and system server")
    if post.pid != actual.pid:
        raise ValueError("launch PID differs from the observed process")
    if previous is not None:
        check_order(previous.after, pre)
        if previous.after.pid != pre.pid:
            raise ValueError("trial process changed between launches")

    identity = process_identity(dump, stat, actual.uid, actual.pid)
    start = actual.process_start_ms
    if slot["forceStop"]:
        if killed_pid != pre.pid:
            raise ValueError("force-stop victim differs from the observed process")
        if not 10 * pre.last_cs <= start < 10 * (post.first_cs + 1):
            raise ValueError("reported start outside elapsed time bracket")
        if previous is not None and (identity.sequence <= previous.identity.sequence
                                     or identity.ticks <= previous.identity.ticks
                                     or start <= previous.start_ms):
            raise ValueError("expected a later process sequence, kernel birth and reported start")
    elif (previous is None or killed_pid is not None or pre.pid != actual.pid
          or identity != previous.identity or start != previous.start_ms or start >= 10 * pre.last_cs):
        raise ValueError("expected the same live process as the primer")
    return ProcessState(pre, post, identity, start)


@dataclass(frozen=True)
class ProcessArchive:
    device_id: str
    folder: Path

    def read(self, run_id, suffix):
        path = self.folder / (run_id + suffix)
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"expected an original process record for {path.name}")
        return path.read_bytes().decode("utf-8")

    def check(self, previous, slot, actual, server, killed_pid):
        inputs = (self.read(slot["id"], suffix) for suffix in SUFFIXES)
        return check_process(previous, slot, actual, server, killed_pid, self.device_id, *inputs)

    def check_count(self, launches):
        count = sum(path.name.endswith(SUFFIXES) for path in self.folder.iterdir())
        if count != launches * len(SUFFIXES):
            raise ValueError("unexpected process records outside the plan")
