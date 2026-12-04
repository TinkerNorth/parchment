// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import android.view.View;

final class GridLaneSizing {
    final int mFixedCount;
    final int mMinimumSize;

    private GridLaneSizing(final int fixedCount, final int minimumSize) {
        mFixedCount = fixedCount;
        mMinimumSize = minimumSize;
    }

    static GridLaneSizing fixed(final int count) {
        if (count < 1) throw new IllegalArgumentException("Lane count must be positive");
        return new GridLaneSizing(count, 0);
    }

    static GridLaneSizing adaptive(final int minimumSize, final int spacing) {
        if (minimumSize < 1)
            throw new IllegalArgumentException("Minimum lane size must be positive");
        if (spacing < 0)
            throw new IllegalArgumentException("Adaptive lanes require nonnegative spacing");
        return new GridLaneSizing(1, minimumSize);
    }

    boolean isAdaptive() {
        return mMinimumSize > 0;
    }

    int resolve(final int breadthSpec, final long paddedBreadth, final int spacing) {
        if (!isAdaptive()) return mFixedCount;
        if (View.MeasureSpec.getMode(breadthSpec) == View.MeasureSpec.UNSPECIFIED) return 1;
        final long pitch = (long) mMinimumSize + spacing;
        final long count = (paddedBreadth + spacing) / pitch;
        return (int) Math.max(1L, count);
    }
}
