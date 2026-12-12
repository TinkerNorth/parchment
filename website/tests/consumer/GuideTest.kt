// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.graphics.Rect
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.CheckedTextView
import android.widget.TextView
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class GuideTest {
    @Test
    fun aReusedTaskRowResetsItsCheckMark() {
        val list = ListView<Adapter>(RuntimeEnvironment.getApplication())
        val tasks = listOf(Task(7L, "Tide", false), Task(8L, "Wind", false))
        installTasks(list, tasks)
        val adapter = list.adapter as EditableTasks
        adapter.toggle(0)
        val row = adapter.getView(0, null, list) as CheckedTextView
        assertTrue(row.isChecked)
        assertSame(row, adapter.getView(1, row, list))
        assertEquals("Wind", row.text.toString())
        assertFalse(row.isChecked)
        assertTrue(adapter.getItem(0).done)
        assertFalse(tasks.first().done)
    }

    @Test
    fun labelsRunHorizontally() {
        for (activity in listOf(MainActivity::class.java, JavaMainActivity::class.java)) {
            val cells = labels(activity, R.id.coast, 120)
            val first = cells.getValue("Signal Point")
            val second = cells.getValue("Fog Arch")
            assertEquals(first.top, second.top)
            assertEquals(first.right + 10, second.left)
        }
    }

    @Test
    fun eightItemsFillTwoRowsAndPartOfAThird() {
        for (activity in listOf(GridActivity::class.java, JavaGridActivity::class.java)) {
            val cells = labels(activity, R.id.places, 800)
            assertEquals(8, cells.size)
            assertEquals(cells.getValue("Arch").top, cells.getValue("Cove").top)
            assertEquals(cells.getValue("Arch").left, cells.getValue("Dock").left)
            assertEquals(cells.getValue("Arch").bottom + 8, cells.getValue("Dock").top)
            assertEquals(cells.getValue("Dock").bottom + 8, cells.getValue("Gulf").top)
            assertEquals(cells.getValue("Gulf").top, cells.getValue("Hill").top)
        }
    }

    @Test
    fun threeTilesAndAPairRepeatWithTheSixthName() {
        for (activity in listOf(PatternActivity::class.java, JavaPatternActivity::class.java)) {
            val cells = labels(activity, R.id.places, 800)
            assertEquals(8, cells.size)
            val hero = cells.getValue("Arch")
            val side = cells.getValue("Bay")
            val pair = cells.getValue("Dock")
            val next = cells.getValue("Fort")
            assertEquals(side.width() * 2 + 8, hero.width())
            assertEquals(side.top, hero.top)
            assertEquals(cells.getValue("Cove").bottom, hero.bottom)
            assertEquals(hero.bottom + 8, pair.top)
            assertEquals(pair.width(), cells.getValue("Elm").width())
            assertTrue(pair.width() > side.width())
            assertEquals(pair.bottom + 8, next.top)
            assertEquals(hero.width(), next.width())
        }
    }

    private fun labels(activity: Class<out Activity>, id: Int, height: Int): Map<String, Rect> {
        Robolectric.buildActivity(activity).use { controller ->
            val root = controller.setup().get().findViewById<ViewGroup>(id)
            root.measure(
                MeasureSpec.makeMeasureSpec(360, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, 360, height)
            return (0 until root.childCount).associate { index ->
                val item = root.getChildAt(index) as TextView
                item.text.toString() to Rect(item.left, item.top, item.right, item.bottom)
            }
        }
    }
}
