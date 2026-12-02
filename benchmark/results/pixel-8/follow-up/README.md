# Carousel repeat and foreground memory

## Carousel repeat

The primary run tested the merged build first. This repeat tested the preceding main first, then the merged build. Each workload has its own warmup pair and five measured pairs. The carousel uses a two-card Parchment cache and the per-tile RecyclerView grid. Median P95 values are in milliseconds. The ratio is the median of the five within-pair Parchment / RecyclerView ratios.

| Workload | Build | Parchment P95 | RecyclerView P95 | Paired ratio | Parchment lower |
| --- | --- | ---: | ---: | ---: | ---: |
| steady | before | 5.03 | 4.94 | 0.907× | 3/5 |
| jump | before | 8.57 | 7.48 | 1.033× | 2/5 |
| steady | after | 4.52 | 5.34 | 0.972× | 4/5 |
| jump | after | 7.46 | 7.48 | 0.984× | 3/5 |

[Repeat before](replicate-before.jsonl) · [Repeat after](replicate-after.jsonl)

## Foreground memory

At 120 Hz the fixed-step steady workload is shorter than on the earlier 60 Hz emulator. Both hardware APKs use a 500 ms post-launch delay before sampling the benchmark process. Each pair cold-launches each engine via USB with the same card data and viewport. The runner validates the cold launch, motion, and result delivery after the foreground capture. One accepted warmup pair per scene is excluded. Three earlier candidate list warmup pairs were also excluded because one process had already finished before the snapshot could be verified. The measured pairs required no retries. [Excluded warmup attempts](memory-warmup-attempts.jsonl) PSS is process proportional set size, reported in KiB. The paired differences are Parchment minus RecyclerView.

| Build | Scene | Parchment PSS | RecyclerView PSS | Paired difference | Range of paired differences | Private Java heap difference |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| before | list | 87672.5 | 88151 | -436.5 | -870 to +4480 | +28 |
| before | carousel | 87709 | 88405 | -558 | -810 to +114 | +42 |
| after | list | 86955.5 | 87315.5 | -401.5 | -901 to +60 | +24 |
| after | carousel | 86908.5 | 87414 | -600 | -965 to -86 | +26 |

These samples describe foreground process memory during this fixture. Peak retained card memory and allocation rate require separate measurements. Device identifiers and raw process details have been omitted from these exports. [Memory before](memory-before.jsonl) · [Memory after](memory-after.jsonl)
