# Row ownership and prefetch

[Architecture](../ARCHITECTURE.md) · [Adapter contracts](../ADAPTER_UPDATES.md) · [State](state.md)

## Obtaining a row

[`AdapterViewManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewManager.java) records each entry's position, type, measurement, binding
generation and optional stable ID. [`AdapterBindingStrategy`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterBindingStrategy.java) captures the adapter's
capabilities. Application callbacks can replace that adapter. After a callback,
the recycler checks that the work still belongs to the current generation.

[`AdapterViewObtainCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewObtainCoordinator.java) looks for a usable entry in this order.

1. A surviving binding set aside for the current update.
2. A measured jump target.
3. A detached binding in the position cache.
4. Partial work from the preparation pipeline.
5. Compatible unbound scrap, including an optional shared pool, or a fresh view.

The first three paths can avoid a new bind. [`RowMeasureCache`](../../library/src/main/java/mobi/parchment/widget/adapterview/RowMeasureCache.java) checks the measure
specs and layout requests. [`AttachmentMeasurer`](../../library/src/main/java/mobi/parchment/widget/adapterview/AttachmentMeasurer.java) handles deferred measurement when
the child needs its host context, including RTL attachment. A list can measure
a clipped row while it is detached to decide whether it enters the viewport.
A row that now falls short stays off screen. When a cached row returns in
the opposite direction, the list measures it once on the host. This lets
the row or a child change size during attachment or direction resolution.
For a clipped return that means two measurements, one before attachment and
one after. A fully visible return needs only the latter.
For unbound rows the adapter still controls the final View returned by `getView`.

[`ScrapPoolRegistry`](../../library/src/main/java/mobi/parchment/widget/adapterview/ScrapPoolRegistry.java) keeps unbound rows by type, with a default limit of five per
type. `IGNORE_ITEM_VIEW_TYPE` bypasses ordinary pooling. `swapAdapter` can preserve
compatible detached scrap if both adapters agree on view types and hierarchy.
A donor from [`SharedRowPool`](../../library/src/main/java/mobi/parchment/widget/adapterview/SharedRowPool.java) retains its pool ownership through binding and
retirement.

## Layout reuse

[`BoundAndUpdateCache`](../../library/src/main/java/mobi/parchment/widget/adapterview/BoundAndUpdateCache.java) manages temporary entries for structural changes, overlapping
jumps and adaptive grid reflow. When identity, view type and content survive, layout
can detach and reattach the same View without breaking window attachment. The next
layout can also borrow this binding to measure wrapped breadth.

Finalize unused temporary children before releasing or repurposing them. A focused
exit, a transient row and a row being reused for another item need separate handling.
[`RemovalReason`](../../library/src/main/java/mobi/parchment/widget/adapterview/RemovalReason.java) distinguishes removal paths. A lane reflow may return surviving
unused rows to the bound cache, so reversing a resize can reuse them.

When a cached row contains a nested shelf, [`ParentBoundCachePreserver`](../../library/src/main/java/mobi/parchment/widget/adapterview/ParentBoundCachePreserver.java) tracks the
inner window. A matching prepared snapshot can reattach preserved children. An
invalidated or evicted parent tears that window down. See [`AdaptiveGridReflowTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/AdaptiveGridReflowTest.java)
and [`NestedShelfPoolContinuityTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/NestedShelfPoolContinuityTest.java).

## Bound cache

[`BoundViewCache`](../../library/src/main/java/mobi/parchment/widget/adapterview/BoundViewCache.java) keeps detached bindings for likely reuse. A small probation queue
takes cold arrivals. A hit in the 64-entry ghost history can promote a returning
position directly to the main queue. Ordinary hits raise a saturating two-bit
frequency counter. First display of a prefetched entry clears its prefetch flag
without treating a sequential scan as repeated demand.

Eviction considers viewport bounds, direction, circular distance, fast motion and
the predicted landing zone. During fill, temporary headroom protects bindings being
claimed by incoming cells. Read-only victim queries let prefetch estimate the cost
of admitting a new row before it evicts anything.

An incremental update remaps surviving bindings and unchanged ghost positions.
A full refresh or adapter swap clears the position history. See [`BoundViewCacheTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/BoundViewCacheTest.java)
and [`ExtentSumEngineAndBoundCacheFuzzTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ExtentSumEngineAndBoundCacheFuzzTest.java).

## Deadlines and prediction

[`CollectionPrefetchCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionPrefetchCoordinator.java) combines working-range observation, thermal limits
and the current motion. [`LayoutPrefetchCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutPrefetchCoordinator.java) translates projected distances
into candidates using layout geometry. [`ScrollTrajectoryPredictor`](../../library/src/main/java/mobi/parchment/widget/adapterview/ScrollTrajectoryPredictor.java) uses recent drag
samples and, during settlement, can query the physics curve without advancing it.

A drag needs sustained direction before speculation begins. A reversal must clear
hysteresis so a one-pixel wobble does not cancel the queue. During a fling, compare
entry and exit times against remaining preparation costs. Skip rows that will
already have left by the time work completes. Favor urgent reachable rows, landing
targets, other display candidates and then worker-only preload.

[`WorkingRangeTracker`](../../library/src/main/java/mobi/parchment/widget/adapterview/WorkingRangeTracker.java) reports snapshots and enter/exit changes. Display, preload
and trailing ranges can shrink under thermal pressure. Passively paired collections
receive [predictions from the foreground](parallax.md#passive-window).

[`AdjacentPrefetch`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdjacentPrefetch.java) gives active hosts on a looper turns after traversal. The scheduler
subtracts a render margin from the interval estimate and any available frame deadline.
It can reuse the current VSYNC timeline. Stage cost estimates are maintained by type
and updated from observed times. Work can pause between stages.

| Stage in [`PreparedRowPipeline`](../../library/src/main/java/mobi/parchment/widget/adapterview/PreparedRowPipeline.java) | Work |
|---|---|
| S0 | Prepare data on a worker through `StagedAdapter` or `ItemPreparations` |
| S1 | Obtain or create a typed View when the adapter supports separate creation |
| S2 | Bind the prepared data or run the legacy `Adapter.getView` path |
| S3 | Measure and admit the binding to the position cache |
| S4 | Optionally warm a display list on API 29+ at nominal thermal load |

A foreground request arriving early can take the prepared payload, created View
or bound View. [`PreparedJobPool`](../../library/src/main/java/mobi/parchment/widget/adapterview/PreparedJobPool.java) tracks outstanding work and rejects obsolete
results. [`AsyncPoolWarmer`](../../library/src/main/java/mobi/parchment/widget/adapterview/AsyncPoolWarmer.java) is a separate opt-in path for creating eligible typed
scrap off the UI thread. See [`StagedAdapterAndPreparedRowJobTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/StagedAdapterAndPreparedRowJobTest.java),
[`WorkingRangeAndParallaxPrefetchTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/WorkingRangeAndParallaxPrefetchTest.java) and [`AsyncPoolWarmerTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/AsyncPoolWarmerTest.java).

## Generated factories

The optional [layout compiler](../../layout-compiler/README.md) produces Java
`TypedViewFactory` implementations for row creation. [`AndroidVariantRegistrar`](../../layout-compiler/src/main/java/mobi/parchment/layoutcompiler/AndroidVariantRegistrar.java)
wires generated sources to the Android variant. [`LayoutBatchCompiler`](../../layout-compiler/src/main/java/mobi/parchment/layoutcompiler/LayoutBatchCompiler.java) handles the
batch. XML parsing and expansion are independent of Gradle.

[`IncludeExpander`](../../layout-compiler/src/main/java/mobi/parchment/layoutcompiler/IncludeExpander.java) resolves includes and merges. `AndroidAttributeTables` and
`ValueParser` classify and parse values. `WidgetAttributeEmitters` and
`RuntimeHelperTemplates` emit constructors, properties and helpers for runtime
theme and density resolution. Strict mode rejects unsupported input. Optional
inflater fallback covers eligible layouts, including resource overrides. Malformed
XML, forbidden document types and include cycles still fail the build.
See [`LayoutCompilerArchitectureRulesTest`](../../layout-compiler/src/test/java/mobi/parchment/layoutcompiler/LayoutCompilerArchitectureRulesTest.java).
