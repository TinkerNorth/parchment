# Paired parallax layouts

[Architecture](../ARCHITECTURE.md) · [Cell geometry](cells.md) · [Drawing](drawing.md)

## One scroll owner

[`ParallaxView`](../../library/src/main/java/mobi/parchment/widget/adapterview/ParallaxView.java) pairs a foreground collection with a decorative background.
[`ParallaxStage`](../../library/src/main/java/mobi/parchment/widget/adapterview/ParallaxStage.java) measures the foreground first so the decoration cannot enlarge
a wrapping parent. The foreground owns touch, focus, accessibility, selection,
animation and scroll restoration. Each plane has its own layout and recycler.

The stage projects after the foreground commits its pose. During a parent layout
it waits until both children have final bounds. Adapter changes can request a
projection at rest. This covers a selection jump, resize or restore even when
the [scroll listener](frames.md#scroll-callbacks) has no distance to report.
See the [paired layout example](../USAGE.md#paired-parallax).

## From foreground coordinates to a background pose

[`ParallaxProjectionEngine`](../../library/src/main/java/mobi/parchment/engine/ParallaxProjectionEngine.java) is shared Java code. Its `Plane` contract describes
logical cell count, viewport, spacing, extents, keys and distances. The View
adapter [`ParallaxProjection`](../../library/src/main/java/mobi/parchment/widget/adapterview/ParallaxProjection.java) supplies the alignment conversion and writes the
result into reusable fields. `ParallaxOptions.Projection.configure` translates
the host policy into the engine configuration.

1. Read the foreground anchor cell and its start relative to the padded viewport.
   The unit can be a row, a grid band or a pattern group with an empty visible
   band. The background can have different sizes and groupings.
2. Resolve scene correspondence. Ordinal pairing uses cell indices.
   [`ParallaxProjectionEngine`](../../library/src/main/java/mobi/parchment/engine/ParallaxProjectionEngine.java) supports explicit position and stable-key maps via
   `mapByPosition` and `mapByKeys`, sharing policy and strip contracts through
   [`ParallaxContracts`](../../library/src/main/java/mobi/parchment/engine/ParallaxContracts.java).
   Several consecutive foreground cells can share a background chapter.
   Mapping reuse depends on the map, plane identities and generations.
3. [`ParallaxResolverKernel`](../../library/src/main/java/mobi/parchment/engine/ParallaxResolverKernel.java) finds the surrounding alignment landmarks. Oversized
   scenes can pan between interior endpoints. Otherwise a scene can hold one
   registered pose. Apply the configured interpolation or handoff. At a circular
   seam the policy can wrap, cut or hold.
4. [`ParallaxStripBounder`](../../library/src/main/java/mobi/parchment/engine/ParallaxStripBounder.java) handles finite edges and underfilled strips. The result
   identifies a scene, a whole-pixel start, a fractional remainder and whether
   to isolate that scene. [`ParallaxDoubleDouble`](../../library/src/main/java/mobi/parchment/engine/ParallaxDoubleDouble.java) keeps fractional detail when
   computing across long distances.

[`SceneGeometry`](../../library/src/main/java/mobi/parchment/widget/adapterview/SceneGeometry.java) maintains the View layout's pixel-index validity. Dimensions,
padding edges, spacing, direction, adapter or hint changes and pending layout can
invalidate it. The default lookup uses local or indexed geometry. Traversing and
measuring intervening cells requires an explicit fallback policy. An unknown
distance is distinct from a zero distance.

The stage checks configuration, anchor, start and both generations after callbacks.
If a bind changes them it clears the stale placement and requests another projection.
An invalid mapping on an unchanged source still surfaces its error.
See [`ParallaxAbsoluteOracleTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/ParallaxAbsoluteOracleTest.java) and [`SceneGeometryCacheTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/SceneGeometryCacheTest.java).

## Passive window

[`PassiveWindow`](../../library/src/main/java/mobi/parchment/widget/adapterview/PassiveWindow.java) admits distinct occurrences intersecting a half-open paint clip.
One-scene mode admits only the active scene. Gaps expose the stage fill.
[`PassiveSceneReconciler`](../../library/src/main/java/mobi/parchment/widget/adapterview/PassiveSceneReconciler.java) matches existing cells with the incoming window using
reusable storage. Temporary detach and reattach let an exiting child serve an
incoming binding in the same pass. Leftovers must be finalized.

A moving native foreground in continuous mode contributes its logical fractional
residual. The stage converts the projected residual back to the background's
physical axis for drawing. A fractional shift admits one extra pixel on the
revealed side only. The clip stays fixed. At idle the visual residual and velocity
vote return to zero. Reduced motion and severe heat switch scenes by handoff.

[`PassiveParallaxPrefetcher`](../../library/src/main/java/mobi/parchment/widget/adapterview/PassiveParallaxPrefetcher.java) estimates background velocity using projected motion,
including the shortest shift across a wrapped seam. It checks upcoming foreground
cells and the fling landing cell through `peekTargetScene` without advancing the
current pose. Observers can receive working ranges independently of speculative
binding. Background preparation requires its own enabled budget and uses the
[staged recycler](recycling.md#deadlines-and-prediction). It stops for idle,
reduced motion, severe heat or a non-native foreground.

See [`ParallaxProjectionSubpixelTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/ParallaxProjectionSubpixelTest.java), [`WorkingRangeAndParallaxPrefetchTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/WorkingRangeAndParallaxPrefetchTest.java)
and [`PairedLayoutInstrumentedTest`](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/PairedLayoutInstrumentedTest.java) for the nine ordered list, grid and pattern pairings.

## Other hosts

[`RecyclerParallaxView`](../../recyclerview/src/main/java/mobi/parchment/widget/adapterview/RecyclerParallaxView.java) reads integer group starts and offsets from a finite
`PatternLayoutManager` and uses the same native background path. A pre-draw
listener catches changes at rest. Pending updates can withdraw a stale pose.
RecyclerView keeps its holders and gesture handling. The bridge does not forward
a fractional foreground offset or passive velocity. See the
[AndroidX foreground guide](../USAGE.md#androidx-foreground).

Native Compose uses [`ParallaxEngineSurface`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/motion/ParallaxEngineSurface.kt) to adapt ordered scene IDs and
extents to `ParallaxProjectionEngine.StripPlane`. It resolves from a 64-bit scroll
offset. [`ParallaxStageMeasure`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/motion/ParallaxStageMeasure.kt) handles Compose placement and clipping. The
Android surface path below belongs to the View stages.

## Optional hardware plane

On API 34+ both View stages can opt into `setHardwareBackgroundPlaneEnabled`.
Enabled means requested. `isHardwareBackgroundPlaneActive()` reports use on the
current path. A compatible scene can reuse an overscanned buffer by moving and
cropping it in a transaction synchronized with the foreground draw.

| Owner | Responsibility |
|---|---|
| [`HardwareSurfaceHostSlot`](../../library/src/main/java/mobi/parchment/widget/adapterview/HardwareSurfaceHostSlot.java) | Manage the internal surface child, drawing order, bounds and accessibility exclusion. Defer hierarchy edits during pre-draw. |
| [`HardwareParallaxPlane`](../../library/src/main/java/mobi/parchment/widget/adapterview/HardwareParallaxPlane.java) | Evaluate each frame, coordinate rendering and fall back to Canvas. |
| [`HardwarePlaneEligibility`](../../library/src/main/java/mobi/parchment/widget/adapterview/HardwarePlaneEligibility.java) | Check attachment, visibility, motion, thermal state, ancestry and background descendants. |
| [`HardwareSceneMatcher`](../../library/src/main/java/mobi/parchment/widget/adapterview/HardwareSceneMatcher.java) | Compare captured geometry and compute a buffer-local crop including padded clipping. |
| [`HardwareBufferSession`](../../library/src/main/java/mobi/parchment/widget/adapterview/HardwareBufferSession.java) | Manage double buffering, fence ownership, retirement, resize and the process limit of two active planes. |
| [`Api34HardwareParallaxBackend`](../../library/src/main/java/mobi/parchment/widget/adapterview/Api34HardwareParallaxBackend.java) | Call the platform renderer and submit surface transactions. |

Slots progress through `FREE`, `RENDERING`, `READY` and `PRESENTED`. Each slot's
lock protects state, generations, fences, scene and buffer together. Close fences
and buffers outside that lock. Retire old slots on surface recreation so a late
callback cannot present an old buffer on the replacement surface.

A changing viewport, including an animating IME, uses Canvas during resize and
the next two stable frames. Unsupported transforms, a non-opaque backdrop,
incompatible descendants such as a `SurfaceView`, or a software draw can also
require Canvas. Hardware eligibility alone cannot guarantee display offload.
See [`HardwareBufferSessionTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/HardwareBufferSessionTest.java) and [`HardwareParallaxPlaneInstrumentedTest`](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/HardwareParallaxPlaneInstrumentedTest.java).
