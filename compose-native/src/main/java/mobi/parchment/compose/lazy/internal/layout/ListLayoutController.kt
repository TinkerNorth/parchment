// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.IndexedExtentSource
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.compose.lazy.internal.focus.AccordionFocusHandoff
import mobi.parchment.compose.lazy.internal.focus.FocusNav

internal class ListLayoutController(
    state: ParchmentState,
    private val providerState: State<ListItemProvider>,
    private val stickyTracker: StickyPinTracker,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext),
    IndexedExtentSource {
    private var config: ListLayoutConfig? = null
    private var clipToPadding: Boolean = false
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private val extentCache = ListExtentCache()
    private val accordion = AccordionFocusHandoff()
    private val tail = ListTailHistory()
    private var circularInitialized: Boolean = false
    private var pinToTailOnHeal: Boolean = false
    private var pendingSilentShift: Long = 0L
    private var pendingAnchorPos: Int = -1
    private var lastMeasureCommandGeneration: Int = 0
    private var lastFirstMeasured: Int = -1
    private val windowSize = ScrollWindowSize()

    // The last position and the end used to decide whether to follow an append
    // must both use the same estimates.
    internal var lastMeasuredOffset: Long?
        get() = lastScrollOffset
        set(value) {
            lastScrollOffset = value
            tail.previousMaxScroll = state.scrollEngine.maximum
        }

    internal val currentExtentSurface: ListExtentSurface?
        get() = extentCache.current

    val currentProvider: ListItemProvider
        get() = providerState.value

    override val needsRemeasure: Boolean
        get() =
            super.needsRemeasure ||
                state.candidateOverscanPx != windowSize.overscan ||
                extentCache.generationChanged()

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val activeSnapshot: ParchmentSnapshot
        get() = currentProvider

    override val orientation: Orientation
        get() = config?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override fun onFocusedItemRemoved() {
        if (state.targetResolver === this) accordion.captureCollapse(currentProvider, state.focusMemory)
    }

    override fun isHeading(index: Int): Boolean {
        val headers = currentProvider.stickyEntries
        return headers.binarySearchBy(index) { it.position } >= 0
    }

    override val isCircular: Boolean
        get() = config?.circular == true && currentProvider.itemCount > 1

    override val circularPeriod: Long
        get() {
            val cfg = config ?: return 0L
            val surface = extentCache.current ?: return 0L
            val valid = isCircular && surface.itemCount == currentProvider.itemCount
            return if (valid) cfg.circularPeriod(surface) else 0L
        }

    override val itemSpacingPx: Int
        get() = config?.spacingPx ?: 0

    override fun estimatedItemExtent(index: Int): Int? {
        val surface = extentCache.current ?: return null
        return if (index in 0 until surface.itemCount) readWithCurrentBounds(surface) { extentOf(index) } else null
    }

    fun sync(
        nextConfig: ListLayoutConfig,
        clip: Boolean,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        val prevConfig = config
        val prevClip = clipToPadding
        val prevInspection = isInspection
        if (prevConfig?.circular != nextConfig.circular) {
            wrapTracker.clear()
        }
        config = nextConfig
        clipToPadding = clip
        isInspection = inspection
        animationsDisabled = disableAnimations
        val changed =
            prevConfig != null &&
                (!prevConfig.matchesLayout(nextConfig) || prevClip != clip || prevInspection != inspection)
        if (changed) {
            layoutConfigVersion++
        }
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = extentCache.current
        val currentConfig = config
        return if (current == null || currentConfig == null) {
            null
        } else if (current.itemCount == 0) {
            0L
        } else {
            val bounded = index.coerceIn(0, current.itemCount - 1)
            val target = readWithCurrentBounds(current) { startOf(bounded) } + edgeFromPadding.toLong()
            if (currentConfig.circular && current.itemCount > 1) {
                val period = currentConfig.circularPeriod(current)
                CircularVirtualSpace.nearestCircularOffset(
                    state.scrollEngine.offset,
                    period,
                    target,
                    state.scrollEngine.maximum,
                )
            } else {
                target.coerceIn(0L, state.scrollEngine.maximum)
            }
        }
    }

    override fun canScrollToIndex(position: Int): Boolean {
        if (extentCache.current == null) return false
        return super.canScrollToIndex(position)
    }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val visible = state.layoutInfo.visibleItemsInfo
        val count = currentProvider.itemCount
        if (visible.isEmpty() || count <= 0) return null
        val circular = config?.circular == true && count > 1
        val baseIndex =
            if (forward) {
                visible.last().index
            } else if (lastFirstMeasured >= 0) {
                lastFirstMeasured
            } else {
                visible.first().index
            }
        return searchLinearBeyondBounds(forward, maxSteps, baseIndex, circular, block)
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        accordion.prepare(provider, state.focusMemory)
        val viewportSize = LayoutPlacementCore.resolveViewportSize(this, constraints, isInspection)
        val vertical = currentConfig.orientation == Orientation.Vertical
        val padding =
            LayoutPlacementCore.resolveContentPadding(
                this,
                currentConfig.contentPadding,
                currentConfig.orientation,
                layoutDirection,
                currentConfig.reverseLayout,
            )
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        if (!prepareMeasure(provider, viewportSize, padding, animationsDisabled, boundedChildMain = false)) {
            pinToTailOnHeal = false
            lastFirstMeasured = -1
            stickyTracker.clearParent()
            stickyTracker.clearChild()
            if (provider.itemCount == 0) {
                extentCache.clear()
                circularInitialized = false
                tail.reset()
            }
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val breadth = viewportCross - padding.crossTotalPx
        val pending = state.pendingTarget
        val surface = ensureExtentSurface(currentConfig, provider, viewportMain, breadth, padding)
        val childConstraints =
            if (vertical) {
                Constraints(minWidth = breadth, maxWidth = breadth, minHeight = 0, maxHeight = Constraints.Infinity)
            } else {
                Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = breadth, maxHeight = breadth)
            }
        val pass = ListMeasurePass(currentConfig, provider, surface, childConstraints, viewportSize, padding)
        val jump = pending?.index ?: state.pendingJumpIndex
        if (jump >= 0 && !isCircular) {
            val offset = pending?.scrollOffset ?: state.pendingJumpScrollOffset
            pass.prepareJump(this, state, clipToPadding, jump.coerceAtMost(provider.itemCount - 1), offset.toLong())
        } else if (pinToTailOnHeal) {
            // Measure back from the end before short appended rows can leave a gap above them.
            pass.prepareJump(this, state, clipToPadding, provider.itemCount - 1, Int.MAX_VALUE.toLong())
        } else if (pendingAnchorPos >= 0) {
            // The saved key can move. Only its resolved position and signed edge survive a rebuild.
            val edge = state.anchor?.edgeFromPadding ?: 0
            val before = state.scrollEngine.offset
            pass.prepareJump(this, state, clipToPadding, pendingAnchorPos, -edge.toLong())
            pendingSilentShift += state.scrollEngine.offset - before
        }
        pass.animations = animator.frame
        return measureVisibleRows(pass)
    }

    private fun ensureExtentSurface(
        currentConfig: ListLayoutConfig,
        provider: ListItemProvider,
        viewportMain: Int,
        breadth: Int,
        padding: ResolvedContentPadding,
    ): ListExtentSurface {
        val previousOffset = state.scrollEngine.offset
        val previousAnchor = state.anchor
        val resolved = extentCache.resolve(currentConfig, provider, breadth, previousAnchor).forRestore(state)
        val surface = checkNotNull(extentCache.current)
        val contentViewport = viewportMain - padding.beforePx - padding.afterPx
        val wasNearTail =
            (!state.restoringPosition || state.predictingPosition) &&
                tail.shouldFollow(state, currentConfig, provider.itemCount, resolved.mode, contentViewport)
        pinToTailOnHeal = wasNearTail
        val effectiveCircular = currentConfig.circular && provider.itemCount > 1
        val maxScroll =
            if (effectiveCircular) {
                CircularVirtualSpace.circularVirtualMaxScroll(currentConfig.circularPeriod(surface))
            } else {
                val contentSpan = surface.totalContentExtent() + padding.beforePx + padding.afterPx
                (contentSpan - viewportMain).coerceAtLeast(0L)
            }
        state.scrollEngine.updateBounds(maxScroll)
        // Bounds can clamp the old offset before anchor restoration records its own correction.
        val boundsShift = if (circularInitialized || !resolved.isReusable) scrollOffset - previousOffset else 0L
        if (effectiveCircular) {
            val period = currentConfig.circularPeriod(surface)
            val preserveOffset = circularInitialized && resolved.mode == ExtentReuseMode.UNCHANGED
            val before = state.scrollEngine.offset
            circularInitialized = restoreCircularListOffset(state, provider, surface, period, preserveOffset)
            pendingSilentShift = if (preserveOffset) 0L else state.scrollEngine.offset - before
            pendingAnchorPos = -1
        } else {
            val restoreContext =
                ListOffsetRestoreContext(
                    resolveResult = resolved.forFiniteLayout(circularInitialized),
                    previousOffset = previousOffset,
                    previousAnchor = previousAnchor,
                    wasNearTail = wasNearTail,
                    contentViewport = contentViewport,
                    prependOptions = currentConfig.prependOptions,
                )
            circularInitialized = false
            restoreListOffset(state, provider, surface, restoreContext)
            pendingSilentShift = restoreContext.silentShift
            pendingAnchorPos = restoreContext.anchorPosition
        }
        pendingSilentShift += boundsShift
        return surface
    }

    private fun LazyLayoutMeasureScope.measureVisibleRows(pass: ListMeasurePass): MeasureResult {
        val initialOffset = state.scrollEngine.offset
        val effectiveCircular = pass.config.circular && pass.provider.itemCount > 1
        pass.pinToTail = pinToTailOnHeal
        pinToTailOnHeal = false
        pass.silentOffsetShift += pendingSilentShift
        val restoredAnchorPos = pendingAnchorPos
        pendingSilentShift = 0L
        pendingAnchorPos = -1
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        val expanded =
            windowSize.update(viewportExtent, pass.padding, clipToPadding, lastFirstMeasured, state.candidateOverscanPx)
        if (!programmaticJump && state.needsScrollWindow(lastMeasuredOffset, expanded)) {
            pass.prepareScrollWindow(this, state, clipToPadding, restoredAnchorPos, lastFirstMeasured)
        }
        pass.configureUpwardHeal(state, restoredAnchorPos, programmaticJump, initialOffset)

        with(pass) { measureWindow(state, clipToPadding, effectiveCircular) }
        lastFirstMeasured = pass.firstMeasured
        val offsetAfterRows = state.scrollEngine.offset
        val pins = FocusNav.collectPinnedIndices(state, this@ListLayoutController)
        val pinned = accordion.pinHeader(pins, state.focusMemory.pendingHeader)
        with(pass) {
            placeExtraFocusRow(extraFocusIndex, extraFocusForward, effectiveCircular, offsetAfterRows)
        }
        placePinnedListRows(pass, pinned, extraFocusIndex, offsetAfterRows, wrapTracker)
        applyNestedStickyHeaders(pass, stickyTracker, offsetAfterRows)
        pass.rebaseAfterOverlays(state, offsetAfterRows)

        val finalOffset = state.scrollEngine.offset
        val isInitialBind = lastMeasuredOffset == null || programmaticJump
        val scrollDelta = (lastMeasuredOffset?.let { finalOffset - it } ?: 0L) - pass.silentOffsetShift
        lastScrollOffset = finalOffset
        // An append or resize must compare the actual viewports, even after multiple provisional passes.
        if (!state.restoringPosition) tail.record(pass, state)
        val shift = pass.scrollShift(layoutDirection, scrollDelta)
        prepareItemAnimation(state, animator, shift)
        recordListState(state, pass)
        val remaining = pass.surface.itemCount - 1 - pass.lastMeasured
        state.recordScrollWindow(viewportExtent, pass.padding, remaining, effectiveCircular)
        if (!isInspection && pass.firstMeasured >= 0 && !effectiveCircular) {
            val window =
                PrefetchWindow(
                    scrollDelta = prefetcher.motion.delta(state),
                    firstVisible = pass.firstMeasured,
                    lastVisible = pass.lastMeasured,
                    itemCount = pass.provider.itemCount,
                    initialBind = isInitialBind,
                )
            prefetcher.update(window, state.prefetchConfig) { pass.childConstraints }
        } else {
            prefetcher.cancelAll()
        }
        return layoutItems(state, pass.viewportSize, pass.infos, onCommit = { tail.record(pass, state) }) {
            placeListRows(pass.rows, animator)
        }
    }
}

// Looking up an offscreen row can switch the surface from prefix sums to individual
// estimates. Keep each overlay relative to the rows already placed in this pass.
internal fun ListMeasurePass.overlayStart(position: Int): Long {
    if (prefixOrigin < 0L && surface.usesPrefix && firstMeasured >= 0) {
        prefixOrigin = surface.startOf(firstMeasured)
    }
    val start = surface.startOf(position)
    return if (prefixOrigin >= 0L && !surface.usesPrefix) {
        start - surface.startOf(firstMeasured) + prefixOrigin
    } else {
        start
    }
}

// Move the absolute offset into the new coordinate system without animating a scroll.
private fun ListMeasurePass.rebaseAfterOverlays(
    state: ParchmentState,
    previousOffset: Long,
) {
    if (prefixOrigin < 0L || surface.usesPrefix) return
    val span = surface.totalContentExtent() + padding.beforePx + padding.afterPx
    val shift = surface.startOf(firstMeasured) - prefixOrigin
    state.scrollEngine.rebaseScroll(shift, span - viewportMain)
    silentOffsetShift += state.scrollEngine.offset - previousOffset
}

// An offscreen lookup can switch estimates between two measurements. Keep
// the last measured edge and any movement accepted since that measurement.
private fun ListLayoutController.rebaseAfterLookup(surface: ListExtentSurface) {
    val state = scrollHostState
    val info = state.layoutInfo
    val span = surface.totalContentExtent() + info.beforeContentPadding + info.afterContentPadding
    val maximum = span - viewportExtent
    val previous = lastMeasuredOffset
    val anchor = state.anchor
    lastMeasuredOffset =
        if (previous == null || anchor == null) {
            state.scrollEngine.updateBounds(maximum)
            previous
        } else {
            val current = surface.startOf(anchor.position) - anchor.edgeFromPadding
            state.scrollEngine.rebaseScroll(current - previous, maximum)
            current
        }
}

/** A seek or snap can discover a missing prefix between measure passes. */
private inline fun <T> ListLayoutController.readWithCurrentBounds(
    surface: ListExtentSurface,
    read: ListExtentSurface.() -> T,
): T {
    val wasPrefix = surface.usesPrefix
    val value = surface.read()
    if (wasPrefix && !surface.usesPrefix) {
        if (isCircular) {
            val maximum = CircularVirtualSpace.circularVirtualMaxScroll(surface.startOf(surface.itemCount))
            scrollHostState.scrollEngine.updateBounds(maximum)
        } else {
            rebaseAfterLookup(surface)
        }
    }
    return value
}

private class ListTailHistory {
    private var previousCount: Int = 0
    private var previousContentViewport: Int = 0

    @JvmField var previousMaxScroll: Long = 0L

    fun reset() {
        record(0, 0, 0L)
    }

    fun record(
        pass: ListMeasurePass,
        state: ParchmentState,
    ) {
        val viewport = pass.viewportMain - pass.padding.beforePx - pass.padding.afterPx
        record(pass.provider.itemCount, viewport, state.scrollEngine.maximum)
    }

    private fun record(
        count: Int,
        viewport: Int,
        maxScroll: Long,
    ) {
        previousCount = count
        previousContentViewport = viewport
        previousMaxScroll = maxScroll
    }

    fun shouldFollow(
        state: ParchmentState,
        currentConfig: ListLayoutConfig,
        count: Int,
        mode: ExtentReuseMode,
        contentViewport: Int,
    ): Boolean {
        val enabled = !currentConfig.circular && currentConfig.followTailPx > 0 && previousCount > 0
        if (!enabled || mode == ExtentReuseMode.PREPENDED || state.pendingTarget != null) return false
        val tailGap = previousMaxScroll - state.scrollEngine.offset
        val shrank = contentViewport < previousContentViewport
        val follow = if (shrank) !state.isScrollInProgress else count > previousCount
        return follow && tailGap <= currentConfig.followTailPx
    }
}

private class ListExtentCache {
    var current: ListExtentSurface? = null
        private set
    private var providerRef: ParchmentItemExtentProvider? = null
    private var generation: Long = 0L
    private var breadthPx: Int = -1
    private var vertical: Boolean = true
    private var boundary: SnapshotBoundaryMeta = PrependAnchorCore.EMPTY_BOUNDARY

    fun generationChanged(): Boolean = generation != (providerRef?.getItemExtentGeneration(vertical) ?: 0L)

    fun clear() {
        current = null
        providerRef = null
        boundary = PrependAnchorCore.EMPTY_BOUNDARY
    }

    fun resolve(
        config: ListLayoutConfig,
        provider: ListItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult {
        val isVertical = config.orientation == Orientation.Vertical
        val nextGen = config.extentProvider?.getItemExtentGeneration(isVertical) ?: 0L
        val existing = current
        val result =
            if (existing != null && matchesMeta(existing, config, nextGen, breadth, isVertical)) {
                val resolved = resolveAgainstExisting(existing, config, provider, breadth, anchor)
                if (resolved != null) return resolved
                ExtentResolveResult(ExtentReuseMode.REBUILT)
            } else {
                boundary.afterRebuild(provider, anchor)
            }
        rebuild(config, provider, nextGen, breadth, isVertical)
        return result
    }

    private fun resolveAgainstExisting(
        existing: ListExtentSurface,
        config: ListLayoutConfig,
        provider: ListItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? {
        val unchanged = PrependAnchorCore.isSnapshotUnchanged(provider, boundary, anchor)
        val footerCount = if (unchanged) -1 else PrependAnchorCore.detectAppendFooterCount(provider, boundary, anchor)
        val appendedCount = provider.itemCount - boundary.count
        val canAppend = footerCount >= 0 && existing.canInsertItemsBeforeTail(footerCount, appendedCount)
        return when {
            unchanged -> {
                boundary = boundary.refreshed(provider)
                val changed = existing.keys?.update(provider.snapshot) == true
                ExtentResolveResult(if (changed) ExtentReuseMode.REBUILT else ExtentReuseMode.UNCHANGED)
            }
            canAppend -> {
                existing.insertItemsBeforeTail(footerCount, appendedCount)
                val insertedAt = boundary.count - footerCount
                val changed = existing.keys?.update(provider.snapshot, insertedAt, appendedCount) == true
                boundary = PrependAnchorCore.capture(provider)
                ExtentResolveResult(if (changed) ExtentReuseMode.REBUILT else ExtentReuseMode.APPENDED)
            }
            else -> resolvePrependAgainstExisting(existing, config, provider, breadth, anchor)
        }
    }

    private fun resolvePrependAgainstExisting(
        existing: ListExtentSurface,
        config: ListLayoutConfig,
        provider: ListItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? {
        val packed = PrependAnchorCore.detectPrependPacked(provider, boundary, anchor)
        if (packed < 0L) return null
        val insertIndex = PrependAnchorCore.unpackInsertIndex(packed)
        val prependedCount = PrependAnchorCore.unpackDelta(packed)
        val oldFirstId = PrependAnchorCore.unpackAnchorFirstId(packed, boundary)
        val replaceLeading = PrependAnchorCore.replacesLeadingSeparator(packed)
        if (trySpliceInsert(existing, provider, insertIndex, prependedCount, replaceLeading)) {
            existing.keys?.update(provider.snapshot, insertIndex, prependedCount, replaceLeading)
            boundary = PrependAnchorCore.capture(provider)
        } else {
            val isVertical = config.orientation == Orientation.Vertical
            val nextGen = config.extentProvider?.getItemExtentGeneration(isVertical) ?: 0L
            rebuild(config, provider, nextGen, breadth, isVertical)
        }
        return ExtentResolveResult(
            mode = ExtentReuseMode.PREPENDED,
            prependedCount = prependedCount,
            oldFirstId = oldFirstId,
            hasOldFirstId = true,
            insertIndex = insertIndex,
        )
    }

    private fun rebuild(
        config: ListLayoutConfig,
        provider: ListItemProvider,
        nextGen: Long,
        breadth: Int,
        isVertical: Boolean,
    ) {
        current =
            ListExtentSurface(
                itemCount = provider.itemCount,
                spacingPx = config.spacingPx,
                provider = config.extentProvider,
                vertical = isVertical,
                snapshot = provider.snapshot,
            )
        providerRef = config.extentProvider
        generation = nextGen
        breadthPx = breadth
        vertical = isVertical
        boundary = PrependAnchorCore.capture(provider)
    }

    private fun matchesMeta(
        existing: ListExtentSurface,
        config: ListLayoutConfig,
        nextGen: Long,
        breadth: Int,
        isVertical: Boolean,
    ): Boolean =
        providerRef === config.extentProvider &&
            generation == nextGen &&
            existing.spacingPx == config.spacingPx &&
            breadthPx == breadth &&
            vertical == isVertical

    private fun trySpliceInsert(
        existing: ListExtentSurface,
        provider: ListItemProvider,
        insertIndex: Int,
        delta: Int,
        replaceLeading: Boolean,
    ): Boolean {
        val trimmedTail = existing.itemCount + delta - provider.itemCount
        val trim = trimmedTail.coerceAtLeast(0)
        if (!existing.canSpliceInsertAt(insertIndex, delta, trim)) return false
        existing.spliceInsertAt(insertIndex, delta, trim, replaceLeading)
        val append = (-trimmedTail).coerceAtLeast(0)
        val canAppend = existing.canInsertItemsBeforeTail(0, append)
        if (canAppend && append > 0) existing.insertItemsBeforeTail(0, append)
        return canAppend
    }
}
