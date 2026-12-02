# Reproducing the styled-card experiments

The fixture compares a one-item and two-item Parchment prefetch budget, and compares worker-prepared and UI-built listings in Parchment and RecyclerView. Each comparison uses a single release APK. All builds render the circular 192 × 128 px carousel from the existing Pixel 8 styled-listing benchmark.

| Build | Library sources | APK SHA-256 |
| --- | --- | --- |
| `paired` | Base `df9ed23` with paired candidate admission and frame timeline deadlines | `3687481ed0a061473d7414b4d9e7cbe1f0c66cb4c1b9658aa5c4d1d8781fd772` |
| `prepared` | Same base with a development snapshot of the preparation queue, recycler and row lifecycle interface | `2025091554c843de884ee2517d75b18ec9fa4cc603c4c45c0ae10bf0f8e1eb4a` |
| `integrated-paired` | Entire production library at `30ce63f1dc46c55dacc4332ee27a20ce2aae63d1` | `daaf1006d797c687f34a6894f3e5c09abeaab4f98dc192313310846bc9b8388c` |
| `integrated-prepared` | Entire production library at `30ce63f1dc46c55dacc4332ee27a20ce2aae63d1` | `b39778786ae73ec986b81166ed2244f29c6a1f5a401d4d62f37bd496373af20a` |
| `final-paired` | Entire production library at `ca862199a65f4f001b4eac552a17d0f149b15660` | `c6d9b4bf4b38de57cff7cc94a6e63319f0689d34b00910fcbba905233df942e2` |
| `final-prepared` | Entire production library at `ca862199a65f4f001b4eac552a17d0f149b15660` | `60f8d160af83172de693268ae48671929cba6dfa53170a8f7d29348d7b8f2135` |

The integrated builds include sparse update and partial jump retention, teardown invalidation of in-flight work, the immutable preparation queue, nested fling dispatch, and protection of an already-cached sibling entering with a missing tile. Each adds the same two bind counters. The ordinary-arm adapter implements the classic UI binding contract in the paired APK. In the preparation APK its preparation hook returns an empty key on the unprepared arm. Neither experiment installs a nested-fling bridge.

The final builds keep the same application, runner, CPU measurements and bind counters as their integrated counterparts. Their production core additionally preserves typed scrap across incompatible jumps, accounts for donor transience when budgeting binds and revalidates adapter ownership during binding.

The earlier `prepared` build replaced five files in the paired core. The patch contains the exact `AdapterViewManager.java`, `AdjacentPrefetch.java`, `ItemContentAdapter.java`, `ItemPreparations.java`, and `RowLifecycle.java` changes. Its manager contains partial jump retention and sparse invalidation support. It does not use the integrated layout manager, the teardown generation increment added in `867489b`, or the sibling-victim guard in `30ce63f`. Results from those original builds describe isolated feature snapshots.

## Build

Start from a clone containing the commits above, an Android SDK, a Gradle-compatible JDK, and the cached dependencies for offline builds. Each output directory must be new.

```sh
./reproduce.sh /path/to/parchment /tmp/styled-paired final-paired --offline
./reproduce.sh /path/to/parchment /tmp/styled-prepared final-prepared --offline
```

The script reconstructs the benchmark application from `df9ed23f7ead02e5f54c7e603e241d648f006364`. For integrated and final modes it replaces the entire production library source tree with the revision listed above, then applies the counter patch. Each prepared build runs four Robolectric API 35 native-graphics tests. They compare worker-computed and synchronous pixels and accessible labels, check both jump endpoints, detect hidden text or stale labels, and verify that a retained card releases its superseded text layouts.

A squash merge preserves the branch commits in the pull-request ref. If the integrated revision is missing locally, fetch it with `git fetch origin pull/126/head`.

The verifier compares the SHA-256 of every ZIP entry except the generated checkout metadata at `META-INF/version-control-info.textproto`. The APK signing block is outside the ZIP entries. A rebuilt archive can have a different SHA-256 with identical code and resources. The manifests list 105 entries for the paired APKs and 106 for the prepared APKs.

## Device comparisons

The device runner installs the selected release APK and requests ART speed compilation. It writes to a new JSONL file and retains attempted comparisons and failures.

```sh
python3 scripts/run_styled_fixture.py /tmp/styled-paired/work/scripts/paired_styled_prefetch.py \
  --serial "$SERIAL" --apk /tmp/styled-paired/final-paired.apk \
  --output /tmp/paired.samples.jsonl --warmups 1 --repetitions 8
python3 scripts/run_styled_fixture.py /tmp/styled-prepared/work/scripts/prepared_styled.py \
  --serial "$SERIAL" --apk /tmp/styled-prepared/final-prepared.apk \
  --output /tmp/prepared.samples.jsonl --warmups 1 --repetitions 8
```

The paired runner alternates the one- and two-item budgets. The preparation runner balances the order of four arms across blocks of four repetitions. Each engine runs with and without preparation. Both default to reverse and fling workloads. Use `--workload steady` for a single forward drag and `--cache-size` to specify the Parchment bound-view budget. Measurements for different cache sizes belong in separate files.

The four-arm experiment uses the same bounded two-item preparation queue and a single worker per activity in both engines. Parchment proposes its own upcoming patterned candidates. RecyclerView forwards the first two positions reported by its adjacent prefetch registry. The engines can offer different positions and amounts of lead time. A worker start and a successful prepared bind measure different events. A prepared-enabled arm with zero hits measures queue overhead and synchronous fallback work.

Each arm builds the same styled text with its own text paint, immutable span snapshot and private fixed-width layout. The UI thread installs the result, sets the accessible label and draws the card. The runner requires matching motion, final rendered pixels, geometry, accessible cards, and complete Android FrameMetrics reports. The CPU counters use per-thread CPU time. UI CPU covers all main-thread work from trial start to finish. Styled UI CPU covers text construction or prepared-layout application within the binder. Worker CPU and wall time cover layout jobs counted by their start phase. The delayed report checks that started jobs have finished. Warmup counters describe initialization and pre-measurement work in the same activity. `second_candidate_binds` counts only a newly bound view from the second candidate. The same trial can perform background preparation without binding that view speculatively.

Before sharing samples, omit the local device serial recorded by the fixture runner.

Run `python3 summarize.py /tmp/paired.samples.jsonl` or `python3 summarize.py /tmp/prepared.samples.jsonl` to summarize comparable measured blocks. It reports medians of within-block P95 ratios, per-arm median CPU work, event counts and aggregate frame misses.

## Fresh-process styled jumps across builds

The crossover uses the same two ordinary styled releases as the primary jump comparison. The baseline is the earlier motion fixture’s `heavy-after.apk`, built against the `cd4b7a7` core. Its library sources match `df9ed23`. The final release uses `ca86219`. The two APKs contain identical compiled benchmark classes. Rebuild the baseline with the motion fixture instructions, then run from the repository root. [Baseline build instructions](../../reversal-and-fling/README.md#reproduce)

```sh
fixtures=benchmark/results/pixel-8/recycler-and-input/fixtures
"$fixtures/reproduce-heavy.sh" "$PWD" "$FINAL_FIXTURE" --offline
python3 "$fixtures/counterbalanced_jump.py" --fixture "$FINAL_FIXTURE" \
  --old-apk "$MOTION_FIXTURE/heavy-after.apk" --new-apk "$FINAL_FIXTURE/final.apk" \
  --serial "$SERIAL" --output "$SAMPLES"
python3 "$fixtures/../analyze.py" "$SAMPLES"
```

Set `FINAL_FIXTURE` to a new build directory, `MOTION_FIXTURE` to the baseline build output, and `SAMPLES` to a new JSONL path. The runner verifies the names and contents of all 106 ZIP entries in each supplied APK and records its actual archive SHA-256. APK signing can change the archive hash on a rebuild. Each arm reinstalls its APK, speed-compiles it and force-stops the app before starting the activity. The original styled comparator checks pixels, accessibility, geometry, bind accounting and frame coverage. Each block compares both engines across builds and both builds across engines. A failed arm excludes the entire block. The runner preserves every attempt.
