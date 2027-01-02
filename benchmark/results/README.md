# Benchmark results

| Evidence | Scope |
| --- | --- |
| [Pre-overhaul snapshot](baselines/pre_overhaul_baseline.json) | Commit `a97c02cb`, host JVM, allocations, compiler reports, test counts and artifact sizes. Android frame timing and PSS are absent. [Capture and compare a candidate](../README.md#offline-host-capture). |
| [Overhaul host comparison](baselines/README.md) | Work counts, allocations, Compose compiler checks and retained DEX, including the Views sample size warning. |
| [Paired emulator trials](paired-carousel/README.md) | Views carousel on Android 35 and TV 36, including reverse-order runs and same-APK controls. |
| [Release suite](release-suite/README.md) | Archived `baseline-3.0.0`, candidate and RecyclerView runs on Robolectric and a physical Pixel 8 at 60 and 120 Hz. [Run against `baseline-3.1.0`](../README.md#comparing-the-published-310-aar) in a fresh directory. |
| [Phase 14 A/B](phase-14-ab/README.md) | Seven opt-in capabilities on a physical Pixel 8 at 120 Hz, with separate control and treatment observations. |
| [3.2 preview instructions](../scripts/bench32.md) | Six phone and TV workloads. A hardware comparison needs matched Android files from two builds. |

## API 35 emulator scrolling results

The next comparison covers patterned tile virtualization, adapter updates, a tuned RecyclerView page holder and cold foreground memory. [Newer measurements](visible-tiles/README.md)

On two Android emulators a million-row list recovered its exact jump geometry after detecting a stale size in the destination. That jump required 991 binds. Correcting the extent generation reduced the next forward jump to six. [Variable-prefix replay measurements](variable-prefix-replay/README.md)

The 8-pixel list drag moved five attached cards with 5 child layouts on the baseline and 0 on the candidate. One visible color change used 5 binds and 5 layouts on the baseline, 1 bind and 0 layouts on the candidate, and 1 bind and 0 layouts on the paired RecyclerView control.

Across six paired foreground memory samples per scene, the candidate’s median process PSS was 393 KiB lower than RecyclerView’s on the list and 454.5 KiB lower on the carousel. Its private resident Java heap category was 52 and 60 KiB higher, respectively. [Foreground process memory and raw samples](memory.md)

Each comparison uses five warm, matched Parchment and RecyclerView 1.4.0 trial pairs. Both implementations completed the same logical offset changes and content operations. The single-operation probes use a 300 × 128 pixel viewport. The ordinary list timing workloads use 480 × 128 pixels. The repeating mixed-span carousel uses 192 × 128 pixels and begins on its final logical page. Both adapters contain 1,200 records. The candidate enables a two-view cache and item prefetch.

## Build and device

| Build | Revision or label | AAR SHA-256 | Benchmark APK SHA-256 |
| --- | --- | --- | --- |
| Baseline | `7cd0772dd5dbdae608843447dbad85225360a14d` | `947207f33d9c86d3e608d598452098104b5aff804baecfcc91c42ab0f50d9a60` | `9bac251bebfb26e7691b1b1d8f177263141ada6d99956d843fd4522223d13985` |
| Candidate | `1b6e369cb332d33b6c805cbaed93367dd4fa73ed` | `254af27d383bb90f1221483eb408d69b8155d72c55f6de59f23d225f069d8d78` | `2aad693cc17f7571fbb52fc928ce1edac7263c70b4275115c17e524b82ec5e41` |

The compressed library archives were 128,096 bytes for Parchment 2.3.0, 188,382 for the candidate and 452,493 for RecyclerView 1.4.0. Those sizes exclude transitive dependencies and application-level shrinking. The staged Parchment POM declares zero runtime dependencies.

Android 15/API 35, `sdk_gphone64_arm64`, `google/sdk_gphone64_arm64/emu64a:15/AE3A.240806.043/12960925:userdebug/dev-keys`, 60 Hz, emulator serial `emulator-5576`. The read-only cn_pixel7_api35 AVD restarted between baseline and candidate. Both runs used the same API 35 image, 1080 × 2400 pixels at 420 dpi, and the software Vulkan/ANGLE renderer. The release applications were non-debuggable, shell-profileable and compiled with ART’s speed filter.

- Baseline recorded 60 valid measured pairs and 0 invalid attempts. Host one-minute load ranged from 19.0–122.9 on 10 logical CPUs.
- Candidate recorded 60 valid measured pairs and 0 invalid attempts. Host one-minute load ranged from 26.6–62.7 on 10 logical CPUs.

The runner alternated engine order on the same emulator, discarded the first pair for warmup, and checked geometry before and after every workload. Each activity also warmed the scroll in both directions. Host load varied between and within runs. Compare each implementation with its contemporaneous RecyclerView trial. Physical-device timing is pending.

## Frame timing

Numbers in each cell are Parchment / RecyclerView. Frame counts and missed-deadline percentages use the sum of reported frames across valid measured trials. Durations and overruns are the median of the five per-trial nearest-rank percentiles, in milliseconds. A miss is an Android window frame whose total duration exceeds that frame’s deadline. Positive overrun is the excess duration with a floor of zero. Raw rows include discarded attempts, P50 and operation counts. Single-frame probes are reported under operations.

### Baseline

| Scene | Workload | Frames | Missed deadline | P95 ms | P99 ms | Overrun P95 ms | Overrun P99 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| list | steady | 238 / 234 | 47.1% / 49.6% | 99.35 / 85.82 | 118.50 / 108.64 | 13.24 / 7.79 | 19.75 / 24.45 |
| list | reverse | 238 / 236 | 49.2% / 46.2% | 84.09 / 67.59 | 86.78 / 68.67 | 15.84 / 2.15 | 22.14 / 7.44 |
| list | fling | 114 / 119 | 43.0% / 41.2% | 91.40 / 87.08 | 94.39 / 90.51 | 11.88 / 5.60 | 20.71 / 23.85 |
| list | change | 120 / 120 | 99.2% / 98.3% | 21.03 / 20.93 | 44.91 / 21.22 | 4.36 / 4.26 | 28.24 / 4.55 |
| list | jump | 80 / 80 | 100.0% / 100.0% | 19.35 / 23.97 | 19.35 / 23.97 | 2.69 / 7.30 | 2.69 / 7.30 |
| carousel | steady | 233 / 237 | 39.9% / 46.4% | 79.87 / 86.16 | 99.06 / 98.48 | 2.60 / 3.86 | 17.20 / 33.05 |
| carousel | reverse | 238 / 237 | 61.8% / 81.4% | 126.25 / 153.81 | 154.06 / 163.85 | 21.05 / 44.18 | 37.40 / 59.09 |
| carousel | fling | 120 / 75 | 35.8% / 38.7% | 69.41 / 69.19 | 81.66 / 69.19 | 4.57 / 2.64 | 12.08 / 2.64 |
| carousel | change | 120 / 120 | 98.3% / 99.2% | 20.38 / 19.76 | 20.73 / 20.94 | 3.71 / 3.09 | 4.06 / 4.27 |
| carousel | jump | 80 / 80 | 98.8% / 100.0% | 29.91 / 41.53 | 29.91 / 41.53 | 13.24 / 24.87 | 13.24 / 24.87 |

### Candidate

| Scene | Workload | Frames | Missed deadline | P95 ms | P99 ms | Overrun P95 ms | Overrun P99 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| list | steady | 238 / 234 | 43.3% / 68.4% | 105.86 / 118.38 | 115.53 / 129.85 | 8.58 / 29.85 | 23.96 / 41.59 |
| list | reverse | 234 / 238 | 52.1% / 49.6% | 134.28 / 135.14 | 174.10 / 170.15 | 31.04 / 26.68 | 71.00 / 46.69 |
| list | fling | 89 / 96 | 58.4% / 60.4% | 128.46 / 128.30 | 156.40 / 128.30 | 20.14 / 32.76 | 39.73 / 32.76 |
| list | change | 117 / 120 | 88.9% / 91.7% | 94.59 / 54.64 | 106.39 / 68.06 | 55.15 / 28.60 | 59.74 / 40.06 |
| list | jump | 80 / 80 | 100.0% / 100.0% | 51.93 / 47.35 | 51.93 / 47.35 | 35.26 / 30.69 | 35.26 / 30.69 |
| carousel | steady | 239 / 237 | 21.3% / 20.3% | 87.63 / 68.11 | 97.86 / 70.91 | 14.48 / 6.13 | 16.64 / 8.32 |
| carousel | reverse | 235 / 238 | 32.3% / 30.3% | 69.90 / 88.42 | 71.46 / 90.72 | 3.92 / 10.05 | 12.51 / 25.33 |
| carousel | fling | 111 / 69 | 54.1% / 55.1% | 86.04 / 93.27 | 92.05 / 93.27 | 8.71 / 10.01 | 11.41 / 10.01 |
| carousel | change | 120 / 120 | 99.2% / 97.5% | 22.08 / 24.37 | 25.23 / 34.63 | 5.41 / 7.70 | 8.56 / 17.60 |
| carousel | jump | 80 / 80 | 100.0% / 100.0% | 21.45 / 23.94 | 21.45 / 23.94 | 4.78 / 7.27 | 4.78 / 7.27 |

## Paired P95 comparisons

The candidate had a lower paired median P95 in seven of the ten timed workloads. Visible carousel changes favored Parchment in all five pairs, with a median ratio of 0.94. Steady carousel scrolling favored RecyclerView in four of five pairs, with a median ratio of 1.29. Missed-deadline rates and absolute tails in the tables above show how the two measures varied by workload.

Each ratio divides Parchment’s P95 total frame duration by RecyclerView’s P95 from the same measured pair. The table reports the median of those five ratios and the number of pairs in which Parchment was faster. A ratio below 1.00 favors Parchment. Per-build RecyclerView values above show the variation in the emulator control.

| Scene | Workload | Baseline median ratio | Baseline faster pairs | Candidate median ratio | Candidate faster pairs |
| --- | --- | ---: | ---: | ---: | ---: |
| list | steady | 1.10 | 2 / 5 | 0.89 | 3 / 5 |
| list | reverse | 1.03 | 2 / 5 | 0.99 | 3 / 5 |
| list | fling | 0.86 | 3 / 5 | 1.19 | 2 / 5 |
| list | change | 0.92 | 3 / 5 | 1.41 | 2 / 5 |
| list | jump | 0.78 | 4 / 5 | 0.86 | 3 / 5 |
| carousel | steady | 0.98 | 3 / 5 | 1.29 | 1 / 5 |
| carousel | reverse | 0.89 | 3 / 5 | 0.86 | 3 / 5 |
| carousel | fling | 1.00 | 2 / 5 | 0.94 | 3 / 5 |
| carousel | change | 1.04 | 1 / 5 | 0.94 | 5 / 5 |
| carousel | jump | 0.80 | 5 / 5 | 0.96 | 4 / 5 |

## Child operations

Each cell reports median card creations / adapter binds / card onMeasure callbacks / card onLayout callbacks per measured trial. Android may skip a callback when the same recycled view receives unchanged bounds. RecyclerView appears twice because it ran alongside each AAR.

| Scene | Workload | Baseline Parchment | Baseline RecyclerView | Candidate Parchment | Candidate RecyclerView |
| --- | --- | ---: | ---: | ---: | ---: |
| list | short | 0 / 0 / 0 / 5 | 0 / 0 / 0 / 0 | 0 / 0 / 0 / 0 | 0 / 0 / 0 / 0 |
| list | singleChange | 0 / 5 / 0 / 5 | 0 / 1 / 0 / 0 | 0 / 1 / 0 / 0 | 0 / 1 / 0 / 0 |
| list | steady | 0 / 6 / 0 / 413 | 2 / 5 / 6 / 6 | 2 / 5 / 3 / 6 | 2 / 5 / 6 / 6 |
| list | reverse | 0 / 5 / 0 / 410 | 2 / 3 / 6 / 6 | 1 / 2 / 1 / 5 | 2 / 3 / 6 / 6 |
| list | fling | 0 / 7 / 0 / 181 | 3 / 6 / 7 / 7 | 1 / 5 / 2 / 7 | 3 / 6 / 7 / 7 |
| list | change | 0 / 192 / 0 / 192 | 0 / 24 / 0 / 0 | 0 / 24 / 0 / 0 | 0 / 24 / 0 / 0 |
| list | jump | 15 / 144 / 15 / 0 | 25 / 100 / 128 / 128 | 1 / 128 / 2 / 128 | 25 / 100 / 128 / 128 |
| carousel | steady | 3 / 6 / 5 / 294 | 1 / 5 / 6 / 6 | 4 / 6 / 5 / 5 | 1 / 5 / 6 / 6 |
| carousel | reverse | 3 / 3 / 3 / 291 | 1 / 3 / 6 / 6 | 2 / 3 / 2 / 2 | 1 / 3 / 6 / 6 |
| carousel | fling | 3 / 6 / 5 / 153 | 4 / 6 / 6 / 6 | 4 / 7 / 5 / 6 | 4 / 6 / 6 / 6 |
| carousel | change | 0 / 144 / 0 / 0 | 0 / 24 / 0 / 0 | 0 / 24 / 0 / 0 | 0 / 24 / 0 / 0 |
| carousel | jump | 16 / 112 / 18 / 2 | 3 / 20 / 48 / 48 | 1 / 96 / 4 / 34 | 3 / 20 / 48 / 48 |

An intermediate candidate at `51dbe31` created 48 cards over 16 deep list jumps. Reusing the drawn window through the replacement layout reduced that to 1 on the corrected candidate. The baseline created 15 and the corrected candidate’s RecyclerView control created 25. [Intermediate jump observations](jump-regression.jsonl)

Two additional regression probes exercise Parchment-specific behavior. After 50 offscreen jumps in a five-child window, 2.3.0 held 55 entries in the attached-view bookkeeping. The candidate held five. Detached views may also live in the bounded recycling pool. Selecting position 99,999 in a repeating one-tile pattern took 100,000 definition reads on 2.3.0 and one on the candidate. [Movement tests](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/MovementLayoutManagerTest.java) · [Pattern lookup tests](../../library/src/test/java/mobi/parchment/widget/adapterview/gridpatternview/PatternWorkTest.java)

The steady drag traversed 384 pixels. Reversal traversed 192 pixels in each direction. The native list fling used both platform scrollers’ shared prediction at the device density. The carousel crossed its logical seam and snapped to page boundaries. The visible-change workload applied 24 updates. Deep jumps alternated between logical positions 900 and 60. Full per-trial offsets and APK identities accompany the results. [Baseline JSON Lines](baseline.jsonl) · [Candidate JSON Lines](candidate.jsonl) · [Run instructions](../README.md)
