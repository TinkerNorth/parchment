// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import org.junit.Assert.assertEquals
import org.junit.Test

internal class TravelStoryTest {
    @Test
    fun tabletopCoordinatesAreRelativeToTheVisibleStage() {
        assertEquals(TravelHinge(80, 110), travelHinge(200, 230, 120, 400))
        assertEquals(null, travelHinge(70, 100, 120, 400))
        assertEquals(null, travelHinge(420, 440, 20, 400))
        assertEquals(null, travelHinge(150, 200, 20, 170))
        assertEquals(null, travelHinge(150, 200, 20, 0))
    }

    @Test
    fun motionAndOwnerSurviveNavigationAndRestoreClampsToTheAvailableNotes() {
        val initial = TravelStory()
        assertEquals(0, initial.select(-1, "toolbar", 6).activeNoteIndex)
        val end = initial.copy(motionEnabled = false).select(8, "strip", 6)
        assertEquals(TravelStory(5, "strip", false), end)
        assertEquals(TravelStory(2, "scroll", false), end.select(2, "scroll", 6))
        assertEquals(0, end.select(3, "scroll", 0).activeNoteIndex)
    }
}
