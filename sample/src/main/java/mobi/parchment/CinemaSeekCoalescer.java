// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;

public final class CinemaSeekCoalescer {
    public static final long NO_PENDING_SEEK = -1L;

    private static final String KEY_APPLIED_MS = "appliedPositionMs";
    private static final String KEY_PENDING_MS = "pendingPositionMs";
    private static final String KEY_APPLIED_COUNT = "appliedCount";
    private static final String KEY_DROPPED_COUNT = "droppedCount";
    private static final String KEY_SOURCE_GENERATION = "sourceGeneration";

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

    public Bundle saveState() {
        final Bundle state = new Bundle();
        state.putLong(KEY_APPLIED_MS, mAppliedPositionMs);
        state.putLong(KEY_PENDING_MS, mPendingPositionMs);
        state.putInt(KEY_APPLIED_COUNT, mAppliedCount);
        state.putInt(KEY_DROPPED_COUNT, mDroppedCount);
        state.putInt(KEY_SOURCE_GENERATION, mSourceGeneration);
        return state;
    }

    public void restoreState(final Bundle state) {
        if (state == null) {
            return;
        }
        mAppliedPositionMs = Math.max(0L, state.getLong(KEY_APPLIED_MS, 0L));
        final long pending = state.getLong(KEY_PENDING_MS, NO_PENDING_SEEK);
        mPendingPositionMs = pending < 0L ? NO_PENDING_SEEK : pending;
        mAppliedCount = Math.max(0, state.getInt(KEY_APPLIED_COUNT, 0));
        mDroppedCount = Math.max(0, state.getInt(KEY_DROPPED_COUNT, 0));
        mSourceGeneration = Math.max(0, state.getInt(KEY_SOURCE_GENERATION, 0));
    }
}
