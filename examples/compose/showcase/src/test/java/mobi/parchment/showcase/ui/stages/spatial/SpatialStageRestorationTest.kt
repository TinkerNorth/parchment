// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.input.key.Key
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.showcase.data.buildSpatialArtifacts
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.domain.stages.SpatialDeckCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class SpatialStageRestorationTest {
    @Test
    fun viewDismissalsAndNativeCommandsRestoreOneHistoryAlongsideThePins() {
        val cards = buildSpatialArtifacts()
        val ui = SpatialGalleryUiState(SpatialGalleryMode.CARD_DECK)
        val deck = ParchmentCardDeckState()
        val stage = SpatialStage(cards, ui, SpatialDeckDriver(deck, cards.size))
        ui.togglePin(cards[0].id)
        stage.dismissViewCard(cards[0].id, "RIGHT")
        stage.dismissViewCard(cards[0].id, "RIGHT")
        assertEquals(1, deck.topIndex)
        stage.dispatch(SpatialDeckCommand.DISMISS_LEFT)
        assertEquals(2, deck.topIndex)

        val savedDeck = with(ParchmentCardDeckState.Saver) { requireNotNull(SaverScope { true }.save(deck)) }
        val restoredDeck = requireNotNull(ParchmentCardDeckState.Saver.restore(savedDeck))
        val restoredUi = SpatialGalleryUiState().apply { restoreFromBundle(ui.saveToBundle()) }
        val restored = SpatialStage(cards, restoredUi, SpatialDeckDriver(restoredDeck, cards.size))

        assertEquals(SpatialGalleryMode.CARD_DECK, restoredUi.mode)
        assertEquals("dismiss:left", restoredUi.lastAction)
        assertTrue(cards[0].id in restoredUi.pinnedIds)
        assertTrue(restored.handleShortcut(Key.ButtonB, contentFocused = true, repeated = false))
        assertEquals(1, restoredDeck.topIndex)
        assertTrue(restored.handleShortcut(Key.ButtonL1, contentFocused = true, repeated = false))
        assertEquals(0, restoredDeck.topIndex)
        assertFalse(restored.handleShortcut(Key.ButtonB, contentFocused = true, repeated = false))
        assertEquals(0, restoredDeck.dismissedCount)
        restored.reset()
        assertTrue(cards[0].id in restoredUi.pinnedIds)
    }

    @Test
    fun onlyTheFocusedDeckCanDismissOrUndoAndRepeatsNeverFallThroughToModeChanges() {
        val cards = buildSpatialArtifacts()
        val ui = SpatialGalleryUiState(SpatialGalleryMode.CARD_DECK)
        val deck = ParchmentCardDeckState()
        val stage = SpatialStage(cards, ui, SpatialDeckDriver(deck, cards.size))
        for (key in listOf(Key.DirectionLeft, Key.DirectionRight)) {
            assertFalse(stage.handleShortcut(key, contentFocused = false, repeated = false))
            assertTrue(stage.handleShortcut(key, contentFocused = true, repeated = false))
            assertTrue(stage.handleShortcut(key, contentFocused = true, repeated = true))
            assertEquals(1, deck.topIndex)
            assertFalse(stage.handleShortcut(Key.ButtonB, contentFocused = false, repeated = false))
            assertEquals(1, deck.topIndex)
            assertTrue(stage.handleShortcut(Key.ButtonL1, contentFocused = true, repeated = false))
            assertTrue(stage.handleShortcut(Key.ButtonL1, contentFocused = true, repeated = true))
            assertEquals(0, deck.topIndex)
            assertEquals(SpatialGalleryMode.CARD_DECK, ui.mode)
        }
        assertTrue(stage.handleShortcut(Key.ButtonL1, contentFocused = true, repeated = false))
        assertEquals(SpatialGalleryMode.HELIX_DEPTH, ui.mode)
    }
}
