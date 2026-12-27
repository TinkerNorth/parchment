// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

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

@RunWith(AndroidJUnit4::class)
class ShowcaseScreensTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun g1SocialMoveDeleteReactAndEngineSwitch() {
        launchShowcase(screen = "g1", engine = "native").use {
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
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            clickTag("g2:mode_masonry")
            awaitStatus("g2:status", "mode=masonry")
            clickTag("g2:mode_justified")
            awaitStatus("g2:status", "mode=justified")
            clickTag("g2:mode_carousel")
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
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            clickTag("g2:mode_carousel")
            awaitStatus("g2:status", "mode=carousel")
            awaitStatus("g2:status", "preset=centered_hero autoplay=false")
            val initialIndicator = awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected page indicator semantics, got '$initialIndicator'",
                initialIndicator.startsWith("Page "),
            )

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
            val activeIndicator = awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected segmented indicator semantics, got '$activeIndicator'",
                activeIndicator.startsWith("Page "),
            )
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
            val visMatch = visPattern.find(millionStatus)
            assertNotNull("Missing visible count in $millionStatus", visMatch)
            val visCount = visMatch!!.groupValues[1].toInt()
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
            awaitNode("action:retry")
            clickTag("action:retry")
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
            awaitStatus("g6:status", "g6:native mode=coverflow circular=false top=0 dismissed=0")
            assertNotNull(awaitNode("spatial_stage"))
            clickTag("spatial_mode_wheel")
            awaitStatus("g6:status", "g6:native mode=wheel circular=true")
            clickTag("spatial_mode_cube")
            awaitStatus("g6:status", "g6:native mode=cube circular=false")
            clickTag("spatial_mode_book")
            awaitStatus("g6:status", "g6:native mode=book circular=false")
            clickTag("spatial_mode_helix")
            awaitStatus("g6:status", "g6:native mode=helix circular=false")
            clickTag("spatial_mode_deck")
            awaitStatus("g6:status", "g6:native mode=deck circular=false top=0 dismissed=0")
            clickTag("spatial_deck_dismiss_right")
            awaitStatus("g6:status", "g6:native mode=deck circular=false top=1 dismissed=1 action=dismiss:right")
            clickTag("spatial_deck_dismiss_left")
            awaitStatus("g6:status", "g6:native mode=deck circular=false top=2 dismissed=2 action=dismiss:left")
            clickTag("spatial_deck_undo")
            awaitStatus("g6:status", "g6:native mode=deck circular=false top=1 dismissed=1 action=undo")
            clickTag("spatial_deck_undo")
            awaitStatus("g6:status", "g6:native mode=deck circular=false top=0 dismissed=0 action=undo")
            clickTag("engine:view")
            awaitStatus("g6:status", "g6:view mode=deck")
            assertNotNull(awaitNode("spatial_stage"))
            clickTag("spatial_deck_dismiss_right")
            awaitStatus("g6:status", "g6:view mode=deck circular=false top=1 dismissed=1 action=dismiss:right")
            clickTag("spatial_deck_undo")
            awaitStatus("g6:status", "g6:view mode=deck circular=false top=0 dismissed=0 action=undo")
            clickTag("spatial_mode_coverflow")
            awaitStatus("g6:status", "g6:view mode=coverflow")
            clickTag("spatial_mode_wheel")
            awaitStatus("g6:status", "g6:view mode=wheel circular=true")
            clickTag("spatial_mode_cube")
            awaitStatus("g6:status", "g6:view mode=cube")
            clickTag("engine:native")
            awaitStatus("g6:status", "g6:native mode=cube")
        }
    }

    @Test
    fun activityRecreationPreservesSelectedScreenAndEngine() {
        launchShowcase(screen = "g1", engine = "native").use { scenario ->
            awaitStatus("g1:status", "g1:native")
            clickTag("screen:g3")
            awaitStatus("g3:status", "g3:native")
            clickTag("engine:view")
            awaitStatus("g3:status", "g3:view")
            scenario.recreate()
            awaitStatus("g3:status", "g3:view")
        }
    }

    @Test
    fun g2PhotosPinchZoomColumnTiersNativeAndView() {
        launchShowcase(screen = "g2", engine = "native").use {
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            clickTag("g2:mode_masonry")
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
            awaitStatus("g1:status", "g1:native shelves=6 top=101 react=1 note=draft")
            clickTag("g1:prepend_50")
            awaitStatusMatching("g1:status", "shelves=56 and new=50") { value ->
                value.contains("shelves=56") && value.contains("new=50")
            }
            assertNotNull(awaitNode("g1:jump_new"))
            clickTag("g1:jump_new")
            awaitStatus("g1:status", "new=0")
        }
    }

    @Test
    fun g5MediaPlaybackFocusAndViewabilityImpressions() {
        launchShowcase(screen = "g5", engine = "native").use {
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
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            awaitStatus("g3:status", "exp=3")
            clickTag("g3:chapter_0")
            awaitStatus("g3:status", "exp=2")
            clickTag("g3:chapter_0")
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
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            awaitStatus("g2:status", "selCount=0")
            clickTag("g2:lasso_demo")
            awaitStatus("g2:status", "selCount=3")

            clickTag("showcase:fold_toggle")
            awaitStatus("showcase:fold_toggle", "Fold: Book")
            awaitStatus("g2:status", "g2:native mode=grid count=18")
            awaitStatus("g2:status", "selCount=3")

            clickTag("g2:mode_masonry")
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
            awaitStatus("g3:status", "g3:native mode=issue rows=10")
            clickTag("g3:million")
            for (engine in engines) {
                if (engine != "native") clickTag("engine:$engine")
                awaitStatus("g3:status", "g3:$engine mode=1M")
                verifyTouchSwipeAdvancesFeed("G3($engine)", ARCHIVE_ROW_PATTERN)
            }
        }
        launchShowcase(screen = "g1", engine = "native").use {
            awaitStatus("g1:status", "g1:native shelves=6")
            clickTag("g1:prepend_50")
            awaitStatus("g1:status", "shelves=56")
            clickTag("g1:jump_new")
            awaitStatus("g1:status", "new=0")
            for (engine in engines) {
                if (engine != "native") clickTag("engine:$engine")
                awaitStatus("g1:status", "g1:$engine shelves=56")
                verifyTouchSwipeAdvancesFeed("G1($engine)", SOCIAL_SHELF_PATTERN)
            }
        }
    }

    private fun launchShowcase(
        screen: String,
        engine: String,
        loadState: String = "ready",
    ): ActivityScenario<ShowcaseActivity> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, screen)
                putExtra(ShowcaseActivity.EXTRA_ENGINE, engine)
                putExtra(ShowcaseActivity.EXTRA_LOAD_STATE, loadState)
            }
        return ActivityScenario.launch(intent)
    }

    private fun clickTag(tag: String) {
        val node = awaitNode(tag)
        val target = if (node.isClickable) node else node.parent ?: node
        val clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue("Failed to click semantics tag '$tag'", clicked)
        instrumentation.waitForIdleSync()
    }

    private fun freshRoot(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            instrumentation.uiAutomation.clearCache()
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow
        root?.refresh()
        return root
    }

    private fun awaitNode(tag: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            if (root != null) {
                val found = findNode(root) { it.viewIdResourceName == tag }
                if (found != null) return found
            }
            SystemClock.sleep(50L)
        }
        throw AssertionError("Timed out waiting for semantics tag '$tag'")
    }

    private fun awaitNodeDescription(
        tag: String,
        expectedSubstring: String,
    ): String {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        var lastSeen = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            val node = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
            val description = node?.contentDescription?.toString()
            if (description != null) {
                lastSeen = description
                if (description.contains(expectedSubstring)) return description
            }
            SystemClock.sleep(50L)
        }
        throw AssertionError(
            "Timed out waiting for '$tag' description containing '$expectedSubstring'; last='$lastSeen'",
        )
    }

    private fun awaitStatus(
        tag: String,
        expectedSubstring: String,
    ): String = awaitStatusMatching(tag, expectedSubstring) { it.contains(expectedSubstring) }

    private fun awaitStatusMatching(
        tag: String,
        description: String,
        predicate: (String) -> Boolean,
    ): String {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        var lastSeen = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val value = readStatusValue(tag)
            if (value != null) {
                lastSeen = value
                if (predicate(value)) return value
            }
            SystemClock.sleep(50L)
        }
        throw AssertionError("Timed out waiting for '$tag' matching '$description'; last='$lastSeen'")
    }

    private fun readStatusValue(tag: String): String? {
        val root = freshRoot()
        val node = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
        val direct = node?.text?.toString()
        return when {
            !direct.isNullOrEmpty() -> direct
            node != null && node.childCount > 0 -> node.getChild(0)?.text?.toString()
            else -> null
        }
    }

    private fun verifyTouchSwipeAdvancesFeed(
        label: String,
        pattern: Regex,
    ) {
        instrumentation.waitForIdleSync()
        val before = awaitMatchingItemBounds(label, pattern)
        val swipeRegion = computeSwipeRegion(before.values)
        val swipeX = swipeRegion.centerX().toFloat()
        val startY = swipeRegion.top + swipeRegion.height() * 0.80f
        val endY = swipeRegion.top + swipeRegion.height() * 0.20f
        assertTrue("$label swipe span too short: $swipeRegion", startY - endY >= 60f)

        injectVerticalTouchSwipe(swipeX, startY, endY)
        val deadline = SystemClock.uptimeMillis() + 5_000L
        var lastAfter: Map<Long, Rect> = before
        var advanced = false
        while (!advanced && SystemClock.uptimeMillis() < deadline) {
            val current = collectMatchingItemBounds(pattern)
            if (current.isNotEmpty()) {
                lastAfter = current
                advanced = hasAdvancedForward(before, current)
            }
            if (!advanced) SystemClock.sleep(50L)
        }
        assertTrue(
            "$label vertical touch swipe did not advance visible items: before=${before.keys}, after=${lastAfter.keys}",
            advanced,
        )
    }

    private fun awaitMatchingItemBounds(
        label: String,
        pattern: Regex,
    ): Map<Long, Rect> {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (SystemClock.uptimeMillis() < deadline) {
            val found = collectMatchingItemBounds(pattern)
            if (found.size >= 2) return found
            SystemClock.sleep(50L)
        }
        val fallback = collectMatchingItemBounds(pattern)
        assertTrue(
            "$label expected visible items matching ${pattern.pattern}, got ${fallback.size}",
            fallback.isNotEmpty(),
        )
        return fallback
    }

    private fun collectMatchingItemBounds(pattern: Regex): Map<Long, Rect> {
        val root = freshRoot() ?: return emptyMap()
        val matches = LinkedHashMap<Long, Rect>()
        collectMatchingNodes(root, pattern, matches)
        return matches
    }

    private fun collectMatchingNodes(
        node: AccessibilityNodeInfo,
        pattern: Regex,
        out: MutableMap<Long, Rect>,
    ) {
        if (node.isVisibleToUser) {
            val text = node.text?.toString()
            val match = if (text != null) pattern.find(text) else null
            val id = match?.groupValues?.get(1)?.toLongOrNull()
            if (id != null && id !in out) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty) out[id] = rect
            }
        }
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { collectMatchingNodes(it, pattern, out) }
        }
    }

    private fun computeSwipeRegion(rects: Collection<Rect>): Rect {
        val union = Rect()
        for (rect in rects) {
            union.union(rect)
        }
        val rootBounds = Rect()
        freshRoot()?.getBoundsInScreen(rootBounds)
        if (!rootBounds.isEmpty) {
            union.bottom = maxOf(union.bottom, rootBounds.bottom - 48)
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
                afterRect != null && afterRect.top <= beforeRect.top - 30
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
        val steps = 10
        for (step in 1..steps) {
            SystemClock.sleep(14L)
            val frac = step.toFloat() / steps.toFloat()
            val y = startY + (endY - startY) * frac
            injectTouchEvent(uiAutomation, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x to y)
        }
        SystemClock.sleep(14L)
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

    private fun findNode(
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

    private companion object {
        val ARCHIVE_ROW_PATTERN = Regex("Archive Row #(\\d+)")
        val SOCIAL_SHELF_PATTERN = Regex("(?:Shelf \\d+|New #\\d+-\\d+) \\(id=(\\d+)")
    }
}
