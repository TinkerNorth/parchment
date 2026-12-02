# Independent input and item-view budgets on Pixel 8

These physical controls used the integrated matrix core at `034d971` on the 120 Hz Pixel 8, before the subsequent fractional-input correction. With 4 ms programmed spacing, the candidate and both AndroidX controls displayed the last delivered change about 33 ms after the activity received it. At 47 ms spacing, all post-slop moves were individually observable and took about 42 ms from event timestamp to presentation. The sparse and high-rate input producers use the same programmed pointer path. The timing origin is the timestamp of a MotionEvent delivered to the activity. The endpoint is a traced SurfaceFlinger display-frame end. This measures the Android input and rendering path from an injected event. The small differences between arms leave the input-latency ranking unresolved.

## Independently timed changing moves

At 4 ms spacing, the producer requested 17 changing MOVEs, with a nominal 64 ms from the first to the last. Android delivered groups of updates between draws. The activity recorded the pre-dispatch content offset and MotionEvent timestamp whenever the delivered pointer x-coordinate changed. A trial needed a monotone sampled displacement and a draw at the exact settled offset after its last changing MOVE. The corresponding buffer had to reach the display before pointer-up. The original times of individual samples inside any batched MotionEvent history were unavailable. [High-rate arm records](matrix-input-4.jsonl)

| Arm | Delivered changing events (out of 17) | Exact end offset range (px) | Last delivered event → final presentation, median (range), ms | Last dispatch → final presentation, median, ms |
| --- | ---: | ---: | ---: | ---: |
| Baseline Parchment | 5–8 | 120–122 | 41.04 (38.19–44.41) | 32.73 |
| Baseline RecyclerView | 6–8 | 102–105 | 44.07 (38.20–44.31) | 32.82 |
| Integrated Parchment | 6–8 | 100–102 | 43.63 (38.21–44.39) | 32.82 |
| Integrated RecyclerView | 5–8 | 102–105 | 44.01 (38.22–44.37) | 32.75 |

The high-rate table contains one endpoint observation per trial. Its range spans all accepted measured trials for each arm. Across builds and engines, the same programmed gesture produced different settled offsets. The event-to-display interval also includes variable time in the Android input queue. These trials compare delivery of a particular gesture and leave the equal-distance latency comparison to the sparse control below.

At 47 ms spacing every arm received all 17 changing MOVEs. After the threshold crossing, each of the following sixteen steps advanced the content by exactly 6 px. The table reports medians of per-trial P50/P95 for those sixteen matched movements, plus the median delay to the exact last target. [Sparse arm records](matrix-input-47.jsonl)

| Arm | Threshold crossing / following travel (px) | Post-slop event → presentation P50 / P95 (ms) | Post-slop dispatch → presentation P50 / P95 (ms) | Last event → final presentation (ms) |
| --- | ---: | ---: | ---: | ---: |
| Baseline Parchment | 27 / 96 | 41.98 / 45.45 | 31.45 / 32.76 | 41.10 |
| Baseline RecyclerView | 6 / 96 | 41.94 / 45.73 | 31.71 / 32.79 | 41.53 |
| Integrated Parchment | 6 / 96 | 41.67 / 45.77 | 31.47 / 32.73 | 37.81 |
| Integrated RecyclerView | 6 / 96 | 42.54 / 45.60 | 31.72 / 32.78 | 41.57 |

## Equal item-view retention budgets

Both engines disabled prefetch and used the same item-view cache capacity. The two-view batch completed all six measured pairs with alternating engine order. Physical collection stopped during the subsequent six-view batch at 16:27 Toronto time on December 2, 2026. Each fresh process revisited the same two three-tile styled pages. The binder rebuilt styled content on every full bind. Both engines reached the original visible pixel digest and three accessible cards in every accepted arm. The separate immutable-content LRU was disabled. [Two-view arm records](view-budget-2.jsonl) · [Six-view arm records](view-budget-6.jsonl)

First visits comprise the first two jumps. Revisits comprise the next fourteen. Bind counts below are totals across each group per trial. The other columns give the median per-trial median within that group.

| Engine | View capacity | Visits | Full binds | Binder CPU / wall (ms) | Window layout/measure (ms) | Window frame (ms) | Request → presentation (ms) |
| --- | ---: | --- | ---: | ---: | ---: | ---: | ---: |
| Parchment | 2 | First | 6 | 2.867 / 3.088 | 3.59 | 8.15 | 32.44 |
| Parchment | 2 | Revisit | 28 | 0.939 / 0.995 | 1.26 | 4.51 | 32.63 |
| RecyclerView | 2 | First | 6 | 1.794 / 1.865 | 2.68 | 6.05 | 32.30 |
| RecyclerView | 2 | Revisit | 14 | 0.661 / 0.682 | 1.06 | 4.31 | 32.61 |

At two slots Parchment created zero tiles and performed 34 binds, while RecyclerView created three tiles and performed 20 binds. Each first destination required three binds on either engine. On each revisit Parchment bound two tiles and RecyclerView bound one. Parchment’s partial-jump retention reserves compatible donor views before keeping an outgoing binding. This can exchange extra binds for fewer creates at a tight budget. Median request-to-presentation time was within 0.03 ms between the two engines on revisits.

At six slots, the completed Pixel warmup pair recorded six binds in each arm and zero on revisits. The interrupted first measured Parchment arm logged the same six binds, but its presentation trace was empty and the matching RecyclerView arm never ran. No measured physical pair exists at this capacity. The three recorded arms are retained, with the unpaired one explicitly excluded.

## Acceptance and build provenance

| Capture | Warmup blocks | Accepted / attempted measured blocks | Missed deadlines / valid frames in accepted measured arms |
| --- | ---: | ---: | ---: |
| matrix-input-4 | 1 | 4 / 4 | 0 / 160 |
| matrix-input-47 | 1 | 4 / 4 | 1 / 320 |
| view-budget-2 | 1 | 6 / 6 | 0 / 192 |
| view-budget-6 | 1 | 0 / 1 | — |

Only view-budget-6 block 0 was incomplete. The archives retain every available arm, including its unpaired app record.

The baseline AAR came from `72612918d2a66bc08c79b87699035aa36c6d6342`. The integrated-candidate AAR and identical benchmark sources in both applications came from `034d97193405461756f59119f40d9e7b2fb39400`. A clean export reproduced the integrated AAR byte-for-byte and matched every application ZIP entry in both APKs. The source runner labels the single supplied APK as `base` in both view-budget files. Its SHA identifies the integrated matrix candidate.

| Input | SHA-256 |
| --- | --- |
| Baseline core AAR | `c6a0c511fa0f651d0457c2592726e84af059f4b76139bafec5b33640c7d4e5e3` |
| Integrated core AAR | `4deee4baf6000b45b73d84393f69d9ac50590216d1314c2c70c0b09644f1e17e` |
| Measured baseline APK | `8c78e2e5bfc2d06e521102562dcf8f116e9f5570e07b39ea3180f532da1332ed` |
| Measured integrated APK | `dd054a3b082639d26c9943641cbac938cfeff35626a3dde7e27d3b2c584fb0bb` |

Build `:library:assembleRelease` at each core revision. From the integrated revision, run `:benchmark:assembleRelease` once per packaged AAR, passing `-PbenchmarkAar=/absolute/path/to/core.aar`, and copy each resulting release APK. Re-run the paired system capture at `--gap-ms 4` and `--gap-ms 47`. For the two single-APK jump captures, pass `--cache 2 --prefetch 0` and `--cache 6 --prefetch 0` respectively. The benchmark sources, method and units are documented in the phase probe. [Capture and analysis](../../../phase-trace/README.md)

```sh
for f in matrix-input-4 matrix-input-47 view-budget-2 view-budget-6; do
  python3 scripts/scroll_phase_export.py --verify "benchmark/results/pixel-8/input-and-window/$f.jsonl"
  python3 scripts/scroll_phase_summary.py "benchmark/results/pixel-8/input-and-window/$f.jsonl"
done
```
