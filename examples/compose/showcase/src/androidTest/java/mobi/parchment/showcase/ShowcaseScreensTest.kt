// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcaseScreensTest {
    private val harness = ShowcaseTestHarness()

    @Test
    fun g1SocialMoveDeleteReactAndEngineSwitch() {
        harness.launchShowcase(screen = "g1", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g1:status", "g1:native shelves=6 top=101 react=1 note=draft")
            harness.clickTag("g1:move_s4")
            harness.awaitStatus("g1:status", "top=104")
            harness.clickTag("g1:react")
            harness.awaitStatus("g1:status", "react=5")
            harness.clickTag("g1:edit")
            harness.awaitStatus("g1:status", "note=edited")
            harness.clickTag("g1:delete_first")
            harness.awaitStatus("g1:status", "shelves=5 top=101")
            harness.clickTag("engine:view")
            harness.awaitStatus("g1:status", "g1:view shelves=5")
            harness.clickTag("engine:foundation")
            harness.awaitStatus("g1:status", "g1:foundation shelves=5")
        }
    }

    @Test
    fun g2PhotosCarouselPresetsIndicatorAndAutoPlay() {
        harness.launchShowcase(screen = "g2", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g2:status", "g2:native mode=grid count=18")
            harness.closeControls()
            harness.clickTag("g2:mode_carousel")
            val initialIndicator = harness.awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected page indicator semantics, got '$initialIndicator'",
                initialIndicator.startsWith("Page "),
            )

            harness.openControls()
            harness.awaitStatus("g2:status", "mode=carousel")
            harness.awaitStatus("g2:status", "preset=centered_hero autoplay=false")
            harness.clickTag("g2:preset_hero")
            harness.awaitStatus("g2:status", "preset=hero autoplay=false")
            harness.clickTag("g2:preset_multi_browse")
            harness.awaitStatus("g2:status", "preset=multi_browse autoplay=false")
            harness.clickTag("g2:preset_uncontained")
            harness.awaitStatus("g2:status", "preset=uncontained autoplay=false")
            harness.clickTag("g2:preset_full_screen")
            harness.awaitStatus("g2:status", "preset=full_screen autoplay=false")
            harness.clickTag("g2:preset_centered_hero")
            harness.awaitStatus("g2:status", "preset=centered_hero autoplay=false")

            harness.clickTag("g2:carousel_autoplay")
            harness.awaitStatus("g2:status", "preset=centered_hero autoplay=true")
            harness.closeControls()
            val activeIndicator = harness.awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected segmented indicator semantics, got '$activeIndicator'",
                activeIndicator.startsWith("Page "),
            )
            harness.openControls()
            harness.clickTag("g2:carousel_autoplay")
            harness.awaitStatus("g2:status", "preset=centered_hero autoplay=false")

            harness.clickTag("engine:view")
            harness.awaitStatus("g2:status", "g2:view mode=carousel")
            harness.clickTag("g2:preset_multi_browse")
            harness.awaitStatus("g2:status", "preset=multi_browse")
            harness.clickTag("g2:preset_full_screen")
            harness.awaitStatus("g2:status", "preset=full_screen")
        }
    }

    @Test
    fun g6SpatialGalleryModesCardDeckUndoAndEngineSwitch() {
        harness.launchShowcase(screen = "g6", engine = "native").use {
            assertNotNull(harness.awaitNode("spatial_stage"))
            harness.verifyStatusInControls("g6:status", "g6:native mode=coverflow circular=false top=0 dismissed=0")
            harness.clickStageThenVerifyStatus("spatial_mode_wheel", "g6:status", "g6:native mode=wheel circular=true")
            harness.clickStageThenVerifyStatus(
                "spatial_mode_accordion",
                "g6:status",
                "g6:native mode=accordion circular=false",
            )
            harness.clickStageThenVerifyStatus("spatial_mode_cube", "g6:status", "g6:native mode=cube circular=false")
            harness.clickStageThenVerifyStatus("spatial_mode_book", "g6:status", "g6:native mode=book circular=false")
            harness.clickStageThenVerifyStatus("spatial_mode_helix", "g6:status", "g6:native mode=helix circular=false")
            harness.clickStageThenVerifyStatus(
                "spatial_mode_deck",
                "g6:status",
                "g6:native mode=deck circular=false top=0 dismissed=0",
            )
            harness.clickStageThenVerifyStatus(
                "spatial_deck_like",
                "g6:status",
                "g6:native mode=deck circular=false top=1 dismissed=1 action=dismiss:right",
            )
            harness.clickStageThenVerifyStatus(
                "spatial_deck_nope",
                "g6:status",
                "g6:native mode=deck circular=false top=2 dismissed=2 action=dismiss:left",
            )
            harness.clickStageThenVerifyStatus(
                "spatial_deck_undo",
                "g6:status",
                "g6:native mode=deck circular=false top=1 dismissed=1 action=undo",
            )
            harness.clickTag("spatial_deck_undo")
            harness.openControls()
            harness.awaitStatus("g6:status", "g6:native mode=deck circular=false top=0 dismissed=0 action=undo")
            harness.clickTag("engine:view")
            harness.awaitStatus("g6:status", "g6:view mode=deck")
            harness.closeControls()
            assertNotNull(harness.awaitNode("spatial_stage"))
            harness.clickStageThenVerifyStatus(
                "spatial_deck_like",
                "g6:status",
                "g6:view mode=deck circular=false top=1 dismissed=1 action=dismiss:right",
            )
            harness.clickStageThenVerifyStatus(
                "spatial_deck_undo",
                "g6:status",
                "g6:view mode=deck circular=false top=0 dismissed=0 action=undo",
            )
            harness.clickStageThenVerifyStatus("spatial_mode_coverflow", "g6:status", "g6:view mode=coverflow")
            harness.clickStageThenVerifyStatus("spatial_mode_wheel", "g6:status", "g6:view mode=wheel circular=true")
            harness.clickTag("spatial_mode_cube")
            harness.openControls()
            harness.awaitStatus("g6:status", "g6:view mode=cube")
            harness.clickTag("engine:native")
            harness.awaitStatus("g6:status", "g6:native mode=cube")
        }
    }

    @Test
    fun activityRecreationPreservesSelectedScreenAndEngine() {
        harness.launchShowcase(screen = "g1", engine = "native").use { scenario ->
            harness.openControls()
            harness.awaitStatus("g1:status", "g1:native")
            harness.closeControls()
            harness.clickTag("stage:back")
            harness.ensureTagVisible("home:topic_g3")
            harness.clickTag("home:topic_g3")
            harness.openControls()
            harness.awaitStatus("g3:status", "g3:native")
            harness.clickTag("engine:view")
            harness.awaitStatus("g3:status", "g3:view")
            scenario.recreate()
            harness.openControls()
            harness.awaitStatus("g3:status", "g3:view")
        }
    }
}
