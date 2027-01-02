// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.os.Looper
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ItemAnimationPlacement
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.SemanticsCore
import mobi.parchment.compose.lazy.internal.core.SemanticsCore.parchmentSemanticsOnly
import mobi.parchment.compose.lazy.internal.core.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.testing.TestFixedPlaceable
import mobi.parchment.compose.lazy.testing.TestMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.StableIdLookup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ItemAnimatorAndSemanticsCoreBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private class FakeLookup(
        private val keys: LongArray,
    ) : StableIdLookup {
        override fun positionForStableId(stableId: Long): Int = keys.indexOf(stableId)
    }

    private class FakeSemanticsSurface(
        override val scrollHostState: ParchmentState,
        override var orientation: Orientation = Orientation.Vertical,
        override var reverseLayout: Boolean = false,
        override var isCircular: Boolean = false,
        override var circularPeriod: Long = 0L,
        override var viewportExtent: Int = 300,
    ) : ParchmentSemantics {
        override val lineCount: Int = 10
        override val breadthUnits: Int = 1
        override val scrollOffset: Long
            get() = scrollHostState.scrollOffsetPixels
        override val maxScrollOffset: Long
            get() = scrollHostState.scrollEngine.maximum

        override fun indexForKey(key: Any): Int = (key as? Long)?.toInt() ?: -1

        override fun scrollToIndex(position: Int): Boolean = position in 0 until lineCount
    }

    @Test
    public fun itemAnimatorCoversEntryFadePlacementDisappearingReappearanceAndRebasePages() {
        lateinit var gfx: GraphicsContext
        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                gfx = LocalGraphicsContext.current
                Box(Modifier.fillMaxSize())
            },
        ) { _ ->
            val clock = BroadcastFrameClock()
            val animScope = CoroutineScope(SupervisorJob() + clock)
            try {
                val animator = ParchmentItemAnimator(animScope, gfx)
                val fullSpec = ParchmentItemAnimationSpec(tween(100), tween(100), tween(100))
                val noFadeOutSpec = ParchmentItemAnimationSpec(tween(100), tween(100), null)
                val snap1 = FakeLookup(longArrayOf(1L, 2L, 3L))

                // 1. No tracked spec fast path.
                animator.frame.reset(snap1, disabled = false, active = false)
                animator.frame.record(1L, IntOffset(0, 0), IntSize(100, 50), null)
                animator.frame.prepare(animator, IntOffset.Zero)
                assertFalse(animator.hasActiveAnimations)

                // 2. Initial tracked frame registers items 1 & 2 (with fadeOut layer) and item 3 (without fadeOut).
                animator.frame.reset(snap1, disabled = false, active = true)
                animator.frame.record(1L, IntOffset(0, 0), IntSize(100, 50), fullSpec)
                animator.frame.record(2L, IntOffset(0, 50), IntSize(100, 50), fullSpec)
                animator.frame.record(3L, IntOffset(0, 100), IntSize(100, 50), noFadeOutSpec)
                animator.frame.prepare(animator, IntOffset.Zero, pageStride = 100)
                assertTrue(animator.hasActiveAnimations)

                // 3. Reorder 1 & 2, add 4 (fadeIn), remove 2 (fadeOut), resize pageStride (rebasePages).
                val snap2 = FakeLookup(longArrayOf(1L, 3L, 4L))
                animator.frame.reset(snap2, disabled = false, active = true)
                animator.frame.record(1L, IntOffset(0, 60), IntSize(100, 50), fullSpec)
                animator.frame.record(3L, IntOffset(0, 0), IntSize(100, 50), fullSpec) // acquires layer
                animator.frame.record(4L, IntOffset(0, 120), IntSize(100, 50), fullSpec) // fade-in
                animator.frame.prepare(animator, IntOffset(0, 10), pageStride = 120)
                assertNotNull(animator.lastRemovedStartOffset)

                // Draw disappearing item 2 onto a real AndroidCanvas.
                val bmp = createBitmap(200, 200)
                val canvas = Canvas(bmp.asImageBitmap())
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(200f, 200f)) {
                    val contentScope =
                        object : ContentDrawScope, DrawScope by this {
                            override fun drawContent() = Unit
                        }
                    animator.drawDisappearing(contentScope)
                }

                // Interrupt placement on item 1 while placement is still pending + reappearance of disappearing item 2!
                val snap3 = FakeLookup(longArrayOf(1L, 2L, 3L, 4L))
                animator.frame.reset(snap3, disabled = false, active = true)
                animator.frame.record(1L, IntOffset(0, 80), IntSize(100, 50), fullSpec)
                animator.frame.record(2L, IntOffset(0, 140), IntSize(100, 50), noFadeOutSpec)
                animator.frame.record(3L, IntOffset(0, 0), IntSize(100, 50), null) // spec removed -> clears active slot
                animator.frame.prepare(animator, IntOffset.Zero, pageStride = 120)

                // Step animation clock frames so fadeIn & placement animatables advance.
                verifyAnimatorPlacementAndReset(animator, clock, snap3)
            } finally {
                animScope.cancel()
            }
        }
    }

    private fun verifyAnimatorPlacementAndReset(
        animator: ParchmentItemAnimator,
        clock: BroadcastFrameClock,
        snap3: FakeLookup,
    ) {
        runBlocking {
            clock.sendFrame(16_000_000L)
            yield()
            clock.sendFrame(64_000_000L)
            yield()
        }
        val placed1 = animator.placementFor(1L, IntOffset(0, 80))
        assertNotNull(placed1)

        // Exercise LayoutPlacementCore.placeAnimatedItems (with active animations, layer, partial alpha, extras).
        val measureScope = TestMeasureScope()
        val primary = TestFixedPlaceable(100, 50)
        val extra = TestFixedPlaceable(20, 20)
        measureScope
            .layout(200, 200) {
                LayoutPlacementCore.placeAnimatedItems(
                    this,
                    listOf(MeasuredTilePlacement(1L, primary, IntOffset(0, 80), listOf(extra))),
                    animator,
                )
                val halfAlpha = ItemAnimationPlacement(IntOffset.Zero, 0.5f, null)
                val fullAlpha = ItemAnimationPlacement(IntOffset.Zero, 1f, null)
                LayoutPlacementCore.placeSingleAnimated(this, primary, halfAlpha, 1f)
                LayoutPlacementCore.placeSingleAnimated(this, primary, fullAlpha, 1f)
                LayoutPlacementCore.placeExtraAnimated(this, extra, halfAlpha, 1f)
                LayoutPlacementCore.placeExtraAnimated(this, extra, fullAlpha, 1f)
            }.placeChildren()

        // Remove item 1 while STILL present in snapshot (offscreen scroll -> releases layer without fadeOut).
        animator.frame.reset(snap3, disabled = false, active = true)
        animator.frame.prepare(animator, IntOffset.Zero)

        // Animations disabled -> releases all remaining state.
        animator.frame.reset(snap3, disabled = true, active = false)
        animator.frame.prepare(animator, IntOffset.Zero)
        assertFalse(animator.hasActiveAnimations)

        // Second disabled frame when already empty -> skips releaseAll branch cleanly.
        animator.frame.reset(snap3, disabled = true, active = false)
        animator.frame.prepare(animator, IntOffset.Zero)
        assertFalse(animator.hasActiveAnimations)

        // Direct prepareFrame with empty entries and pageScale != 1.0 exercises rebasePages early exit.
        val ctx = AnimationFrameContext().apply { reset(snap3, disabled = false, active = true) }
        animator.prepareFrame(emptyList<VisibleItemAnimationInput>(), ctx, pageScale = 1.5)
        animator.releaseAll()
    }

    @Test
    public fun semanticsCoreAndElementCoverCircularPeriodsScrollActionsAndUpdates() {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(1_000L)

        val surface = FakeSemanticsSurface(state)
        // resolveCircularSemanticsPeriod: explicit > 0, maxOffset == 0, 0 < maxOffset < cycles, maxOffset >= cycles.
        surface.circularPeriod = 250L
        assertEquals(250L, SemanticsCore.resolveCircularSemanticsPeriod(surface))
        surface.circularPeriod = 0L
        assertEquals(1_000L, SemanticsCore.resolveCircularSemanticsPeriod(surface))
        state.scrollEngine.updateBounds(0L)
        assertEquals(0L, SemanticsCore.resolveCircularSemanticsPeriod(surface))
        val zeroPeriodRange = SemanticsCore.createScrollAxisRange(surface, LayoutDirection.Ltr, isCircular = true)
        assertEquals(0f, zeroPeriodRange.value(), 0f)
        assertEquals(0f, zeroPeriodRange.maxValue(), 0f)

        state.scrollEngine.updateBounds(100_000L)
        assertTrue(SemanticsCore.resolveCircularSemanticsPeriod(surface) > 0L)
        val nonZeroRange = SemanticsCore.createScrollAxisRange(surface, LayoutDirection.Ltr, isCircular = true)
        assertTrue(nonZeroRange.maxValue() > 0f)

        // scrollSurfaceByDelta & scrollSurfaceByOffset: vertical, horizontal, RTL, reverse, zero, NaN.
        assertFalse(SemanticsCore.scrollSurfaceByDelta(surface, 0f, 0f))
        assertFalse(SemanticsCore.scrollSurfaceByDelta(surface, 0f, Float.NaN))
        assertTrue(SemanticsCore.scrollSurfaceByDelta(surface, 0f, 40f))
        surface.reverseLayout = true
        assertTrue(SemanticsCore.scrollSurfaceByDelta(surface, 0f, -20f))

        surface.orientation = Orientation.Horizontal
        surface.reverseLayout = false
        assertTrue(SemanticsCore.scrollSurfaceByDelta(surface, 30f, 0f, LayoutDirection.Ltr))
        assertTrue(SemanticsCore.scrollSurfaceByDelta(surface, -15f, 0f, LayoutDirection.Rtl))

        runBlocking {
            assertEquals(Offset.Zero, SemanticsCore.scrollSurfaceByOffset(surface, Offset.Zero))
            assertEquals(Offset.Zero, SemanticsCore.scrollSurfaceByOffset(surface, Offset(Float.NaN, 0f)))
            val movedH = SemanticsCore.scrollSurfaceByOffset(surface, Offset(25f, 0f), LayoutDirection.Ltr)
            assertTrue(movedH.x != 0f)
            val movedRtl = SemanticsCore.scrollSurfaceByOffset(surface, Offset(-10f, 0f), LayoutDirection.Rtl)
            assertTrue(movedRtl.x != 0f)

            surface.orientation = Orientation.Vertical
            surface.reverseLayout = true
            val movedV = SemanticsCore.scrollSurfaceByOffset(surface, Offset(0f, -10f))
            assertTrue(movedV.y != 0f)
        }

        // Mounted ParchmentSemanticsElement updates across orientation/reverse/circular/direction/surface changes.
        verifyMountedSemanticsElementUpdates(surface)
    }

    private fun verifyMountedSemanticsElementUpdates(surface: FakeSemanticsSurface) {
        val surfaceB = FakeSemanticsSurface(ParchmentState(), Orientation.Horizontal, true, true)
        var activeSurface by mutableStateOf<ParchmentSemantics>(surface)
        var explicitDir by mutableStateOf<LayoutDirection?>(null)
        var explicitCirc by mutableStateOf<Boolean?>(null)

        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .parchmentSemanticsOnly(activeSurface, explicitDir, explicitCirc),
                )
            },
        ) { host ->
            explicitDir = LayoutDirection.Rtl
            host.stepFrames(1)
            explicitCirc = true
            host.stepFrames(1)
            activeSurface = surfaceB
            host.stepFrames(1)
            explicitDir = null
            explicitCirc = null
            host.stepFrames(1)
        }

        // Exercise ParchmentSemanticsNode.applySemantics lambdas (scrollBy & scrollByOffset) directly when unattached.
        val node =
            mobi.parchment.compose.lazy.internal.core
                .ParchmentSemanticsNode(surface, LayoutDirection.Ltr, false)
        val config = SemanticsConfiguration()
        with(node) { (config as SemanticsPropertyReceiver).applySemantics() }
        val scrollByAction = config[SemanticsActions.ScrollBy].action
        assertNotNull(scrollByAction)
        assertFalse(checkNotNull(scrollByAction).invoke(0f, 0f))
        val scrollByOffsetAction = config[SemanticsActions.ScrollByOffset]
        runBlocking {
            assertEquals(Offset.Zero, scrollByOffsetAction.invoke(Offset.Zero))
        }
    }
}
