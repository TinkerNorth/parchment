// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;

/** Adds stable checked IDs to an otherwise ordinary collection layout state. */
public final class CheckedItemsState implements Parcelable {
    private static final int NO_CONTENTS = 0;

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

    static CheckedItemsState readFromParcel(
            final Parcel parcel, final ClassLoader loader, final int sdkInt) {
        final ClassLoader resolved = resolveLoader(loader);
        final Parcelable layout = readSuperState(parcel, resolved, sdkInt);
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
        parcel.writeParcelable(mSuperState, flags);
        mIds.writeTo(parcel);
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

    private static Parcelable readSuperState(
            final Parcel parcel, final ClassLoader loader, final int sdkInt) {
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return parcel.readParcelable(loader, Parcelable.class);
        }
        return readLegacySuperState(parcel, loader);
    }

    @SuppressWarnings("deprecation") // API 21–32 do not provide typed Parcel.readParcelable.
    private static Parcelable readLegacySuperState(final Parcel parcel, final ClassLoader loader) {
        return parcel.readParcelable(loader);
    }

    /** Parcel creator for restoring saved checked-item state. */
    public static final Parcelable.ClassLoaderCreator<CheckedItemsState> CREATOR =
            new StateCreator();

    private static final class StateCreator
            implements Parcelable.ClassLoaderCreator<CheckedItemsState> {
        @Override
        public CheckedItemsState createFromParcel(final Parcel parcel, final ClassLoader loader) {
            return readFromParcel(parcel, loader, Build.VERSION.SDK_INT);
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
