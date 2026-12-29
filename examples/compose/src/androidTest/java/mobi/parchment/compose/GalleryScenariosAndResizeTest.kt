// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.get
import androidx.core.net.toUri
import androidx.core.view.allViews
import androidx.core.view.children
import androidx.core.view.drawToBitmap
import androidx.core.view.isNotEmpty
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.NativeCarousel
import mobi.parchment.widget.adapterview.PairedStage
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs
import kotlin.math.roundToInt
import mobi.parchment.compose.library.R as CompanionResources

@RunWith(AndroidJUnit4::class)
class GalleryScenariosAndResizeTest {
    @get:Rule
    val animatorScale: AnimatorScaleRule = AnimatorScaleRule(1f)

    @Test
    fun scrolledPatternGridMatchesBetweenViewsAndCompose() =
        withShelfScreen { screen ->
            val views = PatternReplay(screen, compose = false).play()
            val compose = PatternReplay(screen, compose = true).play()
            assertEquals(views.size, compose.size)
            for (index in views.indices) {
                assertEquals("Pattern stop $index", views[index], compose[index])
            }
        }

    @Test
    fun scrolledCarouselMatchesBetweenViewsAndComposeInBothDirections() =
        withShelfScreen { screen ->
            for (direction in LayoutDirection.entries) {
                val views = CarouselReplay(screen, compose = false).play(direction)
                val compose = CarouselReplay(screen, compose = true).play(direction)
                assertEquals(views.size, compose.size)
                for (index in views.indices) {
                    assertEquals("Carousel $direction stop $index", views[index], compose[index])
                }
            }
        }

    @Test
    fun scrolledParallaxMatchesBetweenViewsAndCompose() =
        withShelfScreen { screen ->
            val views = ParallaxReplay(screen, compose = false, reducedMotion = false).play()
            val compose = ParallaxReplay(screen, compose = true, reducedMotion = false).play()
            assertEquals(views.size, compose.size)
            for (index in views.indices) {
                assertEquals("Parallax foreground stop $index", views[index].foreground, compose[index].foreground)
                assertBackdropEdgesMatch(
                    "Parallax backdrop stop $index",
                    views[index].backdropEdges,
                    compose[index].backdropEdges,
                )
            }
        }

    @Test
    fun reducedMotionParallaxHoldsBackdropStillInBothRenderers() =
        withShelfScreen { screen ->
            val views = ParallaxReplay(screen, compose = false, reducedMotion = true).play()
            val compose = ParallaxReplay(screen, compose = true, reducedMotion = true).play()
            assertEquals(views.size, compose.size)
            for (index in views.indices) {
                assertEquals("Reduced-motion parallax stop $index", views[index], compose[index])
            }
        }

    @Test
    fun liveHeightOnlyResizePreservesClippedPrintInViews() = checkHeightOnlyResize(compose = false)

    @Test
    fun liveHeightOnlyResizePreservesClippedPrintInCompose() = checkHeightOnlyResize(compose = true)

    @Test
    fun midResizeDirectionTogglePreservesClippedPrintInViews() = checkMidResizeDirectionToggle(compose = false)

    @Test
    fun midResizeDirectionTogglePreservesClippedPrintInCompose() = checkMidResizeDirectionToggle(compose = true)

    @Test
    fun intentionalGallerySwitchResetsScrolledOffset() {
        ActivityScenario.launch<GalleryActivity>(sceneExtra("masonry-views")).use { scenario ->
            val screen = scenario.awaitActivity()
            runBlocking(Dispatchers.Main) {
                val host = scenario.awaitReadyContent(GalleryLayout.MASONRY, R.id.gallery_views)
                val masonry = host.awaitView<MasonryGridView<*>>(48)
                assertEquals(180, masonry.scrollByPixels(180))
                host.awaitPhotoLayout(compose = false) { masonry.scrollOffsetPixels == 180L }
                assertTrue(galleryViews(host, masonry)[0L]?.artwork?.top?.let { it < 0 } ?: true)

                screen.findViewById<Spinner>(R.id.gallery_picker).setSelection(GalleryLayout.JUSTIFIED.ordinal)
                val justified = host.awaitView<JustifiedGridView<*>>(48)
                assertEquals(0L, justified.scrollOffsetPixels)
                assertEquals(0, galleryViews(host, justified).getValue(0L).artwork.top)

                screen.findViewById<Spinner>(R.id.gallery_picker).setSelection(GalleryLayout.MASONRY.ordinal)
                val resetMasonry = host.awaitView<MasonryGridView<*>>(48)
                assertEquals(0L, resetMasonry.scrollOffsetPixels)
                assertEquals(0, galleryViews(host, resetMasonry).getValue(0L).artwork.top)

                assertEquals(180, resetMasonry.scrollByPixels(180))
                screen.findViewById<RadioGroup>(R.id.gallery_renderer).check(R.id.gallery_compose)
                val composePrints = host.awaitComposePrints(48)
                assertEquals(0, composePrints.getValue(0L).artwork.top)
            }
        }
    }

    @Test
    fun allNewGalleryScenariosLaunchWithMatchingPrints() {
        val scenarios =
            listOf(
                ScenarioSpec("pattern", GalleryLayout.PATTERN, R.string.gallery_vertical),
                ScenarioSpec("justified", GalleryLayout.JUSTIFIED, R.string.gallery_vertical),
                ScenarioSpec("carousel", GalleryLayout.CAROUSEL, R.string.gallery_horizontal),
                ScenarioSpec("parallax", GalleryLayout.PARALLAX, R.string.gallery_layers),
            )
        for (spec in scenarios) {
            val extraViews = launchAndCapture(sceneExtra("${spec.prefix}-views"), spec, R.id.gallery_views)
            val extraCompose = launchAndCapture(sceneExtra("${spec.prefix}-compose"), spec, R.id.gallery_compose)
            assertEquals("Extra ${spec.prefix} Views vs Compose", extraViews, extraCompose)
            assertEquals(
                "Link ${spec.prefix}-views",
                extraViews,
                launchAndCapture(sceneLink("${spec.prefix}-views"), spec, R.id.gallery_views),
            )
            assertEquals(
                "Link ${spec.prefix}-compose",
                extraCompose,
                launchAndCapture(sceneLink("${spec.prefix}-compose"), spec, R.id.gallery_compose),
            )
        }
    }

    @Test
    fun newGalleryScenariosSurviveRecreationAndUserEdits() {
        val checks =
            listOf(
                Triple(sceneLink("justified-compose"), GalleryLayout.JUSTIFIED, R.id.gallery_compose),
                Triple(sceneExtra("carousel-views"), GalleryLayout.CAROUSEL, R.id.gallery_views),
                Triple(sceneLink("parallax-compose"), GalleryLayout.PARALLAX, R.id.gallery_compose),
            )
        for ((intent, layout, renderer) in checks) {
            ActivityScenario.launch<GalleryActivity>(intent).use { scenario ->
                val before = scenario.captureScenario(layout, renderer)
                scenario.recreate()
                assertEquals("Recreation for $layout/$renderer", before, scenario.captureScenario(layout, renderer))
            }
        }
        ActivityScenario.launch<GalleryActivity>(sceneExtra("pattern-compose")).use { scenario ->
            scenario.captureScenario(GalleryLayout.PATTERN, R.id.gallery_compose)
            scenario.onActivity { screen ->
                screen.findViewById<Spinner>(R.id.gallery_picker).setSelection(GalleryLayout.JUSTIFIED.ordinal)
                screen.findViewById<RadioGroup>(R.id.gallery_renderer).check(R.id.gallery_views)
                screen.findViewById<CheckBox>(R.id.gallery_sample).performClick()
            }
            val edited = scenario.captureScenario(GalleryLayout.JUSTIFIED, R.id.gallery_views, sample = true)
            scenario.recreate()
            assertEquals(edited, scenario.captureScenario(GalleryLayout.JUSTIFIED, R.id.gallery_views, sample = true))
        }
    }

    @Test
    fun reducedMotionExtraAppliesToParallaxAndSurvivesRecreation() {
        val reducedViews = sceneExtra("parallax-views").putExtra("reduced_motion", true)
        ActivityScenario.launch<GalleryActivity>(reducedViews).use { scenario ->
            val screen = scenario.awaitActivity()
            assertTrue(screen.isReducedMotionEnabled)
            runBlocking(Dispatchers.Main) {
                val host = scenario.awaitReadyContent(GalleryLayout.PARALLAX, R.id.gallery_views)
                val foreground = host.awaitParallaxForeground(48)
                val anchorEdge = centerParallaxScene(host, foreground, scene = 12)
                val beforeStrips = backdropStrips(host)
                assertEquals(37, foreground.scrollByPixels(37))
                host.awaitPhotoLayout(compose = false) {
                    galleryViews(host, foreground)[12L]?.artwork?.top == anchorEdge - 37
                }
                assertEquals(anchorEdge - 37, galleryViews(host, foreground).getValue(12L).artwork.top)
                assertEquals("Reduced motion keeps backdrop stationary", beforeStrips, backdropStrips(host))
            }
            scenario.recreate()
            assertTrue(scenario.awaitActivity().isReducedMotionEnabled)
        }
        val reducedCompose = sceneLink("parallax-compose").putExtra("reduced_motion", true)
        ActivityScenario.launch<GalleryActivity>(reducedCompose).use { scenario ->
            assertTrue(scenario.awaitActivity().isReducedMotionEnabled)
            scenario.captureScenario(GalleryLayout.PARALLAX, R.id.gallery_compose)
            scenario.recreate()
            assertTrue(scenario.awaitActivity().isReducedMotionEnabled)
            scenario.captureScenario(GalleryLayout.PARALLAX, R.id.gallery_compose)
        }
        ActivityScenario.launch<GalleryActivity>(sceneExtra("parallax-views")).use { scenario ->
            val screen = scenario.awaitActivity()
            assertFalse(screen.isReducedMotionEnabled)
            val systemMotion = systemMotionEnabled(screen)
            runBlocking(Dispatchers.Main) {
                val host = scenario.awaitReadyContent(GalleryLayout.PARALLAX, R.id.gallery_views)
                val foreground = host.awaitParallaxForeground(48)
                val anchorEdge = centerParallaxScene(host, foreground, scene = 12)
                val beforeStrips = backdropStrips(host)
                assertEquals(37, foreground.scrollByPixels(37))
                host.awaitPhotoLayout(compose = false) {
                    galleryViews(host, foreground)[12L]?.artwork?.top == anchorEdge - 37
                }
                assertEquals(anchorEdge - 37, galleryViews(host, foreground).getValue(12L).artwork.top)
                assertTrue("AnimatorScaleRule must keep system motion enabled", systemMotion)
                assertNotEquals("Normal motion moves backdrop strips", beforeStrips, backdropStrips(host))
            }
        }
    }

    private suspend fun centerParallaxScene(
        host: ComposeView,
        foreground: ListView<*>,
        scene: Int,
    ): Int {
        val sceneHeightPx = (160 * host.resources.displayMetrics.density).roundToInt()
        val anchorEdge = (foreground.height - sceneHeightPx) / 2
        foreground.scrollToPositionWithOffset(scene, anchorEdge)
        host.awaitPhotoLayout(compose = false) {
            galleryViews(host, foreground)[scene.toLong()]?.artwork?.top == anchorEdge
        }
        return anchorEdge
    }

    private fun checkHeightOnlyResize(compose: Boolean) =
        withShelfScreen { screen ->
            val lane = (160 * screen.resources.displayMetrics.density).roundToInt()
            for (direction in LayoutDirection.entries) {
                val grid = mountMasonry(screen, 2 * lane, 3 * lane, direction, compose)
                grid.jump(32, -13)
                val start = grid.prints()
                assertEquals(-13, start.getValue(32L).artwork.top)

                grid.resize(2 * lane, 4 * lane)
                val taller = grid.prints()
                assertEquals("Grown height keeps print 32 top ($direction)", -13, taller.getValue(32L).artwork.top)
                assertTrue("Taller viewport shows more prints", taller.size > start.size)

                grid.resize(2 * lane, 2 * lane)
                val shorter = grid.prints()
                assertEquals("Shrunk height keeps print 32 top ($direction)", -13, shorter.getValue(32L).artwork.top)
                assertTrue("Shorter viewport shows fewer prints", shorter.size < start.size)

                grid.resize(2 * lane, 3 * lane)
                assertEquals("Returning height restores exact prints ($direction)", start, grid.prints())
            }
        }

    private fun checkMidResizeDirectionToggle(compose: Boolean) =
        withShelfScreen { screen ->
            val lane = (160 * screen.resources.displayMetrics.density).roundToInt()
            val grid = mountMasonry(screen, 2 * lane, 3 * lane, LayoutDirection.Ltr, compose)
            grid.jump(30, -17)
            val start = grid.prints()
            assertEquals(-17, start.getValue(30L).artwork.top)

            grid.resize(3 * lane, 3 * lane)
            assertEquals(
                -17,
                grid
                    .prints()
                    .getValue(30L)
                    .artwork.top,
            )

            grid.host.layoutDirection = View.LAYOUT_DIRECTION_RTL
            grid.awaitLayout()
            assertEquals(View.LAYOUT_DIRECTION_RTL, grid.host.layoutDirection)
            assertEquals(
                "RTL toggle mid-resize keeps print 30 top",
                -17,
                grid
                    .prints()
                    .getValue(30L)
                    .artwork.top,
            )

            grid.resize(2 * lane, 3 * lane)
            assertEquals(
                "Narrowing in RTL keeps print 30 top",
                -17,
                grid
                    .prints()
                    .getValue(30L)
                    .artwork.top,
            )

            grid.host.layoutDirection = View.LAYOUT_DIRECTION_LTR
            grid.awaitLayout()
            assertEquals("Returning to LTR at original width restores prints", start, grid.prints())
        }

    private fun withShelfScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        ActivityScenario.launch(ShelfConsumerActivity::class.java).use { scenario ->
            val screen = runBlocking { suspendCoroutine<ShelfConsumerActivity> { scenario.onActivity(it::resume) } }
            runBlocking(Dispatchers.Main) { block(screen) }
        }
    }

    private fun sceneExtra(scene: String): Intent {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return Intent(context, GalleryActivity::class.java).putExtra("scene", scene)
    }

    private fun sceneLink(scene: String): Intent {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return Intent(context, GalleryActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData("parchment://gallery/$scene".toUri())
    }

    private fun launchAndCapture(
        intent: Intent,
        spec: ScenarioSpec,
        renderer: Int,
    ): Map<Long, CardSnapshot> =
        ActivityScenario.launch<GalleryActivity>(intent).use { scenario ->
            val screen = scenario.awaitActivity()
            val expectedHint = screen.getString(spec.hintRes)
            val actualHint = screen.findViewById<TextView>(R.id.gallery_hint).text.toString()
            assertEquals("Hint for ${spec.prefix}", expectedHint, actualHint)
            scenario.captureScenario(spec.layout, renderer)
        }

    private fun ActivityScenario<GalleryActivity>.captureScenario(
        layout: GalleryLayout,
        renderer: Int,
        sample: Boolean = false,
    ): Map<Long, CardSnapshot> {
        val count = if (sample) 5 else 48
        return runBlocking(Dispatchers.Main) {
            val host = awaitReadyContent(layout, renderer, sample)
            if (renderer == R.id.gallery_views) {
                val collection =
                    if (layout == GalleryLayout.PARALLAX) {
                        host.awaitParallaxForeground(count)
                    } else {
                        host.awaitAnyView(count)
                    }
                captureViewCards(host, collection)
            } else {
                val prints = host.awaitComposeCards(count)
                assertTrue(host.allViews.none { it is AbstractAdapterView<*, *> })
                prints
            }
        }
    }

    private fun ActivityScenario<GalleryActivity>.awaitActivity(): GalleryActivity =
        runBlocking {
            suspendCoroutine { cont -> onActivity(cont::resume) }
        }

    private suspend fun ActivityScenario<GalleryActivity>.awaitReadyContent(
        layout: GalleryLayout,
        renderer: Int,
        sample: Boolean = false,
    ): ComposeView {
        val screen = suspendCoroutine<GalleryActivity> { onActivity(it::resume) }
        val host = screen.findViewById<ComposeView>(R.id.gallery_content)
        val expected = Triple(layout, renderer == R.id.gallery_compose, sample)
        withTimeout(8_000) {
            do {
                awaitFrame()
            } while (screen.renderedScenario != expected || !host.isLaidOut || host.isLayoutRequested)
        }
        assertEquals(layout.ordinal, screen.findViewById<Spinner>(R.id.gallery_picker).selectedItemPosition)
        assertEquals(renderer, screen.findViewById<RadioGroup>(R.id.gallery_renderer).checkedRadioButtonId)
        assertEquals(sample, screen.findViewById<CheckBox>(R.id.gallery_sample).isChecked)
        return host
    }

    private suspend inline fun <reified T : AbstractAdapterView<*, *>> ComposeView.awaitView(count: Int): T {
        awaitPhotoLayout(compose = false) {
            val match = allViews.filterIsInstance<T>().singleOrNull()
            val ready = match != null && match.isShown && match.isNotEmpty() && !match.isLayoutRequested
            ready && match.adapter?.count == count
        }
        return allViews.filterIsInstance<T>().single()
    }

    private suspend fun ComposeView.awaitAnyView(count: Int): AbstractAdapterView<*, *> {
        awaitPhotoLayout(compose = false) {
            val match = allViews.filterIsInstance<AbstractAdapterView<*, *>>().singleOrNull()
            val ready = match != null && match.isShown && match.isNotEmpty() && !match.isLayoutRequested
            ready && match.adapter?.count == count
        }
        return allViews.filterIsInstance<AbstractAdapterView<*, *>>().single()
    }

    private suspend fun ComposeView.awaitParallaxForeground(count: Int): ListView<*> {
        awaitPhotoLayout(compose = false) {
            val fg = findViewById<ListView<*>>(CompanionResources.id.parchment_compose_foreground)
            fg != null && fg.isShown && fg.isNotEmpty() && !fg.isLayoutRequested && fg.adapter?.count == count
        }
        return findViewById(CompanionResources.id.parchment_compose_foreground)
    }

    private suspend fun ComposeView.awaitComposePrints(count: Int): Map<Long, GalleryPrint> {
        awaitPhotoLayout(compose = true) {
            val noViews = allViews.none { it is AbstractAdapterView<*, *> }
            noViews && captureComposeCards(this, count).isNotEmpty()
        }
        return galleryCompose(this)
    }

    private suspend fun ComposeView.awaitComposeCards(count: Int): Map<Long, CardSnapshot> {
        awaitPhotoLayout(compose = true) {
            val noViews = allViews.none { it is AbstractAdapterView<*, *> }
            noViews && captureComposeCards(this, count).isNotEmpty()
        }
        return captureComposeCards(this, count)
    }

    private data class ScenarioSpec(
        val prefix: String,
        val layout: GalleryLayout,
        val hintRes: Int,
    )
}

private data class CardSnapshot(
    val label: String,
    val artwork: Rect,
    val clipLeft: Int,
    val clipRight: Int,
)

private data class ParallaxStop(
    val foreground: Map<Long, GalleryPrint>,
    val backdropEdges: List<Int>,
)

private fun captureViewCards(
    host: ComposeView,
    collection: AbstractAdapterView<*, *>,
): Map<Long, CardSnapshot> =
    buildMap {
        val viewport = Rect(0, 0, host.width, host.height)
        for (child in collection.children) {
            val childBounds = descendantRect(host, child)
            if (!Rect.intersects(viewport, childBounds)) continue
            val id = collection.adapter.getItemId(collection.getPositionForView(child))
            val card = child.allViews.filterIsInstance<TextView>().single()
            val clipLeft = maxOf(0, childBounds.left)
            val clipRight = minOf(host.width, childBounds.right)
            put(id, CardSnapshot(card.text.toString(), descendantRect(host, card), clipLeft, clipRight))
        }
        assertTrue("Expected visible cards in ${collection.javaClass.simpleName}", isNotEmpty())
    }

private fun captureComposeCards(
    host: ComposeView,
    count: Int,
): Map<Long, CardSnapshot> {
    val root = host.getChildAt(0) as? RootForTest ?: return emptyMap()
    val album = "$count/"
    val cards = mutableMapOf<Long, CardSnapshot>()

    fun collect(node: SemanticsNode) {
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        val id = tag?.removePrefix(album)?.toLongOrNull()
        if (id != null && node.layoutInfo.isPlaced) {
            val label = node.config[SemanticsProperties.Text].single().text
            val left = node.positionInRoot.x.roundToInt()
            val top = node.positionInRoot.y.roundToInt()
            val artwork = Rect(left, top, left + node.size.width, top + node.size.height)
            val window = node.boundsInRoot
            cards[id] = CardSnapshot(label, artwork, window.left.roundToInt(), window.right.roundToInt())
        }
        for (child in node.children) collect(child)
    }

    collect(root.semanticsOwner.rootSemanticsNode)
    return cards
}

private fun descendantRect(
    host: ComposeView,
    view: View,
): Rect {
    val rect = Rect(0, 0, view.width, view.height)
    host.offsetDescendantRectToMyCoords(view, rect)
    return rect
}

private fun backdropStrips(host: ComposeView): List<Int> {
    val image = host.drawToBitmap()
    val x = (20 * host.resources.displayMetrics.density).roundToInt()
    val edges = mutableListOf<Int>()
    var painted = false
    for (y in 0 until image.height) {
        val covered = Color.alpha(image[x, y]) > 40
        if (covered != painted) edges += y
        painted = covered
    }
    assertTrue("Expected at least one backdrop strip", edges.size >= 2)
    return edges
}

private class PatternReplay(
    private val screen: ShelfConsumerActivity,
    private val compose: Boolean,
) {
    private val host = ComposeView(screen)
    private val views get() = host.allViews.filterIsInstance<GridPatternView<*>>()
    private lateinit var native: VerticalMosaic

    suspend fun play(): List<Map<Long, GalleryPrint>> {
        mount()
        val first = snapshot()
        assertEquals(0, first.getValue(0L).artwork.top)
        move(53)
        val moved = snapshot()
        assertEquals(-53, moved.getValue(0L).artwork.top)
        move(137)
        val deeper = snapshot()
        move(-53)
        val reversed = snapshot()
        move(-137)
        assertEquals(first, snapshot())
        jump(24, -19)
        val jumped = snapshot()
        assertEquals(-19, jumped.getValue(24L).artwork.top)
        jump(47, 0)
        val end = snapshot()
        assertTrue(47L in end)
        jump(0, 0)
        assertEquals(first, snapshot())
        return listOf(first, moved, deeper, reversed, jumped, end)
    }

    private suspend fun mount() {
        val density = screen.resources.displayMetrics.density
        val width = (300 * density).roundToInt()
        val height = (420 * density).roundToInt()
        val cards = GalleryCards(GalleryLayout.PATTERN)
        host.setContent { PatternPrints(cards, compose) { native = it } }
        screen.setContentView(host, ViewGroup.LayoutParams(width, height))
        host.awaitPhotoLayout(compose, ::ready)
    }

    private fun ready(): Boolean =
        if (compose) {
            ::native.isInitialized
        } else {
            val grid = views.singleOrNull()
            grid != null && grid.isNotEmpty() && !grid.isLayoutRequested
        }

    private suspend fun move(delta: Int) {
        if (compose) {
            assertEquals(delta.toFloat(), native.scroll.scrollBy(delta.toFloat()), 0f)
        } else {
            assertEquals(delta, views.single().scrollByPixels(delta))
        }
        host.awaitPhotoLayout(compose, ::ready)
    }

    private suspend fun jump(
        position: Int,
        edge: Int,
    ) {
        if (compose) native.jump(position, edge) else views.single().scrollToPositionWithOffset(position, edge)
        host.awaitPhotoLayout(compose, ::ready)
    }

    private fun snapshot(): Map<Long, GalleryPrint> =
        if (compose) {
            galleryCompose(host)
        } else {
            galleryViews(host, views.single())
        }
}

private class CarouselReplay(
    private val screen: ShelfConsumerActivity,
    private val compose: Boolean,
) {
    private val host = ComposeView(screen)
    private val views get() = host.allViews.filterIsInstance<MaskedCarouselView<*>>()
    private lateinit var native: NativeCarousel
    private var rtl = false

    suspend fun play(direction: LayoutDirection): List<Map<Long, CardSnapshot>> {
        rtl = direction == LayoutDirection.Rtl
        mount(direction)
        val first = snapshot()
        val cover = first.getValue(0L)
        if (rtl) assertEquals(host.width, cover.clipRight) else assertEquals(0, cover.clipLeft)
        move(73)
        val moved = snapshot()
        assertNotEquals(first, moved)
        move(160)
        val deeper = snapshot()
        move(-73)
        val reversed = snapshot()
        move(-160)
        assertEquals(first, snapshot())
        jump(12)
        val mid = snapshot()
        assertTrue(12L in mid)
        jump(47)
        val end = snapshot()
        assertTrue(47L in end)
        jump(0)
        assertEquals(first, snapshot())
        return listOf(first, moved, deeper, reversed, mid, end)
    }

    private suspend fun mount(direction: LayoutDirection) {
        val resolved = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        host.layoutDirection = resolved
        val density = screen.resources.displayMetrics.density
        val width = (360 * density).roundToInt()
        val height = (240 * density).roundToInt()
        val cards = GalleryCards(GalleryLayout.CAROUSEL)
        host.setContent { CarouselPrints(cards, compose, Modifier.fillMaxSize()) { native = it } }
        screen.setContentView(host, ViewGroup.LayoutParams(width, height))
        host.awaitPhotoLayout(compose, ::ready)
        host.drawToBitmap()
        host.awaitPhotoLayout(compose, ::ready)
    }

    private fun ready(): Boolean =
        if (compose) {
            ::native.isInitialized && native.rtl == rtl
        } else {
            val carousel = views.singleOrNull()
            val resolved = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            val ready = carousel != null && carousel.isNotEmpty() && !carousel.isLayoutRequested
            ready && carousel.layoutDirection == resolved
        }

    private suspend fun move(delta: Int) {
        if (compose) {
            assertEquals(delta.toFloat(), native.scroll.state.scrollBy(delta.toFloat()), 0f)
        } else {
            val signed = if (rtl) -delta else delta
            assertEquals(signed, views.single().scrollByPixels(signed))
        }
        host.awaitPhotoLayout(compose, ::ready)
    }

    private suspend fun jump(position: Int) {
        if (compose) native.jump(position) else views.single().scrollToPosition(position)
        host.awaitPhotoLayout(compose, ::ready)
    }

    private fun snapshot(): Map<Long, CardSnapshot> {
        host.drawToBitmap()
        return if (compose) captureComposeCards(host, 48) else captureViewCards(host, views.single())
    }
}

private class ParallaxReplay(
    private val screen: ShelfConsumerActivity,
    private val compose: Boolean,
    private val reducedMotion: Boolean,
) {
    private val host = ComposeView(screen)
    private lateinit var native: PairedStage
    private var sceneHeightPx = 0
    private var currentOffset = 0

    suspend fun play(): List<ParallaxStop> {
        mount()
        val systemMotion = systemMotionEnabled(screen)
        val first = snapshot()
        assertEquals(
            0,
            first.foreground
                .getValue(0L)
                .artwork.top,
        )
        move(37)
        val step1 = snapshot()
        assertEquals(
            -37,
            step1.foreground
                .getValue(0L)
                .artwork.top,
        )
        move(sceneHeightPx)
        val step2 = snapshot()
        move(-37)
        val reversed = snapshot()
        assertTrue("AnimatorScaleRule must keep system motion enabled", systemMotion)
        if (reducedMotion) {
            assertEquals("Reduced motion holds backdrop before midpoint", first.backdropEdges, step1.backdropEdges)
            assertEquals(
                "Reduced motion holds backdrop before midpoint after scene scroll",
                step2.backdropEdges,
                reversed.backdropEdges,
            )
        } else {
            assertNotEquals(
                "Continuous parallax clears leading content clamp",
                first.backdropEdges,
                step2.backdropEdges,
            )
            assertNotEquals("Continuous parallax shifts backdrop", step2.backdropEdges, reversed.backdropEdges)
        }
        move(-sceneHeightPx)
        assertEquals(first, snapshot())
        jumpToScene(12)
        val jumped = snapshot()
        assertEquals(
            0,
            jumped.foreground
                .getValue(12L)
                .artwork.top,
        )
        jumpToScene(0)
        assertEquals(first, snapshot())
        return listOf(first, step1, step2, reversed, jumped)
    }

    private suspend fun mount() {
        val density = screen.resources.displayMetrics.density
        sceneHeightPx = (160 * density).roundToInt()
        val width = (320 * density).roundToInt()
        val height = (360 * density).roundToInt()
        val cards = GalleryCards(GalleryLayout.PARALLAX)
        var observedScale = Float.NaN
        host.setContent {
            val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            SideEffect { observedScale = scale }
            LayeredPrints(cards, compose, reducedMotion) { native = it }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(width, height))
        host.awaitPhotoLayout(compose, ::ready)
        if (compose) {
            AnimatorScaleRule.syncComposeMotionScale(
                resolver = screen.contentResolver,
                expectedScale = 1f,
                currentScale = { observedScale },
                awaitComposition = { host.awaitPhotoLayout(compose = true, ::ready) },
            )
            host.awaitPhotoLayout(compose = true, ::ready)
        }
    }

    private fun foreground(): ListView<*> = host.findViewById(CompanionResources.id.parchment_compose_foreground)

    private fun ready(): Boolean =
        if (compose) {
            ::native.isInitialized
        } else {
            val fg = host.findViewById<ListView<*>>(CompanionResources.id.parchment_compose_foreground)
            fg != null && fg.isNotEmpty() && !fg.isLayoutRequested
        }

    private suspend fun move(delta: Int) {
        if (compose) {
            assertEquals(delta.toFloat(), native.scroll.scrollBy(delta.toFloat()), 0f)
        } else {
            assertEquals(delta, foreground().scrollByPixels(delta))
        }
        currentOffset += delta
        host.awaitPhotoLayout(compose, ::ready)
    }

    private suspend fun jumpToScene(position: Int) {
        val target = position * sceneHeightPx
        if (compose) {
            val delta = target - currentOffset
            assertEquals(delta.toFloat(), native.scroll.scrollBy(delta.toFloat()), 0f)
        } else {
            foreground().scrollToPositionWithOffset(position, 0)
        }
        currentOffset = target
        host.awaitPhotoLayout(compose, ::ready)
    }

    private fun snapshot(): ParallaxStop {
        val fg = if (compose) galleryCompose(host) else galleryViews(host, foreground())
        return ParallaxStop(fg, backdropStrips(host))
    }
}

private fun systemMotionEnabled(context: Context): Boolean {
    val scale =
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    return scale > 0f && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())
}

/**
 * `ParallaxStage` snaps settled idle views to integer pixels while [PairedStage] retains subpixel
 * graphics-layer translation (`<= 0.5 px`), so rasterized backdrop strip edges may differ by at
 * most 1 px under continuous parallax.
 */
private fun assertBackdropEdgesMatch(
    label: String,
    expected: List<Int>,
    actual: List<Int>,
) {
    assertEquals("$label edge count (expected=$expected actual=$actual)", expected.size, actual.size)
    for (i in expected.indices) {
        assertTrue(
            "$label edge[$i] expected=${expected[i]} actual=${actual[i]} (expected=$expected actual=$actual)",
            abs(expected[i] - actual[i]) <= 1,
        )
    }
}
