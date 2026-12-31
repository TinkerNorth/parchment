// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Intent
import android.view.ViewTreeObserver
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import mobi.parchment.showcase.ui.kit.ShowcaseTvConfig
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class ShowcaseHomeFrameTest {
    @Test
    fun allSevenCardsKeepTheirBoundsOnTheFirstDrawAfterBack() {
        home().use { scenario ->
            scenario.walk()
        }
    }

    @Test
    fun rightToLeftCardsKeepTheirBoundsOnTheFirstDrawAfterBack() {
        home().use { scenario ->
            scenario.configure(direction = LayoutDirection.Rtl)
            scenario.walk()
        }
    }

    @Test
    fun doubleTextKeepsTheSelectedCardInPlaceAfterBack() {
        home().use { scenario ->
            scenario.configure(fontScale = 2f)
            scenario.walk()
        }
    }

    @Test
    fun recreatingHomeRestoresStudioBeforeTheFirstDraw() {
        home().use { scenario ->
            val before = scenario.reveal(STUDIO, 10)
            val first = HomeDraw()
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            val callback =
                ActivityLifecycleCallback { activity, stage ->
                    if (activity is ShowcaseActivity && stage == Stage.RESUMED) {
                        first.observe(activity.root())
                    }
                }
            monitor.addLifecycleCallback(callback)
            try {
                scenario.recreate()
                scenario.assertRestored(STUDIO, before, first.await(scenario))
            } finally {
                monitor.removeLifecycleCallback(callback)
            }
        }
    }

    @Test
    fun resizingInStudioUsesTheNewWidthOnTheFirstDrawAfterBack() {
        // Topic labels can wrap even with the spotlights side by side. Measure the same
        // resize with Home visible so the expected position includes those extra lines.
        val resized =
            home().use { scenario ->
                scenario.configure(width = 411, density = 1f)
                val before = scenario.reveal(STUDIO, 10)
                val after =
                    scenario
                        .draw { root ->
                            root.layoutParams = root.layoutParams.apply { width = 356 }
                        }.getValue(STUDIO)
                assertTrue("Studio is empty after resize", !after.isEmpty)
                assertEquals(before.left, after.left, 0f)
                assertEquals(before.right - 55, after.right, 0f)
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals("Visible Home after idle", after, scenario.draw()[STUDIO])
                after
            }

        home().use { scenario ->
            scenario.configure(width = 411, density = 1f)
            scenario.reveal(STUDIO, 10)
            scenario.draw(stage = true) { it.click(STUDIO) }
            scenario.draw(stage = true) { root ->
                root.layoutParams = root.layoutParams.apply { width = 356 }
            }
            val first = scenario.draw { it.click(BACK) }
            scenario.assertRestored(STUDIO, resized, first)
        }
    }

    @Test
    fun onePixelAcrossTheBreakpointChangesBothSpotlightsOnTheFirstDraw() {
        home().use { scenario ->
            var density = 1f
            scenario.onActivity { density = it.resources.displayMetrics.density }
            val threshold = ceil(340 * density).toInt()
            val inset = (20 * density).roundToInt()
            val gap = (12 * density).roundToInt()
            val stacked = scenario.configure(width = threshold - 1, density = density)
            val gallery = stacked.getValue(GALLERY)
            val spatial = stacked.getValue(SPATIAL)
            assertEquals(inset.toFloat(), gallery.left, 0f)
            assertEquals((threshold - 1 - inset).toFloat(), gallery.right, 0f)
            assertEquals(gallery.width, spatial.width, 0f)
            assertEquals(gallery.bottom + gap, spatial.top, 0f)

            val row = scenario.configure(width = threshold, density = density)
            val left = row.getValue(GALLERY)
            val right = row.getValue(SPATIAL)
            assertEquals(left.top, right.top, 0f)
            assertEquals(left.right + gap, right.left, 0f)
            assertEquals(inset.toFloat(), left.left, 0f)
            assertEquals((threshold - inset).toFloat(), right.right, 0f)
            assertEquals(((threshold - 2 * inset - gap) / 2).toFloat(), left.width, 0f)
        }
    }

    private fun home(): ActivityScenario<ShowcaseActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java)
        intent.putExtra(ShowcaseActivity.EXTRA_TV_MODE, false)
        return ActivityScenario.launch(intent)
    }

    private fun ActivityScenario<ShowcaseActivity>.walk() {
        val cards =
            listOf(
                "home:hero_atlas" to 1,
                GALLERY to 2,
                SPATIAL to 2,
                "home:topic_g1" to 4,
                "home:topic_g3" to 6,
                "home:topic_g5" to 8,
                STUDIO to 10,
            )
        for ((tag, index) in cards) {
            val before = reveal(tag, index)
            draw(stage = true) { it.click(tag) }
            val first = draw { it.click(BACK) }
            assertRestored(tag, before, first)
        }
    }

    private fun ActivityScenario<ShowcaseActivity>.configure(
        direction: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float = 1f,
        width: Int? = null,
        density: Float? = null,
    ): Map<String, Rect> =
        draw { root ->
            val scale = density ?: root.resources.displayMetrics.density
            if (width != null) {
                root.layoutParams =
                    root.layoutParams.apply {
                        this.width = width
                        height = (891 * scale).roundToInt()
                    }
            }
            root.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(scale, fontScale),
                    LocalLayoutDirection provides direction,
                ) {
                    ShowcaseAppRoot(tvConfigOverride = ShowcaseTvConfig.Phone)
                }
            }
        }

    private fun ActivityScenario<ShowcaseActivity>.reveal(
        tag: String,
        index: Int,
    ): Rect {
        val visible = draw()
        val cards =
            if (tag != STUDIO && visible[tag]?.isEmpty == false) {
                visible
            } else {
                draw { root ->
                    val key = SemanticsActions.ScrollToIndex
                    val scroll = root.nodes().mapNotNull { it.config.getOrNull(key)?.action }.single()
                    assertTrue("Scroll to $tag", scroll(index))
                }
            }
        return cards.getValue(tag).also { assertTrue("$tag is empty before navigation", !it.isEmpty) }
    }

    private fun ActivityScenario<ShowcaseActivity>.assertRestored(
        tag: String,
        expected: Rect,
        first: Map<String, Rect>,
    ) {
        assertEquals("$tag on first Home draw", expected, first[tag])
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertEquals("$tag after idle", expected, draw()[tag])
    }

    private fun ActivityScenario<ShowcaseActivity>.draw(
        stage: Boolean = false,
        action: (ComposeView) -> Unit = {},
    ): Map<String, Rect> {
        val frame = HomeDraw(stage)
        onActivity { activity ->
            val root = activity.root()
            frame.observe(root)
            action(root)
            root.postInvalidateOnAnimation()
        }
        return frame.await(this)
    }

    private fun ComposeView.click(tag: String) {
        val node = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
        assertTrue("Click $tag", checkNotNull(node.config[SemanticsActions.OnClick].action).invoke())
    }

    private fun ShowcaseActivity.root(): ComposeView = checkNotNull(findViewById(R.id.showcase_compose_root))

    private companion object {
        const val STUDIO = "home:topic_custom"
        const val GALLERY = "home:spotlight_gallery"
        const val SPATIAL = "home:spotlight_spatial"
        const val BACK = "stage:back"
    }

    // A later layout can repair an incorrect position. Keep the first draw without waiting for the card itself.
    private class HomeDraw(
        private val stage: Boolean = false,
    ) : ViewTreeObserver.OnDrawListener {
        private lateinit var root: ComposeView
        private val drawn = CountDownLatch(1)
        private var cards = emptyMap<String, Rect>()

        fun observe(view: ComposeView) {
            root = view
            root.viewTreeObserver.addOnDrawListener(this)
        }

        override fun onDraw() {
            // Compose may measure pending work in dispatchDraw. Read after this traversal and before queued frames.
            if (drawn.count != 0L) root.handler.postAtFrontOfQueue(::capture)
        }

        private fun capture() {
            if (drawn.count == 0L) return
            val nodes = root.nodes()
            if (nodes.any { it.config.getOrNull(SemanticsProperties.TestTag) == BACK } != stage) return
            cards =
                nodes
                    .mapNotNull { node ->
                        node.config.getOrNull(SemanticsProperties.TestTag)?.takeIf { it.startsWith("home:") }?.let {
                            // The system bars can move the Compose root when Android recreates the window.
                            it to node.boundsInWindow
                        }
                    }.toMap()
            drawn.countDown()
        }

        fun await(scenario: ActivityScenario<ShowcaseActivity>): Map<String, Rect> {
            try {
                assertTrue("No draw with stage=$stage", drawn.await(5, TimeUnit.SECONDS))
                return cards
            } finally {
                scenario.onActivity {
                    if (::root.isInitialized) root.viewTreeObserver.removeOnDrawListener(this)
                }
            }
        }
    }
}

private fun ComposeView.nodes(): List<SemanticsNode> =
    // Prefetch can measure rows with nonempty bounds before they are placed in the list.
    (getChildAt(0) as RootForTest)
        .semanticsOwner
        .getAllSemanticsNodes(mergingEnabled = false)
        .filter { it.layoutInfo.isPlaced }
