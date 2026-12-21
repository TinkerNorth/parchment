// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryActivityTest {
    @get:Rule
    val activity = ActivityScenarioRule(GalleryActivity::class.java)

    private lateinit var picker: Spinner
    private lateinit var content: ViewGroup

    @Test
    fun selectingEveryLayoutDisplaysTheExpectedScrollableCollection() {
        activity.scenario.onActivity { screen ->
            picker = screen.findViewById(R.id.gallery_picker)
            content = screen.findViewById(R.id.gallery_content)
        }
        runBlocking(Dispatchers.Main) {
            assertEquals(8, picker.count)
            checkLayout(0, GridPatternView::class.java)
            checkLayout(1, ListView::class.java)
            checkLayout(2, ListView::class.java, horizontal = true)
            checkLayout(3, GridView::class.java)
            checkLayout(4, MasonryGridView::class.java)
            checkLayout(5, JustifiedGridView::class.java)
            checkLayout(6, MaskedCarouselView::class.java, horizontal = true)
            checkLayout(7, ParallaxView::class.java)
            checkLayout(0, GridPatternView::class.java)
        }
    }

    private suspend fun checkLayout(
        position: Int,
        type: Class<*>,
        horizontal: Boolean = false,
    ) {
        picker.setSelection(position)
        val result =
            withTimeoutOrNull(8_000) {
                var collection: AbstractAdapterView<*, *>?
                do {
                    awaitFrame()
                    collection = visibleCollection(type)
                } while (collection == null || collection.canScrollHorizontally(1) != horizontal)
                collection
            }
        val list = checkNotNull(result) { "Expected ${picker.getItemAtPosition(position)} to show ${type.simpleName}" }
        val scrollable = if (horizontal) list.canScrollHorizontally(1) else list.canScrollVertically(1)
        assertTrue("Layout $position must scroll", scrollable)
        val first = list.getChildAt(0)
        assertTrue(first.isShown)
        assertEquals(first.height, first.measuredHeight)
        val caption = content.context.getString(R.string.gallery_card, 1)
        assertTrue(list.allViews.filterIsInstance<TextView>().any { it.text == caption })
    }

    private fun visibleCollection(type: Class<*>): AbstractAdapterView<*, *>? {
        val layers = if (type == ParallaxView::class.java) 2 else 1
        val lists =
            content.allViews
                .filterIsInstance<AbstractAdapterView<*, *>>()
                .filter {
                    it.isShown && it.isNotEmpty() && !it.isLayoutRequested
                }.toList()
        return if (lists.size == layers && content.allViews.any(type::isInstance)) lists.last() else null
    }
}
