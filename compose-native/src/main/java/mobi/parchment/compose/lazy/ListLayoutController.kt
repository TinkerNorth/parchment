// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListExtentSurface

internal class ListLayoutController(
    state: ParchmentState,
    private val providerState: State<ListItemProvider>,
    private val stickyTracker: StickyPinTracker,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext) {
    private var config: ListLayoutConfig? = null
    private var clipToPadding: Boolean = false
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private val extentCache = ListExtentCache()
    private var previousCount: Int = 0
    private var previousMaxScroll: Long = 0L
    private var circularInitialized: Boolean = false
    private var pinToTailOnHeal: Boolean = false
    private var pendingSilentShift: Long = 0L
    private var pendingPrependAnchorPos: Int = -1
    private var lastMeasureCommandGeneration: Int = 0
    private var lastFirstMeasured: Int = -1

    internal val currentExtentSurface: ListExtentSurface?
        get() = extentCache.current

    val currentProvider: ListItemProvider
        get() = providerState.value

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val orientation: Orientation
        get() = config?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val isCircular: Boolean
        get() = config?.circular == true && currentProvider.itemCount > 1

    override val circularPeriod: Long
        get() {
            val cfg = config ?: return 0L
            val surface = extentCache.current ?: return 0L
            val valid = isCircular && surface.itemCount == currentProvider.itemCount
            return if (valid) listCircularPeriod(surface, cfg.spacingPx) else 0L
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
            circularInitialized = false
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
            if (currentConfig.circular && current.itemCount > 1) {
                val period = listCircularPeriod(current, currentConfig.spacingPx)
                val targetInPeriod = current.startOf(bounded) + edgeFromPadding.toLong()
                nearestCircularOffset(state.scrollEngine.offset, period, targetInPeriod, state.scrollEngine.maximum)
            } else {
                (current.startOf(bounded) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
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
        val viewportSize = resolveViewportSize(constraints, isInspection)
        val vertical = currentConfig.orientation == Orientation.Vertical
        val padding =
            resolveContentPadding(
                currentConfig.contentPadding,
                currentConfig.orientation,
                layoutDirection,
                currentConfig.reverseLayout,
            )
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        val breadth = (viewportCross - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportMain else 0

        if (measuredViewportExtent <= 0 || provider.itemCount == 0) {
            pinToTailOnHeal = false
            lastFirstMeasured = -1
            stickyTracker.clearParent()
            stickyTracker.clearChild()
            if (provider.itemCount == 0) {
                circularInitialized = false
                wrapTracker.clear()
                previousCount = 0
                previousMaxScroll = 0L
            }
            resetEmptyMeasure(provider, animationsDisabled, emptyListInfo(currentConfig, padding, viewportSize))
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val surface = ensureExtentSurface(currentConfig, provider, viewportMain, breadth, padding)
        val childConstraints =
            if (vertical) {
                Constraints(minWidth = breadth, maxWidth = breadth, minHeight = 0, maxHeight = Constraints.Infinity)
            } else {
                Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = breadth, maxHeight = breadth)
            }
        val pass = ListMeasurePass(currentConfig, provider, surface, childConstraints, viewportSize, padding)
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
        val resolved = extentCache.resolve(currentConfig, provider, breadth, previousAnchor)
        val surface = checkNotNull(extentCache.current)
        val grew = previousCount > 0 && provider.itemCount > previousCount
        val isTailGrowth = grew && resolved.mode != ExtentReuseMode.PREPENDED
        val tailGap = previousMaxScroll - previousOffset
        val canFollow = !currentConfig.circular && currentConfig.followTailPx > 0
        val wasNearTail = canFollow && isTailGrowth && tailGap <= currentConfig.followTailPx.toLong()
        pinToTailOnHeal = wasNearTail
        val effectiveCircular = currentConfig.circular && provider.itemCount > 1
        val maxScroll =
            if (effectiveCircular) {
                circularVirtualMaxScroll(listCircularPeriod(surface, currentConfig.spacingPx))
            } else {
                val contentSpan = surface.totalContentExtent() + padding.beforePx + padding.afterPx
                (contentSpan - viewportMain).coerceAtLeast(0L)
            }
        state.scrollEngine.updateBounds(maxScroll)
        if (effectiveCircular) {
            val period = listCircularPeriod(surface, currentConfig.spacingPx)
            val preserveOffset = circularInitialized && resolved.mode == ExtentReuseMode.UNCHANGED
            val before = state.scrollEngine.offset
            circularInitialized = restoreCircularListOffset(state, provider, surface, period, preserveOffset)
            pendingSilentShift = if (preserveOffset) 0L else state.scrollEngine.offset - before
            pendingPrependAnchorPos = -1
        } else {
            circularInitialized = false
            val restoreContext =
                ListOffsetRestoreContext(
                    resolveResult = resolved,
                    previousOffset = previousOffset,
                    previousAnchor = previousAnchor,
                    wasNearTail = wasNearTail,
                    prependOptions = currentConfig.prependOptions,
                )
            val outcome = restoreListOffset(state, provider, surface, restoreContext)
            pendingSilentShift = outcome.silentShift
            pendingPrependAnchorPos = outcome.prependAnchorPosition
        }
        previousCount = provider.itemCount
        previousMaxScroll = state.scrollEngine.maximum
        return surface
    }

    private fun LazyLayoutMeasureScope.measureVisibleRows(pass: ListMeasurePass): MeasureResult {
        val initialOffset = state.scrollEngine.offset
        val effectiveCircular = pass.config.circular && pass.provider.itemCount > 1
        pass.pinToTail = pinToTailOnHeal
        pinToTailOnHeal = false
        pass.silentOffsetShift += pendingSilentShift
        val scrollingUpAnchor = pendingPrependAnchorPos
        pendingSilentShift = 0L
        pendingPrependAnchorPos = -1
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        pass.configureUpwardHeal(state, scrollingUpAnchor, programmaticJump, initialOffset)

        with(pass) { measureWindow(state, clipToPadding, effectiveCircular) }
        lastFirstMeasured = pass.firstMeasured
        val offsetAfterRows = state.scrollEngine.offset
        val pinned = collectPinnedIndices(state, this@ListLayoutController)
        with(pass) {
            placeExtraFocusRow(extraFocusIndex, extraFocusForward, effectiveCircular, offsetAfterRows)
        }
        placePinnedRows(pass, pinned, offsetAfterRows)
        applyNestedStickyHeaders(state, pass, stickyTracker, offsetAfterRows)

        val finalOffset = state.scrollEngine.offset
        previousMaxScroll = state.scrollEngine.maximum
        val scrollDelta = (lastScrollOffset?.let { finalOffset - it } ?: 0L) - pass.silentOffsetShift
        lastScrollOffset = finalOffset
        val shift = pass.scrollShift(layoutDirection, scrollDelta)
        prepareAnimatorFrame(pass.provider, finalOffset, shift, animationsDisabled, pass.inputs)
        recordListState(state, pass)
        if (!isInspection && pass.firstMeasured >= 0 && !effectiveCircular) {
            val window =
                PrefetchWindow(
                    state.scrollEngine.lastConsumedPixels,
                    pass.firstMeasured,
                    pass.lastMeasured,
                    pass.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { pass.childConstraints }
        } else if (effectiveCircular || pass.firstMeasured < 0) {
            prefetcher.cancelAll()
        }
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            placeListRows(pass.rows, animator)
        }
    }

    private fun LazyLayoutMeasureScope.placePinnedRows(
        pass: ListMeasurePass,
        pinnedIndices: IntArray,
        offset: Long,
    ) {
        if (pinnedIndices.isEmpty()) return
        val circular = pass.config.circular && pass.provider.itemCount > 1
        for (i in pinnedIndices.indices) {
            val pos = pinnedIndices[i]
            if (pos == extraFocusIndex) continue
            if (!pass.wasMeasured(pos, circular)) {
                placeUnmeasuredPinnedRow(pass, pos, offset, circular)
            } else if (circular) {
                repositionWrappedRow(pass, pos, offset)
            }
        }
    }

    private fun LazyLayoutMeasureScope.placeUnmeasuredPinnedRow(
        pass: ListMeasurePass,
        pos: Int,
        offset: Long,
        circular: Boolean,
    ) {
        val measured = measureItemSafely(pos, pass.childConstraints)
        val primary = measured.primary ?: return
        val measuredMain = if (pass.vertical) measured.height else measured.width
        val mainCoord =
            if (circular) {
                val period = listCircularPeriod(pass.surface, pass.config.spacingPx)
                val effectiveWrapped = wrapCircularPosition(offset - pass.padding.beforePx.toLong(), period)
                val clearDist = (measuredMain / 2).coerceAtLeast(1).toLong()
                val preferred = wrapTracker.preferredForwardFor(pos, offset, clearDist)
                wrapTracker.resolvePinnedMainCoord(
                    period,
                    pass.surface.startOf(pos) - effectiveWrapped,
                    measuredMain,
                    pass.viewportMain,
                    preferred,
                )
            } else {
                val rawMain = pass.surface.startOf(pos) - offset + pass.padding.beforePx.toLong()
                rawMain.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            }
        val posOffset = pass.itemOffset(layoutDirection, mainCoord, measured.width, measured.height)
        pass.rows.add(ListMeasuredRow(pos, pass.provider.idAt(pos), primary, posOffset, 0f, measured.extras))
    }

    private fun LazyLayoutMeasureScope.repositionWrappedRow(
        pass: ListMeasurePass,
        pos: Int,
        offset: Long,
    ) {
        val existingIdx = pass.rows.indexOfFirst { it.position == pos }
        if (existingIdx < 0) return
        val row = pass.rows[existingIdx]
        val measuredMain = if (pass.vertical) row.height else row.width
        val clearDist = (measuredMain / 2).coerceAtLeast(1).toLong()
        val preferred = wrapTracker.preferredForwardFor(pos, offset, clearDist) ?: return
        val period = listCircularPeriod(pass.surface, pass.config.spacingPx)
        val effectiveWrapped = wrapCircularPosition(offset - pass.padding.beforePx.toLong(), period)
        val delta = pass.surface.startOf(pos) - effectiveWrapped
        val wrapped = wrapTracker.resolvePinnedMainCoord(period, delta, measuredMain, pass.viewportMain, preferred)
        val posOffset = pass.itemOffset(layoutDirection, wrapped, row.width, row.height)
        pass.rows[existingIdx] =
            ListMeasuredRow(row.position, row.key, row.placeable, posOffset, row.zIndex, row.extraPlaceables)
    }
}

private class ListExtentMetaSpec(
    val config: ListLayoutConfig,
    val generation: Long,
    val breadth: Int,
    val vertical: Boolean,
)

private class ListExtentCache {
    var current: ListExtentSurface? = null
        private set
    private var providerRef: ItemExtentProvider? = null
    private var generation: Long = 0L
    private var breadthPx: Int = -1
    private var vertical: Boolean = true
    private var boundary: SnapshotBoundaryMeta = SnapshotBoundaryMeta.Empty

    fun resolve(
        config: ListLayoutConfig,
        provider: ListItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult {
        val isVertical = config.orientation == Orientation.Vertical
        val nextGen = config.extentProvider?.getItemExtentGeneration(null, isVertical) ?: 0L
        val spec = ListExtentMetaSpec(config, nextGen, breadth, isVertical)
        val existing = current
        if (existing != null && matchesMeta(existing, spec)) {
            val resolved = resolveAgainstExisting(existing, spec, provider, anchor)
            if (resolved != null) return resolved
        }
        rebuild(spec, provider)
        return ExtentResolveResult(ExtentReuseMode.REBUILT)
    }

    private fun resolveAgainstExisting(
        existing: ListExtentSurface,
        spec: ListExtentMetaSpec,
        provider: ListItemProvider,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? =
        when {
            isSnapshotUnchanged(provider, boundary, anchor) ->
                ExtentResolveResult(ExtentReuseMode.UNCHANGED)
            canAppend(existing, provider, anchor) -> {
                existing.appendItems(provider.itemCount - existing.itemCount)
                boundary = SnapshotBoundaryMeta.capture(provider)
                ExtentResolveResult(ExtentReuseMode.APPENDED)
            }
            else -> resolvePrependAgainstExisting(existing, spec, provider, anchor)
        }

    private fun resolvePrependAgainstExisting(
        existing: ListExtentSurface,
        spec: ListExtentMetaSpec,
        provider: ListItemProvider,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? {
        val prependDelta = detectPrependDelta(provider, boundary, anchor)
        if (prependDelta <= 0) return null
        val oldFirstId = boundary.firstId
        if (trySplicePrepend(existing, provider, prependDelta)) {
            boundary = SnapshotBoundaryMeta.capture(provider)
        } else {
            rebuild(spec, provider)
        }
        return ExtentResolveResult(
            mode = ExtentReuseMode.PREPENDED,
            prependedCount = prependDelta,
            oldFirstId = oldFirstId,
            hasOldFirstId = true,
        )
    }

    private fun rebuild(
        spec: ListExtentMetaSpec,
        provider: ListItemProvider,
    ) {
        current =
            ListExtentSurface(
                itemCount = provider.itemCount,
                spacingPx = spec.config.spacingPx,
                provider = spec.config.extentProvider,
                vertical = spec.vertical,
            )
        providerRef = spec.config.extentProvider
        generation = spec.generation
        breadthPx = spec.breadth
        vertical = spec.vertical
        boundary = SnapshotBoundaryMeta.capture(provider)
    }

    private fun matchesMeta(
        existing: ListExtentSurface,
        spec: ListExtentMetaSpec,
    ): Boolean =
        providerRef === spec.config.extentProvider &&
            generation == spec.generation &&
            existing.spacingPx == spec.config.spacingPx &&
            breadthPx == spec.breadth &&
            vertical == spec.vertical

    private fun canAppend(
        existing: ListExtentSurface,
        provider: ListItemProvider,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val oldCount = existing.itemCount
        if (oldCount <= 0 || provider.itemCount <= oldCount) return false
        return provider.idAt(0) == boundary.firstId &&
            provider.idAt(oldCount - 1) == boundary.lastId &&
            isAnchorStable(provider, anchor, oldCount) &&
            existing.canAppend(provider.itemCount - oldCount)
    }

    private fun trySplicePrepend(
        existing: ListExtentSurface,
        provider: ListItemProvider,
        delta: Int,
    ): Boolean {
        val trimmedTail = existing.itemCount + delta - provider.itemCount
        return when {
            trimmedTail == 0 && existing.canSplicePrepend(delta) -> {
                existing.splicePrepend(delta)
                true
            }
            trimmedTail > 0 && existing.canSplicePrepend(delta, trimmedTail) -> {
                existing.splicePrependAndTrim(delta, trimmedTail)
                true
            }
            trimmedTail < 0 && existing.canSplicePrepend(delta) -> {
                existing.splicePrepend(delta)
                val appendDelta = -trimmedTail
                if (existing.canAppend(appendDelta)) {
                    existing.appendItems(appendDelta)
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }
}
