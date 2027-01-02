// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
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
public final class TileClippingAndBridgeTest {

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
    public void viewportHandlesVisibilityWindowAlphaAncestorClipsSingularMatrixAndPadding() {
        final FrameLayout ancestor = new FrameLayout(mActivity);
        final FrameLayout host = new FrameLayout(mActivity);
        ancestor.addView(host, new FrameLayout.LayoutParams(200, 200));
        mRoot.addView(ancestor, new FrameLayout.LayoutParams(300, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 300, 300);
        shadowOf(Looper.getMainLooper()).idle();

        final TileClipping clipping = new TileClipping();
        // Headless window defaults to GONE -> viewport returns false.
        assertThat(clipping.viewport(host, null)).isFalse();

        ParchmentViewTestFixtures.makeWindowVisible(mRoot);
        ParchmentViewTestFixtures.makeWindowVisible(ancestor);
        ParchmentViewTestFixtures.makeWindowVisible(host);
        assertThat(clipping.viewport(host, null)).isTrue();

        // Hidden host -> false.
        host.setVisibility(View.GONE);
        assertThat(clipping.viewport(host, null)).isFalse();
        host.setVisibility(View.VISIBLE);

        // Zero alpha on ancestor -> false.
        ancestor.setAlpha(0f);
        assertThat(clipping.viewport(host, null)).isFalse();
        ancestor.setAlpha(1f);

        // Ancestor clip bounds intersecting vs disjoint.
        ancestor.setClipBounds(new Rect(10, 20, 150, 160));
        assertThat(clipping.viewport(host, null)).isTrue();
        final Rect vp = new Rect();
        clipping.viewportBounds(vp);
        assertThat(vp).isEqualTo(new Rect(10, 20, 150, 160));

        ancestor.setClipBounds(new Rect(250, 250, 300, 300));
        assertThat(clipping.viewport(host, null)).isFalse();

        // Singular transform on host makes mToParent.invert() fail when ancestor has clip bounds.
        ancestor.setClipBounds(new Rect(0, 0, 200, 200));
        host.setScaleX(0f);
        assertThat(clipping.viewport(host, null)).isFalse();
        host.setScaleX(1f);
        ancestor.setClipBounds(null);

        // Host clipToPadding true: padding swallowing viewport returns false; false ignores
        // padding.
        host.setPadding(200, 0, 0, 0);
        host.setClipToPadding(true);
        assertThat(clipping.viewport(host, null)).isFalse();
        host.setClipToPadding(false);
        assertThat(clipping.viewport(host, null)).isTrue();
        host.setPadding(0, 0, 0, 0);
        host.setClipToPadding(true);
    }

    @Test
    public void measureAndIntersectsHostCoverVisibilityClipsPaddingAndAvailableRect() {
        final FrameLayout host = new FrameLayout(mActivity);
        final FrameLayout container = new FrameLayout(mActivity);
        final View child = new View(mActivity);
        container.addView(child, new FrameLayout.LayoutParams(100, 100));
        host.addView(container, new FrameLayout.LayoutParams(120, 120));
        mRoot.addView(host, new FrameLayout.LayoutParams(200, 200));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 200);
        ParchmentViewTestFixtures.makeWindowVisible(mRoot);
        ParchmentViewTestFixtures.makeWindowVisible(host);

        final TileClipping clipping = new TileClipping();
        final Rect available = new Rect();

        // Host clipBounds disjoint -> intersectsHost returns false.
        host.setClipBounds(new Rect(300, 300, 400, 400));
        assertThat(clipping.intersectsHost(host, child, available)).isFalse();
        host.setClipBounds(new Rect(0, 0, 200, 200));

        // Host clipToPadding swallowing viewport -> intersectsHost returns false.
        host.setPadding(150, 0, 150, 0);
        host.setClipToPadding(true);
        assertThat(clipping.intersectsHost(host, child, available)).isFalse();
        host.setPadding(0, 0, 0, 0);

        // Normal intersectsHost populates available and bounds.
        assertThat(clipping.intersectsHost(host, child, available)).isTrue();
        assertThat(available).isEqualTo(new Rect(0, 0, 100, 100));
        assertThat(clipping.intersectsHost(host, child)).isTrue();

        // Child visibility / alpha / clip bounds / detached.
        child.setVisibility(View.INVISIBLE);
        assertThat(clipping.measure(host, child)).isFalse();
        child.setVisibility(View.VISIBLE);

        child.setAlpha(0f);
        assertThat(clipping.measure(host, child)).isFalse();
        child.setAlpha(1f);

        child.setClipBounds(new Rect(200, 200, 250, 250));
        assertThat(clipping.measure(host, child)).isFalse();
        child.setClipBounds(new Rect(10, 10, 90, 90));
        assertThat(clipping.measure(host, child)).isTrue();
        child.setClipBounds(null);

        final View detached = new View(mActivity);
        detached.layout(0, 0, 50, 50);
        assertThat(clipping.measure(host, detached)).isFalse();

        // Exercise each of the 4 padding edges in hasPadding(group) with clipToPadding true/false.
        container.setClipChildren(false);
        container.setClipToPadding(true);
        container.setPadding(0, 10, 0, 0);
        assertThat(clipping.measure(host, child)).isTrue();
        container.setPadding(0, 0, 10, 0);
        assertThat(clipping.measure(host, child)).isTrue();
        container.setPadding(0, 0, 0, 10);
        assertThat(clipping.measure(host, child)).isTrue();
        container.setPadding(120, 0, 0, 0);
        assertThat(clipping.measure(host, child)).isFalse();
        container.setClipToPadding(false);
        assertThat(clipping.measure(host, child)).isTrue();
        container.setPadding(0, 0, 0, 0);
        container.setClipChildren(true);

        // Child moved completely outside host viewport returns false.
        child.layout(500, 500, 600, 600);
        assertThat(clipping.measure(host, child)).isFalse();
    }

    @Test
    public void fractionCoversAllFourHeadingOverlapSidesCornerCompleteOcclusionAndZeroArea() {
        final FrameLayout host = new FrameLayout(mActivity);
        final View tile = new View(mActivity);
        final View heading = new View(mActivity);
        host.addView(tile);
        host.addView(heading);
        mRoot.addView(host, new FrameLayout.LayoutParams(200, 200));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 200);
        ParchmentViewTestFixtures.makeWindowVisible(mRoot);
        ParchmentViewTestFixtures.makeWindowVisible(host);

        final TileClipping clipping = new TileClipping();

        // Zero-area tile -> fraction returns 0.0.
        tile.layout(0, 0, 0, 0);
        assertThat(clipping.viewport(host, null)).isTrue();
        assertThat(clipping.fraction(false)).isEqualTo(0.0);

        // Place tile at [40, 40, 140, 140] (100x100 = 10,000 px^2).
        tile.layout(40, 40, 140, 140);

        // 1. Top overlap across full width: heading [0, 0, 200, 70] -> trims bounds.top to 70.
        heading.layout(0, 0, 200, 70);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.7, within(1e-6));
        assertThat(clipping.bounds()).isEqualTo(new Rect(40, 70, 140, 140));
        // When isHeading=true, heading overlap is ignored.
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(true)).isCloseTo(1.0, within(1e-6));

        // 2. Bottom overlap across full width: heading [0, 110, 200, 200] -> trims bounds.bottom to
        // 110.
        heading.layout(0, 110, 200, 200);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.7, within(1e-6));
        assertThat(clipping.bounds()).isEqualTo(new Rect(40, 40, 140, 110));

        // 3. Left overlap across full height: heading [0, 0, 65, 200] -> trims bounds.left to 65.
        heading.layout(0, 0, 65, 200);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.75, within(1e-6));
        assertThat(clipping.bounds()).isEqualTo(new Rect(65, 40, 140, 140));

        // 4. Right overlap across full height: heading [115, 0, 200, 200] -> trims bounds.right to
        // 115.
        heading.layout(115, 0, 200, 200);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.75, within(1e-6));
        assertThat(clipping.bounds()).isEqualTo(new Rect(40, 40, 115, 140));

        // 5. Interior/middle horizontal band & vertical band (neither top nor bottom edge touched).
        heading.layout(0, 60, 200, 80);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.8, within(1e-6));
        assertThat(clipping.bounds()).isEqualTo(new Rect(40, 40, 140, 140));

        heading.layout(60, 0, 80, 200);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.8, within(1e-6));

        // 6. Partial corner overlap (reduces area without trimming bounds).
        heading.layout(0, 0, 90, 90);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isCloseTo(0.75, within(1e-6));
        assertThat(clipping.bounds()).isEqualTo(new Rect(40, 40, 140, 140));

        // 7. Complete occlusion by heading -> area <= 0.0 -> returns 0.0.
        heading.layout(0, 0, 200, 200);
        assertThat(clipping.viewport(host, heading)).isTrue();
        assertThat(clipping.measure(host, tile)).isTrue();
        assertThat(clipping.fraction(false)).isEqualTo(0.0);
    }

    @Test
    public void tileExposureBridgeAndSubscriptionSourceDefaultsWorkEndToEnd() {
        final FrameLayout host = new FrameLayout(mActivity);
        final View tile = new View(mActivity);
        host.addView(tile, new FrameLayout.LayoutParams(100, 100));
        mRoot.addView(host, new FrameLayout.LayoutParams(200, 200));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 200);
        ParchmentViewTestFixtures.makeWindowVisible(mRoot);
        ParchmentViewTestFixtures.makeWindowVisible(host);

        final Object adapterToken = new Object();
        final Long[] idHolder = new Long[] {42L};
        final boolean[] released = new boolean[] {false};

        final TileExposureBridge.Source bridgeSource =
                new TileExposureBridge.Source() {
                    @Override
                    public Object adapter() {
                        return adapterToken;
                    }

                    @Override
                    public long revision() {
                        return 1L;
                    }

                    @Override
                    public boolean ready() {
                        return true;
                    }

                    @Override
                    public View pinned() {
                        return null;
                    }

                    @Override
                    public int position(final View child) {
                        return 0;
                    }

                    @Override
                    public Long stableId(final View child) {
                        return idHolder[0];
                    }

                    @Override
                    public View content(final View child) {
                        return child;
                    }

                    @Override
                    public void release() {
                        released[0] = true;
                    }
                };

        // Cover default methods on TileExposureBridge.Source (both non-null and null stableId).
        assertThat(bridgeSource.supportsPrimitiveStableIds()).isFalse();
        assertThat(bridgeSource.hasStableIds()).isFalse();
        assertThat(bridgeSource.stableIdValue(tile)).isEqualTo(42L);
        idHolder[0] = null;
        assertThat(bridgeSource.stableIdValue(tile)).isZero();
        idHolder[0] = 42L;

        // Cover default methods on TileExposureSubscription.Source.
        final TileExposureSubscription.Source subSource =
                new TileExposureSubscription.Source() {
                    @Override
                    public Object adapter() {
                        return adapterToken;
                    }

                    @Override
                    public long revision() {
                        return 1L;
                    }

                    @Override
                    public boolean ready() {
                        return true;
                    }

                    @Override
                    public View pinned() {
                        return null;
                    }

                    @Override
                    public int position(final View child) {
                        return 0;
                    }

                    @Override
                    public Long stableId(final View child) {
                        return idHolder[0];
                    }

                    @Override
                    public View content(final View child) {
                        return child;
                    }

                    @Override
                    public void release() {}
                };
        assertThat(subSource.supportsPrimitiveStableIds()).isFalse();
        assertThat(subSource.hasStableIds()).isFalse();
        assertThat(subSource.hasStableId(tile)).isFalse();
        assertThat(subSource.stableIdValue(tile)).isEqualTo(42L);
        idHolder[0] = null;
        assertThat(subSource.hasStableId(tile)).isFalse();
        assertThat(subSource.stableIdValue(tile)).isZero();
        idHolder[0] = 42L;

        // Exercise TileExposureBridge.observe() end-to-end and close().
        final List<TileExposure> entered = new ArrayList<>();
        final TileExposureSubscription subscription =
                TileExposureBridge.observe(
                        host,
                        bridgeSource,
                        0.5,
                        0L,
                        new OnTileExposureListener() {
                            @Override
                            public void onTileEntered(final TileExposure exposure) {
                                entered.add(exposure);
                            }

                            @Override
                            public void onTileExited(final TileExposure exposure) {}
                        });
        host.getViewTreeObserver().dispatchOnPreDraw();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(entered).hasSize(1);
        assertThat(entered.get(0).getStableId()).isEqualTo(42L);
        subscription.close();
        assertThat(released[0]).isTrue();
    }
}
