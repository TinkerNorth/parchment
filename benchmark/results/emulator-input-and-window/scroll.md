# Release scrolling on the API 37 emulator

This matrix compares baseline Parchment `7261291` and the fractional-touch revision `ea21cfe` against the same AndroidX RecyclerView 1.4.0 control in each APK. The dedicated ARM64 API 37 emulator (`sdk_gphone16k_arm64`, Android 17 build `CP31.260623.012`) had a 1080 × 2424 px display at 420 dpi and reported 60 Hz. The separate 120 Hz Pixel 8 matrix used the earlier integrated revision `034d971`. The emulator used ANGLE Vulkan on the SwiftShader software renderer, with HWUI Skia GL, while other tasks ran on the host. These timings characterize that virtual environment. [Physical Pixel 8 matrix](../pixel-8/input-and-window/geometry-and-scroll.md)

The horizontal list and three-card circular carousel use the same 1,200 lightweight cards. Steady scroll travels 384 px. Reversal travels 192 px in each direction. Each fling checks actual travel and end position against its paired control. Change requests 24 content updates to the first visible item with a null payload. Jump alternates 16 times between adapter positions 900 and 60. Parchment’s manual controller drives steady scrolling and reversal in this fixture. A separate native test dispatches 20 forward and 20 reverse 0.6 px MotionEvents after drag ownership and compares the two widgets’ bounds after each sample on both axes. The nested native tests also assert the full signed parent remainder when a pointer crosses outside the viewport. The framework retains ownership of touch-slop recognition. [Workload and acceptance checks](../../../scripts/scroll_benchmark.py) · [Native fractional-input comparator](../../../library/src/androidTest/java/mobi/parchment/widget/adapterview/CollectionInteractionInstrumentedTest.java)

All four blocks used the same emulator. Each installed and speed-compiled its own APK in baseline, current, current, baseline order. Each scene and workload has one warmup pair and two measured pairs per block. Engine order alternates between the two measured iterations. Parchment used two bound cache entries and one prefetch candidate. RecyclerView used its defaults. The runner retains every attempt and retries a pair at most twice for insufficient frames or dropped or invalid frame reports. Each accepted pair must pass the same geometry, travel, update count and FrameMetrics quality checks used on hardware. [Every engine trial, including warmups and rejected attempts](scroll-matrix.jsonl)

## Measured pairs

All **80 measured pairs** passed on the first attempt with zero invalid or dropped FrameMetrics reports. All 40 warmup pairs eventually passed. On the first list-steady warmup, each engine dropped one report and the runner repeated the pair. The raw file retains all 242 engine records including that excluded attempt. Geometry matched across engines and builds on every measured trial, including 437 px of list fling travel, 384 px of carousel fling travel, and the correct start positions after reversal.

P and RV denote standalone Parchment and RecyclerView. Each millisecond value is the median of the four individual window-frame P95s for its build and engine. The ratio is the median of four paired P/RV ratios. Values below one favor Parchment. The next column counts pairs in which Parchment had the lower P95. The last gives median bind counts, which were the same on both revisions for every engine and workload.

| Workload | Accepted before / current | Baseline P / RV (ms) | Current P / RV (ms) | Paired P/RV, before → current | P lower, before → current | Binds, P / RV |
|---|---:|---:|---:|---:|---:|---:|
| List steady | 4 / 4 | 128.41 / 122.22 | 98.58 / 89.87 | 0.91 → 1.22 | 3/4 → 0/4 | 4 / 5 |
| List reverse | 4 / 4 | 121.23 / 126.32 | 85.69 / 80.64 | 0.88 → 1.06 | 2/4 → 0/4 | 2 / 3 |
| List fling | 4 / 4 | 89.99 / 85.15 | 32.72 / 85.95 | 1.13 → 0.33 | 1/4 → 3/4 | 5 / 6 |
| List change | 4 / 4 | 22.18 / 37.41 | 20.88 / 19.24 | 0.59 → 1.05 | 3/4 → 1/4 | 24 / 24 |
| List jump | 4 / 4 | 21.51 / 27.20 | 22.38 / 32.76 | 0.83 → 0.75 | 3/4 → 3/4 | 100 / 100 |
| Carousel steady | 4 / 4 | 97.96 / 98.87 | 96.79 / 97.34 | 0.92 → 1.01 | 3/4 → 2/4 | 5 / 5 |
| Carousel reverse | 4 / 4 | 89.83 / 73.22 | 87.01 / 102.91 | 1.17 → 0.93 | 2/4 → 2/4 | 2 / 3 |
| Carousel fling | 4 / 4 | 84.96 / 76.20 | 88.50 / 76.36 | 1.15 → 1.18 | 1/4 → 1/4 | 5 / 6 |
| Carousel change | 4 / 4 | 22.28 / 23.71 | 19.19 / 26.94 | 0.89 → 0.81 | 3/4 → 3/4 | 24 / 24 |
| Carousel jump | 4 / 4 | 19.51 / 19.79 | 20.83 / 20.36 | 0.99 → 1.00 | 3/4 → 2/4 | 34 / 20 |

List steady and reversal show why a lower absolute time can coexist with a slower paired result. Parchment’s steady P95 fell from 128.41 to 98.58 ms, while the unchanged control fell from 122.22 to 89.87 ms. Stock had the lower P95 in all four current pairs for both steady and reversal. Parchment had the lower P95 in three of four current list-fling and list-jump pairs. Both engines did 100 binds per list-jump trial. For carousel jumps Parchment did 34 median binds against stock’s 20 in both revisions, and their current median paired frame ratio was 1.00.

The software-rendered emulator missed many application frame deadlines. Parchment missed 820 of 1,208 measured frames before and 669 of 1,251 after. RecyclerView missed 755 of 1,224 before and 666 of 1,247 after. The four current list-fling P/RV ratios ranged from 0.20 to 1.09, and carousel-fling ratios from 0.78 to 4.47. The repeatability here is in movement and operation counts. Four timing pairs per cell under concurrent host load provide limited evidence about the revision’s frame cost, and no measurement of its 120 Hz handset performance.

## Why the two-slot carousel binds twice per revisit

## Why two slots can require 34 binds

An isolated Robolectric probe at `ea21cfe` used the release carousel’s three-tile geometry, view types, warmup and 16 alternating destinations. With prefetch disabled and a two-entry cache, the adapter had created four distinct views when the first jump began. One large and two small tiles were visible. The fourth view retained a large tile binding, and both type-specific scrap pools were empty. This inventory held after every jump with zero additional creates. Keeping two previous bindings while showing three different destination tiles requires at least **five distinct views**. With four views, six first-visit binds plus at least two binds on each of 14 revisits gives exactly 34. The one-way control visited 16 new pages, performed the unavoidable 48 binds, and created zero additional views. [Checked-in inventory tests](../../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/JumpCacheLayoutManagerTest.java)

In a separate scratch counterfactual, retaining outgoing bindings without reserving compatible donors created a fifth view during setup. Sixteen alternating jumps then needed 20 binds. Sixteen one-way jumps still needed 48. With production code, the existing two-entry prefetch-enabled regression also starts the jumps with five views and achieves 20 binds without creating more during the jumps. For frequent revisits with prefetch disabled, the measured six-entry configuration kept whole pages and needed only the six first-visit binds. That configuration allocates more views. These allocation counts come from deterministic test fixtures. The timing comparisons come from the device captures. [Production donor policy and cache](../../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewManager.java) · [Existing warmed-cache regressions](../../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/JumpCacheLayoutManagerTest.java) · [Physical view-cache capacity comparison](../pixel-8/input-and-window/final-controls.md)

Run the inventory tests alongside the warmed-cache regressions with `./gradlew :library:testDebugUnitTest --tests '*JumpCacheLayoutManagerTest'`. The suite checks movement, view types, retained bindings, creates and binds.

## Reproduce

Both release APKs use identical app sources from `ea21cfe0c70cbf22629b9616ddb34b927415316a` and the candidate benchmark adapter source set. The baseline AAR is built at `72612918d2a66bc08c79b87699035aa36c6d6342`. The standard benchmark sources are also identical to the physical matrix harness in `034d971`. The archived base APK has the same ZIP-entry contents as the physical base APK.

| Artifact | Baseline | Current |
|---|---|---|
| Core release AAR SHA-256 | `c6a0c511fa0f651d0457c2592726e84af059f4b76139bafec5b33640c7d4e5e3` | `51e9237bc48453f57e60a1941b558e91e18cf14d6ffed33f71b41636a69a1e15` |
| Installed release APK SHA-256 | `896a4a75b377368288d3c6a59c0d51201b00dd2f7e4311f8640113e42d3fd084` | `d4fac91451d23fe20df63bd09d6c21f30b9867169dc8af68a54ff1fd842e0e4d` |
| Release APK ZIP-content SHA-256 | `53db24a68f73d652a721010d29a0f9d0a6704113d10c49b0f9e026adb1e5b7fc` | `54f91321595913c84b538951af0d085ded961ea53e6c2d6e258a6191330215d2` |

Use a clone containing the measured revisions. Run from the repository root with Bash, the repo’s Android toolchain and `ANDROID_SERIAL` set to the API 37 virtual device. [Retrieving the pinned commits](../../phase-trace/README.md#retrieve-the-measured-revisions) The ZIP-content digests allow verification across release APK signing-block differences. [Digest implementation](../../phase-trace/rebuild.py)

```bash
set -euo pipefail
repo=$(pwd)
out=$(mktemp -d)
mkdir "$out/base" "$out/current"
git archive 72612918d2a66bc08c79b87699035aa36c6d6342 | tar -xf - -C "$out/base"
git archive ea21cfe0c70cbf22629b9616ddb34b927415316a | tar -xf - -C "$out/current"
for stage in base current; do
  (cd "$out/$stage" && ./gradlew :library:assembleRelease)
  aar="$out/$stage/library/build/outputs/aar/library-release.aar"
  (cd "$out/current" && ./gradlew -PbenchmarkAar="$aar" :benchmark:assembleRelease)
  cp "$out/current/benchmark/build/outputs/apk/release/benchmark-release.apk" "$out/$stage.apk"
done
for block in base-1 current-1 current-2 base-2; do
  python3 "$out/current/scripts/scroll_benchmark.py" --serial "$ANDROID_SERIAL" \
    --apk "$out/${block%-*}.apk" --label "$block" --output "$out/matrix-$block.jsonl" \
    --warmups 1 --repetitions 2 --cache-size 2 || echo "Inspect excluded attempts in $block"
done
python3 "$repo/benchmark/results/pixel-8/input-and-window/verify_geometry_and_scroll.py" \
  --emulator-matrix --import-from "$out" --directory "$out/public"
```

To verify the checked-in capture without a device, run `python3 benchmark/results/pixel-8/input-and-window/verify_geometry_and_scroll.py --emulator-matrix`. The validator checks exact block, engine, workload and attempt membership, re-evaluates acceptance from the recorded observations and calculates paired summaries. It rejects unknown private fields and removes device serials, host details and error-command text on export.
