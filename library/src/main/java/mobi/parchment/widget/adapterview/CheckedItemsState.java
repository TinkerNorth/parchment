// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;
import androidx.annotation.RequiresApi;

/** Adds stable checked IDs to an otherwise ordinary collection layout state. */
public final class CheckedItemsState extends View.BaseSavedState {
    private final long[] mIds;

    CheckedItemsState(final Parcelable layout, final long[] ids) {
        super(layout);
        mIds = ids;
    }

    private CheckedItemsState(final Parcel parcel) {
        super(parcel);
        mIds = parcel.createLongArray();
    }

    @RequiresApi(24)
    private CheckedItemsState(final Parcel parcel, final ClassLoader loader) {
        super(parcel, loader);
        mIds = parcel.createLongArray();
    }

    long[] ids() {
        return mIds;
    }

    @Override
    public void writeToParcel(final Parcel parcel, final int flags) {
        super.writeToParcel(parcel, flags);
        parcel.writeLongArray(mIds);
    }

    public static final Parcelable.ClassLoaderCreator<CheckedItemsState> CREATOR =
            new StateCreator();

    private static final class StateCreator
            implements Parcelable.ClassLoaderCreator<CheckedItemsState> {
        @Override
        public CheckedItemsState createFromParcel(final Parcel parcel, final ClassLoader loader) {
            if (Build.VERSION.SDK_INT >= 24)
                return new CheckedItemsState(
                        parcel, loader == null ? CheckedItemsState.class.getClassLoader() : loader);
            return new CheckedItemsState(parcel);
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
