# Injected touch and styled carousel jumps on the API 37 emulator

The dedicated 60 Hz Android 17 emulator ran the baseline AAR from `7261291` and the signed-coordinate correction from `ea21cfe`. The emulator used 1080 × 2424 px at 420 dpi, with Android HWUI Skia GL and host ANGLE/Vulkan SwiftShader software rendering. The two APKs used identical benchmark sources and AndroidX RecyclerView 1.4.0. [Earlier 120 Hz physical measurements](../pixel-8/input-and-window/final-controls.md)

The release matched RecyclerView’s 102 px final application displacement in the isolated 47 ms input control. Increasing the view cache from two to six entries eliminated revisit binds on both engines. Across the two virtual configurations, the exact frame checks yielded no complete presentation comparison. The virtual data leave the input-latency ranking unresolved.

## Independently injected touch

Every fresh process received an asynchronous instrumented gesture with 17 programmed changing MOVEs, first crossing touch slop and then advancing by sixteen 6 px steps. The producer used 47 ms or 4 ms spacing, followed by six stationary events and pointer-up. For each delivered change the app logged its timestamp and the content offset immediately before dispatch. The draw callback logged the content offset and most recently delivered MOVE. [Sparse observations](system-47.jsonl) · [High-rate observations](system-4.jsonl)

At 47 ms all sixteen measured arms received 17 changing events. Every arm reached its expected final offset. Baseline Parchment crossed slop by 27 px and finished at 123 px. Release Parchment and both RecyclerView arms crossed by 6 px and finished at 102 px. Fifteen arms drew all sixteen subsequent six-pixel targets individually. In release Parchment block 2, the content advanced by 9 px and 3 px across two successive delivered changes before reaching the same endpoint. That arm fails the strict per-step check. The activity retained the MotionEvent timestamps and pre-dispatch content offsets. The available records cannot isolate the source of the two uneven displacements.

At 4 ms the producer sent the same 17 changing MOVEs. Android delivered two to four changes per measured arm. In all sixteen arms, sampled content motion was monotone and the application drew the exact settled offset after the last changing MOVE. The baseline and release can travel different distances under the same programmed input. The table gives application observations for the four measured trials per arm.

| Arm at 1080 × 2424 | Changing MOVEs delivered at 4 ms | Final application offset at 4 ms (px) | Strict 47 ms application geometry (arms) | Final application offset at 47 ms (px) |
| --- | ---: | ---: | ---: | ---: |
| Baseline Parchment | 3–4 | 125 | 4/4 | 123 |
| Baseline RecyclerView | 3–4 | 102–105 | 4/4 | 102 |
| Release Parchment | 3 | 102–105 | 3/4 | 102 |
| Release RecyclerView | 2–4 | 103–105 | 4/4 | 102 |

**Neither 1080 px input crossover yielded a complete matched presentation block.** At 4 ms, fifteen of the sixteen measured arms had at least one final-offset draw with an exact window-frame token and a resolved compositor end. Nine had complete coverage of all final-offset draws, sufficient to identify the earliest final presentation before pointer-up in those individual arms. The full probe also checks earlier draws and all window tokens needed to classify the stationary hold. Its first failure was an earlier-offset draw with no matching window timestamp in eleven arms, a missing final-offset presentation token in one, and incomplete hold classification in three. One individual arm passed. All four paired blocks remain excluded from timing.

At 47 ms, fourteen measured arms first failed to map a draw to a window frame, one first failed to resolve an actual presentation token, and one passed. For example, in the sparse warmup the nearest available window timestamp for many unmatched draws differed by one nominal 60 Hz refresh period. Matching a neighboring frame would assign the input to a different buffer. These data establish application displacement but leave the release’s comparable event-to-display latency unresolved in this virtual configuration.

## Reduced-resolution input pilots

A second API 37 emulator used the same Android build, graphics configuration, 420 dpi density, stock navigation and 60 Hz refresh. Its first setup stopped before a trial began. The next setup still reported 1080 × 2424 and was stopped during warmup. One RecyclerView arm returned app records, and the next Parchment arm opened its trace but returned neither an app record nor trace bytes. The two attempts are archived as an incomplete, full-resolution preflight. [Full-resolution preflight](preflight-1080.jsonl)

The following runs verified the guest’s physical display size as 540 × 1212 before collecting samples. With the original harness, the 480 px scene put the starting touch at x = 500, inside the right-side system gesture area. Android’s InputDispatcher reported the edge-swipe handler taking the gesture from the activity. The instrumentation timed out waiting for an application result. Both original pilots retained one warmup and one measured four-arm block with no application or presentation result. [Original 47 ms pilot](reduced-system-47.jsonl) · [Original 4 ms pilot](reduced-system-4.jsonl)

A separate harness at `bae46a898ec484ea1f7f3ca3e451cd6b94dfb73a` uses the window’s system-gesture insets to choose the starting point. With the reported 78 px right inset, it starts at x = 452 on this device. The input path, event spacing, engine AARs and acceptance rules are the same as the original pilots. [Gesture-safe origin calculation](../../../benchmark/src/main/java/mobi/parchment/benchmark/TouchInjector.java) · [Inset-aware 47 ms observations](insets-system-47.jsonl) · [Inset-aware 4 ms observations](insets-system-4.jsonl)

With the inset-aware harness, all four measured 47 ms arms received all 17 changes and drew each exact target. Baseline Parchment finished at 123 px. Release Parchment and both RecyclerView arms finished at 102 px. At 4 ms, each measured arm received four changing events. Baseline Parchment / RecyclerView drew final offsets of 124 / 105 px, and release Parchment / RecyclerView drew 103 / 105 px.

Both pilots still failed the four-arm presentation gate. All four 4 ms arms first encountered a missing window timestamp on an earlier scroll offset. Three had a compositor end for at least one draw of their final offset. One had complete final-offset coverage in a final-draw-only diagnostic. Neither pilot qualified for the additional three measured blocks. The inset-aware measurements establish application delivery and geometry on this narrow virtual display.

## Equal item-view budgets on repeated jumps

Both engines disabled prefetch and the optional immutable-layout cache, so each full bind rebuilt its styled text. The first two jumps visited two distant three-card pages. The next fourteen jumps alternated between those same pages. Every measured pair at both capacities drew all sixteen destinations, ended at 3,840 px, traversed 364,608 px in total, and matched the final visible-card bitmap and three individually labeled accessibility nodes. Counts were identical across the four measured pairs for each capacity. [Two-view observations](view-budget-2.jsonl) · [Six-view observations](view-budget-6.jsonl)

| Engine | Cached views | First two visits, binds / creates | Fourteen revisits, binds / creates | Fourteen revisits, tile measures / layouts |
| --- | ---: | ---: | ---: | ---: |
| Parchment | 2 | 6 / 0 | 28 / 0 | 0 / 0 |
| RecyclerView | 2 | 6 / 3 | 14 / 0 | 42 / 42 |
| Parchment | 6 | 6 / 3 | 0 / 0 | 0 / 0 |
| RecyclerView | 6 | 6 / 5 | 0 / 0 | 42 / 42 |

Six cached views covered all six destination cards on revisits, eliminating 28 Parchment binds and 14 RecyclerView binds relative to two cached views. The larger cache also increased creates during first visits. Both engines rendered the same final card digest at both capacities, `6e71eb002c0509c2b18b1b0419b452b9fd8c94b15bb0faa656556f7923fc7d11`. Neither capacity produced a complete pair with every destination resolved to an actual presentation. The operation counts establish how much adapter and tile work each engine performed. They yield no comparable jump-latency result.

## Capture coverage

A measured input block contains four arms, crossing engine with baseline/release. A measured view-budget pair contains the two engines in the release APK. Presentation acceptance covers the entire block. The last column applies separate, per-arm drawn-motion checks for input and per-pair application-work checks for jumps. Every complete warmup and measured attempt is retained.

| Device and capture | Presentation warmups accepted / attempted | Presentation measured blocks accepted / attempted | Measured application geometry or work |
| --- | ---: | ---: | ---: |
| 1080 px, 47 ms | 0/1 | 0/4 | 15/16 arms |
| 1080 px, 4 ms | 0/1 | 0/4 | 16/16 arms |
| 1080 px, two cached views | 0/1 | 0/4 | 4/4 pairs |
| 1080 px, six cached views | 0/1 | 0/4 | 4/4 pairs |
| Additional 1080 px preflight | 0/1 (incomplete) | 0/0 | — |
| 540 px, original 47 ms pilot | 0/1 | 0/1 | 0/4 arms |
| 540 px, original 4 ms pilot | 0/1 | 0/1 | 0/4 arms |
| 540 px, inset-aware 47 ms pilot | 0/1 | 0/1 | 4/4 arms |
| 540 px, inset-aware 4 ms pilot | 0/1 | 0/1 | 4/4 arms |

An offline check read the timestamp clock identifier from every FrameTimeline packet in the 93 nonempty virtual traces. All 116,524 packets explicitly identified BOOTTIME (clock 6), including all 62,336 packets from the main 1080 px controls. The missing window-to-draw or buffer-to-presentation associations remain unresolved in those traces. An empty trace and absence of an application result are recorded for the second incomplete preflight arm.

## Build and replay

The 1080 px controls and original reduced pilots use the same release benchmark from `ea21cfe0c70cbf22629b9616ddb34b927415316a` and AndroidX RecyclerView 1.4.0. Build `:library:assembleRelease` separately at that revision and at baseline `72612918d2a66bc08c79b87699035aa36c6d6342`, then copy each AAR. From the release revision, run `:benchmark:assembleRelease` once per AAR with `-PbenchmarkAar=/absolute/path/to/core.aar` and copy each APK. The baseline emulator APK was assembled before the final signed-coordinate correction. All 107 of its ZIP entries match both a clean baseline build from the final release sources and the independently rebuilt Pixel matrix baseline APK. The inset-aware pair uses benchmark revision `bae46a8` and the same two AARs. A separate clean rebuild reproduced all ZIP entries of those two APKs. In each baseline/release pair, only the DEX and its two Android baseline-profile entries differ.

| Artifact | SHA-256 |
| --- | --- |
| Baseline core AAR | `c6a0c511fa0f651d0457c2592726e84af059f4b76139bafec5b33640c7d4e5e3` |
| Release core AAR | `51e9237bc48453f57e60a1941b558e91e18cf14d6ffed33f71b41636a69a1e15` |
| Original-harness baseline APK | `896a4a75b377368288d3c6a59c0d51201b00dd2f7e4311f8640113e42d3fd084` |
| Original-harness release APK | `d4fac91451d23fe20df63bd09d6c21f30b9867169dc8af68a54ff1fd842e0e4d` |
| Inset-aware baseline APK | `d53f230860a3a96473f5a1d2687eb86688c9d30c3fdb8a92d3eacab53894c976` |
| Inset-aware release APK | `54a4acef844a37de8634f53ae14a5cf1b19a768e4b398cfbbdec62e5f1c3af60` |

For each system-input capture, pass the two measured APKs to `scripts/scroll_phases.py` as `--apk` and `--candidate-apk`, then select `--workload systemDrag --gap-ms 47` or `--gap-ms 4`. The main captures used `--warmups 1 --repetitions 4`. The reduced pilots used one warmup and one measured block, with `--start-iteration 1 --warmups 0 --repetitions 3` scheduled only if the pilot’s measured block passed. For each item-view budget, pass only the release APK, with `--workload jump --cache 2 --prefetch 0` or `--cache 6 --prefetch 0`, one warmup and four measured blocks. Supply a device serial, a new JSONL output and a new trace directory for each invocation. [Phase capture command](../../../scripts/scroll_phases.py)

The following commands verify any recorded presentation delays against the exported compositor-end observations. The time summary uses only accepted measured blocks. A group with zero accepted trials produces counts only. Where measurements exist, each public record preserves event, dispatch, draw, frame and compositor-end observations relative to a shared trial origin. The two view-budget captures identify their sole release APK with the runner label `base`. [Capture algorithm and metric definitions](../../phase-trace/README.md)

```sh
for batch in system-4 system-47 view-budget-2 view-budget-6 reduced-system-4 reduced-system-47 insets-system-4 insets-system-47 preflight-1080; do
  path="benchmark/results/emulator-input-and-window/$batch.jsonl"
  python3 scripts/scroll_phase_export.py --verify "$path"
  python3 scripts/scroll_phase_summary.py "$path"
done
```

To replay application-only geometry and work, run these commands from the repository root. They emit the per-arm or per-pair validation result for each attempt, including warmups.

```sh
dir=benchmark/results/emulator-input-and-window
for gap in 4 47; do
  python3 scripts/scroll_input_geometry.py "$dir/system-$gap.jsonl"
  python3 scripts/scroll_input_geometry.py "$dir/insets-system-$gap.jsonl"
done
for capacity in 2 6; do
  python3 scripts/scroll_jump_work.py --cache "$capacity" "$dir/view-budget-$capacity.jsonl"
done
```
