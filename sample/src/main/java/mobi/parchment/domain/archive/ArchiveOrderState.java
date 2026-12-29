// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.archive;

import java.util.ArrayList;
import java.util.List;

/** Reordering and single-step undo use print identities so moves do not invalidate the anchor. */
public final class ArchiveOrderState {
    public static final int NONE = -1;
    private final int mCount;
    private final ArrayList<Integer> mOrder = new ArrayList<>();
    private int mOpen = NONE;
    private int mMoving = NONE;
    private int mArchived = NONE;
    private int mNext = NONE;

    public ArchiveOrderState(final int count) {
        mCount = count;
        reset();
    }

    private void reset() {
        mOrder.clear();
        for (int print = 0; print < mCount; print++) {
            mOrder.add(print);
        }
        mOpen = NONE;
        mMoving = NONE;
        mArchived = NONE;
        mNext = NONE;
    }

    public void restore(
            final List<Integer> order,
            final int open,
            final int archived,
            final int next,
            final int moving) {
        if (order == null || !validOrder(order)) {
            reset();
            return;
        }
        mOrder.clear();
        mOrder.addAll(order);
        mOpen = mOrder.contains(open) ? open : NONE;
        mMoving = mOrder.contains(moving) ? moving : NONE;
        mArchived = validId(archived) && !mOrder.contains(archived) ? archived : NONE;
        mNext = mArchived != NONE && mOrder.contains(next) ? next : NONE;
    }

    private boolean validOrder(final List<Integer> order) {
        final boolean[] seen = new boolean[mCount];
        for (final Integer print : order) {
            if (print == null || !validId(print) || seen[print]) {
                return false;
            }
            seen[print] = true;
        }
        return true;
    }

    private boolean validId(final int print) {
        return print >= 0 && print < mCount;
    }

    public ArrayList<Integer> snapshot() {
        return new ArrayList<>(mOrder);
    }

    public int size() {
        return mOrder.size();
    }

    public int printAt(final int position) {
        return mOrder.get(position);
    }

    public int indexOf(final int print) {
        return mOrder.indexOf(print);
    }

    public int open() {
        return mOpen;
    }

    public int moving() {
        return mMoving;
    }

    public int archived() {
        return mArchived;
    }

    public int next() {
        return mNext;
    }

    public void startMoving(final int position) {
        mMoving = printAt(position);
    }

    public void finishMoving() {
        mMoving = NONE;
    }

    public void move(final int from, final int to) {
        final int print = mOrder.remove(from);
        mOrder.add(to, print);
    }

    public void toggle(final int print) {
        mOpen = mOpen == print ? NONE : print;
    }

    public void archive(final int position) {
        mArchived = mOrder.remove(position);
        mNext = position < size() ? printAt(position) : NONE;
        mOpen = NONE;
        if (mMoving == mArchived) {
            finishMoving();
        }
    }

    public int undo() {
        if (mArchived == NONE) {
            return NONE;
        }
        final int next = indexOf(mNext);
        final int position = next < 0 ? size() : next;
        mOrder.add(position, mArchived);
        mArchived = NONE;
        mNext = NONE;
        return position;
    }
}
