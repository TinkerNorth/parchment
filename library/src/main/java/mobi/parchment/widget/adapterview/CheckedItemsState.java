// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.BadParcelableException;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;

/** Adds stable checked IDs to an otherwise ordinary collection layout state. */
public final class CheckedItemsState implements Parcelable {
    private static final int NO_CONTENTS = 0;
    static final int SUPER_EMPTY = 0;
    static final int SUPER_STABLE_LAYOUT = 1;
    static final int SUPER_LAYOUT = 2;
    static final int SUPER_VALUE = 3;

    private final Parcelable mSuperState;
    private final CheckedIds mIds;

    CheckedItemsState(final Parcelable layout, final CheckedIds ids) {
        mSuperState = nonNullSuperState(layout);
        mIds = nonNullIds(ids);
    }

    private CheckedItemsState(final Parcelable layout, final Parcel parcel) {
        mSuperState = nonNullSuperState(layout);
        mIds = CheckedIds.readFrom(parcel);
    }

    static CheckedItemsState readFromParcel(final Parcel parcel, final ClassLoader loader) {
        final ClassLoader resolved = resolveLoader(loader);
        final Parcelable layout = readSuperState(parcel, resolved);
        return new CheckedItemsState(layout, parcel);
    }

    /**
     * Returns the wrapped layout state restored ahead of checked item identities.
     *
     * @return wrapped layout state, or {@link View.BaseSavedState#EMPTY_STATE}
     */
    public Parcelable getSuperState() {
        return mSuperState;
    }

    long[] ids() {
        return mIds.ids();
    }

    @Override
    public int describeContents() {
        return NO_CONTENTS;
    }

    @Override
    public void writeToParcel(final Parcel parcel, final int flags) {
        writeSuperState(parcel, mSuperState, flags);
        mIds.writeTo(parcel);
    }

    static void writeSuperState(final Parcel parcel, final Parcelable layout, final int flags) {
        final Parcelable safe = nonNullSuperState(layout);
        if (safe == View.BaseSavedState.EMPTY_STATE) {
            parcel.writeInt(SUPER_EMPTY);
        } else if (safe.getClass() == StableLayoutManagerState.class) {
            parcel.writeInt(SUPER_STABLE_LAYOUT);
            safe.writeToParcel(parcel, flags);
        } else if (safe.getClass() == LayoutManagerState.class) {
            parcel.writeInt(SUPER_LAYOUT);
            safe.writeToParcel(parcel, flags);
        } else {
            parcel.writeInt(SUPER_VALUE);
            parcel.writeValue(safe);
        }
    }

    private static ClassLoader resolveLoader(final ClassLoader loader) {
        return loader == null ? CheckedItemsState.class.getClassLoader() : loader;
    }

    private static Parcelable nonNullSuperState(final Parcelable layout) {
        return layout == null ? View.BaseSavedState.EMPTY_STATE : layout;
    }

    private static CheckedIds nonNullIds(final CheckedIds ids) {
        return ids == null ? CheckedIds.EXTERNAL : ids;
    }

    private static Parcelable readSuperState(final Parcel parcel, final ClassLoader loader) {
        final int kind = parcel.readInt();
        switch (kind) {
            case SUPER_EMPTY:
                return View.BaseSavedState.EMPTY_STATE;
            case SUPER_STABLE_LAYOUT:
                return StableLayoutManagerState.CREATOR.createFromParcel(parcel);
            case SUPER_LAYOUT:
                return LayoutManagerState.CREATOR.createFromParcel(parcel);
            case SUPER_VALUE:
                final Object value = parcel.readValue(loader);
                return value instanceof Parcelable
                        ? (Parcelable) value
                        : View.BaseSavedState.EMPTY_STATE;
            default:
                throw new BadParcelableException(
                        "Unknown CheckedItemsState super state kind: " + kind);
        }
    }

    /** Parcel creator for restoring saved checked-item state. */
    public static final Parcelable.ClassLoaderCreator<CheckedItemsState> CREATOR =
            new StateCreator();

    private static final class StateCreator
            implements Parcelable.ClassLoaderCreator<CheckedItemsState> {
        @Override
        public CheckedItemsState createFromParcel(final Parcel parcel, final ClassLoader loader) {
            return readFromParcel(parcel, loader);
        }

        @Override
        public CheckedItemsState createFromParcel(final Parcel parcel) {
            return createFromParcel(parcel, CheckedItemsState.class.getClassLoader());
        }

        @Override
        public CheckedItemsState[] newArray(final int size) {
            return new CheckedItemsState[size];
        }
    }
}
