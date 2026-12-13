// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class MeasuredRowsTest {
    private static final int MAX_STEPS = 2048;
    private static final long NO_START = -1L;

    private final MeasuredRows mRows = new MeasuredRows();

    @Test
    public void emptyRowsReportMissingStartAndRejectPrepare() {
        assertThat(mRows.start(0)).isEqualTo(NO_START);
        assertThat(mRows.start(1)).isEqualTo(NO_START);
        assertThat(mRows.start(-1)).isEqualTo(NO_START);
        assertThat(mRows.find(0L)).isEqualTo(-1);
        assertThat(mRows.prepare(0, 0, false)).isFalse();
        assertThat(mRows.prepare(0, 0, true)).isFalse();
        assertThat(mRows.isValid()).isFalse();
    }

    @Test
    public void retainsOnlyTheMostRecentContiguousSpanInEitherDirection() {
        for (int position = 0; position < 3000; position++) {
            mRows.observe(position, 4, 3);
        }
        assertThat(mRows.start(951)).isEqualTo(NO_START);
        assertThat(mRows.start(952)).isZero();
        assertThat(mRows.start(3000)).isEqualTo(MAX_STEPS * 7L);
        assertThat(mRows.prepare(2999, 2999, true)).isTrue();
        assertThat(mRows.prepare(952, 952, true)).isFalse();
        assertThat(mRows.prepare(2999, 2999, false)).isFalse();
        assertThat(mRows.find(-1L)).isEqualTo(952);
        for (int position = 951; position >= 0; position--) {
            mRows.observe(position, 6, 1);
        }
        assertThat(mRows.start(0)).isZero();
        assertThat(mRows.start(MAX_STEPS)).isEqualTo(MAX_STEPS * 7L);
        assertThat(mRows.start(MAX_STEPS + 1)).isEqualTo(NO_START);
        assertThat(mRows.prepare(0, 1, false)).isTrue();
        assertThat(mRows.find(Long.MAX_VALUE)).isEqualTo(MAX_STEPS - 1);
        assertThat(mRows.prepare(0, 1, true)).isFalse();
    }

    @Test
    public void retainsFullWidthOffsetsAtTheAdapterEndAndRespectsExactBoundaries() {
        final int end = Integer.MAX_VALUE;
        final long step = (long) Integer.MAX_VALUE + 11L;
        mRows.observe(end - 2, Integer.MAX_VALUE, 11);
        mRows.observe(end - 1, Integer.MAX_VALUE, 11);
        mRows.observe(end - 3, Integer.MAX_VALUE, 11);
        assertThat(mRows.prepare(end - 1, end - 1, true)).isTrue();
        assertThat(mRows.start(end)).isEqualTo(3L * step);
        assertThat(mRows.find(step)).isEqualTo(end - 3);
        assertThat(mRows.find(step + 1L)).isEqualTo(end - 2);
    }

    @Test
    public void anUnexpectedMeasurementDiscardsBothSidesOfTheOldSpan() {
        for (int position = 1; position <= 5; position++) {
            mRows.observe(position, 48, 4);
        }
        assertThat(mRows.prepare(2, 3, true)).isTrue();
        mRows.observe(2, 48, 4);
        assertThat(mRows.isValid()).isTrue();
        mRows.observe(2, 49, 4);
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.prepare(2, 2, true)).isFalse();
        assertThat(mRows.prepare(2, 2, false)).isFalse();
        assertThat(mRows.start(3)).isEqualTo(53L);
        mRows.observe(4, 48, 4);
        assertThat(mRows.start(2)).isEqualTo(NO_START);
        mRows.observe(3, 0, 4);
        assertThat(mRows.start(4)).isEqualTo(NO_START);
        assertThat(mRows.start(0)).isEqualTo(NO_START);
    }

    @Test
    public void negativeSpacingClearsTheRetainedSpan() {
        for (int position = 0; position < 5; position++) {
            mRows.observe(position, 40, 4);
        }
        assertThat(mRows.prepare(1, 2, true)).isTrue();
        mRows.observe(5, 40, -1);
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.start(0)).isEqualTo(NO_START);
        assertThat(mRows.start(2)).isEqualTo(NO_START);
        assertThat(mRows.start(5)).isEqualTo(NO_START);
    }

    @Test
    public void invalidPositionsAndNonPositiveExtentsClearTheRetainedSpan() {
        for (int position = 0; position < 4; position++) {
            mRows.observe(position, 30, 2);
        }
        assertThat(mRows.prepare(1, 2, false)).isTrue();
        mRows.observe(-1, 30, 2);
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.start(0)).isEqualTo(NO_START);

        for (int position = 0; position < 4; position++) {
            mRows.observe(position, 30, 2);
        }
        assertThat(mRows.prepare(1, 2, false)).isTrue();
        mRows.observe(Integer.MAX_VALUE, 30, 2);
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.start(0)).isEqualTo(NO_START);

        for (int position = 0; position < 4; position++) {
            mRows.observe(position, 30, 2);
        }
        assertThat(mRows.prepare(1, 2, false)).isTrue();
        mRows.observe(2, -10, 2);
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.start(0)).isEqualTo(NO_START);
    }

    @Test
    public void prepareRejectsNegativeInvertedAndOutOfRangeWindows() {
        for (int position = 0; position < 6; position++) {
            mRows.observe(position, 40, 0);
        }
        assertThat(mRows.prepare(3, 2, true)).isFalse();
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.prepare(3, 2, false)).isFalse();
        assertThat(mRows.isValid()).isFalse();
        assertThat(mRows.prepare(-1, 2, false)).isFalse();
        assertThat(mRows.prepare(-1, 2, true)).isFalse();
        assertThat(mRows.prepare(0, Integer.MAX_VALUE, false)).isFalse();
        assertThat(mRows.prepare(0, 6, false)).isFalse();
        assertThat(mRows.prepare(1, 3, true)).isTrue();
        assertThat(mRows.prepare(1, 3, false)).isTrue();
    }

    @Test
    public void observingZeroAfterClearingNonZeroWrappedBoundaryResetsBaseOffset() {
        final int wrappedPositions = MAX_STEPS + 1;
        for (int position = 0; position < wrappedPositions; position++) {
            mRows.observe(position, 100, 0);
        }
        mRows.observe(5, 0, 0);
        assertThat(mRows.start(0)).isEqualTo(NO_START);
        mRows.observe(0, 40, 0);
        mRows.observe(1, 60, 0);
        assertThat(mRows.start(0)).isZero();
        assertThat(mRows.start(1)).isEqualTo(40L);
        assertThat(mRows.start(2)).isEqualTo(100L);
        assertThat(mRows.prepare(1, 1, true)).isTrue();
        assertThat(mRows.prepare(0, 0, false)).isTrue();
    }
}
