// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.advanceDrag
import mobi.parchment.compose.lazy.testing.TestNoopRemeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

public class ParchmentGestureDragOffsetTest {
    @Test
    public fun dragOffsetPxIsZeroWhenIdleInBothOrientations() {
        val state = ParchmentState()
        val gestures = ParchmentItemGestureState(state)

        state.applyMeasureResult(verticalLayoutInfo(), 0, 0, null)
        assertEquals(0f, gestures.dragOffsetPx, 0f)

        state.applyMeasureResult(horizontalLayoutInfo(), 0, 0, null)
        assertEquals(0f, gestures.dragOffsetPx, 0f)
    }

    @Test
    public fun dragOffsetPxTracksMainAxisAndIgnoresCrossAxisInBothOrientations() {
        val verticalState = ParchmentState()
        verticalState.applyMeasureResult(verticalLayoutInfo(), 0, 0, null)
        val verticalGestures = ParchmentItemGestureState(verticalState)
        verticalGestures.beginDrag(key = 100L)
        verticalGestures.advanceDrag2D(key = 100L, deltaX = 35f, deltaY = 24f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(35f, verticalGestures.dragOffsetX, 0f)
        assertEquals(24f, verticalGestures.dragOffsetY, 0f)
        assertEquals(24f, verticalGestures.dragOffsetPx, 0f)
        verticalGestures.advanceDrag(key = 100L, deltaPx = -42.5f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(-18.5f, verticalGestures.dragOffsetPx, 0f)

        val horizontalState = ParchmentState()
        horizontalState.applyMeasureResult(horizontalLayoutInfo(), 0, 0, null)
        val horizontalGestures = ParchmentItemGestureState(horizontalState)
        horizontalGestures.beginDrag(key = 100L)
        horizontalGestures.advanceDrag2D(key = 100L, deltaX = 31f, deltaY = 47f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(31f, horizontalGestures.dragOffsetX, 0f)
        assertEquals(47f, horizontalGestures.dragOffsetY, 0f)
        assertEquals(31f, horizontalGestures.dragOffsetPx, 0f)
        horizontalGestures.advanceDrag(key = 100L, deltaPx = -50f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(-19f, horizontalGestures.dragOffsetPx, 0f)
    }

    @Test
    public fun dragOffsetPxFollowsOrientationSwitchAndInvalidatesSnapshotReadersSelectively() {
        val state = ParchmentState()
        state.applyMeasureResult(verticalLayoutInfo(), 0, 0, null)
        val gestures = ParchmentItemGestureState(state)
        gestures.beginDrag(key = 100L)

        val observer = SnapshotStateObserver { it() }
        var invalidations = 0
        val onChange: (ParchmentItemGestureState) -> Unit = { invalidations++ }
        observer.start()
        try {
            fun readOffset(): Float {
                var value = Float.NaN
                observer.observeReads(gestures, onChange) { value = gestures.dragOffsetPx }
                return value
            }

            assertEquals(0f, readOffset(), 0f)
            // Pure cross-axis drag (X in a vertical list) does not invalidate dragOffsetPx readers.
            Snapshot.withMutableSnapshot {
                gestures.advanceDrag2D(key = 100L, deltaX = 28f, deltaY = 0f, autoScrollZonePx = 0f, onMove = null)
            }
            assertEquals(0, invalidations)
            assertEquals(0f, readOffset(), 0f)

            // Main-axis drag (Y in a vertical list) invalidates dragOffsetPx readers.
            Snapshot.withMutableSnapshot {
                gestures.advanceDrag2D(key = 100L, deltaX = 0f, deltaY = 14f, autoScrollZonePx = 0f, onMove = null)
            }
            assertEquals(1, invalidations)
            assertEquals(14f, readOffset(), 0f)

            // Switching orientation dynamically exposes the horizontal offset via dragOffsetPx.
            Snapshot.withMutableSnapshot {
                state.applyMeasureResult(horizontalLayoutInfo(), 0, 0, null)
            }
            assertEquals(2, invalidations)
            assertEquals(28f, readOffset(), 0f)
        } finally {
            observer.stop()
        }
    }

    @Test
    public fun dragOffsetPxReflectsAutoScrollAndResetsOnSwapEndAndDisappearance() {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(TestNoopRemeasurement())
        state.scrollEngine.updateBounds(2_000L)
        state.applyMeasureResult(verticalLayoutInfo(), 0, 0, null)

        val gestures = ParchmentItemGestureState(state)
        gestures.activeMaxAutoScrollSpeedPxPerSec = 1_000f
        gestures.beginDrag(key = 300L, autoScrollZonePx = 60f)
        gestures.advanceDrag2D(key = 300L, deltaX = 12f, deltaY = 20f, autoScrollZonePx = 60f, onMove = null)
        assertEquals(20f, gestures.dragOffsetPx, 0.01f)

        val scrolled = gestures.stepDragAutoScroll(deltaNanos = 16_000_000L)
        assertTrue(scrolled > 0f)
        assertEquals(20f + scrolled, gestures.dragOffsetPx, 0.05f)

        // Crossing into a neighbor triggers onMove and resets dragOffsetPx to 0f.
        var swapped = -1 to -1
        gestures.advanceDrag2D(key = 300L, deltaX = 0f, deltaY = -120f, autoScrollZonePx = 0f) { from, to ->
            swapped = from to to
        }
        assertEquals(2 to 1, swapped)
        assertEquals(0f, gestures.dragOffsetPx, 0f)

        // endDrag resets active drag translation.
        gestures.advanceDrag2D(key = 300L, deltaX = 5f, deltaY = 15f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(15f, gestures.dragOffsetPx, 0f)
        gestures.endDrag(key = 300L)
        assertNull(gestures.activeDragKey)
        assertEquals(0f, gestures.dragOffsetPx, 0f)

        // Dragged key disappearing from visibleItemsInfo clears drag state and resets dragOffsetPx.
        gestures.beginDrag(key = 300L)
        gestures.advanceDrag2D(key = 300L, deltaX = 4f, deltaY = 11f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(11f, gestures.dragOffsetPx, 0f)
        val withoutKey300 =
            ParchmentLayoutInfo(
                visibleItemsInfo = verticalLayoutInfo().visibleItemsInfo.filter { it.key != 300L },
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 2,
                viewportSize = IntSize(200, 300),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(withoutKey300, 0, 0, null)
        gestures.advanceDrag2D(key = 300L, deltaX = 0f, deltaY = 5f, autoScrollZonePx = 0f, onMove = null)
        assertNull(gestures.activeDragKey)
        assertEquals(0f, gestures.dragOffsetPx, 0f)
    }

    @Test
    public fun dragOffsetPxIgnoresNonFiniteDeltasAndMismatchedKeys() {
        val state = ParchmentState()
        state.applyMeasureResult(verticalLayoutInfo(), 0, 0, null)
        val gestures = ParchmentItemGestureState(state)
        gestures.beginDrag(key = 100L)
        gestures.advanceDrag2D(key = 100L, deltaX = 3f, deltaY = 17f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(17f, gestures.dragOffsetPx, 0f)

        gestures.advanceDrag2D(key = 100L, deltaX = 0f, deltaY = Float.NaN, autoScrollZonePx = 0f, onMove = null)
        gestures.advanceDrag2D(
            key = 100L,
            deltaX = 0f,
            deltaY = Float.POSITIVE_INFINITY,
            autoScrollZonePx = 0f,
            onMove = null,
        )
        gestures.advanceDrag2D(
            key = 100L,
            deltaX = Float.NEGATIVE_INFINITY,
            deltaY = 5f,
            autoScrollZonePx = 0f,
            onMove = null,
        )
        gestures.advanceDrag2D(key = 200L, deltaX = 0f, deltaY = 25f, autoScrollZonePx = 0f, onMove = null)
        assertEquals(17f, gestures.dragOffsetPx, 0f)
    }

    private fun verticalLayoutInfo(): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo =
                listOf(
                    ParchmentItemInfo(0, 100L, IntOffset(0, 0), IntSize(200, 100)),
                    ParchmentItemInfo(1, 200L, IntOffset(0, 100), IntSize(200, 100)),
                    ParchmentItemInfo(2, 300L, IntOffset(0, 200), IntSize(200, 100)),
                ),
            viewportStartOffset = 0L,
            viewportEndOffset = 300L,
            totalItemsCount = 10,
            viewportSize = IntSize(200, 300),
            orientation = Orientation.Vertical,
        )

    private fun horizontalLayoutInfo(): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo =
                listOf(
                    ParchmentItemInfo(0, 100L, IntOffset(0, 0), IntSize(100, 200)),
                    ParchmentItemInfo(1, 200L, IntOffset(100, 0), IntSize(100, 200)),
                    ParchmentItemInfo(2, 300L, IntOffset(200, 0), IntSize(100, 200)),
                ),
            viewportStartOffset = 0L,
            viewportEndOffset = 300L,
            totalItemsCount = 10,
            viewportSize = IntSize(300, 200),
            orientation = Orientation.Horizontal,
        )
}
