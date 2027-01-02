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
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.internal.focus.LocalParchmentSurface
import mobi.parchment.compose.lazy.internal.motion.MultiLayerParallaxCache
import mobi.parchment.compose.lazy.internal.motion.MultiLayerStageParams
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.internal.motion.measureMultiLayerStage
import mobi.parchment.compose.lazy.internal.motion.parchmentParallaxSurface
import mobi.parchment.compose.lazy.internal.motion.rememberPreparedLayers
import mobi.parchment.compose.lazy.internal.motion.rememberSceneEntries
import mobi.parchment.compose.lazy.internal.motion.rememberStageResolver
import mobi.parchment.widget.adapterview.ParallaxOptions

private const val LAYER_HASH_MULTIPLIER = 31

/**
 * Immutable passive background layer descriptor for multi-layer [ParchmentParallaxStage].
 *
 * Each layer is driven by the same foreground scroll generation and reduced-motion gate, scaling
 * its projected foreground offset by [depthFactor] (`0f` = fixed backdrop, `1f` = full projection)
 * and cutting cleanly to the active isolated scene when reduced motion is enabled.
 *
 * @param layerId stable identifier unique among the background layers
 * @param depthFactor nonnegative multiplier for projected foreground travel
 * @param scenes scene dimensions and identities for this layer
 * @param spacing gap between adjacent scenes
 * @param content background content for the supplied scene ID
 */
@Immutable
public class ParchmentParallaxLayer(
    public val layerId: Int,
    public val depthFactor: Float,
    public val scenes: ParchmentSceneList,
    public val spacing: Dp = 0.dp,
    public val content: @Composable (sceneId: Long) -> Unit,
) {
    init {
        require(depthFactor.isFinite() && depthFactor >= 0f) {
            "Parallax layer depthFactor must be finite and nonnegative."
        }
        require(spacing >= 0.dp) { "Parallax layer spacing must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentParallaxLayer) return false
        return layerId == other.layerId &&
            depthFactor == other.depthFactor &&
            scenes == other.scenes &&
            spacing == other.spacing &&
            content == other.content
    }

    override fun hashCode(): Int {
        var result = layerId
        result = LAYER_HASH_MULTIPLIER * result + depthFactor.numericHash()
        result = LAYER_HASH_MULTIPLIER * result + scenes.hashCode()
        result = LAYER_HASH_MULTIPLIER * result + spacing.hashCode()
        result = LAYER_HASH_MULTIPLIER * result + content.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentParallaxLayer(id=$layerId, depth=$depthFactor, size=${scenes.size})"
}

/**
 * Immutable validated list of passive [ParchmentParallaxLayer] strips drawn back-to-front behind
 * the foreground plane in [ParchmentParallaxStage].
 *
 * @param layers background layers in display order
 */
@Immutable
public class ParchmentParallaxLayerList(
    layers: List<ParchmentParallaxLayer>,
) {
    private val copied: List<ParchmentParallaxLayer> = layers.toList()

    init {
        val seenIds = HashSet<Int>(copied.size)
        for (layer in copied) {
            require(seenIds.add(layer.layerId)) { "Duplicate parallax layerId ${layer.layerId}." }
        }
    }

    /** Ordered immutable list of passive background layers. */
    public val layers: List<ParchmentParallaxLayer>
        get() = copied

    /** Number of passive background layers in this list. */
    public val size: Int
        get() = copied.size

    /**
     * Returns the [ParchmentParallaxLayer] at [index].
     *
     * @param index zero-based background layer index
     * @return the background layer at that index
     */
    public operator fun get(index: Int): ParchmentParallaxLayer = copied[index]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentParallaxLayerList && copied == other.copied
    }

    override fun hashCode(): Int = copied.hashCode()

    override fun toString(): String = "ParchmentParallaxLayerList(size=${copied.size})"

    public companion object {
        /**
         * Creates a validated [ParchmentParallaxLayerList] from ordered [layers].
         *
         * @param layers background layers in display order
         * @return an immutable sequence of background layers
         */
        public fun of(vararg layers: ParchmentParallaxLayer): ParchmentParallaxLayerList {
            val items = layers.asList()
            return ParchmentParallaxLayerList(items)
        }
    }
}

/**
 * Multi-layer native Compose parallax stage rendering ordered passive [backgroundLayers] behind a
 * single interactive foreground plane. All layers share one foreground scroll generation and one
 * reduced-motion gate, and every background layer is hidden from focus and accessibility.
 *
 * @param contentPadding Insets for the interactive foreground. Background planes remain edge to edge.
 * @param foregroundScenes ordered scenes in the interactive plane
 * @param backgroundLayers passive planes with independent depth factors
 * @param modifier modifier for the collection viewport
 * @param state scroll state shared with the collection
 * @param options projection and reduced-motion policies for the paired planes
 * @param foregroundSpacing gap between adjacent foreground scenes
 * @param flingBehavior policy for settling the collection after a fling
 * @param userScrollEnabled whether users can scroll the collection directly
 * @param overscrollEffect effect at the scroll limits, or null to disable it
 * @param foregroundContent interactive content for each foreground scene ID
 */
@Composable
public fun ParchmentParallaxStage(
    foregroundScenes: ParchmentSceneList,
    backgroundLayers: ParchmentParallaxLayerList,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    options: ParallaxOptions = ParallaxOptions.DEFAULT,
    foregroundSpacing: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    foregroundContent: @Composable (sceneId: Long) -> Unit,
) {
    require(foregroundSpacing >= 0.dp) { "Parallax foreground spacing must be nonnegative." }
    val density = LocalDensity.current
    val fgEntries = rememberSceneEntries(foregroundScenes, density)
    val preparedLayers = rememberPreparedLayers(backgroundLayers, density)
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val params =
        MultiLayerStageParams(
            foreground = StageForeground(fgEntries, with(density) { foregroundSpacing.roundToPx() }, contentPadding),
            layers = preparedLayers,
            options = options,
            isInspection = LocalInspectionMode.current,
            reducedMotion = reducedMotion,
        )
    val resolver = rememberStageResolver(state, params.foreground)
    val cache = remember(state) { MultiLayerParallaxCache() }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Vertical, false, flingBehavior, userScrollEnabled, overscrollEffect, false)
    CompositionLocalProvider(LocalParchmentSurface provides resolver) {
        val surfaceModifier = modifier.parchmentParallaxSurface(state, resolver, scrollOptions, contentPadding)

        SubcomposeLayout(modifier = surfaceModifier) { constraints ->
            measureMultiLayerStage(constraints, params, resolver, cache, foregroundContent)
        }
    }
}
