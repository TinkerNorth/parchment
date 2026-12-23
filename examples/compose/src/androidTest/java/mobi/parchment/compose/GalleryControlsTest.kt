// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.res.Configuration
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.test.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class GalleryControlsTest {
    @get:Rule
    val activity = ActivityScenarioRule(GalleryActivity::class.java)

    @Test
    fun narrowWindowKeepsAllLabelsOnOneLineAboveThePrints() {
        checkWindow(width = 320, height = 640, minimumContent = 160)
    }

    @Test
    fun shortWindowKeepsTheControlsAndPrintsInView() {
        checkWindow(width = 640, height = 320, minimumContent = 96)
    }

    @Test
    fun squareWindowCanRevealEachControlWithoutScrollingThePrintsAway() {
        activity.scenario.onActivity { screen ->
            GalleryWindow(screen, 320, 320, 2f, View.LAYOUT_DIRECTION_LTR).verifyReachability()
        }
    }

    @Test
    fun narrowWindowDisplaysEveryLayoutNameAtDoubleTextSize() {
        activity.scenario.onActivity { screen ->
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                for (layout in GalleryLayout.entries) {
                    GalleryWindow(screen, 320, 640, 2f, direction).verifyPicker(layout)
                }
            }
        }
    }

    private fun checkWindow(
        width: Int,
        height: Int,
        minimumContent: Int,
    ) {
        activity.scenario.onActivity { screen ->
            for (scale in listOf(1f, 2f)) {
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    GalleryWindow(screen, width, height, scale, direction).verify(minimumContent)
                }
            }
        }
    }
}

private class GalleryWindow(
    private val screen: GalleryActivity,
    width: Int,
    height: Int,
    scale: Float,
    private val direction: Int,
) {
    private val description = "${width}x$height dp, font scale $scale, layout direction $direction"
    private val configuration =
        Configuration(screen.resources.configuration).apply {
            screenWidthDp = width
            screenHeightDp = height
            smallestScreenWidthDp = minOf(width, height)
            orientation =
                if (width < height) Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
            fontScale = scale
        }
    private val context = ContextThemeWrapper(screen.createConfigurationContext(configuration), R.style.GalleryTheme)
    private val root =
        LayoutInflater.from(context).inflate(R.layout.gallery_screen, FrameLayout(context), false) as ViewGroup
    private val content = root.findViewById<ComposeView>(R.id.gallery_content)
    private val windowWidth = pixels(width)
    private val windowHeight = pixels(height)
    private val usable = Rect(0, pixels(24), windowWidth, windowHeight - pixels(36))

    private fun measureWindow(checkLayout: () -> Unit) {
        root.layoutDirection = direction
        root.setPadding(0, usable.top, 0, windowHeight - usable.bottom)
        content.createComposition(ComposeViewContext(screen.findViewById(android.R.id.content)))
        try {
            root.measure(exact(windowWidth), exact(windowHeight))
            root.layout(0, 0, windowWidth, windowHeight)
            checkLayout()
        } finally {
            content.disposeComposition()
        }
    }

    fun verify(minimumContent: Int) {
        measureWindow {
            val buttons = listOf(R.id.gallery_views, R.id.gallery_compose, R.id.gallery_sample)
            val picker = root.findViewById<Spinner>(R.id.gallery_picker)
            val targets = buttons.map { checkButton(root.findViewById(it)) } + bounds(picker)
            assertTrue("$description content height ${content.height}px", content.height >= pixels(minimumContent))
            val prints = bounds(content)
            for ((index, target) in targets.withIndex()) {
                assertTrue("$description target $target", minOf(target.width(), target.height()) >= pixels(48))
                assertFalse("$description prints $prints overlap $target", Rect.intersects(prints, target))
                val others = targets.drop(index + 1)
                assertFalse("$description targets $targets overlap", others.any { Rect.intersects(target, it) })
            }
        }
    }

    fun verifyReachability() {
        measureWindow {
            assertTrue("$description content height ${content.height}px", content.height >= pixels(96))
            val prints = bounds(content)
            val controls =
                listOf(
                    R.id.gallery_views,
                    R.id.gallery_compose,
                    R.id.gallery_sample,
                    R.id.gallery_hint,
                    R.id.gallery_picker,
                )
            for (id in controls) {
                val control = root.findViewById<View>(id)
                control.requestRectangleOnScreen(Rect(0, 0, control.width, control.height), true)
                bounds(control)
                assertEquals(description, prints, bounds(content))
            }
        }
    }

    fun verifyPicker(layout: GalleryLayout) {
        val picker = root.findViewById<Spinner>(R.id.gallery_picker)
        picker.setSelection(layout.ordinal)
        measureWindow {
            assertEquals(description, layout.ordinal, picker.selectedItemPosition)
            val selection = picker.selectedView as TextView
            assertEquals(description, picker.selectedItem.toString(), selection.text.toString())
            checkLabel(selection)
            val control = bounds(picker)
            val label = bounds(selection)
            val gap =
                if (direction == View.LAYOUT_DIRECTION_RTL) {
                    val textLeft = label.left + selection.compoundPaddingLeft
                    textLeft - control.left
                } else {
                    val textRight = label.right - selection.compoundPaddingRight
                    control.right - textRight
                }
            assertTrue("$description space for the picker arrow ${gap}px", gap >= pixels(36))
        }
    }

    private fun checkButton(button: CompoundButton): Rect {
        checkLabel(button)
        return bounds(button)
    }

    private fun checkLabel(button: TextView) {
        val label = "$description ${button.text}"
        val text = checkNotNull(button.layout) { label }
        assertEquals(label, direction, button.layoutDirection)
        assertEquals(label, 1, text.lineCount)
        assertEquals(label, 0, text.getEllipsisCount(0))
        val available = button.width - button.compoundPaddingLeft - button.compoundPaddingRight
        assertTrue("$label exceeds ${available}px", text.getLineWidth(0) <= available + 1)
    }

    private fun bounds(view: View): Rect {
        assertEquals(description, View.VISIBLE, view.visibility)
        val rect = Rect(0, 0, view.width, view.height)
        val visible = Rect()
        assertTrue(description, view.getLocalVisibleRect(visible))
        assertEquals(description, rect, visible)
        root.offsetDescendantRectToMyCoords(view, rect)
        assertTrue("$description $rect outside $usable", usable.contains(rect))
        return rect
    }

    private fun pixels(dp: Int): Int = (dp * context.resources.displayMetrics.density).roundToInt()

    private fun exact(size: Int): Int = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
}
