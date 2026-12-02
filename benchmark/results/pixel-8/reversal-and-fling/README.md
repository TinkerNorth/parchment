# Patterned carousel reversals and fling settling on Pixel 8

On the same 384 px carousel reversal, Parchment’s median card binds fell from **7 to 3**, matching the three binds made by RecyclerView’s individual-tile grid. The diagnostic section identifies the binds that remained after the first reverse command. The nominal cache capacity was two cards in both builds. Both engines traveled 192 px in each direction and returned to the same page.

A carousel fling crossed two pages at 2,402 px/s on both builds. Parchment’s median time to its last changed pre-draw fell from **499.1 to 266.3 ms**, compared with 274.6 ms for RecyclerView in the candidate runs. The standard measurement window includes six quiet callbacks after movement. The independent pre-draw probe timestamps the last traversal with a changed offset. In the 420 dpi host regression, the framework projected 437 px at that velocity. The 384 px snapped target used 273 ms of targeted deceleration, compared with the previous 520 ms native spline duration. Across each fling window the two engines can render different numbers of frames. The styled-card fling reached its target sooner and used fewer binds, but had a higher frame P95 relative to RecyclerView in both build orders.

## Standard lightweight cards

Each pair runs Parchment and RecyclerView 1.4.0 on the same workload. Values separated by a slash are Parchment / RecyclerView. Frame P95 is the median of five trial P95s in milliseconds. The ratio is the median of the five within-pair Parchment / RecyclerView P95 ratios. Parentheses count pairs in which Parchment had the lower P95. Bind counts are medians per Parchment trial.

| Scene | Workload | Before P95 (ms) | After P95 (ms) | Before ratio | After ratio | Binds before → after |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| List | Steady | 4.83 / 5.74 | 4.19 / 4.19 | 0.886 (4/5) | 0.992 (3/5) | 5 → 5 |
| List | Reverse | 4.58 / 4.84 | 4.15 / 4.10 | 0.880 (4/5) | 0.998 (3/5) | 4 → 4 |
| List | Fling | 4.96 / 4.90 | 4.37 / 4.27 | 1.013 (1/5) | 1.001 (2/5) | 6 → 6 |
| List | Change | 5.68 / 5.55 | 4.74 / 4.89 | 1.004 (2/5) | 0.970 (4/5) | 24 → 24 |
| List | Jump | 11.10 / 10.13 | 6.81 / 6.48 | 1.096 (2/5) | 0.952 (3/5) | 128 → 128 |
| Carousel | Steady | 5.52 / 4.75 | 4.48 / 4.50 | 1.208 (1/5) | 1.011 (2/5) | 9 → 5 |
| Carousel | Reverse | 5.28 / 4.95 | 4.23 / 4.10 | 1.075 (2/5) | 1.060 (1/5) | 7 → 3 |
| Carousel | Fling | 4.82 / 5.62 | 4.49 / 4.52 | 0.877 (4/5) | 1.021 (2/5) | 8 → 5 |
| Carousel | Change | 5.58 / 5.53 | 4.96 / 4.94 | 1.009 (2/5) | 1.013 (2/5) | 24 → 24 |
| Carousel | Jump | 9.01 / 9.51 | 6.27 / 5.27 | 0.949 (4/5) | 1.170 (1/5) | 48 → 48 |

Parchment had the lower P95 in 26 of 50 baseline pairs and 23 of 50 candidate pairs. Its median paired ratio was below one for 4 of ten baseline workloads and 4 of ten candidate workloads. Baseline deadline misses / frames were 0 / 1,957 for Parchment and 0 / 1,825 for RecyclerView. Candidate counts were 0 / 1,825 and 0 / 1,825 respectively. On standard carousel jumps the Parchment median fell from 9.01 to 6.27 ms while the grid control fell from 9.51 to 5.27 ms. The paired ratio worsened from 0.949 to 1.170. Parchment still bound 48 tiles to the grid’s 20. [Before samples](light-before.jsonl) · [After samples](light-after.jsonl)

## Styled cards and the page-holder control

The same `StaticLayout` listing was constructed on every card bind. The timer covers styled text creation, layout building and child invalidation. Each pair passed endpoint pixel, identity, geometry and accessibility checks. Reversal and fling used RecyclerView’s per-tile grid and a two-card Parchment cache. The jump alternated between two three-card pages sixteen times, using whole-page RecyclerView holders and six individually cached Parchment cards. Eight measured pairs per build cover each motion case and five pairs cover page jumps. [Card fixture](../heavy/README.md)

| Workload | Build | Binds | Total text build (ms) | Frame P95 (ms) | Paired P95 ratio | Measurement window (ms) |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Reverse | Before | 7 / 3 | 7.98 / 3.08 | 4.98 / 4.66 | 1.145 (3/8) | 473.8 / 473.6 |
| Reverse | After | 3 / 3 | 3.44 / 1.96 | 4.24 / 4.48 | 0.938 (7/8) | 473.6 / 473.6 |
| Fling | Before | 8 / 6 | 9.85 / 3.63 | 5.40 / 5.47 | 0.958 (5/8) | 548.6 / 324.3 |
| Fling | After | 5 / 6 | 4.90 / 3.39 | 5.07 / 4.85 | 1.075 (3/8) | 315.7 / 324.2 |
| Jump | Before | 6 / 6 | 3.96 / 2.35 | 8.04 / 7.04 | 1.142 (2/5) | 465.5 / 465.5 |
| Jump | After | 6 / 6 | 3.27 / 2.41 | 6.57 / 5.38 | 1.163 (1/5) | 465.2 / 465.2 |

The page holder and Parchment both retained the six-bind result on repeated jumps. For the primary styled reversal, Parchment cut total text-build time from 7.98 to 3.44 ms, and the candidate had the lower P95 in seven of eight pairs. Fling text-build time also fell, from 9.85 to 4.90 ms. Its median paired P95 ratio rose from 0.958 to 1.075 over a shorter motion window. Across the styled-grid and page workloads, deadline misses / frames were 0 / 941 for baseline Parchment and 0 / 728 for its controls, then 0 / 728 and 0 / 730 for the candidate and controls. [Grid before](heavy-before.jsonl) · [Grid after](heavy-after.jsonl) · [Page jump before](page-before.jsonl) · [Page jump after](page-after.jsonl)

## Reversed build order

The carousel fling was repeated with the candidate APK first, then the baseline, with a new warmup and eight measured pairs per build and fixture. These pairs are counted separately from the primary samples.

| Cards | Build | Frame P95 (ms) | Paired P95 ratio | Measurement window (ms) | Binds | P misses / frames | RV misses / frames |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Light | Before | 4.26 / 4.34 | 0.974 (5/8) | 548.2 / 324.0 | 8 / 6 | 0 / 479 | 0 / 267 |
| Light | After | 4.39 / 4.64 | 0.961 (6/8) | 315.7 / 324.1 | 5 / 6 | 0 / 264 | 0 / 264 |
| Heavy | Before | 4.30 / 4.56 | 0.938 (5/8) | 548.1 / 323.9 | 8 / 6 | 0 / 478 | 0 / 266 |
| Heavy | After | 5.08 / 4.78 | 1.034 (3/8) | 315.7 / 324.0 | 5 / 6 | 0 / 264 | 0 / 267 |

[Light before](repeat-light-before.jsonl) · [Light after](repeat-light-after.jsonl) · [Styled before](repeat-heavy-before.jsonl) · [Styled after](repeat-heavy-after.jsonl)

The styled-card fling showed the same tradeoff in both orders. Parchment reduced median binds from eight to five and shortened the trial by about 233 ms, while its frame-P95 ratio worsened in both the primary comparison (0.958 to 1.075) and the repeat (0.938 to 1.034). The candidate had the higher P95 in five of eight pairs in each comparison. The lightweight result changed direction. Its primary ratio rose from 0.877 to 1.021, while the repeat fell from 0.974 to 0.961. These results support faster settling and fewer binds, with a small, repeatable relative frame-time cost for the styled fling on this phone.

## Motion and individual binds

A separate lightweight APK timestamped the start of the scripted gesture, changed logical offsets at pre-draw, adapter binds and public scroll-state callbacks. The motion time is the interval from just before the step-zero fling call to the last changed pre-draw. The idle time is the interval to the public idle callback. A callback may be dispatched just before that same traversal’s pre-draw. The fling probe required idle after settling and six unchanged samples, and continued observing through the 160 ms reporting delay. These timestamps describe app traversal. On-screen presentation and input latency require separate instrumentation.

| Fling, five pairs | 50% travel (ms) | 90% travel (ms) | Last changed pre-draw (ms) | Public idle (ms) | Changed pre-draws |
| --- | ---: | ---: | ---: | ---: | ---: |
| Before | 108.7 / 91.7 | 299.8 / 200.1 | 499.1 / 275.7 | 499.0 / 275.6 | 57 / 33 |
| After | 84.0 / 92.1 | 191.4 / 199.8 | 266.3 / 274.6 | 274.2 / 274.6 | 32 / 33 |

All five baseline reversal traces bound positions `3, 1, 2` before the reversal and `6, 1199, 1194, 1194` afterwards. All five candidate traces bound `1, 2` before and `1195` afterwards. RecyclerView bound `1, 2` before and `1197` afterwards on both builds. The split is made immediately before the first negative scroll command. A bind observed after that command could have been scheduled earlier. Both engines had 48 changed pre-draws on every reversal. Every accepted probe trace reconstructs the same 384 px of total travel from the summed absolute offset changes. [Before trajectories and binds](probe-before.jsonl) · [After trajectories and binds](probe-after.jsonl)

## Hardware and artifacts

The physical Pixel 8 ran Android 17 (API 37), and every accepted sample reported 120 Hz at trial end. Benchmarks used release APKs, ART speed compilation, a 192 × 128 px carousel viewport, 1,200 logical cards and a start on the last logical page for carousel workloads. The primary lightweight control also exercised a 480 × 128 px list. For each workload the runner excluded a warmup pair and alternated engine order across the measured pairs. The primary before-build order was heavy grid, page then lightweight. The primary after-build order was lightweight, page then heavy grid. The diagnostic probe and the reversed-order follow-up used separate installs. All 194 measured and 34 warmup pairs matched the runner checks on their first attempt. Across the standard, styled-card and repeat timing runs, Android reported zero missed deadlines in 13,108 measured window frames. The diagnostic probe is counted separately from that frame total. At the recorded batch boundaries the phone reported thermal status 0, USB power and 100% battery. Battery temperature ranged from 28.0 to 30.9 °C.

Frame durations come from Android’s `FrameMetrics.TOTAL_DURATION`, compared against each frame’s reported deadline. A callback can wait through parts of the animation without producing a window frame. Each page jump trial produced 16 frame reports, so its nearest-rank P95 is its longest reported frame. One phone and short workloads give limited resolution for differences close to parity.

| SHA-256 | Before | After |
| --- | --- | --- |
| Input release AAR | `f05daec4aafb9e4d19c3a97347dd42c12c60db9e61612f23ce7bd6816d9faa4b` | `655256600a025a1a61b526159884b4aebddf819facc6523977a169404b095300` |
| Standard APK | `3d51144d2fedec320fb6fe672d627ae026615bc985c432a5a6e5c8c45ee1870c` | `16276a4009554750a4fe58d95a7bd1505cedba3aea892ce443610eea32816183` |
| Styled APK | `dbd34286320d3ea6f20b112acdfe8c122e156cb91b803584221f6ce50949fa73` | `cd6ec1db63185b71217f1303825e0f7266274e8827076b0c9e050576357126dc` |
| Diagnostic APK | `85b1bf458522358c190f8448a3fd98088292f38a58c7a63a92e6dddfa6959af5` | `0ae93e6c409e915dfd87caf5e810d8f1c67546e62ca0bd22c2b8bc5943cf1ab6` |

## Reproduce

Prepare two source checkouts, one at the preceding production implementation (`82337a3`) and one at the measured implementation (`cd4b7a7dac1a6182576da9ec6cf685332863d79b`). The build script compiles each regular benchmark alongside its library, then compiles the styled-card and trajectory APKs against its release AAR using identical fixture sources across both builds. It stages six APKs in a new directory and accepts optional Gradle flags after the output directory argument. Set `BEFORE_CHECKOUT`, `AFTER_CHECKOUT` and `SERIAL` for the two checkouts and test device. An independent rebuild reproduced the SHA-256 of both AARs and the DEX, resources and manifests for all six tested APKs. Git provenance in the standard APKs and APK signing blocks can vary on another build. [Build script](build-fixtures.sh) · [Probe fixture patch](trajectory.patch)

```sh
out="$(mktemp -d)/motion"
benchmark/results/pixel-8/reversal-and-fling/build-fixtures.sh \
    "$BEFORE_CHECKOUT" "$AFTER_CHECKOUT" "$out"
mkdir "$out/samples"

collect() {
    build=$1
    kind=$2
    label=$3
    shift 3
    runner=scripts/scroll_benchmark.py
    if [ "$kind" = heavy ]; then runner="$out/heavy/scripts/scroll_benchmark.py"; fi
    python3 "$runner" --serial "$SERIAL" --apk "$out/$kind-$build.apk" \
        --label "$label-$build" --output "$out/samples/$label-$build.jsonl" "$@"
}
heavy_grid() { collect "$1" heavy heavy --scene carousel --workload reverse --workload fling --repetitions 8; }
heavy_page() { collect "$1" heavy page --scene carousel --control page --cache-size 6 --workload jump; }
heavy_grid before
heavy_page before
collect before light light
collect before probe probe --scene carousel --workload fling --workload reverse
collect after light light
heavy_page after
heavy_grid after
collect after probe probe --scene carousel --workload fling --workload reverse

for build in after before; do
    for kind in light heavy; do
        collect "$build" "$kind" "repeat-$kind" --scene carousel --workload fling --repetitions 8
    done
done
```

The sanitized samples retain pairing, APK identity, comparable flags, operation counts and frame statistics. The probe’s `predraw_us_displacement_px`, `state_us_code` and `bind_us_position` contain comma-separated microseconds/value pairs relative to gesture start. Displacements are signed, unwrapped pixels from the starting position. State codes are 0 for idle, 1 for dragging and 2 for settling. The per-position bind series records call order.
