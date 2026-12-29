// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import mobi.parchment.engine.ParallaxProjectionEngine

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_HANDOFF_FRACTION = 0.5

/**
 * Immutable scene correspondence map pairing foreground scenes to background scenes in
 * [ParchmentParallaxStage].
 */
@Immutable
public class ParchmentParallaxSceneMap private constructor(
    private val positions: IntArray?,
    private val foregroundKeys: LongArray?,
    private val backgroundKeys: LongArray?,
    internal val engineMapping: ParallaxProjectionEngine.SceneMapping,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentParallaxSceneMap) return false
        return positions.contentEquals(other.positions) &&
            foregroundKeys.contentEquals(other.foregroundKeys) &&
            backgroundKeys.contentEquals(other.backgroundKeys)
    }

    override fun hashCode(): Int {
        var result = positions?.contentHashCode() ?: 0
        result = HASH_MULTIPLIER * result + (foregroundKeys?.contentHashCode() ?: 0)
        return HASH_MULTIPLIER * result + (backgroundKeys?.contentHashCode() ?: 0)
    }

    override fun toString(): String =
        if (positions != null) {
            "ParchmentParallaxSceneMap(byPosition=${positions.size})"
        } else {
            "ParchmentParallaxSceneMap(byKeys=${foregroundKeys?.size ?: 0})"
        }

    public companion object {
        /** Creates a positional correspondence map assigning each foreground scene ordinal to a background ordinal. */
        public fun byPosition(targets: IntArray): ParchmentParallaxSceneMap {
            val copy = targets.copyOf()
            return ParchmentParallaxSceneMap(copy, null, null, ParallaxProjectionEngine.mapByPosition(copy))
        }

        /** Creates a key-based correspondence map pairing unique [foregroundKeys] with [pairedBackgroundKeys]. */
        public fun byKeys(
            foregroundKeys: LongArray,
            pairedBackgroundKeys: LongArray,
        ): ParchmentParallaxSceneMap {
            val fgCopy = foregroundKeys.copyOf()
            val bgCopy = pairedBackgroundKeys.copyOf()
            return ParchmentParallaxSceneMap(null, fgCopy, bgCopy, ParallaxProjectionEngine.mapByKeys(fgCopy, bgCopy))
        }
    }
}

/**
 * Immutable placement, alignment, clamping, and interpolation options for [ParchmentParallaxStage].
 *
 * @property presentation continuous strip rendering vs single-scene isolation
 * @property alignment reading-line alignment pairing foreground and background scenes
 * @property edges finite-strip endpoint clamping behavior
 * @property curve interpolation curve between consecutive scene landmarks
 * @property sceneMap optional explicit scene correspondence map (`null` pairs scenes 1:1 ordinally)
 * @property handoff fraction in `[0.0, 1.0]` at which isolated scene transitions switch
 */
@Immutable
public class ParchmentParallaxOptions(
    public val presentation: Presentation = Presentation.STRIP,
    public val alignment: Alignment = Alignment.SNAP,
    public val edges: Edges = Edges.CONTENT,
    public val curve: Curve = Curve.LINEAR,
    public val sceneMap: ParchmentParallaxSceneMap? = null,
    public val handoff: Double = DEFAULT_HANDOFF_FRACTION,
) {
    init {
        require(handoff.isFinite() && handoff in 0.0..1.0) {
            "handoff must be a finite fraction in [0.0, 1.0]."
        }
    }

    /** Presentation mode controlling continuous strip rendering vs single-scene isolation. */
    @Immutable
    public enum class Presentation(
        internal val engineCode: Int,
    ) {
        /** Renders intersecting neighboring background scenes in a continuous strip. */
        STRIP(ParallaxProjectionEngine.PRESENTATION_STRIP),

        /** Isolates only the single active background scene. */
        ONE_SCENE(ParallaxProjectionEngine.PRESENTATION_ONE_SCENE),
    }

    /** Reading-line alignment pairing foreground and background scenes. */
    @Immutable
    public enum class Alignment(
        internal val engineCode: Int,
    ) {
        /** Follows the foreground's effective snap alignment (center for free scroll). */
        SNAP(ParallaxProjectionEngine.ALIGNMENT_SNAP),

        /** Aligns corresponding scene leading edges. */
        START(ParallaxProjectionEngine.ALIGNMENT_START),

        /** Aligns corresponding scene centers. */
        CENTER(ParallaxProjectionEngine.ALIGNMENT_CENTER),

        /** Aligns corresponding scene trailing edges. */
        END(ParallaxProjectionEngine.ALIGNMENT_END),
    }

    /** Finite-strip endpoint behavior. */
    @Immutable
    public enum class Edges(
        internal val engineCode: Int,
    ) {
        /** Clamps the finite background strip within its content bounds. */
        CONTENT(ParallaxProjectionEngine.EDGES_CONTENT),

        /** Permits gutters beyond finite strip bounds to maintain exact alignment. */
        GUTTERS(ParallaxProjectionEngine.EDGES_GUTTERS),

        /** Registers reachable foreground endpoints with finite background endpoints. */
        ENDS_TOGETHER(ParallaxProjectionEngine.EDGES_ENDS_TOGETHER),
    }

    /** Monotone interpolation curve between consecutive scene landmarks. */
    @Immutable
    public enum class Curve(
        internal val engineCode: Int,
    ) {
        /** Linearly interpolates between consecutive scene landmarks. */
        LINEAR(ParallaxProjectionEngine.CURVE_LINEAR),

        /** Applies cubic smoothstep easing between consecutive scene landmarks. */
        SMOOTHSTEP(ParallaxProjectionEngine.CURVE_SMOOTHSTEP),
    }

    internal fun applyTo(target: ParallaxProjectionEngine.Config): ParallaxProjectionEngine.Config =
        target.set(
            presentation.engineCode,
            alignment.engineCode,
            edges.engineCode,
            ParallaxProjectionEngine.GRAVITY_CENTER,
            ParallaxProjectionEngine.FALLBACK_LOCAL,
            ParallaxProjectionEngine.SEAM_WRAP,
            ParallaxProjectionEngine.INTERIOR_PAN,
            curve.engineCode,
            if (handoff == 0.0) 0.0 else handoff,
            sceneMap?.engineMapping,
            sceneMap,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentParallaxOptions) return false
        return presentation == other.presentation &&
            alignment == other.alignment &&
            edges == other.edges &&
            curve == other.curve &&
            handoff == other.handoff &&
            sceneMap == other.sceneMap
    }

    override fun hashCode(): Int {
        var result = presentation.hashCode()
        result = HASH_MULTIPLIER * result + alignment.hashCode()
        result = HASH_MULTIPLIER * result + edges.hashCode()
        result = HASH_MULTIPLIER * result + curve.hashCode()
        result = HASH_MULTIPLIER * result + handoff.hashCode()
        return HASH_MULTIPLIER * result + (sceneMap?.hashCode() ?: 0)
    }

    override fun toString(): String =
        "ParchmentParallaxOptions(presentation=$presentation, alignment=$alignment, " +
            "edges=$edges, curve=$curve, handoff=$handoff)"

    public companion object {
        /** Default continuous strip parallax options with content clamping and linear travel. */
        public val Default: ParchmentParallaxOptions = ParchmentParallaxOptions()
    }
}
