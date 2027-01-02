// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Canvas;
import android.graphics.Rect;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class CellDividerCacheTest {
    private final Canvas mCanvas = new Canvas();
    private final GridPatternView<?> mGrid =
            new GridPatternView<>(
                    ApplicationProvider.getApplicationContext(),
                    Orientation.horizontal,
                    SnapPosition.onScreen);
    private final LayoutManager<GridPatternGroup> mLayout = mGrid.sceneLayout();
    private final RecordingDrawable mDrawable = new RecordingDrawable();
    private final CellDivider mDivider =
            new CellDivider(mDrawable, 4, mLayout.getScrollDirectionManager());
    private final Tiles mFirst = new Tiles();
    private final Tiles mNext = new Tiles();

    @Before
    public void setUp() {
        mNext.setStartOffset(128);
        mLayout.mCells.add(mFirst);
        mLayout.mCells.add(mNext);
    }

    @Test
    public void scrollingTranslatesCachedSegmentsWithoutRereadingEitherGroup() {
        mDivider.draw(mCanvas, mLayout);
        assertThat(mDrawable.getDrawCount()).isEqualTo(3);
        assertThat(mDrawable.getDrawnBounds(0)).isEqualTo(new Rect(62, 0, 66, 64));
        assertThat(mDrawable.getDrawnBounds(1)).isEqualTo(new Rect(126, 0, 130, 64));
        assertThat(mDrawable.getDrawnBounds(2)).isEqualTo(new Rect(190, 0, 194, 64));
        assertThat(mFirst.mReads).isEqualTo(2);
        assertThat(mNext.mReads).isEqualTo(4);

        mFirst.setStartOffset(-10);
        mNext.setStartOffset(118);
        mDivider.draw(mCanvas, mLayout);
        assertThat(mDrawable.getDrawCount()).isEqualTo(6);
        assertThat(mDrawable.getDrawnBounds(3)).isEqualTo(new Rect(52, 0, 56, 64));
        assertThat(mDrawable.getDrawnBounds(4)).isEqualTo(new Rect(116, 0, 120, 64));
        assertThat(mDrawable.getDrawnBounds(5)).isEqualTo(new Rect(180, 0, 184, 64));
        assertThat(mFirst.mReads).isEqualTo(2);
        assertThat(mNext.mReads).isEqualTo(4);
    }

    @Test
    public void changingTheNextGroupCountThenTheGapRecomputesTheSeam() {
        mDivider.draw(mCanvas, mLayout);
        mNext.mCount = 1;
        mDivider.draw(mCanvas, mLayout);
        assertThat(mDrawable.getDrawCount()).isEqualTo(5);
        assertThat(mFirst.mReads).isEqualTo(4);
        assertThat(mNext.mReads).isEqualTo(6);

        mNext.setStartOffset(140);
        mDivider.draw(mCanvas, mLayout);
        assertThat(mDrawable.getDrawCount()).isEqualTo(7);
        assertThat(mDrawable.getDrawnBounds(6)).isEqualTo(new Rect(132, 0, 136, 64));
        assertThat(mFirst.mReads).isEqualTo(6);
        assertThat(mNext.mReads).isEqualTo(7);
    }

    @Test
    public void resizingTheLastGroupMovesItsInternalDivider() {
        mLayout.mCells.remove(mNext);
        mDivider.draw(mCanvas, mLayout);
        mFirst.mWidth = 48;
        mFirst.mKey = new Object();
        mDivider.draw(mCanvas, mLayout);
        assertThat(mDrawable.getDrawCount()).isEqualTo(2);
        assertThat(mDrawable.getDrawnBounds(1)).isEqualTo(new Rect(46, 0, 50, 64));
        assertThat(mFirst.mReads).isEqualTo(4);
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
