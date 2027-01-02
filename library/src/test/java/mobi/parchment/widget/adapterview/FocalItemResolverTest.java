// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class FocalItemResolverTest {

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
    public void centeredHostDetectionAndAutoPlayStopCountCoverAllHostModes() {
        final HorizontalListView startList = new HorizontalListView(mActivity);
        assertThat(FocalItemResolver.isCenteredHost(startList)).isFalse();
        assertThat(FocalItemResolver.readAutoPlayStopCount(startList)).isZero();
        assertThat(FocalItemResolver.readFocalPosition(startList)).isZero();

        startList.setAdapter(FixedRows.stable(6, 100, 100).withContext(mActivity));
        mount(startList, 300, 100);
        assertThat(FocalItemResolver.readAutoPlayStopCount(startList)).isEqualTo(6);
        assertThat(FocalItemResolver.readFocalPosition(startList)).isZero();

        // SnapAlignment.CENTER marks host as centered.
        startList.setSnapAlignment(SnapAlignment.CENTER);
        assertThat(FocalItemResolver.isCenteredHost(startList)).isTrue();

        // SpatialMotionPolicy also marks host as centered even when snap alignment is START.
        startList.setSnapAlignment(SnapAlignment.START);
        assertThat(FocalItemResolver.isCenteredHost(startList)).isFalse();
        startList.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        assertThat(FocalItemResolver.isCenteredHost(startList)).isTrue();

        // MaskedCarouselView reports its own focal stop count and focal position.
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(FixedRows.stable(5, 160, 120).withContext(mActivity));
        mount(carousel, 320, 120);
        assertThat(FocalItemResolver.readAutoPlayStopCount(carousel)).isPositive();
        assertThat(FocalItemResolver.readFocalPosition(carousel)).isGreaterThanOrEqualTo(0);
    }

    @Test
    public void readFocalPositionAndReadPageStateCoverCenteredVerticalAndHorizontalLayouts() {
        // Vertical centered list with multiple visible items and hidden child skipping.
        final VerticalListView<Adapter> vList = new VerticalListView<>(mActivity);
        vList.setSnapAlignment(SnapAlignment.CENTER);
        vList.setAdapter(FixedRows.stable(10, 200, 100).withContext(mActivity));
        mount(vList, 200, 300);

        final int[] countAndPage = new int[2];
        final float[] offset = new float[1];

        // At rest, item 0 is centered (or near center); scroll so item 2 is near viewport center.
        vList.scrollByPixels(200);
        final int focal = FocalItemResolver.readFocalPosition(vList);
        assertThat(focal).isGreaterThanOrEqualTo(1);
        assertThat(FocalItemResolver.readPageState(vList, countAndPage, offset)).isFalse();
        assertThat(countAndPage[0]).isEqualTo(10);
        assertThat(offset[0]).isBetween(0f, 1f);

        // Cull the centered child via SpatialMotionPolicy (visible=false) so FocalItemResolver
        // skips it.
        vList.setItemMotionPolicy(
                (SpatialMotionPolicy)
                        (pose, out) -> {
                            if (pose.getPosition() == focal) {
                                out.setVisible(false);
                            }
                        });
        ParchmentViewTestFixtures.layoutExactly(vList, 200, 300);
        assertThat(FocalItemResolver.readFocalPosition(vList)).isNotEqualTo(focal);
        vList.setItemMotionPolicy(null);

        // Horizontal centered list where all children are positioned after viewport center ->
        // leadingPos fallback.
        final HorizontalListView hList = new HorizontalListView(mActivity);
        hList.setSnapAlignment(SnapAlignment.CENTER);
        hList.setAdapter(FixedRows.stable(8, 100, 100).withContext(mActivity));
        mount(hList, 400, 100);
        for (int i = 0; i < hList.getChildCount(); i++) {
            final View child = hList.getChildAt(i);
            child.layout(300 + i * 100, 0, 400 + i * 100, 100);
        }
        assertThat(FocalItemResolver.readPageState(hList, countAndPage, offset)).isFalse();
        assertThat(countAndPage[1]).isEqualTo(0);
        assertThat(offset[0]).isZero();

        // Hide all children -> falls through to non-centered path.
        for (int i = 0; i < hList.getChildCount(); i++) {
            hList.getChildAt(i).setVisibility(View.INVISIBLE);
        }
        assertThat(FocalItemResolver.readFocalPosition(hList)).isGreaterThanOrEqualTo(0);
        assertThat(FocalItemResolver.readPageState(hList, countAndPage, offset)).isFalse();

        // Unmounted empty list returns early cleanly.
        final HorizontalListView empty = new HorizontalListView(mActivity);
        assertThat(FocalItemResolver.readPageState(empty, countAndPage, offset)).isFalse();
        assertThat(countAndPage[0]).isZero();
        assertThat(countAndPage[1]).isZero();
        assertThat(offset[0]).isZero();
    }

    @Test
    public void readPageStateCoversNonCenteredStartAlignedAndCarouselPaths() {
        final HorizontalListView hList = new HorizontalListView(mActivity);
        hList.setAdapter(FixedRows.stable(10, 100, 120).withContext(mActivity));
        mount(hList, 300, 120);
        hList.scrollByPixels(40);

        final int[] countAndPage = new int[2];
        final float[] offset = new float[1];
        assertThat(FocalItemResolver.readPageState(hList, countAndPage, offset)).isFalse();
        assertThat(countAndPage[0]).isEqualTo(10);
        assertThat(countAndPage[1]).isZero();
        assertThat(offset[0]).isCloseTo(0.4f, within(0.05f));

        // Vertical start-aligned list.
        final VerticalListView<Adapter> vList = new VerticalListView<>(mActivity);
        vList.setAdapter(FixedRows.stable(10, 200, 100).withContext(mActivity));
        mount(vList, 200, 300);
        vList.scrollByPixels(50);
        assertThat(FocalItemResolver.readPageState(vList, countAndPage, offset)).isFalse();
        assertThat(offset[0]).isCloseTo(0.5f, within(0.05f));

        // MaskedCarouselView readIndicatorPageState path.
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(FixedRows.stable(6, 160, 120).withContext(mActivity));
        mount(carousel, 320, 120);
        assertThat(FocalItemResolver.readPageState(carousel, countAndPage, offset)).isFalse();
        assertThat(countAndPage[0]).isPositive();
    }

    @Test
    public void computeCenteredOffsetCoversBoundChildFallbackChildFallbackExtentAndZeroClamps() {
        // Vertical host with bound child (extent 100 in 300px viewport -> offset 100).
        final VerticalListView<Adapter> vList = new VerticalListView<>(mActivity);
        vList.setAdapter(FixedRows.stable(10, 200, 100).withContext(mActivity));
        mount(vList, 200, 300);
        assertThat(FocalItemResolver.computeCenteredOffset(vList, 0, 50)).isEqualTo(100);
        // Unbound far position falls back to existing laid-out child extent (100 -> offset 100).
        assertThat(FocalItemResolver.computeCenteredOffset(vList, 9, 50)).isEqualTo(100);

        // Padding consuming host extent -> 0.
        vList.setPadding(0, 160, 0, 160);
        assertThat(FocalItemResolver.computeCenteredOffset(vList, 0, 50)).isZero();
        vList.setPadding(0, 0, 0, 0);

        // Horizontal host without children falls back to fallbackCardExtent, and clamps
        // oversized/non-positive to 0.
        final HorizontalListView emptyH = new HorizontalListView(mActivity);
        mount(emptyH, 400, 100);
        assertThat(FocalItemResolver.computeCenteredOffset(emptyH, 0, 120)).isEqualTo(140);
        assertThat(FocalItemResolver.computeCenteredOffset(emptyH, 0, 400)).isZero();
        assertThat(FocalItemResolver.computeCenteredOffset(emptyH, 0, 500)).isZero();
        assertThat(FocalItemResolver.computeCenteredOffset(emptyH, 0, 0)).isZero();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }
}
