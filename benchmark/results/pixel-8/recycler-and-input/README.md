# Parchment and RecyclerView on Pixel 8

With the same two-tile cache budget, Parchment’s jump-retention change cut its styled-carousel binds from **48 to 20** across sixteen alternating jumps, matching RecyclerView. Median Parchment text construction fell from **31.24 to 16.83 ms**, while RecyclerView went from 15.84 to 15.13 ms. RecyclerView had the lower frame P95 in all seven final pairs of the primary jump batch (11.65 vs. 7.20 ms for Parchment / RecyclerView). A separate fresh-process crossover reproduced the bind reduction and favored RecyclerView in five of eight final pairs.

Use exact row extents when an adapter can supply them cheaply and long pixel-distance jumps matter. On the warm 48,013 px jump, indexed Parchment bound six rows in 0.151 ms. The measured Parchment and RecyclerView paths each bound 980 rows, taking 5.036 and 22.003 ms respectively. For an existing RecyclerView adapter that needs finite repeating tiles, Parchment’s RecyclerView layout manager also reached the same visible grid with six binds. For ordinary list interaction, these results give no timing reason to migrate from RecyclerView.

All measurements on this page used one physical Pixel 8 running Android 17/API 37, reporting a 120 Hz display mode and an initial thermal status of 0. The final production sources match `ca862199a65f4f001b4eac552a17d0f149b15660`. The RecyclerView control used version 1.4.0. The original main baseline was `df9ed23`. The earlier Pixel experiments and the Android 15/API 35 emulator results have separate samples, acceptance counts and analysis. [Earlier runs and emulator controls](earlier-runs.md)

## Lightweight list and carousel

Paired values are Parchment / RecyclerView. Frame P95 is the median per-trial 95th percentile of Android application-window frame durations, in milliseconds. Each ratio is the median of the within-pair Parchment / RecyclerView P95 ratios. Parentheses give the number of pairs with lower Parchment P95 out of the total accepted. Calculating a ratio from the two displayed medians can give a different answer.

| Scene | Workload | Baseline P95 ratio | Final P95 ratio | Final P95 (ms) | Baseline binds | Final binds |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| list | steady | 0.919 (4/5) | 0.992 (3/5) | 4.29 / 4.32 | 5 / 5 | 5 / 5 |
| list | reverse | 1.016 (2/5) | 1.045 (2/5) | 4.97 / 4.75 | 4 / 3 | 4 / 3 |
| list | fling | 1.016 (2/5) | 0.970 (3/5) | 4.95 / 5.14 | 6 / 7 | 6 / 7 |
| list | change | 0.904 (4/5) | 1.061 (2/5) | 5.54 / 5.38 | 24 / 24 | 24 / 24 |
| list | jump | 1.154 (1/5) | 0.986 (3/5) | 8.62 / 8.20 | 128 / 100 | 100 / 100 |
| carousel | steady | 1.135 (0/5) | 1.129 (0/5) | 5.06 / 4.57 | 5 / 5 | 5 / 5 |
| carousel | reverse | 0.967 (4/5) | 1.092 (2/5) | 4.98 / 4.78 | 3 / 3 | 3 / 3 |
| carousel | fling | 1.101 (1/5) | 0.993 (3/5) | 5.32 / 5.31 | 5 / 6 | 5 / 6 |
| carousel | change | 1.121 (2/5) | 0.977 (4/5) | 5.05 / 5.17 | 24 / 24 | 24 / 24 |
| carousel | jump | 1.074 (1/5) | 1.250 (0/5) | 8.29 / 6.72 | 48 / 20 | 20 / 20 |

Parchment had a lower frame P95 in 22 of 50 final pairs and a median paired ratio below one in 5 of ten workloads. The two engines registered 0/1,825 and 1/1,826 missed deadlines / valid frame reports, respectively. The baseline list-steady repeat supplied five accepted pairs at 0.919. The initial run on that same baseline had four accepted pairs and a median ratio of 1.198. Small differences can change direction between batches. [Final lightweight samples](pixel-light-final.jsonl) · [Baseline](light-before.jsonl) · [List-steady repeat](light-before-steady-repeat.jsonl)

## Styled carousel with two cached tiles

Sixteen jumps alternated between two three-card pages. The reversal and fling used the same styled listings, one adjacent Parchment prefetch candidate and RecyclerView’s individual-tile grid control. Both arms rendered the same visible card pixels and exposed three accessible cards. Text build is total elapsed time inside the styled binder over one trial. Frame P95, bind counts, creates and text time are medians of accepted trials.

| Workload | Build | P95 (ms) | Paired P95 ratio | Binds | Creates | Text build (ms) |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| jump | baseline | 10.11 / 8.33 | 1.349 (1/7) | 48 / 20 | 0 / 3 | 31.24 / 15.84 |
| jump | final | 11.65 / 7.20 | 1.339 (0/7) | 20 / 20 | 0 / 3 | 16.83 / 15.13 |
| reverse | baseline | 5.16 / 4.67 | 1.061 (2/8) | 3 / 3 | 2 / 1 | 4.91 / 3.36 |
| reverse | final | 4.80 / 4.76 | 1.041 (3/8) | 3 / 3 | 2 / 1 | 2.08 / 2.17 |
| fling | baseline | 6.13 / 5.45 | 1.115 (1/8) | 5 / 6 | 2 / 4 | 6.22 / 3.98 |
| fling | final | 5.42 / 5.44 | 1.038 (3/8) | 5 / 6 | 2 / 4 | 4.17 / 3.70 |

Across all three final styled workloads, Parchment and RecyclerView recorded 0/760 and 0/761 missed deadlines / valid frame reports, respectively. The jump window includes scripted delays and settling. The per-trial text-construction timer isolates the cost of binding across the jumps. [Final jumps](pixel-heavy-jump-final.jsonl) · [Final reversal and fling](pixel-heavy-final.jsonl) · [Baseline jumps](heavy-before-jump.jsonl) · [Baseline reversal and fling](heavy-before.jsonl)

### Counterbalanced jumps in fresh processes

The primary trials installed each APK once and alternated engines. This follow-up interleaved baseline Parchment, baseline RecyclerView, final Parchment and final RecyclerView in the same block. It reinstalled and speed-compiled the APK, then force-stopped the app before **every arm**. The activity performed its usual warmup before the sixteen timed jumps. The four orders ran twice, placing each arm in each position twice and balancing the immediately preceding arm within each block. One separate four-arm warmup block preceded the eight measured blocks. [Crossover samples](pixel-jump-counterbalanced.jsonl) · [Reproduction](fixtures/README.md#fresh-process-styled-jumps-across-builds)

| Build | Engine | Accepted trials | P95 (ms) | Binds | Creates | Text build (ms) | Misses/frames |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| baseline | Parchment | 8 | 8.41 | 48 | 0 | 23.82 | 0/128 |
| baseline | RecyclerView | 8 | 6.75 | 20 | 3 | 13.21 | 0/128 |
| final | Parchment | 8 | 8.16 | 20 | 0 | 16.72 | 0/128 |
| final | RecyclerView | 8 | 6.74 | 20 | 3 | 13.23 | 0/128 |

Within each block, the final / baseline frame-P95 ratio was **0.920 (5/8)** for Parchment and **1.045 (3/8)** for RecyclerView. Parchment / RecyclerView was 1.142 (3/8) on the baseline and 1.172 (3/8) on the final build. Dividing the final engine ratio by the baseline engine ratio within each block gave a median of 1.105 (3/8). Parentheses count blocks in which the ratio was below one. The crossover reproduced the reduction in Parchment binds and text-construction time. Its within-block frame results varied across engines and builds. The two protocols give different frame-time estimates, so their samples are reported separately. Android reported thermal status 0 before and after the crossover. The ordinary styled APKs measure elapsed text-construction time and do not record per-trial CPU.

## One or two prefetch candidates

Each pair used one APK with Parchment’s cache fixed at two tiles. Values are medians for one / two candidates. Prefetch binds are included in total binds. UI CPU covers the main thread during the measured interval.

| Workload | Two / one P95 ratio (two lower) | P95 (ms) | UI CPU (ms) | Binds | Prefetch binds | Second-candidate binds |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| reverse | 1.022 (3/8) | 4.66 / 5.02 | 40.98 / 41.74 | 3 / 3 | 2 / 3 | 0 / 1 |
| fling | 0.962 (5/8) | 5.87 / 5.46 | 32.44 / 32.76 | 5 / 5 | 1 / 2 | 0 / 1 |

A second candidate moved one additional bind into prefetch at the median while total binds stayed the same. Both settings met every measured frame deadline (648 valid frame reports apiece). The paired P95 favored two candidates on flings and one on reversals, with slightly higher median main-thread CPU for two in both workloads. Core prefetch defaults to off. When enabling prefetch, start with one candidate. Two is worth testing for a fling-heavy carousel. [Final prefetch samples](pixel-paired-final.jsonl)

## Background text preparation

Each engine ran its ordinary binder and its worker-enabled binder in a counterbalanced four-arm trial. Both used one worker and a queue of two immutable text layouts. Parchment supplied patterned candidates and RecyclerView used its adjacent prefetch registry. A ready bind consumed a matching layout on the UI thread. A fallback bind built the text synchronously. The worker start and finish counts matched in every accepted trial. [Final preparation samples](pixel-prepared-final.jsonl)

| Workload | Engine | Binder | Trials | Ready / total binds | Worker jobs finished | P95 (ms) | UI CPU (ms) | Worker CPU (ms) | UI + worker CPU (ms) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| reverse | Parchment | ordinary | 8 | 0 / 24 | 0 | 4.94 | 42.43 | 0.00 | 42.43 |
| reverse | Parchment | prepared | 8 | 16 / 16 | 32 | 4.87 | 38.30 | 2.43 | 42.24 |
| reverse | RecyclerView | ordinary | 8 | 0 / 24 | 0 | 4.97 | 38.56 | 0.00 | 38.56 |
| reverse | RecyclerView | prepared | 8 | 0 / 24 | 0 | 4.68 | 36.46 | 0.00 | 36.46 |
| fling | Parchment | ordinary | 8 | 0 / 40 | 0 | 5.38 | 33.74 | 0.00 | 33.74 |
| fling | Parchment | prepared | 8 | 16 / 40 | 16 | 5.60 | 31.41 | 2.12 | 32.59 |
| fling | RecyclerView | ordinary | 8 | 0 / 48 | 0 | 5.47 | 35.46 | 0.00 | 35.46 |
| fling | RecyclerView | prepared | 8 | 1 / 48 | 30 | 5.63 | 35.81 | 3.28 | 39.60 |

Counts are totals across measured trials. Times are per-trial medians. The last column takes the median after adding the two CPU counters within each trial. Parchment’s prepared arm started and finished 16 additional warmup jobs per workload (two per trial), with zero warmup ready binds. A result prepared during warmup could reach its binder during measurement. The CPU columns exclude warmup worker time, which had a per-trial median of 1.22 ms on reversal and 1.59 ms on fling.

In this four-arm fixture, all arms met all 384 measured reversal deadlines apiece. On flings, each Parchment arm missed one of 264 deadlines and each RecyclerView arm met all 264. Preparation reduced Parchment’s median main-thread CPU in both workloads. It also changed Parchment’s reversal bind count, so the CPU difference includes both worker use and fewer binds. Its prepared arm had lower frame P95 in three of eight blocks for each workload. Enable preparation selectively when binding costs UI-thread time and a target workload confirms a benefit.

| Workload | Parchment prepared / ordinary | RecyclerView prepared / ordinary | Parchment / RecyclerView ordinary | Parchment / RecyclerView prepared |
| --- | ---: | ---: | ---: | ---: |
| reverse | 1.037 (3/8) | 0.945 (5/8) | 0.993 (4/8) | 1.049 (1/8) |
| fling | 1.020 (3/8) | 0.989 (5/8) | 1.002 (4/8) | 1.000 (4/8) |

The cross-engine ratios compare Parchment and RecyclerView under the same binder setting. Each ratio uses frame P95 within the same four-arm block. Parentheses count the blocks where the numerator had the lower P95.

## Touch dispatch

The release activity delivered touchscreen MotionEvents through the widget hierarchy. It crossed touch slop and moved back to the common start before timing. Priming travel was 33 px for Parchment and 12 px for RecyclerView throughout. Each measured leg covered 96 px. Reversal returned to the starting offset. The script held the final pointer position for 250 ms before lifting.

| Scene | Input | Travel (px) | Binds | P95 (ms) | Paired P95 ratio | Misses/frames, Parchment · RecyclerView |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| list | touchDrag | 96 / 96 | 1 / 1 | 6.13 / 4.46 | 1.450 (0/5) | 2/80 · 0/234 |
| list | touchReverse | 192 / 192 | 2 / 1 | 5.44 / 4.49 | 1.198 (0/5) | 0/160 · 0/312 |
| carousel | touchReverse | 192 / 192 | 0 / 1 | 5.22 / 5.01 | 1.008 (2/5) | 0/160 · 0/314 |
| carousel | nestedTouchReverse | 192 / 192 | 0 / 1 | 5.16 / 4.57 | 1.232 (0/5) | 0/160 · 0/314 |

The nested trial targeted the lower carousel in a vertically scrollable parent. The sibling and parent each traveled zero pixels in every measured arm. RecyclerView had lower P95 in all five nested pairs and all ten list pairs. The arms produced different numbers of window frame reports during the same gesture. Measuring input-to-display latency requires a presentation trace. [Final touch samples](pixel-touch-final.jsonl)

## Variable-height pixel scrolls

Three rounds rotated engine order on the same 4,096-row list. Each round scrolled 48,013 px, reversed to zero and repeated the forward scroll. Row heights repeated 31, 70, 43, 19 and 82 px. An independent oracle checked each visible row’s adapter position and rectangle. The table gives medians of the three synchronous scroll calls per operation and engine, with initialization, verification and logging outside the interval. RecyclerView used LinearLayoutManager with its view cache set to zero. [Final variable-height operations](pixel-final-variable-extents.jsonl)

| Operation | Engine | Binds | Extent reads | Elapsed (ms) | UI CPU (ms) |
| --- | --- | ---: | ---: | ---: | ---: |
| cold forward | Parchment measured | 980 | 0 | 6.283 | 6.252 |
| cold forward | Parchment indexed | 6 | 4096 | 2.066 | 2.049 |
| cold forward | RecyclerView linear | 980 | 0 | 24.955 | 24.846 |
| warm reverse | Parchment measured | 979 | 0 | 6.740 | 6.704 |
| warm reverse | Parchment indexed | 5 | 0 | 0.156 | 0.154 |
| warm reverse | RecyclerView linear | 979 | 0 | 23.977 | 23.886 |
| warm forward | Parchment measured | 980 | 0 | 5.036 | 5.004 |
| warm forward | Parchment indexed | 6 | 0 | 0.151 | 0.146 |
| warm forward | RecyclerView linear | 980 | 0 | 22.003 | 21.866 |

The exact-size Parchment adapter scanned 4,096 scalar extents during the initial jump and reused the index in both directions. The ordinary Parchment adapter measured row geometry on demand. These timings cover pixel-distance scrolling. An adapter-position seek calls a different layout path.

## Finite pattern and snap

Three managers scrolled the same two-column grid of labeled 80 × 80 px tiles. The fixture checked the visible identities and bounds after every call. These are single observations per manager and operation. Values in each cell follow the order Parchment core / Parchment’s RecyclerView pattern manager / stock GridLayoutManager. Both RecyclerView paths used a zero-size view cache.

| Displacement (px) | End offset (px) | Visible tiles | Binds | Elapsed (ms) | UI CPU (ms) |
| ---: | ---: | ---: | ---: | ---: | ---: |
| +51 | 51 | 8 | 2 / 2 / 2 | 1.579 / 0.547 / 1.027 | 1.505 / 0.541 / 0.945 |
| −28 | 23 | 6 | 0 / 0 / 0 | 0.288 / 0.126 / 0.157 | 0.276 / 0.124 / 0.151 |
| +48,000 | 48,023 | 6 | 6 / 6 / 1,200 | 3.445 / 2.658 / 138.639 | 3.343 / 2.621 / 137.482 |

The pattern manager then flung to adapter position 1202 and snapped its top edge to 0 px. The direct scroll-call timings in these geometry probes measure different work from the frame-duration experiments above. Both native instrumentation tests passed on the Pixel. [Final finite-pattern operations and snap](pixel-final-finite-pattern.jsonl)

## Sources and acceptance

| Final Pixel sample | Accepted measured blocks | Accepted warmups | Rejected measured attempts | Rejected warmup attempts | Rejection reasons |
| --- | ---: | ---: | ---: | ---: | --- |
| [pixel-light-final](pixel-light-final.jsonl) | 50 | 10 | 0 | 0 | — |
| [pixel-touch-final](pixel-touch-final.jsonl) | 20 | 4 | 0 | 0 | — |
| [pixel-jump-counterbalanced](pixel-jump-counterbalanced.jsonl) | 8 | 1 | 0 | 0 | — |
| [pixel-heavy-jump-final](pixel-heavy-jump-final.jsonl) | 7 | 1 | 0 | 0 | — |
| [pixel-heavy-final](pixel-heavy-final.jsonl) | 16 | 2 | 0 | 0 | — |
| [pixel-paired-final](pixel-paired-final.jsonl) | 16 | 2 | 0 | 0 | — |
| [pixel-prepared-final](pixel-prepared-final.jsonl) | 16 | 2 | 0 | 0 | — |

The runners retain every attempted block. An unsuccessful arm excludes the entire block. Warmup iterations do not enter the medians. The early lightweight candidate had 17 unsuccessful attempts, including every measured carousel jump, and the early styled reversal/fling had three rejected measured attempts. Those samples remain available with their original exclusions. [Earlier acceptance table](earlier-runs.md#acceptance-and-measurement)

The release APKs ran with ART speed compilation. The window listener recorded `FrameMetrics.TOTAL_DURATION` and counted a deadline miss when it exceeded `FrameMetrics.DEADLINE` for that frame. Display mode and window frame counts alone cannot establish distinct physical presentations. CPU uses per-thread processor time, and elapsed time includes scheduling and waits. The release trial samples retain the OS build fingerprint and APK SHA-256. Device serials, host load and raw command diagnostics are omitted.

| Final artifact | SHA-256 |
| --- | --- |
| Lightweight and touch release APK | `5def3ab7527b454edd2bb80274528855b70585fc49d9a6f39de3c837504a3d06` |
| Native instrumentation APK | `7b93e727d4669afefc73f5296b6523c905e02e2bd7134159eeee4c378cbd7ced` |
| Production core AAR used by the ordinary styled APK | `c6a0c511fa0f651d0457c2592726e84af059f4b76139bafec5b33640c7d4e5e3` |
| Ordinary styled release APK | `513f337ea18d49a2d6f6d4605590855cf27b29ed4e3b956d5329a8782d6f7a4c` |
| Styled release APK for one vs. two candidates | `c6d9b4bf4b38de57cff7cc94a6e63319f0689d34b00910fcbba905233df942e2` |
| Styled release APK for the four preparation arms | `60f8d160af83172de693268ae48671929cba6dfa53170a8f7d29348d7b8f2135` |

The last two APKs add bind counters to the final production library. The fixture’s `final-paired` and `final-prepared` build modes reconstruct them. [Ordinary styled build script](fixtures/reproduce-heavy.sh) · [Styled fixture build and device instructions](fixtures/README.md) · [Lightweight, touch and native reproduction](../../../README.md)

To recompute per-workload medians, counts and paired ratios in this directory, run the analyzer with Python 3.9 or later.

```sh
python3 analyze.py
```
