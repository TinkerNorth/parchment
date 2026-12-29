// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;

public final class PixelScrollControls
        implements View.OnClickListener,
                OnScrollListener,
                ViewTreeObserver.OnGlobalLayoutListener,
                View.OnAttachStateChangeListener {
    private static final int NUDGE = 48;
    private final AbstractAdapterView<?, ?> mHost;
    private final TextView mReadout;
    private ViewTreeObserver mObservedTree;
    private int mConsumed;
    private boolean mClosed;

    public PixelScrollControls(
            final AbstractAdapterView<?, ?> host, final View controls, final TextView readout) {
        mHost = host;
        mReadout = readout;
        controls.findViewById(R.id.pixel_forward).setOnClickListener(this);
        controls.findViewById(R.id.pixel_backward).setOnClickListener(this);
        controls.findViewById(R.id.pixel_place).setOnClickListener(this);
        controls.findViewById(R.id.pixel_stop).setOnClickListener(this);
        mReadout.setVisibility(View.VISIBLE);
        host.setOnScrollListener(this);
        host.addOnAttachStateChangeListener(this);
        attachGlobalLayoutListener();
        render();
    }

    private void attachGlobalLayoutListener() {
        removeGlobalLayoutListener();
        final ViewTreeObserver tree = mHost.getViewTreeObserver();
        if (tree.isAlive()) {
            mObservedTree = tree;
            tree.addOnGlobalLayoutListener(this);
        }
    }

    private void removeGlobalLayoutListener() {
        if (mObservedTree != null && mObservedTree.isAlive()) {
            mObservedTree.removeOnGlobalLayoutListener(this);
        }
        final ViewTreeObserver hostTree = mHost.getViewTreeObserver();
        if (hostTree != mObservedTree && hostTree.isAlive()) {
            hostTree.removeOnGlobalLayoutListener(this);
        }
        mObservedTree = null;
    }

    public void close() {
        if (mClosed) return;
        mClosed = true;
        removeGlobalLayoutListener();
        mHost.removeOnAttachStateChangeListener(this);
        mHost.setOnScrollListener(null);
    }

    @Override
    public void onViewAttachedToWindow(final View view) {
        if (!mClosed && view == mHost) {
            attachGlobalLayoutListener();
        }
    }

    @Override
    public void onViewDetachedFromWindow(final View view) {
        if (view == mHost) {
            removeGlobalLayoutListener();
        }
    }

    @Override
    public void onClick(final View button) {
        final int id = button.getId();
        if (id == R.id.pixel_place) mHost.scrollToPositionWithOffset(6, 24);
        else if (id == R.id.pixel_stop) mHost.stopScroll();
        else mConsumed = mHost.scrollByPixels(id == R.id.pixel_forward ? NUDGE : -NUDGE);
        render();
    }

    @Override
    public void onGlobalLayout() {
        render();
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> host, final int displacement) {
        render();
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> host, final ScrollState state) {
        render();
    }

    private void render() {
        final long offset = mHost.getScrollOffsetPixels();
        final String status =
                offset == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                        ? mReadout.getResources().getString(R.string.pixel_unavailable)
                        : mReadout.getResources()
                                .getString(R.string.pixel_result, offset, mConsumed);
        if (!status.contentEquals(mReadout.getText())) mReadout.setText(status);
    }
}
