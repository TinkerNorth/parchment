// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.BackReturnShapeCache
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.computeBackReturnGeometry
import mobi.parchment.compose.lazy.computeImageParallaxOffsetPx
import mobi.parchment.compose.lazy.computeImageParallaxScale
import mobi.parchment.compose.lazy.computeScrubberTickStep
import mobi.parchment.compose.lazy.internal.core.WorkloadHintTracker
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.resolveDepthBackdropTranslation
import mobi.parchment.compose.lazy.resolveParchmentFrameRateCategory
import mobi.parchment.compose.lazy.scrubberIndexForY
import mobi.parchment.widget.adapterview.WorkloadHintSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

public class NativeModifiersAndScrubberHardeningTest {
    @Test
    public fun sectionListBinarySearchMatchesBoundariesEmptySectionsAndThousandEntries() {
        val raw =
            List(1_000) { idx ->
                val start =
                    when {
                        idx == 0 -> -1
                        idx % 5 == 0 -> -1
                        // Duplicate populated starts at 501 and 502 (both start at 5000).
                        idx == 501 || idx == 502 -> 500 * 10
                        else -> idx * 10
                    }
                ParchmentSection(idx.toLong() + 1L, "S$idx", start)
            }
        val sections = ParchmentSectionList(raw)

        // Negative position returns -1; position before first populated section falls back to 0.
        assertEquals(-1, sections.indexForPosition(-1))
        assertEquals(0, sections.indexForPosition(0))
        assertEquals(0, sections.indexForPosition(9))

        // Exact hits and gaps across empty sections.
        assertEquals(1, sections.indexForPosition(10))
        assertEquals(1, sections.indexForPosition(19))
        assertEquals(4, sections.indexForPosition(40))
        assertEquals(4, sections.indexForPosition(55))
        assertEquals(6, sections.indexForPosition(60))

        // Duplicate populated starts resolve to the last matching section (matching linear semantics).
        assertEquals(502, sections.indexForPosition(5_000))
        assertEquals(502, sections.indexForPosition(5_029))
        assertEquals(503, sections.indexForPosition(5_030))

        // Far tail resolves to the last populated section (index 999).
        assertEquals(999, sections.indexForPosition(9_990))
        assertEquals(999, sections.indexForPosition(500_000))

        // Exhaustive check against linear oracle across sampled positions.
        for (pos in 0..10_050 step 37) {
            var expected = -1
            for (i in raw.indices) {
                val start = raw[i].firstPosition
                if (start >= 0 && start <= pos) expected = i
            }
            val oracle = if (expected >= 0) expected else 0
            assertEquals("Mismatch at position $pos", oracle, sections.indexForPosition(pos))
        }

        // All-empty section list returns 0 for nonnegative positions and -1 for negative.
        val allEmpty =
            ParchmentSectionList.of(
                ParchmentSection(1L, "E0", -1),
                ParchmentSection(2L, "E1", -1),
            )
        assertEquals(0, allEmpty.indexForPosition(0))
        assertEquals(0, allEmpty.indexForPosition(100))
        assertEquals(-1, allEmpty.indexForPosition(-1))

        // Truly empty list returns -1.
        assertEquals(-1, ParchmentSectionList(emptyList()).indexForPosition(0))
    }

    @Test
    public fun scrubberIndexForYAlignsThumbInsetAndInvertsReverseLayout() {
        // Rail height = 200px, thumbRadius = 20px -> drawable track spans [20f, 180f] (span = 160px).
        // 5 sections => tick centers at 20, 60, 100, 140, 180.
        assertEquals(0, scrubberIndexForY(y = 0f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))
        assertEquals(0, scrubberIndexForY(y = 20f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))
        assertEquals(1, scrubberIndexForY(y = 60f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))
        assertEquals(2, scrubberIndexForY(y = 100f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))
        assertEquals(3, scrubberIndexForY(y = 140f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))
        assertEquals(4, scrubberIndexForY(y = 180f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))
        assertEquals(4, scrubberIndexForY(y = 200f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f))

        // Reverse layout inverts top <-> bottom cleanly.
        assertEquals(
            4,
            scrubberIndexForY(y = 20f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f, reverseLayout = true),
        )
        assertEquals(
            3,
            scrubberIndexForY(y = 60f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f, reverseLayout = true),
        )
        assertEquals(
            2,
            scrubberIndexForY(y = 100f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f, reverseLayout = true),
        )
        assertEquals(
            1,
            scrubberIndexForY(y = 140f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f, reverseLayout = true),
        )
        assertEquals(
            0,
            scrubberIndexForY(y = 180f, heightPx = 200, sectionCount = 5, thumbRadiusPx = 20f, reverseLayout = true),
        )

        // Dense tick decimation enforces >= 3 * tickRadius vertical spacing.
        assertEquals(1, computeScrubberTickStep(sectionCount = 10, spanPx = 300f, tickRadiusPx = 4f))
        val denseStep = computeScrubberTickStep(sectionCount = 1_000, spanPx = 300f, tickRadiusPx = 4f)
        val drawnSpacing = denseStep * (300f / 999f)
        assertTrue("Decimated spacing $drawnSpacing must be >= 12px", drawnSpacing >= 12f)
        assertTrue("Expected decimation step > 1 for 1000 sections", denseStep > 1)
    }

    @Test
    public fun workloadHintTrackerResetsIdleAfterProgrammaticJumpAndFiltersSubFrameJitter() {
        var nowNanos = 1_000_000_000L // 1000ms
        val events = mutableListOf<WorkloadHintSink.Reason>()
        val sink = WorkloadHintSink { _, _, reason -> events.add(reason) }
        val tracker =
            WorkloadHintTracker(
                sink = sink,
                flingVelocityThresholdPxPerSec = 1_500f,
                clockMs = { nowNanos / 1_000_000L },
            )

        // 1. Programmatic jump emits PROGRAMMATIC_JUMP and resets isIdle = true so a subsequent
        // post-dwell/post-cooldown touch down still fires TOUCH_DOWN without needing an extra onIdle().
        assertTrue(tracker.onProgrammaticJump(400L))
        assertEquals(listOf(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP), events)

        nowNanos += 300_000_000L // +300ms (>= 100ms dwell & >= 250ms cooldown)
        assertTrue(
            "Touch down after programmatic jump + idle dwell must fire TOUCH_DOWN",
            tracker.onTouchDown(),
        )
        assertEquals(
            listOf(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP, WorkloadHintSink.Reason.TOUCH_DOWN),
            events,
        )

        // 2. Advance past cooldown; 1ms 2px jitter (2000 px/s instantaneously) MUST NOT emit FLING_START
        // because the monotonic velocity window requires >= 16ms.
        nowNanos += 300_000_000L
        assertFalse(tracker.onScrollSample(offsetPx = 0L, nowNanos = nowNanos))
        nowNanos += 1_000_000L // +1ms
        assertFalse("1ms 2px jitter must not trigger false FLING_START", tracker.onScrollSample(2L, nowNanos))
        nowNanos += 1_000_000L // +2ms total
        assertFalse(tracker.onScrollSample(4L, nowNanos))
        nowNanos += 14_000_000L // +16ms total, 6px total => 375 px/s (< 1500 px/s)
        assertFalse(tracker.onScrollSample(6L, nowNanos))
        assertEquals(2, events.size)

        // 3. Genuine fast scroll over >= 16ms window (40px in 16ms = 2500 px/s >= 1500 px/s) emits FLING_START.
        nowNanos += 8_000_000L // +8ms mid-window
        assertFalse(tracker.onScrollSample(26L, nowNanos))
        nowNanos += 8_000_000L // +16ms window completion, delta = 40px => 2500 px/s
        assertTrue(tracker.onScrollSample(46L, nowNanos))
        assertEquals(
            listOf(
                WorkloadHintSink.Reason.PROGRAMMATIC_JUMP,
                WorkloadHintSink.Reason.TOUCH_DOWN,
                WorkloadHintSink.Reason.FLING_START,
            ),
            events,
        )

        // 4. Zero-delta programmatic jump is a no-op.
        nowNanos += 300_000_000L
        assertFalse(tracker.onProgrammaticJump(0L))
        assertEquals(3, events.size)
    }

    @Test
    public fun imageParallaxScaleGuaranteesZeroExposedEdgeGapsAndReducedMotionIdentity() {
        val extentPx = 240
        val maxTravelPx = 48f
        val scale = computeImageParallaxScale(extentPx, maxTravelPx, reducedMotion = false)
        assertEquals((240f + 96f) / 240f, scale, 0.0001f)

        // Scaled content centered at extent/2 spans [half - scale*half, half + scale*half].
        val half = extentPx * 0.5f
        val scaledHalf = half * scale
        val topAtMaxPositiveShift = (half - scaledHalf) + maxTravelPx
        val bottomAtMaxNegativeShift = (half + scaledHalf) - maxTravelPx
        assertTrue(
            "Top edge must cover 0f at +maxTravelPx, got $topAtMaxPositiveShift",
            topAtMaxPositiveShift <= 0.001f,
        )
        assertTrue(
            "Bottom edge must cover $extentPx at -maxTravelPx, got $bottomAtMaxNegativeShift",
            bottomAtMaxNegativeShift >= extentPx - 0.001f,
        )

        // Reduced motion, zero travel, and degenerate extent snap cleanly to scale = 1f and offset = 0f.
        assertEquals(1f, computeImageParallaxScale(extentPx, maxTravelPx, reducedMotion = true), 0.0001f)
        val reducedOffset =
            computeImageParallaxOffsetPx(
                centerDistancePx = 500f,
                speed = 0.8f,
                maxTravelPx = maxTravelPx,
                reducedMotion = true,
            )
        assertEquals(0f, reducedOffset, 0.0001f)
        assertEquals(1f, computeImageParallaxScale(extentPx, maxTravelPx = 0f, reducedMotion = false), 0.0001f)
        assertEquals(
            1f,
            computeImageParallaxScale(extentPx = 0, maxTravelPx = maxTravelPx, reducedMotion = false),
            0.0001f,
        )
    }

    @Test
    public fun backReturnGeometryHandlesReducedMotionCommitAndCachesRoundedShape() {
        val targetRect = Rect(left = 40f, top = 80f, right = 140f, bottom = 180f)
        val sourceSize = IntSize(400, 800)

        // Under reduced motion, progress in (0, 1) holds full identity without motion...
        val reducedMid =
            computeBackReturnGeometry(
                progress = 0.6f,
                sourceSize = sourceSize,
                targetRect = targetRect,
                maxCornerRadiusPx = 24f,
                reducedMotion = true,
            )
        assertEquals(1f, reducedMid.scaleX, 0.0001f)
        assertEquals(1f, reducedMid.scaleY, 0.0001f)
        assertEquals(0f, reducedMid.translationX, 0.0001f)
        assertEquals(0f, reducedMid.translationY, 0.0001f)
        assertEquals(0f, reducedMid.cornerRadiusPx, 0.0001f)
        assertEquals(1f, reducedMid.alpha, 0.0001f)

        // ...and commit (progress == 1f) cuts cleanly to alpha = 0f at identity scale/translation
        // without flashing a shrunk thumbnail at targetRect.
        val reducedCommit =
            computeBackReturnGeometry(
                progress = 1f,
                sourceSize = sourceSize,
                targetRect = targetRect,
                maxCornerRadiusPx = 24f,
                reducedMotion = true,
            )
        assertEquals(1f, reducedCommit.scaleX, 0.0001f)
        assertEquals(1f, reducedCommit.scaleY, 0.0001f)
        assertEquals(0f, reducedCommit.translationX, 0.0001f)
        assertEquals(0f, reducedCommit.translationY, 0.0001f)
        assertEquals(0f, reducedCommit.cornerRadiusPx, 0.0001f)
        assertEquals(0f, reducedCommit.alpha, 0.0001f)

        // Shape cache avoids allocating a new RoundedCornerShape when radius is unchanged or within quantization.
        val cache = BackReturnShapeCache()
        assertNull(cache.shapeFor(0f))
        assertNull(cache.shapeFor(-5f))
        val first = cache.shapeFor(12f)
        assertNotNull(first)
        assertSame(first, cache.shapeFor(12f))
        assertSame(first, cache.shapeFor(12.1f))
        val larger = cache.shapeFor(20f)
        assertNotNull(larger)
        assertNotSame(first, larger)
    }

    @Test
    public fun depthBackdropHonorsReverseLayoutAndRtlSignAndFrameRateDefersStateReads() {
        // Depth backdrop sign verification.
        assertEquals(
            -40f,
            resolveDepthBackdropTranslation(40f, Orientation.Vertical, false, LayoutDirection.Ltr),
            0.001f,
        )
        assertEquals(
            40f,
            resolveDepthBackdropTranslation(40f, Orientation.Vertical, true, LayoutDirection.Ltr),
            0.001f,
        )
        assertEquals(
            -40f,
            resolveDepthBackdropTranslation(40f, Orientation.Horizontal, false, LayoutDirection.Ltr),
            0.001f,
        )
        assertEquals(
            40f,
            resolveDepthBackdropTranslation(40f, Orientation.Horizontal, false, LayoutDirection.Rtl),
            0.001f,
        )
        assertEquals(
            40f,
            resolveDepthBackdropTranslation(40f, Orientation.Horizontal, true, LayoutDirection.Ltr),
            0.001f,
        )
        assertEquals(
            -40f,
            resolveDepthBackdropTranslation(40f, Orientation.Horizontal, true, LayoutDirection.Rtl),
            0.001f,
        )

        // Building the modifier must defer scroll reads until node observation.
        val state = ParchmentState()
        var modifierCreationReads = 0
        val modifier =
            Snapshot.observe(readObserver = { modifierCreationReads++ }) {
                Modifier.parchmentFrameRate(state, enabled = true)
            }
        assertNotNull(modifier)
        assertEquals(
            "parchmentFrameRate must defer reading isScrollInProgress until node observation",
            0,
            modifierCreationReads,
        )

        // Direct category helper still observes state.isScrollInProgress when invoked explicitly.
        val directHelperReads = ArrayList<Any>()
        val category =
            Snapshot.observe(readObserver = { directHelperReads += it }) {
                resolveParchmentFrameRateCategory(state, enabled = true)
            }
        assertNotNull(category)
        assertTrue("resolveParchmentFrameRateCategory should read scroll state", directHelperReads.isNotEmpty())
    }
}
