// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.showcase.data.buildTravelNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class TravelScrollSyncLogicTest {
    @Test
    fun toStageHingePassesThroughVerticalNonSeparatingAndEmptyHinges() {
        assertEquals(
            ParchmentHingeBounds.None,
            TravelScrollSync.toStageHinge(ParchmentHingeBounds.None, stageTopYPx = 100, stageHeightPx = 800),
        )

        val vertical =
            ParchmentHingeBounds(
                leftPx = 390,
                topPx = 0,
                rightPx = 410,
                bottomPx = 1000,
                isVerticalHinge = true,
                isSeparating = true,
            )
        assertEquals(vertical, TravelScrollSync.toStageHinge(vertical, stageTopYPx = 100, stageHeightPx = 800))

        val nonSeparating =
            ParchmentHingeBounds(
                leftPx = 0,
                topPx = 480,
                rightPx = 1000,
                bottomPx = 520,
                isVerticalHinge = false,
                isSeparating = false,
            )
        assertEquals(
            nonSeparating,
            TravelScrollSync.toStageHinge(nonSeparating, stageTopYPx = 100, stageHeightPx = 800),
        )
    }

    @Test
    fun toStageHingeTranslatesIntersectingHorizontalHingeAndDropsNonIntersecting() {
        val horizontal =
            ParchmentHingeBounds(
                leftPx = 0,
                topPx = 480,
                rightPx = 1080,
                bottomPx = 520,
                isVerticalHinge = false,
                isSeparating = true,
            )
        assertEquals(
            ParchmentHingeBounds.None,
            TravelScrollSync.toStageHinge(horizontal, stageTopYPx = 100, stageHeightPx = 0),
        )
        assertEquals(
            ParchmentHingeBounds.None,
            TravelScrollSync.toStageHinge(horizontal, stageTopYPx = 600, stageHeightPx = 400),
        )
        assertEquals(
            ParchmentHingeBounds.None,
            TravelScrollSync.toStageHinge(horizontal, stageTopYPx = 0, stageHeightPx = 400),
        )

        val translated = TravelScrollSync.toStageHinge(horizontal, stageTopYPx = 100, stageHeightPx = 800)
        assertEquals(0, translated.leftPx)
        assertEquals(380, translated.topPx)
        assertEquals(1080, translated.rightPx)
        assertEquals(420, translated.bottomPx)
        assertFalse(translated.isVerticalHinge)
        assertTrue(translated.isSeparating)
    }

    @Test
    fun travelBackdropChromeBuildsScenesOptionsAndMotionDependentDepthLayers() {
        val notes = buildTravelNotes()
        val scenes = TravelBackdropChrome.buildForegroundScenes(notes, 240.dp)
        assertEquals(notes.size, scenes.size)
        assertEquals(notes[0].id, scenes[0].id)

        val stripOptions = TravelBackdropChrome.buildSceneOptions(notes, motionEnabled = true)
        val reducedOptions = TravelBackdropChrome.buildSceneOptions(notes, motionEnabled = false)
        assertNotEquals(stripOptions, reducedOptions)
        assertEquals(stripOptions, TravelBackdropChrome.buildSceneOptions(notes, motionEnabled = true))
        assertEquals(reducedOptions, TravelBackdropChrome.buildSceneOptions(notes, motionEnabled = false))

        val animatedLayers =
            TravelBackdropChrome.buildBackdropLayers(motionEnabled = true, farContent = {}, midContent = {})
        val reducedLayers =
            TravelBackdropChrome.buildBackdropLayers(motionEnabled = false, farContent = {}, midContent = {})
        assertEquals(2, animatedLayers.size)
        assertEquals(2, reducedLayers.size)
        assertEquals(TRAVEL_BG_FAR_DEPTH, animatedLayers[0].depthFactor)
        assertEquals(TRAVEL_BG_MID_DEPTH, animatedLayers[1].depthFactor)
        assertEquals(TRAVEL_BG_REDUCED_DEPTH, reducedLayers[0].depthFactor)
        assertEquals(TRAVEL_BG_REDUCED_DEPTH, reducedLayers[1].depthFactor)
    }
}
