# Styled-card carousel on a Pixel 8

Repeated jumps between two cached pages reduced Parchment’s median text-layout work from **96 binds and 42.33 ms to 6 binds and 4.63 ms** per trial. RecyclerView’s three-card page holder bound six cards on both builds. Parchment’s median paired P95 frame-duration ratio against that control fell from **1.617× to 1.029×**. The individual-card grid comparison produced a different result. After the change, Parchment performed seven binds on a reverse drag and eight on a fling, compared with three and six for RecyclerView.

## Hardware results

Each cell with two values lists Parchment first and RecyclerView second. Counts and times are medians across five measured trials per engine. Text build time is the sum of wall-clock time spent constructing and laying out the listings within one trial. The paired ratio divides Parchment’s window-frame P95 by RecyclerView’s P95 within each pair, then takes the median of the five ratios. Parentheses count how often Parchment’s P95 was lower.

| Motion and RecyclerView control | Parchment build | Binds | Total text build (ms) | Longest text build (ms) | Frame P95 (ms) | Paired P95 ratio |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Page jumps, three-card holder | Before | 96 / 6 | 42.33 / 2.38 | 1.37 / 0.75 | 11.90 / 6.15 | 1.617× (0/5) |
| Page jumps, three-card holder | After | 6 / 6 | 4.63 / 2.16 | 1.41 / 0.71 | 9.01 / 7.79 | 1.029× (2/5) |
| Reverse drag, individual tile holders | Before | 3 / 3 | 4.62 / 4.42 | 1.88 / 2.29 | 4.83 / 5.36 | 0.900× (3/5) |
| Reverse drag, individual tile holders | After | 7 / 3 | 7.15 / 3.88 | 1.83 / 2.25 | 4.85 / 5.12 | 0.911× (4/5) |
| Fling, individual tile holders | Before | 7 / 6 | 10.38 / 3.36 | 2.60 / 1.61 | 4.99 / 4.97 | 0.914× (3/5) |
| Fling, individual tile holders | After | 8 / 6 | 9.32 / 4.48 | 2.60 / 2.17 | 5.19 / 5.76 | 0.905× (3/5) |

Both engines traveled 384 px on each fling and selected the same final page. On the after build, the median measured interval including settling was **548.5 ms for Parchment and 324.3 ms for RecyclerView**, with 60 and 33 window-frame reports respectively. The P95 comparison therefore describes frames from animations of different lengths. No accepted measured trial missed a deadline reported by Android FrameMetrics, across 1,237 Parchment and 970 RecyclerView window frames.

One physical Pixel 8 running Android 17 reported 120 Hz in every trial. Android reported thermal status 0 at the start of each of the four workload batches. These readings cover the batch starts. The runner compiled each release APK with ART’s speed mode, alternated engines, excluded one warmup pair per workload and retained five accepted measured pairs. One before-build fling pair had two dropped Parchment frame-metrics callbacks. Both rows of that attempt and its accepted retry are in the samples. All 30 accepted measured pairs matched motion, endpoint pixels and all three accessible card labels. [Page samples before](page-before.jsonl) · [Page samples after](page-after.jsonl) · [Grid samples before](grid-before.jsonl) · [Grid samples after](grid-after.jsonl)

## What the cards do

All three engines bind the same 1,200 logical listings. Each bind builds a new styled string and an Android StaticLayout. Four English venue names and four descriptions vary by logical position. A bold, enlarged title identifies the listing, and an italic English/Arabic footer includes its revision. Android shapes 10 px text using high-quality line breaking and normal hyphenation inside a 3 px inset. The tile draws the result clipped to its bounds and exposes the full listing to accessibility. The timer starts before text and span creation and ends after layout construction and child invalidation. Accessibility updates, background changes and drawing happen outside this timer.

The circular viewport is 192 × 128 px, with one 128 × 128 px tile and two 64 × 64 px tiles per page. The jump workload alternates positions 900 and 60 sixteen times, with a six-card Parchment cache and the whole-page RecyclerView control. The reverse drag moves 8 px for 24 frames in each direction. Reverse and fling use Parchment’s default two-card cache and RecyclerView’s individual-tile grid. Each trial checks geometry. After measurement, the fixture draws the visible tiles into a software bitmap, verifies that each contains rendered text, and compares viewport SHA-256 values and accessibility labels between the engines. This pixel comparison covers the settled endpoint.

The sample fields `measured_start_intended_vsync_ns` and `measured_end_intended_vsync_ns` identify the inclusive Choreographer monotonic-vsync interval used to filter FrameMetrics. The report also records a paired monotonic and boot-time clock sample with its read-bracket width, for correlation with a trace from the same run.

## Reproduce

From a checkout containing benchmark commit `82337a32014896ee3083d2f9e6b9cbb0def9261a`, supply the before and after release AARs, an Android SDK and a JDK compatible with the repository. The script verifies the archive hashes, applies the fixture patch in a new directory, builds both non-debuggable and shell-profileable APKs with the same adapter, and runs Spotless, release lint and the native-graphics host tests. Pass `--offline` as a final argument to reuse a populated Gradle cache. [Build script](reproduce.sh) · [Fixture patch](heavy.patch) · [Host parity and retention checks](validation/HeavyCardParityTest.java)

| Artifact SHA-256 | Before | After |
| --- | --- | --- |
| Input release AAR | `254af27d383bb90f1221483eb408d69b8155d72c55f6de59f23d225f069d8d78` | `f05daec4aafb9e4d19c3a97347dd42c12c60db9e61612f23ce7bd6816d9faa4b` |
| Supplementary APK used on the phone | `9f97117a65c4c0f1c4276ffd13aa48c64c1e6b53e7806454d8b56d0339647629` | `dbd34286320d3ea6f20b112acdfe8c122e156cb91b803584221f6ce50949fa73` |

All three host checks passed against each AAR on Robolectric API 35 with native graphics. They compared the two jump destinations across all three engines, detected missing rendered text and incorrect labels, and verified that a still-live tile released all 100 superseded StaticLayout objects after garbage collection. A second clean build reproduced all APK ZIP entries byte for byte. The APK signing blocks differed between builds.

Set `BEFORE_AAR` and `AFTER_AAR` to the input archives and `SERIAL` to the Android device under test. The runner installs the supplementary APK under the benchmark application ID.

```sh
out="$(mktemp -d)/heavy-card-run"
benchmark/results/pixel-8/heavy/reproduce.sh "$PWD" "$BEFORE_AAR" "$AFTER_AAR" "$out"
mkdir "$out/samples"
for build in before after; do
    python3 "$out/work/scripts/scroll_benchmark.py" --serial "$SERIAL" \
        --apk "$out/$build.apk" --label "heavy-page-$build" \
        --scene carousel --control page --cache-size 6 --workload jump \
        --output "$out/samples/page-$build.jsonl"
    python3 "$out/work/scripts/scroll_benchmark.py" --serial "$SERIAL" \
        --apk "$out/$build.apk" --label "heavy-grid-$build" \
        --scene carousel --control recycler --workload reverse --workload fling \
        --output "$out/samples/grid-$build.jsonl"
done
```
