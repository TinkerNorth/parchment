// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Rect;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternDividersTest {
    @Test
    public void sharedGeometryReusesSegmentsUntilTheSeamCountOrPixelBoundsChange() {
        final PatternDividers dividers = new PatternDividers(new DividerGeometry(), 4, false);
        final Tiles first = new Tiles();
        final Tiles next = new Tiles();
        final DividerGeometry.Rectangles initial = dividers.segments(first, next, 128);
        assertThat(initial.size()).isEqualTo(2);
        assertThat(initial.get(0)).isEqualTo(new Rect(62, 0, 66, 64));
        assertThat(first.mReads).isEqualTo(2);
        assertThat(next.mReads).isEqualTo(2);
        assertThat(dividers.segments(first, next, 128)).isSameAs(initial);
        assertThat(first.mReads).isEqualTo(2);
        assertThat(next.mReads).isEqualTo(2);

        next.mCount = 1;
        assertThat(dividers.segments(first, next, 140).get(1)).isEqualTo(new Rect(132, 0, 136, 64));
        first.mWidth = 48;
        first.mKey = new Object();
        final DividerGeometry.Rectangles resized = dividers.segments(first, null, 0);
        assertThat(resized.size()).isOne();
        assertThat(resized.get(0)).isEqualTo(new Rect(46, 0, 50, 64));
    }

    private static final class Tiles extends GridPatternGroup {
        private int mWidth = 64;
        private int mCount = 2;
        private int mReads;
        private Object mKey = new Object();

        private Tiles() {
            super(null, null, false, 1f, 0);
        }

        @Override
        public Object getGeometryKey() {
            return mKey;
        }

        @Override
        public int getLogicalItemCount() {
            return mCount;
        }

        @Override
        public void getTileBounds(final int index, final Rect bounds) {
            mReads++;
            bounds.set(index * mWidth, 0, (index + 1) * mWidth, 64);
        }
    }
}
