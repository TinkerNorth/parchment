// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Base data-set observer registered with an {@link AdapterViewManager}. */
public abstract class AdapterViewDataSetObserver extends ItemUpdateObserver {

    /** Coordinator managing the active adapter and recycled views. */
    protected final AdapterViewManager mAdapterViewManager;

    /**
     * Creates and registers an observer with the given manager.
     *
     * @param adapterViewManager coordinator to observe
     */
    public AdapterViewDataSetObserver(final AdapterViewManager adapterViewManager) {
        mAdapterViewManager = adapterViewManager;
        mAdapterViewManager.registerDataSetObserver(this);
    }

    /** Registers this observer with the adapter view manager. */
    public void listenForDataSetChanges() {
        mAdapterViewManager.registerDataSetObserver(this);
    }

    /** Called when the observed adapter notifies a structural or full data change. */
    protected abstract void onDataSetChanged();

    /** Unregisters this observer from the adapter view manager. */
    public void destroy() {
        mAdapterViewManager.unregisterDataSetObserver(this);
    }

    @Override
    public void onChanged() {
        onDataSetChanged();
    }

    @Override
    public void onInvalidated() {
        onDataSetChanged();
    }

    /**
     * Returns the observed adapter view manager.
     *
     * @return associated adapter view manager
     */
    protected AdapterViewManager getAdapterViewManager() {
        return mAdapterViewManager;
    }
}
