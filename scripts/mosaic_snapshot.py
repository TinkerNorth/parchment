# SPDX-License-Identifier: Apache-2.0
"""Read the API 35 device and process observations around one mosaic launch."""

from __future__ import annotations

from dataclasses import dataclass
import re

from mosaic_start import PACKAGE


BOOT_ID = r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"
POSITIVE = r"[1-9][0-9]{0,9}"
SECONDS = r"(?:0|[1-9][0-9]*)\.[0-9]{2}"
RECORD = re.compile(
    rf"([A-Za-z0-9][A-Za-z0-9_.-]*)\n({BOOT_ID})\n(0|{POSITIVE})\n"
    rf"package:{re.escape(PACKAGE)} uid:(1[0-9]{{4}})\n"
    rf"(absent|{POSITIVE})\n({POSITIVE})\n"
    rf"({SECONDS}) {SECONDS}\n([1-9][0-9]{{0,18}})\n({SECONDS}) {SECONDS}\n"
)


@dataclass(frozen=True)
class Device:
    serial: str
    boot_id: str
    boot_count: int
    uid: int
    server: int


@dataclass(frozen=True)
class Snapshot:
    device: Device
    pid: int | None
    first_cs: int
    epoch_ns: int
    last_cs: int


def snapshot(raw) -> Snapshot:
    match = RECORD.fullmatch(raw) if isinstance(raw, str) else None
    if not match:
        raise ValueError("expected a nine-line device snapshot for the user-zero trial package")
    serial, boot, count, uid, app, server, first, epoch, last = match.groups()
    device = Device(serial, boot, int(count), int(uid), int(server))
    pid = None if app == "absent" else int(app)
    if max(device.boot_count, device.server, pid or 0) >= 2**31 or pid == device.server:
        raise ValueError("invalid boot count or conflicting process IDs")
    # Each /proc/uptime line gives elapsed seconds followed by aggregate CPU idle time.
    first_cs = int(first.replace(".", ""))
    last_cs = int(last.replace(".", ""))
    epoch_ns = int(epoch)
    if first_cs > last_cs or epoch_ns >= 2**63:
        raise ValueError("invalid clock samples in device snapshot")
    return Snapshot(device, pid, first_cs, epoch_ns, last_cs)
