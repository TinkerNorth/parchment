// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

final class RangeUpdate implements AdapterUpdate {
    enum Kind {
        CHANGE,
        INSERT,
        REMOVE,
        MOVE
    }

    private final Kind mKind;
    private final int mStart;
    private final int mCount;
    private final int mDestination;
    private final Object mPayload;

    RangeUpdate(
            final Kind kind,
            final int start,
            final int count,
            final int destination,
            final Object payload) {
        mKind = kind;
        mStart = start;
        mCount = count;
        mDestination = destination;
        mPayload = payload;
    }

    @Override
    public boolean changesStructure() {
        return mKind != Kind.CHANGE;
    }

    @Override
    public int mapPosition(final int previous) {
        switch (mKind) {
            case INSERT:
                return previous >= mStart ? previous + mCount : previous;
            case REMOVE:
                if (previous < mStart) return previous;
                if (previous < mStart + mCount) return LayoutManager.INVALID_POSITION;
                return previous - mCount;
            case MOVE:
                return move(previous);
            default:
                return previous;
        }
    }

    private int move(final int previous) {
        final boolean inMovedRange = previous >= mStart && previous < mStart + mCount;
        if (inMovedRange) return mDestination + (previous - mStart);
        final int afterRemoval = previous >= mStart ? previous - mCount : previous;
        return afterRemoval >= mDestination ? afterRemoval + mCount : afterRemoval;
    }

    @Override
    public int changedStart() {
        return mKind == Kind.MOVE ? Math.min(mStart, mDestination) : mStart;
    }

    @Override
    public int changedEnd() {
        final int lastStart = mKind == Kind.MOVE ? Math.max(mStart, mDestination) : mStart;
        return lastStart + mCount;
    }

    @Override
    public int prependedCount() {
        return mKind == Kind.INSERT && mStart == 0 ? mCount : 0;
    }

    @Override
    public Object payloadAt(final int position) {
        if (mKind != Kind.CHANGE) return UNCHANGED;
        final boolean inRange = position >= mStart && position < mStart + mCount;
        return inRange ? mPayload : UNCHANGED;
    }
}
