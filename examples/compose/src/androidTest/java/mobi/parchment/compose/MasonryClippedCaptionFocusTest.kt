// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

/**
 * Automated N1S checks for matched-offset clipped-caption bounds and refreshed-tree single-target
 * accessibility focus across Views and Compose in LTR and RTL.
 *
 * UiAutomation without an enabled screen-reader service returns null from
 * `findFocus(FOCUS_ACCESSIBILITY)` for Compose virtual nodes, so focus verification reads the
 * refreshed `rootInActiveWindow` tree directly. Spoken TalkBack traversal remains under N1S-HUMAN.
 */
@RunWith(AndroidJUnit4::class)
class MasonryClippedCaptionFocusTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun clippedCaptionBoundsAreReversibleInViews() = checkClippedCaptions(LayoutDirection.Ltr, compose = false)

    @Test
    fun clippedCaptionBoundsAreReversibleInCompose() = checkClippedCaptions(LayoutDirection.Ltr, compose = true)

    @Test
    fun clippedCaptionBoundsAreReversibleInRtlViews() = checkClippedCaptions(LayoutDirection.Rtl, compose = false)

    @Test
    fun clippedCaptionBoundsAreReversibleInRtlCompose() = checkClippedCaptions(LayoutDirection.Rtl, compose = true)

    @Test
    fun refreshedTreeTracksSingleFocusInViews() = checkFocusSequence(LayoutDirection.Ltr, compose = false)

    @Test
    fun refreshedTreeTracksSingleFocusInCompose() = checkFocusSequence(LayoutDirection.Ltr, compose = true)

    @Test
    fun refreshedTreeTracksSingleFocusInRtlViews() = checkFocusSequence(LayoutDirection.Rtl, compose = false)

    @Test
    fun refreshedTreeTracksSingleFocusInRtlCompose() = checkFocusSequence(LayoutDirection.Rtl, compose = true)

    private fun checkClippedCaptions(
        direction: LayoutDirection,
        compose: Boolean,
    ) = withTouchExploration(direction, compose) { service, grid, stops ->
        val forward = mutableMapOf<Int, Pair<CaptionObservation, Map<Long, GalleryPrint>>>()
        val fullReveal = stops[2]
        for ((index, target) in stops.withIndex()) {
            val prints = grid.moveTo(target)
            val origin = grid.screenOrigin()
            val print5 = prints.getValue(PRINT_FIVE_ID)
            val obs = service.awaitCaption(print5.label, expectedVisible = !compose || index in 1..3)
            verifyCaptionAtStop(index, compose, origin, print5, obs)
            if (target == 0) verifyNeighbor(service, origin, prints.getValue(PRINT_ONE_ID))
            if (target == fullReveal) verifyNeighbor(service, origin, prints.getValue(PRINT_FOUR_ID))
            forward[target] = obs to prints
        }
        verifyReverseStops(service, grid, stops, forward)
        val full = forward.getValue(fullReveal).first
        val edge = forward.getValue(stops[0]).first
        assertTrue("Full reveal must differ from edge clip", !compose || !edge.visible)
        if (!compose) {
            assertTrue("Edge clip must be shorter than full reveal", edge.bounds.height() < full.bounds.height())
        }
    }

    private suspend fun verifyReverseStops(
        service: UiAutomation,
        grid: MasonrySession,
        stops: List<Int>,
        forward: Map<Int, Pair<CaptionObservation, Map<Long, GalleryPrint>>>,
    ) {
        for (target in listOf(stops[3], stops[2], stops[1], stops[0])) {
            val prints = grid.moveTo(target)
            val (expectedObs, expectedPrints) = forward.getValue(target)
            assertEquals("Prints on reverse at offset $target", expectedPrints, prints)
            val obs = service.awaitCaption(prints.getValue(PRINT_FIVE_ID).label, expectedObs.visible)
            assertEquals("Caption observation on reverse at offset $target", expectedObs, obs)
        }
    }

    private fun checkFocusSequence(
        direction: LayoutDirection,
        compose: Boolean,
    ) = withTouchExploration(direction, compose) { service, grid, stops ->
        val prints = grid.moveTo(stops[2])
        val print4 = prints.getValue(PRINT_FOUR_ID)
        val print5 = prints.getValue(PRINT_FIVE_ID)
        assertEquals(print4.artwork, print4.clip)
        assertEquals(print5.artwork, print5.clip)

        val focus4 = service.requestFocusAndVerify(print4.label)
        assertEquals(print4.label, focus4.text?.toString())

        val focus5 = service.requestFocusAndVerify(print5.label)
        assertEquals(print5.label, focus5.text?.toString())

        val backTo4 = service.requestFocusAndVerify(print4.label)
        assertEquals(print4.label, backTo4.text?.toString())

        assertTrue(backTo4.performAction(AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS.id))
        service.awaitFocusedLabels(emptyList())
    }

    private fun withTouchExploration(
        direction: LayoutDirection,
        compose: Boolean,
        block: suspend (UiAutomation, MasonrySession, List<Int>) -> Unit,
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
                val stops = computeStops(screen, grid, height)
                block(service, grid, stops)
            }
        } finally {
            info.flags = original
            service.serviceInfo = info
        }
        assertEquals(original, service.serviceInfo.flags)
    }

    private suspend fun computeStops(
        screen: ShelfConsumerActivity,
        grid: MasonrySession,
        height: Int,
    ): List<Int> {
        val start = grid.moveTo(0)
        val preview = start.getValue(PRINT_FIVE_ID)
        assertTrue(preview.label, preview.clip.height > 0)
        assertTrue(preview.label, preview.artwork.center.y >= preview.clip.bottom)
        val peek = preview.clip.height
        val cardHeight = preview.artwork.height
        val stops =
            listOf(
                0,
                preview.artwork.top + cardHeight / 2 - height,
                preview.artwork.top - (height - cardHeight) / 2,
                preview.artwork.bottom - cardHeight / 2,
                preview.artwork.bottom - peek,
            )
        if (screen.resources.displayMetrics.density == DENSITY_420) {
            assertEquals(listOf(0, 99, 456, 813, 912), stops)
        }
        return stops
    }

    private fun verifyCaptionAtStop(
        stopIndex: Int,
        compose: Boolean,
        origin: IntOffset,
        print: GalleryPrint,
        obs: CaptionObservation,
    ) {
        val clipRect = screenRect(origin, print.clip)
        if (stopIndex == 0 || stopIndex == 4) {
            if (compose) {
                assertFalse("Compose text node should not be visible at edge stop $stopIndex", obs.visible)
            } else {
                assertTrue("View card node should be visible at edge stop $stopIndex", obs.visible)
                assertEquals("View clipped card bounds at edge stop $stopIndex", clipRect, obs.bounds)
            }
            return
        }
        assertTrue("Caption should be visible at stop $stopIndex", obs.visible)
        assertFalse("Visible caption bounds must be non-empty at stop $stopIndex", obs.bounds.isEmpty)
        assertTrue("Caption bounds ${obs.bounds} must fit inside card clip $clipRect", clipRect.contains(obs.bounds))
        if (compose) {
            assertTrue(
                "Compose caption width ${obs.bounds.width()} should be narrower than card ${clipRect.width()}",
                obs.bounds.width() < clipRect.width(),
            )
        } else {
            assertEquals("View card bounds at stop $stopIndex", clipRect, obs.bounds)
        }
        if (stopIndex == 2) {
            val center = print.artwork.center + origin
            assertTrue(
                "Full reveal bounds ${obs.bounds} should cover center $center",
                obs.bounds.contains(center.x, center.y),
            )
            if (compose) {
                assertTrue(
                    "Compose caption height ${obs.bounds.height()} should be shorter than card ${clipRect.height()}",
                    obs.bounds.height() < clipRect.height(),
                )
            }
        }
    }

    private suspend fun verifyNeighbor(
        service: UiAutomation,
        origin: IntOffset,
        neighbor: GalleryPrint,
    ) {
        val obs = service.awaitCaption(neighbor.label, expectedVisible = true)
        val center = neighbor.artwork.center + origin
        assertTrue(
            "Neighbor ${neighbor.label} should cover its center $center",
            obs.bounds.contains(center.x, center.y),
        )
    }

    private suspend fun MasonrySession.moveTo(target: Int): Map<Long, GalleryPrint> =
        withContext(Dispatchers.Main) {
            val delta = target - offset.toInt()
            if (delta != 0) move(delta) else awaitLayout()
            assertEquals("Masonry scroll offset in pixels", target.toLong(), offset)
            prints()
        }

    private suspend fun MasonrySession.screenOrigin(): IntOffset =
        withContext(Dispatchers.Main) {
            val location = IntArray(2)
            host.getLocationOnScreen(location)
            IntOffset(location[0], location[1])
        }

    private suspend fun UiAutomation.awaitCaption(
        label: String,
        expectedVisible: Boolean,
    ): CaptionObservation {
        val result =
            withTimeoutOrNull(TIMEOUT_MS) {
                while (isActive) {
                    awaitFrame()
                    val nodes = collectAllRefreshed() ?: continue
                    val matches = nodes.matchingLabel(label)
                    if (matches.size == 1 && matches[0].isVisibleToUser == expectedVisible) {
                        val rect = Rect()
                        matches[0].getBoundsInScreen(rect)
                        return@withTimeoutOrNull CaptionObservation(matches[0].isVisibleToUser, rect)
                    }
                }
                null
            }
        return checkNotNull(result) {
            val nodes = collectAllRefreshed().orEmpty()
            val matches = nodes.matchingLabel(label)
            val summary =
                matches.joinToString { node ->
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    "visible=${node.isVisibleToUser} bounds=$rect class=${node.className}"
                }
            "Expected 1 node for $label with visible=$expectedVisible, got ${matches.size}: [$summary]"
        }
    }

    private suspend fun UiAutomation.requestFocusAndVerify(label: String): AccessibilityNodeInfo {
        val target = awaitUniqueNode(label)
        assertTrue(
            "ACTION_ACCESSIBILITY_FOCUS on $label",
            target.performAction(AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS.id),
        )
        val focused = awaitFocusedLabels(listOf(label))
        return focused.single()
    }

    private suspend fun UiAutomation.awaitUniqueNode(label: String): AccessibilityNodeInfo {
        val found =
            withTimeoutOrNull(TIMEOUT_MS) {
                while (isActive) {
                    awaitFrame()
                    val nodes = collectAllRefreshed() ?: continue
                    val matches = nodes.matchingLabel(label)
                    if (matches.size == 1 && matches[0].isVisibleToUser) return@withTimeoutOrNull matches[0]
                }
                null
            }
        return checkNotNull(found) { "Expected unique visible node for $label" }
    }

    private suspend fun UiAutomation.awaitFocusedLabels(expected: List<String>): List<AccessibilityNodeInfo> {
        val focused =
            withTimeoutOrNull(TIMEOUT_MS) {
                while (isActive) {
                    awaitFrame()
                    val nodes = collectAllRefreshed() ?: continue
                    val active = nodes.filter { it.isAccessibilityFocused }
                    val labels = active.mapNotNull { it.text?.toString() ?: it.contentDescription?.toString() }
                    if (active.size == expected.size && labels == expected) return@withTimeoutOrNull active
                }
                null
            }
        return checkNotNull(focused) {
            val nodes = collectAllRefreshed().orEmpty()
            val active = nodes.filter { it.isAccessibilityFocused }
            val labels = active.map { "${it.text}/${it.contentDescription} (${it.className})" }
            "Expected focused labels $expected, got $labels"
        }
    }

    private fun UiAutomation.collectAllRefreshed(): List<AccessibilityNodeInfo>? {
        val root = rootInActiveWindow ?: return null
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        return if (root.collectTree(nodes)) nodes else null
    }

    private fun AccessibilityNodeInfo.collectTree(nodes: MutableList<AccessibilityNodeInfo>): Boolean {
        if (!refresh()) return false
        nodes += this
        return collectChildren(nodes)
    }

    private fun AccessibilityNodeInfo.collectChildren(nodes: MutableList<AccessibilityNodeInfo>): Boolean {
        for (index in 0 until childCount) {
            if (getChild(index)?.collectTree(nodes) != true) return false
        }
        return true
    }

    private fun List<AccessibilityNodeInfo>.matchingLabel(label: String): List<AccessibilityNodeInfo> =
        filter { node ->
            node.text?.toString() == label || node.contentDescription?.toString() == label
        }

    private fun screenRect(
        origin: IntOffset,
        rect: IntRect,
    ): Rect = Rect(origin.x + rect.left, origin.y + rect.top, origin.x + rect.right, origin.y + rect.bottom)

    private data class CaptionObservation(
        val visible: Boolean,
        val bounds: Rect,
    )

    private companion object {
        const val PRINT_ONE_ID = 0L
        const val PRINT_FOUR_ID = 3L
        const val PRINT_FIVE_ID = 4L
        const val DENSITY_420 = 2.625f
        const val TIMEOUT_MS = 8_000L
    }
}
