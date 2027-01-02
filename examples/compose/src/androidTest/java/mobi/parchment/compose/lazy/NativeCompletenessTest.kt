// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.findNodeByTag
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.findRootForTest
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.mountMeasuredCompose
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.settleAndRelayout
import mobi.parchment.compose.lazy.ComposeAndroidTestInput.dispatchTouchSwipe
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class NativeCompletenessTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun nested2LevelStickyHeadersFootersAndSilentDecorationsPreserveSemanticsAndClicks() {
        val listState = ParchmentState()
        val parentPinProgress = FloatArray(1)
        val childLevel = IntArray(1) { -1 }
        val clickedItem = IntArray(1) { -1 }
        lateinit var composeView: ComposeView
        val slotDeco = ParchmentSlotDecoration { _ -> drawContent() }

        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(360, 420)) {
                    LazyParchmentList(
                        modifier = Modifier.fillMaxSize().testTag("sections-list").parchmentFrameRate(listState),
                        state = listState,
                        overscrollEffect = null,
                    ) {
                        sectionDecoration(graySectionDecoration())
                        stickyHeader(key = 1000L) { headerState ->
                            parentPinProgress[0] = headerState.pinProgress
                            Box(Modifier.fillMaxWidth().height(40.dp).testTag("parent-header"))
                        }
                        nestedStickyHeader(key = 1001L) { childState ->
                            childLevel[0] = childState.level
                            Box(Modifier.fillMaxWidth().height(32.dp).testTag("child-header"))
                        }
                        items(6, key = { it.toLong() + 1L }) { idx ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(70.dp)
                                    .parchmentSlotDecoration(listState, idx + 2, idx.toLong() + 1L, slotDeco)
                                    .clickable { clickedItem[0] = idx }
                                    .testTag("row-$idx"),
                            )
                        }
                        sectionFooter(key = 2000L) {
                            Box(Modifier.fillMaxWidth().height(36.dp).testTag("section-footer"))
                        }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(360, 420))
        activity.scenario.onActivity { runBlocking { listState.scrollToItem(index = 3, scrollOffset = 0) } }
        settleAndRelayout(activity, composeView, IntSize(360, 420))

        activity.scenario.onActivity {
            val root = findRootForTest(composeView).semanticsOwner.unmergedRootSemanticsNode
            val listNode = findNodeByTag(root, "sections-list")
            assertEquals(9, listNode.config[SemanticsProperties.CollectionInfo].rowCount)
            val rowNode = findNodeByTag(root, "row-2")
            assertTrue(rowNode.config[SemanticsActions.OnClick].action?.invoke() == true)
            assertEquals(2, clickedItem[0])
            assertEquals(1, childLevel[0])
            assertTrue("Expected parent sticky header pinProgress > 0", parentPinProgress[0] > 0f)
        }
    }

    private fun graySectionDecoration(): ParchmentSectionDecoration =
        ParchmentSectionDecoration(
            background = { origin, size ->
                drawRect(
                    color = Color.LightGray,
                    topLeft = Offset(origin.x.toFloat(), origin.y.toFloat()),
                    size = Size(size.width.toFloat(), size.height.toFloat()),
                )
            },
        )

    @Test
    fun multiGroupPatternRendersAlternatingHeroAndPairGroups() {
        val patternState = ParchmentState()
        val multiPattern =
            parchmentPattern {
                group(GridPatternItemDefinition(0, 0, 2, 2))
                group(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                )
            }
        lateinit var composeView: ComposeView
        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(300, 450)) {
                    LazyParchmentPattern(
                        pattern = multiPattern,
                        modifier = Modifier.fillMaxSize(),
                        state = patternState,
                        overscrollEffect = null,
                    ) {
                        items(9, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxSize()) }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(300, 450))
        val tiles = patternState.layoutInfo.visibleItemsInfo
        assertTrue(tiles.size >= 3)
        assertEquals(300, tiles[0].size.width)
        assertEquals(150, tiles[1].size.width)
        assertEquals(150, tiles[2].size.width)
    }

    @Test
    fun scrollCaptureSemanticsTraverseMultipleViewportsWithoutBlankFrames() {
        val state = ParchmentState()
        lateinit var composeView: ComposeView
        lateinit var uiScope: CoroutineScope
        val offsetScrollConsumed = AtomicReference(Offset.Zero)
        val offsetScrollDone = CountDownLatch(1)
        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(320, 300)) {
                    uiScope = rememberCoroutineScope()
                    LazyParchmentList(
                        modifier = Modifier.fillMaxSize().testTag("capture-list"),
                        state = state,
                        overscrollEffect = null,
                    ) {
                        items(30, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxWidth().height(80.dp)) }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(320, 300))

        lateinit var scrollByAction: (Float, Float) -> Boolean
        activity.scenario.onActivity {
            val root = findRootForTest(composeView).semanticsOwner.rootSemanticsNode
            val node = findNodeByTag(root, "capture-list")
            assertTrue(node.config.contains(SemanticsProperties.VerticalScrollAxisRange))
            assertTrue(node.config.contains(SemanticsActions.ScrollBy))
            assertTrue(node.config.contains(SemanticsActions.ScrollByOffset))
            val scrollByOffset = node.config[SemanticsActions.ScrollByOffset]
            uiScope.launch {
                offsetScrollConsumed.set(scrollByOffset(Offset(0f, 150f)))
                offsetScrollDone.countDown()
            }
            scrollByAction = checkNotNull(node.config[SemanticsActions.ScrollBy].action)
        }
        assertTrue(offsetScrollDone.await(5, TimeUnit.SECONDS))
        settleAndRelayout(activity, composeView, IntSize(320, 300))
        repeat(4) {
            activity.scenario.onActivity {
                assertTrue(scrollByAction(0f, 250f))
            }
            settleAndRelayout(activity, composeView, IntSize(320, 300))
            assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
        assertTrue(state.scrollOffsetPixels > 0L)
        assertTrue(offsetScrollConsumed.get().y > 0f)
    }

    @Test
    fun circularListAndCircularPatternWrapAcrossSeamWithFiniteSemanticsCount() {
        val listState = ParchmentState()
        val patternState = ParchmentState()
        lateinit var composeView: ComposeView

        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(300, 300)) {
                    LazyParchmentList(
                        modifier = Modifier.fillMaxSize().testTag("circular-list"),
                        state = listState,
                        circular = true,
                    ) {
                        items(5, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxWidth().height(100.dp)) }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(300, 300))

        activity.scenario.onActivity {
            val root = findRootForTest(composeView).semanticsOwner.unmergedRootSemanticsNode
            val node = findNodeByTag(root, "circular-list")
            assertEquals(5, node.config[SemanticsProperties.CollectionInfo].rowCount)
            assertTrue(listState.dispatchRawDelta(-150f) < 0f)
        }
        settleAndRelayout(activity, composeView, IntSize(300, 300))
        assertTrue(4 in listState.layoutInfo.visibleItemsInfo.map { it.index })

        val pattern =
            ParchmentPattern.vertical(
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                ),
            )
        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(300, 300)) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        modifier = Modifier.fillMaxSize().testTag("circular-pattern"),
                        state = patternState,
                        circular = true,
                    ) {
                        items(6, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxSize()) }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(300, 300))
        activity.scenario.onActivity { assertTrue(patternState.dispatchRawDelta(-120f) < 0f) }
        settleAndRelayout(activity, composeView, IntSize(300, 300))
        assertTrue(patternState.layoutInfo.visibleItemsInfo.any { it.index >= 4 })
    }

    @Test
    fun nestedOverscrollImeTailFollowAndDisabledScrollHonorOwnership() {
        val state = ParchmentState()
        val bottomInset = mutableStateOf(0.dp)
        val userScrollEnabled = mutableStateOf(true)
        val ancestorUnconsumedY = FloatArray(1)
        val ancestorConnection =
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    ancestorUnconsumedY[0] += available.y
                    return Offset.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity = Velocity.Zero
            }
        lateinit var composeView: ComposeView

        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(320, 320)) {
                    Box(Modifier.fillMaxSize().nestedScroll(ancestorConnection)) {
                        LazyParchmentList(
                            modifier = Modifier.fillMaxSize(),
                            state = state,
                            contentPadding = PaddingValues(bottom = bottomInset.value),
                            followTailThreshold = 100.dp,
                            userScrollEnabled = userScrollEnabled.value,
                            overscrollEffect = null,
                        ) {
                            items(12, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxWidth().height(80.dp)) }
                        }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(320, 320))

        dispatchTouchSwipe(composeView, Offset(160f, 80f), Offset(160f, 260f), steps = 6, stepMs = 16L)
        settleAndRelayout(activity, composeView, IntSize(320, 320))
        assertEquals(0L, state.scrollOffsetPixels)
        assertTrue("Expected ancestor to receive unconsumed pull-down delta", ancestorUnconsumedY[0] > 0f)

        activity.scenario.onActivity { userScrollEnabled.value = false }
        settleAndRelayout(activity, composeView, IntSize(320, 320))
        dispatchTouchSwipe(composeView, Offset(160f, 260f), Offset(160f, 60f), steps = 6, stepMs = 16L)
        settleAndRelayout(activity, composeView, IntSize(320, 320))
        assertEquals(0L, state.scrollOffsetPixels)

        activity.scenario.onActivity { runBlocking { state.scrollToItem(index = 11, scrollOffset = 0) } }
        settleAndRelayout(activity, composeView, IntSize(320, 320))
        val tailBeforeIme = state.scrollOffsetPixels
        assertTrue(tailBeforeIme > 0L)

        activity.scenario.onActivity { bottomInset.value = 120.dp }
        settleAndRelayout(activity, composeView, IntSize(320, 320))
        assertTrue(state.canScrollForward || state.scrollOffsetPixels >= tailBeforeIme)
    }

    @Test
    fun carouselFocalSnapRendersHeroLtrAndMultiBrowseRtl() {
        val heroState = ParchmentState()
        val rtlState = ParchmentState()
        lateinit var composeView: ComposeView

        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(400, 200)) {
                    LazyParchmentCarousel(
                        modifier = Modifier.fillMaxSize(),
                        preset = ParchmentCarouselPreset.HERO,
                        state = heroState,
                        focalSnap = true,
                        overscrollEffect = null,
                    ) {
                        items(6, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxSize()) }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(400, 200))
        assertTrue(heroState.layoutInfo.visibleItemsInfo.isNotEmpty())

        activity.scenario.onActivity { screen ->
            composeView =
                mountMeasuredCompose(screen, IntSize(400, 200)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        LazyParchmentCarousel(
                            modifier = Modifier.fillMaxSize(),
                            preset = ParchmentCarouselPreset.MULTI_BROWSE,
                            preferredCardWidth = 140.dp,
                            state = rtlState,
                            focalSnap = true,
                            overscrollEffect = null,
                        ) {
                            items(8, key = { it.toLong() }) { _ -> Box(Modifier.fillMaxSize()) }
                        }
                    }
                }
        }
        settleAndRelayout(activity, composeView, IntSize(400, 200))
        assertNotNull(rtlState.layoutInfo.visibleItemsInfo.firstOrNull())
    }
}
