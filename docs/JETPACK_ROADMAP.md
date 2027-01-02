# Kotlin and Jetpack roadmap

The goal is to let an Android team keep an existing adapter, add Compose to one
screen, or build a collection from composable children. Each path needs a
runnable example, predictable state and a measured cost. This plan describes
the evidence required to recommend each path. It makes no release or speed promise.

## Start with the right example

| Starting point | Try today | Availability |
| --- | --- | --- |
| Java or Kotlin with Views | [Lists, sections, grids and motion](USAGE.md) and the optional [RecyclerView bridge](../recyclerview/README.md) | Published in 3.1.0. Core supports API 21 and has no runtime dependencies. Bundled ART `baseline-prof.txt` and [embedded Android Lint rules](../lint/README.md) (`lint/`) included in source builds. |
| Android adapters in Compose | [Run the Showcase app](../examples/compose/README.md#run-the-showcase) or explore [eight AndroidView hosts](../compose/README.md) | Source-staged pre-release (`parchment-compose`, API 24+, zero Compose Foundation dependency). Includes `ParchmentHostController`, `Dp` helpers, `@Preview` safety, nested scroll, pooled Compose rows, and prefetch config. |
| Viewport events or scroll completion | [Flow and suspend functions](../coroutines/README.md) | Source preview (`parchment-coroutines`, API 21+). The library uses Kotlin 2.3 language and API settings. [Consumer checks](../coroutines/README.md#compile-a-plain-android-consumer) cover AGP's built-in compiler and the explicit Kotlin plugin. |
| Native composable collections | [Native Compose module](../compose-native/README.md) and runnable [Showcase app](../examples/compose/README.md#run-the-showcase) (`G1–G6` plus `Custom Studio`) | Source-staged pre-release (`parchment-compose-native`, API 24+). Standalone `LazyLayout` engine for pattern, list, shelf, grid, masonry, justified, carousel, pager, parallax, sticky headers, section scrubber, and motion recipes with live 3-engine switcher. |
| Paged content | [Paging 3 with Views, hosted adapters and native Compose](guides/paging3.md) | The app supplies Paging. The optional [Robolectric checks](../checks/paging/README.md) cover placeholders, retries, prepends, page drops, scroll anchors and an offline SQLite `RemoteMediator`. |
| BOM, lint & release rehearsal | [Compatibility matrix](COMPATIBILITY_MATRIX.md), [BOM](../bom/README.md), [Lint](../lint/README.md) and [rehearsal instructions](../CONTRIBUTING.md#verify-the-pr-rehearsal) | The preview BOM aligns seven modules. Each of the six Android libraries embeds `lint.jar`. The offline verifier checks staged files against the PR's release bundle. |

The [Next guide](https://parchment.tinkernorth.com/next/guides/compose/) uses
a pinned revision. Follow the links above for this checkout. Source libraries
stay out of published installation instructions until release verification.

## Current progress

The standalone `:starter` app was retired in favor of the runnable
[Showcase app](../examples/compose/README.md#run-the-showcase)
([ShowcaseActivity](../examples/compose/showcase/src/main/java/mobi/parchment/showcase/ShowcaseActivity.java))
and an isolated non-launcher consumer APK probe (`checks/compose/apk`) inside
`scripts/verify_compose_consumer.py`. Android CI checks `:parchment-compose`
inputs via `:parchment-compose:checkComposeInputs`, inspects the Showcase debug
and release APKs (`scripts/check_showcase_apk.py`) and checks that Compose
Foundation, RecyclerView and Paging stay out of `checks/compose/apk`.
On API 35, shard 5 runs the [recreation and memory tests](../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseProcessDeathAndConfigSoakTest.kt).
After instrumentation exits, [the launcher check](../scripts/check_showcase_launch.py)
tests a cold start and restoration after process death.

The [Showcase device tests](../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseScreensTest.kt)
and [editorial parity tests](../examples/compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseEditorialParityTest.kt)
exercise all seven offline stages (`G1–G6` plus `Custom Studio`), live
switching across native Compose, `AndroidView` hosts, and Compose Foundation
baselines, and a 1,000,000-row jump. The [Next Compose guide](https://parchment.tinkernorth.com/next/guides/compose/)
documents the pinned preview revision, while the links above follow this
checkout.

The [six isolated builds](https://parchment.tinkernorth.com/next/guides/compose/#check-the-kotlin-libraries)
compile the [Compose hosts](../compose/README.md#verify-the-private-android-consumer)
and [plain Kotlin clients](../coroutines/README.md#compile-a-plain-android-consumer)
with Gradle metadata and Maven POMs. Coroutines uses the same compile SDK
as core. Both the default Android compiler and a newer Kotlin compiler
can read the library. Android CI verifies the archives and classpaths and
matches the Kotlin JVM reports to the test declarations.

[Try an Android carousel inside Compose](https://parchment.tinkernorth.com/next/guides/compose/#use-an-android-carousel-in-compose)
with an existing adapter. The [host tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt)
change presets on the same View and check the crop, mask settings and
observer cleanup. Prefetch is off by default. Assign a
[`ParchmentHostPrefetchConfig`](../compose/src/main/java/mobi/parchment/compose/ParchmentHostPrefetchConfig.kt)
to `controller.prefetchConfig` to set `itemPrefetchCount` in `0..2` and
the bounds of a `WorkingRangeSpec`. Reset it to `null` or
`ParchmentHostPrefetchConfig.Disabled` to cancel pending preparations.
When enabling prefetch on a carousel host, compare
cancellation, card reuse, and preview draw cost against direct View use.

The [native carousel example](../examples/compose/README.md#a-native-carousel-frame)
supports Compose index requests and Android accessibility scrolling.
Keyboard and D-pad navigation open the focused print at full width in
both directions. Tab and Shift+Tab can leave the strip at either end.
The [focus tests](../examples/compose/src/androidTest/java/mobi/parchment/widget/adapterview/CarouselFocusTest.kt)
include a host that tries to reposition an opened card. On the API 36
TV emulator this had cropped **Print 02** just after it gained focus.

With four full prints and one preview on screen, requesting **Print 05**
opens it to full width in both Views and Compose. The [gallery tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/GalleryComparisonTest.kt)
compare the visible artwork on the way out and back in both reading
directions. These checks cover the API 36 TV emulator. Remote and
screen reader checks on a physical TV are still open.

The [horizontal shelf comparison](../examples/compose/README.md#compare-the-same-prints)
checks the first pixel of spare width in both reading directions. In
the TV window the 1,680 px album now has 96 px on each side in both
Views and Compose.

**Android TV and Google TV.** The source preview adds D-pad, gamepad and
TV TalkBack support and reduces GPU work on 4K TVs and Mali-G31 devices.
Changes span `:library` (default `FOCUS_AFTER_DESCENDANTS`,
confirm/long-press/channel/shoulder keys, `GenericScrollInput` joystick/hat/trigger
hysteresis, `SoundEffectConstants`, smooth adjacent D-pad focus scroll,
carousel D-pad focal opening, `CarouselAutoPlayController.setPauseOnFocus`,
`CardDeckTouchController.setKeyboardControlEnabled`, `PlaybackFocusConfig.Builder.preferFocusedItem`,
`saveLayer`-free clipped overlays, and HDMI `Display.Mode` / thermal listener
hardening), `:recyclerview` (`PatternLayoutManager` smooth pivot focus,
pinned-header clearance, and configuration-change focus restore), `:adpf`
(split CPU/GPU Power HAL circuit breaker), `:layout-compiler` (TV XML attribute
codegen), `:lint` (`ParchmentTvBlocksDescendants` Leanback-gated detector),
`:parchment-coroutines` (`activePlaybackFocus` and bounded `workingRangeEvents`),
`:parchment-compose` (`FOCUS_AFTER_DESCENDANTS` across all eight hosts,
`focusAlignment`, `focusPosition()`, `focusedPosition`, `observePlaybackFocus()`,
`ParchmentItemCallbacks.onItemFocused` and `ParchmentShelfController.useLogicalDirection`),
`:parchment-compose-native`
(`LazyLayoutPinnableItem` pinning across all seven hosts, `ParchmentPivotBringIntoViewSpec`,
`Modifier.parchmentTvFocusGroup`, `ParchmentCarouselOptions.focusToFocus`,
TV-playable `LazyParchmentCardDeck`, `Modifier.parchmentPlaybackFocusTarget`,
`SpatialMotionFrameCache` + `clipShape` `saveLayer`-free fast path, and
`ParchmentHapticDetentConfig.soundFallbackEnabled`), and `:sample`
(Leanback launcher, `TvBrowseHome`, remote/gamepad controls
across all 18 activities, and 48 kHz PCM WAV earcons). Automated Robolectric
and emulator TV test suites (`TvFocusInputAndScrollHardeningTest`,
`Tv3DDeckCarouselPlaybackAndPerfTest`, `PatternLayoutManagerTvFocusTest`,
`ComposeBridgeTvFocusTest`, `NativeTvFocusHardeningTest`,
`NativeTvFocusAndNavigationTest`, `NativeTvCarouselDeckAnd3DHardeningTest`,
`NativeTvCarouselDeckAnd3DTest`, and `Tv*ExperienceTest`) verify behavior in CI,
while physical TV remote, gamepad, and TV TalkBack checks remain tracked
separately under [A5-HUMAN](testing/A5_HUMAN_ACCESSIBILITY_PROTOCOL.md). See
[Android TV, Google TV and 10-foot UI](USAGE.md#android-tv-google-tv-and-10-foot-ui).

For [pooled Compose rows](../compose/src/main/java/mobi/parchment/compose/ParchmentComposeRow.kt),
pass a stable item key to `bindContent`. The row reuses one `ComposeView`
without assigning it an Android View ID. A change of key isolates remembered
state when the same row displays a different item.

[Try the keyboard exercise](https://parchment.tinkernorth.com/next/guides/compose/#try-the-carousel-with-a-keyboard)
and compare the last print with the Android capture. Spoken navigation
still needs a screen reader check.

The [private mosaic trial](../checks/mosaic-trial/README.md#plan-a-balanced-telemetry-session)
checks tagged logs against a balanced schedule. Replaying a primer's
frames inside a warm launch now fails even with the correct run ID.
The [Activity check](../checks/mosaic-trial/README.md#verify-a-fresh-activity-per-launch)
matches commands and Android lifecycle events for fresh and warm launches.
The [process check](../checks/mosaic-trial/README.md#check-the-process-across-launches)
compares boot identity, force-stop victims, Android process records and
kernel birth ticks. It can distinguish PID reuse from a warm launch.
Two early 48-launch emulator rehearsals remain invalid. Both had repeated
timestamps, and the second lacked frame reports during restoration.

[Inspect the sparse mosaic workload](https://parchment.tinkernorth.com/next/guides/compose/#check-the-sparse-mosaic-workload)
and generate the 96-launch plan without a device. The Next guide explains
what the four renderers measure for a single visible tile. The initial
96-launch physical Pixel 8 60 Hz and 120 Hz dual-rate pilot is complete
([PIXEL8_HARDWARE_TRIAL_REPORT.md](testing/PIXEL8_HARDWARE_TRIAL_REPORT.md)),
while multi-tier handset and 90 Hz panel confirmation remains open. Device
installation, shrinker, and binary upgrade checks run in the compatibility
stage.

The [scrolled masonry check](../examples/compose/README.md#compare-scrolled-masonry)
compares prints after scrolling, reversing and jumping in both reading
directions, including a one-pixel change in width at the second column.
On the development branch, the two [Android grids](USAGE.md#horizontal-reading-direction)
now measure inherited RTL captions in the grid's direction. Device tests
cover relative padding, explicit overrides and cards returning from cache.
Both gallery renderers start masonry on the left and keep a cropped
print in its column when the reading direction changes. The separate
Foundation comparison starts on the right in RTL. Switching renderers
in the gallery still resets the album. [Run the three masonry checks](https://parchment.tinkernorth.com/next/guides/compose/#compare-masonry-after-scrolling)
from the pinned checkout.

On the development branch, [Android accessibility actions](../examples/compose/README.md#scroll-masonry-with-android-accessibility-actions)
reveal the clipped fifth print in the Compose masonry example. The
device tests scroll back to the first print and check the last one
in both reading directions. Spoken navigation still needs review.

The [View and Compose masonry examples](../examples/compose/README.md#resize-a-masonry-window)
also keep the original print through a resize. At the second column,
one pixel of extra width can expose an earlier print. Device tests check
the return to **Print 33** with the same 13 pixels cropped, including
its caption and visible artwork. The [View tests](../library/src/test/layout/java/mobi/parchment/widget/adapterview/MasonryLayoutManagerTest.java)
also check temporary end clamps, focus and album edits at zero height.

The [gallery launch command](../examples/compose/README.md#open-the-masonry-comparison)
opens the same masonry album in Views or Compose. Choose a renderer by
name or explicit URI. Rotating the device keeps your later edits to the
layout, renderer and album size. Starting a new scene clears them.

The [justified rows comparison](../examples/compose/README.md#scroll-justified-rows)
checks the visible prints and artwork edges in both reading directions.
It follows the same 17-pixel scroll, reversal and jump to **Print 33**
in each renderer. Three more prints must enter together after a one-pixel
scroll from the aligned row. The final jump checks the last row before
returning to the start.

The [masked carousel](USAGE.md#horizontal-reading-direction) keeps the
full layout of a prefetched card behind the preview on the development
branch. Tests check the crop against source pixels, pause preparation
after creation and binding, and open a preview without another card
measurement. Android tests cover both reading directions with and
without display-list warmup.

An Android test also moves the same [shared card](USAGE.md#row-resources)
from a right-to-left preview into a list and back, checks its selection
and padding, and verifies a single release when the pool closes.

The [viewport test](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternViewportInstrumentedTest.java)
releases a drag and narrows a tile from 360 to 340 px during the snap.
It supplies frame times at a quarter and half of the animation. Android
must draw the same tile at its new width before it reaches its final
position, 10 px from the top. This checks layout and drawing order.
Use device traces to measure frame time.

The [Android pattern grid](USAGE.md#horizontal-reading-direction) now
measures inherited controls in the grid’s direction with zero or positive
spacing. [The Android tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternDirectionInstrumentedTest.java)
check recycled and cached tiles, focus and selection. A [pinned heading](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternPinnedDirectionInstrumentedTest.java)
first shown after a distant jump needs one measurement. A direction change
adds one and scrolling within the section adds none. The
[sparse grid checks](../library/src/test/layout/java/mobi/parchment/widget/adapterview/PatternViewportTest.java)
verify that a jump to tile 1,000 binds only the three landing tiles.
[Four more tests](../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridPatternLayoutManagerTest.java)
clear the data or remove the adapter while the grid binds a destination
tile. The pattern recycler and a plain recycler both leave an empty grid
with no pending request. Two more cases change an offscreen item while
scrolling in either direction. If that interrupts a bind, the next layout
restores the missing tile at its original edge. The tests check the exact
bind count and both visible positions without forcing a layout.
The [pinned heading tests](../library/src/test/layout/java/mobi/parchment/widget/adapterview/StickyPatternLayoutTest.java)
interrupt vertical and horizontal scrolls. They check the original heading,
button focus and body positions after the grid settles.

With negative spacing the foreground grid binds complete groups. The
[overlap tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PatternOverlapDirectionInstrumentedTest.java)
verify inherited RTL controls on the first layout in either scroll
direction. Center and end jumps reuse the same target after measuring
it for the snap position. If a callback replaces the adapter during
binding, measurement or selection, the old group stops drawing.

Foreground [Android lists](USAGE.md#horizontal-reading-direction) now
measure wrapping rows in the inherited direction on both axes. The
[device tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ListDirectionInstrumentedTest.java)
use a row that needs 96 px in LTR and 120 px in RTL. In a 240 px
viewport the centered RTL row begins at 60 px. The tests also cover
cached returns, a focused button and a clipped physical left edge.
[Adapter replacement tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ListDirectionReentryInstrumentedTest.java)
check that a shorter replacement can take over during a jump.

The [paired parallax examples](USAGE.md#paired-parallax) also support
inherited direction inside background list rows. [Android tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PassiveListDirectionInstrumentedTest.java)
check the foreground and background pixels on the same frame. The
[clipping tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PassiveListAdmissionInstrumentedTest.java)
cover a retained row as its first pixel appears, including a fractional
scroll that leaves the row’s integer bounds unchanged.

In a foreground [Android grid](USAGE.md#horizontal-reading-direction), a
wrapping card can change the height of its row or the width of its column.
The [device tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/GridDirectionInstrumentedTest.java)
check individual spans, a partially filled last row and cached cards on
both axes. The [jump tests](../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridDirectionTest.java)
center the whole row even when the selected card is shorter. They also
change the column count and direction together at a one-pixel breakpoint.

In a background [parallax grid](USAGE.md#paired-parallax), cards enter
the viewport individually. The [direction tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PassiveGridDirectionInstrumentedTest.java)
cover both scroll axes and clipped cards that change size before becoming
visible. The [placement tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PassiveGridAdmissionInstrumentedTest.java)
check fractional movement and the first frame after a column shrinks.
The [interruption tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PassiveGridClearInstrumentedTest.java)
check that a callback can clear a scene or change direction without
leaving a partially attached row.

### Keyboard entry and exit

After scrolling a [bound shelf](USAGE.md#remember-an-independently-scrolling-shelf),
Shift+Tab can move back through the cards and out to the preceding control.
The [keyboard tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ShelfKeyboardFocusInstrumentedTest.java)
also return to a secondary button on the remembered card when every
card uses the same button IDs.

The [edge tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ShelfKeyboardEdgeInstrumentedTest.java)
distinguish a hidden button from one with a single visible pixel. List
traversal checks each button, including a remembered control whose card
has changed. The tests compare Tab stops with Android’s visible bounds
when a button extends past its card. Explicit focus links still work.

When Tab moves focus within an idle list, it reveals the part of the
control that its card can show. The tests measure the signed scroll
distance on both axes and check that a newer scroll request, a focus
alignment or a redirection to another control takes precedence. They
also cover focus searches delegated to Android’s `FocusFinder` and
direct focus changes from a child’s key listener.

## Order of work

The [clock sampler](../checks/mosaic-trial/README.md#rebuild-the-optional-clock-sampler)
builds separately from the private mosaic trial APK. The host checks use
scripted clocks to catch failed readings and rejected log writes.
The [clock check](../checks/mosaic-trial/README.md#check-device-clocks-against-shell-markers)
compares UTC markers, process starts and frame times for each launch.
The [recording check](../checks/mosaic-trial/README.md#check-a-continuous-recording)
matches the original stream to the plan and reader journal. A 48-launch
emulator recording passed this check but had no frame report for the
return movement on launch 34. The combined check rejected it and accepted
a separate 48-launch rehearsal on the API 35 emulator.
The [duration check](../checks/mosaic-trial/README.md#check-the-launch-and-telemetry-delay)
verifies that the command and the app’s 160 ms wait for frame reports
can both finish before the process snapshot. The [listener test](../checks/mosaic-trial/src/test/java/mobi/parchment/measurement/mosaic/MosaicTelemetryTest.kt)
holds navigation open, then delivers a report 159 ms after navigation
ends and another at 160 ms. Only the first is retained. Next, verify
display mode, power and thermal conditions before interpreting frame times.

Each row is a sequence of focused pull requests. Address a demonstrated failure
before expanding the affected API. Keep working paths available throughout.

| Stage | What a developer should be able to do | Evidence required to advance |
| --- | --- | --- |
| 1. Installation | Find the correct source guide. Consume coroutines or Compose independently. | Check preview links, standalone Maven staging, POM and Gradle metadata, resolved versions and scopes, exact source and AAR contents. Reject missing tests and accidental dependencies. |
| 2. Measurements | Reproduce comparisons from the same build and inputs. | Validate launch identity, schedule, frame coverage, thermal state and display rate. Detect replayed logs, quantify observer cost and test the analysis with known effects. |
| 3. Navigation | Reach a masked card, reverse a scroll and resize a window without losing a place. | Compare IDs, full and clipped bounds and pixels after movement in both directions. Exercise semantics, keyboard, D-pad, RTL masonry and large text. |
| 4. Compatibility | Upgrade without rewriting Java or Kotlin calls, XML, plugins or saved state. | Run frozen binaries, recompiled apps, Kotlin default and named arguments, protected hooks and minified clients. Check supported SDKs, build tools, Compose versions, ADPF and the layout compiler separately. |
| 5. Interop | Hoist scroll commands, viewport, selection and actions above a host. Keep existing calls valid. | Prove one attachment, stable keys, listener cleanup, Lifecycle stop and restart, Fragment view replacement, bounded saved state and real process restoration. |
| 6. Large feeds | Recycle Compose rows, share nested movement and load data incrementally. | Cover disposal, exact drag and fling consumption, Paging placeholders, cancellation, drops, offline retry, database refresh and invalidation. Keep Paging and media dependencies optional. |
| 7. Native Compose | Pass a Modifier, keyed data, state and composable slots without an adapter. Start with a repeating pattern grid. | Isolate Foundation from AndroidView consumers. Verify content reuse, sparse windows, restoration, scroll actions, section headers and decorations. Then cover lists, shelves, spans, indexed seeking, masonry, justified rows, carousels and paired scenes. |
| 8. Scroll and motion | Choose a stopping rule or add depth without replacing the collection. | Use the motion checks below for each renderer. Preserve defaults, focus order and reduced motion. |
| 9. Adoption | Compare a social feed, photo library, publication, travel story and large media browser against familiar Android alternatives. | Build each example from scratch. Test preview and migration instructions, search, accessible controls, versioned recordings and reproducible performance. |
| 10. Distribution | Select a compatible version from tested installation and API documentation. | Rehearse each artifact privately, check dependency alignment and shrinker rules, then review each candidate separately before any public release. |

## Scroll and motion checks

- Preserve free scrolling, alignment, paging and looping where the View layout
  supports them. Cover signed offsets, velocity, interruption, nested handoff,
  wheel, trackpad and rotary input. Check edge cases at both ends and the loop seam.
- Compare paired parallax by stable scene and local progress. Exercise reversal,
  resize, changes to either layer and restoration. Test image crops, repeating
  backgrounds and independent layers separately.
- Try magnetic capture and focal snapping as opt-ins. Keep the masked carousel
  free by default. Check spring and decay behavior at zero animation scale.
- For transforms, arcs, cover flow and stacks, inspect drawing order, clipping,
  hit targets, semantics, focus and the number of active children.
- Build recipes for shared elements, linked collections, scroll storytelling and
  video scrubbing. Verify ownership during a new gesture, source changes and
  disposal. Keep playback and editorial choices in the sample.

## What counts as evidence

Run the [contribution checks](../CONTRIBUTING.md) on every change. Start with
a failing test or a deliberately broken fixture. Favor immutable snapshots and
small named operations. Preserve warnings as errors and check the actual tests
that ran. Verify touch, focus, IME, window insets, folding, split screen,
desktop resizing and 1× and 2× text. Record TalkBack and Switch Access outcomes
on devices separately from semantics tests.

An immediate scroll can cause the adapter to load and bind more rows.
The [list tests](../library/src/test/motion/java/mobi/parchment/widget/adapterview/ImmediateRevealTest.java)
check that a data refresh during binding keeps the requested ID, pixel
offset and focus when the item survives. One case selects ID 12, focuses
ID 21 and places ID 20 at a 39 px offset. It follows all three items
through changes during ID lookup. The
[pattern grid](../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridPatternLayoutManagerTest.java)
and [carousel](../library/src/test/parallax/java/mobi/parchment/widget/adapterview/MaskedCarouselTest.java)
also cover an edit before the target appears.

The [selection checks](../library/src/test/motion/java/mobi/parchment/widget/adapterview/ImmediateRevealTest.java)
exercise a snapping list before its first draw and after adapter replacement.
They follow the selected item through inserts, changes during binding and
a callback that chooses a different item. When that callback chooses item 27
and a refresh adds one row at the front, item 27 stays centered at position 28.
The tests also request a different row from inside an ID lookup and verify
its position and alignment across two layouts.
Two more cases reveal row 27 during the lookup and keep the selected ID
in both a snapping list and a free list. The tests also replace the
adapter or reselect a row during an insert and check that the earlier
edit does not move the newer selection a second time.
A pending selection can also lose its item when the list shrinks.
While the list checks the fallback position, one test removes the
adapter and another replaces it with a single row. The replacement
must never receive position 11 from the previous list. A third test
replaces the adapter during the initial bounds check and verifies that
its new selection stays centered after a refresh moves it one row.
When the same adapter selects a new row during the count, the tests
verify that the list stops reading the previous row’s ID.

On a list without snapping, a prefetched row can still be offscreen.
Asking to select it must leave a pending scroll at the requested offset.
The tests check that offset across an insert, a scroll requested while
counting rows and the completion result for an animated seek.

The same tests release a prefetched row during selection. A callback
can choose another row or scroll to it while leaving the selection alone.
The tests check both layouts so an older jump cannot take over on the
second pass. The adapter also enables and disables snapping while
counting rows. Each case checks the target row and its offset on both
passes. Another test selects a row directly through the layout manager
and measures how far the next snap must move. A custom layout continues
to receive calls through its public selection override.

An animated scroll can report `REPLACED` and still lose the new
destination. The tests check both the result and the visible row on
finite, circular and snapping lists. A [workload callback](../library/src/test/observers/java/mobi/parchment/widget/adapterview/WorkloadHintSinkTest.java)
also requests row 14 at a 13 px offset while the list starts an
animated scroll to row 35. The test checks that exact offset.

[Observer tests](../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ListLayoutManagerUpdatesTest.java)
replace listeners while an incremental adapter delivers a refresh.
Two distinct observers can compare equal. The tests replace one with
the other before its turn during a refresh, invalidation and single
edit. Both skip the change in progress. The tests end each adapter’s
updates at invalidation.
The list tests also replace or remove the adapter while a pending
selection looks up its stable ID.

A refresh followed by two more inserts moves item 27 to position 30.
The tests check selection before layout and alignment afterward. They
also shrink the list during a lookup and interrupt consecutive retries.
If the selected ID disappears, a callback can shrink the list again
while the adapter supplies a fallback ID. The tests check that a list
with two remaining items reports position 1 and an empty list clears
selection. Other cases choose a newer selection, request an offset or
replace the adapter during the lookup.

For Android adapters the tests switch data sources after reattachment
during selection and checked-item lookup. [Nested shelf checks](../library/src/test/adapters/java/mobi/parchment/widget/adapterview/NestedShelfPoolContinuityTest.java)
identify the observer while the view is attached, held for reuse or released.
[Extension tests](../library/src/test/architecture/java/mobi/parchment/widget/adapterview/LayoutManagerExtensionTest.java)
check independent subscriptions. The empty view must still appear when a
custom layout overrides a change callback or stops listening. Another
case gives a custom manager and layout their own observer helpers. The
host must still deliver exactly one change after the layout listens again.

The same tests save a selection before a replacement adapter has drawn.
They restore it with and without stable IDs, wait for data and repeat
the save after a newer selection. They also check a focused neighbor,
narrower rows, circular wrapping and a grid that starts at the end.
[Saved shelf tests](../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ShelfStateStoreTest.java)
use signed IDs and restore a button on the neighboring card after a prepend.
[Android tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ImmediateRevealInstrumentedTest.java)
save the view hierarchy before layout, pass it through a parcel and restore
it into an empty list. After a prepend, the stable item moves to position
13 while the positional selection stays at 12.

If the selected item is missing, a lookup for its replacement may change
the data again. The list tests shrink five rows to two during that lookup
and check that the second row is centered. They also bring the original
item back during the lookup and check that its ID takes priority.

For a saved window that was already on screen, the tests change the
adapter while looking up the first visible item or the selected row.
They check a smaller list, removal of the adapter and a new selection
in the replacement adapter. Two controls reveal another row while
keeping the fallback row selected when the original ID is absent.

The tests also replace an adapter while it reports its count, including
a count of zero, and during a retry after repeated insertions. They check
that loading two new rows after an empty layout restores the last row
when the old ID is missing. A grid with a span lookup changes selection,
swaps adapters or shrinks while reporting its item count.

An adaptive grid saved without stable IDs uses a positional anchor. The tests
refresh or remove its rows while checking the saved position, replace
the adapter and select an item in the new grid. A second hierarchy restore
during span lookup must keep the newer first visible row and its top edge.

The [nested list tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedVerticalListTest.kt)
hide and restore the status bar on a phone. They check the selected row,
its clipped edge and finger travel during a drag. Android 9 can report a
stable inset even after hiding the bar. The tests use the host’s visibility
flags. At each position check they verify parent and child offsets immediately
and again on every frame while layout is pending. On an Android TV with no
status bar, the same assertions run while the host removes and restores
37 px of top padding. This tests movement within the window. It gives
no evidence about system bar animation on a TV.

Use the [mosaic trial](../checks/mosaic-trial/README.md) as a starting point.
Match IDs, geometry, assets, gestures and final content across direct Views,
AndroidView and native Compose. Include RecyclerView and Foundation controls
where they can perform the same work. Compare setup steps and installation
size alongside first display, scroll latency, frame deadlines, reflow,
allocations, memory, CPU, GPU and power. Isolate startup, warm interaction,
profiles and optional ADPF. Retain invalid sessions and missing values.

Before confirmation, define the meaningful difference and stopping rule.
Report paired estimates, uncertainty and regressions per workload, device and
supported refresh rate across low, middle and high tiers at 60, 90 and 120 Hz.
An emulator can verify behavior. A speed claim needs matched physical runs
with adequate precision. Publish the method and the measurements behind
each result, including inconclusive outcomes. Remove identifiers before
sharing measurements. Keep the [original recordings](../checks/mosaic-trial/recording.md)
private. They can contain device identifiers and events from other apps.

## Delivery status and pending non-automated verification

The [Android CI report check](../scripts/android_reports.py) matches the six
API 35 shards against tests in core, ADPF, the sample, the Compose gallery and Showcase.
The [upgrade matrix](../checks/upgrade/README.md) runs frozen and recompiled
clients on API 21, 23, 35 and 37. On API 35 and 37 it also runs a frozen
3.1.0 client with the staged BOM and Kotlin libraries.

The [archive checks](COMPATIBILITY_MATRIX.md#archive-checks-in-the-source-preview)
require ART baseline profiles in `library`, `recyclerview`, `compose`,
`compose-native` and `coroutines`. Those five AARs and `adpf` also include
the [embedded Android Lint rules](../lint/README.md). The [offline rehearsal](../scripts/rehearse_release_gates.py)
checks the staged artifacts, including their [footprint budgets](../checks/budgets/footprint.json),
and runs [strict KDoc verification](../scripts/check_kotlin_kdoc.py).

Three non-automated verification and release tracks remain explicitly separate from
CI and are never inferred from emulator or synthetic checks:

1. **Physical hardware 60/90/120 Hz performance trials (`PERF04D`, `PERF04`,
   `PERF05B2`, physical `PERF06`, `PERF07`, `T1–T6`):** Initial single-handset
   flagship verification on a physical Google Pixel 8 (Android 17 / API 37,
   60 Hz & 120 Hz) — covering instrumented `:adpf` / `:starter` (retired after
   the historical `0d562eea6d` trial) / `:showcase` /
   native Compose suites (57/57), 96-launch dual-rate sparse mosaic pilot with
   continuous Perfetto display history, settled `F12` navigation, observer-cost
   controls, ART baseline profile ABBA trials (`mosaic-trial` and `:showcase`),
   and post-Stage-14 `:benchmark` + Phase 14 A/B verification — is documented in
   [PIXEL8_HARDWARE_TRIAL_REPORT.md](testing/PIXEL8_HARDWARE_TRIAL_REPORT.md).
   Multi-device confirmation across low- and mid-tier handsets and 90 Hz panels
   remains open.
2. **Manual human accessibility reviews (`N1S-HUMAN`, `A5-HUMAN`):** Spoken
   TalkBack traversal, Switch Access scanning, 200% font/display scale,
   reduced-motion walkthroughs, and physical Android TV / Google TV remote,
   gamepad, and TV TalkBack checks on real hardware follow the
   [manual accessibility verification protocol](testing/A5_HUMAN_ACCESSIBILITY_PROTOCOL.md).
3. **Maintainer-only release signing and Stable promotion (`F05`):** PGP signing,
   Maven Central upload, release tagging, and promoting Stable documentation beyond
   `3.1.0` occur only after maintainer review and publication.
