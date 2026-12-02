# Steady-list presentation cadence on Pixel 8

In one physical-device trace per engine, the Pixel 8 presented all 48 scrolling updates from both lists at approximately 120 Hz. The longest interval was 8.511 ms for Parchment and 8.363 ms for RecyclerView. These recordings cover steady motion with lightweight cards. A comparison of longer tails would require additional recordings.

| Engine | Presented updates | Presentation span | Effective rate | Median interval | p95 interval | Longest interval |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Parchment | 48 | 390.532 ms | 120.35 Hz | 8.308 ms | 8.373 ms | 8.511 ms |
| RecyclerView | 48 | 390.566 ms | 120.34 Hz | 8.310 ms | 8.352 ms | 8.363 ms |

## Measurement

1. Record five seconds of the Perfetto data source `android.surfaceflinger.frametimeline` while the benchmark runs its steady list workload. Parchment used its default cache capacity of two tiles.
2. Verify that the fixture scrolled 8 px on each of 48 updates, moved from 0 to 384 px, and recorded 48 window frames with zero missing or invalid frame reports. For each engine, the Activity's buffer layer had an initial group of 25 buffer updates, then a single group with 48 distinct app frame tokens. Their separation was 108.041 ms for Parchment and 108.235 ms for RecyclerView. A gap greater than 60 ms separates these groups in this fixture. The 48-token group spans the measured movement. [Benchmark workload](../../../src/main/java/mobi/parchment/benchmark/BenchmarkActivity.java)
3. For each motion token, take its app surface frame's display token. Exclude dropped app frames, then join each display token to its actual SurfaceFlinger display frame. Use the display frame's **end timestamp**, when the compositor recorded presentation. Require one valid display-frame end per token, deduplicate shared display tokens and coincident presentation times, and sort the resulting timestamps. Both traces had zero drops and 48 distinct presentations. [SurfaceFlinger implementation](https://android.googlesource.com/platform/frameworks/native/+/0e8452bba5108587a688c2e90c8c57a8cef19ae8/services/surfaceflinger/FrameTimeline/FrameTimeline.cpp)
4. Compute the 47 adjacent presentation intervals. Effective rate is 47 divided by the time in seconds between the first and last presentation. Percentiles use nearest rank. The benchmark's full measurement windows, including settle callbacks, were 473.597 and 473.693 ms respectively. FrameTimeline measures when new window buffers reach the display. Repeated scans of an unchanged buffer do not produce another presentation in this measurement. [Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline)

The aggregate records include motion submission spans, presentation spans, interval counts, and fixture elapsed times. [Machine-readable results](steady-list.jsonl)
