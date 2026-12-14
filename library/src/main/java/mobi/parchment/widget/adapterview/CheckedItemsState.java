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
    private final CheckedIds mIds;

    CheckedItemsState(final Parcelable layout, final CheckedIds ids) {
        super(nonNullSuperState(layout));
        mIds = nonNullIds(ids);
    }

    private CheckedItemsState(final Parcelable layout, final Parcel parcel) {
        super(nonNullSuperState(layout));
        mIds = CheckedIds.readFrom(parcel);
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private CheckedItemsState(final Parcel parcel, final ClassLoader loader) {
        super(parcel, loader);
        mIds = CheckedIds.readFrom(parcel);
    }

    static CheckedItemsState readLegacy(
            final Parcel parcel, final ClassLoader loader, final int sdkInt) {
        final ClassLoader resolved = resolveLoader(loader);
        final Parcelable layout = readLegacySuperState(parcel, resolved);
        if (sdkInt >= Build.VERSION_CODES.M) {
            parcel.readString();
        }
        return new CheckedItemsState(layout, parcel);
    }

    long[] ids() {
        return mIds.ids();
    }

    @Override
    public void writeToParcel(final Parcel parcel, final int flags) {
        super.writeToParcel(parcel, flags);
        mIds.writeTo(parcel);
    }

    private static ClassLoader resolveLoader(final ClassLoader loader) {
        return loader == null ? CheckedItemsState.class.getClassLoader() : loader;
    }

    private static Parcelable nonNullSuperState(final Parcelable layout) {
        return layout == null ? EMPTY_STATE : layout;
    }

    private static CheckedIds nonNullIds(final CheckedIds ids) {
        return ids == null ? CheckedIds.EXTERNAL : ids;
    }

    @SuppressWarnings("deprecation") // API 21–23 do not provide the superclass loader constructor.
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
            final ClassLoader resolved = resolveLoader(loader);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                return new CheckedItemsState(parcel, resolved);
            }
            return readLegacy(parcel, resolved, Build.VERSION.SDK_INT);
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
