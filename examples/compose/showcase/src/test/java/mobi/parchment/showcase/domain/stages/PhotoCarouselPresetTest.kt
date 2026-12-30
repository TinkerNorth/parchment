// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import org.junit.Assert.assertEquals
import org.junit.Test

internal class PhotoCarouselPresetTest {
    @Test
    fun allCarouselCodesSurviveAFullPresetCycleAndSavedStateRoundTrip() {
        for (preset in PhotoCarouselPreset.entries) {
            assertEquals(preset, preset.next().previous())
            assertEquals(preset, preset.previous().next())
            assertEquals(preset, PhotoCarouselPreset.fromCode(preset.code))
            assertEquals(preset, PhotoCarouselPreset.fromCode(preset.code.replace("_", "-")))
            assertEquals(preset, PhotoCarouselPreset.fromCode(preset.code.replace("_", "")))
        }
        assertEquals(PhotoCarouselPreset.CENTERED_HERO, PhotoCarouselPreset.fromCode(null))
        assertEquals(PhotoCarouselPreset.CENTERED_HERO, PhotoCarouselPreset.fromCode("invalid"))
    }
}
