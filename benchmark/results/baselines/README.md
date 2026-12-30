# Overhaul host comparison

**0 failures and 1 warning.** The Views sample retained 21,920 more bytes of Parchment DEX code. The separate consumer and the Compose showcase both retained less.

| Release APK | Before (bytes) | After (bytes) | Change | Result |
| --- | ---: | ---: | ---: | --- |
| Six-library R8 consumer | 676,748 | 651,432 | −3.74% | Pass |
| Views sample | 510,532 | 532,452 | +4.29% | Warning |
| Compose showcase | 778,949 | 754,933 | −3.08% | Pass |

These figures count DEX attributed to Parchment libraries using the APK's R8 mapping. In the Views sample, the core library contributed 19,331 additional bytes, RecyclerView added 2,559 and ADPF added 30. The [existing gates](../../README.md#regression-gates) warn above 2% growth and fail above 5%.

## Host results

- All 270 Robolectric trials completed with parity and settlement checks. Across 54 groups of five trials, the medians and maxima matched for creates, binds, measurements, layouts and invalidations. Host timings are diagnostic.
- All 14 allocation probes passed on JDK 25. Both Compose compiler reports passed. All 65 public native classes were stable. Among the 34 public composables, every restartable function was skippable. Counting internal classes as well, the native report recorded 77 unstable classes and 19 with runtime stability, compared with 60 and 23 previously. The showcase had zero of either kind across all named classes. All eight artifact budgets passed.
- The capture includes 67 benchmark tests, 34 targeted library tests and eight native Compose tests. The earlier snapshot ran the eight Compose tests twice, once each on API 35 and 36. The current suite runs them on API 35. A separate run of all eight on API 36 also passed. That supplemental run changed only the SDK annotation in a disposable checkout.

The [original snapshot](pre_overhaul_baseline.json) came from `a97c02cb`. Its working tree state is unknown. The [candidate snapshot](overhaul_host.json) came from the clean local integration commit `02431e45`. Both carry the development build's `3.1.0` version label. The measured code predates the release cut. To identify the candidate independently of the squash commits, the Git tree for `library/src/main` was `065aaae95dfd5b8f7977344c843d9fd883bca928`. The tree for `compose/src/main` was `e56cb0670b65644e1a56a1ccf0b5bf3ad60a0366`. The tree for `compose-native/src/main` was `5413d5e394b8dacdedeff38c78e89c5676605f2a`. The tree for `sample/src/main` was `614977f6a544b9042e5a1e871da8b6d4e81d4b9b`. The tree for `examples/compose/showcase/src/main` was `f6ec101cb1855557caddb21c99c06b7bda4ab285`.

Neither host snapshot includes Android frame timing or device memory. The [separate emulator comparison](../paired-carousel/README.md) records threshold failures, including failures when comparing the same APK to itself. Physical phone and TV performance remain unverified.

## Allocation check history

The first capture with the optimized draw code failed the maximum allocation
check on Cover Flow. The [investigation and raw counts](allocation-setup/README.md)
show both failures, the harness correction and the independent JVM checks.

## Reproduce the comparison

Run from the repository root with Python 3.11 or later. The [capture instructions](../../README.md#offline-host-capture) describe how to measure a new revision.

```sh
out=$(mktemp -d)
python3 -B benchmark/scripts/compare_baseline.py \
  benchmark/results/baselines/pre_overhaul_baseline.json \
  benchmark/results/baselines/overhaul_host.json \
  --markdown "$out/comparison.md" --json "$out/comparison.json"
python3 -B benchmark/results/paired-carousel/summary.py
python3 -B benchmark/results/paired-carousel/summary.py --series first
python3 -B benchmark/results/paired-carousel/summary.py --series verification
python3 -B benchmark/results/paired-carousel/summary.py --series draw-change
```
