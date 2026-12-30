// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.os.Parcel
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.SaverScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.data.buildSocialShelves
import mobi.parchment.showcase.data.incrementShelfReactions
import mobi.parchment.showcase.data.moveShelfToTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class SocialShelfStatesTest {
    @Test
    fun eachEngineRestoresItsOwnEvictionOrderAndReleasesEvictedRows() {
        val states = SocialShelfStates()
        val first = states.nativeRow(1L) { ParchmentState(1, 11) }
        states.nativeRow(2L) { ParchmentState(2, 12) }
        states.foundationRow(1L) { LazyListState(3, 13) }
        val second = states.foundationRow(2L) { LazyListState(4, 14) }
        for (id in 3L..64L) {
            states.nativeRow(id)
            states.foundationRow(id)
        }
        assertSame(first, states.nativeRow(1L) { error("Recreated a retained native row") })
        assertSame(second, states.foundationRow(2L) { error("Recreated a retained Foundation row") })

        val saved = states.save(SaverScope { true })
        states.restore(saved)
        states.nativeRow(65L)
        states.foundationRow(65L)
        val restoredFirst = states.nativeRow(1L)
        val restoredSecond = states.foundationRow(2L)
        assertNotSame(first, restoredFirst)
        assertNotSame(second, restoredSecond)
        assertEquals(11, restoredFirst.firstVisibleItemScrollOffset)
        assertEquals(14, restoredSecond.firstVisibleItemScrollOffset)
        assertEquals(0, states.nativeRow(2L).firstVisibleItemScrollOffset)
        assertEquals(0, states.foundationRow(1L).firstVisibleItemScrollOffset)
    }

    @Test
    fun forgettingAShelfDropsBothHostsWithoutReplacingOtherRows() {
        val states = SocialShelfStates()
        val native = states.nativeRow(1L)
        val foundation = states.foundationRow(1L)
        val retainedNative = states.nativeRow(2L)
        val retainedFoundation = states.foundationRow(2L)
        states.forget(1L)
        assertNotSame(native, states.nativeRow(1L))
        assertNotSame(foundation, states.foundationRow(1L))
        assertSame(retainedNative, states.nativeRow(2L))
        assertSame(retainedFoundation, states.foundationRow(2L))
    }

    @Test
    fun twoEnginesCanRestoreDifferentPositionsOnTheSameShelfAfterParceling() {
        val feed = SocialFeedUiState(buildSocialShelves())
        val states = feed.shelfStates
        states.nativeRow(101L) { ParchmentState(3, 12) }
        states.foundationRow(101L) { LazyListState(1, 9) }
        states.foundationRow(102L) { LazyListState(4, 19) }
        states.forget(102L)
        feed.shelves = moveShelfToTop(incrementShelfReactions(feed.shelves, 101L), 104L)
        feed.editedDraft = true
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(feed.saveToBundle(SaverScope { true }))
            parcel.setDataPosition(0)
            val restoredFeed = SocialFeedUiState(buildSocialShelves())
            restoredFeed.restoreFromBundle(requireNotNull(parcel.readBundle(javaClass.classLoader)))
            assertEquals(feed.shelves, restoredFeed.shelves)
            assertEquals(feed.editedDraft, restoredFeed.editedDraft)
            val restored = restoredFeed.shelfStates
            val native = restored.nativeRow(101L) { ParchmentState() }
            val foundation = restored.foundationRow(101L) { LazyListState() }
            assertEquals(3, native.firstVisibleItemIndex)
            assertEquals(12, native.firstVisibleItemScrollOffset)
            assertEquals(1, foundation.firstVisibleItemIndex)
            assertEquals(9, foundation.firstVisibleItemScrollOffset)
            assertEquals(0, restored.foundationRow(102L).firstVisibleItemIndex)
            restored.clear()
            assertEquals(0, restored.foundationRow(101L).firstVisibleItemIndex)
            assertEquals(0, restored.nativeRow(101L).firstVisibleItemIndex)
        } finally {
            parcel.recycle()
        }
    }
}
