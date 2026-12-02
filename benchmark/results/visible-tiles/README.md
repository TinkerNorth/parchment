# Patterned tile virtualization and scrolling work

The baseline is Parchment at `92cfb7a`, the previous main. Both Parchment builds use range notifications and item prefetch. The ordinary list and circular mixed-span carousel compare with RecyclerView 1.4.0 using individual card holders. The three-card carousel also compares with a tuned RecyclerView that retains one whole page per holder. Both designs expose a separate labeled accessibility node for each visible card.

## Measurement conditions

All trials used one Android 15/API 35 ARM64 emulator, a 60 Hz display and software rendering. The benchmark ran as a non-debuggable, shell-profileable release application with ART speed compilation. The library, card contents, geometry and logical operations are identified in the linked measurements and fixture. Each workload alternates the two engines and discards the first pair for warmup. The scroll runner checks identity, viewport coverage, final offset, traveled distance and delivered frame reports before accepting a pair. Frame results are specific to this emulator. A subsequent [Pixel 8 study](../pixel-8/README.md) measured physical-device frame timing and steady-list presentation at 120 Hz.

| Artifact | Preceding main | This change |
| --- | --- | --- |
| Library source | `92cfb7a` | `90bb2d6` |
| Compressed release AAR | 188,382 bytes | 210,340 bytes |
| AAR SHA-256 | `254af27d383bb90f1221483eb408d69b8155d72c55f6de59f23d225f069d8d78` | `f05daec4aafb9e4d19c3a97347dd42c12c60db9e61612f23ce7bd6816d9faa4b` |
| Benchmark APK SHA-256 | `91ab0530936c393f0b03971a72ac605798b59cb398ccd2d52b9d7b2c011505f3` | `3d51144d2fedec320fb6fe672d627ae026615bc985c432a5a6e5c8c45ee1870c` |

The staged Maven AAR matches the build checksum. Its POM declares zero runtime dependencies. An archive comparison resolved the previous main’s 66 public or protected classes, 725 methods and 37 fields, and the published 2.3.0 archive’s 61 classes, 650 methods and 36 fields.

## Work removed by the layout and update engines

These are host operation counts on the same synthetic inputs before and after the change. Card binds call the application adapter. A position visit inspects one attached map entry. A content comparison calls the application’s item comparison function. [Before counters](host-before.txt) · [After counters](host-after.txt)

| Workload | Preceding main | This change |
| --- | ---: | ---: |
| Attached children at alignment in a 64-tile panorama with 3 visible | 64 | 3 |
| Adapter binds during a 64,000 px move through fixed 64 px list rows | 1,000 | 9 with declared extent, 1,000 with measured rows |
| Adapter binds during a 64,000 px move through a 192 × 128 px, three-tile pattern | 999 | 4 |
| Cell extent reads for a center snap with 60 fitted rows | 18,300 | 60 |
| Attached position entries visited over 48 one-pixel moves without selection | 2,934 | 0 |
| Attached position entries visited for 24 offscreen content updates with 62 attached rows | 1,488 | 0 |
| Section child count calls during a 48-step drag in a 100-section list | 20,428 | 0 |
| Content comparisons for ten queued submissions of 100,000 records | 1,000,000 | 100,000 |

The snap still considered 60 candidates and returned the same distance. The offscreen updates bound zero rows in both versions. The visible-update control delivered all 24 binds in both. The ten submissions still copied one million input references and notified observers once. A separate [geometry comparison](../../geometry-parity/README.md) replays 480 snapshots across orientations, padding, finite and circular lists, and repeating patterns.

## Carousel page-holder comparison

Both implementations draw the same 192 × 128 px three-card page. Parchment uses a six-card position cache. RecyclerView uses its default whole-page cache and a payload for individual card changes. Each cell below gives median Parchment / RecyclerView counts across five measured pairs. The three retention figures count attached cards, detached bound cards and cards in the typed pool after settling. The page wrappers are extra objects.

| Workload | Build | Creates | Binds | Measures | Layouts | Attached | Detached bound | Pooled | P95 ratio (pairs below 1) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| jump | Before | 1 / 3 | 96 / 6 | 4 / 3 | 34 / 3 | 6 / 3 | 2 / 6 | 1 / 3 | 1.01× (2/5) |
| jump | After | 1 / 3 | 6 / 6 | 4 / 3 | 5 / 3 | 3 / 3 | 6 / 6 | 0 / 3 | 1.02× (2/5) |
| steady | Before | 5 / 3 | 5 / 3 | 5 / 3 | 5 / 3 | 9 / 3 | 4 / 6 | 0 / 3 | 1.63× (2/5) |
| steady | After | 3 / 3 | 3 / 3 | 4 / 3 | 6 / 3 | 3 / 3 | 6 / 6 | 2 / 3 | 1.08× (1/5) |
| change | Before | 0 / 0 | 24 / 24 | 0 / 0 | 0 / 0 | 6 / 3 | 0 / 6 | 2 / 0 | 0.97× (4/5) |
| change | After | 0 / 0 | 24 / 24 | 0 / 0 | 0 / 0 | 3 / 3 | 0 / 6 | 5 / 0 | 1.02× (2/5) |

Each pair exposed all three labeled cards to accessibility. [Page-holder samples before](page-before.jsonl) · [Page-holder samples after](page-after.jsonl)

## Standard RecyclerView timing

Parchment had the lower median paired P95 in 5 of 10 workloads before and 5 of 10 after. It had the lower P95 in 24 of 50 individual pairs before and 26 of 50 after. Each ratio divides the Parchment P95 window-frame duration by RecyclerView’s P95 in the same pair, then takes the median of five ratios. A ratio below 1 favors Parchment. The parentheses count pairs below 1. Absolute P95 durations are medians of trial percentiles in milliseconds. Deadline misses use the sum of missed frames divided by the total reported frames for each engine.

| Scene | Workload | Before ratio | After ratio | Before P95 ms (P / RV) | After P95 ms (P / RV) | After missed deadlines (P / RV) |
| --- | --- | --- | --- | --- | --- | --- |
| list | steady | 1.04× (2/5) | 2.07× (2/5) | 109.7 / 97.6 | 62.8 / 31.7 | 14% / 6% |
| list | reverse | 1.34× (1/5) | 0.92× (4/5) | 46.9 / 27.8 | 33.0 / 34.1 | 10% / 13% |
| list | fling | 0.94× (3/5) | 0.97× (3/5) | 32.5 / 34.6 | 73.8 / 75.9 | 29% / 29% |
| list | change | 0.77× (3/5) | 1.10× (2/5) | 21.1 / 49.0 | 74.9 / 96.5 | 97% / 92% |
| list | jump | 1.01× (2/5) | 0.94× (3/5) | 20.9 / 20.7 | 23.5 / 24.9 | 100% / 100% |
| carousel | steady | 1.06× (2/5) | 0.89× (4/5) | 67.1 / 52.1 | 124.9 / 168.6 | 60% / 65% |
| carousel | reverse | 1.04× (2/5) | 1.42× (2/5) | 61.6 / 84.1 | 101.2 / 95.3 | 40% / 34% |
| carousel | fling | 0.85× (3/5) | 1.42× (2/5) | 93.4 / 84.7 | 33.1 / 20.9 | 8% / 9% |
| carousel | change | 0.97× (3/5) | 0.98× (3/5) | 19.2 / 19.6 | 23.1 / 20.6 | 99% / 100% |
| carousel | jump | 1.00× (3/5) | 1.03× (1/5) | 19.8 / 19.0 | 22.4 / 23.0 | 100% / 100% |

Before trials ran on 10 host logical CPUs with one-minute load ranging from 19.6 to 36.5 (median 26.0).
After trials ran on 10 host logical CPUs with one-minute load ranging from 17.7 to 26.8 (median 22.0).

The standard control is a linear RecyclerView for lists and a per-tile GridLayoutManager for the carousel. These workloads use Parchment’s benchmark cache of two cards. Short runs on a shared emulator support workload comparisons and expose variability. They do not establish a general frame-time lead. [Standard samples before](standard-before.jsonl) · [Standard samples after](standard-after.jsonl)

### Steady-list repeat

Steady list scrolling had the largest unfavorable ratio in the primary run. We repeated that single workload on the same emulator, running the candidate APK first and the preceding main second. Each build used a new warmup and five alternating, matched pairs. This follow-up is separate from the ten-workload totals above.

| Run | Before ratio (pairs below 1) | After ratio (pairs below 1) | Before P95 ms (P / RV) | After P95 ms (P / RV) |
| --- | --- | --- | --- | --- |
| Follow-up | 1.06× (2/5) | 0.95× (3/5) | 34.8 / 35.6 | 48.9 / 63.5 |

The primary steady-list ratio of 2.07× became 0.95× on repetition. Both Parchment builds made five binds, two measures, six layouts and zero new cards in the median repeat trial. [Follow-up before](repeat-before.jsonl) · [Follow-up after](repeat-after.jsonl)

## Standard child operations

| Scene | Workload | Before binds (P / RV) | After binds (P / RV) | After creates (P / RV) | After measures (P / RV) | After layouts (P / RV) |
| --- | --- | --- | --- | --- | --- | --- |
| list | steady | 4 / 5 | 4 / 5 | 0 / 2 | 2 / 6 | 6 / 6 |
| list | reverse | 4 / 3 | 4 / 3 | 0 / 2 | 2 / 6 | 5 / 6 |
| list | fling | 6 / 7 | 5 / 6 | 1 / 3 | 2 / 7 | 7 / 7 |
| list | change | 24 / 24 | 24 / 24 | 0 / 0 | 0 / 0 | 0 / 0 |
| list | jump | 128 / 100 | 128 / 100 | 1 / 25 | 2 / 128 | 128 / 128 |
| carousel | steady | 6 / 5 | 7 / 5 | 3 / 1 | 7 / 6 | 6 / 6 |
| carousel | reverse | 4 / 3 | 3 / 3 | 2 / 1 | 3 / 6 | 5 / 6 |
| carousel | fling | 7 / 6 | 8 / 6 | 2 / 4 | 7 / 6 | 6 / 6 |
| carousel | change | 24 / 24 | 24 / 24 | 0 / 0 | 0 / 0 | 0 / 0 |
| carousel | jump | 96 / 20 | 48 / 20 | 0 / 3 | 3 / 48 | 3 / 48 |

With the default two-card benchmark cache, the virtualized carousel still makes 48 binds on repeated jumps to the grid control’s 20. It performs three card layouts to the grid’s 48. On the steady and fling workloads, Parchment binds one additional tile relative to its own previous main. The six-card cache result above applies to revisiting whole pages that fit that budget.

## Foreground memory

Six fresh foreground process pairs per scene finished the same steady scroll. The table reports medians in KiB. The paired differences subtract RecyclerView from Parchment within each launch pair. Negative numbers favor Parchment. The runner starts each foreground memory capture about 850 ms after cold launch returns, while the steady-scroll workload is active. The new paired list differences ranged from −563 to +81 KiB. Peak allocations during a fling and memory retained by a specific card are separate measurements.

| Scene | Build | Process PSS (P / RV) | Paired PSS difference | Paired private Java heap difference |
| --- | --- | --- | --- | --- |
| list | Before | 20319 / 20646.5 | -353 | +52 |
| list | After | 20356.5 / 20488.5 | -150.5 | +54 |
| carousel | Before | 20050.5 / 20521.5 | -465 | +64 |
| carousel | After | 20132.5 / 20543 | -474 | +46 |

[Foreground process samples before](memory-before.jsonl) · [Foreground process samples after](memory-after.jsonl)

## Reproduction

Build the baseline AAR from `92cfb7a` in a separate checkout. Build both APKs with the benchmark fixture from this PR. The preceding main supports granular updates and the cache API, so use the default benchmark adapter with both builds.

```sh
./gradlew -PbenchmarkAar=/absolute/path/to/before.aar :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/parchment-before.apk
./gradlew :benchmark:assembleRelease :library:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/parchment-after.apk
```

Run these commands once per APK with its label and a fresh output path.

```sh
python3 scripts/scroll_benchmark.py --serial SERIAL --apk APK --label LABEL --output standard-LABEL.jsonl
python3 scripts/scroll_benchmark.py --serial SERIAL --apk APK --label LABEL --scene carousel --control page --cache-size 6 --workload jump --workload steady --workload change --output page-LABEL.jsonl
python3 scripts/memory_benchmark.py collect --serial SERIAL --apk APK --label LABEL --output memory-LABEL.jsonl
python3 scripts/memory_benchmark.py summarize memory-LABEL.jsonl
```
