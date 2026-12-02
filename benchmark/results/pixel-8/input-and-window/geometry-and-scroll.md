# Grid and variable-list CPU time, and matched release scrolling

One Pixel 8 running Android 17 (API 37) reported 120 Hz during the standard scroll matrix. Baseline is `7261291`. Every candidate value in this physical report uses the integrated matrix revision `034d971`, captured before the fractional-touch correction in `3fb0069`. The two native tests time individual UI-thread operations. The release benchmark measures rendered frames across an entire workload. AndroidX RecyclerView 1.4.0 supplies the controls in both experiments.

## Finite grid pixel scrolling

Each trial starts with 4,097 square tiles in two columns inside a 160 × 192 px viewport. Each tile measures 80 × 80 px. Three implementations run the same seven consecutive pixel movements. All six possible engine orders occur twice per build. An independent geometry check verifies each visible tile’s position, bounds and text after each movement, with at most eight attached tiles. Both RecyclerView managers have their bound-item cache set to zero. The standalone grid uses its fixture defaults. [Native grid test](../../../../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternRecyclerParityInstrumentedTest.java) · [All grid observations](finite-grid.jsonl)

Each cell gives median UI-thread CPU milliseconds on baseline → candidate, over 12 observations per revision. The last column gives the bind count for standalone / pattern / stock on every trial in both builds. CPU time covers the synchronous pixel-scroll call. Window verification follows the timer.

| Movement (end offset) | Standalone GridPatternView | PatternLayoutManager on RecyclerView | Stock GridLayoutManager | Binds |
|---|---:|---:|---:|---:|
| +51 px (51) | 0.627 → 0.545 | 0.419 → 0.440 | 0.486 → 0.526 | 2 / 2 / 2 |
| −28 px (23) | 0.161 → 0.153 | 0.121 → 0.123 | 0.123 → 0.127 | 0 / 0 / 0 |
| +3 px (26) | 0.061 → 0.059 | 0.068 → 0.064 | 0.039 → 0.043 | 0 / 0 / 0 |
| −3 px (23) | 0.061 → 0.060 | 0.066 → 0.061 | 0.036 → 0.040 | 0 / 0 / 0 |
| +26 px (49) | 0.294 → 0.292 | 0.230 → 0.240 | 0.262 → 0.282 | 2 / 2 / 2 |
| −26 px (23) | 0.108 → 0.113 | 0.102 → 0.095 | 0.080 → 0.084 | 0 / 0 / 0 |
| +48,000 px (48,023) | 0.893 → 0.867 | 0.696 → 0.745 | 88.288 → 89.191 | 6 / 6 / 1,200 |

For the 48,000 px call, the candidate medians for elapsed time were 0.870 ms standalone, 0.753 ms on PatternLayoutManager and 89.979 ms on stock GridLayoutManager. Both Parchment implementations already reached the distant window with six binds on the baseline. Stock had the lowest UI CPU for both 3 px movements on both revisions. Small-movement timings varied by direction and implementation. Bind counts, visible tiles and attachments agreed across revisions for all 252 corresponding timed observations. After each pattern-manager trial, a 1,400 px/s fling settled at adapter position 1,202 with its top at zero in all 12 attempts per build.

## Variable-height list pixel scrolling

A 160 × 192 px viewport shows a finite list of 4,096 rows with heights repeating 31, 70, 43, 19 and 82 px. Each engine starts fresh, jumps forward 48,013 px, returns to zero, then repeats the forward jump. Three rounds rotate the engine order. The measured Parchment adapter discovers heights by binding rows. The indexed Parchment adapter additionally supplies a height for every row through ItemExtentProvider. Stock AndroidX uses LinearLayoutManager with its bound-item cache set to zero. The test checks the full visible window after each synchronous call. [Native extent test](../../../../library/src/androidTest/java/mobi/parchment/widget/adapterview/VariableExtentBenchmarkInstrumentedTest.java) · [All extent observations](variable-extents.jsonl)

| Movement | Measured CPU ms, before → after | Indexed CPU ms, before → after | Stock CPU ms, before → after | Binds, measured / indexed / stock | Indexed extent reads |
|---|---:|---:|---:|---:|---:|
| Cold +48,013 px | 6.436 → 5.243 | 2.025 → 2.054 | 16.254 → 14.224 | 980 / 6 / 980 | 4,096 |
| Warm −48,013 px | 7.028 → 5.429 | 0.162 → 0.150 | 17.562 → 15.641 | 979 / 5 / 979 | 0 |
| Warm +48,013 px | 5.347 → 4.586 | 0.148 → 0.138 | 15.981 → 13.654 | 980 / 6 / 980 | 0 |

On the candidate, the warm forward call took 0.139 ms median elapsed time indexed, 4.608 ms measured and 13.734 ms on stock. The indexed adapter pays for the entire extent table on the cold call and reuses it for both later calls. Every matched operation had identical bind, create, measure, metadata and visibility counts across revisions. The stock engine also ran faster in the candidate session. Three readings per cell, with the entire baseline native session before the entire candidate session, leave the revision’s contribution to timing differences unresolved. Both native probes measure simple rows on one handset. The standard release matrix below uses lightweight cards and its jump workload targets adapter positions, a different operation from either of these native pixel jumps.

## Standard release scroll matrix

A horizontal finite list and a circular three-card carousel each ran five workloads with the same 1,200 lightweight cards. Steady movement takes 48 steps of 8 px. Reversal turns halfway and travels 384 px altogether. Fling uses a shared launch velocity of 2,402 px/s. Change rebinds the first visible item 24 times with a null payload. Jump alternates 16 selections between adapter positions 900 and 60. The list control uses LinearLayoutManager. The carousel control uses GridLayoutManager, a span lookup and a group snap helper. For steady movement and reversal, the harness uses Parchment’s manual controller and RecyclerView’s scrollBy. Real touch dispatch has its own measurements. [Release harness](../../../../benchmark/src/main/java/mobi/parchment/benchmark/BenchmarkActivity.java) · [Engine implementations](../../../../benchmark/src/main/java/mobi/parchment/benchmark/Surface.java) · [Input phase measurements](phases.md)

The handset ran four blocks in baseline, candidate, candidate, baseline order. Each block reinstalled and speed-compiled its APK. Each scene and workload had one warmup pair and two measured pairs with alternating engine order. A fresh activity runs each engine trial. Parchment used a bound-item cache of two and prefetch count one. RecyclerView used its defaults. The runner checks the scroll endpoints and travel, reversal turning point, update count, minimum frame count and lost or invalid frame reports before accepting a pair. [Runner and acceptance rules](../../../../scripts/scroll_benchmark.py) · [Every pair, including warmups](scroll-matrix.jsonl)

P and RV denote standalone Parchment and stock RecyclerView. The first two columns of numbers give median per-trial window frame P95 in milliseconds. The ratio column takes the median of the four individual P/RV P95 ratios for each revision. Values below one favor Parchment. The count records how often Parchment had the lower P95. Both statistics retain the engine pairing. The final column gives candidate median bind counts. [FrameMetrics calculation](../../../../benchmark/src/main/java/mobi/parchment/benchmark/FrameSamples.java)

| Workload | Baseline P / RV (ms) | Candidate P / RV (ms) | Paired P/RV, before → after | P lower, before → after | Candidate binds, P / RV |
|---|---:|---:|---:|---:|---:|
| List steady | 4.78 / 4.42 | 5.09 / 5.29 | 1.08 → 0.90 | 0/4 → 3/4 | 4 / 5 |
| List reverse | 4.65 / 4.59 | 4.95 / 4.26 | 0.94 → 1.12 | 3/4 → 1/4 | 2 / 3 |
| List fling | 4.44 / 4.50 | 5.26 / 5.20 | 1.00 → 1.05 | 2/4 → 2/4 | 5 / 7 |
| List change | 5.55 / 5.48 | 5.56 / 5.81 | 1.00 → 0.98 | 2/4 → 2/4 | 24 / 24 |
| List jump | 10.34 / 7.79 | 7.08 / 6.63 | 1.38 → 1.15 | 1/4 → 1/4 | 100 / 100 |
| Carousel steady | 5.23 / 5.28 | 5.26 / 5.29 | 1.01 → 0.99 | 2/4 → 2/4 | 5 / 5 |
| Carousel reverse | 5.51 / 5.15 | 5.31 / 5.35 | 1.07 → 1.01 | 1/4 → 2/4 | 3 / 3 |
| Carousel fling | 5.44 / 5.22 | 5.52 / 5.54 | 1.05 → 1.02 | 1/4 → 2/4 | 5 / 6 |
| Carousel change | 5.62 / 5.73 | 5.59 / 5.51 | 0.96 → 1.01 | 3/4 → 2/4 | 24 / 24 |
| Carousel jump | 7.28 / 6.80 | 8.08 / 7.14 | 0.94 → 1.09 | 2/4 → 2/4 | 20 / 20 |

All 40 warmup pairs and 80 measured pairs passed on the first attempt. Every trial reported 120 Hz, zero invalid reports and zero dropped reports. In measured frames, Parchment missed its FrameMetrics deadline 0/1,460 times in each revision. RecyclerView missed 0/1,462 before and 1/1,461 after, during candidate list steady. Thermal status was zero immediately before and after the four blocks. These two readings leave temperatures during individual trials unknown.

- The candidate list-jump P95 fell from 10.34 to 7.08 ms. The stock control also fell, from 7.79 to 6.63 ms. The paired ratio narrowed from 1.38 to 1.15, and stock remained faster in three of four pairs on both builds. The two engines each performed 100 binds per trial.
- List steady moved from zero of four Parchment wins to three of four, even as its own median rose from 4.78 to 5.09 ms. RecyclerView’s median also rose and one of its four P95s reached 10.05 ms. List reversal moved the other way, from three wins to one. Parchment’s steady, reversal and fling median binds fell from 5 / 4 / 6 to 4 / 2 / 5.
- Both engines performed all 24 requested binds in the ordinary change workload on both builds. Candidate wins split two of four for each scene. The candidate carousel split two of four on every workload, including jump, where Parchment’s paired ratios ranged from 0.85 to 1.84. The paired median for carousel jump moved from 0.94 to 1.09.

Four measured pairs per workload, one physical device and movement in the unchanged controls limit attribution. These frame-duration samples describe the tested light cards and fixture cache settings. The native pixel-jump results above measure a different cost and include separate controls for grid geometry and advance knowledge of row heights.

## Reproduce the builds and measurements

The release APKs use identical benchmark sources from `034d97193405461756f59119f40d9e7b2fb39400`. The baseline library comes from `72612918d2a66bc08c79b87699035aa36c6d6342`. Both release applications use the candidate adapter source set, so both Parchment arms can issue the same granular notification. The native probes use each revision’s core and RecyclerView extension with the same two instrumented tests. Copying the repeated finite-grid test into the baseline supplies the same trial order and operations.

| Artifact | Baseline | Candidate |
|---|---|---|
| Release AAR SHA-256 | `c6a0c511fa0f651d0457c2592726e84af059f4b76139bafec5b33640c7d4e5e3` | `4deee4baf6000b45b73d84393f69d9ac50590216d1314c2c70c0b09644f1e17e` |
| Installed release APK SHA-256 | `8c78e2e5bfc2d06e521102562dcf8f116e9f5570e07b39ea3180f532da1332ed` | `dd054a3b082639d26c9943641cbac938cfeff35626a3dde7e27d3b2c584fb0bb` |
| Installed native test APK SHA-256 | `f59c8be58c226c9cf7d9270ed0683540f1e003002f1632e78eea41b40a5b8fc4` | `5f029bf6f275c245e85bf2a1b47f2605d51f0617c1b2563a40d84550ef722b99` |
| Release APK ZIP-content SHA-256 | `53db24a68f73d652a721010d29a0f9d0a6704113d10c49b0f9e026adb1e5b7fc` | `14a91181d90842364ca5c5c4c8154ec715055d6b366350b3d8abecce68f3b722` |
| Native test APK ZIP-content SHA-256 | `3356090b5d782f61e6fd7e5806d7a1a8646d31298b25448af0cabbd8a37fe0ed` | `7f22cf3cfb79b5f6822c769fd108699c2d7d37c99b57cd1ca155e9b9f846af76` |
| Native ZIP content excluding v1 signature entries | `e1e566e56720e1365dc7d34eeb43f7c9085d2f21cb4080326fe24e992bc064b5` | `cedcd58577b733502df4aeac07c37d1a7ca7f4bfb74a54574a740ba45f868466` |

An independent rebuild from git matched both AAR hashes and every ZIP entry of all four APKs. Installed-file hashes identify the actual captures. The ZIP-content digest hashes the name-to-SHA-256 map of uncompressed entries in sorted compact JSON. A different debug signing key can change the native v1 signature entries. For independent keys the last row uses the same digest after excluding `META-INF/CERT.SF`, `META-INF/CERT.RSA` and `META-INF/MANIFEST.MF`. The standard release APKs have no v1 signature entries. [Digest implementation](../../../phase-trace/rebuild.py)

Start in a clone containing both commits, set `ANDROID_SERIAL` to the test device, and use an empty output directory. [Retrieving the pinned commits](../../../phase-trace/README.md#retrieve-the-measured-revisions) These commands use Bash, the repo’s Android toolchain, Python 3 and Android platform tools.

```bash
set -euo pipefail
repo=$(pwd)
out=$(mktemp -d)
before=72612918d2a66bc08c79b87699035aa36c6d6342
after=034d97193405461756f59119f40d9e7b2fb39400
mkdir "$out/base" "$out/head"
git archive "$before" | tar -xf - -C "$out/base"
git archive "$after" | tar -xf - -C "$out/head"
fixture=library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternRecyclerParityInstrumentedTest.java
cp "$out/head/$fixture" "$out/base/$fixture"

for stage in base head; do
  (cd "$out/$stage" && ./gradlew :library:assembleRelease :library:assembleDebugAndroidTest)
done
for block in before after; do
  stage=base
  if [[ "$block" == after ]]; then stage=head; fi
  aar="$out/$stage/library/build/outputs/aar/library-release.aar"
  (cd "$out/head" && ./gradlew -PbenchmarkAar="$aar" :benchmark:assembleRelease)
  cp "$out/head/benchmark/build/outputs/apk/release/benchmark-release.apk" "$out/$block.apk"
done

tests=mobi.parchment.widget.adapterview.PatternRecyclerParityInstrumentedTest,mobi.parchment.widget.adapterview.VariableExtentBenchmarkInstrumentedTest
for stage in base head; do
  adb -s "$ANDROID_SERIAL" install -r "$out/$stage/library/build/outputs/apk/androidTest/debug/library-debug-androidTest.apk"
  token=$(python3 -c 'import uuid; print(uuid.uuid4().hex)')
  marker="BEGIN-$token"
  adb -s "$ANDROID_SERIAL" logcat -v raw -s GeometryReplay:I ParchmentPatternBench:I ParchmentExtentBench:I > "$out/$stage-stream.log" &
  logger=$!
  adb -s "$ANDROID_SERIAL" shell log -p i -t GeometryReplay "$marker"
  adb -s "$ANDROID_SERIAL" shell am instrument -w -e class "$tests" mobi.parchment.test/androidx.test.runner.AndroidJUnitRunner > "$out/$stage-instrument.log"
  end="END-$token"
  adb -s "$ANDROID_SERIAL" shell log -p i -t GeometryReplay "$end"
  for ((i=0; i<100; i++)); do
    if grep -Fqx "$end" "$out/$stage-stream.log"; then break; fi
    sleep 0.1
  done
  kill "$logger"
  wait "$logger" || true
  grep -Fqx "$marker" "$out/$stage-stream.log"
  grep -Fqx "$end" "$out/$stage-stream.log"
  awk -v start="$marker" -v stop="$end" '$0==stop {exit} active {print} $0==start {active=1}' \
    "$out/$stage-stream.log" > "$out/$stage-operations.log"
  grep 'OK (2 tests)' "$out/$stage-instrument.log"
done

for block in before-1 after-1 after-2 before-2; do
  python3 "$out/head/scripts/scroll_benchmark.py" --serial "$ANDROID_SERIAL" \
    --apk "$out/${block%-*}.apk" --label "$block" --output "$out/matrix-$block.jsonl" \
    --warmups 1 --repetitions 2 --cache-size 2 || echo "Inspect excluded attempts in $block"
done
python3 "$repo/benchmark/results/pixel-8/input-and-window/verify_geometry_and_scroll.py" \
  --import-from "$out" --directory "$out/public"
```

To check the checked-in samples and recompute the table statistics without a device, run `python3 benchmark/results/pixel-8/input-and-window/verify_geometry_and_scroll.py`. The exporter retains warmups and every recorded failed attempt. It removes the device serial, host load, host CPU count and any error-command text. The public rows retain the device model, OS fingerprint, capture APK hash and comparison failure categories.
