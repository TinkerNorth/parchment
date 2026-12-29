// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;

/** Saved item anchors and optional stable identities for an adapter viewport. */
public final class StableLayoutManagerState extends LayoutManagerState<Object> {
    private static final int POSITION_WITHOUT_ID = -2;
    private static final int ALIGN_SELECTION = -2;
    private static final int PENDING_ALIGNMENT = Integer.MAX_VALUE;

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

    static StableLayoutManagerState beforeLayout(
            final Parcelable superState,
            final int offset,
            final int start,
            final UpdateTarget selection,
            final UpdateTarget focus,
            final int descendantId) {
        final boolean stable = selection.getId() != null;
        final boolean hasFocus = focus != null && focus.getPosition() >= 0;
        final UpdateTarget anchor = stable ? selection : null;
        final UpdateTarget saved = savedSelection(selection, hasFocus);
        final UpdateTarget control = hasFocus ? savedFocus(focus, stable) : null;
        final int descendant = hasFocus ? descendantId : ALIGN_SELECTION;
        return new StableLayoutManagerState(
                superState, offset, start, anchor, saved, control, descendant);
    }

    // Readers before 3.0 consume a long after every present position.
    private static UpdateTarget savedSelection(
            final UpdateTarget selection, final boolean focused) {
        final Long id = selection.getId();
        if (id != null) return focused ? new UpdateTarget(PENDING_ALIGNMENT, id) : selection;
        final int position = selection.getPosition();
        return new UpdateTarget(position, (long) position);
    }

    private static UpdateTarget savedFocus(final UpdateTarget focus, final boolean stable) {
        if (stable) return focus;
        return new UpdateTarget(PENDING_ALIGNMENT, (long) focus.getPosition());
    }

    boolean alignsSelection() {
        if (mSelection == null || mSelection.getId() == null) return false;
        if (mAnchor == null) return alignsPositionalSelection();
        if (!mSelection.getId().equals(mAnchor.getId())) return false;
        if (mFocus != null) return mSelection.getPosition() == PENDING_ALIGNMENT;
        return mDescendantId == ALIGN_SELECTION
                && mAnchor.getPosition() == mSelection.getPosition();
    }

    private boolean alignsPositionalSelection() {
        if (mSelection.getId() != mSelection.getPosition()) return false;
        if (mFocus == null) return mDescendantId == ALIGN_SELECTION;
        final Long position = mFocus.getId();
        return mFocus.getPosition() == PENDING_ALIGNMENT
                && position != null
                && position >= 0
                && position < Integer.MAX_VALUE;
    }

    UpdateTarget pendingSelection() {
        if (mAnchor != null) return anchor();
        return new UpdateTarget(mSelection.getPosition(), null);
    }

    UpdateTarget pendingFocus() {
        if (mFocus == null || mAnchor != null) return focus();
        return new UpdateTarget(mFocus.getId().intValue(), null);
    }

    private StableLayoutManagerState(final Parcel parcel) {
        super(parcel);
        mAnchor = readTarget(parcel);
        mSelection = readTarget(parcel);
        mFocus = readTarget(parcel);
        mDescendantId = parcel.readInt();
    }

    private StableLayoutManagerState(final Parcelable superState, final Parcel parcel) {
        super(superState, parcel);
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
            implements Parcelable.ClassLoaderCreator<StableLayoutManagerState> {
        @Override
        public StableLayoutManagerState createFromParcel(
                final Parcel parcel, final ClassLoader loader) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                final ClassLoader resolved =
                        loader != null ? loader : StableLayoutManagerState.class.getClassLoader();
                return new StableLayoutManagerState(readSuperState(parcel, resolved), parcel);
            }
            return new StableLayoutManagerState(parcel);
        }

        @Override
        public StableLayoutManagerState createFromParcel(final Parcel parcel) {
            return createFromParcel(parcel, StableLayoutManagerState.class.getClassLoader());
        }

        @Override
        public StableLayoutManagerState[] newArray(final int size) {
            return new StableLayoutManagerState[size];
        }
    }
}
