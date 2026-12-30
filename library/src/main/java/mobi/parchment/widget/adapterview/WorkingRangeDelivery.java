// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Records the transitions actually seen by one observer. A callback may replace the current frame
 * before its peers see the same event. Update membership before calling out so even repeated
 * interruptions can diff from the last delivery to this observer.
 */
final class WorkingRangeDelivery {
    private final WorkingRangeSubscription mOwner;
    private final DeliveredPositions mPreload = new DeliveredPositions();
    private final DeliveredPositions mDisplay = new DeliveredPositions();
    private final DeliveredPositions mTrailing = new DeliveredPositions();

    WorkingRangeDelivery(final WorkingRangeSubscription owner) {
        mOwner = owner;
    }

    void send(final WorkingRangeTier tier, final int position, final boolean entering) {
        final OnWorkingRangeListener listener = mOwner.activeListener();
        if (listener == null) return;
        final DeliveredPositions delivered = positions(tier);
        if (entering) {
            if (delivered.add(position)) listener.onItemEnteredRange(position, tier);
        } else if (delivered.remove(position)) {
            listener.onItemExitedRange(position, tier);
        }
    }

    private DeliveredPositions positions(final WorkingRangeTier tier) {
        if (tier == WorkingRangeTier.PRELOAD) return mPreload;
        if (tier == WorkingRangeTier.DISPLAY) return mDisplay;
        return mTrailing;
    }

    /** Catch up a new observer or one whose previous transition was interrupted. */
    void reconcile(
            final WorkingRangeMath.Bounds previous,
            final WorkingRangeMath.Bounds target,
            final int generation,
            final boolean entering) {
        if (!reconcileTier(
                WorkingRangeTier.PRELOAD,
                previous.mPreloadFirst,
                target.mPreloadFirst,
                target.mPreloadLast,
                target.mPreloadWrapFirst,
                target.mPreloadWrapLast,
                generation,
                entering)) return;
        if (!reconcileTier(
                WorkingRangeTier.DISPLAY,
                previous.mDisplayFirst,
                target.mDisplayFirst,
                target.mDisplayLast,
                target.mDisplayWrapFirst,
                target.mDisplayWrapLast,
                generation,
                entering)) return;
        reconcileTier(
                WorkingRangeTier.TRAILING,
                previous.mTrailingFirst,
                target.mTrailingFirst,
                target.mTrailingLast,
                target.mTrailingWrapFirst,
                target.mTrailingWrapLast,
                generation,
                entering);
    }

    private boolean reconcileTier(
            final WorkingRangeTier tier,
            final int previousFirst,
            final int first,
            final int last,
            final int wrapFirst,
            final int wrapLast,
            final int generation,
            final boolean entering) {
        final DeliveredPositions delivered = positions(tier);
        if (entering) {
            return enterMissing(delivered, tier, first, last, generation)
                    && enterMissing(delivered, tier, wrapFirst, wrapLast, generation);
        }

        // Preserve the previous primary segment before its wrap. Other interrupted
        // transitions can leave delivered positions on either side of that seam.
        final int start = Math.max(0, previousFirst);
        return exitMissing(
                        delivered,
                        tier,
                        first,
                        last,
                        wrapFirst,
                        wrapLast,
                        start,
                        Integer.MAX_VALUE,
                        generation)
                && (start == 0
                        || exitMissing(
                                delivered,
                                tier,
                                first,
                                last,
                                wrapFirst,
                                wrapLast,
                                0,
                                start - 1,
                                generation));
    }

    private boolean exitMissing(
            final DeliveredPositions delivered,
            final WorkingRangeTier tier,
            final int first,
            final int last,
            final int wrapFirst,
            final int wrapLast,
            final int start,
            final int end,
            final int generation) {
        // Skip retained runs in a single step, even for million-item viewports.
        int position = delivered.firstAtOrAfter(start);
        while (position >= 0 && position <= end) {
            if (position >= first && position <= last) {
                position = last;
            } else if (position >= wrapFirst && position <= wrapLast) {
                position = wrapLast;
            } else {
                send(tier, position, false);
                if (!mOwner.canDeliver(generation)) return false;
            }
            if (position >= end) break;
            position = delivered.firstAtOrAfter(position + 1);
        }
        return true;
    }

    private boolean enterMissing(
            final DeliveredPositions delivered,
            final WorkingRangeTier tier,
            final int first,
            final int last,
            final int generation) {
        if (first < 0) return true;
        int position = delivered.firstMissingAtOrAfter(first);
        while (position >= 0 && position <= last) {
            send(tier, position, true);
            if (!mOwner.canDeliver(generation)) return false;
            if (position == last) break;
            position = delivered.firstMissingAtOrAfter(position + 1);
        }
        return true;
    }
}
