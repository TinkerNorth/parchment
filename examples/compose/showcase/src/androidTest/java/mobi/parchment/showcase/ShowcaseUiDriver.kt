// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

internal const val SHOWCASE_POLL_TIMEOUT_MS: Long = 5_000L
internal const val SHOWCASE_POLL_INTERVAL_MS: Long = 50L
internal const val SHOWCASE_MAX_REVEAL_SWIPES: Int = 8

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
        var remaining = SHOWCASE_MAX_REVEAL_SWIPES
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
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        var previous = before
        while (SystemClock.uptimeMillis() < deadline) {
            val current = viewport(awaitNode(tag))
            if (current != before && current == previous) return
            previous = current
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            if (root != null) {
                val found = findNode(root) { it.viewIdResourceName == tag }
                if (found != null) return found
            }
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for semantics tag '$tag'")
    }

    fun awaitTagGone(tag: String) {
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            val found = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
            if (root != null && found == null) return
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for semantics tag '$tag' to disappear")
    }

    fun awaitNodeByDescription(description: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            if (root != null) {
                val found = findNode(root) { it.contentDescription?.toString() == description }
                if (found != null) return found
            }
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for node with contentDescription '$description'")
    }

    fun awaitNodeDescription(
        tag: String,
        expectedSubstring: String,
    ): String {
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        var lastSeen = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = freshRoot()
            val node = if (root != null) findNode(root) { it.viewIdResourceName == tag } else null
            val description = node?.contentDescription?.toString()
            if (description != null) {
                lastSeen = description
                if (description.contains(expectedSubstring)) return description
            }
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
        val deadline = SystemClock.uptimeMillis() + SHOWCASE_POLL_TIMEOUT_MS
        var lastSeen = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val value = readStatusValue(tag)
            if (value != null) {
                lastSeen = value
                if (predicate(value)) return value
            }
            SystemClock.sleep(SHOWCASE_POLL_INTERVAL_MS)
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
