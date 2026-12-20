# Parchment Release Benchmark Suite Summary

## Capture Environments & Hardware Status

| Environment Slot | Status | Samples | Details |
| --- | --- | ---: | --- |
| host-jvm (Robolectric) | **CAPTURED** | 540 | Robolectric API 36 (robolectric); deterministic work counts & host wall timings only (no Android FrameMetrics/PSS) |
| emulator (CI deterministic, animationScale=0.0) | **PENDING** | 0 | Deterministic CI emulator suite (animationScale=0.0) not captured in this input |
| emulator (real-motion, animationScale=1.0) | **PENDING** | 0 | Real-motion emulator suite (animationScale=1.0) not captured in this input |
| physical-hardware (60 Hz) | **CAPTURED** | 400 | Pixel 8 (API 37; 60.0 Hz; animationScale=1.0; thermal=NONE) |
| physical-hardware (120 Hz) | **CAPTURED** | 540 | Pixel 8 (API 37; 120.0 Hz; animationScale=1.0; thermal=NONE) |

## Validation & Methodology Checks

- Records validated: **1480**
- Schema, hardware honesty, counterbalanced order & parity valid: **PASS**

## Environment: host-jvm (Robolectric)

- Device models: `robolectric`
- Android SDK: `36`
- Refresh rate (Hz): `N/A (host-jvm)`
- Animation scale: `N/A (host-jvm)`
- Thermal status: `N/A (host-jvm)`
- Android FrameMetrics / Process PSS: N/A (host-jvm) — deterministic work counts and JVM wall timings only

### Cold Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | `candidate` | 5 | 10 | 10 | 11 | 8 | 10 | 0.95 [IQR 0.28] | 20.20 [IQR 2.65] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 0.69 [IQR 0.27] | 16.07 [IQR 3.96] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 11 | 11 | 11 | 36 | 10 | 0.87 [IQR 0.18] | 20.60 [IQR 2.36] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 0.76 [IQR 0.28] | 17.33 [IQR 6.85] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 22 | 11 | 22 | 52 | 11 | 20.99 [IQR 5.31] | 21.02 [IQR 5.31] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 20.65 [IQR 4.72] | 20.70 [IQR 4.73] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 23 | 12 | 22 | 69 | 11 | 13.31 [IQR 3.29] | 13.37 [IQR 3.28] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 22.25 [IQR 3.69] | 22.31 [IQR 3.68] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 8 | 8 | 8 | 19 | 8 | 0.38 [IQR 0.12] | 2.67 [IQR 0.30] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.33 [IQR 0.03] | 2.42 [IQR 0.27] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 9 | 9 | 8 | 19 | 8 | 0.46 [IQR 0.11] | 2.78 [IQR 0.43] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.40 [IQR 0.04] | 2.52 [IQR 0.29] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3 | 3 | 3 | 25 | 3 | 0.40 [IQR 0.04] | 8.58 [IQR 1.11] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.39 [IQR 0.17] | 7.20 [IQR 1.56] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4 | 4 | 3 | 48 | 3 | 0.36 [IQR 0.02] | 7.11 [IQR 0.21] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.34 [IQR 0.07] | 7.78 [IQR 0.85] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 34 | 21 | 23 | 25 | 18 | 0.75 [IQR 0.15] | 15.68 [IQR 0.62] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 0.85 [IQR 0.28] | 9.31 [IQR 2.24] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 24 | 20 | 23 | 99 | 19 | 0.79 [IQR 0.16] | 11.44 [IQR 3.30] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 0.60 [IQR 0.26] | 8.36 [IQR 1.84] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 27 | 13 | 18 | 25 | 13 | 0.52 [IQR 0.09] | 11.29 [IQR 1.32] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.42 [IQR 0.05] | 6.52 [IQR 0.51] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 23 | 15 | 18 | 75 | 14 | 0.66 [IQR 0.10] | 9.44 [IQR 2.49] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.48 [IQR 0.06] | 6.89 [IQR 1.30] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 24 | 44 | 52 | 7 | 12 | 2.10 [IQR 0.21] | 4.81 [IQR 1.04] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.42 [IQR 0.06] | 3.85 [IQR 0.24] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 26 | 46 | 52 | 8 | 12 | 2.31 [IQR 0.41] | 5.63 [IQR 0.84] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.50 [IQR 0.19] | 3.64 [IQR 0.66] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 35 | 12 | 43 | 31 | 12 | 1.50 [IQR 0.07] | 11.69 [IQR 2.00] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 0.77 [IQR 0.05] | 6.76 [IQR 0.37] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 35 | 12 | 50 | 46 | 12 | 1.10 [IQR 0.21] | 10.16 [IQR 0.66] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 1.02 [IQR 0.19] | 8.27 [IQR 0.80] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 105 | 78 | 90 | 29 | 84 | 1.37 [IQR 0.30] | 16.39 [IQR 1.94] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 1.34 [IQR 0.52] | 12.38 [IQR 2.35] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 122 | 83 | 101 | 37 | 81 | 1.29 [IQR 0.13] | 13.54 [IQR 0.99] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 1.23 [IQR 0.20] | 12.61 [IQR 1.64] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 48 | 45 | 42 | 8 | 16 | 0.78 [IQR 0.16] | 2.15 [IQR 0.25] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 6.54 [IQR 13.30] | 28.20 [IQR 59.36] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 1030 | 1022 | 50 | 8 | 16 | 1.61 [IQR 0.26] | 3.39 [IQR 0.58] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 6.53 [IQR 11.52] | 31.59 [IQR 41.39] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | `candidate` | 5 | 1 | 1 | 3 | 7 | 1 | 0.47 [IQR 0.12] | 12.83 [IQR 3.04] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.53 [IQR 0.16] | 11.67 [IQR 2.77] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 1 | 0.47 [IQR 0.14] | 12.80 [IQR 4.33] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.70 [IQR 0.50] | 14.42 [IQR 4.48] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 13 | 2 | 14 | 51 | 2 | 12.86 [IQR 1.13] | 12.89 [IQR 0.98] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 16.80 [IQR 0.82] | 16.83 [IQR 0.79] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 13 | 2 | 14 | 68 | 2 | 10.09 [IQR 0.80] | 10.38 [IQR 0.85] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 18.42 [IQR 0.61] | 18.46 [IQR 0.62] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 0 | 0 | 0 | 16 | 0 | 0.31 [IQR 0.04] | 2.19 [IQR 0.20] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.21 [IQR 0.02] | 1.77 [IQR 0.12] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 0 | 0 | 0 | 16 | 0 | 0.34 [IQR 0.02] | 2.07 [IQR 0.12] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.27 [IQR 0.01] | 1.71 [IQR 0.11] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 1 | 1 | 1 | 24 | 1 | 0.29 [IQR 0.07] | 7.35 [IQR 0.68] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.25 [IQR 0.08] | 5.90 [IQR 0.45] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 1 | 1 | 1 | 47 | 1 | 0.24 [IQR 0.02] | 5.66 [IQR 0.34] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.25 [IQR 0.01] | 5.37 [IQR 0.27] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 19 | 5 | 9 | 23 | 1 | 0.46 [IQR 0.07] | 11.07 [IQR 1.98] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 0.51 [IQR 0.14] | 6.06 [IQR 1.12] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 8 | 4 | 9 | 97 | 4 | 0.62 [IQR 0.10] | 7.88 [IQR 1.38] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 0.57 [IQR 0.12] | 6.22 [IQR 0.51] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 17 | 1 | 7 | 23 | 1 | 0.25 [IQR 0.01] | 6.69 [IQR 0.50] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.29 [IQR 0.06] | 4.54 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 11 | 3 | 8 | 73 | 3 | 0.19 [IQR 0.02] | 4.68 [IQR 1.01] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.34 [IQR 0.07] | 5.01 [IQR 1.18] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 6 | 36 | 36 | 5 | 2 | 1.20 [IQR 0.06] | 3.04 [IQR 0.22] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.07 [IQR 0.37] | 2.73 [IQR 0.40] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 6 | 36 | 36 | 6 | 2 | 1.63 [IQR 0.26] | 4.58 [IQR 0.31] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.07 [IQR 0.52] | 2.53 [IQR 0.41] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 27 | 3 | 36 | 29 | 2 | 0.72 [IQR 0.18] | 7.76 [IQR 0.64] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.44 [IQR 0.13] | 5.01 [IQR 0.19] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 27 | 3 | 43 | 38 | 3 | 0.90 [IQR 0.38] | 6.95 [IQR 2.20] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.51 [IQR 0.10] | 5.56 [IQR 1.00] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 83 | 55 | 72 | 25 | 55 | 1.11 [IQR 0.32] | 11.85 [IQR 2.64] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 0.75 [IQR 0.20] | 7.33 [IQR 2.03] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 105 | 52 | 95 | 37 | 50 | 0.85 [IQR 0.03] | 8.87 [IQR 1.53] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 0.74 [IQR 0.04] | 7.35 [IQR 0.89] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 42 | 39 | 36 | 7 | 9 | 0.31 [IQR 0.07] | 1.33 [IQR 0.12] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 2.36 [IQR 0.13] | 13.43 [IQR 0.36] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 1023 | 1015 | 44 | 7 | 9 | 1.35 [IQR 0.66] | 2.17 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 2.41 [IQR 0.02] | 13.86 [IQR 0.06] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | Binds | Measures | Layouts | Inval | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.36 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.44 [IQR 0.16] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 2.87 [IQR 0.66] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.04 [IQR 0.47] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 1 | 1 | 3 | 7 | 2.83 [IQR 0.21] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.41 [IQR 1.01] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 2.86 [IQR 0.03] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.52 [IQR 0.28] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 2.58 [IQR 0.26] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.12 [IQR 0.03] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 2.58 [IQR 0.42] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.33 [IQR 0.17] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.00 [IQR 0.39] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.83 [IQR 0.16] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 2.87 [IQR 0.47] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.78 [IQR 0.16] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 1 | 24 | 3.27 [IQR 0.06] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 2.09 [IQR 0.07] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 1 | 47 | 2.80 [IQR 0.30] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 2 | 2 | 97 | 2.30 [IQR 0.10] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 27 | 3 | 36 | 29 | 7.39 [IQR 0.64] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 5.14 [IQR 0.71] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 27 | 3 | 43 | 38 | 6.61 [IQR 0.30] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 36 | 21 | 4.57 [IQR 0.60] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 21 | 18 | 15 | 7 | 0.91 [IQR 0.17] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 2478 | 2484 | 2484 | 7 | 38.70 [IQR 44.14] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 433 | 433 | 19 | 7 | 4.46 [IQR 2.58] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 2478 | 2484 | 2484 | 7 | 37.70 [IQR 36.66] | N/A (host-jvm) | G/F/A/S |

## Environment: physical-hardware (60 Hz)

- Device models: `Pixel 8`
- Android SDK: `37`
- Refresh rate (Hz): `60.0`
- Animation scale: `1.0`
- Thermal status: `NONE`
- Android FrameMetrics / Process PSS: Captured via FrameMetrics and Debug.getPss()

### Cold Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 6.56 [IQR 3.25] | 13.32 [IQR 0.49] | 15.99 [IQR 4.51] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 11 | 103182.0 [IQR 1336.0, 98988..103823] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.89 [IQR 0.55] | 11.34 [IQR 2.01] | 17.45 [IQR 11.08] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 102945.0 [IQR 747.0, 101757..103157] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 5.27 [IQR 0.95] | 13.42 [IQR 4.14] | 14.04 [IQR 10.87] | 0.0 [IQR 0.0, 0..1] | 0 | 11 | 11 | 11 | 96541.0 [IQR 116.0, 96455..96672] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.95 [IQR 0.45] | 11.21 [IQR 0.43] | 14.80 [IQR 1.43] | 0.0 [IQR 0.0, 0..2] | 0 | 10 | 10 | 10 | 96454.0 [IQR 238.0, 96254..96532] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 7.17 [IQR 2.19] | 15.13 [IQR 2.25] | 17.06 [IQR 1.89] | 0.0 [IQR 1.0, 0..1] | 0 | 22.0 [IQR 0.0, 18..22] | 18.0 [IQR 1.0, 16..19] | 23 | 101722.0 [IQR 676.0, 101418..102629] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 7.87 [IQR 1.99] | 12.05 [IQR 2.32] | 13.93 [IQR 1.28] | 0.0 [IQR 0.0, 0..1] | 0 | 16.0 [IQR 0.0, 15..16] | 15 | 15 | 100206.0 [IQR 191.0, 99942..100483] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 6.59 [IQR 3.19] | 12.82 [IQR 1.24] | 13.46 [IQR 1.30] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 14.0 [IQR 0.0, 14..15] | 15 | 96375.0 [IQR 1837.0, 94557..96560] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 8.30 [IQR 3.03] | 12.93 [IQR 1.83] | 13.01 [IQR 1.54] | 0 | 0 | 16 | 15 | 15 | 94440.0 [IQR 280.0, 94161..94684] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.86 [IQR 0.20] | 9.32 [IQR 1.29] | 9.32 [IQR 1.29] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 104691.0 [IQR 130.0, 104652..104853] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.71 [IQR 0.65] | 15.11 [IQR 4.17] | 16.55 [IQR 4.55] | 0.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 103857.0 [IQR 250.0, 103653..104055] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 4.53 [IQR 0.17] | 8.19 [IQR 0.81] | 15.82 [IQR 7.87] | 0.0 [IQR 0.0, 0..1] | 0 | 9 | 9 | 8 | 97748.0 [IQR 19.0, 97649..97751] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.08 [IQR 1.27] | 11.40 [IQR 4.08] | 29.10 [IQR 18.19] | 1.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 97480.0 [IQR 218.0, 97441..97786] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.52 [IQR 0.09] | 12.69 [IQR 1.02] | 15.74 [IQR 1.36] | 0.0 [IQR 0.0, 0..1] | 0 | 3 | 3 | 3 | 101294.0 [IQR 88.0, 99995..101598] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.53 [IQR 0.44] | 7.97 [IQR 0.19] | 15.02 [IQR 4.97] | 0.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 102348.0 [IQR 260.0, 102063..102566] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.82 [IQR 0.01] | 11.37 [IQR 2.27] | 12.52 [IQR 0.58] | 0.0 [IQR 0.0, 0..1] | 0 | 4 | 5 | 3 | 94086.0 [IQR 76.0, 93856..94123] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.92 [IQR 0.14] | 9.10 [IQR 1.38] | 17.33 [IQR 1.93] | 1.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 96115.0 [IQR 160.0, 95987..96262] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.91 [IQR 0.02] | 8.37 [IQR 0.72] | 12.28 [IQR 2.17] | 0.0 [IQR 0.0, 0..1] | 0 | 34 | 21 | 31 | 98158.0 [IQR 2665.0, 95813..98713] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 6.38 [IQR 1.25] | 13.43 [IQR 1.01] | 18.11 [IQR 16.57] | 1.0 [IQR 1.0, 0..1] | 0 | 24 | 27 | 31 | 97497.0 [IQR 2444.0, 95010..97530] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 7.87 [IQR 1.37] | 12.34 [IQR 1.04] | 15.70 [IQR 2.34] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 20 | 23 | 97035.0 [IQR 9.0, 96983..97065] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 7.42 [IQR 2.20] | 13.29 [IQR 0.14] | 17.86 [IQR 17.72] | 0.0 [IQR 1.0, 0..1] | 0 | 24 | 27 | 31 | 96956.0 [IQR 92.0, 96524..97131] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 5.07 [IQR 0.11] | 7.81 [IQR 0.85] | 12.26 [IQR 5.34] | 0.0 [IQR 1.0, 0..1] | 0 | 27 | 15 | 26 | 95630.0 [IQR 17.0, 94023..95739] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 5.10 [IQR 0.22] | 8.62 [IQR 1.98] | 18.29 [IQR 7.32] | 0.0 [IQR 0.0, 0..1] | 0 | 22 | 26 | 26 | 94499.0 [IQR 181.0, 94126..94707] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 4.97 [IQR 3.27] | 8.90 [IQR 2.57] | 12.86 [IQR 2.27] | 0 | 0 | 23 | 17 | 18 | 97073.0 [IQR 245.0, 96501..97254] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 6.84 [IQR 0.23] | 12.27 [IQR 1.23] | 16.12 [IQR 7.00] | 0.0 [IQR 1.0, 0..2] | 0 | 22 | 26 | 26 | 96789.0 [IQR 19.0, 96538..96825] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.20 [IQR 1.39] | 8.78 [IQR 1.93] | 8.78 [IQR 1.93] | 0 | 0 | 24 | 44 | 52 | 93445.0 [IQR 145.0, 93388..93552] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.73 [IQR 0.90] | 12.25 [IQR 22.52] | 12.25 [IQR 22.52] | 0.0 [IQR 1.0, 0..1] | 0 | 20 | 56 | 56 | 93318.0 [IQR 201.0, 93089..93402] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.43 [IQR 1.08] | 6.72 [IQR 0.92] | 6.72 [IQR 0.92] | 0.0 [IQR 0.0, 0..1] | 0 | 26 | 46 | 52 | 94613.0 [IQR 108.0, 94192..94677] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.49 [IQR 0.09] | 7.06 [IQR 2.50] | 7.06 [IQR 2.50] | 0.0 [IQR 0.0, 0..1] | 0 | 20 | 56 | 56 | 95233.0 [IQR 60.0, 95122..95337] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.76 [IQR 0.56] | 7.72 [IQR 1.11] | 11.38 [IQR 2.30] | 0.0 [IQR 0.0, 0..1] | 0 | 35 | 12 | 50 | 93677.0 [IQR 64.0, 92607..93940] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 6.43 [IQR 1.41] | 12.77 [IQR 3.15] | 13.55 [IQR 18.52] | 0.0 [IQR 1.0, 0..1] | 0 | 32 | 37 | 45 | 94823.0 [IQR 38.0, 94626..94866] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 5.26 [IQR 1.14] | 10.73 [IQR 1.06] | 11.79 [IQR 0.68] | 0 | 0 | 38 | 14 | 50 | 94906.0 [IQR 28.0, 94563..94931] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.17 [IQR 3.07] | 11.52 [IQR 0.75] | 12.25 [IQR 5.64] | 0 | 0 | 32 | 37 | 45 | 96643.0 [IQR 100.0, 96570..96803] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 6.85 [IQR 0.78] | 14.45 [IQR 1.49] | 17.81 [IQR 0.13] | 1.0 [IQR 0.0, 0..1] | 0 | 105 | 79 | 90 | 98997.0 [IQR 108.0, 97956..99163] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 6.70 [IQR 0.38] | 16.65 [IQR 6.31] | 16.87 [IQR 0.56] | 0.0 [IQR 1.0, 0..1] | 0 | 83 | 72 | 72 | 98423.0 [IQR 208.0, 98295..98528] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 5.89 [IQR 0.49] | 11.27 [IQR 0.81] | 16.73 [IQR 2.09] | 1.0 [IQR 1.0, 0..1] | 0 | 121 | 88 | 95 | 99429.0 [IQR 164.0, 99217..99476] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 6.75 [IQR 0.59] | 13.44 [IQR 2.32] | 15.98 [IQR 1.60] | 0 | 0 | 83 | 72 | 72 | 99656.0 [IQR 127.0, 99415..99787] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 5.34 [IQR 0.88] | 29.14 [IQR 10.08] | 29.14 [IQR 10.08] | 1.0 [IQR 0.0, 0..1] | 0 | 47 | 46 | 44 | 94393.0 [IQR 84.0, 94309..94497] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 26.46 [IQR 0.42] | 36.00 [IQR 25.33] | 36.00 [IQR 25.33] | 4.0 [IQR 2.0, 3..6] | 0 | 5876 | 5883 | 5883 | 100387.0 [IQR 27.0, 100338..100539] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.23 [IQR 0.88] | 27.65 [IQR 1.94] | 27.65 [IQR 1.94] | 0.0 [IQR 0.0, 0..1] | 0 | 1031 | 1023 | 50 | 96345.0 [IQR 213.0, 96053..96589] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 26.88 [IQR 0.79] | 51.21 [IQR 9.02] | 51.21 [IQR 9.02] | 4.0 [IQR 1.0, 4..5] | 0 | 5876 | 5883 | 5883 | 101713.0 [IQR 203.0, 101570..101818] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 4.48 [IQR 0.21] | 8.44 [IQR 1.79] | 12.40 [IQR 0.13] | 0 | 0 | 1 | 1 | 3 | 106145.0 [IQR 674.0, 104926..107006] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.65 [IQR 0.46] | 6.81 [IQR 0.57] | 8.32 [IQR 1.18] | 0 | 0 | 2 | 2 | 2 | 105672.0 [IQR 2412.0, 103109..107846] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 4.68 [IQR 0.20] | 9.20 [IQR 0.31] | 13.64 [IQR 1.26] | 0 | 0 | 1 | 1 | 3 | 102769.0 [IQR 1281.0, 99384..104291] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.88 [IQR 0.03] | 7.08 [IQR 1.04] | 8.82 [IQR 0.36] | 0 | 0 | 2 | 2 | 2 | 102771.0 [IQR 2239.0, 100447..104975] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.66 [IQR 0.36] | 8.06 [IQR 1.88] | 10.22 [IQR 1.87] | 0 | 0 | 13 | 10 | 7 | 110207.0 [IQR 4205.0, 105746..113651] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.20 [IQR 0.31] | 6.54 [IQR 1.03] | 7.70 [IQR 0.73] | 0 | 0 | 8 | 7 | 7 | 111077.0 [IQR 4385.0, 106802..112047] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 4.86 [IQR 0.43] | 7.81 [IQR 0.93] | 12.96 [IQR 2.66] | 0 | 0 | 6 | 4 | 7 | 103510.0 [IQR 3493.0, 99738..106831] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.18 [IQR 0.19] | 6.27 [IQR 1.22] | 7.30 [IQR 3.56] | 0 | 0 | 8 | 7 | 7 | 104276.0 [IQR 4604.0, 98269..105396] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.57 [IQR 0.14] | 9.60 [IQR 1.71] | 9.60 [IQR 1.71] | 0 | 0 | 0 | 0 | 0 | 113010.0 [IQR 3338.0, 107100..116023] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.45 [IQR 0.20] | 6.79 [IQR 1.90] | 7.99 [IQR 0.92] | 0 | 0 | 0 | 0 | 0 | 113814.0 [IQR 5818.0, 108000..116832] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 4.27 [IQR 0.30] | 7.59 [IQR 1.64] | 7.59 [IQR 1.64] | 0 | 0 | 0 | 0 | 0 | 103513.0 [IQR 3153.0, 100147..106500] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.57 [IQR 0.36] | 6.86 [IQR 1.78] | 7.95 [IQR 0.91] | 0 | 0 | 0 | 0 | 0 | 104285.0 [IQR 3108.0, 101111..107232] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.72 [IQR 0.32] | 10.60 [IQR 0.47] | 11.88 [IQR 0.32] | 0 | 0 | 1 | 1 | 1 | 109718.0 [IQR 2763.0, 106066..112414] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.80 [IQR 0.35] | 7.04 [IQR 0.59] | 10.38 [IQR 3.18] | 0 | 0 | 1 | 2 | 2 | 111358.0 [IQR 1963.0, 107039..113134] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.36 [IQR 0.36] | 9.34 [IQR 2.27] | 12.07 [IQR 0.59] | 0 | 0 | 1 | 2 | 1 | 104209.0 [IQR 3237.0, 99191..105222] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.59 [IQR 0.28] | 7.41 [IQR 0.49] | 10.88 [IQR 1.44] | 0 | 0 | 1 | 2 | 2 | 104010.0 [IQR 2084.0, 102265..105896] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 5.10 [IQR 0.66] | 6.82 [IQR 0.79] | 9.18 [IQR 0.95] | 0 | 0 | 19 | 5 | 9 | 104220.0 [IQR 2192.0, 99358..106148] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.97 [IQR 0.44] | 8.31 [IQR 0.71] | 9.52 [IQR 1.22] | 0 | 0 | 9 | 12 | 12 | 105424.0 [IQR 4884.0, 100638..107188] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.85 [IQR 0.49] | 7.71 [IQR 0.85] | 8.98 [IQR 1.12] | 0 | 0 | 8 | 4 | 9 | 105017.0 [IQR 2037.0, 100190..106970] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.69 [IQR 0.19] | 7.84 [IQR 0.93] | 9.61 [IQR 1.51] | 0 | 0 | 9 | 12 | 12 | 106145.0 [IQR 4699.0, 101489..110514] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.52 [IQR 0.28] | 7.44 [IQR 0.63] | 9.05 [IQR 0.94] | 0 | 0 | 17.0 [IQR 0.0, 17..18] | 3 | 7 | 103252.0 [IQR 1440.0, 98883..104636] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.90 [IQR 0.52] | 8.87 [IQR 1.45] | 10.23 [IQR 1.33] | 0 | 0 | 11 | 16 | 16 | 103224.0 [IQR 3203.0, 100071..105584] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 4.89 [IQR 0.16] | 7.38 [IQR 0.64] | 9.41 [IQR 0.67] | 0 | 0 | 11 | 5 | 8 | 107270.0 [IQR 2839.0, 99959..109595] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.77 [IQR 0.49] | 8.21 [IQR 0.83] | 9.05 [IQR 2.89] | 0 | 0 | 11 | 16 | 16 | 106803.0 [IQR 5462.0, 101015..110703] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 5.08 [IQR 0.54] | 6.88 [IQR 1.15] | 6.88 [IQR 1.15] | 0 | 0 | 6 | 36 | 36 | 102274.0 [IQR 6135.0, 96633..108417] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 5.45 [IQR 0.88] | 8.15 [IQR 1.81] | 8.15 [IQR 1.81] | 0 | 0 | 4 | 40 | 40 | 103558.0 [IQR 3890.0, 99624..109605] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 6.27 [IQR 0.66] | 7.76 [IQR 2.63] | 7.76 [IQR 2.63] | 0 | 0 | 6 | 36 | 36 | 106215.0 [IQR 5857.0, 97664..109480] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.06 [IQR 0.55] | 7.97 [IQR 1.93] | 7.97 [IQR 1.93] | 0 | 0 | 4 | 40 | 40 | 107159.0 [IQR 6201.0, 100648..110376] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.80 [IQR 0.17] | 8.09 [IQR 0.61] | 9.35 [IQR 2.52] | 0 | 0 | 27 | 3 | 36 | 102216.0 [IQR 3717.0, 98664..105965] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.68 [IQR 0.12] | 7.16 [IQR 0.68] | 8.55 [IQR 2.32] | 0 | 0 | 24 | 27 | 36 | 103242.0 [IQR 3730.0, 99596..106707] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 4.90 [IQR 0.27] | 7.13 [IQR 0.62] | 9.66 [IQR 0.89] | 0 | 0 | 31 | 3 | 43 | 105818.0 [IQR 3733.0, 99606..109555] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.68 [IQR 0.42] | 7.28 [IQR 0.53] | 8.60 [IQR 0.82] | 0 | 0 | 24 | 27 | 36 | 106827.0 [IQR 3601.0, 102962..110395] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 6.63 [IQR 0.50] | 11.44 [IQR 0.57] | 12.89 [IQR 0.43] | 0 | 0 | 83 | 56.0 [IQR 0.0, 51..56] | 72 | 116425.0 [IQR 12178.0, 103964..128641] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 5.43 [IQR 0.21] | 9.11 [IQR 1.33] | 11.16 [IQR 4.10] | 0.0 [IQR 0.0, 0..1] | 0 | 53 | 47 | 47 | 117993.0 [IQR 9525.0, 106920..121869] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 5.91 [IQR 0.63] | 9.96 [IQR 0.22] | 11.11 [IQR 0.96] | 0 | 0 | 104 | 57 | 89 | 116774.0 [IQR 12537.0, 104270..129235] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.31 [IQR 0.21] | 8.53 [IQR 0.28] | 10.28 [IQR 4.47] | 0 | 0 | 53 | 47 | 47 | 119479.0 [IQR 12425.0, 106950..131895] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 5.84 [IQR 1.78] | 10.11 [IQR 2.06] | 10.11 [IQR 2.06] | 0 | 0 | 42 | 40 | 37 | 109192.0 [IQR 18297.0, 104408..127575] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 27.94 [IQR 0.69] | 41.76 [IQR 6.46] | 41.76 [IQR 6.46] | 5.0 [IQR 1.0, 4..5] | 0 | 5868 | 5877 | 5877 | 125489.0 [IQR 8926.0, 114210..135887] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.18 [IQR 1.12] | 27.98 [IQR 8.72] | 27.98 [IQR 8.72] | 1 | 0 | 1023 | 1017 | 44 | 110854.0 [IQR 23217.0, 105815..134315] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 28.50 [IQR 2.72] | 40.69 [IQR 3.74] | 40.69 [IQR 3.74] | 5.0 [IQR 1.0, 4..5] | 0 | 5868 | 5877 | 5877 | 127692.0 [IQR 8656.0, 117649..143627] | G/F/A/S |

## Environment: physical-hardware (120 Hz)

- Device models: `Pixel 8`
- Android SDK: `37`
- Refresh rate (Hz): `120.0`
- Animation scale: `1.0`
- Thermal status: `NONE`
- Android FrameMetrics / Process PSS: Captured via FrameMetrics and Debug.getPss()

### Cold Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 3.66 [IQR 0.02] | 7.80 [IQR 1.66] | 15.24 [IQR 2.42] | 0 | 0 | 10 | 10 | 11 | 97157.0 [IQR 53.0, 97091..97191] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 3.54 [IQR 0.04] | 6.25 [IQR 2.20] | 13.83 [IQR 1.43] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 96292.0 [IQR 113.0, 95159..96356] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 3.59 [IQR 0.38] | 8.77 [IQR 1.48] | 12.95 [IQR 3.72] | 0 | 0 | 11 | 11 | 11 | 95331.0 [IQR 156.0, 95012..95427] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.53 [IQR 0.05] | 5.40 [IQR 2.43] | 15.13 [IQR 2.74] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 95308.0 [IQR 188.0, 93116..95521] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 3.75 [IQR 0.04] | 6.72 [IQR 1.07] | 15.28 [IQR 1.84] | 0 | 0 | 22 | 19 | 23 | 98076.0 [IQR 71.0, 98027..98891] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 3.69 [IQR 0.08] | 8.67 [IQR 4.84] | 13.91 [IQR 1.57] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 96271.0 [IQR 159.0, 96029..96391] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 3.65 [IQR 0.45] | 6.30 [IQR 5.05] | 17.57 [IQR 4.29] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 14 | 15 | 94575.0 [IQR 86.0, 94293..94667] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.48 [IQR 0.44] | 7.09 [IQR 6.23] | 14.42 [IQR 3.26] | 0 | 0 | 16 | 15 | 15 | 94465.0 [IQR 66.0, 94314..94626] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 3.47 [IQR 0.09] | 7.38 [IQR 0.71] | 7.38 [IQR 0.71] | 0 | 0 | 8 | 8 | 8 | 97988.0 [IQR 48.0, 97947..98223] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 3.25 [IQR 0.08] | 7.85 [IQR 4.68] | 15.80 [IQR 1.04] | 0 | 0 | 8 | 8 | 8 | 97231.0 [IQR 64.0, 97175..97367] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 3.27 [IQR 0.17] | 7.40 [IQR 0.54] | 7.40 [IQR 0.54] | 0 | 0 | 9 | 9 | 8 | 95854.0 [IQR 93.0, 95293..95963] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.36 [IQR 0.32] | 6.93 [IQR 6.34] | 19.94 [IQR 2.63] | 0 | 0 | 8 | 8 | 8 | 95835.0 [IQR 131.0, 95744..96296] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3.47 [IQR 0.34] | 9.10 [IQR 0.72] | 13.64 [IQR 3.37] | 0 | 0 | 3 | 3 | 3 | 94595.0 [IQR 121.0, 94434..94777] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.57 [IQR 0.04] | 5.30 [IQR 0.28] | 14.61 [IQR 2.81] | 0.0 [IQR 0.0, 0..2] | 0 | 3 | 3 | 3 | 95981.0 [IQR 128.0, 95872..96084] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 3.39 [IQR 0.11] | 5.37 [IQR 0.33] | 17.43 [IQR 2.31] | 0 | 0 | 4 | 5 | 3 | 94495.0 [IQR 106.0, 94387..94564] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.71 [IQR 0.04] | 5.39 [IQR 0.12] | 13.42 [IQR 2.54] | 1.0 [IQR 1.0, 0..2] | 0 | 3 | 3 | 3 | 94616.0 [IQR 208.0, 94348..94721] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 3.77 [IQR 0.07] | 6.26 [IQR 0.79] | 11.49 [IQR 14.70] | 0.0 [IQR 1.0, 0..1] | 0 | 33 | 21 | 31 | 97517.0 [IQR 133.0, 97461..97696] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 3.57 [IQR 0.08] | 7.69 [IQR 0.48] | 13.88 [IQR 2.82] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 27 | 31 | 96515.0 [IQR 42.0, 96131..96519] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 3.75 [IQR 0.41] | 6.49 [IQR 1.24] | 11.18 [IQR 1.44] | 0 | 0 | 24 | 20.0 [IQR 0.0, 20..21] | 23 | 95279.0 [IQR 132.0, 94671..95616] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.95 [IQR 0.17] | 7.84 [IQR 0.77] | 15.28 [IQR 1.41] | 0 | 0 | 24 | 27 | 31 | 94862.0 [IQR 280.0, 94773..95134] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 3.78 [IQR 0.30] | 5.83 [IQR 0.84] | 9.39 [IQR 12.46] | 0.0 [IQR 1.0, 0..1] | 0 | 27.0 [IQR 1.0, 27..28] | 15 | 26 | 97514.0 [IQR 199.0, 97278..97594] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 3.74 [IQR 0.19] | 6.57 [IQR 1.01] | 14.99 [IQR 1.83] | 0 | 0 | 22 | 26 | 26 | 96420.0 [IQR 164.0, 96296..96677] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 3.56 [IQR 0.23] | 6.93 [IQR 0.94] | 12.48 [IQR 3.66] | 0 | 0 | 23 | 17.0 [IQR 0.0, 17..18] | 18 | 94863.0 [IQR 636.0, 93931..95074] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.76 [IQR 0.06] | 6.65 [IQR 0.93] | 16.05 [IQR 2.34] | 0 | 0 | 22 | 26 | 26 | 94686.0 [IQR 284.0, 94653..95029] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 3.95 [IQR 0.23] | 17.79 [IQR 3.10] | 17.79 [IQR 3.10] | 0 | 0 | 24 | 44 | 52 | 95098.0 [IQR 140.0, 95031..95363] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.21 [IQR 0.43] | 12.86 [IQR 0.62] | 12.86 [IQR 0.62] | 0.0 [IQR 0.0, 0..1] | 0 | 20 | 56 | 56 | 94769.0 [IQR 19.0, 94758..94970] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.56 [IQR 0.07] | 19.78 [IQR 0.85] | 19.78 [IQR 0.85] | 0.0 [IQR 1.0, 0..1] | 0 | 26 | 46 | 52 | 92498.0 [IQR 91.0, 91850..92634] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.52 [IQR 0.37] | 13.02 [IQR 4.27] | 13.02 [IQR 4.27] | 0.0 [IQR 0.0, 0..1] | 0 | 20 | 56 | 56 | 93161.0 [IQR 113.0, 93083..93241] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 3.85 [IQR 0.06] | 5.94 [IQR 1.03] | 6.95 [IQR 3.72] | 0.0 [IQR 0.0, 0..1] | 0 | 35 | 12 | 50 | 95546.0 [IQR 242.0, 95150..95739] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 3.39 [IQR 0.55] | 9.09 [IQR 5.46] | 14.40 [IQR 2.56] | 0 | 0 | 32 | 37 | 45 | 96466.0 [IQR 144.0, 96350..96622] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 3.80 [IQR 0.33] | 7.61 [IQR 1.86] | 16.33 [IQR 1.71] | 0.0 [IQR 0.0, 0..1] | 0 | 38.0 [IQR 1.0, 37..38] | 14.0 [IQR 1.0, 13..14] | 50 | 92535.0 [IQR 408.0, 92276..92745] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.63 [IQR 0.32] | 8.33 [IQR 1.05] | 18.50 [IQR 6.26] | 0.0 [IQR 0.0, 0..1] | 0 | 32 | 37 | 45 | 94455.0 [IQR 276.0, 93580..94626] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 5.35 [IQR 0.99] | 10.01 [IQR 0.05] | 11.40 [IQR 0.11] | 0 | 0 | 105 | 79 | 90 | 99190.0 [IQR 284.0, 98686..99743] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.27 [IQR 0.32] | 9.73 [IQR 3.68] | 12.28 [IQR 3.68] | 0 | 0 | 83 | 72 | 72 | 98182.0 [IQR 131.0, 97629..98304] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 4.92 [IQR 0.66] | 7.37 [IQR 0.38] | 8.69 [IQR 0.69] | 0 | 0 | 121 | 88 | 95 | 95203.0 [IQR 324.0, 94622..95435] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.03 [IQR 0.10] | 8.88 [IQR 0.56] | 8.88 [IQR 0.56] | 0 | 0 | 83 | 72 | 72 | 95373.0 [IQR 109.0, 95241..95526] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.48 [IQR 0.19] | 5.35 [IQR 0.23] | 5.35 [IQR 0.23] | 0 | 0 | 47 | 46 | 44 | 93629.0 [IQR 85.0, 93176..93897] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 26.08 [IQR 0.41] | 44.38 [IQR 5.31] | 44.38 [IQR 5.31] | 4.0 [IQR 1.0, 4..5] | 0 | 5876 | 5883 | 5883 | 99530.0 [IQR 116.0, 99472..99768] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 3.79 [IQR 0.42] | 27.69 [IQR 0.59] | 27.69 [IQR 0.59] | 1.0 [IQR 0.0, 1..2] | 0 | 1031.0 [IQR 0.0, 1030..1031] | 1023.0 [IQR 0.0, 1023..1024] | 50 | 91171.0 [IQR 59.0, 89530..91472] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 26.78 [IQR 0.92] | 46.50 [IQR 1.77] | 46.50 [IQR 1.77] | 5.0 [IQR 0.0, 4..5] | 0 | 5876 | 5883 | 5883 | 96557.0 [IQR 196.0, 96373..96652] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 3.69 [IQR 0.52] | 5.90 [IQR 0.23] | 6.41 [IQR 1.63] | 0 | 0 | 1 | 1 | 3 | 104827.0 [IQR 3294.0, 101106..107996] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 3.57 [IQR 0.30] | 5.22 [IQR 0.65] | 8.51 [IQR 1.91] | 0 | 0 | 2 | 2 | 2 | 105827.0 [IQR 3443.0, 102358..106646] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 3.49 [IQR 0.64] | 5.56 [IQR 1.63] | 6.02 [IQR 0.47] | 0 | 0 | 1 | 1 | 3 | 100002.0 [IQR 3705.0, 96308..102908] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.54 [IQR 0.51] | 5.66 [IQR 0.13] | 6.88 [IQR 1.89] | 0 | 0 | 2 | 2 | 2 | 100622.0 [IQR 3337.0, 97253..101709] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 3.89 [IQR 0.29] | 6.09 [IQR 0.52] | 8.48 [IQR 2.04] | 0 | 0 | 13 | 9 | 7 | 108227.0 [IQR 3891.0, 102162..111946] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 3.84 [IQR 0.20] | 6.17 [IQR 1.36] | 6.33 [IQR 1.18] | 0 | 0 | 8 | 7 | 7 | 109330.0 [IQR 6275.0, 103329..112864] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 3.31 [IQR 0.18] | 5.41 [IQR 0.50] | 6.05 [IQR 1.31] | 0 | 0 | 6 | 4 | 7 | 101545.0 [IQR 3743.0, 97832..105235] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.27 [IQR 0.04] | 4.75 [IQR 0.31] | 5.36 [IQR 0.96] | 0 | 0 | 8 | 7 | 7 | 102419.0 [IQR 3743.0, 98596..103416] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 3.84 [IQR 0.28] | 7.01 [IQR 2.39] | 7.01 [IQR 2.39] | 0 | 0 | 0 | 0 | 0 | 105728.0 [IQR 3446.0, 102354..109168] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 3.59 [IQR 0.15] | 5.62 [IQR 0.63] | 5.97 [IQR 0.45] | 0 | 0 | 0 | 0 | 0 | 106551.0 [IQR 3502.0, 103496..109964] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 3.74 [IQR 0.17] | 6.30 [IQR 1.02] | 6.30 [IQR 1.02] | 0 | 0 | 0 | 0 | 0 | 103979.0 [IQR 3761.0, 98140..107858] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.69 [IQR 0.44] | 5.74 [IQR 1.85] | 7.23 [IQR 0.97] | 0 | 0 | 0 | 0 | 0 | 104805.0 [IQR 3446.0, 99022..108630] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3.46 [IQR 0.19] | 6.21 [IQR 0.16] | 7.18 [IQR 0.46] | 0 | 0 | 1 | 1 | 1 | 102245.0 [IQR 981.0, 99374..102978] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.67 [IQR 0.13] | 5.23 [IQR 0.20] | 6.32 [IQR 1.40] | 0 | 0 | 1 | 2 | 2 | 102006.0 [IQR 1760.0, 100209..105957] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 3.56 [IQR 0.15] | 5.72 [IQR 0.20] | 8.44 [IQR 1.27] | 0 | 0 | 1 | 2 | 1 | 102531.0 [IQR 1164.0, 97539..103796] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.74 [IQR 0.08] | 5.17 [IQR 0.06] | 6.17 [IQR 0.94] | 0 | 0 | 1 | 2 | 2 | 102520.0 [IQR 1791.0, 100361..104196] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 3.96 [IQR 0.16] | 6.24 [IQR 0.16] | 7.61 [IQR 0.29] | 0 | 0 | 18.0 [IQR 1.0, 18..19] | 5.0 [IQR 1.0, 5..6] | 9 | 107832.0 [IQR 7334.0, 100475..112623] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 3.89 [IQR 0.03] | 5.98 [IQR 0.52] | 6.86 [IQR 0.13] | 0 | 0 | 9 | 12 | 12 | 109115.0 [IQR 7304.0, 101783..113763] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.06 [IQR 0.14] | 6.18 [IQR 0.21] | 7.18 [IQR 2.26] | 0 | 0 | 8 | 4 | 9 | 105777.0 [IQR 5170.0, 98575..110529] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.89 [IQR 0.11] | 5.91 [IQR 0.54] | 8.42 [IQR 1.01] | 0 | 0 | 9 | 12 | 12 | 107193.0 [IQR 4820.0, 99687..111629] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 3.88 [IQR 0.07] | 5.54 [IQR 0.07] | 6.20 [IQR 0.72] | 0 | 0 | 17 | 4.0 [IQR 1.0, 3..4] | 8.0 [IQR 1.0, 7..8] | 104811.0 [IQR 4227.0, 100434..108921] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 3.80 [IQR 0.19] | 5.81 [IQR 0.26] | 8.44 [IQR 2.16] | 0 | 0 | 11 | 16 | 16 | 105921.0 [IQR 4415.0, 101598..109478] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 3.79 [IQR 0.29] | 5.97 [IQR 0.27] | 6.31 [IQR 1.68] | 0 | 0 | 11 | 5 | 8 | 105329.0 [IQR 2987.0, 98011..109185] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.88 [IQR 0.12] | 6.56 [IQR 0.45] | 8.08 [IQR 7.17] | 0.0 [IQR 0.0, 0..1] | 0 | 11 | 16 | 16 | 106357.0 [IQR 5001.0, 101393..108154] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.20 [IQR 0.52] | 5.46 [IQR 0.47] | 5.46 [IQR 0.47] | 0 | 0 | 6 | 36 | 36 | 103654.0 [IQR 3812.0, 98076..107140] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 3.99 [IQR 0.58] | 5.98 [IQR 1.64] | 5.98 [IQR 1.64] | 0 | 0 | 4 | 40 | 40 | 104574.0 [IQR 3416.0, 101054..108416] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.31 [IQR 0.98] | 5.12 [IQR 0.70] | 5.12 [IQR 0.70] | 0 | 0 | 6 | 36 | 36 | 101040.0 [IQR 3295.0, 95270..104875] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.03 [IQR 0.44] | 6.20 [IQR 0.33] | 6.20 [IQR 0.33] | 0 | 0 | 4 | 40 | 40 | 101908.0 [IQR 2852.0, 98820..105949] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.12 [IQR 0.49] | 6.34 [IQR 0.84] | 7.50 [IQR 0.86] | 0 | 0 | 27 | 3 | 36 | 104301.0 [IQR 3911.0, 100577..108516] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 3.91 [IQR 0.11] | 5.34 [IQR 0.86] | 6.68 [IQR 0.61] | 0 | 0 | 24 | 27 | 36 | 105227.0 [IQR 3570.0, 101549..111497] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 3.78 [IQR 0.70] | 5.37 [IQR 1.09] | 5.97 [IQR 2.01] | 0 | 0 | 31 | 3 | 43 | 101266.0 [IQR 1165.0, 97424..102675] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.96 [IQR 0.46] | 5.39 [IQR 1.35] | 6.46 [IQR 1.84] | 0 | 0 | 24 | 27 | 36 | 100798.0 [IQR 2716.0, 98519..104739] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 5.34 [IQR 0.74] | 9.53 [IQR 1.46] | 12.67 [IQR 3.91] | 0 | 0 | 83 | 51 | 72 | 115801.0 [IQR 12045.0, 103717..130473] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.36 [IQR 0.15] | 7.60 [IQR 0.26] | 9.59 [IQR 1.80] | 0 | 0 | 53 | 47 | 47 | 118417.0 [IQR 11977.0, 106529..133245] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 4.51 [IQR 0.56] | 7.20 [IQR 1.40] | 8.43 [IQR 2.59] | 0 | 0 | 104 | 57 | 89 | 112802.0 [IQR 12430.0, 100243..125128] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.64 [IQR 1.36] | 7.54 [IQR 1.15] | 8.31 [IQR 3.53] | 0 | 0 | 53 | 47 | 47 | 115458.0 [IQR 12363.0, 103047..127888] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.41 [IQR 0.62] | 5.24 [IQR 0.64] | 5.24 [IQR 0.64] | 0 | 0 | 42 | 40 | 37 | 108484.0 [IQR 18190.0, 103595..126805] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.72 [IQR 0.39] | 45.89 [IQR 10.40] | 45.89 [IQR 10.40] | 6.0 [IQR 1.0, 5..6] | 0 | 5868 | 5877 | 5877 | 124648.0 [IQR 8865.0, 113385..135113] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.02 [IQR 0.97] | 21.60 [IQR 4.86] | 21.60 [IQR 4.86] | 1 | 0 | 1023 | 1017 | 44 | 105393.0 [IQR 20484.0, 100770..126703] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 25.76 [IQR 1.29] | 47.33 [IQR 6.24] | 47.33 [IQR 6.24] | 6 | 0 | 5868 | 5877 | 5877 | 122253.0 [IQR 8627.0, 112600..135927] | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Binds | Measures | PSS KiB | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 3.99 [IQR 0.13] | 6.26 [IQR 1.13] | 8.75 [IQR 1.20] | 0 | 1 | 1 | 136840.0 [IQR 22854.0, 118981..143095] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 3.70 [IQR 0.06] | 5.44 [IQR 0.31] | 6.81 [IQR 1.70] | 0 | 2 | 2 | 137829.0 [IQR 19112.0, 119097..144107] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-3.0.0` | 5 | 3.93 [IQR 0.16] | 6.40 [IQR 1.15] | 6.56 [IQR 1.67] | 0 | 1 | 1 | 137556.0 [IQR 26042.0, 116100..143542] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.76 [IQR 0.10] | 5.61 [IQR 0.31] | 6.40 [IQR 1.28] | 0 | 2 | 2 | 139545.0 [IQR 5453.0, 115608..145206] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.00 [IQR 0.23] | 5.93 [IQR 0.90] | 6.90 [IQR 1.30] | 0 | 1 | 1 | 118716.0 [IQR 1447.0, 117132..119436] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 3.83 [IQR 0.10] | 5.65 [IQR 0.55] | 8.74 [IQR 2.05] | 0 | 2 | 2 | 118740.0 [IQR 1735.0, 117396..120351] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 3.69 [IQR 0.23] | 5.52 [IQR 0.72] | 7.04 [IQR 2.57] | 0 | 1 | 1 | 114248.0 [IQR 1956.0, 113668..116644] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.70 [IQR 0.11] | 5.68 [IQR 0.69] | 6.91 [IQR 2.20] | 0 | 2 | 2 | 114652.0 [IQR 2008.0, 112588..115184] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 4.02 [IQR 0.45] | 6.80 [IQR 0.59] | 8.27 [IQR 0.31] | 0 | 1 | 1 | 119373.0 [IQR 680.0, 117464..119781] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 3.81 [IQR 0.07] | 5.66 [IQR 0.44] | 6.43 [IQR 2.73] | 0 | 2 | 2 | 118693.0 [IQR 591.0, 118200..120069] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 3.75 [IQR 0.13] | 5.40 [IQR 0.76] | 5.86 [IQR 0.05] | 0 | 1 | 1 | 114220.0 [IQR 752.0, 113109..114672] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.68 [IQR 0.22] | 5.56 [IQR 0.74] | 7.70 [IQR 0.19] | 0 | 2 | 2 | 114928.0 [IQR 1716.0, 112805..115968] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 3.93 [IQR 0.18] | 6.78 [IQR 1.88] | 7.71 [IQR 0.91] | 0 | 1 | 1 | 120557.0 [IQR 5064.0, 116943..123215] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 3.65 [IQR 0.03] | 5.77 [IQR 0.57] | 8.62 [IQR 2.53] | 0 | 2 | 2 | 118351.0 [IQR 4924.0, 115995..122015] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 4.00 [IQR 0.11] | 6.24 [IQR 0.53] | 6.80 [IQR 1.26] | 0 | 1 | 1 | 116763.0 [IQR 5789.0, 112239..119304] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.83 [IQR 0.04] | 6.28 [IQR 0.87] | 8.58 [IQR 2.52] | 0 | 2 | 2 | 118000.0 [IQR 2628.0, 113075..120956] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 3.41 [IQR 0.09] | 6.43 [IQR 0.23] | 7.45 [IQR 0.36] | 0 | 1 | 1 | 119185.0 [IQR 752.0, 118481..119869] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 3.79 [IQR 0.10] | 5.32 [IQR 0.18] | 7.17 [IQR 1.13] | 0 | 1 | 2 | 118857.0 [IQR 252.0, 118617..119129] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 3.61 [IQR 0.15] | 6.10 [IQR 0.13] | 8.15 [IQR 0.42] | 0 | 1 | 1 | 115080.0 [IQR 1188.0, 114004..116020] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.66 [IQR 0.10] | 5.13 [IQR 0.15] | 6.46 [IQR 0.33] | 0 | 1 | 2 | 115208.0 [IQR 1024.0, 114080..116488] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.45 [IQR 0.53] | 7.19 [IQR 0.56] | 8.54 [IQR 0.59] | 0 | 27 | 13 | 122571.0 [IQR 2972.0, 120010..125234] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.21 [IQR 0.69] | 6.62 [IQR 0.73] | 6.82 [IQR 0.41] | 0 | 24 | 27 | 122034.0 [IQR 1235.0, 120951..126546] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 4.20 [IQR 0.05] | 7.18 [IQR 1.15] | 8.80 [IQR 0.61] | 0 | 31 | 26 | 120333.0 [IQR 2944.0, 117649..121258] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.33 [IQR 0.49] | 7.26 [IQR 1.49] | 8.02 [IQR 1.82] | 0 | 24 | 27 | 119430.0 [IQR 1036.0, 118638..122378] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 5.17 [IQR 0.81] | 6.13 [IQR 0.57] | 6.13 [IQR 0.57] | 0 | 21 | 19 | 162060.0 [IQR 4126.0, 127338..165074] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 37.54 [IQR 0.53] | 65.78 [IQR 0.55] | 65.78 [IQR 0.55] | 6 | 2478 | 2484 | 161812.0 [IQR 29512.0, 130398..199186] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 4.13 [IQR 0.82] | 35.83 [IQR 5.45] | 35.83 [IQR 5.45] | 1 | 433 | 433 | 164155.0 [IQR 4440.0, 127506..168559] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 36.91 [IQR 0.52] | 66.55 [IQR 1.89] | 66.55 [IQR 1.89] | 6 | 2478 | 2484 | 155321.0 [IQR 31570.0, 124917..200230] | G/F/A/S |
