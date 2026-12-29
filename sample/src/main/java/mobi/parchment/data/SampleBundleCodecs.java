// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.os.Bundle;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;

public final class SampleBundleCodecs {
    private static final String KEY_APPLIED_MS = "appliedPositionMs";
    private static final String KEY_PENDING_MS = "pendingPositionMs";
    private static final String KEY_APPLIED_COUNT = "appliedCount";
    private static final String KEY_DROPPED_COUNT = "droppedCount";
    private static final String KEY_SOURCE_GENERATION = "sourceGeneration";

    private SampleBundleCodecs() {}

    public static Bundle saveSeek(final CinemaSeekCoalescer seek) {
        final Bundle state = new Bundle();
        state.putLong(KEY_APPLIED_MS, seek.getAppliedPositionMs());
        state.putLong(KEY_PENDING_MS, seek.getPendingPositionMs());
        state.putInt(KEY_APPLIED_COUNT, seek.getAppliedCount());
        state.putInt(KEY_DROPPED_COUNT, seek.getDroppedCount());
        state.putInt(KEY_SOURCE_GENERATION, seek.getSourceGeneration());
        return state;
    }

    public static void restoreSeek(final CinemaSeekCoalescer seek, final Bundle state) {
        if (state == null) {
            return;
        }
        final long applied = state.getLong(KEY_APPLIED_MS, 0L);
        final long pending = state.getLong(KEY_PENDING_MS, CinemaSeekCoalescer.NO_PENDING_SEEK);
        final int appliedCount = state.getInt(KEY_APPLIED_COUNT, 0);
        final int droppedCount = state.getInt(KEY_DROPPED_COUNT, 0);
        final int generation = state.getInt(KEY_SOURCE_GENERATION, 0);
        seek.restore(applied, pending, appliedCount, droppedCount, generation);
    }
}
