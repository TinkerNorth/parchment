# Build for Android TV and Google TV

Design 10-foot **Android TV** and **Google TV** browse shelves, GPU-composited 3D spatial galleries, D-pad card decks, Material 3 carousels, and gamepad controls in both **Android Views** and **Jetpack Compose Native** — with zero `androidx.leanback` runtime dependency. Compare nested shelf restoration interactively in the [Nested shelves lab](/next/demos/#lab-nested-shelves), test all six 3D presets in the [Spatial 3D & Card Deck lab](/next/demos/#lab-spatial-3d), or inspect the [Coastal shelves sample](/next/samples/coastal-shelves/) and [Spatial 3D gallery sample](/next/samples/spatial-3d-gallery/).

For the Views examples, [stage the core library](/next/guides/start/#test-a-feature-from-your-own-app). For Native Compose, [stage the Kotlin libraries and BOM](/next/guides/start/#try-the-preview-in-another-app).

![1920x1080 Google TV screenshot of the Parchment Views sample showing the 10-foot Browse Home with hero preview, glowing gold focus halo, horizontal rails, controller hint bar, and Sound toggle.](/screens/tv-browse-views.png)

## 1. Leanback and Google TV manifest

Whether you ship one universal mobile-plus-TV APK or a dedicated TV app, declare `android.software.leanback`, `android.hardware.touchscreen`, and `android.hardware.gamepad` with `android:required="false"`, supply a `320×180 px` xhdpi `android:banner` on `<application>`, and register `android.intent.category.LEANBACK_LAUNCHER` on your launcher activity:

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-feature android:name="android.software.leanback" android:required="false" />
    <uses-feature android:name="android.hardware.touchscreen" android:required="false" />
    <uses-feature android:name="android.hardware.gamepad" android:required="false" />

    <application android:banner="@drawable/tv_banner">
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
```

For API 21–23 launchers, provide a raster banner at `res/drawable-xhdpi/tv_banner.png`. If you also use a vector banner, put it in `drawable-anydpi-v24` so older launchers load the PNG.

Keep interactive rails and chrome inside the standard **5% TV overscan safe zone** (`48dp` horizontal and `27dp` vertical padding) and keep `android:clipChildren="false"` and `android:clipToPadding="false"` so focused card halos (`1.08×` scale and elevation glow) never clip against shelf edges. Avoid `blocksDescendants` on TV hosts — Parchment’s embedded `ParchmentTvBlocksDescendants` Lint check flags `android:descendantFocusability="blocksDescendants"` and `setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)` automatically whenever `android.software.leanback` is present in the merged manifest.

## 2. 10-foot browse shelves

### Android Views (XML & Java)

Declare a horizontal [ListView](/next/api/ListView/) with `48dp`/`27dp` overscan padding and unclipped children. Save this as `res/layout/tv_browse_rail.xml`:

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/tv_rail"
    android:layout_width="match_parent"
    android:layout_height="240dp"
    android:clipChildren="false"
    android:clipToPadding="false"
    android:paddingStart="48dp"
    android:paddingTop="27dp"
    android:paddingEnd="48dp"
    android:paddingBottom="27dp"
    p:parchment_orientation="horizontal"
    p:parchment_cellSpacing="16dp"
    p:parchment_snapToPosition="true"
    p:parchment_snapPosition="start" />
```

Set `android:focusable="true"` on the root of each card layout so a D-pad can reach it. When XML omits `android:descendantFocusability`, [AbstractAdapterView](/next/api/AbstractAdapterView/) defaults to `ViewGroup.FOCUS_AFTER_DESCENDANTS` so D-pad entry reaches inner focusable cards immediately. Align focused cards along a Leanback-style keyline with `setFocusAlignment(SnapAlignment.keyline(0.16, 0))`, persist per-rail scroll offset and focused cards with [ShelfStateStore](/next/api/ShelfStateStore/) (`bind(railId, rail, railAdapter, true)` retains compatible detached scrap across rails sharing a [SharedRowPool](/next/api/SharedRowPool/)), and wire 10-foot 3D motion, deck controls, carousel focus-pause, and focus-driven playback in Java:

```java
rail.setFocusAlignment(SnapAlignment.keyline(0.16, 0));
shelves.bind(railId, rail, railAdapter, true);

spatialGallery.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
spatialGallery.setGpuWorkloadHintsEnabled(true);

deck.setKeyboardControlEnabled(true);
autoPlay.setPauseOnFocus(true);

final PlaybackFocusConfig tvPlayback =
        new PlaybackFocusConfig.Builder().preferFocusedItem(true).build();
final ActivePlaybackFocusController playback =
        rail.observePlaybackFocus(tvPlayback, playbackListener);
```

When you embed horizontal Parchment rails inside a vertical Parchment `ListView`, `FocusKeylineController` measures against untransformed layout bounds while subtracting active pinned-heading height so `DPAD_UP` never traps focused rows behind sticky section titles, scrolls adjacent off-screen focus targets incrementally with `90 ms` repeat throttling, and delegates nested-shelf focus restoration cleanly across adapter updates and section collapses. On AndroidX `RecyclerView`, [PatternLayoutManager](/next/api/PatternLayoutManager/) matches this behavior with smooth pivot scrolling, pinned-header clearance, bounded multi-viewport `onFocusSearchFailed`, and configuration-change focus restoration.

### Jetpack Compose Native (Kotlin)

Each `LazyParchmentShelf` already groups its cards and restores the last focused card when the viewer returns to that rail. Give each item a stable key and make the root of `PrintCard` clickable or focusable. Apply the supplied modifier before that focus target so playback follows the selected card. `LocalBringIntoViewSpec` controls the pivot here. A second alignment modifier would compete with the shelf as focus moves. On TVs without vibration, the detent configuration requests a sound instead.

```kotlin
val shelfState = rememberParchmentState()
val playbackFocus =
    rememberParchmentPlaybackFocusState(
        state = shelfState,
        config = ParchmentPlaybackFocusConfig(preferFocusedItem = true),
    )
val tvDetents = remember { ParchmentHapticDetentConfig(soundFallbackEnabled = true) }
val pivotSpec = remember { ParchmentPivotBringIntoViewSpec(pivotFraction = 0.16f) }

CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
    LazyParchmentShelf(
        state = shelfState,
        spacing = 16.dp,
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 27.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .parchmentHapticDetents(shelfState, tvDetents),
    ) {
        itemsIndexed(prints, key = { _, print -> print.id }) { index, print ->
            PrintCard(
                print = print,
                modifier = Modifier
                    .parchmentPlaybackFocusTarget(playbackFocus, index, print.id),
            )
        }
    }
}
```

## 3. 10-foot 3D spatial motion, card decks, and Material 3 carousels

All seven 3D presets in [CardTransformPresets](/next/api/CardTransformPresets/) (`coverFlow3D()`, `cylindricalWheel()`, `cardCube()`, `bookFlip()`, `accordionFold()`, `helixDepthWheel()`, and `cardDeckStack()`) center focused cards in non-touch TV mode using untransformed bounds and boost the focused child’s Z-order cleanly below pinned headings. On low-bandwidth Mali-G31 and 4K Android TV GPUs, `AbstractAdapterView` automatically switches to a `saveLayer`-free clipped `PorterDuff.Mode.SRC_OVER` overlay path for rounded-outline cards and `CarouselWindow`, skipping specular sheen under `ThermalGovernor.Tier.SEVERE`.

![1920x1080 Google TV screenshot of the Parchment Views Cover Flow 3D gallery centered on Plate 03 Spruce Reach Headland with golden focus halo and bottom controller hints.](/screens/tv-spatial-3d.png)

[CardDeckTouchController](/next/api/CardDeckTouchController/) enables keyboard and gamepad control by default (`setKeyboardControlEnabled(true)`): D-pad arrows along `allowedDirections` and `KEYCODE_BUTTON_X` trigger full spring-flight dismissals with navigation sound, `KEYCODE_BUTTON_B` and `KEYCODE_DEL` invoke `undoLastDismiss()` only while `canUndo()` is true (never swallowing `KEYCODE_BACK`), and focus transfers cleanly to the promoted top card across dismiss, undo, and `bringToFront()`.

![1920x1080 Google TV screenshot of the Parchment Views Card Deck on Plate 02 Fog Arch Vault with Undo counter, golden focus border, and gamepad shortcut bar.](/screens/tv-card-deck.png)

On [MaskedCarouselView](/next/api/MaskedCarouselView/), D-pad focus opens cropped preview cards to full focal width across all five presets (`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, `FULL_SCREEN`) and shortest-path circular seams, syncs horizontal RTL with `ScrollDirectionManager`, and pairs with [CarouselAutoPlayController](/next/api/CarouselAutoPlayController/) (`setPauseOnFocus(true)` by default plus spoken-service Android TV TalkBack detection via `FEEDBACK_SPOKEN`) so auto-play never advances slides out from under a TV viewer.

![1920x1080 Google TV screenshot of the Jetpack Compose Showcase with compact left navigation rail and CoverFlow 3D centered on Card 03 Spruce Reach.](/screens/tv-browse-compose.png)

In `:parchment-compose-native`, pass `clipShape` to `Modifier.parchmentSpatialMotion(...)` and `cardShape` to `LazyParchmentCardDeck(...)` to unlock the `saveLayer`-free clipped `BlendMode.SrcOver` GPU shading fast path (`SpatialMotionFrameCache` evaluates each card once per frame, boosts focused Z-order by `+50f`, and disables focus on back-face culled cards). For carousels, keep `ParchmentCarouselOptions(focusToFocus = true)` enabled and attach `Modifier.parchmentAutoPlayFocusPause(autoPlay)`.

Choose `ParchmentCarouselPreset.HERO` for a large focal card with previews of the cards that follow.

Give the column a preferred height of 720 dp and share the available space equally. On a 540 dp tall TV screen, each row gets 180 dp so the carousel stays visible below the deck.

```kotlin
val cardShape = RoundedCornerShape(14.dp)
val spatialState = rememberParchmentState()
val coverFlow = remember { ParchmentMotionPresets.coverFlow3D() }
val deckState = rememberParchmentCardDeckState()
val carouselState = rememberParchmentState()
val autoPlay =
    rememberParchmentAutoPlayController(
        state = carouselState,
        intervalMillis = 4_000L,
        loopMode = ParchmentAutoPlayLoopMode.WRAP,
    )

Column(modifier = Modifier.fillMaxWidth().height(720.dp)) {
    LazyParchmentShelf(
        state = spatialState,
        spacing = 16.dp,
        contentPadding = PaddingValues(horizontal = 48.dp),
        flingBehavior = rememberParchmentSnapFlingBehavior(spatialState),
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) {
        itemsIndexed(prints, key = { _, print -> print.id }) { index, print ->
            PrintCard(
                print = print,
                modifier = Modifier.parchmentSpatialMotion(
                    state = spatialState,
                    itemIndex = index,
                    policy = coverFlow,
                    clipShape = cardShape,
                ),
            )
        }
    }
    LazyParchmentCardDeck(
        state = deckState,
        cardShape = cardShape,
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) {
        items(count = prints.size, key = { prints[it].id }) { index ->
            DeckCard(card = prints[index], onPinClick = { onTogglePin(prints[index].id) })
        }
    }
    LazyParchmentCarousel(
        state = carouselState,
        preset = ParchmentCarouselPreset.HERO,
        preferredCardWidth = 420.dp,
        spacing = 12.dp,
        cornerRadius = 14.dp,
        options = ParchmentCarouselOptions(circular = true, focusToFocus = true),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .parchmentAutoPlayFocusPause(autoPlay),
    ) {
        items(prints, key = { it.id }) { print ->
            CarouselPrintCard(print = print, captionModifier = Modifier.maskClipFade())
        }
    }
}
```

![1920x1080 Google TV screenshot of the Jetpack Compose Showcase Material 3 Carousel Hero expanded on Fog Arch with compact left navigation rail and page dots.](/screens/tv-browse-compose-carousel.png)

## 4. Gamepads, controllers, playback focus, and navigation sound

- **Android Views.** When a child leaves a confirm key unhandled, the collection can dispatch the focused row’s click or long-click. This works with D-pad center, Enter, numpad Enter and gamepad A.
- **Native Compose.** Give each card a `clickable` or `combinedClickable` modifier for activation. To support gamepad reordering, attach `Modifier.parchmentItemGestures` with `dragEnabled = true` in the configuration and an `onMove` callback that updates the list. Press Y to pick up the focused card, move it with the D-pad, then press A, D-pad center or Enter to drop it.
- **Page and boundary keys.** Both renderers accept `KEYCODE_BUTTON_L1`, `KEYCODE_BUTTON_R1`, `KEYCODE_CHANNEL_UP` and `KEYCODE_CHANNEL_DOWN` alongside Page Up and Page Down. Home and End jump to the first and last items.
- **Joysticks and gamepads (`SOURCE_JOYSTICK` / `SOURCE_GAMEPAD`):** `GenericScrollInput` normalizes `AXIS_HAT_X`/`AXIS_HAT_Y` with `25 ms` bidirectional D-pad deduplication, drives left-stick `AXIS_X`/`AXIS_Y` through `MotionRange.getFlat()` Schmitt-trigger hysteresis (`0.55` engage / `0.32` release floor, `1.25f` dominant-axis ratio) with `360 ms`/`120 ms` repeat cadence cancelled on neutral return or window focus loss, and maps analog triggers (`AXIS_LTRIGGER`/`AXIS_RTRIGGER`/`AXIS_BRAKE`/`AXIS_GAS`) to page jumps. `KEYCODE_BUTTON_B` cancels active multi-select on the [collection](/next/api/AbstractAdapterView/) or undoes card-deck dismissals without swallowing `BUTTON_B` when inactive.
- **TV focus-driven playback:** [PlaybackFocusConfig](/next/api/PlaybackFocusConfig/) defaults `DEFAULT_PREFER_FOCUSED_ITEM` to `true` (`Builder.preferFocusedItem(true)`) so focused trailers and clips win [ActivePlaybackFocusController](/next/api/ActivePlaybackFocusController/) selection in non-touch mode while still respecting `dwellMillis`. Kotlin callers can collect updates through `activePlaybackFocus()` in [Parchment Coroutines](/next/guides/coroutines/), and View-hosted Compose screens can use `ParchmentHostController` in `:parchment-compose`. Set `controller.focusAlignment`, read `controller.focusedPosition`, and call `controller.focusPosition(...)` or `controller.observePlaybackFocus(...)`. Use `ParchmentItemCallbacks(onItemFocused = ...)` for item focus events.
- **Navigation sound effects and HDMI refresh rates:** Directional D-pad, page/boundary, and joystick moves emit platform `SoundEffectConstants` automatically (using API 31+ `getConstantForFocusDirection(direction, repeating)` and staying silent on boundary no-ops), while `ParchmentHapticDetentConfig(soundFallbackEnabled = true)` plays audible detents on vibrator-less TVs. `FrameRateController` watches `Display.Mode.getModeId()` across HDMI `24/50/60 Hz` Match Content Frame Rate switches without voting `FRAME_RATE_CATEGORY_HIGH` on fixed-rate TVs, and `:adpf`’s [AdpfWorkloadHintSink](/next/api/AdpfWorkloadHintSink/) isolates CPU and GPU Power HAL circuit breakers so TV HALs rejecting GPU hints downgrade cleanly to CPU-only hints.

## Explore further

- Watch the 1080p Google TV browse rail clip and copy the full Kotlin/Java/XML recipe on the [Coastal shelves sample](/next/samples/coastal-shelves/) page.
- Try nested shelf focus & scroll restoration in the [Nested shelves lab](/next/demos/#lab-nested-shelves) and 3D transforms in the [Spatial 3D & Card Deck lab](/next/demos/#lab-spatial-3d).
- Open the [Spatial 3D gallery sample](/next/samples/spatial-3d-gallery/) or run the automated TV emulator instrumentation suite documented in [Check the gallery on Android TV](/next/guides/compose/#check-the-gallery-on-android-tv).
- Read the complete technical reference in [Android TV, Google TV and 10-foot UI](/next/guides/android-tv-google-tv-and-10-foot-ui/) and [Parchment Native Compose](/next/guides/compose-native/#android-tv-google-tv-and-10-foot-ui).
