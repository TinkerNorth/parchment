// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.runtime.Immutable
import mobi.parchment.widget.adapterview.MaskedCarouselView

internal const val DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR: Float = 0.5f
private const val CAROUSEL_STYLE_HASH_MULTIPLIER = 31

/**
 * Immutable pixel-based visual styling for [ParchmentCarousel].
 *
 * @property preset carousel sizing preset
 * @property preferredCardWidthPx positive preferred card width in pixels
 * @property cornerRadiusPx finite nonnegative corner mask radius in pixels
 * @property hardwareShaderMasking whether hardware shader masking is preferred when supported
 * @property isVertical whether the carousel scrolls vertically instead of horizontally
 * @property isCircular whether the carousel wraps infinitely at both ends
 * @property itemMaskParallaxFactor normalized content alignment factor in `[0f, 1f]` inside clipped windows
 * @property tapToFocus whether tapping a cropped non-focal preview card smoothly scrolls it into focus
 * @property focalSnap whether drag releases and flings snap to reachable focal offsets
 */
@Immutable
@Suppress("LongParameterList")
public class CarouselStyle(
    public val preset: MaskedCarouselView.Preset,
    public val preferredCardWidthPx: Int,
    public val cornerRadiusPx: Float = 0f,
    public val hardwareShaderMasking: Boolean = true,
    public val isVertical: Boolean = false,
    public val isCircular: Boolean = false,
    public val itemMaskParallaxFactor: Float = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
    public val tapToFocus: Boolean = false,
    public val focalSnap: Boolean = false,
) {
    init {
        require(preferredCardWidthPx > 0) { "Preferred card width must be positive" }
        require(cornerRadiusPx.isFinite() && cornerRadiusPx >= 0f) { "Corner radius must be finite and nonnegative" }
        require(itemMaskParallaxFactor.isFinite() && itemMaskParallaxFactor in 0f..1f) {
            "Item mask parallax factor must be finite and in [0f, 1f]"
        }
    }

    /**
     * Returns a copy of this [CarouselStyle] overriding any provided properties.
     *
     * @param preset carousel sizing preset
     * @param preferredCardWidthPx positive preferred card width in pixels
     * @param cornerRadiusPx finite nonnegative corner mask radius in pixels
     * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
     * @param isVertical whether the carousel scrolls vertically instead of horizontally
     * @param isCircular whether the carousel wraps infinitely at both ends
     * @param itemMaskParallaxFactor normalized content alignment factor in `[0f, 1f]` inside clipped windows
     * @param tapToFocus whether tapping a cropped non-focal preview card smoothly scrolls it into focus
     * @param focalSnap whether drag releases and flings snap to reachable focal offsets
     * @return copied immutable [CarouselStyle]
     */
    public fun copy(
        preset: MaskedCarouselView.Preset = this.preset,
        preferredCardWidthPx: Int = this.preferredCardWidthPx,
        cornerRadiusPx: Float = this.cornerRadiusPx,
        hardwareShaderMasking: Boolean = this.hardwareShaderMasking,
        isVertical: Boolean = this.isVertical,
        isCircular: Boolean = this.isCircular,
        itemMaskParallaxFactor: Float = this.itemMaskParallaxFactor,
        tapToFocus: Boolean = this.tapToFocus,
        focalSnap: Boolean = this.focalSnap,
    ): CarouselStyle =
        CarouselStyle(
            preset = preset,
            preferredCardWidthPx = preferredCardWidthPx,
            cornerRadiusPx = cornerRadiusPx,
            hardwareShaderMasking = hardwareShaderMasking,
            isVertical = isVertical,
            isCircular = isCircular,
            itemMaskParallaxFactor = itemMaskParallaxFactor,
            tapToFocus = tapToFocus,
            focalSnap = focalSnap,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CarouselStyle) return false
        return preset == other.preset &&
            preferredCardWidthPx == other.preferredCardWidthPx &&
            cornerRadiusPx == other.cornerRadiusPx &&
            hardwareShaderMasking == other.hardwareShaderMasking &&
            isVertical == other.isVertical &&
            isCircular == other.isCircular &&
            itemMaskParallaxFactor == other.itemMaskParallaxFactor &&
            tapToFocus == other.tapToFocus &&
            focalSnap == other.focalSnap
    }

    override fun hashCode(): Int {
        var result = preset.hashCode()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + preferredCardWidthPx
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + cornerRadiusPx.numericHash()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + hardwareShaderMasking.hashCode()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + isVertical.hashCode()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + isCircular.hashCode()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + itemMaskParallaxFactor.numericHash()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + tapToFocus.hashCode()
        result = CAROUSEL_STYLE_HASH_MULTIPLIER * result + focalSnap.hashCode()
        return result
    }

    override fun toString(): String =
        "CarouselStyle(preset=$preset, preferredCardWidthPx=$preferredCardWidthPx, " +
            "cornerRadiusPx=$cornerRadiusPx, hardwareShaderMasking=$hardwareShaderMasking, " +
            "isVertical=$isVertical, isCircular=$isCircular, " +
            "itemMaskParallaxFactor=$itemMaskParallaxFactor, tapToFocus=$tapToFocus, focalSnap=$focalSnap)"
}

// Primitive Float equality treats both signs of zero as equal.
private fun Float.numericHash(): Int = if (this == 0f) 0 else hashCode()
