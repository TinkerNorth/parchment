// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;

final class Parcels {
    private static final int NO_FLAGS = 0;
    private static final int PARCEL_START = 0;

    private Parcels() {}

    static Parcelable roundTrip(final Parcelable value, final ClassLoader loader) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(value, NO_FLAGS);
            parcel.setDataPosition(PARCEL_START);
            final Parcelable restored = readParcelable(parcel, loader);
            if (restored == null) {
                throw new IllegalStateException("Parcel round-trip produced null state");
            }
            return restored;
        } finally {
            parcel.recycle();
        }
    }

    static Bundle roundTripBundle(final Bundle value, final ClassLoader loader) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(value);
            parcel.setDataPosition(PARCEL_START);
            final Bundle restored = parcel.readBundle(loader);
            if (restored == null) {
                throw new IllegalStateException("Parcel round-trip produced null bundle");
            }
            return restored;
        } finally {
            parcel.recycle();
        }
    }

    static SparseArray<Parcelable> roundTripView(final View view, final ClassLoader loader) {
        final SparseArray<Parcelable> state = new SparseArray<>();
        view.saveHierarchyState(state);
        final int viewId = view.getId();
        final Parcelable saved = state.get(viewId);
        if (saved == null) {
            throw new IllegalStateException("View saved no hierarchy state");
        }
        final Parcelable restored = roundTrip(saved, loader);
        state.put(viewId, restored);
        return state;
    }

    private static Parcelable readParcelable(final Parcel parcel, final ClassLoader loader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return parcel.readParcelable(loader, Parcelable.class);
        }
        return readLegacyParcelable(parcel, loader);
    }

    @SuppressWarnings(
            "deprecation") // API 21-32 expose only the untyped readParcelable(ClassLoader) method.
    private static Parcelable readLegacyParcelable(final Parcel parcel, final ClassLoader loader) {
        return parcel.readParcelable(loader);
    }
}
