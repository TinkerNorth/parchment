// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.IntSize
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.PinnedIdSet
import mobi.parchment.showcase.data.buildSpatialArtifacts
import mobi.parchment.showcase.ui.kit.ShowcaseAudioPort
import mobi.parchment.widget.adapterview.RowLifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class SpatialCardAdapterTest {
    @Test
    fun pinUsesTheLatestBindingAndDelegatesExactlyOneClickToHostAudio() {
        val cards = buildSpatialArtifacts()
        val parent = FrameLayout(RuntimeEnvironment.getApplication())
        val clicks = TestAudioPort()
        parent.setTag(R.id.showcase_audio, clicks)
        val selected = mutableListOf<Long>()
        val adapter = createSpatialAdapter(cards, null, IntSize(212, 264), PinnedIdSet()) { selected.add(it) }
        val row = adapter.getView(0, null, parent)
        parent.addView(row)
        val button = requireNotNull(row.findViewWithTag<View>("spatial_card_star_6001"))
        assertTrue(button.performClick())
        assertEquals(listOf(cards[0].id), selected)
        assertEquals(1, clicks.count)
        adapter.updatePinnedState(parent, PinnedIdSet(setOf(cards[0].id)))
        assertEquals("Pinned ${cards[0].title}", button.contentDescription)

        val lifecycle = row as RowLifecycle
        lifecycle.onRowUnbound()
        assertNull(row.contentDescription)
        assertNull(button.contentDescription)
        assertTrue(button.performClick())
        assertEquals(1, clicks.count)
        assertSame(row, adapter.getView(1, row, parent))
        assertTrue(row.performClick())
        assertEquals(listOf(cards[0].id, cards[1].id), selected)
        assertEquals(2, clicks.count)
        lifecycle.onRowReleased()
        assertNull(row.contentDescription)
        assertNull(button.tag)
    }

    private class TestAudioPort : ShowcaseAudioPort {
        var count = 0
        override val enabled = true

        override fun toggle() = Unit

        override fun playNavigation(
            view: View?,
            effect: Int,
        ) = Unit

        override fun playClick(view: View?) {
            if (enabled && view?.isSoundEffectsEnabled == true) count++
        }
    }
}
