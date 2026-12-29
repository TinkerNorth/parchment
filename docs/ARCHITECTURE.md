# Architecture

This guide follows the source for 3.2.0. For the published 3.1.0 artifacts and the
staged additions, see the [compatibility matrix](COMPATIBILITY_MATRIX.md).
For application code, start with the [usage guide](USAGE.md).

## Pipeline

The [shared Java engines](architecture/dependencies.md) in `:library` calculate
geometry, projection and motion. Each host controls its own layout and item lifetime.

| Host | Who measures and places items | Who supplies content |
|---|---|---|
| [Android Views](architecture/frames.md) | `AbstractAdapterView` and `LayoutManager<Cell>` | Android `Adapter` through `AdapterViewManager` |
| [RecyclerView](architecture/dependencies.md#recyclerview) | `PatternLayoutManager` | RecyclerView's adapter and recycler |
| [Views in Compose](architecture/compose.md#view-hosts) | A mounted Parchment View | The View's adapter |
| [Native Compose](architecture/compose.md#lazy-layouts) | Lazy layout controllers and measure policies | Composable items keyed in a snapshot |

## Cells

A cell is the unit of placement, snapping and paging. [Cell geometry](architecture/cells.md)
explains when a cell contains several items and when its visible area can be empty.

| Collection | Layout manager | Cell |
|---|---|---|
| `ListView` | `ListLayoutManager` | One row |
| `GridView` | `GridLayoutManager` | A band of lanes |
| `GridPatternView` | `GridPatternLayoutManager` | One occurrence of a pattern group |
| `MasonryGridView` | `MasonryLayoutManager` | One item in a column |
| `JustifiedGridView` | `JustifiedLayoutManager` | One photo in a fitted row |
| `MaskedCarouselView` | `MaskedCarouselLayout` | One full card with a moving mask |

## The measure pass

The scroll axis takes the offered size. [Cross-axis measurement](architecture/frames.md#measurement)
uses the drawn cells or probes the initial window when the parent allows wrapping.

## The layout pass

Framework layout and animation frames enter the [same pipeline](architecture/frames.md#committing-a-frame).
An ordinary motion step offsets retained children and fills exposed edges.
The View path follows these owners.

```
Touch or VSYNC → CollectionFramePipeline → AdapterAnimator / ScrollAnimator
                 └─ LayoutManager → WindowLayoutDriver → WindowCellFiller
                    ├─ AdapterViewManager obtains and recycles rows
                    └─ CollectionHostPort coordinates host operations
```

## Reporting the frame

[Scroll callbacks](architecture/frames.md#scroll-callbacks) report the physical movement
that survived bounds and parent consumption. Recycling can move the anchor without
moving any pixels.

## Reporting the visible range

[Visible positions](architecture/frames.md#visible-positions) describe adapter entries.
An attached child may be outside the padded viewport.

## The empty view

[Adapter observation](architecture/state.md#adapter-observation) keeps the empty view
in sync through changes, replacement and reattachment.

## The draw pass

[Drawing and hit testing](architecture/drawing.md) share child order, visibility and
motion. Section backgrounds precede children and dividers follow them.

## Paired parallax layouts

The foreground controls scrolling. The [projector](architecture/parallax.md) reads its committed
pose and places a passive background, even after a jump with no scroll delta.

## Recycling

[Row ownership and prefetch](architecture/recycling.md) distinguish reusable scrap,
detached bindings, temporary layout reuse and work still in preparation.

## Snapping

[Snap strategies](architecture/scrolling.md#snap-targets) derive the target and draw
limits from the same cell geometry so a settled position remains reachable.

## Scrolling to a position

A [smooth seek](architecture/scrolling.md#seeking-and-landing) estimates the route until
the destination appears, then lands using its measured bounds.

## Circular scrolling

A [circular window](architecture/scrolling.md#circular-windows) wraps inside the layout.
It defaults to `onScreen`. With snapping enabled, `parchment_alignCircularItems`
allows the configured alignment across the seam.

## ViewPager mode

[Paging](architecture/scrolling.md#pages) limits a gesture to one interval. A programmatic
seek can cross multiple pages.

## Touch

[Gesture routing](architecture/input.md) dispatches controller callbacks, arbitrates
child and parent scrolling and accounts for any remainder at the edge.

## Focus, D-pad, gamepad, and 10-foot input

[View navigation](architecture/input.md#focus-and-keys) uses layout bounds for focus
and alignment. [Compose focus](architecture/compose.md#focus-and-placement) remembers
item keys across changes to the visible window.

## Saved state

[View state](architecture/state.md) separates the layout anchor, selection, focus and
nested shelf history. [Compose restoration](architecture/compose.md#restoration) also
distinguishes initial data loading from a live clear.

## Where to look

- [Package boundaries, companion modules and tests](architecture/dependencies.md)
- [Adapter update contracts](ADAPTER_UPDATES.md)
- [Testing guide](TESTING.md) and [contribution rules](../CONTRIBUTING.md)
