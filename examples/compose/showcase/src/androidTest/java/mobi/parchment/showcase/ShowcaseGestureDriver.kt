// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.app.Instrumentation
import android.app.UiAutomation
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertTrue
import kotlin.math.abs

private const val SWIPE_STEPS: Int = 10
private const val SWIPE_STEP_SLEEP_MS: Long = 14L
private const val SWIPE_START_FRACTION: Float = 0.80f
private const val SWIPE_END_FRACTION: Float = 0.20f
private const val REVEAL_SWIPE_START_FRACTION: Float = 0.78f
private const val REVEAL_SWIPE_END_FRACTION: Float = 0.30f
private const val MIN_SWIPE_SPAN_PX: Float = 60f
private const val SWIPE_BOTTOM_INSET_PX: Int = 48
private const val MIN_ADVANCE_SHIFT_PX: Int = 30
private const val CENTER_TOLERANCE_DIVISOR: Int = 10
private const val MIN_CENTER_TOLERANCE_PX: Int = 24
private val TRAVEL_STAGE_CARD_PATTERN: Regex = Regex("FIELD NOTE\\s*/\\s*\\d+")

internal class ShowcaseGestureDriver(
    private val ui: ShowcaseUiDriver,
    private val instrumentation: Instrumentation,
) {
    fun awaitSpatialCard01Centered(modeLabel: String) {
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        var lastReport = "<missing stage or CARD 01 nodes>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = ui.freshRoot()
            if (root != null) {
                val (centered, report) = evaluateCard01Centering(root)
                lastReport = report
                if (centered) return
            }
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
            while (
                attempt < SHOWCASE_MAX_REVEAL_SWIPES &&
                ui.freshRoot()?.let { findVisibleTagNode(it, tag) } == null
            ) {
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
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        var lastAfter: Map<Long, Rect> = before
        var advanced = false
        while (!advanced && SystemClock.uptimeMillis() < deadline) {
            val current = collectMatchingItemBounds(pattern)
            if (current.isNotEmpty()) {
                lastAfter = current
                advanced = hasAdvancedForward(before, current)
            }
            if (!advanced) SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val found = collectMatchingItemBounds(pattern)
            if (found.size >= 2) return found
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        var latest: List<Rect> = emptyList()
        while (SystemClock.uptimeMillis() < deadline) {
            latest = collectTextPatternBounds(pattern)
            if (latest.size >= 2) return latest
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
