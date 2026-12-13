// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** The viewport's current item, motion target and most recently settled item. */
public final class ScrollItemState {
    /** No committed drawable item is available. */
    public static final ScrollItemState EMPTY = new ScrollItemState(-1, -1, -1, ScrollState.idle);

    private final int mCurrent;
    private final int mTarget;
    private final int mSettled;
    private final ScrollState mScrollState;

    /**
     * Creates an immutable scroll-item snapshot.
     *
     * @param current current item position at the alignment line, or {@code -1}
     * @param target active destination item position, or {@code -1}
     * @param settled most recently settled item position, or {@code -1}
     * @param scrollState current motion state
     */
    public ScrollItemState(
            final int current, final int target, final int settled, final ScrollState scrollState) {
        mCurrent = current;
        mTarget = target;
        mSettled = settled;
        mScrollState = java.util.Objects.requireNonNull(scrollState);
    }

    boolean matches(
            final int current, final int target, final int settled, final ScrollState motion) {
        return mCurrent == current
                && mTarget == target
                && mSettled == settled
                && mScrollState == motion;
    }

    @Override
    public boolean equals(final Object other) {
        if (!(other instanceof ScrollItemState)) return false;
        final ScrollItemState state = (ScrollItemState) other;
        return matches(state.mCurrent, state.mTarget, state.mSettled, state.mScrollState);
    }

    @Override
    public int hashCode() {
        return ((mCurrent * 31 + mTarget) * 31 + mSettled) * 31 + mScrollState.hashCode();
    }

    /**
     * The viewport item at the alignment line, or the first visible item on a free-scrolling host.
     *
     * @return current adapter position, or {@code -1} when unavailable
     */
    public int getCurrentPosition() {
        return mCurrent;
    }

    /**
     * The accepted or provisional destination, or -1 when the motion has no item target.
     *
     * @return target adapter position, or {@code -1}
     */
    public int getTargetPosition() {
        return mTarget;
    }

    /**
     * The item from the last committed idle viewport, or -1 before it settles.
     *
     * @return last settled adapter position, or {@code -1}
     */
    public int getSettledPosition() {
        return mSettled;
    }

    /**
     * Returns the collection's motion state for this snapshot.
     *
     * @return scroll motion state
     */
    public ScrollState getScrollState() {
        return mScrollState;
    }
}
