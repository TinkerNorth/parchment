// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;

/** Keeps transient ownership and visibility separate from recycled child views. */
final class ChildTransformArbiter {
    static final byte OWNER_NONE = 0;
    static final byte OWNER_BASE_MOTION = 1;
    static final byte OWNER_TRANSITION = 2;
    static final byte OWNER_ITEM_GESTURE = 3;
    static final byte OWNER_CARD_DECK = 4;
    private static final int OWNER_MASK = 7;
    static final byte FLAG_CULLED = 1 << 3;
    static final byte FLAG_PARKED = 1 << 4;

    static final int PROP_TRANSLATION = 1;
    static final int PROP_SCALE = 1 << 1;
    static final int PROP_ELEVATION = 1 << 2;
    static final int PROP_ALPHA = 1 << 3;
    static final int PROP_ALL = PROP_TRANSLATION | PROP_SCALE | PROP_ELEVATION | PROP_ALPHA;

    private static final byte[] EMPTY = new byte[0];
    private byte[] mChildren = EMPTY;
    private int mChildCount;
    private boolean mHasBaseMotionWriter;
    private Lease mFirst;

    /** Each controller owns its tokens. Relinking them never allocates or drops another claim. */
    static final class Lease {
        private ChildTransformArbiter mArbiter;
        private Lease mPrevious;
        private Lease mNext;
        private Object mTarget;
        private byte mOwner;
        private int mPropertyMask;

        void claim(
                final ChildTransformArbiter arbiter,
                final Object target,
                final byte owner,
                final int propertyMask) {
            if (mArbiter != arbiter) {
                release();
                mArbiter = arbiter;
                mNext = arbiter.mFirst;
                if (mNext != null) mNext.mPrevious = this;
                arbiter.mFirst = this;
            }
            mTarget = target;
            mOwner = owner;
            mPropertyMask = propertyMask;
        }

        void release() {
            if (mArbiter == null) return;
            if (mPrevious == null) mArbiter.mFirst = mNext;
            else mPrevious.mNext = mNext;
            if (mNext != null) mNext.mPrevious = mPrevious;
            mNext = null;
            mPrevious = null;
            mArbiter = null;
            mTarget = null;
        }
    }

    void setHasBaseMotionWriter(final boolean hasWriter) {
        mHasBaseMotionWriter = hasWriter;
        if (!hasWriter) resetFrameState();
    }

    boolean isPlainListBypass() {
        return !mHasBaseMotionWriter && mFirst == null;
    }

    void beginFrame(final int childCount) {
        if (isPlainListBypass() || childCount <= 0) {
            resetFrameState();
            return;
        }
        if (mChildren.length < childCount) {
            mChildren = new byte[Math.max(childCount, Math.max(8, mChildren.length * 2))];
        } else {
            Arrays.fill(mChildren, 0, childCount, OWNER_NONE);
        }
        mChildCount = childCount;
    }

    void resetFrameState() {
        mChildCount = 0;
    }

    void setChildOwner(final int index, final byte owner) {
        if (index < 0 || index >= mChildCount) return;
        mChildren[index] = (byte) ((mChildren[index] & ~OWNER_MASK) | owner);
    }

    byte childOwner(final int index) {
        return index >= 0 && index < mChildCount
                ? (byte) (mChildren[index] & OWNER_MASK)
                : OWNER_NONE;
    }

    void setChildFlag(final int index, final byte flag, final boolean enabled) {
        if (index < 0 || index >= mChildCount) return;
        final byte state = mChildren[index];
        mChildren[index] = (byte) (enabled ? state | flag : state & ~flag);
    }

    boolean isChildHiddenIndex(final int childCount, final int index) {
        return mChildCount == childCount
                && index >= 0
                && index < childCount
                && (mChildren[index] & (FLAG_CULLED | FLAG_PARKED)) != 0;
    }

    byte activeLeaseOwner(final Object target) {
        return activeLeaseOwner(target, PROP_ALL);
    }

    byte activeLeaseOwner(final Object target, final int properties) {
        byte winner = OWNER_NONE;
        for (Lease lease = mFirst; lease != null; lease = lease.mNext) {
            if (lease.mTarget == target
                    && (lease.mPropertyMask & properties) != 0
                    && lease.mOwner > winner) {
                winner = lease.mOwner;
            }
        }
        return winner;
    }

    void releaseLeasesForTarget(final Object target) {
        Lease lease = mFirst;
        while (lease != null) {
            final Lease next = lease.mNext;
            if (lease.mTarget == target) lease.release();
            lease = next;
        }
    }

    void clearAllLeases() {
        while (mFirst != null) mFirst.release();
    }
}
