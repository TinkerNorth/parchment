// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class MasonryAccessibilityTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun androidRevealsTheFifthPrintAndReturnsInViews() = navigate(LayoutDirection.Ltr, compose = false)

    @Test
    fun androidRevealsTheFifthPrintAndReturnsInCompose() = navigate(LayoutDirection.Ltr, compose = true)

    @Test
    fun androidRevealsTheFifthPrintAndReturnsInRtlViews() = navigate(LayoutDirection.Rtl, compose = false)

    @Test
    fun androidRevealsTheFifthPrintAndReturnsInRtlCompose() = navigate(LayoutDirection.Rtl, compose = true)

    private fun navigate(
        direction: LayoutDirection,
        compose: Boolean,
    ) {
        val service = InstrumentationRegistry.getInstrumentation().uiAutomation
        val info = service.serviceInfo
        val original = info.flags
        try {
            info.flags = original or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            service.serviceInfo = info
            runBlocking {
                val screen = suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
                val density = screen.resources.displayMetrics.density
                val lane = (160 * density).roundToInt()
                val height = (272 * density).roundToInt()
                val grid =
                    withContext(Dispatchers.Main) {
                        mountMasonry(screen, 2 * lane, height, direction, compose)
                    }
                service.browse(grid, height.toLong())
            }
        } finally {
            info.flags = original
            service.serviceInfo = info
        }
        assertEquals(original, service.serviceInfo.flags)
    }

    private suspend fun UiAutomation.browse(
        grid: MasonrySession,
        page: Long,
    ) {
        val start = grid.atOffset(0L)
        val preview = start.getValue(4L)
        assertTrue(preview.label, preview.clip.height > 0)
        assertTrue(preview.label, preview.artwork.center.y >= preview.clip.bottom)
        val forward = AccessibilityAction.ACTION_SCROLL_FORWARD
        val back = AccessibilityAction.ACTION_SCROLL_BACKWARD
        val first = owner(grid, start.getValue(0L), forward, start.getValue(1L))
        assertFalse(back in first.actionList)
        assertTrue(first.performAction(forward.id))

        val later = grid.atOffset(page)
        assertFalse(0L in later)
        val revealed = later.getValue(4L)
        assertEquals(preview.label, revealed.label)
        val next = owner(grid, revealed, back, later.getValue(3L))
        assertTrue(next.performAction(back.id))

        val returned = grid.atOffset(0L)
        assertEquals(start, returned)
        val restored = owner(grid, returned.getValue(0L), forward, returned.getValue(1L))
        assertFalse(back in restored.actionList)

        val last =
            withContext(Dispatchers.Main) {
                grid.jump(47, 0)
                grid.prints().getValue(47L)
            }
        val bottom = owner(grid, last, back)
        assertFalse(forward in bottom.actionList)
        assertFalse(bottom.performAction(forward.id))
    }

    private suspend fun MasonrySession.atOffset(expected: Long): Map<Long, GalleryPrint> =
        withContext(Dispatchers.Main) {
            val settled =
                withTimeoutOrNull(8_000) {
                    while (offset != expected || isScrolling) awaitFrame()
                    awaitLayout()
                    prints()
                }
            assertEquals("Masonry scroll offset in pixels", expected, offset)
            checkNotNull(settled) { "No layout at offset $expected" }
        }

    private suspend fun UiAutomation.owner(
        grid: MasonrySession,
        print: GalleryPrint,
        action: AccessibilityAction,
        neighbor: GalleryPrint? = null,
    ): AccessibilityNodeInfo {
        val origin =
            withContext(Dispatchers.Main) {
                val location = IntArray(2)
                grid.host.getLocationOnScreen(location)
                IntOffset(location[0], location[1])
            }
        val points = mutableMapOf<String, IntOffset>()
        for (card in listOfNotNull(print, neighbor)) {
            val center = card.artwork.center
            assertTrue(card.label, card.clip.contains(center))
            assertNull("Duplicate print ${card.label}", points.put(card.label, center + origin))
        }
        val owner =
            withTimeoutOrNull(8_000) {
                while (isActive) {
                    awaitFrame()
                    val label = rootInActiveWindow?.caption(print.label, points)
                    val ancestors = generateSequence(label) { it.parent }
                    val match = ancestors.firstOrNull { it.refresh() && action in it.actionList }
                    if (match != null) return@withTimeoutOrNull match
                }
                null
            }
        checkNotNull(owner) {
            val label = rootInActiveWindow?.caption(print.label, points)
            if (label == null) {
                "Expected one visible Android caption at each center in $points"
            } else {
                val path = generateSequence(label) { it.parent }.joinToString { "${it.className} ${it.actionList}" }
                "No Android $action for ${print.label} in $path"
            }
        }
        assertTrue("Android scroll owner of ${print.label}", owner.isScrollable)
        return owner
    }

    private fun AccessibilityNodeInfo.caption(
        label: String,
        points: Map<String, IntOffset>,
    ): AccessibilityNodeInfo? {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        if (!collectVisible(nodes)) return null
        val captions = mutableMapOf<String, AccessibilityNodeInfo>()
        for ((name, point) in points) {
            val match = nodes.uniqueCaption(name)
            if (match != null && match.covers(point)) captions[name] = match
        }
        return if (captions.size == points.size) captions.getValue(label) else null
    }

    private fun List<AccessibilityNodeInfo>.uniqueCaption(name: String): AccessibilityNodeInfo? {
        var match: AccessibilityNodeInfo? = null
        for (node in this) {
            val caption = node.text?.toString() == name
            if (!caption && node.contentDescription?.toString() != name) continue
            if (!caption || match != null) return null
            match = node
        }
        return match
    }

    private fun AccessibilityNodeInfo.collectVisible(nodes: MutableList<AccessibilityNodeInfo>): Boolean {
        if (!refresh()) return false
        if (isVisibleToUser) nodes += this
        return collectChildren(nodes)
    }

    private fun AccessibilityNodeInfo.collectChildren(nodes: MutableList<AccessibilityNodeInfo>): Boolean {
        for (index in 0 until childCount) {
            if (getChild(index)?.collectVisible(nodes) != true) return false
        }
        return true
    }

    private fun AccessibilityNodeInfo.covers(point: IntOffset): Boolean {
        val bounds = Rect()
        getBoundsInScreen(bounds)
        return bounds.contains(point.x, point.y)
    }
}
