# Viewport geometry parity

Run the host comparison from the repository root with the Android SDK and a JDK available to Gradle.

```sh
python3 benchmark/geometry-parity/run.py
```

Use `--offline` when the Gradle and Robolectric dependencies are already cached. The runner creates two temporary checkouts of baseline revision `92cfb7a5afcb567c55c534e391060b3a3a56205b` and builds the same probe in each. The candidate uses the working tree’s `library/src/main` with the baseline’s toolchain and test dependencies. The baseline gets a test-only copy of the fixed-extent adapter interface so the same list adapter can run on both revisions.

The 183 × 156 px viewport has 3 px cell spacing. Two repeating patterns place differently sized tiles in nonsequential spatial order. The fixed-extent list uses 54 px square rows. Both layouts run with 3, 9 and 67 items, horizontally and vertically, finite and circular, with and without asymmetric padding. Ten observations cover initial layout, forward and reverse movements, and large displacements.

The runner compares all 480 snapshots exactly and exits with a diff on a mismatch. Each snapshot includes the first and last reported visible positions and the left, top, right and bottom bounds of each intersecting adapter row. Both captures are written to `build/reports/geometry-parity/`. The test measures layout geometry on Robolectric. Device timing and snap redraw checks use the separate benchmark and instrumentation suites.
