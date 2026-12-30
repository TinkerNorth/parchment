// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;

import android.view.View;
import java.util.Collections;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;

public final class PatternSharedMeasurementTest {
    @Test
    public void denseCrossAxisRoundsTheStartDownAndTheEndUpOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final GridPatternGroupDefinition definition = fourUnits(vertical);
            assertEquals(1, definition.pixelStart(2, 3, 1f, true, 3));
            assertEquals(1, definition.pixelSpan(2, 3, 1f, true, 3, 1));
            assertEquals(0, definition.pixelStart(-1, 3, 1f, true, 3));
            assertEquals(0, definition.pixelSpan(-1, 3, 1f, true, 3, 1));
        }
    }

    @Test
    public void negativeSpacingOverlapsAdjacentTilesAndNegativeRatioStillGivesOnePixel() {
        final GridPatternGroupDefinition definition = fourUnits(true);
        assertEquals(6, definition.pixelStart(31, -7, 1f, true, 1));
        assertEquals(13, definition.pixelSpan(31, -7, 1f, true, 1, 1));
        assertEquals(8, definition.pixelStart(31, 3, -1f, false, 2));
        assertEquals(1, definition.pixelSpan(31, 3, -1f, false, 2, 1));
    }

    @Test
    public void nearTheIntegerLimitTheFinalPixelRemainsDrawable() {
        final int maximum = Integer.MAX_VALUE;
        final int last = View.MEASURED_SIZE_MASK - 1;
        final GridPatternGroupDefinition definition = fourUnits(false);
        assertEquals(
                last, definition.pixelStart(maximum, maximum, Float.MAX_VALUE, false, maximum - 1));
        assertEquals(
                1, definition.pixelSpan(maximum, maximum, Float.MAX_VALUE, false, maximum - 1, 1));
        assertEquals(maximum, GridPatternGroupDefinition.offsetWithSpacing(maximum - 1, 2));
    }

    @Test
    public void fixedBandsKeepTheirScrollExtentEvenWhenNoBreadthIsAvailable() {
        final GridPatternGroupDefinition band = GridPatternGroupDefinition.fullBand(true, 4, 17);
        assertEquals(0, band.pixelSpan(-1, 3, 2f, true, 0, 4));
        assertEquals(17, band.pixelSpan(-1, 3, 2f, false, 0, 1));
        assertEquals(31, band.pixelSpan(31, 3, 2f, true, 0, 4));
    }

    @Test
    public void emptyOrNegativeUnitsDoNotAdvanceTheSharedPixelEdge() {
        assertEquals(0, PatternViewportEngine.Intervals.pixelEdge(0, 0, 31, 3, 2f, true, 1L, true));
        assertEquals(
                0, PatternViewportEngine.Intervals.pixelEdge(-1, 0, 31, 3, 2f, false, 1L, false));
    }

    private static GridPatternGroupDefinition fourUnits(final boolean vertical) {
        final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 4, 4);
        return new GridPatternGroupDefinition(vertical, Collections.singletonList(tile));
    }
}
