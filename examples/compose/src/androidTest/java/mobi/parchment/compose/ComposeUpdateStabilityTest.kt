// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ComposeUpdateStabilityTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val art = CollectionRows(4_294_967_300L)
    private val rows = CollectionRows(1_000L)
    private val photos = Photos(rows)
    private val mosaic =
        SectionLayout.mosaic(
            GridPatternGroupDefinition(
                true,
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                ),
            ),
        )

    @Test
    fun parallaxLayersAndCarouselStyleCompareByValueAndAdapterIdentity() {
        val firstOptions = buildParallaxOptions()
        val rebuiltOptions = buildParallaxOptions()
        val firstLayers = ParallaxLayers(art, rows, firstOptions, motionEnabled = false, hardwareBackgroundPlane = true)
        val rebuiltLayers =
            ParallaxLayers(art, rows, rebuiltOptions, motionEnabled = false, hardwareBackgroundPlane = true)
        assertEquals(firstLayers, rebuiltLayers)
        assertEquals(firstLayers.hashCode(), rebuiltLayers.hashCode())

        val differentArt = CollectionRows(4_294_967_300L)
        assertNotEquals(firstLayers, ParallaxLayers(differentArt, rows, firstOptions, false, true))
        assertNotEquals(firstLayers, ParallaxLayers(art, CollectionRows(1_000L), firstOptions, false, true))
        assertNotEquals(firstLayers, ParallaxLayers(art, rows, ParallaxOptions.DEFAULT, false, true))
        assertNotEquals(firstLayers, ParallaxLayers(art, rows, firstOptions, motionEnabled = true, true))
        assertNotEquals(firstLayers, ParallaxLayers(art, rows, firstOptions, false, hardwareBackgroundPlane = false))

        val firstStyle = CarouselStyle(Preset.MULTI_BROWSE, 48, 8f, hardwareShaderMasking = false)
        val rebuiltStyle = CarouselStyle(Preset.MULTI_BROWSE, 48, 8f, hardwareShaderMasking = false)
        assertEquals(firstStyle, rebuiltStyle)
        assertEquals(firstStyle.hashCode(), rebuiltStyle.hashCode())
    }

    @Test
    fun modifierOnlyAndValueEqualRecompositionsAvoidLayoutAndBindChurnAcrossAllEightHosts() {
        for (kind in HostKind.entries) {
            verifyStableHost(kind)
        }
    }

    private fun verifyStableHost(kind: HostKind) {
        val generation = mutableStateOf(Frame(kind, "first"))
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val state = rememberShelfStateStore()
                val current = generation.value
                RenderHost(kind, state, Modifier.testTag(current.tag))
                SideEffect(current.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 240))
        }

        val initial = awaitFrame(generation.value)
        val next = Frame(kind, "second")
        generation.value = next
        val recomposed = awaitFrame(next)

        assertSame("Host view reused for $kind", initial.target, recomposed.target)
        assertEquals("Zero extra layouts for $kind", 0, initial.layouts)
        assertEquals("Zero extra foreground binds for $kind", initial.rowBinds, recomposed.rowBinds)
        assertEquals("Zero extra artwork binds for $kind", initial.artBinds, recomposed.artBinds)
        assertEquals("Observers unchanged for $kind", initial.rowObservers, recomposed.rowObservers)

        activity.scenario.onActivity { screen -> screen.setContentView(View(screen)) }
    }

    @Composable
    private fun RenderHost(
        kind: HostKind,
        state: ShelfStateStore,
        modifier: Modifier,
    ) {
        when (kind) {
            HostKind.SHELF -> ParchmentShelf(1L, rows, state, modifier)
            HostKind.LIST -> ParchmentList(2L, rows, state, modifier)
            HostKind.GRID -> ParchmentGrid(3L, rows, 2, state, modifier)
            HostKind.PATTERN -> ParchmentPatternGrid(4L, rows, mosaic, state, modifier)
            HostKind.MASONRY -> ParchmentMasonryGrid(5L, photos, 2, state, modifier)
            HostKind.JUSTIFIED -> ParchmentJustifiedGrid(6L, photos, 80, state, modifier)
            HostKind.CAROUSEL -> {
                val style = CarouselStyle(Preset.MULTI_BROWSE, 64, 6f, hardwareShaderMasking = false)
                ParchmentCarousel(7L, photos, style, state, modifier)
            }
            HostKind.PARALLAX -> {
                val layers = ParallaxLayers(art, rows, buildParallaxOptions(), motionEnabled = false)
                ParchmentParallax(8L, layers, state, modifier)
            }
        }
    }

    private fun awaitFrame(frame: Frame): Frame {
        assertTrue("Committed ${frame.kind}", frame.committed.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(frame::observe)
        assertTrue("Drawn ${frame.kind}", frame.drawn.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(frame::capture)
        return frame
    }

    private fun buildParallaxOptions(): ParallaxOptions =
        ParallaxOptions
            .Builder()
            .presentation(ParallaxOptions.Presentation.ONE_SCENE)
            .alignment(ParallaxOptions.Alignment.CENTER)
            .handoff(0.5)
            .sceneMap(ParallaxSceneMap.byPosition(IntArray(rows.count) { it }))
            .build()

    private enum class HostKind {
        SHELF,
        LIST,
        GRID,
        PATTERN,
        MASONRY,
        JUSTIFIED,
        CAROUSEL,
        PARALLAX,
    }

    private inner class Frame(
        val kind: HostKind,
        val tag: String,
    ) : ViewTreeObserver.OnPreDrawListener,
        View.OnLayoutChangeListener {
        val committed = CountDownLatch(1)
        val drawn = CountDownLatch(1)
        lateinit var target: View
        var layouts = 0
        var rowBinds = 0
        var artBinds = 0
        var rowObservers = 0

        fun observe(screen: ShelfConsumerActivity) {
            target = locateTarget(screen)
            target.viewTreeObserver.addOnPreDrawListener(this)
            target.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (target.isLayoutRequested || !hasBoundChildren(target)) {
                target.postInvalidateOnAnimation()
                return true
            }
            target.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
            return true
        }

        fun capture(screen: ShelfConsumerActivity) {
            assertSame(target, locateTarget(screen))
            rowBinds = rows.binds
            artBinds = art.binds
            rowObservers = rows.observers
            target.addOnLayoutChangeListener(this)
        }

        override fun onLayoutChange(
            view: View,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            oldLeft: Int,
            oldTop: Int,
            oldRight: Int,
            oldBottom: Int,
        ) {
            layouts++
        }

        private fun locateTarget(screen: ShelfConsumerActivity): View {
            val content = screen.findViewById<ViewGroup>(android.R.id.content)
            return when (kind) {
                HostKind.SHELF -> screen.findViewById(R.id.compose_shelf)
                HostKind.LIST -> screen.findViewById(R.id.parchment_compose_list)
                HostKind.GRID -> screen.findViewById(R.id.parchment_compose_grid)
                HostKind.PATTERN -> screen.findViewById(R.id.parchment_compose_pattern_grid)
                HostKind.MASONRY -> requireNotNull(findByType(content, MasonryGridView::class.java))
                HostKind.JUSTIFIED -> requireNotNull(findByType(content, JustifiedGridView::class.java))
                HostKind.CAROUSEL -> requireNotNull(findByType(content, MaskedCarouselView::class.java))
                HostKind.PARALLAX -> screen.findViewById<ParallaxView>(R.id.parchment_compose_pair)
            }
        }

        private fun hasBoundChildren(view: View): Boolean =
            when (view) {
                is ParallaxView -> {
                    val front = view.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_foreground)
                    val back = view.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_background)
                    front.isNotEmpty() && back.isNotEmpty()
                }
                is ViewGroup -> view.isNotEmpty()
                else -> false
            }
    }

    private fun <T : View> findByType(
        root: ViewGroup,
        type: Class<T>,
    ): T? {
        var found: T? = null
        var index = 0
        while (index < root.childCount && found == null) {
            val child = root.getChildAt(index)
            found =
                when {
                    type.isInstance(child) -> type.cast(child)
                    child is ViewGroup -> findByType(child, type)
                    else -> null
                }
            index++
        }
        return found
    }
}
