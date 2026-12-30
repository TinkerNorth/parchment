# Compose Native benchmark APK

This optional Android 12+ app runs one candidate trial per explicit launch. It uses
the local `:parchment-compose-native` implementation. It has no launcher icon
or publishing task. Android CI and the release checks enable, build and test
the module. To opt in locally, run this command from the repository root.

```sh
./gradlew -p examples/compose -PenableComposeBenchmark=true \
  :benchmark-compose:ktlintCheck detekt :benchmark-compose:testDebugUnitTest \
  :benchmark-compose:lintRelease :benchmark-compose:assembleRelease
```

The release APK uses a local debug signing key, disables debugging and allows
shell profiling. The measurement code comes directly from the Views harness
through the `syncTelemetry` task. Keep the APK on a dedicated test device.
The following example assumes the selected device is unlocked, has ADB access,
and has no previous installation of this package.

```sh
adb install examples/compose/benchmark-compose/build/outputs/apk/release/benchmark-compose-release.apk
adb shell am start -W -n mobi.parchment.benchmark.compose/.BenchmarkComposeActivity \
  --es scenario compose-native-core-10k --es arm list-tracked --es token core-t1 \
  --ei block 1 --ei order_index 0 --ez warmup false
adb logcat -v raw -s ParchmentBench:I
```

The `token` extra is a public trial ID that appears in logcat and result JSON.
Use a new label of 1 to 80 ASCII letters, digits, underscores, periods or
hyphens. Never send credentials or personal data. The host runner generates
a random ID for each launch. Both integer extras must be nonnegative
and default to zero.
The boolean defaults to false. Use the shell extra types shown above. A
warmup trial still executes the complete workload and labels its output for
exclusion. Wait for the matching result before starting another trial.

The [host runner](../../../benchmark/scripts/bench32.py) also supports
repeatable captures. Preview the selected trials without contacting a device.

```sh
python3 benchmark/scripts/bench32.py plan --engine compose-native --input-mode touch
python3 benchmark/scripts/bench32.py plan --engine compose-native --input-mode dpad
```

For a capture, replace `plan` with `run` and supply `--serial DEVICE` and
`--output PATH.jsonl` for a new file. The runner force-stops the installed
benchmark before each trial. Use `--refresh-rate 120` on a fixed 120 Hz
phone. The D-pad profile requires 60 Hz. A `--smoke` run exercises each arm
once and cannot provide the sample count for comparisons.

## Workloads

| Scenario | Arms | Stimulus |
| --- | --- | --- |
| `spatial-3d-coverflow` | `coverflow` | 120 rounded 240 × 320 dp cards on a horizontal shelf, 20 warmup frames, 120 scroll frames and a 5,400 px/s snap fling |
| `card-deck-peel-undo` | `deck` | 60 cards, depth three, 20 dp corners. Ten cycles of 18-frame quarter-width peel, snap back, 20-frame 55% peel, dismiss and undo |
| `m3-carousel-centered-hero` | `phone`, `tv` | 60 cards, preferred width 260 or 340 dp, 16 dp corners, 18 warmup frames, 96 scroll frames and a touch release targeting 5,400 px/s |
| `compose-native-core-10k` | `list`, `grid`, `pattern`, `list-tracked`, `grid-tracked`, `pattern-tracked` | 10,000 stable IDs, 180 scroll frames, three 6,500 px/s flings, reset to zero and jump to 5,000, 9,950 and 50. Tracked arms install playback focus and viewability |
| `masonry-justified-10k` | `masonry`, `justified` | Three lanes or 220 dp target rows. After 180 scroll frames reflow from 1,080 to 840 and back to 1,080 px, then append 1,000 items |
| `tv-10ft-dpad-traversal` | `list`, `grid`, `carousel`, `shelves` | 100 directional key-down events with repeat counts 0–99 at 60 ms cadence, key-up, five down/up focus restores for shelves and PageDown |

The scroll step is 18 dp per frame rounded to pixels. Grid gaps are 8 dp
and list gaps are 16 dp. The galleries use the Views arm's width-to-height
ratio `(60 + (index * 37) % 121) / 100f`. Scroll changes go through
`ParchmentState.scroll`. The carousel owns its focal fling and receives a
touch velocity history. The deck receives down, move and up events. TV
dispatches Android key events to the focused Compose host. Input stays
inside the app. These trials exclude system-wide injection latency.

## Measurements

The log protocol uses tag `ParchmentBench`, then `BENCH32_ACTIVE <token>`
and `BENCH32_RESULT <token> <json>`. Save only the JSON payload from each
result for comparison. Expect exactly one result matching the trial ID,
scenario, arm and order. The app finishes after reporting. Discard missing
or duplicate results, interrupted runs and records with `scenarioValid=false`.

Schema 2 uses `engine=compose-native` and `artifactTrack=candidate`. The
record includes the input mode, device model, display rate, density, viewport,
animation scale, thermal status, process PSS and allocation delta. The shared
Phase 14 collector selects window frames by intended vsync. It skips first
draws, counts overruns against frame deadlines and computes nearest-rank
percentiles. Empty, invalid or dropped reports invalidate the timed run.
Host tests exercise the same activity and require the empty-frame rejection.
Their structural checks provide no device timing evidence.

For matched comparisons, hold the device, OS, viewport, input mode, animation
scale, brightness, power and thermal conditions constant. Use a 1,080 px
wide or larger window for reflow and a fixed 60 Hz, 1,920 × 1,080 TV in
non-touch mode for D-pad traversal. Use a fresh process for each cold-start
sample. Run warmup trials first and collect at least five counterbalanced
ABBA blocks. Pair each tracked core layout with its corresponding bare
layout. Preserve raw per-trial results. The 3.1.0 release did not publish
a Compose Native artifact. Compare source revisions that support the same
workload protocol.

`allocatedBytes` covers the ART process during the measurement window,
including the driver. `allocatedBytesPerFrame` divides by valid frames.
`coldPssKb` samples the process before mounting the scene, and `pssDeltaKb`
subtracts it from post-trial PSS. Missing readings remain null.
`entryCount` counts first commits of mounted item content. Subsequent commits
to the same mounted content increment `recompositionCount`. New and
re-entering items have separate lifetimes.

The `scroll`, `drag`, `settle`, `reflow` and `append` frame summaries cover
the relevant intervals. Deck settle times measure the release-to-idle interval
and undo-to-next-frame interval. TV focus latency ends at the first observed
frame with an advanced focused item. The driver separately checks the pivot
after scrolling settles. `beyondBoundsRemeasureCount` counts item measures
during PageDown. Frame-rate votes come from the host view on API 35+.
The CoverFlow check evaluates the preset on the settled visible poses.
Internal Z-sort cost, shader counts, GPU layer saves, coroutine launches and
isolated spatial index construction time are outside these observations.
