// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcaseSpatialGalleryTest {
    private val harness = ShowcaseTestHarness()

    @Test
    fun g6SpatialCenteringInteractivePinAndViewDeckEmptyReset() {
        harness.launchShowcase(screen = "g6", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g6:status", "g6:native mode=coverflow circular=false top=0 dismissed=0")
            harness.closeControls()
            harness.awaitSpatialCard01Centered("CoverFlow 3D")
            harness.awaitStatus("spatial_card_star_6001", "★ Pin")
            harness.clickTag("spatial_card_star_6001")
            harness.awaitStatus("spatial_card_star_6001", "★ Pinned")
            harness.openControls()
            harness.awaitStatus("g6:status", "action=pin:6001")
            harness.awaitStatus("g6:status", "pinned=1")
            harness.closeControls()

            harness.clickTag("spatial_mode_wheel")
            harness.openControls()
            harness.awaitStatus("g6:status", "g6:native mode=wheel circular=true")
            harness.closeControls()
            harness.awaitSpatialCard01Centered("Cylindrical Wheel")

            harness.openControls()
            harness.clickTag("engine:view")
            harness.awaitStatus("g6:status", "g6:view mode=wheel")
            harness.closeControls()
            harness.clickTag("spatial_mode_deck")
            harness.openControls()
            harness.awaitStatus("g6:status", "g6:view mode=deck circular=false top=0 dismissed=0")
            harness.closeControls()
            for (expected in 1..SPATIAL_DECK_CARD_COUNT) {
                harness.clickTag("spatial_deck_like")
                harness.awaitStatus("spatial_deck_undo", "Undo ($expected)")
                harness.waitForIdle()
            }
            assertNotNull(harness.awaitNode("spatial_deck_empty_reset"))
            harness.clickTag("spatial_deck_empty_reset")
            harness.openControls()
            harness.awaitStatus("g6:status", "g6:view mode=deck circular=false top=0 dismissed=0 action=reset")
        }
    }

    private companion object {
        const val SPATIAL_DECK_CARD_COUNT: Int = 12
    }
}
