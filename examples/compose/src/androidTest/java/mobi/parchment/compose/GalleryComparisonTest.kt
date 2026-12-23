// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Color
import android.graphics.Rect
import android.view.KeyEvent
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
import androidx.compose.ui.unit.LayoutDirection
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
            content.layoutDirection = View.LAYOUT_DIRECTION_LTR
            val minimum = (160 * screen.resources.displayMetrics.density).roundToInt()
            compareMasonry(2 * minimum - 1, 1)
            compareMasonry(2 * minimum, 2)
            compareMasonry(3 * minimum + 1, 3)
        }
    }

    @Test
    fun masonryKeepsBothAlbumsInPhysicalLanesInRightToLeftLayouts() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            content.layoutDirection = View.LAYOUT_DIRECTION_RTL
            val minimum = (160 * screen.resources.displayMetrics.density).roundToInt()
            compareMasonry(2 * minimum - 1, 1)
            assertEquals(View.LAYOUT_DIRECTION_RTL, content.layoutDirection)
            compareMasonry(2 * minimum, 2)
            compareMasonry(2 * minimum + 1, 2)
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
        runBlocking(Dispatchers.Main) { checkCarouselIndex(fivePrintCarousel()) }
    }

    @Test
    fun carouselIndexActionOpensTheLastPreview() {
        checkPreviewIndex(View.LAYOUT_DIRECTION_LTR)
    }

    @Test
    fun carouselIndexActionOpensTheLastPreviewInRtl() {
        checkPreviewIndex(View.LAYOUT_DIRECTION_RTL)
    }

    private fun checkPreviewIndex(direction: Int) {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            content.layoutDirection = direction
            val density = screen.resources.displayMetrics.density
            val width = (180 * density).roundToInt()
            val preview = (48 * density).roundToInt()
            val fullCards = 4 * width
            resize(fullCards + preview + 1)
            val carousel = fivePrintCarousel()
            assertEquals(direction, carousel.layoutDirection)
            val print = carousel.prints().getValue(4L)
            assertEquals(width, print.bounds.width())
            assertEquals(preview, print.right - print.left)
            checkCarouselIndex(carousel)
        }
    }

    private suspend fun checkCarouselIndex(carousel: AbstractAdapterView<*, *>) {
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
    fun dpadOpensEveryPrintAndReturnsToTheFirst() {
        checkCarouselKeys(View.LAYOUT_DIRECTION_LTR, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT)
    }

    @Test
    fun dpadOpensEveryPrintAndReturnsToTheFirstInRtl() {
        checkCarouselKeys(View.LAYOUT_DIRECTION_RTL, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    private fun checkCarouselKeys(
        direction: Int,
        advance: Int,
        back: Int,
    ) {
        activity.scenario.onActivity(::capture)
        val artwork = runBlocking(Dispatchers.Main) { prepareCarouselKeys(direction) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        val initialColors =
            runBlocking(Dispatchers.Main) {
                val prints = awaitPrints(5)
                val sample = screen.findViewById<CheckBox>(R.id.gallery_sample)
                assertTrue(sample.isChecked && sample.isFocused)
                assertEquals(setOf(0L, 1L), prints.keys)
                val preview = prints.getValue(1L)
                assertTrue(preview.right - preview.left in 1 until artwork.width())
                checkOutlines(prints, focused = null)
            }

        fun press(
            key: Int,
            index: Int,
        ) {
            instrumentation.sendKeyDownUpSync(key)
            runBlocking(Dispatchers.Main) { awaitOpenPrint(index, artwork) }
        }

        press(KeyEvent.KEYCODE_TAB, 0)
        runBlocking(Dispatchers.Main) {
            assertEquals(initialColors, checkOutlines(awaitPrints(5), focused = 0L))
        }
        for (index in 1..4) press(advance, index)
        runBlocking(Dispatchers.Main) {
            val prints = awaitPrints(5)
            assertEquals(setOf(3L, 4L), prints.keys)
            checkOutlines(prints, focused = 4L)
        }
        for (index in 3 downTo 0) press(back, index)
    }

    private fun checkOutlines(
        prints: Map<Long, Print>,
        focused: Long?,
    ): Map<Long, Int> {
        val image = content.drawToBitmap()
        val density = content.resources.displayMetrics.density
        return prints.mapValues { (id, print) ->
            val x = (print.left + print.right) / 2
            val outline = image[x, print.bounds.top + (8 * density).toInt()]
            val fill = image[x, print.bounds.top + (16 * density).toInt()]
            assertTrue("Expected opaque artwork on ${print.label}", Color.alpha(fill) == 255 && fill != Color.WHITE)
            assertEquals("Outline on ${print.label}", if (id == focused) Color.WHITE else fill, outline)
            fill
        }
    }

    private suspend fun prepareCarouselKeys(direction: Int): Rect {
        content.layoutDirection = direction
        resize((320 * screen.resources.displayMetrics.density).roundToInt())
        picker.setSelection(GalleryLayout.CAROUSEL.ordinal)
        val first = awaitCollection(MaskedCarouselView::class.java, 48).prints()
        assertEquals(first, switchToCompose(48))
        val print = first.getValue(0L)
        assertEquals(print.bounds.width(), print.right - print.left)
        val sample = screen.findViewById<CheckBox>(R.id.gallery_sample)
        assertTrue(sample.requestFocusFromTouch())
        await("Expected keyboard focus on the visible five-print control") {
            val visible = Rect()
            sample.takeIf {
                it.hasWindowFocus() &&
                    it.isFocused &&
                    it.getLocalVisibleRect(visible) &&
                    visible == Rect(0, 0, it.width, it.height)
            }
        }
        return print.bounds
    }

    private suspend fun awaitOpenPrint(
        index: Int,
        artwork: Rect,
    ) {
        val caption = screen.getString(R.string.gallery_card, index + 1)
        await("Expected keyboard focus on fully exposed $caption") {
            val node = carouselNode().focusedPrints().singleOrNull() ?: return@await null
            val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            val text =
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    ?.singleOrNull()
                    ?.text
            val full = node.size.width == artwork.width() && node.size.height == artwork.height()
            val window = node.boundsInRoot
            val exposed = window.width == artwork.width().toFloat() && window.height == artwork.height().toFloat()
            val visible = Rect()
            if (!content.getLocalVisibleRect(visible)) return@await null
            val displayed =
                visible.contains(
                    window.left.toInt(),
                    window.top.toInt(),
                    window.right.toInt(),
                    window.bottom.toInt(),
                )
            val expected = content.hasFocus() && tag == "5/$index" && text == caption
            node.takeIf { expected && full && exposed && displayed }
        }
    }

    private fun SemanticsNode.focusedPrints(): List<SemanticsNode> {
        val focused = layoutInfo.isPlaced && config.getOrNull(SemanticsProperties.Focused) == true
        return listOfNotNull(takeIf { focused }) + children.flatMap { it.focusedPrints() }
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

    @Test
    fun shortShelvesCenterAtTheFitThresholdInBothDirections() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            picker.setSelection(GalleryLayout.SHELF.ordinal)
            awaitCollection(ListView::class.java, 48)
            screen.findViewById<CheckBox>(R.id.gallery_sample).performClick()
            val width = (SHELF_PRINT_WIDTH_DP * screen.resources.displayMetrics.density).roundToInt()
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                content.layoutDirection = direction
                for (extra in listOf(-1, 0, 1, 2, 2 * width + 1)) {
                    resize(5 * width + extra)
                    val shelf = awaitCollection(ListView::class.java, 5)
                    assertEquals(direction, shelf.layoutDirection)
                    val expected = shelf.prints()
                    assertEquals(5, expected.size)
                    assertEquals((extra + 1) / 2, expected.getValue(0L).bounds.left)
                    assertEquals(expected, switchToCompose(5))
                    screen.findViewById<View>(R.id.gallery_views).performClick()
                }
            }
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
            val masonry = this@prints is MasonryGridView<*>
            if (masonry) assertEquals(content.layoutDirection, layoutDirection)
            val viewport = Rect(0, 0, content.width, content.height)
            for (child in children) {
                val rect = bounds(child)
                if (!Rect.intersects(viewport, rect)) continue
                val id = adapter.getItemId(getPositionForView(child))
                val card = child.allViews.filterIsInstance<TextView>().single()
                if (masonry) assertEquals("Direction of print $id", content.layoutDirection, card.layoutDirection)
                val label = card.text.toString()
                assertEquals(screen.getString(R.string.gallery_card, id + 1), label)
                val left = maxOf(0, rect.left)
                put(id, Print(label, bounds(card), left, minOf(rect.right, content.width)))
            }
            assertTrue(containsKey(requiredId))
            if (masonry) assertEquals(0, getValue(0L).bounds.left)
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
            val direction = masonryDirection()
            val prints = buildMap { collect(root.semanticsOwner.rootSemanticsNode, "$count/", this, direction) }
            if (prints.isEmpty() || content.allViews.any { it is AbstractAdapterView<*, *> }) return@await null
            if (direction != null) {
                assertEquals(0, prints.getValue(0L).bounds.left)
                val captions = root.semanticsOwner.unmergedRootSemanticsNode.checkCaptionDirections(direction)
                assertEquals(prints.size, captions)
            }
            prints
        }

    private fun masonryDirection(): LayoutDirection? {
        if (picker.selectedItemPosition != GalleryLayout.MASONRY.ordinal) return null
        return if (content.layoutDirection == View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

    private fun collect(
        node: SemanticsNode,
        album: String,
        prints: MutableMap<Long, Print>,
        direction: LayoutDirection?,
    ) {
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        val id = tag?.removePrefix(album)?.toLongOrNull()
        if (id != null && node.layoutInfo.isPlaced) {
            if (direction != null) assertEquals("Direction of print $id", direction, node.layoutInfo.layoutDirection)
            val label = node.config[SemanticsProperties.Text].single().text
            val left = node.positionInRoot.x.toInt()
            val top = node.positionInRoot.y.toInt()
            val artwork = Rect(left, top, left + node.size.width, top + node.size.height)
            val window = node.boundsInRoot
            prints[id] = Print(label, artwork, window.left.toInt(), window.right.toInt())
        }
        for (child in node.children) collect(child, album, prints, direction)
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
