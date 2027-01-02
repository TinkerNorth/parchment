# Measuring and committing a View frame

[Architecture](../ARCHITECTURE.md) · [Cells](cells.md) · [Drawing](drawing.md)

## Measurement

[`AbstractAdapterView`](../../library/src/main/java/mobi/parchment/widget/adapterview/AbstractAdapterView.java) first installs both offered dimensions. Child measure specs use
that measured size inside the host padding, so the order matters even on the first
measure. [`ScrollDirectionManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/ScrollDirectionManager.java) translates size (along the scroll axis) and breadth
(across it) into physical dimensions, padding and child specs. For example, a horizontal
list takes its child height mode from the height spec.

The scroll axis takes the offered size. Measuring every row to wrap that axis
would defeat recycling. For lists and ordinary grids, [`LayoutViewportMetrics`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutViewportMetrics.java) resolves breadth.

| Mode | Result |
|---|---|
| `EXACTLY` | Offered breadth, with wrapping disabled |
| `AT_MOST` | Largest cell breadth plus cross-axis padding, capped at the offer |
| `UNSPECIFIED` | Largest cell breadth plus cross-axis padding |

A list measures one row across. A grid measures the items and spaces in the band.
Pattern, spatial and masked carousel layouts take the offered breadth under all
three modes because they use it to size or position the children.

When wrapping, the manager normally inspects drawn cells. Before first layout or when
a pending jump replaces the window, it probes forward from a clamped target until
the viewport fills or data runs out. A circular probe makes at most one circuit.
Recycling after each probe keeps the number of views bounded.

A restored negative offset, backfill or end correction may bring in a wider or taller
cell. The manager records the largest **uncapped** breadth before posting a layout
request. Comparing against a capped result would repeat that request every frame.
The new child may clip until the next measure. Scrolling a large child away does
not force a shrink. See [`MeasuredBreadthTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/MeasuredBreadthTest.java) and [`WrapContentCrossAxisTest`](../../library/src/test/java/mobi/parchment/WrapContentCrossAxisTest.java).

## Committing a frame

[`CollectionFramePipeline`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionFramePipeline.java) receives framework layouts, touch drags and scheduled motion.
[`VsyncFrameScheduler`](../../library/src/main/java/mobi/parchment/widget/adapterview/VsyncFrameScheduler.java) uses a frame callback on API 21–32 and a VSYNC callback with
presentation time, frame time and deadline on API 33+. When a layout is already
pending, the animation callback saves its timing for the layout pass. Detach cancels
the callback and clears residual offsets.

1. The pipeline samples thermal policy and advances the gesture listener's animation.
   The expected presentation time drives physics. Frame time and deadline also guide
   [prefetch](recycling.md#deadlines-and-prediction).
2. `NestedDrag` offers the parent its part of a fling. [`LayoutManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutManager.java) passes the
   remaining step to [`WindowLayoutDriver`](../../library/src/main/java/mobi/parchment/widget/adapterview/WindowLayoutDriver.java). A full layout recomputes cell bounds.
   A movement step offsets retained children. [`WindowCellFiller`](../../library/src/main/java/mobi/parchment/widget/adapterview/WindowCellFiller.java) recycles exits
   and fills exposed edges. Spatial layouts query placements instead.
3. Apply page limits, correct overdraw and check a newly visible seek target.
   Convert the applied logical movement to physical pixels. Record the fractional
   residual separately for drawing. A clamp or parent consumption clears it.
   A paired scene can now [project the background](parallax.md).
4. Report remaining fling distance to the parent and let the animator land, stop
   or start a snap. At rest report selection. Schedule another frame for continuing
   motion, update predictions and telemetry, then dispatch scroll and item changes.
5. After the inner step, apply item motion, signal layout completion to host
   extensions and drain deferred working-range changes.

A callback can re-enter layout. The pipeline increments `mLayoutFrameDepth` around the
inner step and decrements it in `finally`. A nested return still leaves the outer
frame active. [`CollectionDetachedChildHost`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionDetachedChildHost.java) uses a separate depth counter when
finalizing detached children.

Ordinary movement avoids an ancestor measure pass. On API 23+ a pure integer child
offset can also skip host invalidation. Child changes, render offsets, effects, cached
layers, dividers, section drawing and scrollbars can require a parent redraw.
[`AnimationFrameSchedulingTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/AnimationFrameSchedulingTest.java) and [`ReentrantLayoutUpdateTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ReentrantLayoutUpdateTest.java) cover both paths.

## Scroll callbacks

Consider a request to move children left by 40 px with only 12 px available. The
listener sees −12 px. Subtracting successive first-cell offsets can give a different
answer because recycling advances the first cell. A reset after the whole window
disappears counts as a jump. Any subsequent correction that moves
children still counts. A selection jump or data change alone has no scroll delta.

Nested scrolling also needs the distance the gesture used to reach an endpoint.
Suppose a late frame offers 1,235 px and the list has 202 px left. Even if every
visible row gets replaced, the parent can take at most 1,033 px. The layout
captures both distances before a scene callback can lay out the list again.
[`AnimationFrameSchedulingTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/AnimationFrameSchedulingTest.java)
checks the handoff in both directions.

If a frame arrives after a spline fling has finished, the animator reports zero
speed at rest. The edge may have been reached earlier. For that final step the
collection estimates impact speed from the spline and the distance consumed
by the list and parent. A parent taking the entire remainder leaves no impact.
[`FlingTimingInstrumentedTest`](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/FlingTimingInstrumentedTest.java)
delivers Android frames just before, at and after the end of the fling.

[`ScrollListenerDispatcher`](../../library/src/main/java/mobi/parchment/widget/adapterview/ScrollListenerDispatcher.java) reports nonzero displacement with `onScrolled`, then the
state during movement, then the end state. Each registration skips repeats of
its last reported state. A one-frame animation can emit `settling` then `idle`.
A fully refused fling can skip `settling`. A drag maps to `dragging`. Seeking,
landing and snapping all map to `settling`, so the handoffs do not insert idle events.

The primary slot and additive listeners share one registration per listener.
Removing the last registration during a callback prevents further delivery to it.
Reentrant dispatch queues the event with its registration snapshot. Item changes
are compared separately. See [`IndependentScrollObserversTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/IndependentScrollObserversTest.java).

## Visible positions

The test for a visible cell uses laid-out size and strict intersection with the
padded viewport. A cell touching an edge or retained to draw a trailing divider
may be attached with no visible pixel. The metrics walk inward from each end,
using the first or last adapter entry of an intersecting cell. Pattern groups use
their logical item bounds, even if only a subset of tiles is attached. An attached
pinned heading takes precedence at the start.

The host validates against the current count. With no valid entries,
`getFirstVisiblePosition()` returns 0 and `getLastVisiblePosition()` returns
`INVALID_POSITION`. A circular window can legitimately report first 2 and last 1.
See [`AdapterViewSurfaceTest`](../../library/src/test/architecture/java/mobi/parchment/widget/adapterview/AdapterViewSurfaceTest.java).

## Exposure and playback

For continuous visibility, [`TileExposureSubscription`](../../library/src/main/java/mobi/parchment/widget/adapterview/TileExposureSubscription.java) measures clipped content
through [`TileClipping`](../../library/src/main/java/mobi/parchment/widget/adapterview/TileClipping.java) and checks the visible fraction over a dwell interval.
A position in the first-to-last range alone cannot establish an impression.

[`ActivePlaybackFocusController`](../../library/src/main/java/mobi/parchment/widget/adapterview/ActivePlaybackFocusController.java) chooses at most one eligible item. Its target line,
velocity gate, dwell and hysteresis prevent rapid switching during a fling.
[`MediaForecastSubscription`](../../library/src/main/java/mobi/parchment/widget/adapterview/MediaForecastSubscription.java) manages upcoming items separately. Closing that
subscription cancels its outstanding speculative work. See [`TileExposureTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/TileExposureTest.java),
[`PinchPrependPlaybackFocusTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/PinchPrependPlaybackFocusTest.java) and [`ForecastLifecycleInstrumentedTest`](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/ForecastLifecycleInstrumentedTest.java).

## Display and workload policy

[`CollectionViewportTelemetry`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionViewportTelemetry.java) coordinates frame-rate votes, viewport snapshots,
fling layers, haptic crossings and accessibility events. [`FrameRatePolicy`](../../library/src/main/java/mobi/parchment/widget/adapterview/FrameRatePolicy.java) separates
the vote from Android calls in `FrameRateController`. Touch and jumps can request
an initial boost. Motion supplies velocity and idle clears the vote. Fixed-rate TVs
skip both high-category and content-velocity boosts.

[`ThermalGovernor`](../../library/src/main/java/mobi/parchment/widget/adapterview/ThermalGovernor.java) feeds status and headroom signals to `ThermalPolicyMachine`.
Hysteresis limits oscillation. Moderate load limits speculative preparation to one
item. Severe load stops it, caps the frame-rate request at 60 Hz and uses scene cuts.
Cooling restores the configured prefetch budget.

The optional [`WorkloadHintSink`](../../library/src/main/java/mobi/parchment/widget/adapterview/WorkloadHintSink.java) receives CPU hints for a touch after 100 ms idle,
a fling from 600 dp/s or a programmatic jump, with a shared 250 ms cooldown. The
host must be attached, enabled, visible, nonempty and active. Severe heat suppresses
hints. GPU hints require a separate opt-in. [`AdpfWorkloadHintSink`](../../adpf/src/main/java/mobi/parchment/adpf/AdpfWorkloadHintSink.java) handles API 36+
native sessions and can disable unsupported GPU hints independently of CPU hints.
See [`FrameRateAndThermalTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/FrameRateAndThermalTest.java) and [`GpuWorkloadHintDispatchTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/GpuWorkloadHintDispatchTest.java).
