// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Parcel;
import android.os.Parcelable;

/** Saved item anchors and optional stable identities for an adapter viewport. */
public final class StableLayoutManagerState extends LayoutManagerState<Object> {
    private static final int POSITION_WITHOUT_ID = -2;

    private final UpdateTarget mAnchor;
    private final UpdateTarget mSelection;
    private final UpdateTarget mFocus;
    private final int mDescendantId;

    StableLayoutManagerState(
            final Parcelable superState,
            final int offset,
            final int start,
            final UpdateTarget anchor,
            final UpdateTarget selection,
            final UpdateTarget focus,
            final int descendantId) {
        super(superState, offset, start);
        mAnchor = UpdateTarget.copy(anchor);
        mSelection = UpdateTarget.copy(selection);
        mFocus = UpdateTarget.copy(focus);
        mDescendantId = descendantId;
    }

    private StableLayoutManagerState(final Parcel parcel) {
        super(parcel);
        mAnchor = readTarget(parcel);
        mSelection = readTarget(parcel);
        mFocus = readTarget(parcel);
        mDescendantId = parcel.readInt();
    }

    StableLayoutManagerState withSuperState(final Parcelable superState) {
        return new StableLayoutManagerState(
                superState,
                getOffset(),
                getStartCellPosition(),
                mAnchor,
                mSelection,
                mFocus,
                mDescendantId);
    }

    UpdateTarget anchor() {
        return UpdateTarget.copy(mAnchor);
    }

    UpdateTarget selection() {
        return UpdateTarget.copy(mSelection);
    }

    UpdateTarget focus() {
        return UpdateTarget.copy(mFocus);
    }

    int descendantId() {
        return mDescendantId;
    }

    @Override
    public void writeToParcel(final Parcel parcel, final int flags) {
        super.writeToParcel(parcel, flags);
        writeTarget(parcel, mAnchor);
        writeTarget(parcel, mSelection);
        writeTarget(parcel, mFocus);
        parcel.writeInt(mDescendantId);
    }

    private static void writeTarget(final Parcel parcel, final UpdateTarget target) {
        if (target == null) {
            parcel.writeInt(LayoutManager.INVALID_POSITION);
            return;
        }
        if (target.getId() == null) {
            parcel.writeInt(POSITION_WITHOUT_ID);
            parcel.writeInt(target.getPosition());
            return;
        }
        parcel.writeInt(target.getPosition());
        parcel.writeLong(target.getId());
    }

    private static UpdateTarget readTarget(final Parcel parcel) {
        final int position = parcel.readInt();
        if (position == LayoutManager.INVALID_POSITION) return null;
        if (position == POSITION_WITHOUT_ID) return new UpdateTarget(parcel.readInt(), null);
        return new UpdateTarget(position, parcel.readLong());
    }

    /** Parcel creator for restoring saved stable-anchor layout state. */
    public static final Parcelable.Creator<StableLayoutManagerState> CREATOR = new StateCreator();

    private static final class StateCreator
            implements Parcelable.Creator<StableLayoutManagerState> {
        @Override
        public StableLayoutManagerState createFromParcel(final Parcel parcel) {
            return new StableLayoutManagerState(parcel);
        }

        @Override
        public StableLayoutManagerState[] newArray(final int size) {
            return new StableLayoutManagerState[size];
        }
    }
}
