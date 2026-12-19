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
| `drag-reversal` | `candidate` | 5 | 10 | 10 | 11 | 8 | 10 | 1.81 [IQR 1.41] | 27.72 [IQR 20.26] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 0.92 [IQR 0.36] | 22.86 [IQR 9.28] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 11 | 11 | 11 | 36 | 10 | 0.91 [IQR 0.22] | 18.09 [IQR 3.70] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 0.83 [IQR 0.05] | 21.27 [IQR 5.23] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 22 | 11 | 22 | 52 | 11 | 17.29 [IQR 2.80] | 17.35 [IQR 2.80] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 24.87 [IQR 9.57] | 24.94 [IQR 9.59] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 23 | 12 | 22 | 69 | 11 | 16.66 [IQR 1.92] | 16.74 [IQR 1.93] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 27.61 [IQR 4.89] | 27.77 [IQR 4.91] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 8 | 8 | 8 | 19 | 8 | 0.41 [IQR 0.11] | 2.96 [IQR 0.47] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.28 [IQR 0.32] | 2.22 [IQR 0.95] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 9 | 9 | 8 | 19 | 8 | 0.44 [IQR 0.19] | 2.76 [IQR 0.46] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.35 [IQR 0.23] | 2.94 [IQR 0.63] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3 | 3 | 3 | 25 | 3 | 0.38 [IQR 0.07] | 8.92 [IQR 0.96] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.34 [IQR 0.19] | 7.81 [IQR 0.88] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4 | 4 | 3 | 48 | 3 | 0.32 [IQR 0.04] | 6.63 [IQR 0.21] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.45 [IQR 0.12] | 7.43 [IQR 0.49] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 34 | 21 | 23 | 25 | 18 | 0.78 [IQR 0.11] | 18.08 [IQR 7.32] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 0.74 [IQR 0.19] | 9.73 [IQR 1.22] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 24 | 20 | 23 | 99 | 19 | 1.02 [IQR 0.25] | 11.90 [IQR 1.54] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 0.64 [IQR 0.21] | 8.59 [IQR 0.76] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 27 | 13 | 18 | 25 | 13 | 0.50 [IQR 0.11] | 11.46 [IQR 1.97] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.57 [IQR 0.10] | 8.62 [IQR 0.32] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 23 | 15 | 18 | 75 | 14 | 0.59 [IQR 0.07] | 9.72 [IQR 1.60] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.50 [IQR 0.13] | 8.42 [IQR 1.48] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 24 | 44 | 52 | 7 | 12 | 2.40 [IQR 1.08] | 6.43 [IQR 1.33] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.57 [IQR 0.40] | 4.41 [IQR 0.60] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 26 | 46 | 52 | 8 | 12 | 2.73 [IQR 0.69] | 7.15 [IQR 1.85] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.41 [IQR 0.23] | 4.08 [IQR 0.97] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 35 | 12 | 43 | 31 | 12 | 2.23 [IQR 0.84] | 15.50 [IQR 5.36] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 0.95 [IQR 0.16] | 10.00 [IQR 2.12] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 35 | 12 | 50 | 46 | 12 | 1.04 [IQR 0.26] | 10.33 [IQR 2.35] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 0.89 [IQR 0.09] | 8.36 [IQR 0.71] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 105 | 78 | 90 | 29 | 84 | 2.14 [IQR 0.55] | 21.36 [IQR 2.29] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 1.61 [IQR 0.56] | 13.70 [IQR 2.64] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 122 | 83 | 101 | 37 | 81 | 1.60 [IQR 0.12] | 16.46 [IQR 1.58] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 1.38 [IQR 0.26] | 13.61 [IQR 1.04] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 48 | 45 | 42 | 8 | 16 | 1.28 [IQR 3.15] | 3.28 [IQR 6.61] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 32.67 [IQR 21.58] | 163.68 [IQR 125.48] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 1030 | 1022 | 50 | 8 | 16 | 3.41 [IQR 1.57] | 5.34 [IQR 2.09] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 23.79 [IQR 18.74] | 122.47 [IQR 92.50] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | `candidate` | 5 | 1 | 1 | 3 | 7 | 1 | 0.62 [IQR 0.17] | 14.13 [IQR 1.62] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.53 [IQR 0.11] | 12.40 [IQR 1.62] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 1 | 0.50 [IQR 0.10] | 13.59 [IQR 2.21] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.59 [IQR 0.10] | 14.42 [IQR 1.82] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 13 | 2 | 14 | 51 | 2 | 14.69 [IQR 1.77] | 14.73 [IQR 1.75] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 17.66 [IQR 2.91] | 17.71 [IQR 2.91] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 13 | 2 | 14 | 68 | 2 | 10.43 [IQR 1.97] | 10.48 [IQR 1.98] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 18.85 [IQR 4.39] | 18.89 [IQR 4.41] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 0 | 0 | 0 | 16 | 0 | 0.36 [IQR 0.08] | 2.45 [IQR 0.51] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.30 [IQR 0.02] | 1.99 [IQR 0.28] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 0 | 0 | 0 | 16 | 0 | 0.32 [IQR 0.05] | 2.25 [IQR 0.16] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.27 [IQR 0.01] | 1.76 [IQR 0.46] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 1 | 1 | 1 | 24 | 1 | 0.26 [IQR 0.05] | 7.35 [IQR 1.46] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.26 [IQR 0.10] | 5.90 [IQR 0.29] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 1 | 1 | 1 | 47 | 1 | 0.28 [IQR 0.08] | 6.28 [IQR 0.18] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.25 [IQR 0.05] | 5.96 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 19 | 5 | 9 | 23 | 1 | 0.51 [IQR 0.04] | 11.57 [IQR 1.18] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 0.68 [IQR 0.12] | 8.55 [IQR 1.54] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 8 | 4 | 9 | 97 | 4 | 0.69 [IQR 0.06] | 8.63 [IQR 0.83] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 0.50 [IQR 0.18] | 7.39 [IQR 1.72] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 17 | 1 | 7 | 23 | 1 | 0.30 [IQR 0.09] | 8.88 [IQR 2.77] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.38 [IQR 0.01] | 6.70 [IQR 1.00] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 11 | 3 | 8 | 73 | 3 | 0.23 [IQR 0.09] | 6.03 [IQR 1.24] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.46 [IQR 0.10] | 7.85 [IQR 2.27] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 6 | 36 | 36 | 5 | 2 | 1.86 [IQR 0.49] | 4.34 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.40 [IQR 0.36] | 3.25 [IQR 0.47] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 6 | 36 | 36 | 6 | 2 | 1.84 [IQR 0.14] | 5.24 [IQR 1.03] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.16 [IQR 0.10] | 3.05 [IQR 0.40] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 27 | 3 | 36 | 29 | 2 | 1.01 [IQR 0.24] | 9.52 [IQR 2.89] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.72 [IQR 0.06] | 6.24 [IQR 0.44] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 27 | 3 | 43 | 38 | 3 | 0.76 [IQR 0.12] | 7.26 [IQR 0.60] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.76 [IQR 0.16] | 5.94 [IQR 0.74] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 83 | 55 | 72 | 25 | 55 | 1.56 [IQR 0.42] | 14.26 [IQR 3.52] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 0.97 [IQR 0.48] | 8.51 [IQR 2.26] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 105 | 52 | 95 | 37 | 50 | 1.30 [IQR 0.37] | 12.50 [IQR 1.98] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 0.97 [IQR 0.12] | 8.33 [IQR 0.49] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 42 | 39 | 36 | 7 | 9 | 0.45 [IQR 0.22] | 1.65 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 7.08 [IQR 3.70] | 32.49 [IQR 13.38] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 1023 | 1015 | 44 | 7 | 9 | 2.23 [IQR 0.11] | 3.47 [IQR 0.36] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 5.45 [IQR 4.72] | 28.58 [IQR 10.90] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | Binds | Measures | Layouts | Inval | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.86 [IQR 0.47] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.89 [IQR 0.23] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 3.41 [IQR 0.59] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.22 [IQR 0.38] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.50 [IQR 0.32] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 3.21 [IQR 0.27] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 2.91 [IQR 0.18] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.83 [IQR 0.18] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.47 [IQR 0.22] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.96 [IQR 0.40] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 2.91 [IQR 0.70] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.16 [IQR 0.24] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 7 | 3.62 [IQR 0.14] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 3.29 [IQR 0.05] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 3 | 35 | 3.11 [IQR 0.02] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.48 [IQR 0.14] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 1 | 24 | 3.96 [IQR 0.38] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 2.99 [IQR 0.30] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 1 | 1 | 1 | 47 | 2.96 [IQR 0.67] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 0 | 2 | 2 | 97 | 2.68 [IQR 1.02] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 27 | 3 | 36 | 29 | 7.80 [IQR 1.94] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 5.50 [IQR 1.80] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 27 | 3 | 43 | 38 | 7.43 [IQR 0.15] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 24 | 27 | 36 | 21 | 4.76 [IQR 0.61] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 21 | 18 | 15 | 7 | 1.37 [IQR 0.35] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 2478 | 2484 | 2484 | 7 | 97.76 [IQR 36.90] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 433 | 433 | 19 | 7 | 17.28 [IQR 6.82] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 2478 | 2484 | 2484 | 7 | 99.75 [IQR 43.79] | N/A (host-jvm) | G/F/A/S |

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
| `drag-reversal` | `candidate` | 5 | 6.07 [IQR 0.38] | 11.03 [IQR 1.73] | 16.68 [IQR 1.42] | 0 | 0 | 10 | 10 | 11 | 88569.0 [IQR 231.0, 88137..90531] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 5.32 [IQR 0.93] | 10.70 [IQR 0.91] | 15.81 [IQR 14.59] | 0.0 [IQR 1.0, 0..1] | 0 | 10 | 10 | 10 | 87757.0 [IQR 44.0, 87417..88169] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 5.23 [IQR 0.53] | 10.19 [IQR 4.84] | 12.67 [IQR 3.64] | 0.0 [IQR 0.0, 0..1] | 0 | 11 | 11 | 11 | 88309.0 [IQR 702.0, 87754..88785] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.20 [IQR 0.67] | 10.86 [IQR 3.24] | 16.40 [IQR 0.58] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 88363.0 [IQR 540.0, 87792..88640] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 7.04 [IQR 0.38] | 13.08 [IQR 0.66] | 13.98 [IQR 0.67] | 0 | 0 | 21.0 [IQR 1.0, 18..22] | 18.0 [IQR 0.0, 15..19] | 23 | 87196.0 [IQR 156.0, 85469..87417] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 7.99 [IQR 4.16] | 11.12 [IQR 6.58] | 14.06 [IQR 1.43] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 86046.0 [IQR 121.0, 85838..86414] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 7.43 [IQR 3.45] | 12.94 [IQR 2.62] | 13.79 [IQR 3.01] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 14 | 15 | 87473.0 [IQR 2992.0, 84074..87754] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 7.57 [IQR 2.22] | 12.22 [IQR 1.53] | 13.71 [IQR 2.84] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 85729.0 [IQR 317.0, 85500..85920] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.74 [IQR 0.33] | 9.29 [IQR 2.51] | 10.68 [IQR 4.82] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 90260.0 [IQR 128.0, 89042..90308] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 6.21 [IQR 3.09] | 12.44 [IQR 4.99] | 12.85 [IQR 4.28] | 0 | 0 | 8 | 8 | 8 | 89552.0 [IQR 36.0, 89440..89621] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 5.16 [IQR 0.46] | 9.68 [IQR 1.13] | 13.28 [IQR 14.42] | 0.0 [IQR 1.0, 0..1] | 0 | 9 | 9 | 8 | 88719.0 [IQR 96.0, 88444..88840] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 8.23 [IQR 0.57] | 12.79 [IQR 2.97] | 13.19 [IQR 2.71] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 88547.0 [IQR 221.0, 87578..88822] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.21 [IQR 0.53] | 12.51 [IQR 1.14] | 14.10 [IQR 3.86] | 0.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 87049.0 [IQR 23.0, 86849..87333] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.55 [IQR 0.51] | 8.47 [IQR 0.31] | 16.81 [IQR 10.39] | 1.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 88320.0 [IQR 55.0, 87952..88396] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.07 [IQR 0.66] | 10.60 [IQR 4.26] | 12.86 [IQR 3.69] | 0 | 0 | 4 | 5 | 3 | 85077.0 [IQR 374.0, 83596..85269] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.34 [IQR 0.26] | 7.80 [IQR 1.11] | 11.63 [IQR 15.76] | 0.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 87234.0 [IQR 317.0, 85986..87710] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 5.33 [IQR 0.35] | 7.83 [IQR 0.20] | 15.03 [IQR 6.20] | 0.0 [IQR 1.0, 0..1] | 0 | 34 | 21 | 31 | 89927.0 [IQR 276.0, 88692..90150] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 5.19 [IQR 1.29] | 10.79 [IQR 2.87] | 12.95 [IQR 4.78] | 0.0 [IQR 1.0, 0..2] | 0 | 24 | 27 | 31 | 88988.0 [IQR 56.0, 88881..89321] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 5.26 [IQR 1.12] | 10.75 [IQR 3.35] | 13.21 [IQR 2.80] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 20 | 23 | 87257.0 [IQR 844.0, 86020..87621] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.67 [IQR 0.81] | 10.69 [IQR 0.47] | 16.77 [IQR 2.72] | 0.0 [IQR 1.0, 0..1] | 0 | 24 | 27 | 31 | 87304.0 [IQR 172.0, 87212..87490] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 5.15 [IQR 0.92] | 7.70 [IQR 0.39] | 12.11 [IQR 3.73] | 0 | 0 | 27 | 15 | 26 | 89625.0 [IQR 408.0, 89453..89901] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 5.17 [IQR 0.10] | 7.63 [IQR 1.00] | 16.59 [IQR 14.55] | 0.0 [IQR 1.0, 0..2] | 0 | 22 | 26 | 26 | 88658.0 [IQR 28.0, 88114..88770] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 6.34 [IQR 0.96] | 11.22 [IQR 1.10] | 13.73 [IQR 0.94] | 0 | 0 | 23 | 17 | 18 | 87249.0 [IQR 114.0, 87137..87276] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 6.76 [IQR 1.74] | 10.97 [IQR 2.13] | 15.64 [IQR 2.63] | 0.0 [IQR 1.0, 0..1] | 0 | 22 | 26 | 26 | 87039.0 [IQR 256.0, 86180..87308] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.62 [IQR 0.44] | 6.86 [IQR 1.53] | 6.86 [IQR 1.53] | 0 | 0 | 24 | 44 | 52 | 87521.0 [IQR 368.0, 86681..87762] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.26 [IQR 1.49] | 8.81 [IQR 10.27] | 8.81 [IQR 10.27] | 0.0 [IQR 0.0, 0..1] | 0 | 20 | 56 | 56 | 87350.0 [IQR 116.0, 87271..87486] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 6.00 [IQR 1.66] | 15.94 [IQR 15.77] | 15.94 [IQR 15.77] | 0.0 [IQR 1.0, 0..1] | 0 | 26 | 46 | 52 | 84925.0 [IQR 226.0, 83812..85208] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.77 [IQR 0.34] | 24.67 [IQR 16.86] | 24.67 [IQR 16.86] | 1.0 [IQR 1.0, 0..1] | 0 | 20 | 56 | 56 | 85530.0 [IQR 53.0, 85498..85606] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 6.02 [IQR 0.32] | 8.68 [IQR 0.59] | 9.96 [IQR 3.40] | 0.0 [IQR 0.0, 0..1] | 0 | 35 | 12 | 50 | 87852.0 [IQR 227.0, 87013..88091] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 8.60 [IQR 3.67] | 12.70 [IQR 1.02] | 14.88 [IQR 0.87] | 0 | 0 | 32 | 37 | 45 | 88757.0 [IQR 244.0, 88705..89021] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 5.80 [IQR 1.38] | 11.52 [IQR 1.02] | 23.48 [IQR 14.09] | 1.0 [IQR 0.0, 0..1] | 0 | 38.0 [IQR 0.0, 38..39] | 14.0 [IQR 0.0, 12..14] | 50 | 85243.0 [IQR 783.0, 84439..85296] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 9.06 [IQR 3.29] | 13.70 [IQR 0.59] | 26.80 [IQR 1.69] | 1.0 [IQR 0.0, 0..1] | 0 | 32 | 37 | 45 | 87156.0 [IQR 232.0, 86837..87221] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 6.39 [IQR 0.12] | 11.84 [IQR 1.01] | 15.79 [IQR 1.72] | 0.0 [IQR 1.0, 0..1] | 0 | 105 | 79 | 90 | 93059.0 [IQR 219.0, 91813..93119] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 6.30 [IQR 1.25] | 13.81 [IQR 2.14] | 17.06 [IQR 1.21] | 0 | 0 | 83 | 72 | 72 | 92485.0 [IQR 66.0, 92333..92596] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 6.35 [IQR 0.28] | 9.83 [IQR 0.46] | 20.41 [IQR 7.16] | 1.0 [IQR 1.0, 0..1] | 0 | 121 | 88 | 95 | 90304.0 [IQR 116.0, 90028..90320] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 6.53 [IQR 0.19] | 16.52 [IQR 4.99] | 20.42 [IQR 3.20] | 0.0 [IQR 0.0, 0..1] | 0 | 83 | 72 | 72 | 90444.0 [IQR 56.0, 89163..90528] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 6.86 [IQR 0.94] | 7.39 [IQR 0.99] | 7.39 [IQR 0.99] | 0 | 0 | 47 | 46 | 44 | 88426.0 [IQR 129.0, 88290..88566] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 26.31 [IQR 0.47] | 61.66 [IQR 20.06] | 61.66 [IQR 20.06] | 5.0 [IQR 1.0, 3..5] | 0 | 5876 | 5883 | 5883 | 94587.0 [IQR 84.0, 94366..94663] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 5.38 [IQR 0.92] | 28.21 [IQR 1.41] | 28.21 [IQR 1.41] | 1.0 [IQR 1.0, 0..2] | 0 | 1031 | 1023 | 50 | 87077.0 [IQR 48.0, 86846..87290] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 26.25 [IQR 0.18] | 41.50 [IQR 5.02] | 41.50 [IQR 5.02] | 4.0 [IQR 1.0, 3..5] | 0 | 5876 | 5883 | 5883 | 92406.0 [IQR 140.0, 92342..92521] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 4.80 [IQR 0.37] | 8.21 [IQR 2.70] | 10.63 [IQR 1.03] | 0 | 0 | 1 | 1 | 3 | 94946.0 [IQR 1371.0, 91581..96245] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.71 [IQR 0.13] | 7.22 [IQR 0.17] | 8.87 [IQR 3.41] | 0 | 0 | 2 | 2 | 2 | 94889.0 [IQR 2379.0, 92621..97181] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 4.45 [IQR 0.75] | 7.39 [IQR 1.33] | 12.16 [IQR 1.17] | 0 | 0 | 1 | 1 | 3 | 94154.0 [IQR 4187.0, 90776..98130] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.73 [IQR 0.11] | 7.24 [IQR 0.13] | 8.48 [IQR 0.75] | 0 | 0 | 2 | 2 | 2 | 94919.0 [IQR 4155.0, 91573..99070] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 5.43 [IQR 0.50] | 7.43 [IQR 1.36] | 10.05 [IQR 2.53] | 0 | 0 | 13 | 10 | 7 | 95663.0 [IQR 3627.0, 91993..99168] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.66 [IQR 0.34] | 7.15 [IQR 0.73] | 7.30 [IQR 1.15] | 0 | 0 | 8 | 7 | 7 | 96647.0 [IQR 4004.0, 92933..97608] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 4.77 [IQR 0.32] | 7.14 [IQR 0.90] | 10.09 [IQR 1.10] | 0 | 0 | 6 | 4 | 7 | 94865.0 [IQR 2180.0, 91184..97462] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.28 [IQR 0.52] | 6.64 [IQR 0.10] | 7.84 [IQR 1.76] | 0 | 0 | 8 | 7 | 7 | 95721.0 [IQR 3576.0, 92235..96940] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 5.50 [IQR 0.31] | 8.90 [IQR 2.78] | 8.90 [IQR 2.78] | 0 | 0 | 0 | 0 | 0 | 95974.0 [IQR 3081.0, 92659..98884] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 5.10 [IQR 0.27] | 7.20 [IQR 0.39] | 9.98 [IQR 1.07] | 0 | 0 | 0 | 0 | 0 | 96762.0 [IQR 3097.0, 93531..99676] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 5.33 [IQR 0.57] | 8.79 [IQR 0.51] | 8.79 [IQR 0.51] | 0 | 0 | 0 | 0 | 0 | 95443.0 [IQR 3241.0, 91769..98398] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.82 [IQR 0.56] | 7.68 [IQR 0.78] | 8.35 [IQR 0.64] | 0 | 0 | 0 | 0 | 0 | 96255.0 [IQR 3318.0, 92813..97043] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.32 [IQR 0.44] | 10.51 [IQR 0.64] | 12.71 [IQR 0.25] | 0 | 0 | 1 | 1 | 1 | 97003.0 [IQR 1034.0, 91717..97981] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.50 [IQR 0.09] | 6.15 [IQR 0.28] | 7.64 [IQR 2.58] | 0 | 0 | 1 | 2 | 2 | 97042.0 [IQR 1932.0, 95067..98514] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.15 [IQR 0.19] | 8.71 [IQR 1.35] | 11.71 [IQR 0.79] | 0 | 0 | 1 | 2 | 1 | 93868.0 [IQR 970.0, 89142..94951] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.56 [IQR 0.25] | 6.55 [IQR 0.26] | 9.29 [IQR 1.18] | 0 | 0 | 1 | 2 | 2 | 93726.0 [IQR 1816.0, 92044..95583] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 5.42 [IQR 0.16] | 7.68 [IQR 0.63] | 8.60 [IQR 0.08] | 0 | 0 | 19 | 5 | 9 | 100153.0 [IQR 2199.0, 95095..102253] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 5.07 [IQR 0.24] | 8.57 [IQR 0.78] | 9.78 [IQR 1.87] | 0 | 0 | 9 | 12 | 12 | 100153.0 [IQR 3636.0, 96587..103297] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.97 [IQR 0.47] | 7.62 [IQR 0.85] | 10.20 [IQR 1.91] | 0 | 0 | 8 | 4 | 9 | 95596.0 [IQR 2137.0, 90828..97663] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.18 [IQR 0.26] | 7.55 [IQR 0.54] | 9.81 [IQR 0.46] | 0 | 0 | 9 | 12 | 12 | 96880.0 [IQR 4687.0, 91992..98715] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 5.13 [IQR 0.91] | 7.46 [IQR 0.27] | 9.94 [IQR 1.14] | 0 | 0 | 17 | 3 | 7 | 96872.0 [IQR 2157.0, 92592..98991] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.69 [IQR 0.37] | 7.31 [IQR 0.08] | 9.00 [IQR 0.55] | 0 | 0 | 11 | 16 | 16 | 96099.0 [IQR 2197.0, 93652..99999] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 4.87 [IQR 0.28] | 7.50 [IQR 0.63] | 9.29 [IQR 1.82] | 0 | 0 | 11 | 5 | 8 | 94561.0 [IQR 2240.0, 90121..96475] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.98 [IQR 0.07] | 7.86 [IQR 0.42] | 8.25 [IQR 1.26] | 0 | 0 | 11 | 16 | 16 | 93695.0 [IQR 2124.0, 91309..97471] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 5.61 [IQR 0.64] | 7.26 [IQR 0.23] | 7.26 [IQR 0.23] | 0 | 0 | 6 | 36 | 36 | 99546.0 [IQR 5742.0, 90694..102668] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 5.69 [IQR 0.17] | 7.23 [IQR 2.70] | 7.23 [IQR 2.70] | 0 | 0 | 4 | 40 | 40 | 100031.0 [IQR 6138.0, 94129..101220] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 5.24 [IQR 0.87] | 7.22 [IQR 0.73] | 7.22 [IQR 0.73] | 0 | 0 | 6 | 36 | 36 | 96686.0 [IQR 3449.0, 87950..99835] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.60 [IQR 0.59] | 7.67 [IQR 0.61] | 7.67 [IQR 0.61] | 0 | 0 | 4 | 40 | 40 | 97211.0 [IQR 5306.0, 91412..100723] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 5.36 [IQR 0.24] | 8.07 [IQR 0.35] | 8.73 [IQR 1.61] | 0 | 0 | 27 | 3 | 36 | 96308.0 [IQR 3704.0, 92658..99778] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 5.71 [IQR 0.53] | 8.16 [IQR 0.48] | 8.98 [IQR 1.34] | 0 | 0 | 24 | 27 | 36 | 97332.0 [IQR 3750.0, 93574..100806] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 5.31 [IQR 0.21] | 7.76 [IQR 0.55] | 9.14 [IQR 1.08] | 0 | 0 | 31 | 3 | 43 | 93870.0 [IQR 3582.0, 90244..97410] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.49 [IQR 0.38] | 7.78 [IQR 0.61] | 8.36 [IQR 0.31] | 0 | 0 | 24 | 27 | 36 | 94782.0 [IQR 3517.0, 91056..95670] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 6.34 [IQR 0.44] | 10.58 [IQR 1.02] | 10.91 [IQR 2.30] | 0.0 [IQR 0.0, 0..1] | 0 | 83 | 56 | 72 | 110156.0 [IQR 12321.0, 97868..122377] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 5.29 [IQR 0.05] | 9.92 [IQR 1.26] | 13.31 [IQR 4.08] | 0 | 0 | 53 | 47 | 47 | 111955.0 [IQR 9618.0, 100684..115590] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 5.95 [IQR 0.25] | 8.92 [IQR 0.82] | 10.39 [IQR 0.91] | 0 | 0 | 104 | 57 | 89 | 106185.0 [IQR 12661.0, 93595..118588] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.71 [IQR 0.70] | 9.63 [IQR 3.03] | 11.39 [IQR 1.39] | 0 | 0 | 53 | 47 | 47 | 108092.0 [IQR 9794.0, 96312..111641] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 6.30 [IQR 1.18] | 8.27 [IQR 1.15] | 8.27 [IQR 1.15] | 0 | 0 | 42 | 40 | 37 | 103657.0 [IQR 20822.0, 100859..124415] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 27.90 [IQR 0.99] | 34.05 [IQR 8.20] | 34.05 [IQR 8.20] | 4.0 [IQR 1.0, 4..5] | 0 | 5868 | 5877 | 5877 | 122382.0 [IQR 8873.0, 110793..132775] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.74 [IQR 0.22] | 21.75 [IQR 1.42] | 21.75 [IQR 1.42] | 1 | 0 | 1023 | 1017 | 44 | 101339.0 [IQR 20270.0, 96571..122169] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 27.74 [IQR 0.90] | 45.24 [IQR 3.56] | 45.24 [IQR 3.56] | 5.0 [IQR 0.0, 4..5] | 0 | 5868 | 5877 | 5877 | 117909.0 [IQR 8906.0, 108469..131358] | G/F/A/S |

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
| `drag-reversal` | `candidate` | 5 | 4.47 [IQR 0.10] | 7.25 [IQR 1.90] | 13.23 [IQR 0.63] | 0 | 0 | 10 | 10 | 11 | 89160.0 [IQR 107.0, 89125..89276] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.07 [IQR 0.04] | 5.42 [IQR 0.26] | 13.47 [IQR 0.24] | 0 | 0 | 10 | 10 | 10 | 88577.0 [IQR 59.0, 88485..88889] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 4.43 [IQR 0.46] | 5.92 [IQR 1.22] | 15.76 [IQR 4.64] | 0 | 0 | 11 | 11 | 11 | 88527.0 [IQR 59.0, 88171..88593] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.09 [IQR 0.30] | 5.81 [IQR 0.18] | 17.79 [IQR 7.62] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 88727.0 [IQR 172.0, 88405..88846] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.63 [IQR 0.26] | 6.42 [IQR 0.41] | 18.13 [IQR 3.92] | 0 | 0 | 22 | 19 | 23 | 90316.0 [IQR 325.0, 89480..90957] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.47 [IQR 0.07] | 6.49 [IQR 0.69] | 12.85 [IQR 1.23] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 88878.0 [IQR 25.0, 88834..88890] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 4.40 [IQR 0.17] | 6.53 [IQR 0.35] | 13.09 [IQR 6.20] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 14 | 15 | 88519.0 [IQR 256.0, 88226..88559] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.07 [IQR 0.63] | 5.90 [IQR 1.08] | 14.22 [IQR 4.23] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 88451.0 [IQR 179.0, 88395..88661] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.20 [IQR 0.09] | 8.54 [IQR 0.56] | 8.60 [IQR 0.21] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 90486.0 [IQR 328.0, 89034..90722] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.31 [IQR 0.50] | 8.08 [IQR 1.20] | 15.23 [IQR 2.18] | 0 | 0 | 8 | 8 | 8 | 89778.0 [IQR 243.0, 89540..90058] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 4.17 [IQR 0.24] | 6.44 [IQR 0.75] | 6.44 [IQR 0.75] | 0 | 0 | 9 | 9 | 8 | 89461.0 [IQR 80.0, 89273..89486] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.09 [IQR 0.43] | 9.57 [IQR 3.25] | 15.31 [IQR 6.08] | 0.0 [IQR 0.0, 0..1] | 0 | 8 | 8 | 8 | 89581.0 [IQR 295.0, 89319..89757] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.12 [IQR 0.15] | 10.04 [IQR 4.39] | 13.23 [IQR 4.88] | 0.0 [IQR 0.0, 0..1] | 0 | 3 | 3 | 3 | 87170.0 [IQR 131.0, 86324..87514] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.86 [IQR 0.22] | 5.30 [IQR 0.25] | 14.24 [IQR 5.75] | 0.0 [IQR 1.0, 0..2] | 0 | 3 | 3 | 3 | 88508.0 [IQR 66.0, 88409..88557] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 4.11 [IQR 0.39] | 5.90 [IQR 0.42] | 16.09 [IQR 2.37] | 0.0 [IQR 0.0, 0..1] | 0 | 4 | 5 | 3 | 88024.0 [IQR 94.0, 87974..88234] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.93 [IQR 0.14] | 5.73 [IQR 0.31] | 11.97 [IQR 3.92] | 0.0 [IQR 0.0, 0..1] | 0 | 3 | 3 | 3 | 88139.0 [IQR 142.0, 87992..88523] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.54 [IQR 0.29] | 5.99 [IQR 0.27] | 10.14 [IQR 11.93] | 0.0 [IQR 1.0, 0..1] | 0 | 33 | 21 | 31 | 89843.0 [IQR 169.0, 89671..90015] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.31 [IQR 0.47] | 6.47 [IQR 0.20] | 13.86 [IQR 2.40] | 0 | 0 | 24 | 27 | 31 | 89015.0 [IQR 48.0, 88907..89104] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.39 [IQR 0.33] | 5.80 [IQR 1.09] | 12.76 [IQR 0.37] | 0 | 0 | 24 | 20.0 [IQR 0.0, 20..21] | 23 | 89045.0 [IQR 129.0, 88496..89275] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.49 [IQR 0.36] | 6.88 [IQR 2.58] | 13.51 [IQR 1.31] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 27 | 31 | 88698.0 [IQR 73.0, 88602..88801] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.25 [IQR 0.14] | 5.91 [IQR 0.52] | 6.48 [IQR 1.06] | 0.0 [IQR 0.0, 0..1] | 0 | 27.0 [IQR 1.0, 27..28] | 15 | 26 | 89774.0 [IQR 457.0, 89523..90122] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.28 [IQR 0.27] | 6.52 [IQR 0.64] | 15.94 [IQR 6.29] | 0.0 [IQR 0.0, 0..1] | 0 | 22 | 26 | 26 | 88930.0 [IQR 208.0, 88827..89314] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 4.60 [IQR 0.19] | 6.18 [IQR 0.24] | 13.10 [IQR 4.39] | 0 | 0 | 23 | 17 | 18 | 88309.0 [IQR 19.0, 88108..88526] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.40 [IQR 0.38] | 6.18 [IQR 0.65] | 15.12 [IQR 0.23] | 0 | 0 | 22 | 26 | 26 | 88093.0 [IQR 188.0, 87741..88201] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.60 [IQR 0.33] | 15.45 [IQR 2.08] | 15.45 [IQR 2.08] | 0 | 0 | 24 | 44 | 52 | 87530.0 [IQR 105.0, 87370..87622] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.46 [IQR 0.21] | 16.20 [IQR 1.32] | 16.20 [IQR 1.32] | 0 | 0 | 20 | 56 | 56 | 87411.0 [IQR 249.0, 87327..87643] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 4.86 [IQR 0.11] | 18.26 [IQR 5.51] | 18.26 [IQR 5.51] | 0.0 [IQR 0.0, 0..1] | 0 | 26 | 46 | 52 | 85798.0 [IQR 76.0, 85370..86110] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.28 [IQR 0.41] | 13.27 [IQR 3.53] | 13.27 [IQR 3.53] | 0 | 0 | 20 | 56 | 56 | 86393.0 [IQR 123.0, 86341..86477] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.46 [IQR 0.06] | 5.62 [IQR 0.93] | 5.91 [IQR 1.78] | 0 | 0 | 35 | 12 | 50 | 87841.0 [IQR 40.0, 87753..87849] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.35 [IQR 0.45] | 10.30 [IQR 4.02] | 15.49 [IQR 1.92] | 0 | 0 | 32 | 37 | 45 | 89038.0 [IQR 117.0, 88838..89230] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 4.49 [IQR 0.47] | 8.29 [IQR 3.09] | 15.01 [IQR 3.02] | 0 | 0 | 38.0 [IQR 1.0, 37..38] | 14.0 [IQR 1.0, 13..14] | 50 | 86111.0 [IQR 72.0, 85819..86199] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.49 [IQR 0.37] | 7.74 [IQR 8.60] | 20.88 [IQR 3.48] | 0.0 [IQR 1.0, 0..1] | 0 | 32 | 37 | 45 | 88068.0 [IQR 60.0, 87924..88088] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 4.96 [IQR 0.28] | 9.08 [IQR 0.71] | 12.81 [IQR 0.52] | 0 | 0 | 105 | 79 | 90 | 92229.0 [IQR 109.0, 92154..92478] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.85 [IQR 0.50] | 8.87 [IQR 0.45] | 9.63 [IQR 1.08] | 0 | 0 | 83 | 72 | 72 | 91851.0 [IQR 196.0, 91655..91919] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 4.81 [IQR 0.10] | 7.47 [IQR 0.29] | 10.43 [IQR 1.50] | 0 | 0 | 121 | 88 | 95 | 90608.0 [IQR 72.0, 90536..91096] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.72 [IQR 0.12] | 8.97 [IQR 0.17] | 8.97 [IQR 0.80] | 0 | 0 | 83 | 72 | 72 | 90921.0 [IQR 108.0, 90874..91093] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.77 [IQR 0.17] | 5.95 [IQR 0.54] | 5.95 [IQR 0.54] | 0 | 0 | 47 | 46 | 44 | 87728.0 [IQR 184.0, 87363..87848] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.16 [IQR 0.40] | 48.93 [IQR 4.21] | 48.93 [IQR 4.21] | 4.0 [IQR 1.0, 3..6] | 0 | 5876 | 5883 | 5883 | 93850.0 [IQR 75.0, 93789..93937] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 4.41 [IQR 0.64] | 28.73 [IQR 2.77] | 28.73 [IQR 2.77] | 1.0 [IQR 1.0, 1..2] | 0 | 1030.0 [IQR 0.0, 1030..1031] | 1024.0 [IQR 0.0, 1023..1024] | 50 | 87903.0 [IQR 368.0, 87711..88387] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 25.14 [IQR 3.25] | 45.22 [IQR 2.90] | 45.22 [IQR 2.90] | 4.0 [IQR 1.0, 4..5] | 0 | 5876 | 5883 | 5883 | 92986.0 [IQR 192.0, 92936..93180] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 4.47 [IQR 0.37] | 5.75 [IQR 0.53] | 6.61 [IQR 1.94] | 0 | 0 | 1 | 1 | 3 | 95490.0 [IQR 3296.0, 92106..98810] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.03 [IQR 0.22] | 5.56 [IQR 0.43] | 6.03 [IQR 0.95] | 0 | 0 | 2 | 2 | 2 | 96665.0 [IQR 3472.0, 93144..97333] | G/F/A/S |
| `drag-reversal` | `baseline-3.0.0` | 5 | 4.14 [IQR 0.15] | 5.33 [IQR 0.14] | 5.95 [IQR 0.30] | 0 | 0 | 1 | 1 | 3 | 95119.0 [IQR 3220.0, 91573..98298] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.43 [IQR 0.52] | 5.56 [IQR 0.82] | 6.40 [IQR 1.12] | 0 | 0 | 2 | 2 | 2 | 95963.0 [IQR 3298.0, 92653..96784] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.48 [IQR 0.43] | 5.80 [IQR 0.27] | 9.41 [IQR 1.06] | 0 | 0 | 13 | 9 | 7 | 99821.0 [IQR 6527.0, 93679..103713] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.50 [IQR 0.14] | 6.03 [IQR 0.52] | 9.27 [IQR 5.16] | 0 | 0 | 8 | 7 | 7 | 101039.0 [IQR 7090.0, 94795..104657] | G/F/A/S |
| `fling-snap` | `baseline-3.0.0` | 5 | 4.32 [IQR 0.37] | 5.58 [IQR 0.37] | 6.39 [IQR 1.02] | 0 | 0 | 6 | 4 | 7 | 95514.0 [IQR 5956.0, 91676..101621] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.24 [IQR 0.44] | 6.26 [IQR 1.52] | 6.73 [IQR 0.92] | 0 | 0 | 8 | 7 | 7 | 96358.0 [IQR 3670.0, 92680..99840] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.54 [IQR 0.19] | 6.28 [IQR 1.17] | 6.28 [IQR 1.17] | 0 | 0 | 0 | 0 | 0 | 95969.0 [IQR 2962.0, 92829..99111] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.46 [IQR 0.17] | 6.05 [IQR 0.81] | 6.86 [IQR 1.02] | 0 | 0 | 0 | 0 | 0 | 96770.0 [IQR 3258.0, 93637..99663] | G/F/A/S |
| `edge-stretch` | `baseline-3.0.0` | 5 | 4.37 [IQR 0.05] | 6.00 [IQR 0.37] | 6.00 [IQR 0.37] | 0 | 0 | 0 | 0 | 0 | 95317.0 [IQR 5205.0, 92205..100894] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.14 [IQR 0.14] | 5.34 [IQR 0.41] | 5.62 [IQR 0.32] | 0 | 0 | 0 | 0 | 0 | 96215.0 [IQR 3270.0, 93033..101662] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3.91 [IQR 0.46] | 5.96 [IQR 0.99] | 6.71 [IQR 1.40] | 0 | 0 | 1 | 1 | 1 | 95044.0 [IQR 1444.0, 91973..96006] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.66 [IQR 0.20] | 5.05 [IQR 0.35] | 5.90 [IQR 0.56] | 0 | 0 | 1 | 2 | 2 | 95030.0 [IQR 2262.0, 92640..96662] | G/F/A/S |
| `paged-release` | `baseline-3.0.0` | 5 | 3.64 [IQR 0.39] | 5.22 [IQR 0.37] | 7.83 [IQR 1.78] | 0 | 0 | 1 | 2 | 1 | 93714.0 [IQR 854.0, 90993..94372] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-3.0.0 pair)` | 5 | 3.71 [IQR 0.03] | 5.34 [IQR 0.18] | 5.85 [IQR 0.10] | 0 | 0 | 1 | 2 | 2 | 93428.0 [IQR 1788.0, 91616..94972] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.70 [IQR 0.26] | 6.36 [IQR 0.60] | 7.45 [IQR 0.43] | 0 | 0 | 18.0 [IQR 0.0, 18..19] | 5.0 [IQR 0.0, 5..6] | 9 | 100212.0 [IQR 4910.0, 93065..104928] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.49 [IQR 0.23] | 5.68 [IQR 0.81] | 8.95 [IQR 1.20] | 0 | 0 | 9 | 12 | 12 | 101388.0 [IQR 7363.0, 94253..102971] | G/F/A/S |
| `parallax-continuous` | `baseline-3.0.0` | 5 | 4.44 [IQR 0.45] | 6.05 [IQR 1.46] | 8.41 [IQR 1.29] | 0 | 0 | 8 | 4 | 9 | 97286.0 [IQR 7044.0, 92430..104278] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.58 [IQR 0.26] | 6.06 [IQR 0.32] | 8.38 [IQR 1.19] | 0 | 0 | 9 | 12 | 12 | 100707.0 [IQR 7025.0, 93702..102436] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.07 [IQR 0.05] | 5.38 [IQR 0.08] | 6.29 [IQR 0.79] | 0 | 0 | 17 | 3 | 7 | 97167.0 [IQR 4323.0, 92824..101315] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.13 [IQR 0.05] | 5.67 [IQR 0.45] | 8.26 [IQR 2.24] | 0 | 0 | 11 | 16 | 16 | 98163.0 [IQR 4251.0, 93888..99417] | G/F/A/S |
| `scene-handoff` | `baseline-3.0.0` | 5 | 4.16 [IQR 0.15] | 5.61 [IQR 0.72] | 6.71 [IQR 1.51] | 0 | 0 | 11.0 [IQR 2.0, 11..13] | 5.0 [IQR 2.0, 5..7] | 8.0 [IQR 1.0, 8..9] | 95640.0 [IQR 2445.0, 91542..98667] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.16 [IQR 0.24] | 5.53 [IQR 0.57] | 6.44 [IQR 1.73] | 0 | 0 | 11 | 16 | 16 | 96632.0 [IQR 4170.0, 92458..98097] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.22 [IQR 1.36] | 5.43 [IQR 0.83] | 5.43 [IQR 0.83] | 0 | 0 | 6 | 36 | 36 | 98109.0 [IQR 2569.0, 90963..102962] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.99 [IQR 0.15] | 5.86 [IQR 0.14] | 5.86 [IQR 0.14] | 0 | 0 | 4 | 40 | 40 | 100129.0 [IQR 6012.0, 93953..104430] | G/F/A/S |
| `resize-lane-boundary` | `baseline-3.0.0` | 5 | 5.03 [IQR 0.43] | 6.38 [IQR 1.14] | 6.38 [IQR 1.14] | 0 | 0 | 6 | 36 | 36 | 97709.0 [IQR 1545.0, 88736..100958] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-3.0.0 pair)` | 5 | 5.03 [IQR 0.67] | 6.81 [IQR 0.87] | 6.81 [IQR 0.87] | 0 | 0 | 4 | 40 | 40 | 96885.0 [IQR 4532.0, 92002..102298] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.47 [IQR 0.73] | 6.79 [IQR 1.44] | 7.81 [IQR 0.15] | 0 | 0 | 27 | 3 | 36 | 96941.0 [IQR 4169.0, 92745..102958] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.58 [IQR 0.34] | 6.13 [IQR 0.77] | 6.76 [IQR 2.20] | 0 | 0 | 24 | 27 | 36 | 100001.0 [IQR 6118.0, 93765..103858] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-3.0.0` | 5 | 4.26 [IQR 0.12] | 6.32 [IQR 0.83] | 6.40 [IQR 1.43] | 0 | 0 | 31 | 3 | 43 | 94707.0 [IQR 3638.0, 91127..98273] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.51 [IQR 0.12] | 6.11 [IQR 0.32] | 6.64 [IQR 1.46] | 0 | 0 | 24 | 27 | 36 | 95619.0 [IQR 3570.0, 92099..99149] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 5.35 [IQR 0.06] | 8.40 [IQR 0.64] | 8.87 [IQR 0.83] | 0 | 0 | 83 | 51 | 72 | 111399.0 [IQR 12854.0, 99257..123753] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.77 [IQR 0.21] | 8.44 [IQR 1.95] | 11.92 [IQR 1.94] | 0 | 0 | 53 | 47 | 47 | 114813.0 [IQR 12849.0, 101912..126333] | G/F/A/S |
| `nested-carousels` | `baseline-3.0.0` | 5 | 4.83 [IQR 0.04] | 7.59 [IQR 0.57] | 8.66 [IQR 0.12] | 0 | 0 | 104 | 57 | 89 | 108003.0 [IQR 12469.0, 95826..123353] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.73 [IQR 0.19] | 8.04 [IQR 0.78] | 11.83 [IQR 2.93] | 0 | 0 | 53 | 47 | 47 | 111158.0 [IQR 12362.0, 98866..126345] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.38 [IQR 0.55] | 5.04 [IQR 0.38] | 5.04 [IQR 0.38] | 0 | 0 | 42 | 40 | 37 | 102542.0 [IQR 18248.0, 97686..120706] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.61 [IQR 0.25] | 54.19 [IQR 4.12] | 54.19 [IQR 4.12] | 6.0 [IQR 0.0, 5..6] | 0 | 5868 | 5877 | 5877 | 118706.0 [IQR 8914.0, 107532..129014] | G/F/A/S |
| `variable-height-jump` | `baseline-3.0.0` | 5 | 5.07 [IQR 0.26] | 22.11 [IQR 3.20] | 22.11 [IQR 3.20] | 1.0 [IQR 0.0, 0..1] | 0 | 1023 | 1017 | 44 | 104795.0 [IQR 18189.0, 97437..123444] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-3.0.0 pair)` | 5 | 25.64 [IQR 3.25] | 45.35 [IQR 9.77] | 45.35 [IQR 9.77] | 6.0 [IQR 0.0, 4..6] | 0 | 5868 | 5877 | 5877 | 119526.0 [IQR 8625.0, 109674..135004] | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Binds | Measures | PSS KiB | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 4.64 [IQR 0.12] | 6.32 [IQR 0.20] | 8.30 [IQR 0.32] | 0 | 1 | 1 | 131164.0 [IQR 19669.0, 113499..137151] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 4.68 [IQR 0.14] | 5.99 [IQR 0.13] | 7.84 [IQR 2.76] | 0 | 2 | 2 | 133065.0 [IQR 6117.0, 114667..138983] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-3.0.0` | 5 | 4.34 [IQR 0.32] | 6.04 [IQR 0.25] | 6.66 [IQR 0.37] | 0 | 1 | 1 | 136945.0 [IQR 26752.0, 113279..140623] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.42 [IQR 0.25] | 5.85 [IQR 0.48] | 6.13 [IQR 0.15] | 0 | 2 | 2 | 138844.0 [IQR 4039.0, 113711..142583] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.44 [IQR 0.14] | 6.37 [IQR 0.88] | 6.92 [IQR 1.09] | 0 | 1 | 1 | 112296.0 [IQR 2137.0, 110699..114172] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.45 [IQR 0.27] | 5.71 [IQR 0.13] | 6.47 [IQR 0.75] | 0 | 2 | 2 | 112044.0 [IQR 1544.0, 110543..112876] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 4.34 [IQR 0.57] | 5.86 [IQR 0.33] | 6.44 [IQR 0.31] | 0 | 1 | 1 | 112776.0 [IQR 2564.0, 111256..114632] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.50 [IQR 0.21] | 5.70 [IQR 0.47] | 7.53 [IQR 1.72] | 0 | 2 | 2 | 113396.0 [IQR 1772.0, 111884..115336] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 4.45 [IQR 0.16] | 5.77 [IQR 0.32] | 7.22 [IQR 1.94] | 0 | 1 | 1 | 112228.0 [IQR 813.0, 111644..114184] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 4.45 [IQR 0.33] | 5.66 [IQR 0.20] | 6.86 [IQR 2.87] | 0 | 2 | 2 | 112454.0 [IQR 1808.0, 111020..113248] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 4.57 [IQR 0.15] | 6.05 [IQR 0.08] | 6.15 [IQR 1.20] | 0 | 1.0 [IQR 0.0, 1..2] | 1.0 [IQR 0.0, 1..2] | 112164.0 [IQR 2160.0, 109874..112898] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.51 [IQR 0.25] | 5.74 [IQR 0.58] | 6.78 [IQR 1.35] | 0 | 2 | 2 | 111370.0 [IQR 636.0, 109750..111762] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 4.63 [IQR 0.18] | 6.11 [IQR 0.30] | 6.68 [IQR 1.30] | 0 | 1 | 1 | 117571.0 [IQR 3125.0, 115403..120980] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 4.41 [IQR 0.17] | 5.88 [IQR 0.31] | 8.00 [IQR 1.51] | 0 | 2 | 2 | 116527.0 [IQR 2541.0, 112095..119243] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 4.68 [IQR 0.34] | 6.07 [IQR 0.25] | 6.90 [IQR 0.57] | 0 | 1 | 1 | 116511.0 [IQR 3276.0, 114543..119943] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.48 [IQR 0.08] | 5.96 [IQR 0.25] | 6.79 [IQR 1.11] | 0 | 2 | 2 | 117039.0 [IQR 2164.0, 115187..121031] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 3.58 [IQR 0.17] | 5.26 [IQR 0.19] | 8.36 [IQR 0.79] | 0 | 1 | 1 | 110369.0 [IQR 1582.0, 108905..112790] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 3.79 [IQR 0.26] | 5.33 [IQR 0.70] | 6.43 [IQR 1.89] | 0 | 1 | 2 | 110941.0 [IQR 3514.0, 109097..113522] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-3.0.0` | 5 | 4.10 [IQR 0.22] | 5.85 [IQR 0.64] | 7.45 [IQR 0.74] | 0 | 1 | 1 | 112363.0 [IQR 636.0, 111715..113215] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.07 [IQR 0.16] | 5.53 [IQR 0.19] | 6.78 [IQR 1.08] | 0 | 1 | 2 | 112371.0 [IQR 872.0, 111731..113191] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.63 [IQR 0.04] | 6.51 [IQR 1.74] | 6.60 [IQR 1.95] | 0 | 27 | 13.0 [IQR 0.0, 13..14] | 113268.0 [IQR 868.0, 110083..113768] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.67 [IQR 0.29] | 6.06 [IQR 0.54] | 7.59 [IQR 0.47] | 0 | 24 | 27 | 112684.0 [IQR 2644.0, 110968..114728] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-3.0.0` | 5 | 4.79 [IQR 0.15] | 5.95 [IQR 0.33] | 7.03 [IQR 1.41] | 0 | 31 | 26.0 [IQR 0.0, 24..26] | 116285.0 [IQR 908.0, 112756..116785] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-3.0.0 pair)` | 5 | 4.66 [IQR 0.07] | 6.74 [IQR 0.50] | 7.24 [IQR 0.11] | 0 | 24 | 27 | 115661.0 [IQR 3156.0, 113697..117993] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 4.54 [IQR 0.28] | 5.81 [IQR 0.08] | 5.81 [IQR 0.08] | 0 | 21 | 19 | 124158.0 [IQR 27637.0, 115192..149623] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 37.63 [IQR 0.26] | 65.35 [IQR 4.05] | 65.35 [IQR 4.05] | 6 | 2478 | 2484 | 152444.0 [IQR 34364.0, 148563..220766] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-3.0.0` | 5 | 4.50 [IQR 0.46] | 32.71 [IQR 7.54] | 32.71 [IQR 7.54] | 1 | 433 | 433 | 156355.0 [IQR 7824.0, 122005..164551] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-3.0.0 pair)` | 5 | 38.01 [IQR 0.38] | 69.43 [IQR 2.13] | 69.43 [IQR 2.13] | 6 | 2478 | 2484 | 158675.0 [IQR 43124.0, 147575..195609] | G/F/A/S |
