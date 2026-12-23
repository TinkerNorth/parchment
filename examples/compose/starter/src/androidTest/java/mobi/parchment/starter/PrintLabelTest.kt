// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.starter

import android.content.res.Configuration
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import mobi.parchment.compose.library.R as Host

@RunWith(AndroidJUnit4::class)
class PrintLabelTest {
    @get:Rule val activity = ActivityScenarioRule(StarterActivity::class.java)

    @Test fun allCompactLabelsFitAtDoubleLinearTextSize() {
        activity.scenario.onActivity(::verifyLabels)
    }

    private fun verifyLabels(screen: StarterActivity) {
        val config = Configuration(screen.resources.configuration)
        config.screenHeightDp = 320
        config.screenWidthDp = 320
        config.fontScale = 1f
        val context = ContextThemeWrapper(screen.createConfigurationContext(config), R.style.StarterTheme)
        val parent = FrameLayout(context)
        val adapter = screen.findViewById<ListView<*>>(Host.id.compose_shelf).adapter
        val height = parent.resources.getDimensionPixelSize(R.dimen.shelf_height)
        val width = (296 * parent.resources.displayMetrics.density).toInt()
        assertEquals(40, adapter.count)
        for (position in 0 until adapter.count) {
            val card = adapter.getView(position, null, parent) as TextView
            card.setTextSize(TypedValue.COMPLEX_UNIT_PX, card.textSize * 2)
            assertEquals(screen.getString(R.string.print_label, position + 1), card.text.toString())
            parent.addView(card)
            parent.measure(exactly(width), exactly(height))
            parent.layout(0, 0, width, height)
            val layout = card.layout
            val available = minOf(height, card.height) - card.compoundPaddingTop - card.compoundPaddingBottom
            assertTrue("${card.text} needs ${layout.height} px and has $available px", layout.height <= available)
            assertEquals(card.text.length, layout.getLineEnd(layout.lineCount - 1))
            assertEquals(0, layout.getEllipsisCount(layout.lineCount - 1))
            parent.removeView(card)
        }
    }

    private fun exactly(pixels: Int) = MeasureSpec.makeMeasureSpec(pixels, MeasureSpec.EXACTLY)
}
