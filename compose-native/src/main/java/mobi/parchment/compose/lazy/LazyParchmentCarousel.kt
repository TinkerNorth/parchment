// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.Disposal
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.layout.CarouselFocalSnapFlingBehavior
import mobi.parchment.compose.lazy.internal.layout.CarouselFocusBringIntoViewSpec
import mobi.parchment.compose.lazy.internal.layout.CarouselItemInfoStore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.ParchmentLazyHost
import mobi.parchment.compose.lazy.internal.layout.resolveTapToFocusIndex

private const val DEFAULT_PREFERRED_CARD_WIDTH_DP = 180
private const val MAX_PREVIEW_DP = 48
private const val DEFAULT_DENSITY_DPI = 160f

/**
 * Native Compose masked carousel supporting all five Material 3 [ParchmentCarouselPreset] modes
 * (`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, `FULL_SCREEN`) along either axis with
 * optional circular wrapping, per-item mask parallax, tap-to-focus on cropped preview cards,
 * live [LocalParchmentCarouselItemInfo] mask metrics, D-pad / Tab focus traversal, and optional
 * focal snapping.
 *
 * @param modifier layout modifier applied to the carousel surface
 * @param preset Material 3 carousel sizing preset
 * @param preferredCardWidth positive preferred main-axis card extent for multi-browse/uncontained
 * @param state hoistable, saveable [ParchmentState] owning scroll position
 * @param spacing nonnegative gap in `Dp` between adjacent carousel cards
 * @param cornerRadius nonnegative rounded-rectangle mask radius applied to each card window
 * @param focalSnap whether flings snap onto reachable carousel focal offsets
 * @param flingBehavior fallback fling behavior used when [focalSnap] is `false`
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this carousel
 * @param overscrollEffect edge overscroll effect (automatically disabled when `options.circular`)
 * @param options behavioral options controlling orientation, circular wrapping, mask parallax, and
 *     tap-to-focus
 * @param content item builder DSL declaring keyed carousel items or snapshots
 */
@Composable
public fun LazyParchmentCarousel(
    modifier: Modifier = Modifier,
    preset: ParchmentCarouselPreset = ParchmentCarouselPreset.HERO,
    preferredCardWidth: Dp = DEFAULT_PREFERRED_CARD_WIDTH_DP.dp,
    state: ParchmentState = rememberParchmentState(),
    spacing: Dp = 0.dp,
    cornerRadius: Dp = 0.dp,
    focalSnap: Boolean = false,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(preferredCardWidth > 0.dp) { "Carousel preferredCardWidth must be positive." }
    require(spacing >= 0.dp && cornerRadius >= 0.dp) { "Carousel spacing and cornerRadius must be nonnegative." }

    val density = LocalDensity.current
    val maskShape: Shape = if (cornerRadius > 0.dp) RoundedCornerShape(cornerRadius) else RectangleShape
    val coroutineScope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val latestContent = rememberUpdatedState(content)
    val latestMask = rememberUpdatedState(maskShape)
    val latestOptions = rememberUpdatedState(options)
    val controller =
        remember(state, graphicsContext) {
            val infoStore = CarouselItemInfoStore()
            val provider =
                derivedStateOf {
                    val pattern = PatternItemProvider.collect(content = latestContent.value)
                    MaskedCarouselItemProvider(
                        pattern,
                        latestMask.value,
                        latestOptions.value,
                        infoStore,
                        state.pinnedItems,
                    )
                }
            CarouselLayoutController(state, provider, coroutineScope, graphicsContext, infoStore)
        }
    controller.sync(carouselLayoutConfig(preset, preferredCardWidth, spacing, controller.reducedMotion, options))
    val densityDpi = density.density * DEFAULT_DENSITY_DPI
    val effectiveFling =
        if (focalSnap) {
            remember(state, controller, densityDpi) { CarouselFocalSnapFlingBehavior(state, controller, densityDpi) }
        } else {
            flingBehavior
        }

    val effectiveOverscroll = if (options.circular) null else overscrollEffect
    val scrollOptions =
        ScrollSurfaceOptions(options.orientation, false, effectiveFling, userScrollEnabled, effectiveOverscroll, false)
    val tapModifier =
        if (options.tapToFocus) modifier.carouselTapToFocus(state, controller, coroutineScope) else modifier
    val bringIntoViewSpec = if (options.focusToFocus) CarouselFocusBringIntoViewSpec else null
    ParchmentLazyHost(
        state = state,
        controller = controller,
        modifier = tapModifier,
        contentPadding = PaddingValues(0.dp),
        scrollOptions = scrollOptions,
        bringIntoViewSpec = bringIntoViewSpec,
    )
}

@Composable
private fun carouselLayoutConfig(
    preset: ParchmentCarouselPreset,
    preferredCardWidth: Dp,
    spacing: Dp,
    reducedMotion: Boolean,
    options: ParchmentCarouselOptions,
): CarouselLayoutConfig {
    val density = LocalDensity.current
    val isInspection = LocalInspectionMode.current
    return with(density) {
        CarouselLayoutConfig(
            preset = preset,
            preferredWidthPx = preferredCardWidth.roundToPx().coerceAtLeast(1),
            previewPx = MAX_PREVIEW_DP.dp.roundToPx().coerceAtLeast(1),
            spacingPx = spacing.roundToPx(),
            isInspection = isInspection,
            animationsDisabled = isInspection || reducedMotion,
        ).withOptions(options)
    }
}

private class TapFocusJobHolder {
    var job: Job? = null

    fun launchFocus(
        scope: CoroutineScope,
        state: ParchmentState,
        targetIndex: Int,
    ) {
        job?.cancel()
        job = scope.launch { state.animateScrollToItem(targetIndex) }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}

@Composable
private fun Modifier.carouselTapToFocus(
    state: ParchmentState,
    controller: CarouselLayoutController,
    coroutineScope: CoroutineScope,
): Modifier {
    val jobHolder = remember(state) { TapFocusJobHolder() }
    DisposableEffect(jobHolder) {
        Disposal { jobHolder.cancel() }
    }
    return this.pointerInput(state, controller, jobHolder) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val ignoreDown = down.isConsumed || currentEvent.changes.size > 1 || state.isScrollInProgress
            val upChange = if (ignoreDown) null else awaitCarouselTapWithinSlop(down, viewConfiguration.touchSlop)
            val engine = controller.currentEngine
            val hitIndex =
                if (upChange != null && !upChange.isConsumed && engine != null) {
                    resolveTapToFocusIndex(state.layoutInfo, upChange.position, engine.fullWidth())
                } else {
                    -1
                }
            if (upChange != null && hitIndex >= 0) {
                upChange.consume()
                jobHolder.launchFocus(coroutineScope, state, hitIndex)
            }
        }
    }
}
