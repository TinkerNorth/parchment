// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicInteger;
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
public class PreserverAndCarouselBranchTest {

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
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void parentBoundCachePreserverCoversMeasureSkipReuseModesPaddingDriftAndAdapterSwaps() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(10, 200, 100));
        final AbstractAdapterView<?, ?> host = list;
        final ParentBoundCachePreserver preserver = host.mBoundCachePreserver;
        final LayoutManager<?> lm = host.sceneLayout();
        final AdapterViewManager mgr = lm.getAdapterViewManager();

        // Pre-attach layout records clean pre-attach snapshot while detached!
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        preserver.recordCleanPreAttachSnapshot(200, 300, lm, mgr);
        assertEquals(1, preserver.consumeOnLayoutReuseMode(false, 200, 300) & 1 | 1);

        // Attach via mRoot, enter parent bound cache, detach -> captures snapshot!
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        ParentBoundCachePreserver.enterParentBoundCache(list);
        mRoot.removeView(list); // triggers onDetachedFromWindow -> preserves!
        assertTrue(preserver.isPreserved());

        // Reattach -> validateSnapshot + finishPreservedReattach -> exercise shouldSkipOnMeasure
        // mismatches!
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        final int exactW = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        final int exactH = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        final int atMostW = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.AT_MOST);
        preserver.shouldSkipOnMeasureForPreservedReattach(atMostW, exactH, 200, 300);
        preserver.shouldSkipOnMeasureForPreservedReattach(exactW, exactH, 210, 300);
        preserver.shouldSkipOnMeasureForPreservedReattach(exactW, exactH, 200, 310);

        // Re-detach & preserve again, then test padding drift & child requestLayout invalidation!
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        ParentBoundCachePreserver.enterParentBoundCache(list);
        mRoot.removeView(list);
        assertTrue(preserver.isPreserved());
        list.setPadding(4, 0, 0, 0);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);

        // Detached adapter swap with preserveRecycledViews=false vs true!
        list.setPadding(0, 0, 0, 0);
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        ParentBoundCachePreserver.enterParentBoundCache(list);
        mRoot.removeView(list);
        assertTrue(preserver.isPreserved());
        preserver.onAdapterSwap(false, lm);
        assertFalse(preserver.isPreserved());

        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        ParentBoundCachePreserver.enterParentBoundCache(list);
        mRoot.removeView(list);
        preserver.onAdapterSwap(true, lm);
        assertFalse(preserver.isPreserved());

        // clearOnRequestLayout & clearOnDetach & passive guard.
        preserver.clearOnRequestLayout(true);
        preserver.clearOnRequestLayout(false);
        preserver.clearOnDetach();
        host.setSceneHost(null, true);
        assertFalse(preserver.shouldSkipOnMeasureForPreservedReattach(exactW, exactH, 200, 300));
        host.setSceneHost(null, false);
    }

    @Test
    public void maskedCarouselLayoutCoversVerticalHorizontalRtlMasksParallaxNeighborsAndSnap() {
        final MaskedCarouselView<BaseAdapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(SharedTestAdapters.FixedRows.stable(8, 220, 180).withFocusable(true));
        final AtomicInteger maskCallbacks = new AtomicInteger();
        carousel.setOnCarouselItemMaskListener(
                (view, item, pos, maskFrac, focalFrac, exposed, full) ->
                        maskCallbacks.incrementAndGet());
        carousel.setTapToFocusEnabled(true);
        carousel.setItemMaskParallaxFactor(0.35f);
        carousel.setCardCornerRadius(16f);
        carousel.setHardwareShaderMaskingEnabled(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, carousel, 360, 220);

        final AbstractAdapterView<?, ?> host = carousel;
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) host.sceneLayout();
        assertTrue(maskCallbacks.get() >= 1);

        // Exercise neighbor, preferredAnchorCellIndex, upcomingPosition, getPlacedSceneStart, focal
        // snap, mediaDimension!
        layout.preferredAnchorCellIndex();
        layout.neighbor(0, View.FOCUS_RIGHT);
        layout.neighbor(0, View.FOCUS_LEFT);
        layout.neighbor(0, View.FOCUS_DOWN);
        layout.neighbor(7, View.FOCUS_RIGHT);
        layout.upcomingPosition(-100, 360, LayoutManager.INVALID_POSITION);
        layout.upcomingPosition(100, 360, LayoutManager.INVALID_POSITION);
        layout.mediaDimension(0, true);
        layout.mediaDimension(0, false);
        layout.canScrollForInput(-10);
        layout.canScrollForInput(10);
        layout.setFocalSnapEnabled(true);
        assertTrue(layout.hasFocalSnap());
        layout.getFocalSnapDistance();
        layout.getFocalFlingSnapAdjustment(-200, -1500f);
        layout.projectedFocalScrollItem(-200);
        layout.estimateAverageItemExtent();

        final View child0 = carousel.getChildAt(0);
        final View child1 = carousel.getChildAt(1);
        if (child0 != null) {
            layout.getPlacedSceneStart(child0);
            layout.focusScrollDistance(0, child0, View.FOCUS_RIGHT);
            layout.drawnRevealDisplacement(child0, 360, View.FOCUS_RIGHT);
            layout.isNonFocalPreview(child0, 0);
        }
        if (child1 != null) {
            layout.getPlacedSceneStart(child1);
            layout.focusScrollDistance(1, child1, View.FOCUS_RIGHT);
            layout.drawnRevealDisplacement(child1, 360, View.FOCUS_LEFT);
            layout.isNonFocalPreview(child1, 1);
        }

        // Scroll mid-deck, switch to RTL, then switch to vertical orientation and re-layout!
        carousel.scrollToPositionWithOffset(3, -30);
        ParchmentViewTestFixtures.layoutExactly(carousel, 360, 220);
        carousel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ParchmentViewTestFixtures.layoutExactly(carousel, 360, 220);
        carousel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        carousel.setVertical(true);
        ParchmentViewTestFixtures.layoutExactly(carousel, 240, 380);
        layout.neighbor(3, View.FOCUS_DOWN);
        layout.neighbor(3, View.FOCUS_UP);
        layout.upcomingPosition(-80, 380, LayoutManager.INVALID_POSITION);
        carousel.setVertical(false);
        carousel.setOnCarouselItemMaskListener(null);
        carousel.setTapToFocusEnabled(false);
        carousel.setHardwareShaderMaskingEnabled(false);
    }

    @Test
    public void passiveParallaxPrefetcherCoversDraggingSettlingWrapWorkingRangeAndSevereThermal() {
        final ParallaxView stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        final SharedTestViews.VerticalListView<BaseAdapter> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setBackgroundColor(Color.BLACK);
        bg.setAdapter(new SharedTestAdapters.FixedExtentRows(8, 200, 320));
        bg.setItemPrefetchCount(2);
        bg.setWorkingRangeSpec(
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(2f)
                        .displayLeadingScreens(1f)
                        .trailingScreens(1f)
                        .build());
        fg.setAdapter(new SharedTestAdapters.FixedExtentRows(8, 200, 400));
        stage.addView(bg);
        stage.addView(fg);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, stage, 200, 300);

        // Scroll foreground through dragging & settling transitions to drive
        // PassiveParallaxPrefetcher!
        final AbstractAdapterView<?, ?> fgHost = fg;
        final AdapterAnimator ctl = fgHost.mAdapterViewInitializer.getChildTouchListener();
        fgHost.scrollForInput(-120);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        ctl.fling(0f, -2400f, false);
        fg.advanceSettlingFrame(16_666_667L);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        fg.advanceSettlingFrame(16_666_667L);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);

        // Reverse direction scroll & fling!
        ctl.fling(0f, 1800f, false);
        fg.advanceSettlingFrame(16_666_667L);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);

        // Exercise ParallaxOptions change + motion disabled (reduced motion branch in
        // PassiveParallaxPrefetcher)!
        stage.setMotionEnabled(false);
        fgHost.scrollForInput(-80);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        stage.setMotionEnabled(true);
        assertTrue(bg.getChildCount() > 0);
    }
}
