// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.internal.core.numericHash

private const val HASH_MULTIPLIER = 31

/**
 * Immutable descriptor for one layer inside [ParchmentDepthBackdrop].
 *
 * [speed] scales signed scroll offset (for example `0f`, `0.25f`, `0.5f`); when [phaseWrapPx] is
 * positive, travel wraps cleanly modulo [phaseWrapPx] in double precision without drift.
 *
 * @param speed signed multiplier applied to the scroll offset
 * @param phaseWrapPx repeat distance in pixels, or zero for continuous travel
 */
@Immutable
public class ParchmentDepthLayer(
    public val speed: Float,
    public val phaseWrapPx: Float = 0f,
) {
    init {
        require(speed.isFinite()) { "Depth layer speed must be finite." }
        require(phaseWrapPx >= 0f && phaseWrapPx.isFinite()) {
            "Depth layer phaseWrapPx must be finite and nonnegative."
        }
    }

    /**
     * Resolves this layer's pixel offset for [scrollOffsetPixels], returning `0f` under [reducedMotion].
     *
     * @param scrollOffsetPixels signed scroll distance in pixels
     * @param reducedMotion whether to hold the layer still
     * @return scaled travel in pixels, wrapped when a repeat distance is set
     */
    public fun resolveOffsetPx(
        scrollOffsetPixels: Long,
        reducedMotion: Boolean = false,
    ): Float {
        if (reducedMotion || speed == 0f) return 0f
        val raw = scrollOffsetPixels.toDouble() * speed.toDouble()
        val resolved =
            if (phaseWrapPx > 0f) {
                val wrap = phaseWrapPx.toDouble()
                val remainder = raw % wrap
                if (remainder < 0.0) remainder + wrap else remainder
            } else {
                raw
            }
        return resolved.toFloat()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentDepthLayer) return false
        return speed == other.speed && phaseWrapPx == other.phaseWrapPx
    }

    override fun hashCode(): Int = HASH_MULTIPLIER * speed.numericHash() + phaseWrapPx.numericHash()

    override fun toString(): String = "ParchmentDepthLayer(speed=$speed, phaseWrapPx=$phaseWrapPx)"
}

/**
 * Immutable validated list of [ParchmentDepthLayer] descriptors for [ParchmentDepthBackdrop].
 *
 * @param layers depth layers in display order
 */
@Immutable
public class ParchmentDepthLayerList(
    layers: List<ParchmentDepthLayer>,
) {
    private val copied: List<ParchmentDepthLayer> = layers.toList()

    /** Number of layers in this list. */
    public val size: Int
        get() = copied.size

    /**
     * Returns the [ParchmentDepthLayer] at [index].
     *
     * @param index zero-based depth layer index
     * @return the depth layer at that index
     */
    public operator fun get(index: Int): ParchmentDepthLayer = copied[index]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentDepthLayerList) return false
        return copied == other.copied
    }

    override fun hashCode(): Int = copied.hashCode()

    override fun toString(): String = "ParchmentDepthLayerList(size=${copied.size})"

    public companion object {
        /** Empty immutable layer list. */
        public val Empty: ParchmentDepthLayerList = ParchmentDepthLayerList(emptyList())

        /**
         * Creates a [ParchmentDepthLayerList] from ordered [layers].
         *
         * @param layers depth layers in display order
         * @return an immutable sequence of depth layers
         */
        public fun of(vararg layers: ParchmentDepthLayer): ParchmentDepthLayerList =
            if (layers.isEmpty()) {
                Empty
            } else {
                ParchmentDepthLayerList(layers.asList())
            }
    }
}
