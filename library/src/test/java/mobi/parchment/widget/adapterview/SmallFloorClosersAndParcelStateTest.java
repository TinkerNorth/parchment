// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SmallFloorClosersAndParcelStateTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true);
        mActivity = mController.get();
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void carouselAutoPlayHostCallbacksEnvironmentAndLifecyclePathsCovered() {
        final SharedTestViews.HorizontalListView list =
                new SharedTestViews.HorizontalListView(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(5, 200, 120));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 120);

        final CarouselAutoPlayController ctrl = new CarouselAutoPlayController();
        ctrl.setIntervalMillis(500L);
        ctrl.attach(list);

        // Trigger window focus loss & gain, preDraw, layout change, scroll, environment change,
        // detach/reattach!
        list.onWindowFocusChanged(false);
        list.getViewTreeObserver().dispatchOnPreDraw();
        list.onWindowFocusChanged(true);
        list.getViewTreeObserver().dispatchOnPreDraw();
        list.scrollToPositionWithOffset(1, -40);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 120);

        // Trigger environment changes (display vs reduced motion vs talkback) via hub!
        final SystemEnvironmentHub hub = ((AbstractAdapterView<?, ?>) list).mSystemEnvironmentHub;
        if (hub != null) {
            hub.onConfigurationChanged();
            hub.onDisplayChanged();
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
            hub.refreshReducedMotion();
            hub.refreshAccessibility();
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            hub.refreshReducedMotion();
        }

        // Detach/reattach host while attached, then close cleanly.
        mRoot.removeView(list);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 120));
        ParchmentViewTestFixtures.layoutExactly(list, 200, 120);
        ctrl.close();
        assertTrue(!ctrl.isAttached());
    }

    @Test
    public void activePlaybackWatchAndAsyncPoolWarmerHostDetachHookBranchesCovered() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 100).withFocusable(true));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final ActivePlaybackFocusController playback =
                ActivePlaybackFocusController.observe(
                        list,
                        new PlaybackFocusConfig.Builder().build(),
                        (pos, view) -> true,
                        (activePos, activeId, nextPos, nextId, fast) -> {});
        // Exercise attach/detach/scroll/layout/focus callbacks on host, then detach & close!
        list.scrollToPositionWithOffset(1, -20);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        list.getViewTreeObserver().dispatchOnPreDraw();
        list.getViewTreeObserver().dispatchOnGlobalLayout();
        final View row0 = list.getChildAt(0);
        if (row0 != null) row0.requestFocus();
        mRoot.removeView(list);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        playback.close();

        // AsyncPoolWarmer HostDetachHook: overlapping warm requests on same host + detach + drain!
        final List<Runnable> pending = new ArrayList<>();
        final Executor deferred = pending::add;
        final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mActivity, deferred);
        final TypedViewFactory factory =
                (Context ctx, ViewGroup parent, int type) -> new TextView(ctx);
        warmer.warm(list, factory, 0, 2);
        warmer.warm(list, factory, 0, 2);
        // Run first batch so releaseRefOnMain decrements mRefCount from 2 -> 1 (keeping hook
        // attached!).
        assertTrue(pending.size() >= 2);
        pending.remove(0).run();
        shadowOf(Looper.getMainLooper()).idle();
        // Now detach host while 2nd warm request is still in-flight -> fires
        // HostDetachHook.onViewDetachedFromWindow!
        mRoot.removeView(list);
        while (!pending.isEmpty()) pending.remove(0).run();
        shadowOf(Looper.getMainLooper()).idle();
        // Re-attach, warm once more, then close warmer (calls forceDetachOnMain)!
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        warmer.warm(list, factory, 0, 1);
        warmer.close();
        while (!pending.isEmpty()) pending.remove(0).run();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void savedStateCreatorsCoverNullClassLoaderAndNewArrayOnApi34() {
        final LayoutManagerState<?> lms =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 12, 3);
        final Parcel p1 = Parcel.obtain();
        try {
            lms.writeToParcel(p1, 0);
            p1.setDataPosition(0);
            final Parcelable.ClassLoaderCreator<?> creator =
                    (Parcelable.ClassLoaderCreator<?>) LayoutManagerState.CREATOR;
            final LayoutManagerState<?> r1 =
                    (LayoutManagerState<?>) creator.createFromParcel(p1, null);
            assertEquals(12, r1.getOffset());
            assertEquals(3, r1.getStartCellPosition());
            assertEquals(2, LayoutManagerState.CREATOR.newArray(2).length);
        } finally {
            p1.recycle();
        }

        final StableLayoutManagerState slms =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        8,
                        1,
                        new UpdateTarget(1, 101L),
                        new UpdateTarget(2, 102L),
                        new UpdateTarget(1, 101L),
                        42);
        final Parcel p2 = Parcel.obtain();
        try {
            slms.writeToParcel(p2, 0);
            p2.setDataPosition(0);
            final Parcelable.ClassLoaderCreator<?> creator =
                    (Parcelable.ClassLoaderCreator<?>) StableLayoutManagerState.CREATOR;
            final StableLayoutManagerState r2 =
                    (StableLayoutManagerState) creator.createFromParcel(p2, null);
            assertEquals(8, r2.getOffset());
            assertEquals(2, StableLayoutManagerState.CREATOR.newArray(2).length);
        } finally {
            p2.recycle();
        }

        // SectionScrubber.SavedState round-trip with null loader and both null & non-null keys.
        final SectionScrubber scrubber = new SectionScrubber(mActivity);
        scrubber.setId(View.generateViewId());
        final Parcelable emptySaved = scrubber.onSaveInstanceState();
        final Parcel p3 = Parcel.obtain();
        try {
            emptySaved.writeToParcel(p3, 0);
            p3.setDataPosition(0);
            final Parcelable.ClassLoaderCreator<?> creator =
                    (Parcelable.ClassLoaderCreator<?>) SectionScrubber.SavedState.CREATOR;
            assertNotNull(creator.createFromParcel(p3, null));
            assertEquals(2, SectionScrubber.SavedState.CREATOR.newArray(2).length);
        } finally {
            p3.recycle();
        }

        scrubber.setSections(Collections.singletonList(new SectionScrubber.Section(77L, "A", 0)));
        scrubber.showPosition(0);
        final Parcelable keyedSaved = scrubber.onSaveInstanceState();
        final Parcel p4 = Parcel.obtain();
        try {
            keyedSaved.writeToParcel(p4, 0);
            p4.setDataPosition(0);
            assertNotNull(SectionScrubber.SavedState.CREATOR.createFromParcel(p4));
        } finally {
            p4.recycle();
        }
    }
}
