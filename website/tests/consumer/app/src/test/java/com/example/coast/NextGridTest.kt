// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class NextGridTest {
    @Test
    fun nextGridGuideActivitiesProduceThreeColumnsAndRepeatingMosaic() {
        for (activity in listOf(NextGridActivity::class.java, NextGridJavaActivity::class.java)) {
            Robolectric.buildActivity(activity).use { controller ->
                val screen = controller.setup().get()
                val root = screen.findViewById<ViewGroup>(R.id.places)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 360, 800)
                assertEquals(8, root.childCount)
                assertEquals(findLabel(root, "Arch")!!.top, findLabel(root, "Cove")!!.top)
                assertEquals(findLabel(root, "Arch")!!.left, findLabel(root, "Dock")!!.left)
                assertTrue(findLabel(root, "Gulf")!!.top > findLabel(root, "Dock")!!.bottom)
            }
        }
        for (activity in listOf(NextPatternActivity::class.java, NextPatternJavaActivity::class.java)) {
            Robolectric.buildActivity(activity).use { controller ->
                val screen = controller.setup().get()
                val root = screen.findViewById<ViewGroup>(R.id.places)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 360, 800)
                assertEquals(8, root.childCount)
                val arch = findLabel(root, "Arch")!!
                val bay = findLabel(root, "Bay")!!
                val fort = findLabel(root, "Fort")!!
                assertEquals(bay.width * 2 + 8, arch.width)
                assertEquals(arch.width, fort.width)
            }
        }
    }
}
