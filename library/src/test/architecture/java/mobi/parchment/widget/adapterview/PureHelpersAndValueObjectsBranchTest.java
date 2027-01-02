// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PureHelpersAndValueObjectsBranchTest {

    @Test
    public void snapAlignmentCoversForHingeGuardsEqualsHashCodeAndStartZeroSize() {
        // forHinge: invalid dimensions, horizontal hinge with topHeight <= 0, vertical hinge with
        // left/right <= 0!
        final FoldHingeBounds horizHinge =
                new FoldHingeBounds(new Rect(0, 100, 400, 120), false, true);
        final FoldHingeBounds topZeroHinge =
                new FoldHingeBounds(new Rect(0, 0, 400, 20), false, true);
        final FoldHingeBounds vertHinge =
                new FoldHingeBounds(new Rect(180, 0, 200, 400), true, true);
        final FoldHingeBounds zeroSidesHinge =
                new FoldHingeBounds(new Rect(0, 0, 400, 400), true, true);

        assertEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(horizHinge, 400, 0));
        assertEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(topZeroHinge, 400, 400));
        assertNotEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(horizHinge, 400, 400));
        assertEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(vertHinge, 0, 400));
        assertEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(zeroSidesHinge, 400, 400));
        assertNotEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(vertHinge, 400, 400));
        assertEquals(SnapAlignment.CENTER, SnapAlignment.forHinge(null, 400, 400));

        // Non-finite guard & start with zero/negative size.
        assertThrows(IllegalArgumentException.class, () -> SnapAlignment.keyline(Double.NaN, 0));
        assertEquals(0L, SnapAlignment.CENTER.start(0, 100L));
        assertEquals(0L, SnapAlignment.CENTER.start(-10, 100L));
        assertEquals(50L, SnapAlignment.CENTER.start(200, 100L));

        // equals: same viewportFraction, differing cellFraction, differing offsetPx,
        // non-SnapAlignment!
        final SnapAlignment a = SnapAlignment.keyline(0.0, 0);
        final SnapAlignment b = SnapAlignment.keyline(0.0, 10);
        assertEquals(a, SnapAlignment.keyline(0.0, 0));
        assertNotEquals(a, b);
        assertNotEquals(
                a, SnapAlignment.START); // same viewportFraction=0.0, differing cellFraction!
        assertNotEquals(a, SnapAlignment.CENTER);
        assertNotEquals(a, "other");
        assertEquals(a.hashCode(), SnapAlignment.keyline(0.0, 0).hashCode());
    }

    @Test
    public void workingRangeSnapshotCoversAllMatchesFieldsIsEmptyContainsAndEquals() {
        final WorkingRangeSnapshot s =
                new WorkingRangeSnapshot(4, 6, 7, 9, 10, 12, 1, 3, 13, 15, 1);
        assertTrue(s.matches(4, 6, 7, 9, 10, 12, 1, 3, 13, 15, 1));
        assertFalse(s.matches(5, 6, 7, 9, 10, 12, 1, 3, 13, 15, 1));
        assertFalse(s.matches(4, 7, 7, 9, 10, 12, 1, 3, 13, 15, 1));
        assertFalse(s.matches(4, 6, 8, 9, 10, 12, 1, 3, 13, 15, 1));
        assertFalse(s.matches(4, 6, 7, 8, 10, 12, 1, 3, 13, 15, 1));
        assertFalse(s.matches(4, 6, 7, 9, 11, 12, 1, 3, 13, 15, 1));
        assertFalse(s.matches(4, 6, 7, 9, 10, 11, 1, 3, 13, 15, 1));
        assertFalse(s.matches(4, 6, 7, 9, 10, 12, 2, 3, 13, 15, 1));
        assertFalse(s.matches(4, 6, 7, 9, 10, 12, 1, 2, 13, 15, 1));
        assertFalse(s.matches(4, 6, 7, 9, 10, 12, 1, 3, 14, 15, 1));
        assertFalse(s.matches(4, 6, 7, 9, 10, 12, 1, 3, 13, 14, 1));
        assertFalse(s.matches(4, 6, 7, 9, 10, 12, 1, 3, 13, 15, -1));

        assertFalse(s.isEmpty());
        assertTrue(s.contains(8, WorkingRangeTier.DISPLAY));
        assertFalse(s.contains(2, WorkingRangeTier.DISPLAY));
        assertTrue(s.contains(11, WorkingRangeTier.PRELOAD));
        assertFalse(s.contains(1, WorkingRangeTier.PRELOAD));
        assertTrue(s.contains(2, WorkingRangeTier.TRAILING));
        assertFalse(s.contains(8, WorkingRangeTier.TRAILING));
        assertNotEquals(s, "not-snapshot");
        assertEquals(s, new WorkingRangeSnapshot(4, 6, 7, 9, 10, 12, 1, 3, 13, 15, 1));

        // Partial empty states for isEmpty() short-circuit combinations.
        final int e = WorkingRangeSnapshot.EMPTY_POSITION;
        assertTrue(new WorkingRangeSnapshot(e, e, e, e, e, e, e, e, e, e, 0).isEmpty());
        assertFalse(new WorkingRangeSnapshot(e, e, 1, 2, e, e, e, e, e, e, 0).isEmpty());
        assertFalse(new WorkingRangeSnapshot(e, e, e, e, 1, 2, e, e, e, e, 0).isEmpty());
        assertFalse(new WorkingRangeSnapshot(e, e, e, e, e, e, 1, 2, e, e, 0).isEmpty());
        assertFalse(new WorkingRangeSnapshot(e, e, e, e, e, e, e, e, 1, 2, 0).isEmpty());
    }

    @Test
    public void edgeAutoScrollMathCoversInvalidInputsTrailingZoneDirectionFlipAndCanScrollFalse() {
        assertEquals(
                EdgeAutoScrollMath.AUTO_SCROLL_SPEED_DP_PER_SEC,
                EdgeAutoScrollMath.computeMaxSpeedPxPerSec(Float.NaN),
                0.01f);
        assertEquals(
                EdgeAutoScrollMath.AUTO_SCROLL_SPEED_DP_PER_SEC,
                EdgeAutoScrollMath.computeMaxSpeedPxPerSec(-2f),
                0.01f);
        assertEquals(0, EdgeAutoScrollMath.computeEdgeZonePx(0, 300));
        assertEquals(0, EdgeAutoScrollMath.computeEdgeZonePx(8, 0));
        assertEquals(0f, EdgeAutoScrollMath.computeProximity(Float.NaN, 300, 40), 0f);
        assertEquals(0f, EdgeAutoScrollMath.computeProximity(10f, 0, 40), 0f);
        assertEquals(0f, EdgeAutoScrollMath.computeProximity(10f, 300, 0), 0f);
        assertTrue(EdgeAutoScrollMath.computeProximity(290f, 300, 40) > 0f);
        assertEquals(-1, EdgeAutoScrollMath.computeDirection(290f, 300, 40));
        assertEquals(1, EdgeAutoScrollMath.computeDirection(10f, 300, 40));
        assertEquals(0, EdgeAutoScrollMath.computeDirection(150f, 300, 40));
        assertEquals(0f, EdgeAutoScrollMath.computeSpeedPxPerSec(Float.NaN, 1000f), 0f);
        assertEquals(0f, EdgeAutoScrollMath.computeSpeedPxPerSec(0.5f, Float.NaN), 0f);

        final EdgeAutoScrollMath math = new EdgeAutoScrollMath();
        assertFalse(math.isActive());
        // Leading edge active -> flip to trailing edge -> middle resets!
        assertTrue(math.updatePointer(5f, 300, 16));
        assertTrue(math.isActive());
        assertEquals(
                EdgeAutoScrollMath.STEP_STOPPED,
                math.step(1_000_000_000L, 1000f, false)); // !canScrollInDirection
        assertTrue(math.updatePointer(295f, 300, 16)); // direction change (-1 -> +1)!
        assertTrue(math.step(1_020_000_000L, 1000f, true) != EdgeAutoScrollMath.STEP_STOPPED);
        assertFalse(math.updatePointer(150f, 300, 16));
        assertFalse(math.isActive());
        math.reset();
    }
}
