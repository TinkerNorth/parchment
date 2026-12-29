# Physical Pixel 8 Hardware Trial Report (Android 17 / API 37)

This report summarizes physical-device verification, dual-rate sparse mosaic
telemetry (`PERF04D`, `PERF04`, `PERF07`), settled-navigation (`PERF05B2`) and
observer-cost (`PERF06`) controls, ART baseline-profile (`PROF01 / T1`)
comparisons, and post-Stage-14 (`0d562eea6d`) `:benchmark` release and Phase 14
opt-in A/B verification collected on a physical Google Pixel 8 handset.

All raw logs, continuous Perfetto traces, device identifiers, and host receipts
remain private outside version control in accordance with
[recording.md](../../checks/mosaic-trial/recording.md).

## Scope and Honesty Boundary

- **Single flagship handset:** Measurements cover one physical **Google Pixel 8**
  (`arm64-v8a`, Android 17 / API 37, `420 dpi`, exact hardware `60.00000 Hz` and
  `120.00001 Hz` modes, `Thermal Status: NONE`, AC powered, `animation_scale = 1.0`,
  user display settings restored after every run).
- **Pilot vs. multi-tier confirmation:** The dual-rate sparse mosaic session
  (`1` Latin square = `64` measured launches + `32` primers) is a feasibility
  pilot on one flagship handset. Multi-device confirmation across low- and
  mid-tier Android handsets and `90 Hz` panels remains open.
- **Separate non-automated gates:** Manual spoken TalkBack and Switch Access
  reviews (`N1S-HUMAN`, `A5-HUMAN`, per
  [A5_HUMAN_ACCESSIBILITY_PROTOCOL.md](A5_HUMAN_ACCESSIBILITY_PROTOCOL.md)) and
  maintainer-only Maven Central signing, tagging, and Stable website promotion
  (`F05`) remain explicitly separate from this hardware report.

## 1. Instrumented Jetpack, Native Compose, and ADPF Verification

All five physical-device instrumented groups passed on Pixel 8 (Android 17 / API 37)
against `main` (`0d562eea6d`):

| Suite | Result | Verified hardware behavior |
| --- | ---: | --- |
| `:adpf:connectedDebugAndroidTest` | **2 / 2 PASS** | Live Android 17 Power HAL ADPF CPU and GPU workload burst hints (`M6G`) accepted (`RESULT_OK`). |
| `:starter:connectedDebugAndroidTest` (retired post-`0d562eea6d`) | **12 / 12 PASS** | Cold/recreated Kotlin `BaseAdapter` shelf, 2× text layout, and state retention. |
| `:showcase:connectedDebugAndroidTest` | **6 / 6 PASS** | `G1–G5` screens, live Native / View / Foundation 3-engine switcher, and `G3` 1,000,000-row jump. |
| `A5AutomatedInputMatrixTest` | **6 / 6 PASS** | Keyboard/Tab/D-pad, mouse/rotary, adaptive breakpoints, IME insets, 2× font, RTL, and reduced motion. |
| `mobi.parchment.compose.lazy.*` | **31 / 31 PASS** | Native `LazyLayout` pattern, list, shelf, grid, masonry, justified, carousel, pager, parallax, sticky headers, scrubber, drag/drop, morph, and Stage 10 motion recipes. |

Total physical-device instrumented verification: **57 / 57 PASS**.

## 2. Sparse Mosaic Correctness and Multi-Mode Display Control (`PERF04D`)

Built from `0d562eea6d`:

- **Private trial APK:** `mosaic-trial-release.apk` passed `checks/mosaic-trial/check_apk.py`
  (`13,821` defined classes, bundled `assets/dexopt/baseline.prof` `11,866` bytes and
  `baseline.profm` `522` bytes).
- **External ARM64 clock sampler:** Built with NDK `28.2.13676358`, matching the
  exact reviewed digest `a072071cc58e346e063f3cec913b5723eda346ccd222a4c9e3b894c3284cd4b6`
  (`clock.c` SHA-256 `d86b2ae70df73304bec33372870af065700e0bbd452992948761cf976d08c014`),
  verified on-device before and after capture.
- **Hardware pixel correctness (`verifyPixels=true`, 420 dpi, 120 Hz):** All four
  renderers (`View`, `AndroidView`, `groups`, `items`) passed `MosaicPixels`
  PixelCopy verification across all four navigation stops.
- **Multi-mode display-switch control (`PERF04D`):** A dedicated Perfetto trace
  over a `60 → 120 → 60 Hz` transition verified live SurfaceFlinger mode switches
  (`VSR-onDisplayModeChanged 16666667 → 8333333 → 16666667`,
  `setDisplayModePtr 120.00 Hz / 60.00 Hz`, exact HAL VSYNC intervals
  `8333333 ns` / `16666667 ns`, and `PowerMode 2`). On Pixel 8's OLED panel,
  SurfaceFlinger's `VsyncReactor` disables `HW_VSYNC_ON` once its software PLL
  locks (~6 hardware VSYNC edges), so continuous mode verification tracks mode
  change counters, HAL VSYNC callbacks, and `PowerMode` with `write_into_file: true`.

## 3. Dual-Rate 60 Hz + 120 Hz Sparse Mosaic Pilot (`PERF04D`, `PERF04`, `PERF07`)

One balanced Latin square (`96` launches = `64` measured + `32` warm primers:
`48` slots at `60.00000 Hz`, single rate transition during a `2.838 s` gap between
slots `47` and `48`, `48` slots at `120.00001 Hz`, `Thermal Status: NONE`
before/mid/after, AC powered):

- **Strict offline recording verification:** Passed
  `scripts/check_mosaic_recording.py` with `--processes`, `--preflight-receipts`,
  and `--expected-sdk 37` (`96/96` intervals matched, `0` gap violations, all six
  preflight receipts matched, post-capture sampler SHA-256 matched).
- **Continuous Perfetto display history:** Single `380,260,999`-byte trace
  covering `315.90 s` (`8,644,158` ftrace events, `98` clock snapshots, `0` lost
  or flush errors, `7,067` `PowerMode` samples all `2`, `702` HAL VSYNC callbacks
  exact at `16666667 ns` / `8333333 ns`, **`0` display-history violations across
  all 96 slots**).

### Per-Stratum Medians (`4` balanced blocks = `16` measured launches per stratum)

| Stratum | Renderer | Navigation span median (ms) | Restore span median (ms) | Deadline misses / in-window frames | ART delta median (KiB) | Post-drain PSS median (MiB) |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| `60 Hz cold` | `View` | 66.28 | 49.59 | 0 / 12 | 48.0 | 81.0 |
| `60 Hz cold` | `AndroidView` | 66.38 | 49.72 | 0 / 16 | 32.0 | 96.8 |
| `60 Hz cold` | `items` | 66.31 | 49.64 | 0 / 12 | 64.0 | 86.9 |
| `60 Hz cold` | `groups` | 66.18 | 49.56 | **2 / 12** | **556.0** | 88.5 |
| `60 Hz warm` | `View` | 66.57 | 49.95 | 0 / 12 | 32.0 | 69.9 |
| `60 Hz warm` | `AndroidView` | 66.67 | 50.00 | 0 / 16 | 0.0 | 87.2 |
| `60 Hz warm` | `items` | 66.67 | 50.00 | 0 / 12 | 64.0 | 77.5 |
| `60 Hz warm` | `groups` | 66.67 | 50.00 | 0 / 12 | **492.0** | 80.0 |
| `120 Hz cold` | `View` | **33.26** | 24.95 | 0 / 12 | 0.0 | 69.1 |
| `120 Hz cold` | `AndroidView` | **33.28** | 24.94 | 0 / 16 | 16.0 | 86.4 |
| `120 Hz cold` | `items` | **33.25** | 24.94 | **0 / 12** | 64.0 | 76.7 |
| `120 Hz cold` | `groups` | **49.86** | 41.56 | **4 / 12** | **530.0** | 78.3 |
| `120 Hz warm` | `View` | **33.11** | 25.00 | 0 / 12 | 32.0 | 69.1 |
| `120 Hz warm` | `AndroidView` | **33.19** | 25.00 | 0 / 16 | 0.0 | 86.4 |
| `120 Hz warm` | `items` | **33.23** | 24.93 | **0 / 12** | 32.0 | 76.8 |
| `120 Hz warm` | `groups` | **41.54** | 33.19 | 0 / 12 | **510.0** | 79.1 |

### Paired Within-Block Contrasts (`scripts/mosaic_pairs.py`)

| Stratum | Contrast | Navigation delta median (ms) | Per-block deltas (ms) | Deadline-miss delta per block |
| --- | --- | ---: | --- | --- |
| `60 Hz cold` | `items − groups` | +0.14 | `[+0.53, -0.13, +0.05, +0.23]` | `[-1, 0, 0, -1]` |
| `60 Hz warm` | `items − groups` | 0.00 | `[0.00, +0.09, 0.00, 0.00]` | `[0, 0, 0, 0]` |
| `120 Hz cold` | **`items − groups`** | **-16.64 (-33.4%)** | **`[-16.66, -16.62, -16.55, -16.67]`** | **`[-1, -1, -1, -1]`** |
| `120 Hz cold` | `items − View` | -0.00 | `[-0.09, -0.01, -0.00, -0.00]` | `[0, 0, 0, 0]` |
| `120 Hz cold` | `AndroidView − View` | +0.00 | `[-0.01, +8.36, +0.02, -0.06]` | `[0, 0, 0, 0]` |
| `120 Hz warm` | **`items − groups`** | **-8.27 (-19.9%)** | **`[-8.32, -8.38, -8.16, -8.22]`** | `[0, 0, 0, 0]` |
| `120 Hz warm` | `items − View` | +0.12 | `[+0.03, +0.22, +0.38, -0.12]` | `[0, 0, 0, 0]` |
| `120 Hz warm` | `AndroidView − View` | +0.14 | `[+0.13, +0.14, +0.18, -0.10]` | `[0, 0, 0, 0]` |

At `120 Hz` (`8.33 ms` frame budget), sparse item-keyed native Compose (`items`)
matched direct `View` latency (`33.25 ms` vs `33.26 ms` cold, `0/12` misses) and
avoided the extra frame drops and `~8×` higher ART allocation cost observed when
grouping tiles (`groups`: `510–556 KiB` vs `32–64 KiB` ART).

## 4. Settled Navigation (`PERF05B2`) and Observer Cost (`PERF06`) Controls

- **Settled navigation (`PERF05B2`, 120 Hz, `KEYCODE_F12` after `50 ms` quiet
  barrier):** All `8 / 8` launches (`4` work + `4` telemetry) passed
  `scripts/check_mosaic_settled.py` with zero startup overlap:
  - `View`: `33.28 ms` (`0` misses)
  - `AndroidView`: `33.28 ms` (`0` misses)
  - `items`: `33.28 ms` (`0` misses)
  - `groups`: `58.25 ms` (`2` misses, `+24.97 ms`)
- **Observer cost (`PERF06`, 32 counterbalanced `telemetry=off` vs `telemetry=on`
  launches under continuous Perfetto at 120 Hz, `Thermal Status: NONE`):**
  Work counts (`MosaicTrial`) were bit-for-bit identical (`4/4` renderers).
  Independent Perfetto `Choreographer#doFrame` 3-step span medians `(ON − OFF)`
  were `View: -1.58 ms`, `AndroidView: +1.61 ms`, `items: +0.08 ms`, and
  `groups: +7.10 ms` (single-vsync boundary jitter on `groups`, which sits near
  the `8.33 ms` frame edge).

## 5. ART Baseline Profile Verification (`PROF01 / T1`)

Profile installation was verified explicitly via
`am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE` (`result=1`)
followed by `cmd package compile -m speed-profile -f`, confirming
`arm64: [status=speed-profile]` with an on-disk `.art` image (whereas resetting
compilation without re-installing the profile falls back to `[status=verify]`).

1. **`mosaic-trial-release.apk` (counterbalanced ABBA, `4+4` blocks, 120 Hz,
   `Thermal Status: NONE`):**
   - `items` Frame 1 (first layout/navigation frame): `verify` **`34.83 ms`**
     `[33.05, 36.61, 25.30, 36.96]` → `speed-profile` **`24.28 ms`**
     `[24.90, 23.46, 23.77, 24.79]` (**`-10.55 ms` / `-30.3%`**, 4/4 non-overlapping blocks).
   - `View` Frame 0: `41.66 ms` → `38.96 ms` (`-6.5%`); `TotalTime`: `132.5 ms` → `130.0 ms` (`-1.9%`).
   - Measured memory trade-off: mapped AOT `.odex`/`.art` increased median PSS
     from `71.3` → `79.3 MiB` (`View`) and `77.4` → `89.6 MiB` (`items`).
2. **`:showcase` release APK (`assets/dexopt/baseline.prof` `12,025` bytes
   merging `library`, `parchment-compose`, and `parchment-compose-native` rules;
   counterbalanced ABBAABBA, `8` verify vs `8` speed-profile cold launches after
   1 discarded launch per slot, `Thermal Status: NONE`):**
   - `verify` `TotalTime` median: **`212.0 ms`** `[214, 206, 214, 213, 223, 204, 211, 210]`
   - `speed-profile` `TotalTime` median: **`165.5 ms`** `[207, 160, 173, 160, 178, 166, 165, 159]`
   - **Cold launch delta:** **`-46.5 ms` (`-21.9%`)**.

## 6. Post-Stage-14 (`0d562eea6d`) `:benchmark` Release & Phase 14 A/B Verification

To confirm zero regressions after completing Stages 01–14, the release benchmark
and Phase 14 A/B suites were re-executed on Pixel 8 at `120 Hz` (`real-motion`,
`Thermal Status: NONE`):

- **Expanded release suite (`benchmark/scripts/suite.py`, `200 / 200` trials,
  `0` errors, `0` warnings, `0` dropped FrameMetrics reports, `100%` G/F/A/S
  parity, `0` median overruns for `candidate` across all 10 cold and warm
  workloads):**
  - `variable-height-jump` (warm): `candidate` P50 `5.08 ms` / P95 `6.26 ms`
    (`0` overruns, `39` binds, `105.5 MiB` PSS) vs `RecyclerView 1.4.0` P50
    `25.63 ms` / P95 `46.69 ms` (`5` overruns, `5,868` binds, `121.2 MiB` PSS).
  - `sticky-headers-mutation` (cold): `candidate` P95 `6.14 ms` / P99 `8.70 ms`
    (`12` measures) vs `RecyclerView 1.4.0` P95 `8.46 ms` / P99 `13.90 ms`
    (`37` measures).
  - `scene-handoff` (cold): `candidate` P99 `7.03 ms` (`0` overruns) vs
    `RecyclerView 1.4.0` P99 `18.18 ms`.
  - `parallax-continuous` (cold): `candidate` P95 `5.65 ms` / P99 `8.19 ms` vs
    `RecyclerView 1.4.0` P95 `7.18 ms` / P99 `14.66 ms`.
- **Phase 14 opt-in A/B spot verification (`benchmark/scripts/phase14_ab.py`,
  `3` ABBA blocks per scenario = `36 / 36` valid measured trials, `Thermal Status: NONE`):**
  - `hwc-parallax-plane`: `6/6` live SurfaceFlinger `DEVICE` hardware overlay;
    GPU P50 `1.628 → 1.332 ms` (`-18.2%`), GPU P95 `2.513 → 1.774 ms` (`-30.1%`),
    Command Issue P50 `1.750 → 0.578 ms` (`-67.0%`), Frame Total P50
    `5.210 → 3.644 ms` (`-29.3%`), P95 `8.351 → 5.367 ms` (`-33.1%`).
  - `agsl-carousel-mask`: `6/6` AGSL active, `0` overruns; GPU P50
    `1.319 → 1.026 ms` (`-21.9%`), Draw P50 `0.119 → 0.099 ms` (`-22.3%`).
  - `adpf-workload-hints`: `48/48` live Android 17 Power HAL hints accepted
    (`RESULT_OK` `6/6`, `0` rate-limited); Cold-Burst First-6 P95
    `14.677 → 13.377 ms` (`-9.9%`, paired `-1.450 ms [-1.674..-0.860]`).

## 7. Android 17 (API 37) Offline Checker Adjustments

Executing the strict recording pipeline on physical Android 17 revealed three
platform format differences compared to the API 35 emulator, resolved in
`scripts/` with unit tests while preserving strict API 35 defaults:

1. `scripts/mosaic_process.py`: `dumpsys activity processes` on API 37 emits
   trailing whitespace after `pid=<pid>` and appends `lruSeq=<n>` after
   `startSeq=<seq>`.
2. `scripts/check_mosaic_activities.py`: unrelated background system/user apps
   on a physical device can emit `bound-service` `am_proc_start` records
   alongside `content provider` during multi-minute captures; the checker now
   permits unrelated `bound-service` starts while still rejecting any trial
   package, UID, or PID interference.
3. `scripts/check_mosaic_recording.py`: added `--expected-sdk` (default `"35"`)
   so `--preflight-receipts` validates API 37 physical handsets without relaxing
   exact SDK identity matching.
