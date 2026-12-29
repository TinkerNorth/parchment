// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class VerticalHingeLayoutTest {

    @Test
    public void resolveComputesSymmetricPanesSlotsAndPolicyClamping() {
        // 1000px host with 40px vertical separating hinge at [480, 520], 20px start/end padding,
        // 10px spacing, 4 lanes.
        final FoldHingeBounds hinge = new FoldHingeBounds(new Rect(480, 0, 520, 800), true, true);
        final VerticalHingeLayout layout =
                VerticalHingeLayout.resolve(hinge, true, 1000, 20, 20, 10, 4);
        assertNotNull(layout);
        assertEquals(1000, layout.hostWidthPx());
        assertEquals(4, layout.laneCount());
        assertEquals(2, layout.leftLaneCount());
        assertEquals(2, layout.rightLaneCount());
        assertEquals(460, layout.leftAvailablePx());
        assertEquals(460, layout.rightAvailablePx());
        assertEquals(40, layout.hingeGapPx());

        // Left pane lanes 0 & 1 lie strictly inside [20, 480].
        assertEquals(20, layout.slotStart(0));
        assertEquals(480, layout.slotEnd(1));
        assertEquals(10, layout.slotStart(1) - layout.slotEnd(0));

        // Right pane lanes 2 & 3 lie strictly inside [520, 980].
        assertEquals(520, layout.slotStart(2));
        assertEquals(980, layout.slotEnd(3));
        assertEquals(10, layout.slotStart(3) - layout.slotEnd(2));

        // Policy clamping keeps LEFT_PANE_ONLY / RIGHT_PANE_ONLY strictly within their panes.
        assertEquals(1, layout.clampStartLane(3, HingeSpanPolicy.LEFT_PANE_ONLY));
        assertEquals(1, layout.clampEndLane(0, 4, HingeSpanPolicy.LEFT_PANE_ONLY));
        assertEquals(2, layout.clampStartLane(0, HingeSpanPolicy.RIGHT_PANE_ONLY));
        assertEquals(3, layout.clampEndLane(2, 4, HingeSpanPolicy.RIGHT_PANE_ONLY));
        assertEquals(460, layout.laneWidth(0, 4, HingeSpanPolicy.LEFT_PANE_ONLY));
        assertEquals(460, layout.laneWidth(0, 4, HingeSpanPolicy.RIGHT_PANE_ONLY));
        assertEquals(960, layout.laneWidth(0, 4, HingeSpanPolicy.SPAN_ACROSS));

        // Value equality & hashCode.
        final VerticalHingeLayout copy = VerticalHingeLayout.of(1000, 480, 520, 20, 20, 10, 4, 2);
        assertEquals(layout, copy);
        assertEquals(layout.hashCode(), copy.hashCode());
        assertTrue(layout.toString().contains("2+2"));
        assertNotEquals(layout, VerticalHingeLayout.of(1000, 480, 520, 20, 20, 10, 4, 1));
    }

    @Test
    public void inactiveOrHorizontalHingesReturnNullAndPreserveFallbackBreadth() {
        final FoldHingeBounds horizontal =
                new FoldHingeBounds(new Rect(0, 380, 1000, 420), false, true);
        final FoldHingeBounds nonSeparating =
                new FoldHingeBounds(new Rect(480, 0, 520, 800), true, false);
        final FoldHingeBounds vertical =
                new FoldHingeBounds(new Rect(480, 0, 520, 800), true, true);

        assertNull(VerticalHingeLayout.resolve(null, true, 1000, 0, 0, 0, 4));
        assertNull(VerticalHingeLayout.resolve(FoldHingeBounds.NONE, true, 1000, 0, 0, 0, 4));
        assertNull(VerticalHingeLayout.resolve(horizontal, true, 1000, 0, 0, 0, 4));
        assertNull(VerticalHingeLayout.resolve(nonSeparating, true, 1000, 0, 0, 0, 4));
        assertNull(VerticalHingeLayout.resolve(vertical, false, 1000, 0, 0, 0, 4));
        assertNull(VerticalHingeLayout.resolve(vertical, true, 1000, 0, 0, 0, 1));
        assertNull(VerticalHingeLayout.of(1000, 480, 520, 500, 0, 0, 4, 2));

        assertEquals(
                920L,
                VerticalHingeLayout.effectiveBreadth(
                        vertical, true, true, true, 1000, 20, 20, 960L));
        assertEquals(
                960L,
                VerticalHingeLayout.effectiveBreadth(
                        horizontal, true, true, true, 1000, 20, 20, 960L));
        assertEquals(
                960L,
                VerticalHingeLayout.effectiveBreadth(
                        vertical, true, false, true, 1000, 20, 20, 960L));
    }
}
