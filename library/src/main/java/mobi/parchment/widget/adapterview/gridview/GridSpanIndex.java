// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import java.util.Arrays;
import mobi.parchment.widget.adapterview.HingeSpanPolicy;

/** Stores the exclusive end of each item on a line of numbered slots across consecutive bands. */
final class GridSpanIndex {
    private static final byte POLICY_SPAN_ACROSS = 0;
    private static final byte POLICY_LEFT_PANE = 1;
    private static final byte POLICY_RIGHT_PANE = 2;

    private final GridSpanSizeLookup mLookup;
    private final int mLanes;
    private final int mLeftLanes;
    private long[] mEnds = new long[16];
    private int[] mSpanSizes;
    private byte[] mPolicies;
    private int mCount;

    GridSpanIndex(final GridSpanSizeLookup lookup, final int lanes) {
        this(lookup, lanes, 0);
    }

    GridSpanIndex(final GridSpanSizeLookup lookup, final int lanes, final int leftLanes) {
        mLookup = lookup;
        mLanes = lanes;
        mLeftLanes = leftLanes >= 1 && leftLanes < lanes ? leftLanes : 0;
        if (mLeftLanes > 0) {
            mSpanSizes = new int[16];
            mPolicies = new byte[16];
        }
    }

    void invalidateFrom(final int position) {
        mCount = Math.min(mCount, position);
    }

    boolean invalidateChanges(final int first, final int end) {
        final int cachedEnd = Math.min(end, mCount);
        for (int position = first; position < cachedEnd; position++) {
            final int rawSpan = readSpan(position);
            if (mLeftLanes > 0) {
                final byte policy = readPolicy(position);
                final int effective =
                        policy == POLICY_LEFT_PANE
                                ? Math.min(rawSpan, mLeftLanes)
                                : policy == POLICY_RIGHT_PANE
                                        ? Math.min(rawSpan, mLanes - mLeftLanes)
                                        : rawSpan;
                if (effective != mSpanSizes[position] || policy != mPolicies[position]) {
                    invalidateFrom(position);
                    return true;
                }
            } else if (rawSpan != span(position)) {
                invalidateFrom(position);
                return true;
            }
        }
        return false;
    }

    int band(final int position) {
        return (int) ((end(position) - 1) / mLanes);
    }

    int lane(final int position) {
        final long itemEnd = end(position);
        if (mLeftLanes > 0) {
            final int laneEnd = (int) ((itemEnd - 1) % mLanes) + 1;
            return laneEnd - mSpanSizes[position];
        }
        final long bandStart = ((itemEnd - 1) / mLanes) * mLanes;
        final long previous = position == 0 ? 0 : end(position - 1);
        return (int) Math.max(0L, previous - bandStart);
    }

    int span(final int position) {
        final long itemEnd = end(position);
        if (mLeftLanes > 0) {
            return mSpanSizes[position];
        }
        final int laneEnd = (int) ((itemEnd - 1) % mLanes) + 1;
        return laneEnd - lane(position);
    }

    int bandCount(final int itemCount) {
        return itemCount == 0 ? 0 : band(itemCount - 1) + 1;
    }

    int first(final int band, final int itemCount) {
        if (band == 0) return 0;
        final long firstSlot = (long) band * mLanes + 1;
        while (mCount < itemCount && (mCount == 0 || mEnds[mCount - 1] < firstSlot)) {
            append();
        }
        final int found = Arrays.binarySearch(mEnds, 0, mCount, firstSlot);
        return found < 0 ? ~found : found;
    }

    private long end(final int position) {
        while (mCount <= position) append();
        if (position < 0 || position >= mEnds.length) {
            throw new IllegalArgumentException("Invalid grid span position " + position);
        }
        return mEnds[position];
    }

    private int readSpan(final int position) {
        final int span = mLookup.getSpanSize(position, mLanes);
        if (span < 1 || span > mLanes) {
            throw new IllegalArgumentException(
                    "Span "
                            + span
                            + " at position "
                            + position
                            + " must be between 1 and "
                            + mLanes);
        }
        return span;
    }

    private byte readPolicy(final int position) {
        final HingeSpanPolicy policy = mLookup.getHingeSpanPolicy(position, mLanes);
        if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
            return POLICY_LEFT_PANE;
        }
        if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
            return POLICY_RIGHT_PANE;
        }
        return POLICY_SPAN_ACROSS;
    }

    private void append() {
        final int rawSpan = readSpan(mCount);
        final byte policy = mLeftLanes > 0 ? readPolicy(mCount) : POLICY_SPAN_ACROSS;
        final int span =
                mLeftLanes <= 0
                        ? rawSpan
                        : policy == POLICY_LEFT_PANE
                                ? Math.min(rawSpan, mLeftLanes)
                                : policy == POLICY_RIGHT_PANE
                                        ? Math.min(rawSpan, mLanes - mLeftLanes)
                                        : rawSpan;
        if (mCount == mEnds.length) {
            final long capacity = (long) mCount + mCount / 2;
            final int nextCapacity = (int) Math.min(Integer.MAX_VALUE, capacity);
            mEnds = Arrays.copyOf(mEnds, nextCapacity);
            if (mLeftLanes > 0) {
                mSpanSizes = Arrays.copyOf(mSpanSizes, nextCapacity);
                mPolicies = Arrays.copyOf(mPolicies, nextCapacity);
            }
        }
        final long previous = mCount == 0 ? 0 : mEnds[mCount - 1];
        final long start;
        if (mLeftLanes <= 0 || policy == POLICY_SPAN_ACROSS) {
            final int remaining = mLanes - (int) (previous % mLanes);
            start = span > remaining ? previous + remaining : previous;
        } else {
            final int cursorInBand = (int) (previous % mLanes);
            final long bandStart = previous - cursorInBand;
            if (policy == POLICY_LEFT_PANE) {
                if (cursorInBand + span <= mLeftLanes) {
                    start = previous;
                } else {
                    start = bandStart + mLanes;
                }
            } else {
                // POLICY_RIGHT_PANE: constrain to [mLeftLanes, mLanes).
                if (cursorInBand < mLeftLanes) {
                    start = bandStart + mLeftLanes;
                } else if (cursorInBand + span <= mLanes) {
                    start = previous;
                } else {
                    start = bandStart + mLanes + mLeftLanes;
                }
            }
        }
        if (mLeftLanes > 0) {
            mSpanSizes[mCount] = span;
            mPolicies[mCount] = policy;
        }
        mEnds[mCount++] = start + span;
    }
}
