// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.test.core.app.ApplicationProvider;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class CoreLayoutManagersHardeningTest {

    private static final int CAROUSEL_WIDTH = 300;
    private static final int CAROUSEL_HEIGHT = 120;
    private static final int GRID_SIZE = 300;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void maskedCarousel_scrollBarsReportFiniteMetricsInLtrRtlAndEmptyStates() {
        // 1. Empty / unmeasured carousel returns 0f (never NaN).
        final MaskedCarouselView<FixedCardsAdapter> empty = new MaskedCarouselView<>(mActivity);
        final MaskedCarouselLayout emptyLayout = (MaskedCarouselLayout) empty.sceneLayout();
        assertThat(emptyLayout.getScrollBarRange()).isZero();
        assertThat(emptyLayout.getScrollBarOffset()).isZero();
        assertThat(emptyLayout.getScrollBarExtent()).isZero();
        assertThat(empty.computeHorizontalScrollRange()).isZero();
        assertThat(empty.computeHorizontalScrollOffset()).isZero();
        assertThat(empty.computeHorizontalScrollExtent()).isZero();

        empty.setAdapter(new FixedCardsAdapter(10, 200, CAROUSEL_HEIGHT));
        mRoot.addView(empty, new FrameLayout.LayoutParams(0, CAROUSEL_HEIGHT));
        layoutView(empty, 0, CAROUSEL_HEIGHT);
        assertThat(emptyLayout.getScrollBarRange()).isZero();
        assertThat(emptyLayout.getScrollBarOffset()).isZero();
        assertThat(emptyLayout.getScrollBarExtent()).isZero();
        mRoot.removeAllViews();

        // 2. Non-empty LTR carousel reports exact range, extent, and offset across scroll.
        final MaskedCarouselView<FixedCardsAdapter> ltr =
                mountCarousel(View.LAYOUT_DIRECTION_LTR, 10, 10, 20);
        final MaskedCarouselLayout ltrLayout = (MaskedCarouselLayout) ltr.sceneLayout();
        final int paddedWidth = CAROUSEL_WIDTH - 30;
        final int step = ltrLayout.estimateAverageItemExtent();
        assertThat(step).isPositive();
        final long expectedMaxScroll = 9L * step;
        final float expectedRange = (float) (expectedMaxScroll + paddedWidth);

        assertThat(Float.isNaN(ltrLayout.getScrollBarRange())).isFalse();
        assertThat(Float.isNaN(ltrLayout.getScrollBarOffset())).isFalse();
        assertThat(Float.isNaN(ltrLayout.getScrollBarExtent())).isFalse();
        assertThat(ltrLayout.getScrollBarRange()).isEqualTo(expectedRange);
        assertThat(ltrLayout.getScrollBarExtent()).isEqualTo((float) paddedWidth);
        assertThat(ltrLayout.getScrollBarOffset()).isZero();

        assertThat(ltr.scrollByPixels(150)).isEqualTo(150);
        assertThat(ltrLayout.getScrollBarOffset()).isEqualTo(150f);

        ltr.scrollByPixels(100_000);
        assertThat(ltrLayout.getScrollBarOffset()).isEqualTo((float) expectedMaxScroll);
        assertThat(ltr.computeHorizontalScrollRange()).isEqualTo((int) expectedRange);
        assertThat(ltr.computeHorizontalScrollExtent()).isEqualTo(paddedWidth);
        assertThat(ltr.computeHorizontalScrollOffset()).isEqualTo((int) expectedMaxScroll);
        mRoot.removeAllViews();

        // 3. Non-empty RTL carousel mirrors scrollbar offset from maxScroll down to 0.
        final MaskedCarouselView<FixedCardsAdapter> rtl =
                mountCarousel(View.LAYOUT_DIRECTION_RTL, 10, 10, 20);
        final MaskedCarouselLayout rtlLayout = (MaskedCarouselLayout) rtl.sceneLayout();
        assertThat(rtl.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(rtlLayout.getScrollBarRange()).isEqualTo(expectedRange);
        assertThat(rtlLayout.getScrollBarExtent()).isEqualTo((float) paddedWidth);
        assertThat(rtlLayout.getScrollBarOffset()).isEqualTo((float) expectedMaxScroll);

        assertThat(rtl.scrollByPixels(-150)).isEqualTo(-150);
        assertThat(rtlLayout.getScrollBarOffset()).isEqualTo((float) (expectedMaxScroll - 150L));

        rtl.scrollByPixels(-100_000);
        assertThat(rtlLayout.getScrollBarOffset()).isZero();
        mRoot.removeAllViews();

        // 4. Single card (maxScroll == 0) reports range == extent and offset == 0 in LTR & RTL.
        for (final int direction :
                new int[] {View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            final MaskedCarouselView<FixedCardsAdapter> single = mountCarousel(direction, 1, 0, 0);
            final MaskedCarouselLayout singleLayout = (MaskedCarouselLayout) single.sceneLayout();
            assertThat(singleLayout.getScrollBarRange()).isEqualTo((float) CAROUSEL_WIDTH);
            assertThat(singleLayout.getScrollBarExtent()).isEqualTo((float) CAROUSEL_WIDTH);
            assertThat(singleLayout.getScrollBarOffset()).isZero();
            mRoot.removeAllViews();
        }
    }

    @Test
    public void maskedCarousel_resolvePixelRangeMapsViewportRelativeIntervalsDirectly() {
        final MaskedCarouselView<FixedCardsAdapter> carousel =
                mountCarousel(View.LAYOUT_DIRECTION_LTR, 12, 0, 0);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        final int step = layout.estimateAverageItemExtent();
        assertThat(step).isGreaterThan(150).isLessThan(CAROUSEL_WIDTH);

        final int[] out = new int[2];

        // Inverted interval returns false and writes INVALID_POSITION.
        assertThat(layout.resolvePixelRange(100, 50, CAROUSEL_WIDTH, out)).isFalse();
        assertThat(out)
                .containsExactly(LayoutManager.INVALID_POSITION, LayoutManager.INVALID_POSITION);

        // Narrow interval [0, 100] strictly intersects only slot 0 (no viewportSize subtraction).
        assertThat(layout.resolvePixelRange(0, 100, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out).containsExactly(0, 0);

        // Exact slot 1 interval [step, 2 * step] resolves strictly to [1, 1].
        assertThat(layout.resolvePixelRange(step, 2L * step, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out).containsExactly(1, 1);

        // Viewport-wide interval [0, CAROUSEL_WIDTH] at scroll 0 resolves [0, 1] (hero + preview).
        assertThat(layout.resolvePixelRange(0, CAROUSEL_WIDTH, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out).containsExactly(0, 1);

        // Landing zone 3 cards ahead [3 * step, 3 * step + CAROUSEL_WIDTH] resolves [3, 4].
        assertThat(
                        layout.resolvePixelRange(
                                3L * step, 3L * step + CAROUSEL_WIDTH, CAROUSEL_WIDTH, out))
                .isTrue();
        assertThat(out).containsExactly(3, 4);

        // Scroll to item 5 and query trailing interval [-step, 0] -> strictly [4, 4].
        assertThat(carousel.scrollByPixels(5 * step)).isEqualTo(5 * step);
        assertThat(layout.resolvePixelRange(-step, 0, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out).containsExactly(4, 4);

        // Current viewport at scroll 5 * step resolves [5, 6].
        assertThat(layout.resolvePixelRange(0, CAROUSEL_WIDTH, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out).containsExactly(5, 6);

        // Overshoot past start and past end clamp cleanly within [0, count - 1].
        assertThat(layout.resolvePixelRange(-50_000, -49_700, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out[0]).isZero();
        assertThat(out[1]).isBetween(0, 2);

        assertThat(layout.resolvePixelRange(50_000, 50_300, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out[1]).isEqualTo(11);
        assertThat(out[0]).isBetween(9, 11);

        // Zero-width point query [step, step] at scroll 5 * step maps to slot 6.
        assertThat(layout.resolvePixelRange(step, step, CAROUSEL_WIDTH, out)).isTrue();
        assertThat(out).containsExactly(6, 6);
    }

    @Test
    public void maskedCarousel_magneticSnapAdjustmentRespectsPolicyRadiusVelocityDirectionAndRtl() {
        final MagneticSnapPolicy policy = new MagneticSnapPolicy(40, 1500f);

        // 1. LTR policy evaluation.
        final MaskedCarouselView<FixedCardsAdapter> ltr =
                mountCarousel(View.LAYOUT_DIRECTION_LTR, 10, 0, 0);
        final MaskedCarouselLayout ltrLayout = (MaskedCarouselLayout) ltr.sceneLayout();
        final int step = ltrLayout.estimateAverageItemExtent();
        ltr.setMagneticSnapPolicy(policy);

        // Inside capture radius (25px from focal 1) and within escape speed -> captures focal 1.
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, -(step - 25), -800f)).isEqualTo(-25);

        // Outside capture radius (60px from focal 1, >40px from focal 0) -> returns 0 (free).
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, -(step - 60), -800f)).isZero();

        // Inside capture radius (20px) but faster than escape velocity -> escapes (returns 0).
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, -(step - 20), -2000f)).isZero();

        // Drag release at rest (displacement == 0, velocity == 0f):
        // 25px past focal 0 -> inside 40px radius -> snaps back (+25).
        assertThat(ltr.scrollByPixels(25)).isEqualTo(25);
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, 0, 0f)).isEqualTo(25);

        // Direction reversal guard: at scroll 25, fling forward (-10px, -600f) must NOT reverse
        // back to focal 0 (+25).
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, -10, -600f)).isZero();

        // Drag release 60px past focal 0 -> outside 40px radius -> stays free (0).
        assertThat(ltr.scrollByPixels(35)).isEqualTo(35);
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, 0, 0f)).isZero();

        // Null policy falls back cleanly to nearest focal candidate.
        ltr.setMagneticSnapPolicy(null);
        assertThat(ltrLayout.getMagneticSnapAdjustment(ltr, 0, 0f)).isEqualTo(60);
        mRoot.removeAllViews();

        // 2. RTL policy evaluation (positive physical displacement & velocity advance logical
        // scroll).
        final MaskedCarouselView<FixedCardsAdapter> rtl =
                mountCarousel(View.LAYOUT_DIRECTION_RTL, 10, 0, 0);
        final LayoutManagerBridge rtlBridge = new LayoutManagerBridge(rtl.sceneLayout());
        rtl.setMagneticSnapPolicy(policy);

        // Inside radius (25px before focal 1) -> captures (+25).
        assertThat(rtlBridge.getMagneticSnapAdjustment(rtl, step - 25, 800f)).isEqualTo(25);
        // Outside radius -> free (0).
        assertThat(rtlBridge.getMagneticSnapAdjustment(rtl, step - 60, 800f)).isZero();
        // Faster than escape velocity -> free (0).
        assertThat(rtlBridge.getMagneticSnapAdjustment(rtl, step - 20, 2000f)).isZero();
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void carouselWindowRecycler_bindViewReleasesOldMaskWhenDiscardingOldWindow() {
        final TrackingShaderMaskFactory factory = new TrackingShaderMaskFactory();
        CarouselWindow.sShaderMaskFactoryForTest = factory;
        try {
            final int widthSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
            final int heightSpec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
            final FrameLayout host = new FrameLayout(mActivity);

            // Case 1: Adapter returns a different View (bound != raw) -> old mask released & raw
            // detached.
            final CarouselWindow.Recycler replaceRecycler = new CarouselWindow.Recycler();
            replaceRecycler.setAdapter(new ReplacingAdapter(false));
            final AdapterViewManager.BindingGeneration replaceGen =
                    ReflectionHelpers.getField(replaceRecycler, "mBindings");
            final CarouselWindow oldReplaced = createMaskedWindow(200, 100);
            final View rawReplaced = CarouselWindow.contentOf(oldReplaced);
            final TrackingShaderMask replacedMask = factory.mLastMask;
            assertThat(oldReplaced.hasAgslMaskForTest()).isTrue();
            assertThat(oldReplaced.hasAppliedRenderEffectForTest()).isTrue();
            assertThat(rawReplaced.getParent()).isSameAs(oldReplaced);

            final View boundReplaced =
                    replaceRecycler.bindView(
                            0,
                            oldReplaced,
                            host,
                            widthSpec,
                            heightSpec,
                            replaceGen,
                            AdapterViewManager.BindingMode.LEGACY,
                            null);
            assertThat(boundReplaced).isInstanceOf(CarouselWindow.class).isNotSameAs(oldReplaced);
            assertThat(oldReplaced.hasAgslMaskForTest()).isFalse();
            assertThat(oldReplaced.hasAppliedRenderEffectForTest()).isFalse();
            assertThat(oldReplaced.activeMaskModeForTest())
                    .isEqualTo(CarouselWindow.MASK_MODE_NONE);
            assertThat(replacedMask.mClearCalls).isEqualTo(1);
            assertThat(rawReplaced.getParent()).isNull();
            assertThat(oldReplaced.getChildCount()).isZero();

            // Case 2: super.bindView returns null (stale generation with ItemContentAdapter) ->
            // old mask released & raw detached.
            final CarouselWindow.Recycler nullRecycler = new CarouselWindow.Recycler();
            nullRecycler.setAdapter(new StaleContentAdapter());
            final AdapterViewManager.BindingGeneration staleGen =
                    ReflectionHelpers.getField(nullRecycler, "mBindings");
            ReflectionHelpers.setField(staleGen, "mCurrent", false);
            final CarouselWindow oldNull = createMaskedWindow(200, 100);
            final View rawNull = CarouselWindow.contentOf(oldNull);
            final TrackingShaderMask nullMask = factory.mLastMask;
            assertThat(oldNull.hasAgslMaskForTest()).isTrue();

            final View boundNull =
                    nullRecycler.bindView(
                            0,
                            oldNull,
                            host,
                            widthSpec,
                            heightSpec,
                            staleGen,
                            AdapterViewManager.BindingMode.LEGACY,
                            null);
            assertThat(boundNull).isNull();
            assertThat(oldNull.hasAgslMaskForTest()).isFalse();
            assertThat(oldNull.hasAppliedRenderEffectForTest()).isFalse();
            assertThat(nullMask.mClearCalls).isEqualTo(1);
            assertThat(rawNull.getParent()).isNull();
            assertThat(oldNull.getChildCount()).isZero();

            // Case 3: Adapter reuses convertView (bound == raw) -> old window & mask are retained.
            final CarouselWindow.Recycler reuseRecycler = new CarouselWindow.Recycler();
            reuseRecycler.setAdapter(new ReplacingAdapter(true));
            final AdapterViewManager.BindingGeneration reuseGen =
                    ReflectionHelpers.getField(reuseRecycler, "mBindings");
            final CarouselWindow oldReused = createMaskedWindow(200, 100);
            final View rawReused = CarouselWindow.contentOf(oldReused);
            final TrackingShaderMask reusedMask = factory.mLastMask;

            final View boundReused =
                    reuseRecycler.bindView(
                            0,
                            oldReused,
                            host,
                            widthSpec,
                            heightSpec,
                            reuseGen,
                            AdapterViewManager.BindingMode.LEGACY,
                            null);
            assertThat(boundReused).isSameAs(oldReused);
            assertThat(oldReused.hasAgslMaskForTest()).isTrue();
            assertThat(reusedMask.mClearCalls).isZero();
            assertThat(rawReused.getParent()).isSameAs(oldReused);

            // Case 4: Full AdapterViewManager recycle + replacement still notifies RowLifecycle.
            final CarouselWindow.Recycler lifecycleRecycler = new CarouselWindow.Recycler();
            lifecycleRecycler.setItemViewCacheSize(0);
            final LifecycleReplacingAdapter lifecycleAdapter = new LifecycleReplacingAdapter();
            lifecycleRecycler.setAdapter(lifecycleAdapter);
            final View firstWindow = lifecycleRecycler.getView(host, 0, widthSpec, heightSpec);
            final LifecycleCard firstCard = (LifecycleCard) CarouselWindow.contentOf(firstWindow);
            lifecycleRecycler.recycle(firstWindow);
            assertThat(firstCard.mUnbinds).isEqualTo(1);
            assertThat(firstCard.mReleases).isZero();

            lifecycleAdapter.mReuseConvert = false;
            final View secondWindow = lifecycleRecycler.getView(host, 1, widthSpec, heightSpec);
            assertThat(secondWindow).isNotSameAs(firstWindow);
            assertThat(firstCard.mReleases).isEqualTo(1);
            assertThat(CarouselWindow.contentOf(firstWindow)).isNull();
        } finally {
            CarouselWindow.sShaderMaskFactoryForTest = null;
        }
    }

    @Test
    public void viewGroupUtilitiesAndGridLayoutManager_clampNegativeBreadthSpecs() {
        final Context context = ApplicationProvider.getApplicationContext();

        // 1. ViewGroupUtilities clamps negative padded dimensions to 0.
        final FrameLayout tiny = new FrameLayout(context);
        tiny.setPadding(30, 40, 30, 40);
        tiny.measure(
                View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(25, View.MeasureSpec.EXACTLY));
        assertThat(ViewGroupUtilities.getViewGroupMeasuredWidthPadding(tiny)).isZero();
        assertThat(ViewGroupUtilities.getViewGroupMeasuredHeightPadding(tiny)).isZero();

        // 2. Fixed GridLayoutManager never emits negative/corrupted child MeasureSpecs when either
        // padding exceeds breadth or inter-lane gaps exceed padded breadth.
        verifyNonNegativeGridChildMeasureSpec(true, 20);
        verifyNonNegativeGridChildMeasureSpec(false, 20);
        verifyNonNegativeGridChildMeasureSpec(true, 5);
        verifyNonNegativeGridChildMeasureSpec(false, 5);
    }

    private void verifyNonNegativeGridChildMeasureSpec(final boolean vertical, final int padding) {
        final Context context = ApplicationProvider.getApplicationContext();
        final RecordingViewGroup host = new RecordingViewGroup(context);
        host.setPadding(padding, padding, padding, padding);
        final AdapterViewManager manager = new AdapterViewManager();
        final GridLayoutManagerAttributes attrs =
                new GridLayoutManagerAttributes(
                        4,
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.onScreen,
                        false,
                        30,
                        false,
                        false,
                        vertical,
                        true,
                        false,
                        true,
                        false);
        final GridLayoutManager grid = new GridLayoutManager(host, null, manager, attrs);
        final SpecRecordingAdapter adapter = new SpecRecordingAdapter(4);
        manager.setAdapter(adapter);

        final int smallSpec = View.MeasureSpec.makeMeasureSpec(30, View.MeasureSpec.EXACTLY);
        final int tallSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        final int wSpec = vertical ? smallSpec : tallSpec;
        final int hSpec = vertical ? tallSpec : smallSpec;
        host.measure(wSpec, hSpec);
        host.layout(0, 0, vertical ? 30 : 200, vertical ? 200 : 30);
        grid.measure(host, wSpec, hSpec);
        grid.layout(host, new Animation(), 0, 0, vertical ? 30 : 200, vertical ? 200 : 30);

        assertThat(adapter.mRecordedSpecs).isNotEmpty();
        for (final int[] specPair : adapter.mRecordedSpecs) {
            final int breadthSpec = vertical ? specPair[0] : specPair[1];
            assertThat(View.MeasureSpec.getMode(breadthSpec)).isEqualTo(View.MeasureSpec.EXACTLY);
            assertThat(View.MeasureSpec.getSize(breadthSpec)).isZero();
        }
    }

    @Test
    public void groupRepresentatives_remainNullForZeroSizedViewsAndPickPositiveExtents() {
        final Context context = ApplicationProvider.getApplicationContext();

        final Group empty = new Group(true);
        assertThat(empty.getHorizontalScrollRepresentative()).isNull();
        assertThat(empty.getVerticalScrollRepresentative()).isNull();

        final Group zeroGroup = new Group(true);
        final View first = new View(context);
        final View second = new View(context);
        first.layout(10, 10, 10, 10);
        second.layout(20, 20, 20, 20);
        zeroGroup.addView(first);
        zeroGroup.addView(second);

        assertThat(zeroGroup.getHorizontalScrollRepresentative()).isNull();
        assertThat(zeroGroup.getVerticalScrollRepresentative()).isNull();

        // Once a view has positive extent, widest / tallest selection wins.
        second.measure(
                View.MeasureSpec.makeMeasureSpec(50, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        second.layout(0, 0, 50, 80);
        assertThat(zeroGroup.getHorizontalScrollRepresentative()).isSameAs(second);
        assertThat(zeroGroup.getVerticalScrollRepresentative()).isSameAs(second);
    }

    @Test
    public void gridLayoutManager_uniformBreadthPaddingRespectedForStartAndEndGravity() {
        // Vertical grid: width=300, paddingLeft=18, paddingRight=32, 2 cols, spacing=10, items=80.
        // groupBreadth = 80 + 10 + 80 = 170.
        final List<View> leftViews =
                layoutUniformGrid(true, true, false, true, false, 18, 0, 32, 0);
        assertThat(leftViews.get(0).getLeft()).isEqualTo(18);
        assertThat(leftViews.get(0).getRight()).isEqualTo(98);
        assertThat(leftViews.get(1).getLeft()).isEqualTo(108);
        assertThat(leftViews.get(1).getRight()).isEqualTo(188);

        final List<View> rightViews =
                layoutUniformGrid(true, true, false, false, true, 18, 0, 32, 0);
        assertThat(rightViews.get(1).getRight()).isEqualTo(GRID_SIZE - 32);
        assertThat(rightViews.get(1).getLeft()).isEqualTo(GRID_SIZE - 32 - 80);
        assertThat(rightViews.get(0).getLeft()).isEqualTo(GRID_SIZE - 32 - 170);

        // Horizontal grid: height=300, paddingTop=14, paddingBottom=26, 2 rows, spacing=10,
        // items=80.
        final List<View> topViews =
                layoutUniformGrid(false, true, false, true, false, 0, 14, 0, 26);
        assertThat(topViews.get(0).getTop()).isEqualTo(14);
        assertThat(topViews.get(0).getBottom()).isEqualTo(94);
        assertThat(topViews.get(1).getTop()).isEqualTo(104);
        assertThat(topViews.get(1).getBottom()).isEqualTo(184);

        final List<View> bottomViews =
                layoutUniformGrid(false, false, true, true, false, 0, 14, 0, 26);
        assertThat(bottomViews.get(1).getBottom()).isEqualTo(GRID_SIZE - 26);
        assertThat(bottomViews.get(1).getTop()).isEqualTo(GRID_SIZE - 26 - 80);
        assertThat(bottomViews.get(0).getTop()).isEqualTo(GRID_SIZE - 26 - 170);
    }

    private List<View> layoutUniformGrid(
            final boolean vertical,
            final boolean isTop,
            final boolean isBottom,
            final boolean isLeft,
            final boolean isRight,
            final int padLeft,
            final int padTop,
            final int padRight,
            final int padBottom) {
        final Context context = ApplicationProvider.getApplicationContext();
        final RecordingViewGroup host = new RecordingViewGroup(context);
        host.setPadding(padLeft, padTop, padRight, padBottom);
        final AdapterViewManager manager = new AdapterViewManager();
        final GridLayoutManagerAttributes attrs =
                new GridLayoutManagerAttributes(
                        2,
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.onScreen,
                        false,
                        10,
                        false,
                        false,
                        vertical,
                        isTop,
                        isBottom,
                        isLeft,
                        isRight);
        final GridLayoutManager grid = new GridLayoutManager(host, null, manager, attrs);
        manager.setAdapter(new FixedCardsAdapter(2, 80, 80));
        final int spec = View.MeasureSpec.makeMeasureSpec(GRID_SIZE, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, GRID_SIZE, GRID_SIZE);
        grid.measure(host, spec, spec);
        grid.layout(host, new Animation(), 0, 0, GRID_SIZE, GRID_SIZE);
        assertThat(host.mViews).hasSize(2);
        return host.mViews;
    }

    @Test
    public void justifiedIndex_rowHorizonEndsRemainMonotonicAndInvalidateStaleRows()
            throws Exception {
        // Construct a sequence where row 0 exercises appendLongRow (70 skinny items + lookahead)
        // followed by wide rows so horizon boundaries are verified monotonic across transitions.
        final float[] ratios = new float[140];
        Arrays.fill(ratios, 0, 100, 0.05f);
        ratios[100] = 5.0f;
        Arrays.fill(ratios, 101, 140, 1.5f);
        final MutableRatios lookup = new MutableRatios(ratios);
        final JustifiedIndex index = new JustifiedIndex(lookup, 500, 100, 0);
        index.ensurePosition(139, ratios.length);

        final Field engineField = JustifiedIndex.class.getDeclaredField("mEngine");
        engineField.setAccessible(true);
        final Object engine = engineField.get(index);
        final Field kernelField = engine.getClass().getDeclaredField("mKernel");
        kernelField.setAccessible(true);
        final Object kernel = kernelField.get(engine);
        final Field horizonField = kernel.getClass().getDeclaredField("mRowHorizonEnds");
        horizonField.setAccessible(true);
        final Field rowCountField = kernel.getClass().getDeclaredField("mRowCount");
        rowCountField.setAccessible(true);
        final int rowCount = rowCountField.getInt(kernel);
        final int[] horizons = (int[]) horizonField.get(kernel);
        assertThat(rowCount).isGreaterThan(2);
        for (int i = 1; i < rowCount; i++) {
            assertThat(horizons[i]).isGreaterThanOrEqualTo(horizons[i - 1]);
        }

        // Directly verify commitRow preserves running prefix maximum even when a later row passes a
        // smaller horizonEnd than the preceding row, so invalidateFrom's binary search stays valid.
        final float[] smallRatios = {1f, 1f, 1f, 1f, 1f, 1f};
        final MutableRatios smallLookup = new MutableRatios(smallRatios);
        final JustifiedIndex prefixIndex = new JustifiedIndex(smallLookup, 100, 50, 0);
        prefixIndex.ensurePosition(1, smallRatios.length);
        final Object prefixKernel = kernelField.get(engineField.get(prefixIndex));
        assertThat(rowCountField.getInt(prefixKernel)).isEqualTo(1);

        final int[] prefixHorizons = (int[]) horizonField.get(prefixKernel);
        prefixHorizons[0] = 50; // Simulate a wider earlier horizon reaching position 50.
        prefixIndex.ensurePosition(3, smallRatios.length);
        final int[] updatedHorizons = (int[]) horizonField.get(prefixKernel);
        final int committedRows = rowCountField.getInt(prefixKernel);
        assertThat(committedRows).isGreaterThanOrEqualTo(2);
        assertThat(updatedHorizons[1]).isEqualTo(50);

        // Invalidating at position 25 (between row 1's own horizon and row 0's horizon 50) MUST
        // rewind all the way back to row 0.
        prefixIndex.invalidateFrom(25);
        assertThat(prefixIndex.knownRowCount()).isZero();
        assertThat(prefixIndex.packedCount()).isZero();

        // Mutating item 100 (the lookahead item read by appendLongRow on row 0) invalidates row 0
        // and matches a freshly built JustifiedIndex exactly.
        lookup.mRatios[100] = 0.05f;
        index.invalidateFrom(100);
        index.ensurePosition(139, ratios.length);
        final JustifiedIndex fresh =
                new JustifiedIndex(new MutableRatios(lookup.mRatios), 500, 100, 0);
        fresh.ensurePosition(139, ratios.length);
        assertThat(index.knownRowCount()).isEqualTo(fresh.knownRowCount());
        assertThat(index.knownHeight()).isEqualTo(fresh.knownHeight());
        for (int p = 0; p < ratios.length; p++) {
            assertThat(index.row(p)).isEqualTo(fresh.row(p));
            assertThat(index.width(p)).isEqualTo(fresh.width(p));
            assertThat(index.top(p)).isEqualTo(fresh.top(p));
            assertThat(index.bottom(p)).isEqualTo(fresh.bottom(p));
        }
    }

    @Test
    public void patternChapterIndexAndGridPatternGroup_guardZeroPeriodAndNullFirstView()
            throws Exception {
        // 1. PatternChapterIndex.groupAt guards period <= 0L without ArithmeticException.
        final Class<?> chapterIndexClass =
                Class.forName(
                        "mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex");
        final Method groupAt =
                chapterIndexClass.getDeclaredMethod("groupAt", long[].class, long.class);
        groupAt.setAccessible(true);

        assertThat((Integer) groupAt.invoke(null, new long[] {0L, 0L}, 10L)).isZero();
        assertThat((Integer) groupAt.invoke(null, new long[] {0L, 0L, 0L}, 0L)).isZero();
        assertThat((Integer) groupAt.invoke(null, new long[] {0L, -10L}, 25L)).isZero();
        // Normal positive period still computes expected group index.
        assertThat((Integer) groupAt.invoke(null, new long[] {0L, 50L, 100L}, 160L)).isEqualTo(3);

        // 2. GridPatternGroup.getLeft() returns host paddingLeft when getFirstView() is null.
        final Context context = ApplicationProvider.getApplicationContext();
        final FrameLayout host = new FrameLayout(context);
        host.setPadding(17, 9, 23, 11);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final GridPatternGroup emptyGroup = new GridPatternGroup(definition, host, true, 1f, 0);

        assertThat(emptyGroup.getFirstView()).isNull();
        assertThat(emptyGroup.getLeft()).isEqualTo(17);
        assertThat(emptyGroup.getRight()).isEqualTo(17);
    }

    private MaskedCarouselView<FixedCardsAdapter> mountCarousel(
            final int layoutDirection, final int count, final int padLeft, final int padRight) {
        final MaskedCarouselView<FixedCardsAdapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setLayoutDirection(layoutDirection);
        carousel.setPadding(padLeft, 0, padRight, 0);
        carousel.setAdapter(new FixedCardsAdapter(count, 200, CAROUSEL_HEIGHT));
        mRoot.addView(carousel, new FrameLayout.LayoutParams(CAROUSEL_WIDTH, CAROUSEL_HEIGHT));
        layoutView(carousel, CAROUSEL_WIDTH, CAROUSEL_HEIGHT);
        return carousel;
    }

    private CarouselWindow createMaskedWindow(final int width, final int height) {
        final CarouselWindow window = new CarouselWindow(mActivity);
        final View content = new View(mActivity);
        content.setLayoutParams(new ViewGroup.LayoutParams(width, height));
        ReflectionHelpers.setField(window, "mContent", content);
        window.addView(content);
        layoutView(window, width, height);
        window.configureMask(16f, true, true, new NoOpRunnable());
        return window;
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static final class NoOpRunnable implements Runnable {
        @Override
        public void run() {}
    }

    private static final class TrackingShaderMask implements CarouselWindow.ShaderMask {
        private boolean mApplied;
        private int mApplyCount;
        private int mClearCalls;
        private final Object mShader = new Object();
        private Object mEffect;

        @Override
        public boolean apply(
                final View target, final int width, final int height, final float radiusPx) {
            mApplied = true;
            mApplyCount++;
            mEffect = new Object();
            return true;
        }

        @Override
        public void clearEffect(final View target) {
            mClearCalls++;
            mApplied = false;
            mEffect = null;
        }

        @Override
        public boolean isEffectApplied() {
            return mApplied;
        }

        @Override
        public int applyCount() {
            return mApplyCount;
        }

        @Override
        public Object shaderInstance() {
            return mShader;
        }

        @Override
        public Object appliedEffectInstance() {
            return mEffect;
        }
    }

    private static final class TrackingShaderMaskFactory
            implements CarouselWindow.ShaderMaskFactory {
        private TrackingShaderMask mLastMask;

        @Override
        public CarouselWindow.ShaderMask create() {
            mLastMask = new TrackingShaderMask();
            return mLastMask;
        }
    }

    private static final class ReplacingAdapter extends BaseAdapter {
        private final boolean mReuseConvert;

        private ReplacingAdapter(final boolean reuseConvert) {
            mReuseConvert = reuseConvert;
        }

        @Override
        public int getCount() {
            return 4;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mReuseConvert && convertView != null) {
                return convertView;
            }
            return new View(parent.getContext());
        }
    }

    private static final class StaleContentAdapter extends BaseAdapter
            implements ItemContentAdapter<Integer, String> {
        @Override
        public int getCount() {
            return 2;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return new View(parent.getContext());
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return new DirectExecutor();
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int widthMeasureSpec, final int heightMeasureSpec) {
            return position;
        }

        @Override
        public String prepareItemContent(
                final Integer input, final CancellationSignal cancellation) {
            return "prepared-" + input;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final String content) {
            return new View(parent.getContext());
        }
    }

    private static final class DirectExecutor implements Executor {
        @Override
        public void execute(final Runnable command) {
            command.run();
        }
    }

    private static final class LifecycleCard extends View implements RowLifecycle {
        private int mUnbinds;
        private int mReleases;

        private LifecycleCard(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }

    private static final class LifecycleReplacingAdapter extends BaseAdapter {
        private boolean mReuseConvert = true;

        @Override
        public int getCount() {
            return 4;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mReuseConvert && convertView != null) {
                return convertView;
            }
            return new LifecycleCard(parent.getContext());
        }
    }

    private static final class FixedCardsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        private FixedCardsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class RecordingViewGroup extends LinearLayout
            implements AdapterViewHandler {
        private final List<View> mViews = new ArrayList<>();

        private RecordingViewGroup(final Context context) {
            super(context);
        }

        @Override
        public boolean addViewInAdapterView(
                final View view, final int index, final ViewGroup.LayoutParams layoutParams) {
            mViews.add(index, view);
            return true;
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            mViews.remove(view);
        }
    }

    private static final class SpecRecordingView extends View {
        private final List<int[]> mRecordedSpecs;

        private SpecRecordingView(final Context context, final List<int[]> recordedSpecs) {
            super(context);
            mRecordedSpecs = recordedSpecs;
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            mRecordedSpecs.add(new int[] {widthMeasureSpec, heightMeasureSpec});
            final int w =
                    View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.UNSPECIFIED
                            ? 40
                            : View.MeasureSpec.getSize(widthMeasureSpec);
            final int h =
                    View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.UNSPECIFIED
                            ? 40
                            : View.MeasureSpec.getSize(heightMeasureSpec);
            setMeasuredDimension(w, h);
        }
    }

    private static final class SpecRecordingAdapter extends BaseAdapter {
        private final int mCount;
        private final List<int[]> mRecordedSpecs = new ArrayList<>();

        private SpecRecordingAdapter(final int count) {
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
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = new SpecRecordingView(parent.getContext(), mRecordedSpecs);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }
    }

    private static final class MutableRatios implements ItemAspectRatios {
        private final float[] mRatios;

        private MutableRatios(final float[] ratios) {
            mRatios = ratios;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return mRatios[position];
        }
    }
}
