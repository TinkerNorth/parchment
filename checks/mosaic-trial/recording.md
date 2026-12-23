# Record a continuous mosaic session

This is the input format for the [offline recording check](README.md#check-a-continuous-recording).
Your capture harness must journal events as they happen. The checker
cannot recover a missing journal or an independent digest after the run.

## Freeze the inputs

Choose a new private directory path `DIR` and an unused file path `PIN`
outside that directory. Record the adb selector `SERIAL`,
`SESSION`, `SQUARES` and `HZ` (`60`, `120` or `both`) independently. From
the repository root, prepare these files before starting the reader or
dispatching any launch. Stop if preparation fails.

```sh
python3 -B - "$DIR" "$PIN" "$SESSION" "$SQUARES" "$HZ" "$SERIAL" <<'PY'
from pathlib import Path
import secrets
import sys

sys.path.insert(0, "scripts")
from check_mosaic_recording import TAGS, canonical, freeze
from mosaic_schedule import schedule

_, directory, pin, session, count, hz, serial = sys.argv
folder, squares = Path(directory), int(count)
slots = tuple(schedule(session, squares, hz))
argv = ["adb", "-s", serial, "logcat", "-b", "main", "-b", "events", "-T", "1",
        "-v", "threadtime", "-v", "uid", "-v", "UTC", *TAGS]
folder.mkdir(mode=0o700)
(folder / "plan.jsonl").write_bytes(b"".join(canonical(s) + b"\n" for s in slots))
(folder / "nonces.json").write_bytes(canonical([secrets.token_hex(16) for _ in slots]))
(folder / "reader.json").write_bytes(canonical(argv))
_, _, _, binding = freeze(session, squares, hz, serial, folder)
with Path(pin).open("x") as output:
    print(binding, file=output)
PY
```

`freeze` hashes each file's exact bytes, then hashes the sorted JSON
mapping of filenames to lowercase SHA-256 digests. Keep `PIN` independent
of the archive. A copy made from the finished recording cannot establish
when the inputs were chosen.

## Capture one stream

Keep these originals beside the three frozen files in `DIR`. Use no
symlinks. Each log or JSON Lines record must be UTF-8 with one LF.
Preserve command output bytes before decoding. Save setup, cleanup and
other command results separately.

| Files | What to retain |
| --- | --- |
| `clocks.jsonl` | Sampler checksum command and reply before opening the reader, then both sampler commands and replies per slot. Retain the original `SAMPLER` separately. |
| `raw.log`, `reader.stderr` | Open each once in exclusive binary mode for the reader's stdout and stderr. Keep every byte, including the main and events banners at first use. |
| `reader.jsonl` | Live host journal below. |
| `starts.jsonl`, `expected.jsonl` | One [start reply](README.md#verify-a-fresh-activity-per-launch) with the frozen nonce and one six-field expectation per slot, including primers. |
| `ID.before`, `ID.identity`, `ID.stat`, `ID.after` | Four [process records](README.md#check-the-process-across-launches) per planned ID for the full launch checks. |
| `bounds.json`, `events.log` | JSON array `[first, stop]` of zero-based line indices in `raw.log` (stop exclusive) and the exact bytes from first begin through last end, including LF, banners and all intervening records. |
| `stop.json` | Final reader status, stop reason, dispatch count and stderr size. |

Start the exact argument array in `reader.json` once. Keep the same
process handle throughout. Never clear buffers, filter by PID, restart
the reader or concatenate dumps. Append and flush each journal row
immediately. Include `event`, the reader's positive host `pid`, strictly
increasing positive integer `ns` from `time.monotonic_ns()` and `exit`
from polling the reader (`null` while live). Add only these fields.

| Event | Additional fields and timing |
| --- | --- |
| `open` | Actual reader `argv` and `frozen` equal to the saved digest, after spawning. |
| `invoke` | Command `argv` immediately before each sampler or launch command. |
| `result` | Lowercase `sha256` of the exact appended `clocks.jsonl` or `starts.jsonl` row, including LF. |
| `ack` | Full sampler `label` and `offset` in bytes from the start of `raw.log` through the marker's LF. |
| `terminate` | `reason` of `final marker acknowledged` after the last acknowledgement and live poll, before sending SIGTERM. |
| `closed` | After waiting and closing both files, lowercase `sha256` of all of `raw.log` and `stderrBytes` of 0. Require POSIX `exit` of `-15`. |

Between `open` and `terminate`, repeat eight rows per slot in plan order.

1. Save the before snapshot. Journal `invoke`, `result` for the begin
   sampler. Wait for exactly one complete shell INFO marker in the
   growing log. Check the reply, matching PID and TID to the sampler
   PID and the exact suffix ` I ParchmentCheck: begin-ID-nonce` plus
   LF. Then record `ack`.
2. Only then journal `invoke`, `result` for one scheduled launch. Wait
   for Activity destruction and collect the remaining process records.
3. Journal `invoke`, `result`, `ack` for the end sampler. Confirm
   `end-ID-nonce` the same way before proceeding.

A complete session has `8 × N + 3` journal rows for `N` launches,
including primers. For 48 launches, expect 387 rows and this `stop.json`.

```json
{"exit":-15,"reason":"collector termination","dispatches":48,"stderrBytes":0}
```

In the combined check, a **telemetry line** counts the work and frame
records through the summary for one launch, starting at 1. An Android
log line number refers to the original `raw.log`, including its banners
and intervening records.

## Preserve failures

Bound command, marker, Activity and shutdown waits. On first failure
stop dispatching. If the reader started, append a `failure` row with
`reason` of `interrupted`, `reader EOF`, `timeout` or `command failed`.
Keep that reason in `stop.json` even if cleanup also fails. Count each
successful launch spawn, including a lost reply. A failed spawn or
an `invoke` alone counts zero. Record the actual reader exit and stderr
size. If no reader started, leave its exit null and never invent a PID.

Retain partial outputs, failing step, exception and cleanup errors
privately. Verify device, boot and resource ownership before cleanup.
An early exit, missing acknowledgement, nonempty reader stderr, torn
line, unrecognized gap event or trial death between primer and warm
launch invalidates the recording. Start fresh without patching or
resuming the failed run.
