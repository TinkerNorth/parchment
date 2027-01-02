// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.testing.rules.AccessibilitySyncRule
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val BREADTH = 107
private const val HEIGHT = 120

@RunWith(AndroidJUnit4::class)
class MosaicFocusTest {
    @get:Rule(order = 0)
    val accessibilitySync = AccessibilitySyncRule(true)

    @get:Rule(order = 1)
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val state = LazyListState()
    private val layout = LazyMosaic(MosaicPattern(true, mosaicPlacements(true)), 3, 1.5f)
    private val start = FocusRequester()
    private lateinit var host: ComposeView

    @Test
    fun physicalDirectionsReachTheNextChapterAndLazyGroup() = exercise(LayoutDirection.Ltr)

    @Test
    fun physicalDirectionsKeepTheSameColumnsInRtl() = exercise(LayoutDirection.Rtl)

    private fun exercise(direction: LayoutDirection) {
        navigate(direction)
    }

    private fun navigate(direction: LayoutDirection) {
        activity.scenario.onActivity { screen ->
            host = ComposeView(screen)
            host.setContent {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    LazyColumn(state = state) {
                        chapter("A", 3)
                        chapter("B", 8)
                    }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(BREADTH, HEIGHT))
        }
        runBlocking(Dispatchers.Main) {
            withTimeout(8_000) {
                while (!host.hasWindowFocus() || state.layoutInfo.visibleItemsInfo.isEmpty()) awaitFrame()
                assertTrue(start.requestFocus())
            }
        }
        val first = focused("A2", 49)
        assertEquals(listOf("A0", "A1", "A2"), first.filterValues { it.isFocusable }.keys.toList())
        assertTrue(AccessibilityNodeInfoCompat.wrap(first.getValue("A")).isHeading)
        press(KeyEvent.KEYCODE_DPAD_DOWN, "A0", 49)
        press(KeyEvent.KEYCODE_DPAD_LEFT, "A1", 101)
        press(KeyEvent.KEYCODE_DPAD_DOWN, "B1", 101)
        press(KeyEvent.KEYCODE_DPAD_DOWN, "B3", 49)
        val last = press(KeyEvent.KEYCODE_DPAD_DOWN, "B5", 101)
        val heading = last.getValue("B")
        assertTrue(AccessibilityNodeInfoCompat.wrap(heading).isHeading)
        assertTrue(heading.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
        val focusedHeading = awaitHeadingAccessibilityFocus("B", expected = true)
        assertTrue("Heading receives accessibility focus", focusedHeading.isAccessibilityFocused)
        val refreshedB5 = awaitNodeByDescription("B5")
        assertTrue(refreshedB5.isFocused)
        assertTrue(focusedHeading.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS))
        val clearedHeading = awaitHeadingAccessibilityFocus("B", expected = false)
        assertFalse(clearedHeading.isAccessibilityFocused)
    }

    private fun awaitHeadingAccessibilityFocus(
        label: String,
        expected: Boolean,
    ): AccessibilityNodeInfo =
        runBlocking {
            withTimeout(8_000) {
                val nodes = mutableMapOf<String, AccessibilityNodeInfo>()
                var match: AccessibilityNodeInfo?
                do {
                    delay(16)
                    nodes.clear()
                    AccessibilitySyncRule.freshRoot(instrumentation.uiAutomation)?.let { collect(it, nodes) }
                    match = nodes[label]
                } while (match == null || match.isAccessibilityFocused != expected)
                match
            }
        }

    private fun awaitNodeByDescription(label: String): AccessibilityNodeInfo =
        runBlocking {
            withTimeout(8_000) {
                val nodes = mutableMapOf<String, AccessibilityNodeInfo>()
                var match: AccessibilityNodeInfo?
                do {
                    delay(16)
                    nodes.clear()
                    AccessibilitySyncRule.freshRoot(instrumentation.uiAutomation)?.let { collect(it, nodes) }
                    match = nodes[label]
                } while (match == null)
                match
            }
        }

    private fun press(
        key: Int,
        expected: String,
        height: Int,
    ): Map<String, AccessibilityNodeInfo> {
        instrumentation.sendKeyDownUpSync(key)
        return focused(expected, height)
    }

    private fun focused(
        expected: String,
        height: Int,
    ): Map<String, AccessibilityNodeInfo> =
        runBlocking {
            withTimeout(8_000) {
                val nodes = mutableMapOf<String, AccessibilityNodeInfo>()
                val bounds = Rect()
                do {
                    delay(16)
                    nodes.clear()
                    AccessibilitySyncRule.freshRoot(instrumentation.uiAutomation)?.let { collect(it, nodes) }
                    val focused = nodes.values.singleOrNull { it.isFocused }
                    focused?.getBoundsInScreen(bounds)
                } while (focused?.contentDescription != expected || bounds.height() != height)
                nodes
            }
        }

    private fun collect(
        node: AccessibilityNodeInfo,
        nodes: MutableMap<String, AccessibilityNodeInfo>,
    ) {
        if (!node.refresh()) return
        node.contentDescription?.let { nodes[it.toString()] = node }
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { collect(it, nodes) }
        }
    }

    private fun LazyListScope.chapter(
        title: String,
        count: Int,
    ) {
        stickyHeader(key = title) {
            val label =
                Modifier.semantics {
                    contentDescription = title
                    heading()
                }
            Layout(modifier = label) { _, _ -> layout(BREADTH, 17) {} }
        }
        keyedMosaicGroups(layout, (0 until count).toList(), groupKey = { "$title/$it" }) {
            Card("$title$it")
        }
    }

    @Composable
    private fun Card(label: String) {
        val requester = if (label == "A2") Modifier.focusRequester(start) else Modifier
        val card =
            requester
                .semantics { contentDescription = label }
                .focusable()
        Layout(modifier = card) { _, bounds -> layout(bounds.minWidth, bounds.minHeight) {} }
    }
}
