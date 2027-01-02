// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPatternScope
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.focus.ViewportInsetBringIntoViewSpec
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class NativeEdgeToEdgeAndImeBringIntoViewTest {
    @Test
    public fun textEditorClearsImeInUnclippedList() {
        verifyEditorClearance { padding, content ->
            LazyParchmentList(contentPadding = padding, clipToPadding = false, content = content)
        }
    }

    @Test
    public fun textEditorClearsImeInUnclippedGrid() {
        verifyEditorClearance { padding, content ->
            LazyParchmentGrid(ParchmentGridCells.Fixed(1), contentPadding = padding, content = content)
        }
    }

    @Test
    public fun textEditorClearsImeInUnclippedMasonry() {
        verifyEditorClearance { padding, content ->
            LazyParchmentMasonryGrid(
                columns = ParchmentGridCells.Fixed(1),
                aspectRatios = ItemAspectRatios { 2f },
                contentPadding = padding,
                content = content,
            )
        }
    }

    @Test
    public fun bothPhysicalEdgesClampAndPivotReadsOverlappingChromeOnlyOnce() {
        val delegate = object : BringIntoViewSpec {}
        val regular = ViewportInsetBringIntoViewSpec(delegate, insetState(20, 40))
        assertEquals(-15f, regular.calculateScrollDistance(5f, 50f, 500f), 0.01f)
        assertEquals(30f, regular.calculateScrollDistance(440f, 50f, 500f), 0.01f)
        assertEquals(0f, regular.calculateScrollDistance(Float.NaN, 50f, 500f), 0f)
        val huge = ViewportInsetBringIntoViewSpec(delegate, insetState(300, 300))
        assertEquals(-19.5f, huge.calculateScrollDistance(230f, 1f, 500f), 0.01f)
        var reads = 0
        val pivot =
            ParchmentPivotBringIntoViewSpec(0.25f) {
                reads++
                100f
            }
        val mirrored = ViewportInsetBringIntoViewSpec(pivot, insetState(40, 20, reverse = true)) { 70f }
        assertEquals(25f, mirrored.calculateScrollDistance(250f, 80f, 500f), 0.01f)
        assertEquals(1, reads)
    }

    @Test
    public fun changingImePaddingClearsTheAlreadyFocusedEditor() {
        verifyImeReveal(Modifier)
    }

    @Test
    public fun imeRevealsTheWholeRowWhenTheEditorReportsOnlyItsCaret() {
        verifyImeReveal(Modifier.focusProperties { focusRect = Rect(5f, 0f, 7f, 24f) })
    }

    private fun verifyImeReveal(editor: Modifier) {
        val target = FocusRequester()
        var imeOpen by mutableStateOf(false)
        var bottom = Float.NaN
        withComposeNativeHost(200, 460, content = {
            val row = with(LocalDensity.current) { 100.toDp() }
            val padding = WindowInsets(top = 20, bottom = if (imeOpen) 160 else 0).asPaddingValues()
            LazyParchmentList(contentPadding = padding) {
                items(3) { Box(Modifier.fillMaxWidth().height(row)) }
                item {
                    BasicTextField(
                        state = rememberTextFieldState("Editor"),
                        modifier =
                            editor.fillMaxWidth().height(row).focusRequester(target).onGloballyPositioned {
                                bottom = it.positionInRoot().y + it.size.height
                            },
                    )
                }
                items(4) { Box(Modifier.fillMaxWidth().height(row)) }
            }
        }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(5)
            assertEquals(420f, bottom, 1f)
            imeOpen = true
            host.stepFrames(30)
            assertEquals(300f, bottom, 2f)
        }
    }

    @Test
    public fun changingImePaddingRevealsTheEditorInsideAnOversizedItem() {
        verifyNestedImeReveal(Modifier)
    }

    @Test
    public fun imeRevealsTheFocusedEditorWithinATallItemWhenOnlyTheCaretIsReported() {
        verifyNestedImeReveal(Modifier.focusProperties { focusRect = Rect(5f, 0f, 7f, 24f) })
    }

    private fun verifyNestedImeReveal(editor: Modifier) {
        val target = FocusRequester()
        var imeOpen by mutableStateOf(false)
        var bottom = Float.NaN
        withComposeNativeHost(200, 460, content = {
            val row = with(LocalDensity.current) { 100.toDp() }
            val padding = WindowInsets(top = 20, bottom = if (imeOpen) 160 else 0).asPaddingValues()
            LazyParchmentList(contentPadding = padding) {
                item {
                    Column {
                        Box(Modifier.height(row * 3))
                        BasicTextField(
                            state = rememberTextFieldState("Editor"),
                            modifier =
                                editor.fillMaxWidth().height(row).focusRequester(target).onGloballyPositioned {
                                    bottom = it.positionInRoot().y + it.size.height
                                },
                        )
                        Box(Modifier.height(row * 3))
                    }
                }
            }
        }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(5)
            assertEquals(420f, bottom, 1f)
            imeOpen = true
            host.stepFrames(30)
            assertEquals(300f, bottom, 2f)
        }
    }

    @Test
    public fun imeFollowsTheCaretWhenTheEditorIsTallerThanTheRemainingViewport() {
        val target = FocusRequester()
        var imeOpen by mutableStateOf(false)
        var top = Float.NaN
        withComposeNativeHost(200, 460, content = {
            val row = with(LocalDensity.current) { 100.toDp() }
            val padding = WindowInsets(top = 20, bottom = if (imeOpen) 160 else 0).asPaddingValues()
            LazyParchmentList(contentPadding = padding) {
                item {
                    BasicTextField(
                        state = rememberTextFieldState("Editor"),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(row * 4)
                                .focusRequester(target)
                                .focusProperties { focusRect = Rect(5f, 350f, 7f, 374f) }
                                .onGloballyPositioned { top = it.positionInRoot().y },
                    )
                }
                items(4) { Box(Modifier.height(row)) }
            }
        }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(5)
            assertEquals(20f, top, 1f)
            imeOpen = true
            host.stepFrames(30)
            assertEquals(300f, top + 374f, 2f)
        }
    }

    @Test
    public fun growingImeSwitchesFromTheWholeEditorToItsCaretDuringReveal() {
        val state = ParchmentState()
        val target = FocusRequester()
        val caret = Rect(5f, 280f, 7f, 304f)
        var imeHeight by mutableIntStateOf(0)
        var top = Float.NaN
        withComposeNativeHost(200, 460, content = {
            val row = with(LocalDensity.current) { 100.toDp() }
            val editorHeight = with(LocalDensity.current) { 320.toDp() }
            val padding = WindowInsets(top = 20, bottom = imeHeight).asPaddingValues()
            LazyParchmentList(state = state, contentPadding = padding) {
                item { Box(Modifier.fillMaxWidth().height(row)) }
                item {
                    BasicTextField(
                        state = rememberTextFieldState("Editor"),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(editorHeight)
                                .focusRequester(target)
                                .focusProperties { focusRect = caret }
                                .onGloballyPositioned { top = it.positionInRoot().y },
                    )
                }
                items(4) { Box(Modifier.height(row)) }
            }
        }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(5)
            assertEquals(120f, top, 1f)
            // The field fits in 360 px, then the IME leaves only 260 px during the same scroll.
            imeHeight = 80
            host.stepFrames(4)
            assertTrue(state.isScrollInProgress)
            imeHeight = 180
            host.stepFrames(30)
            assertFalse(state.isScrollInProgress)
            assertEquals(280f, top + caret.bottom, 2f)
        }
    }

    @Test
    public fun imeFollowsTheCaretWhenTheEditorCannotFitBelowThePinnedHeader() {
        val state = ParchmentState()
        val target = FocusRequester()
        val caret = Rect(5f, 220f, 7f, 244f)
        var imeOpen by mutableStateOf(false)
        var top = Float.NaN
        withComposeNativeHost(200, 460, content = {
            val density = LocalDensity.current
            val row = with(density) { 100.toDp() }
            val padding = WindowInsets(top = 20, bottom = if (imeOpen) 160 else 0).asPaddingValues()
            LazyParchmentList(state = state, contentPadding = padding) {
                stickyHeader { Box(Modifier.fillMaxWidth().height(with(density) { 80.toDp() })) }
                item { Box(Modifier.fillMaxWidth().height(row)) }
                item {
                    BasicTextField(
                        state = rememberTextFieldState("Editor"),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(with(density) { 260.toDp() })
                                .focusRequester(target)
                                .focusProperties { focusRect = caret }
                                .onGloballyPositioned { top = it.positionInRoot().y },
                    )
                }
                items(4) { Box(Modifier.height(row)) }
            }
        }) { host ->
            state.scrollEngine.jumpTo(100L)
            host.stepFrames(5)
            assertTrue(target.requestFocus())
            host.stepFrames(5)
            assertEquals(100f, top, 1f)
            imeOpen = true
            host.stepFrames(30)
            assertEquals(300f, top + caret.bottom, 2f)
        }
    }

    @Test
    public fun reverseStickyHeaderAndOverlappingPivotInsetShareTheBottomEdge() {
        val state = ParchmentState()
        val target = FocusRequester()
        var top = Float.NaN
        val pivot = ParchmentPivotBringIntoViewSpec(pivotFraction = 0.25f) { 40f }
        withComposeNativeHost(320, 500, content = {
            val density = LocalDensity.current
            val row = with(density) { 80.toDp() }
            val header = with(density) { 60.toDp() }
            val padding = WindowInsets(top = 20, bottom = 40).asPaddingValues()
            CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
                LazyParchmentList(state = state, reverseLayout = true, contentPadding = padding) {
                    stickyHeader { Box(Modifier.fillMaxWidth().height(header)) }
                    items(30, key = { it + 1L }) { index ->
                        val modifier =
                            if (index == 5) {
                                Modifier.focusRequester(target).onGloballyPositioned { top = it.positionInRoot().y }
                            } else {
                                Modifier
                            }
                        Box(modifier.fillMaxWidth().height(row).focusable())
                    }
                }
            }
        }) { host ->
            state.scrollEngine.jumpTo(360L)
            host.stepFrames(3)
            assertTrue(target.requestFocus())
            host.stepFrames(30)
            // 500 - (40 padding + 60 header) - 25% of 380 free pixels - 80 item pixels.
            assertEquals(225f, top, 2f)
        }
    }

    @Test
    public fun forcedFocusClearAndReorderRestoreTheSameOffscreenKeyBeforeTheNextFrame() {
        val state = ParchmentState()
        val target = FocusRequester()
        val outside = FocusRequester()
        var focusedKey = -1L
        var manager: FocusManager? = null
        var keys by mutableStateOf((1L..16L).toList())
        withComposeNativeHost(400, 260, content = {
            manager = LocalFocusManager.current
            val edge = with(LocalDensity.current) { 100.toDp() }
            Column {
                Box(Modifier.size(edge).focusRequester(outside).focusable())
                LazyParchmentShelf(state = state, modifier = Modifier.parchmentTvFocusGroup().height(edge)) {
                    items(keys.size, key = { keys[it] }) { index ->
                        val key = keys[index]
                        val modifier = if (key == 3L) Modifier.focusRequester(target) else Modifier
                        Box(modifier.size(edge).onFocusChanged { if (it.isFocused) focusedKey = key }.focusable())
                    }
                }
            }
        }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(2)
            assertEquals(3L, focusedKey)
            checkNotNull(manager).clearFocus(force = true)
            assertTrue(outside.requestFocus())
            keys = keys.reversed()
            host.stepFrames(4)
            state.scrollEngine.jumpTo(0L)
            host.stepFrames(4)
            focusedKey = -1L
            assertTrue(checkNotNull(manager).moveFocus(FocusDirection.Down))
            assertEquals(3L, focusedKey)
        }
    }

    @Test
    public fun customFallbackSurvivesAutomaticShelfGroupingWhenRememberedKeyDisappears() {
        val state = ParchmentState()
        val fallback = FocusRequester()
        val outside = FocusRequester()
        val initial = FocusRequester()
        var manager: FocusManager? = null
        var includeInitial by mutableStateOf(true)
        var focused = -1L
        withComposeNativeHost(400, 260, content = {
            manager = LocalFocusManager.current
            val edge = with(LocalDensity.current) { 100.toDp() }
            Column {
                Box(Modifier.size(edge).focusRequester(outside).focusable())
                LazyParchmentShelf(state = state, modifier = Modifier.parchmentTvFocusGroup(fallback).height(edge)) {
                    items(2) { Box(Modifier.size(edge).focusable()) }
                    item(key = 22L) {
                        Box(
                            Modifier
                                .size(edge)
                                .focusRequester(fallback)
                                .onFocusChanged {
                                    if (it.isFocused) focused = 22L
                                }.focusable(),
                        )
                    }
                    if (includeInitial) {
                        item(key = 33L) {
                            Box(
                                Modifier
                                    .size(edge)
                                    .focusRequester(initial)
                                    .onFocusChanged {
                                        if (it.isFocused) focused = 33L
                                    }.focusable(),
                            )
                        }
                    }
                }
            }
        }) { host ->
            assertTrue(outside.requestFocus())
            assertTrue(checkNotNull(manager).moveFocus(FocusDirection.Down))
            assertEquals(22L, focused)
            assertTrue(initial.requestFocus())
            assertEquals(33L, focused)
            assertTrue(outside.requestFocus())
            includeInitial = false
            host.stepFrames(4)
            assertTrue(checkNotNull(manager).moveFocus(FocusDirection.Down))
            assertEquals(22L, focused)
        }
        assertEquals(null, state.focusMemory.key)
    }

    @Test
    public fun callerCanCancelShelfExitAndRtlPageDownFollowsPhysicalDirection() {
        val state = ParchmentState()
        val start = FocusRequester()
        var manager: FocusManager? = null
        var cancel = true
        withComposeNativeHost(400, 260, content = {
            manager = LocalFocusManager.current
            val edge = with(LocalDensity.current) { 100.toDp() }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column {
                    val modifier =
                        Modifier.height(edge).focusProperties { onExit = { if (cancel) cancelFocusChange() } }
                    LazyParchmentShelf(state = state, modifier = modifier, reverseLayout = true) {
                        items(20) { index ->
                            val card = if (index == 0) Modifier.focusRequester(start) else Modifier
                            Box(card.size(edge).focusable())
                        }
                    }
                    Box(Modifier.size(edge).focusable())
                }
            }
        }) { host ->
            assertTrue(start.requestFocus())
            host.stepFrames(2)
            assertFalse(checkNotNull(manager).moveFocus(FocusDirection.Down))
            cancel = false
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_PAGE_DOWN))
            host.stepFrames(4)
            assertEquals(400L, state.scrollOffsetPixels)
        }
    }

    @Test
    public fun horizontalRtlKeepsTheStickyHeaderAndPivotAtTheSameLeadingEdge() {
        for (reverse in listOf(false, true)) {
            val target = FocusRequester()
            val state = ParchmentState()
            var left = Float.NaN
            withComposeNativeHost(500, 140, content = {
                val density = LocalDensity.current
                val card = with(density) { 80.toDp() }
                val header = with(density) { 60.toDp() }
                val padding = with(density) { PaddingValues(start = 40.toDp(), end = 20.toDp()) }
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalBringIntoViewSpec provides ParchmentPivotBringIntoViewSpec(0.25f),
                ) {
                    LazyParchmentShelf(state = state, reverseLayout = reverse, contentPadding = padding) {
                        stickyHeader { Box(Modifier.size(header)) }
                        items(24, key = { it + 1L }) { index ->
                            val modifier =
                                if (index == 5) {
                                    Modifier.focusRequester(target).onGloballyPositioned {
                                        left = it.positionInRoot().x
                                    }
                                } else {
                                    Modifier
                                }
                            Box(modifier.size(card).focusable())
                        }
                    }
                }
            }) { host ->
                state.scrollEngine.jumpTo(360L)
                host.stepFrames(3)
                assertTrue(target.requestFocus())
                host.stepFrames(30)
                assertEquals(if (reverse) 175f else 225f, left, 2f)
            }
        }
    }

    @Test
    public fun standaloneGroupRetainsChildFocusAndHonorsCancelFallback() {
        val outside = FocusRequester()
        val child = FocusRequester()
        var manager: FocusManager? = null
        var blocked by mutableStateOf(true)
        var focused = false
        withComposeNativeHost(400, 260, content = {
            val edge = with(LocalDensity.current) { 100.toDp() }
            manager = LocalFocusManager.current
            Column {
                Box(Modifier.size(edge).focusRequester(outside).focusable())
                val fallback = if (blocked) FocusRequester.Cancel else FocusRequester.Default
                Row(Modifier.parchmentTvFocusGroup(fallback)) {
                    Box(Modifier.size(edge).focusable())
                    Box(
                        Modifier
                            .size(edge)
                            .focusRequester(child)
                            .onFocusChanged { focused = it.isFocused }
                            .focusable(),
                    )
                }
            }
        }) { host ->
            assertTrue(outside.requestFocus())
            assertFalse(checkNotNull(manager).moveFocus(FocusDirection.Down))
            blocked = false
            host.stepFrames(3)
            assertTrue(child.requestFocus())
            assertTrue(outside.requestFocus())
            assertFalse(focused)
            assertTrue(checkNotNull(manager).moveFocus(FocusDirection.Down))
            assertTrue(focused)
        }
    }

    @Test
    public fun multipleRootsShareOneCellAndKeepTheirOriginAndMeasuredExtent() {
        val state = ParchmentState()
        var first = Float.NaN
        var second = Float.NaN
        withComposeNativeHost(300, 250, content = {
            val row = with(LocalDensity.current) { 80.toDp() }
            LazyParchmentList(state = state) {
                item {
                    Box(Modifier.size(row).onGloballyPositioned { first = it.positionInRoot().y })
                    Box(Modifier.size(row * 2).animateItem().onGloballyPositioned { second = it.positionInRoot().y })
                }
                item { Box(Modifier.size(row)) }
            }
        }) { host ->
            val cells = state.layoutInfo.visibleItemsInfo
            assertEquals(2, cells.size)
            assertEquals(160, cells[0].size.height)
            assertEquals(160, cells[1].offset.y)
            assertEquals(0f, first, 0.01f)
            assertEquals(first, second, 0.01f)
            val root = (host.view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
            assertEquals(2, root.descendants().count { it.config.contains(SemanticsProperties.CollectionItemInfo) })
        }
    }

    @Test
    public fun patternSemanticsFollowRepeatedGroupsInBothOrientations() {
        for (orientation in listOf(Orientation.Vertical, Orientation.Horizontal)) {
            val pattern =
                parchmentPattern(orientation) {
                    group(GridPatternItemDefinition(0, 0, 2, 2))
                    group(GridPatternItemDefinition(0, 0, 2, 2))
                }
            val vertical = orientation == Orientation.Vertical
            val width = if (vertical) 100 else 320
            val height = if (vertical) 320 else 100
            withComposeNativeHost(width, height, content = {
                if (vertical) {
                    LazyParchmentPattern(pattern) { items(3) { Box(Modifier.fillMaxWidth()) } }
                } else {
                    LazyHorizontalParchmentPattern(pattern) { items(3) { Box(Modifier.fillMaxWidth()) } }
                }
            }) { host ->
                val root = (host.view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
                val nodes = root.descendants().filter { it.config.contains(SemanticsProperties.CollectionItemInfo) }
                val last = nodes.last().config[SemanticsProperties.CollectionItemInfo]
                assertEquals(2, last.rowSpan)
                assertEquals(2, last.columnSpan)
                assertEquals(if (vertical) 4 else 0, last.rowIndex)
                assertEquals(if (vertical) 0 else 4, last.columnIndex)
            }
        }
    }

    @Test
    public fun gridItemsExposeMeasuredSpansAndStickyHeadersAreSingleHeadings() {
        withComposeNativeHost(360, 400, content = {
            val row = with(LocalDensity.current) { 80.toDp() }
            Column {
                LazyParchmentGrid(
                    ParchmentGridCells.Fixed(3),
                    modifier = Modifier.height(row * 2),
                    spanSizeLookup = GridSpanSizeLookup { index, _ -> if (index == 0) 2 else 1 },
                ) {
                    items(3) { Box(Modifier.fillMaxWidth().height(row)) }
                }
                LazyParchmentList {
                    stickyHeader { Box(Modifier.fillMaxWidth().height(row)) }
                    item { Box(Modifier.fillMaxWidth().height(row)) }
                }
            }
        }) { host ->
            val root = (host.view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
            val nodes = root.descendants().toList()
            val items = nodes.filter { it.config.contains(SemanticsProperties.CollectionItemInfo) }
            val cells = items.map { it.config[SemanticsProperties.CollectionItemInfo] }
            assertEquals(5, cells.size)
            assertEquals(2, cells[0].columnSpan)
            assertEquals(2, cells[1].columnIndex)
            assertEquals(1, cells[2].rowIndex)
            val heading = nodes.single { it.config.contains(SemanticsProperties.Heading) }
            assertEquals(0, heading.config[SemanticsProperties.CollectionItemInfo].rowIndex)
            assertEquals(1, heading.config[SemanticsProperties.CollectionItemInfo].columnSpan)
        }
    }
}

private fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
    sequence {
        for (child in children) {
            yield(child)
            yieldAll(child.descendants())
        }
    }

private fun verifyEditorClearance(hostContent: @Composable (PaddingValues, ParchmentPatternScope.() -> Unit) -> Unit) {
    val target = FocusRequester()
    var bottom = Float.NaN
    withComposeNativeHost(200, 460, content = {
        val row = with(LocalDensity.current) { 100.toDp() }
        val padding = WindowInsets(top = 20).union(WindowInsets(bottom = 160)).asPaddingValues()
        hostContent(padding) {
            items(10) { index ->
                if (index == 3) {
                    BasicTextField(
                        state = rememberTextFieldState("Editor"),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(row)
                                .focusRequester(target)
                                .onGloballyPositioned { bottom = it.positionInRoot().y + it.size.height },
                    )
                } else {
                    Box(Modifier.fillMaxWidth().height(row))
                }
            }
        }
    }) { host ->
        assertTrue(target.requestFocus())
        host.stepFrames(30)
        assertTrue("Expected the editor fully above the IME, got bottom=$bottom", bottom in 120f..302f)
    }
}

private fun insetState(
    before: Int,
    after: Int,
    reverse: Boolean = false,
): ParchmentState {
    val axis = ParchmentAxisConfig(Orientation.Vertical, reverse, before, after)
    val info = ParchmentLayoutInfo(emptyList(), 0L, 500L, 1, IntSize(500, 500), axis)
    return ParchmentState().apply { applyMeasureResult(info, 0, 0, null) }
}
