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

## Check the assigned device before recording

For an API 35 emulator rehearsal, match the frozen `SERIAL` to the
assigned device. At the end of the freeze, record the expected power
source, device property and host `time.monotonic_ns()` independently
of the archive. Before opening the reader, have the harness run
these read-only commands once in order. Save stdout unchanged, including
the final LF, in a new private directory `$DIR/preflight` outside the
checkout. Save each stderr stream under the same name with `.err` added.

| File | Command |
| --- | --- |
| `device` | `adb -s "$SERIAL" shell getprop ro.serialno` |
| `boot` | `adb -s "$SERIAL" shell cat /proc/sys/kernel/random/boot_id` |
| `sdk` | `adb -s "$SERIAL" shell getprop ro.build.version.sdk` |
| `display` | `adb -s "$SERIAL" shell dumpsys display` |
| `thermalservice` | `adb -s "$SERIAL" shell dumpsys thermalservice` |
| `battery` | `adb -s "$SERIAL" shell dumpsys battery` |

Append one record per command to `preflight/calls.jsonl`. Include the
file `name`, argument array `argv`, exit code `exit`, stdout length
`bytes` and lowercase `sha256` of stdout. Bracket each call with `begin`
and `end` from the same monotonic clock. Require strictly increasing
times between the freeze and the reader's `open` event.

Stop on timeout, nonzero exit, stderr, incomplete output or conflicting
evidence. Preserve partial files. Never commit or upload captures. After
saving the first `ID.before`, review the originals while the reader is
live and before the first begin marker, even for a primer. At this
point expect an empty log or one events banner immediately followed
by unrelated process or Activity events.

- Match `device` to the `ro.serialno` saved at freeze. This property
  can differ from `SERIAL`. Match both `device` and `boot` to the first
  [process snapshot](README.md#check-the-process-across-launches).
- Require the expected Android API level (SDK 35 by default; pass
  `--expected-sdk <api>` when validating newer physical handsets such as
  API 37) and display 0 enabled and on. Check the active viewport,
  device, base and override records for the same physical display
  and dimensions. Check the device, base and screen power states.
  The window override can still say ON during sleep.
  Resolve `mActiveModeId` and
  `mActiveSfDisplayMode` in their own mode lists. The framework and
  SurfaceFlinger IDs can differ. Require active rates, VSYNC rates and
  `mActiveRenderFrameRate` to agree and differ from the first planned
  `hz` by strictly less than 0.5 Hz. Reject an active 90 Hz mode for a
  120 Hz slot even if 120 Hz is listed.
- Require a ready, connected thermal HAL and `IsStatusOverride: false`.
  Check `Thermal Status: 0` and `mStatus=0` for every cached and current
  temperature. A forced zero can look normal until you check the flag.
- Reject `UPDATES STOPPED`. Check that the expected source reports
  `powered: true` and all other sources report `powered: false`.
  A simulated unplug can leave battery status at 2.

Dumps can affect timing. Keep them out of the reader journal and the gap
between a primer and its warm launch. The three-file digest and default
recording check exclude these files. A snapshot cannot establish continuous
conditions, physical cadence or the cost of observation. Keep any
post-stop checks separate from files whose final digests you saved.

## Check the preflight receipts offline

For an optional receipt check, keep the six outputs, six stderr files and
`calls.jsonl` alone in `preflight`. Use nonblank UTF-8 text ending in LF
for stdout and one UTF-8 JSON object per LF for receipts. Use exactly the
fields listed above. Use positive signed 64-bit nanoseconds for the
freeze, each `begin` and `end`, and the reader's `open` time. Keep the
freeze time as decimal nanoseconds in `FREEZE_NS`. After closing the
receipts and **before opening the reader**, save a second digest in
a new private file `RECEIPT_PIN` outside the recording. Use the
original three-file pin, including its LF.

```sh
python3 -B - "$PIN" "$FREEZE_NS" "$DIR" "$RECEIPT_PIN" <<'PY'
from hashlib import sha256
from pathlib import Path
import sys

_, pin, ns, folder, destination = sys.argv
prefix = Path(pin).read_bytes() + ns.encode("ascii") + b"\n"
calls = (Path(folder) / "preflight/calls.jsonl").read_bytes()
with Path(destination).open("x") as output:
    print(sha256(prefix + calls).hexdigest(), file=output)
PY
```

After recording, insert
`--preflight-receipts "$FREEZE_NS" "$(cat "$RECEIPT_PIN")"` exactly once
before the last directory in the [combined command](README.md#check-a-continuous-recording).
Keep `--processes` and the independently assigned `DEVICE_ID`. The extra
check compares the command arguments, original bytes, device, boot, SDK
and host brackets with the receipts and reader opening. Never reconstruct
a missing pin from a finished recording.

A matching receipt can preserve a failed manual check, including a
forced zero or stopped battery updates. Review all three dumps before
dispatch. The receipts cannot authenticate their origin, check the
expected power source, date a service transition or establish conditions
during any launch. Keep conflicting service readings separate. Later
agreement cannot resolve an earlier discrepancy.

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

## Review display history separately

The [combined check](README.md#check-a-continuous-recording) leaves
display history unverified. If you also trace the display, keep the
trace, configuration, command results and loss statistics private and
separate from the reader journal.

- Before recording, verify that the trace captures the sampler’s
  `ParchmentCheck` Android log entries. Allow enough time and buffer
  space for the entire plan, including primers and gaps.
- Match the boot and foreground display. Find each begin and end label
  with its nonce exactly once in both the trace and `raw.log`, in plan
  order. Match the Android log event’s PID to the sampler PID and
  check its REALTIME timestamp against the sampler’s REALTIME readings.
  Use the sampler’s BOOTTIME bounds for the marker. The enclosing
  trace packet can carry a later timestamp. Verify how the trace clock
  maps to device clocks across suspend.
- Check initial power and active mode before each begin and continuous
  coverage past each end. Missing markers, loss or uncertain coverage
  rule out comparison. FrameTimeline timestamp bounds alone cannot
  establish coverage.
- Review every gap. A primer and its warm launch share one rate. When
  adjacent slots have different `hz`, place a planned switch in the gap
  only if it falls strictly after the end sampler's last BOOTTIME read
  and strictly before the next begin sampler's first. A switch touching
  either bracket leaves its timing uncertain.
- Check the whole interval. Matching endpoints can hide sleep and wake.
  Exclude a session if the display turns off or its active rate differs
  from the slot's `hz` by 0.5 Hz or more, even briefly. Keep slow frames.
  Never apply that tolerance to frame spacing or trace print intervals.

A quiet trace cannot prove physical cadence or establish observer cost.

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
