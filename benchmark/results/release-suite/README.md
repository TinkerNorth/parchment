# Parchment Release Benchmark Suite Summary

## Capture Environments & Hardware Status

| Environment Slot | Status | Samples | Details |
| --- | --- | ---: | --- |
| host-jvm (Robolectric) | **CAPTURED** | 540 | Robolectric API 36 (robolectric); deterministic work counts & host wall timings only (no Android FrameMetrics/PSS) |
| emulator (CI deterministic, animationScale=0.0) | **PENDING** | 0 | Deterministic CI emulator suite (animationScale=0.0) not captured in this input |
| emulator (real-motion, animationScale=1.0) | **PENDING** | 0 | Real-motion emulator suite (animationScale=1.0) not captured in this input |
| physical-hardware (60 Hz) | **PENDING** | 0 | No physical 60 Hz Android device attached / captured |
| physical-hardware (120 Hz) | **PENDING** | 0 | No physical 120 Hz Android device attached / captured |

## Validation & Methodology Checks

- Records validated: **540**
- Schema, hardware honesty, counterbalanced order & parity valid: **PASS**
- Expected capability notes (20):
  - record[390]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[393]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[394]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[397]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[398]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[400]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[403]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[404]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[407]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[408]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[480]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[483]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[484]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[487]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[488]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[510]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[513]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[514]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[517]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[518]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)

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
| `drag-reversal` | `candidate` | 5 | 11 | 11 | 11 | 36 | 10 | 0.72 [IQR 0.01] | 18.35 [IQR 1.83] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 0.77 [IQR 0.21] | 17.78 [IQR 5.01] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-2.4.0` | 5 | 11 | 11 | 11 | 49 | 10 | 1.17 [IQR 0.24] | 25.79 [IQR 3.87] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-2.4.0 pair)` | 5 | 9 | 10 | 10 | 52 | 9 | 1.26 [IQR 0.52] | 21.18 [IQR 8.17] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 23 | 12 | 22 | 69 | 11 | 14.19 [IQR 1.34] | 14.24 [IQR 1.34] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 20.83 [IQR 4.52] | 20.88 [IQR 4.53] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-2.4.0` | 5 | 23 | 12 | 22 | 105 | 11 | 16.89 [IQR 1.35] | 16.98 [IQR 1.34] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-2.4.0 pair)` | 5 | 22 | 22 | 22 | 110 | 16 | 27.79 [IQR 2.69] | 27.87 [IQR 2.69] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 9 | 9 | 8 | 19 | 8 | 0.38 [IQR 0.08] | 2.95 [IQR 0.61] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.42 [IQR 0.24] | 2.85 [IQR 0.23] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-2.4.0` | 5 | 9 | 9 | 8 | 23 | 8 | 0.27 [IQR 0.14] | 2.22 [IQR 0.21] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-2.4.0 pair)` | 5 | 8 | 8 | 8 | 30 | 8 | 0.39 [IQR 0.13] | 2.64 [IQR 0.44] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4 | 4 | 3 | 48 | 3 | 0.38 [IQR 0.14] | 7.35 [IQR 1.79] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.43 [IQR 0.07] | 8.30 [IQR 1.37] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-2.4.0` | 5 | 4 | 4 | 3 | 53 | 3 | 0.46 [IQR 0.12] | 8.65 [IQR 0.64] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-2.4.0 pair)` | 5 | 2 | 3 | 3 | 97 | 2 | 0.45 [IQR 0.15] | 8.78 [IQR 0.70] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 24 | 20 | 23 | 99 | 19 | 0.92 [IQR 0.12] | 12.43 [IQR 0.68] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 0.67 [IQR 0.31] | 9.78 [IQR 1.25] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-2.4.0` | 5 | 24 | 20 | 23 | 134 | 19 | 0.89 [IQR 0.15] | 14.16 [IQR 1.47] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-2.4.0 pair)` | 5 | 24 | 27 | 31 | 98 | 19 | 1.00 [IQR 0.18] | 12.31 [IQR 1.53] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 23 | 15 | 18 | 75 | 14 | 0.40 [IQR 0.15] | 7.34 [IQR 1.84] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.68 [IQR 0.13] | 8.96 [IQR 0.53] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-2.4.0` | 5 | 23 | 15 | 18 | 113 | 14 | 0.59 [IQR 0.25] | 10.61 [IQR 0.67] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-2.4.0 pair)` | 5 | 22 | 26 | 26 | 74 | 15 | 0.62 [IQR 0.18] | 9.57 [IQR 0.45] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 26 | 46 | 52 | 8 | 12 | 3.45 [IQR 1.41] | 8.24 [IQR 1.96] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.54 [IQR 0.24] | 3.97 [IQR 0.22] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-2.4.0` | 5 | 108 | 66 | 72 | 190 | 51 | 4.45 [IQR 0.47] | 14.63 [IQR 3.41] | N/A (host-jvm) | G/!F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-2.4.0 pair)` | 5 | 20 | 56 | 56 | 4 | 16 | 1.67 [IQR 0.68] | 5.00 [IQR 0.57] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 35 | 12 | 50 | 46 | 12 | 1.45 [IQR 0.46] | 13.91 [IQR 0.43] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 1.18 [IQR 0.31] | 7.89 [IQR 3.96] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-2.4.0` | 5 | 35 | 15 | 45 | 102 | 11 | 1.41 [IQR 0.41] | 8.51 [IQR 3.14] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-2.4.0 pair)` | 5 | 32 | 37 | 45 | 21 | 11 | 0.85 [IQR 0.22] | 7.96 [IQR 0.54] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 122 | 83 | 101 | 37 | 81 | 1.51 [IQR 0.38] | 14.58 [IQR 2.19] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 1.23 [IQR 0.53] | 12.19 [IQR 3.65] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-2.4.0` | 5 | 102 | 73 | 79 | 201 | 79 | 1.68 [IQR 0.74] | 13.25 [IQR 4.84] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-2.4.0 pair)` | 5 | 83 | 72 | 72 | 20 | 70 | 1.44 [IQR 0.12] | 13.11 [IQR 1.48] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 1030 | 1022 | 50 | 8 | 16 | 1.76 [IQR 0.06] | 4.08 [IQR 0.45] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 12.52 [IQR 11.50] | 48.34 [IQR 55.46] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-2.4.0` | 5 | 2003 | 2000 | 50 | 105 | 16 | 2.35 [IQR 0.26] | 6.71 [IQR 0.57] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-2.4.0 pair)` | 5 | 5876 | 5883 | 5883 | 7 | 9 | 22.91 [IQR 8.56] | 118.26 [IQR 47.38] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | Binds | Measures | Layouts | Inval | Creates | Host Step P95 ms | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | `candidate` | 5 | 1 | 1 | 3 | 35 | 1 | 0.50 [IQR 0.20] | 12.99 [IQR 4.39] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.56 [IQR 0.16] | 13.62 [IQR 3.68] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `baseline-2.4.0` | 5 | 1 | 1 | 3 | 41 | 1 | 0.45 [IQR 0.34] | 12.09 [IQR 5.69] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-2.4.0 pair)` | 5 | 1 | 2 | 2 | 52 | 1 | 0.58 [IQR 0.13] | 14.07 [IQR 2.51] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 13 | 2 | 14 | 68 | 2 | 10.99 [IQR 2.50] | 11.04 [IQR 2.45] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 18.30 [IQR 2.02] | 18.34 [IQR 2.02] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `baseline-2.4.0` | 5 | 13 | 2 | 14 | 96 | 2 | 11.86 [IQR 3.31] | 11.92 [IQR 3.37] | N/A (host-jvm) | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-2.4.0 pair)` | 5 | 14 | 14 | 14 | 110 | 8 | 20.62 [IQR 2.36] | 20.67 [IQR 2.36] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 0 | 0 | 0 | 16 | 0 | 0.39 [IQR 0.06] | 2.46 [IQR 0.25] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.35 [IQR 0.02] | 2.20 [IQR 0.11] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `baseline-2.4.0` | 5 | 0 | 0 | 0 | 15 | 0 | 0.18 [IQR 0.06] | 1.17 [IQR 0.08] | N/A (host-jvm) | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-2.4.0 pair)` | 5 | 0 | 0 | 0 | 30 | 0 | 0.35 [IQR 0.02] | 1.88 [IQR 0.15] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `candidate` | 5 | 1 | 1 | 1 | 47 | 1 | 0.25 [IQR 0.12] | 5.74 [IQR 0.34] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.26 [IQR 0.02] | 5.78 [IQR 0.44] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `baseline-2.4.0` | 5 | 1 | 1 | 1 | 51 | 1 | 0.29 [IQR 0.05] | 7.11 [IQR 0.89] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | `recycler-control (baseline-2.4.0 pair)` | 5 | 0 | 2 | 2 | 97 | 0 | 0.27 [IQR 0.03] | 6.03 [IQR 0.22] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 8 | 4 | 9 | 97 | 4 | 0.53 [IQR 0.05] | 8.05 [IQR 0.52] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 0.59 [IQR 0.10] | 7.60 [IQR 0.50] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `baseline-2.4.0` | 5 | 8 | 4 | 9 | 119 | 4 | 0.96 [IQR 0.13] | 10.96 [IQR 0.82] | N/A (host-jvm) | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-2.4.0 pair)` | 5 | 9 | 12 | 12 | 97 | 4 | 1.00 [IQR 0.18] | 10.26 [IQR 0.46] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 11 | 3 | 8 | 73 | 3 | 0.36 [IQR 0.06] | 6.23 [IQR 1.59] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.33 [IQR 0.18] | 5.12 [IQR 1.17] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `baseline-2.4.0` | 5 | 11 | 3 | 8 | 103 | 3 | 0.32 [IQR 0.00] | 6.97 [IQR 1.55] | N/A (host-jvm) | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-2.4.0 pair)` | 5 | 11 | 16 | 16 | 73 | 4 | 0.47 [IQR 0.12] | 5.99 [IQR 1.15] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 6 | 36 | 36 | 6 | 2 | 1.72 [IQR 0.28] | 4.82 [IQR 0.32] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 0.98 [IQR 0.12] | 2.72 [IQR 0.96] | N/A (host-jvm) | G/F/A/S |
| `resize-lane-boundary` | `baseline-2.4.0` | 5 | 90 | 54 | 56 | 165 | 42 | 4.56 [IQR 1.60] | 13.85 [IQR 2.03] | N/A (host-jvm) | G/!F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4 | 40 | 40 | 3 | 0 | 1.35 [IQR 0.18] | 3.04 [IQR 0.98] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 27 | 3 | 43 | 38 | 3 | 1.20 [IQR 0.65] | 9.72 [IQR 2.34] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.88 [IQR 0.13] | 6.91 [IQR 0.88] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `baseline-2.4.0` | 5 | 26 | 2 | 36 | 95 | 2 | 0.74 [IQR 0.79] | 5.12 [IQR 2.17] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-2.4.0 pair)` | 5 | 24 | 27 | 36 | 21 | 2 | 0.58 [IQR 0.35] | 5.86 [IQR 1.06] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 105 | 52 | 95 | 37 | 50 | 1.40 [IQR 0.13] | 13.04 [IQR 1.64] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 0.89 [IQR 0.09] | 7.70 [IQR 0.71] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `baseline-2.4.0` | 5 | 78 | 45 | 51 | 180 | 46 | 1.00 [IQR 0.03] | 8.81 [IQR 0.48] | N/A (host-jvm) | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-2.4.0 pair)` | 5 | 53 | 47 | 47 | 20 | 40 | 0.99 [IQR 0.12] | 8.01 [IQR 0.57] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 1023 | 1015 | 44 | 7 | 9 | 0.80 [IQR 0.65] | 1.55 [IQR 0.78] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 2.51 [IQR 0.14] | 14.24 [IQR 0.28] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `baseline-2.4.0` | 5 | 1996 | 1993 | 44 | 99 | 9 | 2.03 [IQR 0.26] | 5.03 [IQR 0.18] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-2.4.0 pair)` | 5 | 5868 | 5877 | 5877 | 7 | 0 | 5.65 [IQR 2.84] | 31.01 [IQR 16.74] | N/A (host-jvm) | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | Binds | Measures | Layouts | Inval | Host Settle ms | FrameMetrics / PSS | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 35 | 2.75 [IQR 0.40] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 3.13 [IQR 0.20] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-2.4.0` | 5 | 1 | 1 | 3 | 41 | 3.52 [IQR 0.14] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.05 [IQR 0.43] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 1 | 1 | 3 | 35 | 2.62 [IQR 0.26] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.48 [IQR 0.33] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-2.4.0` | 5 | 1 | 1 | 3 | 41 | 3.48 [IQR 0.40] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-2.4.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.88 [IQR 0.58] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 1 | 1 | 3 | 35 | 2.75 [IQR 0.09] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.62 [IQR 0.39] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-2.4.0` | 5 | 1 | 1 | 3 | 41 | 2.89 [IQR 0.20] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 1 | 2 | 2 | 52 | 2.57 [IQR 0.25] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 3 | 35 | 2.74 [IQR 0.18] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 1 | 2 | 2 | 52 | 2.77 [IQR 0.36] | N/A (host-jvm) | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-2.4.0` | 5 | 1 | 1 | 3 | 41 | 3.22 [IQR 0.25] | N/A (host-jvm) | !G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 1 | 2 | 2 | 52 | 3.12 [IQR 0.55] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 1 | 1 | 1 | 47 | 3.21 [IQR 0.97] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 0 | 2 | 2 | 97 | 2.86 [IQR 0.82] | N/A (host-jvm) | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-2.4.0` | 5 | 1 | 1 | 1 | 39 | 2.68 [IQR 0.44] | N/A (host-jvm) | !G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 0 | 2 | 2 | 97 | 2.44 [IQR 0.32] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 27 | 3 | 43 | 38 | 7.49 [IQR 0.23] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 24 | 27 | 36 | 21 | 5.80 [IQR 1.13] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-2.4.0` | 5 | 26 | 2 | 36 | 95 | 6.14 [IQR 0.30] | N/A (host-jvm) | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-2.4.0 pair)` | 5 | 24 | 27 | 36 | 21 | 5.31 [IQR 1.20] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 433 | 433 | 19 | 7 | 6.90 [IQR 5.22] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 2478 | 2484 | 2484 | 7 | 39.13 [IQR 43.36] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-2.4.0` | 5 | 844 | 844 | 19 | 49 | 33.10 [IQR 20.35] | N/A (host-jvm) | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 2478 | 2484 | 2484 | 7 | 104.92 [IQR 48.67] | N/A (host-jvm) | G/F/A/S |
