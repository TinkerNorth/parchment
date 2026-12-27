# SPDX-License-Identifier: Apache-2.0
"""Join an API 35 trial process dump to its kernel birth tick."""

from dataclasses import dataclass
import re

from mosaic_start import PACKAGE


APP = re.compile(
    r"  \*APP\* UID (?P<uid>[0-9]+) (?P<record>ProcessRecord\{(?P<handle>[0-9a-f]{1,8}) (?P<name>.+)\})"
)


@dataclass(frozen=True)
class ProcessIdentity:
    handle: str
    sequence: int
    ticks: int


def one(lines, prefix):
    matches = [line for line in lines if line.lstrip().startswith(prefix)]
    if len(matches) != 1:
        raise ValueError(f"expected one {prefix} entry in the process dump")
    return matches[0]


def section(lines, heading):
    rows = []
    for line in lines[lines.index(heading) + 1:]:
        if line and not line.startswith("    "):
            break
        rows.append(line)
    return rows


def positive(text, bits):
    if not re.fullmatch(r"[1-9][0-9]*", text) or int(text) >= 2**bits:
        raise ValueError("invalid process sequence or birth tick")
    return int(text)


def birth_ticks(stat, pid):
    # The comm field may contain spaces and parentheses. Fields 4–52 follow the state.
    match = re.fullmatch(rf"{pid} \([^\r\n]+\) [RSD] (.+)\n?", stat)
    if not match:
        raise ValueError("expected one stat record for the trial PID")
    fields = match[1].split(" ")
    if len(fields) != 49 or not all(re.fullmatch(r"-?[0-9]+", field) for field in fields):
        raise ValueError("expected all 52 stat fields")
    return positive(fields[22 - 4], 64)


def process_identity(dump, stat, uid, pid) -> ProcessIdentity:
    if not isinstance(dump, str) or not isinstance(stat, str):
        raise ValueError("expected a raw process dump and stat record")
    lines = dump.splitlines()
    header = one(lines, "*APP*")
    mapping = one(lines, "PID mappings:")
    if lines.index(header) != lines.index("  All known processes:") + 1 or mapping != "  PID mappings:":
        raise ValueError("expected the trial process and PID mapping sections")
    name = f"{pid}:{PACKAGE}/u0a{uid - 10000}"
    match = APP.fullmatch(header)
    if not match or match["uid"] != str(uid) or match["name"] != name:
        raise ValueError("expected the trial ProcessRecord for the planned user, UID and PID")
    app = section(lines, header)
    if not re.fullmatch(rf"    user #0 uid={uid} gids=\{{[0-9, ]+\}}", one(app, "user #")):
        raise ValueError("unexpected user or UID in trial ProcessRecord")
    if one(app, "packageList=").rstrip() != f"    packageList={{{PACKAGE}}}" or one(app, "pid=").rstrip() != f"    pid={pid}":
        raise ValueError("unexpected package or PID in trial ProcessRecord")
    seq_match = re.fullmatch(r"    startSeq=([1-9][0-9]*)(?: lruSeq=[0-9]+)? *", one(app, "startSeq="))
    if not seq_match:
        raise ValueError("invalid process sequence or birth tick")
    sequence = positive(seq_match[1], 63)
    mappings = section(lines, mapping)
    if one(mappings, "PID #") != f"    PID #{pid}: {match['record']}":
        raise ValueError("expected the same ProcessRecord in the PID mapping")
    return ProcessIdentity(match["handle"], sequence, birth_ticks(stat, pid))
