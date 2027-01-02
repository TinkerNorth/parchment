// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcaseTravelAndMediaTest {
    private val harness = ShowcaseTestHarness()

    @Test
    fun g4TravelParallaxChapterHandoffsAndReducedMotion() {
        harness.launchShowcase(screen = "g4", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g4:status", "g4:native note=0 ch=0 phase=intro")
            harness.clickTag("g4:end")
            harness.awaitStatus("g4:status", "note=5 ch=2 phase=cut owner=toolbar")
            harness.clickTag("g4:reverse")
            harness.awaitStatus("g4:status", "note=4 ch=2 phase=reveal owner=reverse")
            harness.clickTag("g4:mid")
            harness.awaitStatus("g4:status", "note=3 ch=1 phase=hold")
            harness.clickTag("engine:view")
            harness.awaitStatus("g4:status", "g4:view")
            harness.clickTag("g4:motion")
            harness.awaitStatus("g4:status", "motion=false")
            harness.clickTag("engine:foundation")
            harness.awaitStatus("g4:status", "g4:foundation")
        }
    }

    @Test
    fun g5MediaPaginationOfflineErrorRetryAndSeekCoalescing() {
        harness.launchShowcase(screen = "g5", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g5:status", "g5:native pages=0 clips=8")
            harness.clickTag("g5:next_page")
            harness.awaitStatus("g5:status", "pages=0,1 clips=16")
            harness.clickTag("g5:next_page")
            harness.awaitStatus("g5:status", "pages=1,2 clips=16")
            harness.clickTag("g5:seek_15")
            harness.clickTag("g5:seek_30")
            harness.clickTag("g5:flush_seek")
            harness.awaitStatus("g5:status", "pos=30000 drop=1")
            harness.clickTag("g5:replace_src")
            harness.awaitStatus("g5:status", "gen=2 pos=0")
            harness.clickTag("g5:error")
            harness.closeControls()
            assertNotNull(harness.awaitNode("action:retry"))
            harness.clickTag("action:retry")
            harness.openControls()
            harness.awaitStatus("g5:status", "g5:native")
            harness.clickTag("engine:view")
            harness.awaitStatus("g5:status", "g5:view")
            harness.clickTag("engine:foundation")
            harness.awaitStatus("g5:status", "g5:foundation")
        }
    }

    @Test
    fun g5MediaPlaybackFocusAndViewabilityImpressions() {
        harness.launchShowcase(screen = "g5", engine = "native").use {
            harness.openControls()
            val focusPattern = Regex("focus=(\\d+)")
            val nextPattern = Regex("next=(\\d+)")
            val impPattern = Regex("imp=(\\d+)")
            val status =
                harness.awaitStatusMatching("g5:status", "g5:native with non-zero focus, next, and imp>0") { value ->
                    val focus =
                        focusPattern
                            .find(value)
                            ?.groupValues
                            ?.get(1)
                            ?.toLongOrNull() ?: 0L
                    val next =
                        nextPattern
                            .find(value)
                            ?.groupValues
                            ?.get(1)
                            ?.toLongOrNull() ?: 0L
                    val imp =
                        impPattern
                            .find(value)
                            ?.groupValues
                            ?.get(1)
                            ?.toIntOrNull() ?: 0
                    value.contains("g5:native") && focus > 0L && next > 0L && imp > 0
                }
            assertTrue("Expected positive playback focus and impressions in '$status'", status.contains("g5:native"))
        }
    }
}
