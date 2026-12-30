// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.content.res.Resources;
import android.view.ViewGroup;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class FieldNotesPattern {
    private static final float PRINT_TRAVEL = 0.75f;
    private static final List<GridPatternItemDefinition> TILES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 3, 4),
                            new GridPatternItemDefinition(3, 2, 2, 4),
                            new GridPatternItemDefinition(5, 1, 2, 4)));
    private static final GridPatternGroupDefinition BAND =
            new GridPatternGroupDefinition(true, TILES);

    private FieldNotesPattern() {}

    public static void addTo(final GridPatternView<?> notes) {
        notes.addGridPatternGroupDefinition(TILES);
    }

    public static int printHeight(final ViewGroup viewport, final boolean last) {
        final Resources resources = viewport.getResources();
        final int noteGap = resources.getDimensionPixelSize(R.dimen.atlas_note_gap);
        final int noteHeight = BAND.getGroupHeight(viewport, noteGap, 1f);
        if (last) {
            // Register the final viewport bottom, which can fall inside the last band.
            return Math.round(
                    PRINT_TRAVEL * noteHeight + (1f - PRINT_TRAVEL) * viewport.getMeasuredHeight());
        }
        final int printGap = resources.getDimensionPixelSize(R.dimen.atlas_field_print_gap);
        return Math.round(PRINT_TRAVEL * (noteHeight + noteGap)) - printGap;
    }
}
