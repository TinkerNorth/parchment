# Views carousel on two Android emulators

**Three of the four final comparisons exceeded a performance limit.** Both phone runs and the TV run with the old APK first failed. Every same-APK control also failed, so the timing changes cannot be attributed to the library from these measurements alone.

Across four series, 640 launches completed the centered hero carousel with zero focal error and no dropped frame reports. A dropped report counts missing measurement data. A measured frame can still miss its deadline.

The [pre-overhaul snapshot](../baselines/pre_overhaul_baseline.json) contains no Android trials. The older checkout needed a backport of the workload. The official matched Android baseline remains missing, and these supplemental measurements support no physical hardware claims.

## Procedure

The TV (API 36, D-pad mode) and phone (API 35, touch mode) each ran four 60 Hz captures in order — old, new, new, old. Each file contains five blocks of four fresh launches in outline, AGSL, AGSL, outline order. Each launch warms up for 18 frames, scrolls for 96 frames and then flings.

The [comparison rules](../../scripts/bench32.md#comparing-two-revisions) apply separately to each metric and mask. Counts include all checked metrics. The negative controls compare each APK’s second capture with its first on the same emulator, using the recorded SHA-256 to verify identity.

All changes are **new minus old**. Frame durations and process proportional set size (PSS) compare medians of five block means. Each overrun column shows the largest increase across matched trials for that mask. Rates use percentage points.

## Final comparison

The [final 160 launches](final/) paired the pre-overhaul library with the optimized draw build. The new APK ran first in the only passing TV comparison. On the phone, the largest increase was 55 overruns. Both phone controls also exceeded the limits for total frame time, GPU time and overruns.

| Emulator | Comparison | Failures | Warnings |
| --- | --- | ---: | ---: |
| TV | Old first | 2 | 1 |
| TV | New first | 0 | 0 |
| TV | Old control | 9 | 2 |
| TV | New control | 3 | 1 |
| Phone | Old first | 6 | 2 |
| Phone | New first | 7 | 1 |
| Phone | Old control | 11 | 4 |
| Phone | New control | 10 | 0 |

| Emulator | Order | Mask | Draw P50 µs | Total P95 ms | Total P99 ms | PSS KiB | Overruns | Rate change in points |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| TV | Old first | Outline | +4.90 | -3.81 | -7.20 | +452.0 | +1 | +0.77 |
| TV | Old first | AGSL | +4.06 | -0.34 | +3.37 | +432.5 | +12 | +10.72 |
| TV | New first | Outline | +4.08 | -6.02 | -11.19 | +527.0 | +1 | +0.76 |
| TV | New first | AGSL | +3.23 | -8.33 | -12.04 | +489.0 | +0 | +0.00 |
| Phone | Old first | Outline | +6.21 | +1.05 | -10.29 | +342.0 | +52 | +43.07 |
| Phone | Old first | AGSL | +6.08 | -4.32 | +9.95 | +500.0 | +55 | +50.66 |
| Phone | New first | Outline | +4.12 | -9.77 | -12.34 | +372.0 | +46 | +37.59 |
| Phone | New first | AGSL | +3.54 | +4.57 | -13.96 | +547.0 | +53 | +48.00 |

Median draw time remained 3.23 to 6.21 microseconds higher than before the overhaul. PSS increased by 342 to 547 KiB, within the 1,024 KiB absolute allowance. The [isolated draw experiment](#isolating-the-child-drawing-change) shows the portion of draw work recovered by the final change. Check both timing and memory on matched physical devices before making a performance claim.

## First series

| Emulator | Comparison | Failures | Warnings |
| --- | --- | ---: | ---: |
| TV | Old first | 4 | 0 |
| TV | New first | 7 | 4 |
| TV | Old control | 6 | 0 |
| TV | New control | 11 | 2 |
| Phone | Old first | 4 | 0 |
| Phone | New first | 8 | 2 |
| Phone | Old control | 5 | 1 |
| Phone | New control | 10 | 0 |

| Emulator | Order | Mask | Draw P50 µs | Total P95 ms | Total P99 ms | PSS KiB | Overruns | Rate change in points |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| TV | Old first | Outline | +4.17 | -5.93 | -12.49 | +16,922.0 | +1 | +0.77 |
| TV | Old first | AGSL | +4.88 | -6.59 | -9.08 | +16,980.0 | +3 | +2.49 |
| TV | New first | Outline | +7.12 | +2.89 | -2.22 | -1,983.5 | +5 | +3.90 |
| TV | New first | AGSL | +7.10 | +11.63 | +17.90 | -1,272.0 | +35 | +27.56 |
| Phone | Old first | Outline | +5.42 | +1.37 | +1.68 | +456.0 | +23 | +19.64 |
| Phone | Old first | AGSL | +5.19 | -16.48 | -20.55 | +611.5 | +7 | +6.64 |
| Phone | New first | Outline | +6.62 | +17.58 | +11.15 | +150.0 | +21 | +15.44 |
| Phone | New first | AGSL | +6.33 | -1.62 | -1.48 | +175.0 | +22 | +18.68 |

With the new APK first, total P99 rose by 17.90 ms for TV AGSL and 11.15 ms for phone outline. GPU timing also failed for TV AGSL P99, phone AGSL P99 and phone outline P95. The new APK alone showed up to 34 more overruns on TV and 23 more on the phone between captures.

The TV PSS difference reversed sign for both masks. With the old TV APK unchanged, outline PSS rose by 29,044 KiB between captures. Eight separate TV snapshots taken during scrolling showed much smaller differences in the heap categories. Each row gives the change in KiB from one old and new pair in the `dumpsys meminfo` App Summary.

| TV mask and pair | Java heap | Native heap | Code | Total PSS |
| --- | ---: | ---: | ---: | ---: |
| Outline 1 | -8 | 0 | +168 | -1,413 |
| Outline 2 | +32 | -8 | -2,184 | -2,307 |
| AGSL 1 | -64 | +60 | -532 | -1,694 |
| AGSL 2 | -80 | -136 | +3,280 | +2,955 |

## Second series

We repeated the full sequence on the same two emulators with no local builds running. The [second set of 160 launches](verification/) compares the same old APK with a fresh integration build. We kept both orders, the same 60 Hz configuration and the same thresholds. Results below use the first series’ units and sign convention.

| Emulator | Comparison | Failures | Warnings |
| --- | --- | ---: | ---: |
| TV | Old first | 3 | 2 |
| TV | New first | 6 | 4 |
| TV | Old control | 2 | 0 |
| TV | New control | 6 | 0 |
| Phone | Old first | 5 | 0 |
| Phone | New first | 7 | 4 |
| Phone | Old control | 4 | 1 |
| Phone | New control | 8 | 1 |

| Emulator | Order | Mask | Draw P50 µs | Total P95 ms | Total P99 ms | PSS KiB | Overruns | Rate change in points |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| TV | Old first | Outline | +5.19 | +0.58 | -6.61 | +404.5 | +2 | +1.53 |
| TV | Old first | AGSL | +5.81 | +3.92 | +4.95 | +399.0 | +9 | +6.92 |
| TV | New first | Outline | +7.00 | +1.49 | +6.23 | +469.5 | +9 | +7.17 |
| TV | New first | AGSL | +5.88 | +0.03 | -2.22 | +412.0 | +15 | +11.86 |
| Phone | Old first | Outline | +7.48 | -5.42 | -1.61 | +402.0 | +15 | +12.04 |
| Phone | Old first | AGSL | +5.65 | -0.89 | -10.13 | +331.0 | +9 | +9.87 |
| Phone | New first | Outline | +7.12 | +6.10 | +25.91 | +377.5 | +30 | +24.62 |
| Phone | New first | AGSL | +6.48 | +2.37 | -2.78 | +408.5 | +43 | +45.56 |

All four comparisons and all four same-APK controls failed the overrun checks again. Phone outline P99 improved by 1.61 ms with the old APK first and worsened by 25.91 ms with the new one first. P99 also failed when repeating the new APK on each emulator. The controls prevent attributing these timing changes to the library.

PSS was higher in all eight comparisons by 331 to 469.5 KiB. Each change stayed within the 1,024 KiB absolute allowance. The largest absolute same-APK shift was 73 KiB. Treat the higher PSS as a finding to investigate on physical devices before drawing a memory conclusion.

### Draw time across both series

The median draw time increased by 4.17 to 7.48 microseconds across the 16 comparisons. The increase appeared in every matched launch pair. For either APK compared with itself, the largest absolute shift was 1.88 microseconds. Draw time is an informational metric. This small, consistent increase is distinct from the millisecond-scale variation in total frame times.

## Isolating the child drawing change

The [draw experiment](draw-change/) compares the second series’ integration build with the same library after skipping redundant child-count, thermal and layout queries on a plain draw. Its 160 launches use the same procedure. Here **old** means the unoptimized integration build and **new** means the isolated change.

The new APK recorded lower median draw time in 39 of 40 matched TV launches and 35 of 40 matched phone launches. Median draw time fell by 0.92 to 3.27 microseconds across the eight comparisons. Frame tails were mixed. With the new APK first on the phone, outline P99 rose 23.95 milliseconds and the largest increase was 75 overruns. Both same-APK controls failed on each emulator.

| Emulator | Comparison | Failures | Warnings |
| --- | --- | ---: | ---: |
| TV | Old first | 3 | 3 |
| TV | New first | 2 | 1 |
| TV | Old control | 2 | 0 |
| TV | New control | 2 | 0 |
| Phone | Old first | 4 | 0 |
| Phone | New first | 9 | 2 |
| Phone | Old control | 4 | 0 |
| Phone | New control | 10 | 3 |

| Emulator | Order | Mask | Draw P50 µs | Total P95 ms | Total P99 ms | PSS KiB | Overruns | Rate change in points |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| TV | Old first | Outline | -1.33 | -0.52 | -6.33 | -6.0 | +2 | +1.56 |
| TV | Old first | AGSL | -3.27 | +2.52 | +1.10 | +6.0 | +20 | +15.75 |
| TV | New first | Outline | -2.04 | +0.09 | -0.04 | -15.0 | +1 | +0.77 |
| TV | New first | AGSL | -1.88 | +0.24 | +4.11 | -14.5 | +9 | +7.59 |
| Phone | Old first | Outline | -2.46 | -17.48 | -9.57 | -10.5 | +13 | +10.82 |
| Phone | Old first | AGSL | -2.79 | -20.17 | -12.27 | -6.5 | +8 | +6.55 |
| Phone | New first | Outline | -0.92 | +21.14 | +23.95 | -219.5 | +75 | +61.13 |
| Phone | New first | AGSL | -1.25 | +2.07 | +6.09 | -222.5 | +35 | +31.35 |

## Reproduce

Run `python3 -B benchmark/results/paired-carousel/summary.py` from the repository root to regenerate the final comparison tables. Use `--series first` for the first series, `--series verification` for the second series and `--series draw-change` for the isolated change. Add `--json` for every metric, verdict and effect size from [the Android comparator](../../scripts/compare_baseline.py).

| Raw file prefix | Measured checkout | Git tree for `library/src/main` |
| --- | --- | --- |
| `pairbefore` | `a97c02cb` | `e71d9e8f57311bc059fe393af62afb872da7c038` |
| `pairafter` | Local `87d7725e` | `64055eaa8ee5867b9ba3d66b225f4228ed52561d` |
| `verification/pairbefore` | `a97c02cb` | `e71d9e8f57311bc059fe393af62afb872da7c038` |
| `verification/pairafter` | Local `bed32a25` | `bbc622bd560c625b5d7c155e8b30655f4e2dd4ea` |
| `draw-change/pairbefore` | Local `bed32a25` | `bbc622bd560c625b5d7c155e8b30655f4e2dd4ea` |
| `draw-change/pairafter` | Integration plus the change in `e89f366a` | `a3674be7148f33f1caa64ae43356a1f72364fdf7` |
| `final/pairbefore` | `a97c02cb` | `e71d9e8f57311bc059fe393af62afb872da7c038` |
| `final/pairafter` | Same optimized APK as `draw-change/pairafter` | `a3674be7148f33f1caa64ae43356a1f72364fdf7` |

To reproduce the shared driver, copy the new `benchmark/src` into the old checkout. In both copies use `new ListView<>(root.getContext())` in `ViewsDeckWorkload` and `new GridView<>(root.getContext())` in `ViewsTvWorkload`, removing the unused `Orientation` and `SnapPosition` imports. Neither constructor runs in the carousel scenario. All 85 files under `benchmark/src` matched byte for byte. In the old `benchmark/build.gradle.kts` also register `src/phase14/AndroidManifest.xml` for the debug and release source sets inside `if (isCandidateTrack)`.

[Build and install](../../scripts/bench32.md#build-and-install-the-candidate-apks) the Views release APK from each source checkout. Run the new checkout’s command below once per capture with `MODE=dpad` for TV and `MODE=touch` for phone. Set `SERIAL` to that emulator and `OUTPUT` to a fresh JSONL path. The second pair of captures uses the `-reverse` suffix.

```sh
python3 -B benchmark/scripts/bench32.py run --engine views --scenario m3-carousel-centered-hero \
  --input-mode "$MODE" --refresh-rate 60 --serial "$SERIAL" --output "$OUTPUT"
```
