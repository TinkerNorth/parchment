// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;

/**
 * Optional view-creation contract allowing adapters or standalone view factories to construct
 * unbound item views independently of item binding.
 *
 * <p>Implementations may be invoked on the main thread during staged prefetch view creation or on a
 * background thread by {@link AsyncPoolWarmer}. Implementations passed to {@link AsyncPoolWarmer}
 * must construct views safely off the main thread without touching main-thread-only state and must
 * tolerate a {@code null} {@code parent}.
 */
public interface TypedViewFactory {
    /**
     * Creates a new, unbound child view for {@code viewType}.
     *
     * <p>When invoked by {@link AsyncPoolWarmer}, this method runs on a background thread and
     * {@code parent} may be {@code null} when warming a standalone {@link SharedRowPool}.
     *
     * @param context host or themed context used to construct the view
     * @param parent collection parent view, or {@code null} when warming a standalone pool
     * @param viewType adapter item view type to construct
     * @return newly created unbound child view
     */
    @NonNull
    View createView(@NonNull Context context, ViewGroup parent, int viewType);
}
