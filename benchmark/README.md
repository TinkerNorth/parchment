# Scrolling benchmark

The benchmark application compares Parchment with AndroidX RecyclerView 1.4.0. It runs on Android 12 (API 31) or newer and has a non-debuggable, shell-profileable release build. Its local debug signing key allows installation on a test device. The benchmark packages RecyclerView, and the library’s instrumented tests use it as a behavioral control. Parchment’s release AAR has no RecyclerView dependency.

The [entering-shelf experiment](results/shelf-entry/README.md) measures when native and RecyclerView horizontal shelves bind their first cards as a common parent scrolls them into view.

The [input, window reuse and styled-layout comparison](results/pixel-8/input-and-window/README.md) reports matched Pixel 8 release workloads, independently injected gestures and actual compositor presentation. It includes the baseline, candidate and RecyclerView controls with replayable samples. A dedicated 60 Hz emulator exercised the subsequent fractional-input fixes with the same two engines. [Emulator release verification](results/emulator-input-and-window/README.md)

The [reuse and preparation comparison](results/pixel-8/recycler-and-input/README.md) records before-and-after Pixel 8 frame times, touch dispatch, prepared text and the cost of long pixel scrolls through variable rows and finite grids. The [earlier runs](results/pixel-8/recycler-and-input/earlier-runs.md) include the emulator controls for those experiments. The [physical Pixel 8 measurements](results/pixel-8/README.md) cover 120 Hz scrolling, heavy text cards, display presentation and foreground memory. The [tile virtualization results](results/visible-tiles/README.md) compare the earlier tile changes with their preceding main branch and two RecyclerView controls. The [earlier API 35 results](results/README.md) include all measured pairs and warmups for the ordinary list and circular carousel. To reproduce the 2.3.0 input, build `:library:assembleRelease` from commit `7cd0772` in a separate checkout and use its `library/build/outputs/aar/library-release.aar`.

For a comparison against Parchment 2.3.0, build the two APKs in the same checkout as shown below. The `-PbenchmarkBaseline` flag selects the adapter compatible with that older public API. The published `7261291` comparisons use the granular adapter in both APKs. [Exact build and run commands for the current matrix](results/emulator-input-and-window/scroll.md#reproduce)

Supply the release AAR from the 2.3.0 revision for the first build. The second build defaults to the library sources in this checkout. Supply `-PbenchmarkAar=/absolute/path/to/candidate.aar` to use a packaged candidate instead.

```sh
./gradlew -PbenchmarkBaseline -PbenchmarkAar=/absolute/path/to/baseline.aar :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/parchment-benchmark-baseline.apk
./gradlew :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/parchment-benchmark-candidate.apk
python3 scripts/scroll_benchmark.py --serial SERIAL --apk /tmp/parchment-benchmark-baseline.apk --label baseline --output baseline.jsonl
python3 scripts/scroll_benchmark.py --serial SERIAL --apk /tmp/parchment-benchmark-candidate.apk --label candidate --output candidate.jsonl
```

Use the same unlocked device, orientation, refresh setting and power conditions for both builds. The runner installs and precompiles the benchmark application, then warms each scene and workload pair. It executes five measured pairs per workload, alternating execution order. Every pair uses a fresh activity and repeats a short scroll in both directions before measurement. The JSON Lines file includes warmups with negative iteration numbers. Use a new file name for each run. The fingerprint, emulator flag, APK checksum, refresh rate and workload counters travel with every trial.

The paired-adapter benchmark runs the same foreground alone, over a static adapter, over a continuous strip and over a single active background scene. It checks deep-jump geometry and records each adapter's work alongside frame timing and process PSS. [Paired parallax measurements and reproduction commands](results/paired-parallax/README.md)

## Workloads

Both implementations bind the same 1,200 records to the same fixed-size card and text child. The ordinary list has a 480 × 128 pixel viewport and 64 × 128 pixel cards. Each 192 × 128 pixel carousel page has a 128 × 128 pixel card beside two stacked 64 × 64 pixel cards. Parchment uses a circular GridPatternView. RecyclerView uses a horizontal two-span GridLayoutManager, repeated logical records and a snap helper that positions the same page boundary. The carousel starts on the last logical page and scrolls through the seam.

| Workload | Measured activity |
| --- | --- |
| Steady | 48 animation callbacks moving eight pixels each, followed by release. |
| Reversal | 24 callbacks forward and 24 backward, moving eight pixels each. |
| Fling | One native fling with a shared velocity near 2,400 px/s. The fixture checks the platform scrollers' predicted distances at the device density and records the actual distance and endpoint. |
| Visible change | 24 updates to the first visible card's color, with constant dimensions. RecyclerView calls `notifyItemChanged`. Both Parchment arms in the current matrix call `notifyItemRangeChanged`. The legacy 2.3.0 adapter calls `notifyDataSetChanged`. |
| Deep jump | 16 immediate jumps alternating between logical positions 900 and 60. |

The driver feeds post-gesture scroll deltas to Parchment's gesture listener and RecyclerView's `scrollBy`. Each native fling uses its implementation's own animator. RecyclerView's change animator is disabled to match the content update. Both Parchment arms in the current matrix configure a two-view cache and prefetch. The runner checks start and end coordinates, the sum of absolute per-frame changes in scroll offset, reversal turning point and update count for each pair. Immediate jumps contribute their change of logical offset, even though intermediate cards are skipped. A circular seam uses the shortest wrapped offset change. Each activity also verifies visible IDs and rectangles against the common geometry, clip coverage at both carousel rows, applied content changes and settled page boundaries. The runner saves both raw rows for every attempt. A missing frame duration or deadline, a dropped callback or too few frames triggers up to two retries of the entire pair in the same order. Geometry mismatches and application errors fail the pair immediately. The runner exits with a nonzero status when a required pair has no valid attempt. Use rows with a nonnegative iteration and `comparable=true` for summaries and retain the failed attempts for audit. Paired results require at least 24 reported frames for each 48-callback drag, 12 for 24 visible changes, eight for 16 jumps, five during a native fling, or one for a single-operation probe. Review every row's `comparable` flag before drawing timing conclusions.

For the five-card operation probes, use a separate run. These single-frame trials measure operation counts. Percentiles from one frame have limited meaning.

```sh
python3 scripts/scroll_benchmark.py --serial SERIAL --apk /tmp/parchment-benchmark-candidate.apk --label candidate --scene list --workload short --workload singleChange --output candidate-operations.jsonl
```

### Touch-dispatch workloads

`touchDrag` moves a list 96 px. `touchReverse` moves a list or carousel 96 px forward and 96 px back. `nestedTouchReverse` targets the lower of two independently populated carousels inside a vertical `ScrollView`. The sibling stays visible and the parent has vertical scroll range. Each workload uses a touchscreen `MotionEvent` stream delivered to the view hierarchy once per movement frame. The nested workload dispatches at the scroll parent so interception and coordinate translation take their normal paths.

Before timing, the trial presses down, crosses the device’s touch slop, measures the actual content displacement and drags back to its starting offset while keeping the pointer down. Each measured leg contains sixteen 6 px moves. A stationary 250 ms hold before lifting suppresses a velocity-driven fling. The runner checks the turning point, total travel and ending offset. For the nested trial it also requires zero cumulative travel for the sibling and parent.

```sh
python3 scripts/scroll_benchmark.py --serial SERIAL --apk /tmp/parchment-benchmark-candidate.apk --label touch-list --scene list --workload touchDrag --workload touchReverse --output touch-list.jsonl
python3 scripts/scroll_benchmark.py --serial SERIAL --apk /tmp/parchment-benchmark-candidate.apk --label touch-carousel --scene carousel --workload touchReverse --workload nestedTouchReverse --output touch-carousel.jsonl
```

These trials exercise in-process gesture recognition, touch dispatch, layout and window rendering. Input starts in a Choreographer callback. Hardware sampling, system input delivery and finger-to-display latency require separate measurements. The scripted `steady` and `reverse` workloads continue to exercise explicit scroll commands. Keep their results in separate comparisons.

### Page-holder carousel control

Use `--control page` to compare the circular GridPatternView with a horizontal RecyclerView using a PagerSnapHelper and one holder per three-card page. Both controls bind the same cards and labels. The page adapter uses a payload to bind an individual changed card. This control supports the carousel’s steady, reversal, visible-change and deep-jump workloads.

```sh
python3 scripts/scroll_benchmark.py --serial SERIAL --apk /tmp/parchment-benchmark-candidate.apk --label candidate --control page --cache-size 6 --workload jump --output candidate-page-jump.jsonl
```

`--cache-size` sets the candidate Parchment position cache in individual cards. Its benchmark default is two. The 2.3.0 baseline has a fixed capacity of zero. RecyclerView retains its default page cache. After the timing interval, each trial counts attached cards, detached bound cards and cards in typed scrap. Add `attached`, `bound_cards` and `scrap_cards` to compare settled retention. Page wrappers and byte sizes are outside these counts. The runner also checks that three visible tiles expose individually labeled, screen-reader-focusable accessibility nodes and that every page wrapper is excluded from accessibility.

## Reading the results

The window records Android FrameMetrics on a dedicated thread. The measurement interval excludes activity startup and warmup. `p50_ms`, `p95_ms` and `p99_ms` describe the measured window frames' total durations. A frame misses its deadline when its total duration exceeds Android's deadline for that frame. The positive-overrun percentiles include zero for frames that meet their deadline. Trials with dropped timing reports are flagged. The row counters track new card instances, binds, child measurements and child layouts. Android can deliver different numbers of frames for the same work. Compare matched pairs and keep emulator and physical-hardware measurements separate. [Android FrameMetrics](https://developer.android.com/reference/android/view/FrameMetrics)

## Feature comparison

| Area | Parchment (3.0.0 and `main`) | RecyclerView 1.4.0 |
| --- | --- | --- |
| Scrolling layouts | Built-in lists, grids, repeating tile patterns, circular scrolling, snap modes, paired parallax, masonry, justified rows, and masked carousel | Linear, grid and staggered grids, replaceable layout managers and snap helpers |
| List changes | Range and payload notifications, stable-ID snapshots, retained unchanged windows. A visible regroup can rebuild the window. | Adapter notifications and DiffUtil with caller-defined identity and individual edit operations |
| Prefetch | `3.0.0`: single-pass per-widget frame-budgeted adjacent prefetch. `main`: 5-stage resumable prefetch (`S0`–`S4`: data preparation, view creation, binding, measurement, and optional API 29+ `RenderNode` display-list warmup) with `StagedAdapter` and `TypedViewFactory`, background `AsyncPoolWarmer`, 3-state drag Kalman filter + fling physics trajectory prediction with reversal hysteresis, concentric working ranges (`WorkingRangeSpec` / `OnWorkingRangeListener`), per-widget frame deadline budget, and automatic thermal clamping | Prioritizes requests across widgets and can prefetch nested RecyclerViews |
| Nested scrolling | Platform drag and fling handoff, with per-frame settling consumption through the optional AndroidX bridge | Built-in typed nested scrolling during touch and settling |
| Animations and gestures | Opt-in insert, move, remove and change transitions plus drag and swipe callbacks with accessibility actions | Replaceable ItemAnimator, pre-layout animation support and ItemTouchHelper |
| Composition | `SectionAdapter` reserves a fixed view-type capacity and supports `StableIdMode.NONE` (positional), `StableIdMode.SHARED` (globally unique 64-bit IDs), `StableIdMode.ISOLATED` (persistent section keys with signed 32-bit child IDs), `ViewTypeMode.ISOLATED` (default), and opt-in `ViewTypeMode.SHARED`. | `ConcatAdapter` supports positional, shared, and isolated stable IDs plus isolated or opt-in shared view types |

For a full refresh or restored state, adapters implementing `StableIdLookup` can resolve a moved or missing stable ID through their index. Other stable-ID adapters may scan their rows on the UI thread. Granular updates carry position mappings. The timed content-update workload uses granular notifications for both current implementations. The optional pattern manager lets applications keep their existing RecyclerView adapter, pool and item animator while using finite Parchment tile geometry. [AndroidX integration](../recyclerview/README.md) · [AndroidX RecyclerView 1.4.0 source](https://dl.google.com/dl/android/maven2/androidx/recyclerview/recyclerview/1.4.0/recyclerview-1.4.0-sources.jar)

### Variable-row pixel jumps

`VariableExtentBenchmarkInstrumentedTest` mounts 4,096 identical variable-height
rows on Parchment's measured path, its exact-size index and AndroidX
LinearLayoutManager. It checks each visible row's position and rectangle against
the same pixel oracle. Three rounds rotate execution order. The first 48,013 px
jump builds the index, followed by a reverse jump and a repeat of the forward
jump. Run on a connected test device with:

```sh
./gradlew :library:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=mobi.parchment.widget.adapterview.VariableExtentBenchmarkInstrumentedTest
adb logcat -d -s ParchmentExtentBench:I
```

Each JSON log entry records binds, creates, measures, size-metadata reads, UI
thread CPU nanoseconds and elapsed nanoseconds for the synchronous scroll call.
Initialization, geometry assertions and logging are outside the timed interval.
Times describe that run. The test gates geometry and operation counts.

### Finite RecyclerView pattern parity

`PatternRecyclerParityInstrumentedTest` runs the same finite two-column square
pattern through GridPatternView, the optional PatternLayoutManager, and AndroidX
GridLayoutManager. It checks every visible label and rectangle after small moves inside a tile,
boundary crossings in both directions, reversals and a 48,000 px jump. Twelve
trials rotate all six execution orders, recording wall and UI-thread time for
each operation together with bind counts. It also flings the optional host through
PatternSnapHelper and waits for its target group to settle at the padded start.

```sh
./gradlew :library:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=mobi.parchment.widget.adapterview.PatternRecyclerParityInstrumentedTest
adb logcat -d -s ParchmentPatternBench:I
```

For the reconstructed styled-listing count and preparation experiments, run
the original fixture entry points through the current host capture:

```sh
python3 scripts/run_styled_fixture.py /tmp/styled-paired/work/scripts/paired_styled_prefetch.py \
  --serial "$SERIAL" --apk /tmp/styled-paired/final-paired.apk \
  --output /tmp/count.samples.jsonl --warmups 1 --repetitions 8
python3 scripts/run_styled_fixture.py /tmp/styled-prepared/work/scripts/prepared_styled.py \
  --serial "$SERIAL" --apk /tmp/styled-prepared/final-prepared.apk \
  --output /tmp/prepared.samples.jsonl --warmups 1 --repetitions 8
```

The wrapper uses the original APK, comparison, arm ordering, extras and output
schema. The current host waits for a unique marker on its live log stream before
launching each trial. Use a new output path on each run.

## Expanded release benchmark suite

The expanded release suite compares **candidate (`:library`)**, **released Parchment `3.0.0` (`-PbenchmarkTrack=baseline-3.0.0 -PbenchmarkAar=...`, or legacy `2.4.0` via `-PbenchmarkBaseline -PbenchmarkAar=...`)**, and an **equally provisioned AndroidX `RecyclerView` 1.4.0 control** on ten matched tasks plus content, locale, and accessibility variants. Every trial fixes item content, visual layout, cache size (`2`), prefetch budget (`1`), target SDK, accessibility semantics, and total travel distance, alternates execution order across iterations (`orderIndex`), separates `cold` from `warm` runs, and executes geometry, focus, accessibility, and settle parity checks alongside timings.

| Workload ID | Measured behavior |
| --- | --- |
| `drag-reversal` | Real `MotionEvent` touchscreen drag forward (`96 px`) and rapid reversal back to origin (`192 px` total travel). |
| `fling-snap` | Matched fling velocity across platform scrollers settling cleanly onto an exact item boundary. |
| `edge-stretch` | Outward leading-edge overscroll pull at offset `0` (`OVER_SCROLL_ALWAYS`) with stretch engagement, release, and pinned geometry. |
| `paged-release` | Horizontal full-viewport paging (`240 px` pages): drag past threshold, release to page `1`, and return cleanly to page `0`. |
| `parallax-continuous` | Paired foreground list (`64 px` cards) over continuous background strip (`96 px` scenes) across forward and reverse travel. |
| `scene-handoff` | Paired foreground list over isolated single-scene background (`Presentation.ONE_SCENE`, `handoff=0.5`) across scene boundaries. |
| `resize-lane-boundary` | Adaptive vertical grid resizing across the density-exact `2 <-> 3` lane pixel threshold (`415 px <-> 416 px` at `160 dpi`; `1092 px <-> 1093 px` at `420 dpi` Pixel 8 density) while verifying real `findFocus()` preservation on the anchored stable item ID across resizes. |
| `sticky-headers-mutation` | Sectioned vertical list with pinned headers derived from actual visible adapter items, live insert/update/remove mutations verified directly in the scroll host, heading accessibility (`isHeading()`), and section handoff. |
| `nested-carousels` | Outer vertical list of horizontal carousels verifying independent horizontal offset retention (`shelf 0`, `shelf 1`, and scrolled `shelf 6`) across outer recycling (`ShelfStateStore` vs `LayoutManager.onSaveInstanceState`). |
| `variable-height-jump` | `4,096` variable-height rows with `48,013 px` forward/reverse jumps, `+13 px` stale-extent contradiction injected at the dynamically computed destination row per `(contentProfile, fontScale)`, and generation repair verified against an exact pixel oracle (`RecyclerView` ignores Parchment metadata phases and records `metadataReads=0`). |

Content, locale, and accessibility variants exercise identical fixtures with `variable-text` descriptions (mixed Latin and Arabic), `LAYOUT_DIRECTION_RTL` mirroring, and `fontScale = 1.5f` / `2.0f` (with real `TypedValue.COMPLEX_UNIT_SP` scaling and host-level `CollectionInfo` / scroll-action checks).

### Environment separation and telemetry schema

Every JSONL record includes `environment` (`host-jvm`, `emulator`, or `physical-hardware`), `deviceModel`, `sdkInt`, `targetSdk`, `refreshRateHz`, `animationScale`, `thermalStatus` (API 29+ `PowerManager.getCurrentThermalStatus()`), `motionMode`, `runKind` (`cold` or `warm`), `iteration`, `orderIndex`, `artifactTrack`, work counts (`creates`, `binds`, `measures`, `layouts`, `invalidations`), real memory & allocation counters (`heapUsedBytes`, `allocatedBytes` via `ThreadMXBean` on host JVM or `art.gc.bytes-allocated` on ART, nullable `allocations`, and `pssKb` on Android), timing (`p50Ms`, `p95Ms`, `p99Ms`, `overrunCount`, `droppedFrames`, `inputToVisibleMs`, `timeToSettleMs`), and parity flags (`geometryParity`, `focusParity`, `accessibilityParity`, `settled`). On Android devices and emulators, `BenchmarkActivity` `suite_mode` drives every workload asynchronously one `Choreographer` frame per step and captures real window `FrameMetrics` across the measured frames (failing fast if zero frames are recorded).

On `host-jvm` (Robolectric), Android-only hardware metrics (`p50Ms`, `p95Ms`, `p99Ms`, `overrunCount`, `droppedFrames`, `refreshRateHz`, `animationScale`, `thermalStatus`, `pssKb`) are explicitly `null` and never fabricated; `benchmark/scripts/suite.py validate` rejects any host-JVM record containing non-null hardware frame, animation scale, or PSS values, and rejects Android records missing `FrameMetrics` or violating `motionMode` / `animationScale` policy. Smoothness conclusions require real 60 Hz and 120 Hz Android hardware captures.

The current comparative results — **1,480 validated trials** with **0 errors, 0 capability waivers, and 100% G/F/A/S parity** across **host-JVM** (`540` trials) alongside **physical Pixel 8 (Android 17 / API 37, `thermal=NONE`, 0 dropped FrameMetrics reports) 60 Hz** (`400` trials) and **120 Hz** (`540` trials, including all 7 variable-text, RTL, and 1.5x/2.0x font release axes) real-motion captures comparing post-`14.5` `candidate`, released `baseline-3.0.0`, and matched `RecyclerView` 1.4.0 controls (with emulator slots explicitly marked pending) — are stored in [results/release-suite/README.md](results/release-suite/README.md).

### Physical Pixel 8 highlights (`candidate` vs `baseline-3.0.0` vs `RecyclerView 1.4.0`)

All medians from `N=5` counterbalanced trials per scenario (`thermal=NONE`, `0` dropped reports, `0` median overruns for `candidate` across every 120 Hz cold/warm workload and every 60 Hz warm workload):

| Pixel 8 slice | Metric | `baseline-3.0.0` | `candidate` (post-`14.5`) | Delta vs `3.0.0` | `RecyclerView 1.4.0` |
| --- | --- | ---: | ---: | ---: | ---: |
| 120 Hz `variable-height-jump` (warm, fixed/LTR/1.0x) | P95 / P99 ms (overruns) | 21.60 / 21.60 (1) | **5.24 / 5.24 (0)** | **-75.7%** | 45.89 / 45.89 (6) |
| 120 Hz `variable-height-jump` (cold, fixed/LTR/1.0x) | P95 / P99 ms (overruns) | 27.69 / 27.69 (1) | **5.35 / 5.35 (0)** | **-80.7%** | 44.38 / 44.38 (4) |
| 120 Hz `variable-height-jump` (warm, fixed/LTR/1.0x) | Binds / Measures / Layouts | 1,023 / 1,017 / 44 | **42 / 40 / 37** | **-95.9% / -96.1% / -15.9%** | 5,868 / 5,877 / 5,877 |
| 120 Hz `variable-height-jump` (warm, var-text/2.0x) | P95 / P99 ms (PSS KiB) | 35.83 / 35.83 (164,155) | **6.13 / 6.13 (162,060)** | **-82.9% (-1.3% PSS)** | 65.78 / 65.78 (161,812) |
| 60 Hz `variable-height-jump` (warm, fixed/LTR/1.0x) | P95 ms (overruns) | 27.98 (1) | **10.11 (0)** | **-63.9%** | 41.76 (5) |
| 120 Hz `sticky-headers-mutation` (cold) | P95 / P99 ms (inval) | 7.61 / 16.33 (45) | **5.94 / 6.95 (30)** | **-21.9% / -57.4% (-33.3%)** | 9.09 / 14.40 (37) |
| 120 Hz `sticky-headers-mutation` (warm, var-text/1.5x) | Measures / Layouts / Inval | 26 / 43 / 37 | **13 / 36 / 28** | **-50.0% / -16.3% / -24.3%** | 27 / 36 / 37 |
| 120 Hz `nested-carousels` (warm) | Binds / Layouts / Inval | 104 / 89 / 34 | **83 / 72 / 24** | **-20.2% / -19.1% / -29.4%** | 53 / 47 / 19 |
| 120 Hz `resize-lane-boundary` (warm) | P50 / P95 ms | 4.31 / 5.12 | **4.20 / 5.46** | **-2.6% / +6.6%** | 3.99 / 5.98 |
| 120 Hz `scene-handoff` (cold / warm) | P99 ms (inval) | 12.48 (74) / 6.31 (72) | **9.39 (25) / 6.20 (22)** | **-24.8% (-66.2%) / -1.7% (-69.4%)** | 14.99 (73) / 8.44 (72) |
| 120 Hz `drag-reversal` (warm, all 5 axes) | Invalidations | 34 | **6** | **-82.4%** | 51 |
| 120 Hz `paged-release` (warm, fixed & RTL) | Invalidations | 39 | **10** | **-74.4%** | 123 |

### Reproducing the host-JVM comparative suite (Robolectric)

```sh
# 1. Capture counterbalanced candidate vs RecyclerView control (5 iterations)
./gradlew --no-daemon :benchmark:testDebugUnitTest \
  --tests mobi.parchment.benchmark.ReleaseSuiteExportTest \
  -PbenchmarkSuiteOutput="$(pwd)/benchmark/results/release-suite/host-jvm-candidate-and-recycler.jsonl" \
  -PbenchmarkSuiteIterations=5 --rerun-tasks

# 2. Capture counterbalanced released 3.0.0 baseline vs RecyclerView control
#    (use -PbenchmarkBaseline -PbenchmarkAar=/path/to/parchment-2.4.0.aar for legacy 2.4.0)
./gradlew --no-daemon -PbenchmarkTrack=baseline-3.0.0 \
  -PbenchmarkAar=/absolute/path/to/parchment-3.0.0.aar \
  :benchmark:testDebugUnitTest \
  --tests mobi.parchment.benchmark.ReleaseSuiteExportTest \
  -PbenchmarkSuiteOutput="$(pwd)/benchmark/results/release-suite/host-jvm-baseline-3.0.0.jsonl" \
  -PbenchmarkSuiteIterations=5 --rerun-tasks

# 3. Validate hardware honesty, parity, and counterbalanced order, and render tables
python3 benchmark/scripts/suite.py validate \
  benchmark/results/release-suite/host-jvm-candidate-and-recycler.jsonl \
  benchmark/results/release-suite/host-jvm-baseline-3.0.0.jsonl
python3 benchmark/scripts/suite.py analyze \
  benchmark/results/release-suite/host-jvm-candidate-and-recycler.jsonl \
  benchmark/results/release-suite/host-jvm-baseline-3.0.0.jsonl \
  --markdown-out benchmark/results/release-suite/README.md \
  --json-out benchmark/results/release-suite/summary.json --strict
```

### Reproducing Android emulator and physical 60 Hz / 120 Hz device runs

Build both release APKs (candidate and released `3.0.0` baseline):

```sh
./gradlew --no-daemon :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/benchmark-candidate-release.apk

./gradlew --no-daemon -PbenchmarkTrack=baseline-3.0.0 \
  -PbenchmarkAar=/absolute/path/to/parchment-3.0.0.aar \
  :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/benchmark-baseline-3.0.0-release.apk
```

Run the **deterministic animations-off CI emulator suite** (`animationScale=0.0`) separately from the **real-motion emulator suite** (`animationScale=1.0`):

```sh
# Deterministic CI emulator run (animations disabled, parity & work verification only)
python3 benchmark/scripts/suite.py run-android \
  --serial emulator-5554 \
  --candidate-apk /tmp/benchmark-candidate-release.apk \
  --baseline-apk /tmp/benchmark-baseline-3.0.0-release.apk \
  --baseline-track baseline-3.0.0 \
  --motion-mode ci-deterministic \
  --iterations 3 \
  --output benchmark/results/release-suite/emulator-ci-deterministic.jsonl

# Real-motion emulator run (animationScale=1.0 enabled, restored automatically on exit; pass --release-axes for the 7 release axis scenarios or --include-axes for the full matrix)
python3 benchmark/scripts/suite.py run-android \
  --serial emulator-5554 \
  --candidate-apk /tmp/benchmark-candidate-release.apk \
  --baseline-apk /tmp/benchmark-baseline-3.0.0-release.apk \
  --baseline-track baseline-3.0.0 \
  --motion-mode real-motion \
  --release-axes \
  --iterations 5 \
  --output benchmark/results/release-suite/emulator-real-motion.jsonl
```

Run on **physical 60 Hz and 120 Hz Android devices** (preflight verifies the screen is awake and unlocked, `--refresh-rate` locks and restores `peak_refresh_rate` / `min_refresh_rate` while checking every trial's observed display rate, and thermal state is recorded via `PowerManager.getCurrentThermalStatus()`). Running `--candidate-apk` and `--baseline-apk` in two paired passes installs and ART speed-compiles each APK once while pairing each build with a contemporaneous `recycler-control` (matching the `host-jvm` capture design):

```sh
# Physical 60 Hz paired passes (candidate vs recycler-control, then 3.0.0 baseline vs recycler-control)
python3 benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_60HZ" \
  --candidate-apk /tmp/benchmark-candidate-release.apk \
  --motion-mode real-motion \
  --refresh-rate 60 \
  --iterations 5 \
  --output benchmark/results/release-suite/physical-60hz-candidate-and-recycler.jsonl

python3 benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_60HZ" \
  --baseline-apk /tmp/benchmark-baseline-3.0.0-release.apk \
  --baseline-track baseline-3.0.0 \
  --motion-mode real-motion \
  --refresh-rate 60 \
  --iterations 5 \
  --output benchmark/results/release-suite/physical-60hz-baseline-3.0.0.jsonl

# Physical 120 Hz paired passes with --release-axes (Pixel 8 locked to 120 Hz, 270 trials per pass)
python3 benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_120HZ" \
  --candidate-apk /tmp/benchmark-candidate-release.apk \
  --motion-mode real-motion \
  --refresh-rate 120 \
  --release-axes \
  --iterations 5 \
  --output benchmark/results/release-suite/physical-120hz-candidate-and-recycler.jsonl

python3 benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_120HZ" \
  --baseline-apk /tmp/benchmark-baseline-3.0.0-release.apk \
  --baseline-track baseline-3.0.0 \
  --motion-mode real-motion \
  --refresh-rate 120 \
  --release-axes \
  --iterations 5 \
  --output benchmark/results/release-suite/physical-120hz-baseline-3.0.0.jsonl

# Validate and render combined report (keeping all 5 hardware slots strictly separated)
python3 benchmark/scripts/suite.py analyze \
  benchmark/results/release-suite/host-jvm-candidate-and-recycler.jsonl \
  benchmark/results/release-suite/host-jvm-baseline-3.0.0.jsonl \
  benchmark/results/release-suite/physical-60hz-candidate-and-recycler.jsonl \
  benchmark/results/release-suite/physical-60hz-baseline-3.0.0.jsonl \
  benchmark/results/release-suite/physical-120hz-candidate-and-recycler.jsonl \
  benchmark/results/release-suite/physical-120hz-baseline-3.0.0.jsonl \
  --markdown-out benchmark/results/release-suite/README.md \
  --json-out benchmark/results/release-suite/summary.json --strict
```

