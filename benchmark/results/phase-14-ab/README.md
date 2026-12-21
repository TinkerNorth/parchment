# Phase 14 Opt-In Capabilities — Dedicated A/B Benchmark Report

## Hardware & Experimental Controls

- **Device(s)**: Pixel 8 (API 37)
- **Observed Display Refresh Rate (median)**: 120.0 Hz
- **Total Measured Trials**: 140
- **Validation Status**: PASS (0 errors, 0 warnings)
- **Counterbalancing**: Paired ABBA blocks (`control, treatment, treatment, control`; mean within-block order index = `1.5` for both arms)
- **Isolation**: `am force-stop mobi.parchment.benchmark` before every trial, non-debuggable `<profileable/>` release APK precompiled via `cmd package compile -f -m speed`
- **Thermal Status (Before / After)**: `{'NONE': 140}` / `{'NONE': 140}`

## Executive Summary

| Scenario | PR | Trials (A/B) | Primary Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `touch-prediction` | #249 | 10/10 | Batched History Samples | 117.50 [117..118] | 5 [3.50..5] | -112.50 [-113..-112.50] | -95.7% |
| `agsl-carousel-mask` | #250 | 10/10 | Frame Total P50 | 4.701 ms [4.610..4.739] | 4.836 ms [4.752..4.871] | +0.137 ms [+0.128..+0.270] | +2.9% |
| `downsampled-blur` | #250 | 10/10 | GPU P50 | 1.267 ms [1.180..1.375] | 0.963 ms [0.954..1.035] | -0.284 ms [-0.315..-0.281] | -22.4% |
| `fling-layer-cache` | #250 | 10/10 | GPU P50 | 1.877 ms [1.856..1.908] | 1.875 ms [1.726..6.713] | +2.329 ms [+2.295..+2.374] | +124.1% |
| `hwc-parallax-plane` | #251 | 10/10 | GPU P50 | 1.767 ms [1.755..1.794] | 1.397 ms [1.370..1.424] | -0.390 ms [-0.398..-0.376] | -22.1% |
| `adpf-workload-hints` | #252 | 10/10 | Cold-Burst First-6 P95 | 13.232 ms [12.150..14.371] | 13.229 ms [12.920..13.564] | -0.113 ms [-0.317..+0.505] | -0.9% |
| `compiled-layout-factory` | #253 | 10/10 | Bulk Create CPU / Card (200x) | 175.11 us [174.06..175.95] | 152.36 us [151.69..153.51] | -21.44 us [-24.51..-19.33] | -12.2% |

## Detailed Per-Scenario Results

### 1. `touch-prediction` — 240 Hz Unbuffered Touch Ingestion + Visual Drag Prediction (#249)

- **Control (A)**: `setTouchPredictionEnabled(false)` (VSYNC-batched, no prediction)
- **Treatment (B)**: `setTouchPredictionEnabled(true)` (unbuffered + visual prediction)
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `maxHoldResidualPredictionPx=0.0`, `treatmentEnabledCount=10`, `controlDisabledCount=10`
- **Notes**: Disclosure: `Phase14AbInjector` uses `UiAutomation.injectInputEvent` at 240 Hz (`4 ms` spacing) to exercise `InputDispatcher -> ViewRootImpl`, not physical touch-IC digitizer scanout. `holdResidualPredictionPx` asserts `0.0` during stationary hold and post-`ACTION_UP`.

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| Batched History Samples | 117.50 [117..118] | 5 [3.50..5] | -112.50 [-113..-112.50] | -95.7% |
| Raw MOVE Events Delivered | 56 [56..56.75] | 115 [115..116] | +59 [+59..+59.50] | +105.4% |
| Touch Callbacks / Frame | 1.00 cb/f [1.00..1.00] | 2.04 cb/f [2.04..2.04] | +1.04 cb/f [+1.04..+1.04] | +104.4% |
| Event-to-Draw Latency P50 | 6.453 ms [6.380..6.574] | 4.194 ms [4.052..4.274] | -2.275 ms [-2.358..-2.226] | -35.3% |
| Event-to-Draw Latency P95 | 7.570 ms [7.411..7.642] | 6.163 ms [6.095..6.390] | -1.314 ms [-1.411..-1.145] | -17.4% |
| Visual Lead P50 | 0 px [0..0] | 20.84 px [20.83..20.86] | +20.85 px [+20.83..+20.86] | N/A |
| Visual Lead P95 | 0 px [0..0] | 21.66 px [21.54..21.87] | +21.58 px [+21.57..+21.69] | N/A |
| Effective Lag Reduction | 0.000 ms [0.000..0.000] | 10.439 ms [10.427..10.464] | +10.443 ms [+10.428..+10.461] | N/A |
| Hold Residual Prediction | 0 px [0..0] | 0 px [0..0] | 0 px [0..0] | N/A |
| Frame Total P50 | 4.293 ms [4.169..4.403] | 3.937 ms [3.889..4.023] | -0.321 ms [-0.372..-0.201] | -7.5% |
| Frame Total P95 | 6.112 ms [5.978..6.141] | 5.644 ms [5.456..5.709] | -0.381 ms [-0.649..-0.090] | -6.2% |
| Frame Total P99 | 7.446 ms [6.584..7.932] | 6.074 ms [5.884..7.064] | -0.587 ms [-1.676..-0.313] | -7.9% |
| Input P50 | 0.776 ms [0.753..0.820] | 0.003 ms [0.003..0.003] | -0.766 ms [-0.776..-0.762] | -98.7% |
| Layout/Measure P50 | 0.068 ms [0.067..0.072] | 0.095 ms [0.088..0.100] | +0.023 ms [+0.017..+0.030] | +34.0% |
| Draw P50 | 0.015 ms [0.014..0.015] | 0.066 ms [0.061..0.073] | +0.052 ms [+0.049..+0.053] | +359.6% |
| 120 Hz Overruns | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| Allocated Bytes | 32,768 bytes [32,768..65,536] | 32,768 bytes [32,768..57,344] | 0 bytes [-16,384..+16,384] | 0.0% |

### 2. `agsl-carousel-mask` — AGSL SDF Rounded Carousel Masking (#250)

- **Control (A)**: `setHardwareShaderMaskingEnabled(false)` (outline clip fallback)
- **Treatment (B)**: `setHardwareShaderMaskingEnabled(true)` (API 33+ AGSL SDF shader)
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `treatmentAgslActiveCount=10`, `controlAgslActiveCount=0`, `treatmentTotal=10`, `controlTotal=10`
- **Notes**: Quality-vs-GPU-cost structural measurement: AGSL SDF delivers sub-pixel anti-aliased rounded morphing across `48dp..156dp` multi-browse preview cards (2 large lanes on Pixel 8) via a per-window `RuntimeShader` pass while verifying 120 Hz frame-budget headroom.

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| Frame Total P50 | 4.701 ms [4.610..4.739] | 4.836 ms [4.752..4.871] | +0.137 ms [+0.128..+0.270] | +2.9% |
| Frame Total P95 | 6.383 ms [6.145..6.483] | 6.987 ms [6.819..7.210] | +0.655 ms [+0.520..+0.748] | +10.3% |
| Frame Total P99 | 6.968 ms [6.825..7.323] | 8.019 ms [7.781..8.610] | +0.975 ms [+0.929..+1.179] | +14.0% |
| Draw P50 | 0.119 ms [0.116..0.120] | 0.101 ms [0.095..0.104] | -0.020 ms [-0.022..-0.014] | -16.5% |
| Draw P95 | 0.573 ms [0.447..0.622] | 0.464 ms [0.418..0.514] | -0.072 ms [-0.078..-0.072] | -12.6% |
| Sync P50 | 0.115 ms [0.111..0.118] | 0.133 ms [0.128..0.135] | +0.017 ms [+0.016..+0.018] | +15.1% |
| Command Issue P50 | 1.142 ms [1.108..1.159] | 1.603 ms [1.500..1.713] | +0.460 ms [+0.447..+0.507] | +40.3% |
| GPU P50 | 1.382 ms [1.369..1.390] | 1.068 ms [1.028..1.105] | -0.316 ms [-0.356..-0.298] | -22.8% |
| GPU P95 | 2.574 ms [2.537..2.803] | 2.600 ms [2.324..2.660] | -0.172 ms [-0.237..-0.123] | -6.7% |
| GPU P99 | 3.236 ms [3.064..3.318] | 3.099 ms [2.985..3.274] | -0.155 ms [-0.185..+0.000] | -4.8% |
| 120 Hz Overruns | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| Dropped Frames | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| Allocated Bytes | 81,920 bytes [65,536..98,304] | 163,840 bytes [163,840..163,840] | +98,304 bytes [+65,536..+98,304] | +120.0% |
| PSS Memory | 92,759.5 KB [92,475..92,779.5] | 115,333.5 KB [115,181..115,771] | +22,758 KB [+22,709..+22,798.5] | +24.5% |

### 3. `downsampled-blur` — Quarter-Res `BlurEffects.DownsampledBlur` vs Full-Res `BlurEffects.apply` (#250)

- **Control (A)**: `BlurEffects.apply(list, 24dp)` (full-resolution `RenderEffect`)
- **Treatment (B)**: `BlurEffects.DownsampledBlur(0.25f)` (quarter-res `RenderNode`, 16x fewer fragments)
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `controlFullResAppliedCount=10`, `treatmentDownsampledDrawsMedian=180.0`
- **Notes**: Strict apples-to-apples single-draw-per-frame comparison over a live 180-frame scrolling list at `24dp` blur radius (`discard()` deferred to `onDetachedFromWindow()`).

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| GPU P50 | 1.267 ms [1.180..1.375] | 0.963 ms [0.954..1.035] | -0.284 ms [-0.315..-0.281] | -22.4% |
| GPU P95 | 2.777 ms [2.586..2.952] | 2.552 ms [2.268..2.834] | +0.140 ms [-0.569..+0.284] | +5.1% |
| GPU P99 | 3.564 ms [3.203..3.659] | 3.203 ms [2.945..3.441] | -0.218 ms [-0.653..+0.212] | -6.1% |
| Frame Total P50 | 4.815 ms [4.621..5.061] | 4.654 ms [4.496..4.794] | +0.075 ms [-0.326..+0.079] | +1.6% |
| Frame Total P95 | 7.323 ms [7.048..7.665] | 7.062 ms [6.621..7.225] | -0.328 ms [-0.531..+0.300] | -4.5% |
| Frame Total P99 | 9.081 ms [8.842..9.667] | 8.384 ms [8.254..9.507] | -0.114 ms [-0.935..+0.113] | -1.3% |
| Command Issue P50 | 1.628 ms [1.528..1.941] | 1.681 ms [1.507..1.748] | -0.011 ms [-0.236..+0.087] | -0.7% |
| Command Issue P95 | 3.999 ms [3.828..4.112] | 3.717 ms [3.576..3.857] | -0.251 ms [-0.583..+0.115] | -6.3% |
| Draw P50 | 0.050 ms [0.048..0.053] | 0.078 ms [0.075..0.082] | +0.028 ms [+0.025..+0.029] | +54.6% |
| Draw P95 | 0.134 ms [0.116..0.167] | 0.220 ms [0.192..0.268] | +0.084 ms [+0.059..+0.113] | +62.2% |
| 120 Hz Overruns | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| Dropped Frames | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| PSS Memory | 113,500.5 KB [113,390.2..113,722.5] | 94,531 KB [94,490.5..94,646.8] | -18,920 KB [-19,199..-18,895] | -16.7% |
| Allocated Bytes | 32,768 bytes [32,768..65,536] | 65,536 bytes [32,768..65,536] | +16,384 bytes [0..+16,384] | +50.0% |

### 4. `fling-layer-cache` — Fast-Fling Ephemeral `RenderNode` Layer Caching (#250)

- **Control (A)**: `setFlingLayerCachingEnabled(false)`
- **Treatment (B)**: `setFlingLayerCachingEnabled(true)` (API 29+ ephemeral `RenderNode`)
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `treatmentPeakCachedLayersMedian=8.0`, `maxPostSettleCachedLayers=0`
- **Notes**: Measured on eligible static `SparklineCardView` items (4 `TextView`s + 24-segment vector sparkline) under a `6500 px/s` fling. Primary GPU/command-issue/frame timings capture compositor replay savings while `childOnDrawCount` serves as a diagnostic UI-recording counter; `postSettleCachedLayers` verifies immediate discard (`0`) with zero persistent VRAM leak. Trade-off: promoting all visible cards synchronously on the first fling frame creates a 1-frame rasterization spike (`totalMsP99`) that can occasionally shift the Mali GPU into a queued fence state (bimodal `gpuMsP50`), which is why fling layer caching remains opt-in.

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| GPU P50 | 1.877 ms [1.856..1.908] | 1.875 ms [1.726..6.713] | +2.329 ms [+2.295..+2.374] | +124.1% |
| GPU P95 | 2.942 ms [2.791..3.141] | 3.415 ms [3.341..8.071] | +2.768 ms [+2.669..+3.050] | +94.1% |
| Command Issue P50 | 1.844 ms [1.739..1.971] | 0.618 ms [0.568..0.745] | -1.160 ms [-1.184..-1.142] | -62.9% |
| Frame Total P50 | 5.624 ms [5.513..5.717] | 4.694 ms [4.292..9.898] | +1.459 ms [+1.232..+1.671] | +25.9% |
| Frame Total P95 | 8.224 ms [7.543..8.769] | 7.371 ms [6.412..10.507] | +0.240 ms [+0.073..+0.444] | +2.9% |
| Frame Total P99 | 10.548 ms [9.642..12.260] | 17.831 ms [15.933..19.769] | +5.893 ms [+5.850..+6.119] | +55.9% |
| Draw P50 | 0.069 ms [0.064..0.082] | 0.076 ms [0.072..0.081] | +0.002 ms [+0.001..+0.004] | +2.2% |
| Draw P95 | 0.307 ms [0.251..0.341] | 0.355 ms [0.346..0.424] | +0.070 ms [+0.056..+0.098] | +22.7% |
| Draw P99 | 0.804 ms [0.681..1.227] | 0.812 ms [0.756..0.903] | -0.086 ms [-0.411..+0.066] | -10.7% |
| Sync P50 | 0.110 ms [0.106..0.113] | 0.104 ms [0.099..0.107] | -0.007 ms [-0.008..-0.006] | -6.3% |
| Sparkline `onDraw` Calls (diag) | 6 [6..6] | 6 [6..6] | 0 [0..0] | 0.0% |
| 120 Hz Overruns | 0 [0..0] | 1 [1..1] | +1 [+1..+1] | N/A |
| Dropped Frames | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| Scroll Distance | 2,462 px [2,462..2,462] | 2,462 px [2,462..2,462] | 0 px [0..0] | 0.0% |
| Post-Settle PSS | 120,843 KB [120,556.5..120,930.5] | 136,772 KB [136,626..137,469.2] | +16,397.5 KB [+16,040..+16,473.5] | +13.6% |

### 5. `hwc-parallax-plane` — API 34+ HWC Hardware Background Parallax Plane (#251)

- **Control (A)**: `setHardwareBackgroundPlaneEnabled(false)` (Canvas background draw)
- **Treatment (B)**: `setHardwareBackgroundPlaneEnabled(true)` (`ParchmentParallaxPlane` HWC overlay)
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `treatmentActiveCount=10`, `treatmentSfCompositionCounts={'DEVICE': 10}`, `controlSfCompositionCounts={'NONE': 10}`, `sampleSfMatchedRow=ParchmentParallaxPlane#220735 | 15 |            0 |     DEVICE |          0 |    0  650 1080 1750 |  838.0    0.0 1918.0 1100.0 |                                              [*]`
- **Notes**: Measurement freezes at frame 180 before emitting `PHASE14_ACTIVE`, after which live `dumpsys SurfaceFlinger --hwclayers` verifies `ParchmentParallaxPlane` `DEVICE` composition during an unmeasured scrolling tail so dump overhead never contaminates `FrameMetrics`. Trade-offs: slight `pssKb` graphics-buffer overhead for double-buffered `HardwareBuffer` slots and a 1-frame tile-handoff tail spike (`totalMsP99` / `overrunCount`).

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| GPU P50 | 1.767 ms [1.755..1.794] | 1.397 ms [1.370..1.424] | -0.390 ms [-0.398..-0.376] | -22.1% |
| GPU P95 | 2.815 ms [2.761..2.962] | 2.635 ms [2.499..2.820] | -0.210 ms [-0.595..-0.008] | -7.5% |
| GPU P99 | 3.379 ms [3.247..3.481] | 3.227 ms [3.184..3.313] | -0.176 ms [-0.414..+0.102] | -5.2% |
| Command Issue P50 | 1.835 ms [1.775..1.970] | 0.565 ms [0.551..0.613] | -1.231 ms [-1.355..-1.151] | -67.1% |
| Draw P50 | 0.024 ms [0.023..0.026] | 0.016 ms [0.015..0.019] | -0.003 ms [-0.008..-0.002] | -10.9% |
| Draw P95 | 0.146 ms [0.102..0.155] | 0.117 ms [0.103..0.157] | +0.006 ms [-0.015..+0.023] | +4.0% |
| Frame Total P50 | 5.500 ms [5.405..5.597] | 3.624 ms [3.604..3.700] | -1.594 ms [-1.714..-1.493] | -29.0% |
| Frame Total P95 | 8.226 ms [8.012..8.459] | 5.645 ms [5.503..6.041] | -2.521 ms [-2.675..-2.195] | -30.6% |
| Frame Total P99 | 10.701 ms [10.217..10.856] | 13.052 ms [11.682..15.509] | +2.601 ms [+2.458..+3.056] | +24.3% |
| Sync P50 | 0.104 ms [0.101..0.104] | 0.106 ms [0.101..0.114] | +0.003 ms [+0.002..+0.015] | +2.7% |
| Background `dispatchDraw` Calls (total) | 6 [6..6] | 9 [9..9] | +3 [+3..+3] | +50.0% |
| Background Child `onDraw` Calls (diag) | 3 [3..3] | 15 [15..15] | +12 [+12..+12] | +400.0% |
| 120 Hz Overruns | 0 [0..0] | 1 [1..1] | +1 [+1..+1] | N/A |
| PSS Memory | 142,374.5 KB [142,292..142,572.5] | 153,716 KB [153,355.2..153,863.5] | +11,198.5 KB [+11,187.5..+11,614] | +7.9% |

### 6. `adpf-workload-hints` — API 36+ ADPF Power HAL Workload Hints (#252)

- **Control (A)**: `setWorkloadHintSink(null)`
- **Treatment (B)**: `AdpfWorkloadHintSink.create()` across 5 x 1,500 ms idle-dwell -> cold-burst cycles
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `adpfAvailableCount=10`, `adpfSessionActiveCount=10`, `dispatchedHintsMedian=8.0`, `dispatchedHintsTotal=80`, `acceptedHintsTotal=80`, `rateLimitedHintsTotal=0`, `lastResultCodeCounts={'RESULT_OK': 10}`
- **Notes**: Exercises `TOUCH_DOWN`, `FLING_START`, and `PROGRAMMATIC_JUMP` bursts after true 1,500 ms idle dwells (zero UI/Choreographer work). On Pixel 8, Android HWUI already runs a platform ADPF session and input boost wakes CPUs on touch, so cold-burst deltas may be modest positive or neutral within IQR while verifying live Power HAL delivery and zero JNI/IPC regression.

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| Cold-Burst First-6 P50 | 4.953 ms [4.788..5.143] | 5.107 ms [4.991..5.262] | +0.165 ms [+0.044..+0.259] | +3.3% |
| Cold-Burst First-6 P95 | 13.232 ms [12.150..14.371] | 13.229 ms [12.920..13.564] | -0.113 ms [-0.317..+0.505] | -0.9% |
| Cold-Burst First-6 Max | 15.632 ms [14.386..16.465] | 14.478 ms [13.963..16.076] | -0.281 ms [-0.303..+0.023] | -1.8% |
| Cold-Burst First-6 Overruns | 0 [0..0.75] | 0 [0..0] | 0 [-0.50..0] | N/A |
| Overall Frame Total P50 | 5.073 ms [4.901..5.151] | 5.147 ms [5.018..5.236] | +0.075 ms [-0.099..+0.181] | +1.5% |
| Overall Frame Total P95 | 8.451 ms [8.099..8.940] | 8.885 ms [8.721..9.115] | +0.257 ms [+0.204..+0.455] | +3.0% |
| Overall Frame Total P99 | 11.952 ms [11.240..12.686] | 11.873 ms [11.472..12.495] | +0.425 ms [-0.983..+1.096] | +3.6% |
| Layout/Measure P50 | 0.113 ms [0.108..0.116] | 0.116 ms [0.113..0.118] | +0.005 ms [+0.001..+0.006] | +4.4% |
| Layout/Measure P95 | 0.239 ms [0.214..0.254] | 0.250 ms [0.228..0.263] | +0.013 ms [+0.003..+0.018] | +5.4% |
| Overall 120 Hz Overruns | 0 [0..0.75] | 0 [0..0.75] | 0 [-0.50..+0.50] | N/A |
| Dropped Frames | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |

### 7. `compiled-layout-factory` — Build-Time XML `layout-compiler` (`TypedViewFactory`) vs `LayoutInflater` (#253)

- **Control (A)**: `LayoutInflater.inflate(R.layout.phase14_bench_card, parent, false)`
- **Treatment (B)**: `Phase14BenchCardFactory.INSTANCE.createView(context, parent, 0)`
- **Design**: 5 ABBA block(s) (10 Control + 10 Treatment measured trials)
- **Structural Verification**: `structuralParityPassedCount=20`, `totalTrials=20`, `cardViewCount=9`
- **Notes**: Combines 200-card isolated creation (CPU, wall time, allocation bytes, plus automated 9-view tree/ID/dimension parity check) with 60-card live 120 Hz cold-scroll `StagedAdapter` integration (`cacheSize=0`, `prefetchCount=0`).

| Metric | Control Median [Q1..Q3] | Treatment Median [Q1..Q3] | Paired ABBA Block Delta [Q1..Q3] | % Change |
| --- | --- | --- | --- | --- |
| Bulk Create CPU / Card (200x) | 175.11 us [174.06..175.95] | 152.36 us [151.69..153.51] | -21.44 us [-24.51..-19.33] | -12.2% |
| Bulk Create Wall / Card (200x) | 176.55 us [175.43..177.62] | 153.54 us [152.67..155.10] | -21.55 us [-23.94..-20.45] | -12.2% |
| Bulk Create Alloc / Card | 15,073.3 bytes [15,073.3..15,073.3] | 15,073.3 bytes [15,073.3..15,073.3] | 0 bytes [0..0] | 0.0% |
| Cold-Scroll `createView` Total CPU | 47.439 ms [46.041..48.848] | 46.068 ms [43.214..48.941] | -1.131 ms [-1.309..+0.689] | -2.4% |
| Cold-Scroll `createView` Avg CPU | 790.66 us [767.35..814.13] | 767.80 us [720.24..815.68] | -18.85 us [-21.82..+11.48] | -2.4% |
| Cold-Scroll Frame Total P50 | 5.359 ms [5.301..5.430] | 5.461 ms [5.372..5.556] | +0.116 ms [-0.018..+0.285] | +2.2% |
| Cold-Scroll Frame Total P95 | 7.663 ms [7.323..7.922] | 8.733 ms [8.155..9.085] | +0.921 ms [+0.772..+1.161] | +12.0% |
| Cold-Scroll Frame Total P99 | 8.751 ms [8.410..9.593] | 10.480 ms [9.794..11.854] | +2.055 ms [+0.024..+2.167] | +23.5% |
| Cold-Scroll Layout/Measure P50 | 0.082 ms [0.076..0.083] | 0.093 ms [0.091..0.095] | +0.013 ms [+0.012..+0.014] | +16.0% |
| Cold-Scroll Layout/Measure P95 | 0.139 ms [0.130..0.149] | 0.155 ms [0.148..0.159] | +0.016 ms [+0.015..+0.017] | +11.2% |
| Cold-Scroll Overruns | 0 [0..0] | 0 [0..0] | 0 [0..0] | N/A |
| Cold-Scroll Allocated Bytes | 1,343,488 bytes [1,343,488..1,368,064] | 1,310,720 bytes [1,310,720..1,310,720] | -32,768 bytes [-49,152..-16,384] | -2.4% |
