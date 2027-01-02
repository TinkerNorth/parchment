# Find the test for a behavior

Start with what the reader sees. A jump to the wrong photo can come from
a wrong row boundary, a stale measurement, a lost key or a misplaced child.
Each layer can check a different part of the same journey.

## Search the suites

Run these commands at the repository root. They read the same declarations
as the report checks and work before a build.

```sh
python3 -B scripts/test_inventory.py
python3 -B scripts/test_inventory.py --classes focus
python3 -B scripts/test_inventory.py scroll pixel
python3 -B scripts/test_inventory.py android focus
python3 -B scripts/test_inventory.py consumer motion
python3 -B scripts/test_inventory.py library IndexedListLayoutManagerTest prefix
```

The summary groups expected JUnit results by project and layer. Search terms
match together, in any order, across the project, layer, class and method.
Results include the fully qualified class and method. A method may have
separate results for multiple SDKs or Kotlin language levels.

Use `--classes` with or without filters to count matching results for each
fully qualified test class. To compare two checkouts, run
`python3 -B scripts/test_inventory.py --cases` in each and save the output to
separate files. Compare them with `diff -u`. Each line is one expected result.
Review renames and changes to assertions separately.

These counts describe the current source. Use the [host and device
checks](../../CONTRIBUTING.md#running-the-checks) to establish what ran.
A test name can tell you where to look. Read its setup, action and assertions
to decide which conditions it proves.

## Follow a behavior through the layers

The [regression paths](REGRESSION_PATHS.md) connect specific observations
to an implementation file, a host test and an Android test. The guide checks
require both test methods to be active in their respective suites.

| Concern | First check | Integration or device check |
| --- | --- | --- |
| Long jumps in lists of unequal rows | [ExtentSumEngineTest](../../library/src/test/java/mobi/parchment/engine/ExtentSumEngineTest.java) checks indexed sums. [IndexedListLayoutManagerTest](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/IndexedListLayoutManagerTest.java) compares attached rows with measured fill. | [VariableExtentBenchmarkInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/VariableExtentBenchmarkInstrumentedTest.java) checks real input, binding work and the resulting window. |
| Direction, clipping and stopping | [PixelScrollTest](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/PixelScrollTest.java) checks signed movement. [SnapSettleTest](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/SnapSettleTest.java) checks the landing. | [PixelScrollInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/PixelScrollInstrumentedTest.java) checks both axes and release after stopping a drag. |
| Partial and repeated patterns | [GridPatternGroupPoolingTest](../../library/src/test/java/mobi/parchment/widget/adapterview/gridpatternview/GridPatternGroupPoolingTest.java) checks which groups can be reused. | [GridPatternContractInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/GridPatternContractInstrumentedTest.java) checks XML inflation, Canvas draw, dynamic mutation and real-touch fling/drag settling. [PatternViewportInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternViewportInstrumentedTest.java) checks focus and redraw after resizing. [PatternAccessibilityServiceInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternAccessibilityServiceInstrumentedTest.java) checks the service view of the tiles. |
| Spans, photo ratios and seams | [GridSpanUpdatesTest](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridSpanUpdatesTest.java), [MasonryIndexTest](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/MasonryIndexTest.java) and [JustifiedIndexTest](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/JustifiedIndexTest.java) cover packing. [DividerGeometryTest](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/DividerGeometryTest.java) compares individual edges to an independent implementation. | [NativeLayoutsTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeLayoutsTest.kt) and [LazyParchmentPatternTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/LazyParchmentPatternTest.kt) measure rendered children. |
| Data replacement, selection and restoration | [AsyncListAdapterTest](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/AsyncListAdapterTest.java) checks submission order. [ListLayoutManagerUpdatesTest](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ListLayoutManagerUpdatesTest.java) and [CheckedItemsRestoreTest](../../library/src/test/input/java/mobi/parchment/widget/adapterview/CheckedItemsRestoreTest.java) follow anchors and checked IDs. | [MultiSelectionInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/MultiSelectionInstrumentedTest.java) exercises the actual hierarchy and activity recreation. |
| Controller focus and activation | [TvFocusInputAndScrollHardeningTest](../../library/src/test/input/java/mobi/parchment/widget/adapterview/TvFocusInputAndScrollHardeningTest.java) and [NativeTvFocusHardeningTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/focus/NativeTvFocusHardeningTest.kt) isolate key handling and navigation. | [NativeTvFocusAndNavigationTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeTvFocusAndNavigationTest.kt) and [ShowcaseTvNavigationTest](../../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseTvNavigationTest.kt) check focus on an attached screen. |
| Gamepad input | [GamepadBoundaryTest](../../library/src/test/input/java/mobi/parchment/widget/adapterview/GamepadBoundaryTest.java) checks unhandled directions at shelf edges. [GamepadRepeatTest](../../library/src/test/input/java/mobi/parchment/widget/adapterview/GamepadRepeatTest.java) checks when a held stick stops moving focus. | [CollectionInteractionInstrumentedTest](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/CollectionInteractionInstrumentedTest.java) dispatches key events with distinct controller IDs and checks which card receives a click. |
| Motion, drag targets and decks | [CardDeckAndGesturesFuzzTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/CardDeckAndGesturesFuzzTest.kt) and [NativeSpatialMotion3DAndCardDeckTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/NativeSpatialMotion3DAndCardDeckTest.kt) check the geometry behind each action. | [NativeTvCarouselDeckAnd3DTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeTvCarouselDeckAnd3DTest.kt) and [SampleFlagshipInstrumentedTest](../../sample/src/androidTest/java/mobi/parchment/sample/SampleFlagshipInstrumentedTest.java) exercise controls and visible results. |
| Returning to Showcase Home | [HomeRestorationTest](../../examples/compose/showcase/src/test/java/mobi/parchment/showcase/ui/stages/home/HomeRestorationTest.kt) checks the Studio card at several viewport sizes. | [ShowcaseHomeFrameTest](../../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseHomeFrameTest.kt) compares card bounds on the first Home draw and at idle, including right-to-left layout and double text size. |
| Playback and app lifecycle | [DwellSchedulerTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/observers/DwellSchedulerTest.kt), [PlaybackFocusFlowTest](../../coroutines/src/test/java/mobi/parchment/coroutines/PlaybackFocusFlowTest.kt) and [CinemaPlaybackSnapshotTest](../../sample/src/test/java/mobi/parchment/domain/cinema/CinemaPlaybackSnapshotTest.java) check time, emissions and displayed state. | [LifecycleCollectionOwnerTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/LifecycleCollectionOwnerTest.kt) and [ShowcaseProcessDeathAndConfigSoakTest](../../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseProcessDeathAndConfigSoakTest.kt) exercise owner changes and restoration. |
| Compose prefetch | [PrefetchResizeTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/layout/PrefetchResizeTest.kt) checks working ranges, direction and reuse of pending requests. | [NativeObserverJourneyTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeObserverJourneyTest.kt) checks which rows become visible and which artwork the observer prepares. |
| Paging and cancellation | [ScrollAwaitTest](../../coroutines/src/test/java/test/parchment/coroutines/ScrollAwaitTest.kt) checks how waits finish. [BoundedPagingLifecycleTest](../../checks/paging/src/test/java/test/parchment/paging/BoundedPagingLifecycleTest.kt) checks collection lifetime. | [PagingAnchorAndPlaybackIntegrationTest](../../checks/paging/src/test/java/test/parchment/paging/PagingAnchorAndPlaybackIntegrationTest.kt) runs the consumer and its adapter together on the JVM. |
| Cost and telemetry | [AllocationWorkloadsTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/perf/AllocationWorkloadsTest.kt) and [ReleaseSuiteTelemetryTest](../../benchmark/src/test/java/mobi/parchment/benchmark/ReleaseSuiteTelemetryTest.java) check the workloads and measurements. | Follow the [benchmark protocol](../../benchmark/README.md) for matched device captures. Preserve input order, hardware and compilation settings when comparing revisions. |

## Check a one-frame jump

For jumps near the end of a list or grid, start with
[NativeTailGeometryTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeTailGeometryTest.kt).
It uses a 1,080 × 2,400 px viewport, 294 px rows and 21 px gaps. Compare
the first measured window with the placed tiles after the next Compose
frame and a repeated request. The three-column jump to tile 9,950 should
measure exactly 24 tiles. The list jump to 9,982 should measure eight rows.
Use a separate presentation trace to check which frames reached the screen.

For the gallery, separate scrolling from the resize that follows it.
[GridScrollEndTest](../../benchmark/src/phase14Test/java/mobi/parchment/benchmark/GridScrollEndTest.java)
captures the last wide frame on Views.
[BenchmarkSceneTest](../../examples/compose/benchmark-compose/src/test/java/mobi/parchment/benchmark/compose/BenchmarkSceneTest.kt)
also checks the painted edge columns during the centered Compose resize.
[NativeGalleryReflowTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeGalleryReflowTest.kt)
compares individual tile bounds on Android before and after the append.
[NativeGalleryDrawTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeGalleryDrawTest.kt)
also checks the outer two pixel columns on each side of the gallery and
the full margins during the centered resize. Each step advances the Compose
test clock. It checks recorded content draws and forces a software replay,
so these runs measure correctness only.

When a returning tile reports its item index as its row, check
[SpatialPinnedCellTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/layout/SpatialPinnedCellTest.kt)
and the pinned masonry journey in NativeGalleryReflowTest. If the width
stayed fixed, [SpatialSameWidthCellTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/layout/SpatialSameWidthCellTest.kt)
covers an append that repacks the final row and changes to existing aspect ratios.

For a jump requested while resolving a photo’s aspect ratio, follow
[SpatialNestedScrollTest](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/SpatialNestedScrollTest.java)
and [SpatialNavigationTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/focus/SpatialNavigationTest.kt).
For a page key received while a child has no measured width, start with
[NativeNavigationRestoreTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeNavigationRestoreTest.kt).

## Follow a moving release

[NativeMovingReleaseTest](../../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeMovingReleaseTest.kt)
checks each accepted fling step before the next frame, including a width or
height change on the second callback. It also follows a list and shelf from
a centered item through a missing prefix, a moving snap and the next
fractional drag. The selected item should reach the center with either
exact or estimated sizes. [EstimatedSnapTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/EstimatedSnapTest.kt)
checks the selected key after a prepend, the six-item limit in both
directions with uneven rows, and an RTL shelf with reduced motion or a
delayed frame.

[MeasuredSnapMotionTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/MeasuredSnapMotionTest.kt)
checks the direction of every accepted step, including multiple steps in
one delayed frame. At a newly measured edge, the parent should receive
the remaining velocity. If the selected item moves during the spring,
check the final key and the fraction available to the next drag.

## Check the first placement after a resize

Open Custom Studio, recreate the activity and return to Home.
[ShowcaseHomeFrameTest#recreatingHomeRestoresStudioBeforeTheFirstDraw](../../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseHomeFrameTest.kt)
compares the card's bounds on the first draw and at idle. A parent can
measure the list twice before placing it, once before the system bars
take up space and again with the final insets.
[UnplacedRestoreTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/state/UnplacedRestoreTest.kt)
keeps the original key and offset through those early measurements. After
placement, the clamped edge becomes the starting point for a later resize.

For an already visible list, use
[LookaheadEditTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/layout/LookaheadEditTest.kt).
Check prepends, tail following and deferred input when the predicted
viewport differs from the placed one. A prepend that is undone before
placement should leave both the reading position and the event count unchanged.

## Extend the map

- When a regression crosses layers, keep the smallest deterministic failing
  example and a journey that reaches it through a public action. For an edit,
  assert the old and new identity, placement and any required callback order.
- For indexed or cached layouts use a fresh layout, measured list or simple
  independent calculation as the reference. Exercise both cold and warm paths.
  Keep the random seed and a focused example of any failure.
- Verify a positive control along with a cancellation or exclusion. A silent
  observer after stop proves little until a restart delivers the new state.
- Keep tests in their owning module. Put each JUnit test class in its own
  source file and share setup through named fixtures. Add a row here when a
  new contract needs a different combination of layers.

After editing either guide, run the link and inventory checks from the
repository root.

```sh
python3 -I -B -m unittest discover -s scripts -p 'test_inventory*_test.py'
```

## Check completeness

The [host verifier](../../scripts/jvm_reports.py) compares declarations with
Gradle XML. The candidate benchmark includes `src/phase14Test`. Its opt-in
measurement export requires `-PbenchmarkSuiteOutput` and runs separately.
The [device verifier](../../scripts/android_reports.py) requires API 35 reports for
each project on its configured shards. It compares active and ignored
declarations with the combined results. Missing cases, duplicates and unexpected skips fail the checks.

[ShowcaseProcessDeathAndConfigSoakTest#modalAndEditedStateSurviveRepeatedRecreationAndMemoryPressure](../../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseProcessDeathAndConfigSoakTest.kt)
recreates the activity with an edited note and the controls open. For a real
process restart, follow the [launcher check](../../scripts/check_showcase_launch.py)
that [CI shard 5](../../scripts/android-gates.sh) runs after instrumentation
on a disposable emulator. It checks a cold start, switches from Native to
View Host and verifies that View Host remains selected after the
[process ID changes](../../scripts/verify_process_death.py). This separate
check has no JUnit result.

For a list that cannot measure when input arrives, use the
[deferred jump restart check](../../scripts/check_deferred_jump.py) with a
fresh installation of the Compose Android test APK on an unlocked emulator.
Run `python3 scripts/check_deferred_jump.py --serial emulator-5554` with the
actual emulator serial. The `DeferredJumpActivity` fixture
starts on key 102, defers measurement, jumps seven pixels into the next
row and consumes five more. The check waits for a cached process, ends it
with `am kill`, and reopens the saved task. It requires a new process ID
and key 103 at −12 px. It leaves the test APK installed. Physical devices
require an explicit `--allow-physical` and a dedicated test package.

The Consumer rows cover the isolated JVM sources for [upgrades](../../checks/upgrade)
and [website examples](../../website/tests/consumer). Follow
[UpgradeTest#configurationRotationPreservesVisibleAnchor](../../checks/upgrade/app/src/test/java/test/parchment/runner/UpgradeTest.kt)
for rotation in the upgrade client and
[MotionTest#pagingAdvancesExactlyOneCardPerFling](../../website/tests/consumer/app/src/test/java/com/example/coast/MotionTest.kt)
for paging in both Java and Kotlin examples. Counts are per source suite.
The same test may run against multiple versions, build variants or metadata
formats. Each consumer has its own runner and evidence. A source-set check
flags new Java and Kotlin test directories that need adding to the inventory.

The [Kotlin visibility tests](../../scripts/compose_visibility_integration.py)
run after release assembly. Both Compose AARs must be present for these checks
to verify which compiled symbols are visible to consumers.

Keep [Python and Gradle checks](../../scripts/android-gates.sh), [physical
measurements](../../benchmark/README.md) and the [human accessibility
protocol](A5_HUMAN_ACCESSIBILITY_PROTOCOL.md) alongside the JUnit results.
A passing focus assertion cannot establish how a screen reader speaks a row.
