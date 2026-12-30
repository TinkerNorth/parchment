// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.spatial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Current card order and pins. Dismiss history belongs to the gesture controller. */
public final class SpatialGalleryState {
    private final List<Long> mCatalog;
    private final List<Long> mDeck = new ArrayList<>();
    private final Set<Long> mPinned = new HashSet<>();
    private final List<Long> mOrder = Collections.unmodifiableList(mDeck);
    private final Set<Long> mPins = Collections.unmodifiableSet(mPinned);

    public SpatialGalleryState(final List<Long> catalog) {
        mCatalog = new ArrayList<>(catalog);
        reset();
    }

    public void reset() {
        mDeck.clear();
        mDeck.addAll(mCatalog);
    }

    public List<Long> order() {
        return mOrder;
    }

    public Set<Long> pins() {
        return mPins;
    }

    public void restore(final long[] order, final long[] pins) {
        if (order == null) {
            reset();
        } else {
            mDeck.clear();
            for (final long id : order) {
                final Long key = Long.valueOf(id);
                if (mCatalog.contains(key) && !mDeck.contains(key)) {
                    mDeck.add(key);
                }
            }
        }
        mPinned.clear();
        if (pins != null) {
            for (final long id : pins) {
                final Long key = Long.valueOf(id);
                if (mCatalog.contains(key)) {
                    mPinned.add(key);
                }
            }
        }
    }

    public boolean togglePin(final Long id) {
        if (!mCatalog.contains(id) || mPinned.remove(id)) {
            return false;
        }
        return mPinned.add(id);
    }

    public boolean dismiss(final Long id) {
        return mDeck.remove(id);
    }

    public void restoreToFront(final Long id) {
        if (mCatalog.contains(id)) {
            mDeck.remove(id);
            mDeck.add(0, id);
        }
    }
}
