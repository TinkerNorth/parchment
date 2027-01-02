// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentListScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class BeyondBoundsDirectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun rightFindsTheNextCardInLtr() = crossGap(LayoutDirection.Ltr, false, Key.DirectionRight, Key.DirectionLeft)

    @Test
    fun leftFindsTheNextCardInRtl() = crossGap(LayoutDirection.Rtl, false, Key.DirectionLeft, Key.DirectionRight)

    @Test
    fun leftAdvancesInReversedLtr() = crossGap(LayoutDirection.Ltr, true, Key.DirectionLeft, Key.DirectionRight)

    @Test
    fun rightAdvancesInReversedRtl() = crossGap(LayoutDirection.Rtl, true, Key.DirectionRight, Key.DirectionLeft)

    @Test
    fun downFindsTheNextRowInRtl() = crossGap(LayoutDirection.Rtl, false, Key.DirectionDown, Key.DirectionUp)

    @Test
    fun upFindsTheNextRowInReversedRtl() = crossGap(LayoutDirection.Rtl, true, Key.DirectionUp, Key.DirectionDown)

    private fun crossGap(
        layout: LayoutDirection,
        reverse: Boolean,
        forward: Key,
        backward: Key,
    ) {
        val state = ParchmentState()
        val rows: ParchmentListScope.() -> Unit = {
            // Only the endpoints can take focus. Neither is visible when the other is focused.
            items(5) { index ->
                val modifier = Modifier.size(48.dp).testTag("item$index")
                Box(if (index == 0 || index == 4) modifier.focusable() else modifier)
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layout) {
                val modifier = Modifier.size(96.dp).testTag("surface")
                if (forward == Key.DirectionUp || forward == Key.DirectionDown) {
                    LazyParchmentList(modifier, state, reverseLayout = reverse, content = rows)
                } else {
                    LazyParchmentShelf(modifier, state, reverseLayout = reverse, content = rows)
                }
            }
        }

        val first = compose.onNodeWithTag("item0")
        val last = compose.onNodeWithTag("item4")
        val surface = compose.onNodeWithTag("surface")
        first.performSemanticsAction(SemanticsActions.RequestFocus)
        first.assertIsFocused().assertIsDisplayed()
        last.assertIsNotDisplayed()
        surface.performKeyInput { pressKey(forward) }
        last.assertIsFocused().assertIsDisplayed()
        first.assertIsNotDisplayed()
        compose.runOnIdle { assertEquals(listOf(3, 4), state.layoutInfo.visibleItemsInfo.map { it.index }) }

        surface.performKeyInput { pressKey(backward) }
        first.assertIsFocused().assertIsDisplayed()
        last.assertIsNotDisplayed()
        compose.runOnIdle { assertEquals(listOf(0, 1), state.layoutInfo.visibleItemsInfo.map { it.index }) }
    }
}
