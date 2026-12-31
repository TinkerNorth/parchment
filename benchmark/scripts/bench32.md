# Android 3.2 workload captures

Run from the repository root with Python 3.11+ and ADB. The runner uses
already installed source candidates and records each APK's SHA-256. It
checks the hashes again after the run and cold-starts the selected package
for each trial. It leaves input mode, animation scales and display settings
unchanged.

Use an awake, unlocked phone in touch mode or a television in D-pad mode.
The apps require API 31+, the Views AGSL arm needs API 33+, and grid reflow
needs at least 1080 px of width. Use a 120 Hz phone and a 60 Hz TV for the
reference comparison. The runner also accepts 60 Hz phone captures and keeps
the measured refresh rate and environment in every record.

## Build and install the candidate APKs

Build Views from `:library` without `-PbenchmarkTrack` or `-PbenchmarkAar`.
The packaged baseline APKs omit the workload activity. The standalone
Compose build includes `:benchmark-compose` only when explicitly enabled.

```sh
./gradlew :benchmark:assembleRelease
./gradlew -p examples/compose -PenableComposeBenchmark=true \
  :benchmark-compose:assembleRelease
```

On a dedicated test device set `SERIAL` to its ADB serial. The commands
replace any matching benchmark installation signed with the same key.
Install both for the default plan. For a single engine, install only that
APK and set `--engine` accordingly.

```sh
adb -s "$SERIAL" install -r benchmark/build/outputs/apk/release/benchmark-release.apk
adb -s "$SERIAL" install -r examples/compose/benchmark-compose/build/outputs/apk/release/benchmark-compose-release.apk
```

Views uses `mobi.parchment.benchmark` and Compose uses
`mobi.parchment.benchmark.compose`. The preflight expects one APK per package.
Tap the phone or use the TV remote to enter the right mode. D-pad trials
require the television or Leanback-only system feature and non-touch input
on the main display. A phone with a connected keyboard cannot substitute.

## Smoke checks

`plan` works entirely offline. `run` requires an explicit serial and a new
output path. Set `PHONE_SERIAL` and `TV_SERIAL` to the intended ADB serials.

```sh
trials=$(mktemp -d)
echo "$trials"
python3 -B benchmark/scripts/bench32.py plan --input-mode touch --smoke
python3 -B benchmark/scripts/bench32.py plan --input-mode dpad --smoke
python3 -B benchmark/scripts/bench32.py run --input-mode touch --serial "$PHONE_SERIAL" \
  --smoke --output "$trials/phone-smoke.jsonl"
python3 -B benchmark/scripts/bench32.py run --input-mode dpad --serial "$TV_SERIAL" \
  --smoke --output "$trials/tv-smoke.jsonl"
```

Smoke checks run each selected arm once. Use `--engine views` or
`--engine compose-native` to select one APK and repeat `--scenario ID` to
narrow the plan.

| Scenario | Input mode | Variants |
| --- | --- | --- |
| `spatial-3d-coverflow` | touch | Cover flow |
| `card-deck-peel-undo` | touch | Ten peel, dismiss and undo cycles |
| `m3-carousel-centered-hero` | touch or dpad | Phone or TV, Views outline and AGSL, Compose hero |
| `compose-native-core-10k` | touch | Compose list, grid and pattern, each alone and with trackers |
| `masonry-justified-10k` | touch | Masonry and justified, two reflows and an append |
| `tv-10ft-dpad-traversal` | dpad | List, grid, carousel and shelves |

### Why the grid changes shape at the end

Both grid trials scroll by 18 dp for 180 steps. The driver then changes
the width from 1,080 px to 840 px and back to 1,080 px before appending
1,000 items. Photos can switch rows or lanes while the anchor keeps its
top edge. Use the reflow intervals to evaluate the cost of those resizes.

The Compose trial centers the grid. On a 1,080 px display the narrow
layout leaves 120 px of background on **each** side. The gaps should
appear together, only during the resize, and close before the append.
The driver waits for layout and a frame after each resize. The number
of displayed frames depends on the device. In the Views trial the driver
requests the next width as soon as the previous layout finishes. The
Views grid stays against the left edge, leaving 240 px on the right.

Both host tests render the entire 1,080 × 2,400 screen at 420 dpi.
At this density every drag step moves the photos by 47 px. The tests
check every pixel on each draw, including gutters and margins. A
one-frame clip can hide part of a tile even when its bounds are correct.
Views checks the fill color by item ID. Compose checks that each tile
has a solid palette color and keeps it as the tile moves.

- [GridScrollEndTest](../src/phase14Test/java/mobi/parchment/benchmark/GridScrollEndTest.java)
  follows each Views tile through the final drag, both resizes and the
  append. [GridReflowInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/GridReflowInstrumentedTest.java)
  repeats the sequence with a real window.
- [BenchmarkSceneTest](../../examples/compose/benchmark-compose/src/test/java/mobi/parchment/benchmark/compose/BenchmarkSceneTest.kt)
  checks the centered Compose bounds and gutters on every draw.
  [NativeGalleryReflowTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeGalleryReflowTest.kt)
  compares each visible tile by key after the width returns and the data grows.

In the separate Compose core trial, three flings are followed by a reset
to item 0 and jumps to items 5,000, 9,950 and 50. These jumps check
whether each destination appears on the first frame.

### TV input and counters

The TV trial sends 100 key events at 60 ms intervals. Views accepts 50
moves under its 90 ms throttle. Compose expects 100 moves. Each accepted
key must advance one card or one three-column grid row. The trial records
`lastRepeatedIndex` before it tests restoration and Page Down. The Views
field `motionRefreshIncludingZSortUs` times the public motion refresh after
frame collection and includes Z sorting.

Compose TV reports 600 items for the list, grid and carousel. Shelves
report six outer rows. Views TV omits `itemCount`. All Compose workloads
report nonnegative integer entry and recomposition counts. Cover flow,
deck and core require zero recompositions.

## Comparable runs

Omit `--smoke` for five blocks by default. Each four-trial block runs A, B,
B, A for Views outline versus AGSL or Compose baseline versus tracked. Each
standalone arm repeats four times per block. `--blocks` accepts five or more.
`--refresh-rate` checks the observed rate without forcing a change.
TV runs require 60 Hz even when the flag is omitted.
The default plan with both engines yields 260 phone trials or 200 TV trials.

```sh
python3 -B benchmark/scripts/bench32.py run --input-mode touch --serial "$PHONE_SERIAL" \
  --refresh-rate 120 --output "$trials/phone-after.jsonl"
python3 -B benchmark/scripts/bench32.py run --input-mode dpad --serial "$TV_SERIAL" \
  --refresh-rate 60 --output "$trials/tv-after.jsonl"
```

Each trial has a unique token and a 60-second launch and result deadline
(`--timeout` accepts up to 300 seconds). A failed launch, inconsistent
environment, missing frames, thermal status above light, dropped reports or
violated workload invariant stops the run with exit 2. The runner requires
positive PSS, frame count and median frame duration. A measured allocation
delta of zero is valid.

Both drivers wait 180 ms for late frame reports after the measured work.
They then unregister the listener and let its thread finish queued callbacks
before reading the frame window or any stage. The UI thread stays responsive.
A two-second timer rejects a stalled listener without publishing partial
measurements. A busy UI thread can delay timer delivery. Cancelling a trial
also prevents a late result. This covers work already queued on the listener.
Android can still lose reports before delivery.

The Compose activity accepts each launch once. Closing the activity
before its effect starts reports a setup failure. Cancelling the effect
during a gesture or while waiting for reports identifies the interrupted
stage. Recreating the composition cannot run the same trial twice.

The Compose workload has a separate 45-second deadline. If the deadline
expires during warmup, the activity reports a frame failure. After
`BENCH32_ACTIVE`, a timeout invalidates the measurement. If reporting
finishes, the result preserves the first validation error or records
`Timed out`. Both paths stop the run. The [activity tests](../../examples/compose/benchmark-compose/src/test/java/mobi/parchment/benchmark/compose/BenchmarkSceneTest.kt)
exercise both timeout paths and recreate the composition during reporting.

The [Views session tests](../src/phase14Test/java/mobi/parchment/benchmark/Phase14ReportDrainTest.java)
and [Compose telemetry tests](../../examples/compose/benchmark-compose/src/test/java/mobi/parchment/benchmark/TelemetryDrainTest.kt)
hold the last callback until reporting starts. A late callback must affect
both frame counts, including the count for its stage. A dropped report
invalidates the trial even when the gesture finished successfully.

Keep the original precision of the JSONL measurements. The runner and
comparator check `missedDeadlineFraction` against `overrunCount / frameCount`
and allocation ratios against the byte count. The collector excludes
`firstDrawFrames` from the sample. Total frame durations must be positive
and ordered from P50 through `totalMsMax`. Equal nearest ranks must have
equal durations. For example, P99 equals the maximum below 100 frames.
GPU, draw and layout phases can have fewer samples than the whole
window. Below 20 frames their reported P95 and P99 must coincide.
Each reported stage includes a frame count and the same four durations.
An empty stage has four null durations. Disjoint stages together can cover
at most the measured frames. Their durations must fit the whole-window
percentiles. For example, in a 200-frame window at most 10 frames across
all stages can exceed the overall P95.

A successful schema-2 trial can omit `validationDetail` or report an empty
string or `ok`. In Compose carousel and CoverFlow trials, a reported
`scrollFrames` must equal `dragFrames`. These count scripted steps.
The collector records the number of sampled drag frames separately in
`scrollFrameCount`. The drivers report gallery anchor drift, carousel focal
error and TV pivot error in whole pixels from 0 to 2. The same limit
applies to `centerErrorPx` when Compose CoverFlow reports it.

New Compose core records include `trackerWindowMeasured: true` on both
arms. The driver resets counters after warmup and records them before
waiting for late frame reports. Tracked trials require a positive
`viewabilityEvents` count in that interval and a final `playbackIndex`
of −1 (idle) or 0 through 9,999. Bare trials require zero events and a
null index. The final index alone cannot establish a playback transition.

A full run saves validated JSONL even when it exceeds an absolute budget.
Exit 1 means a budget failed. Exit 0 means all applicable checks passed.
Smoke runs check individual trials only. Two budgets can be checked without
any earlier Android run.

- On physical hardware, each Compose core layout allows 128 B/frame of
  tracker overhead. For each block subtract the bare arm's mean
  `allocatedBytesPerFrame` from the tracked arm's mean, then take the median
  difference across blocks. Emulator tracker overhead is diagnostic.
- When `lowRamTv` is true, the highest measured `pssKb` in any trial must
  stay at or below 120 MiB (122,880 KiB).

### Comparing two revisions

The [host snapshot](../results/baselines/pre_overhaul_baseline.json)
contains no Android trials. To measure a device change, build and install
both APKs from an earlier checkout that supports this protocol, then run
the same commands with `phone-before.jsonl` and `tv-before.jsonl` as outputs.
Repeat with the candidate installed for the `after` files. Record the actual
revisions and APK hashes for both runs. If the earlier revision lacks
these workloads, leave the comparison pending. Published 3.1.0 AAR runs,
smoke samples and host results cannot fill those slots.

Capture the two sides independently. The comparator rejects a repeated
`trialId` anywhere within or across the files with exit 2, even across
different arms or blocks. Duplicate JSON fields and nonfinite numbers
also invalidate the input. Separate runs of the same APK are valid controls.
The same rule applies to [Phase 14](../README.md#reproducing-the-phase-14-opt-in-ab-suite).
Use `phase14_ab.py validate` to check a single historical capture.
That command requires one APK hash throughout the capture and checks
the ADPF burst measurements against the full trial. Each of five bursts
contributes up to six valid frames.

For core comparisons, the JSON report records `tracker_window_measured`
for each side. Older APKs omit `trackerWindowMeasured` and count events
over the scene's lifetime. Their captures remain usable. The runner and
Markdown report flag that activity during measurement is unverified.
Every core trial from the same APK must agree on whether the marker
is present, including across both sides of a comparison.
Use the current driver on both sides to measure tracker activity over
matching intervals.

Use the same hardware, OS build, input mode, refresh rate, animation scale,
viewport, density, engines, scenarios and block count. Keep emulator and
physical evidence separate. Compare each device separately with its own
matched host captures. Set `BEFORE_HOST` to the earlier build's schema-1
host JSON. Use the `trials` directory above and the `evidence` directory from
the [candidate host capture](../README.md#offline-host-capture).

Both drivers scroll 18 dp per drag frame, rounded to the nearest pixel
with half pixels rounded up. The Views drag must cover the full distance.
Compose allows one pixel of variation per step. Core and gallery record
only the drag in `scrollDistancePx`. That distance must match at each
paired block and position. Cover Flow and carousel include the fling, so
their travel must exceed the minimum drag distance and can vary between
launches. Review the reported distances before interpreting timing changes.

```sh
python3 -B benchmark/scripts/compare_baseline.py "$BEFORE_HOST" "$evidence/candidate.json" \
  --baseline-android "$trials/phone-before.jsonl" --candidate-android "$trials/phone-after.jsonl" \
  --markdown "$trials/phone.md" --json "$trials/phone.json"
python3 -B benchmark/scripts/compare_baseline.py "$BEFORE_HOST" "$evidence/candidate.json" \
  --baseline-android "$trials/tv-before.jsonl" --candidate-android "$trials/tv-after.jsonl" \
  --markdown "$trials/tv.md" --json "$trials/tv.json"
```

The comparison includes the [host gates](../README.md#regression-gates),
the absolute device budgets above and the following checks. Each timing
or PSS change compares the two medians of per-block means for one arm.

| Metric | Rule |
| --- | --- |
| Total, GPU and layout/measure P50, P95 and P99 | Pass if the increase is at most 0.15 ms or at most 3%. Fail above both 0.25 ms and 7%. Other increases warn. |
| `pssKb` | Pass if growth is at most 1 MiB or at most 2%. Of the remaining increases, over 5% fails and the rest warn. |
| Deadline overruns | Fail if any matched trial increases by more than two overruns or more than one percentage point in overrun rate. |

The report also shows IQR overlap, Cliff's delta and the mean paired block
difference. These describe dispersion and effect size. They do not change
the verdict. Emulator results describe the emulator only.
