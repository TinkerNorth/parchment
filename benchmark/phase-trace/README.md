# Scroll input, presentation and styled layout controls

The phase probe runs against Android 16/API 36 or newer. It uses the window frame’s public `FRAME_TIMELINE_VSYNC_ID` to find the corresponding buffer from the benchmark activity in SurfaceFlinger FrameTimeline. A second join follows its display-frame token to the actual display-frame **end**. This measures compositor presentation of an application buffer. Panel scan-out and physical touchscreen sampling require additional hardware instrumentation.

## Retrieve the measured revisions

The published experiments reference exact commits from pull request 127. A clone containing only `main` after a squash merge may lack those intermediate commits and benchmark blobs. In a clone of TinkerNorth/parchment, fetch the retained GitHub pull request ref once before running the offline recipes.

```sh
git fetch origin refs/pull/127/head:refs/remotes/origin/parchment-benchmark-pr-127
```

## Reproduce the release applications

Use a full clone, the repository’s Android SDK and JDK, and a new output directory. The build uses AndroidX RecyclerView 1.4.0. The reference project is commit `72612918d2a66bc08c79b87699035aa36c6d6342`. The manifest pins the additional benchmark source blobs and the SHA-256 of each production AAR. The core patch captures the exact candidate used during the crossover. The second patch reconstructs the measuring application before the optional immutable-layout cache was added. The recipe verifies a hash over every ZIP entry name and its contents, allowing the release APK to use a different local debug signing key.

```sh
python3 benchmark/phase-trace/rebuild.py /tmp/scroll-phase-build --offline
```

The two `paired-*.apk` files have identical benchmark sources. The `layout-cache.apk` control uses the same candidate AAR. For measurements of new revisions, build a release AAR for each revision, then build the benchmark application with each AAR by passing `-PbenchmarkAar=/absolute/path/to/library-release.aar` to `:benchmark:assembleRelease`. Use the candidate source set for all revisions supporting the range, cache and prefetch APIs.

## Collect and summarize

Use one unlocked device at a fixed display refresh rate. The runner uses Android Studio’s Perfetto schema jars and JDK to decode traces locally. Set `STUDIO_CONTENTS` to the directory containing `jbr/Contents/Home` and `plugins/android/lib` if Android Studio is installed outside the default macOS path. Use a new path for every output file and trace directory.

```sh
python3 scripts/scroll_phases.py --serial SERIAL \
  --apk /tmp/scroll-phase-build/paired-base.apk \
  --candidate-apk /tmp/scroll-phase-build/paired-candidate.apk \
  --workload systemDrag --workload jump --workload touchDrag \
  --workload touchReverse --workload nestedTouchReverse \
  --workload change --workload payloadChange \
  --repetitions 4 --warmups 1 --output crossover.jsonl --traces /tmp/scroll-phase-traces
python3 scripts/scroll_phase_summary.py crossover.jsonl
```

Four arms cross the two builds with Parchment and RecyclerView. Four balanced orders put every arm in each ordinal position. Each arm receives a fresh process, a fresh activity and the same scripted scroll warmup. Installation changes trigger ART speed compilation. Each result records the APK hash, OS fingerprint, iteration, arm order and comparability checks. Every attempted block is retained. Use groups of four measured blocks for the complete crossover order. The summary excludes negative warmup iterations and reports the number of excluded measured trials. To repeat rejected block N in the same order, pass `--start-iteration N --warmups 0 --repetitions 1` and use new output paths. Retain both attempts.

* **Independent system input.** `systemDrag` runs an instrumentation producer on its own thread. It injects touchscreen MotionEvents into Android’s input dispatcher with a 47 ms programmed gap. The first MOVE crosses platform touch slop by six pixels. Sixteen subsequent steps move six pixels each. Six stationary events keep the pointer at its final location before UP. Source event time, arrival in the activity, drawn offset and actual presentation are recorded. For isolated input, the draw for each of the 17 MOVEs must reach the exact content offset observed immediately before the next MOVE, or the settled trial offset for the last MOVE. The first step and the remaining 96 px are summarized separately. A baseline that consumes extra slop can have different total travel under the identical pointer path. When the programmed interval is shorter than one refresh period, Android can group several injected moves into one delivered event. This mode records 17 requested moves, the number of delivered changing events, and the time from the last delivered changing event to the first actual presentation of the exact settled offset. It requires that the corresponding draw followed that event, that the display presented the endpoint before pointer-up and that the recorded travel reached it without a sampled reversal. Per-source-event latency is available only in the isolated-move control.
* **Frame-triggered drags.** The existing `touchDrag`, `touchReverse` and nested workloads prime both widgets to an equal offset. They dispatch a MOVE from a Choreographer callback and then hold the pointer for 250 ms. The start time is the benchmark’s widget dispatch. This omits the OS input queue. The analyzer finds the first distinct presented offset that matches each target, including a previous MOVE’s target arriving on a subsequent callback. A missing, repeated or ambiguous target stays unresolved. Activity frames and actual presentations during the hold have separate counts. Consecutive timestamps on the same display frame count once.
* **Styled jumps.** Sixteen explicit selections alternate between positions 900 and 60. Ordinals 0 and 1 are first visits within the trial. The next 14 revisit those destinations. Each ordinal records binds, creates, tile layout/measure calls, styled-binder wall and thread CPU time, and elapsed and CPU time in the selection call. Window frame layout/measure, draw, sync, GPU and total duration come from FrameMetrics. These timers overlap. Their sum has no timing interpretation. Geometry, individual accessibility labels and a post-trial render digest check both controls’ final output.
* **View retention and updates.** `--cache N` configures each engine’s requested item view cache. Use `--prefetch 0` to disable prediction in both engines when comparing capacities. RecyclerView can expand its effective cache when prefetch runs. The full-update control performs 24 full binds. The payload control updates the same revision and background color through each adapter’s partial binder, preserving the text and dimensions.
* **Immutable layout reuse.** Both engines can use the same adapter-level UI-thread LRU of completed styled layouts. It holds no Views. Capacity zero uses the same immutable builder on every bind. Capacity six can retain the six cards at the two destinations, independently of the view cache. The key includes position, content revision, pixel width and text style. A configuration change clears the cache. Each entry owns the layout’s private paint and immutable span snapshot. The original card path remains the benchmark default. The runner verifies the configured capacity, hit/build accounting and identical final pixels.

```sh
python3 scripts/scroll_phases.py --serial SERIAL --apk /tmp/scroll-phase-build/layout-cache.apk \
  --layout-cache-crossover 6 --workload jump --cache 2 --prefetch 1 \
  --repetitions 4 --warmups 1 --output layout-cache.jsonl
python3 scripts/scroll_phase_summary.py layout-cache.jsonl
```

## Timing data

FrameMetrics reports elapsed window-rendering stages. Its total duration covers rendering and submission to the display subsystem. The GPU stage has its own duration. The UI-thread CPU measurements use `Debug.threadCpuTimeNanos()` around the styled binder or selection call, and their wall intervals use `System.nanoTime()`. A gesture’s presentation interval ends separately at the traced SurfaceFlinger display-frame end. [Window sampler](../src/main/java/mobi/parchment/benchmark/FrameSamples.java) · [Selection and draw probe](../src/main/java/mobi/parchment/benchmark/PhaseProbe.java) · [Styled binder timers](../src/main/java/mobi/parchment/benchmark/Cards.java) · [Compositor trace decoder](Decode.java) · [Frame join and target attribution](../../scripts/scroll_phases.py)

Each phase record is an array. Timestamps and durations use nanoseconds, and coordinates refer to content pixels. Each Java record is logged after the measured interval and read through the benchmark’s live token-filtered log stream.

| Record | Fields in order |
| --- | --- |
| `phase.action` | Ordinal, source time in boottime, intended target offset (−1 for external input), pre-dispatch offset, observed dispatch time in boottime |
| `phase.draw` | Window callback time in monotonic time, drawn content offset, most recently received action ordinal |
| `phase.frame` | Actual vsync timestamp, surface frame token, intended vsync timestamp, total duration, deadline, layout/measure, draw, sync, command issue, GPU, unknown delay |
| `phase.surface` (public archive) | Trial-local surface token, actual display-frame end relative to trial origin. A dropped app buffer has a null value. An unresolvable join has the value `"unresolved"`. |
| `phase.ordinal` | Jump ordinal, destination offset, binds, tile measures, tile layouts, text wall time, text thread CPU, creates, selection wall time, selection thread CPU |
| `visible_latency_ns` | First observed presentation delay for each changed target, or null for an unobserved target |

The independent producer creates its synthetic events with millisecond uptime. The activity records Android’s delivered MotionEvent timestamp and samples the relationship between monotonic time and boottime while receiving it. [Instrumentation producer](../src/main/java/mobi/parchment/benchmark/TouchInjector.java) · [Activity dispatch](../src/main/java/mobi/parchment/benchmark/BenchmarkActivity.java)

The result also supplies a clock offset and sampling span for classifying window frames by phase. `hold_start_ns` is the first stationary input step. `after_final_change_during_hold` counts distinct benchmark-buffer presentations after the last visible movement while the pointer remains down. Additional panel refreshes of the same buffer are outside this count.

The analyzer rejects conflicting draw/FrameMetrics timestamps, missing surface tokens and missing or ambiguous display-frame ends for measured draws. Dropped app buffers cannot satisfy a presentation. For jumps, a missing displayed destination fails the comparison. The isolated touch summary gives `changing_inputs` and `observed_targets`. The high-rate summary gives `delivered_changing_moves`, `final_event_present_ms` and `final_dispatch_present_ms`. The summary reports medians of per-trial metrics. For the whole-window FrameMetrics fields, Android’s benchmark callback computes P50, P95 and P99 with nearest rank. For the host’s stage and presentation summaries, P50 is the median and P95 uses nearest rank. Stage summaries for a jump group require one matching destination draw per ordinal. With `--traces`, each arm retains the original trial and local raw trace in a private directory. Raw traces can contain names of unrelated visible layers. The exported `phase.surface` rows contain the results of joining the original trace. They support replay of the event-to-display arithmetic. Reconstructing the original packet, layer and display-token joins requires the raw trace. [Sanitizer and offline verifier](../../scripts/scroll_phase_export.py)

To replay application-drawn input geometry for every arm, run `python3 scripts/scroll_input_geometry.py system-47.jsonl` or use the 4 ms capture. Each sparse target must be drawn while its MOVE is the latest input. At high rate, the check requires monotone sampled travel and a draw at the exact settled offset after the last delivered change. These application-only reports preserve the presentation exclusions in the capture.

To check the application work in a single-APK view-budget capture, run `python3 scripts/scroll_jump_work.py --cache 2 view-budget-2.jsonl` from the repository root. The command checks the sixteen requested and drawn offsets, total travel, matching final card-render digest, three individually labeled accessible cards, capacity, prefetch and the per-ordinal bind, create, measure and layout counts. It lists the two first visits and fourteen revisits for every complete engine pair, including warmups with negative iteration numbers. The pixel hash covers the final visible card views drawn into a software bitmap after timing. The label count comes from their accessibility nodes. The output contains operation counts only. [Final card pixels](../src/main/java/mobi/parchment/benchmark/VisiblePixels.java) · [Accessibility node check](../src/main/java/mobi/parchment/benchmark/PageControlSnapshot.java)

[Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline) · [Android FrameMetrics](https://developer.android.com/reference/android/view/FrameMetrics)
