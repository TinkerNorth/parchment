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
- Expected capability notes (50):
  - record[1330]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1333]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1334]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1337]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1338]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1340]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1343]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1344]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1347]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1348]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[1440]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[1443]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[1444]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[1447]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[1448]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for drag-reversal (rtl)
  - record[1450]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[1453]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[1454]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[1457]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
  - record[1458]: expected baseline-2.4.0 limitation (logicalRtlSupported=False) for paged-release (rtl)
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
  - record[860]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[863]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[864]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[867]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[868]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[870]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[873]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[874]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[877]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)
  - record[878]: expected baseline-2.4.0 limitation (adaptiveLanesSupported=False (host recreation drops focus)) for resize-lane-boundary (ltr)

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
| `drag-reversal` | `candidate` | 5 | 8.13 [IQR 0.08] | 13.61 [IQR 1.48] | 23.09 [IQR 8.93] | 1.0 [IQR 1.0, 0..1] | 0 | 11 | 11 | 11 | 86089.0 [IQR 218.0, 84516..86365] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 6.75 [IQR 1.55] | 10.86 [IQR 0.17] | 12.23 [IQR 1.89] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 85732.0 [IQR 272.0, 85421..86833] | G/F/A/S |
| `drag-reversal` | `baseline-2.4.0` | 5 | 7.46 [IQR 2.45] | 11.95 [IQR 0.44] | 21.68 [IQR 2.37] | 1.0 [IQR 0.0, 0..1] | 0 | 11 | 11 | 11 | 84542.0 [IQR 82.0, 83826..85817] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.93 [IQR 1.14] | 10.74 [IQR 3.91] | 18.90 [IQR 6.38] | 0.0 [IQR 1.0, 0..1] | 0 | 10 | 10 | 10 | 84936.0 [IQR 127.0, 83554..84998] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 5.54 [IQR 1.45] | 11.63 [IQR 5.11] | 15.92 [IQR 11.36] | 0.0 [IQR 1.0, 0..1] | 0 | 16 | 14.0 [IQR 0.0, 14..15] | 15 | 86350.0 [IQR 1744.0, 85268..87472] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 6.03 [IQR 3.27] | 13.28 [IQR 1.55] | 28.74 [IQR 1.40] | 1 | 0 | 16 | 15 | 15 | 85166.0 [IQR 29.0, 84433..85449] | G/F/A/S |
| `fling-snap` | `baseline-2.4.0` | 5 | 8.02 [IQR 0.60] | 11.88 [IQR 2.49] | 15.74 [IQR 5.17] | 0.0 [IQR 1.0, 0..1] | 0 | 16 | 14.0 [IQR 0.0, 14..15] | 15 | 81487.0 [IQR 155.0, 80920..81571] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-2.4.0 pair)` | 5 | 8.26 [IQR 0.66] | 10.36 [IQR 1.65] | 15.87 [IQR 5.74] | 0.0 [IQR 1.0, 0..1] | 0 | 16.0 [IQR 0.0, 15..16] | 15 | 15 | 81810.0 [IQR 166.0, 80602..81883] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 5.15 [IQR 0.20] | 9.07 [IQR 0.94] | 9.56 [IQR 3.66] | 0.0 [IQR 0.0, 0..1] | 0 | 9 | 9 | 8 | 88467.0 [IQR 170.0, 88266..88515] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 8.85 [IQR 3.50] | 12.58 [IQR 1.15] | 13.62 [IQR 13.66] | 0.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 88247.0 [IQR 250.0, 88031..88471] | G/F/A/S |
| `edge-stretch` | `baseline-2.4.0` | 5 | 7.56 [IQR 1.72] | 21.71 [IQR 12.07] | 21.71 [IQR 12.07] | 1.0 [IQR 1.0, 0..1] | 0 | 9 | 9 | 8 | 81632.0 [IQR 220.0, 80820..81713] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-2.4.0 pair)` | 5 | 7.95 [IQR 0.93] | 12.96 [IQR 2.30] | 15.50 [IQR 6.41] | 0.0 [IQR 1.0, 0..1] | 0 | 8 | 8 | 8 | 85160.0 [IQR 64.0, 85112..85199] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.20 [IQR 0.22] | 11.59 [IQR 1.31] | 12.12 [IQR 2.69] | 0.0 [IQR 0.0, 0..1] | 0 | 4 | 4.0 [IQR 0.0, 4..5] | 3 | 82379.0 [IQR 114.0, 81918..82552] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.21 [IQR 0.13] | 7.77 [IQR 2.11] | 17.27 [IQR 7.38] | 1.0 [IQR 1.0, 0..1] | 0 | 3 | 3 | 3 | 84482.0 [IQR 100.0, 82765..84665] | G/F/A/S |
| `paged-release` | `baseline-2.4.0` | 5 | 3.89 [IQR 0.04] | 11.17 [IQR 4.58] | 12.73 [IQR 0.64] | 0.0 [IQR 0.0, 0..1] | 0 | 4 | 5 | 3 | 81393.0 [IQR 148.0, 80153..81493] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.38 [IQR 0.41] | 7.27 [IQR 2.66] | 23.94 [IQR 10.15] | 1.0 [IQR 1.0, 0..2] | 0 | 3 | 3 | 3 | 83998.0 [IQR 255.0, 83228..84125] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 6.52 [IQR 2.81] | 12.83 [IQR 3.20] | 14.63 [IQR 0.26] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 20.0 [IQR 0.0, 20..21] | 23 | 85264.0 [IQR 1632.0, 83643..85480] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 6.73 [IQR 0.66] | 12.65 [IQR 1.16] | 22.53 [IQR 8.14] | 1.0 [IQR 1.0, 0..1] | 0 | 24 | 27 | 31 | 85133.0 [IQR 140.0, 84898..85226] | G/F/A/S |
| `parallax-continuous` | `baseline-2.4.0` | 5 | 5.94 [IQR 2.07] | 11.51 [IQR 0.17] | 14.92 [IQR 2.63] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 21.0 [IQR 0.0, 21..22] | 23 | 84342.0 [IQR 1221.0, 82306..84579] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-2.4.0 pair)` | 5 | 5.25 [IQR 2.65] | 10.99 [IQR 1.32] | 15.88 [IQR 13.20] | 0.0 [IQR 1.0, 0..1] | 0 | 24 | 27 | 31 | 84662.0 [IQR 143.0, 84629..84780] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.59 [IQR 0.11] | 8.10 [IQR 1.81] | 13.47 [IQR 1.95] | 0.0 [IQR 0.0, 0..1] | 0 | 23 | 17 | 18 | 85259.0 [IQR 302.0, 83589..85585] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.83 [IQR 0.31] | 9.91 [IQR 0.51] | 21.30 [IQR 7.56] | 1.0 [IQR 0.0, 0..1] | 0 | 22 | 26 | 26 | 84910.0 [IQR 147.0, 83570..85028] | G/F/A/S |
| `scene-handoff` | `baseline-2.4.0` | 5 | 4.78 [IQR 0.49] | 10.71 [IQR 2.86] | 26.98 [IQR 3.27] | 1 | 0 | 23 | 18.0 [IQR 0.0, 18..20] | 18 | 88969.0 [IQR 208.0, 87584..89212] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-2.4.0 pair)` | 5 | 5.71 [IQR 0.64] | 12.08 [IQR 1.13] | 15.62 [IQR 10.51] | 0.0 [IQR 1.0, 0..1] | 0 | 22 | 26 | 26 | 89135.0 [IQR 58.0, 89061..89141] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 3.65 [IQR 0.72] | 22.16 [IQR 3.19] | 22.16 [IQR 3.19] | 1.0 [IQR 0.0, 0..1] | 0 | 26 | 46 | 52 | 82752.0 [IQR 336.0, 81507..83140] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 5.34 [IQR 1.35] | 24.06 [IQR 14.58] | 24.06 [IQR 14.58] | 1.0 [IQR 1.0, 0..1] | 0 | 20 | 56 | 56 | 83678.0 [IQR 59.0, 83654..83743] | G/F/A/S |
| `resize-lane-boundary` | `baseline-2.4.0` | 5 | 6.77 [IQR 0.97] | 23.00 [IQR 17.57] | 23.00 [IQR 17.57] | 1.0 [IQR 1.0, 0..1] | 0 | 108 | 66 | 72 | 87306.0 [IQR 248.0, 85417..87552] | G/!F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.00 [IQR 1.14] | 23.41 [IQR 18.33] | 23.41 [IQR 18.33] | 1.0 [IQR 1.0, 0..1] | 0 | 20 | 56 | 56 | 87695.0 [IQR 253.0, 87599..87931] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 5.99 [IQR 0.31] | 11.41 [IQR 2.19] | 14.83 [IQR 8.75] | 0.0 [IQR 1.0, 0..1] | 0 | 38.0 [IQR 0.0, 36..38] | 14 | 50 | 83245.0 [IQR 108.0, 82055..83361] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 7.32 [IQR 1.31] | 15.43 [IQR 2.62] | 23.34 [IQR 3.79] | 1 | 0 | 32 | 37 | 45 | 85027.0 [IQR 90.0, 84093..85168] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-2.4.0` | 5 | 8.33 [IQR 3.22] | 12.28 [IQR 1.22] | 12.86 [IQR 1.64] | 0.0 [IQR 0.0, 0..1] | 0 | 38.0 [IQR 0.0, 35..38] | 16 | 45 | 86742.0 [IQR 218.0, 85200..86848] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-2.4.0 pair)` | 5 | 7.74 [IQR 3.05] | 12.62 [IQR 1.53] | 13.61 [IQR 11.51] | 0.0 [IQR 1.0, 0..1] | 0 | 32 | 37 | 45 | 89188.0 [IQR 216.0, 87599..89308] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 6.31 [IQR 0.28] | 9.28 [IQR 1.05] | 15.34 [IQR 7.19] | 0.0 [IQR 1.0, 0..1] | 0 | 121 | 88 | 95 | 88407.0 [IQR 186.0, 87323..88560] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 6.51 [IQR 0.19] | 10.61 [IQR 2.29] | 17.49 [IQR 4.06] | 0.0 [IQR 0.0, 0..1] | 0 | 83 | 72 | 72 | 88566.0 [IQR 42.0, 88450..88637] | G/F/A/S |
| `nested-carousels` | `baseline-2.4.0` | 5 | 6.01 [IQR 0.14] | 11.21 [IQR 2.79] | 16.78 [IQR 4.81] | 1.0 [IQR 1.0, 0..1] | 0 | 107 | 79 | 84 | 91972.0 [IQR 24.0, 91461..92053] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-2.4.0 pair)` | 5 | 6.14 [IQR 1.03] | 13.29 [IQR 2.76] | 21.94 [IQR 5.17] | 0.0 [IQR 1.0, 0..1] | 0 | 83 | 72 | 72 | 92702.0 [IQR 54.0, 92526..92768] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.47 [IQR 0.57] | 26.63 [IQR 0.84] | 26.63 [IQR 0.84] | 0.0 [IQR 0.0, 0..1] | 0 | 1031 | 1023 | 50 | 85420.0 [IQR 135.0, 83964..85604] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.42 [IQR 0.93] | 61.75 [IQR 25.59] | 61.75 [IQR 25.59] | 5.0 [IQR 1.0, 3..5] | 0 | 5876 | 5883 | 5883 | 90672.0 [IQR 70.0, 90618..90749] | G/F/A/S |
| `variable-height-jump` | `baseline-2.4.0` | 5 | 9.28 [IQR 4.76] | 27.65 [IQR 2.72] | 27.65 [IQR 2.72] | 1.0 [IQR 0.0, 0..1] | 0 | 2004 | 1999 | 50 | 90300.0 [IQR 174.0, 89188..90360] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-2.4.0 pair)` | 5 | 26.66 [IQR 0.32] | 59.39 [IQR 2.18] | 59.39 [IQR 2.18] | 5 | 0 | 5876 | 5883 | 5883 | 94760.0 [IQR 56.0, 94730..94838] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 4.89 [IQR 0.30] | 8.46 [IQR 0.96] | 12.24 [IQR 1.13] | 0 | 0 | 1 | 1 | 3 | 91808.0 [IQR 1291.0, 88534..93079] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.52 [IQR 0.37] | 6.93 [IQR 0.38] | 8.41 [IQR 2.43] | 0 | 0 | 2 | 2 | 2 | 91779.0 [IQR 2396.0, 89478..93895] | G/F/A/S |
| `drag-reversal` | `baseline-2.4.0` | 5 | 4.40 [IQR 0.65] | 7.73 [IQR 0.49] | 11.16 [IQR 0.45] | 0 | 0 | 1 | 1 | 3 | 87928.0 [IQR 929.0, 85395..89051] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.46 [IQR 0.40] | 7.04 [IQR 0.15] | 8.61 [IQR 0.83] | 0 | 0 | 2 | 2 | 2 | 87529.0 [IQR 2234.0, 86496..89939] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 5.44 [IQR 0.90] | 7.20 [IQR 0.34] | 7.84 [IQR 0.21] | 0 | 0 | 6 | 4 | 7 | 92937.0 [IQR 3561.0, 89530..96318] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.75 [IQR 0.33] | 6.85 [IQR 0.42] | 7.43 [IQR 1.63] | 0 | 0 | 8 | 7 | 7 | 93893.0 [IQR 3540.0, 90358..94707] | G/F/A/S |
| `fling-snap` | `baseline-2.4.0` | 5 | 5.01 [IQR 0.58] | 7.27 [IQR 0.69] | 8.53 [IQR 1.09] | 0 | 0 | 6 | 7 | 7 | 88188.0 [IQR 3560.0, 84392..91803] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.98 [IQR 0.27] | 7.46 [IQR 0.42] | 7.62 [IQR 0.05] | 0 | 0 | 8 | 7 | 7 | 89012.0 [IQR 3698.0, 85334..89951] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.91 [IQR 0.28] | 7.78 [IQR 1.16] | 7.78 [IQR 1.16] | 0 | 0 | 0 | 0 | 0 | 91319.0 [IQR 2539.0, 90624..94047] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.26 [IQR 0.30] | 6.56 [IQR 0.23] | 7.05 [IQR 0.21] | 0 | 0 | 0 | 0 | 0 | 91685.0 [IQR 1102.0, 90421..94866] | G/F/A/S |
| `edge-stretch` | `baseline-2.4.0` | 5 | 5.94 [IQR 0.98] | 8.35 [IQR 2.41] | 8.35 [IQR 2.41] | 0 | 0 | 0 | 0 | 0 | 90188.0 [IQR 3043.0, 87035..93358] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.86 [IQR 0.96] | 7.64 [IQR 0.81] | 9.30 [IQR 1.87] | 0 | 0 | 0 | 0 | 0 | 91166.0 [IQR 3079.0, 88095..94158] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 4.03 [IQR 0.50] | 7.59 [IQR 2.61] | 10.79 [IQR 1.75] | 0 | 0 | 1 | 2 | 1 | 89743.0 [IQR 1059.0, 87140..90666] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 4.47 [IQR 0.21] | 6.36 [IQR 0.34] | 8.81 [IQR 0.17] | 0 | 0 | 1 | 2 | 2 | 89718.0 [IQR 1868.0, 88007..91334] | G/F/A/S |
| `paged-release` | `baseline-2.4.0` | 5 | 4.00 [IQR 0.36] | 9.38 [IQR 1.24] | 13.30 [IQR 1.44] | 0 | 0 | 1 | 2 | 1 | 88843.0 [IQR 856.0, 86245..89663] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.41 [IQR 0.45] | 6.77 [IQR 0.58] | 9.42 [IQR 2.34] | 0.0 [IQR 0.0, 0..1] | 0 | 1 | 2 | 2 | 88711.0 [IQR 1756.0, 86979..90303] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 5.08 [IQR 0.41] | 7.46 [IQR 0.38] | 10.11 [IQR 1.70] | 0 | 0 | 8 | 4 | 9 | 93290.0 [IQR 2062.0, 88507..95236] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 5.01 [IQR 0.26] | 7.98 [IQR 0.42] | 10.11 [IQR 1.51] | 0 | 0 | 9 | 12 | 12 | 94446.0 [IQR 4675.0, 89687..96192] | G/F/A/S |
| `parallax-continuous` | `baseline-2.4.0` | 5 | 5.09 [IQR 0.08] | 7.90 [IQR 0.36] | 10.07 [IQR 0.60] | 0 | 0 | 8 | 4 | 9 | 92757.0 [IQR 2091.0, 87767..94636] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.82 [IQR 0.06] | 7.32 [IQR 0.47] | 9.97 [IQR 2.25] | 0 | 0 | 9 | 12 | 12 | 93921.0 [IQR 4706.0, 88943..95572] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.77 [IQR 0.22] | 8.15 [IQR 0.55] | 9.14 [IQR 1.13] | 0 | 0 | 11 | 5 | 8 | 92814.0 [IQR 1827.0, 88562..94572] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.77 [IQR 0.71] | 8.05 [IQR 0.46] | 10.48 [IQR 0.64] | 0 | 0 | 11 | 16 | 16 | 92601.0 [IQR 2946.0, 89618..95512] | G/F/A/S |
| `scene-handoff` | `baseline-2.4.0` | 5 | 4.53 [IQR 0.20] | 7.52 [IQR 0.34] | 9.20 [IQR 0.71] | 0 | 0 | 11 | 6 | 8 | 96492.0 [IQR 1997.0, 92192..98531] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.72 [IQR 0.43] | 7.79 [IQR 0.54] | 8.90 [IQR 0.63] | 0 | 0 | 11 | 16 | 16 | 95691.0 [IQR 2057.0, 93296..99643] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.46 [IQR 0.62] | 6.67 [IQR 3.30] | 6.67 [IQR 3.30] | 0 | 0 | 6 | 36 | 36 | 91979.0 [IQR 6445.0, 85997..97732] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 4.10 [IQR 0.70] | 6.57 [IQR 2.22] | 6.57 [IQR 2.22] | 0 | 0 | 4 | 40 | 40 | 92527.0 [IQR 3799.0, 88977..98580] | G/F/A/S |
| `resize-lane-boundary` | `baseline-2.4.0` | 5 | 6.51 [IQR 0.76] | 8.95 [IQR 0.83] | 8.95 [IQR 0.83] | 0 | 0 | 90 | 54 | 56 | 99722.0 [IQR 6647.0, 91037..106396] | G/!F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.96 [IQR 0.36] | 5.14 [IQR 1.93] | 5.14 [IQR 1.93] | 0 | 0 | 4 | 40 | 40 | 100742.0 [IQR 7067.0, 94181..107644] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 5.48 [IQR 0.09] | 8.26 [IQR 0.77] | 8.92 [IQR 1.84] | 0 | 0 | 31 | 3 | 43 | 89920.0 [IQR 3663.0, 86189..93450] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 5.36 [IQR 0.17] | 7.16 [IQR 0.27] | 8.19 [IQR 0.68] | 0 | 0 | 24 | 27 | 36 | 90820.0 [IQR 3563.0, 87225..94286] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-2.4.0` | 5 | 5.49 [IQR 0.61] | 7.21 [IQR 1.30] | 8.62 [IQR 0.17] | 0 | 0 | 30 | 3 | 36 | 92820.0 [IQR 3731.0, 89135..96497] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-2.4.0 pair)` | 5 | 5.43 [IQR 0.50] | 7.84 [IQR 0.58] | 9.39 [IQR 3.12] | 0 | 0 | 24 | 27 | 36 | 93854.0 [IQR 3907.0, 90071..97353] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 5.84 [IQR 0.23] | 8.89 [IQR 1.53] | 10.13 [IQR 3.63] | 0 | 0 | 104 | 57 | 89 | 105652.0 [IQR 12439.0, 93180..118097] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 5.25 [IQR 0.78] | 8.51 [IQR 0.60] | 9.75 [IQR 0.95] | 0 | 0 | 53 | 47 | 47 | 108398.0 [IQR 12311.0, 95887..120733] | G/F/A/S |
| `nested-carousels` | `baseline-2.4.0` | 5 | 5.55 [IQR 1.19] | 8.67 [IQR 2.28] | 9.80 [IQR 3.61] | 0 | 0 | 83 | 51 | 56 | 108805.0 [IQR 11946.0, 96857..120746] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-2.4.0 pair)` | 5 | 5.47 [IQR 0.35] | 8.41 [IQR 0.87] | 9.18 [IQR 5.33] | 0.0 [IQR 0.0, 0..1] | 0 | 53 | 47 | 47 | 111575.0 [IQR 11930.0, 99573..123394] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.42 [IQR 0.51] | 29.50 [IQR 3.66] | 29.50 [IQR 3.66] | 1 | 0 | 1023 | 1017 | 44 | 99643.0 [IQR 20138.0, 95214..120433] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 27.98 [IQR 0.79] | 43.99 [IQR 8.37] | 43.99 [IQR 8.37] | 5.0 [IQR 1.0, 4..5] | 0 | 5868 | 5877 | 5877 | 116369.0 [IQR 8973.0, 107056..129811] | G/F/A/S |
| `variable-height-jump` | `baseline-2.4.0` | 5 | 5.04 [IQR 0.44] | 26.89 [IQR 5.36] | 26.89 [IQR 5.36] | 1.0 [IQR 1.0, 1..2] | 0 | 1996 | 1993 | 44 | 105468.0 [IQR 23345.0, 99667..129183] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-2.4.0 pair)` | 5 | 28.08 [IQR 2.80] | 36.67 [IQR 5.00] | 36.67 [IQR 5.00] | 5.0 [IQR 1.0, 4..5] | 0 | 5868 | 5877 | 5877 | 121285.0 [IQR 8513.0, 111521..139047] | G/F/A/S |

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
| `drag-reversal` | `candidate` | 5 | 4.20 [IQR 0.10] | 6.67 [IQR 5.09] | 14.55 [IQR 3.97] | 0.0 [IQR 0.0, 0..1] | 0 | 11 | 11 | 11 | 91244.0 [IQR 414.0, 91086..91769] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 3.92 [IQR 0.09] | 5.40 [IQR 0.13] | 13.29 [IQR 4.84] | 0.0 [IQR 0.0, 0..1] | 0 | 10 | 10 | 10 | 90653.0 [IQR 158.0, 90057..90719] | G/F/A/S |
| `drag-reversal` | `baseline-2.4.0` | 5 | 4.51 [IQR 0.14] | 6.52 [IQR 0.97] | 11.79 [IQR 2.37] | 0 | 0 | 11 | 11 | 11 | 91995.0 [IQR 36.0, 91931..92131] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.16 [IQR 0.68] | 5.85 [IQR 1.08] | 11.82 [IQR 2.90] | 0 | 0 | 10 | 10 | 10 | 92564.0 [IQR 55.0, 92458..92773] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.40 [IQR 0.21] | 6.36 [IQR 0.95] | 12.96 [IQR 8.79] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 14 | 15 | 92578.0 [IQR 127.0, 92367..93997] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.21 [IQR 0.63] | 7.13 [IQR 1.19] | 12.43 [IQR 1.79] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15 | 15 | 92639.0 [IQR 103.0, 92212..92746] | G/F/A/S |
| `fling-snap` | `baseline-2.4.0` | 5 | 4.23 [IQR 0.04] | 6.00 [IQR 0.53] | 9.72 [IQR 5.50] | 0.0 [IQR 0.0, 0..1] | 0 | 16 | 15.0 [IQR 0.0, 15..16] | 15 | 91980.0 [IQR 165.0, 91836..92168] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.94 [IQR 0.36] | 6.25 [IQR 0.81] | 10.76 [IQR 1.77] | 0 | 0 | 16 | 15 | 15 | 92472.0 [IQR 136.0, 92261..92762] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.11 [IQR 0.36] | 7.08 [IQR 2.99] | 7.08 [IQR 2.99] | 0 | 0 | 9 | 9 | 8 | 94053.0 [IQR 140.0, 93896..94187] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 3.85 [IQR 0.19] | 5.75 [IQR 1.12] | 12.69 [IQR 4.10] | 0 | 0 | 8 | 8 | 8 | 93980.0 [IQR 260.0, 93788..94137] | G/F/A/S |
| `edge-stretch` | `baseline-2.4.0` | 5 | 3.89 [IQR 0.10] | 11.47 [IQR 4.33] | 11.47 [IQR 4.33] | 0 | 0 | 9 | 9 | 8 | 90115.0 [IQR 98.0, 90005..90209] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.10 [IQR 0.14] | 9.60 [IQR 4.06] | 14.04 [IQR 3.38] | 0 | 0 | 8 | 8 | 8 | 93953.0 [IQR 94.0, 93868..94517] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3.66 [IQR 0.70] | 6.13 [IQR 0.89] | 14.70 [IQR 1.75] | 0.0 [IQR 0.0, 0..1] | 0 | 4 | 5 | 3 | 92515.0 [IQR 89.0, 92369..92810] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.76 [IQR 0.13] | 5.43 [IQR 0.36] | 14.17 [IQR 0.77] | 0 | 0 | 3 | 3 | 3 | 92501.0 [IQR 293.0, 92277..92771] | G/F/A/S |
| `paged-release` | `baseline-2.4.0` | 5 | 3.87 [IQR 0.43] | 5.85 [IQR 0.58] | 8.39 [IQR 0.81] | 0 | 0 | 4 | 5 | 3 | 90218.0 [IQR 110.0, 90126..90268] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.84 [IQR 0.27] | 5.48 [IQR 0.13] | 12.40 [IQR 0.55] | 0 | 0 | 3 | 3 | 3 | 90856.0 [IQR 92.0, 90756..90883] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.63 [IQR 0.43] | 6.43 [IQR 0.50] | 10.08 [IQR 2.21] | 0 | 0 | 24 | 20.0 [IQR 0.0, 20..21] | 23 | 92989.0 [IQR 84.0, 92653..93160] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 4.08 [IQR 0.51] | 6.82 [IQR 0.67] | 13.45 [IQR 2.07] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 27 | 31 | 92794.0 [IQR 134.0, 92411..92938] | G/F/A/S |
| `parallax-continuous` | `baseline-2.4.0` | 5 | 4.52 [IQR 0.17] | 6.28 [IQR 0.20] | 9.27 [IQR 3.53] | 0 | 0 | 24 | 21 | 23 | 90009.0 [IQR 106.0, 89910..90196] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.27 [IQR 0.14] | 7.57 [IQR 1.48] | 16.67 [IQR 3.06] | 0.0 [IQR 0.0, 0..1] | 0 | 24 | 27 | 31 | 90334.0 [IQR 127.0, 90229..90370] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 4.34 [IQR 0.26] | 6.07 [IQR 0.22] | 11.40 [IQR 2.20] | 0 | 0 | 23 | 17 | 18 | 92844.0 [IQR 28.0, 92692..92895] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 4.23 [IQR 0.45] | 5.68 [IQR 0.56] | 13.53 [IQR 1.27] | 0 | 0 | 22 | 26 | 26 | 92521.0 [IQR 15.0, 92241..92580] | G/F/A/S |
| `scene-handoff` | `baseline-2.4.0` | 5 | 4.21 [IQR 0.27] | 5.85 [IQR 0.46] | 9.37 [IQR 3.68] | 0 | 0 | 23 | 20 | 18 | 90530.0 [IQR 124.0, 90470..90735] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.11 [IQR 0.16] | 5.54 [IQR 0.16] | 14.01 [IQR 3.09] | 0 | 0 | 22 | 26 | 26 | 90622.0 [IQR 363.0, 90378..90917] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 4.09 [IQR 0.47] | 15.08 [IQR 3.42] | 15.08 [IQR 3.42] | 0 | 0 | 26 | 46 | 52 | 89183.0 [IQR 384.0, 88623..90327] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 3.93 [IQR 0.30] | 9.12 [IQR 0.88] | 9.12 [IQR 0.88] | 0 | 0 | 20 | 56 | 56 | 89548.0 [IQR 159.0, 88586..89736] | G/F/A/S |
| `resize-lane-boundary` | `baseline-2.4.0` | 5 | 4.99 [IQR 0.63] | 11.50 [IQR 2.41] | 11.50 [IQR 2.41] | 0 | 0 | 108 | 66 | 72 | 89158.0 [IQR 197.0, 89077..89421] | G/!F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.68 [IQR 0.42] | 13.14 [IQR 2.39] | 13.14 [IQR 2.39] | 0 | 0 | 20 | 56 | 56 | 89430.0 [IQR 48.0, 89374..89562] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.15 [IQR 0.52] | 6.75 [IQR 2.87] | 13.32 [IQR 5.14] | 0 | 0 | 38 | 14 | 50 | 89782.0 [IQR 718.0, 89568..90343] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.01 [IQR 0.08] | 6.62 [IQR 2.78] | 12.53 [IQR 2.50] | 0.0 [IQR 0.0, 0..1] | 0 | 32 | 37 | 45 | 91880.0 [IQR 355.0, 90413..92086] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-2.4.0` | 5 | 4.19 [IQR 0.16] | 7.67 [IQR 0.86] | 14.37 [IQR 2.13] | 0 | 0 | 38 | 16 | 45 | 88328.0 [IQR 140.0, 88182..88516] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.06 [IQR 0.00] | 8.11 [IQR 5.34] | 13.56 [IQR 7.48] | 0.0 [IQR 0.0, 0..1] | 0 | 32 | 37 | 45 | 90701.0 [IQR 255.0, 89765..90909] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 4.66 [IQR 0.32] | 7.16 [IQR 1.04] | 8.73 [IQR 0.88] | 0 | 0 | 121 | 88 | 95 | 93268.0 [IQR 277.0, 91204..93319] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.48 [IQR 0.07] | 9.31 [IQR 0.82] | 11.05 [IQR 2.39] | 0 | 0 | 83 | 72 | 72 | 93371.0 [IQR 268.0, 92995..93732] | G/F/A/S |
| `nested-carousels` | `baseline-2.4.0` | 5 | 4.75 [IQR 0.27] | 8.05 [IQR 1.82] | 11.93 [IQR 2.56] | 0 | 0 | 107 | 79 | 84 | 93667.0 [IQR 257.0, 92692..93975] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.54 [IQR 0.24] | 9.09 [IQR 0.09] | 9.09 [IQR 0.09] | 0 | 0 | 83 | 72 | 72 | 94536.0 [IQR 167.0, 94326..94736] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 4.01 [IQR 0.08] | 26.66 [IQR 2.54] | 26.66 [IQR 2.54] | 1 | 0 | 1031.0 [IQR 1.0, 1030..1031] | 1023.0 [IQR 1.0, 1023..1024] | 50 | 92308.0 [IQR 81.0, 92277..92763] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 24.72 [IQR 0.67] | 45.24 [IQR 1.61] | 45.24 [IQR 1.61] | 5.0 [IQR 1.0, 4..5] | 0 | 5876 | 5883 | 5883 | 97682.0 [IQR 125.0, 97451..97927] | G/F/A/S |
| `variable-height-jump` | `baseline-2.4.0` | 5 | 3.73 [IQR 0.26] | 28.21 [IQR 2.02] | 28.21 [IQR 2.02] | 1 | 0 | 2004.0 [IQR 1.0, 2003..2004] | 1999.0 [IQR 1.0, 1999..2000] | 50 | 91595.0 [IQR 84.0, 91579..91804] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-2.4.0 pair)` | 5 | 24.81 [IQR 0.35] | 44.58 [IQR 1.24] | 44.58 [IQR 1.24] | 4.0 [IQR 0.0, 4..5] | 0 | 5876 | 5883 | 5883 | 96156.0 [IQR 144.0, 96088..96276] | G/F/A/S |

### Warm Runs — Core Workload Matrix (fixed / LTR / 1.0x font)

| Workload | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Dropped | Binds | Measures | Layouts | PSS KiB | Parity (G/F/A/S) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | `candidate` | 5 | 3.91 [IQR 0.47] | 4.77 [IQR 0.34] | 5.49 [IQR 0.41] | 0 | 0 | 1 | 1 | 3 | 96015.0 [IQR 2318.0, 93495..97345] | G/F/A/S |
| `drag-reversal` | `recycler-control (candidate pair)` | 5 | 4.01 [IQR 0.25] | 4.79 [IQR 0.28] | 4.86 [IQR 0.68] | 0 | 0 | 2 | 2 | 2 | 95415.0 [IQR 692.0, 94455..98205] | G/F/A/S |
| `drag-reversal` | `baseline-2.4.0` | 5 | 4.14 [IQR 0.32] | 5.16 [IQR 0.18] | 5.17 [IQR 0.32] | 0 | 0 | 1 | 1 | 3 | 98483.0 [IQR 6076.0, 95060..104457] | G/F/A/S |
| `drag-reversal` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.32 [IQR 0.53] | 5.52 [IQR 0.57] | 5.79 [IQR 0.37] | 0 | 0 | 2 | 2 | 2 | 101994.0 [IQR 6042.0, 96012..103015] | G/F/A/S |
| `fling-snap` | `candidate` | 5 | 4.33 [IQR 0.10] | 5.69 [IQR 0.13] | 6.38 [IQR 1.67] | 0 | 0 | 6 | 4 | 7 | 99160.0 [IQR 3293.0, 95627..102457] | G/F/A/S |
| `fling-snap` | `recycler-control (candidate pair)` | 5 | 4.17 [IQR 0.34] | 5.50 [IQR 0.51] | 8.52 [IQR 4.08] | 0 | 0 | 8 | 7 | 7 | 99978.0 [IQR 3210.0, 96587..100870] | G/F/A/S |
| `fling-snap` | `baseline-2.4.0` | 5 | 4.20 [IQR 0.06] | 5.52 [IQR 0.34] | 6.83 [IQR 1.30] | 0 | 0 | 6 | 6.0 [IQR 1.0, 5..6] | 7 | 99549.0 [IQR 3840.0, 95606..103027] | G/F/A/S |
| `fling-snap` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.21 [IQR 0.40] | 5.48 [IQR 0.30] | 5.74 [IQR 0.66] | 0 | 0 | 8 | 7 | 7 | 100417.0 [IQR 3675.0, 96606..101308] | G/F/A/S |
| `edge-stretch` | `candidate` | 5 | 4.06 [IQR 0.03] | 4.75 [IQR 0.98] | 4.75 [IQR 0.98] | 0 | 0 | 0 | 0 | 0 | 99962.0 [IQR 3162.0, 96522..102986] | G/F/A/S |
| `edge-stretch` | `recycler-control (candidate pair)` | 5 | 4.09 [IQR 0.28] | 5.22 [IQR 0.86] | 5.42 [IQR 0.66] | 0 | 0 | 0 | 0 | 0 | 100642.0 [IQR 3132.0, 97530..103786] | G/F/A/S |
| `edge-stretch` | `baseline-2.4.0` | 5 | 4.13 [IQR 0.75] | 5.07 [IQR 0.78] | 5.07 [IQR 0.78] | 0 | 0 | 0 | 0 | 0 | 98093.0 [IQR 1340.0, 95069..99036] | G/F/A/S |
| `edge-stretch` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.07 [IQR 0.08] | 4.98 [IQR 0.48] | 5.83 [IQR 0.73] | 0 | 0 | 0 | 0 | 0 | 98889.0 [IQR 3044.0, 95889..102612] | G/F/A/S |
| `paged-release` | `candidate` | 5 | 3.88 [IQR 0.27] | 5.47 [IQR 0.43] | 7.43 [IQR 0.54] | 0 | 0 | 1 | 2 | 1 | 97943.0 [IQR 884.0, 95374..98907] | G/F/A/S |
| `paged-release` | `recycler-control (candidate pair)` | 5 | 3.80 [IQR 0.07] | 5.25 [IQR 0.07] | 5.87 [IQR 0.59] | 0 | 0 | 1 | 2 | 2 | 97731.0 [IQR 1870.0, 96058..99491] | G/F/A/S |
| `paged-release` | `baseline-2.4.0` | 5 | 3.94 [IQR 0.04] | 5.15 [IQR 0.31] | 6.22 [IQR 1.12] | 0 | 0 | 1 | 2 | 1 | 95789.0 [IQR 805.0, 92996..96530] | G/F/A/S |
| `paged-release` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.70 [IQR 0.26] | 5.25 [IQR 0.48] | 5.78 [IQR 0.64] | 0 | 0 | 1 | 2 | 2 | 95482.0 [IQR 1808.0, 93738..97138] | G/F/A/S |
| `parallax-continuous` | `candidate` | 5 | 4.41 [IQR 0.05] | 5.84 [IQR 0.47] | 8.64 [IQR 0.34] | 0 | 0 | 8 | 4 | 9 | 101245.0 [IQR 4665.0, 96288..105773] | G/F/A/S |
| `parallax-continuous` | `recycler-control (candidate pair)` | 5 | 3.93 [IQR 0.45] | 5.35 [IQR 0.69] | 5.64 [IQR 0.77] | 0 | 0 | 9 | 12 | 12 | 102411.0 [IQR 4723.0, 97532..106909] | G/F/A/S |
| `parallax-continuous` | `baseline-2.4.0` | 5 | 4.16 [IQR 0.86] | 5.39 [IQR 0.47] | 7.43 [IQR 1.61] | 0 | 0 | 8 | 4 | 9 | 98128.0 [IQR 4695.0, 93422..102831] | G/F/A/S |
| `parallax-continuous` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.25 [IQR 0.70] | 5.71 [IQR 0.36] | 8.53 [IQR 3.53] | 0 | 0 | 9 | 12 | 12 | 99416.0 [IQR 4722.0, 94654..103911] | G/F/A/S |
| `scene-handoff` | `candidate` | 5 | 3.93 [IQR 0.18] | 4.77 [IQR 0.18] | 5.61 [IQR 1.38] | 0 | 0 | 11.0 [IQR 0.0, 11..13] | 5.0 [IQR 0.0, 5..7] | 8.0 [IQR 0.0, 8..9] | 98887.0 [IQR 1931.0, 95578..101473] | G/F/A/S |
| `scene-handoff` | `recycler-control (candidate pair)` | 5 | 3.77 [IQR 0.43] | 5.10 [IQR 0.50] | 5.50 [IQR 1.29] | 0 | 0 | 11 | 16 | 16 | 99616.0 [IQR 1984.0, 96643..100553] | G/F/A/S |
| `scene-handoff` | `baseline-2.4.0` | 5 | 4.32 [IQR 0.17] | 5.81 [IQR 0.56] | 6.34 [IQR 0.38] | 0 | 0 | 11 | 6 | 8 | 97727.0 [IQR 4093.0, 93166..101704] | G/F/A/S |
| `scene-handoff` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.81 [IQR 0.29] | 5.31 [IQR 0.83] | 5.99 [IQR 0.72] | 0 | 0 | 11 | 16 | 16 | 98642.0 [IQR 4331.0, 94353..99814] | G/F/A/S |
| `resize-lane-boundary` | `candidate` | 5 | 3.89 [IQR 0.27] | 4.48 [IQR 0.20] | 4.48 [IQR 0.20] | 0 | 0 | 6 | 36 | 36 | 98306.0 [IQR 3412.0, 92212..101374] | G/F/A/S |
| `resize-lane-boundary` | `recycler-control (candidate pair)` | 5 | 3.78 [IQR 0.23] | 4.54 [IQR 0.37] | 4.54 [IQR 0.37] | 0 | 0 | 4 | 40 | 40 | 98782.0 [IQR 3460.0, 95218..102266] | G/F/A/S |
| `resize-lane-boundary` | `baseline-2.4.0` | 5 | 4.04 [IQR 0.37] | 5.70 [IQR 0.91] | 5.70 [IQR 0.91] | 0 | 0 | 90 | 54 | 56 | 99799.0 [IQR 7599.0, 91764..109678] | G/!F/A/S |
| `resize-lane-boundary` | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.67 [IQR 0.45] | 5.41 [IQR 1.37] | 5.41 [IQR 1.37] | 0 | 0 | 4 | 40 | 40 | 100695.0 [IQR 7375.0, 94595..110590] | G/F/A/S |
| `sticky-headers-mutation` | `candidate` | 5 | 4.14 [IQR 0.40] | 5.55 [IQR 0.23] | 6.58 [IQR 0.39] | 0 | 0 | 31 | 3 | 43 | 98378.0 [IQR 3855.0, 94735..102087] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (candidate pair)` | 5 | 4.01 [IQR 0.16] | 4.84 [IQR 0.43] | 5.39 [IQR 1.35] | 0 | 0 | 24 | 27 | 36 | 99411.0 [IQR 3763.0, 95714..102907] | G/F/A/S |
| `sticky-headers-mutation` | `baseline-2.4.0` | 5 | 4.27 [IQR 0.49] | 5.47 [IQR 1.82] | 7.27 [IQR 1.99] | 0 | 0 | 30 | 3 | 36 | 96854.0 [IQR 6317.0, 93270..103206] | G/F/A/S |
| `sticky-headers-mutation` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.50 [IQR 0.06] | 5.89 [IQR 0.48] | 7.88 [IQR 1.10] | 0 | 0 | 24 | 27 | 36 | 100423.0 [IQR 6289.0, 94226..104194] | G/F/A/S |
| `nested-carousels` | `candidate` | 5 | 4.49 [IQR 0.24] | 6.20 [IQR 1.76] | 6.46 [IQR 1.16] | 0 | 0 | 104 | 57 | 89 | 110759.0 [IQR 12442.0, 98305..121836] | G/F/A/S |
| `nested-carousels` | `recycler-control (candidate pair)` | 5 | 4.20 [IQR 0.41] | 6.45 [IQR 1.01] | 7.07 [IQR 0.64] | 0 | 0 | 53 | 47 | 47 | 113371.0 [IQR 12434.0, 101053..124434] | G/F/A/S |
| `nested-carousels` | `baseline-2.4.0` | 5 | 4.30 [IQR 0.35] | 6.72 [IQR 1.82] | 7.40 [IQR 1.19] | 0 | 0 | 83 | 51 | 56 | 113456.0 [IQR 12043.0, 101089..125401] | G/F/A/S |
| `nested-carousels` | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.24 [IQR 0.29] | 7.34 [IQR 1.58] | 8.47 [IQR 1.25] | 0 | 0 | 53 | 47 | 47 | 116145.0 [IQR 12203.0, 103885..128217] | G/F/A/S |
| `variable-height-jump` | `candidate` | 5 | 3.83 [IQR 0.36] | 16.68 [IQR 10.66] | 16.68 [IQR 10.66] | 1.0 [IQR 1.0, 0..1] | 0 | 1023 | 1017 | 44 | 106694.0 [IQR 20719.0, 101890..127479] | G/F/A/S |
| `variable-height-jump` | `recycler-control (candidate pair)` | 5 | 25.18 [IQR 0.53] | 41.86 [IQR 3.98] | 41.86 [IQR 3.98] | 6.0 [IQR 1.0, 5..6] | 0 | 5868 | 5877 | 5877 | 123397.0 [IQR 8630.0, 113760..136951] | G/F/A/S |
| `variable-height-jump` | `baseline-2.4.0` | 5 | 4.00 [IQR 0.29] | 21.35 [IQR 6.49] | 21.35 [IQR 6.49] | 1 | 0 | 1996 | 1993 | 44 | 107454.0 [IQR 25588.0, 101341..133118] | G/F/A/S |
| `variable-height-jump` | `recycler-control (baseline-2.4.0 pair)` | 5 | 25.02 [IQR 0.35] | 42.70 [IQR 5.47] | 42.70 [IQR 5.47] | 5.0 [IQR 1.0, 3..6] | 0 | 5868 | 5877 | 5877 | 122903.0 [IQR 8764.0, 113227..142830] | G/F/A/S |

### Warm Runs — Content, Locale & Accessibility Axes (variable-text / RTL / large font)

| Workload | Axis | Track | N | P50 ms | P95 ms | P99 ms | Overruns | Binds | Measures | PSS KiB | Parity (G/F/A/S) |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `drag-reversal` | variable-text / ltr / 1.0x | `candidate` | 5 | 4.58 [IQR 0.10] | 6.05 [IQR 0.38] | 7.43 [IQR 1.25] | 0 | 1 | 1 | 99414.0 [IQR 3607.0, 93897..103225] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (candidate pair)` | 5 | 4.39 [IQR 0.15] | 5.58 [IQR 0.33] | 6.42 [IQR 0.09] | 0 | 2 | 2 | 100510.0 [IQR 3663.0, 95920..104111] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `baseline-2.4.0` | 5 | 4.47 [IQR 0.09] | 5.85 [IQR 0.06] | 6.24 [IQR 0.20] | 0 | 1 | 1 | 97470.0 [IQR 3702.0, 91672..101010] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.43 [IQR 0.10] | 5.52 [IQR 0.11] | 7.65 [IQR 2.56] | 0 | 2 | 2 | 98470.0 [IQR 3719.0, 94070..101961] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.35 [IQR 0.51] | 5.31 [IQR 0.34] | 5.92 [IQR 0.59] | 0 | 1 | 1 | 105369.0 [IQR 3272.0, 102201..108969] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.28 [IQR 0.49] | 5.35 [IQR 0.16] | 5.69 [IQR 0.60] | 0 | 2 | 2 | 106285.0 [IQR 3452.0, 102887..109901] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `baseline-2.4.0` | 5 | 4.52 [IQR 0.17] | 5.51 [IQR 0.30] | 5.84 [IQR 0.20] | 0 | 1 | 1 | 103570.0 [IQR 3392.0, 100206..106778] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 1.5x | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.15 [IQR 0.74] | 5.58 [IQR 0.39] | 5.85 [IQR 1.08] | 0 | 2 | 2 | 104234.0 [IQR 3380.0, 100926..107746] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `candidate` | 5 | 4.37 [IQR 0.21] | 5.50 [IQR 0.40] | 5.80 [IQR 0.94] | 0 | 1 | 1 | 110607.0 [IQR 1126.0, 109083..113949] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 4.24 [IQR 0.45] | 5.53 [IQR 0.54] | 5.74 [IQR 0.30] | 0 | 2 | 2 | 111327.0 [IQR 2682.0, 108899..113013] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `baseline-2.4.0` | 5 | 4.50 [IQR 0.30] | 6.03 [IQR 0.56] | 6.08 [IQR 0.46] | 0 | 1 | 1 | 107956.0 [IQR 2094.0, 106074..108974] | G/F/A/S |
| `drag-reversal` | variable-text / ltr / 2.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.33 [IQR 0.40] | 5.48 [IQR 0.07] | 6.03 [IQR 0.27] | 0 | 2 | 2 | 109210.0 [IQR 2662.0, 106378..110846] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `candidate` | 5 | 4.32 [IQR 0.17] | 5.64 [IQR 0.74] | 5.88 [IQR 1.28] | 0 | 1 | 1 | 99586.0 [IQR 4062.0, 93978..103597] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 4.13 [IQR 0.36] | 5.75 [IQR 0.50] | 5.91 [IQR 0.21] | 0 | 2 | 2 | 100793.0 [IQR 3889.0, 96153..104484] | G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `baseline-2.4.0` | 5 | 4.31 [IQR 0.30] | 5.55 [IQR 0.64] | 6.83 [IQR 0.46] | 0 | 1 | 1 | 95695.0 [IQR 3945.0, 91580..99755] | !G/F/A/S |
| `drag-reversal` | variable-text / rtl / 1.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.47 [IQR 0.04] | 5.82 [IQR 0.41] | 7.26 [IQR 1.35] | 0 | 2 | 2 | 96993.0 [IQR 1873.0, 94201..100658] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `candidate` | 5 | 3.88 [IQR 0.08] | 5.72 [IQR 0.81] | 7.64 [IQR 1.35] | 0 | 1 | 1 | 104132.0 [IQR 2420.0, 101976..106396] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (candidate pair)` | 5 | 3.61 [IQR 0.71] | 5.06 [IQR 0.31] | 6.05 [IQR 0.76] | 0 | 1 | 2 | 104724.0 [IQR 2384.0, 102400..107136] | G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `baseline-2.4.0` | 5 | 3.75 [IQR 0.61] | 5.30 [IQR 0.22] | 7.59 [IQR 3.13] | 0 | 1 | 2 | 100296.0 [IQR 2252.0, 98058..102368] | !G/F/A/S |
| `paged-release` | variable-text / rtl / 1.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 3.62 [IQR 0.13] | 5.18 [IQR 0.15] | 6.37 [IQR 0.49] | 0 | 1 | 2 | 100568.0 [IQR 2274.0, 98578..102884] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `candidate` | 5 | 4.42 [IQR 0.04] | 6.09 [IQR 0.64] | 8.38 [IQR 0.23] | 0 | 31 | 26.0 [IQR 0.0, 24..26] | 104866.0 [IQR 5288.0, 94467..110022] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (candidate pair)` | 5 | 4.47 [IQR 0.32] | 7.11 [IQR 1.24] | 8.70 [IQR 3.56] | 0 | 24 | 27 | 106124.0 [IQR 5643.0, 97390..111629] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `baseline-2.4.0` | 5 | 4.20 [IQR 0.35] | 6.22 [IQR 0.48] | 6.98 [IQR 1.86] | 0 | 30 | 20 | 98816.0 [IQR 5677.0, 91083..104349] | G/F/A/S |
| `sticky-headers-mutation` | variable-text / ltr / 1.5x | `recycler-control (baseline-2.4.0 pair)` | 5 | 4.52 [IQR 0.48] | 6.09 [IQR 0.82] | 8.39 [IQR 1.43] | 0 | 24 | 27 | 100208.0 [IQR 5565.0, 93798..105719] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `candidate` | 5 | 3.84 [IQR 0.13] | 36.52 [IQR 1.09] | 36.52 [IQR 1.09] | 1 | 433 | 433 | 118653.0 [IQR 79124.0, 96255..198645] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (candidate pair)` | 5 | 36.66 [IQR 3.33] | 63.10 [IQR 0.63] | 63.10 [IQR 0.63] | 6 | 2478 | 2484 | 153130.0 [IQR 22873.0, 134680..187133] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `baseline-2.4.0` | 5 | 4.11 [IQR 0.31] | 37.80 [IQR 10.05] | 37.80 [IQR 10.05] | 2 | 844 | 844 | 125612.0 [IQR 8784.0, 97810..135935] | G/F/A/S |
| `variable-height-jump` | variable-text / ltr / 2.0x | `recycler-control (baseline-2.4.0 pair)` | 5 | 35.69 [IQR 1.96] | 62.35 [IQR 1.83] | 62.35 [IQR 1.83] | 6 | 2478 | 2484 | 166151.0 [IQR 31086.0, 116560..204249] | G/F/A/S |
