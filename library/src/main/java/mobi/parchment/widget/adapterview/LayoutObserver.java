// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

// Android walks the live observer list backwards. Removing two observers in a callback can
// leave it reading past the end, so the layout and its attached view share one registration.
final class LayoutObserver extends ItemUpdateObserver implements SharedDataSetObserverHost {
    private static final int OUTSIDE_UPDATE = -1;
    private final LayoutManager<?> mLayout;
    private final AdapterViewManager mManager;
    private ItemUpdateObserver mHost;
    private int mAttachment;
    private int mResetGeneration;
    private int mDeferredPrepend = OUTSIDE_UPDATE;
    private boolean mListening;

    LayoutObserver(final LayoutManager<?> layout) {
        mLayout = layout;
        mManager = layout.mAdapterViewManager;
    }

    void setListening(final boolean listening) {
        mListening = listening;
        updateRegistration();
    }

    @Override
    public boolean ownsSharedObserver(final AdapterViewManager manager) {
        return mManager == manager;
    }

    @Override
    public void setSharedObserverListening(final boolean listening) {
        setListening(listening);
    }

    void setHost(final ItemUpdateObserver host) {
        mHost = host;
        mAttachment++;
        updateRegistration();
    }

    private void updateRegistration() {
        mManager.setRawDataSetObserverRegistered(this, mListening || mHost != null);
    }

    @Override
    public void onChanged() {
        dispatch(null, false);
    }

    @Override
    public void onInvalidated() {
        dispatch(null, true);
    }

    @Override
    void onItemsUpdated(final AdapterUpdate update) {
        dispatch(update, false);
    }

    int resetGeneration() {
        return mResetGeneration;
    }

    boolean deferPrepend(final int count) {
        if (mDeferredPrepend != 0) return false;
        mDeferredPrepend = count;
        return true;
    }

    private void dispatch(final AdapterUpdate update, final boolean invalidated) {
        final int previous = mDeferredPrepend;
        mDeferredPrepend = 0;
        try {
            deliverUpdate(update, invalidated);
        } finally {
            mDeferredPrepend = previous;
        }
    }

    private void deliverUpdate(final AdapterUpdate update, final boolean invalidated) {
        if (update == null) mResetGeneration++;
        final int reset = mResetGeneration;
        final int swap = mManager.adapterSwapGeneration();
        final int attachment = mAttachment;
        if (mListening) deliver(mLayout, update, invalidated);
        if (mHost != null
                && reset == mResetGeneration
                && isAttachmentCurrent(attachment)
                && mManager.isAdapterSwapCurrent(swap)) {
            deliver(mHost, update, invalidated);
        }
        if (mDeferredPrepend > 0
                && reset == mResetGeneration
                && mManager.isAdapterSwapCurrent(swap)) {
            mLayout.onItemsPrependedGeometry(mDeferredPrepend);
        }
    }

    private boolean isAttachmentCurrent(final int attachment) {
        return mAttachment == attachment;
    }

    private static void deliver(
            final ItemUpdateObserver observer,
            final AdapterUpdate update,
            final boolean invalidated) {
        if (invalidated) observer.onInvalidated();
        else if (update != null) observer.onItemsUpdated(update);
        else observer.onChanged();
    }
}
