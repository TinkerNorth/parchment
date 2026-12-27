// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Optional callback interface implemented by adapter item views hosted inside a {@link
 * MaskedCarouselView} to react smoothly to progressive carousel mask expansion, contraction, and
 * focal prominence.
 */
public interface CarouselMaskAware {

    /**
     * Invoked whenever this card's exposed carousel mask extent or focal prominence changes.
     *
     * @param maskFraction fraction of the card's full scroll-axis extent currently exposed in
     *     {@code [0, 1]}
     * @param focalFraction normalized focal prominence of this card in {@code [0, 1]}, where {@code
     *     1} indicates the card is at full focal extent and {@code 0} indicates a resting non-focal
     *     preview or unexposed card
     * @param exposedExtentPx current exposed extent along the scroll axis in pixels
     * @param fullExtentPx full unmasked card extent along the scroll axis in pixels
     */
    void onCarouselMaskChanged(
            float maskFraction, float focalFraction, int exposedExtentPx, int fullExtentPx);
}
