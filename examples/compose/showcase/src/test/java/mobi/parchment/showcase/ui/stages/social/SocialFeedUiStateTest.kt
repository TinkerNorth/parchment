// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.SaverScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.data.SocialShelfList
import mobi.parchment.showcase.data.buildSocialShelves
import mobi.parchment.showcase.data.incrementTopReactions
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.widget.adapterview.ShelfStateStore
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
internal class SocialFeedUiStateTest {
    private val saverScope = SaverScope { true }

    private fun createHosts(): SocialFeedHostStates =
        SocialFeedHostStates(
            nativeListState = ParchmentState(),
            viewListState = LazyListState(),
            foundationListState = LazyListState(),
            shelfStore = ShelfStateStore(),
        )

    @Test
    fun prependSaveRestoreAndResetMaintainNormalizedShelvesAndReactions() {
        val initial = buildSocialShelves()
        val hosts = createHosts()
        val state = SocialFeedUiState(initial)

        state.prependBatch(ShowcaseEngine.PARCHMENT_NATIVE, hosts)
        assertEquals(1, state.prependBatch)
        assertEquals(50, state.pendingNewCount)
        assertEquals(initial.size + 50, state.shelves.size)
        assertTrue(state.shelves.items.all { it.rowHeightDp >= 72 })

        state.shelves = incrementTopReactions(state.shelves)
        state.editedDraft = true
        state.resetEpoch = 2

        val restored = SocialFeedUiState(initial)
        restored.restoreFromBundle(state.saveToBundle(saverScope))
        assertEquals(state.shelves, restored.shelves)
        assertEquals(state.prependBatch, restored.prependBatch)
        assertEquals(state.pendingNewCount, restored.pendingNewCount)
        assertEquals(state.resetEpoch, restored.resetEpoch)
        assertTrue(restored.editedDraft)

        // Reset restores baseline shelves, clears flags, and bumps resetEpoch.
        restored.reset(hosts.shelfStore)
        assertEquals(initial, restored.shelves)
        assertFalse(restored.editedDraft)
        assertEquals(0, restored.prependBatch)
        assertEquals(0, restored.pendingNewCount)
        assertEquals(-1L, restored.expectedAnchorKey)
        assertNull(restored.anchorEngine)
        assertEquals(3, restored.resetEpoch)
    }

    @Test
    fun restoreFromBundleHandlesMissingArraysNegativeCountersAndUnknownIds() {
        val initial = buildSocialShelves()
        val state = SocialFeedUiState(initial)

        // Empty bundle keeps existing shelves and clamps negative values.
        state.restoreFromBundle(
            Bundle().apply {
                putInt("social_prepend_batch", -3)
                putInt("social_pending_new", -5)
                putInt("social_reset_epoch", -1)
            },
        )
        assertEquals(initial, state.shelves)
        assertEquals(0, state.prependBatch)
        assertEquals(0, state.pendingNewCount)
        assertEquals(0, state.resetEpoch)

        // Unknown and duplicate IDs are ignored; missing reactions keep catalog defaults.
        state.restoreFromBundle(
            Bundle().apply {
                putLongArray("social_shelf_ids", longArrayOf(initial[1].id, 999_999L, initial[1].id, initial[0].id))
            },
        )
        assertEquals(listOf(initial[1].id, initial[0].id), state.shelves.items.map { it.id })
        assertEquals(initial[1].reactions, state.shelves[0].reactions)
    }

    @Test
    fun formatStatusHandlesAllEnginesEmptyShelvesAndDraftFlags() {
        val hosts = createHosts()
        val state = SocialFeedUiState(buildSocialShelves())

        for (engine in ShowcaseEngine.entries) {
            val status = state.formatStatus(engine, hosts)
            assertTrue(status.startsWith("g1:${engine.code} shelves=${state.shelves.size}"))
            assertTrue(status.contains("note=draft"))
            assertTrue(status.contains("drift=0"))
        }

        state.editedDraft = true
        state.anchorEngine = ShowcaseEngine.FOUNDATION
        state.shelves = SocialShelfList(emptyList())
        val emptyStatus = state.formatStatus(ShowcaseEngine.FOUNDATION, hosts)
        assertEquals("g1:foundation shelves=0 top=0 react=0 note=edited new=0 drift=0", emptyStatus)
    }
}
