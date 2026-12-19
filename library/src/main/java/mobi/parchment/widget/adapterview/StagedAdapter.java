// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

/**
 * Optional staged binding contract extending {@link TypedViewFactory} so Parchment can split view
 * creation, background data preparation, view binding, and measurement across separate frame idle
 * slices.
 *
 * <p>Adapters implementing this interface continue to satisfy {@link android.widget.Adapter} for
 * ordinary callers while allowing Parchment's prefetch pipeline to pause cleanly between stages
 * under tight frame deadlines and resume partially prepared views on demand.
 */
public interface StagedAdapter extends TypedViewFactory {
    /**
     * Binds the item at {@code position} into an already-created {@code view} on the main thread.
     *
     * @param position adapter item position to bind
     * @param view newly created or recycled child view of the matching item view type
     * @param parent collection parent view
     */
    @MainThread
    void bindView(int position, @NonNull View view, @NonNull ViewGroup parent);

    /**
     * Binds the item at {@code position} into {@code view} using an optional background-prepared
     * payload produced by {@link #prepareItem(int)}.
     *
     * <p>The default implementation ignores {@code prepared} and delegates to {@link #bindView(int,
     * View, ViewGroup)}.
     *
     * @param position adapter item position to bind
     * @param view newly created or recycled child view of the matching item view type
     * @param parent collection parent view
     * @param prepared background-prepared payload returned by {@link #prepareItem(int)}, or {@code
     *     null}
     */
    @MainThread
    default void bindView(
            final int position,
            @NonNull final View view,
            @NonNull final ViewGroup parent,
            final Object prepared) {
        bindView(position, view, parent);
    }

    /**
     * Computes immutable data needed to bind {@code position} on a background worker thread.
     *
     * <p>Only invoked when {@link #supportsAsyncPreparation()} returns {@code true}. Must be safe
     * to call concurrently with main-thread scrolling and must tolerate cancellation if the item is
     * invalidated or scrolled out of range before binding.
     *
     * @param position adapter item position to prepare
     * @return immutable prepared payload passed to {@link #bindView(int, View, ViewGroup, Object)},
     *     or {@code null}
     */
    @WorkerThread
    default Object prepareItem(final int position) {
        return null;
    }

    /**
     * Returns whether Parchment should invoke {@link #prepareItem(int)} off the main thread before
     * binding predicted items.
     *
     * @return {@code true} to enable background preparation via {@link #prepareItem(int)}
     */
    default boolean supportsAsyncPreparation() {
        return false;
    }
}
