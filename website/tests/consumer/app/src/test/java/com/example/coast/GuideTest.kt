// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.graphics.Rect
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckedTextView
import android.widget.TextView
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class GuideTest {
    @Test
    fun removingAViewportListenerCancelsOnlyItsQueuedUpdate() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val screen = controller.get()
            val list = ListView<Adapter>(screen)
            val places = listOf("Cove", "Arch")
            list.adapter = ArrayAdapter(screen, android.R.layout.simple_list_item_1, places)
            screen.setContentView(list)
            val main = Shadows.shadowOf(Looper.getMainLooper())
            main.idle()

            val kotlinReader = ViewportReader(list)
            val javaReader = JavaViewportReader(list)
            kotlinReader.startObserving()
            javaReader.startObserving()
            javaReader.startObserving()
            kotlinReader.stopObserving()
            main.idle()

            val current = list.viewportState
            assertEquals(places.size, current.itemCount)
            assertEquals(listOf(current), javaReader.states)
            assertEquals(0, kotlinReader.states.size)

            javaReader.stopObserving()
            list.adapter = ArrayAdapter(screen, android.R.layout.simple_list_item_1, listOf("Pier"))
            main.idle()
            assertEquals(1, list.viewportState.itemCount)
            assertEquals(1, javaReader.states.size)

            kotlinReader.startObserving()
            kotlinReader.startObserving()
            main.idle()
            assertEquals(listOf(list.viewportState), kotlinReader.states)
            kotlinReader.stopObserving()
        } finally {
            controller.close()
        }
    }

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
    fun aVisibleRowReflectsAReportedEditAndKeepsItsIdentity() {
        val list = ListView<Adapter>(RuntimeEnvironment.getApplication())
        installTasks(list, listOf(Task(17L, "Cove", false), Task(29L, "Arch", false)))
        layoutList(list, 360, 400)
        val first = list.getChildAt(0) as CheckedTextView
        assertFalse(first.isChecked)
        assertTrue(list.performItemClick(first, 0, 17L))
        layoutList(list, 360, 400)
        assertEquals(17L, list.getItemIdAtPosition(0))
        assertTrue((list.getChildAt(0) as CheckedTextView).isChecked)
        assertFalse((list.getChildAt(1) as CheckedTextView).isChecked)
    }

    @Test
    fun snapshotTasksAppliesAsyncInsertContentChangeAndRemoval() {
        val list = ListView<Adapter>(RuntimeEnvironment.getApplication())
        val directExecutor = Executor { command -> command.run() }
        val adapter = installSnapshots(list, directExecutor)

        adapter.submitList(listOf(Task(1L, "Tide", false), Task(2L, "Wind", true)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        layoutList(list, 360, 400)

        assertEquals(2, list.count)
        assertEquals(1L, list.getItemIdAtPosition(0))
        assertEquals(2L, list.getItemIdAtPosition(1))
        val initialFirst = list.getChildAt(0) as CheckedTextView
        val initialSecond = list.getChildAt(1) as CheckedTextView
        assertEquals("Tide", initialFirst.text.toString())
        assertFalse(initialFirst.isChecked)
        assertEquals("Wind", initialSecond.text.toString())
        assertTrue(initialSecond.isChecked)

        // Structural insert at head (0L), content update on existing ID (1L), and removal of ID (2L).
        adapter.submitList(listOf(Task(0L, "Arch", false), Task(1L, "Tide", true)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        layoutList(list, 360, 400)

        assertEquals(2, list.count)
        assertEquals(0L, list.getItemIdAtPosition(0))
        assertEquals(1L, list.getItemIdAtPosition(1))
        val updatedFirst = list.getChildAt(0) as CheckedTextView
        val updatedSecond = list.getChildAt(1) as CheckedTextView
        assertEquals("Arch", updatedFirst.text.toString())
        assertFalse(updatedFirst.isChecked)
        assertEquals("Tide", updatedSecond.text.toString())
        assertTrue(updatedSecond.isChecked)
    }

    @Test
    fun xmlFragmentsInflateWithOnlyTheDocumentedNamespaces() {
        val context = RuntimeEnvironment.getApplication()
        val inflater = LayoutInflater.from(context)
        val sizing = inflater.inflate(R.layout.sizing, null) as ViewGroup
        assertEquals(1, sizing.childCount)
        val sizingChild = sizing.getChildAt(0)
        assertTrue(sizingChild is ListView<*>)
        sizingChild.id = R.id.parchment_view
        val sizingList: ListView<Adapter> = sizing.findViewById(R.id.parchment_view)
        sizingList.adapter = FixedBoxAdapter(listOf("One", "Two", "Three"), 120, 72)
        sizing.measure(
            MeasureSpec.makeMeasureSpec(360, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(400, MeasureSpec.AT_MOST),
        )
        sizing.layout(0, 0, 360, sizing.measuredHeight)
        assertEquals(
            "Horizontal wrap_content ListView must wrap its cross-axis row height",
            72,
            sizingList.measuredHeight,
        )

        val snap = inflater.inflate(R.layout.snap, null) as ViewGroup
        assertEquals(1, snap.childCount)
        assertTrue(snap.getChildAt(0) is ListView<*>)

        val paging = inflater.inflate(R.layout.paging, null) as ViewGroup
        assertEquals(2, paging.childCount)
        assertTrue(paging.getChildAt(0) is GridPatternView<*>)
        assertTrue(paging.getChildAt(1) is ListView<*>)

        val divider = inflater.inflate(R.layout.divider, null)
        assertTrue(divider is ListView<*>)
    }

    @Test
    fun guideFragmentsExecutePairScrollSmoothTilesFeedAndIsolated() {
        Robolectric.buildActivity(GuideFragments::class.java).use { controller ->
            val screen = controller.setup().get()
            verifyOneScenePresentation(screen)
            verifyMappedSceneTransitions(screen)
            verifySmoothScrollHeader(screen)
            verifyHeroAndTilePair(screen)
            verifyFeedRemoval(screen)
            verifySectionIsolation(screen)
        }
    }

    private fun verifyOneScenePresentation(screen: GuideFragments) {
        val oneScenePair = screen.pairPresentation()
        assertEquals(2, oneScenePair.childCount)
        assertNotSame(ParallaxOptions.DEFAULT, oneScenePair.options)
        val oneSceneArtwork: GridPatternView<Adapter> = oneScenePair.findViewById(R.id.artwork)
        val oneSceneChapters: ListView<Adapter> = oneScenePair.findViewById(R.id.chapters)
        oneSceneArtwork.addGridPatternGroupDefinition(listOf(GridPatternItemDefinition(0, 0, 1, 2)))
        oneSceneArtwork.adapter = FixedBoxAdapter(listOf("West", "East"), 360, 180)
        oneSceneChapters.adapter = FixedBoxAdapter(listOf("Chapter 1", "Chapter 2"), 360, 360)
        layoutList(oneScenePair, 360, 400)
        assertEquals(
            "Presentation.ONE_SCENE must attach strictly one background scene",
            1,
            oneSceneArtwork.childCount,
        )
        assertEquals("West", (oneSceneArtwork.getChildAt(0) as TextView).text.toString())
    }

    private fun verifyMappedSceneTransitions(screen: GuideFragments) {
        val mappedPair = screen.pairSceneMap()
        assertEquals(2, mappedPair.childCount)
        assertNotSame(ParallaxOptions.DEFAULT, mappedPair.options)
        val mappedArtwork: GridPatternView<Adapter> = mappedPair.findViewById(R.id.artwork)
        val mappedChapters: ListView<Adapter> = mappedPair.findViewById(R.id.chapters)
        mappedArtwork.addGridPatternGroupDefinition(listOf(GridPatternItemDefinition(0, 0, 2, 1)))
        mappedArtwork.adapter =
            StableLabeledAdapter(listOf(14L to "Scene 14", 27L to "Scene 27"), 360, 720)
        mappedChapters.adapter =
            StableLabeledAdapter(
                listOf(101L to "Ch 1", 201L to "Ch 2", 301L to "Ch 3"),
                360,
                600,
            )
        val contentRoot = screen.findViewById<ViewGroup>(android.R.id.content)
        layoutList(contentRoot, 360, 800)
        val centerY = mappedPair.height / 2
        val scene14At101 = findLabel(mappedArtwork, "Scene 14")
        assertNotNull("Chapter 101L must project Scene 14", scene14At101)
        val scene14TopAt101 = scene14At101!!.top
        assertTrue(
            "Chapter 101L must place Scene 14 across center line $centerY",
            centerY in scene14TopAt101..scene14At101.bottom,
        )

        // 101L and 201L share Scene 14 as one chapter, so Scene 14 moves upward while staying active at centerY.
        mappedChapters.smoothScrollToPosition(1)
        pumpMainLooper(160)
        val scene14At201 = findLabel(mappedArtwork, "Scene 14")
        assertNotNull("Chapter 201L must remain mapped to Scene 14", scene14At201)
        assertTrue(
            "Chapter 201L must advance Scene 14 upward across the shared chapter " +
                "(top=${scene14At201!!.top} vs $scene14TopAt101)",
            scene14At201.top < scene14TopAt101,
        )
        assertTrue(
            "Chapter 201L must keep Scene 14 covering center line $centerY",
            centerY in scene14At201.top..scene14At201.bottom,
        )

        mappedChapters.smoothScrollToPosition(2)
        pumpMainLooper(160)
        val scene27At301 = findLabel(mappedArtwork, "Scene 27")
        assertNotNull("Chapter 301L must switch background projection to Scene 27", scene27At301)
        assertTrue(
            "Chapter 301L must place Scene 27 across center line $centerY",
            centerY in scene27At301!!.top..scene27At301.bottom,
        )
        val scene14At301 = findLabel(mappedArtwork, "Scene 14")
        assertTrue(
            "Scene 14 must move above center line $centerY once Chapter 301L maps to Scene 27",
            scene14At301 == null || scene14At301.bottom < centerY,
        )
    }

    private fun verifySmoothScrollHeader(screen: GuideFragments) {
        val labels = List(50) { index -> "Stop $index" }
        val scrollAdapter = FixedBoxAdapter(labels, 120, 120)
        val header = View(screen)
        val listView = screen.scroll(scrollAdapter, header)
        layoutList(listView, 360, 120)
        screen.smooth(listView)
        pumpMainLooper(240)
        assertTrue(
            "smooth() must bring item 42 into view " +
                "(visible=${listView.firstVisiblePosition}..${listView.lastVisiblePosition})",
            42 in listView.firstVisiblePosition..listView.lastVisiblePosition,
        )
        assertTrue("ParallaxHeader must translate header on scroll", header.translationX != 0f)
        assertTrue("ParallaxHeader must mark header selected when idle", header.isSelected)
    }

    private fun verifyHeroAndTilePair(screen: GuideFragments) {
        val tileAdapter =
            ArrayAdapter(
                screen,
                android.R.layout.simple_list_item_1,
                listOf("Arch", "Bay", "Cove", "Dock", "Elm", "Fort"),
            )
        val patternView = screen.tiles(tileAdapter)
        layoutList(patternView, 360, 800)
        assertTrue(patternView.childCount >= 3)
        val hero = patternView.getChildAt(0)
        val lowerLeft = patternView.getChildAt(1)
        val lowerRight = patternView.getChildAt(2)
        assertTrue(hero.width > lowerLeft.width)
        assertEquals(hero.width, lowerLeft.width + lowerRight.width)
        assertEquals(lowerLeft.top, lowerRight.top)
        assertTrue(lowerLeft.top >= hero.bottom)
        assertEquals(lowerLeft.right, lowerRight.left)
    }

    private fun verifyFeedRemoval(screen: GuideFragments) {
        val sectionHeader =
            ArrayAdapter(screen, android.R.layout.simple_list_item_1, listOf("Title"))
        val sectionBody =
            ArrayAdapter(screen, android.R.layout.simple_list_item_1, listOf("Cove", "Arch"))
        val feedList = ListView<Adapter>(screen)
        screen.feed(feedList, sectionHeader, sectionBody)
        assertEquals(2, feedList.count)
        assertEquals("Cove", feedList.getItemAtPosition(0))
    }

    private fun verifySectionIsolation(screen: GuideFragments) {
        val firstSection = CollidingIdAdapter(listOf("Header"))
        val secondSection = CollidingIdAdapter(listOf("Cove", "Arch"))
        val isolated = screen.isolated(firstSection, secondSection, 2)
        assertEquals(3, isolated.count)
        assertNotEquals(
            "Isolated sections must keep colliding stable IDs distinct",
            isolated.getItemId(0),
            isolated.getItemId(1),
        )
        assertNotEquals(
            "Isolated sections must keep colliding view types distinct",
            isolated.getItemViewType(0),
            isolated.getItemViewType(1),
        )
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

    private fun pumpMainLooper(frames: Int) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(frames) {
            looper.idleFor(Duration.ofMillis(16L))
        }
    }

    private fun layoutList(
        list: ViewGroup,
        width: Int,
        height: Int,
    ) {
        list.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        list.layout(0, 0, width, height)
    }

    private fun labels(
        activity: Class<out Activity>,
        id: Int,
        height: Int,
    ): Map<String, Rect> {
        Robolectric.buildActivity(activity).use { controller ->
            val root = controller.setup().get().findViewById<ViewGroup>(id)
            root.measure(
                MeasureSpec.makeMeasureSpec(360, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 360, height)
            return (0 until root.childCount).associate { index ->
                val item = root.getChildAt(index) as TextView
                item.text.toString() to Rect(item.left, item.top, item.right, item.bottom)
            }
        }
    }

    private class ViewportReader(
        private val gallery: ListView<*>,
    ) {
        val states = mutableListOf<ViewportState>()
        private val rangeListener = OnViewportChangedListener(::showRange)

        fun startObserving() = gallery.addOnViewportChangedListener(rangeListener)

        fun stopObserving() = gallery.removeOnViewportChangedListener(rangeListener)

        private fun showRange(
            host: View,
            state: ViewportState,
        ) {
            assertSame(gallery, host)
            states.add(state)
        }
    }

    private class FixedBoxAdapter(
        private val items: List<String>,
        private val itemWidth: Int,
        private val itemHeight: Int,
    ) : BaseAdapter() {
        override fun getCount(): Int = items.size

        override fun getItem(position: Int): String = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = items[position]
            view.layoutParams = ViewGroup.LayoutParams(itemWidth, itemHeight)
            return view
        }
    }

    private class StableLabeledAdapter(
        private val items: List<Pair<Long, String>>,
        private val itemWidth: Int,
        private val itemHeight: Int,
    ) : BaseAdapter(),
        FixedItemExtentProvider {
        override fun getCount(): Int = items.size

        override fun getItem(position: Int): String = items[position].second

        override fun hasStableIds(): Boolean = true

        override fun getItemId(position: Int): Long = items[position].first

        override fun getFixedItemExtent(
            host: ViewGroup,
            vertical: Boolean,
        ): Int = if (vertical) itemHeight else itemWidth

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = items[position].second
            view.layoutParams = ViewGroup.LayoutParams(itemWidth, itemHeight)
            return view
        }
    }

    private class CollidingIdAdapter(
        private val items: List<String>,
    ) : BaseAdapter() {
        override fun getCount(): Int = items.size

        override fun getItem(position: Int): String = items[position]

        override fun hasStableIds(): Boolean = true

        override fun getItemId(position: Int): Long = (position + 1).toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = items[position]
            return view
        }
    }
}
