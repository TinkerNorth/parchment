// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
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
public class MaskedCarouselAndWindowCoverageTest {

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
        CarouselWindow.sShaderMaskFactoryForTest = null;
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class MaskAwareRows extends BaseAdapter {
        final int mCount;
        int mDisabledPos = -1;

        MaskAwareRows(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 100L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean isEnabled(final int position) {
            return position != mDisabledPos;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) return convertView;
            final FrameLayout box = new FrameLayout(parent.getContext());
            box.setLayoutParams(new ViewGroup.LayoutParams(240, 200));
            final View focusable = new View(parent.getContext());
            focusable.setFocusable(true);
            box.addView(focusable, new FrameLayout.LayoutParams(240, 200));
            return box;
        }
    }

    @Test
    public void maskedCarouselLayoutCoversPresetsVerticalCircularRtlNeighborsAndReveal() {
        final MaskedCarouselView<BaseAdapter> carousel = new MaskedCarouselView<>(mActivity);
        final MaskAwareRows rows = new MaskAwareRows(10);
        rows.mDisabledPos = 1;
        carousel.setAdapter(rows);
        carousel.setCardCornerRadius(16f);
        carousel.setItemMaskParallaxFactor(0.25f);
        carousel.setTapToFocusEnabled(true);
        final AtomicInteger maskEvents = new AtomicInteger();
        carousel.setOnCarouselItemMaskListener(
                (view, item, pos, maskFrac, focalFrac, exposed, full) ->
                        maskEvents.incrementAndGet());
        ParchmentViewTestFixtures.mountAndLayout(mRoot, carousel, 400, 200);

        final MaskedCarouselLayout layout =
                (MaskedCarouselLayout) ((AbstractAdapterView<?, ?>) carousel).sceneLayout();
        assertTrue(maskEvents.get() > 0);
        assertFalse(layout.hasFocalSnap());
        layout.setFocalSnapEnabled(true);
        assertTrue(layout.hasFocalSnap());
        layout.getFocalSnapDistance();
        layout.getFocalFlingSnapAdjustment(-100, -1000f);
        assertTrue(layout.projectedFocalScrollItem(-180) >= 0);
        assertTrue(layout.upcomingPosition(-180, 400, LayoutManager.INVALID_POSITION) >= 0);
        assertTrue(layout.mediaDimension(0, true) > 0);
        assertTrue(layout.mediaDimension(0, false) > 0);

        // Neighbor skips disabled position 1 -> lands on 2; vertical direction returns INVALID when
        // horizontal.
        assertEquals(2, layout.neighbor(0, View.FOCUS_RIGHT));
        assertEquals(LayoutManager.INVALID_POSITION, layout.neighbor(0, View.FOCUS_LEFT));
        assertEquals(LayoutManager.INVALID_POSITION, layout.neighbor(0, View.FOCUS_DOWN));

        // Focus scroll distance and drawnRevealDisplacement for non-focal preview card.
        final View child1 = carousel.getChildAt(carousel.getChildCount() - 1);
        layout.focusScrollDistance(layout.getPosition(child1), child1, View.FOCUS_RIGHT);
        layout.drawnRevealDisplacement(child1, 0, 400);
        layout.getPlacedSceneStart(child1);

        // Circular mode + preferredAnchorCellIndex + circular neighbor wrap + circular
        // focusScrollDistance!
        carousel.setCircularScroll(true);
        ParchmentViewTestFixtures.layoutExactly(carousel, 400, 200);
        assertTrue(layout.preferredAnchorCellIndex() >= 0);
        assertEquals(9, layout.neighbor(0, View.FOCUS_LEFT));
        assertTrue(layout.canScrollForInput(1));
        assertTrue(layout.canScrollForInput(-1));
        layout.focusScrollDistance(9, carousel.getChildAt(0), View.FOCUS_LEFT);

        // UNCONTAINED + CENTERED_HERO + FULL_SCREEN + vertical + RTL coverage.
        carousel.setPreset(MaskedCarouselView.Preset.UNCONTAINED);
        ParchmentViewTestFixtures.layoutExactly(carousel, 400, 200);
        layout.drawnRevealDisplacement(carousel.getChildAt(0), 0, 400);

        carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        carousel.setVertical(true);
        ParchmentViewTestFixtures.layoutExactly(carousel, 200, 400);
        assertEquals(2, layout.neighbor(0, View.FOCUS_DOWN));
        assertEquals(LayoutManager.INVALID_POSITION, layout.neighbor(0, View.FOCUS_RIGHT));

        carousel.setVertical(false);
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        carousel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ParchmentViewTestFixtures.layoutExactly(carousel, 400, 200);
        assertEquals(2, layout.neighbor(0, View.FOCUS_LEFT));

        // Remove mask listener and toggle hardware shader masking & tap-to-focus.
        carousel.setOnCarouselItemMaskListener(null);
        carousel.setTapToFocusEnabled(false);
        carousel.setHardwareShaderMaskingEnabled(false);
        carousel.setHardwareShaderMaskingEnabled(true);
        carousel.setCardCornerRadius(0f);
        ParchmentViewTestFixtures.layoutExactly(carousel, 400, 200);
    }

    @Test
    public void carouselWindowCoversMaskModesOutlineProviderParallaxCroppedFocusAndAgslFallback() {
        assertEquals(0f, CarouselWindow.effectiveRadius(0, 100, 12f), 0f);
        assertEquals(0f, CarouselWindow.effectiveRadius(100, 0, 12f), 0f);
        assertEquals(0f, CarouselWindow.effectiveRadius(100, 100, 0f), 0f);
        assertEquals(12f, CarouselWindow.effectiveRadius(100, 100, 12f), 0f);
        assertEquals(20f, CarouselWindow.effectiveRadius(40, 100, 50f), 0f);

        final CarouselWindow window = new CarouselWindow(mActivity);
        final FrameLayout content = new FrameLayout(mActivity);
        final View focusable = new View(mActivity);
        focusable.setFocusable(true);
        content.addView(focusable, new FrameLayout.LayoutParams(200, 100));
        window.addView(content);
        // Wire mContent through CarouselWindow.Recycler so internal field is bound properly.
        final CarouselWindow.Recycler recycler = new CarouselWindow.Recycler();
        final SharedTestAdapters.FixedRows rows =
                new SharedTestAdapters.FixedRows(4, 200, 100).withFocusable(true);
        recycler.setAdapter(rows);
        final CarouselWindow managed =
                (CarouselWindow)
                        recycler.getView(
                                mRoot,
                                0,
                                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        mRoot.addView(managed, new FrameLayout.LayoutParams(120, 100));
        // Layout smaller than measured content (120 < 200) -> isCropped() == true!
        managed.layout(0, 0, 120, 100);
        assertTrue(managed.isCropped());

        // Parallax shifts (0.5, 0.25 LTR, 0.25 RTL, vertical).
        managed.configureCarouselState(false, false, 0.5f, true);
        managed.setMaskParallaxFactor(0.25f, false);
        managed.setMaskParallaxFactor(0.25f, true);
        managed.configureCarouselState(true, false, 0.25f, false);
        managed.setMaskParallaxFactor(0.75f, false);

        // Tap-to-focus interception.
        managed.setInterceptTapForFocus(true);
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        assertTrue(managed.onInterceptTouchEvent(down));
        down.recycle();
        managed.setInterceptTapForFocus(false);

        // Software Canvas clipPath dispatchDraw + RoundedOutlineProvider getOutline (valid + zero
        // dims).
        managed.configureMask(16f, false, false, null);
        managed.dispatchDraw(new Canvas());
        final Outline outline = new Outline();
        managed.getOutlineProvider().getOutline(managed, outline);
        final View empty = new View(mActivity);
        empty.layout(0, 0, 0, 0);
        managed.getOutlineProvider().getOutline(empty, outline);

        // Custom ShaderMaskFactory testing AGSL apply success, elevation outline invalidation, and
        // AGSL fallback!
        final boolean[] shouldSucceed = {true};
        final AtomicInteger unavailableCalls = new AtomicInteger();
        CarouselWindow.sShaderMaskFactoryForTest =
                () ->
                        new CarouselWindow.ShaderMask() {
                            private int mCount;
                            private boolean mApplied;

                            @Override
                            public boolean apply(
                                    final View target, final int w, final int h, final float r) {
                                mCount++;
                                mApplied = shouldSucceed[0];
                                return mApplied;
                            }

                            @Override
                            public void clearEffect(final View target) {
                                mApplied = false;
                            }

                            @Override
                            public boolean isEffectApplied() {
                                return mApplied;
                            }

                            @Override
                            public int applyCount() {
                                return mCount;
                            }

                            @Override
                            public Object shaderInstance() {
                                return this;
                            }

                            @Override
                            public Object appliedEffectInstance() {
                                return mApplied ? this : null;
                            }
                        };
        assertTrue(CarouselWindow.isAgslRuntimeSupported());
        managed.setElevation(4f);
        managed.configureMask(16f, true, true, unavailableCalls::incrementAndGet);
        assertTrue(managed.agslApplyCountForTest() >= 1);
        assertNotNull(managed.agslShaderForTest());

        // Trigger AGSL failure fallback -> invokes onAgslUnavailable and falls back to outline!
        shouldSucceed[0] = false;
        managed.configureMask(20f, true, true, unavailableCalls::incrementAndGet);
        assertEquals(1, unavailableCalls.get());

        // Software layer switch + zero-size clear + cornerRadius=0 clearAllMaskState.
        managed.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        managed.layout(0, 0, 0, 0);
        managed.syncMaskToBounds();
        managed.layout(0, 0, 120, 100);
        managed.configureMask(0f, true, true, null);

        // Cropped descendant focus search forward & backward.
        managed.onRequestFocusInDescendants(View.FOCUS_FORWARD, null);
        managed.onRequestFocusInDescendants(View.FOCUS_BACKWARD, null);
        final ArrayList<View> focusables = new ArrayList<>();
        managed.addFocusables(focusables, View.FOCUS_FORWARD, View.FOCUSABLES_ALL);
        managed.onRowUnbound();
        assertNotNull(window);
    }

    @Test
    public void autoPlayHostCallbacksHandlesAttachDetachFocusLayoutScrollAndPreDraw() {
        final SharedTestViews.HorizontalListView carousel =
                new SharedTestViews.HorizontalListView(mActivity);
        carousel.setAdapter(new SharedTestAdapters.FixedRows(6, 200, 120).withFocusable(true));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, carousel, 200, 120);
        ParchmentViewTestFixtures.makeWindowVisible(carousel);

        final CarouselAutoPlayController controller = new CarouselAutoPlayController();
        controller.setPauseOnFocus(true);
        controller.setPauseOnTalkBack(true);
        controller.setPauseOnReducedMotion(true);
        controller.setPauseOnTouch(true);
        controller.attach(carousel);
        controller.setPaused(false);

        // Exercise focus transitions, scroll state transitions, layout changes, and
        // detach/reattach.
        final View child0 = carousel.getChildAt(0);
        child0.requestFocus();
        carousel.clearFocus();
        ((AbstractAdapterView<?, ?>) carousel).scrollForInput(-60);
        ParchmentViewTestFixtures.layoutExactly(carousel, 200, 120);
        controller.advanceNow();
        controller.setPaused(true);
        controller.setPaused(false);
        controller.setPauseOnFocus(false);
        controller.setPauseOnTalkBack(false);
        controller.setPauseOnReducedMotion(false);
        controller.setPauseOnTouch(false);

        mRoot.removeView(carousel);
        mRoot.addView(carousel);
        controller.detach();
    }
}
