// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class ParcelableClassLoaderCreatorTest {

    @Test
    public void creatorFieldDeclaredTypeRemainsCreatorWhileImplementingClassLoaderCreator()
            throws Exception {
        final Class<?>[] stateClasses =
                new Class<?>[] {
                    LayoutManagerState.class,
                    StableLayoutManagerState.class,
                    SectionScrubber.SavedState.class
                };
        for (final Class<?> cls : stateClasses) {
            final Field creatorField = cls.getField("CREATOR");
            assertEquals(
                    cls.getName() + ".CREATOR declared field type must remain Parcelable.Creator",
                    Parcelable.Creator.class,
                    creatorField.getType());
            final Object creator = creatorField.get(null);
            assertTrue(
                    cls.getName() + ".CREATOR must implement Parcelable.ClassLoaderCreator",
                    creator instanceof Parcelable.ClassLoaderCreator<?>);
        }
    }

    @Test
    public void layoutManagerStateRoundTripsWithExplicitAndNullClassLoader() {
        final LayoutManagerState<?> original =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -42, 17);
        @SuppressWarnings("unchecked")
        final Parcelable.ClassLoaderCreator<LayoutManagerState<?>> creator =
                (Parcelable.ClassLoaderCreator<LayoutManagerState<?>>) LayoutManagerState.CREATOR;

        final Parcel parcel1 = Parcel.obtain();
        try {
            original.writeToParcel(parcel1, 0);
            parcel1.setDataPosition(0);
            final LayoutManagerState<?> restored =
                    creator.createFromParcel(parcel1, LayoutManagerState.class.getClassLoader());
            assertEquals(-42, restored.getOffset());
            assertEquals(17, restored.getStartCellPosition());
        } finally {
            parcel1.recycle();
        }

        final Parcel parcel2 = Parcel.obtain();
        try {
            original.writeToParcel(parcel2, 0);
            parcel2.setDataPosition(0);
            final LayoutManagerState<?> restoredNullLoader =
                    creator.createFromParcel(parcel2, null);
            assertEquals(-42, restoredNullLoader.getOffset());
            assertEquals(17, restoredNullLoader.getStartCellPosition());
        } finally {
            parcel2.recycle();
        }

        assertEquals(3, LayoutManagerState.CREATOR.newArray(3).length);
    }

    @Test
    public void stableLayoutManagerStateRoundTripsWithClassLoader() {
        final StableLayoutManagerState original =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        -12,
                        9,
                        new UpdateTarget(9, 9001L),
                        new UpdateTarget(10, 9002L),
                        new UpdateTarget(11, 9003L),
                        77);
        @SuppressWarnings("unchecked")
        final Parcelable.ClassLoaderCreator<StableLayoutManagerState> creator =
                (Parcelable.ClassLoaderCreator<StableLayoutManagerState>)
                        StableLayoutManagerState.CREATOR;

        final Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            final StableLayoutManagerState restored =
                    creator.createFromParcel(
                            parcel, StableLayoutManagerState.class.getClassLoader());
            assertEquals(-12, restored.getOffset());
            assertEquals(9, restored.getStartCellPosition());
            assertEquals(Long.valueOf(9001L), restored.anchor().getId());
            assertEquals(Long.valueOf(9002L), restored.selection().getId());
            assertEquals(Long.valueOf(9003L), restored.focus().getId());
            assertEquals(77, restored.descendantId());
        } finally {
            parcel.recycle();
        }

        assertEquals(2, StableLayoutManagerState.CREATOR.newArray(2).length);
    }

    @Test
    public void sectionScrubberSavedStateRoundTripsWithClassLoader() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final SectionScrubber scrubber = new SectionScrubber(activity);
        scrubber.setId(View.generateViewId());
        final Parcelable saved = scrubber.onSaveInstanceState();
        assertTrue(saved instanceof SectionScrubber.SavedState);
        @SuppressWarnings("unchecked")
        final Parcelable.ClassLoaderCreator<SectionScrubber.SavedState> creator =
                (Parcelable.ClassLoaderCreator<SectionScrubber.SavedState>)
                        SectionScrubber.SavedState.CREATOR;

        final Parcel parcel = Parcel.obtain();
        try {
            saved.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            final SectionScrubber.SavedState restored =
                    creator.createFromParcel(
                            parcel, SectionScrubber.SavedState.class.getClassLoader());
            assertNotNull(restored);
            scrubber.onRestoreInstanceState(restored);
        } finally {
            parcel.recycle();
        }

        assertEquals(4, SectionScrubber.SavedState.CREATOR.newArray(4).length);
    }
}
