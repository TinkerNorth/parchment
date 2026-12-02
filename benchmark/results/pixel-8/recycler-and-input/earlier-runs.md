# Earlier Pixel 8 trials and API 35 emulator controls

This page records the baseline selection, early candidate trials and independent emulator controls. The final hardware comparison uses the later production core. [Final Pixel 8 measurements](README.md)

On the physical Pixel 8, the early integrated core with a two-tile cache reduced median Parchment binds from **48 to 20** over sixteen alternating carousel jumps. The styled fixture created zero additional Parchment tiles in every measured jump trial. RecyclerView bound 20 and created three. Median Parchment styled-text construction time across the jumps fell from 31.24 to 14.93 ms. RecyclerView’s construction time also fell, from 15.84 to 12.71 ms. Both engines drew the same visible card pixels and exposed three accessible cards.

Each table uses measured trials that passed the runner’s geometry and timing checks. An entry written as Parchment / RecyclerView gives the median for each engine. The P95 ratio is the median of the individual paired Parchment / RecyclerView frame-P95 ratios. Parentheses count pairs with a lower Parchment P95. A ratio below 1 favors Parchment on that workload.

The lightweight and styled before-build used main at `df9ed23`. The styled after-build linked the candidate core AAR with SHA-256 `396471e7fca1260bcd8109d68f46fe15b610d7d632e50d971a2fa49194b5acdd`, corresponding to the early integrated core at `998d375`. Later revisions added guards for in-flight disposal and prefetch retention. Device benchmark samples retain their APK hashes. The one-versus-two Pixel 8 experiment used the earlier paired-prefetch fixture. The four-arm emulator experiment used production library sources at `30ce63f` with fixture counters. Its RecyclerView control implements the same two-slot preparation queue. Build instructions and APK entry manifests identify the exact comparators. [Reproducing the styled-card experiments](fixtures/README.md)

## Lightweight cards

| Scene | Workload | Before ratio | After ratio | Before P95 ms | After P95 ms | Before binds | After binds |
| --- | --- | --- | --- | --- | --- | --- | --- |
| list | steady | 0.919 (4/5) | 1.004 (2/4) | 4.53 / 4.96 | 4.60 / 4.63 | 5 / 5 | 5 / 5 |
| list | reverse | 1.016 (2/5) | 1.112 (1/5) | 4.91 / 4.83 | 5.05 / 4.55 | 4 / 3 | 4 / 3 |
| list | fling | 1.016 (2/5) | 0.973 (2/4) | 4.71 / 4.55 | 4.67 / 4.79 | 6 / 7 | 6 / 7 |
| list | change | 0.904 (4/5) | 0.964 (2/3) | 5.26 / 5.80 | 5.14 / 5.37 | 24 / 24 | 24 / 24 |
| list | jump | 1.154 (1/5) | 0.995 (2/4) | 9.62 / 9.11 | 6.73 / 6.78 | 128 / 100 | 100 / 100 |
| carousel | steady | 1.135 (0/5) | 1.039 (2/5) | 5.17 / 4.54 | 4.87 / 4.65 | 5 / 5 | 5 / 5 |
| carousel | reverse | 0.967 (4/5) | 1.074 (0/3) | 4.82 / 5.42 | 5.25 / 4.68 | 3 / 3 | 3 / 3 |
| carousel | fling | 1.101 (1/5) | 0.948 (3/3) | 4.97 / 5.09 | 4.78 / 5.04 | 5 / 6 | 5 / 6 |
| carousel | change | 1.121 (2/5) | 0.975 (2/3) | 5.12 / 5.08 | 5.26 / 5.45 | 24 / 24 | 24 / 24 |
| carousel | jump | 1.074 (1/5) | — | 7.33 / 6.37 | — | 48 / 20 | — |

The primary baseline list-steady run produced four accepted measured pairs. Its median paired ratio was 1.198, and six attempts including warmup failed the minimum-frame check. The table uses the separate five-pair baseline repeat, which produced a ratio of 0.919. The reversal in ranking on the same build limits what can be inferred from small timing differences. An em dash denotes a cell with no accepted measured pairs. [light-before](light-before.jsonl) · [light-before-steady-repeat](light-before-steady-repeat.jsonl) · [light-after](light-after.jsonl)

Measured Android deadline misses / valid frame reports across the ten selected baseline rows were parchment 0/1,825, recycler 0/1,826. The corresponding candidate counts were parchment 0/1,363, recycler 0/1,364.

## Styled cards with one-candidate prefetch

| Workload | Before ratio | After ratio | Before P95 ms | After P95 ms | Before binds | After binds | After creates |
| --- | --- | --- | --- | --- | --- | --- | --- |
| jump | 1.349 (1/7) | 1.234 (1/7) | 10.11 / 8.33 | 7.82 / 6.33 | 48 / 20 | 20 / 20 | 0 / 3 |
| reverse | 1.061 (2/8) | 1.030 (2/7) | 5.16 / 4.67 | 4.74 / 4.64 | 3 / 3 | 3 / 3 | 2 / 1 |
| fling | 1.115 (1/8) | 1.028 (3/6) | 6.13 / 5.45 | 5.40 / 4.95 | 5 / 6 | 5 / 6 | 2 / 4 |

The fixture enabled one-candidate prefetch and kept two detached cards. Consumers opt into caching and prefetch on the core views. The before and after jump batches contained seven accepted pairs apiece. Even after the bind-count reduction, RecyclerView had a lower median frame P95 in the styled jump comparison. The jump trial includes sixteen layout requests and a settling period. Its elapsed time is paced by the script. [heavy-before-jump](heavy-before-jump.jsonl) · [heavy-after-jump](heavy-after-jump.jsonl) · [heavy-before](heavy-before.jsonl) · [heavy-after](heavy-after.jsonl)

## One or two adjacent prefetch candidates

| Fixture | Workload | Two / one P95 ratio (two lower) | P95 ms, one / two | UI CPU ms, one / two | Binds, one / two | Prefetch binds, one / two | Second-candidate binds, one / two |
| --- | --- | --- | --- | --- | --- | --- | --- |
| styled-paired | fling | 1.036 (3/7) | 5.04 / 5.21 | 35.32 / 37.59 | 5 / 5 | 1 / 2 | 0 / 1 |
| styled-paired | reverse | 1.012 (3/7) | 4.12 / 4.13 | 46.23 / 47.12 | 3 / 3 | 2 / 3 | 0 / 1 |

Each comparison alternated one and two candidates in the same Parchment APK with an identical cache capacity. A prefetch bind counts toward total binds. The styled reversal and fling each moved one additional bind into prefetch at the median. [styled-paired](styled-paired.jsonl)

## API 35 emulator — Styled-text preparation

Four configurations shared one styled fixture and a counterbalanced order. Parchment and RecyclerView each had an ordinary binder and an optional two-slot background preparation path. Each background result had to reach its matching main-thread binder. Warmup work is accounted for separately from measured work. The runner checks geometry, rendered pixels, accessibility, bind accounting and that all started workers finish. The following counts are totals across the accepted measured blocks. Warmup-ready binds count work done before timing within those same trials. [emulator-prepared](emulator-prepared.jsonl)

| Workload | Arm | Trials | Total binds | Ready binds | Fallback binds | Finished worker jobs | Warmup ready binds |
| --- | --- | --- | --- | --- | --- | --- | --- |
| fling | parchment-ordinary | 4 | 26 | 0 | 26 | 0 | 0 |
| fling | parchment-prepared | 4 | 20 | 10 | 10 | 10 | 0 |
| fling | recycler-ordinary | 4 | 24 | 0 | 24 | 0 | 0 |
| fling | recycler-prepared | 4 | 24 | 4 | 20 | 16 | 0 |
| reverse | parchment-ordinary | 4 | 10 | 0 | 10 | 0 | 0 |
| reverse | parchment-prepared | 4 | 9 | 1 | 8 | 3 | 0 |
| reverse | recycler-ordinary | 4 | 12 | 0 | 12 | 0 | 0 |
| reverse | recycler-prepared | 4 | 12 | 0 | 12 | 0 | 0 |

Across four measured flings per arm, Parchment applied 10 prepared results to 20 binds after 10 measured worker completions. RecyclerView applied four to 24 binds after 16 completions. On reversals Parchment applied one to nine binds and RecyclerView applied none to twelve. Jobs that finish and results that reach a binder are distinct counts. Ready-hit rates depend on prediction, cached rows, timing and workload. Raw wall and CPU timings describe this software-rendered emulator. The later hardware runs measure preparation on the complete production core. [Final Pixel 8 measurements](README.md#background-text-preparation)

## API 35 emulator — Touch dispatch

| Scene | Input | Pairs | Priming px | Measured travel px | Binds |
| --- | --- | --- | --- | --- | --- |
| carousel | nestedTouchReverse | 2 | 33 / 12 | 192 / 192 | 1 / 1 |
| carousel | touchReverse | 2 | 33 / 12 | 192 / 192 | 1 / 1 |
| list | touchDrag | 2 | 33 / 12 | 96 / 96 | 1 / 1 |
| list | touchReverse | 2 | 33 / 12 | 192 / 192 | 1 / 1 |

The release Activity delivered touchscreen DOWN, MOVE and UP events to each widget. It measured the distance consumed while crossing touch slop, dragged back to the common starting offset, then began timing with the pointer still down. Each measured leg moved 96 px. Reversal traveled 192 px and returned to the starting offset. A 250 ms stationary hold allowed velocity history to expire before lifting. The nested gesture targeted the lower of two independently populated carousels inside a vertically scrollable parent. The comparison required zero accumulated movement in the sibling and parent. This exercises in-process gesture dispatch. Physical input delivery and display presentation require separate tracing. [emulator-touch](emulator-touch.jsonl)

## API 35 emulator — Variable row dimensions

| Stage | Engine | Observations | Offset px | Binds | Metadata reads |
| --- | --- | --- | --- | --- | --- |
| cold_forward | ANDROIDX | 3 | 48013 | 980 | 0 |
| cold_forward | INDEXED | 3 | 48013 | 6 | 4096 |
| cold_forward | MEASURED | 3 | 48013 | 980 | 0 |
| warm_forward | ANDROIDX | 3 | 48013 | 980 | 0 |
| warm_forward | INDEXED | 3 | 48013 | 6 | 0 |
| warm_forward | MEASURED | 3 | 48013 | 980 | 0 |
| warm_reverse | ANDROIDX | 3 | 0 | 979 | 0 |
| warm_reverse | INDEXED | 3 | 0 | 5 | 0 |
| warm_reverse | MEASURED | 3 | 0 | 979 | 0 |

On a finite 4,096-row list with heights repeating 31, 70, 43, 19 and 82 px, each engine scrolled by a 48,013 px displacement, reversed it, then repeated it. Parchment used its scroll-input layout path. RecyclerView used LinearLayoutManager and scrollBy. An independent oracle checked the visible positions, heights and edges after each displacement. Three rounds rotated engine order. This exercises a pixel-distance seek; the differences in binding work do not quantify scrolling directly to a known adapter position. The indexed list pays its metadata scan once and reuses it on both warm seeks. [variable-extents](variable-extents.jsonl)

The native framework ran on a headless Android 15/API 35 google_apis ARM64 emulator using a Pixel 8 profile, two virtual CPUs, 2 GiB RAM and software GLES. The table compares deterministic geometry and operations. Per-call elapsed and CPU durations are preserved in the raw file for diagnostics.

## API 35 emulator — Finite pattern and snap parity

| Stage | Engine | Observations | Offset px | Binds | Attached |
| --- | --- | --- | --- | --- | --- |
| forward | CORE | 1 | 51 | 2 | 8 |
| forward | PATTERN | 1 | 51 | 2 | 8 |
| forward | STOCK_GRID | 1 | 51 | 2 | 8 |
| jump | CORE | 1 | 48023 | 6 | 6 |
| jump | PATTERN | 1 | 48023 | 6 | 6 |
| jump | STOCK_GRID | 1 | 48023 | 1200 | 6 |
| reverse | CORE | 1 | 23 | 0 | 6 |
| reverse | PATTERN | 1 | 23 | 0 | 6 |
| reverse | STOCK_GRID | 1 | 23 | 0 | 6 |

Three finite two-column grids displayed the same labeled 80 × 80 px tiles. Each scrolled forward by 51 px, back by 28 px and then forward by 48,000 px. The final scroll offset was 48,023 px in all three. The optional RecyclerView pattern manager also flung to position 1202 and snapped its top edge to 0 px. Each operation was observed once for each manager. [finite-pattern](finite-pattern.jsonl)

The native framework ran on a headless Android 15/API 35 google_apis ARM64 emulator using a Pixel 8 profile, two virtual CPUs, 2 GiB RAM and software GLES. The table compares deterministic geometry and operations. Per-call elapsed and CPU durations are preserved in the raw file for diagnostics.

## Acceptance and measurement

| Samples | Accepted measured comparisons | Accepted warmups | Rejected measured attempts | Rejected warmup attempts | Rejection reasons |
| --- | --- | --- | --- | --- | --- |
| [emulator-prepared](emulator-prepared.jsonl) | 8 | 2 | 0 | 0 | — |
| [emulator-touch](emulator-touch.jsonl) | 8 | 4 | 0 | 0 | — |
| [heavy-after-jump](heavy-after-jump.jsonl) | 7 | 1 | 0 | 0 | — |
| [heavy-after](heavy-after.jsonl) | 13 | 2 | 3 | 0 | trial_error × 3 |
| [heavy-before-jump](heavy-before-jump.jsonl) | 7 | 1 | 0 | 0 | — |
| [heavy-before](heavy-before.jsonl) | 16 | 2 | 0 | 0 | — |
| [light-after](light-after.jsonl) | 34 | 9 | 16 | 1 | trial_error × 17 |
| [light-before-steady-repeat](light-before-steady-repeat.jsonl) | 5 | 1 | 0 | 0 | — |
| [light-before](light-before.jsonl) | 49 | 9 | 3 | 3 | frames × 6 |
| [styled-paired](styled-paired.jsonl) | 14 | 2 | 0 | 0 | — |

A two-arm comparison runs two engines or two settings. The preparation fixture runs four arms per iteration. An accepted rerun contributes once for its iteration. A timeout excludes the whole comparison, including the other engine’s successful record. Warmups and rejected attempts remain in the raw files. Device serials, host-load metadata and raw command/log diagnostics have been removed.

The physical Pixel 8 reported Android 17/API 37 and approximately 120 Hz. The API 35 emulator reported approximately 60 Hz in the gesture trials. The early lightweight after-build lost 17 comparison attempts to result timeouts or unsuccessful ADB calls, including every measured carousel-jump attempt. The separate styled jump experiment supplied the accepted Pixel jump comparison for that early core. The benchmark uses release APKs and ART speed compilation. FrameMetrics measures application-window frame duration. The reported display mode alone does not count distinct presentations. CPU counters measure processor time accumulated by the named thread, elapsed time includes scheduled waits, and text-construction duration is a wall-clock measurement inside the binder. Changes across APK batches can affect both engines. Pairwise ratios help interpret those shifts, with the original values retained for each arm.

Recompute the counts, medians, deadline totals and paired ratios from this directory with Python 3.9 or later.

~~~sh
python3 analyze.py
~~~
