// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class LazyParchmentPatternTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun verticalPatternMatchesGridPatternViewPixelBounds() {
        activity.scenario.onActivity { screen ->
            val definitions =
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 2),
                    GridPatternItemDefinition(0, 2, 1, 1),
                    GridPatternItemDefinition(1, 2, 1, 1),
                )
            val viewWidth = 300
            val viewHeight = 400
            val grid = GridPatternView<FixedCountAdapter>(screen)
            grid.setSnapAlignment(SnapAlignment(0.0, 0.0))
            grid.addGridPatternGroupDefinition(definitions)
            grid.adapter = FixedCountAdapter(screen, 12)
            screen.setContentView(grid, ViewGroup.LayoutParams(viewWidth, viewHeight))
            grid.measure(
                MeasureSpec.makeMeasureSpec(viewWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(viewHeight, MeasureSpec.EXACTLY),
            )
            grid.layout(0, 0, viewWidth, viewHeight)

            val expectedBounds = mutableListOf<IntArray>()
            collectTaggedBounds(grid, 0, 0, expectedBounds)
            assertTrue(expectedBounds.isNotEmpty())

            val state = ParchmentState()
            val pattern = ParchmentPattern.vertical(definitions)
            val host =
                mountCompose(screen, viewWidth, viewHeight) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        items(12, key = { it.toLong() }) { index ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "Tile $index" })
                        }
                    }
                }
            assertTrue(host.width == viewWidth)
            val byIndex = state.layoutInfo.visibleItemsInfo.associateBy { it.index }
            for (entry in expectedBounds) {
                val info = checkNotNull(byIndex[entry[0]])
                assertEquals(entry[1], info.offset.x)
                assertEquals(entry[2], info.offset.y)
                assertEquals(entry[3], info.size.width)
                assertEquals(entry[4], info.size.height)
            }
        }
    }

    @Test
    fun horizontalPatternHonorsLtrAndRtlLayoutDirection() {
        activity.scenario.onActivity { screen ->
            val pattern =
                ParchmentPattern.horizontal(
                    listOf(
                        GridPatternItemDefinition(0, 0, 2, 1),
                        GridPatternItemDefinition(0, 1, 1, 1),
                        GridPatternItemDefinition(1, 1, 1, 1),
                    ),
                )
            val ltrState = ParchmentState()
            mountCompose(screen, 300, 200) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    LazyHorizontalParchmentPattern(
                        pattern = pattern,
                        state = ltrState,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        items(9, key = { it.toLong() }) { index ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "H $index" })
                        }
                    }
                }
            }
            val ltrFirst = ltrState.layoutInfo.visibleItemsInfo.first { it.index == 0 }
            assertEquals(0, ltrFirst.offset.x)

            val rtlState = ParchmentState()
            mountCompose(screen, 300, 200) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    LazyHorizontalParchmentPattern(
                        pattern = pattern,
                        state = rtlState,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        items(9, key = { it.toLong() }) { index ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "H $index" })
                        }
                    }
                }
            }
            val rtlFirst = rtlState.layoutInfo.visibleItemsInfo.first { it.index == 0 }
            assertEquals(300 - rtlFirst.size.width, rtlFirst.offset.x)
        }
    }

    @Test
    fun sparse262144TileDeepJumpAndReturnRestoresExactOffset() {
        activity.scenario.onActivity { screen ->
            val sparseCount = 262_144
            val sparseSnapshot =
                object : ParchmentSnapshot {
                    override val itemCount: Int = sparseCount

                    override fun idAt(position: Int): Long = position.toLong() + 1_000L

                    override fun positionForStableId(stableId: Long): Int {
                        val candidate = (stableId - 1_000L).toInt()
                        return if (candidate in 0 until sparseCount) candidate else -1
                    }
                }
            val pattern =
                ParchmentPattern.vertical(
                    listOf(
                        GridPatternItemDefinition(0, 0, 1, 1),
                        GridPatternItemDefinition(0, 1, 1, 1),
                    ),
                )
            val state = ParchmentState()
            val view =
                mountCompose(screen, 200, 300) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        snapshot(sparseSnapshot) { position ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "S $position" })
                        }
                    }
                }
            assertEquals(0L, state.scrollOffsetPixels)
            runBlocking { state.scrollToItem(sparseCount - 2) }
            relayout(view, 200, 300)
            assertTrue(state.scrollOffsetPixels > 10_000_000L)
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == sparseCount - 1 })

            runBlocking { state.scrollToItem(0) }
            relayout(view, 200, 300)
            assertEquals(0L, state.scrollOffsetPixels)
            assertEquals(0, state.firstVisibleItemIndex)
        }
    }

    @Test
    fun prependAndDeletePreserveAnchoredStableItem() {
        val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        val state = ParchmentState()
        var ids by mutableStateOf((100L..119L).toList())
        var anchoredKey = 0L
        var anchoredY = 0
        activity.scenario.onActivity { screen ->
            val view =
                mountCompose(screen, 200, 300) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        items(ids, key = { it }) { id ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "Item $id" })
                        }
                    }
                }
            runBlocking { state.scrollToItem(index = 5, scrollOffset = 30) }
            relayout(view, 200, 300)
            val firstVisible = state.layoutInfo.visibleItemsInfo.first()
            anchoredKey = firstVisible.key
            anchoredY = firstVisible.offset.y
            ids = listOf(1L, 2L, 3L, 4L) + ids
            Snapshot.sendApplyNotifications()
        }
        awaitFrames()
        activity.scenario.onActivity {
            assertEquals(24, state.layoutInfo.totalItemsCount)
            val afterPrepend = state.layoutInfo.visibleItemsInfo.first { it.key == anchoredKey }
            assertEquals(anchoredY, afterPrepend.offset.y)
            ids = ids.drop(2)
            Snapshot.sendApplyNotifications()
        }
        awaitFrames()
        activity.scenario.onActivity {
            assertEquals(22, state.layoutInfo.totalItemsCount)
            val afterDelete = state.layoutInfo.visibleItemsInfo.first { it.key == anchoredKey }
            assertEquals(anchoredY, afterDelete.offset.y)
        }
    }

    @Test
    fun contentPaddingClipToPaddingAndCustomOverscrollEffectWireCleanly() {
        activity.scenario.onActivity { screen ->
            val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
            val state = ParchmentState()
            val scrollCalls = AtomicInteger(0)
            val trackingOverscroll =
                object : OverscrollEffect {
                    override val isInProgress: Boolean = false

                    override fun applyToScroll(
                        delta: Offset,
                        source: NestedScrollSource,
                        performScroll: (Offset) -> Offset,
                    ): Offset {
                        scrollCalls.incrementAndGet()
                        return performScroll(delta)
                    }

                    override suspend fun applyToFling(
                        velocity: Velocity,
                        performFling: suspend (Velocity) -> Velocity,
                    ) {
                        val remaining = performFling(velocity)
                        check(remaining.x.isFinite())
                    }
                }
            var clip by mutableStateOf(false)
            val view =
                mountCompose(screen, 200, 300) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        state = state,
                        contentPadding = PaddingValues(top = 40.dp, bottom = 20.dp),
                        clipToPadding = clip,
                        overscrollEffect = trackingOverscroll,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(10, key = { it.toLong() }) { index ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "P $index" })
                        }
                    }
                }
            val density = screen.resources.displayMetrics.density
            val topPadPx = (40f * density + 0.5f).toInt()
            val firstUnclipped = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(topPadPx, state.layoutInfo.beforeContentPadding)
            assertEquals(topPadPx, firstUnclipped.offset.y)

            // Flip clipToPadding to true and confirm layout remains consistent.
            clip = true
            Snapshot.sendApplyNotifications()
            relayout(view, 200, 300)
            val firstClipped = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(topPadPx, firstClipped.offset.y)
            assertEquals(0, scrollCalls.get())
        }
    }

    @Test
    fun inspectionModeClampsUnboundedPreviewConstraintsAndRendersTiles() {
        activity.scenario.onActivity { screen ->
            val pattern =
                ParchmentPattern.vertical(
                    listOf(
                        GridPatternItemDefinition(0, 0, 1, 1),
                        GridPatternItemDefinition(0, 1, 1, 1),
                    ),
                )
            val state = ParchmentState()
            val host = ComposeView(screen)
            host.setContent {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        state = state,
                        overscrollEffect = null,
                    ) {
                        items(8, key = { it.toLong() }) { index ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "Preview $index" })
                        }
                    }
                }
            }
            screen.setContentView(host)
            host.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            host.layout(0, 0, host.measuredWidth, host.measuredHeight)
            assertTrue(host.measuredWidth > 0)
            assertTrue(host.measuredHeight > 0)
            assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
    }

    @Test
    fun semanticsExposeCollectionInfoAndScrollToIndexAction() {
        val pattern =
            ParchmentPattern.vertical(
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                ),
            )
        val state = ParchmentState()
        var host: ComposeView? = null
        activity.scenario.onActivity { screen ->
            host =
                mountCompose(screen, 200, 200) {
                    LazyParchmentPattern(
                        pattern = pattern,
                        state = state,
                        modifier = Modifier.fillMaxSize().testTag("native-grid"),
                        overscrollEffect = null,
                    ) {
                        items(10, key = { it.toLong() + 50L }) { index ->
                            Box(Modifier.fillMaxSize().semantics { contentDescription = "Sem $index" })
                        }
                    }
                }
        }
        awaitFrames()
        activity.scenario.onActivity {
            val view = checkNotNull(host)
            val root = findRootForTest(view)
            val node = findNodeByTag(root.semanticsOwner.unmergedRootSemanticsNode, "native-grid")
            val info = node.config[SemanticsProperties.CollectionInfo]
            assertEquals(5, info.rowCount)
            assertEquals(2, info.columnCount)
            assertEquals(4, node.config[SemanticsProperties.IndexForKey](54L))
            val scrollTo = checkNotNull(node.config[SemanticsActions.ScrollToIndex].action)
            assertFalse(scrollTo(-1))
            assertFalse(scrollTo(10))
            assertTrue(scrollTo(8))
            relayout(view, 200, 200)
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == 8 })
        }
    }

    @Test
    fun animateItemSupportsReorderAndRemovalWithoutBreakingLayout() {
        val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        val state = ParchmentState()
        var ids by mutableStateOf(listOf(10L, 20L, 30L, 40L))
        activity.scenario.onActivity { screen ->
            mountCompose(screen, 200, 800) {
                LazyParchmentPattern(
                    pattern = pattern,
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    overscrollEffect = null,
                ) {
                    items(ids, key = { it }) { id ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .animateItem()
                                .semantics { contentDescription = "Anim $id" },
                        )
                    }
                }
            }
            assertEquals(listOf(10L, 20L, 30L, 40L), state.layoutInfo.visibleItemsInfo.map { it.key })
            ids = listOf(30L, 10L, 40L)
            Snapshot.sendApplyNotifications()
        }
        awaitFrames()
        activity.scenario.onActivity {
            assertEquals(listOf(30L, 10L, 40L), state.layoutInfo.visibleItemsInfo.map { it.key })
            val reorderedFirst = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(IntOffset(0, 0), reorderedFirst.offset)
        }
    }

    private fun awaitFrames() {
        runBlocking(Dispatchers.Main) {
            awaitFrame()
            awaitFrame()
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
        relayout(view, width, height)
        return view
    }

    private fun relayout(
        view: ComposeView,
        width: Int,
        height: Int,
    ) {
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }

    private fun findRootForTest(view: View): RootForTest {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val child = view.getChildAt(index)
                val found = runCatching { findRootForTest(child) }.getOrNull()
                if (found != null) return found
            }
        }
        error("No Compose RootForTest found in view hierarchy")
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
        error("No semantics node with tag $tag")
    }

    private fun collectTaggedBounds(
        group: ViewGroup,
        originX: Int,
        originY: Int,
        out: MutableList<IntArray>,
    ) {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            val left = originX + child.left
            val top = originY + child.top
            val tag = child.tag
            if (tag is Int) {
                out += intArrayOf(tag, left, top, child.width, child.height)
            } else if (child is ViewGroup) {
                collectTaggedBounds(child, left, top, out)
            }
        }
    }

    private class FixedCountAdapter(
        private val context: Context,
        private val total: Int,
    ) : BaseAdapter() {
        override fun getCount(): Int = total

        override fun getItem(position: Int): Any = position

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = true

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup?,
        ): View {
            val view = convertView ?: View(context)
            view.tag = position
            return view
        }
    }
}
