// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ParchmentLazyHost
import mobi.parchment.compose.lazy.internal.layout.SectionDecorationRange
import mobi.parchment.compose.lazy.internal.layout.StickyHeaderEntry
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.layout.buildParentHeaderSlots
import mobi.parchment.compose.lazy.internal.layout.drawSectionDecorations

private const val HASH_MULTIPLIER = 31

/**
 * Progress-aware state exposed to top-level and 2-level nested sticky section headers in
 * [LazyParchmentList].
 *
 * [pinProgress] is `0f` while unpinned in normal flow and approaches `1f` while pinned.
 * [pushProgress] increases from `0f` to `1f` as an incoming section header pushes this header out.
 *
 * @param key stable identity of this header
 * @param index absolute header position in the collection
 * @param pinProgress fraction of the pin transition, from zero to one
 * @param parentHeaderIndex position of the parent header, or -1 when absent
 * @param childHeaderIndex position of the nested header, or -1 when absent
 * @param pushProgress fraction of the transition to the incoming header
 */
@Immutable
public class StickyHeaderState(
    public val key: Long,
    public val index: Int,
    public val pinProgress: Float,
    public val parentHeaderIndex: Int = -1,
    public val childHeaderIndex: Int = -1,
    public val pushProgress: Float = 0f,
) {
    /** Nesting level of this header (`0` for top-level, `1` for nested subsection headers). */
    public val level: Int
        get() = if (parentHeaderIndex >= 0 && parentHeaderIndex != index) 1 else 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StickyHeaderState) return false
        val idsMatch =
            key == other.key &&
                index == other.index &&
                parentHeaderIndex == other.parentHeaderIndex &&
                childHeaderIndex == other.childHeaderIndex
        return idsMatch && pinProgress == other.pinProgress && pushProgress == other.pushProgress
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = HASH_MULTIPLIER * result + index
        result = HASH_MULTIPLIER * result + pinProgress.numericHash()
        result = HASH_MULTIPLIER * result + parentHeaderIndex
        result = HASH_MULTIPLIER * result + childHeaderIndex
        result = HASH_MULTIPLIER * result + pushProgress.numericHash()
        return result
    }

    override fun toString(): String =
        "StickyHeaderState(key=$key, index=$index, level=$level, pinProgress=$pinProgress, pushProgress=$pushProgress)"
}

/**
 * Receiver scope for [LazyParchmentList] and [LazyParchmentShelf], adding 2-level progress-aware
 * sticky headers, section footers, and non-interactive section decorations on top of
 * [ParchmentPatternScope].
 */
@ParchmentScopeMarker
@Stable
public interface ParchmentListScope : ParchmentPatternScope {
    /**
     * Adds a top-level sticky header receiving live pin/push [StickyHeaderState].
     *
     * @param key stable item ID, or null to use its absolute position
     * @param contentType optional reuse category for compatible item content
     * @param content header content receiving the current pin and push progress
     */
    public fun stickyHeader(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
    )

    /**
     * Adds a nested subsection sticky header pinned beneath the active top-level header.
     *
     * @param key stable item ID, or null to use its absolute position
     * @param contentType optional reuse category for compatible item content
     * @param content header content receiving the current pin and push progress
     */
    public fun nestedStickyHeader(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
    )

    /**
     * Adds a non-sticky section footer item.
     *
     * @param key stable item ID, or null to use its absolute position
     * @param contentType optional reuse category for compatible item content
     * @param content footer content that scrolls with its section
     */
    public fun sectionFooter(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable ParchmentItemScope.() -> Unit,
    )

    /**
     * Registers silent background, overlay, or divider [decoration] slots for the current section.
     *
     * @param decoration drawing callbacks for the current section
     */
    public fun sectionDecoration(decoration: ParchmentSectionDecoration)

    /**
     * Declares a collapsible section. Apply the supplied modifier directly to the header's
     * clickable element so its label, button role and expansion state share one accessible node.
     *
     * @param sectionKey Unique stable key for the header.
     * @param expanded Whether to emit the body items.
     * @param stickyHeader Whether to pin the header at the leading edge.
     * @param header Renders the current expansion state using the supplied header modifier.
     * @param content List items to emit when expanded.
     */
    public fun expandableSection(
        sectionKey: Long,
        expanded: Boolean,
        stickyHeader: Boolean = false,
        header: @Composable ParchmentItemScope.(isExpanded: Boolean, headerModifier: Modifier) -> Unit,
        content: ParchmentListScope.() -> Unit,
    )
}

/**
 * Native Compose vertical list backed by Parchment's [ParchmentItemExtentProvider] / `ExtentSumEngine`,
 * 64-bit scroll engine, 2-level progress-aware sticky headers, section footers and silent
 * decorations, zero-jump top prepend anchoring, tail-follow, opt-in circular wrapping, and item
 * animations.
 *
 * @param modifier layout modifier applied to the list surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around list content
 * @param reverseLayout whether items are laid out and scrolled in reverse direction
 * @param spacing nonnegative gap in `Dp` between adjacent rows
 * @param extentProvider optional [ParchmentItemExtentProvider] supplying O(1) prefix or per-row estimates
 * @param followTailThreshold distance from tail within which tail appends stay pinned to bottom
 * @param circular whether the list wraps infinitely at both boundaries
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this list
 * @param overscrollEffect edge overscroll effect (suppressed when [circular] is `true`)
 * @param clipToPadding whether visible items are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across top prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a top prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed items, sticky headers, footers, and decorations
 */
@Composable
public fun LazyParchmentList(
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    extentProvider: ParchmentItemExtentProvider? = null,
    followTailThreshold: Dp = 0.dp,
    circular: Boolean = false,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentListScope.() -> Unit,
) {
    ParchmentListLayout(
        orientation = Orientation.Vertical,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        spacing = spacing,
        extentProvider = extentProvider,
        followTailThreshold = followTailThreshold,
        circular = circular,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = if (circular) null else overscrollEffect,
        clipToPadding = clipToPadding,
        prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend),
        content = content,
    )
}

/**
 * Native Compose horizontal shelf supporting LTR/RTL layout direction,
 * [ParchmentItemExtentProvider] jump/heal extents, zero-jump leading prepend anchoring, 64-bit
 * scrolling, opt-in circular wrapping, and item animations.
 *
 * @param modifier layout modifier applied to the shelf surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around shelf content
 * @param reverseLayout whether items are laid out and scrolled in reverse direction
 * @param spacing nonnegative gap in `Dp` between adjacent items
 * @param extentProvider optional [ParchmentItemExtentProvider] supplying O(1) prefix or per-item estimates
 * @param circular whether the shelf wraps infinitely at both boundaries
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this shelf
 * @param overscrollEffect edge overscroll effect (suppressed when [circular] is `true`)
 * @param clipToPadding whether visible items are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across leading prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a leading prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed items, sticky headers, footers, and decorations
 */
@Composable
public fun LazyParchmentShelf(
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    extentProvider: ParchmentItemExtentProvider? = null,
    circular: Boolean = false,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentListScope.() -> Unit,
) {
    ParchmentListLayout(
        orientation = Orientation.Horizontal,
        modifier = modifier.parchmentTvFocusGroup(),
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        spacing = spacing,
        extentProvider = extentProvider,
        followTailThreshold = 0.dp,
        circular = circular,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = if (circular) null else overscrollEffect,
        clipToPadding = clipToPadding,
        prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend),
        content = content,
    )
}

@Composable
@NonRestartableComposable
private fun ParchmentListLayout(
    orientation: Orientation,
    modifier: Modifier,
    state: ParchmentState,
    contentPadding: PaddingValues,
    reverseLayout: Boolean,
    spacing: Dp,
    extentProvider: ParchmentItemExtentProvider?,
    followTailThreshold: Dp,
    circular: Boolean,
    flingBehavior: FlingBehavior,
    userScrollEnabled: Boolean,
    overscrollEffect: OverscrollEffect?,
    clipToPadding: Boolean,
    prependOptions: PrependAnchorOptions,
    content: ParchmentListScope.() -> Unit,
) {
    require(spacing >= 0.dp) { "List spacing must be nonnegative." }
    require(followTailThreshold >= 0.dp) { "Follow-tail threshold must be nonnegative." }

    val density = LocalDensity.current
    val spacingPx = with(density) { spacing.roundToPx() }
    val followTailPx = with(density) { followTailThreshold.roundToPx() }
    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val latestContent = rememberUpdatedState(content)
    val stickyTracker = remember(state) { StickyPinTracker() }
    val controller =
        remember(state, stickyTracker, graphicsContext) {
            val provider =
                derivedStateOf { ListItemProvider.collect(stickyTracker, state.pinnedItems, latestContent.value) }
            ListLayoutController(state, provider, stickyTracker, coroutineScope, graphicsContext)
        }
    val flags = ListLayoutFlags(reverseLayout, circular, prependOptions)
    val config = ListLayoutConfig(orientation, spacingPx, extentProvider, followTailPx, contentPadding, flags)
    controller.sync(config, clipToPadding, isInspection, isInspection || controller.reducedMotion)

    val stickyInsetProvider =
        remember(stickyTracker, circular) {
            if (circular) null else ({ stickyTracker.activePinnedInsetPx.toFloat() })
        }
    val scrollOptions =
        ScrollSurfaceOptions(
            orientation = orientation,
            reverseLayout = reverseLayout,
            flingBehavior = flingBehavior,
            userScrollEnabled = userScrollEnabled,
            overscrollEffect = overscrollEffect,
            clipToPadding = clipToPadding,
        )
    ParchmentLazyHost(
        state = state,
        controller = controller,
        modifier = modifier,
        contentPadding = contentPadding,
        scrollOptions = scrollOptions,
        leadingInsetPx = stickyInsetProvider,
        extraModifier = Modifier.parchmentListDecorations(state, controller),
    )
}

private fun Modifier.parchmentListDecorations(
    state: ParchmentState,
    controller: ListLayoutController,
): Modifier =
    drawWithContent {
        check(controller.animator.frameRevision >= 0)
        val decorations = controller.currentProvider.sectionDecorations
        val layoutInfo = if (decorations.isNotEmpty()) state.layoutInfo else null
        if (layoutInfo != null) {
            drawSectionDecorations(layoutInfo, decorations, backgroundPass = true)
        }
        drawContent()
        controller.animator.drawDisappearing(this)
        if (layoutInfo != null) {
            drawSectionDecorations(layoutInfo, decorations, backgroundPass = false)
        }
    }

internal class ListItemProvider(
    delegate: PatternItemProvider,
    @JvmField val stickyEntries: List<StickyHeaderEntry>,
    @JvmField val footerIndices: IntArray,
    @JvmField val sectionDecorations: List<SectionDecorationRange>,
    @JvmField val sections: Map<Long, IntRange?>?,
    @JvmField val parentHeaderSlots: IntArray = buildParentHeaderSlots(stickyEntries),
) : SnapshotItemProvider by delegate {
    companion object {
        fun collect(
            tracker: StickyPinTracker,
            pinnedItems: LazyLayoutPinnedItemList? = null,
            content: ParchmentListScope.() -> Unit,
        ): ListItemProvider {
            val inner = PatternContentCollector()
            val stickyList = ArrayList<StickyHeaderEntry>()
            val footerList = ArrayList<Int>()
            val decorationStarts = ArrayList<Pair<Int, ParchmentSectionDecoration>>()
            val scope = ListCollectorScope(inner, tracker, stickyList, footerList, decorationStarts)
            scope.content()
            val built = inner.build(pinnedItems)
            val footers = IntArray(footerList.size) { footerList[it] }
            val decorations = buildDecorationRanges(decorationStarts, built.itemCount)
            return ListItemProvider(built, stickyList, footers, decorations, scope.sections)
        }

        private fun buildDecorationRanges(
            starts: List<Pair<Int, ParchmentSectionDecoration>>,
            totalItems: Int,
        ): List<SectionDecorationRange> {
            if (starts.isEmpty() || totalItems <= 0) return emptyList()
            val result = ArrayList<SectionDecorationRange>(starts.size)
            for (slot in starts.indices) {
                val (start, decoration) = starts[slot]
                val nextStart = if (slot + 1 < starts.size) starts[slot + 1].first else totalItems
                val end = (nextStart - 1).coerceAtMost(totalItems - 1)
                if (start <= end) {
                    result.add(SectionDecorationRange(start, end, decoration))
                }
            }
            return result
        }
    }
}

internal class ListCollectorScope(
    private val inner: PatternContentCollector,
    private val tracker: StickyPinTracker,
    private val stickyList: MutableList<StickyHeaderEntry>,
    private val footerList: MutableList<Int>,
    private val decorationStarts: MutableList<Pair<Int, ParchmentSectionDecoration>>,
) : ParchmentListScope,
    ParchmentPatternScope by inner {
    var sections: MutableMap<Long, IntRange?>? = null
        private set

    override fun expandableSection(
        sectionKey: Long,
        expanded: Boolean,
        stickyHeader: Boolean,
        header: @Composable ParchmentItemScope.(Boolean, Modifier) -> Unit,
        content: ParchmentListScope.() -> Unit,
    ) {
        val slot: @Composable ParchmentItemScope.() -> Unit = {
            header(expanded, Modifier.accordionHeaderSemantics(expanded))
        }
        if (stickyHeader) {
            stickyHeader(key = sectionKey) { slot() }
        } else {
            item(key = sectionKey, content = slot)
        }
        val ranges = sections ?: LinkedHashMap<Long, IntRange?>().also { sections = it }
        val start = inner.currentCount
        if (expanded) content()
        ranges[sectionKey] = if (expanded) start until inner.currentCount else null
    }

    override fun stickyHeader(
        key: Long?,
        contentType: Any?,
        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
    ) = addSticky(level = 0, key = key, contentType = contentType, content = content)

    override fun nestedStickyHeader(
        key: Long?,
        contentType: Any?,
        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
    ) = addSticky(level = 1, key = key, contentType = contentType, content = content)

    override fun sectionFooter(
        key: Long?,
        contentType: Any?,
        content: @Composable ParchmentItemScope.() -> Unit,
    ) {
        val position = inner.currentCount
        footerList.add(position)
        inner.item(key = key, contentType = contentType, content = content)
    }

    override fun sectionDecoration(decoration: ParchmentSectionDecoration) {
        decorationStarts.add(inner.currentCount to decoration)
    }

    private fun addSticky(
        level: Int,
        key: Long?,
        contentType: Any?,
        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
    ) {
        val position = inner.currentCount
        val resolvedKey = key ?: position.toLong()
        stickyList.add(StickyHeaderEntry(position, level = level))
        inner.item(key = key, contentType = contentType) {
            content(tracker.stateFor(position, resolvedKey, level = level))
        }
    }
}
