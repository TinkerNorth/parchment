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

| Area | Parchment (2.4.0 and `main`) | RecyclerView 1.4.0 |
| --- | --- | --- |
| Scrolling layouts | Built-in lists, grids, repeating tile patterns, circular scrolling, snap modes, and paired parallax (plus masonry, justified rows, and masked carousel on `main`) | Linear, grid and staggered grids, replaceable layout managers and snap helpers |
| List changes | Range and payload notifications, stable-ID snapshots, retained unchanged windows. A visible regroup can rebuild the window. | Adapter notifications and DiffUtil with caller-defined identity and individual edit operations |
| Prefetch | Per-widget frame budget, one adjacent row or up to two patterned tiles, optional immutable preparation on an application executor | Prioritizes requests across widgets and can prefetch nested RecyclerViews |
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
