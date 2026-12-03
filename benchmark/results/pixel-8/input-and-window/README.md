# Pixel 8 scrolling, updates and repeated jumps

Parchment matched RecyclerView's first-drag distance in the 47 ms system-input control. Its built-in layouts avoid work on unchanged portions of the viewport and carry compatible rows through finite structural edits. The end-to-end result depends on the workload and on when the input reaches the application.

The before revision is `7261291`. After the physical captures, `3fb0069` corrected standalone fractional movement and `ea21cfe` preserved nested travel across zero. The release AAR SHA-256 is `51e9237bc48453f57e60a1941b558e91e18cf14d6ffed33f71b41636a69a1e15`. The first integrated release matrix used `034d971` (AAR SHA-256 `4deee4baf6000b45b73d84393f69d9ac50590216d1314c2c70c0b09644f1e17e`). All physical results here were collected on one Pixel 8, Android API 37, with a reported application display rate of 120 Hz. An independent instrumentation thread injected some of the gestures. The gesture presentation timings end at the compositor. The final signed-coordinate changes were tested on emulators after the Pixel was returned. [Emulator release verification](../../emulator-input-and-window/README.md)

## Results by workload

| What was measured | Parchment before | Parchment after | RecyclerView 1.4.0 |
| --- | ---: | ---: | ---: |
| List drag, widget dispatch to actual changed presentation, median | 40.47 ms | 32.59 ms | 32.42 ms in candidate control |
| List reversal, same measurement | 40.64 ms | 32.54 ms | about 32.6 ms |
| Nested carousel reversal, same measurement | 40.57 ms | 32.51 ms | about 32.6 ms |
| Finite two-column grid, 48,000 px scroll, median UI-thread CPU | 0.893 ms, 6 binds | 0.867 ms, 6 binds | 89.191 ms, 1,200 binds with stock GridLayoutManager. The optional Parchment pattern layout on RecyclerView took 0.745 ms and 6 binds. |
| Revisited styled layout with a six-entry content cache, median text work per card | 0.625 ms with cache off | 0.025 ms with cache on | 0.710 → 0.027 ms |

The drag and reversal rows compare identical frame-driven widget gestures on the frozen phase candidate. Independent system-injected input uses a different clock and delivery path. Text caching is a separate adapter option on both engines. It removed 14 of 20 layout builds and preserved pixels and accessibility labels. Median time to display a revisited page remained around 32.5 ms. The observed CPU savings leave more time for other work on that frame. On the integrated matrix candidate, independent 4 ms input produced 5–8 app-delivered changes for 17 injected moves. All four arms took approximately 33 ms from the last delivered change to the first displayed final offset. The deterministic fractional replay then isolated a remaining distance loss: twenty 0.6 px moves advanced Parchment 10 px and RecyclerView 12 px. The correction calculates movement from successive rounded pointer positions, preserving cumulative travel across single-pointer moves. [Pixel input and view-budget controls](final-controls.md)

The release matrix includes smooth scrolling, reversals, flings, updates and jumps for lists and carousels. It records both operation counts and window-frame percentiles. Native tests verify on both engines that the same visible row can request a new width, draw changed content before centering and finish centered. [Ten-workload release matrix and finite geometry](geometry-and-scroll.md) · [Per-frame input, text and payload comparisons](phases.md)

### Remaining gaps

In the Pixel 8 list jump at `034d971`, median window-frame P95 was **7.08 ms** for Parchment and **6.63 ms** for RecyclerView. The baseline pair was 10.34 / 7.79 ms. Both engines bound 100 rows in the integrated run. For list reversal Parchment bound two rows against RecyclerView's three, yet frame P95 was 4.95 / 4.26 ms. Those are the next two cases to profile in a consuming app with representative row layouts. The repeated-jump traces already separate selection, text construction, traversal, GPU and presentation. Any further change to selection or row attachment should improve the measured phase while keeping live resize, focus and accessibility behavior.

Stock GridLayoutManager also took less CPU for some short grid motions. A three-pixel interior move took 0.059 ms in Parchment and 0.043 ms in stock. Parchment's much larger advantage on the 48,000 px operation came from seeking directly to the destination and binding only six rows. That advantage was already present on the baseline.

For repeated styled pages, choose the cache according to which resource is expensive. A six-entry adapter cache avoids rebuilding immutable text for the six distinct cards in this fixture. The cache key includes content revision, available width and style. If retaining complete views is affordable, the equal item-view budget experiment measures how it changes binds and creations. Pages with different content or widths can produce different hit rates. [Styled-layout crossover](phases.md) · [Equal view-cache budgets](final-controls.md)

For list reversal, the candidate already does fewer binds than RecyclerView. Isolate the layout, drawing and presentation stages before investing in another binding optimization. For finite grids, the remaining UI-thread CPU difference on the measured three-pixel move was 0.016 ms. The corresponding 48,000 px move saved about 88 ms by skipping intervening tiles. These measurements favor direct geometry and prepared row content as architectural investments. The experiments did not compare Kotlin, JNI or an alternative renderer.

## Where the change takes effect

| Cost | Before | After | Regression evidence |
| --- | --- | --- | --- |
| Movement during an owned drag | Queued until an animation callback | Applied during input dispatch. The independent 47 ms control finished at 102 px, the same as RecyclerView, versus 123 px before. | Standalone horizontal and vertical movement, same-axis parent consumption, cancellation, resize and proportional scrolling |
| Pattern scrolling within fixed membership | 62 visibility searches over 62 one-pixel forward and reverse moves | Zero searches inside the interval, then one at its next boundary | Irregular groups, circular seams, focus, selection, animation, geometry and sparse content updates |
| Local list or grid content edit | Scanned the attached row map for a visible change | Directly visits the intersection between the changed range and the drawn window | Offscreen updates, section offsets, circular seams, row replacement, changed size and reordered drawing order |
| Structural row reuse | Rebound unchanged rows after an in-window edit | A visible move reuses the same row with zero binds. A coalesced insert and removal binds only the new row. | Focus, selection, adapter replacement during callbacks, transient state and wrap-content sizing |
| Prefetch and composition | A speculative bind could allocate before evicting a suitable row. One active host could take all four tight-deadline turns. | Reuses a compatible eviction donor. Two continuously active hosts split four turns 2–2, with zero work for an idle third host. AndroidX pattern layouts report bounded candidates to GapWorker. | Deadline and type guards, multiple hosts, shared AndroidX pool, partial groups and direction changes |

Existing section constructors retain their behavior. Callers can opt into explicitly shared compatible view types and persistent isolated section IDs. The isolated mode uses a stable nonnegative section key and signed 32-bit child IDs. Other stable-ID modes continue to accept 64-bit IDs. Indexed child adapters can answer restore lookups without scanning unrelated rows. [Adapter contracts](../../../../docs/ADAPTER_UPDATES.md)

## Reproduction

The phase comparison includes a frozen intermediate AAR so the touch and text experiments can be repeated byte-for-byte at the APK-entry level. Each matrix and input-control report identifies its production AAR. The repeated captures test changes to integer touch movement and then fractional touch movement. Compare rows within an experiment. Window-frame P95, synchronous operation CPU time and input-to-compositor presentation time measure different parts of the interaction. [Phase methodology](../../../phase-trace/README.md) · [AndroidX RecyclerView 1.4.0 sources](https://dl.google.com/dl/android/maven2/androidx/recyclerview/recyclerview/1.4.0/recyclerview-1.4.0-sources.jar) · [Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline)
