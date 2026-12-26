// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val HASH_MULTIPLIER = 31

/**
 * Progress-aware state exposed to sticky section headers in [LazyParchmentList].
 *
 * [pinProgress] is `0f` while unpinned in normal flow and approaches `1f` while pinned at the
 * leading edge.
 */
@Immutable
public class StickyHeaderState(
    public val key: Long,
    public val index: Int,
    public val pinProgress: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StickyHeaderState) return false
        return key == other.key && index == other.index && pinProgress == other.pinProgress
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = HASH_MULTIPLIER * result + index
        result = HASH_MULTIPLIER * result + pinProgress.hashCode()
        return result
    }

    override fun toString(): String = "StickyHeaderState(key=$key, index=$index, pinProgress=$pinProgress)"
}

/**
 * Receiver scope for [LazyParchmentList] and [LazyParchmentShelf], adding progress-aware sticky
 * headers on top of [ParchmentPatternScope].
 */
@ParchmentScopeMarker
@Stable
public interface ParchmentListScope : ParchmentPatternScope {
    public fun stickyHeader(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
    )
}

/**
 * Native Compose vertical list backed by Parchment's [ItemExtentProvider] / `ExtentSumTree`,
 * 64-bit scroll engine, progress-aware sticky headers, tail-follow, and item animations.
 */
@Composable
public fun LazyParchmentList(
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    extentProvider: ItemExtentProvider? = null,
    followTailThreshold: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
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
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        clipToPadding = clipToPadding,
        content = content,
    )
}

/**
 * Native Compose horizontal shelf supporting LTR/RTL layout direction, [ItemExtentProvider]
 * jump/heal extents, 64-bit scrolling, and item animations.
 */
@Composable
public fun LazyParchmentShelf(
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    extentProvider: ItemExtentProvider? = null,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    content: ParchmentListScope.() -> Unit,
) {
    ParchmentListLayout(
        orientation = Orientation.Horizontal,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        spacing = spacing,
        extentProvider = extentProvider,
        followTailThreshold = 0.dp,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        clipToPadding = clipToPadding,
        content = content,
    )
}

@Composable
private fun ParchmentListLayout(
    orientation: Orientation,
    modifier: Modifier,
    state: ParchmentState,
    contentPadding: PaddingValues,
    reverseLayout: Boolean,
    spacing: Dp,
    extentProvider: ItemExtentProvider?,
    followTailThreshold: Dp,
    flingBehavior: FlingBehavior,
    userScrollEnabled: Boolean,
    overscrollEffect: OverscrollEffect?,
    clipToPadding: Boolean,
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
    val motionScale = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val animationsDisabled = isInspection || motionScale == 0f
    val latestContent = rememberUpdatedState(content)
    val stickyTracker = remember(state) { StickyPinTracker() }
    val providerState =
        remember(latestContent, stickyTracker) {
            derivedStateOf { ListItemProvider.collect(stickyTracker, latestContent.value) }
        }
    val controller =
        remember(state, providerState, stickyTracker) {
            ListLayoutController(state, providerState, stickyTracker, coroutineScope, graphicsContext)
        }
    val config = ListLayoutConfig(orientation, spacingPx, extentProvider, followTailPx, contentPadding, reverseLayout)
    controller.sync(config, clipToPadding, isInspection, animationsDisabled)

    DisposableEffect(state, controller) {
        state.attach(controller, controller)
        onDispose {
            controller.dispose()
            state.detach(controller)
        }
    }

    val scrollOptions =
        ScrollSurfaceOptions(
            orientation,
            reverseLayout,
            flingBehavior,
            userScrollEnabled,
            overscrollEffect,
            clipToPadding,
        )
    val surfaceModifier =
        modifier
            .parchmentScrollSurface(state, state.scrollEngine, state.interactionSource, contentPadding, scrollOptions)
            .then(ParchmentBeyondBoundsElement(controller, orientation, reverseLayout))
            .parchmentSemantics(controller)
            .drawWithContent {
                check(controller.animator.frameRevision >= 0)
                drawContent()
                controller.animator.drawDisappearing(this)
            }
    LazyLayout({ controller.currentProvider }, surfaceModifier, controller.prefetcher.prefetchState, controller)
}

internal class StickyPinTracker {
    var pinnedIndex: Int by mutableIntStateOf(-1)
    var pinnedKey: Long by mutableLongStateOf(0L)
    var pinProgress: Float by mutableFloatStateOf(0f)

    fun stateFor(
        index: Int,
        key: Long,
    ): StickyHeaderState {
        val progress = if (pinnedIndex == index && pinnedKey == key) pinProgress else 0f
        return StickyHeaderState(key = key, index = index, pinProgress = progress)
    }
}

internal class ListItemProvider(
    private val delegate: PatternItemProvider,
    val stickyIndices: IntArray,
) : LazyLayoutItemProvider by delegate,
    ParchmentSnapshot by delegate {
    override val itemCount: Int
        get() = delegate.itemCount

    companion object {
        fun collect(
            tracker: StickyPinTracker,
            content: ParchmentListScope.() -> Unit,
        ): ListItemProvider {
            val inner = PatternContentCollector()
            val stickyPositions = ArrayList<Int>()
            val scope =
                object : ParchmentListScope, ParchmentPatternScope by inner {
                    override fun stickyHeader(
                        key: Long?,
                        contentType: Any?,
                        content: @Composable ParchmentItemScope.(StickyHeaderState) -> Unit,
                    ) {
                        val position = inner.build().itemCount
                        val resolvedKey = key ?: position.toLong()
                        stickyPositions.add(position)
                        inner.item(key = resolvedKey, contentType = contentType) {
                            content(tracker.stateFor(position, resolvedKey))
                        }
                    }
                }
            scope.content()
            val built = inner.build()
            val array = IntArray(stickyPositions.size) { stickyPositions[it] }
            return ListItemProvider(built, array)
        }
    }
}
