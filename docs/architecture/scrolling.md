# Snapping, paging and seeks

[Architecture](../ARCHITECTURE.md) · [Cell geometry](cells.md) · [Frame reporting](frames.md#scroll-callbacks)

[`AdapterAnimator`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterAnimator.java) chooses the motion. [`ScrollAnimator`](../../library/src/main/java/mobi/parchment/widget/adapterview/ScrollAnimator.java) runs it against a nanosecond
physics clock. [`SnapAndReadingLineEngine`](../../library/src/main/java/mobi/parchment/widget/adapterview/SnapAndReadingLineEngine.java) answers geometry questions for
`LayoutManager`. [`SnapStrategyFactory`](../../library/src/main/java/mobi/parchment/widget/adapterview/SnapStrategyFactory.java) adapts the published
[snap](../../library/src/main/java/mobi/parchment/widget/adapterview/snapposition)
and [page](../../library/src/main/java/mobi/parchment/widget/adapterview/pageinterval)
strategies through package-local interfaces.

## Snap targets

The snap target belongs to a cell. On a pattern, tapping a small tile aligns the
whole group. Shared XML attributes default to `onScreen`. A null attribute set
defaults to `center`. Choosing a position alone leaves automatic snapping disabled.
Tap alignment follows `parchment_snapToPosition` until explicitly overridden.

For an alignment such as center, compute the snapped start once. The required
movement is that start minus the current start. The draw limits use the same
start and its sum with the cell size. With a 100 px viewport and a 103 px cell,
Java evaluates `(100 - 103) / 2` as −1. The corresponding end is 102. Computing
`(100 + 103) / 2` separately would give 101 and could make settlement unreachable.

On a finite collection [`ScrollWithinContentSnapPosition`](../../library/src/main/java/mobi/parchment/widget/adapterview/snapposition/ScrollWithinContentSnapPosition.java) can wrap start, center
or end alignment. It clamps each candidate to the available content. If the
entire strip fits, it aligns the strip as a single cell. An oversized end cell
can be dragged to either boundary and still return to its own snap point.

- Rank by reachable settle distance and break ties by unconstrained distance.
  At the end, multiple targets may be clamped to the same resting point.
- After a clamp, apply the correction before selection and any residual snap.
  Paging measures from the anchor's unbounded target. A jump accounts for
  alignment withheld by the previous bound before clamping the incoming cell.
- With `parchment_selectOnSnap`, keep an already selected member of the winning
  cell. If several cells share an actual snap point, a stop preserves selection.
  This matters with `onScreen`, where several cells may be fully visible.

A custom `SnapAlignment` defines a reading line inside the padded viewport.
`forHinge` can place it in the upper tabletop pane or the larger book pane.
A masked carousel can instead use the nearest reachable focal offset.
See [`ScrollWithinContentTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/ScrollWithinContentTest.java) and [`SnapSettleTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/SnapSettleTest.java).

## Circular windows

The layout wraps cell indices and converts each occurrence to real adapter positions.
A short cycle can expose free space because the native window avoids binding two
copies of one item. Finite content-end limits have no role at the seam.

The effective strategy defaults to `onScreen`. With `parchment_alignCircularItems`
and `parchment_snapToPosition` enabled, configured start, center or end alignment
can continue across the seam. The alignment opt-in also permits a custom reading
line. A seek to an undrawn cell compares the two estimated pixel distances and
goes forward on a tie. See [`CircularScrollSelectOnSnapTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/CircularScrollSelectOnSnapTest.java) and [`GridLayoutManagerCircularScrollTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridLayoutManagerCircularScrollTest.java).

## Pages

In `parchment_isViewPager` mode, measure a gesture from its nearest snap anchor
before applying the first displacement. If release arrives first, measure immediately
from the drawn cells. With no cells the distance is zero.

| `parchment_viewPagerInterval` | Landing cell |
|---|---|
| Positive N | [`CellCountPageInterval`](../../library/src/main/java/mobi/parchment/widget/adapterview/pageinterval/CellCountPageInterval.java) advances N cells |
| Zero or `viewport` | [`ViewportPageInterval`](../../library/src/main/java/mobi/parchment/widget/adapterview/pageinterval/ViewportPageInterval.java) walks whole cells that fit and advances at least one |

The available room starts at the anchor's snapped start. A centered anchor leaves
less room than a start-aligned one. Measure forward and backward independently from
cell starts. Beyond the drawn run, extrapolate using the edge size and spacing.
A previous page with unknown, variable sizes is therefore an estimate. Stop when
the next step makes no progress, including zero-size and negative-spacing cases.

The release animation covers the page distance less the displacement the drag
actually achieved. A gesture and its release share an animation ID. A programmatic
seek takes a new ID so it can cross several pages. See [`LayoutManagerPagingMethodsTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/LayoutManagerPagingMethodsTest.java)
and [`ViewPagerTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/ViewPagerTest.java).

## Fling and release

A free fling follows a spline. Catching and throwing again in the same direction
within 350 ms can carry over 65% of the caught velocity up to the device limit.
Snap projection compares the expected landing to visible cell targets and extrapolates
past an edge when needed. `setMaxFlingItems` bounds the target in cells. Zero removes
that limit. A release snap has a configurable maximum duration of 50–1000 ms,
defaulting to 500 ms.

For a snapped list or grid, a same-direction target can use constant deceleration
with duration `2 × distance / speed`. When the velocity or permitted duration rules
that out, the animator can use a critically damped spring. Pattern targets compare
the spline duration with the deceleration time and use the shorter motion. A final
alignment check uses actual cell sizes.

[`MagneticSnapPolicy`](../../library/src/main/java/mobi/parchment/widget/adapterview/MagneticSnapPolicy.java) lets a free scroll settle near a target. The candidate must
be inside the inclusive capture radius and at or below the escape speed. A throw
continues freely if capture would reverse its direction. See [`ScrollPhysicsMagneticAndFocalSnapTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/ScrollPhysicsMagneticAndFocalSnapTest.java).

## Seeking and landing

[`CollectionProgrammaticScrollDriver`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionProgrammaticScrollDriver.java) handles host requests. [`LayoutRequestCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutRequestCoordinator.java)
tracks pending jumps and reveals. [`AdapterAnimatorSeekCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterAnimatorSeekCoordinator.java) tracks the
animated destination and completion.

1. A drawn destination can land immediately using its measured bounded distance.
   An undrawn destination starts a linear seek from the edge cell's estimated
   distance plus one viewport. As that allowance runs out, start a fresh linear
   step from the current location. Rescaling a running curve would cause a jump.
2. Cap each frame by the nearer of the estimate and the distance that keeps the
   edge cell drawn. Even a stalled main thread cannot consume the entire allowance
   and lose the window. If shorter cells reveal a target past its snap point,
   correct it in the same frame. A completely refused step ends the seek.
3. When the target appears, start a decelerating landing at the seek speed.
   The public state stays `settling` until idle. A request already at its target
   needs no movement frame.

A selection jump during a fling supersedes the old displacement. The next layout
fills and corrects the new window before stopping the old animation and measuring
any residual snap. A drag stays with the finger. A smaller replacement adapter
can clamp a position seek. A stable-ID seek can follow the item or report removal.

[`ScrollCompletion`](../../library/src/main/java/mobi/parchment/widget/adapterview/ScrollCompletion.java) delivers one terminal outcome on the main looper for an
accepted request. The outcomes are `COMPLETED`, `INTERRUPTED`, `REPLACED` and
`TARGET_REMOVED`. See [`ListLayoutManagerScrollToPositionTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/ListLayoutManagerScrollToPositionTest.java) and [`ScrollCompletionTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/ScrollCompletionTest.java).
