// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import mobi.parchment.engine.GridSpanEngine;
import mobi.parchment.widget.adapterview.HingeSpanPolicy;

final class GridSpanLookupAdapter implements GridSpanEngine.SpanLookup {
    final GridSpanSizeLookup mLookup;

    GridSpanLookupAdapter(final GridSpanSizeLookup lookup) {
        mLookup = lookup;
    }

    @Override
    public int getSpanSize(final int position, final int laneCount) {
        return mLookup.getSpanSize(position, laneCount);
    }

    @Override
    public int getHingeSpanPolicy(final int position, final int laneCount) {
        final HingeSpanPolicy policy = mLookup.getHingeSpanPolicy(position, laneCount);
        if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
            return GridSpanEngine.HINGE_LEFT_PANE_ONLY;
        }
        if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
            return GridSpanEngine.HINGE_RIGHT_PANE_ONLY;
        }
        return GridSpanEngine.HINGE_SPAN_ACROSS;
    }
}
