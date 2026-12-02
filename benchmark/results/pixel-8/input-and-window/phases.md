# Pixel 8 input presentation and styled jump phases

With independently timed system input, Parchment’s candidate moved 6 px on the touch-slop crossing, matching RecyclerView. The baseline moved 27 px. Median event-to-presentation time for the following sixteen 6 px moves remained about 42 ms in all four arms. When the fixture instead dispatched each MOVE from an animation callback, the candidate reached the requested visible offset one 120 Hz interval earlier than baseline Parchment.

The instrumented crossover compared the production core at `7261291` with the frozen candidate AAR `03d05b1f02f7b75e3ffdd2636a08025166ef3d3dfbed7fb06290fa7613e1a69b`. Both APKs used identical benchmark sources and AndroidX RecyclerView 1.4.0. Subsequent integration added reentrant nested-input handling, wrap-content structural binding retention and composite stable-ID lookup. The phase timings describe the instrumented snapshot before those follow-ups. The subsequent physical controls used integrated matrix candidate `034d971`. Revision `3fb0069` introduced a later fractional-input correction. The pinned recipe rebuilds and verifies all measured APK entries. [Build and trace method](../../../phase-trace/README.md) · [Pinned inputs](../../../phase-trace/build-inputs.json)

## Independent input

The Pixel 8 ran Android 17 on build `CP3A.261005.005` in its 120 Hz display mode. An instrumentation thread injected a slop-crossing MOVE and sixteen further moves at 47 ms intervals through Android’s system input dispatcher. Every measured arm exposed all 17 targets. The first visible displacement differed across builds. All subsequent displacements were 6 px, for 96 px of additional movement per arm.

| Arm | Crossing / subsequent travel (px) | OS event → activity dispatch P50 (ms) | Activity dispatch → presentation P50 (ms) | OS event → presentation P50 / P95 (ms) | Extra hold presentations |
| --- | ---: | ---: | ---: | ---: | ---: |
| Baseline Parchment | 27 / 96 | 10.46 | 31.53 | 41.99 / 45.72 | 0 |
| Baseline RecyclerView | 6 / 96 | 9.83 | 31.82 | 41.88 / 46.12 | 5 |
| Candidate Parchment | 6 / 96 | 10.83 | 31.50 | 42.72 / 45.85 | 0 |
| Candidate RecyclerView | 6 / 96 | 10.77 | 31.83 | 42.41 / 46.20 | 5 |

Times in this table cover only the sixteen moves after crossing slop. Each value is the median of four per-trial statistics. Each trial uses its MotionEvent timestamp, arrival in the activity, drawn offset and actual SurfaceFlinger display-frame end. The intervals include operating-system dispatch and compositor timing. A physical touchscreen and panel scan-out would add stages beyond this injected-event measurement.

## Frame-triggered input

Both widgets began each measured gesture at the same offset after priming. The driver dispatched one 6 px MOVE per animation callback. P50 and P95 below run from the widget dispatch to the first confirmed presentation of its requested offset. The list reversal and nested carousel reversal each traveled 192 px and returned to the start. The nested parent and sibling traveled zero pixels in every accepted arm.

| Gesture | Moves | Baseline P50 (Parchment / RecyclerView, ms) | Candidate P50 (Parchment / RecyclerView, ms) | Candidate P95 (Parchment / RecyclerView, ms) | Candidate extra hold presentations (Parchment / RecyclerView) |
| --- | ---: | ---: | ---: | ---: | ---: |
| List drag | 16 | 40.47 / 32.55 | 32.59 / 32.42 | 32.79 / 32.75 | 0.0 / 26.5 |
| List reversal | 32 | 40.64 / 32.63 | 32.54 / 32.63 | 32.85 / 32.85 | 0.0 / 27.0 |
| Nested carousel reversal | 32 | 40.57 / 32.62 | 32.51 / 32.60 | 32.81 / 32.83 | 0.0 / 26.0 |

The two controls produced different frame populations while the pointer was stationary. In the candidate list drag, Parchment / RecyclerView moving-window P95 was 6.13 / 5.67 ms. Including the 250 ms hold and settling gave 6.13 / 4.94 ms. Extra hold presentations count distinct buffers displayed after the final changed offset. A buffer can contain other visual changes while the content stays at the same scroll position.

The older Parchment path deferred a MOVE dispatched during animation until another callback. The candidate can consume that move in the current frame. Android can deliver an independently injected event in the input phase before that frame’s animation callbacks. The independently timed results above show how the input source changes the observed benefit.

## Styled jumps

The activity alternated 16 selections between two distant three-card carousel pages. The two first visits bound six cards in each arm. Each of the 14 revisits still bound one card and rebuilt its styled text. All four arms reached the same pixels and exposed three individually labeled accessible cards. In every measured trial, each requested destination mapped to an actual presentation.

Times below are medians of the per-trial medians for the two first visits or fourteen revisits. The binder timer includes the three necessary binds on each first visit. It includes one bind on each revisit. Window layout/measure includes work inside the binder when Android performs that bind during layout. The CPU, wall and window times therefore overlap.

| Arm | Visits | Styled binder CPU / wall (ms) | Window layout/measure (ms) | Window total (ms) | Selection call (ms) | Request → presentation (ms) |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Baseline Parchment | First | 2.98 / 3.51 | 4.10 | 8.54 | 0.40 | 32.42 |
| Baseline RecyclerView | First | 1.75 / 1.85 | 2.60 | 5.62 | 0.27 | 32.53 |
| Candidate Parchment | First | 2.03 / 2.12 | 2.46 | 6.45 | 0.53 | 32.43 |
| Candidate RecyclerView | First | 1.78 / 1.95 | 2.69 | 5.76 | 0.19 | 32.45 |
| Baseline Parchment | Revisit | 0.71 / 0.75 | 1.04 | 4.76 | 0.34 | 32.50 |
| Baseline RecyclerView | Revisit | 0.62 / 0.64 | 1.03 | 4.52 | 0.15 | 32.60 |
| Candidate Parchment | Revisit | 0.74 / 0.77 | 1.09 | 5.05 | 0.34 | 32.58 |
| Candidate RecyclerView | Revisit | 0.68 / 0.70 | 1.12 | 4.31 | 0.16 | 32.65 |

All measured Parchment trials had zero tile `onLayout` calls across the fourteen revisits. RecyclerView had 42. Median whole-window jump P95 was 11.44 / 6.77 ms for baseline Parchment / RecyclerView and 7.89 / 7.40 ms for the candidate pair. The Parchment selection call was longer in each group even as tile layout work fell. Median actual revisit presentation stayed within 0.15 ms across all four arms. The immutable-layout crossover below isolates the cost of rebuilding those six layouts.

## Reusing immutable styled layouts

A separate crossover used the same candidate core and one APK for all four arms. Both engines requested a two-view cache and used the same immutable styled text builder. The changed setting was the adapter’s layout cache capacity, either zero or six completed layouts. The fixture keeps paint and text private to the entry, keys item identity, revision, width and style, and clears entries when configuration changes. All four measured blocks and the warmup block passed. Every arm bound 20 cards, reached the same final pixel digest and exposed three accessible cards. [Layout-cache arm records](layout-cache.jsonl)

| Engine | Layout capacity | Layout builds / hits | Warm binder CPU / wall (ms) | Warm window frame P50 (ms) | Whole-window P95 (ms) | Warm request → presentation (ms) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Parchment | 0 | 20 / 0 | 0.612 / 0.625 | 4.22 | 10.38 | 32.65 |
| Parchment | 6 | 6 / 14 | 0.019 / 0.025 | 4.28 | 9.82 | 32.58 |
| RecyclerView | 0 | 20 / 0 | 0.695 / 0.710 | 4.64 | 7.92 | 32.62 |
| RecyclerView | 6 | 6 / 14 | 0.021 / 0.027 | 4.17 | 7.57 | 32.52 |

The cache eliminated text construction on all fourteen revisits. Parchment’s median revisit binder wall time fell by 0.600 ms, and RecyclerView’s fell by 0.683 ms. Median presentation changed by about 0.1 ms in each engine. These numbers describe two repeatedly visited pages whose six layouts fit in the selected budget.

## Equal-content updates

Each trial applied 24 revision and background-color changes to the same visible list row, with fixed dimensions and zero displacement. Each full-update run performed 24 complete binds. Each payload run performed 24 color-only binds and zero complete binds. Both arm implementations checked the final visible revision. The table reports application-window timing for those visible updates.

| Arm | Full / payload window P95 (ms) | Full / payload layout and measure P50 (ms) | Full / payload draw P50 (ms) | Full / payload GPU P50 (ms) |
| --- | ---: | ---: | ---: | ---: |
| Baseline Parchment | 5.29 / 5.54 | 0.05 / 0.05 | 0.15 / 0.06 | 1.37 / 1.41 |
| Baseline RecyclerView | 5.53 / 5.22 | 0.36 / 0.29 | 0.19 / 0.12 | 1.42 / 1.25 |
| Candidate Parchment | 5.52 / 5.01 | 0.04 / 0.06 | 0.16 / 0.06 | 1.27 / 1.19 |
| Candidate RecyclerView | 5.45 / 5.45 | 0.40 / 0.24 | 0.23 / 0.11 | 1.54 / 1.52 |

## Acceptance and replay

The archive contains all 144 arm records, including 7 four-arm warmup blocks. Of 29 measured block attempts, 28 were comparable. Each accepted block contains baseline Parchment, baseline RecyclerView, candidate Parchment and candidate RecyclerView. The comparison excludes all four arms when one arm fails. [Sanitized arm records](crossover.jsonl)

The original list drag in block 3 had a baseline RecyclerView draw during the hold with no exact FrameMetrics timestamp match. The same-order supplemental capture is recorded with attempt 1. The other original attempts have attempt 0.

Across accepted measured arms, Android reported 0 missed deadlines in 3,352 valid window frames. The report uses per-trial P95 values and medians across trials. Repeating a small number of blocks on a single phone limits the precision of small time differences.

The public records contain trial-relative clocks, local frame identifiers and the measured benchmark tokens’ compositor presentation times. The exporter replays timing and hold counts from those arrays. Source traces remain local. Recompute the archive checks and all numerical summaries from the repository root.

```sh
python3 scripts/scroll_phase_export.py --verify benchmark/results/pixel-8/input-and-window/crossover.jsonl
python3 scripts/scroll_phase_summary.py benchmark/results/pixel-8/input-and-window/crossover.jsonl
```
