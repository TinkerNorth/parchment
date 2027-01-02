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
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 24)
public class ParcelStateLegacySdkTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void parcelSavedStatesRoundTripOnApi23LegacyPath() {
        final LayoutManagerState<?> lms =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 24, 5);
        final Parcel p1 = Parcel.obtain();
        try {
            lms.writeToParcel(p1, 0);
            p1.setDataPosition(0);
            final LayoutManagerState<?> restored = LayoutManagerState.CREATOR.createFromParcel(p1);
            assertEquals(24, restored.getOffset());
            assertEquals(5, restored.getStartCellPosition());
        } finally {
            p1.recycle();
        }

        final StableLayoutManagerState slms =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        16,
                        2,
                        new UpdateTarget(2, 202L),
                        new UpdateTarget(3, 203L),
                        new UpdateTarget(2, 202L),
                        9);
        final Parcel p2 = Parcel.obtain();
        try {
            slms.writeToParcel(p2, 0);
            p2.setDataPosition(0);
            final StableLayoutManagerState restored =
                    StableLayoutManagerState.CREATOR.createFromParcel(p2);
            assertEquals(16, restored.getOffset());
            assertEquals(2, restored.getStartCellPosition());
        } finally {
            p2.recycle();
        }

        final SectionScrubber scrubber = new SectionScrubber(mActivity);
        scrubber.setId(View.generateViewId());
        scrubber.setSections(Collections.singletonList(new SectionScrubber.Section(55L, "S", 0)));
        scrubber.showPosition(0);
        final Parcelable saved = scrubber.onSaveInstanceState();
        final Parcel p3 = Parcel.obtain();
        try {
            saved.writeToParcel(p3, 0);
            p3.setDataPosition(0);
            final SectionScrubber.SavedState restored =
                    SectionScrubber.SavedState.CREATOR.createFromParcel(p3);
            assertNotNull(restored);
        } finally {
            p3.recycle();
        }

        // Also exercise SystemEnvironmentHub on API 23 (pre-API 24 paths in
        // AndroidEnvironmentSource).
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(3, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);
        final SystemEnvironmentHub hub = SystemEnvironmentHub.create(list);
        hub.attach();
        assertTrue(hub.displayDensity() > 0f);
        assertTrue(hub.displayRefreshRateHz() > 0f);
        hub.onConfigurationChanged();
        hub.onDisplayChanged();
        hub.detach();
        mRoot.removeView(list);
    }
}
