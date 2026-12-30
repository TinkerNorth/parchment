// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class ShowcaseScreensTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui = ShowcaseUiDriver(instrumentation)
    private val gestures = ShowcaseGestureDriver(ui, instrumentation)

    @Test
    fun g1SocialMoveDeleteReactAndEngineSwitch() {
        launchShowcase(screen = "g1", engine = "native").use {
            ui.openControls()
            awaitStatus("g1:status", "g1:native shelves=6 top=101 react=1 note=draft")
            clickTag("g1:move_s4")
            awaitStatus("g1:status", "top=104")
            clickTag("g1:react")
            awaitStatus("g1:status", "react=5")
            clickTag("g1:edit")
            awaitStatus("g1:status", "note=edited")
            clickTag("g1:delete_first")
            awaitStatus("g1:status", "shelves=5 top=101")
            clickTag("engine:view")
            awaitStatus("g1:status", "g1:view shelves=5")
            clickTag("engine:foundation")
            awaitStatus("g1:status", "g1:foundation shelves=5")
        }
    }

    @Test
    fun g2PhotosMorphPrependDropAndBackReturn() {
        launchShowcase(screen = "g2", engine = "native").use {
            verifyStatusInControls("g2:status", "g2:native mode=grid count=18")
            clickStageThenVerifyStatus("g2:mode_masonry", "g2:status", "mode=masonry")
            clickStageThenVerifyStatus("g2:mode_justified", "g2:status", "mode=justified")
            clickTag("g2:mode_carousel")
            ui.openControls()
            awaitStatus("g2:status", "mode=carousel")
            clickTag("g2:prepend")
            awaitStatus("g2:status", "count=19")
            clickTag("g2:detail")
            awaitStatus("g2:status", "detail=open")
            clickTag("g2:back_cancel")
            awaitStatus("g2:status", "detail=open back=false")
            clickTag("g2:back_commit")
            awaitStatus("g2:status", "detail=closed back=true")
            clickTag("g2:drop_sel")
            awaitStatus("g2:status", "count=18")
            clickTag("engine:view")
            awaitStatus("g2:status", "g2:view")
            clickTag("engine:foundation")
            awaitStatus("g2:status", "g2:foundation")
        }
    }

    @Test
    fun g2PhotosCarouselPresetsIndicatorAndAutoPlay() {
        launchShowcase(screen = "g2", engine = "native").use {
            ui.openControls()
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            ui.closeControls()
            clickTag("g2:mode_carousel")
            val initialIndicator = awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected page indicator semantics, got '$initialIndicator'",
                initialIndicator.startsWith("Page "),
            )

            ui.openControls()
            awaitStatus("g2:status", "mode=carousel")
            awaitStatus("g2:status", "preset=centered_hero autoplay=false")
            clickTag("g2:preset_hero")
            awaitStatus("g2:status", "preset=hero autoplay=false")
            clickTag("g2:preset_multi_browse")
            awaitStatus("g2:status", "preset=multi_browse autoplay=false")
            clickTag("g2:preset_uncontained")
            awaitStatus("g2:status", "preset=uncontained autoplay=false")
            clickTag("g2:preset_full_screen")
            awaitStatus("g2:status", "preset=full_screen autoplay=false")
            clickTag("g2:preset_centered_hero")
            awaitStatus("g2:status", "preset=centered_hero autoplay=false")

            clickTag("g2:carousel_autoplay")
            awaitStatus("g2:status", "preset=centered_hero autoplay=true")
            ui.closeControls()
            val activeIndicator = awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected segmented indicator semantics, got '$activeIndicator'",
                activeIndicator.startsWith("Page "),
            )
            ui.openControls()
            clickTag("g2:carousel_autoplay")
            awaitStatus("g2:status", "preset=centered_hero autoplay=false")

            clickTag("engine:view")
            awaitStatus("g2:status", "g2:view mode=carousel")
            clickTag("g2:preset_multi_browse")
            awaitStatus("g2:status", "preset=multi_browse")
            clickTag("g2:preset_full_screen")
            awaitStatus("g2:status", "preset=full_screen")
        }
    }

    @Test
    fun g3PublicationPrefaceNamedJumpMissingFallbackAndMillionRows() {
        launchShowcase(screen = "g3", engine = "native").use {
            ui.openControls()
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            clickTag("g3:preface")
            awaitStatus("g3:status", "rows=11")
            clickTag("g3:jump_feature")
            awaitStatus("g3:status", "jump=hit:3006")
            clickTag("g3:jump_missing")
            awaitStatus("g3:status", "jump=fallback:999999")
            clickTag("g3:remove_ch2")
            awaitStatus("g3:status", "jump=drop_ch2")
            clickTag("g3:jump_750k")
            val visPattern = Regex("vis=(\\d+)")
            val millionStatus =
                awaitStatusMatching("g3:status", "mode=1M rows=1000000 first=750000 with vis>0") { value ->
                    val found = visPattern.find(value)
                    val count = if (found != null) found.groupValues[1].toInt() else 0
                    value.contains("mode=1M rows=1000000 first=750000") && count > 0
                }
            val visMatch = requireNotNull(visPattern.find(millionStatus)) { "Missing visible count in $millionStatus" }
            val visCount = visMatch.groupValues[1].toInt()
            assertTrue("Expected bounded working set (1..40), got $visCount", visCount in 1..40)
            clickTag("engine:view")
            awaitStatus("g3:status", "g3:view mode=1M")
            clickTag("engine:foundation")
            awaitStatus("g3:status", "g3:foundation mode=1M")
        }
    }

    @Test
    fun g4TravelParallaxChapterHandoffsAndReducedMotion() {
        launchShowcase(screen = "g4", engine = "native").use {
            ui.openControls()
            awaitStatus("g4:status", "g4:native note=0 ch=0 phase=intro")
            clickTag("g4:end")
            awaitStatus("g4:status", "note=5 ch=2 phase=cut owner=toolbar")
            clickTag("g4:reverse")
            awaitStatus("g4:status", "note=4 ch=2 phase=reveal owner=reverse")
            clickTag("g4:mid")
            awaitStatus("g4:status", "note=3 ch=1 phase=hold")
            clickTag("engine:view")
            awaitStatus("g4:status", "g4:view")
            clickTag("g4:motion")
            awaitStatus("g4:status", "motion=false")
            clickTag("engine:foundation")
            awaitStatus("g4:status", "g4:foundation")
        }
    }

    @Test
    fun g5MediaPaginationOfflineErrorRetryAndSeekCoalescing() {
        launchShowcase(screen = "g5", engine = "native").use {
            ui.openControls()
            awaitStatus("g5:status", "g5:native pages=0 clips=8")
            clickTag("g5:next_page")
            awaitStatus("g5:status", "pages=0,1 clips=16")
            clickTag("g5:next_page")
            awaitStatus("g5:status", "pages=1,2 clips=16")
            clickTag("g5:seek_15")
            clickTag("g5:seek_30")
            clickTag("g5:flush_seek")
            awaitStatus("g5:status", "pos=30000 drop=1")
            clickTag("g5:replace_src")
            awaitStatus("g5:status", "gen=2 pos=0")
            clickTag("g5:error")
            ui.closeControls()
            assertNotNull(awaitNode("action:retry"))
            clickTag("action:retry")
            ui.openControls()
            awaitStatus("g5:status", "g5:native")
            clickTag("engine:view")
            awaitStatus("g5:status", "g5:view")
            clickTag("engine:foundation")
            awaitStatus("g5:status", "g5:foundation")
        }
    }

    @Test
    fun g6SpatialGalleryModesCardDeckUndoAndEngineSwitch() {
        launchShowcase(screen = "g6", engine = "native").use {
            assertNotNull(awaitNode("spatial_stage"))
            verifyStatusInControls("g6:status", "g6:native mode=coverflow circular=false top=0 dismissed=0")
            clickStageThenVerifyStatus("spatial_mode_wheel", "g6:status", "g6:native mode=wheel circular=true")
            clickStageThenVerifyStatus("spatial_mode_accordion", "g6:status", "g6:native mode=accordion circular=false")
            clickStageThenVerifyStatus("spatial_mode_cube", "g6:status", "g6:native mode=cube circular=false")
            clickStageThenVerifyStatus("spatial_mode_book", "g6:status", "g6:native mode=book circular=false")
            clickStageThenVerifyStatus("spatial_mode_helix", "g6:status", "g6:native mode=helix circular=false")
            clickStageThenVerifyStatus(
                "spatial_mode_deck",
                "g6:status",
                "g6:native mode=deck circular=false top=0 dismissed=0",
            )
            clickStageThenVerifyStatus(
                "spatial_deck_like",
                "g6:status",
                "g6:native mode=deck circular=false top=1 dismissed=1 action=dismiss:right",
            )
            clickStageThenVerifyStatus(
                "spatial_deck_nope",
                "g6:status",
                "g6:native mode=deck circular=false top=2 dismissed=2 action=dismiss:left",
            )
            clickStageThenVerifyStatus(
                "spatial_deck_undo",
                "g6:status",
                "g6:native mode=deck circular=false top=1 dismissed=1 action=undo",
            )
            clickTag("spatial_deck_undo")
            ui.openControls()
            awaitStatus("g6:status", "g6:native mode=deck circular=false top=0 dismissed=0 action=undo")
            clickTag("engine:view")
            awaitStatus("g6:status", "g6:view mode=deck")
            ui.closeControls()
            assertNotNull(awaitNode("spatial_stage"))
            clickStageThenVerifyStatus(
                "spatial_deck_like",
                "g6:status",
                "g6:view mode=deck circular=false top=1 dismissed=1 action=dismiss:right",
            )
            clickStageThenVerifyStatus(
                "spatial_deck_undo",
                "g6:status",
                "g6:view mode=deck circular=false top=0 dismissed=0 action=undo",
            )
            clickStageThenVerifyStatus("spatial_mode_coverflow", "g6:status", "g6:view mode=coverflow")
            clickStageThenVerifyStatus("spatial_mode_wheel", "g6:status", "g6:view mode=wheel circular=true")
            clickTag("spatial_mode_cube")
            ui.openControls()
            awaitStatus("g6:status", "g6:view mode=cube")
            clickTag("engine:native")
            awaitStatus("g6:status", "g6:native mode=cube")
        }
    }

    @Test
    fun activityRecreationPreservesSelectedScreenAndEngine() {
        launchShowcase(screen = "g1", engine = "native").use { scenario ->
            ui.openControls()
            awaitStatus("g1:status", "g1:native")
            ui.closeControls()
            clickTag("stage:back")
            gestures.ensureTagVisible("home:topic_g3")
            clickTag("home:topic_g3")
            ui.openControls()
            awaitStatus("g3:status", "g3:native")
            clickTag("engine:view")
            awaitStatus("g3:status", "g3:view")
            scenario.recreate()
            ui.openControls()
            awaitStatus("g3:status", "g3:view")
        }
    }

    @Test
    fun g2PhotosPinchZoomColumnTiersNativeAndView() {
        launchShowcase(screen = "g2", engine = "native").use {
            ui.openControls()
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            ui.closeControls()
            clickTag("g2:mode_masonry")
            ui.openControls()
            awaitStatusMatching("g2:status", "mode=masonry with cols=2") { value ->
                value.contains("mode=masonry") && value.contains("cols=2")
            }
            clickTag("g2:zoom_in")
            awaitStatus("g2:status", "cols=1")
            clickTag("g2:zoom_out")
            awaitStatus("g2:status", "cols=2")
            clickTag("g2:zoom_out")
            awaitStatus("g2:status", "cols=3")
            clickTag("engine:view")
            awaitStatusMatching("g2:status", "g2:view with cols=3") { value ->
                value.contains("g2:view") && value.contains("cols=3")
            }
        }
    }

    @Test
    fun g1SocialPrepend50MaintainsAnchorAndJumpPill() {
        launchShowcase(screen = "g1", engine = "native").use {
            ui.openControls()
            awaitStatus("g1:status", "g1:native shelves=6 top=101 react=1 note=draft")
            clickTag("g1:prepend_50")
            awaitStatusMatching("g1:status", "shelves=56 and new=50") { value ->
                value.contains("shelves=56") && value.contains("new=50")
            }
            ui.closeControls()
            assertNotNull(awaitNode("g1:jump_new"))
            clickTag("g1:jump_new")
            ui.openControls()
            awaitStatus("g1:status", "new=0")
        }
    }

    @Test
    fun g5MediaPlaybackFocusAndViewabilityImpressions() {
        launchShowcase(screen = "g5", engine = "native").use {
            ui.openControls()
            val focusPattern = Regex("focus=(\\d+)")
            val nextPattern = Regex("next=(\\d+)")
            val impPattern = Regex("imp=(\\d+)")
            val status =
                awaitStatusMatching("g5:status", "g5:native with non-zero focus, next, and imp>0") { value ->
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

    @Test
    fun g3PublicationAccordionCollapseExpandAndFoldPostureToggle() {
        launchShowcase(screen = "g3", engine = "native").use {
            ui.openControls()
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            awaitStatus("g3:status", "exp=3")
            ui.closeControls()
            gestures.ensureTagVisible("g3:chapter_0")
            clickTag("g3:chapter_0")
            ui.openControls()
            awaitStatus("g3:status", "exp=2")
            ui.closeControls()
            gestures.ensureTagVisible("g3:chapter_0")
            clickTag("g3:chapter_0")
            ui.openControls()
            awaitStatus("g3:status", "exp=3")

            awaitStatus("showcase:fold_toggle", "Fold: Flat")
            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Book")
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Tabletop")
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Flat")
            awaitStatus("g3:status", "exp=3")
        }
    }

    @Test
    fun g2PhotosLassoSelectionAndFoldBookPosture() {
        launchShowcase(screen = "g2", engine = "native").use {
            ui.openControls()
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            awaitStatus("g2:status", "selCount=0")
            clickTag("g2:lasso_demo")
            awaitStatus("g2:status", "selCount=3")

            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Book")
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            awaitStatus("g2:status", "selCount=3")

            ui.closeControls()
            clickTag("g2:mode_masonry")
            ui.openControls()
            awaitStatus("g2:status", "g2:native mode=masonry count=18")
            awaitStatus("g2:status", "selCount=3")

            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Tabletop")
            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Flat")
            awaitStatus("g2:status", "g2:native mode=masonry count=18")
        }
    }

    @Test
    fun g3AndG1RealTouchScrollParityAcrossEngines() {
        val engines = listOf("native", "view", "foundation")
        launchShowcase(screen = "g3", engine = "native").use {
            ui.openControls()
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            clickTag("g3:million")
            for (engine in engines) {
                ui.openControls()
                if (engine != "native") clickTag("engine:$engine")
                awaitStatus("g3:status", "g3:$engine mode=1M")
                ui.closeControls()
                verifyTouchSwipeAdvancesFeed("G3($engine)", ARCHIVE_ROW_PATTERN)
            }
        }
        launchShowcase(screen = "g1", engine = "native").use {
            ui.openControls()
            awaitStatus("g1:status", "g1:native shelves=6")
            clickTag("g1:prepend_50")
            awaitStatus("g1:status", "shelves=56")
            ui.closeControls()
            clickTag("g1:jump_new")
            ui.openControls()
            awaitStatus("g1:status", "new=0")
            for (engine in engines) {
                ui.openControls()
                if (engine != "native") clickTag("engine:$engine")
                awaitStatus("g1:status", "g1:$engine shelves=56")
                ui.closeControls()
                verifyTouchSwipeAdvancesFeed("G1($engine)", SOCIAL_SHELF_PATTERN)
            }
        }
    }

    @Test
    fun g6SpatialCenteringInteractivePinAndViewDeckEmptyReset() {
        launchShowcase(screen = "g6", engine = "native").use {
            ui.openControls()
            awaitStatus("g6:status", "g6:native mode=coverflow circular=false top=0 dismissed=0")
            ui.closeControls()
            gestures.awaitSpatialCard01Centered("CoverFlow 3D")
            awaitStatus("spatial_card_star_6001", "★ Pin")
            clickTag("spatial_card_star_6001")
            awaitStatus("spatial_card_star_6001", "★ Pinned")
            ui.openControls()
            awaitStatus("g6:status", "action=pin:6001")
            awaitStatus("g6:status", "pinned=1")
            ui.closeControls()

            clickTag("spatial_mode_wheel")
            ui.openControls()
            awaitStatus("g6:status", "g6:native mode=wheel circular=true")
            ui.closeControls()
            gestures.awaitSpatialCard01Centered("Cylindrical Wheel")

            ui.openControls()
            clickTag("engine:view")
            awaitStatus("g6:status", "g6:view mode=wheel")
            ui.closeControls()
            clickTag("spatial_mode_deck")
            ui.openControls()
            awaitStatus("g6:status", "g6:view mode=deck circular=false top=0 dismissed=0")
            ui.closeControls()
            for (expected in 1..SPATIAL_DECK_CARD_COUNT) {
                clickTag("spatial_deck_like")
                awaitStatus("spatial_deck_undo", "Undo ($expected)")
                ui.waitForIdle()
            }
            assertNotNull(awaitNode("spatial_deck_empty_reset"))
            clickTag("spatial_deck_empty_reset")
            ui.openControls()
            awaitStatus("g6:status", "g6:view mode=deck circular=false top=0 dismissed=0 action=reset")
        }
    }

    @Test
    fun g3IssueCollapsedAccordionJumpFeatureAndViewHostJump750K() {
        launchShowcase(screen = "g3", engine = "native").use {
            ui.openControls()
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            awaitStatus("g3:status", "exp=3")
            ui.closeControls()
            gestures.ensureTagVisible("g3:chapter_1")
            clickTag("g3:chapter_1")
            ui.openControls()
            awaitStatus("g3:status", "exp=2")
            clickTag("g3:jump_feature")
            awaitStatusMatching("g3:status", "g3:native exp=3 and jump=hit:3006") { value ->
                value.contains("g3:native mode=issue") && value.contains("exp=3") && value.contains("jump=hit:3006")
            }

            clickTag("engine:view")
            awaitStatus("g3:status", "g3:view mode=issue")
            clickTag("g3:jump_750k")
            awaitStatusMatching("g3:status", "g3:view mode=1M first=750000 with vis>0") { value ->
                val visCount =
                    VIS_COUNT_PATTERN
                        .find(value)
                        ?.groupValues
                        ?.get(1)
                        ?.toIntOrNull() ?: 0
                value.contains("g3:view mode=1M") && value.contains("first=750000") && visCount > 0
            }
        }
    }

    @Test
    fun g1SocialViewHostPrependAndNewPostsPill() {
        launchShowcase(screen = "g1", engine = "view").use {
            ui.openControls()
            awaitStatus("g1:status", "g1:view shelves=6 top=101")
            clickTag("g1:prepend_50")
            awaitStatusMatching("g1:status", "g1:view shelves=56 and new=50") { value ->
                value.contains("g1:view shelves=56") && value.contains("new=50")
            }
            ui.closeControls()
            assertNotNull(awaitNode("g1:jump_new"))
            clickTag("g1:jump_new")
            ui.openControls()
            awaitStatusMatching("g1:status", "g1:view shelves=56 and new=0") { value ->
                value.contains("g1:view shelves=56") && value.contains("new=0")
            }
        }
    }

    private fun verifyStatusInControls(
        statusTag: String,
        expectedSubstring: String,
    ) {
        ui.openControls()
        awaitStatus(statusTag, expectedSubstring)
        ui.closeControls()
    }

    private fun clickStageThenVerifyStatus(
        stageTag: String,
        statusTag: String,
        expectedSubstring: String,
    ) {
        clickTag(stageTag)
        verifyStatusInControls(statusTag, expectedSubstring)
    }

    private fun launchShowcase(
        screen: String,
        engine: String,
        loadState: String = "ready",
    ): ActivityScenario<ShowcaseActivity> = ui.launchShowcase(screen, engine, loadState)

    private fun clickTag(tag: String) = ui.clickTag(tag)

    private fun awaitNode(tag: String): AccessibilityNodeInfo = ui.awaitNode(tag)

    private fun awaitNodeDescription(
        tag: String,
        expectedSubstring: String,
    ): String = ui.awaitNodeDescription(tag, expectedSubstring)

    private fun awaitStatus(
        tag: String,
        expectedSubstring: String,
    ): String = ui.awaitStatus(tag, expectedSubstring)

    private fun awaitStatusMatching(
        tag: String,
        description: String,
        predicate: (String) -> Boolean,
    ): String = ui.awaitStatusMatching(tag, description, predicate)

    private fun verifyTouchSwipeAdvancesFeed(
        label: String,
        pattern: Regex,
    ) = gestures.verifyTouchSwipeAdvancesFeed(label, pattern)

    private companion object {
        const val SPATIAL_DECK_CARD_COUNT: Int = 12
        val ARCHIVE_ROW_PATTERN = Regex("Archive Row #(\\d+)")
        val SOCIAL_SHELF_PATTERN = Regex("(?:New #\\d+-(\\d+)|Shelf (\\d+))")
        val VIS_COUNT_PATTERN = Regex("vis=(\\d+)")
    }
}

private const val POLL_TIMEOUT_MS: Long = 5_000L
private const val POLL_INTERVAL_MS: Long = 50L
private const val SWIPE_STEPS: Int = 10
private const val SWIPE_STEP_SLEEP_MS: Long = 14L
private const val SWIPE_START_FRACTION: Float = 0.80f
private const val SWIPE_END_FRACTION: Float = 0.20f
private const val REVEAL_SWIPE_START_FRACTION: Float = 0.78f
private const val REVEAL_SWIPE_END_FRACTION: Float = 0.30f
private const val MAX_REVEAL_SWIPES: Int = 8
private const val MIN_SWIPE_SPAN_PX: Float = 60f
private const val SWIPE_BOTTOM_INSET_PX: Int = 48
private const val MIN_ADVANCE_SHIFT_PX: Int = 30
private const val CENTER_TOLERANCE_DIVISOR: Int = 10
private const val MIN_CENTER_TOLERANCE_PX: Int = 24
private val TRAVEL_STAGE_CARD_PATTERN: Regex = Regex("FIELD NOTE\\s*/\\s*\\d+")

internal class ShowcaseUiDriver(
    private val instrumentation: Instrumentation,
) {
    fun launchShowcase(
        screen: String? = null,
        engine: String? = null,
        loadState: String? = null,
    ): ActivityScenario<ShowcaseActivity> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                if (screen != null) putExtra(ShowcaseActivity.EXTRA_SCREEN, screen)
                if (engine != null) putExtra(ShowcaseActivity.EXTRA_ENGINE, engine)
                if (loadState != null) putExtra(ShowcaseActivity.EXTRA_LOAD_STATE, loadState)
            }
        return ActivityScenario.launch(intent)
    }

    fun waitForIdle() {
        instrumentation.waitForIdleSync()
    }

    fun openControls() {
        val root = freshRoot()
        val alreadyOpen = root != null && findNode(root) { it.viewIdResourceName == "stage:controls_close" } != null
        if (!alreadyOpen) {
            clickTag("stage:controls_toggle")
            assertNotNull(awaitNode("stage:controls_close"))
        }
    }

    fun closeControls() {
        val root = freshRoot()
        val openNode = if (root != null) findNode(root) { it.viewIdResourceName == "stage:controls_close" } else null
        if (openNode != null) {
            clickTag("stage:controls_close")
            awaitTagGone("stage:controls_close")
        }
    }

    fun clickTag(tag: String) {
        revealInActiveScrollerIfNeeded(tag)
        val node = awaitNode(tag)
        val target = if (node.isClickable) node else node.parent ?: node
        if (!target.isVisibleToUser) {
            val revealed = target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            if (revealed) instrumentation.waitForIdleSync()
        }
        val clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue("Failed to click semantics tag '$tag'", clicked)
        instrumentation.waitForIdleSync()
    }

    private fun revealInActiveScrollerIfNeeded(tag: String) {
        // The stage becomes accessible again after the drawer leaves the tree.
        val scroller =
            if (tag.startsWith("spatial_mode_")) {
                awaitNode("spatial:mode_strip")
            } else {
                freshRoot()?.let { root -> findNode(root) { it.viewIdResourceName == "controls:sheet_scroll" } }
            }
        if (scroller != null && !isVisible(tag)) {
            val id = scroller.viewIdResourceName
            if (!scrollContainerUntilFound(id, tag, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                scrollContainerUntilFound(id, tag, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            }
        }
    }

    private fun isVisible(tag: String): Boolean {
        val root = freshRoot() ?: return false
        return findNode(root) { it.viewIdResourceName == tag }?.isVisibleToUser == true
    }

    private fun scrollContainerUntilFound(
        scrollerTag: String,
        targetTag: String,
        action: Int,
    ): Boolean {
        var remaining = MAX_REVEAL_SWIPES
        var advanced = true
        while (remaining > 0 && advanced && !isVisible(targetTag)) {
            val scroller = awaitNode(scrollerTag)
            val before = viewport(scroller)
            advanced = scroller.actionList.any { it.id == action } && scroller.performAction(action)
            if (advanced) awaitViewportChange(scrollerTag, before)
            remaining--
        }
        return isVisible(targetTag)
    }

    // Compose schedules accessibility scrolling on a later frame. An idle main queue
    // alone does not establish that a swipe has moved, or that it is safe to reverse.
    private fun awaitViewportChange(
        tag: String,
        before: List<Pair<String?, Rect>>,
    ) {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        var previous = before
        while (SystemClock.uptimeMillis() < deadline) {
            val current = viewport(awaitNode(tag))
            if (current != before && current == previous) return
            previous = current
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        check(previous != before) { "Scroll on '$tag' did not advance from $before" }
    }

    private fun viewport(scroller: AccessibilityNodeInfo): List<Pair<String?, Rect>> =
        (0 until scroller.childCount).mapNotNull { index ->
            scroller.getChild(index)?.let { child ->
                child.viewIdResourceName to Rect().also(child::getBoundsInScreen)
            }
        }

    fun clickByContentDescription(description: String) {
        val node = awaitNodeByDescription(description)
        val target = if (node.isClickable) node else node.parent ?: node
        val clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue("Failed to click node with contentDescription '$description'", clicked)
        instrumentation.waitForIdleSync()
    }

    fun freshRoot(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            instrumentation.uiAutomation.clearCache()
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow
        root?.refresh()
        return root
    }

    fun awaitNode(tag: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            if (root != null) {
                val found = findNode(root) { it.viewIdResourceName == tag }
                if (found != null) return found
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for semantics tag '$tag'")
    }

    fun awaitTagGone(tag: String) {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            val found = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
            if (root != null && found == null) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for semantics tag '$tag' to disappear")
    }

    fun awaitNodeByDescription(description: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            if (root != null) {
                val found = findNode(root) { it.contentDescription?.toString() == description }
                if (found != null) return found
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for node with contentDescription '$description'")
    }

    fun awaitNodeDescription(
        tag: String,
        expectedSubstring: String,
    ): String {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        var lastSeen = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            val node = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
            val description = node?.contentDescription?.toString()
            if (description != null) {
                lastSeen = description
                if (description.contains(expectedSubstring)) return description
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError(
            "Timed out waiting for '$tag' description containing '$expectedSubstring'; last='$lastSeen'",
        )
    }

    fun awaitStatus(
        tag: String,
        expectedSubstring: String,
    ): String = awaitStatusMatching(tag, expectedSubstring) { it.contains(expectedSubstring) }

    fun awaitStatusMatching(
        tag: String,
        description: String,
        predicate: (String) -> Boolean,
    ): String {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        var lastSeen = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val value = readStatusValue(tag)
            if (value != null) {
                lastSeen = value
                if (predicate(value)) return value
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for '$tag' matching '$description'; last='$lastSeen'")
    }

    fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = if (predicate(root)) root else null
        var index = 0
        while (found == null && index < root.childCount) {
            val child = root.getChild(index)
            if (child != null) {
                found = findNode(child, predicate)
            }
            index++
        }
        return found
    }

    private fun readStatusValue(tag: String): String? {
        val root = freshRoot()
        val node = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
        if (node == null) return null
        val collected = StringBuilder()
        collectTextRecursive(node, collected)
        val merged = collected.toString().trim()
        return merged.ifEmpty { null }
    }

    private fun collectTextRecursive(
        node: AccessibilityNodeInfo,
        out: StringBuilder,
    ) {
        val text = node.text?.toString()
        if (!text.isNullOrEmpty()) {
            if (out.isNotEmpty()) {
                val appended = out.append(' ')
                check(appended.isNotEmpty())
            }
            val appended = out.append(text)
            check(appended.isNotEmpty())
        }
        for (idx in 0 until node.childCount) {
            node.getChild(idx)?.let { collectTextRecursive(it, out) }
        }
    }
}

internal class ShowcaseGestureDriver(
    private val ui: ShowcaseUiDriver,
    private val instrumentation: Instrumentation,
) {
    fun awaitSpatialCard01Centered(modeLabel: String) {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        var lastReport = "<missing stage or CARD 01 nodes>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = ui.freshRoot()
            if (root != null) {
                val (centered, report) = evaluateCard01Centering(root)
                lastReport = report
                if (centered) return
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("$modeLabel CARD 01 was not horizontally centered inside spatial_stage; $lastReport")
    }

    fun ensureTagVisible(tag: String) {
        val visibleNow = ui.freshRoot()?.let { findVisibleTagNode(it, tag) } != null
        val root = if (visibleNow) null else ui.freshRoot()
        val bounds = if (root != null) Rect().also(root::getBoundsInScreen) else Rect()
        if (!visibleNow && !bounds.isEmpty) {
            val x = bounds.centerX().toFloat()
            val startY = bounds.top + bounds.height() * REVEAL_SWIPE_START_FRACTION
            val endY = bounds.top + bounds.height() * REVEAL_SWIPE_END_FRACTION
            var attempt = 0
            while (attempt < MAX_REVEAL_SWIPES && ui.freshRoot()?.let { findVisibleTagNode(it, tag) } == null) {
                injectVerticalTouchSwipe(x, startY, endY)
                attempt++
            }
        }
    }

    fun swipeTravelStageUpward() {
        ui.waitForIdle()
        val rects = awaitTextPatternBounds("G4(native)", TRAVEL_STAGE_CARD_PATTERN)
        val swipeRegion = computeSwipeRegion(rects)
        val swipeX = swipeRegion.centerX().toFloat()
        val startY = swipeRegion.top + swipeRegion.height() * SWIPE_START_FRACTION
        val endY = swipeRegion.top + swipeRegion.height() * SWIPE_END_FRACTION
        assertTrue("G4(native) travel stage swipe span too short: $swipeRegion", startY - endY >= MIN_SWIPE_SPAN_PX)
        injectVerticalTouchSwipe(swipeX, startY, endY)
    }

    fun verifyTouchSwipeAdvancesFeed(
        label: String,
        pattern: Regex,
    ) {
        ui.waitForIdle()
        val before = awaitMatchingItemBounds(label, pattern)
        val swipeRegion = computeSwipeRegion(before.values)
        val swipeX = swipeRegion.centerX().toFloat()
        val startY = swipeRegion.top + swipeRegion.height() * SWIPE_START_FRACTION
        val endY = swipeRegion.top + swipeRegion.height() * SWIPE_END_FRACTION
        assertTrue("$label swipe span too short: $swipeRegion", startY - endY >= MIN_SWIPE_SPAN_PX)

        injectVerticalTouchSwipe(swipeX, startY, endY)
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        var lastAfter: Map<Long, Rect> = before
        var advanced = false
        while (!advanced && SystemClock.uptimeMillis() < deadline) {
            val current = collectMatchingItemBounds(pattern)
            if (current.isNotEmpty()) {
                lastAfter = current
                advanced = hasAdvancedForward(before, current)
            }
            if (!advanced) SystemClock.sleep(POLL_INTERVAL_MS)
        }
        assertTrue(
            "$label vertical touch swipe did not advance visible items: before=${before.keys}, after=${lastAfter.keys}",
            advanced,
        )
    }

    private fun evaluateCard01Centering(root: AccessibilityNodeInfo): Pair<Boolean, String> {
        val stage = ui.findNode(root) { it.viewIdResourceName == "spatial_stage" }
        val badge = ui.findNode(root) { it.isVisibleToUser && it.text?.toString() == "CARD 01" }
        val star = ui.findNode(root) { it.isVisibleToUser && it.viewIdResourceName == "spatial_card_star_6001" }
        return if (stage == null || badge == null || star == null) {
            false to "stage=${stage != null} badge=${badge != null} star=${star != null}"
        } else {
            val stageRect = Rect().also(stage::getBoundsInScreen)
            val badgeRect = Rect().also(badge::getBoundsInScreen)
            val starRect = Rect().also(star::getBoundsInScreen)
            val valid =
                !stageRect.isEmpty && !badgeRect.isEmpty && !starRect.isEmpty && badgeRect.left < starRect.right
            if (!valid) {
                false to "stage=$stageRect badge=$badgeRect star=$starRect"
            } else {
                val cardCenterX = (badgeRect.left + starRect.right) / 2
                val stageCenterX = stageRect.centerX()
                val deltaPx = abs(cardCenterX - stageCenterX)
                val tolerancePx = maxOf(stageRect.width() / CENTER_TOLERANCE_DIVISOR, MIN_CENTER_TOLERANCE_PX)
                val report =
                    "stage=$stageRect badge=$badgeRect star=$starRect " +
                        "cardCenterX=$cardCenterX stageCenterX=$stageCenterX delta=$deltaPx tol=$tolerancePx"
                (deltaPx <= tolerancePx) to report
            }
        }
    }

    private fun findVisibleTagNode(
        root: AccessibilityNodeInfo,
        tag: String,
    ): AccessibilityNodeInfo? = ui.findNode(root) { it.isVisibleToUser && it.viewIdResourceName == tag }

    private fun awaitMatchingItemBounds(
        label: String,
        pattern: Regex,
    ): Map<Long, Rect> {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val found = collectMatchingItemBounds(pattern)
            if (found.size >= 2) return found
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        val fallback = collectMatchingItemBounds(pattern)
        assertTrue(
            "$label expected visible items matching ${pattern.pattern}, got ${fallback.size}",
            fallback.isNotEmpty(),
        )
        return fallback
    }

    private fun awaitTextPatternBounds(
        label: String,
        pattern: Regex,
    ): List<Rect> {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        var latest: List<Rect> = emptyList()
        while (SystemClock.uptimeMillis() < deadline) {
            latest = collectTextPatternBounds(pattern)
            if (latest.size >= 2) return latest
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        assertTrue(
            "$label expected visible cards matching ${pattern.pattern}, got ${latest.size}",
            latest.isNotEmpty(),
        )
        return latest
    }

    private fun collectMatchingItemBounds(pattern: Regex): Map<Long, Rect> {
        val root = ui.freshRoot() ?: return emptyMap()
        val matches = LinkedHashMap<Long, Rect>()
        collectMatchingNodes(root, pattern, matches)
        return matches
    }

    private fun collectTextPatternBounds(pattern: Regex): List<Rect> {
        val root = ui.freshRoot() ?: return emptyList()
        val rects = ArrayList<Rect>()
        collectMatchingRects(root, pattern, rects)
        return rects
    }

    private fun collectMatchingNodes(
        node: AccessibilityNodeInfo,
        pattern: Regex,
        out: MutableMap<Long, Rect>,
    ) {
        if (node.isVisibleToUser) {
            val text = node.text?.toString()
            val match = if (text != null) pattern.find(text) else null
            val groups = match?.groupValues?.drop(1)
            val id = groups?.firstOrNull { it.isNotEmpty() }?.toLongOrNull()
            if (id != null && id !in out) {
                val rect = Rect().also(node::getBoundsInScreen)
                if (!rect.isEmpty) out[id] = rect
            }
        }
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { collectMatchingNodes(it, pattern, out) }
        }
    }

    private fun collectMatchingRects(
        node: AccessibilityNodeInfo,
        pattern: Regex,
        out: MutableList<Rect>,
    ) {
        if (node.isVisibleToUser) {
            val text = node.text?.toString()
            if (text != null && pattern.containsMatchIn(text)) {
                val rect = Rect().also(node::getBoundsInScreen)
                if (!rect.isEmpty) out += rect
            }
        }
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { collectMatchingRects(it, pattern, out) }
        }
    }

    private fun computeSwipeRegion(rects: Collection<Rect>): Rect {
        val union = Rect()
        for (rect in rects) {
            union.union(rect)
        }
        val rootBounds = Rect()
        ui.freshRoot()?.getBoundsInScreen(rootBounds)
        if (!rootBounds.isEmpty) {
            union.bottom = maxOf(union.bottom, rootBounds.bottom - SWIPE_BOTTOM_INSET_PX)
        }
        return union
    }

    private fun hasAdvancedForward(
        before: Map<Long, Rect>,
        after: Map<Long, Rect>,
    ): Boolean {
        val newItemRevealed = after.keys.any { it !in before.keys }
        val existingShiftedUp =
            before.any { (id, beforeRect) ->
                val afterRect = after[id]
                afterRect != null && afterRect.top <= beforeRect.top - MIN_ADVANCE_SHIFT_PX
            }
        return newItemRevealed || existingShiftedUp
    }

    private fun injectVerticalTouchSwipe(
        x: Float,
        startY: Float,
        endY: Float,
    ) {
        val uiAutomation = instrumentation.uiAutomation
        val downTime = SystemClock.uptimeMillis()
        injectTouchEvent(uiAutomation, downTime, downTime, MotionEvent.ACTION_DOWN, x to startY)
        for (step in 1..SWIPE_STEPS) {
            SystemClock.sleep(SWIPE_STEP_SLEEP_MS)
            val frac = step.toFloat() / SWIPE_STEPS.toFloat()
            val y = startY + (endY - startY) * frac
            injectTouchEvent(uiAutomation, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x to y)
        }
        SystemClock.sleep(SWIPE_STEP_SLEEP_MS)
        injectTouchEvent(uiAutomation, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x to endY)
        instrumentation.waitForIdleSync()
    }

    private fun injectTouchEvent(
        uiAutomation: UiAutomation,
        downTime: Long,
        eventTime: Long,
        action: Int,
        coords: Pair<Float, Float>,
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, coords.first, coords.second, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            val injected = uiAutomation.injectInputEvent(event, true)
            assertTrue("Failed to inject touch event action=$action", injected)
        } finally {
            event.recycle()
        }
    }
}
