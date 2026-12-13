// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;
import androidx.customview.poolingcontainer.PoolingContainer;
import mobi.parchment.widget.adapterview.RowLifecycle;

/** An adapter row whose descendants can participate in the AndroidX pooling-container lifecycle. */
public final class PooledRowLayout extends FrameLayout implements RowLifecycle {
    private final Children mChildren = new Children();

    /**
     * Creates a pooling-container row layout.
     *
     * @param context view context
     */
    public PooledRowLayout(final Context context) {
        this(context, null);
    }

    /**
     * Creates a pooling-container row layout from XML attributes.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     */
    public PooledRowLayout(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        PoolingContainer.setPoolingContainer(this, true);
        super.setOnHierarchyChangeListener(mChildren);
    }

    @Override
    public void setOnHierarchyChangeListener(final OnHierarchyChangeListener listener) {
        mChildren.mListener = listener;
    }

    private static final class Children implements OnHierarchyChangeListener {
        private OnHierarchyChangeListener mListener;

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            if (mListener != null) mListener.onChildViewAdded(parent, child);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            PoolingContainer.callPoolingContainerOnRelease(child);
            if (mListener != null) mListener.onChildViewRemoved(parent, child);
        }
    }

    @Override
    public void onRowReleased() {
        PoolingContainer.callPoolingContainerOnRelease(this);
    }
}
