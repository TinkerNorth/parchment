// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.cinema;

public final class CinemaSeekCoalescer {
    public static final long NO_PENDING_SEEK = -1L;

    private long mAppliedPositionMs;
    private long mPendingPositionMs = NO_PENDING_SEEK;
    private int mAppliedCount;
    private int mDroppedCount;
    private int mSourceGeneration;

    public void requestSeek(final long positionMs) {
        final long clamped = Math.max(0L, positionMs);
        if (mPendingPositionMs != NO_PENDING_SEEK) {
            mDroppedCount++;
        }
        mPendingPositionMs = clamped;
    }

    public boolean flushAtRest() {
        if (mPendingPositionMs == NO_PENDING_SEEK) {
            return false;
        }
        mAppliedPositionMs = mPendingPositionMs;
        mPendingPositionMs = NO_PENDING_SEEK;
        mAppliedCount++;
        return true;
    }

    public int replaceSource() {
        if (mPendingPositionMs != NO_PENDING_SEEK) {
            mPendingPositionMs = NO_PENDING_SEEK;
            mDroppedCount++;
        }
        mAppliedPositionMs = 0L;
        mSourceGeneration++;
        return mSourceGeneration;
    }

    public boolean hasPendingSeek() {
        return mPendingPositionMs != NO_PENDING_SEEK;
    }

    public long getAppliedPositionMs() {
        return mAppliedPositionMs;
    }

    public long getPendingPositionMs() {
        return mPendingPositionMs;
    }

    public int getAppliedCount() {
        return mAppliedCount;
    }

    public int getDroppedCount() {
        return mDroppedCount;
    }

    public int getSourceGeneration() {
        return mSourceGeneration;
    }

    public void restore(
            final long applied,
            final long pending,
            final int appliedCount,
            final int droppedCount,
            final int generation) {
        mAppliedPositionMs = Math.max(0L, applied);
        mPendingPositionMs = pending < 0L ? NO_PENDING_SEEK : pending;
        mAppliedCount = Math.max(0, appliedCount);
        mDroppedCount = Math.max(0, droppedCount);
        mSourceGeneration = Math.max(0, generation);
    }
}
