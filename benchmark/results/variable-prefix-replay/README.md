# Jumping with a stale cumulative row size

A 48,013 px jump in a 1,000,003-row list bound six rows when the adapter supplied exact cumulative heights. A 13 px error in the first fully visible destination row raised that cost to 991 binds. Parchment still reached the same six visible rows and pixel bounds. After the adapter repaired its metadata and advanced its extent generation, the next forward jump again bound six rows. All three trial orders produced these counts on Android 15 and Android 17. [Android 15 records](android-15.jsonl) · [Android 17 records](android-17.jsonl)

| Adapter and jump | Visible rows | Binds | Creates | Native measurements | Prefix queries |
| --- | ---: | ---: | ---: | ---: | ---: |
| Exact, cold forward | 6 | 6 | 1 | 5 | 44 |
| Exact, warm reverse | 5 | 5 | 0 | 0 | 43 |
| Exact, warm forward | 6 | 6 | 1 | 5 | 42 |
| Error on source row 1, cold forward | 6 | 980 | 1 | 1 | 5 |
| Error on destination row 980, cold forward | 6 | 991 | 2 | 793 | 36 |
| Either error still present, reverse | 5 | 979 | 0 | 979 | 0 |
| Either error repaired, next forward | 6 | 6 | 1 | 5 | 44 |
| Repaired, next reverse | 5 | 5 | 0 | 0 | 43 |

A source discrepancy is visible before leaving the initial window. A destination discrepancy becomes observable only after binding new views, so the host pays for the attempted lookup and replays the jump from the previous window. On the following reverse jump the rejected generation receives zero prefix queries. Repairing the prefix and changing its generation restores indexed lookup. Every arm made zero scalar extent queries. A prefix error confined to skipped rows can escape local size checks when it agrees with all observed rows. Applications must supply accurate cumulative sizes throughout the catalog.

## Workload and reproduction

The fixture uses the native implementation from `c0c1ea2`, a 160 × 192 px viewport, and a repeating series of heights of 31, 70, 43, 19 and 82 px. Exclusive prefixes after row 1 or row 980 carry an extra 13 px in the corresponding control. View sizes and IDs stay fixed. The fixture checks each row’s adapter position and all four bounds against an independent walk over actual heights. Each of the three adapter configurations runs first, second and third once per emulator. The exact arm has three jumps. Each error arm adds a reverse jump after repair. Each device produced 33 raw records. [Instrumentation source](../../../library/src/androidTest/java/mobi/parchment/widget/adapterview/VariableExtentBenchmarkInstrumentedTest.java)

The devices were Android 15/API 35, build `AE3A.240806.043/12960925`, and Android 17/API 37.1, build `CP31.260623.012/16064790`, on ARM64 emulator images. The raw wall-clock and UI-thread durations describe those runs. The published physical Pixel 8 experiment uses a smaller catalog and reports its own device timings. [Pixel 8 variable-row study](../pixel-8/recycler-and-input/README.md#variable-height-pixel-scrolls)

With the project emulator selected, run the fixture and read the `ParchmentExtentBench` entries from its instrumentation process.

```sh
./gradlew :library:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=mobi.parchment.widget.adapterview.VariableExtentBenchmarkInstrumentedTest#contradictoryPrefixesReportMeasuredReplayAndNewGenerationRecovery
adb logcat -d -s ParchmentExtentBench:I
```
