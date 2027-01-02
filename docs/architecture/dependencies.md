# Dependencies and ownership

[Architecture](../ARCHITECTURE.md)

The [root build](../../settings.gradle.kts) contains the Android View library, RecyclerView
bridge, ADPF companion, BOM, sample and benchmark. It includes the compiler and lint builds.
The [standalone Compose build](../../examples/compose/settings.gradle.kts) maps
`:parchment-compose`, `:parchment-compose-native` and `:parchment-coroutines` to their
source directories and substitutes local projects for the core and RecyclerView coordinates.
Both builds read the [version catalog](../../gradle/libs.versions.toml).

## Shared engines

The [core AAR](../../library/build.gradle.kts) has no external runtime dependencies.
Its View code uses the Android framework. Its [`mobi.parchment.engine` package](../../library/src/main/java/mobi/parchment/engine)
uses Java and compile-only annotations. The dependency points from each host to the
engines. An engine takes geometry, primitive values or callbacks and leaves binding,
Android events and drawing to the host.

| Engine | Responsibility |
|---|---|
| [`ExtentSumEngine`](../../library/src/main/java/mobi/parchment/engine/ExtentSumEngine.java) | Prefix extents, indexed offsets and edits to runs of row sizes |
| [`GridSpanEngine`](../../library/src/main/java/mobi/parchment/engine/GridSpanEngine.java) | Grouping items with variable lane spans |
| [`PatternViewportEngine`](../../library/src/main/java/mobi/parchment/engine/PatternViewportEngine.java) | Repeated group geometry, chapter ranges and visible tiles |
| [`SpatialIndexEngine`](../../library/src/main/java/mobi/parchment/engine/SpatialIndexEngine.java) | Masonry and justified placement and intersection queries |
| [`CarouselEngine`](../../library/src/main/java/mobi/parchment/engine/CarouselEngine.java) | Card positions, masks and focal offsets |
| [`ScrollPhysicsEngine`](../../library/src/main/java/mobi/parchment/engine/ScrollPhysicsEngine.java) | Time-based motion and trajectory calculations |
| [`ParallaxProjectionEngine`](../../library/src/main/java/mobi/parchment/engine/ParallaxProjectionEngine.java) | Mapping a foreground anchor to a background scene and offset |

The engine entry points use `@RestrictTo(LIBRARY_GROUP)`. Public visibility lets
sibling artifacts call them. Applications use the host APIs. Keep new shared calculations
here so the hosts agree about rounding, sparse geometry and boundaries. Keep platform
resources, view hierarchies and Compose state in their respective modules.

Native Compose patterns compare the remaining distance to a circular seam
in 64-bit coordinates. Only an actual overlap requires a second tile query.
Pattern and spatial layouts reserve enough coordinate range for padding,
axis reversal and child bounds when placing faraway focus pins. Their full
scroll distance stays available for navigation.

A grid search uses the caller's item count even if the engine has packed more
items. The pixel calculations keep the requested lane count and reduce spacing
to leave one pixel per lane where possible. When lanes outnumber pixels, the
remaining lanes share the final pixel. The configured spacing stays available
for layout comparisons. For a separating vertical hinge, the native Compose
grid resolves the split before packing the bands. It maps physical pane policies
to logical lane order, retains the split in the geometry cache and sizes each
pane independently.

For an empty masonry viewport, the nearest anchor can be in any occupied
column. The engine compares the last end before the gap across all columns
with the first start after it. Equal distances favor the preceding item.

The sparse extent index keeps one pending position shift on each tree node.
An insertion changes the keys of at most one boundary leaf. Later branches move
as units. Each node exposes its shifted maximum to the parent and keeps its own
children in local coordinates until the next structural edit. Queries subtract
each pending shift on descent. Positions past the integer limit are discarded
before the shift.

## View contracts

[`AbstractAdapterView`](../../library/src/main/java/mobi/parchment/widget/adapterview/AbstractAdapterView.java) is the Android `AdapterView` subclass. [`AdapterViewInitializer`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewInitializer.java)
bundles its layout manager, recycler, gesture detector, animation listener and divider.
A manager owns the list of cells. Its host owns the child hierarchy.

- [`AdapterViewHandler`](../../library/src/main/java/mobi/parchment/widget/adapterview/AdapterViewHandler.java) exposes child attachment, removal and padding.
- [`CollectionHostPort`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionHostPort.java) adapts the host to [`LayoutHostPort`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutHostPort.java), [`ChildOffsetObserver`](../../library/src/main/java/mobi/parchment/widget/adapterview/ChildOffsetObserver.java)
  and [`ChildCacheLifecycleHook`](../../library/src/main/java/mobi/parchment/widget/adapterview/ChildCacheLifecycleHook.java). Layout code can ask for a detach, invalidate a passive
  scene or bracket a child offset without casting its `ViewGroup` to the host.
- [`CollectionHostExtension`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionHostExtension.java) registers optional controllers by capability and priority.
  A bit mask skips unused callbacks. Dispatch takes a snapshot of registrations.
  Removing one clears its active bits immediately, even if it reattaches in the same
  callback. A new registration joins the next dispatch. [Input](input.md) describes
  touch priority and cancellation.
- [`HostLifecycleHub`](../../library/src/main/java/mobi/parchment/widget/adapterview/HostLifecycleHub.java) defines events such as detach, stop and reflow. The extension
  registry passes the event code directly. Child and update callbacks take typed
  arguments so nested callbacks cannot overwrite each other's payload.
- [`SystemEnvironmentHub`](../../library/src/main/java/mobi/parchment/widget/adapterview/SystemEnvironmentHub.java) caches motion preference, accessibility and display signals
  and owns the subscriptions used by host controllers.

[`PackageBoundaryAndCorePurityRulesTest`](../../library/src/test/architecture/java/mobi/parchment/widget/adapterview/PackageBoundaryAndCorePurityRulesTest.java) checks the Java implementation graph for
cycles, parent-to-child imports and host downcasts. It identifies the published types
in `SectionAdapter`, `MasonryLayoutManager`, `SpatialLayoutManager` and
`SnapStrategyFactory` individually. Other references in those files still count.
The same suite checks the [Native Compose package graph](compose.md#lazy-layouts).
[`EngineSpiAllocationAndContractTest`](../../library/src/test/java/mobi/parchment/engine/EngineSpiAllocationAndContractTest.java) and [`HotPathAllocationLawsTest`](../../library/src/test/architecture/java/mobi/parchment/widget/adapterview/HotPathAllocationLawsTest.java) exercise specific
hot paths on the JVM. [Device tests](../TESTING.md) cover framework behavior.

## RecyclerView

[`PatternLayoutManager`](../../recyclerview/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/PatternLayoutManager.java) uses the shared pattern engine for a finite layout.
RecyclerView owns the adapter, holders, update delivery and item animations.
`PatternSectionIndexCache` keeps the section geometry for each layout snapshot.
`PatternGroupUnits` gathers visible tiles and `PatternPrefetchPlanner` selects
additional positions. Focus navigation, memory and accessibility live in the
[bridge helpers](../../recyclerview/src/main/java/mobi/parchment/recyclerview/internal).
A restored policy anchor survives an empty layout while the first data is pending.
Clearing an already populated collection can discard its previous anchor.

[`PatternSnapHelper`](../../recyclerview/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/PatternSnapHelper.java) queries group bounds. [`RecyclerParallaxView`](../../recyclerview/src/main/java/mobi/parchment/widget/adapterview/RecyclerParallaxView.java) reads the
committed pose for [background projection](parallax.md). The published bridge types
retain their existing packages. See [RecyclerView support](../../recyclerview/README.md)
and [`PatternLayoutManagerChaosSoakTest`](../../recyclerview/src/test/java/mobi/parchment/recyclerview/PatternLayoutManagerChaosSoakTest.java).

## Other companions

- [Compose](compose.md) has two paths. The wrapper mounts a View and the native
  layouts use the same geometry engines with Compose measurement and placement.
- [Coroutines](../../coroutines/README.md) adapts View callbacks and completion
  receipts. [`ViewportFlow`](../../coroutines/src/main/java/mobi/parchment/coroutines/ViewportFlow.kt) and [`WorkingRangeFlow`](../../coroutines/src/main/java/mobi/parchment/coroutines/WorkingRangeFlow.kt) conflate snapshots. Ordered
  working-range events have an unbounded no-argument form and a bounded overload
  with an explicit drop policy. Closing the collector removes its subscription.
- [ADPF](../../adpf/README.md) owns JNI and platform hint sessions. A core host
  accepts an optional `WorkloadHintSink`. See [frame policy](frames.md#display-and-workload-policy).
- The [layout compiler](recycling.md#generated-factories) generates Java factories
  at build time. The [lint checks](../../lint/README.md) ship inside the Android
  libraries. Neither adds an application runtime library.
- The [BOM](../../bom/build.gradle.kts) constrains seven artifact versions.
  Importing it leaves the choice of libraries to the application.
