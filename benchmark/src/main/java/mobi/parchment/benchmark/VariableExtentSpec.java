// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;

final class VariableExtentSpec {
    static final int ROW_COUNT = 4096;
    static final int JUMP_DISTANCE_PX = 48_013;
    static final int STALE_ERROR_PX = 13;

    private static final int[] BASE_EXTENTS = {31, 70, 43, 19, 82};
    private static final int CYCLE_LENGTH = 20;
    private static final int VARIABLE_TEXT_BUCKETS = 4;
    private static final int VARIABLE_TEXT_EXTRA_PX = 12;

    private final int mWidthPx;
    private final ReleaseSuiteConfig.ContentProfile mContentProfile;
    private final float mFontScale;
    private final int[] mCyclePrefix = new int[CYCLE_LENGTH + 1];
    private final int mStaleWrongRow;
    private boolean mStaleDestination;
    private long mGeneration;

    VariableExtentSpec(
            final int widthPx,
            final ReleaseSuiteConfig.ContentProfile contentProfile,
            final float fontScale) {
        mWidthPx = widthPx;
        mContentProfile = contentProfile;
        mFontScale = fontScale;
        for (int index = 0; index < CYCLE_LENGTH; index++) {
            mCyclePrefix[index + 1] = mCyclePrefix[index] + exactExtent(index);
        }
        mStaleWrongRow = computeStaleWrongRow();
    }

    private int computeStaleWrongRow() {
        int position = 0;
        long cursor = 0L;
        while (position < ROW_COUNT - 2) {
            final int rowExtent = exactExtent(position);
            if (cursor + rowExtent > JUMP_DISTANCE_PX) {
                break;
            }
            cursor += rowExtent;
            position++;
        }
        return Math.min(ROW_COUNT - 2, position + 1);
    }

    int widthPx() {
        return mWidthPx;
    }

    int count() {
        return ROW_COUNT;
    }

    int staleWrongRow() {
        return mStaleWrongRow;
    }

    int exactExtent(final int position) {
        final int base = BASE_EXTENTS[position % BASE_EXTENTS.length];
        final float multiplier = mFontScale > 1.0f ? mFontScale : 1.0f;
        final int scaled = Math.round(base * multiplier);
        if (mContentProfile == ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT) {
            final int extra = (position % VARIABLE_TEXT_BUCKETS) * VARIABLE_TEXT_EXTRA_PX;
            return scaled + extra;
        }
        return scaled;
    }

    int reportedExtent(final int position, final SuiteCounters counters) {
        counters.mMetadataReads++;
        final int exact = exactExtent(position);
        if (mStaleDestination && position == mStaleWrongRow) {
            counters.mBadPrefixReads++;
            return exact + STALE_ERROR_PX;
        }
        return exact;
    }

    long exactPrefix(final int exclusiveEnd) {
        final int fullCycles = exclusiveEnd / CYCLE_LENGTH;
        final int remainder = exclusiveEnd % CYCLE_LENGTH;
        final long cycleSum = mCyclePrefix[CYCLE_LENGTH];
        return fullCycles * cycleSum + mCyclePrefix[remainder];
    }

    long reportedPrefix(final int exclusiveEnd, final SuiteCounters counters) {
        counters.mPrefixReads++;
        final long exact = exactPrefix(exclusiveEnd);
        if (mStaleDestination && exclusiveEnd > mStaleWrongRow) {
            counters.mBadPrefixReads++;
            return exact + STALE_ERROR_PX;
        }
        return exact;
    }

    long generation() {
        return mGeneration;
    }

    void injectStaleDestinationError() {
        mStaleDestination = true;
        mGeneration++;
    }

    void repairMetadata() {
        mStaleDestination = false;
        mGeneration++;
    }

    TrackedViews.SuiteCardView bindRow(
            final View recycled,
            final ViewGroup parent,
            final int position,
            final SuiteCounters counters,
            final boolean forRecycler) {
        final int height = exactExtent(position);
        final TrackedViews.SuiteCardView card;
        if (recycled instanceof TrackedViews.SuiteCardView) {
            card = (TrackedViews.SuiteCardView) recycled;
            final ViewGroup.LayoutParams existing = card.getLayoutParams();
            if (existing != null && existing.height != height) {
                existing.height = height;
                card.setLayoutParams(existing);
            }
        } else {
            card = new TrackedViews.SuiteCardView(parent.getContext());
            card.setCounters(counters);
            final ViewGroup.LayoutParams params =
                    forRecycler
                            ? new RecyclerView.LayoutParams(mWidthPx, height)
                            : new ViewGroup.LayoutParams(mWidthPx, height);
            card.setLayoutParams(params);
            counters.mCreates++;
        }
        final String text = SuiteFixtures.itemText(position, 0, mContentProfile, false);
        card.bindContent(position, position, 0, text, false);
        counters.mBinds++;
        return card;
    }
}
