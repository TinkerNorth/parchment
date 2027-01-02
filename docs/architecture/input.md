# Input and focus

[Architecture](../ARCHITECTURE.md) · [Scroll policy](scrolling.md) · [Compose focus](compose.md#focus-and-placement)

## Touch dispatch

[`CollectionTouchCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionTouchCoordinator.java) checks enablement, passive mode and cancellation
before dispatching to the [extension registry](dependencies.md#view-contracts).
A controller can claim the event before ordinary collection touch handling.

| Priority | Responsibility |
|---|---|
| [`GridPinchZoomController`](../../library/src/main/java/mobi/parchment/widget/adapterview/GridPinchZoomController.java) | Keep a focal item while previewing scale and changing lane count |
| [`CardDeckTouchController`](../../library/src/main/java/mobi/parchment/widget/adapterview/CardDeckTouchController.java) | Drag, rotate, dismiss, cancel or undo a card through `CardDeckStateMachine` |
| [`DragRangeSelectController`](../../library/src/main/java/mobi/parchment/widget/adapterview/DragRangeSelectController.java) | Extend a checked range and scroll near an edge |
| [`ItemGestures`](../../library/src/main/java/mobi/parchment/widget/adapterview/ItemGestures.java) | Reorder items or claim a permitted cross-axis swipe |

Pinch zoom requires [`LaneCountAdjustable`](../../library/src/main/java/mobi/parchment/widget/adapterview/LaneCountAdjustable.java). The regular and masonry grids supply
it. When a tier changes, the controller reanchors the item under the fingers
and restores the preview scale and pivot as the interaction ends.

`DragRangeSelectController.attach(host, listener)` uses stable-ID selection. A
commit keeps the new range. Cancellation restores the surviving members of the
pre-gesture snapshot. [`EdgeAutoScroller`](../../library/src/main/java/mobi/parchment/widget/adapterview/EdgeAutoScroller.java) advances the window during a held drag.
Losing focus, reflowing, stopping motion or detaching can interrupt an interaction.
[Transform ownership](drawing.md#transforms-and-hit-testing) keeps cancellation
from resetting properties still controlled by another writer.

[`AdapterViewGestureDetector`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewGestureDetector.java) handles the end of a gesture even when Android's
detector consumes the event. [`ChildTouchGestureListener`](../../library/src/main/java/mobi/parchment/widget/adapterview/ChildTouchGestureListener.java) drives the animator
and keeps ordinary item clicks on the `performItemClick` path.

## Parents and children

Three decisions control interception.

1. During interception, check whether a hit descendant can scroll along the
   requested axis. Give it the chance to consume that move.
2. On a drag claim, disallow interception when the host can consume the direction
   or has a nested parent. Release that request when touch ends.
3. A horizontal pager ancestor may otherwise intercept before a child claims the
   drag. After starting nested scroll on down, temporarily disallow interception
   only for a single pointer, a horizontally scrollable ancestor, no active nested
   parent and a possible horizontal scroll or swipe. At half slop, release for
   cross-axis movement or a direction the child cannot handle.

[`NestedDrag`](../../library/src/main/java/mobi/parchment/widget/adapterview/NestedDrag.java) accounts for parent pre-scroll, the actual child displacement and
parent consumption of the remainder. It tracks window shifts so later touch
coordinates stay consistent. [`NestedTouchConnection`](../../library/src/main/java/mobi/parchment/widget/adapterview/NestedTouchConnection.java) lets the AndroidX bridges
return touch consumption in a reusable array. Only the remainder after that
consumption should pull the edge effect.

A parent can consume a pre-fling. Otherwise a [`NestedFlingConnection`](../../library/src/main/java/mobi/parchment/widget/adapterview/NestedFlingConnection.java) may share
non-touch steps even when the child is at its first item. That lets a collapsing
app bar expand. For an accepted shared fling with a touch parent, natural completion
closes the non-touch session and delivers the deferred consumed fling. Interruption
closes the session without that notification. See [`AndroidXNestedFling`](../../recyclerview/src/main/java/mobi/parchment/recyclerview/AndroidXNestedFling.java),
[`ComposeNestedFling`](../../compose/src/main/java/mobi/parchment/compose/internal/ComposeNestedFling.kt) and [`NestedViewPager2AndAppBarLayoutInteropTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/NestedViewPager2AndAppBarLayoutInteropTest.java).

## Prediction and feedback

Ordinary drags commit movement synchronously. Opt-in touch prediction can coalesce
moves to one layout per VSYNC on an attached, standalone host without a nested
parent. [`TouchPredictionController`](../../library/src/main/java/mobi/parchment/widget/adapterview/TouchPredictionController.java) stores 32 current and historical samples.
API 34+ can also use the platform stylus predictor.

The visual offset ramps from zero to full prediction between 150 and 450 dp/s.
Its horizon is the smaller of 12 ms and 1.25 frame intervals. Remaining drag
headroom, including page limits, bounds it. Reversal, stale samples, a stationary
hold or a clamp can zero the prediction. Predicted edge children cover the revealed
strip without changing the committed [visible range](frames.md#visible-positions).

Ending the gesture or switching to multiple pointers flushes pending drag motion.
Replacing data or stopping the scroll clears stale work. Paired planes and nested
parents need committed positions. Nonlinear carousel masks, active overscroll
effects and severe thermal load suppress the visual offset. See [`TouchPredictionTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/TouchPredictionTest.java).

[`HapticDetentController`](../../library/src/main/java/mobi/parchment/widget/haptics/HapticDetentController.java) maps semantic events to the available platform feedback.
The default cooldown is 28 ms across event types. Snap and scrub ticks also use
a default velocity ceiling of 4,500 px/s.

## Focus and keys

[`CollectionInputRouter`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionInputRouter.java) routes keys, generic motion, accessibility actions and
clicks. [`InputModalityArbiter`](../../library/src/main/java/mobi/parchment/widget/adapterview/InputModalityArbiter.java) is a pure Java state machine. It records actions
in reusable `EffectTape` buffers so the Android caller can apply them after each
decision. A second buffer handles a nested call. Release the buffer in `finally`.

[`CollectionNavigation`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionNavigation.java) supplies enabled positions and layout geometry to
[`NavigationPlanner`](../../library/src/main/java/mobi/parchment/widget/adapterview/NavigationPlanner.java) for directional, page, boundary and grid-neighbor moves.
Adjacent offscreen focus can reveal one step at a time. A single oversized item
can still scroll. Confirm keys track the pressed row and binding through click
or long press. The host plays directional feedback on successful movement.

- D-pad repeats use a 90 ms gate. Hat and synthesized directional events have
  a 25 ms deduplication window in both directions.
- [`GenericScrollInput`](../../library/src/main/java/mobi/parchment/widget/adapterview/GenericScrollInput.java) accepts wheel, trackpad, rotary and gamepad motion. Stick
  engagement and release use separate thresholds and the device dead zone.
  Repetition starts after 360 ms and continues every 120 ms. Neutral return,
  window focus loss and detach stop repeats. Triggers can page.

The default descendant policy is `FOCUS_AFTER_DESCENDANTS` unless XML overrides
it. `ListTabFocus` excludes fully clipped stops. [`FocusKeylineController`](../../library/src/main/java/mobi/parchment/widget/adapterview/FocusKeylineController.java) aligns
untransformed bounds and clears pinned headings. A carousel can open a cropped
preview. A [nested shelf](state.md#shelves-and-sections) remembers the focused
card and inner control. See [`InputModalityAndControllerFuzzTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/InputModalityAndControllerFuzzTest.java) and [`TvFocusInputAndScrollHardeningTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/TvFocusInputAndScrollHardeningTest.java).

## Text input and resizing

[`CollectionFocusCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionFocusCoordinator.java) maps a requested child rectangle into host coordinates
and accounts for padding and pinned headings. Outside touch mode, a non-editor
yields to an active focus keyline, carousel or tab reveal. A text editor can still
request space for its caret.

When the IME shrinks the viewport, `WindowLayoutDriver` can keep a finite
stack-from-end collection at its tail, or preserve a nearby tail under `TailFollow`.
It checks the old end before shifting the offset and skips the adjustment while a
finger is down or the host is scrolling. See [`ImeResizeAndEditTextBringIntoViewTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/ImeResizeAndEditTextBringIntoViewTest.java).
