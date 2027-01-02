// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.internal.layout.queryPatternVisibleTiles
import mobi.parchment.compose.lazy.internal.layout.tileConstraints
import mobi.parchment.compose.lazy.motion.AnimationFrameContext
import mobi.parchment.engine.PatternViewportEngine
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

public class ParchmentPatternBridgeAndAnimatorTest {
    @Test
    public fun parchmentPatternUsesValueEqualityAndValidatesNonEmptyDefinitions() {
        val first =
            ParchmentPattern.vertical(
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 2),
                    GridPatternItemDefinition(0, 2, 1, 1),
                    GridPatternItemDefinition(1, 2, 1, 1),
                ),
            )
        val second =
            ParchmentPattern.vertical(
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 2),
                    GridPatternItemDefinition(0, 2, 1, 1),
                    GridPatternItemDefinition(1, 2, 1, 1),
                ),
            )
        val horizontal =
            ParchmentPattern.horizontal(
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 2),
                    GridPatternItemDefinition(0, 2, 1, 1),
                    GridPatternItemDefinition(1, 2, 1, 1),
                ),
            )

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertEquals(3, first.capacity)
        assertNotEquals(first, horizontal)
        assertEquals(Orientation.Horizontal, horizontal.orientation)

        try {
            ParchmentPattern.vertical(emptyList())
            fail("Expected empty pattern to fail")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    public fun viewportSurfaceHandlesSparseVertical262144TilesAndAdjacentSearch() {
        val pattern =
            ParchmentPattern.vertical(
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                    GridPatternItemDefinition(2, 0, 1, 1),
                    GridPatternItemDefinition(2, 1, 1, 1),
                ),
            )
        val sparseCount = 262_144
        val surface = PatternViewportEngine.forChapters(pattern.template, null, sparseCount, 200, 0, 1f)

        val deepOffset = surface.scrollForTile(sparseCount - 1, 0, 400)
        assertTrue(deepOffset > 10_000_000L)
        val visibleDeep = queryPatternVisibleTiles(surface, deepOffset, 400)
        assertTrue(visibleDeep.isNotEmpty())
        assertTrue(visibleDeep.any { it.position == sparseCount - 1 })

        // Row 1 is a blank gap between row 0 [0, 100) and row 2 [200, 300).
        val nextEdge = surface.adjacentEdge(100L, true)
        assertEquals(200L, nextEdge)
        val prevEdge = surface.adjacentEdge(200L, false)
        assertEquals(99L, prevEdge)

        val constraints = surface.tileConstraints(0)
        assertNotNull(constraints)
        assertEquals(100, constraints!!.maxWidth)
        assertEquals(100, constraints.maxHeight)
        assertNull(surface.tileConstraints(-1))
        assertNull(surface.tileConstraints(sparseCount))
    }

    @Test
    public fun viewportSurfaceSupportsHorizontalOrientation() {
        val pattern =
            ParchmentPattern.horizontal(
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                    GridPatternItemDefinition(1, 1, 1, 1),
                ),
            )
        val surface = PatternViewportEngine.forChapters(pattern.template, null, 12, 200, 0, 1f)
        assertTrue(surface.totalLength() > 0L)

        val visible = queryPatternVisibleTiles(surface, 0L, 250)
        assertTrue(visible.size >= 3)
        assertEquals(0, visible[0].position)
        assertEquals(0, visible[0].mainEdge)
        assertEquals(0, visible[0].crossEdge)
        assertEquals(100, visible[0].width)
        assertEquals(200, visible[0].height)
    }

    @Test
    public fun itemAnimatorSuppressesPlacementOnPureScrollAndSnapsUnderInspectionMode() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            val spec =
                ParchmentItemAnimationSpec(
                    fadeInSpec = tween(durationMillis = 150),
                    placementSpec = tween(durationMillis = 150),
                    fadeOutSpec = tween(durationMillis = 150),
                )

            // Frame 1 at scrollOffset = 0: item 10 at y = 100.
            animator.prepareFrame(
                entries = listOf(VisibleItemAnimationInput(10L, IntOffset(0, 100), IntSize(100, 100), spec)),
                frame = AnimationFrameContext(0L, IntOffset.Zero, animationsDisabled = false) { true },
            )
            assertEquals(IntOffset(0, 100), animator.placementFor(10L, IntOffset(0, 100)).offset)

            // Frame 2 pure scroll +40px -> item shifts by -40px to y = 60. Zero placement delta!
            animator.prepareFrame(
                entries = listOf(VisibleItemAnimationInput(10L, IntOffset(0, 60), IntSize(100, 100), spec)),
                frame = AnimationFrameContext(40L, IntOffset(0, -40), animationsDisabled = false) { true },
            )
            assertEquals(IntOffset(0, 60), animator.placementFor(10L, IntOffset(0, 60)).offset)

            // Frame 3 under inspection mode: reorder jump snaps immediately with zero residual delta.
            animator.prepareFrame(
                entries = listOf(VisibleItemAnimationInput(10L, IntOffset(0, 260), IntSize(100, 100), spec)),
                frame = AnimationFrameContext(40L, IntOffset.Zero, animationsDisabled = true) { true },
            )
            val snapped = animator.placementFor(10L, IntOffset(0, 260))
            assertEquals(IntOffset(0, 260), snapped.offset)
            assertEquals(1f, snapped.alpha, 1e-5f)

            animator.releaseAll()
        } finally {
            scope.cancel()
        }
    }
}
