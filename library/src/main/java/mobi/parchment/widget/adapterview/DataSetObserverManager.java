// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.database.DataSetObserver;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.Objects;

/** Re-registers {@link DataSetObserver} instances across adapter replacements. */
public class DataSetObserverManager {
    private final ArrayList<Registration> mObservers = new ArrayList<>(1);
    private Adapter mAdapter;
    private Adapter mObserved;
    private boolean mUpdating;
    private boolean mChanged;

    /** Creates an empty observer manager. */
    public DataSetObserverManager() {}

    /**
     * Replaces the observed adapter, moving all registered observers to the new adapter. Changes
     * requested from an adapter callback take effect when that callback returns.
     *
     * @param adapter new adapter, or {@code null}
     */
    public void setAdapter(final Adapter adapter) {
        if (adapter == mAdapter) return;
        mAdapter = adapter;
        reconcile();
    }

    /**
     * Registers a data-set observer with this manager and the active adapter, if any.
     *
     * @param dataSetObserver observer to register
     */
    public void registerDataSetObserver(final DataSetObserver dataSetObserver) {
        request(dataSetObserver, true);
    }

    /**
     * Unregisters a data-set observer from this manager and the active adapter, if any.
     *
     * @param dataSetObserver observer to unregister
     */
    public void unregisterDataSetObserver(final DataSetObserver dataSetObserver) {
        request(dataSetObserver, false);
    }

    private void request(final DataSetObserver observer, final boolean listen) {
        for (int i = 0; i < mObservers.size(); i++) {
            final Registration registration = mObservers.get(i);
            if (!Objects.equals(observer, registration.mObserver)) continue;
            if (registration.mRequested != listen) {
                registration.mRequested = listen;
                reconcile();
            }
            return;
        }
        if (!listen) return;
        mObservers.add(new Registration(observer));
        reconcile();
    }

    // A callback can run before or after super. Finish the in-flight operation exactly
    // once, then reconcile against the latest requested adapter and observer membership.
    private void reconcile() {
        if (mUpdating) {
            mChanged = true;
            return;
        }
        mUpdating = true;
        try {
            do {
                mChanged = false;
                for (int i = mObservers.size() - 1; i >= 0 && !mChanged; i--) {
                    final Registration registration = mObservers.get(i);
                    if (registration.mRegistered
                            && (!registration.mRequested || mObserved != mAdapter)) {
                        mObserved.unregisterDataSetObserver(registration.mObserver);
                        registration.mRegistered = false;
                    }
                    if (!registration.mRequested) mObservers.remove(i);
                }
                if (mChanged) continue;
                mObserved = mAdapter;
                if (mObserved == null) return;
                for (int i = 0; i < mObservers.size() && !mChanged; i++) {
                    final Registration registration = mObservers.get(i);
                    if (!registration.mRegistered) {
                        mObserved.registerDataSetObserver(registration.mObserver);
                        registration.mRegistered = true;
                    }
                }
            } while (mChanged);
        } finally {
            mUpdating = false;
        }
    }

    private static final class Registration {
        final DataSetObserver mObserver;
        boolean mRequested = true;
        boolean mRegistered;

        Registration(final DataSetObserver observer) {
            mObserver = observer;
        }
    }
}
