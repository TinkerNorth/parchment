// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Remembers an identity while a fresh layout is pending. */
final class UpdateTarget {
    private int mPosition;
    private Long mId;

    UpdateTarget(final int position, final Long id) {
        mPosition = position;
        mId = id;
    }

    static UpdateTarget forDrawnView(final View view, final LayoutManager<?> layout) {
        final int position = layout.getPosition(view);
        final Long id = layout.getAdapterViewManager().getBoundId(view);
        return new UpdateTarget(position, id);
    }

    static UpdateTarget copy(final UpdateTarget source) {
        if (source == null || source.mPosition == LayoutManager.INVALID_POSITION) return null;
        return new UpdateTarget(source.mPosition, source.mId);
    }

    Long getId() {
        return mId;
    }

    int getPosition() {
        return mPosition;
    }

    void apply(
            final AdapterUpdate update,
            final AdapterViewManager adapter,
            final boolean chooseNeighbor) {
        if (mPosition == LayoutManager.INVALID_POSITION) return;
        final int previous = mPosition;
        if (update != null) {
            mPosition = update.mapPosition(previous);
        } else if (mId == null && !adapter.hasStableIds()) {
            if (previous >= adapter.getAdapterCount()) mPosition = LayoutManager.INVALID_POSITION;
        } else {
            mPosition = adapter.findStableId(mId, previous);
        }
        if (mPosition == LayoutManager.INVALID_POSITION && chooseNeighbor) {
            mPosition = Math.min(previous, adapter.getAdapterCount() - 1);
        }
        mId = adapter.stableIdAt(mPosition);
    }
}
