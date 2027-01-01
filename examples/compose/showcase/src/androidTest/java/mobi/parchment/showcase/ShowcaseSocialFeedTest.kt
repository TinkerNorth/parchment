// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcaseSocialFeedTest {
    private val harness = ShowcaseTestHarness()

    @Test
    fun g1SocialPrepend50MaintainsAnchorAndJumpPill() {
        harness.launchShowcase(screen = "g1", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g1:status", "g1:native shelves=6 top=101 react=1 note=draft")
            harness.clickTag("g1:prepend_50")
            harness.awaitStatusMatching("g1:status", "shelves=56 and new=50") { value ->
                value.contains("shelves=56") && value.contains("new=50")
            }
            harness.closeControls()
            assertNotNull(harness.awaitNode("g1:jump_new"))
            harness.clickTag("g1:jump_new")
            harness.openControls()
            harness.awaitStatus("g1:status", "new=0")
        }
    }

    @Test
    fun g1SocialViewHostPrependAndNewPostsPill() {
        harness.launchShowcase(screen = "g1", engine = "view").use {
            harness.openControls()
            harness.awaitStatus("g1:status", "g1:view shelves=6 top=101")
            harness.clickTag("g1:prepend_50")
            harness.awaitStatusMatching("g1:status", "g1:view shelves=56 and new=50") { value ->
                value.contains("g1:view shelves=56") && value.contains("new=50")
            }
            harness.closeControls()
            assertNotNull(harness.awaitNode("g1:jump_new"))
            harness.clickTag("g1:jump_new")
            harness.openControls()
            harness.awaitStatusMatching("g1:status", "g1:view shelves=56 and new=0") { value ->
                value.contains("g1:view shelves=56") && value.contains("new=0")
            }
        }
    }

    @Test
    fun g3AndG1RealTouchScrollParityAcrossEngines() {
        val engines = listOf("native", "view", "foundation")
        harness.launchShowcase(screen = "g3", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g3:status", "g3:native mode=issue rows=10")
            harness.clickTag("g3:million")
            for (engine in engines) {
                harness.openControls()
                if (engine != "native") harness.clickTag("engine:$engine")
                harness.awaitStatus("g3:status", "g3:$engine mode=1M")
                harness.closeControls()
                harness.verifyTouchSwipeAdvancesFeed("G3($engine)", ARCHIVE_ROW_PATTERN)
            }
        }
        harness.launchShowcase(screen = "g1", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g1:status", "g1:native shelves=6")
            harness.clickTag("g1:prepend_50")
            harness.awaitStatus("g1:status", "shelves=56")
            harness.closeControls()
            harness.clickTag("g1:jump_new")
            harness.openControls()
            harness.awaitStatus("g1:status", "new=0")
            for (engine in engines) {
                harness.openControls()
                if (engine != "native") harness.clickTag("engine:$engine")
                harness.awaitStatus("g1:status", "g1:$engine shelves=56")
                harness.closeControls()
                harness.verifyTouchSwipeAdvancesFeed("G1($engine)", SOCIAL_SHELF_PATTERN)
            }
        }
    }

    private companion object {
        val ARCHIVE_ROW_PATTERN = Regex("Archive Row #(\\d+)")
        val SOCIAL_SHELF_PATTERN = Regex("(?:New #\\d+-(\\d+)|Shelf (\\d+))")
    }
}
