// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.os.SystemClock;
import android.util.Log;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// All log I/O happens after the measured window. One line per record fits Android's log limit.
final class PhaseProbe {
    private final Surface mSurface;
    private final List<long[]> mActions = new ArrayList<>();
    private final List<long[]> mDraws = new ArrayList<>();
    private final List<long[]> mOrdinals = new ArrayList<>();
    private long[] mSnapshot;
    private long mFrame;
    private long mRequestWall;
    private long mRequestCpu;
    private boolean mActive;
    long mHoldNs;
    long mUpNs;

    PhaseProbe(final Surface surface) {
        mSurface = surface;
        surface.view().getViewTreeObserver().addOnDrawListener(this::draw);
    }

    void start() {
        mActive = true;
    }

    void frame(final long time) {
        mFrame = time;
    }

    private void draw() {
        if (mActive && !mActions.isEmpty()) {
            mDraws.add(new long[] {mFrame, mSurface.offset(), mActions.size() - 1});
        }
    }

    void action(final long sourceNs, final int target, final int before) {
        mActions.add(
                new long[] {
                    mActions.size(), sourceNs, target, before, SystemClock.elapsedRealtimeNanos()
                });
    }

    void jump(final int position) {
        endOrdinal();
        final int target = position * Cards.UNIT;
        final Cards cards = mSurface.mCards;
        final long now = SystemClock.elapsedRealtimeNanos();
        action(now, target, mSurface.offset());
        mSnapshot =
                new long[] {
                    mActions.size() - 1,
                    target,
                    cards.mBinds,
                    cards.mMeasures,
                    cards.mLayouts,
                    cards.mTextNanos,
                    cards.mTextCpuNanos,
                    cards.mCreates
                };
        final long cpu = android.os.Debug.threadCpuTimeNanos();
        final long wall = System.nanoTime();
        mSurface.jump(position);
        mRequestWall = System.nanoTime() - wall;
        mRequestCpu = android.os.Debug.threadCpuTimeNanos() - cpu;
    }

    private void endOrdinal() {
        if (mSnapshot == null) return;
        final Cards cards = mSurface.mCards;
        mOrdinals.add(
                new long[] {
                    mSnapshot[0],
                    mSnapshot[1],
                    cards.mBinds - mSnapshot[2],
                    cards.mMeasures - mSnapshot[3],
                    cards.mLayouts - mSnapshot[4],
                    cards.mTextNanos - mSnapshot[5],
                    cards.mTextCpuNanos - mSnapshot[6],
                    cards.mCreates - mSnapshot[7],
                    mRequestWall,
                    mRequestCpu
                });
        mSnapshot = null;
    }

    void stop() {
        mActive = false;
        endOrdinal();
    }

    void log(final String trialId) {
        for (final long[] row : mActions) log(trialId, "action", row);
        for (final long[] row : mDraws) log(trialId, "draw", row);
        for (final long[] row : mOrdinals) log(trialId, "ordinal", row);
    }

    static void log(final String trialId, final String kind, final long... values) {
        Log.i("ParchmentBench", "PHASE " + trialId + " " + kind + " " + Arrays.toString(values));
    }
}
