// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;
import androidx.customview.poolingcontainer.PoolingContainer;
import mobi.parchment.widget.adapterview.RowLifecycle;

/** An adapter row whose descendants can participate in the AndroidX pooling-container lifecycle. */
public final class PooledRowLayout extends FrameLayout implements RowLifecycle {
    public PooledRowLayout(final Context context) {
        this(context, null);
    }

    public PooledRowLayout(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        PoolingContainer.setPoolingContainer(this, true);
    }

    @Override
    public void onRowReleased() {
        PoolingContainer.callPoolingContainerOnRelease(this);
    }
}
