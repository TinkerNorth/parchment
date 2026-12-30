# Scrolling benchmark

The benchmark application compares Parchment with AndroidX RecyclerView 1.4.0. It runs on Android 12 (API 31) or newer and has a non-debuggable, shell-profileable release build. Its local debug signing key allows installation on a test device. The benchmark packages RecyclerView, and the library’s instrumented tests use it as a behavioral control. Parchment’s release AAR has no RecyclerView dependency.

## Running

Run commands from the repository root with Python 3.11+. Choose the comparison
before building. The two baselines below have different provenance.

| Question | Inputs and instructions |
| --- | --- |
| How does the current checkout compare with the published 3.1.0 AAR? | [Release suite commands](#comparing-the-published-310-aar) with `baseline-3.1.0`, the source candidate and a RecyclerView control for each build. [Workloads](#expanded-release-benchmark-suite) |
| What changed since commit `a97c02cb`? | [Offline host capture](#offline-host-capture) and [regression gates](#regression-gates) against the checked-in snapshot. The snapshot has no Android trials. |
| How do the 3.2 preview workloads behave on a phone or TV? | [Build both APKs and capture the six scenarios](scripts/bench32.md). These workloads use source candidates. |
| Did a hot path start allocating? | [Standalone JVM allocation gate](allocation/README.md) for fourteen paths with escape analysis disabled. |

Keep raw observations, hashes and reports together outside the checkout.
The [results index](results/README.md) links to earlier measurements. Those
figures describe the revisions and devices named in each report.

### Trial IDs and diagnostics

The runners generate a random public ID for each launch. The Android
extra named `token` carries this ID to the two benchmark apps. Logcat and
the result records can contain the ID. Never supply credentials or personal
data. For a manual launch, use 1 to 80 ASCII letters, digits, underscores,
periods or hyphens.

For recognized IDs, failure markers use `FAILED <id> <stage>`. The stage
indicates setup, input injection (`inject`), frame processing or reporting.
An invalid ID produces a fixed diagnostic without a trial marker. A completed
run can still yield an invalid measurement. Check `scenarioValid` and
`validationDetail` on results that include them.
When investigating a failure, inspect the affected stage on the dedicated
test device. Keep unrelated device logs out of shared reports.

## Earlier scrolling experiments

The [entering-shelf experiment](results/shelf-entry/README.md) measures when native and RecyclerView horizontal shelves bind their first cards as a common parent scrolls them into view.

The [input, window reuse and styled-layout comparison](results/pixel-8/input-and-window/README.md) reports matched Pixel 8 release workloads, independently injected gestures and actual compositor presentation. It includes the baseline, candidate and RecyclerView controls with replayable samples. A dedicated 60 Hz emulator exercised the subsequent fractional-input fixes with the same two engines. [Emulator release verification](results/emulator-input-and-window/README.md)

The [reuse and preparation comparison](results/pixel-8/recycler-and-input/README.md) records before-and-after Pixel 8 frame times, touch dispatch, prepared text and the cost of long pixel scrolls through variable rows and finite grids. The [earlier runs](results/pixel-8/recycler-and-input/earlier-runs.md) include the emulator controls for those experiments. The [physical Pixel 8 measurements](results/pixel-8/README.md) cover 120 Hz scrolling, heavy text cards, display presentation and foreground memory. The [tile virtualization results](results/visible-tiles/README.md) compare the earlier tile changes with their preceding main branch and two RecyclerView controls.

The [API 35 results](results/README.md#build-and-device) include the measured
pairs and warmups for the ordinary list and circular carousel. To replay the
2.3.0 comparison, build `:library:assembleRelease` at `7cd0772` in a separate
checkout. Use its `library/build/outputs/aar/library-release.aar` as the
baseline for the [historical build and run commands](https://github.com/TinkerNorth/parchment/blob/92cfb7a5afcb567c55c534e391060b3a3a56205b/benchmark/README.md).
Run those commands at the recorded candidate `1b6e369` for the original
runner. The merged revision `92cfb7a5` has the same benchmark app, 2.3.0
baseline adapter and library sources. Its Python runner adds motion checks.

The [published `7261291` comparisons](results/emulator-input-and-window/scroll.md#reproduce)
use the granular adapter in both APKs.

In the current checkout, `-PbenchmarkBaseline` selects `baseline-2.4.0`.
Supply the 2.4.0 release AAR for the first build. The second build uses the
current library sources unless you supply `-PbenchmarkAar=/absolute/path/to/candidate.aar`.

```sh
./gradlew -PbenchmarkBaseline -PbenchmarkAar=/absolute/path/to/parchment-2.4.0.aar :benchmark:assembleRelease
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

| Area | Parchment (3.1.0 and `main`) | RecyclerView 1.4.0 |
| --- | --- | --- |
| Scrolling layouts | Built-in lists, grids, repeating tile patterns, circular scrolling, snap modes, paired parallax, masonry, justified rows, and masked carousel | Linear, grid and staggered grids, replaceable layout managers and snap helpers |
| List changes | Range and payload notifications, stable-ID snapshots, retained unchanged windows. A visible regroup can rebuild the window. | Adapter notifications and DiffUtil with caller-defined identity and individual edit operations |
| Prefetch | Five-stage resumable prefetch (`S0`–`S4`: data preparation, view creation, binding, measurement, and optional API 29+ `RenderNode` display-list warmup) with `StagedAdapter` and `TypedViewFactory`, background `AsyncPoolWarmer`, 3-state drag Kalman filter + fling physics trajectory prediction with reversal hysteresis, concentric working ranges (`WorkingRangeSpec` / `OnWorkingRangeListener`), per-widget frame deadline budget, and automatic thermal clamping | Prioritizes requests across widgets and can prefetch nested RecyclerViews |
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

Compare `candidate` (`:library`) and `baseline-3.1.0` (the published core AAR)
against AndroidX RecyclerView 1.4.0 on ten tasks plus content, locale and
accessibility variants. The suite fixes content, visual layout, cache size
(two), prefetch budget (one), target SDK, accessibility semantics and travel.
It alternates execution order across iterations (`orderIndex`), separates
`cold` from `warm` runs and checks geometry, focus, accessibility and settlement.
The historical `baseline-3.0.0` and `baseline-2.4.0` tracks remain available.
`-PbenchmarkBaseline` selects only the legacy 2.4.0 track.

| Workload ID | Measured behavior |
| --- | --- |
| `drag-reversal` | Real `MotionEvent` touchscreen drag forward (`96 px`) and rapid reversal back to origin (`192 px` total travel). |
| `fling-snap` | Matched fling velocity across platform scrollers settling cleanly onto an exact item boundary. |
| `edge-stretch` | Outward leading-edge overscroll pull at offset `0` (`OVER_SCROLL_ALWAYS`) with stretch engagement, release, and pinned geometry. `edgePullCount` counts nonzero requests, including when animations are disabled. Older runs could count a request twice when Android delegated between pull methods. |
| `paged-release` | Horizontal full-viewport paging (`240 px` pages): drag past threshold, release to page `1`, and return cleanly to page `0`. |
| `parallax-continuous` | Paired foreground list (`64 px` cards) over continuous background strip (`96 px` scenes) across forward and reverse travel. |
| `scene-handoff` | Paired foreground list over isolated single-scene background (`Presentation.ONE_SCENE`, `handoff=0.5`) across scene boundaries. |
| `resize-lane-boundary` | Adaptive vertical grid resizing across the density-exact `2 <-> 3` lane pixel threshold (`415 px <-> 416 px` at `160 dpi`; `1092 px <-> 1093 px` at `420 dpi` Pixel 8 density) while verifying real `findFocus()` preservation on the anchored stable item ID across resizes. |
| `sticky-headers-mutation` | Sectioned vertical list with pinned headers derived from actual visible adapter items, live insert/update/remove mutations verified directly in the scroll host, heading accessibility (`isHeading()`), and section handoff. |
| `nested-carousels` | Outer vertical list of horizontal carousels verifying independent horizontal offset retention (`shelf 0`, `shelf 1`, and scrolled `shelf 6`) across outer recycling (`ShelfStateStore` vs `LayoutManager.onSaveInstanceState`). |
| `variable-height-jump` | `4,096` variable-height rows with `48,013 px` forward/reverse jumps, `+13 px` stale-extent contradiction injected at the dynamically computed destination row per `(contentProfile, fontScale)`, and generation repair verified against an exact pixel oracle (`RecyclerView` ignores Parchment metadata phases and records `metadataReads=0`). |

Content, locale, and accessibility variants exercise identical fixtures with `variable-text` descriptions (mixed Latin and Arabic), `LAYOUT_DIRECTION_RTL` mirroring, and `fontScale = 1.5f` / `2.0f` (with real `TypedValue.COMPLEX_UNIT_SP` scaling and host-level `CollectionInfo` / scroll-action checks).

For `variable-height-jump`, compare the first jump with stale metadata,
the return trip and the jump after repair separately. Parchment 2.4.0
rebuilt many rows in both directions before repair. Version 3.0.0 bounded
the return trip, so it reports `boundedExtentRecoverySupported=true`.
Version 3.1.0 also bounded the first jump. The host tests require 1 to 20
binds for each bounded jump and more than 100 for each historical linear
replay. Every track must recover within 20 binds after repair.

### Environment separation and telemetry schema

Each JSONL row identifies the environment (`host-jvm`, `emulator` or
`physical-hardware`), device model, SDKs, motion mode, run kind, iteration,
order and artifact track. New Android runs include `inputMode`. The work
counts cover creates, binds, measures, layouts and invalidations.
`geometryParity`, `focusParity`, `accessibilityParity` and `settled` make
up the G/F/A/S checks.

On Android, `BenchmarkActivity` drives the workload one `Choreographer`
frame per step. It collects window `FrameMetrics` and rejects trials with
no frames. The report includes P50, P95, P99, deadline overruns, dropped
reports, input-to-visible and settlement times, heap use and process PSS.
Review refresh rate, animation scale and thermal status with each result.

On Robolectric the Android frame metrics, refresh rate, animation scale,
thermal status and PSS are `null`. `suite.py validate` rejects populated
hardware measurements on the host, missing Android frame metrics and
inconsistent Android motion mode and animation scale. The host wall times
describe the test process.

`suite.py analyze` shows the median `allocatedBytes` per trial in each table.
A dash means there were no numeric samples. A zero delta means the sampled
counter recorded no increase. ART measures a process-wide delta in
`art.gc.bytes-allocated` and the host samples the current thread with
`ThreadMXBean`. Neither establishes zero allocations for a specific hot path.
Check each metric's `count` in the JSON report for partial coverage.

### Archived 3.0.0 comparison

The [1,480-trial report](results/release-suite/README.md) compares the
post-`15.2` candidate, `baseline-3.0.0` and their RecyclerView controls.
It covers 540 host trials and 400 physical 60 Hz and 540 physical 120 Hz
trials. The 120 Hz results include all seven extra release scenarios.
Both emulator slots were pending.

### Physical Pixel 8 highlights (`candidate` vs `baseline-3.0.0` vs `RecyclerView 1.4.0`)

All medians from `N=5` counterbalanced trials per scenario (`thermal=NONE`, `0` dropped reports, `0` median overruns for `candidate` across every 120 Hz cold/warm workload and every 60 Hz warm workload):

| Pixel 8 slice | Metric | `baseline-3.0.0` | `candidate` (post-`15.2`) | Delta vs `3.0.0` | `RecyclerView 1.4.0` |
| --- | --- | ---: | ---: | ---: | ---: |
| 120 Hz `variable-height-jump` (warm, fixed/LTR/1.0x) | P95 / P99 ms (overruns) | 21.64 / 21.64 (1) | **4.83 / 4.83 (0)** | **-77.7%** | 42.56 / 42.56 (6) |
| 120 Hz `variable-height-jump` (cold, fixed/LTR/1.0x) | P95 / P99 ms (overruns) | 26.70 / 26.70 (1) | **5.79 / 5.79 (0)** | **-78.3%** | 48.56 / 48.56 (4) |
| 120 Hz `variable-height-jump` (warm, fixed/LTR/1.0x) | Binds / Measures / Layouts | 1,023 / 1,017 / 44 | **39 / 39 / 39** | **-96.2% / -96.2% / -11.4%** | 5,868 / 5,877 / 5,877 |
| 120 Hz `variable-height-jump` (warm, var-text/2.0x) | P95 / P99 ms (PSS KiB) | 36.45 / 36.45 (160,873) | **5.46 / 5.46 (124,852)** | **-85.0% (-22.4% PSS)** | 63.50 / 63.50 (152,399) |
| 60 Hz `variable-height-jump` (warm, fixed/LTR/1.0x) | P95 ms (overruns) | 22.45 (1) | **9.03 (0)** | **-59.8%** | 44.24 (5) |
| 120 Hz `sticky-headers-mutation` (cold) | P95 / P99 ms (inval) | 5.61 / 13.49 (45) | **5.52 / 6.14 (30)** | **-1.5% / -54.5% (-33.3%)** | 10.02 / 14.61 (38) |
| 120 Hz `sticky-headers-mutation` (warm, var-text/1.5x) | Binds / Measures / Layouts / Inval | 31 / 26 / 43 / 37 | **27 / 21 / 36 / 28** | **-12.9% / -19.2% / -16.3% / -24.3%** | 24 / 27 / 36 / 38 |
| 120 Hz `nested-carousels` (warm) | Binds / Measures / Layouts / Inval | 104 / 57 / 89 / 34 | **64 / 48 / 54 / 21** | **-38.5% / -15.8% / -39.3% / -38.2%** | 53 / 47 / 47 / 19 |
| 120 Hz `resize-lane-boundary` (warm) | P50 / P95 ms (Binds / Measures) | 4.71 / 5.68 (6 / 36) | **4.24 / 4.57 (4 / 34)** | **-9.8% / -19.5% (-33.3% B)** | 3.87 / 4.45 (4 / 40) |
| 120 Hz `resize-lane-boundary` (cold) | P95 ms (Binds) | 20.35 (26) | **14.96 (20)** | **-26.5% (-23.1% B)** | 13.10 (20) |
| 120 Hz `parallax-continuous` (warm) | Binds / Measures / Inval | 8 / 4 / 96 | **7 / 2 / 22** | **-12.5% / -50.0% / -77.1%** | 9 / 12 / 96 |
| 120 Hz `scene-handoff` (cold) | P99 ms (inval) | 13.42 (74) | **8.62 (24)** | **-35.7% (-67.6%)** | 16.14 (73) |
| 120 Hz `drag-reversal` (warm, fixed/LTR/1.0x) | Invalidations | 34 | **6** | **-82.4%** | 51 |
| 120 Hz `paged-release` (warm, fixed/LTR/1.0x) | Invalidations | 39 | **9** | **-76.9%** | 124 |

## Phase 14 opt-in capabilities A/B suite

Because the Phase 14 capabilities are opt-in and inactive by default (`setTouchPredictionEnabled`, `parchment_cardCornerRadius` / `setCardCornerRadius` with `setHardwareShaderMaskingEnabled`, `BlurEffects.DownsampledBlur`, `setFlingLayerCachingEnabled`, `setHardwareBackgroundPlaneEnabled`, `AdpfWorkloadHintSink`, and `parchment-layout-compiler`), a dedicated **140-trial counterbalanced ABBA A/B suite** (`5` blocks × `4` trials = `10` Control + `10` Treatment per scenario after `1` warmup pair, `am force-stop` between trials, non-debuggable ART `speed`-compiled release APK on physical Pixel 8 at 120 Hz, `thermal=NONE` on all `140/140` trials) isolates each capability's exact real-hardware gain and resource trade-off. Full tables, IQRs, paired block deltas, and structural proofs are stored in [results/phase-14-ab/README.md](results/phase-14-ab/README.md).

| Capability scenario | Control vs Treatment highlight (Pixel 8, 120 Hz, `N=10/10`) | Structural proof & measured trade-offs |
| --- | --- | --- |
| `touch-prediction` | Batched history `117.50 -> 5` (**-95.7%**), callbacks/frame `1.00 -> 2.04` (**+104.4%**), event-to-draw P50 `6.453 -> 4.194 ms` (**-35.3%**), input P50 `0.776 -> 0.003 ms` (**-98.7%**), Frame Total P50 `4.293 -> 3.937 ms` (**-7.5%**), visual lead `+20.84 px` (`+10.44 ms` lag reduction) | `holdResidualPredictionPx = 0.0` (`10/10`), `0` overruns, `0` extra bytes. |
| `agsl-carousel-mask` | GPU P50 `1.382 -> 1.068 ms` (**-22.8%**), Draw P50 `0.119 -> 0.101 ms` (**-16.5%**), Frame Total P50 `4.701 -> 4.836 ms` (**+2.9%**, paired delta `+0.137 ms`) | `10/10` AGSL active, `0` overruns; `+22.2 MiB` (`+24.5%`) PSS and `+0.460 ms` command issue for sub-pixel SDF anti-aliasing. |
| `downsampled-blur` | GPU P50 `1.267 -> 0.963 ms` (**-22.4%**), Frame Total P95 `7.323 -> 7.062 ms` (**-4.5%**), PSS `110.8 -> 92.3 MiB` (**-16.7% / -18.5 MiB**) | `180/180` downsampled draws, `0` overruns, `0` dropped frames. |
| `fling-layer-cache` | Command Issue P50 `1.844 -> 0.618 ms` (**-62.9%** across `10/10` trials), raw median Frame Total P50 `5.624 -> 4.694 ms` (**-16.5%**), P95 `8.224 -> 7.371 ms` (**-10.4%**) | `peakCachedLayers = 8`, `postSettleCachedLayers = 0` (`10/10`); synchronous frame-1 promotion of all 8 cards incurs a 1-frame rasterization spike (`P99 = 17.831 ms`, `1` overrun, `+16.0 MiB` PSS) that shifted Mali into a queued GPU fence state in `4/10` trials (bimodal `GPU P50` `1.58–1.98 ms` in `6/10` trials vs `6.65–6.87 ms` in `4/10` trials). |
| `hwc-parallax-plane` | GPU P50 `1.767 -> 1.397 ms` (**-22.1%**), Command Issue P50 `1.835 -> 0.565 ms` (**-67.1%**), Frame Total P50 `5.500 -> 3.624 ms` (**-29.0%**), P95 `8.226 -> 5.645 ms` (**-30.6%**) | `10/10` live SurfaceFlinger `DEVICE` hardware overlay (`ParchmentParallaxPlane`); `+10.9 MiB` (`+7.9%`) PSS for double-buffered `HardwareBuffer` slots and a 1-frame tile-handoff tail spike (`1` median overrun across `9/10` trials, `P99 10.701 -> 13.052 ms`, `+24.3%`). |
| `adpf-workload-hints` | Cold-Burst P95 `13.232 -> 13.229 ms` (**-0.9%**, IQR spans zero), Cold-Burst Max `15.632 -> 14.478 ms` (**-1.8%**), Overall P50 `5.073 -> 5.147 ms` (`+1.5%`) | `80/80` live Android 17 Power HAL hints accepted (`RESULT_OK` `10/10`, `0` rate-limited); neutral within IQR on Pixel 8 where platform HWUI ADPF & touch boost already run. |
| `compiled-layout-factory` | Bulk Create CPU `175.11 -> 152.36 us/card` (**-12.2%**), Cold-Scroll `createView` Total CPU `47.44 -> 46.07 ms` (**-2.4%**), Cold-Scroll Allocated Bytes `-32 KiB` (**-2.4%**) | `20/20` automated 9-view structural & exact-pixel-dimension parity at Pixel 8 `420dpi` (`2.625x`). |

### Reproducing the Phase 14 opt-in A/B suite

Use a fresh directory so the runner can create its output and the analyzer
leaves the archived report intact.

For ADPF, the verifier compares each arm with its reported session state.
Every successful or rate-limited hint needs a dispatch, and the final result
must agree with the counters. Other HAL outcomes, including permission
denials, can account for the remaining dispatches. A control or an inactive
session must report zero dispatches and no last result. Both arms must scroll.

```sh
phase=$(mktemp -d)
./gradlew :benchmark:assembleRelease
python3 -B benchmark/scripts/phase14_ab.py run \
  --serial "$SERIAL_120HZ" \
  --apk benchmark/build/outputs/apk/release/benchmark-release.apk \
  --refresh-rate 120 --blocks 5 --warmup-pairs 1 \
  --output "$phase/trials.jsonl"
python3 -B benchmark/scripts/phase14_ab.py validate \
  --refresh-rate 120 "$phase/trials.jsonl"
python3 -B benchmark/scripts/phase14_ab.py analyze "$phase/trials.jsonl" \
  --markdown-out "$phase/report.md" --json-out "$phase/summary.json" --strict
```

## Offline host capture
The default test task runs `ReleaseSuiteSmokeTest` in both engine orders and checks parity and settlement. Pass `-PbenchmarkSuiteOutput` to include `ReleaseSuiteExportTest` and write a fresh JSONL file. The export task bypasses cached test results.


The [pre-overhaul snapshot](results/baselines/pre_overhaul_baseline.json)
records commit `a97c02cb` with `VERSION_NAME=3.1.0`. Run this comparison on
a clean checkout of the candidate with fresh build outputs. Keep the
checkout and revision unchanged through capture. The script reads the
current Git state and existing build products. It does not build them.

Use a machine with the Gradle distribution, dependencies and Robolectric
images cached, Android SDK 37, `d8`, `apkanalyzer`, the NDK and CMake for
`:adpf`, and the JDK 17 and 21 toolchains installed. The pinned Gradle
daemon uses JDK 21. For a matched comparison, the reference host is
`Darwin 27.2.0 (arm64)` and the first version line from `java -version`
must match `openjdk version "25.0.4.1" 2026-08-18`. Put that JDK on `PATH`
and make it visible to Gradle's toolchain discovery. The allocation process
must use the same JDK with `-XX:-DoEscapeAnalysis`. The default JDK 21
[allocation check](allocation/README.md) adds `-Xbatch` and cannot supply
the matched capture.

Run the following blocks in one shell, stopping on errors. Start with the
host tests. The export needs all five iterations and both tracks in a
single 270-row file. Run the full benchmark test task here because capture
also checks its JUnit XML. A filtered export replaces the other test reports.

```sh
evidence=$(mktemp -d)
echo "$evidence"
java -version
python3 -B -m unittest discover -s benchmark/scripts -p '*_test.py'
python3 -B benchmark/allocation/gate_test.py
python3 -B -m unittest discover -s scripts -p 'check_physical_pairs_test.py'

./gradlew --offline :benchmark:testDebugUnitTest --rerun \
  -PbenchmarkSuiteOutput="$evidence/host.jsonl" -PbenchmarkSuiteIterations=5 \
  :library:testDebugUnitTest --rerun \
  --tests '*CoreHotPathPerfTest' --tests '*TouchMoveHotPathProfileTest' \
  --tests '*Tv3DDeckCarouselPlaybackAndPerfTest' \
  :sample:assembleRelease :layout-compiler:jar :lint:jar
./gradlew --offline -p examples/compose \
  :parchment-compose-native:testDebugUnitTest --rerun --tests '*NativeHotPathPerfTest' \
  :parchment-compose-native:allocBenchmark -PallocationJavaVersion=25
cp benchmark/build/reports/allocation.json "$evidence/allocation.json"
```

Compile release metrics separately. Test and production compilations share
report filenames. Start without stale `build/compose-metrics` directories
under `compose-native` and `examples/compose/showcase`. Avoid running other
builds against this checkout until capture finishes.

```sh
./gradlew --offline -p examples/compose -PparchmentComposeMetrics=true \
  :parchment-compose-native:compileReleaseKotlin --rerun \
  :parchment-compose-native:assembleRelease \
  :showcase:compileReleaseKotlin --rerun :showcase:assembleRelease
python3 -B scripts/verify_r8_consumers.py --offline --output "$evidence/consumer"
python3 -B benchmark/scripts/capture_baseline.py \
  --consumer "$evidence/consumer/r8-consumer" \
  --allocation "$evidence/allocation.json" --host-suite "$evidence/host.jsonl" \
  --output "$evidence/candidate.json"
python3 -B benchmark/scripts/compare_baseline.py \
  benchmark/results/baselines/pre_overhaul_baseline.json "$evidence/candidate.json" \
  --markdown "$evidence/comparison.md" --json "$evidence/comparison.json"
```

`verify_r8_consumers.py` needs a **new** output directory. It stages six
AARs at its local fixture version (`0.0.0-compose-test`) and builds the
minified application offline. Pass its `r8-consumer` subdirectory to
`capture_baseline.py`. Keep the staged `-sources.jar` files alongside the
six fixture AARs in `consumer-maven`. Capture checks the source archives
against the checkout and the AAR contents against the matching project
releases under `build/outputs/aar`. For the sample, Showcase and consumer,
retain each release APK, R8 mapping and the compiled Java and Kotlin classes under
`build/intermediates`. Capture verifies the mapping body SHA-256 and the
mapping ID in each DEX. It uses `d8 --min-api 21` for standalone AAR
counts and attributes defined APK classes to their original owners with
`apkanalyzer` and the mappings.

## Regression gates

Read `comparison.md` for changes and `comparison.json` for every metric,
including passing host counters. Review the revision and working tree
state before attributing a result to a commit. Compare exits 0 for `PASS` or `WARN`,
1 for `FAIL` and 2 for invalid or incomparable inputs. A warning still
merits review. A percentage change from zero is undefined. Inspect the
absolute delta. `INFO` rows have no threshold.

| Evidence | What the comparison enforces |
| --- | --- |
| Module footprint | Current [budgets](../checks/budgets/footprint.json) for archive size, runtime dependencies, AAR DEX methods and native bytes by ABI. Standalone DEX bytes are diagnostic. |
| Minified consumer, sample and Showcase | Per APK, retained Parchment library DEX growth over 2% warns and over 5% fails. Whole APK and total DEX sizes are diagnostic. The consumer verifier also checks its own absolute DEX limits. |
| Compose compiler | For Compose Native and Showcase, zero unstable or runtime classes in the checked API, zero restartable non-skippable named composables and a clean metrics check. Showcase includes non-public declarations. |
| JUnit | Required test classes present and zero failures, errors or skips. |
| JVM probes | Six [optimized paths](allocation/README.md#allocation-limits) require a zero median. Peaks above 1 B/op warn and above 16 B/op fail. For every probe with a zero reference median, any growth in median or maximum fails. Other increases up to 16 B/op warn and larger increases fail. The stricter limit always applies. |
| Robolectric suite | Workloads, tracks, sample counts and minimum, median and maximum travel must match. Geometry, focus, accessibility and settlement must pass. Median and peak creates, binds, measures, layouts and invalidations cannot increase. Host timings, heap and aggregate allocated bytes are diagnostic. |

The comparison applies current limits to every candidate. Comparing the
pre-overhaul snapshot to itself reproduces its Compose check failure and
fails both allocation limits on each of the six optimized paths.

Host-only reports show Android as `NOT_CAPTURED`. For matched Android
comparisons, supply two [Android workload captures](scripts/bench32.md#comparable-runs)
or two measured Phase 14 ABBA files. A release-suite `suite.py` export uses
a different trial plan. Keep it out of the Android ABBA inputs.

## Comparing the published 3.1.0 AAR

Set `AAR_310` to the absolute path of `mobi.parchment:parchment:3.1.0`.
Verify its SHA-256 against the `parchment` entry in
[the upgrade pins](../checks/upgrade/check.py). The Gradle track labels
the supplied file. It cannot verify the Maven version of an arbitrary AAR.
Use one shell and a fresh destination for each experiment.

### Reproducing the host-JVM comparative suite (Robolectric)

```sh
runs=$(mktemp -d)
echo "$runs"
./gradlew :benchmark:testDebugUnitTest --rerun \
  --tests mobi.parchment.benchmark.ReleaseSuiteExportTest \
  -PbenchmarkSuiteOutput="$runs/host-candidate.jsonl" -PbenchmarkSuiteIterations=5
./gradlew -PbenchmarkTrack=baseline-3.1.0 -PbenchmarkAar="$AAR_310" \
  :benchmark:testDebugUnitTest --rerun \
  --tests mobi.parchment.benchmark.ReleaseSuiteExportTest \
  -PbenchmarkSuiteOutput="$runs/host-baseline-3.1.0.jsonl" -PbenchmarkSuiteIterations=5
python3 -B benchmark/scripts/suite.py validate \
  "$runs/host-candidate.jsonl" "$runs/host-baseline-3.1.0.jsonl"
python3 -B benchmark/scripts/suite.py analyze \
  "$runs/host-candidate.jsonl" "$runs/host-baseline-3.1.0.jsonl" \
  --markdown-out "$runs/host.md" --json-out "$runs/host.json" --strict
```

### Reproducing Android emulator and physical 60 Hz / 120 Hz device runs

Build both release APKs in the same checkout. Copy the candidate before
building the baseline because Gradle reuses the output path. If starting
here, set `runs=$(mktemp -d)` first.

```sh
./gradlew :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk "$runs/candidate.apk"
./gradlew -PbenchmarkTrack=baseline-3.1.0 -PbenchmarkAar="$AAR_310" \
  :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk "$runs/baseline-3.1.0.apk"
```

Use an explicit serial for an awake, unlocked test device. The runner
checks the current window input mode before starting. `--input-mode touch`
is the default and requires `mInTouchMode=true`. For `--input-mode dpad`
use the directional pad first so it reads `false`. This selects the
preflight check and records the mode. The release workloads still use
their own scripted gestures. For key-repeat traversal use
[the TV scenario](scripts/bench32.md#smoke-checks).

`suite.py run-android` installs and speed-compiles the selected APKs,
adjusts animation scales and, when `--refresh-rate` is given, requests
the peak and minimum refresh settings. It attempts to restore those settings
on exit. A failed run can leave a partial JSONL file. Preserve it and use a
new output path for the retry.

On an emulator keep `ci-deterministic` (animations off) separate from
`real-motion` (1×). Use these trials for parity, work counts and diagnosis.
Only physical captures can support hardware smoothness claims.

```sh
python3 -B benchmark/scripts/suite.py run-android \
  --serial "$EMULATOR_SERIAL" --input-mode touch \
  --candidate-apk "$runs/candidate.apk" \
  --baseline-apk "$runs/baseline-3.1.0.apk" --baseline-track baseline-3.1.0 \
  --motion-mode ci-deterministic --iterations 3 --output "$runs/emulator-ci.jsonl"
python3 -B benchmark/scripts/suite.py run-android \
  --serial "$EMULATOR_SERIAL" --input-mode touch \
  --candidate-apk "$runs/candidate.apk" \
  --baseline-apk "$runs/baseline-3.1.0.apk" --baseline-track baseline-3.1.0 \
  --motion-mode real-motion --release-axes --iterations 5 --output "$runs/emulator-motion.jsonl"
```

For each physical rate, run two passes with a separate RecyclerView control
in each APK. Keep orientation, power and device fixed. Save the revision,
commands and APK hashes independently. The first engine alternates by
iteration. Cold trials force-stop the app. Warm trials omit that step.

```sh
python3 -B benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_60HZ" --candidate-apk "$runs/candidate.apk" \
  --motion-mode real-motion --refresh-rate 60 --iterations 5 \
  --output "$runs/physical-60hz-candidate-and-recycler.jsonl"
python3 -B benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_60HZ" --baseline-apk "$runs/baseline-3.1.0.apk" \
  --baseline-track baseline-3.1.0 --motion-mode real-motion --refresh-rate 60 --iterations 5 \
  --output "$runs/physical-60hz-baseline-3.1.0.jsonl"

python3 -B benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_120HZ" --candidate-apk "$runs/candidate.apk" \
  --motion-mode real-motion --refresh-rate 120 --release-axes --iterations 5 \
  --output "$runs/physical-120hz-candidate-and-recycler.jsonl"
python3 -B benchmark/scripts/suite.py run-android \
  --serial "$SERIAL_120HZ" --baseline-apk "$runs/baseline-3.1.0.apk" \
  --baseline-track baseline-3.1.0 --motion-mode real-motion --refresh-rate 120 \
  --release-axes --iterations 5 --output "$runs/physical-120hz-baseline-3.1.0.jsonl"
```

### When a frame report is complete

The release suite and the paired scroll probes allow 160 ms for late
frame reports. The [3.2 drivers](scripts/bench32.md) allow 180 ms.
Each driver then removes the listener and waits for its message loop
to finish queued callbacks before reading any measurements. A timeout
or cancellation prevents publication. Android can still lose reports
before delivery. Keep the dropped-frame checks on every row.

The [activity tests](src/test/java/mobi/parchment/benchmark/BenchmarkActivityDrainTest.java)
hold a callback across shutdown, check both ends of the measured window
and verify that touch injection only reports success after publication.
An invalid duration or deadline inside the window fails the release
suite even if other reports are valid.

The [cache tests](src/test/java/mobi/parchment/benchmark/BenchmarkCacheReportTest.java)
compare foreground and background retention after a reversal and both
page implementations after a jump. Counts use cards. Each RecyclerView
page contains three cards. Through 3.1 the manager owns the two caches
directly. Newer managers delegate to a bound cache and scrap registry.
The probe counts every view type and leaves cached cards available
for the next request.

### Check the physical pairs before analysis

```sh
python3 -B scripts/check_physical_pairs.py --baseline-track baseline-3.1.0 --refresh-rate 60 \
  "$runs/physical-60hz-candidate-and-recycler.jsonl" "$runs/physical-60hz-baseline-3.1.0.jsonl"
python3 -B scripts/check_physical_pairs.py --baseline-track baseline-3.1.0 --refresh-rate 120 \
  --release-axes "$runs/physical-120hz-candidate-and-recycler.jsonl" "$runs/physical-120hz-baseline-3.1.0.jsonl"
python3 -B benchmark/scripts/suite.py analyze \
  "$runs/physical-60hz-candidate-and-recycler.jsonl" "$runs/physical-60hz-baseline-3.1.0.jsonl" \
  "$runs/physical-120hz-candidate-and-recycler.jsonl" "$runs/physical-120hz-baseline-3.1.0.jsonl" \
  --markdown-out "$runs/physical.md" --json-out "$runs/physical.json" --strict
```

The offline checker requires the exact five-iteration plan in file order.
There are 200 rows per pass at 60 Hz and 270 with the seven extra warm
scenarios at 120 Hz. For each step all four observations need equal pixel
travel, cache size two and prefetch count one. The verifier checks track
labels, reported APK hashes, model, fingerprint, SDKs, matching input mode,
real motion at 1×, parity, thermal status `NONE` and zero dropped FrameMetrics
reports. Deadline overruns remain valid observations. Display samples must
round unambiguously to the requested whole Hz. For example, 59.94 qualifies
for 60 and 90 fails for 120. Zero PSS or a zero median frame time fails
the physical check. Zero allocated bytes or overruns are valid observations.

The files cannot establish device identity, installed binaries or thermal
and refresh conditions between samples. Keep any failed runs and their
context. `suite.py analyze --strict` checks record validation and builds
the tables. It does not enforce the [regression gates](#regression-gates).

### Rebuild the archived 3.0.0 dashboard

The original captures predate `inputMode`. Verify the two physical pairs
and generate a separate dashboard with the current allocation columns.
Only the exact checked-in pairs still accept the old commands without
`--baseline-track`. The checker announces the archived track in that case.

```sh
archive=benchmark/results/release-suite
report=$(mktemp -d)
python3 -B scripts/check_physical_pairs.py --baseline-track baseline-3.0.0 --refresh-rate 60 \
  "$archive/physical-60hz-candidate-and-recycler.jsonl" "$archive/physical-60hz-baseline-3.0.0.jsonl"
python3 -B scripts/check_physical_pairs.py --baseline-track baseline-3.0.0 --refresh-rate 120 \
  --release-axes "$archive/physical-120hz-candidate-and-recycler.jsonl" "$archive/physical-120hz-baseline-3.0.0.jsonl"
python3 -B benchmark/scripts/suite.py analyze \
  "$archive/host-jvm-candidate-and-recycler.jsonl" "$archive/host-jvm-baseline-3.0.0.jsonl" \
  "$archive/physical-60hz-candidate-and-recycler.jsonl" "$archive/physical-60hz-baseline-3.0.0.jsonl" \
  "$archive/physical-120hz-candidate-and-recycler.jsonl" "$archive/physical-120hz-baseline-3.0.0.jsonl" \
  --markdown-out "$report/dashboard.md" --json-out "$report/summary.json" --strict
```
