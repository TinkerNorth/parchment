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
| `drag-reversal` | `candidate` | 5 | 10 | 10 | 11 | 8 | 10 | 2.09 [IQR 0.64] | 39.07 [IQR 14.90] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 2.02 [IQR 0.95] | 30.50 [IQR 26.51] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 11 | 11 | 11 | 36 | 10 | 1.82 [IQR 0.76] | 30.05 [IQR 4.41] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 1.35 [IQR 0.83] | 24.83 [IQR 8.84] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 22 | 11 | 22 | 52 | 11 | 36.40 [IQR 5.47] | 36.45 [IQR 5.47] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 39.68 [IQR 18.62] | 39.74 [IQR 18.62] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 23 | 12 | 22 | 69 | 11 | 22.25 [IQR 3.92] | 22.32 [IQR 3.93] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 37.83 [IQR 24.03] | 37.91 [IQR 24.04] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 8 | 8 | 8 | 19 | 8 | 0.82 [IQR 0.38] | 4.74 [IQR 1.97] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.60 [IQR 0.50] | 3.46 [IQR 3.23] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 9 | 9 | 8 | 19 | 8 | 0.75 [IQR 0.08] | 3.93 [IQR 0.96] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.76 [IQR 0.34] | 3.39 [IQR 1.61] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3 | 3 | 3 | 25 | 3 | 0.62 [IQR 0.31] | 12.03 [IQR 7.10] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.60 [IQR 0.04] | 12.89 [IQR 3.38] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4 | 4 | 3 | 48 | 3 | 0.47 [IQR 0.07] | 8.62 [IQR 0.81] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.52 [IQR 0.26] | 10.02 [IQR 0.49] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 23 | 18 | 23 | 25 | 18 | 1.51 [IQR 0.30] | 22.61 [IQR 2.53] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 1.36 [IQR 0.44] | 15.46 [IQR 4.24] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 24 | 20 | 23 | 99 | 19 | 1.14 [IQR 0.39] | 15.04 [IQR 4.74] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 1.00 [IQR 0.13] | 13.16 [IQR 1.35] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 22 | 13 | 18 | 25 | 13 | 0.80 [IQR 0.47] | 18.35 [IQR 6.17] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.75 [IQR 0.14] | 11.14 [IQR 3.89] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 23 | 15 | 18 | 75 | 14 | 0.75 [IQR 0.09] | 12.80 [IQR 0.95] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.70 [IQR 0.11] | 13.29 [IQR 1.34] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 20 | 46 | 52 | 7 | 12 | 4.10 [IQR 3.23] | 8.47 [IQR 2.28] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 3.95 [IQR 2.01] | 6.84 [IQR 3.37] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 26 | 46 | 52 | 8 | 12 | 3.84 [IQR 1.32] | 9.47 [IQR 0.41] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.95 [IQR 0.37] | 5.33 [IQR 0.86] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 35 | 12 | 43 | 31 | 12 | 1.67 [IQR 0.65] | 17.49 [IQR 1.68] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 1.60 [IQR 0.31] | 13.52 [IQR 0.86] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 35 | 12 | 50 | 46 | 12 | 1.70 [IQR 0.51] | 15.48 [IQR 4.76] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 1.11 [IQR 0.28] | 8.85 [IQR 1.63] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 99 | 77 | 84 | 28 | 83 | 3.12 [IQR 0.37] | 25.70 [IQR 0.12] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 3.10 [IQR 0.40] | 25.98 [IQR 2.27] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 122 | 83 | 101 | 37 | 81 | 2.18 [IQR 0.47] | 21.19 [IQR 2.28] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 2.24 [IQR 0.24] | 17.10 [IQR 3.24] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 48 | 45 | 42 | 8 | 16 | 1.66 [IQR 0.31] | 4.89 [IQR 1.64] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 33.07 [IQR 17.31] | 165.34 [IQR 115.88] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 1030 | 1022 | 50 | 8 | 16 | 2.94 [IQR 0.48] | 6.38 [IQR 0.79] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 29.68 [IQR 4.60] | 143.41 [IQR 64.85] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | `candidate` | 5 | 1 | 1 | 3 | 7 | 1 | 0.85 [IQR 0.71] | 18.16 [IQR 13.41] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.72 [IQR 0.62] | 15.02 [IQR 11.20] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 1 | 0.74 [IQR 0.17] | 19.12 [IQR 3.35] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.73 [IQR 0.19] | 16.01 [IQR 5.76] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 13 | 2 | 14 | 51 | 2 | 24.52 [IQR 1.81] | 24.56 [IQR 1.81] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 27.23 [IQR 7.64] | 27.28 [IQR 8.12] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 13 | 2 | 14 | 68 | 2 | 12.30 [IQR 2.54] | 12.36 [IQR 2.55] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 19.54 [IQR 4.30] | 19.58 [IQR 4.31] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 0 | 0 | 0 | 16 | 0 | 0.57 [IQR 0.20] | 3.46 [IQR 1.21] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.33 [IQR 0.10] | 1.87 [IQR 0.24] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 0 | 0 | 0 | 16 | 0 | 0.35 [IQR 0.04] | 2.19 [IQR 0.19] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.33 [IQR 0.12] | 1.95 [IQR 0.11] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 1 | 1 | 1 | 24 | 1 | 0.47 [IQR 0.08] | 11.60 [IQR 0.72] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.35 [IQR 0.18] | 7.25 [IQR 2.29] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 1 | 1 | 1 | 47 | 1 | 0.31 [IQR 0.19] | 7.72 [IQR 2.13] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.36 [IQR 0.10] | 7.07 [IQR 1.26] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 7 | 2 | 9 | 23 | 1 | 1.18 [IQR 0.20] | 16.76 [IQR 0.95] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 0.93 [IQR 0.29] | 10.36 [IQR 0.17] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 8 | 4 | 9 | 97 | 4 | 0.83 [IQR 0.15] | 12.35 [IQR 1.30] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 1.03 [IQR 0.08] | 12.95 [IQR 2.83] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 11 | 2 | 8 | 23 | 2 | 0.50 [IQR 0.24] | 11.23 [IQR 1.59] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.55 [IQR 0.02] | 8.49 [IQR 2.03] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 11 | 3 | 8 | 73 | 3 | 0.53 [IQR 0.15] | 7.97 [IQR 1.20] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.50 [IQR 0.14] | 8.39 [IQR 1.21] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4 | 34 | 34 | 5 | 0 | 1.81 [IQR 0.97] | 4.84 [IQR 2.79] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.57 [IQR 0.97] | 4.44 [IQR 2.30] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 6 | 36 | 36 | 6 | 2 | 1.99 [IQR 0.67] | 6.16 [IQR 1.22] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.44 [IQR 0.23] | 3.37 [IQR 0.27] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 27 | 2 | 36 | 29 | 1 | 1.47 [IQR 0.48] | 14.05 [IQR 9.25] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.87 [IQR 0.22] | 8.76 [IQR 0.98] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 27 | 3 | 43 | 38 | 3 | 1.12 [IQR 0.28] | 9.10 [IQR 0.89] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.73 [IQR 0.18] | 7.81 [IQR 1.72] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 64 | 47 | 54 | 22 | 47 | 2.25 [IQR 0.27] | 20.01 [IQR 1.55] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 1.74 [IQR 0.58] | 14.92 [IQR 2.68] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 105 | 52 | 95 | 37 | 50 | 1.73 [IQR 0.13] | 16.63 [IQR 0.78] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 1.41 [IQR 0.31] | 12.51 [IQR 2.86] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 42 | 39 | 36 | 7 | 9 | 0.61 [IQR 0.58] | 2.65 [IQR 1.14] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 13.50 [IQR 5.03] | 56.63 [IQR 21.94] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 1023 | 1015 | 44 | 7 | 9 | 1.86 [IQR 0.24] | 3.70 [IQR 0.67] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 6.29 [IQR 2.88] | 29.75 [IQR 16.57] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | Binds | Measures | Layouts | Inval | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 6.09 [IQR 3.87] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 5.09 [IQR 3.00] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 3.47 [IQR 0.89] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.90 [IQR 0.43] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.70 [IQR 1.51] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 4.63 [IQR 1.59] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 4.25 [IQR 0.31] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.70 [IQR 1.02] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 4.90 [IQR 1.18] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.90 [IQR 1.88] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 3.47 [IQR 1.08] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.65 [IQR 1.67] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 5.67 [IQR 1.86] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 5.67 [IQR 3.10] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 4.29 [IQR 0.30] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.34 [IQR 0.47] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 1 | 24 | 5.36 [IQR 4.02] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 3.95 [IQR 0.79] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 1 | 47 | 3.68 [IQR 0.67] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 2 | 2 | 97 | 3.67 [IQR 0.51] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 27 | 2 | 36 | 29 | 11.97 [IQR 1.85] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 8.28 [IQR 2.06] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 27 | 3 | 43 | 38 | 9.94 [IQR 0.74] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 36 | 21 | 6.73 [IQR 1.36] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 21 | 18 | 15 | 7 | 1.08 [IQR 1.69] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 2478 | 2484 | 2484 | 7 | 50.82 [IQR 52.57] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 433 | 433 | 19 | 7 | 17.28 [IQR 3.86] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 2478 | 2484 | 2484 | 7 | 113.28 [IQR 38.82] | N/A (host-jvm) | G/F/A/S |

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
| `drag-reversal` | `candidate` | 5 | 5.07 [IQR 1.92] | 10.35 [IQR 2.96] | 12.90 [IQR 2.90] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 11 | 90850.0 [IQR 148.0, 90757..91090] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.90 [IQR 0.16] | 9.29 [IQR 2.31] | 14.11 [IQR 0.55] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 90083.0 [IQR 63.0, 89115..90204] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 5.68 [IQR 2.79] | 12.73 [IQR 1.13] | 13.78 [IQR 4.13] | 0 | 0 | 11 | 11 | 11 | 90476.0 [IQR 261.0, 90386..90841] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.83 [IQR 0.67] | 10.08 [IQR 1.96] | 13.99 [IQR 2.54] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 90705.0 [IQR 448.0, 90212..90809] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 9.06 [IQR 3.69] | 13.27 [IQR 3.46] | 17.68 [IQR 15.46] | 0.0 [IQR 1.0, 0..1] | 0 | 15 | 13 | 15 | 87625.0 [IQR 217.0, 86553..87849] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 6.00 [IQR 4.49] | 12.49 [IQR 4.74] | 13.80 [IQR 4.98] | 0.0 [IQR 0.0, 0..1] | 0 | 16.0 [IQR 0.0, 15..16] | 15 | 15 | 86223.0 [IQR 25.0, 85627..86421] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 5.62 [IQR 2.22] | 11.24 [IQR 2.09] | 13.78 [IQR 2.54] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 14 | 15 | 89261.0 [IQR 524.0, 87365..89458] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 7.40 [IQR 0.57] | 13.94 [IQR 3.07] | 16.14 [IQR 13.09] | 0.0 [IQR 1.0, 0..1] | 0 | 16.0 [IQR 0.0, 15..16] | 15 | 15 | 87150.0 [IQR 149.0, 86962..87231] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 5.96 [IQR 0.09] | 9.95 [IQR 1.43] | 11.03 [IQR 1.96] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 90419.0 [IQR 98.0, 90146..90463] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 5.61 [IQR 2.34] | 15.71 [IQR 16.83] | 26.64 [IQR 8.70] | 1.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 89633.0 [IQR 76.0, 89623..89747] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 4.50 [IQR 0.06] | 7.62 [IQR 0.68] | 24.59 [IQR 15.40] | 1.0 [IQR 1.0, 0..1] | 0 | 9 | 9 | 8 | 90515.0 [IQR 144.0, 89333..90537] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.92 [IQR 0.87] | 13.95 [IQR 13.50] | 17.26 [IQR 13.02] | 0.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 90382.0 [IQR 181.0, 90183..90867] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.29 [IQR 0.48] | 12.83 [IQR 0.77] | 14.67 [IQR 1.05] | 0.0 [IQR 0.0, 0..1] | 0 | 3 | 3 | 3 | 87023.0 [IQR 181.0, 85813..87274] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.70 [IQR 0.30] | 8.27 [IQR 0.46] | 19.33 [IQR 11.03] | 1.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 88193.0 [IQR 80.0, 87564..88404] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.45 [IQR 0.26] | 11.27 [IQR 1.67] | 12.44 [IQR 2.06] | 0 | 0 | 4 | 5.0 [IQR 1.0, 4..5] | 3 | 84988.0 [IQR 872.0, 83821..85675] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.94 [IQR 0.50] | 8.77 [IQR 1.89] | 23.52 [IQR 6.31] | 2.0 [IQR 0.0, 1..2] | 0 | 3 | 3 | 3 | 87310.0 [IQR 117.0, 87195..87509] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.95 [IQR 0.31] | 7.36 [IQR 1.38] | 12.08 [IQR 3.12] | 0 | 0 | 23 | 18 | 23 | 89980.0 [IQR 744.0, 89052..90069] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 5.25 [IQR 0.20] | 8.65 [IQR 4.00] | 15.56 [IQR 15.21] | 0.0 [IQR 1.0, 0..1] | 0 | 24 | 27 | 31 | 88993.0 [IQR 45.0, 88950..89120] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 7.18 [IQR 3.06] | 11.48 [IQR 3.21] | 14.38 [IQR 2.53] | 0 | 0 | 24 | 20 | 23 | 88140.0 [IQR 345.0, 87616..88601] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.56 [IQR 2.85] | 11.41 [IQR 2.96] | 15.56 [IQR 3.16] | 0.0 [IQR 1.0, 0..2] | 0 | 24 | 27 | 31 | 87940.0 [IQR 172.0, 87701..88142] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.89 [IQR 0.24] | 7.97 [IQR 0.40] | 12.20 [IQR 2.76] | 0.0 [IQR 0.0, 0..1] | 0 | 22 | 15 | 18 | 89958.0 [IQR 106.0, 89023..90049] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.78 [IQR 1.05] | 8.88 [IQR 2.94] | 15.43 [IQR 3.58] | 0.0 [IQR 0.0, 0..1] | 0 | 22 | 26 | 26 | 89021.0 [IQR 38.0, 88291..89080] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 7.26 [IQR 2.56] | 10.57 [IQR 1.68] | 13.50 [IQR 0.59] | 0.0 [IQR 0.0, 0..1] | 0 | 23 | 17 | 18 | 87978.0 [IQR 132.0, 87431..88074] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.30 [IQR 3.17] | 10.35 [IQR 1.83] | 12.41 [IQR 4.66] | 0.0 [IQR 1.0, 0..1] | 0 | 22 | 26 | 26 | 87944.0 [IQR 330.0, 87426..87948] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 3.74 [IQR 0.72] | 8.77 [IQR 3.63] | 8.77 [IQR 3.63] | 0.0 [IQR 0.0, 0..1] | 0 | 20 | 46 | 52 | 87741.0 [IQR 92.0, 86891..87793] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.90 [IQR 0.67] | 24.27 [IQR 1.00] | 24.27 [IQR 1.00] | 1.0 [IQR 0.0, 0..1] | 0 | 20 | 56 | 56 | 87401.0 [IQR 47.0, 87381..87742] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.47 [IQR 1.20] | 28.74 [IQR 18.90] | 28.74 [IQR 18.90] | 1.0 [IQR 1.0, 0..1] | 0 | 26 | 46 | 52 | 85656.0 [IQR 40.0, 85380..85712] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.22 [IQR 0.98] | 14.40 [IQR 21.89] | 14.40 [IQR 21.89] | 0.0 [IQR 1.0, 0..1] | 0 | 20 | 56 | 56 | 86388.0 [IQR 64.0, 86355..86468] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 6.07 [IQR 0.79] | 8.60 [IQR 1.13] | 10.35 [IQR 1.83] | 0 | 0 | 35 | 12 | 44 | 87946.0 [IQR 221.0, 86994..88059] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 5.66 [IQR 1.51] | 12.31 [IQR 7.66] | 14.46 [IQR 15.99] | 0.0 [IQR 1.0, 0..1] | 0 | 32 | 37 | 45 | 88845.0 [IQR 96.0, 88776..88962] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 5.01 [IQR 0.54] | 9.76 [IQR 3.26] | 14.11 [IQR 1.55] | 0.0 [IQR 0.0, 0..1] | 0 | 36.0 [IQR 2.0, 36..38] | 14 | 50 | 85967.0 [IQR 32.0, 85647..86227] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.09 [IQR 2.87] | 11.70 [IQR 3.47] | 14.12 [IQR 0.76] | 0.0 [IQR 0.0, 0..1] | 0 | 32 | 37 | 45 | 87813.0 [IQR 148.0, 87558..87961] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 6.40 [IQR 0.79] | 11.84 [IQR 0.90] | 14.36 [IQR 1.73] | 0.0 [IQR 0.0, 0..1] | 0 | 99 | 78 | 84 | 92338.0 [IQR 76.0, 91645..92426] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 6.24 [IQR 0.48] | 12.83 [IQR 0.97] | 16.04 [IQR 1.68] | 0.0 [IQR 0.0, 0..1] | 0 | 83 | 72 | 72 | 91796.0 [IQR 175.0, 91736..92037] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 6.14 [IQR 0.21] | 12.36 [IQR 1.35] | 15.71 [IQR 5.83] | 0.0 [IQR 1.0, 0..1] | 0 | 121 | 88 | 95 | 91234.0 [IQR 303.0, 90387..91339] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 6.82 [IQR 0.09] | 13.67 [IQR 1.95] | 14.69 [IQR 2.34] | 0 | 0 | 83 | 72 | 72 | 91237.0 [IQR 85.0, 91086..91530] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 5.66 [IQR 0.79] | 8.74 [IQR 7.66] | 8.74 [IQR 7.66] | 0.0 [IQR 0.0, 0..1] | 0 | 46 | 45 | 44 | 87914.0 [IQR 94.0, 87139..87993] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.87 [IQR 0.72] | 37.18 [IQR 26.98] | 37.18 [IQR 26.98] | 4.0 [IQR 1.0, 3..5] | 0 | 5876 | 5883 | 5883 | 93877.0 [IQR 60.0, 93732..93957] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.92 [IQR 2.05] | 28.24 [IQR 1.71] | 28.24 [IQR 1.71] | 0.0 [IQR 1.0, 0..1] | 0 | 1031.0 [IQR 0.0, 1030..1031] | 1023.0 [IQR 0.0, 1023..1024] | 50 | 88171.0 [IQR 129.0, 87914..88215] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 26.29 [IQR 0.26] | 38.00 [IQR 29.51] | 38.00 [IQR 29.51] | 4.0 [IQR 2.0, 3..5] | 0 | 5876 | 5883 | 5883 | 93322.0 [IQR 72.0, 93247..93514] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 4.74 [IQR 0.52] | 8.28 [IQR 1.00] | 10.67 [IQR 2.07] | 0 | 0 | 1 | 1 | 3 | 95471.0 [IQR 660.0, 93703..96182] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.30 [IQR 0.10] | 7.21 [IQR 0.17] | 8.43 [IQR 2.00] | 0 | 0 | 2 | 2 | 2 | 94680.0 [IQR 835.0, 94076..96479] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 4.64 [IQR 0.15] | 7.91 [IQR 1.48] | 14.01 [IQR 1.28] | 0 | 0 | 1 | 1 | 3 | 96636.0 [IQR 1321.0, 93203..97944] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.81 [IQR 0.22] | 6.76 [IQR 0.49] | 8.19 [IQR 2.40] | 0 | 0 | 2 | 2 | 2 | 96564.0 [IQR 2385.0, 94175..98437] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.70 [IQR 2.07] | 7.27 [IQR 2.65] | 10.85 [IQR 2.90] | 0.0 [IQR 0.0, 0..1] | 0 | 6 | 4 | 7 | 94871.0 [IQR 3543.0, 91286..99119] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.80 [IQR 0.44] | 7.41 [IQR 0.78] | 7.47 [IQR 1.28] | 0 | 0 | 8 | 7 | 7 | 95831.0 [IQR 3300.0, 92341..100042] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 4.53 [IQR 0.25] | 7.30 [IQR 0.67] | 10.77 [IQR 0.30] | 0 | 0 | 6 | 4 | 7 | 96317.0 [IQR 2196.0, 92724..98928] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.50 [IQR 0.42] | 5.97 [IQR 0.98] | 9.23 [IQR 3.03] | 0 | 0 | 8 | 7 | 7 | 97053.0 [IQR 4405.0, 89620..98285] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.93 [IQR 0.21] | 8.92 [IQR 1.38] | 8.92 [IQR 1.38] | 0 | 0 | 0 | 0 | 0 | 95908.0 [IQR 3086.0, 92705..98931] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.30 [IQR 0.18] | 6.79 [IQR 0.62] | 7.45 [IQR 1.70] | 0 | 0 | 0 | 0 | 0 | 96779.0 [IQR 3069.0, 93661..99712] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 4.38 [IQR 0.21] | 8.27 [IQR 1.47] | 8.27 [IQR 1.47] | 0 | 0 | 0 | 0 | 0 | 95757.0 [IQR 3085.0, 92600..98908] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.34 [IQR 0.13] | 5.65 [IQR 0.16] | 7.08 [IQR 3.48] | 0 | 0 | 0 | 0 | 0 | 96741.0 [IQR 3087.0, 93460..99646] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.27 [IQR 0.43] | 12.34 [IQR 1.36] | 12.46 [IQR 1.31] | 0 | 0 | 1 | 1 | 1 | 94098.0 [IQR 3609.0, 91469..97743] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.69 [IQR 0.37] | 6.86 [IQR 0.16] | 8.59 [IQR 0.89] | 0 | 0 | 1 | 2 | 2 | 94658.0 [IQR 3728.0, 92250..98388] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.28 [IQR 0.14] | 7.45 [IQR 0.41] | 12.02 [IQR 0.58] | 0 | 0 | 1 | 2 | 1 | 95305.0 [IQR 1136.0, 89639..96365] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.56 [IQR 0.27] | 6.81 [IQR 0.47] | 9.80 [IQR 1.43] | 0 | 0 | 1 | 2 | 2 | 95016.0 [IQR 1325.0, 90592..96964] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 5.30 [IQR 0.41] | 7.79 [IQR 0.22] | 10.32 [IQR 1.17] | 0 | 0 | 7 | 2 | 9 | 97874.0 [IQR 2131.0, 93086..99926] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.69 [IQR 0.08] | 8.48 [IQR 1.12] | 9.62 [IQR 0.24] | 0 | 0 | 9 | 12 | 12 | 97958.0 [IQR 3322.0, 94417..100990] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.85 [IQR 0.33] | 7.91 [IQR 0.92] | 10.06 [IQR 1.22] | 0 | 0 | 8 | 4 | 9 | 99167.0 [IQR 2288.0, 91545..101250] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.82 [IQR 0.26] | 8.21 [IQR 1.20] | 10.86 [IQR 0.62] | 0 | 0 | 9 | 12 | 12 | 100342.0 [IQR 4837.0, 92649..102250] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.94 [IQR 0.42] | 7.74 [IQR 0.94] | 9.77 [IQR 1.13] | 0 | 0 | 11 | 4 | 8 | 97399.0 [IQR 1821.0, 93135..99110] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.79 [IQR 0.31] | 8.32 [IQR 0.95] | 10.13 [IQR 0.25] | 0 | 0 | 11 | 16 | 16 | 97322.0 [IQR 2909.0, 94291..100194] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 4.89 [IQR 0.25] | 7.59 [IQR 0.51] | 8.70 [IQR 1.07] | 0 | 0 | 11 | 5 | 8 | 95561.0 [IQR 1693.0, 91092..97266] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.71 [IQR 0.07] | 7.46 [IQR 0.65] | 7.95 [IQR 0.50] | 0 | 0 | 11 | 16 | 16 | 95414.0 [IQR 3165.0, 92156..98197] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.26 [IQR 0.44] | 4.95 [IQR 1.92] | 4.95 [IQR 1.92] | 0 | 0 | 4 | 34 | 34 | 95932.0 [IQR 3814.0, 90931..99713] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.53 [IQR 0.52] | 5.13 [IQR 0.28] | 5.13 [IQR 0.28] | 0 | 0 | 4 | 40 | 40 | 97255.0 [IQR 3478.0, 93545..100684] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.89 [IQR 0.14] | 6.14 [IQR 0.67] | 6.14 [IQR 0.67] | 0 | 0 | 6 | 36 | 36 | 94735.0 [IQR 6360.0, 88573..101004] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.13 [IQR 0.67] | 7.00 [IQR 1.38] | 7.00 [IQR 1.38] | 0 | 0 | 4 | 40 | 40 | 95639.0 [IQR 3837.0, 92133..101688] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 5.11 [IQR 0.49] | 8.18 [IQR 0.32] | 8.99 [IQR 2.65] | 0 | 0 | 27 | 2 | 36 | 96331.0 [IQR 3629.0, 92843..99888] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 5.10 [IQR 0.45] | 8.09 [IQR 0.24] | 10.15 [IQR 3.56] | 0 | 0 | 24 | 27 | 36 | 97341.0 [IQR 3651.0, 93822..101015] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 4.90 [IQR 0.25] | 8.13 [IQR 0.46] | 8.41 [IQR 2.47] | 0 | 0 | 31 | 3 | 43 | 93997.0 [IQR 3675.0, 90433..97665] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.57 [IQR 0.24] | 7.34 [IQR 0.43] | 7.62 [IQR 0.57] | 0 | 0 | 24 | 27 | 36 | 95058.0 [IQR 3617.0, 91349..98552] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 5.14 [IQR 0.49] | 10.22 [IQR 2.47] | 12.21 [IQR 0.56] | 0 | 0 | 64 | 48 | 54 | 108668.0 [IQR 11599.0, 97096..120386] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 5.40 [IQR 0.15] | 8.51 [IQR 1.90] | 11.05 [IQR 4.44] | 0.0 [IQR 0.0, 0..1] | 0 | 53 | 47 | 47 | 111462.0 [IQR 11694.0, 99812..123181] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 6.11 [IQR 1.41] | 9.63 [IQR 1.60] | 12.82 [IQR 1.31] | 0 | 0 | 104 | 57 | 89 | 111575.0 [IQR 12537.0, 95989..124056] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.36 [IQR 0.68] | 10.30 [IQR 0.21] | 11.63 [IQR 1.28] | 0 | 0 | 53 | 47 | 47 | 113307.0 [IQR 9960.0, 101464..117112] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 5.55 [IQR 0.94] | 9.03 [IQR 1.02] | 9.03 [IQR 1.02] | 0 | 0 | 39 | 39 | 39 | 102593.0 [IQR 18291.0, 97792..120900] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 29.01 [IQR 0.92] | 44.24 [IQR 10.78] | 44.24 [IQR 10.78] | 5.0 [IQR 1.0, 4..6] | 0 | 5868 | 5877 | 5877 | 118849.0 [IQR 8992.0, 107597..129101] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.59 [IQR 0.14] | 22.45 [IQR 3.24] | 22.45 [IQR 3.24] | 1 | 0 | 1023 | 1017 | 44 | 102074.0 [IQR 20370.0, 97794..123060] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 27.19 [IQR 0.98] | 37.65 [IQR 5.56] | 37.65 [IQR 5.56] | 5.0 [IQR 1.0, 4..5] | 0 | 5868 | 5877 | 5877 | 118788.0 [IQR 8929.0, 109347..132793] | G/F/A/S |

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
| `drag-reversal` | `candidate` | 5 | 4.86 [IQR 0.36] | 6.51 [IQR 1.39] | 14.59 [IQR 3.77] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 11 | 89934.0 [IQR 89.0, 89866..90049] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.60 [IQR 0.41] | 6.36 [IQR 0.61] | 12.09 [IQR 2.87] | 0 | 0 | 10 | 10 | 10 | 89119.0 [IQR 185.0, 88945..89393] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 3.83 [IQR 0.40] | 8.04 [IQR 1.23] | 14.12 [IQR 5.71] | 0.0 [IQR 0.0, 0..1] | 0 | 11 | 11 | 11 | 90163.0 [IQR 105.0, 89910..90401] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.49 [IQR 0.06] | 6.20 [IQR 8.01] | 18.10 [IQR 4.51] | 0.0 [IQR 1.0, 0..2] | 0 | 10 | 10 | 10 | 90243.0 [IQR 44.0, 89802..90336] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.81 [IQR 0.20] | 6.38 [IQR 1.26] | 15.18 [IQR 6.84] | 0.0 [IQR 0.0, 0..1] | 0 | 15 | 13 | 15 | 91282.0 [IQR 224.0, 90747..91931] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.85 [IQR 0.16] | 6.72 [IQR 2.65] | 12.14 [IQR 5.27] | 0.0 [IQR 1.0, 0..1] | 0 | 16 | 15 | 15 | 89178.0 [IQR 146.0, 89028..89452] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 3.73 [IQR 0.09] | 7.50 [IQR 1.77] | 13.44 [IQR 2.35] | 0 | 0 | 16 | 14 | 15 | 90179.0 [IQR 277.0, 89878..90282] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.86 [IQR 0.17] | 8.15 [IQR 3.75] | 14.41 [IQR 3.11] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 90141.0 [IQR 70.0, 89926..90320] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.53 [IQR 0.24] | 6.66 [IQR 1.42] | 7.12 [IQR 3.98] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 90927.0 [IQR 50.0, 90168..91004] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.31 [IQR 0.22] | 8.52 [IQR 0.93] | 15.28 [IQR 5.96] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 90240.0 [IQR 276.0, 90095..90711] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 3.37 [IQR 0.23] | 7.95 [IQR 1.07] | 7.95 [IQR 1.07] | 0.0 [IQR 0.0, 0..1] | 0 | 9 | 9 | 8 | 91082.0 [IQR 52.0, 91013..91133] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.40 [IQR 0.09] | 12.78 [IQR 5.74] | 18.13 [IQR 2.28] | 0.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 90963.0 [IQR 268.0, 90708..91228] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.41 [IQR 0.12] | 7.49 [IQR 1.26] | 13.86 [IQR 4.87] | 0 | 0 | 3 | 3 | 3 | 87467.0 [IQR 93.0, 87031..87527] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.01 [IQR 0.13] | 5.80 [IQR 0.08] | 12.55 [IQR 5.79] | 0 | 0 | 3 | 3 | 3 | 88787.0 [IQR 31.0, 88681..88824] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 3.49 [IQR 0.19] | 6.23 [IQR 5.86] | 17.68 [IQR 5.02] | 1.0 [IQR 1.0, 0..1] | 0 | 4 | 5 | 3 | 87771.0 [IQR 1990.0, 87515..90050] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.78 [IQR 0.04] | 5.40 [IQR 0.39] | 12.92 [IQR 4.92] | 0.0 [IQR 0.0, 0..1] | 0 | 3 | 3 | 3 | 89588.0 [IQR 139.0, 89476..89696] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.86 [IQR 0.16] | 6.14 [IQR 0.16] | 9.84 [IQR 1.40] | 0 | 0 | 23 | 18 | 23 | 90471.0 [IQR 116.0, 89991..90592] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.74 [IQR 0.26] | 7.81 [IQR 0.59] | 13.39 [IQR 6.57] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 27 | 31 | 89259.0 [IQR 84.0, 89137..89354] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.07 [IQR 0.46] | 7.43 [IQR 1.00] | 12.79 [IQR 8.06] | 0.0 [IQR 1.0, 0..1] | 0 | 24 | 20.0 [IQR 0.0, 20..21] | 23 | 90557.0 [IQR 99.0, 90429..90668] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.75 [IQR 0.16] | 6.93 [IQR 1.12] | 13.94 [IQR 5.30] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 27 | 31 | 90471.0 [IQR 257.0, 90263..90607] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.82 [IQR 0.17] | 6.28 [IQR 0.30] | 8.62 [IQR 1.88] | 0 | 0 | 22 | 15 | 18 | 90298.0 [IQR 103.0, 89918..90326] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.61 [IQR 0.54] | 6.45 [IQR 0.50] | 16.14 [IQR 4.07] | 0 | 0 | 22 | 26 | 26 | 89157.0 [IQR 176.0, 89048..89398] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 3.71 [IQR 0.08] | 6.36 [IQR 0.24] | 13.42 [IQR 2.18] | 0 | 0 | 23 | 17.0 [IQR 0.0, 17..18] | 18 | 89133.0 [IQR 280.0, 88287..89381] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.66 [IQR 0.28] | 6.15 [IQR 1.20] | 14.23 [IQR 0.83] | 0 | 0 | 22 | 26 | 26 | 88741.0 [IQR 291.0, 88362..88914] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.47 [IQR 0.16] | 14.96 [IQR 2.56] | 14.96 [IQR 2.56] | 0.0 [IQR 0.0, 0..1] | 0 | 20 | 46 | 52 | 88080.0 [IQR 308.0, 88051..88407] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.30 [IQR 0.17] | 13.10 [IQR 2.99] | 13.10 [IQR 2.99] | 0 | 0 | 20 | 56 | 56 | 87781.0 [IQR 89.0, 87649..88044] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 3.97 [IQR 0.26] | 20.35 [IQR 6.36] | 20.35 [IQR 6.36] | 0.0 [IQR 0.0, 0..1] | 0 | 26 | 46 | 52 | 86317.0 [IQR 352.0, 86241..86666] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.35 [IQR 0.35] | 13.51 [IQR 1.50] | 13.51 [IQR 1.50] | 0 | 0 | 20 | 56 | 56 | 86941.0 [IQR 20.0, 86920..87077] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.86 [IQR 0.05] | 5.52 [IQR 0.17] | 6.14 [IQR 0.88] | 0 | 0 | 35 | 12 | 44 | 88358.0 [IQR 34.0, 88015..88442] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.52 [IQR 0.49] | 10.02 [IQR 1.61] | 14.61 [IQR 2.44] | 0 | 0 | 32 | 37 | 45 | 89115.0 [IQR 50.0, 88977..89566] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 3.66 [IQR 0.27] | 5.61 [IQR 0.10] | 13.49 [IQR 1.56] | 0 | 0 | 38 | 14 | 50 | 86633.0 [IQR 365.0, 86306..86750] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.70 [IQR 0.16] | 9.74 [IQR 4.43] | 13.55 [IQR 0.79] | 0 | 0 | 32 | 37 | 45 | 88424.0 [IQR 183.0, 88373..88884] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 4.86 [IQR 0.88] | 9.48 [IQR 0.17] | 13.10 [IQR 2.60] | 0 | 0 | 99 | 78 | 84 | 92622.0 [IQR 76.0, 92481..92692] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.75 [IQR 0.23] | 9.00 [IQR 1.43] | 9.92 [IQR 2.17] | 0 | 0 | 83 | 72 | 72 | 91863.0 [IQR 324.0, 91843..92304] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 4.45 [IQR 0.54] | 7.22 [IQR 0.57] | 10.21 [IQR 1.07] | 0 | 0 | 121 | 88 | 95 | 90990.0 [IQR 96.0, 90818..91349] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.24 [IQR 0.61] | 10.52 [IQR 1.62] | 10.52 [IQR 1.62] | 0 | 0 | 83 | 72 | 72 | 91329.0 [IQR 107.0, 91105..91468] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.41 [IQR 0.68] | 5.79 [IQR 0.69] | 5.79 [IQR 0.69] | 0.0 [IQR 0.0, 0..1] | 0 | 46.0 [IQR 1.0, 45..46] | 45 | 44.0 [IQR 1.0, 44..45] | 88024.0 [IQR 141.0, 87925..88081] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.47 [IQR 0.48] | 48.56 [IQR 0.79] | 48.56 [IQR 0.79] | 4.0 [IQR 0.0, 3..5] | 0 | 5876 | 5883 | 5883 | 93986.0 [IQR 106.0, 93948..94080] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 3.23 [IQR 0.58] | 26.70 [IQR 0.97] | 26.70 [IQR 0.97] | 1 | 0 | 1031.0 [IQR 0.0, 1030..1031] | 1023.0 [IQR 0.0, 1023..1024] | 50 | 88112.0 [IQR 265.0, 87961..88318] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 26.22 [IQR 1.05] | 44.33 [IQR 4.00] | 44.33 [IQR 4.00] | 5.0 [IQR 1.0, 4..5] | 0 | 5876 | 5883 | 5883 | 93186.0 [IQR 149.0, 93166..93355] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 4.41 [IQR 0.51] | 6.05 [IQR 1.21] | 6.42 [IQR 1.35] | 0 | 0 | 1 | 1 | 3 | 96223.0 [IQR 3277.0, 92734..99184] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.56 [IQR 0.54] | 5.46 [IQR 0.33] | 6.06 [IQR 0.34] | 0 | 0 | 2 | 2 | 2 | 97031.0 [IQR 3260.0, 93597..97843] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 3.66 [IQR 0.29] | 5.33 [IQR 0.93] | 6.64 [IQR 0.30] | 0 | 0 | 1 | 1 | 3 | 96549.0 [IQR 6126.0, 93072..102618] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.67 [IQR 0.53] | 5.93 [IQR 0.65] | 7.78 [IQR 2.83] | 0 | 0 | 2 | 2 | 2 | 97405.0 [IQR 5854.0, 94089..101154] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.63 [IQR 0.05] | 5.92 [IQR 0.19] | 7.10 [IQR 1.40] | 0 | 0 | 6 | 4 | 7 | 98067.0 [IQR 3672.0, 94006..101701] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.57 [IQR 0.26] | 6.39 [IQR 0.13] | 8.36 [IQR 0.66] | 0 | 0 | 8 | 7 | 7 | 99138.0 [IQR 4400.0, 94826..102692] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 3.66 [IQR 0.19] | 5.61 [IQR 0.36] | 7.65 [IQR 0.40] | 0 | 0 | 6 | 4 | 7 | 99903.0 [IQR 7094.0, 93214..103411] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.79 [IQR 0.04] | 5.68 [IQR 0.46] | 6.47 [IQR 0.51] | 0 | 0 | 8 | 7 | 7 | 101022.0 [IQR 6566.0, 94173..101967] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.69 [IQR 0.34] | 7.43 [IQR 2.10] | 7.43 [IQR 2.10] | 0 | 0 | 0 | 0 | 0 | 97119.0 [IQR 2956.0, 93232..100260] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.55 [IQR 0.31] | 5.56 [IQR 0.19] | 6.10 [IQR 0.60] | 0 | 0 | 0 | 0 | 0 | 97876.0 [IQR 3075.0, 94855..100976] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 3.83 [IQR 0.30] | 6.31 [IQR 0.30] | 6.31 [IQR 0.30] | 0 | 0 | 0 | 0 | 0 | 97023.0 [IQR 5545.0, 93827..102560] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.38 [IQR 0.15] | 6.20 [IQR 1.00] | 6.58 [IQR 0.10] | 0 | 0 | 0 | 0 | 0 | 99876.0 [IQR 5602.0, 94675..103152] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.43 [IQR 0.08] | 6.27 [IQR 0.56] | 8.08 [IQR 1.94] | 0 | 0 | 1 | 1 | 1 | 94670.0 [IQR 953.0, 92045..95571] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.91 [IQR 0.16] | 5.71 [IQR 0.19] | 6.43 [IQR 0.23] | 0 | 0 | 1 | 2 | 2 | 94611.0 [IQR 1940.0, 92789..96251] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 3.66 [IQR 0.08] | 5.97 [IQR 0.99] | 8.57 [IQR 0.81] | 0 | 0 | 1 | 2.0 [IQR 0.0, 1..2] | 1 | 95069.0 [IQR 4568.0, 92453..99175] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.64 [IQR 0.02] | 5.05 [IQR 0.04] | 6.73 [IQR 0.88] | 0 | 0 | 1 | 2 | 2 | 95658.0 [IQR 3852.0, 93156..99811] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.69 [IQR 0.17] | 6.21 [IQR 0.29] | 7.31 [IQR 0.07] | 0 | 0 | 7.0 [IQR 0.0, 7..8] | 2.0 [IQR 0.0, 2..3] | 9 | 98247.0 [IQR 4763.0, 93452..102835] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.58 [IQR 0.15] | 7.21 [IQR 0.93] | 9.90 [IQR 2.13] | 0 | 0 | 9 | 12 | 12 | 99519.0 [IQR 4688.0, 94792..103978] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 3.70 [IQR 0.72] | 6.10 [IQR 0.38] | 6.78 [IQR 0.34] | 0 | 0 | 8 | 4 | 9 | 97559.0 [IQR 3079.0, 94075..101654] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.55 [IQR 0.44] | 5.94 [IQR 0.69] | 7.19 [IQR 1.59] | 0 | 0 | 9 | 12 | 12 | 98337.0 [IQR 3007.0, 95243..102786] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.60 [IQR 0.34] | 6.30 [IQR 0.24] | 7.53 [IQR 0.22] | 0 | 0 | 11 | 4 | 8 | 97342.0 [IQR 4211.0, 92989..101379] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.67 [IQR 0.19] | 5.98 [IQR 0.42] | 8.42 [IQR 0.37] | 0 | 0 | 11 | 16 | 16 | 98444.0 [IQR 4363.0, 94321..99516] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 3.88 [IQR 0.18] | 6.07 [IQR 0.48] | 6.98 [IQR 0.93] | 0 | 0 | 11 | 5 | 8 | 96321.0 [IQR 5793.0, 91481..102071] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.95 [IQR 0.43] | 5.98 [IQR 0.02] | 8.25 [IQR 0.83] | 0 | 0 | 11 | 16 | 16 | 97212.0 [IQR 7153.0, 92689..101361] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.24 [IQR 0.28] | 4.57 [IQR 0.37] | 4.57 [IQR 0.37] | 0 | 0 | 4 | 34 | 34 | 96794.0 [IQR 3303.0, 90816..100152] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 3.87 [IQR 0.39] | 4.45 [IQR 0.80] | 4.45 [IQR 0.80] | 0 | 0 | 4 | 40 | 40 | 97530.0 [IQR 3428.0, 93790..101109] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.71 [IQR 0.82] | 5.68 [IQR 0.81] | 5.68 [IQR 0.81] | 0 | 0 | 6 | 36 | 36 | 95472.0 [IQR 3583.0, 89826..98978] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.13 [IQR 0.65] | 5.93 [IQR 0.36] | 5.93 [IQR 0.36] | 0 | 0 | 4 | 40 | 40 | 96440.0 [IQR 3536.0, 92920..100417] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.87 [IQR 0.01] | 6.06 [IQR 0.88] | 7.66 [IQR 1.54] | 0 | 0 | 27 | 2 | 36 | 97135.0 [IQR 3467.0, 93563..100585] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.71 [IQR 0.25] | 5.91 [IQR 0.27] | 7.28 [IQR 0.26] | 0 | 0 | 24 | 27 | 36 | 98007.0 [IQR 3446.0, 94731..101466] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 4.02 [IQR 0.45] | 5.37 [IQR 1.52] | 7.26 [IQR 2.56] | 0 | 0 | 31 | 3 | 43 | 96518.0 [IQR 5234.0, 91310..101784] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.10 [IQR 0.23] | 6.03 [IQR 0.79] | 6.07 [IQR 0.97] | 0 | 0 | 24 | 27 | 36 | 98756.0 [IQR 4250.0, 94666..102556] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 4.67 [IQR 0.10] | 8.58 [IQR 0.30] | 9.82 [IQR 0.70] | 0 | 0 | 64 | 48 | 54 | 108903.0 [IQR 11597.0, 97215..120507] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.55 [IQR 0.14] | 6.73 [IQR 1.65] | 9.09 [IQR 3.15] | 0 | 0 | 53 | 47 | 47 | 111515.0 [IQR 11710.0, 99963..123191] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 4.71 [IQR 0.68] | 7.22 [IQR 0.62] | 8.72 [IQR 1.01] | 0 | 0 | 104 | 57 | 89 | 111141.0 [IQR 14816.0, 95897..123344] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.12 [IQR 0.29] | 7.26 [IQR 0.49] | 10.32 [IQR 2.01] | 0 | 0 | 53 | 47 | 47 | 114070.0 [IQR 14603.0, 98837..125964] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.25 [IQR 0.03] | 4.83 [IQR 0.54] | 4.83 [IQR 0.54] | 0 | 0 | 39 | 39 | 39 | 102823.0 [IQR 18488.0, 98010..121215] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 26.41 [IQR 0.40] | 42.56 [IQR 4.01] | 42.56 [IQR 4.01] | 6 | 0 | 5868 | 5877 | 5877 | 119007.0 [IQR 8985.0, 107884..129546] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.71 [IQR 0.20] | 21.64 [IQR 1.81] | 21.64 [IQR 1.81] | 1 | 0 | 1023 | 1017 | 44 | 102235.0 [IQR 20326.0, 97770..123004] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 26.25 [IQR 1.22] | 50.87 [IQR 5.73] | 50.87 [IQR 5.73] | 6.0 [IQR 0.0, 5..6] | 0 | 5868 | 5877 | 5877 | 118736.0 [IQR 9145.0, 109588..132192] | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Binds | Measures | PSS KiB | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 4.77 [IQR 0.53] | 6.28 [IQR 1.84] | 8.01 [IQR 1.70] | 0 | 1 | 1 | 131283.0 [IQR 22921.0, 110829..134827] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 4.79 [IQR 0.04] | 5.89 [IQR 0.17] | 6.50 [IQR 0.60] | 0 | 2 | 2 | 133115.0 [IQR 3422.0, 111513..136595] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-3.0.0` | 5 | 3.97 [IQR 0.22] | 6.88 [IQR 1.62] | 7.32 [IQR 1.95] | 0 | 1 | 1 | 134108.0 [IQR 26187.0, 113061..140508] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.65 [IQR 0.17] | 5.41 [IQR 0.30] | 6.79 [IQR 1.78] | 0 | 2 | 2 | 135826.0 [IQR 6358.0, 112813..142297] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.61 [IQR 0.41] | 6.58 [IQR 1.27] | 6.87 [IQR 1.76] | 0 | 1 | 1 | 110471.0 [IQR 2155.0, 109518..113083] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.76 [IQR 0.15] | 6.12 [IQR 0.69] | 7.68 [IQR 1.44] | 0 | 2 | 2 | 111226.0 [IQR 801.0, 109435..113915] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 3.81 [IQR 0.02] | 6.06 [IQR 0.21] | 6.67 [IQR 1.38] | 0 | 1 | 1 | 111514.0 [IQR 2312.0, 111078..114178] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.69 [IQR 0.05] | 5.35 [IQR 0.69] | 7.30 [IQR 1.03] | 0 | 2 | 2 | 112146.0 [IQR 920.0, 111198..114914] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 4.68 [IQR 0.83] | 5.70 [IQR 1.01] | 6.34 [IQR 1.23] | 0 | 1 | 1 | 113142.0 [IQR 2440.0, 111706..115642] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 4.73 [IQR 0.16] | 6.13 [IQR 0.37] | 7.72 [IQR 0.67] | 0 | 2 | 2 | 114638.0 [IQR 1160.0, 113766..116365] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 3.71 [IQR 0.20] | 6.24 [IQR 0.48] | 9.53 [IQR 2.56] | 0 | 1 | 1 | 112642.0 [IQR 1704.0, 111016..113908] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.65 [IQR 0.19] | 5.25 [IQR 0.96] | 7.67 [IQR 1.20] | 0 | 2 | 2 | 113174.0 [IQR 1094.0, 111992..114868] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 4.76 [IQR 0.24] | 6.19 [IQR 0.12] | 8.42 [IQR 4.11] | 0 | 1 | 1 | 114374.0 [IQR 2689.0, 109930..117660] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 4.72 [IQR 0.14] | 5.93 [IQR 0.50] | 6.46 [IQR 0.69] | 0 | 2 | 2 | 113834.0 [IQR 2751.0, 109614..116632] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 4.16 [IQR 0.43] | 6.06 [IQR 1.20] | 6.62 [IQR 1.38] | 0 | 1 | 1 | 115858.0 [IQR 2077.0, 111030..119074] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.69 [IQR 0.16] | 5.50 [IQR 0.57] | 7.53 [IQR 3.85] | 0 | 2 | 2 | 115265.0 [IQR 2677.0, 110697..118045] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 4.07 [IQR 0.21] | 6.17 [IQR 1.01] | 6.78 [IQR 1.10] | 0 | 1 | 1 | 114862.0 [IQR 388.0, 114186..115082] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 3.85 [IQR 0.21] | 5.50 [IQR 0.21] | 6.32 [IQR 0.78] | 0 | 1 | 2 | 114848.0 [IQR 1162.0, 114062..116184] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 3.54 [IQR 0.16] | 5.60 [IQR 0.74] | 7.72 [IQR 1.31] | 0 | 1 | 1 | 112336.0 [IQR 815.0, 111857..113648] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.60 [IQR 0.13] | 5.12 [IQR 0.13] | 7.42 [IQR 0.11] | 0 | 1 | 2 | 112557.0 [IQR 1049.0, 111593..112804] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.69 [IQR 0.29] | 6.76 [IQR 1.30] | 9.01 [IQR 2.03] | 0 | 27 | 21.0 [IQR 0.0, 14..21] | 118874.0 [IQR 2459.0, 116109..120041] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.42 [IQR 0.39] | 7.27 [IQR 0.79] | 8.42 [IQR 1.06] | 0 | 24 | 27 | 117930.0 [IQR 927.0, 116950..121129] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 4.20 [IQR 0.35] | 8.08 [IQR 2.10] | 8.13 [IQR 1.70] | 0 | 31.0 [IQR 0.0, 30..31] | 26.0 [IQR 0.0, 22..26] | 117033.0 [IQR 1248.0, 113112..117973] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.89 [IQR 0.89] | 6.63 [IQR 0.57] | 7.16 [IQR 0.55] | 0 | 24 | 27 | 115429.0 [IQR 908.0, 114293..119149] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 4.17 [IQR 0.16] | 5.46 [IQR 1.05] | 5.46 [IQR 1.05] | 0 | 18 | 18 | 124852.0 [IQR 20760.0, 121869..145056] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 37.46 [IQR 0.45] | 63.50 [IQR 6.27] | 63.50 [IQR 6.27] | 6 | 2478 | 2484 | 152399.0 [IQR 22531.0, 144392..209196] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 3.80 [IQR 1.17] | 36.45 [IQR 4.53] | 36.45 [IQR 4.53] | 1 | 433 | 433 | 160873.0 [IQR 14503.0, 124221..174159] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 36.95 [IQR 1.44] | 65.68 [IQR 1.14] | 65.68 [IQR 1.14] | 6 | 2478 | 2484 | 151205.0 [IQR 15530.0, 138280..207811] | G/F/A/S |
