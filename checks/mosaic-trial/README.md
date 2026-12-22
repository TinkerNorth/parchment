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
