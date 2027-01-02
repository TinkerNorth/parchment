# Changelog

All notable changes to Parchment, newest first. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

---

## [Unreleased]

### Added

- The 3.2.0 release rehearsal stages eight Maven modules and the compiler plugin marker. The BOM aligns seven modules. Kotlin companion artifacts include offline Dokka documentation and Kotlin sources.
- **Core Views 3D Spatial Motion Engine:** Added zero-allocation `ItemMotionPolicy`, `ItemMotionPose`, `SpatialMotionPolicy`, `MotionTransform3D`, `AbstractAdapterView.setItemMotionPolicy()` / `getItemMotionPolicy()` / `refreshItemMotion()`, and `CardTransformPresets` (including seven orientation-aware 3D presets: `coverFlow3D`, `cylindricalWheel`, `cardCube`, `bookFlip`, `accordionFold`, `helixDepthWheel`, and `cardDeckStack`, alongside `arcTable`, `coverFlow`, and `stackedCards`), backed by unified Z-ordered painting and hit-testing, back-face culling, rounded-outline `PorterDuff.Mode.SRC_ATOP` depth dimming and specular sheen, and automatic reduced-motion neutral fallback. [Spatial 3D motion](docs/USAGE.md#spatial-3d-motion-and-card-transforms)
- **Interactive Card Decks:** Added `CardDeckTouchController` with 2D drag-to-peel swipes, rotational tilt, live underlying-card scaling, critically damped snap-back, an `O(1)` bounded undo ring (`DEFAULT_UNDO_CAPACITY = 64`), `saveState()` / `restoreState()` persistence, tap-background-card-to-focus, programmatic dismiss/undo/bring-to-front APIs, and directional accessibility actions. [Interactive card decks](docs/USAGE.md#interactive-card-decks)
- **Crop Parallax & Depth Backdrops:** Added `ImageCropParallax` for bounded image-inside-frame crop translation without blank margins and `DepthBackdropRenderer` / `DepthBackdropLayer` for zero-allocation multi-plane repeating backdrops with 64-bit phase wrapping and reduced-motion freezing. [Crop parallax and depth backdrops](docs/USAGE.md#crop-parallax-and-depth-backdrops)
- **Material 3 5-Preset Carousels, Indicators & Auto-Play:** Expanded `MaskedCarouselView` with `CENTERED_HERO`, `UNCONTAINED`, and `FULL_SCREEN` presets (alongside `HERO` and `MULTI_BROWSE`), vertical (`setVertical`) and circular (`setCircularScroll`) modes, inner crop mask parallax (`setItemMaskParallaxFactor`), tap-to-focus (`setTapToFocusEnabled`), focal snapping (`setFocalSnapEnabled`, `focalOffsetForPosition`, `getCurrentFocalPosition`), and `CarouselMaskAware` / `OnCarouselItemMaskListener` progress callbacks; added allocation-free `CarouselIndicatorView` (`WORM`, `EXPANDING_PILL`, `SCROLLING_DOTS`, `SEGMENTED_BAR`) with declarative `parchment_indicator*` XML attributes (`<declare-styleable name="CarouselIndicatorView">`) and lifecycle-, touch-, reduced-motion-, and TalkBack-aware `CarouselAutoPlayController` (`LoopMode.WRAP`, `PING_PONG`, `STOP`). [Masked photo carousels](docs/USAGE.md#masked-photo-carousels)
- **Modern Interactions & Physics:**
  - Added `GridPinchZoomController` for smooth two-finger pinch-to-zoom column morphing on regular and masonry grids, including `saveState()` / `restoreState()` persistence. [Pinch-to-zoom grid columns](docs/USAGE.md#pinch-to-zoom-grid-columns)
  - Added `DragRangeSelectController` for 2D drag lasso multi-selection and additive checked-item listeners (`AbstractAdapterView.addOnCheckedItemsChangedListener()` / `removeOnCheckedItemsChangedListener()`). [Check multiple rows](docs/USAGE.md#check-multiple-rows)
  - Added `AsyncListAdapter.submitList(items, OnListSubmittedListener)` and `AsyncListAdapter.SubmitOutcome` (`COMMITTED`, `SUPERSEDED`, `REJECTED`) for deterministic background diff completion callbacks. [Adapter updates](docs/ADAPTER_UPDATES.md)
  - Added `PrependAnchorPolicy` (`DEFAULT`, `MAINTAIN_VIEWPORT_ANCHOR`, `PIN_TOP_IF_AT_TOP`) and `OnPrependAnchorListener` for zero-jump top prepend viewport anchoring. [Zero-jump prepend anchoring](docs/USAGE.md#zero-jump-prepend-anchoring)
  - Added `ActivePlaybackFocusController`, `PlaybackFocusConfig`, `PlaybackEligibilityPredicate`, and `OnActivePlaybackItemListener` for single-winner media autoplay focus with dwell hysteresis, velocity gating, and pre-buffer lookahead. [Active playback focus](docs/USAGE.md#active-playback-focus)
  - Added `CollapsingChromeTracker` for hero collapse progress, directional floating-chrome visibility, and optional edge snapping. [Collapsing headers and chrome](docs/USAGE.md#collapsing-headers-and-chrome)
  - Added `HapticDetentConfig`, `HapticDetentController`, and `HapticDetentType` for velocity-gated, cooldown-throttled tactile detents. [Haptic detents](docs/USAGE.md#haptic-detents)
  - Added keyed collapsible accordion support on `SectionAdapter` (`CollapseMode.HIDE_ALL`, `CollapseMode.KEEP_FIRST_ROW_HEADER`, `setSectionExpanded`, `setSectionCollapseMode`, `saveExpandedState`, `restoreExpandedState`). [Collapsible accordion sections](docs/USAGE.md#collapsible-accordion-sections)
  - Added foldable display posture support via `FoldHingeBounds`, `HingeSpanPolicy`, and `SnapAlignment.forHinge`. [Foldable hinges and multi-pane grids](docs/USAGE.md#foldable-hinges-and-multi-pane-grids)
  - Added `MagneticSnapPolicy`, `AbstractAdapterView.setMaxFlingItems()`, `setTapToSnapEnabled()`, `setMaxSnapDurationMillis()`, bounded LRU capacity on `ShelfStateStore` (`DEFAULT_MAX_SAVED_ENTRIES = 1024`, configurable constructor), opt-in ADPF GPU workload burst hints (`AbstractAdapterView.setGpuWorkloadHintsEnabled()`, `notifyGpuWorkloadIncrease()`, and `WorkloadHintSink.notifyGpuWorkloadIncrease()` / `AdpfWorkloadHintSink`), and `PatternLayoutManager.supportsPredictiveItemAnimations()` in `:recyclerview`.
- Added three Kotlin libraries to the source preview. [`:parchment-compose-native`](compose-native/README.md) provides `LazyLayout` collections backed by Parchment's 64-bit scrolling and spatial solvers. [`:parchment-compose`](compose/README.md) provides `AndroidView` hosts, typed controllers, `ParchmentHostPrefetchConfig`, `Dp` helpers, nested scrolling and pooled Compose rows without a Compose Foundation dependency. [`:parchment-coroutines`](coroutines/README.md) adds viewport, checked-item, working-range and playback-focus flows, suspending scrolls and `AsyncListAdapter` helpers.
- The preview [BOM](bom/README.md) supplies version constraints only. All six Android libraries embed [Lint checks](lint/README.md) in `lint.jar`. The AARs for `:library`, `:recyclerview`, `:parchment-compose`, `:parchment-compose-native` and `:parchment-coroutines` also bundle ART baseline profiles.
- **Android TV, Google TV & 10-Foot UI (Core `:library`):** Hardened all six native collection views for 10-foot TV remotes, gamepads, TV TalkBack, and Mali-G31 / 4K GPU performance with zero `androidx.leanback` dependency: default `ViewGroup.FOCUS_AFTER_DESCENDANTS` when unspecified in XML; confirm and long-press activation (`DPAD_CENTER`, `ENTER`, `NUMPAD_ENTER`, `BUTTON_A`), `BUTTON_L1`/`BUTTON_R1` and `CHANNEL_UP`/`CHANNEL_DOWN` page jumps, `BUTTON_B` active multi-select cancellation, and `SOURCE_JOYSTICK`/`SOURCE_GAMEPAD` input in `GenericScrollInput` (`AXIS_HAT_X/Y` with 25 ms D-pad dedupe, left-stick `AXIS_X/Y` `MotionRange.getFlat()` Schmitt hysteresis and `360 ms`/`120 ms` repeat governor, and trigger paging); automatic directional `SoundEffectConstants` emission (API 31+ `getConstantForFocusDirection`, silent on boundary no-ops); single-pass incremental adjacent D-pad focus scrolling with `90 ms` repeat throttling, single oversized item stepping, untransformed `FocusKeylineController` bounds, pinned-heading clearance, and post-update/nested-shelf focus preservation; `MaskedCarouselView` D-pad focal opening across all five presets and circular seams with RTL `ScrollDirectionManager` sync; `CarouselAutoPlayController.setPauseOnFocus()` and Android TV spoken TalkBack (`FEEDBACK_SPOKEN`) detection; `CardDeckTouchController.setKeyboardControlEnabled()` (D-pad/`BUTTON_X` spring-flight dismiss, `BUTTON_B`/`DEL` undo without swallowing `BACK`, top-card focus continuity); `ActivePlaybackFocusController` `PlaybackFocusConfig.Builder.preferFocusedItem()` (default `true`); non-touch D-pad fallbacks on `ItemGestures` (`AbstractAdapterView.moveItem`), `DragRangeSelectController`, `GridPinchZoomController`, and `CollapsingChromeTracker`; `saveLayer`-free clipped `SRC_OVER` 3D motion overlays for `CarouselWindow` and `clipToOutline` rounded cards plus `SEVERE` thermal specular-sheen suppression; HDMI `24/50/60 Hz` `Display.Mode.getModeId()` refresh-rate invalidation, fixed-rate TV ARR clamping, and API 29+ event-driven `PowerManager.addThermalStatusListener`. [Android TV & 10-foot UI](docs/USAGE.md#android-tv-google-tv-and-10-foot-ui)
- **Android TV, Google TV & 10-Foot UI (Compose Native, Compose Bridge & Companion Modules):**
  - **`:parchment-compose-native`:** Added `LazyLayoutPinnableItem` focus pinning across all seven native lazy hosts with smooth `BringIntoView`, circular D-pad wrap, full-band column-locked Masonry/Justified search, and main-axis-only clipping preserving cross-axis focus halos; added `ParchmentPivotBringIntoViewSpec` (with sticky-header inset protection and accordion-collapse header focus handoff), `Modifier.parchmentTvFocusGroup()` (applied automatically on `LazyParchmentShelf`), `ParchmentCarouselOptions(focusToFocus = true)` + `Modifier.parchmentAutoPlayFocusPause()` + spoken TV TalkBack auto-play pause, TV-playable `LazyParchmentCardDeck(cardShape = ...)` (buried-slot `depth > 0` focus blocking, D-pad/gamepad dismiss & undo, top-card focus continuity), `ParchmentPlaybackFocusConfig(preferFocusedItem = true)` + `Modifier.parchmentPlaybackFocusTarget()` + `reportFocusedItem()`/`clearFocusedItem()`, `SpatialMotionFrameCache` (1× per-card evaluation per frame, `+50f` focus Z-order boost, culled `canFocus = false`) and `Modifier.parchmentSpatialMotion(clipShape = ...)` `saveLayer`-free clipped `BlendMode.SrcOver` shading, `ParchmentHapticDetentConfig(soundFallbackEnabled = true)` with silent-TV short-circuiting, `Modifier.parchmentFocusToAlign()`, keyboard/D-pad support on `ParchmentItemGestures`, `ParchmentDragRangeSelect`, `ParchmentSectionScrubber`, and `ParchmentMorphContainer`, and `ChannelUp`/`ChannelDown`/`ButtonL1`/`ButtonR1` key handling with `SoundEffectConstants`. [Native Compose TV guide](compose-native/README.md#android-tv-google-tv-and-10-foot-ui)
  - The [Compose View hosts](compose/README.md#android-tv-focus-and-playback) and nested scroll wrapper use `ViewGroup.FOCUS_AFTER_DESCENDANTS`. Host controllers expose `focusAlignment`, `focusPosition()`, `focusedPosition` and `observePlaybackFocus()`. Use `ParchmentItemCallbacks.onItemFocused` for item events, `ParchmentShelfController.useLogicalDirection` for logical RTL order and `ParchmentParallaxController.snapAlignment` for parallax snapping. `ParchmentComposeRow` now isolates remembered state by item key without assigning its pooled `ComposeView` an Android View ID.
  - **`:recyclerview`, `:adpf`, `:layout-compiler`, `:lint`, and `:parchment-coroutines`:** Hardened `PatternLayoutManager` for off-screen focused-candidate retention, settling-aware smooth focus-keyline scrolling with pinned-header clearance and `reverseLayout` parity, bounded multi-viewport `onFocusSearchFailed`, and configuration-change/re-entry focus restoration; split CPU and GPU HAL circuit breakers in `AdpfWorkloadHintSink` with immediate native session teardown on `RESULT_PIPE` or dual `RESULT_NOT_SUPPORTED`; added Android TV XML attribute codegen (`focusableInTouchMode`, `descendantFocusability`, `nextFocus*`, `stateListAnimator`, `longClickable`, `addStatesFromChildren`, `scaleX`/`scaleY`, `transformPivotX`/`transformPivotY`, `@bool/...`) in `:layout-compiler`; added the 8th embedded Lint check `ParchmentTvBlocksDescendants` (Leanback manifest-gated), Compose TV container recognition, Leanback `onBindRowViewHolder` shelf-ID checks, and qualified-field ADPF sink analysis in `:lint`; and added `AbstractAdapterView.activePlaybackFocus()` (`PlaybackFocusState`) and bounded `workingRangeEvents(capacity, onBufferOverflow)` in `:coroutines`.
  - **`:sample` Google TV 10-Foot Experience:** Added a Leanback launcher manifest (`android.software.leanback`, `touchscreen`, and `gamepad` `required="false"`, `CATEGORY_LEANBACK_LAUNCHER`, density-specific PNG banners on API 21–23 and a vector banner on API 24+), a 10-foot Google TV Browse Home built with Parchment (`TvBrowseHome` with six horizontal rails, `ShelfStateStore`, `SharedRowPool`, Instant Preview Hero Banner, 5% overscan margins, and `TvControllerHintBar`), 16:9 TV layouts and remote/gamepad controls across all 18 activities, six synthesized 48 kHz 16-bit mono PCM WAV earcons (`TvAudioEngine` via `SoundPool` with `USAGE_ASSISTANCE_SONIFICATION` and zero `requestAudioFocus`), and TV bitmap/memory trimming.

### Changed

- Organized unreleased 3.2.0 core `:library` public types out of `mobi.parchment.widget.adapterview` into focused packages: `HapticDetentConfig`, `HapticDetentType`, and `HapticDetentController` moved to `mobi.parchment.widget.haptics`; `FoldHingeBounds` and `HingeSpanPolicy` moved to `mobi.parchment.widget.foldable` (with hinge snap-alignment calculation consolidated on `SnapAlignment.forHinge(FoldHingeBounds, int, int)`); and `DepthBackdropLayer` and `DepthBackdropRenderer` moved to `mobi.parchment.widget.adapterview.backdrop`.
- The Compose Native release AAR compresses small class files together. This reduces the download size and increases the size of the intermediate JAR extracted during builds. The publication check compares each file with the Android plugin output before staging consumers.

- Native Compose now generates the Android resource class in `mobi.parchment.compose.lazy.library`. Earlier preview clients that imported `mobi.parchment.compose.lazy.R` directly need to [update that import](compose-native/README.md#architecture-and-runtime-boundary).
- Native Compose decks, accordion sections and zoomable grids now take immutable `ParchmentCardSwipeDirections`, `ParchmentKeySet` and `ParchmentPinchColumnTiers` values. Apply the new accordion header modifier to its click target. Slot decorations receive a read-only draw scope. See the [source preview migration notes](compose-native/README.md).
- Auto-play pause handles support overlapping focus owners. Range selection can roll back a preview by key, and deck undo retains up to 64 dismissals across recreation. Spatial motion and playback reuse their per-frame storage. Fling handoff preserves velocity at finite edges.
- The Java sample shares navigation, TV controls and lifecycle handling across all 18 activities. The spatial gallery retains its active collection and deck history across recreation. Memory pressure cancels outstanding warming while leaving the host ready for new requests. The USB artwork option only adds debug resources and permissions when requested.
- The Compose showcase keeps each stage’s saved state across navigation. On TV, drawers and details cover both panes and restore focus when closed. The showcase also clears artwork on memory pressure and ships license notices for Nord, Inter and Roboto Mono.
- In the Views preview, call `DragRangeSelectController.attach(host, listener)`. The host owns checked items and enables multi-selection automatically for adapters with stable IDs. Use `getCheckedItemIds()` to read the selection.
- Card deck and carousel auto-play controllers now implement `AutoCloseable`. Call `cancelActiveInteraction()` on a deck to cancel a pending dismissal without losing undo history.
- Rounded carousel masks now default to outline clipping on TVs, low-memory devices and thermally throttled hosts. An explicit shader preference still takes precedence.
- Both native Compose `ParchmentParallaxStage` overloads accept foreground `contentPadding`. When passing content lambdas positionally, name the content arguments to keep them after the new optional parameter.
- Native Compose layouts track the focused key across layout changes, respect both padded viewport edges when the keyboard opens and expose item positions and headings to accessibility services.
- In an edge-to-edge native Compose list, passing keyboard insets through `contentPadding` now brings the focused text field above the keyboard when it fits. When the keyboard or a pinned header leaves too little room, the list follows the caret.
- The Compose Native source preview now uses `ParchmentCarouselPreset`, `ParchmentSection`, and `ParchmentHapticDetentType`. Pass local pixel coordinates to `ParchmentHingeBounds`. Implement `ParchmentItemExtentProvider` without a viewport argument for lists and shelves. Existing Views adapters keep their 3.1.0 contracts.
- Upgraded `:sample` (pure Java Views/XML) and `examples/compose/showcase` (Jetpack Compose) into visually and functionally aligned Nord Coastal editorial twin showcases sharing design tokens, coastal artwork prints, and typography, covering all Parchment layouts, 3D spatial presets and interactive card decks, Material 3 carousels, 1,000,000-row jumps, accordions, paired parallax, pinch-to-zoom, drag lasso selection, playback focus, and foldable hinge splits alongside compiled layout factories, ADPF hints, R8 minification and bundled ART baseline/startup profiles. Compose compiler checks cover the public native Compose API and named Showcase classes and composables, including internal and private declarations in the app.
- Retired the standalone `:starter` sample app in favor of the [Compose Showcase app](examples/compose/README.md#run-the-showcase) and an isolated non-launcher `checks/compose/apk` DEX-purity check in `scripts/verify_compose_consumer.py`.

### Fixed

- Native Compose workload hints now include a drag’s final movement when it reaches the observer together with the end of scrolling. A release or layout correction no longer reports a programmatic jump.
- Finite native Compose lists, shelves and grids now apply a drag to the updated collection when data changes immediately before input. A change in width during a vertical drag or in height during a horizontal drag keeps the accepted movement. They also fill newly visible space on the first layout when padding or the viewport grows.
- Native Compose lists and shelves keep the visible row and the remaining drag distance when a missing prefix sum changes size estimates during scrolling or snapping. Backward drags also fill both edges of a list, shelf or grid when the previous window touches the new one across a gap.
- Native Compose layouts preserve accepted drag distance when a jump waits for layout, including when the app saves and restores the pending request. Lists, shelves and grids apply the drag from the measured edge and discard fractional motion that went beyond it.
- Native Compose lists that follow new items fill the window on the first layout after a batch append. A missing extent prefix for a pinned row or nested sticky header no longer moves the visible rows on the next layout.
- Native Compose lists, shelves and grids now land on the requested row on the first jump near the end of a collection. When the last rows are too short to fill the viewport, earlier rows fill the space immediately. Grids also skip fully hidden tiles when choosing the first visible item across a gap.
- Right-to-left lists now apply padding changes when a row returns from the cache or first appears after a jump. Labels move into place without another scroll.
- Android lists and grids now preserve edge feedback when a late frame crosses the end of a fling. A nested parent receives only the distance left after the child reaches its boundary, even when every visible row changes. A new touch or scroll started from a callback takes precedence over the old fling.
- A one-way swipe on a native Compose card deck can slow down past the dismissal threshold without snapping back. Deliberate reverse flicks still cancel or change direction. Holding a card still before release discards stale velocity.
- Native Compose decks now return a held card to rest when a font scale or touch configuration change interrupts the drag. The next swipe starts from the center.
- View carousels now wait for the host to accept an advance before changing the active slide. Auto-play can continue when the adapter grows after the last stop.
- Nested scroll gestures now use the child transforms at touch-down, even when a child moves or changes scale before the drag begins.

- `AsyncListAdapter` keeps the latest list and reports each outcome when an executor submits another list before returning. Clearing an empty adapter also reuses its queued worker.
- A long jump in a Views list now checks conflicting row sizes on both sides of the gap. Short and tall viewports land on the same row when the index disagrees with measured sizes.

- Views lists now refresh position-dependent row sizes after a prepend and recognize changes in the availability of an exact prefix index. Short scrolls over the same rows no longer require a full prefix scan.

- Section adapters now discard stale ID lookups when a child is removed, collapsed or moved during the search. Nested sections stop at the first invalidated read.

- Native Compose lists now report the first visible row when only the gap after its predecessor remains on screen.

- Native Compose lists, shelves and grids fill the viewport when a scroll reveals shorter rows than expected. Animated jumps keep their requested offset when the destination is taller than estimated.

- Native Compose placement animations now account for changes in the scroll origin when the viewport resizes or circular scrolling switches on or off. A scroll requested during an edit takes effect immediately.

- Native Compose grids now update their accessibility dimensions after an edit. Keyboard and accessibility actions use the visible page and interrupt older programmatic scrolls.

- Paired parallax with `ENDS_TOGETHER` keeps short artwork in bounds after a resize and shows stage fill for unpaired scenes. During a drag, one-scene View backgrounds can prepare the next scene before the current pan ends. Native Compose can animate from the old end to a newly appended foreground scene.

- Native Compose playback and viewability reuse one pending alarm per started tracker. A callback that replaces a deadline at the same instant now keeps that replacement. Tests with a virtual clock must also advance the Android main looper. Playback and viewability allocate less while scrolling through nearby item keys.

- Native Compose playback now responds to eligibility changes while idle. Stopping or disposing a tracker from a viewability callback clears pending work and visible keys safely. Removing a collection also stops pending impressions when its observers remain in composition.

- [Compose View hosts](compose/README.md#controllers-item-callbacks-and-prefetch) now follow replacement adapters that compare equal. When recomposition clears a selection, the incoming callback receives the change. Controllers release item callbacks when a host is pooled or disposed.
- Removing a [RecyclerView pattern layout manager](recyclerview/README.md#install-a-repeating-group) before clearing its adapter no longer keeps the adapter alive through the manager. Retained section snapshots also release previous adapters.
- Native Compose carousels keep the focal card across reorders and resizes. Circular layouts resolve the visible copy and reachable targets at either edge. Indicators report the correct page over a shortened final interval and skip drawing outside the canvas clip.
- In `LazyParchmentCardDeck`, a tap beyond the visible cards now reaches the parent even when a control on the hidden reserve card extends into that area.
- Long circular patterns no longer measure a second copy of the viewport when the next seam is billions of pixels away. Pattern and masonry layouts keep a distant focused tile offscreen after large jumps.

- Native Compose tiles, parallax layers, pagers, indicators, previews and decks now fit Android layout and measurement limits at extreme sizes. Pattern and spatial prefetch refresh when viewport or layout changes invalidate previous requests.
- Native Compose grids refresh changed spans, hinge policies and measured row heights when a new snapshot replaces items and appends others. Masonry and justified layouts refresh changed aspect ratios, including ratios used to plan later rows.
- Large lists now split and rebalance the row-size index without copying rows into temporary arrays.

- Native Compose grids now reduce oversized lane gaps to keep tiles within the available width. They also honor left and right hinge policies in both layout directions and refresh prefetch sizes after the split changes. Grid searches respect shorter item counts after a longer layout. Masonry restores an empty viewport from the nearest tile across all columns.
- Large lists now shift cached size adjustments after an insertion in logarithmic time. A shift that keeps all positions in range reuses the existing index without allocating.

- Views keep the latest adapter, its rows and its data observers together when a callback replaces the adapter during a swap.
- Native Compose lists and shelves keep measured sizes with their items when positional estimates shift. An unavailable prefix falls back to individual estimates. Prepend policies and callbacks also apply across simultaneous changes to layout width or the extent provider.
- Compose now updates readers when you change a host controller setting or replace the haptic controller on a native item gesture state. Previously, a reader could show the old value until another change triggered recomposition.
- Native Compose playback and viewability trackers now evaluate the same layout they record, so a timer or focus change between two equal layouts cannot hide the return to the first layout. Scrolling also allocates less memory when tracking visible items.
- Working-range observers now receive exits only for positions they entered, including when another callback changes the range. A listener added during layout waits for the settled range, and an exception during immediate subscription releases the listener.
- Pinches continue across column changes. Cancelling a deck drag or closing auto-play from a listener releases its pending work. A late scroll completion cannot reset auto-play on a new host. Cancelling range selection restores the original checked items, even when the selection mode changes during a callback. Nested scrolling parents can now claim the initial swipe before a deck or row gesture takes control.
- Compose restores the saved reading position when data arrives after an empty first frame or the viewport regains space. A subsequent scroll request overrides the saved position. Finite pagers now honor restored positions too.
- Native Compose keeps the reading key and signed edge when leaving circular mode or reordering pages. A jump after publishing edited rows uses the new positions even before the next measurement.
- Grid and parallax placements retain 64-bit offsets through reversal and pane positioning. Folded displays release stale clip state.
- Compose collections now install the complete `preferredFrameRate` modifier while voting. Fixed-rate TVs skip both the vote and its graphics layer.
- In a [grid split by a foldable hinge](docs/USAGE.md#foldable-hinges-and-multi-pane-grids), a tile restricted to one pane now moves to the next row when it runs out of space. With very large lane counts, integer overflow could place it in a negative lane or in the wrong pane.
- A list now keeps the [replacement scroll](docs/USAGE.md#completion-for-an-animated-request) when an adapter or workload callback interrupts the start of an animated scroll.
- A [selection made during prefetch cleanup](docs/USAGE.md#scrolling-programmatically) now survives the earlier command. A direct layout selection can also replace a pending scroll on a snapping list.
- On a list without snapping, selecting an undrawn row no longer cancels a pending [immediate scroll](docs/USAGE.md#scrolling-programmatically). An animated item seek still reports `REPLACED`.
- [Restoring a list](docs/USAGE.md#pixel-movement-and-exact-offsets) now keeps a newer selection and checks the row again if the adapter changes during an ID lookup. A refresh could leave a position selected beyond the end of the list.
- During [restoration](docs/USAGE.md#pixel-movement-and-exact-offsets), replacing an adapter from inside a row count callback cancels the old selection. A grid also keeps a newer selection made while checking the row count for a span lookup.
- A grid could crash while [restoring a saved position](docs/USAGE.md#pixel-movement-and-exact-offsets) if a count callback removed or replaced its adapter.
- Replacing an Android adapter from an item ID callback after reattaching a list could crash during [observer delivery](docs/ADAPTER_UPDATES.md). If you pause and resume layout updates, use the layout’s `AdapterViewManager` for both calls. Calling `adapter.unregisterDataSetObserver(layout)` directly can now throw `IllegalStateException`.
- An [immediate selection](docs/USAGE.md#pixel-movement-and-exact-offsets) follows its stable ID when more rows arrive during a refresh. A jump could previously center the adjacent row.
- A [pending selection](docs/USAGE.md#scrolling-programmatically) now stops using the old row count if the adapter changes during a bounds check. Removing the adapter could crash, and a smaller replacement could receive an invalid position.
- An [incremental adapter](docs/ADAPTER_UPDATES.md) can now replace or remove observers during a full refresh or invalidation. Previously it could deliver a callback twice or crash.
- A [selection requested during an ID lookup](docs/USAGE.md#scrolling-programmatically) now takes priority over the earlier selection. The earlier jump could leave the new row offscreen.
- A [pattern grid](docs/ADAPTER_UPDATES.md) restores missing tiles after a content update interrupts scrolling. Previously a tile could stay blank until you scrolled again.
- A saved list now remembers a [pending selection](docs/USAGE.md#scrolling-programmatically) through recreation before its first draw, even if the adapter starts empty.
- With snapping enabled, [selecting a row](docs/USAGE.md#scrolling-programmatically) before a new adapter draws its first frame now brings the requested row into view. The first layout could previously select a different row.
- [Immediate scroll requests](docs/USAGE.md#scrolling-programmatically) keep their target and offset when a list, pattern grid or masked carousel binds a row that triggers a data update. Replacing the adapter cancels the old request.
- When another edit arrives during a [stable ID lookup](docs/ADAPTER_UPDATES.md), a pending scroll can now follow the last row past its original position.
- A [pattern grid](docs/ADAPTER_UPDATES.md) now cancels a jump and leaves the grid empty if its adapter is removed or cleared while binding a tile. Previously the jump could throw an exception.
- [Masked carousel](docs/USAGE.md#scrolling-programmatically) previews open to full width when requested with `scrollToPosition`. Explicit offsets still place the exposed edge.
- On Android TV, the [Compose carousel](examples/compose/README.md#a-native-carousel-frame) keeps the focused card fully visible after a D-pad press. A second scroll could crop the card after it opened.
- [`MasonryGridView`](docs/USAGE.md#masonry-photo-grids) and the [Compose masonry example](examples/compose/README.md#resize-a-masonry-window) keep the same print and crop when you widen the window and return to its original size.
- Android accessibility services can scroll the [Compose masonry example](examples/compose/README.md#scroll-masonry-with-android-accessibility-actions) forward and backward. The grid previously responded to touch but exposed no forward action on the first screen.
- When you move between controls with Tab or Shift+Tab, an idle `ListView` scrolls just far enough to show the focused control. A configured focus alignment still controls placement.
- Tab and Shift+Tab skip fully clipped cards and buttons in a `ListView`. A button with one visible pixel remains a keyboard stop.
- Shift+Tab can leave a shelf bound to `ShelfStateStore` after you scroll across its cards. Returning with Tab still restores the remembered control.
- The optional [hardware parallax background](docs/USAGE.md#paired-parallax) now waits for the GPU to finish writing a discarded frame before reusing its buffer. Detaching during a render also releases the buffer when the render finishes.
- Background `GridView` cards in `ParallaxView` now inherit the grid’s reading direction as they enter the visible area. A row or column that shrinks on attachment reveals its neighbor in the same frame.
- Foreground `GridView` cards inherit the grid’s reading direction on both axes. Uniform and spanning grids use the tallest or widest card in a group when centering a selection, including after a direction change.
- `ListView` rows now inherit the list’s reading direction on either scroll axis. Wrapping rows use that direction for jump distances, clipped offsets and placement after recycling. This includes rows entering the background of a paired parallax scene. An explicit row direction still takes precedence.
- `GridPatternView` tiles and pinned headings now inherit the grid’s reading direction on first display, after recycling and when the direction changes. This includes overlapping groups with negative spacing. Relative padding and controls follow that direction inside each tile. Explicit child directions still apply.
- `MaskedCarouselView` keeps its center crop when cards are prefetched or supplied by typed factories, staged adapters or sections. Rebinding a prefetched preview gives the adapter its own card and preserves the card until final release.
- Fixed crashes when lists and masked carousels share compatible cards through `SharedRowPool` or a carousel takes a card from `AsyncPoolWarmer` for ordinary on-demand binding. Reused previews follow the new selection. A detached card with transient state stays out of reuse.
- `MaskedCarouselView` now measures ordinary adapter cards in the carousel’s right-to-left direction when they enter the viewport. Controls and relative padding follow that direction inside both the full card and the clipped preview. Explicit card directions still apply.
- Cards in `MasonryGridView` and `JustifiedGridView` now inherit right-to-left layout when first shown and after recycling. Captions and relative padding follow the grid unless the card sets its own direction. Column and row order stay the same.

## [3.1.0] - 2026-12-21

Parchment `3.1.0` is a drop-in, binary- and source-compatible minor release over `3.0.0` (`:library` remains pure Java with zero runtime dependencies). Alongside `mobi.parchment:parchment` and `mobi.parchment:parchment-recyclerview`, this release publishes two new optional Maven Central modules: `mobi.parchment:parchment-adpf` (Android 16+ ADPF workload hints) and `mobi.parchment:parchment-layout-compiler` (with Gradle plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`).

### Added

- Added `AbstractAdapterView.swapAdapter(adapter, preserveRecycledViews)` and the 4-argument `ShelfStateStore.bind(key, shelf, adapter, preserveRecycledViews)` overload so compatible adapters sharing a view type layout contract can retain detached typed scrap views across adapter swaps and nested shelf rebinds.
- Added `TypedViewFactory`, `StagedAdapter` (separating `createView`, `bindView`, and optional background `prepareItem` / `bindView(..., prepared)` stages, with `SectionAdapter` delegation), and `AsyncPoolWarmer` (off-UI-thread inflation into a host's typed scrap pool or `SharedRowPool` with `AutoCloseable` cancellation and adapter-swap generation guards).
- Added concentric working-range APIs (`WorkingRangeTier`, `WorkingRangeSpec`, `WorkingRangeSpec.Builder`, `WorkingRangeSnapshot`, `OnWorkingRangeListener`, `WorkingRangeSubscription`, and `AbstractAdapterView.setWorkingRangeSpec()`, `getWorkingRangeSpec()`, and `observeWorkingRange()`) reporting `PRELOAD`, `DISPLAY`, `TRAILING`, and predicted fling landing-zone ranges across all six native collection types (`ListView`, `GridView`, `GridPatternView`, `MasonryGridView`, `JustifiedGridView`, and `MaskedCarouselView`) and passive `ParallaxView` backgrounds.
- Added opt-in unbuffered 240 Hz touch ingestion and velocity-gated visual drag prediction (`AbstractAdapterView.setTouchPredictionEnabled()`, `isTouchPredictionEnabled()`, and `getVisualDragPredictionOffsetPx()`, disabled by default) with single-layout-per-VSYNC drag coalescing, smoothstep velocity gating (`150–450 dp/s`, capped to `min(12 ms, 1.25 * frameInterval)`), API 34+ nanosecond timestamps and stylus `MotionPredictor` delegation, deceleration braking (`< 2 dp` snap to zero), instant micro-reversal zeroing, directional headroom clamping, entering-edge guard materialization, lockstep pinned headers and section decorations, ephemeral canvas compositing without mutating child translations, and automatic opt-out under `ParallaxView`, `MaskedCarouselView`, nested scrolling, active `EdgeEffect`, multi-pointer gestures, severe thermal throttling, and lifecycle/adapter changes, plus a live **Touch prediction (240 Hz)** toggle and telemetry readout in the sample app's **Motion and edges** screen.
- Added API 33+ AGSL `RuntimeShader` analytic rounded-rectangle SDF masking on `MaskedCarouselView` (`parchment_cardCornerRadius`, `setCardCornerRadius()`, `getCardCornerRadius()`, `setHardwareShaderMaskingEnabled()`, `isHardwareShaderMaskingEnabled()`, and `isHardwareShaderMaskingActive()`, inactive by default until a positive corner radius is configured) with automatic fallback on pre-API 33 and software canvases, plus a live **AGSL SDF mask** toggle and status readout in **Coastal carousel**, alongside the API 31+ `RenderEffect`-backed `BlurEffects` helper (`isBlurSupported()`, `apply()`, `clear()`, and `DownsampledBlur` `0.25×` downsampled blur; safe no-op on API 21–30).
- Added opt-in API 29+ ephemeral `RenderNode` fling layer caching on `AbstractAdapterView` (`setFlingLayerCachingEnabled()`, `isFlingLayerCachingEnabled()`, and `getCachedFlingLayerCount()`, disabled by default) with `600 dp/s` enter / `250 dp/s` exit velocity hysteresis, a 24-layer VRAM cap, dynamic exclusion of interactive, surface, transformed, blurred, oversized, or pinned-heading children, real-time descendant invalidation with thrash suppression (`2` invalidations), and zero-persistent-VRAM teardown on fling exit, touch-down, `stopScroll()`, visibility/enabled loss, severe thermal throttling, reduced motion, active `EdgeEffect`, adapter updates, or detach, plus a live toggle and session-peak readout in the sample app's **Row recycling** screen.
- Added opt-in API 34+ Hardware Composer (HWC) background plane offloading on `ParallaxView` and `RecyclerParallaxView` (`setHardwareBackgroundPlaneEnabled()`, `isHardwareBackgroundPlaneEnabled()`, and `isHardwareBackgroundPlaneActive()`, disabled by default) using an internal `SurfaceView` Z-below host (`z = -2`), double-buffered `HardwareBuffer` + `HardwareBufferRenderer` + `SyncFence` overscan rendering, atomic `AttachedSurfaceControl.applyTransactionOnDraw` frame synchronization, a process cap of at most 2 active planes, and automatic Canvas fallback on pre-API 34, non-opaque backdrops, transforms/clipping, severe thermal throttling, reduced motion, surface/web descendants, or software canvases, plus a checkable **Hardware background plane** overflow toggle and live DPU / Canvas status readout in **Tidal atlas**.
- Added the pure-Java `WorkloadHintSink` SPI (`WorkloadHintSink`, `WorkloadHintSink.Reason`, `AbstractAdapterView.setWorkloadHintSink()`, and `getWorkloadHintSink()`, disabled by default) dispatching CPU bursts on post-idle `TOUCH_DOWN` (`>= 100 ms` dwell), fast `FLING_START` (`>= 600 dp/s`), and `PROGRAMMATIC_JUMP` with a `250 ms` cooldown, visibility/attached/enabled gating, and severe thermal suppression; paired with the optional `mobi.parchment:parchment-adpf` companion artifact (`AdpfWorkloadHintSink`), a pure-C11 JNI bridge dynamically resolving Android 16 (API 36)+ `APerformanceHint_notifyWorkloadIncrease` via `dlsym` with 16 KB-aligned ELF64 binaries, zero `libc++_shared.so`, safe no-op fallback when unavailable, and an opt-in **ADPF workload hints (API 36+)** toggle and burst telemetry readout in **Motion and edges**.
- Added the optional pure-Java 17 build-time layout compiler Gradle plugin (`mobi.parchment.layout-compiler`, published as `mobi.parchment:parchment-layout-compiler` and plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`) that parses Android layout XML with XXE-hardened SAX, emits zero-dependency API 21+ `TypedViewFactory` classes (`public static final ... INSTANCE`, no-arg constructor, and `parent == null` safety for `AsyncPoolWarmer`) covering 15 built-in containers and widgets plus custom view subclasses, `?attr/...` theme resolution, static `<include>`/`<merge>` inlining with depth/cycle checks, configuration-qualified `res/layout-<qualifiers>/` override detection, and AOSP API 21–37 fractional-density text rounding and `style`/`textAppearance`/`@null` precedence parity, integrates with AGP 9 via `@CacheableTask`, and powers compiled factories across **Row recycling** (`RecyclingCardFactory` toggle), **Archive prints** (`ArchivePrintRowFactory`), and **Print selection** (`PrintSelectionTileFactory`).
- Added a dedicated 140-trial counterbalanced ABBA A/B benchmark harness, validator, analyzer, and physical Pixel 8 120 Hz report covering all seven opt-in `3.1.0` capabilities (`touch-prediction`, `agsl-carousel-mask`, `downsampled-blur`, `fling-layer-cache`, `hwc-parallax-plane`, `adpf-workload-hints`, and `compiled-layout-factory`). [Opt-in capabilities A/B report](benchmark/results/phase-14-ab/README.md)

### Changed

- Preserved `SharedRowPool` donor continuity across `setAdapter()`, `clearRecycledViews()`, `trimScrap()`, and `detach()`, and coalesced `ShelfStateStore.bind(...)` adapter installation and state restoration into a single `requestLayout()` pass.
- Replaced the FIFO bound-view cache eviction policy with a zero-allocation S3-FIFO + Kinematic Belady-OPT viewport-aware policy (probation Small queue, protected Main queue with 2-bit frequency counters, 64-entry primitive Ghost ring remapped in place across adapter edits, fast-fling scan resistance, and approaching-edge / landing-zone protection).
- Replaced `ListView`'s bounded 65,536-row upfront extent table with a lazy run-length and sparse residual-delta B+ SumTree so variable-height lists scale lazily past 1,000,000 rows, update only materialized rows on `notifyItemRangeChanged`, and heal sparse stale-extent contradictions in `O(log K)` with exact measured-recovery fallback.
- Replaced `GridPatternView`'s prefix-maximum scan with a static zero-allocation Edelsbrunner centered interval tree guaranteeing `O(log N + k)` visibility queries for tall spanning hero tiles.
- Added 64-item column checkpoints, lazy coupling termination, and `O(log(N / 64))` Fenwick suffix shifts to `MasonryGridView` so in-place aspect-ratio edits converge without repacking unchanged suffixes.
- Upgraded `JustifiedGridView` from single-row greedy breaking to deterministic fixed-horizon Knuth-Plass dynamic programming to reduce row height deviation while preserving lazy million-item scalability and underfilled final-row target heights.
- Upgraded `CellDivider` geometry from an `O(owners * N^2)` nested scan to a zero-allocation `O(N log N)` band-axis sweep-line with exact fallback for overlapping or degenerate tiles.
- Native collections now skip redundant parent `invalidate()` calls on API 23+ pure child-offset movement frames when no children attach or detach and no dividers, section decorations, active edge effects, reorder drop targets, non-fading scrollbars, or passive redraws require host repainting.
- Native collections now honor standard Android `android:scrollbars` XML attributes and runtime `setHorizontalScrollBarEnabled()` / `setVerticalScrollBarEnabled()` setters instead of forcing scrollbars always on, and only call `awakenScrollBars()` when an enabled scrollbar moves.
- Preserved window attachment and HWUI DisplayLists via temporary `detachViewFromParent()` / `attachViewToParent()` reuse across adaptive grid lane-boundary reflows, same-window jumps, and passive `ParallaxView` scene transitions, and retained surviving unused adaptive-grid reflow rows in the bound-view cache to reduce rebinds across resize boundaries.
- Eliminated duplicate viewport position hash maps and per-frame container allocations during layout, persisted verified pixel-index state across steady `ParallaxView` scroll frames, replaced `O(K^2)` passive-window reconciliation with zero-allocation `O(K)` reconciliation, preserved `double`-precision sub-pixel residuals across large parallax spans, and throttled `TYPE_VIEW_SCROLLED` accessibility events to 100 ms intervals with immediate idle flush and detach cancellation.
- Kept unaffected `GridPatternView` body groups cached while section headers are pinned, switched pinned heading positioning to RenderNode offsets and deterministic `AbstractAdapterView.getChildDrawingOrder()` (shared across drawing, touch dispatch, `OnItemClickListener`, and `ItemGestures`), skipped unnecessary pinned-heading Z hit-rect checks, made section decoration commits zero-allocation, and switched API 26+ axis-aligned overlay exclusion to `Canvas.clipOutRect()`.
- Replaced `android.widget.Scroller` with a zero-allocation nanosecond `double`-precision physics engine paired with `Choreographer.VsyncCallback` (API 33+) / `Choreographer.FrameCallback` (API 21–32), eliminating 120 Hz / 240 Hz step quantization jitter while preserving AOSP cubic-spline fling parity.
- Added exact C¹ fling-snap settling on reading-line snapped `ListView` and `GridView` collections (velocity-matched constant deceleration with critically-damped spring fallback), catch-and-re-fling momentum chaining (`0.65×` same-direction velocity carry within 350 ms, capped at `ViewConfiguration.getScaledMaximumFlingVelocity()`), and hybrid canvas-level sub-pixel residual rendering (`[-0.5f, +0.5f]` during motion, `0f` at rest, without mutating child translations) across native foreground collections and `ParallaxView` passive backdrops.
- Added Adaptive Refresh Rate (`API 35–37`) and three-tier thermal degradation (`NOMINAL` / `MODERATE` / `SEVERE`) with upfront `HIGH` touch-down and jump votes, nanosecond velocity voting across drags, flings, and `ParallaxView` backdrops, immediate idle collapse to `DEFAULT`, API 36 ARR/headroom listener and API 37 velocity-point ceiling integration, thermal prefetch clamping (`2 -> 1 -> 0` with automatic restoration on cooling), and severe-thermal reduced-motion parallax degradation.
- Replaced single-shot adjacent prefetch with a 5-stage deadline-interruptible pipeline (`S0` worker data prep, `S1` view creation, `S2` binding, `S3` measurement into the bound-view cache, and opt-in API 29+ `S4` `RenderNode` display-list warmup) paired with a zero-allocation dual-mode trajectory predictor (Kalman drag prediction + exact fling settling oracle with uncatchable blur-past skipping, thermal working-range scaling, sustained-drag gating, entering-edge cache headroom, and opt-in passive `ParallaxView` prefetch co-driving).
- Preserved eligible nested shelves across outer-row bound-view cache detachment and reattachment when `ShelfStateStore` prepared state matches, cutting redundant nested rebinds during shelf scrolling.
- Expanded the consumer upgrade gate (`checks/upgrade/`) to validate both published `2.4.0` and `3.0.0` baselines across 20 debug and R8-minified APKs on API 21, 23, 35, and 37, and hardened Maven Central HTTP 429 retry/backoff and `User-Agent` handling across release, upgrade, and reference verification scripts.
- Upgraded the `:benchmark` comparative release suite baseline from `2.4.0` to `3.0.0`, added recovery handling to `benchmark/scripts/suite.py`, and captured 1,480 validated trials comparing `3.1.0`, `3.0.0`, and `RecyclerView` 1.4.0 across host-JVM and physical Pixel 8 Android 17 60 Hz / 120 Hz runs (`0` errors, `0` candidate median frame overruns across 120 Hz cold/warm and 60 Hz warm, 100% G/F/A/S parity). [Release benchmark results](benchmark/results/release-suite/README.md)

### Fixed

- Fixed `AbstractAdapterView` pre-attach drag frame scheduling across `onAttachedToWindow()` and `onLayout()`.
- Fixed `CheckedItemsState` super-state parceling with explicit typed tags (removing deprecated `readParcelable`), guarded shared-pool offers during adapter resets, and preserved pending-jump host tracking across remaps, data-set changes, state saving, and teardown when the cell host is null.

## [3.0.0] - 2026-12-14

### Added

- Expanded the `:benchmark` release suite and analysis pipeline (`benchmark/scripts/suite.py`) to compare candidate, released `2.4.0`, and equally provisioned `RecyclerView` controls across ten matched interaction and layout workloads plus variable-text, RTL, and large-font axes with strict 5-slot environment separation (`host-jvm`, `emulator`, `physical-hardware` 60 Hz and 120 Hz), cold/warm dispersion, counterbalanced ordering, refresh-rate locking, and geometry/focus/accessibility parity checks, with captured `host-jvm` (540 trials) and physical Pixel 8 60 Hz (400 trials) and 120 Hz (540 trials) datasets. [Benchmark guide](benchmark/README.md)

- Checked rows now use a bounded saved-state payload (up to 8 KiB of encoded keys per view). A collection can recover an oversized selection from the application's data model using `isCheckedItemRestoreRequired()` and `restoreCheckedItemIds(long[])`. [Saving large selections](docs/USAGE.md#saving-large-selections)
- The [sample gallery](docs/USAGE.md#exploring-the-sample-app) opens with three coastal examples, searchable topics and focused configuration pages. Try range selection, live feed updates, fling handoff, recycling counters, a 100,000-reading survey and the Pinwheel mosaic.

- Native collections and the AndroidX patterned host can align a keyboard-focused button or card on a padded reading line. **Coastal shelves** centers its active control on keyboard re-entry.

- Native collections and the patterned AndroidX layout manager can report one terminal outcome for each accepted animated scroll. The sample’s **Go to print** action displays the result of its request.
- Consumer instrumentation tests can seek a stable item, wait for a collection to settle and assert continuous tile visibility. [Espresso actions](docs/TESTING.md)

- Native and patterned AndroidX collections forecast upcoming stable media IDs and target sizes. The Justified prints catalog prepares the next artwork with Glide and cancels obsolete requests.
- Native collections support additive scroll listeners. Native and patterned RecyclerView hosts report immutable viewport snapshots to independent observers, including changes from layout and resize.
- Native collections can reveal an offscreen item on the next layout with `scrollToPosition`. The **Go to print** dialog offers **Reveal now** alongside animated scrolling.
- Collections expose signed pixel movement, offset item placement, exact long coordinates where available, and an immediate stop. The **Pixel controls** sample shows how much a nudge consumed.
- Added opt-in logical horizontal coordinates, focus navigation and snap alignment to the native collection views and AndroidX pattern manager.

- Added independent reverse-order and end-anchor options to native lists, grids and mosaics and the AndroidX pattern manager.

- Native lists, grids and patterns can animate to a stable item ID with a per-request `SnapAlignment`. In **Chapter mosaics**, **Return to Winter’s opening print** follows the same print after an Autumn edit.

- Native circular lists, grids and patterns can align the last and first items to the same reading line with `parchment_alignCircularItems`. The sample’s **Circular scroll** gallery centers its real cards across the seam.
- Native collections and the patterned RecyclerView snap helper expose immutable current, target and settled item positions. The sample pager displays all three during motion.

- The **Collection load states** example shows empty results, progress and retry actions, and keeps previously loaded prints visible during a refresh. [Loading and retry](docs/USAGE.md#loading-an-empty-result-and-retry)

- Native freely scrolling lists can follow appended messages within a configurable pixel distance of the previous end.
- The **Editable field notes** catalog example keeps each field’s draft, cursor and selection when its row is recycled or the screen is recreated. [Editable-row recipe](docs/ADAPTER_UPDATES.md#keep-editable-rows-by-field-id)

- Collections can report a tile’s clipped bounds, visible fraction and stable identity after a continuous dwell period. The Masonry prints catalog counts unique prints viewed for at least 600 ms.
- A section can pin its first adapter item with `SectionLayout.withPinnedHeader(extentPx)` on the native patterned host or RecyclerView. The **Pinned gallery titles** example keeps the active chapter’s field-note button in reach.
- Patterned collections expose **Next chapter** and **Previous chapter** accessibility actions for real section headings. Both native and AndroidX hosts report the reached heading to the accessibility service.
- Native collections now scroll with a mouse wheel, horizontal trackpad gestures and rotary encoders. Shift + wheel scrolls a horizontal collection.
- Android 12 and newer can capture long screenshots of finite vertical collections and return the reader to their original position.

- A screen can use `ShelfStateStore` to remember each horizontal shelf’s scroll offset, selection and focused control across row reuse and Activity recreation. The **Coastal shelves** example uses one store for six locations.
- Compatible native shelf adapters can share a screen-owned pool of detached cards while preserving each shelf’s selection and scroll state.
- Patterned collections can mix full-width items, regular grids and repeating mosaics in one viewport with `setSectionLayoutLookup`. The native host uses the children of a `SectionAdapter`, and the RecyclerView bridge uses a `ConcatAdapter`. The **Gallery sections** example shows the three layouts together.
- `RecyclerParallaxView` pairs a finite patterned RecyclerView foreground with a native Parchment background. **Shoreline field log** in Tidal atlas follows field notes in route order and shows each location’s print from a separate catalog.
- Changing a native or RecyclerView section layout now preserves the active tile’s viewport edge, selection and focus within the new scroll range. **Gallery sections** switches between the chapter layouts and a contact sheet.
- `JustifiedGridView` groups photos into full-width rows using adapter-provided aspect ratios and a preferred row height. The **Justified prints** sample shows how the rows regroup when the gallery resizes.
- `MasonryGridView` lays out a vertical gallery in fixed columns. Each photo takes its height from the adapter’s aspect ratio and starts in the shortest column. The sample catalog includes **Masonry prints**.
- Patterned collections can restart their tile sequence at chapter boundaries with `setPatternChapterStarts` on `GridPatternView` and the RecyclerView `PatternLayoutManager`. The **Chapter mosaics** sample shows Winter’s opening tile staying featured as Autumn gains or loses a print.
- `SectionScrubber` navigates named chapters by stable key through touch, D-pad or accessibility range actions. The **Chapter mosaics** sample follows the Winter opening after an Autumn edit.
- Sections can reserve real adapter rows for an in-flow header and footer, and draw a background or overlay across their visible area on both patterned hosts. The **Chapter field guide** sample opens each chapter’s notes from its footer.
- Regular grids support per-item spans through `GridView.setSpanSizeLookup`. A section heading can fill the current row or column and a featured card can reserve several lanes in fixed or adaptive grids. The sample catalog includes **Featured prints**.
- `MaskedCarouselView` reveals full-size adapter cards through cropped previews. The **Coastal carousel** example switches between hero and multi-browse layouts and exposes a field note on each preview.
- Regular grids can choose their column or row count from a minimum lane size as the viewport resizes. Set `parchment_minLaneSize` in XML or switch between adaptive and fixed counts at runtime. The sample gallery includes an Adaptive grid example.
- Section layouts can follow a named section across adapter replacement or reordering. A section key works with shared, isolated, or unstable row IDs.
- Native lists use exact child row dimensions through nested `SectionAdapter` instances. Child adapters can also prepare content on their own executors within the host’s two-item prefetch budget.
- Native variable-size lists can seek catalogs beyond 65,536 rows using application-provided cumulative row sizes, including through nested section adapters.
- Native collections honor Android overscroll modes at finite edges. Apps can supply their own edge effects and tune fling friction.

- Native row reordering can start from a grip and draw insertion feedback directly over the current drop target.
- Native swipe actions can announce an app-provided label. The **Archive prints** sample reveals keyboard-accessible controls and restores the last archived print with Undo.

- Native collections support stable-ID multi-selection, keyboard ranges, and accessibility select and clear actions. [Multi-selection](docs/USAGE.md#check-multiple-rows)

### Changed

- Hardened CI workflows with fail-safe pull-request change routing (`scripts/ci_scope.py`) that preserves required `build` and `Instrumented tests (emulator)` checks on verified docs/website-only PRs without deadlocking branch protection, deterministic two-shard API 35 instrumentation with strict JUnit XML report verification (`scripts/android_reports.py`), cancellation-safe aggregation, mixed-failure-safe bounded Maven Central HTTP 429 retries (`scripts/gradle-with-maven-retry.sh`) across Android gates and consumer guide checks, and a post-deploy live documentation smoke suite (`website/tests/production.smoke.mjs`).

- Native collections defer snapped `setSelection()` teardown into `onLayout()`, coalesce child add/remove invalidations to at most one host `invalidate()` per frame, reuse overlapping views via `detachViewFromParent()`/`attachViewToParent()`, skip unused `start`/`onScreen` jump redraw probes and unchanged child re-measures, retain jump-cache donors during offscreen `scrollToPositionWithOffset()`, and skip interior-move prefetch scheduling when no adjacent tile or cell is approaching the viewport.

- Removed the unused 5-argument `SectionDecorations.commit` overload, replaced the sample app’s blanket `Autofill` lint suppression with explicit `android:importantForAutofill="no"` on non-autofillable inputs, removed a stale `UselessParent` layout ignore, narrowed the sample app’s unchecked plane-inflation cast suppression, documented preserved deprecated `GestureDetector` constructor suppressions, and marked historical parallax design plans as superseded by the usage and architecture guides.

### Fixed

- Pure Android Views Java consumers compiling without `androidx.annotation` on the classpath no longer receive compiler warnings (`Scope.LIBRARY_GROUP` or missing `RequiresApi` annotation methods) when using any public `:library` view or type (including `CheckedItemsState`, `ViewportState`, `TileExposureSubscription`, and `MediaForecastSubscription`), and neither `AbstractAdapterView` nor `PatternLayoutManager` implements `ViewportObservers.Source` directly.

- Finite native variable-size lists whose `ItemExtentProvider.getItemExtentPrefix` returns missing, out-of-bounds, or stale values retain up to 2,048 contiguous measured row steps to accelerate subsequent disjoint jumps within that measured span until the extent generation, viewport environment, or adapter changes.

- Consumer R8 builds now shrink unused Parchment widgets instead of keeping every collection view unconditionally, retain `Parcelable.Creator` on retained saved-state classes even without `proguard-android-optimize.txt`, ship standalone `parchment-recyclerview` consumer rules for `PooledRowLayout` and `RecyclerParallaxView`, and suppress missing-class errors for `compileOnly` `androidx.annotation` annotations in zero-AndroidX apps.

- A restored collection now retains checked IDs when an initially empty or null adapter loads its first rows through a range insertion, an asynchronous snapshot, a full refresh, or a replacement adapter. Restoration now completes view and layout state before notifying checked-item listeners, emits a window-content-changed accessibility event on membership changes, handles empty or null legacy `CheckedItemsState` parcels, cancels pending restoration on `clearChoices()`, and rejects duplicate stable IDs in multi-selection scans and `AsyncListAdapter` snapshots without corrupting state.

- Patterned RecyclerView tiles already on screen expose their collection coordinates and pinned heading when an accessibility service starts. Application item delegates and nested focus remain available.

- A late image resize in a finite scrolling list keeps the reader’s row at its previous viewport edge, including after a prepend. [Feed anchoring](docs/ADAPTER_UPDATES.md#when-a-feed-image-changes-size)

- A changed row now animates its new content when the same list snapshot also inserts, removes or moves items.
- Packaged Javadoc archives for `parchment` and `parchment-recyclerview` now enforce strict `-Xdoclint:all -Werror` coverage across public APIs, preserve generic-erased legacy bookmarks on `AsyncListAdapter` and `ItemContentAdapter`, and verify offline resolution for both Gradle metadata and POM-only consumers.

## [2.4.0] - 2026-12-03

### Changed

- Named examples in the sample app open directly with fixed rules. Custom setup supports editable standalone collections and all nine foreground/background layout pairings. The catalog, players and configuration screens share TinkerNorth styling and six bundled coastal illustrations. Glide decodes and caches prints for each display size. The standard app works offline, and a debug option loads the same artwork over USB. The Pattern grid showcase cycles through three distinct compositions.
- Headland passage and Collector’s notes scroll their prints at three quarters of foreground speed across scene boundaries and reversals. Coastal prints load on demand with a lightweight placeholder. Recycled tiles request the size of their new layout, and a stationary parallax background can reuse its display list while the foreground moves.

- Owned touch drags apply movement during input dispatch. Standalone drags remove touch slop once. Subpixel movement accumulates across dispatched events, and nested parents keep their full-distance consumption contract.
- Patterned scrolling skips tile searches while visibility is unchanged. List and regular-grid prefetch follows the approaching edge, and typed prefetch can reuse the binding it would evict. If an adapter or row callback disables prefetch or clears the bindings, the pending prefetch stops and releases any newly bound row.
- Range updates visit the changed part of regular windows. Structural edits reuse compatible surviving rows through the next layout. Async list comparisons reuse the ID index from the last published snapshot.

- Scroll frames offset retained children and lay out newly visible rows or tiles. Repeating patterns reuse resolved pixel geometry and index group boundaries across repetitions.
- Snapped jumps and endpoint recovery release temporary views. Recycled children follow changed measurement constraints, and adapters may use the platform's non-recyclable view type.
- Pattern windows bind intersecting tiles and keep logical bounds for snapping, selection, focus and dividers. Large displacements seek directly in repeating patterns and in lists whose adapters declare a fixed row extent.
- Snaps share measured content bounds within each search. Full windows can keep their position bindings across jumps within the configured cache budget. Android 15 and newer receive movement velocity during settling.
- Patterned carousels prefetch entering tiles while protecting recent bindings on reversals. A snapped pattern fling uses the shorter of its native duration and the density-based time to the selected target.
- Observed section adapters index child offsets, and bursts of list snapshots coalesce pending comparisons.
- A jump can retain part of a visible window in a smaller cache. Granular updates preserve unaffected cached bindings.

### Added

- `ParallaxView` pairs two independently recycled Parchment collections on the same axis. A list, grid band or pattern group in the foreground can drive any of the three background layouts. The sample gallery demonstrates continuous strips and single-scene presentation.
- Adapters with indexed identities can implement `StableIdLookup`. Section compositions can configure persistent namespaced IDs and share compatible row types.
- The optional RecyclerView pattern layout supplies initial and adjacent positions to AndroidX prefetch.

- Optional position caching and deadline-aware adjacent item prefetch for recurring binds.
- Patterned viewports can prefetch up to two candidates within the frame deadline. Adapters can prepare immutable row content on a background executor and supply exact variable list extents for distant pixel scrolls.
- Rows can observe binding loss and final disposal. The optional AndroidX integration supports pooling-container release, non-touch nested fling handoff, finite patterned RecyclerView layouts and group snapping.
- Range and payload notifications, asynchronous stable-ID list updates and adapter composition.
- Stable-ID adapters restore the viewport, selection and focused control after a reorder or view recreation, including when data arrives later.
- Directional keyboard navigation, collection accessibility actions and item metadata, and nested drag and fling coordination.
- Optional drag-to-reorder and swipe actions with accessibility equivalents, plus insert, remove, move and change animations.
- A release-mode scrolling benchmark with a RecyclerView 1.4.0 comparator and paired-trial validation.

## [2.3.0] - 2026-11-29

### Added

- A protected
  `GridPatternGroupDefinition(GridPatternGroupDefinition, boolean)`
  constructor, which copies a group the way `GridPatternLayoutManager` admits
  it: in the orientation it is given and, for each item the group holds as
  the copy begins, a plain `GridPatternItemDefinition` of the values the item
  gives as the copy is made, each checked as `addGridPatternItemDefinition`
  checks an item. A copy of `null` is an empty group in the orientation it is
  given (#82, #93).

### Changed

- The release workflow prepares checksums, SPDX and CycloneDX inventories,
  Sigstore bundles, and SLSA provenance for the GitHub downloads. The Maven
  artifacts keep their existing group, artifact ID, and signing format.
- The sample uses a patched OkHttp and Okio dependency chain for image
  loading. The library continues to ship without runtime dependencies.

- `GridPatternLayoutManager` no longer calls a `GridPatternGroupDefinition`
  subclass's methods (#82): it lays out its own plain copy of each group, so
  an override, of `getGridPatternItemDefinitions` or `getGridHeight` alike, no
  longer reaches the layout
  (`aGroupSubclassReturningOtherItems_verticalStartSnap_runsLikeTheItemsItHolds`).

### Fixed

- A quick page fling advances from the visible anchor even when the touch
  events reach the view between two layout frames. Consecutive flings use
  each gesture's own anchor.

- Pattern groups keep the blank rows or columns that precede their first
  item when they scroll and snap. Dense patterns retain visible pixel spans.
  Oversized spans stay within Android's measurable dimensions, and items
  whose grid coordinates exceed the integer range are ignored (#87, #88, #90).
- Scrolling an empty adapter moves no content. An empty pattern definition
  reports `-1` for its first and last group positions (#96, #106).

- Replacing an adapter removes its children and observers, preserves the
  scroll position within the new adapter's bounds, and clears selection when
  the replacement is empty. Detaching and reattaching a view recycles the
  previous children (#70, #72).
- Clearing a drawn grid pattern rebuilds its fallback with one item per
  cell and preserves the first drawn adapter position (#79).
- Programmatic selection wraps in circular mode and clamps on finite
  adapters. Circular scrolling preserves taps when selection while scrolling
  is enabled, and a snapped grid or pattern keeps a selected item within
  its group (#64, #65, #66, #78).

- `GridPatternGroupDefinition`'s public constructor builds its group from a
  snapshot of the list, so the group holds the items the list held at the
  start whatever an item's getter does to the list meanwhile (#94). A getter
  that resized the list could make the build throw
  `ConcurrentModificationException`, from an item before the last on API 35
  and 36 and from any item on the JVM, where a removal could instead drop a
  later item; one that replaced a later item had its replacement built in.

- A `GridPatternGroupDefinition` built for one orientation and given to a
  `GridPatternLayoutManager` of the other was laid out in a mix of the two
  (#93). The definition's own orientation set its grid unit, the spacing
  before its items and the order of their first and last positions, and the
  layout manager's set the group's cell and its items' sizes, so two
  one-by-ones built for horizontal scroll, in a vertical view 400 by 300,
  each took the view's length along the scroll axis, `[0, 0, 75, 300]` and
  `[85, 0, 160, 300]`, where built for vertical scroll they draw
  `[0, 0, 195, 48]`, `[205, 0, 400, 48]` and ten more; a horizontal view was
  the mirror image. The layout manager now admits its copy of each group in
  its own orientation, whatever orientation the group was built for, so such
  a group lays out exactly like the same items built for the view, added or
  set, wherever it stands among the groups
  (`aGroupBuiltForTheOtherOrientationAdded_verticalStartSnap_runsLikeTheGroupBuiltForTheView`,
  `aGroupBuiltForTheOtherOrientationSetBeforeAGroupBuiltForTheView_horizontalStartSnap_runsLikeTheTwoGroupsBuiltForTheViewSet`).
  `GridPatternView` builds every group in its own orientation, so only a
  group given to the layout manager directly, or by a `GridPatternView`
  subclass that reaches it through `createAdapterViewInitializer`, was
  affected.

- A `GridPatternGroupDefinition` or one of its items changed after
  `GridPatternLayoutManager` admitted it put the layout out of step with it,
  and a `null` group in a list, a `null` list or a `null` item threw
  `NullPointerException` (#82). The layout manager counted a group's items,
  and the group its extent, when the group was added, but kept the caller's
  definition and items and read them again on every fill. An item added to
  the group afterwards stopped the fill after the first group (two
  one-by-ones and an item added later drew positions 0 to 2 and nothing more
  in a vertical view); clearing its item list afterwards threw
  `IndexOutOfBoundsException` on the first layout; and an item whose getters
  returned other values afterwards was laid out with them over the extent
  counted before. Grown to three columns in a group two wide it drew
  `[0, 0, 605, 48]` in a view 400 wide; moved to the second row it drew 6
  positions where 12 fit; moved above the first row it was drawn above its
  cell; and alone, having lost its height under `parchment_isCircularScroll`
  with no `parchment_cellSpacing`, it hung the first forward drag. The layout
  manager now keeps its own copy of each group it admits, made when
  `addGridPatternGroupDefinition` or `setGridPatternGroupDefinitions` takes
  it from each item's values, read once, so later changes to the definition,
  its item list or its items never reach the layout; to change the pattern,
  add or set the group again
  (`anItemAddedToAGroupAfterItIsAdded_verticalStartSnap_runsLikeTheGroupAsAdded`,
  `theItemsOfAGroupClearedAfterItIsSet_horizontalStartSnap_runsLikeTheGroupAsSet`,
  `anItemGrowingAcrossTheBreadthAfterTheViewTakesIt_verticalStartSnap_runsLikeTheItemAsAdded`,
  `anItemLosingItsHeightAfterItIsAdded_verticalCircularWithoutSpacing_dragsForwardInTimeLikeTheItemAsAdded`,
  `aGroupChangedAndThenSetAgain_verticalStartSnap_runsLikeTheChangedGroupSet`).
  `null` now means absent: a `null` group in the list given to
  `setGridPatternGroupDefinitions` is skipped
  (`aListOfANullGroupBetweenTwoGroupsSet_verticalStartSnap_runsLikeAListOfTheTwoGroupsSet`);
  a definition built from a `null` list is empty, so `GridPatternView`'s
  `addGridPatternGroupDefinition(null)` and `add(null)` are ignored
  (`aNullListAddedToTheView_verticalStartSnap_runsLikeNoDefinition`); and a
  `null` item, in the list a group is built from or given to
  `addGridPatternItemDefinition`, is ignored like an item that describes
  nothing drawable
  (`aNullItemBetweenTwoItemsAddedToTheView_verticalStartSnap_runsLikeTheTwoItems`,
  `aGroupOfOnlyNullItemsAddedToTheViewWithAdd_horizontalStartSnap_runsLikeNoDefinition`).

- A `GridPatternItemDefinition` that starts outside its group or spans no
  cell broke the layout of its group (#81). Nothing checked the
  `(top, left, height, width)` an item gives in grid cells. An item of no
  height or width, or a negative one, was laid out with no size or with
  inverted bounds; an item with a negative top or left was drawn above or
  before its group, even one reaching into it such as `(-1, 0, 2, 1)`; a
  group whose extent across the breadth came to zero, such as one item of no
  width in a vertical view or of no height in a horizontal one, threw
  `ArithmeticException: / by zero` on the first layout; and under
  `parchment_isCircularScroll` with no `parchment_cellSpacing`, a lone item
  whose cells came to no size or a negative one along the scroll axis laid
  out, then hung the first forward drag. An item that starts above or left
  of its group, or spans less than one cell, is now ignored where an item
  enters a `GridPatternGroupDefinition`, through its constructor or
  `addGridPatternItemDefinition`, so the group holds and counts only the
  items it keeps and lays out exactly as it would without them
  (`anItemWithNoHeightBeforeTwoItems_verticalStartSnap_runsLikeTheTwoItems`,
  `anItemReachingAboveTheFirstRowBeforeTwoItems_verticalStartSnap_runsLikeTheTwoItems`,
  `anItemWithANegativeLeftAddedAfterTwoItems_horizontalStartSnap_runsLikeTheTwoItems`,
  `aGroupOfAnItemWithNoHeight_verticalCircularWithoutSpacing_dragsForwardInTimeLikeNoDefinition`).
  A group whose items are all ignored has none, so it is ignored like a group
  with no items, and a view given only such groups lays out exactly like a
  view with no definition
  (`aGroupOfAnItemWithNoHeightAddedToTheView_horizontalStartSnap_runsLikeNoDefinition`).
  An item one cell high or wide, on the first row or in the first column, is
  still drawn on the cells it names
  (`anItemOneCellHighBesideAnItemAtTheOrigin_verticalStartSnap_isDrawnOnTheGridCellsItNames`).

- A `GridPatternView` group definition with no items broke the layout (#71).
  Alone, it threw `ArithmeticException: / by zero` on the first layout, with
  or without items in the adapter, because the items in one repetition of the
  pattern came to zero. Beside other groups, the outcome depended on its place,
  the snap position, the spacing and circular scroll: the first layout, the
  next jump or the next read of the visible range threw
  `IndexOutOfBoundsException` reading a view of a cell that held none, or items
  were never drawn. Two items then one, with an empty group between them, drew
  positions 0, 1, 3, 4, 6 and 7 in a vertical view under `center` snap,
  skipping every item of the second group; with the empty group last instead,
  under `onScreen`, 0, 1, 2, 5, 8 and 11. Placed first with no
  `parchment_cellSpacing`, it looped forever under `center` or `end` snap, in
  the fill before the first cell, and in most patterns under
  `parchment_isCircularScroll`, in the fill after it: each added cells of no
  size without end. A group with no items is now ignored wherever one is
  added, so a view given only empty groups lays out exactly like a view with no
  definition (`anEmptyGroupAddedToTheView_verticalStartSnap_runsLikeNoDefinition`),
  and among other groups it is as though it had never been added
  (`anEmptyGroupBetweenTwoGroups_verticalStartSnap_runsLikeTheTwoGroups`,
  `anEmptyGroupBeforeAGroup_verticalCenterSnapWithoutSpacing_laysOutInTimeAndRunsLikeTheGroupAlone`,
  `anEmptyGroupBeforeAGroup_verticalCircularWithoutSpacing_laysOutInTimeAndRunsLikeTheGroupAlone`).
  `GridPatternLayoutManager.setGridPatternGroupDefinitions` given an empty
  list, or `null` after a group, went on treating the pattern as set and threw
  the same `/ by zero`; it now falls back to the layout of a view with no
  definition (`aNullListSetAfterAGroup_verticalStartSnap_runsLikeNoDefinition`).

- A `GridPatternView` with no group definition, which lays its items out as a
  plain list, threw `ArithmeticException: / by zero` from any jump that had to
  measure an item it had not drawn. Two jumps did: `setSelection` to a
  position off screen with `parchment_snapToPosition`, under every snap
  position and under `parchment_isCircularScroll`, in both orientations; and
  a data set change that left the item nearest the snap position past the new
  end of the adapter while the new last item was not drawn, snapping or not.
  A view whose definitions were removed with `clear()` before its first layout
  did the same. Its cells were laid out from a stand-in one-by-one definition,
  but the measure specs a jump gives the incoming item divided its cell
  position by the number of definitions, which was zero. Both now come from
  one one-by-one definition the layout manager builds when it is constructed,
  so the view lands, redraws and restores exactly where the same view given
  that definition does
  (`noDefinition_verticalCenterSnap_setSelectionOffScreen_landsWhereOneOneByOneDefinitionLands`,
  `noDefinition_horizontalDefault_dataSetShrinksBelowTheNearestDrawnPositionToAnUndrawnEnd_redrawsLikeOneOneByOneDefinition`),
  and a new cell no longer builds a definition of its own.

- The inherited `android.widget.AdapterView` members report what the view is
  actually showing instead of state Parchment never maintained. `getCount()`
  returned 0 for every adapter, because `AdapterView` fills its item count from
  an observer only its own subclasses register; it now returns the adapter's
  count, or 0 with no adapter. `getFirstVisiblePosition()` returned 0 whatever
  the view was scrolled to, and `getLastVisiblePosition()` returned
  `getChildCount() - 1`, which was right only while the content fitted the
  viewport — Parchment attaches a cell starting exactly at the end edge, so at
  the top of a ten-item list it answered 3 where the last visible position is
  2 — and never right for a `GridView` or `GridPatternView`, where one cell
  holds several adapter positions; both now come from the layout engine's own cells
  and its view-to-position map, so they are adapter positions and not child
  indices, and a partly filled last cell reports only the positions the adapter
  has. Visible means a cell with at least one pixel inside the viewport
  measured inside `android:padding*`, so a cell Parchment attaches past the end
  edge, or holds off the start to keep its divider on screen, is not reported.
  That is the platform `ListView`'s rule everywhere but one pixel: the platform
  counts a row whose end is flush with the start edge, but only when the
  content arrived from that direction, so its answer depends on how the content
  got there and Parchment's does not. With `parchment_isCircularScroll` the
  positions are real adapter positions, never the wrapped ones the engine uses,
  so across the wrap point the first is greater than the last. With nothing on
  screen the pair is 0 and `INVALID_POSITION`, as on the platform widget, which
  keeps the usual `first..last` loop empty rather than running once at -1. A
  position the current adapter does not have is never reported: `setAdapter`
  leaves the previous adapter's cells drawn by design, so while a shorter or
  null adapter is set the pair is the empty one rather than positions that
  would make `getItemAtPosition` throw.

- A data set change after a view was detached and re-attached reached the view
  but not the layout engine. `LayoutManager` registers its data set observer in
  its constructor and unregisters it in `destroy()`, which
  `onDetachedFromWindow` calls, and nothing registered it again, so after one
  detach a `notifyDataSetChanged` removed every child and redrew nothing while
  the view went on reporting the old positions. `onAttachedToWindow` now
  registers it again (`aDataSetChangeAfterAReAttach_reachesTheLayoutEngine`).

- The collection information `AdapterView` puts on an accessibility event comes
  from `getCount()`, `getFirstVisiblePosition()` and `getLastVisiblePosition()`,
  so a screen reader was told a Parchment view held no items and showed item 0
  through `getChildCount() - 1`. It is now told what the view holds and shows.

- `setEmptyView(View)` works past the moment it is called. `AdapterView`
  evaluates emptiness inside `setEmptyView` and then only from a package
  private `checkFocus`, which Parchment cannot call, so the empty view was
  decided once and never revisited: setting an empty view and then an adapter
  left the empty view up and the Parchment view `GONE` for good, and a
  `notifyDataSetChanged` that emptied or refilled the adapter changed nothing.
  The view now re-checks which of the two to show when an adapter is set, when
  the data set changes or is invalidated, and when it is attached after a
  change it missed while detached, so it matches `android.widget.ListView`
  through the same sequence. With no empty view set nothing touches the view's
  visibility, which is what the framework's own guard does.

- `canAnimate()` answered `AdapterView`'s own item count, which Parchment never
  filled, so an `android:layoutAnimation` on any of the three views never ran.
  It now answers from `getLayoutAnimation()` and `getCount()`, and the
  animation runs on the cells the engine drew
  (`aLayoutAnimation_runsOnTheCellsTheEngineDrew`).

- `ContentBound` and its `getAbsoluteSnapPosition` were package private, the
  only such type and member left in the library. Both are `public` like the
  rest of `snapposition/`.

- `parchment_selectOnSnap` under `parchment_isCircularScroll` overrode a tap.
  Circular scrolling forces the `onScreen` snap, under which every cell fully
  inside the view is at the snap position, so the stop after a tap ranked them
  all equal, the first drawn won the tie, and the listener heard the tapped
  cell and then that one, with the selection ending on it (#62). A stop now
  selects the cell the snap lands on, and when more than one drawn cell is
  already at the snap position the snap lands on none of them and the stop
  leaves the selection as it is, so a tap's selection survives its own snap
  (`circularScroll_selectOnSnap_snapToWithSeveralCellsFullyOnScreen_keepsTheSelection`,
  `circularScroll_withSelectOnSnap_aTapOnACellFullyOnScreen_keepsThatCellSelected`).
  The consequence, under circular scrolling with the flag and two or more cells
  that fit the view: a fling, a drag released, a touch at rest and
  `smoothScrollToPosition` no longer select the first fully visible cell, which
  they used to, and a drag released with no residual snap used to change the
  selection without reporting it. Cells the size of the view still select the
  cell the stop snaps on. `start`, `end` and `center` are unchanged: at most
  one cell is at their snap position. `onScreen` without circular scrolling is
  unchanged: it never selected mid-content and still selects the held cell at
  an end. `setSelection` is unchanged.

## [2.2.0] - 2026-09-17

### Added

- `smoothScrollToPosition(int)`, on all three views, animates the cell holding
  the position to `parchment_snapPosition` the way a fling gets there, where
  `setSelection` jumps. It runs at RecyclerView's programmatic speed, 25 ms
  per inch, four times a snap's: a cell already laid out is landed on with one
  decelerating scroll of exactly its snap distance; a cell that is not is
  sought at a constant speed by the distance extrapolated from the edge cell's
  size plus a viewport of runway, handed to the landing in the frame it is
  laid out, and sought again from wherever it is whenever less than a viewport
  of runway is left, so the motion stays even when the cells between were
  larger than the estimate assumed. The landing is not capped at half a
  second, so a long scroll decelerates from the seek's speed rather than
  snapping the rest of the way. It obeys every bound a fling obeys:
  `android:padding*`, `parchment_scrollWithinContent`, under which a cell the
  bound holds short of its snap point decelerates onto the bound and rests
  there, and `parchment_isCircularScroll`, under which it takes the shorter
  way round. A `parchment_isViewPager` view is crossed page by page rather
  than held to one, which needed the page clamp to learn that an animation is
  not a gesture. It reports `settling` then `idle` to the scroll listener, and
  under `parchment_selectOnSnap` selects the cell at the snap position when it
  comes to rest, once. The position is clamped to the adapter; before the first
  layout, on an empty adapter, or when the cell is already at its snap point
  nothing happens; it is ignored while a finger is down, and a touch cancels it
  like a fling. Under `onScreen` it scrolls the minimum that shows the cell
  whole. A position asked for before the first layout is not remembered; a
  pending target is a follow-up (#54, asked for in #19).

### Changed

- A jump ends a running animation. `setSelection` and a data set change now
  stop whatever was moving the content, a fling included, in the layout pass
  the jump asks for, snapping whatever residual the jump left, so the view
  rests with the incoming cell at its snap point and reports one `idle`; the
  fling used to carry on from the jumped offset. At rest nothing changes: no
  frame runs and nothing is reported.
- **Breaking:** `LayoutManager` gains an abstract `getCellBreadth`, a cell's
  extent across the scroll axis, and `measureBreadth`, which
  `AbstractAdapterView.onMeasure` asks for the view's size across it;
  `ScrollDirectionManager` gains the cross-axis spec, padding and width/height
  mappings that serve them. All are implementation details the views build and
  call for themselves, so nothing outside the library should be subclassing or
  calling them.

### Fixed

- `parchment_selectOnSnap` reported the selection a stop made only on the next
  layout pass, so a fling that ended exactly on a snap point, with no residual
  snap to run a further frame, selected the cell but did not tell the
  `OnItemSelectedListener` until something else laid the view out. A frame
  that ends at rest now reports the selection its stop made, which is what
  every `smoothScrollToPosition` landing needs
  (`aFlingThatEndsOnASnapPoint_withSelectOnSnap_reportsTheSelectionWithoutALayoutPass`).
  Two consequences to know about: under `parchment_selectOnSnap` a data set
  change at rest that keeps or grows the count now reports its unchanged
  selection one layout pass earlier, the same cell in the same place, once;
  and a jump that lands mid-animation reports its selection where the cell is
  at the jump, after which the residual snap moves it the few pixels to its
  snap point, as it already did on main with the fling still running. Under
  `parchment_isCircularScroll` with `parchment_selectOnSnap`, a tap on a cell
  reports that cell and then the cell nearest the start edge, because the
  stop's snap selects the nearest cell to the `onScreen` position circular
  scrolling forces; main did the same silently, and this is now reported
  rather than fixed.
- A fling, snap or smooth scroll that ran to rest within its first frame, as a
  short snap does and as any animation does when the main thread stalls for a
  frame, reported its displacement but no scroll state: the dispatcher reports
  a change at the end of a frame and the frame ended where it began, at
  `idle`. It now reports the state the frame ran in before the state it ended
  in, when the frame moved the content, so such a frame reports `settling`
  then `idle` after its `onScrolled` and a frame that moved nothing still
  reports nothing
  (`aSmoothScrollThatEndsInItsFirstFrame_stillReportsSettlingThenIdle`,
  `aFlingThatEndsInItsFirstFrame_stillReportsSettlingThenIdle`).
- `android:layout_height="wrap_content"` on a horizontal view and
  `android:layout_width="wrap_content"` on a vertical one used to take every
  pixel the parent had left, pushing the next sibling of a `LinearLayout` off
  the screen: `onMeasure` set the measured size to the spec size whatever the
  spec's mode, so `AT_MOST` was treated as `EXACTLY`. Across the scroll axis a
  `ListView` now measures to its largest cell and a `GridView` to its largest
  row or column, the spacing between the views of the group included, plus
  `android:padding*`, capped at the size offered under `AT_MOST` and uncapped
  under `UNSPECIFIED`. `EXACTLY` is untouched, so `match_parent` and a fixed
  size lay out exactly as before. Along the scroll axis `wrap_content` still
  fills the parent, since wrapping there would mean measuring every item in the
  adapter, and `GridPatternView`, whose cells are sized from the view, still
  fills it on both axes. The size comes from the cells present at measure time:
  the cells laid out, or before the first layout the cells that fill the
  viewport from the start position, obtained through the recycler and handed
  back to it the way the platform `ListView` measures under `AT_MOST`. That
  first estimate cannot see a cell the layout back-fills before the start
  position, one the over-scroll correction pulls in, or one a scroll reveals
  later, so a layout that draws a cell larger than the size it was measured to
  asks the view for one more layout, and the next measure, which reads the
  drawn cells, grows the view to it. Cells of varying size across the scroll
  axis are therefore better served by a fixed size, because the view resizes
  as they come into view (#59, the remaining half of #10).
- A horizontal `ListView` gave its children the mode of its own *width* spec as
  their height mode, and a `GridView` did the same for the views it obtains for
  a jump. They now take the mode of the height spec. Under `wrap_content` that
  is what lets a `match_parent` child measure to its content rather than to
  the whole height the parent offered; under a bounded width and an exact
  height, a horizontal list inside a `HorizontalScrollView` or a
  `wrap_content`-wide parent, a `match_parent` child is now given the exact
  height instead of a bound it measured itself to zero against. Under `EXACTLY`
  on both axes nothing changes.

## [2.1.0] - 2026-09-16

### Added

- `parchment_scrollWithinContent`, on all three views, keeps the content inside
  the view: the first cell's start never moves inside the view's start edge and
  the last cell's end never moves inside its end edge, the bound that `onScreen`
  has always applied. With `start` the last cell now stops with its end at the
  view's end instead of being dragged to the start edge with empty space after
  it, `end` is the mirror, and `center` holds both ends; content shorter than
  the view does not scroll and sits at the snap position, at the start, at the
  end or centred. The content rests either on a cell at the snap position or at
  one of the two ends, whichever is nearer, so a drag, fling, page, tap or
  `setSelection` that runs into an end stops there and asks for nothing further,
  whether or not the cells divide the view evenly; a cell larger than the view is the exception,
  and rests at its snap point as it does under `onScreen`. At an end,
  `parchment_selectOnSnap` selects the cell that would have snapped there: the
  nearest of the cells the bound holds short of their snap point. A page is
  measured from where the anchor cell would snap without the bound, so paging
  back from an end returns to the page the gesture came from. Content that fits
  the view is put in place by the same correction on the first layout, so with
  `end` or `center` that first layout already selects, as `onScreen` has always
  done for short content. `android:padding*` bounds the content the way it
  bounds a snap. The attribute is off by default and is opt-in because the old
  behaviour is deliberate: letting every cell reach the snap point, the last and
  first included, is what lets `parchment_selectOnSnap` select every cell, and a
  layout that relies on that must not change under it. It does nothing under
  `onScreen`, which already keeps the content inside the view, or under
  `parchment_isCircularScroll`, which has no ends (#21).

### Changed

- **Breaking:** the `LayoutManagerAttributes`, `GridLayoutManagerAttributes` and
  `GridPatternLayoutManagerAttributes` constructors take the new flag, after the
  snap position; `SnapPositionInterface.getSnapToPixelDistance` takes the drawn
  cells and the interface gains `getCellSettleDistance` and
  `getUnboundedSnapToPixelDistance`. All are implementation details the views
  build and call for themselves, so nothing outside the library should be
  constructing or implementing them.

### Fixed

- A drag that pushes the content past its end used to hold the last cell at the
  snap position and then move the content one cell back under the finger,
  reporting a settling state and firing a second selection for
  `parchment_selectOnSnap`. The clamp stopped the animation from inside the
  frame, before the correction had been laid out, so the snap that a stop hands
  off to measured the cells where they had been rather than where they were. The
  stop and the selection now run once the frame is laid out: the content stays
  held on the last cell, reports no settling state, and selects it once. The
  cell selected at an end is the cell nearest the snap position among those laid
  out, which without `parchment_scrollWithinContent` is the held cell as before,
  and under `onScreen`, whose every visible cell is at its snap position, is
  still the held cell.

## [2.0.0] - 2026-09-15

The first work on Parchment since 2014. Apart from the new cell divider,
behaviour of the views is unchanged; everything around them is new.
Published to Maven Central as `mobi.parchment:parchment:2.0.0`, the same
coordinates as 1.x.

### Upgrading from 1.6.x

- Depend on `mobi.parchment:parchment:2.0.0`; the artifact is an AAR now,
  not an `apklib`. Minimum SDK is 21.
- Every Parchment XML attribute gained a `parchment_` prefix:
  `orientation` is `parchment_orientation`, `cellSpacing` is
  `parchment_cellSpacing`, and so on for all of them. Declare the namespace
  as `xmlns:parchment="http://schemas.android.com/apk/res-auto"`. The
  old names are not kept as aliases, so a layout that still uses one fails
  to build rather than silently ignoring it. The README lists every
  attribute.
- Class names, packages and the public Java API are unchanged. Only two
  `protected` hooks changed shape, `createAdapterViewInitializer` and the
  constructors of `AdapterAnimator` and `ChildTouchGestureListener`; a
  subclass that overrides or calls them has to pass the new parameters on.

### Highlights

- `setOnScrollListener` on every view, shaped like
  `RecyclerView.OnScrollListener`, with the state and the displacement.
- `parchment_divider` and `parchment_dividerSize` draw a divider between
  cells, in every view.
- `parchment_viewPagerInterval` pages a fixed number of cells instead of a
  viewport.
- A snapping view comes to rest after a gesture instead of animating
  forever, and animation frames no longer re-lay-out the whole ancestor tree.
- The sample app is a playground that reaches every attribute and prints
  the XML that reproduces what is on screen.

Everything below is the full record.

### Changed

- **Breaking:** `AbstractAdapterView.createAdapterViewInitializer` takes two
  more parameters, the divider drawable and its size. It is `protected` and
  an implementation detail, but a subclass that overrides it — the pattern
  the in-tree test views use to reach the gesture listener — has to take the
  two new parameters and pass them on.

- The `GridPatternView` sample screen and the wrapping-height `GridView`
  sample screen draw a divider, so the feature is visible in the app. A
  colour has no intrinsic size, so both declare an explicit
  `parchment_dividerSize`.
- The sample's four fixed screens are replaced by a playground that reaches
  every attribute and every combination of them. The first page lists the
  high-level items: the three views, and the behaviours that cut across them
  (paging, snapping, circular scrolling, dividers, selection, the scroll
  listener). Each opens the playground pre-filled with a preset that shows
  that item off — the four old screens are four of the presets — where every
  `parchment_*` attribute is a control, plus the `GridPatternView` pattern.
  Every control carries a hint saying what its attribute does, and one whose
  attribute would have no effect under the other settings disables itself
  and says what it needs; the printed XML leaves such an attribute out too.
  Show inflates the configured view with a status line of what
  `setOnScrollListener`, `OnItemSelectedListener` and `OnItemClickListener`
  report, and an info button shows the layout that reproduces it, which Copy
  puts on the clipboard. Parchment reads its attributes only when a view is
  inflated and has no setters for them, so the playground layouts reference
  `?attr/playground_*` theme attributes and `PlaygroundTheme` applies one
  overlay style per chosen option to the theme it inflates under. The README
  had the `GridPatternItemDefinition` parameters as
  `(left, top, width, height)`; the constructor takes
  `(top, left, height, width)`, and its example, which tiles either way, is
  unchanged.
- **Breaking:** the `AdapterAnimator` and `ChildTouchGestureListener`
  constructors take a `ScrollListenerDispatcher`. Both classes are
  implementation details that the views build for themselves — the in-tree
  test views reach the gesture listener by overriding
  `createAdapterViewInitializer`, not by constructing one — so nothing outside
  the library should be calling these constructors. The animator needs the
  dispatcher because it owns the state machine: a state change that reaches no
  frame, as when a drag is released exactly on the snap position and no
  animation follows, would otherwise never be reported, and asking the
  dispatcher there is what keeps a view with no listener from scheduling a
  frame it does not need.

- `GridView` rows report their bounds without allocating. `Group.getTop`,
  `getBottom`, `getLeft` and `getRight` walked their views with an iterator
  and a boxed `Integer` accumulator; they now index the list and accumulate
  an `int`, because the divider pass reads a cell's bounds on every frame
  while the view moves. An empty group reported those bounds by throwing a
  `NullPointerException` and now reports 0, matching `getMeasuredWidth` and
  `getMeasuredHeight`, which already did.

- **Breaking:** every custom XML attribute now carries a `parchment_`
  prefix: `orientation` is `parchment_orientation`, `cellSpacing` is
  `parchment_cellSpacing`, and so on for all eleven. Custom attribute names
  share one flat namespace across everything the resource merger sees, so
  Parchment's unqualified names collided with any other library declaring
  the same name and the consumer could not build at all; aapt2 stops the
  merge with `duplicate value for resource 'attr/orientation' with config
  ''`. Two declarations survive that merge only when they match exactly, so
  `cellSpacing` as a dimension here and an integer there was already fatal,
  and an attribute carrying `enum` or `flag` children — `orientation`,
  `snapPosition`, `gravity` — collided even when both declarations were
  byte-for-byte identical. Format, meaning, and the enum and flag values
  are unchanged, and the old names are not kept as deprecated aliases:
  2.0 is the breaking window and reading both would double the parsing
  code. The README tables list them all. Substituting your own
  res-auto prefix for `parchment` below — never `android`, whose own
  `orientation` and `gravity` are a different namespace and must not be
  touched — this is the whole migration:

      sed -i -E 's/\bparchment:(orientation|cellSpacing|isCircularScroll|snapToPosition|selectOnSnap|isViewPager|snapPosition|selectWhileScrolling|numberOfViewsPerCell|gravity|ratio)=/parchment:parchment_\1=/g' $(git ls-files '*.xml')

  The `declare-styleable` names (`ListView`, `GridView`, `GridPatternView`)
  are deliberately unchanged: the resource merger unions same-named
  styleables instead of failing them, and each app relinks the library's R
  indices, so a consumer declaring its own `ListView` styleable still
  builds.

- Sample: each photo is requested from the Unsplash resizer at the size it
  will be shown at, instead of a fixed 800px wide image for every cell. The
  size is a pair of dimension resources per sample screen, so the existing
  `-port` and `sw###dp` qualifiers pick it the same way they already pick the
  cell sizes themselves; the three that a layout dimension already states
  alias it rather than repeating the number. Requests are in device pixels,
  so density is applied once by `getDimensionPixelSize`.
- Sample: Picasso 2.8 (was 2.71828). Same okhttp, but it depends on
  `androidx.exifinterface` instead of `com.android.support:exifinterface` and
  `support-annotations`, which were the last `com.android.support` artifacts
  in the build.

- Sample: Picasso is built with a memory cache of a third of the heap instead
  of the seventh it sizes itself at. A photo requested at the size of the view
  is several times larger than the fixed 800px one it replaces, and on a
  256MB-heap device only three GridPatternView cells fit in the default cache,
  so scrolling back evicted almost everything: 4 hits against 104 misses over
  a pass through the pattern view and back. A third of the heap, with the
  pattern view's request trimmed, makes that 24 hits against 72.

- With `parchment_snapToPosition` on, a fling ends on the nearest snap position
  instead of decelerating to a stop and then starting a separate snap. The
  layout manager computes the adjustment when the fling starts, extrapolating
  with the edge cell's size when the end lies beyond the visible cells, and
  the fling's end point is moved there while its physics stay the same.
- Snap, page, tap-to-snap, and programmatic scrolls use a decelerate curve
  with a duration proportional to the distance (100 ms per inch, stretched
  for the deceleration, capped at 500 ms), the same numbers RecyclerView's
  snap helper uses. The old fixed 500 ms viscous-fluid curve covered 97% of
  the distance in its first half and crawled the last few pixels one at a
  time over the second half, which read as stutter at the end of a scroll.
  Fling physics are unchanged.
- Animation frames (fling, snap, page, drag) run the layout step directly
  from a `postOnAnimation` callback and invalidate, instead of posting a
  `requestLayout()` that re-measured and re-laid out the whole ancestor
  tree every frame. A full layout pass still happens whenever the framework
  asks for one, and a frame that fires while one is pending yields to it.
- **Breaking:** minimum SDK is 21 (was 8) and the library is compiled with
  Java 17 against SDK 37.
- **Breaking:** the library is an AAR built by Gradle. The Maven `apklib`
  packaging, the `pom.xml` files, and the Eclipse project files are gone.
- Custom attributes are declared through the `res-auto` namespace
  (`xmlns:parchment="http://schemas.android.com/apk/res-auto"`).
- Build: Gradle 9.7.1 with a checksummed wrapper, AGP 9.4.0, a version
  catalog, configuration cache, and a JDK 21 daemon toolchain provisioned
  by Gradle.
- Tests: Robolectric 4.16.1, AssertJ 3.27, androidx.test 1.7; the old
  `integration` Maven module lives in `library/src/test` now.
- Sample: targets SDK 37, Material theme, RTL-aware padding, Picasso 2.71828.
- `parchment_isViewPager="true"` still advances a whole viewport of cells per
  gesture by default, and it is now measured rather than summed. A page runs
  from the cell nearest the snap position to the first cell that does not fit
  the viewport whole, in each direction separately, so cells of different sizes
  page by their own sizes, the landing point is a cell boundary even when the
  gesture starts part-way through a cell, and a padded view counts only what
  fits inside its padding. The room a page has is measured from where the
  anchor cell settles, so `center` and `end` snapping page fewer cells than the
  viewport would hold and no cell is skipped between pages. A cell larger than
  the viewport is the first cell that does not fit, so it is still one page on
  its own (fixed in 1.6.6) without a case of its own. Paging back is the mirror
  of paging forward instead of reusing the forward distance, exactly for cells
  still drawn and extrapolated from the first drawn cell's size for those
  behind them.
- Sample: the demo photo set moved from imgur to the Unsplash CDN, and each
  of the 21 photos now carries its own caption. Eighteen of them read
  "National photo contest", which made paging and snapping hard to follow
  because the caption did not change as the cell did.
- `AbstractAdapterView` invalidates the whole view after adding or removing
  a child instead of the deprecated `invalidate(Rect)`.
- The two ViewPager paging modes are a strategy per mode in `pageinterval/`,
  the way snapping has been one per mode in `snapposition/`:
  `CellCountPageInterval` and `ViewportPageInterval` behind
  `PageIntervalInterface`, picked once from `parchment_viewPagerInterval` by
  `PageIntervalSelector` and held on `LayoutManager`. They had been methods
  on `LayoutManager` with no access modifier so that unit tests in the same
  package could reach them. Every remaining declaration in the library was
  given an explicit `public`, `protected` or `private` at the same time, and
  the unused `Animation.setId` was deleted rather than widened; none of them
  was reachable from outside its package before, so no consumer loses a call.
  Paging behaviour is unchanged.

### Added

- Releases are published to Maven Central by pushing a version tag. The
  `release.yml` workflow checks the tag against `VERSION_NAME`, runs the
  fast CI gates, signs and uploads the AAR with its sources and Javadoc
  through the Central Portal, and creates a GitHub Release whose notes are
  this file's section for that version, with the AAR attached.
- `setOnScrollListener` reports scrolling on all three views, which had no way
  to observe it at all (#23, #19). `OnScrollListener` takes the shape of
  `RecyclerView.OnScrollListener` rather than `AbsListView.OnScrollListener`:
  `onScrollStateChanged` with a `ScrollState` of `idle`, `dragging` or
  `settling`, and `onScrolled` with this frame's movement, not the first visible
  item and a visible count. The platform `AdapterView` declares no
  `setOnScrollListener` of its own, so nothing is overridden or shadowed.
  `settling` covers everything the content does on its own — a fling, a snap, a
  tap-to-snap and a programmatic move are one perceived motion, and Parchment
  hands a fling off to a snap without stopping in between, so splitting them
  would report a state the user never sees. A state is reported only when it
  changes, so a drag, release, snap and rest gives `dragging`, `settling`,
  `idle` once each, and a gesture inside the touch slop reports nothing.
  Displacement is a single signed value along the scroll axis rather than a
  `(dx, dy)` pair with one half always zero, because Parchment scrolls one axis
  at a time; it is the displacement applied to the content, so its sign is the
  opposite of `RecyclerView.onScrolled`'s, and the parameter is named
  `displacement` rather than `dx` to say so. It is what the cells actually
  moved, so a fling clamped at an end reports only the part that landed, a frame
  that moves nothing reports nothing, and a jump — `setSelection`, a data set
  change — reports no displacement because it is not a scroll. Both callbacks
  run after the frame's layout, and `onScrolled` runs before the state change,
  so `idle` means every movement has already been reported. What is reported is
  a change and not a snapshot: a listener set while the content is already
  moving is told the current state on the next frame when it differs from the
  last state reported on that view, which is what keeps setting the same
  listener twice mid-gesture from repeating `dragging`. Setting a listener adds
  no animation frames to a gesture, and the callback path allocates nothing: the
  dispatcher reuses its two fields and the states are enum constants.

- `parchment_divider` and `parchment_dividerSize` draw a divider in all
  three views, the thing the platform `ListView` has and Parchment did not
  (#25). A divider falls on every edge internal to the content and on none
  at the content's outer boundary. Each drawn item is asked about its
  trailing edge along each axis: where another item lies across the gap a
  divider is painted there, spanning exactly the run the two items share
  along the other axis, and an item with no neighbour on a side is at the
  boundary and gets nothing. In a `ListView` that is one divider between
  each pair of items and one fewer than there are cells on screen. In
  `GridView` and `GridPatternView`, where a cell is a whole group, it is
  also a divider between the items stacked inside one group, so a
  `GridPatternView` pattern of mixed spans and T-junctions is divided
  without rows or columns having to exist. Every shared edge is painted
  once. The divider is decoration and takes no space of its own: it is
  centred in the `parchment_cellSpacing` gap, so the spacing is what you
  size to make room for it, and a divider thicker than the spacing overflows
  evenly onto both items and is painted over them — which is also what makes
  one visible when the spacing is zero. Two items that overlap, as a negative
  `parchment_cellSpacing` lays them, have no gap and get no divider. Where a
  gap between rows crosses a gap between columns nothing abuts either gap, so
  the crossing is left unpainted. A divider begins and ends where the items it
  separates do, so
  it stays inside `android:padding*` with them; `android:clipToPadding` is
  applied to the cells inside `ViewGroup.dispatchDraw` and restored before
  it returns, so it never reaches the divider under either setting. Without
  `parchment_dividerSize` the drawable's intrinsic size along the scroll
  axis is used, and a colour has none, so a colour divider with no size
  paints nothing, as with the platform widget. The divider is drawn as it is
  given: drawable state and animation are not driven, as with the platform
  widget.
- An instrumented harness, `ParchmentViewHarness`, that inflates a view
  from a layout with a real `LayoutInflater`, attaches it to an Activity at
  an exact pixel size, drives real measure and layout passes, dispatches
  real gestures, and hands a test an immutable snapshot of where the
  children landed or of the pixels it painted. All fourteen `parchment_`
  attributes are covered by on-device tests built on it, asserting geometry
  and painted pixels rather than getters, as is paging in both modes: a real fling and a real slow drag each page by the
  cells that fit the viewport, or by `parchment_viewPagerInterval` cells, with
  several cells on screen, with cells that do not divide the viewport, with
  cells of unequal size, with a cell taller than the viewport, from a resting
  position part-way through a cell, inside `android:padding`, in both
  orientations, at both ends of the adapter, wrapping with
  `parchment_isCircularScroll`, and on `GridView` and `GridPatternView` where
  a cell is a whole group.
- Spotless (google-java-format, AOSP style) with SPDX license headers on
  every Java file; `javac -Xlint:all -Werror`; Android Lint with warnings
  as errors and no baseline.
- GitHub Actions: build + style + Robolectric tests + emulator-run
  instrumented tests (`android-ci.yml`), security gates (`security.yml`:
  action-pin lint, allowlist expiry, OSV-Scanner, dependency review,
  gitleaks), and CodeQL (`codeql.yml`). Dependabot for Gradle and Actions.
- `parchment_viewPagerInterval`, on all three views, for how far one ViewPager
  gesture pages. It carries an integer plus a named constant the way
  `layout_width` carries a dimension plus `match_parent`: `viewport`, or the
  literal `0`, or leaving the attribute out, keeps the viewport paging
  Parchment has always done, while `N` advances exactly N cells from the cell
  nearest the snap position, which is the carousel issue #26 asked for. Zero
  is both the default and the value an absent attribute already yields, so
  unset and `viewport` are one state and upgrading changes nothing until the
  attribute is set. A negative interval is not a number of cells — it would
  page backwards when the finger went forwards — so it is read as `viewport`
  too. The attribute was named in `LayoutManagerAttributes` since 2014 and
  carried as far as the layout manager, but nothing ever declared it in XML
  or assigned it, so it always arrived as 0.
- An instrumented smoke test that inflates a `ListView` from XML on a real
  framework.
- `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`,
  `docs/architecture.md`, issue and PR templates, a pre-commit hook, and
  `scripts/ci_local.sh` mirroring CI.

### Fixed

- A view with `snapToPosition` on comes to rest after a gesture instead of
  requesting animation frames forever. A snap asked the content to move to a
  start that the draw limits, which are what stop a scroll, refuse to reach:
  the clamp put the content back, the stop asked for the distance again, got
  the same non-zero answer, and started another snap. Each snap position now
  derives its snapped start, its two draw limits and its snap distance from
  one formula, so the start a snap asks for is exactly the start the clamp
  allows, in both directions. Two ways of reaching the old mismatch:
  - The snap distance was measured against the cell's representative view
    while the draw limits were measured against the cell. Those agree only
    while the representative is exactly as big as its cell, which holds for
    `ListView`, whose cell is the view, and for `GridView`, whose
    representative is the row's tallest view and so is what sets the row's
    size, but not for a `GridPatternView` pattern of more than one row, whose
    representative is one grid row of it. This reached `center` and `end`.
  - `center` built its forward draw limit as `(size + cellSize) / 2` and its
    target as `(size - cellSize) / 2`. Integer division truncates toward
    zero, so the two rounded opposite ways once a cell was larger than the
    viewport, and a cell larger by an odd number of pixels left a permanent
    one-pixel error. This reached all three views.
- A `GridPatternView` no longer adds the view's start padding a second time
  when placing each view inside its cell. The cell start already carries the
  padding, so with `android:paddingTop` set (`paddingLeft` when scrolling
  horizontally) the pattern was drawn that far past where the engine held the
  cell, and a centred cell came to rest off centre by the padding.
- A gesture whose first frame is held by the start or the end of the list no
  longer counts the movement it was denied. The layout pass folded the
  clamp's correction back into the distance a gesture has travelled only
  while an animation continued, never on the frame that began it, so a first
  frame carrying a drag the bounds refused left that drag in the running
  total. In ViewPager mode the page that followed was then short by it in one
  direction and long by it in the other: a backward swipe at the first cell
  crept forward by the first frame's drag instead of holding still. Whether a
  gesture's first frame carries a drag at all depends on whether a touch move
  and an animation frame land in the same pass, which made it intermittent
  and invisible to a unit test that drives layout by hand.
- A fling, page, or programmatic scroll that ends hands off to its snap in
  the same frame, after that frame's layout. The snap used to start one frame
  later and was started twice, which left a frame with no motion at the
  handoff. A layout pass while the view is at rest away from a snap position
  still starts the snap, as before.
- Animations no longer call `requestLayout()` from inside the layout pass.
  `AdapterAnimator` asks an `AnimationFrameScheduler` (implemented by the
  view) for the next frame, and the view posts a single coalesced request,
  so starting a snap or fling while laying out no longer triggers the
  framework's "requestLayout() improperly called during layout" second pass.
- `AbstractAdapterView.onMeasure` reports the size from the measure spec
  instead of the raw spec (which leaked the spec mode into
  `getMeasuredState()`), and `onLayout` no longer runs `MeasureSpec.getSize`
  on its layout coordinates, which laid out nothing when the view sat at a
  negative offset inside its parent.
- Snapping (after a drag or fling, on tap, on `setSelection`, and after a
  data set change) now measures against the size inside the view's padding,
  the same size the layout pass uses. With padding set, `center` and `end`
  snaps used to target a point shifted by the padding, so the snap target
  could disagree with where the content is allowed to stop.
- Drag distance is accumulated between layout passes and consumed by the pass
  that applies it. Two move events before one layout used to lose the first
  delta, and an extra layout pass during a drag (an image loading into a
  child, for instance) applied the last delta a second time.
- The post-layout over-scroll check now reuses the draw-limit clamp in both
  directions. `center` and `end` snap positions no longer stop a fling (and
  start a snap) while the first or last cell is merely visible, a frame that
  overshoots either end of the content is pulled back in the same frame
  instead of one frame later, circular scrolling is never "corrected", and
  the first visible cell index is no longer overwritten by the check (which
  broke the scrollbar offset and refilling when scrolling back).
- Restoring saved state into a freshly created view (rotation) kept the
  first visible cell but lost the scroll offset inside it: the first layout
  pass snapped back to the cell start. The restored offset now survives.

### Removed

- Travis CI configuration, the `integration` module, lint baselines, and a
  stray editor backup file.

### Moved

- The repository now lives at `TinkerNorth/parchment`; the old
  `EmirWeb/parchment` URL redirects.

---

## [1.6.6] - 2014-04-21

### Changed

- Revamped sample application.

### Fixed

- `snapToPosition` combined with `snapPosition="start"`.
- ViewPager mode paging continuously when a view is larger than the screen.

## [1.6.5] - 2014-04-15

### Changed

- Cell spacing no longer applies to the outer edges of the view. Use
  `android:padding*` to control how close cells sit to the sides, and
  `android:clipToPadding="false"` to let cells draw over the padding.

## [1.5.7] - 2014-03-28

First tagged release. Horizontal and vertical `ListView`, `GridView`, and
`GridPatternView`, with snap positioning, circular scrolling, and ViewPager
mode. Published to Maven Central as `mobi.parchment:parchment`.
