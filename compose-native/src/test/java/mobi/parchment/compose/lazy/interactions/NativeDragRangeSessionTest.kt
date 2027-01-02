// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentDragRangeSelectConfig
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class NativeDragRangeSessionTest {
    private val initial = listOf(4L, 1L, 9L, 2L)
    private val selection = ParchmentSelectionState(initial.toLongArray(), initialRestoreRequired = true)
    private val changes = mutableListOf<Int>()
    private val state = ParchmentState()
    private val keys = MutableList(20) { it.toLong() }
    private val focus = FocusRequester()
    private val range = selection.rangeSelectState
    private var enabled by mutableStateOf(true)

    @Test
    fun recreationWhilePreviewingRestoresOnlyTheCommittedSelection() {
        withMountedGestureHost(320, 400, content = { RangeList() }) { host ->
            startRange(host)
            val saved = with(ParchmentSelectionState.Saver) { AlwaysAllowSaverScope.save(selection) }
            val restored = checkNotNull(ParchmentSelectionState.Saver.restore(checkNotNull(saved)))
            assertEquals(initial, restored.selectedKeys)
            assertFalse(restored.rangeSelectState.isActive)
            assertTrue(restored.isRestoreRequired)
        }
    }

    @Test
    fun pointerUpAfterLosingTheAnchorCancelsEvenWithoutAnotherMove() {
        withMountedGestureHost(320, 400, content = { RangeList() }) { host ->
            val down = startRange(host)
            assertTrue(keys.remove(1L))
            sendGestureMotion(host.view, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, Offset(80f, 250f))
            assertRestored(host)
            assertFalse(range.isActive)
        }
    }

    @Test
    fun keyboardCursorAndAnchorFollowKeysAcrossLiveReordering() {
        withComposeNativeHost(320, 400, content = { RangeList() }) { host ->
            assertTrue(focus.requestFocus())
            host.stepFrames(2)
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON))
            keys.add(0, -1L)
            keys.add(2, -2L)
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON))
            assertEquals(initial + listOf(0L, -2L), selection.selectedKeys)
            assertTrue(keys.remove(2L))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON))
            assertFalse(range.isActive)
            assertEquals(initial, selection.selectedKeys)
        }
    }

    @Test
    fun detachingPreviousSurfaceCannotCancelTheNewOwnersRange() {
        val second = ParchmentState()
        val secondFocus = FocusRequester()
        var showFirst by mutableStateOf(true)
        withComposeNativeHost(320, 400, content = {
            Column {
                if (showFirst) Box(Modifier.weight(1f)) { RangeList() }
                Box(Modifier.weight(1f)) { RangeList(second, secondFocus) }
            }
        }) { host ->
            for (requester in listOf(focus, secondFocus)) {
                assertTrue(requester.requestFocus())
                host.stepFrames(2)
                assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON))
                assertTrue(range.isActive)
            }
            assertEquals(listOf(5, 4, 5), changes)
            showFirst = false
            host.stepFrames(4)
            assertTrue(range.isActive)
            assertEquals(initial + 0L, selection.selectedKeys)
            range.cancel()
            assertFalse(range.isActive)
            assertEquals(initial, selection.selectedKeys)
        }
    }

    @Test
    fun publicCancelStopsAutoScrollAndCanBeRepeatedAfterDetach() {
        withMountedGestureHost(320, 400, content = { RangeList() }) { host ->
            val down = startRange(host)
            sendGestureMotion(host.view, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, Offset(80f, 399f))
            awaitHostCondition(host, "Edge scroll must start") { state.scrollOffsetPixels > 0L }
            val previous = state.scrollOffsetPixels
            assertTrue(range.isActive)
            range.cancel()
            assertFalse(range.isActive)
            assertRestored(host)
            assertEquals(previous, state.scrollOffsetPixels)
        }
        val count = changes.size
        range.cancel()
        assertFalse(range.isActive)
        assertEquals(count, changes.size)
    }

    @Test
    fun cancelledPointerRestoresOriginalInsertionOrderAndReportsRollback() {
        withMountedGestureHost(320, 400, content = { RangeList() }) { host ->
            val down = startRange(host)
            sendGestureMotion(host.view, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, Offset(80f, 250f))
            assertRestored(host)
            assertEquals(listOf(3, 2, 4), changes)
        }
    }

    @Test
    fun disablingThenReenablingCancelsAndAllowsAnIndependentCommit() {
        withMountedGestureHost(320, 400, content = { RangeList() }) { host ->
            val first = startRange(host)
            enabled = false
            assertRestored(host)
            sendGestureMotion(host.view, first, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, Offset(80f, 250f))
            enabled = true
            host.stepFrames(2)
            val second = startRange(host)
            sendGestureMotion(host.view, second, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, Offset(80f, 250f))
            host.stepFrames(2)
            assertEquals(listOf(4L, 9L), selection.selectedKeys)
        }
    }

    @Test
    fun detachDuringPointerRangeRollsBack() {
        withMountedGestureHost(320, 400, content = { RangeList() }) { host -> startRange(host) }
        assertEquals(initial, selection.selectedKeys)
    }

    @Test
    fun backAndEscapeRollBackWhileEnterCommitsTheKeyboardRange() {
        withComposeNativeHost(320, 400, content = { RangeList() }) { host ->
            for (key in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_ENTER)) {
                assertTrue(focus.requestFocus())
                host.stepFrames(2)
                assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON))
                assertEquals(initial + 0L, selection.selectedKeys)
                assertTrue(host.dispatchKey(key))
                assertTrue(host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
                assertEquals(if (key == KeyEvent.KEYCODE_ENTER) initial + 0L else initial, selection.selectedKeys)
            }
        }
        assertEquals(initial + 0L, selection.selectedKeys)
    }

    @Composable
    private fun RangeList(
        layout: ParchmentState = state,
        requester: FocusRequester = focus,
    ) {
        val base = LocalViewConfiguration.current
        val row = with(LocalDensity.current) { 100.toDp() }
        CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(base, 40L)) {
            LazyParchmentList(
                state = layout,
                modifier =
                    Modifier.fillMaxSize().parchmentDragRangeSelect(
                        state = layout,
                        selectionState = selection,
                        orderedKeys = { keys },
                        config = ParchmentDragRangeSelectConfig(enabled = enabled),
                        onSelectionChanged = { changes.add(it) },
                    ),
            ) {
                items(keys.size, key = { keys[it] }) { index ->
                    val focusModifier = if (index == 0) Modifier.focusRequester(requester) else Modifier
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(row)
                            .then(focusModifier)
                            .focusable(),
                    )
                }
            }
        }
    }

    private fun startRange(host: MountedGestureHost): Long {
        val down = SystemClock.uptimeMillis()
        sendGestureMotion(host.view, down, down, MotionEvent.ACTION_DOWN, Offset(80f, 150f))
        awaitHostCondition(host, "Deselect the anchor") { !selection.isSelected(1L) }
        sendGestureMotion(host.view, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, Offset(80f, 250f))
        assertEquals(listOf(4L, 9L), selection.selectedKeys)
        return down
    }

    private fun assertRestored(host: MountedGestureHost) {
        host.stepFrames(4)
        assertEquals(initial, selection.selectedKeys)
        assertTrue(selection.isRestoreRequired)
    }
}
