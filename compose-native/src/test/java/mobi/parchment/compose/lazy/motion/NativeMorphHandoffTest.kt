// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.MorphTransitionState
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.captureMorphAnchor
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.preserveMorphAnchorOnModeSwitch
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeMorphHandoffTest {
    private val state = ParchmentState()
    private val target = FocusRequester()
    private var focused = false
    private var mode by mutableStateOf(ParchmentMorphMode.GRID)
    private var includeTarget by mutableStateOf(true)

    @Test
    public fun uncommittedSwitchDoesNotMutateScrollOrFocusAndReversalPreservesPendingKey() {
        val transition = MorphTransitionState(ParchmentMorphMode.GRID)
        val leading = ParchmentAnchor(1L, 0, -7)
        state.anchor = leading
        transition.containerHasFocus = true
        state.focusMemory.focusedKey = 19L
        val snapshot = captureMorphAnchor(state, transition)
        assertSame(leading, state.anchor)
        assertEquals(ParchmentMorphMode.GRID, transition.currentMode)
        assertNull(state.focusMemory.pendingMorphHandoff)
        transition.containerHasFocus = false
        state.focusMemory.focusedKey = null
        preserveMorphAnchorOnModeSwitch(state, transition, ParchmentMorphMode.LIST, false, snapshot)
        assertEquals(19L, state.focusMemory.pendingMorphHandoff)
        preserveMorphAnchorOnModeSwitch(state, transition, ParchmentMorphMode.GRID, true)
        assertEquals(19L, state.focusMemory.pendingMorphHandoff)
        assertFalse(transition.isTransitioning)
    }

    @Test
    public fun gridFocusBelowTheListViewportBecomesItsAnchorAndRegainsFocusAfterPlacement() {
        withComposeNativeHost(500, 400, content = { Content() }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(2)
            assertTrue(focused)
            assertEquals(0, state.firstVisibleItemIndex)
            mode = ParchmentMorphMode.LIST
            host.stepFrames(4)
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.key == 19L })
            assertTrue(focused)
            assertNull(state.focusMemory.pendingMorphHandoff)
        }
    }

    @Test
    public fun deletedTargetExpiresBeforeAnItemWithTheSameKeyReturns() {
        withComposeNativeHost(500, 400, content = { Content() }) { host ->
            assertTrue(target.requestFocus())
            host.stepFrames(2)
            includeTarget = false
            mode = ParchmentMorphMode.LIST
            host.stepFrames(4)
            assertNull(state.focusMemory.pendingMorphHandoff)
            includeTarget = true
            host.stepFrames(4)
            assertFalse(focused)
        }
    }

    @Composable
    private fun Content() {
        ParchmentMorphContainer(mode, state) { active ->
            if (active == ParchmentMorphMode.GRID) {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(5),
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(40, key = { it + 1L }) { Cell(it) }
                }
            } else {
                val id = if (includeTarget) 19L else 101L
                LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                    items(40, key = { if (it == 18) id else it + 1L }) { Cell(it) }
                }
            }
        }
    }

    @Composable
    private fun Cell(index: Int) {
        val height = with(LocalDensity.current) { 90.toDp() }
        val focus =
            if (index == 18 && includeTarget) {
                Modifier.focusRequester(target).onFocusChanged { focused = it.hasFocus }
            } else {
                Modifier
            }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .then(focus)
                .focusable(),
        )
    }
}
