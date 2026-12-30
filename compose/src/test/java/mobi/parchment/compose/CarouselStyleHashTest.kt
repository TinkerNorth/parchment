// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import mobi.parchment.widget.adapterview.MaskedCarouselView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

internal class CarouselStyleHashTest {
    @Test
    fun bothSignsOfZeroUseTheSameCarouselStyleKey() {
        val original = CarouselStyle(MaskedCarouselView.Preset.HERO, 1, itemMaskParallaxFactor = 0f)
        val styles = hashSetOf(original)
        val values = hashMapOf(original to "found")
        for (copy in listOf(original.copy(cornerRadiusPx = -0f), original.copy(itemMaskParallaxFactor = -0f))) {
            assertEquals(original, copy)
            assertEquals(original.hashCode(), copy.hashCode())
            assertFalse(styles.add(copy))
            assertEquals("found", values[copy])
        }
    }
}
