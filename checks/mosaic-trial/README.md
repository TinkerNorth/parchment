# Sparse mosaic release trial

This private app runs the [same workload](../../examples/compose/README.md)
as the Android test. It compiles the example's internal mosaic layouts,
the two shared fixture files and one Activity. It has no gallery resources
or publication task. The standalone Compose build includes it only with
`-PcheckMosaicTrial=true`.

## Build and inspect

From the repository root, with Android SDK command-line tools on `PATH`,
run these checks. The release APK uses the local debug signing key for
installation. It is non-debuggable and allows shell profiling on API 31+.

```sh
./gradlew --no-configuration-cache --warning-mode=fail -p examples/compose \
  -PcheckMosaicTrial=true help ktlintCheck detekt
./gradlew --no-configuration-cache -p examples/compose -PcheckMosaicTrial=true \
  :mosaic-trial:checkMosaicTrialInputs :mosaic-trial:testDebugUnitTest \
  :mosaic-trial:lintRelease :mosaic-trial:assembleRelease
python3 -m unittest discover -s checks/mosaic-trial -p '*_test.py'
python3 checks/mosaic-trial/check_apk.py checks/mosaic-trial/build/outputs/apk/release/*.apk
```

## Rebuild the optional clock sampler

The [shell sampler](clock.c) is a separate executable for API 31+.
It stays outside the APK and Gradle build. The Python checks above use
a host C17 compiler (`cc`) with a test log sink and scripted clocks.
Only the optional Android build needs the NDK.

From a reviewed checkout on macOS with NDK 28.2.13676358 installed under
`ANDROID_HOME`, run this from the repository root for ARM64. Keep the file
with the private capture. A change to either digest requires review.

```sh
(
  set -eu
  work=$(mktemp -d)
  cp checks/mosaic-trial/clock.c "$work/"
  cd "$work"
  echo 'd86b2ae70df73304bec33372870af065700e0bbd452992948761cf976d08c014  clock.c' | shasum -a 256 -c -
  "$ANDROID_HOME/ndk/28.2.13676358/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android31-clang" \
    -std=c17 -D_POSIX_C_SOURCE=200809L -O2 -fstack-protector-strong -D_FORTIFY_SOURCE=2 \
    -fPIE -pie -Wl,-z,relro,-z,now,-z,max-page-size=16384 \
    -Wall -Wextra -Wpedantic -Wconversion -Wshadow -Werror clock.c -llog -o clock-review31-arm64
  echo 'a072071cc58e346e063f3cec913b5723eda346ccd222a4c9e3b894c3284cd4b6  clock-review31-arm64' | shasum -a 256 -c -
  printf '%s/clock-review31-arm64\n' "$work"
)
```

For an x86_64 target use `x86_64-linux-android31-clang`, name the output
`clock-review31-x86_64` and check the executable against
`043e11b0d2c8a6bd07aaaba901f556d6d47cfdbfe45dc651260736d44a0f0b11`.
Both targets use the same source and compiler flags. These digests cover
the cross-builds. Validate each device and ABI before recording.

Check the installed copy against the reviewed executable digest before
and after capture. A matching digest alone cannot authenticate a recording.
For a separate clock probe, invoke the helper as shell UID 2000. Pass
one `begin-ID-nonce` or `end-ID-nonce` argument using the same ID and
[nonce rules](#verify-a-fresh-activity-per-launch). Require exit
status zero, empty stderr, a matching `ParchmentCheck` log entry and one
LF-terminated line `label pid CLK_TCK m0 b0 r0 r1 b1 m1`. The last six
fields are monotonic, boottime and realtime nanoseconds around the log
write, in reverse order after it. A failed command can still log a marker.

## Check the window

For a separate correctness run, add `--ez verifyPixels true` to the launch
below. After each frame commits, PixelCopy reads all 96 × 48 pixels of the
tile from the hardware window. The private trial theme disables Android's
default focus highlight so it cannot tint the View paths. Expect exactly
one `MosaicPixels` success for the process after four matching stops and
no `MosaicTrial` records. A mismatch or incomplete run fails verification.
Keep this extra drawing and readback work out of performance runs.

## Run one renderer

Install the inspected APK on a test device and choose exactly one of
`View`, `AndroidView`, `groups` or `items`. Use a fresh launch for each.

```sh
adb install -r checks/mosaic-trial/build/outputs/apk/release/*.apk
adb shell am start -S -W -n mobi.parchment.measurement.mosaic/.MosaicTrialActivity --es renderer items
```

Read the `MosaicTrial` tag in logcat for that process. After a complete
sequence the Activity prints one JSON record per stop, in order, then
finishes. Interrupted sequences emit no rows. A ten-second watchdog bounds
a stalled sequence. The records describe callbacks, IDs and rectangles.
They do not measure elapsed time or verify displayed pixels. Hardware can
reuse a display list without calling a tile's draw callback again. Validate
the actual window separately before comparing any physical measurements.

## Identify one launch

For an optional capture boundary, supply a fresh developer label in
`--es runId` for every launch, including warm-up launches. Use 1–64 ASCII
letters, digits, underscores or hyphens with an alphanumeric first character.
The caller owns uniqueness. Keep secrets and user data out of these labels.
An invalid label or a restored tagged Activity logs a fixed error without
starting another trial. Cancellation can leave a lone begin record.

Start a log reader for the selected serial in one terminal before launching
in another. Keep timestamps, UID, PID and tags. For example, to capture a
work pass on a device with the trial already installed, use

```sh
adb -s "$SERIAL" logcat -T 1 -v threadtime -v uid MosaicRun:I MosaicTrial:I \
  MosaicPixels:I MosaicTelemetry:I MosaicTrialError:E '*:S' > pilot-00001.log
```

```sh
adb -s "$SERIAL" shell am start -W -n mobi.parchment.measurement.mosaic/.MosaicTrialActivity \
  --es renderer items --es runId pilot-00001
```

Wait for completion before starting another launch. Keep exactly one
`MosaicRun` JSON pair with `event` values `begin` and `end` and matching
`runId`, `renderer`, `mode` (`work`, `pixels` or `telemetry`), `pid` and
`processStartElapsedMs`. The latter is Android's process start time in
elapsed milliseconds since boot. Within one boot, compare both fields
with an independent process trace to distinguish a warm launch from PID
reuse. Reject missing, duplicate, overlapping or mismatched brackets and
any `MosaicTrialError`. Validate the intervening payloads separately.
An end record confirms emission even if `frameDataComplete` is false.
Omitting `runId` leaves the original logs unchanged.

## Check four tagged launches

Use a separate block for each mode. Plan one launch per renderer, each
with a unique ID. Keep the order, including when a warm launch reuses a
process. Record the actual UID, PID and process start time independently
of the app's log. Put one JSON object per launch in `expected.jsonl`.
This example shows the six required fields for one of the four rows.

```json
{"runId":"pilot-00001","renderer":"items","mode":"work","uid":10209,"pid":4151,"processStartElapsedMs":61834}
```

Keep the original logs intact. Use independent start and finish markers
from the host to delimit the interval of each launch. The `-T 1` option
can include an earlier record. For `capture.log`, concatenate the four
intervals in order, excluding the host markers and logcat buffer banners.
Keep every intervening trial record with its numeric UID and threadtime
prefix. Never select a subset by searching for the expected app ID.
From the repository root run

```sh
python3 -B scripts/check_mosaic_launches.py expected.jsonl capture.log
```

The checker requires a matching begin and end around each payload. It
checks the main thread, UID, PID, tags and renderer throughout. A pixel
launch must report one four-stop confirmation, a work launch four
observations, and a telemetry launch those observations plus all frame
records and the summary. The work checks reject impossible counter values
while allowing tile reuse without a new draw.

A stale launch can have identical work, PID and process start time.
Reusing its ID in both markers still fails against the planned ID.
This check cannot establish where an expectation came from, prove that a
new Activity started or establish device performance. Keep the independent
process and device evidence for those checks.

## Run one settled work trial

Use a dedicated test device with user 0 active and the [inspected APK](#build-and-inspect)
installed. Set `SERIAL` to that device, `RUN_ID` to a [fresh label](#identify-one-launch)
and `DIR` to a new private directory outside the checkout. In one terminal
start this reader. Keep the original log private.

```sh
adb -s "$SERIAL" logcat -b main -T 1 -v threadtime -v uid \
  ParchmentCheck:I MosaicRun:I MosaicReady:I MosaicRelease:I MosaicStart:I \
  MosaicTrial:I MosaicPixels:I MosaicTelemetry:I MosaicTrialError:E '*:S' | tee "$DIR/raw.log"
```

In another terminal, use the [host markers](#verify-a-fresh-activity-per-launch)
with `id=$RUN_ID` to bound one launch. Wait for the begin marker, then run

```sh
adb -s "$SERIAL" shell am start -S -W -n mobi.parchment.measurement.mosaic/.MosaicTrialActivity \
  --es renderer items --es runId "$RUN_ID" --es navigation settled
```

Wait for the matching `MosaicRun` begin and `MosaicReady`. The ten-second
watchdog includes setup. The `-W` reply alone cannot signal readiness.
Check that the UID and sole trial PID match both records and that the
trial Activity still has focus. Only then send F12 once.

```sh
adb -s "$SERIAL" shell input keyevent KEYCODE_F12
```

Expect `MosaicRelease`, `MosaicStart`, four `MosaicTrial` rows and the
matching `MosaicRun` end. Confirm the host end marker after the Activity
finishes. Keep every trial record between the host markers in
`$DIR/interval.log`, including errors and other IDs. Preserve failed
attempts. Never retry the key in the same launch.

## Check one experimental settled launch offline

Put one independently expected launch in `$DIR/expectation.json`. Use the
[six identity fields](#check-four-tagged-launches) plus
`"navigation":"settled"` and `"quietNs":50000000`. The example above uses
`"mode":"work"`. If you lack independent process evidence, keep the trial
as an exercise. Never copy `processStartElapsedMs` from the app's log.

Keep the complete bounded threadtime interval with numeric UID, PID and
TID in `$DIR/interval.log`.
Both `MosaicRun` brackets must include `"navigation":"settled"`. Between them
expect `MosaicReady`, `MosaicRelease`, `MosaicStart` and the mode's payload,
in order. The [ordinary log filter](#identify-one-launch) omits those
three extra tags. Run the checker from the repository root.

```sh
python3 -B scripts/check_mosaic_settled.py "$DIR/expectation.json" "$DIR/interval.log"
```

The key must follow both readiness samples. Work and telemetry require
a measured, placed and drawn initial tile. Later stops can reuse a tile
without measuring it again. Telemetry also needs a setup frame, no overlap
with startup and [coverage for every move](#capture-a-scripted-navigation-pass).
Expect `One settled trial matched the expected format.` A match checks
the format only. It cannot identify the sender, prove unique
delivery or establish performance. Keep settled launches out of scheduled
recordings.

## Plan a balanced telemetry session

Choose the session label, number of squares and refresh rates before
running the trial. Save the plan in a new file. The same arguments produce
the same launch order. The command refuses to overwrite a file.

```sh
python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl
```

Each square has four blocks per refresh rate and process condition. In each
block every renderer runs once. Across the four blocks, each renderer runs
in each position once and each ordered pair of neighbors occurs once.
The session label seeds the order. Use `--hz 60` or `--hz 120` for a
single rate. With both rates, one square has 64 measured launches and
32 warm-up launches called primers.

Follow the rows in file order. Set the display to the planned `hz`. Use
`renderer`, pass `id` as `runId` and enable telemetry for every row. With
`forceStop=true`, pass `-S` for a fresh process. For a warm measurement,
let its primer finish and start the same renderer in a new Activity
without `-S`. Keep the process alive. Use separate sessions for other
devices and separate launches for pixel and work controls.

Keep all rows, including primers, in the same expectation and capture
formats as [the four-launch check](#check-four-tagged-launches). Run the
check with the original arguments and plan.

```sh
python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl \
    --check expected.jsonl capture.log
```

The checker regenerates each planned row, matches the tagged launches and
checks each launch's work and frame records under its own ID. It validates
primers separately and requires the next measurement to reuse the primer's
PID and start time.

Keep a schedule on one device and one boot. Every navigation marker
and adjusted frame timestamp (`vsyncNs`) must come after all such
timestamps in the preceding launch. Include setup and drain frames,
even outside the navigation window. Compare integer nanoseconds across
primers, process restarts and refresh rate changes. Equal timestamps at
a boundary invalidate the session. An intended vsync can precede the
adjusted timestamp. Neither logcat wall time nor frame duration defines
these boundaries.

For example, copying a primer's frames into the following warm launch
can preserve its renderer, process and work counts. Even with both
correct run IDs in the log, the repeated interval fails. Inspect the
two IDs in the diagnostic and preserve both original captures. Ordered
timestamps alone cannot prove that the payload came from this Activity.

Only `phase=measure` rows count toward a comparison. A failed primer
invalidates the session. Keep failed sessions and diagnose them before
starting a new plan. Agreement with the schedule alone cannot prove the
actual display rate, boot identity or process lifetime.

## Verify a fresh Activity per launch

This offline check understands the API 35 log format observed on user
zero with the trial installed under an ordinary
[application UID](https://developer.android.com/reference/android/os/Process#FIRST_APPLICATION_UID).
It reads the frozen plan and six-field expectations above. Keep the full
original recordings. Use a dedicated device and keep logs private.

Record a continuous stream before dispatching the first command. Keep
the reader open through the final host marker. Use the same serial for
every command.

```sh
adb -s "$SERIAL" logcat -b main -b events -T 1 -v threadtime -v uid \
  ParchmentCheck:I MosaicRun:I MosaicTrial:I MosaicPixels:I MosaicTelemetry:I \
  MosaicTrialError:E AndroidRuntime:E am_proc_start:I am_proc_bound:I \
  am_proc_died:I am_kill:I wm_create_activity:I wm_finish_activity:I \
  wm_on_create_called:I wm_on_destroy_called:I '*:S' > raw.log
```

For each planned ID, choose a fresh random 32-digit lowercase hexadecimal
`nonce` before launch. Write `begin-ID-nonce` with
`adb -s "$SERIAL" shell log -t ParchmentCheck "begin-$id-$nonce"`.
Wait until that exact shell marker arrives. Launch the trial once with
the planned renderer, ID and telemetry enabled. Use `-S` only for cold
launches and primers. After the Activity's destroy callback, write and
confirm the matching `end-ID-nonce` shell marker.

Save one object per command in `starts.jsonl`, in plan order. Use the
actual argument array, integer exit status and complete output streams.
This example shows the first primer in the two-rate plan above.

```json
{"nonce":"54a73825cd213ffa5c24aabe1234ec76","argv":["adb","-s","emulator-5578","shell","am","start","-S","-W","-n","mobi.parchment.measurement.mosaic/.MosaicTrialActivity","--es","renderer","items","--es","runId","d01-pilot-00001","--ez","telemetry","true"],"returncode":0,"stdout":"Stopping: mobi.parchment.measurement.mosaic\nStarting: Intent { cmp=mobi.parchment.measurement.mosaic/.MosaicTrialActivity (has extras) }\nStatus: ok\nLaunchState: COLD\nActivity: mobi.parchment.measurement.mosaic/.MosaicTrialActivity\nTotalTime: 285\nWaitTime: 287\nComplete\n","stderr":""}
```

Keep every line from the first planned host begin through the last host
end, inclusive, in `events.log`. Preserve order, duplicate records, the
gaps between launches and any buffer banner. Never concatenate repeated
log dumps. Run the check with the same serial and schedule arguments.

```sh
python3 -B scripts/check_mosaic_activities.py --serial "$SERIAL" \
    --session d01-pilot --squares 1 --hz both \
    plan.jsonl expected.jsonl starts.jsonl events.log
```

Both COLD and WARM launches must create a fresh Activity. Its system
create and finish records share a task and token. The main thread's
create and destroy callbacks must match that token and process. The
reader checks the original app records against the schedule, including
frame coverage. It rejects a backward log clock, unknown event formats
and incomplete sessions. Keep failures for diagnosis. This check alone
cannot establish uninterrupted process reuse, boot identity, clock
alignment or the cost of the observer.

## Check the process across launches

Use a fresh private directory per session. Record the device property
`DEVICE_ID=$(adb -s "$SERIAL" shell getprop ro.serialno)` separately.
The adb selector and this property can differ. Save the following
snapshot before each begin marker as `$id.before`. Use the exact plan ID.
Keep all nine lines, including the final newline.

```sh
adb -s "$SERIAL" shell '
  getprop ro.serialno
  cat /proc/sys/kernel/random/boot_id
  settings get global boot_count
  pm list packages -U mobi.parchment.measurement.mosaic
  pidof mobi.parchment.measurement.mosaic || echo absent
  pidof system_server
  cat /proc/uptime
  date +%s%N
  cat /proc/uptime
' > "$id.before"
```

Wait for the launch command to finish and for the destroy callback.
Then require a single live trial PID. Save
both records below. Repeat the snapshot into `$id.after` before
writing the host end marker. Stop on a failed command, unexpected
diagnostic or missing record. Keep partial captures for diagnosis.

```sh
package=mobi.parchment.measurement.mosaic
pid=$(adb -s "$SERIAL" shell pidof "$package")
adb -s "$SERIAL" shell dumpsys activity processes "$package" > "$id.identity"
adb -s "$SERIAL" shell cat "/proc/$pid/stat" > "$id.stat"
```

From the repository root, point `DIR` at that directory. The additional
check requires all four original files per slot, including primers.

```sh
python3 -B scripts/check_mosaic_activities.py --serial "$SERIAL" \
    --session d01-pilot --squares 1 --hz both --processes "$DEVICE_ID" "$DIR" \
    "$DIR/plan.jsonl" "$DIR/expected.jsonl" "$DIR/starts.jsonl" "$DIR/events.log"
```

One device, boot, user-zero package UID and system server must span the
session. A force-stop must kill the observed predecessor if one exists.
The new Android start sequence and kernel birth tick must both advance,
even if a PID is reused. Other apps can consume sequence numbers. A warm
launch must retain the primer's PID, process record handle, sequence,
birth tick and reported start. This reader accepts `R`, `S` and `D` task
states in the observed 52-field stat format.

The uptime samples bound the reported start to a range. They cannot
verify its exact millisecond. Keep kernel ticks in their original units.

## Check device clocks against shell markers

Use this mode for a new capture on a dedicated device. Start with the
[process evidence](#check-the-process-across-launches) above. Choose one
session ID (`SESSION`) and a single UTC day. Keep the original
[sampler executable](#rebuild-the-optional-clock-sampler) as `SAMPLER`.
Install a private copy at `/data/local/tmp/parchment-clock-$SESSION`
on the selected device. Stop if that path is already in use.

1. Before starting the reader, record the command
   `adb -s "$SERIAL" shell sha256sum "/data/local/tmp/parchment-clock-$SESSION"`.
   Check its digest against the retained executable. Save the exact
   argument array, integer exit status, stdout and stderr as `argv`,
   `returncode`, `stdout` and `stderr` in the first row of `clocks.jsonl`.
2. Add `-v UTC` after `-v uid` in the continuous reader above. Require
   the explicit `+0000` field on every event. Unzoned captures still
   use the earlier mode. Keep every original line as recorded.
3. For each begin and end marker, including primers, use
   `adb -s "$SERIAL" shell "/data/local/tmp/parchment-clock-$SESSION" "$label"`
   in place of `shell log`. Use the same ID and nonce as the launch.
   Append one command result in the same four-field format each time,
   including the final LF inside stdout. Wait for the matching marker
   before continuing. A single square at both rates has 96 launches
   and 193 records in `clocks.jsonl`, including the initial checksum.
4. After capture, verify the remote digest again. Keep this second
   check with setup and cleanup records, separate from `clocks.jsonl`.

The standalone command below expects no events between one launch’s
end marker and the next begin marker. For a journaled session, use the
[combined recording check](#check-a-continuous-recording) to validate
events between launches. Keep the original `events.log` intact.

From the repository root, check the original files for that square.

```sh
python3 -B scripts/check_mosaic_activities.py --serial "$SERIAL" \
    --session "$SESSION" --squares 1 --hz both \
    --processes "$DEVICE_ID" "$DIR" --clocks "$SAMPLER" "$DIR/clocks.jsonl" \
    "$DIR/plan.jsonl" "$DIR/expected.jsonl" "$DIR/starts.jsonl" "$DIR/events.log"
```

The reader compares the marker PID and wall time with each sampler
reply. It checks process start and uptime against elapsed time, and
frame timestamps against the monotonic interval between markers.
At the sampler’s first monotonic read, elapsed time must already cover
the preceding uptime reading. At the end sampler it must also cover the
process birth and reported start. These bounds can rule out a later
sample that would require accumulated suspend time to decrease.
The sampler reads the monotonic clock once more after reading elapsed
time. Its last read can rule out an earlier process birth, reported start
or next uptime observation, even at the edge of a clock tick.
The last navigation marker and every adjusted frame timestamp must also
fit before the first post-destroy uptime reading. The check allows the
entire recorded centisecond.

### Check the launch and telemetry delay

On API 35, the launch command’s `WaitTime` must fit between the begin
sampler’s last monotonic read and the earlier of two limits. The command
must finish before the first post-destroy uptime bucket expires and by
the end sampler’s first monotonic read. Round the start and latest
possible finish down to whole milliseconds separately.

The trial waits 160 ms for frame reports after navigation. Add the delay
to the final navigation marker rounded down to uptime milliseconds.
Even this earliest possible completion must meet both limits. A frame
can arrive during that wait, so the last frame does not start the timer.

The reported process start uses elapsed time, which includes suspend.
The end sampler bounds how much suspend could have occurred before the
app scheduled the delay. The post-destroy snapshot and later launches
must allow for any suspend already required by earlier samples or by
the delay. Additional suspend may have occurred after the last frame.

Missing frame coverage still invalidates a launch. This check alone
cannot establish continuous recording, display rate or observer cost.

## Check a continuous recording

Before starting a clocked session, use the [recording protocol](recording.md)
to freeze the plan, nonces and reader command. Keep their digest in an
independent file `PIN` **before dispatch**. Journal one live reader for
the entire plan, including primers. Keep failed attempts intact.

From the repository root, check the private session directory `DIR` with
the original sampler and the separately recorded device property.

```sh
python3 -B scripts/check_mosaic_recording.py --serial "$SERIAL" \
    --session "$SESSION" --squares "$SQUARES" --hz "$HZ" \
    --sampler "$SAMPLER" --frozen-sha256 "$(cat "$PIN")" \
    --processes "$DEVICE_ID" "$DIR" "$DIR"
```

The first `DIR` holds the process records. The final argument names the
recording, here in the same directory. The checker compares the journal
and saved extract with the raw stream, then passes the original marker
intervals to the Activity, process, clock and telemetry checks. Review
unrelated events retained between launches for possible interference.

When the combined check with `--processes` completes, `check_recording`
attaches immutable `validated_runs` to the returned `Recording`. Pass
that verified `Recording` directly to `extract_paired_blocks` in
`scripts/mosaic_pairs.py` to confirm every scheduled primer was checked,
exclude primers from measured blocks, and pair `("items", "groups")`,
`("AndroidView", "View")` and `("items", "View")` per block. Each paired
block keeps all five validated callback markers, both the full
navigation span (`navigation_end_ns - navigation_start_ns`) and the
shared restore span (`restore_ns - navigation_start_ns`), `None`-safe
ART and PSS readings, and frame deadline miss counts with their
in-window denominators. `summarize_paired_effects` computes median, IQR
and a `pass`, `regression` or `inconclusive` classification only against
an explicit caller-supplied non-negative margin and defines no hardware
decision margin.

For a recording diagnostic alone, omit `--processes "$DEVICE_ID" "$DIR"`
and keep the final directory argument. This can succeed with missing
frames. Reject the session if any full check fails. Neither mode proves
binary provenance, rules out losses before logcat or establishes speed
or parity.

On the API 35 emulator the combined check passed one 48-launch rehearsal
scheduled for 60 Hz. An earlier recording had all 48 intervals but
lacked a frame report for the return move in launch 34. The combined check
rejected it. On a physical Google Pixel 8 (Android 17 / API 37), a full
96-launch dual-rate 60 Hz + 120 Hz pilot passed the combined check with
`--expected-sdk 37` alongside a continuous Perfetto display-history trace;
see the [Pixel 8 hardware trial report](../../docs/testing/PIXEL8_HARDWARE_TRIAL_REPORT.md).
Multi-device confirmation across low- and mid-tier handsets and 90 Hz
panels remains pending.

## Capture a scripted navigation pass

After a separate window check, add `--ez telemetry true` to the launch
command. Combining this with `--ez verifyPixels true` rejects the launch.
Keep the four `MosaicTrial` records and all `MosaicTelemetry` lines from
one process. Each retained frame has a zero-based sequence number. Reject
a missing final summary or any gap through `retainedReports - 1`.

The interval starts at the callback confirming the initial tile, before
the first jump. It ends just before the callback following restore, allowing
the restore frame to traverse. `markersNs` records all four observations and
this exclusive end. Match these Choreographer timestamps to `vsyncNs`.
A delayed frame can have an earlier `intendedVsyncNs`. Keep the raw
`durationNs` and `deadlineNs` for every retained callback, including setup,
drain and invalid samples. Only rows marked `inWindow` are in scope.
Android measures both durations from the intended vsync. The first
included frame can therefore include time before navigation started.

Each move needs a callback with `vsyncNs` at or after the preceding
observation and before the destination observation. The three intervals
are `[start, jump)`, `[jump, return)` and `[return, restore)`. A callback
in `[restore, end)` remains in the window if present. It cannot fill
a gap in the restore move.

For offline analysis, `telemetry_runs` keeps all five callback times.
Use `navigation_end_ns - navigation_start_ns` for the scripted interval.
The outer bounds `first_ns` and `last_ns` can include setup and drain
frames. To check which reports cover the return move, match adjusted
timestamps to `jump_ns <= vsyncNs < return_ns`. The next move runs from
`return_ns` up to `restore_ns`, also excluding the upper bound.

The listener drains for 160 ms. Any dropped, invalid, out-of-order or excess
report anywhere in the capture makes `frameDataComplete` false, as does
missing coverage for any of the three moves. Storage stops at 2,048 frames.
The summary still counts dropped reports, invalid callbacks and overflow.
Completeness checks cannot prove every hardware frame arrived.

`artBytesBefore`, `artBytesAfter` and `artBytesDelta` describe process-wide
ART allocations during navigation, including harness work. A missing or
regressing counter gives a null delta. `pssAfterDrainKiB` samples the whole
process once after the drain and is null if unavailable. JSON and log output
are outside the interval. These scripted observations do not establish
gesture performance or replace repeated physical-device trials.

## Check a four-renderer capture

Save a JSON Lines file with the raw objects from `MosaicTrial` and
`MosaicTelemetry`. Remove logcat prefixes and keep the original logs,
including any `MosaicRun` markers, separately. Include one complete
launch each for View, AndroidView, groups and items in any order. Each
launch starts with four work observations followed by its frame records
and one summary. From the repository root run

```sh
python3 scripts/check_mosaic_telemetry.py telemetry.jsonl
```

The checker requires a frame for each move before arrival. A traversal
after restore cannot fill a gap. It lists available ART deltas and PSS
readings separately. Keep pixel checks in a separate launch.
