// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.graphics.get
import androidx.core.view.allViews
import androidx.core.view.children
import androidx.core.view.drawToBitmap
import androidx.core.view.isNotEmpty
import androidx.core.view.updateLayoutParams
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView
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
import kotlin.math.roundToInt
import mobi.parchment.compose.library.R as CompanionResources

@RunWith(AndroidJUnit4::class)
class GalleryComparisonTest {
    @get:Rule
    val activity = ActivityScenarioRule(GalleryActivity::class.java)

    private lateinit var screen: GalleryActivity
    private lateinit var picker: Spinner
    private lateinit var content: ComposeView

    @Test
    fun bothRenderersPlaceTheSameNumberedPrintsAndResetOnSelection() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            compare(GalleryLayout.PATTERN, GridPatternView::class.java)
            compare(GalleryLayout.JUSTIFIED, JustifiedGridView::class.java)
        }
    }

    @Test
    fun shortPatternMatchesAcrossOddAndEvenViewportHeights() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            for (edge in 415..417) {
                content.updateLayoutParams<LinearLayout.LayoutParams> {
                    width = 302
                    height = edge
                    weight = 0f
                }
                await("Expected a 302 by $edge gallery") {
                    content.takeIf { it.width == 302 && it.height == edge && !it.isLayoutRequested }
                }
                compare(GalleryLayout.PATTERN, GridPatternView::class.java)
            }
        }
    }

    @Test
    fun masonryReflowsBothAlbumsAtTheTwoColumnThreshold() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            val minimum = (160 * screen.resources.displayMetrics.density).roundToInt()
            compareMasonry(2 * minimum - 1, 1)
            compareMasonry(2 * minimum, 2)
            compareMasonry(3 * minimum + 1, 3)
        }
    }

    @Test
    fun carouselMatchesFullPrintsAndExposedPreviewWindows() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            compare(GalleryLayout.CAROUSEL, MaskedCarouselView::class.java)
        }
    }

    @Test
    fun carouselIndexActionRevealsTheLastPrintAndReturnsToTheFirst() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            val carousel = fivePrintCarousel()
            val first = carousel.prints()
            carousel.scrollToPosition(4)
            val last = awaitCollection(MaskedCarouselView::class.java, 5).prints(4L)
            val print = last.getValue(4L)
            assertEquals(print.bounds.width(), print.right - print.left)
            assertEquals(first, switchToCompose(5))
            val reveal = checkNotNull(carouselNode().config[SemanticsActions.ScrollToIndex].action)
            assertTrue(reveal(4))
            assertEquals(last, awaitPrints(5))
            assertTrue(reveal(0))
            assertEquals(first, awaitPrints(5))
        }
    }

    private suspend fun fivePrintCarousel(): AbstractAdapterView<*, *> {
        picker.setSelection(GalleryLayout.CAROUSEL.ordinal)
        awaitCollection(MaskedCarouselView::class.java, 48)
        screen.findViewById<CheckBox>(R.id.gallery_sample).performClick()
        return awaitCollection(MaskedCarouselView::class.java, 5)
    }

    private fun carouselNode(): SemanticsNode {
        fun find(node: SemanticsNode): SemanticsNode? =
            if (SemanticsActions.ScrollToIndex in node.config) node else node.children.firstNotNullOfOrNull(::find)

        val root = content.getChildAt(0) as RootForTest
        return checkNotNull(find(root.semanticsOwner.rootSemanticsNode))
    }

    @Test
    fun androidCanAdvanceTheCarouselToTheRight() {
        checkCarouselAction(View.LAYOUT_DIRECTION_LTR, AccessibilityAction.ACTION_SCROLL_RIGHT)
    }

    @Test
    fun androidCanAdvanceTheCarouselToTheLeftInRtl() {
        checkCarouselAction(View.LAYOUT_DIRECTION_RTL, AccessibilityAction.ACTION_SCROLL_LEFT)
    }

    private fun checkCarouselAction(
        direction: Int,
        advance: AccessibilityAction,
    ) {
        val service = InstrumentationRegistry.getInstrumentation().uiAutomation
        val info = service.serviceInfo
        val original = info.flags
        try {
            info.flags = original or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            service.serviceInfo = info
            activity.scenario.onActivity(::capture)
            runBlocking(Dispatchers.Main) {
                content.layoutDirection = direction
                resize((320 * screen.resources.displayMetrics.density).roundToInt())
                val first = fivePrintCarousel().prints()
                assertTrue(2L !in first)
                assertEquals(first, switchToCompose(5))
            }
            runBlocking {
                val start = awaitPrintOwner(1, hidden = 3, action = advance)
                assertTrue(AccessibilityAction.ACTION_SCROLL_FORWARD in start.actionList)
                assertTrue(start.performAction(advance.id))
                val back = AccessibilityAction.ACTION_SCROLL_BACKWARD
                val later = awaitPrintOwner(3, hidden = 1, action = back)
                assertTrue(later.performAction(back.id))
                awaitPrintOwner(1, hidden = 3, action = advance)
            }
        } finally {
            info.flags = original
            service.serviceInfo = info
        }
        assertEquals(original, service.serviceInfo.flags)
    }

    private suspend fun awaitPrintOwner(
        number: Int,
        hidden: Int,
        action: AccessibilityAction,
    ): AccessibilityNodeInfo {
        withContext(Dispatchers.Main) {
            val range = carouselNode().config[SemanticsProperties.HorizontalScrollAxisRange]
            val offset = if (number == 1) 0f else content.width.toFloat()
            await("Expected carousel offset $offset") { range.value().takeIf { it == offset } }
        }
        val caption = screen.getString(R.string.gallery_card, number)
        val other = screen.getString(R.string.gallery_card, hidden)
        val service = InstrumentationRegistry.getInstrumentation().uiAutomation
        return await("Expected an Android scroll action for $caption") {
            val root = service.rootInActiveWindow ?: return@await null
            if (root.findPrint(other) != null) return@await null
            val label = root.findPrint(caption)
            generateSequence(label) { it.parent }.firstOrNull {
                val album = it.collectionInfo?.rowCount == 1 && it.collectionInfo?.columnCount == 5
                val atStart = AccessibilityAction.ACTION_SCROLL_BACKWARD !in it.actionList
                val canMove = it.isScrollable && action in it.actionList
                album && canMove && atStart == (number == 1)
            }
        }
    }

    private fun AccessibilityNodeInfo.findPrint(caption: String): AccessibilityNodeInfo? =
        when {
            !refresh() -> null
            isVisibleToUser && text?.toString() == caption -> this
            else -> (0 until childCount).firstNotNullOfOrNull { getChild(it)?.findPrint(caption) }
        }

    @Test
    fun parallaxShowsTheSameForegroundAndDecorativeStrips() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            picker.setSelection(GalleryLayout.PARALLAX.ordinal)
            compareLayers(48)
            screen.findViewById<CheckBox>(R.id.gallery_sample).performClick()
            compareLayers(5)
        }
    }

    private suspend fun compareLayers(count: Int) {
        val list = reader(count)
        assertTrue(screen.findViewById<View>(R.id.gallery_comparison).isShown)
        val expected = list.prints()
        val strips = decoration()
        if (count == 48) assertEquals(17, list.scrollByPixels(17))
        assertEquals(expected, switchToCompose(count))
        assertEquals(strips, decoration())
        screen.findViewById<View>(R.id.gallery_views).performClick()
        assertEquals(expected, reader(count).prints())
    }

    private suspend fun reader(count: Int): ListView<*> =
        await("Expected a parallax gallery of $count prints") {
            val reader = content.findViewById<ListView<*>>(CompanionResources.id.parchment_compose_foreground)
            reader?.takeIf { it.isShown && it.isNotEmpty() && !it.isLayoutRequested && it.adapter?.count == count }
        }

    private fun decoration(): List<Int> {
        val image = content.drawToBitmap()
        val x = (20 * screen.resources.displayMetrics.density).roundToInt()
        val edges = mutableListOf<Int>()
        var painted = false
        for (y in 0 until image.height) {
            val covered = Color.alpha(image[x, y]) > 40
            if (covered != painted) edges += y
            painted = covered
        }
        assertTrue(edges.size >= 2)
        return edges
    }

    @Test
    fun standardComposeListsAndFixedGridKeepTheSameVisibleCards() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            compare(GalleryLayout.LIST, ListView::class.java)
            compare(GalleryLayout.SHELF, ListView::class.java)
            val full = content.width
            for (offset in 0..2) {
                resize(full - offset)
                compare(GalleryLayout.FIXED, GridView::class.java)
            }
        }
    }

    @Test
    fun shelvesKeepTheirPhysicalLeftOriginInRightToLeftLayouts() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            content.layoutDirection = View.LAYOUT_DIRECTION_RTL
            picker.setSelection(GalleryLayout.SHELF.ordinal)
            val shelf = awaitCollection(ListView::class.java, 48)
            assertEquals(View.LAYOUT_DIRECTION_RTL, shelf.layoutDirection)
            compare(GalleryLayout.SHELF, ListView::class.java)
        }
    }

    private suspend fun resize(width: Int) {
        content.updateLayoutParams { this.width = width }
        await("Expected a ${width}px gallery") { content.takeIf { it.width == width && !it.isLayoutRequested } }
    }

    private suspend fun compareMasonry(
        width: Int,
        columns: Int,
    ) {
        resize(width)
        picker.setSelection(GalleryLayout.MASONRY.ordinal)
        val collection = awaitCollection(MasonryGridView::class.java, 48) as MasonryGridView<*>
        assertEquals(columns, collection.laneCount)
        compare(GalleryLayout.MASONRY, MasonryGridView::class.java)
    }

    private fun capture(activity: GalleryActivity) {
        screen = activity
        picker = screen.findViewById(R.id.gallery_picker)
        content = screen.findViewById(R.id.gallery_content)
    }

    private suspend fun compare(
        layout: GalleryLayout,
        type: Class<*>,
    ) {
        picker.setSelection(layout.ordinal)
        val collection = awaitCollection(type, 48)
        assertTrue(screen.findViewById<View>(R.id.gallery_comparison).isShown)
        val initial = collection.prints()
        if (layout == GalleryLayout.CAROUSEL) {
            assertTrue(initial.values.any { it.right - it.left < it.bounds.width() })
        } else if (layout == GalleryLayout.SHELF) {
            assertEquals(0, initial.getValue(0L).bounds.left)
        } else {
            assertEquals(0, initial.getValue(0L).bounds.top)
        }
        assertEquals(17, collection.scrollByPixels(17))
        assertEquals(initial, switchToCompose(48))
        screen.findViewById<View>(R.id.gallery_views).performClick()
        assertEquals(initial, awaitCollection(type, 48).prints())
        val sample = screen.findViewById<CheckBox>(R.id.gallery_sample)
        sample.performClick()
        val short = awaitCollection(type, 5).prints()
        assertEquals(short, switchToCompose(5))
        sample.performClick()
        assertEquals(initial, awaitPrints(48))
        screen.findViewById<View>(R.id.gallery_views).performClick()
        assertEquals(initial, awaitCollection(type, 48).prints())
    }

    private fun AbstractAdapterView<*, *>.prints(requiredId: Long = 0L): Map<Long, Print> =
        buildMap {
            val viewport = Rect(0, 0, content.width, content.height)
            for (child in children) {
                val rect = bounds(child)
                if (!Rect.intersects(viewport, rect)) continue
                val id = adapter.getItemId(getPositionForView(child))
                val card = child.allViews.filterIsInstance<TextView>().single()
                val label = card.text.toString()
                assertEquals(screen.getString(R.string.gallery_card, id + 1), label)
                val left = maxOf(0, rect.left)
                put(id, Print(label, bounds(card), left, minOf(rect.right, content.width)))
            }
            assertTrue(containsKey(requiredId))
        }

    private fun bounds(view: View): Rect {
        val rect = Rect(0, 0, view.width, view.height)
        content.offsetDescendantRectToMyCoords(view, rect)
        return rect
    }

    private suspend fun awaitCollection(
        type: Class<*>,
        count: Int,
    ): AbstractAdapterView<*, *> =
        await("Expected ${type.simpleName} with $count prints") {
            val list = content.allViews.filterIsInstance<AbstractAdapterView<*, *>>().singleOrNull()
            list?.takeIf {
                val ready = it.isShown && it.isNotEmpty() && !it.isLayoutRequested
                val cards = it.adapter as? GalleryCards
                val selected = GalleryLayout.entries[picker.selectedItemPosition]
                ready && type.isInstance(it) && cards?.layout == selected && cards.itemCount == count
            }
        }

    private suspend fun switchToCompose(count: Int): Map<Long, Print> {
        screen.findViewById<View>(R.id.gallery_compose).performClick()
        return awaitPrints(count)
    }

    private suspend fun awaitPrints(count: Int): Map<Long, Print> =
        await("Expected placed Compose text and no Android collection") {
            val root = content.getChildAt(0) as RootForTest
            val prints = buildMap { collect(root.semanticsOwner.rootSemanticsNode, "$count/", this) }
            prints.takeIf { it.isNotEmpty() && content.allViews.none { view -> view is AbstractAdapterView<*, *> } }
        }

    private fun collect(
        node: SemanticsNode,
        album: String,
        prints: MutableMap<Long, Print>,
    ) {
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        val id = tag?.removePrefix(album)?.toLongOrNull()
        if (id != null && node.layoutInfo.isPlaced) {
            val label = node.config[SemanticsProperties.Text].single().text
            val left = node.positionInRoot.x.toInt()
            val top = node.positionInRoot.y.toInt()
            val artwork = Rect(left, top, left + node.size.width, top + node.size.height)
            val window = node.boundsInRoot
            prints[id] = Print(label, artwork, window.left.toInt(), window.right.toInt())
        }
        for (child in node.children) collect(child, album, prints)
    }

    private suspend fun <T : Any> await(
        message: String,
        current: () -> T?,
    ): T {
        val result =
            withTimeoutOrNull(8_000) {
                var value: T?
                do {
                    awaitFrame()
                    value = current()
                } while (value == null)
                value
            }
        return checkNotNull(result) { message }
    }

    private data class Print(
        val label: String,
        val bounds: Rect,
        val left: Int,
        val right: Int,
    )
}
