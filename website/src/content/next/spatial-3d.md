# Build a 3D spatial gallery

Turn a horizontal collection into a GPU-composited 3D spatial gallery using Parchment’s six spatial presets — **CoverFlow 3D**, **Cylindrical Wheel**, **3D Cube**, **Book Flip**, **Accordion Fold**, and **Helix Depth** — in both **Android Views** and **Jetpack Compose Native**. Try all six transforms live in the [Spatial 3D & Card Deck lab](/next/demos/#lab-spatial-3d) or install the [Spatial 3D gallery sample](/next/samples/spatial-3d-gallery/) on a device.

For the Views examples, [stage the core library](/next/guides/start/#test-a-feature-from-your-own-app). For Native Compose, [stage the Kotlin libraries and BOM](/next/guides/start/#try-the-preview-in-another-app).

![Android 15 screenshot of Spatial 3D Gallery showing CoverFlow 3D coastal folio plates in Android Views.](/screens/spatial-3d.png)

## Choose a 3D spatial preset

Every spatial preset implements [SpatialMotionPolicy](/next/api/SpatialMotionPolicy/) on Android Views (`CardTransformPresets`) and `ParchmentSpatialMotionPolicy` in Jetpack Compose Native (`ParchmentMotionPresets`). Each evaluates per-item geometry into a host-reused transform container with zero per-frame allocations:

| Preset            | Android Views (`CardTransformPresets`) | Compose Native (`ParchmentMotionPresets`) | Visual behavior                                                                                                  |
| ----------------- | -------------------------------------- | ----------------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| CoverFlow 3D      | `coverFlow3D()`                        | `coverFlow3D()`                           | Cross-axis perspective tilt, inward overlap pull, center-on-top Z-order, depth dimming, and focal specular sheen |
| Cylindrical Wheel | `cylindricalWheel()`                   | `cylindricalWheel()`                      | Convex circular drum auto-scaled to viewport extent with automatic back-face culling past 90°                    |
| 3D Cube           | `cardCube()`                           | `cardCube()`                              | Edge-pivoted 90° cube rotation around the shared seam between neighboring cards                                  |
| Book Flip         | `bookFlip()`                           | `bookFlip()`                              | Spine-hinged leaf turn (RTL- and orientation-aware) with back-face culling past 90°                              |
| Accordion Fold    | `accordionFold()`                      | `accordionFold()`                         | Alternating V-fold creases hinged on opposite edges with trigonometric foreshortening pull                       |
| Helix Depth       | `helixDepthWheel()`                    | `helixDepthWheel()`                       | Sinusoidal cross-axis helical arc combining radial twist and cosine depth scaling                                |

For Cube and Book Flip, size each card to the viewport width after subtracting the start and end padding. Keep the gap between cards at zero so adjacent edges meet at the hinge. The examples use zero spacing so you can switch presets without changing the layout.

## Android Views setup

Declare a horizontal [ListView](/next/api/ListView/) with center snapping and unclipped children so 3D-rotated card corners never slice against parent padding. Save this as `res/layout/spatial_gallery.xml`:

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/spatial_gallery"
    android:layout_width="match_parent"
    android:layout_height="320dp"
    android:clipChildren="false"
    android:clipToPadding="false"
    android:paddingStart="36dp"
    android:paddingEnd="36dp"
    p:parchment_orientation="horizontal"
    p:parchment_cellSpacing="0dp"
    p:parchment_snapToPosition="true"
    p:parchment_snapPosition="center" />
```

Attach any preset with `setItemMotionPolicy(...)` and switch presets dynamically without recreating the adapter. Opting into GPU workload hints (`setGpuWorkloadHintsEnabled(true)`) also pairs cleanly with the API 36+ ADPF companion when rendering hardware-accelerated 3D scenes:

```java
final SpatialMotionPolicy policy;
switch (presetIndex) {
    case 1:
        policy = CardTransformPresets.cylindricalWheel();
        break;
    case 2:
        policy = CardTransformPresets.cardCube();
        break;
    case 3:
        policy = CardTransformPresets.bookFlip();
        break;
    case 4:
        policy = CardTransformPresets.accordionFold();
        break;
    case 5:
        policy = CardTransformPresets.helixDepthWheel();
        break;
    case 0:
    default:
        policy = CardTransformPresets.coverFlow3D();
        break;
}
gallery.setItemMotionPolicy(policy);
gallery.setGpuWorkloadHintsEnabled(true);
gallery.refreshItemMotion();
```

### Camera distance, card shading, and reduced motion

When a `SpatialMotionPolicy` populates a [MotionTransform3D](/next/api/MotionTransform3D/), Parchment applies four rendering safeguards automatically:

- **Density-invariant perspective camera distance:** `MotionTransform3D` scales perspective distance by the square of display density (`480f * Math.max(1f, density)^2 * cameraDistanceMultiplier`, defaulting to `8f`) and enforces a minimum view-extent clearance so tall or wide cards never clip into the camera plane.
- **Card shading.** Views can draw the scrim and sheen directly with `SRC_OVER` when an outline or carousel mask supplies the clip. For artwork with transparent cutouts, the fallback uses a separate layer and `SRC_ATOP` to preserve the original alpha. Compose Native uses `BlendMode.SrcOver` when you pass `clipShape` and falls back to `BlendMode.SrcAtop` without a shape.
- **Automatic Z-order and hit-testing:** Higher `zOrder` values paint later (in front) and receive touch events first, while `setVisible(false)` performs back-face culling without invalidating layout.
- **Reduced-motion safety:** Every built-in preset cuts cleanly to flat neutral identity transforms whenever [ItemMotionPose](/next/api/ItemMotionPose/) reports `isReducedMotion() == true` (or `MotionDurationScale == 0f` in Compose), and `ItemMotionPolicy.reset(view)` restores all view transform properties before recycling or detaching a child.

Implement `SpatialMotionPolicy` directly whenever you need a custom 3D curve:

```java
final SpatialMotionPolicy customShelf =
        new SpatialMotionPolicy() {
            @Override
            public void evaluate(
                    final ItemMotionPose pose, final MotionTransform3D out) {
                if (pose.isReducedMotion()) {
                    return;
                }
                final float progress = pose.getNormalizedProgress();
                final float distance = Math.abs(progress);
                out.setRotationY(-progress * 36f);
                final float scale = 1f - (0.20f * distance);
                out.setScaleX(scale);
                out.setScaleY(scale);
                out.setZOrder(1f - distance);
                out.setCameraDistanceMultiplier(10f);
                out.setDimAlpha(0.30f * distance);
                out.setSpecularIntensity(Math.max(0f, 0.14f * (1f - distance * 2f)));
            }
        };
gallery.setItemMotionPolicy(customShelf);
```

## Jetpack Compose Native twin

In `:parchment-compose-native`, pair `LazyParchmentShelf` with `Modifier.parchmentSpatialMotion(state, itemIndex, policy)` and `ParchmentMotionPresets`. The modifier evaluates inside placement and graphics-layer phases with zero item recomposition during scrolling, propagates live sibling `zIndex` to the parent layout, and clips shading to the card shape. Match the radius to your artwork.

```kotlin
val state = rememberParchmentState()
val policy = remember(presetIndex) {
    when (presetIndex) {
        1 -> ParchmentMotionPresets.cylindricalWheel()
        2 -> ParchmentMotionPresets.cardCube()
        3 -> ParchmentMotionPresets.bookFlip()
        4 -> ParchmentMotionPresets.accordionFold()
        5 -> ParchmentMotionPresets.helixDepthWheel()
        else -> ParchmentMotionPresets.coverFlow3D()
    }
}

LazyParchmentShelf(
    state = state,
    spacing = 0.dp,
    contentPadding = PaddingValues(horizontal = 36.dp),
    flingBehavior = rememberParchmentSnapFlingBehavior(state),
    modifier = Modifier.fillMaxWidth().height(320.dp),
) {
    itemsIndexed(prints, key = { _, print -> print.id }) { index, print ->
        PrintCard(
            print = print,
            modifier = Modifier.parchmentSpatialMotion(
                state = state,
                itemIndex = index,
                policy = policy,
                clipShape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            ),
        )
    }
}
```

When a custom 3D transform pulls neighboring off-viewport cards into view, set `state.candidateOverscanPx` so adjacent cards remain composed before crossing the viewport edge.

## Explore further

- Compare all six presets and toggle `SRC_ATOP` clipping interactively in the [Spatial 3D & Card Deck lab](/next/demos/#lab-spatial-3d).
- Open the [Spatial 3D gallery sample](/next/samples/spatial-3d-gallery/) (`SpatialGalleryActivity`) for twelve coastal folio plates with `SharedRowPool`, `AsyncPoolWarmer`, and magnetic snapping.
- Read the [Spatial 3D motion and card transforms reference](/next/guides/spatial-3d-motion-and-card-transforms/) or continue to [Build a swipeable card deck](/next/guides/card-deck/).
