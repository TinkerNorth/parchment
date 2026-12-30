// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class CoastalCatalogModelTest {
    @Test
    fun sizeSelectionRoundsDownToAPowerOfTwoAccountingForZoomAndBothAxes() {
        assertEquals(4, computeInSampleSize(480, 724, CoastFraming.Center, 100, 100))
        assertEquals(2, computeInSampleSize(480, 724, CoastFraming.Center, 100, 200))
        assertEquals(2, computeInSampleSize(480, 724, CoastFraming.StandardUpper, 100, 100))
        assertEquals(1, computeInSampleSize(480, 724, CoastFraming.Center, 960, 300))
        assertEquals(1, computeInSampleSize(480, 724, CoastFraming.Center, 100, 0))
        assertEquals(1, computeInSampleSize(0, 724, CoastFraming.Center, 100, 100))
        assertEquals(1080, capDecodeExtentForDensity(1440, 3f))
        assertEquals(1440, capDecodeExtentForDensity(1440, 2f))
        assertEquals(360, capDecodeExtentForDensity(360, 3f))
    }

    @Test
    fun cropOffsetsDoNotExposeBlankPixelsOutsideTheSource() {
        for (framing in CoastFraming.entries) {
            val crop = computeCoastalCropRect(120f, 200f, 90f, 100f, framing)
            assertTrue(crop.offsetX <= 0f)
            assertTrue(crop.offsetY <= 0f)
            assertTrue(crop.offsetX + 120f * crop.scale >= 90f)
            assertTrue(crop.offsetY + 200f * crop.scale >= 100f)
            assertTrue(crop.srcLeft >= 0f && crop.srcLeft + crop.srcWidth <= 120f)
            assertTrue(crop.srcTop >= 0f && crop.srcTop + crop.srcHeight <= 200f)
        }
    }

    @Test
    fun coverCropCentersOrPinsTheTopAndClearsAnEmptyDestination() {
        val center = computeCoastalCropRect(100f, 200f, 200f, 200f, CoastFraming.Center)
        assertEquals(2f, center.scale, 0f)
        assertEquals(-100f, center.offsetY, 0f)
        assertEquals(50f, center.srcTop, 0f)
        assertEquals(100f, center.srcHeight, 0f)
        val top = computeCoastalCropRect(100f, 200f, 200f, 200f, CoastFraming.Top)
        assertEquals(0f, top.srcTop, 0f)
        val empty = computeCoastalCropRect(100f, 200f, 200f, 0f, CoastFraming.Top)
        assertEquals(0f, empty.scale, 0f)
    }

    @Test
    fun scenePositionsWrapIndependentlyFromTheThreeStandardCrops() {
        assertEquals(CoastFraming.StandardPrimary, CoastFraming.sceneMember(4, -2))
        assertEquals(CoastFraming.StandardLower, CoastFraming.standardAt(-1))
        assertEquals(CoastFraming.StandardLower, CoastFraming.sceneMember(3, 2))
        assertEquals(CoastFraming.LightA, CoastFraming.sceneMember(5, 3))
        assertEquals(CoastFraming.StacksB, CoastFraming.sceneMember(-1, 6))
    }
}
