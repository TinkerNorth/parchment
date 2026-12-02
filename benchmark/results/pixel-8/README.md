# Scrolling benchmarks on Pixel 8

The [reuse and preparation comparison](recycler-and-input/README.md) includes later two-slot styled jump trials, per-workload frame times against RecyclerView, and native emulator geometry and preparation results.

On one Pixel 8, the clearest gain from tile virtualization was a carousel jump between two repeatedly visited pages. With a six-card cache, Parchment reduced median binds from 96 to 6 and median P95 window-frame duration from 8.77 to 6.93 ms. The RecyclerView page holder also used six binds. Across the ten standard workloads, Parchment had the lower median paired P95 in three workloads both before and after the change. Both engines met Android’s reported frame deadline on all 9,325 measured window frames.

A separate display trace of the merged build found 48 distinct presentations for 48 scrolling updates in each engine. Median presentation intervals were 8.308 ms for Parchment and 8.310 ms for RecyclerView. Android advertised 60 Hz and 120 Hz panel modes, and the presentation trace confirms 120 Hz during this scroll. The benchmark uses scripted scrolling and does not sample touch input. [Pixel 8 display specification](https://support.google.com/pixelphone/answer/7158570?hl=en#zippy=%2Cpixel-8) · [Trace analysis](cadence/README.md)

The [heavy-card comparison](heavy/README.md) repeats the carousel workloads using the same styled English and Arabic listings in all three rendering paths. The [reversed-order carousel repeat and foreground memory measurements](follow-up/README.md) use the original release APKs.

The [reversal and fling study](reversal-and-fling/README.md) compares the next set of optimizations with this merged build. It measures binds when direction changes, time to the snapped page, and frame duration for both lightweight and text-heavy cards.

The Pixel also passed all four Android instrumentation tests for live child resize and redraw during a snap, patterned tile layout during settling, and accessibility focus after leaving and reentering the viewport. These run against the Android framework, including the RecyclerView live-snap control.

## Conditions and artifacts

The phone ran Android 17 (API 37) and advertised 60 and 120 Hz display modes. Every trial reported 120 Hz when the activity sampled the display after settling. The 48-step steady scroll took a median 474 ms for both engines, consistent with 120 Hz callback pacing. The phone stayed USB-powered at 97% battery. Thermal status was zero at the start and end of each block. Battery temperature rose from 25.6 °C at the first sample to 27.2 °C at the last.

| Tested artifact | Before | After |
| --- | --- | --- |
| Parchment library source | `92cfb7a` | `90bb2d6` (merged as `82337a3`) |
| Release AAR SHA-256 | `254af27d383bb90f1221483eb408d69b8155d72c55f6de59f23d225f069d8d78` | `f05daec4aafb9e4d19c3a97347dd42c12c60db9e61612f23ce7bd6816d9faa4b` |
| Release benchmark APK SHA-256 | `91ab0530936c393f0b03971a72ac605798b59cb398ccd2d52b9d7b2c011505f3` | `3d51144d2fedec320fb6fe672d627ae026615bc985c432a5a6e5c8c45ee1870c` |

Both APKs used the same card fixture, RecyclerView 1.4.0 and ART’s speed compilation filter. Each workload had one excluded warmup pair and five measured pairs with alternating engine order. The standard control ran the after build first. The page control ran the before build first. All 130 measured pairs and 26 warmup pairs matched geometry and motion, with zero invalid or dropped timing reports and no retries.

The tables give each engine’s median trial P95 in milliseconds. The paired ratio divides Parchment’s P95 by RecyclerView’s P95 within each pair, then takes the median of those five ratios. Smaller than 1 favors Parchment. Bind and layout counts are medians per Parchment trial.

## Standard list and carousel

RecyclerView used a linear list or a per-tile grid. Parchment used a two-card position cache. Parchment had a lower P95 in 17 of 50 individual pairs before and 24 of 50 after. The before build recorded zero missed deadlines in 1,956 Parchment and 1,825 RecyclerView frames. The after build recorded zero in 1,959 and 1,825 frames respectively. [Before trials](standard-before.jsonl) · [After trials](standard-after.jsonl)

| Scene | Workload | Paired ratio before | Paired ratio after | Before P95 ms (P / RV) | After P95 ms (P / RV) | P binds before → after | P layouts before → after |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| List | Steady | 0.923 | 0.957 | 4.59 / 4.98 | 4.63 / 4.96 | 5 → 5 | 6 → 6 |
| List | Reverse | 1.110 | 1.016 | 5.21 / 4.67 | 5.50 / 5.21 | 4 → 4 | 5 → 5 |
| List | Fling | 0.975 | 1.029 | 5.12 / 5.29 | 5.00 / 5.05 | 6 → 6 | 7 → 7 |
| List | Change | 1.020 | 1.001 | 5.60 / 5.49 | 6.27 / 6.30 | 24 → 24 | 0 → 0 |
| List | Jump | 1.177 | 1.182 | 10.87 / 10.84 | 11.01 / 9.87 | 128 → 128 | 128 → 128 |
| Carousel | Steady | 1.134 | 1.047 | 6.25 / 5.06 | 5.29 / 5.03 | 7 → 9 | 5 → 6 |
| Carousel | Reverse | 1.018 | 0.970 | 4.94 / 4.69 | 5.01 / 5.17 | 4 → 7 | 2 → 5 |
| Carousel | Fling | 0.970 | 1.010 | 5.18 / 5.53 | 4.97 / 5.00 | 7 → 8 | 6 → 6 |
| Carousel | Change | 1.004 | 0.838 | 5.73 / 5.71 | 5.45 / 6.22 | 24 → 24 | 0 → 0 |
| Carousel | Jump | 1.456 | 1.011 | 9.19 / 7.12 | 7.72 / 8.40 | 96 → 48 | 34 → 3 |

Carousel steady, reverse and fling each bound more tiles after the change. The native carousel fling reached the same endpoint on both engines, with a median measurement interval including settling of 540 / 324 ms before and 549 / 324 ms after (Parchment / RecyclerView).

## Page-holder carousel

The second RecyclerView control held three independently accessible cards in each page holder. Parchment’s cache held six individual cards. Both engines exposed three labeled, screen-reader-focusable visible cards in every trial. Each build recorded 440 measured frames per engine with zero missed deadlines. [Before trials](page-before.jsonl) · [After trials](page-after.jsonl)

| Workload | Paired ratio before | Paired ratio after | Before P95 ms (P / RV) | After P95 ms (P / RV) | P binds before → after | P layouts before → after |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Jump | 1.117 | 1.040 | 8.77 / 7.96 | 6.93 / 7.61 | 96 → 6 | 34 → 5 |
| Steady | 1.140 | 1.105 | 5.80 / 5.09 | 4.94 / 4.46 | 6 → 4 | 5 → 6 |
| Change | 0.901 | 0.982 | 5.13 / 5.75 | 5.38 / 5.82 | 24 → 24 | 0 → 0 |

The page holder had the lower steady-scroll P95 in all five pairs for both builds. In the jump workload the after build ended with three attached cards, six detached bound cards and zero cards in typed scrap. The page holder ended with three attached, six cached and three pooled cards. These counts describe retained cards at the endpoint.

## Interpretation and reproduction

Android’s `FrameMetrics.TOTAL_DURATION` measures the window frame, and the deadline statistic compares each frame against its own `FrameMetrics.DEADLINE`. Each jump trial produced 16 frame reports, making its nearest-rank P95 the slowest observed frame. The five after-build list jump ratios ranged from 0.58 to 1.33. The experiment measured scripted scrolling on one phone, using per-frame scroll steps and native fling animations. These primary trials record window-frame duration. Separate steady-list traces measured screen presentation. [SurfaceFlinger presentation intervals](cadence/README.md)

Build the two APKs from the merged fixture. For the before APK, first build the release library at `92cfb7a` in a separate checkout and supply its AAR to the fixture. Use a fresh output file for every block. The runner installs each APK and speed-compiles it. The commands use the four-block order measured above. [Fixture and build instructions](../../README.md)

```sh
./gradlew -PbenchmarkAar=/path/to/before.aar :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/pixel8-before.apk
./gradlew :benchmark:assembleRelease
cp benchmark/build/outputs/apk/release/benchmark-release.apk /tmp/pixel8-after.apk

for build in after before; do
    python3 scripts/scroll_benchmark.py --serial "$SERIAL" --apk "/tmp/pixel8-$build.apk" \
        --label "pixel8-standard-$build" --output "standard-$build.jsonl"
done
for build in before after; do
    python3 scripts/scroll_benchmark.py --serial "$SERIAL" --apk "/tmp/pixel8-$build.apk" \
        --label "pixel8-page-$build" --output "page-$build.jsonl" --control page \
        --scene carousel --cache-size 6 --workload jump --workload steady --workload change
done
```
