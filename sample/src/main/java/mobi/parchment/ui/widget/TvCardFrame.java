// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.widget.adapterview.RowLifecycle;

/**
 * Recycling-safe focusable TV card container that resets GPU focus lift transforms when unbound or
 * released back into {@link mobi.parchment.widget.adapterview.SharedRowPool}.
 */
public final class TvCardFrame extends FrameLayout implements RowLifecycle {
    public TvCardFrame(@NonNull final Context context) {
        super(context);
    }

    public TvCardFrame(@NonNull final Context context, @Nullable final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public void onRowUnbound() {
        TvFocusHelper.resetForRecycle(this);
    }

    @Override
    public void onRowReleased() {
        TvFocusHelper.resetForRecycle(this);
    }
}
