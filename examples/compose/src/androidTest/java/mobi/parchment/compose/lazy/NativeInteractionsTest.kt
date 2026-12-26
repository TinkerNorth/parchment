// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkloadHintSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeInteractionsTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun scrubberSemanticsGestureActionsSnapFlingAndWorkloadHintsIntegrateCleanly() {
        activity.scenario.onActivity { screen ->
            val state = ParchmentState()
            val selection = ParchmentSelectionState()
            val sections =
                ParchmentSectionList.of(
                    SectionScrubber.Section(1L, "Alpha", 0),
                    SectionScrubber.Section(2L, "Beta", 5),
                    SectionScrubber.Section(3L, "Gamma", 10),
                )
            val selectedSections = mutableListOf<Long>()
            val hintReasons = mutableListOf<WorkloadHintSink.Reason>()
            val sink = WorkloadHintSink { _, _, reason -> hintReasons.add(reason) }
            var movedPair: Pair<Int, Int>? = null
            var swipedKey = -1L

            val host =
                mountCompose(screen, 300, 300) {
                    InteractionHarness(
                        state = state,
                        selection = selection,
                        sections = sections,
                        sink = sink,
                        onMove = { from, to -> movedPair = from to to },
                        onSwipeStart = { id -> swipedKey = id },
                        onSectionSelected = { selectedSections.add(it.key) },
                    )
                }

            val root = findRootForTest(host).semanticsOwner.unmergedRootSemanticsNode
            val scrubber = findNodeByTag(root, "scrubber")
            assertEquals("Alpha", scrubber.config[SemanticsProperties.StateDescription])
            val setProgress = checkNotNull(scrubber.config[SemanticsActions.SetProgress].action)
            assertTrue(setProgress(2f))
            assertEquals(listOf(3L), selectedSections)

            val firstItem = findNodeByTag(root, "item-0")
            val customActions = firstItem.config[SemanticsActions.CustomActions]
            val moveLater = customActions.first { it.label == "Move later" }
            assertTrue(moveLater.action())
            assertEquals(0 to 1, movedPair)

            val swipeStart = customActions.first { it.label == "Swipe start" }
            assertTrue(swipeStart.action())
            assertEquals(1L, swipedKey)
            assertEquals(listOf(1L), selection.selectedKeys)
            assertTrue(hintReasons.none { it == WorkloadHintSink.Reason.FLING_START })
        }
    }

    @Composable
    private fun InteractionHarness(
        state: ParchmentState,
        selection: ParchmentSelectionState,
        sections: ParchmentSectionList,
        sink: WorkloadHintSink,
        onMove: (Int, Int) -> Unit,
        onSwipeStart: (Long) -> Unit,
        onSectionSelected: (SectionScrubber.Section) -> Unit,
    ) {
        val gestures = rememberParchmentItemGestureState(state)
        val snapFling =
            rememberParchmentSnapFlingBehavior(
                state = state,
                alignment = SnapAlignment(0.0, 0.0),
                maxCellsPerFling = 2,
            )
        val gestureConfig =
            ParchmentItemGestureConfig(
                dragEnabled = true,
                swipeStartEnabled = true,
                swipeEndEnabled = true,
            )
        Row(Modifier.fillMaxSize()) {
            LazyParchmentList(
                state = state,
                flingBehavior = snapFling,
                overscrollEffect = null,
                modifier = Modifier.weight(1f).fillMaxHeight().parchmentWorkloadHints(state, sink),
            ) {
                items(15, key = { it.toLong() + 1L }) { index ->
                    val key = index.toLong() + 1L
                    val gestureCallbacks =
                        ParchmentItemGestureCallbacks(
                            onMove = onMove,
                            onSwipeStart = { _, id ->
                                selection.toggle(id)
                                onSwipeStart(id)
                            },
                        )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .testTag("item-$index")
                            .parchmentItemGestures(key, index, gestures, gestureConfig, gestureCallbacks),
                    )
                }
            }
            ParchmentSectionScrubber(
                sections = sections,
                state = state,
                modifier = Modifier.width(32.dp).fillMaxHeight().testTag("scrubber"),
                onSectionSelected = onSectionSelected,
            )
        }
    }

    private fun mountCompose(
        screen: ShelfConsumerActivity,
        width: Int,
        height: Int,
        content: @Composable () -> Unit,
    ): ComposeView {
        val view = ComposeView(screen)
        view.setContent(content)
        screen.setContentView(view, ViewGroup.LayoutParams(width, height))
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        return view
    }

    private fun findRootForTest(view: View): RootForTest {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = runCatching { findRootForTest(view.getChildAt(index)) }.getOrNull()
                if (found != null) return found
            }
        }
        error("No RootForTest found")
    }

    private fun findNodeByTag(
        node: SemanticsNode,
        tag: String,
    ): SemanticsNode {
        if (node.config.contains(SemanticsProperties.TestTag) && node.config[SemanticsProperties.TestTag] == tag) {
            return node
        }
        for (child in node.children) {
            val found = runCatching { findNodeByTag(child, tag) }.getOrNull()
            if (found != null) return found
        }
        error("No node found for tag $tag")
    }
}
