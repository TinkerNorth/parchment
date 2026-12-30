// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Observes changes to a collection's concentric speculative working ranges ({@link
 * WorkingRangeTier#PRELOAD}, {@link WorkingRangeTier#DISPLAY}, and {@link
 * WorkingRangeTier#TRAILING}) and predicted fling landing zones.
 *
 * <p>Each subscription tracks its own positions per tier. If a callback changes the range,
 * remaining transitions reflect the latest bounds and the events already delivered to that
 * listener. Closing a subscription stops callbacks immediately. Release any active work on close
 * because no final exits are sent.
 */
public interface OnWorkingRangeListener {
    /**
     * Called when the committed working-range bounds or scroll direction change.
     *
     * @param view host collection view that produced the snapshot
     * @param snapshot immutable snapshot of the active concentric working ranges
     */
    void onWorkingRangeChanged(@NonNull View view, @NonNull WorkingRangeSnapshot snapshot);

    /**
     * Called when an adapter position enters a speculative working-range tier.
     *
     * @param position adapter position entering {@code tier}
     * @param tier speculative working-range tier entered
     */
    default void onItemEnteredRange(final int position, @NonNull final WorkingRangeTier tier) {}

    /**
     * Called when an adapter position exits a speculative working-range tier.
     *
     * @param position adapter position exiting {@code tier}
     * @param tier speculative working-range tier exited
     */
    default void onItemExitedRange(final int position, @NonNull final WorkingRangeTier tier) {}
}
