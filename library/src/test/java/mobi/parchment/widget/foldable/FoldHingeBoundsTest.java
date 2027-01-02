// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.foldable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import android.graphics.Rect;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class FoldHingeBoundsTest {

    @Test
    public void isEmptyAndDimensionAccessorsHandleInvertedZeroAndCreaseRects() {
        assertThatNullPointerException().isThrownBy(() -> new FoldHingeBounds(null, true, true));

        assertThat(FoldHingeBounds.NONE.isEmpty()).isTrue();
        assertThat(FoldHingeBounds.NONE.isVerticalHinge()).isFalse();
        assertThat(FoldHingeBounds.NONE.isSeparating()).isFalse();

        // Inverted right < left and bottom < top are empty and clamp widths/heights to 0.
        final FoldHingeBounds invertedX = new FoldHingeBounds(new Rect(50, 0, 10, 100), true, true);
        assertThat(invertedX.isEmpty()).isTrue();
        assertThat(invertedX.getHingeWidthPx()).isZero();
        assertThat(invertedX.getHingeHeightPx()).isEqualTo(100);

        final FoldHingeBounds invertedY =
                new FoldHingeBounds(new Rect(0, 50, 100, 10), false, true);
        assertThat(invertedY.isEmpty()).isTrue();
        assertThat(invertedY.getHingeHeightPx()).isZero();

        // Zero-thickness vertical crease (left == right, bottom > top) is non-empty;
        // zero-height vertical hinge (bottom == top) is empty.
        final FoldHingeBounds verticalCrease =
                new FoldHingeBounds(new Rect(500, 0, 500, 800), true, false);
        assertThat(verticalCrease.isEmpty()).isFalse();
        assertThat(verticalCrease.getHingeWidthPx()).isZero();

        final FoldHingeBounds flatVertical =
                new FoldHingeBounds(new Rect(500, 10, 520, 10), true, true);
        assertThat(flatVertical.isEmpty()).isTrue();

        // Zero-thickness horizontal crease (top == bottom, right > left) is non-empty;
        // zero-width horizontal hinge (right == left) is empty.
        final FoldHingeBounds horizontalCrease =
                new FoldHingeBounds(new Rect(0, 400, 800, 400), false, false);
        assertThat(horizontalCrease.isEmpty()).isFalse();
        assertThat(horizontalCrease.getHingeHeightPx()).isZero();

        final FoldHingeBounds flatHorizontal =
                new FoldHingeBounds(new Rect(10, 400, 10, 420), false, true);
        assertThat(flatHorizontal.isEmpty()).isTrue();

        // Defensive copy on construction and getter.
        final Rect source = new Rect(480, 0, 520, 1000);
        final FoldHingeBounds book = new FoldHingeBounds(source, true, true);
        source.setEmpty();
        assertThat(book.getHingeWidthPx()).isEqualTo(40);
        final Rect returned = book.getHingeRect();
        returned.setEmpty();
        assertThat(book.getHingeRect()).isEqualTo(new Rect(480, 0, 520, 1000));
    }

    @Test
    public void paneGeometryHandlesZeroHostEmptyHingeAndCrossOrientation() {
        final FoldHingeBounds vertical =
                new FoldHingeBounds(new Rect(480, 0, 520, 1000), true, true);
        final FoldHingeBounds horizontal =
                new FoldHingeBounds(new Rect(0, 380, 1000, 420), false, true);

        // Zero/negative host extent returns 0 everywhere.
        assertThat(vertical.leftPaneWidth(0)).isZero();
        assertThat(vertical.rightPaneStart(0)).isZero();
        assertThat(vertical.rightPaneWidth(0)).isZero();
        assertThat(horizontal.topPaneHeight(-10)).isZero();
        assertThat(horizontal.bottomPaneStart(-10)).isZero();
        assertThat(horizontal.bottomPaneHeight(-10)).isZero();

        // Empty hinge or mismatched orientation returns full host width/height on primary side and
        // 0 on secondary.
        assertThat(FoldHingeBounds.NONE.leftPaneWidth(1000)).isEqualTo(1000);
        assertThat(FoldHingeBounds.NONE.rightPaneStart(1000)).isEqualTo(1000);
        assertThat(FoldHingeBounds.NONE.rightPaneWidth(1000)).isZero();
        assertThat(FoldHingeBounds.NONE.topPaneHeight(800)).isEqualTo(800);
        assertThat(FoldHingeBounds.NONE.bottomPaneStart(800)).isEqualTo(800);
        assertThat(FoldHingeBounds.NONE.bottomPaneHeight(800)).isZero();

        assertThat(horizontal.leftPaneWidth(1000)).isEqualTo(1000);
        assertThat(horizontal.rightPaneStart(1000)).isEqualTo(1000);
        assertThat(horizontal.rightPaneWidth(1000)).isZero();
        assertThat(vertical.topPaneHeight(800)).isEqualTo(800);
        assertThat(vertical.bottomPaneStart(800)).isEqualTo(800);
        assertThat(vertical.bottomPaneHeight(800)).isZero();

        // Normal vertical & horizontal geometry.
        assertThat(vertical.leftPaneWidth(1000)).isEqualTo(480);
        assertThat(vertical.rightPaneStart(1000)).isEqualTo(520);
        assertThat(vertical.rightPaneWidth(1000)).isEqualTo(480);
        assertThat(horizontal.topPaneHeight(800)).isEqualTo(380);
        assertThat(horizontal.bottomPaneStart(800)).isEqualTo(420);
        assertThat(horizontal.bottomPaneHeight(800)).isEqualTo(380);
    }

    @Test
    public void computeLeftLaneCountCoversEdgeDegenerateSingleAndProportionalSplits() {
        final FoldHingeBounds centered =
                new FoldHingeBounds(new Rect(480, 0, 520, 1000), true, true);
        final FoldHingeBounds horizontal =
                new FoldHingeBounds(new Rect(0, 480, 1000, 520), false, true);

        assertThat(centered.computeLeftLaneCount(1000, 0)).isZero();
        assertThat(centered.computeLeftLaneCount(1000, -2)).isZero();
        assertThat(centered.computeLeftLaneCount(0, 4)).isEqualTo(4);
        assertThat(FoldHingeBounds.NONE.computeLeftLaneCount(1000, 4)).isEqualTo(4);
        assertThat(horizontal.computeLeftLaneCount(1000, 4)).isEqualTo(4);

        // Full-width hinge covering entire host: both panes <= 0 -> totalLanes.
        final FoldHingeBounds fullCover =
                new FoldHingeBounds(new Rect(0, 0, 1000, 1000), true, true);
        assertThat(fullCover.computeLeftLaneCount(1000, 4)).isEqualTo(4);

        // Hinge flush at left edge: leftWidth == 0, rightWidth > 0 -> 0 left lanes.
        final FoldHingeBounds leftFlush = new FoldHingeBounds(new Rect(0, 0, 40, 1000), true, true);
        assertThat(leftFlush.computeLeftLaneCount(1000, 4)).isZero();

        // Hinge flush at right edge: rightWidth == 0, leftWidth > 0 -> totalLanes.
        final FoldHingeBounds rightFlush =
                new FoldHingeBounds(new Rect(960, 0, 1000, 1000), true, true);
        assertThat(rightFlush.computeLeftLaneCount(1000, 4)).isEqualTo(4);

        // Single lane goes to larger pane (ties go to left).
        assertThat(centered.computeLeftLaneCount(1000, 1)).isEqualTo(1);
        final FoldHingeBounds narrowLeft =
                new FoldHingeBounds(new Rect(100, 0, 120, 1000), true, true);
        assertThat(narrowLeft.computeLeftLaneCount(1000, 1)).isZero();

        // Asymmetric multi-lane split clamps to [1, totalLanes - 1].
        assertThat(narrowLeft.computeLeftLaneCount(1000, 4)).isEqualTo(1);
        final FoldHingeBounds wideLeft =
                new FoldHingeBounds(new Rect(880, 0, 900, 1000), true, true);
        assertThat(wideLeft.computeLeftLaneCount(1000, 4)).isEqualTo(3);
    }

    @Test
    public void equalsHashCodeAndToStringCoverAllBooleanCombinations() {
        final FoldHingeBounds tt = new FoldHingeBounds(new Rect(10, 0, 20, 100), true, true);
        final FoldHingeBounds ttCopy = new FoldHingeBounds(new Rect(10, 0, 20, 100), true, true);
        final FoldHingeBounds tf = new FoldHingeBounds(new Rect(10, 0, 20, 100), true, false);
        final FoldHingeBounds ft = new FoldHingeBounds(new Rect(10, 0, 20, 100), false, true);
        final FoldHingeBounds ff = new FoldHingeBounds(new Rect(10, 0, 20, 100), false, false);
        final FoldHingeBounds diffRect = new FoldHingeBounds(new Rect(30, 0, 40, 100), true, true);

        assertThat(tt.equals(tt)).isTrue();
        assertThat(tt.equals(ttCopy)).isTrue();
        assertThat(tt.hashCode()).isEqualTo(ttCopy.hashCode());
        assertThat(tt.equals(null)).isFalse();
        assertThat(tt.equals("hinge")).isFalse();
        assertThat(tt).isNotEqualTo(tf);
        assertThat(tt).isNotEqualTo(ft);
        assertThat(tt).isNotEqualTo(diffRect);

        assertThat(tf.hashCode()).isNotEqualTo(tt.hashCode());
        assertThat(ft.hashCode()).isNotEqualTo(tt.hashCode());
        assertThat(ff.hashCode()).isNotEqualTo(tt.hashCode());
        assertThat(tt.toString()).contains("vertical=true").contains("separating=true");
    }
}
