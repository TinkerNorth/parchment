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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class SocialShelfStatesTest {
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
