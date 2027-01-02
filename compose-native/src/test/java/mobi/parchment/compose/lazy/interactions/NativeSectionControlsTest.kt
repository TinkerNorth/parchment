// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentSlotDecoration
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.focus.AccordionFocusHandoff
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.internal.focus.ParchmentFocusMemory
import mobi.parchment.compose.lazy.internal.interactions.PinchZoomNode
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.motion.TwoFingerTouchEvent
import mobi.parchment.compose.lazy.motion.sendRobolectricMotion
import mobi.parchment.compose.lazy.motion.sendTwoPointerMotion
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.parchmentSlotDecoration
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.resolveScrubberKeyTarget
import mobi.parchment.compose.lazy.scrubberIndexForY
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeSectionControlsTest {
    private val sections =
        ParchmentSectionList.of(
            ParchmentSection(1L, "A", -1),
            ParchmentSection(2L, "B", -1),
            ParchmentSection(3L, "C", -1),
        )

    @Test
    public fun accordionBoundsRestoredKeysWithoutTruncatingLiveExpansion() {
        val state = ParchmentAccordionState()
        state.expandAll((1L..10_000L).toList())
        val saved = with(ParchmentAccordionState.Saver) { AlwaysAllowSaverScope.save(state) }
        val restored = requireNotNull(ParchmentAccordionState.Saver.restore(requireNotNull(saved)))
        assertEquals(10_000, state.expandedKeys.size)
        assertEquals((1L..64L).toList(), restored.expandedKeys.toList())
        assertNull(ParchmentAccordionState.Saver.restore(listOf(false, LongArray(65))))
        assertNull(ParchmentAccordionState.Saver.restore(4))
        assertNull(ParchmentAccordionState.Saver.restore(listOf("bad", longArrayOf(1L))))
    }

    @Test
    public fun reopeningOrRemovingASectionCancelsPendingHeaderFocus() {
        val memory = ParchmentFocusMemory()
        val handoff = AccordionFocusHandoff()
        val tracker = StickyPinTracker()

        fun list(expanded: Boolean): ListItemProvider =
            ListItemProvider.collect(tracker) {
                expandableSection(1L, expanded, header = { _, _ -> }) { item(key = 2L) {} }
            }
        for (reopen in listOf(false, true)) {
            handoff.prepare(list(true), memory)
            memory.focusedKey = 2L
            handoff.prepare(list(false), memory)
            assertEquals(1L, memory.pendingHeader)
            val pins = handoff.pinHeader(intArrayOf(3), memory.pendingHeader)
            assertTrue(pins.contentEquals(intArrayOf(3, 0)))
            assertTrue(pins === handoff.pinHeader(pins, memory.pendingHeader))
            memory.focusedKey = null
            val next = if (reopen) list(true) else ListItemProvider.collect(tracker) { item(key = 1L) {} }
            handoff.prepare(next, memory)
            assertNull(memory.pendingHeader)
        }
    }

    @Test
    public fun collapseStillFocusesHeaderWhenTheFocusedSlotDetachesBeforeMeasure() {
        detachChildBeforeMeasure(relinquishFocus = false)
    }

    @Test
    public fun collapseLeavesFocusAloneWhenTheSlotAlreadyLostFocus() {
        detachChildBeforeMeasure(relinquishFocus = true)
    }

    @Test
    public fun collapseStillFocusesHeaderWhenSlotResetClearsFocusBeforeDetach() {
        detachChildBeforeMeasure(relinquishFocus = false, reset = true)
    }

    private fun detachChildBeforeMeasure(
        relinquishFocus: Boolean,
        reset: Boolean = false,
    ) {
        val state = ParchmentState()
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(1L))
        var headerFocused = false
        withComposeNativeHost(200, 120, content = {
            LazyParchmentList(state = state) {
                expandableSection(
                    1L,
                    accordion,
                    header = { _, modifier ->
                        BasicText("Header", modifier.onFocusChanged { headerFocused = it.isFocused }.focusable())
                    },
                ) { item(key = 2L) { BasicText("Child") } }
            }
        }) { host ->
            // Recomposition can dispose the focused slot before the list measures its new provider.
            val child = ItemElement(state.targetResolver as ParchmentSemantics, 2L, 1, null).create()
            state.focusMemory.onFocusChanged(2L, child, true)
            if (relinquishFocus) state.focusMemory.onFocusChanged(2L, child, false)
            accordion.collapse(1L)
            if (reset) {
                child.onReset()
                state.focusMemory.onFocusChanged(2L, child, false)
            }
            child.onDetach()
            host.stepFrames(5)
            assertEquals(1, state.layoutInfo.totalItemsCount)
            assertEquals(!relinquishFocus, headerFocused)
            assertNull(state.focusMemory.pendingHeader)
        }
    }

    @Test
    public fun explicitFocusOutsideTheListAfterCollapseWinsOverHeaderRestoration() {
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(1L))
        val child = FocusRequester()
        val outside = FocusRequester()
        var outsideFocused = false
        withComposeNativeHost(240, 160, content = {
            Box(Modifier.fillMaxSize()) {
                LazyParchmentList {
                    expandableSection(
                        1L,
                        accordion,
                        header = { _, modifier -> BasicText("Header", modifier.focusable()) },
                    ) { item(key = 2L) { BasicText("Child", Modifier.focusRequester(child).focusable()) } }
                }
                BasicText(
                    "Outside",
                    Modifier.focusRequester(outside).onFocusChanged { outsideFocused = it.isFocused }.focusable(),
                )
            }
        }) { host ->
            assertTrue(child.requestFocus())
            host.stepFrames(2)
            accordion.collapse(1L)
            assertTrue(outside.requestFocus())
            assertTrue(outsideFocused)
            host.stepFrames(5)
            assertTrue(outsideFocused)
        }
    }

    @Test
    public fun onlyTheAttachedListMayCancelAPendingHeaderWhenItLeaves() {
        val state = ParchmentState()
        withComposeNativeHost(200, 120, content = {
            LazyParchmentList(state = state) { item { BasicText("Chapter") } }
        }) {
            state.focusMemory.pendingHeader = 42L
            state.detach(Any())
            assertEquals(42L, state.focusMemory.pendingHeader)
        }
        assertNull(state.focusMemory.pendingHeader)
    }

    @Test
    public fun scrubberPaddingInsetsBothTheTouchTrackAndAccessibilityBounds() {
        val state = ParchmentState()
        val selected = ArrayList<String>()
        withComposeNativeHost(80, 400, content = {
            val padding = with(LocalDensity.current) { PaddingValues(top = 140.toDp(), bottom = 20.toDp()) }
            ParchmentSectionScrubber(sections, state, Modifier.fillMaxSize(), contentPadding = padding) {
                selected += it.label
            }
        }) { host ->
            val node = host.nodes().single { it.config.contains(SemanticsProperties.ProgressBarRangeInfo) }
            assertEquals(140f, node.boundsInRoot.top, 0.01f)
            assertEquals(380f, node.boundsInRoot.bottom, 0.01f)
            val now = SystemClock.uptimeMillis()
            val point = Offset(40f, 160f)
            sendRobolectricMotion(host.view, now, now, MotionEvent.ACTION_DOWN, point)
            sendRobolectricMotion(host.view, now, now + 20L, MotionEvent.ACTION_UP, point)
            assertEquals(listOf("A"), selected)
        }
    }

    @Test
    public fun changingZoomStateDuringAPinchReleasesOnlyTheOldTarget() {
        val state = ParchmentState()
        val old = ParchmentPinchZoomState()
        val next = ParchmentPinchZoomState()
        val node = PinchZoomNode(state, old, true, null)
        old.beginPinch(32L, 0f, 0f)
        node.updateTarget(state, next, true, null)
        assertFalse(old.isPinching)
        assertNull(old.focalItemKey)
        next.beginPinch(45L, 0f, 0f)
        node.updateTarget(state, next, false, null)
        assertFalse(next.isPinching)
        assertNull(next.focalItemKey)
    }

    @Test
    public fun expandedStateAndClickActionShareOneHeaderNode() {
        val state = ParchmentAccordionState()
        withComposeNativeHost(400, 200, content = {
            LazyParchmentList {
                expandableSection(
                    10L,
                    state,
                    header = { _, modifier -> BasicText("Chapter", modifier.clickable { state.toggle(10L) }) },
                ) {}
            }
        }) { host ->
            val header = host.nodes().single { it.config.contains(SemanticsProperties.StateDescription) }
            assertEquals(Role.Button, header.config[SemanticsProperties.Role])
            assertEquals("Collapsed", header.config[SemanticsProperties.StateDescription])
            assertTrue(header.config.contains(SemanticsActions.OnClick))
            assertEquals("Chapter", header.config[SemanticsProperties.Text].single().text)
            assertTrue(requireNotNull(header.config[SemanticsActions.OnClick].action).invoke())
            host.stepFrames(2)
            val clicked = host.nodes().single { it.config.contains(SemanticsActions.OnClick) }
            assertEquals("Expanded", clicked.config[SemanticsProperties.StateDescription])
        }
    }

    @Test
    public fun scrubberRejectsInvalidProgressAndClampsFiniteValues() {
        val state = ParchmentState()
        val selected = ArrayList<String>()
        withComposeNativeHost(80, 400, content = {
            ParchmentSectionScrubber(sections, state, Modifier.fillMaxSize()) { selected += it.label }
        }) { host ->
            val node = host.nodes().single { it.config.contains(SemanticsActions.SetProgress) }
            val set = requireNotNull(node.config[SemanticsActions.SetProgress].action)
            assertFalse(set(Float.NaN))
            assertFalse(set(Float.POSITIVE_INFINITY))
            assertFalse(set(Float.NEGATIVE_INFINITY))
            assertTrue(set(Float.MAX_VALUE))
            assertTrue(set(0.5f))
            assertTrue(set(-5f))
            assertEquals(listOf("C", "B", "A"), selected)
        }
    }

    @Test
    public fun disabledScrubberKeepsItsLabelAndDropsAdjustment() {
        val state = ParchmentState()
        withComposeNativeHost(80, 400, content = {
            ParchmentSectionScrubber(sections, state, Modifier.fillMaxSize(), enabled = false)
        }) { host ->
            val node = host.nodes().single { it.config.contains(SemanticsProperties.ProgressBarRangeInfo) }
            assertTrue(node.config.contains(SemanticsProperties.Disabled))
            assertFalse(node.config.contains(SemanticsActions.SetProgress))
            assertEquals("A", node.config[SemanticsProperties.StateDescription])
        }
    }

    @Test
    public fun disabledAndBoundaryKeysReturnToHost() {
        val state = ParchmentState()
        val request = FocusRequester()
        val handledByHost = ArrayList<Key>()
        val selected = ArrayList<String>()
        var enabled by mutableStateOf(false)
        withComposeNativeHost(80, 400, content = {
            Box(Modifier.onKeyEvent { handledByHost.add(it.key) }) {
                val modifier = Modifier.fillMaxSize().focusRequester(request).focusable(enabled = !enabled)
                ParchmentSectionScrubber(sections, state, modifier, enabled) { selected += it.label }
            }
        }) { host ->
            assertTrue(request.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_HOME))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_END))
            assertTrue(selected.isEmpty())
            enabled = true
            host.stepFrames(2)
            assertTrue(request.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_HOME))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_END))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_END))
            assertEquals(listOf("C"), selected)
            assertEquals(listOf(Key.MoveHome, Key.MoveEnd, Key.MoveHome, Key.MoveEnd), handledByHost)
        }
    }

    @Test
    public fun navigationTracksPhysicalDirectionAndEscapesAtEdges() {
        for (reverse in listOf(false, true)) {
            val top = if (reverse) 2 else 0
            val bottom = 2 - top

            fun target(
                key: Key,
                index: Int,
            ) = resolveScrubberKeyTarget(key, KeyEventType.KeyDown, index, 3, reverse)
            for (key in listOf(Key.PageUp, Key.ChannelUp, Key.DirectionUp, Key.MoveHome)) {
                assertEquals(top, target(key, 1))
                assertEquals(-1, target(key, top))
            }
            for (key in listOf(Key.PageDown, Key.ChannelDown, Key.DirectionDown, Key.MoveEnd)) {
                assertEquals(bottom, target(key, 1))
                assertEquals(-1, target(key, bottom))
            }
            assertEquals(-1, target(Key.Enter, 1))
            assertEquals(-1, resolveScrubberKeyTarget(Key.PageUp, KeyEventType.KeyUp, 1, 3, reverse))
            assertEquals(-1, resolveScrubberKeyTarget(Key.PageUp, KeyEventType.KeyDown, 1, 0, reverse))
        }
        assertEquals(0, scrubberIndexForY(Float.NaN, 100, 3))
    }

    @Test
    public fun pinchSaverRejectsMalformedTiersWithoutThrowing() {
        val saver = ParchmentPinchZoomState.Saver
        assertNull(saver.restore(listOf(0, 1, 1)))
        assertNull(saver.restore(listOf(0, 1, -1)))
        assertNull(saver.restore(listOf("index", 1, 2)))
        assertNull(saver.restore(listOf(0, "bad", 2)))
        assertNull(saver.restore(4))
    }

    @Test
    public fun tierChangesKeepUserChoiceDuringBothResizeAndRecreation() {
        var tiers by mutableStateOf(ParchmentPinchColumnTiers(1, 3, 5))
        var registry = SaveableStateRegistry(null) { true }
        lateinit var zoom: ParchmentPinchZoomState

        fun mount(block: (ComposeNativeHost) -> Unit) {
            withComposeNativeHost(300, 400, content = {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    zoom = rememberParchmentPinchZoomState(tiers, initialColumns = 1)
                }
            }, block = block)
        }
        mount { host ->
            assertTrue(zoom.setColumnCount(5))
            tiers = ParchmentPinchColumnTiers(2, 4, 6)
            host.stepFrames(2)
            assertEquals(4, zoom.columnCount)
            tiers = ParchmentPinchColumnTiers(1, 3, 5)
            host.stepFrames(2)
            assertEquals(5, zoom.columnCount)
            tiers = ParchmentPinchColumnTiers(2, 4, 6)
            host.stepFrames(2)
            assertTrue(zoom.zoomOut())
            registry = SaveableStateRegistry(registry.performSave()) { true }
        }
        tiers = ParchmentPinchColumnTiers(1, 3, 5)
        mount {
            assertEquals(listOf(1, 3, 5), zoom.columnTiers)
            assertEquals(5, zoom.columnCount)
            assertEquals(1f, zoom.visualScale, 0f)
        }
    }

    @Test
    public fun reducedMotionSuppressesLivePinchScaleWithoutBlockingTierChanges() {
        val state = ParchmentState()
        val zoom = ParchmentPinchZoomState(ParchmentPinchColumnTiers(1, 2, 3))
        withComposeNativeHost(300, 400, motionScaleFactor = 0f, content = {
            Box(Modifier.fillMaxSize().parchmentPinchToZoom(state, zoom))
        }) { host ->
            val view = host.view
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            val first = Offset(100f, 200f)
            sendRobolectricMotion(view, now, now, MotionEvent.ACTION_DOWN, first)
            sendTwoPointerMotion(view, TwoFingerTouchEvent(now, now + 10L, down, first, Offset(200f, 200f)))
            sendTwoPointerMotion(
                view,
                TwoFingerTouchEvent(now, now + 20L, MotionEvent.ACTION_MOVE, Offset(80f, 200f), Offset(220f, 200f)),
            )
            assertTrue(zoom.isPinching)
            assertEquals(2, zoom.columnCount)
            assertEquals(1f, zoom.visualScale, 0f)
            sendRobolectricMotion(view, now, now + 30L, MotionEvent.ACTION_CANCEL, first)
            assertFalse(zoom.isPinching)
            assertEquals(1f, zoom.zoomProgress, 0f)
        }
    }

    @Test
    public fun recycledSlotDoesNotReportVisibilityOfAnotherKeyAtSameIndex() {
        val state = ParchmentState()
        val bounds = IntSize(300, 100)
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 9L, IntOffset.Zero, bounds)),
                viewportStartOffset = 0L,
                viewportEndOffset = 100L,
                totalItemsCount = 1,
                viewportSize = bounds,
                orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
            )
        state.applyMeasureResult(info, 0, 0, null)
        var fraction = Float.NaN
        val decoration = ParchmentSlotDecoration { fraction = it.visibleFraction }
        withComposeNativeHost(300, 100, content = {
            Box(Modifier.fillMaxSize().parchmentSlotDecoration(state, 0, 8L, decoration))
        }) { host ->
            host.drawFrame()
            assertEquals(0f, fraction, 0f)
        }
    }
}

private fun ComposeNativeHost.nodes(): List<SemanticsNode> {
    val owner = (view.getChildAt(0) as RootForTest).semanticsOwner
    val nodes = ArrayList<SemanticsNode>()

    fun visit(node: SemanticsNode) {
        nodes += node
        node.children.forEach(::visit)
    }
    visit(owner.rootSemanticsNode)
    return nodes
}
