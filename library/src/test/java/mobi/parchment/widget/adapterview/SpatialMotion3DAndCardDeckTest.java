// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.assertNeutralTransform;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.dispatchTap;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.isDrawingOrderEnabled;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.layoutView;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.snapshotChildren;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.NeutralBoxAdapter;
import mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.RecordingItemClickListener;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SpatialMotion3DAndCardDeckTest {

    private final SpatialMotion3DTestSupport mHost = new SpatialMotion3DTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @After
    public void tearDown() {
        mHost.tearDown();
    }

    @Test
    public void coverFlow3DDrawingOrderPutsCenteredCardLastAndClearsOnPolicyNull() {
        // 5 items x 100px in a 500px viewport: item 2 sits dead-center (p == 0, z == 1.0),
        // items 1 & 3 at |p| == 0.4 (z == 0.6), items 0 & 4 at |p| == 0.8 (z == 0.2).
        final ListView<BaseAdapter> listView = mHost.createListView(false, 5, 100, 500, 240);
        final AbstractAdapterView<?, ?> host = listView;
        assertFalse(isDrawingOrderEnabled(host));

        listView.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        assertEquals(5, listView.getChildCount());
        assertTrue(isDrawingOrderEnabled(host));

        // Stable ascending Z-order: [0 (z=0.2), 4 (z=0.2), 1 (z=0.6), 3 (z=0.6), 2 (z=1.0)].
        assertEquals(0, listView.getChildDrawingOrder(5, 0));
        assertEquals(4, listView.getChildDrawingOrder(5, 1));
        assertEquals(1, listView.getChildDrawingOrder(5, 2));
        assertEquals(3, listView.getChildDrawingOrder(5, 3));
        assertEquals(2, listView.getChildDrawingOrder(5, 4));
        assertSame(
                listView.getChildAt(2), host.mMotionHost.mHitTestRouter.childInDrawingOrder(5, 4));

        // Clearing the policy disables motion drawing order and restores neutral transforms.
        listView.setItemMotionPolicy(null);
        assertFalse(isDrawingOrderEnabled(host));
        for (int index = 0; index < listView.getChildCount(); index++) {
            assertNeutralTransform(listView.getChildAt(index));
        }
    }

    @Test
    public void pinnedHeadingRemainsStrictlyAboveAllSpatialMotionCardsInGridPatternView() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final NeutralBoxAdapter sectionItems =
                new NeutralBoxAdapter(activity, 20, 100, true, 200, "Card ");
        final SectionAdapter sections = new SectionAdapter(1, true);
        sections.insertSection(0, sectionItems);

        final GridPatternView<Adapter> gridView = new GridPatternView<>(activity);
        gridView.setSectionLayoutLookup(child -> SectionLayout.rows().withPinnedHeader(60));
        gridView.setAdapter(sections);
        root.addView(gridView, new FrameLayout.LayoutParams(100, 500));
        layoutView(gridView, 100, 500);
        shadowOf(Looper.getMainLooper()).idle();

        // Scroll past the centered initial offset so section 0's header actively pins at top=0.
        assertTrue(gridView.scrollByPixels(350) > 0);
        final View pinnedHeading = gridView.sceneLayout().getPinnedHeading();
        assertNotNull(pinnedHeading);
        final int pinnedChildIndex = gridView.indexOfChild(pinnedHeading);
        assertTrue(pinnedChildIndex >= 0);

        pinnedHeading.setElevation(9f);
        gridView.setItemMotionPolicy(CardTransformPresets.coverFlow3D());

        final AbstractAdapterView<?, ?> gridHost = gridView;
        final int childCount = gridView.getChildCount();
        assertTrue(childCount >= 4);
        assertTrue(isDrawingOrderEnabled(gridHost));
        // Pinned heading MUST draw strictly last (on top of every 3D motion card).
        assertEquals(pinnedChildIndex, gridView.getChildDrawingOrder(childCount, childCount - 1));
        assertSame(
                pinnedHeading,
                gridHost.mMotionHost.mHitTestRouter.childInDrawingOrder(
                        childCount, childCount - 1));

        // The non-pinned card closest to the vertical viewport center (250px) must sit directly
        // beneath the pinned heading and above all outer cards.
        View closestToCenter = null;
        float minDist = Float.POSITIVE_INFINITY;
        for (int index = 0; index < childCount; index++) {
            final View child = gridView.getChildAt(index);
            if (child == null || child == pinnedHeading) {
                continue;
            }
            final float center = (child.getTop() + child.getBottom()) * 0.5f;
            final float dist = Math.abs(center - 250f);
            if (dist < minDist) {
                minDist = dist;
                closestToCenter = child;
            }
        }
        assertNotNull(closestToCenter);
        assertSame(
                closestToCenter,
                gridHost.mMotionHost.mHitTestRouter.childInDrawingOrder(
                        childCount, childCount - 2));

        // Pinned heading must stay untransformed and retain its PinnedHeadingZ elevation.
        assertEquals(9f, pinnedHeading.getElevation(), 0.001f);
        assertEquals(0f, pinnedHeading.getRotationX(), 0.001f);
        assertEquals(0f, pinnedHeading.getRotationY(), 0.001f);
        assertEquals(1f, pinnedHeading.getScaleX(), 0.001f);
    }

    @Test
    public void overlappingSpatialCardsHitTestFrontmostHigherZCardFirst() {
        final ListView<BaseAdapter> listView = mHost.createListView(false, 4, 120, 480, 240);
        // Translate card 0 (child index 0) onto card 1's screen area [120, 240] and give card 0
        // strictly HIGHER zOrder than card 1 (which has a higher child index!).
        final SpatialMotionPolicy overlapPolicy =
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        if (pose.getPosition() == 0) {
                            out.setTranslationX(120f);
                            out.setZOrder(10f);
                        } else if (pose.getPosition() == 1) {
                            out.setZOrder(1f);
                        } else {
                            out.setZOrder(0f);
                        }
                    }
                };
        listView.setItemMotionPolicy(overlapPolicy);

        final int count = listView.getChildCount();
        assertTrue(count >= 2);
        // Card 0 draws LAST (frontmost) despite having child index 0 < 1.
        assertEquals(0, listView.getChildDrawingOrder(count, count - 1));

        final RecordingItemClickListener clickListener = new RecordingItemClickListener();
        listView.setOnItemClickListener(clickListener);

        // Tap inside the overlapping region [120, 240] x [20, 220] -> MUST hit frontmost card 0!
        dispatchTap(listView, 180f, 120f);
        assertEquals(0, clickListener.mLastPosition);
    }

    @Test
    public void backFaceCulledChildSkipsDrawWithoutViewGoneAndSkipsHitTesting() {
        final ListView<BaseAdapter> listView = mHost.createListView(false, 4, 120, 480, 240);
        // Cull position 0 while leaving position 1 visible and translated onto position 0's box.
        final SpatialMotionPolicy cullPolicy =
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        if (pose.getPosition() == 0) {
                            out.setVisible(false);
                            out.setZOrder(10f);
                        } else if (pose.getPosition() == 1) {
                            out.setTranslationX(-120f);
                            out.setVisible(true);
                            out.setZOrder(1f);
                        }
                    }
                };
        listView.setItemMotionPolicy(cullPolicy);

        final View culledChild = listView.getChildAt(0);
        assertNotNull(culledChild);
        // Culling MUST NOT mutate View visibility to GONE (zero layout invalidation).
        assertEquals(View.VISIBLE, culledChild.getVisibility());
        final int childCount = listView.getChildCount();
        assertNull(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.childInDrawingOrder(
                                childCount, childCount - 1));

        final Bitmap bitmap = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        assertFalse(listView.drawChild(canvas, culledChild, 0L));
        bitmap.recycle();

        // Tap at (60, 120) (covered by culled card 0 and visible card 1) -> hits visible card 1!
        final RecordingItemClickListener clickListener = new RecordingItemClickListener();
        listView.setOnItemClickListener(clickListener);
        dispatchTap(listView, 60f, 120f);
        assertEquals(1, clickListener.mLastPosition);
    }

    @Test
    public void perspectiveCameraDistanceGuardsWritesAndResetsOnRecycleClearDetach() {
        final MotionTransform3D transform = new MotionTransform3D();
        assertEquals(
                MotionTransform3D.DEFAULT_CAMERA_DISTANCE_MULTIPLIER,
                transform.getCameraDistanceMultiplier(),
                0.001f);
        assertEquals(480f * 1f * 1f * 8f, transform.computeCameraDistancePx(0.75f), 0.01f);
        assertEquals(480f * 1f * 1f * 8f, transform.computeCameraDistancePx(1f), 0.01f);
        assertEquals(480f * 2.5f * 2.5f * 8f, transform.computeCameraDistancePx(2.5f), 0.01f);

        transform.setCameraDistanceMultiplier(10f);
        assertEquals(480f * 3f * 3f * 10f, transform.computeCameraDistancePx(3f), 0.01f);

        // Guard redundant cameraDistance writes and pivot reset, while preserving elevation and
        // app-set translationZ.
        final CameraCountingView spy = new CameraCountingView(mHost.mContext);
        spy.layout(0, 0, 120, 80);
        spy.setElevation(6f);
        spy.setTranslationZ(4f);
        transform.setPivotFractionX(0f);
        transform.setPivotFractionY(1f);
        transform.setRotationY(30f);
        transform.applyToView(spy, 2f);
        assertEquals(1, spy.mCameraDistanceWrites);
        assertEquals(480f * 2f * 2f * 10f, spy.getCameraDistance(), 0.01f);
        assertEquals(0f, spy.getPivotX(), 0.01f);
        assertEquals(80f, spy.getPivotY(), 0.01f);
        assertEquals(6f, spy.getElevation(), 0.001f);
        assertEquals(4f, spy.getTranslationZ(), 0.001f);

        // Repeating the identical camera distance writes 0 additional times.
        transform.applyToView(spy, 2f);
        assertEquals(1, spy.mCameraDistanceWrites);

        // Standalone apply + back-face culling hides with INVISIBLE, and reset restores VISIBLE,
        // while app-set GONE / INVISIBLE stays untouched!
        final SpatialMotionPolicy cylinder =
                CardTransformPresets.cylindricalWheel(300f, 120f, 0.7f, true, 8f);
        cylinder.apply(spy, new ItemMotionPose(0, 500f, 1f, 1f, 400f, 0f, false, false));
        assertEquals(View.INVISIBLE, spy.getVisibility());
        ItemMotionPolicy.resetTransformProperties(spy);
        assertEquals(View.VISIBLE, spy.getVisibility());
        assertEquals(ItemMotionPose.defaultCameraDistance(spy), spy.getCameraDistance(), 0.01f);
        assertEquals(6f, spy.getElevation(), 0.001f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertFalse(spy.isPivotSet());
        } else {
            assertEquals(60f, spy.getPivotX(), 0.01f);
            assertEquals(40f, spy.getPivotY(), 0.01f);
        }

        // If an app explicitly sets GONE while hidden by standalone culling, reset leaves it GONE.
        cylinder.apply(spy, new ItemMotionPose(0, 500f, 1f, 1f, 400f, 0f, false, false));
        assertEquals(View.INVISIBLE, spy.getVisibility());
        spy.setVisibility(View.GONE);
        ItemMotionPolicy.resetTransformProperties(spy);
        assertEquals(View.GONE, spy.getVisibility());
        spy.setVisibility(View.VISIBLE);

        // App-hidden views stay hidden across resetTransformProperties.
        spy.setVisibility(View.INVISIBLE);
        ItemMotionPolicy.resetTransformProperties(spy);
        assertEquals(View.INVISIBLE, spy.getVisibility());
        spy.setVisibility(View.GONE);
        ItemMotionPolicy.resetTransformProperties(spy);
        assertEquals(View.GONE, spy.getVisibility());

        // Full lifecycle reset in AbstractAdapterView on recycle, clear, and detach.
        final ListView<BaseAdapter> listView = mHost.createListView(false, 25, 100, 400, 200);
        final NeutralBoxAdapter adapter = (NeutralBoxAdapter) listView.getAdapter();
        listView.setItemMotionPolicy(CardTransformPresets.cardCube());
        final View firstChild = listView.getChildAt(0);
        assertNotNull(firstChild);
        final float safeDensity = Math.max(1f, ItemMotionPose.displayDensity(firstChild));
        assertEquals(480f * safeDensity * safeDensity * 8f, firstChild.getCameraDistance(), 0.01f);

        listView.scrollToPosition(20);
        layoutView(listView, 400, 200);
        assertTrue(adapter.mRecycledCount > 0);
        assertTrue(adapter.mAllRecycledViewsWereNeutral);

        final List<View> attached = snapshotChildren(listView);
        listView.setItemMotionPolicy(null);
        for (int i = 0; i < attached.size(); i++) {
            final View child = attached.get(i);
            assertNeutralTransform(child);
            assertEquals(
                    ItemMotionPose.defaultCameraDistance(child), child.getCameraDistance(), 0.01f);
        }

        listView.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        final List<View> attachedBeforeDetach = snapshotChildren(listView);
        listView.onDetachedFromWindow();
        for (int i = 0; i < attachedBeforeDetach.size(); i++) {
            final View child = attachedBeforeDetach.get(i);
            assertNeutralTransform(child);
            assertEquals(
                    ItemMotionPose.defaultCameraDistance(child), child.getCameraDistance(), 0.01f);
        }
    }

    @Test
    public void motionOverlayDimAndSpecularClampAndRenderCleanly() {
        final MotionTransform3D out = new MotionTransform3D();
        out.setDimAlpha(2.5f);
        assertEquals(1f, out.getDimAlpha(), 0.001f);
        out.setDimAlpha(-0.4f);
        assertEquals(0f, out.getDimAlpha(), 0.001f);
        out.setDimAlpha(Float.NaN);
        assertEquals(0f, out.getDimAlpha(), 0.001f);
        out.setSpecularIntensity(1.5f);
        assertEquals(1f, out.getSpecularIntensity(), 0.001f);
        out.setSpecularIntensity(-1f);
        assertEquals(0f, out.getSpecularIntensity(), 0.001f);

        final ListView<BaseAdapter> listView = mHost.createListView(false, 5, 100, 500, 200);
        listView.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        final Bitmap bitmap = Bitmap.createBitmap(500, 200, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        listView.draw(canvas);
        bitmap.recycle();
    }

    @Test
    public void motionTransform3DCameraDistanceDensitySquaredClearanceAndPreLayoutPivotGuard() {
        final MotionTransform3D transform = new MotionTransform3D();

        // 1. Camera distance scales with density^2 so effective Z_dp = 0.45 * d / density^2 stays
        // strictly invariant (1728 dp at default multiplier 8f) across 1.0x, 2.625x, and 4.0x.
        final float[] densities = {1.0f, 2.625f, 4.0f};
        final float d1 = transform.computeCameraDistancePx(1.0f);
        for (final float density : densities) {
            final float d = transform.computeCameraDistancePx(density);
            assertEquals(d1 * density * density, d, 0.1f);
            final float effectiveZDp = (0.45f * d) / (density * density);
            assertEquals(1728f, effectiveZDp, 0.1f);
        }

        // 2. Safe clearance floor ensures Z_px = 0.45 * d / density >= 1.8 * maxExtent even with
        // small multiplier on tall/wide cards (Pixel 8 full-screen 1080x1920).
        transform.setCameraDistanceMultiplier(1f);
        final View fullScreenCard = new View(mHost.mContext);
        fullScreenCard.layout(0, 0, 1080, 1920);
        transform.applyToView(fullScreenCard, 2.625f);
        final float appliedD = fullScreenCard.getCameraDistance();
        final float effectiveZPx = (0.45f * appliedD) / 2.625f;
        assertTrue(
                "Expected camera Z_px >= 1.8 * 1920, got " + effectiveZPx,
                effectiveZPx >= (1.8f * 1920f) - 0.1f);

        // 3. Pre-layout pivot guard: applying non-centered pivot fractions on an unmeasured 0x0
        // view must NOT latch isPivotSet() on API 28+.
        final MotionTransform3D edgePivot = new MotionTransform3D();
        edgePivot.setPivotFractionX(0f);
        edgePivot.setPivotFractionY(1f);
        final View unmeasuredView = new View(mHost.mContext);
        edgePivot.applyToView(unmeasuredView, 2.625f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertFalse(unmeasuredView.isPivotSet());
        }

        // 4. ItemMotionPose.resetCameraDistanceAndPivot skips resetPivot() on API 28+ when
        // !isPivotSet(), and calls it once when pivot was explicitly set.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            final PivotResetCountingView pivotSpy = new PivotResetCountingView(mHost.mContext);
            pivotSpy.layout(0, 0, 120, 80);
            assertFalse(pivotSpy.isPivotSet());
            ItemMotionPose.resetCameraDistanceAndPivot(pivotSpy);
            assertEquals(0, pivotSpy.mResetPivotCalls);

            pivotSpy.setPivotX(0f);
            assertTrue(pivotSpy.isPivotSet());
            ItemMotionPose.resetCameraDistanceAndPivot(pivotSpy);
            assertEquals(1, pivotSpy.mResetPivotCalls);
            assertFalse(pivotSpy.isPivotSet());
        }
    }

    private static final class CameraCountingView extends View {
        int mCameraDistanceWrites;

        CameraCountingView(final Context context) {
            super(context);
        }

        @Override
        public void setCameraDistance(final float distance) {
            mCameraDistanceWrites++;
            super.setCameraDistance(distance);
        }
    }

    private static final class PivotResetCountingView extends View {
        int mResetPivotCalls;

        PivotResetCountingView(final Context context) {
            super(context);
        }

        @Override
        public void resetPivot() {
            mResetPivotCalls++;
            super.resetPivot();
        }
    }
}
