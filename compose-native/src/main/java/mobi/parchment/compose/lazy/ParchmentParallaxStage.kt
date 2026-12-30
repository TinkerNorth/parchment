// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.focus.LocalParchmentSurface
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.internal.motion.StageLayoutParams
import mobi.parchment.compose.lazy.internal.motion.StageRenderers
import mobi.parchment.compose.lazy.internal.motion.TwoPlaneParallaxCache
import mobi.parchment.compose.lazy.internal.motion.measureParallaxStage
import mobi.parchment.compose.lazy.internal.motion.parchmentParallaxSurface
import mobi.parchment.compose.lazy.internal.motion.rememberSceneEntries
import mobi.parchment.compose.lazy.internal.motion.rememberStageResolver
import mobi.parchment.widget.adapterview.ParallaxOptions

private const val HASH_MULTIPLIER = 31

/**
 * Immutable scene descriptor for one foreground or background scene inside [ParchmentParallaxStage].
 *
 * @param id stable scene identity
 * @param height height reserved for this scene
 */
@Immutable
public class ParchmentSceneSpec(
    public val id: Long,
    public val height: Dp,
) {
    init {
        require(height > 0.dp) { "Scene height must be positive." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSceneSpec) return false
        return id == other.id && height == other.height
    }

    override fun hashCode(): Int = HASH_MULTIPLIER * id.hashCode() + height.hashCode()

    override fun toString(): String = "ParchmentSceneSpec(id=$id, height=$height)"
}

/**
 * Immutable list of [ParchmentSceneSpec] entries ensuring stable recomposition skipping for
 * [ParchmentParallaxStage].
 *
 * @param scenes scenes in display order
 */
@Immutable
public class ParchmentSceneList(
    scenes: List<ParchmentSceneSpec>,
) {
    private val copied: List<ParchmentSceneSpec> = scenes.toList()

    /** Ordered immutable list of scene specifications. */
    public val scenes: List<ParchmentSceneSpec>
        get() = copied

    /** Number of scenes in this list. */
    public val size: Int
        get() = copied.size

    /**
     * Returns the [ParchmentSceneSpec] at [index].
     *
     * @param index zero-based scene index
     * @return the scene at that index
     */
    public operator fun get(index: Int): ParchmentSceneSpec = copied[index]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentSceneList && copied == other.copied
    }

    override fun hashCode(): Int = copied.hashCode()

    override fun toString(): String = "ParchmentSceneList(size=${copied.size})"

    public companion object {
        /**
         * Creates an immutable [ParchmentSceneList] from ordered [scenes].
         *
         * @param scenes scenes in display order
         * @return an immutable sequence of scenes
         */
        public fun of(vararg scenes: ParchmentSceneSpec): ParchmentSceneList = ParchmentSceneList(scenes.asList())
    }
}

/**
 * Native Compose two-plane parallax stage backed by Parchment's `ParallaxProjectionEngine`.
 *
 * The foreground drives scroll and accessibility while the passive background plane is hidden from
 * focus and accessibility, cutting automatically to isolated scene poses when `MotionDurationScale`
 * is `0f` (reduced motion).
 *
 * @param contentPadding Insets for the interactive foreground. Background planes remain edge to edge.
 * @param foregroundScenes ordered scenes in the interactive plane
 * @param backgroundScenes ordered scenes in the passive plane
 * @param modifier modifier for the collection viewport
 * @param state scroll state shared with the collection
 * @param options projection and reduced-motion policies for the paired planes
 * @param foregroundSpacing gap between adjacent foreground scenes
 * @param backgroundSpacing gap between adjacent background scenes
 * @param flingBehavior policy for settling the collection after a fling
 * @param userScrollEnabled whether users can scroll the collection directly
 * @param overscrollEffect effect at the scroll limits, or null to disable it
 * @param backgroundContent passive content for each background scene ID
 * @param foregroundContent interactive content for each foreground scene ID
 */
@Composable
public fun ParchmentParallaxStage(
    foregroundScenes: ParchmentSceneList,
    backgroundScenes: ParchmentSceneList,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    options: ParallaxOptions = ParallaxOptions.DEFAULT,
    foregroundSpacing: Dp = 0.dp,
    backgroundSpacing: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    backgroundContent: @Composable (sceneId: Long) -> Unit,
    foregroundContent: @Composable (sceneId: Long) -> Unit,
) {
    require(foregroundSpacing >= 0.dp && backgroundSpacing >= 0.dp) { "Parallax spacing must be nonnegative." }
    val density = LocalDensity.current
    val hingeBounds = LocalParchmentHingeBounds.current
    val stageParams =
        StageLayoutParams(
            foreground =
                StageForeground(
                    rememberSceneEntries(foregroundScenes, density),
                    with(density) { foregroundSpacing.roundToPx() },
                    contentPadding,
                ),
            bgEntries = rememberSceneEntries(backgroundScenes, density),
            bgGapPx = with(density) { backgroundSpacing.roundToPx() },
            options = options,
            isInspection = LocalInspectionMode.current,
        ).withHingeBounds(hingeBounds)
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val resolver = rememberStageResolver(state, stageParams.foreground)
    val cache = remember(state) { TwoPlaneParallaxCache() }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Vertical, false, flingBehavior, userScrollEnabled, overscrollEffect, false)
    CompositionLocalProvider(LocalParchmentSurface provides resolver) {
        val surfaceModifier = modifier.parchmentParallaxSurface(state, resolver, scrollOptions, contentPadding)

        SubcomposeLayout(modifier = surfaceModifier) { constraints ->
            measureParallaxStage(
                constraints = constraints,
                params = stageParams,
                resolver = resolver,
                cache = cache,
                renderers = StageRenderers(reducedMotion, backgroundContent, foregroundContent),
            )
        }
    }
}
