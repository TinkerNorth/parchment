// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.Executor;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.RowLifecycle;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w393dp-h851dp-port-mdpi")
public final class SampleProcessDeathAndTrimTest {
    private static final int RUNNING_MODERATE = 5;
    private static final int RUNNING_LOW = 10;
    private static final int RUNNING_CRITICAL = 15;

    @Test
    public void coverFlowRetainsNonzeroScrollOffsetOnRecreation() {
        checkRestoredOffset(R.id.spatial_mode_cover_flow);
    }

    @Test
    public void cubePagerRetainsNonzeroScrollOffsetOnRecreation() {
        checkRestoredOffset(R.id.spatial_mode_cube);
    }

    private static void checkRestoredOffset(final int mode) {
        final ActivityController<SpatialGalleryActivity> screen =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            final SpatialGalleryActivity original = screen.get();
            original.findViewById(mode).performClick();
            idleMain();
            original.activeHost().scrollToPosition(5);
            idleMain();
            final long offset = original.activeHost().getScrollOffsetPixels();
            assertThat(offset).isPositive();
            screen.recreate();
            idleMain();
            final SpatialGalleryActivity restored = screen.get();
            assertThat(restored).isNotSameAs(original);
            assertThat(restored.currentMode()).isEqualTo(original.currentMode());
            assertThat(restored.activeHost().getScrollOffsetPixels()).isEqualTo(offset);
            assertThat(restored.activeHost().getId()).isNotEqualTo(View.NO_ID);
        } finally {
            screen.pause().stop().destroy();
        }
    }

    @Test
    public void freshActivityRestoresScrolledCubeFromParcelledStateWithoutRetainedObjects() {
        final ActivityController<SpatialGalleryActivity> original =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final Bundle saved = new Bundle();
        final long offset;
        try {
            final SpatialGalleryActivity activity = original.get();
            activity.findViewById(R.id.spatial_mode_cube).performClick();
            idleMain();
            activity.activeHost().scrollToPosition(5);
            idleMain();
            offset = activity.activeHost().getScrollOffsetPixels();
            assertThat(offset).isPositive();
            original.saveInstanceState(saved);
        } finally {
            original.pause().stop().destroy();
        }

        final Parcel parcel = Parcel.obtain();
        final Bundle copied;
        try {
            parcel.writeBundle(saved);
            parcel.setDataPosition(0);
            copied = parcel.readBundle(SpatialGalleryActivity.class.getClassLoader());
        } finally {
            parcel.recycle();
        }

        final ActivityController<SpatialGalleryActivity> restored =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup(copied);
        try {
            idleMain();
            final SpatialGalleryActivity activity = restored.get();
            assertThat(activity.currentMode())
                    .isEqualTo(mobi.parchment.domain.spatial.SpatialMode.CARD_CUBE);
            assertThat(activity.activeHost().getScrollOffsetPixels()).isEqualTo(offset);
        } finally {
            restored.pause().stop().destroy();
        }
    }

    @Test
    public void phoneDoesNotAllocateTelevisionAudio() {
        final ActivityController<SpatialGalleryActivity> screen =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            assertThat(screen.get().tvAudio()).isNull();
        } finally {
            screen.pause().stop().destroy();
        }
    }

    @Test
    public void shelfDonationsUseTheSameThemedContextAsTheNestedList() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalShelves));
        intent.putExtra(TvMode.EXTRA_TV_MODE, true);
        final ActivityController<DemoActivity> screen =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        try {
            idleMain();
            final DemoActivity activity = screen.get();
            final ListView<?> shelves = activity.findViewById(R.id.parchment_view);
            final ListView<?> shelf = shelves.getChildAt(0).findViewById(R.id.coastal_shelf);
            final AsyncPoolWarmer warmer = inlineWarmer(activity);
            final SharedRowPool pool = activity.coastalShelves().sharedPool();
            pool.clear();
            final TrackedRows deliveries = new TrackedRows();
            warmer.warm(pool, deliveries, 0, 1);
            idleMain();
            assertThat(deliveries.mContext).isSameAs(shelf.getContext());
            assertThat(deliveries.mContext).isNotSameAs(activity);
            assertThat(TvMode.isTelevision(shelf.getContext())).isTrue();
            assertThat(deliveries.mReleased).isZero();
            activity.onLowMemory();
            assertThat(deliveries.mReleased).isEqualTo(1);
        } finally {
            screen.pause().stop().destroy();
        }
    }

    @Test
    public void runningLowReleasesRowsButModerateRetainsThem() {
        checkTrim(RUNNING_LOW);
    }

    @Test
    public void runningCriticalReleasesRowsAndCancelsPendingDonations() {
        checkTrim(RUNNING_CRITICAL);
    }

    @Test
    public void backgroundReleasesRowsAndCancelsPendingDonations() {
        checkTrim(Activity.TRIM_MEMORY_BACKGROUND);
    }

    @Test
    public void uiHiddenKeepsWarmerAvailableAfterResume() {
        checkTrim(Activity.TRIM_MEMORY_UI_HIDDEN);
    }

    @Test
    public void lowMemoryReleasesRowsAndCancelsPendingDonations() {
        checkTrim(null);
    }

    private static void checkTrim(final Integer level) {
        final ActivityController<SpatialGalleryActivity> screen =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = screen.get();
        idleMain();
        final SharedRowPoolProvider provider =
                (SharedRowPoolProvider) activity.activeHost().getAdapter();
        final SharedRowPool pool = provider.getSharedRowPool(0);
        final AsyncPoolWarmer warmer = inlineWarmer(activity);
        pool.clear();
        final TrackedRows delivered = new TrackedRows();
        final TrackedRows pending = new TrackedRows();
        final TrackedRows resumed = new TrackedRows();
        try {
            warmer.warm(pool, delivered, 0, 1);
            idleMain();
            assertThat(delivered.mCreated).isEqualTo(1);
            activity.onTrimMemory(RUNNING_MODERATE);
            assertThat(delivered.mReleased).isZero();
            warmer.warm(pool, pending, 0, 1);
            assertThat(pending.mCreated).isEqualTo(1);
            assertThat(pending.mReleased).isZero();
            if (level == null) {
                activity.onLowMemory();
            } else {
                activity.onTrimMemory(level);
            }
            assertThat(delivered.mReleased).isEqualTo(1);
            assertThat(pending.mReleased).isEqualTo(1);
            screen.pause().stop().restart().start().resume();
            idleMain();
            warmer.warm(pool, resumed, 0, 1);
            idleMain();
            assertThat(resumed.mCreated).isEqualTo(1);
            assertThat(resumed.mReleased).isZero();
        } finally {
            screen.pause().stop().destroy();
        }
        assertThat(resumed.mReleased).isEqualTo(1);
        warmer.warm(new SharedRowPool(1), resumed, 0, 1);
        assertThat(resumed.mCreated).isEqualTo(1);
    }

    private static AsyncPoolWarmer inlineWarmer(final Activity activity) {
        final AsyncPoolWarmer warmer = ReflectionHelpers.getField(activity, "mPoolWarmer");
        warmer.cancel();
        // Run the actual request in-line so delivery stays queued on the paused main looper.
        ReflectionHelpers.setField(warmer, "mExecutor", new InlineExecutor());
        return warmer;
    }

    private static void idleMain() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class InlineExecutor implements Executor {
        @Override
        public void execute(final Runnable work) {
            work.run();
        }
    }

    private static final class TrackedRows implements TypedViewFactory {
        private Context mContext;
        private int mCreated;
        private int mReleased;

        @Override
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            mContext = context;
            mCreated++;
            return new Row(context, this);
        }
    }

    private static final class Row extends View implements RowLifecycle {
        private final TrackedRows mOwner;

        private Row(final Context context, final TrackedRows owner) {
            super(context);
            mOwner = owner;
        }

        @Override
        public void onRowReleased() {
            mOwner.mReleased++;
        }
    }
}
