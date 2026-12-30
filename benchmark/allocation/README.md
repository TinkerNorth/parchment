# JVM allocation gate

Run these commands from the repository root. Gradle selects the JDK 21 toolchain for the probe, including when the launcher on `PATH` is JDK 17.

```sh
python3 -B benchmark/allocation/gate_test.py
./gradlew -p examples/compose :parchment-compose-native:allocBenchmark
```

The task builds the release code with the locked release runtime dependencies. Kotlin test
fixtures provide access to internal calls without packaging the harness in an AAR. A fresh
`java` process runs the measurements with `-XX:-DoEscapeAnalysis`. The Gradle daemon and the
measurement process can use different JDKs. JDK 21 also uses `-Xbatch` for the standalone CI
gate because concurrent compilation under load can add VM allocations to early trials.
The report records these flags. A paired release comparison requires the reference JDK
(25.0.4.1) and matching flags. Install that JDK and add `-PallocationJavaVersion=25` to
the Gradle command for a paired capture. Use the same `java` version on `PATH` for
the [host capture](../README.md#offline-host-capture). The default JDK 21 run is an
independent budget check.

The task writes `benchmark/build/reports/allocation.json` in the shape of the
`pure_jvm_allocation_probes` section in the [reference capture](../results/baselines/pre_overhaul_baseline.json).
Copy the report before another run replaces it. A completed run writes the measurements
even when a budget fails. Missing counters or an incomplete trial set cannot establish a
zero-byte result.

The gate checks the fourteen names, trial counts and iteration counts in reference order. Each probe
warms up for 1,000 or 2,000 operations and runs five trials of 5,000 or 10,000 operations.
A separate control first warms the sampling loop and verifies that the current thread's
allocation counter observes known byte arrays. No control cost is subtracted from a trial.

The harness prepares all fixtures in reference order before starting their warmups.
The class containing the timed loop has no string literals. These two details matter
because HotSpot can resolve unrelated diagnostic strings on the measuring thread
when compiling a hot method. Each report preserves the integer byte counts in
trial order in `allocated_bytes_by_trial`. The comparator recomputes the minimum,
median and maximum from those counts. Historical reports with only summary
statistics remain readable.

## Allocation limits

The standalone check and the [paired comparison](../scripts/compare_baseline.py) use
the same limits. Both check the median and maximum bytes per operation across trials.
Timing medians are diagnostic.

Six paths that allocated in the original snapshot now require a median of **0 B/op**.
These are the masonry and justified visible-window queries, projected bounds,
same-window viewability, and both same-window and sliding-window playback focus.
Any positive median fails, even if it improves on the original measurement.
A maximum above 1 B/op warns and above 16 B/op fails. Small isolated peaks can
come from VM activity. For example, the [matched capture](../results/baselines/overhaul_host.json)
recorded a maximum of 0.0896 B/op for same-window playback focus with a zero median.

The reference limits also apply to all fourteen paths. When the reference median
is zero, any increase in the median or maximum fails. Otherwise, an increase of
up to 16 B/op warns and a larger increase fails. The stricter limit always applies.
Sliding-window viewability and prefetching still use the reference limits alone.

Two workloads follow the current scrolling implementations. Masonry and justified queries
read the visible count from the engine's reusable index. Projected bounds use the same
twelve card transforms and project their corners directly into the viewport clip test.
Before timing, the harness checks each clip result against the public bounds-returning API.
The projection result measures the scrolling path only. A caller requesting a bounds object
still allocates that object.
