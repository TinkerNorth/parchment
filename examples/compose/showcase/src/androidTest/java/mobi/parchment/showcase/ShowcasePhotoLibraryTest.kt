// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcasePhotoLibraryTest {
    private val harness = ShowcaseTestHarness()

    @Test
    fun g2PhotosMorphPrependDropAndBackReturn() {
        harness.launchShowcase(screen = "g2", engine = "native").use {
            harness.verifyStatusInControls("g2:status", "g2:native mode=grid count=18")
            harness.clickStageThenVerifyStatus("g2:mode_masonry", "g2:status", "mode=masonry")
            harness.clickStageThenVerifyStatus("g2:mode_justified", "g2:status", "mode=justified")
            harness.clickTag("g2:mode_carousel")
            harness.openControls()
            harness.awaitStatus("g2:status", "mode=carousel")
            harness.clickTag("g2:prepend")
            harness.awaitStatus("g2:status", "count=19")
            harness.clickTag("g2:detail")
            harness.awaitStatus("g2:status", "detail=open")
            harness.clickTag("g2:back_cancel")
            harness.awaitStatus("g2:status", "detail=open back=false")
            harness.clickTag("g2:back_commit")
            harness.awaitStatus("g2:status", "detail=closed back=true")
            harness.clickTag("g2:drop_sel")
            harness.awaitStatus("g2:status", "count=18")
            harness.clickTag("engine:view")
            harness.awaitStatus("g2:status", "g2:view")
            harness.clickTag("engine:foundation")
            harness.awaitStatus("g2:status", "g2:foundation")
        }
    }

    @Test
    fun g2PhotosPinchZoomColumnTiersNativeAndView() {
        harness.launchShowcase(screen = "g2", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g2:status", "g2:native mode=grid count=18")
            harness.closeControls()
            harness.clickTag("g2:mode_masonry")
            harness.openControls()
            harness.awaitStatusMatching("g2:status", "mode=masonry with cols=2") { value ->
                value.contains("mode=masonry") && value.contains("cols=2")
            }
            harness.clickTag("g2:zoom_in")
            harness.awaitStatus("g2:status", "cols=1")
            harness.clickTag("g2:zoom_out")
            harness.awaitStatus("g2:status", "cols=2")
            harness.clickTag("g2:zoom_out")
            harness.awaitStatus("g2:status", "cols=3")
            harness.clickTag("engine:view")
            harness.awaitStatusMatching("g2:status", "g2:view with cols=3") { value ->
                value.contains("g2:view") && value.contains("cols=3")
            }
        }
    }

    @Test
    fun g2PhotosLassoSelectionAndFoldBookPosture() {
        harness.launchShowcase(screen = "g2", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g2:status", "g2:native mode=grid count=18")
            harness.awaitStatus("g2:status", "selCount=0")
            harness.clickTag("g2:lasso_demo")
            harness.awaitStatus("g2:status", "selCount=3")

            harness.clickTag("showcase:fold_toggle")
            harness.awaitStatus("showcase:fold_toggle", "Fold: Book")
            harness.awaitStatus("g2:status", "g2:native mode=grid count=18")
            harness.awaitStatus("g2:status", "selCount=3")

            harness.closeControls()
            harness.clickTag("g2:mode_masonry")
            harness.openControls()
            harness.awaitStatus("g2:status", "g2:native mode=masonry count=18")
            harness.awaitStatus("g2:status", "selCount=3")

            harness.clickTag("showcase:fold_toggle")
            harness.awaitStatus("showcase:fold_toggle", "Fold: Tabletop")
            harness.clickTag("showcase:fold_toggle")
            harness.awaitStatus("showcase:fold_toggle", "Fold: Flat")
            harness.awaitStatus("g2:status", "g2:native mode=masonry count=18")
        }
    }
}
