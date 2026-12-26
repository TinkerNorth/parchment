// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PairedHostTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val art = CollectionRows(4_294_967_300L)
    private val chapters = CollectionRows(1000L)
    private val model = mutableStateOf(Scene(art, chapters, 0.5))

    @Test
    fun theForegroundControlsTheBackgroundAndAnIdleHandoffChangeReprojectsIt() {
        activity.scenario.onActivity(::install)
        val first = model.value.awaitFrame()
        assertEquals(art.getItemId(0), first.shown)
        activity.scenario.onActivity(first::scroll)
        val before = show(Scene(art, chapters, 0.5))
        assertEquals(art.getItemId(0), before.shown)
        assertEquals(-30, before.edge)
        val after = show(Scene(art, chapters, 0.25))
        assertSame(before.stage, after.stage)
        assertSame(before.front, after.front)
        assertEquals(art.getItemId(1), after.shown)
        assertEquals(before.edge, after.edge)
    }

    @Test
    fun replacingOnlyArtworkPreservesReadingAndTeardownReleasesBothPlanes() {
        activity.scenario.onActivity(::install)
        val first = model.value.awaitFrame()
        activity.scenario.onActivity(first::scroll)
        val replacement = CollectionRows(8_589_934_600L)
        val next = show(Scene(replacement, chapters, 0.25))
        assertSame(first.stage, next.stage)
        assertEquals(-30, next.edge)
        assertEquals(replacement.getItemId(1), next.shown)
        assertEquals(0, art.observers)
        assertTrue(replacement.observers > 0)
        assertTrue(chapters.observers > 0)
        activity.scenario.onActivity(next::remove)
    }

    @Test
    fun reducedMotionKeepsTheCanvasPathWhenAPlaneIsRequestedAndThenReleased() {
        activity.scenario.onActivity(::install)
        val first = model.value.awaitFrame()
        val requested = show(Scene(art, chapters, 0.5, hardware = true))
        assertSame(first.stage, requested.stage)
        assertEquals(first.shown, requested.shown)
        activity.scenario.onActivity(requested::remove)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val scene = model.value
            ParchmentParallax(10L, scene.layers, rememberShelfStateStore())
            SideEffect(scene.committed::countDown)
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 80))
    }

    private fun show(scene: Scene): Scene {
        model.value = scene
        return scene.awaitFrame()
    }

    private fun Scene.awaitFrame(): Scene {
        assertTrue("Pair committed", committed.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(::observe)
        assertTrue("Both planes drew", drawn.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(::capture)
        return this
    }

    private class Scene(
        private val art: CollectionRows,
        private val chapters: CollectionRows,
        handoff: Double,
        hardware: Boolean = false,
    ) : ViewTreeObserver.OnPreDrawListener {
        private val options =
            ParallaxOptions
                .Builder()
                .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                .alignment(ParallaxOptions.Alignment.CENTER)
                .handoff(handoff)
                .build()
        val layers = ParallaxLayers(art, chapters, options, motionEnabled = false, hardwareBackgroundPlane = hardware)
        val committed = CountDownLatch(1)
        val drawn = CountDownLatch(1)
        lateinit var stage: ParallaxView
        lateinit var front: ListView<*>
        private lateinit var back: ListView<*>
        var shown = 0L
        var edge = 0

        fun observe(screen: ShelfConsumerActivity) {
            stage = screen.findViewById(R.id.parchment_compose_pair)
            back = stage.findViewById(R.id.parchment_compose_background)
            front = stage.findViewById(R.id.parchment_compose_foreground)
            stage.viewTreeObserver.addOnPreDrawListener(this)
            stage.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (stage.isLayoutRequested || back.isEmpty() || front.isEmpty()) {
                stage.postInvalidateOnAnimation()
                return true
            }
            stage.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
            return true
        }

        fun capture(screen: ShelfConsumerActivity) {
            assertSame(stage, screen.findViewById<View>(R.id.parchment_compose_pair))
            assertEquals(options, stage.options)
            assertSame(art, back.adapter)
            assertSame(chapters, front.adapter)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, back.importantForAccessibility)
            assertFalse(back.isFocusable)
            assertEquals(layers.hardwareBackgroundPlane, stage.isHardwareBackgroundPlaneEnabled)
            assertFalse(stage.isHardwareBackgroundPlaneActive)
            assertEquals(1, back.childCount)
            shown = back.getItemIdAtPosition(back.getPositionForView(back.getChildAt(0)))
            edge = front.getChildAt(0).top
        }

        fun scroll(screen: ShelfConsumerActivity) {
            assertSame(screen.window.decorView, stage.rootView)
            assertEquals(30, front.scrollByPixels(30))
        }

        fun remove(screen: ShelfConsumerActivity) {
            screen.setContentView(View(screen))
            assertFalse(stage.isHardwareBackgroundPlaneEnabled)
            assertSame(ParallaxOptions.DEFAULT, stage.options)
            assertNull(front.adapter)
            assertNull(back.adapter)
            assertEquals(0, art.observers)
            assertEquals(0, chapters.observers)
        }
    }
}
