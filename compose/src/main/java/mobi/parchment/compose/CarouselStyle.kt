// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import androidx.compose.runtime.Immutable
import mobi.parchment.widget.adapterview.MaskedCarouselView

internal const val DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR: Float = 0.5f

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
public data class CarouselStyle(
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
     * Binary-compatibility constructor forwarding precompiled 4-parameter callers to the full
     * [CarouselStyle] constructor.
     *
     * @param preset carousel sizing preset
     * @param preferredCardWidthPx positive preferred card width in pixels
     * @param cornerRadiusPx finite nonnegative corner mask radius in pixels
     * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
     */
    @Deprecated(
        message = "Binary compatibility constructor for callers compiled before carousel extensions were added.",
        level = DeprecationLevel.HIDDEN,
    )
    public constructor(
        preset: MaskedCarouselView.Preset,
        preferredCardWidthPx: Int,
        cornerRadiusPx: Float = 0f,
        hardwareShaderMasking: Boolean = true,
    ) : this(
        preset = preset,
        preferredCardWidthPx = preferredCardWidthPx,
        cornerRadiusPx = cornerRadiusPx,
        hardwareShaderMasking = hardwareShaderMasking,
        isVertical = false,
        isCircular = false,
        itemMaskParallaxFactor = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
        tapToFocus = false,
        focalSnap = false,
    )

    /**
     * Binary-compatibility constructor forwarding precompiled 8-parameter callers to the full
     * [CarouselStyle] constructor.
     *
     * @param preset carousel sizing preset
     * @param preferredCardWidthPx positive preferred card width in pixels
     * @param cornerRadiusPx finite nonnegative corner mask radius in pixels
     * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
     * @param isVertical whether the carousel scrolls vertically instead of horizontally
     * @param isCircular whether the carousel wraps infinitely at both ends
     * @param itemMaskParallaxFactor normalized content alignment factor in `[0f, 1f]` inside clipped windows
     * @param tapToFocus whether tapping a cropped non-focal preview card smoothly scrolls it into focus
     */
    @Deprecated(
        message = "Binary compatibility constructor for callers compiled before focalSnap was added.",
        level = DeprecationLevel.HIDDEN,
    )
    @Suppress("LongParameterList")
    public constructor(
        preset: MaskedCarouselView.Preset,
        preferredCardWidthPx: Int,
        cornerRadiusPx: Float = 0f,
        hardwareShaderMasking: Boolean = true,
        isVertical: Boolean = false,
        isCircular: Boolean = false,
        itemMaskParallaxFactor: Float = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
        tapToFocus: Boolean = false,
    ) : this(
        preset = preset,
        preferredCardWidthPx = preferredCardWidthPx,
        cornerRadiusPx = cornerRadiusPx,
        hardwareShaderMasking = hardwareShaderMasking,
        isVertical = isVertical,
        isCircular = isCircular,
        itemMaskParallaxFactor = itemMaskParallaxFactor,
        tapToFocus = tapToFocus,
        focalSnap = false,
    )

    /**
     * Binary-compatibility `copy` bridge preserving the pre-extension 4-parameter signature.
     *
     * @param preset carousel sizing preset
     * @param preferredCardWidthPx positive preferred card width in pixels
     * @param cornerRadiusPx finite nonnegative corner mask radius in pixels
     * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
     * @return copied [CarouselStyle] preserving extended layout options
     */
    @Deprecated(
        message = "Binary compatibility copy bridge for callers compiled before carousel extensions were added.",
        level = DeprecationLevel.HIDDEN,
    )
    public fun copy(
        preset: MaskedCarouselView.Preset = this.preset,
        preferredCardWidthPx: Int = this.preferredCardWidthPx,
        cornerRadiusPx: Float = this.cornerRadiusPx,
        hardwareShaderMasking: Boolean = this.hardwareShaderMasking,
    ): CarouselStyle =
        copy(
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

    /**
     * Binary-compatibility `copy` bridge preserving the pre-`focalSnap` 8-parameter signature.
     *
     * @param preset carousel sizing preset
     * @param preferredCardWidthPx positive preferred card width in pixels
     * @param cornerRadiusPx finite nonnegative corner mask radius in pixels
     * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
     * @param isVertical whether the carousel scrolls vertically instead of horizontally
     * @param isCircular whether the carousel wraps infinitely at both ends
     * @param itemMaskParallaxFactor normalized content alignment factor in `[0f, 1f]` inside clipped windows
     * @param tapToFocus whether tapping a cropped non-focal preview card smoothly scrolls it into focus
     * @return copied [CarouselStyle] preserving [focalSnap]
     */
    @Deprecated(
        message = "Binary compatibility copy bridge for callers compiled before focalSnap was added.",
        level = DeprecationLevel.HIDDEN,
    )
    @Suppress("LongParameterList")
    public fun copy(
        preset: MaskedCarouselView.Preset = this.preset,
        preferredCardWidthPx: Int = this.preferredCardWidthPx,
        cornerRadiusPx: Float = this.cornerRadiusPx,
        hardwareShaderMasking: Boolean = this.hardwareShaderMasking,
        isVertical: Boolean = this.isVertical,
        isCircular: Boolean = this.isCircular,
        itemMaskParallaxFactor: Float = this.itemMaskParallaxFactor,
        tapToFocus: Boolean = this.tapToFocus,
    ): CarouselStyle =
        copy(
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

    internal fun apply(carousel: MaskedCarouselView<Adapter>) {
        carousel.preset = preset
        carousel.preferredCardWidth = preferredCardWidthPx
        carousel.cardCornerRadius = cornerRadiusPx
        carousel.isHardwareShaderMaskingEnabled = hardwareShaderMasking
        carousel.isVertical = isVertical
        carousel.isCircularScroll = isCircular
        carousel.itemMaskParallaxFactor = itemMaskParallaxFactor
        carousel.isTapToFocusEnabled = tapToFocus
        carousel.isFocalSnapEnabled = focalSnap
    }
}
