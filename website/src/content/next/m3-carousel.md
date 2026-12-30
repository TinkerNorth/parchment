# Build Material 3 masked carousels

Build Material 3 masked carousels across all five presets — **Hero**, **Multi-Browse**, **Centered Hero**, **Uncontained**, and **Full Screen** — with horizontal or vertical orientation, circular wraparound, inner mask parallax, tap-to-focus, four allocation-free page indicator styles, and lifecycle-safe auto-play in both **Android Views** and **Jetpack Compose Native**. Try every preset and indicator live in the [Material 3 Carousel lab](/next/demos/#lab-m3-carousel).

For the Views examples, [stage the core library](/next/guides/start/#test-a-feature-from-your-own-app). For Native Compose, [stage the Kotlin libraries and BOM](/next/guides/start/#try-the-preview-in-another-app).

![Android 15 screenshot of the Jetpack Compose Showcase Material 3 Carousel stage with centered hero card and expanding pill page indicator.](/screens/compose-showcase-carousel.png)

## Compare all five Material 3 presets

Use `MaskedCarouselView.Preset` with [MaskedCarouselView](/next/api/MaskedCarouselView/) and `ParchmentCarouselPreset` with `LazyParchmentCarousel`. The five preset names match across Views and Compose.

| Preset          | XML value (`parchment_carouselPreset`) | Layout arrangement                                                                              |
| --------------- | -------------------------------------- | ----------------------------------------------------------------------------------------------- |
| `HERO`          | `hero`                                 | One dominant focal card alongside cropped preview cards (default)                               |
| `MULTI_BROWSE`  | `multiBrowse`                          | Multiple large cards sized near `parchment_preferredCardWidth` (`180dp` default) with previews  |
| `CENTERED_HERO` | `centeredHero`                         | One centered focal hero card framed symmetrically by leading and trailing previews              |
| `UNCONTAINED`   | `uncontained`                          | Uniform preferred-extent cards flowing smoothly off the viewport edge without keyline shrinking |
| `FULL_SCREEN`   | `fullScreen`                           | Single 100% viewport main-axis card with optional inter-card spacing                            |

## Android Views setup

### 1. Declare `MaskedCarouselView` and `CarouselIndicatorView`

Save this layout as `res/layout/coastal_carousel.xml`. A positive corner radius (`parchment_cardCornerRadius`) rounds each card. The AGSL mask requires Android 13 (API 33) or later, hardware acceleration, no software layer on the carousel or any ancestor, and successful shader compilation.

By default, the carousel prefers outlines on TVs, on low-RAM devices and during moderate or severe thermal throttling. Call `setHardwareShaderMaskingEnabled(true)` to override that preference. Check `isHardwareShaderMaskingActive()` to see whether the shader can run. If masking is disabled or unsupported, rounded corners use outline clipping on hardware and path clipping on software canvases.

```xml
<LinearLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:orientation="vertical">

    <mobi.parchment.widget.adapterview.MaskedCarouselView
        android:id="@+id/carousel"
        android:layout_width="match_parent"
        android:layout_height="240dp"
        android:padding="16dp"
        p:parchment_carouselPreset="hero"
        p:parchment_preferredCardWidth="180dp"
        p:parchment_cardCornerRadius="16dp"
        p:parchment_cellSpacing="8dp" />

    <mobi.parchment.widget.adapterview.CarouselIndicatorView
        android:id="@+id/carousel_indicator"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="center_horizontal"
        android:layout_marginTop="12dp" />
</LinearLayout>
```

### 2. Configure modes, mask parallax, indicators, and auto-play

Configure orientation, circular wrapping, mask parallax (`0f` leading-pinned, `0.5f` centered crop, `1f` viewport-anchored reveal), tap-to-focus, focal snapping, [CarouselIndicatorView](/next/api/CarouselIndicatorView/), and [CarouselAutoPlayController](/next/api/CarouselAutoPlayController/) in Java:

```java
// Switch across all five Material 3 presets: HERO, MULTI_BROWSE,
// CENTERED_HERO, UNCONTAINED, and FULL_SCREEN.
carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
carousel.setVertical(false);
carousel.setCircularScroll(true);
carousel.setItemMaskParallaxFactor(0.5f);
carousel.setTapToFocusEnabled(true);
carousel.setFocalSnapEnabled(true);

// Pair the allocation-free page indicator (WORM, EXPANDING_PILL,
// SCROLLING_DOTS, or SEGMENTED_BAR).
indicator.setStyle(CarouselIndicatorView.Style.SEGMENTED_BAR);
indicator.setMaxVisibleDots(7);
indicator.attachTo(carousel);

// Attach lifecycle-, touch-, reduced-motion-, and TalkBack-aware auto-play.
final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
autoPlay.setIntervalMillis(4_000L);
autoPlay.setResumeDelayMillis(1_500L);
autoPlay.setLoopMode(CarouselAutoPlayController.LoopMode.WRAP);
autoPlay.setOnAutoPlayProgressListener(
        (position, progress) -> indicator.setSegmentProgress(progress));
autoPlay.attach(carousel);
```

Choose among the four allocation-free `CarouselIndicatorView.Style` modes:

- `WORM` (default): sliding capsule that stretches smoothly toward the next dot.
- `EXPANDING_PILL`: active dot expands into a pill while neighboring dots shrink back to circles.
- `SCROLLING_DOTS`: fixed `5..9`-dot sliding window (`setMaxVisibleDots`) that scales to 100,000+ items and circular loops in O(1) draw calls.
- `SEGMENTED_BAR`: equal-width story bars whose active segment fills from `setSegmentProgress(progress)`.

`CarouselAutoPlayController` supports `LoopMode.WRAP`, `PING_PONG`, and `STOP`. It pauses automatically when detached, hidden, touched (waiting `resumeDelayMillis` after settling), under system reduced motion, or while TalkBack touch exploration is active. Call `autoPlay.detach()` and `indicator.detach()` in `onDestroy()`.

## Jetpack Compose Native twin

In `:parchment-compose-native`, pair `LazyParchmentCarousel` with `ParchmentCarouselOptions`, draw-phase `ParchmentPageIndicator`, and `rememberParchmentAutoPlayController`. Apply `Modifier.maskClipFade()` on card captions so text fades cleanly in the graphics-layer phase as a card narrows into a preview slot:

```kotlin
val state = rememberParchmentState()
val autoPlay = rememberParchmentAutoPlayController(
    state = state,
    intervalMillis = 4_000L,
    loopMode = ParchmentAutoPlayLoopMode.WRAP,
    resumeDelayMillis = 1_500L,
)

Column(modifier = Modifier.fillMaxWidth()) {
    LazyParchmentCarousel(
        state = state,
        preset = ParchmentCarouselPreset.CENTERED_HERO,
        preferredCardWidth = 180.dp,
        spacing = 8.dp,
        cornerRadius = 16.dp,
        focalSnap = true,
        options = ParchmentCarouselOptions(
            orientation = Orientation.Horizontal,
            circular = true,
            itemMaskParallaxFactor = 0.5f,
            tapToFocus = true,
        ),
        modifier = Modifier.fillMaxWidth().height(240.dp),
    ) {
        items(prints, key = { it.id }) { print ->
            CarouselPrintCard(
                print = print,
                captionModifier = Modifier.maskClipFade(),
            )
        }
    }

    ParchmentPageIndicator(
        state = state,
        style = ParchmentIndicatorStyle.SEGMENTED_BAR,
        circular = true,
        autoPlayProgress = { autoPlay.progress },
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    )
}
```

Switch `options = ParchmentCarouselOptions(orientation = Orientation.Vertical, ...)` for vertical carousels, and choose any `ParchmentIndicatorStyle` (`WORM`, `EXPANDING_PILL`, `SCROLLING_DOTS`, or `SEGMENTED_BAR`). Because `ParchmentPageIndicator` reads `state` and `autoPlay.progress` strictly inside its `Canvas` draw block, auto-play timer ticks and scroll updates trigger zero recompositions.

## Explore further

- Compare all five presets, vertical/circular modes, 100-item scale, and all four canvas indicators interactively in the [Material 3 Carousel lab](/next/demos/#lab-m3-carousel).
- Inspect the [Coastal carousel sample](/next/samples/coastal-carousel/) for the complete Android Views carousel activity.
- Read the [Masked photo carousels reference](/next/guides/masked-photo-carousels/) or continue to [Jetpack Compose Native quickstart](/next/guides/compose-native-start/).
