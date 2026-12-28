// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import androidx.annotation.NonNull;
import mobi.parchment.widget.adapterview.HingeSpanPolicy;

/**
 * Supplies the number of columns (vertical scroll) or rows (horizontal scroll) an item occupies.
 */
@FunctionalInterface
public interface GridSpanSizeLookup {
    /**
     * Returns a span from one through {@code laneCount}, inclusive. An out-of-range result causes
     * the grid to throw {@link IllegalArgumentException}. Read adapter data without binding a view.
     * Notify changes at every position whose span changes. A range notification keeps cached spans
     * before the earliest affected position.
     *
     * @param position adapter item position
     * @param laneCount total number of available lanes
     * @return number of lanes occupied by {@code position} in {@code [1, laneCount]}
     */
    int getSpanSize(int position, int laneCount);

    /**
     * Returns how an item at {@code position} aligns relative to a separating vertical foldable
     * hinge when a multi-lane {@link GridView} splits lanes across left and right panes.
     *
     * <p>The default returns {@link HingeSpanPolicy#SPAN_ACROSS}, preserving standard full-width
     * banner and multi-lane spanning behavior for existing lookups. Return {@link
     * HingeSpanPolicy#LEFT_PANE_ONLY} or {@link HingeSpanPolicy#RIGHT_PANE_ONLY} to clamp an item's
     * span to the corresponding pane and prevent it from straddling the hinge.
     *
     * @param position adapter item position (must be {@code >= 0})
     * @param laneCount total number of available lanes (must be {@code >= 1})
     * @return non-null hinge span alignment policy for {@code position}
     * @throws IllegalArgumentException if {@code position < 0} or {@code laneCount < 1}
     */
    @NonNull
    default HingeSpanPolicy getHingeSpanPolicy(final int position, final int laneCount) {
        if (position < 0 || laneCount < 1) {
            throw new IllegalArgumentException(
                    "Invalid grid hinge policy query: position="
                            + position
                            + ", laneCount="
                            + laneCount);
        }
        return HingeSpanPolicy.SPAN_ACROSS;
    }
}
