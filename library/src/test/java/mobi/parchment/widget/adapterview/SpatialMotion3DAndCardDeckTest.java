// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SpatialMotion3DAndCardDeckTest {

    private Context mContext;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void coverFlow3DDrawingOrderPutsCenteredCardLastAndClearsOnPolicyNull() {
        // 5 items x 100px in a 500px viewport: item 2 sits dead-center (p == 0, z == 1.0),
        // items 1 & 3 at |p| == 0.4 (z == 0.6), items 0 & 4 at |p| == 0.8 (z == 0.2).
        final ListView<BaseAdapter> listView = createListView(false, 5, 100, 500, 240);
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

        final FixedBoxAdapter sectionItems = new FixedBoxAdapter(activity, 20, 100, true);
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
        final ListView<BaseAdapter> listView = createListView(false, 4, 120, 480, 240);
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
        final ListView<BaseAdapter> listView = createListView(false, 4, 120, 480, 240);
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
        final CameraCountingView spy = new CameraCountingView(mContext);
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
        final ListView<BaseAdapter> listView = createListView(false, 25, 100, 400, 200);
        final FixedBoxAdapter adapter = (FixedBoxAdapter) listView.getAdapter();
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

        final ListView<BaseAdapter> listView = createListView(false, 5, 100, 500, 200);
        listView.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        final Bitmap bitmap = Bitmap.createBitmap(500, 200, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        listView.draw(canvas);
        bitmap.recycle();
    }

    @Test
    public void coverFlow3DHorizontalVerticalTrigPullAndReducedMotion() {
        final SpatialMotionPolicy policy =
                CardTransformPresets.coverFlow3D(45f, 0.75f, 0.5f, 0.5f, 0.4f, 9f);
        final MotionTransform3D out = new MotionTransform3D();

        // Center card: scale=1, alpha=1, rot=0, pull=0, zOrder=1, dim=0, specular=0.14.
        policy.evaluate(new ItemMotionPose(2, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getTranslationX(), 0.001f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertEquals(0f, out.getDimAlpha(), 0.001f);
        assertEquals(0.14f, out.getSpecularIntensity(), 0.001f);
        assertEquals(9f, out.getCameraDistanceMultiplier(), 0.001f);
        assertTrue(out.isVisible());

        // Horizontal right card (p = +0.5): rotationY = -22.5, inward pull < 0, dim = 0.2.
        policy.evaluate(new ItemMotionPose(3, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        final float cos225 = (float) Math.cos(Math.toRadians(22.5));
        final float expectedPull = -((1f - (0.875f * cos225)) + (0.5f * 0.5f)) * 100f;
        assertEquals(-22.5f, out.getRotationY(), 0.01f);
        assertEquals(0f, out.getRotationX(), 0.001f);
        assertEquals(expectedPull, out.getTranslationX(), 0.01f);
        assertTrue(out.getTranslationX() < 0f);
        assertEquals(0.875f, out.getScaleX(), 0.001f);
        assertEquals(0.75f, out.getAlpha(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertEquals(0.2f, out.getDimAlpha(), 0.001f);
        assertEquals(0f, out.getSpecularIntensity(), 0.001f);

        // Horizontal left card (p = -0.5): symmetric positive rotationY and positive inward pull.
        policy.evaluate(new ItemMotionPose(1, -100f, -0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(22.5f, out.getRotationY(), 0.01f);
        assertEquals(-expectedPull, out.getTranslationX(), 0.01f);
        assertTrue(out.getTranslationX() > 0f);

        // Vertical orientation uses rotationX and translationY!
        policy.evaluate(new ItemMotionPose(3, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(22.5f, out.getRotationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(expectedPull, out.getTranslationY(), 0.01f);
        assertEquals(0f, out.getTranslationX(), 0.001f);

        // Reduced motion returns clean identity.
        policy.evaluate(new ItemMotionPose(3, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void cylindricalWheelTrigBackFaceCullingAndReducedMotion() {
        final SpatialMotionPolicy wheel =
                CardTransformPresets.cylindricalWheel(300f, 120f, 0.7f, true, 8f);
        final MotionTransform3D out = new MotionTransform3D();

        // Center (c = 0): theta = 0, scale = 1, alpha = 1, zOrder = 1, visible = true.
        wheel.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getTranslationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.01f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        // Arc-length coupled mid-arc (c = 300 * pi/3 -> theta = 60 deg):
        // R*sin(60) - c wraps inward, convex drum rotY = +60, full minScale range, z = cos(60).
        final double rad60 = Math.toRadians(60.0);
        final float centerDist60 = (float) (300.0 * rad60);
        wheel.evaluate(new ItemMotionPose(1, centerDist60, 1f, 1f, 400f, 0f, false, false), out);
        final float expectedTx = (float) (300.0 * Math.sin(rad60)) - centerDist60;
        final float expectedScale = 0.7f + (0.3f * (float) Math.cos(rad60));
        assertEquals(expectedTx, out.getTranslationX(), 0.05f);
        assertTrue(out.getTranslationX() < 0f);
        assertEquals(60f, out.getRotationY(), 0.05f);
        assertEquals(expectedScale, out.getScaleX(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertEquals(0.5f, out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Vertical orientation uses convex drum rotationX = -60 and translationY.
        wheel.evaluate(new ItemMotionPose(1, centerDist60, 1f, 1f, 400f, 0f, true, false), out);
        assertEquals(expectedTx, out.getTranslationY(), 0.05f);
        assertEquals(-60f, out.getRotationX(), 0.05f);

        // Past 90 deg (c = 500 -> theta = 95.5 deg >= 90 deg): back-face culled!
        wheel.evaluate(new ItemMotionPose(2, 500f, 1f, 1f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);
        assertEquals(-1f, out.getZOrder(), 0.001f);

        // Default overload auto-scales radius cleanly and reduced motion returns identity.
        final SpatialMotionPolicy defaultWheel = CardTransformPresets.cylindricalWheel();
        defaultWheel.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertTrue(out.isVisible());
        assertTrue(out.getRotationY() > 0f);
        defaultWheel.evaluate(new ItemMotionPose(1, 500f, 1f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void cardCubeBookFlipAndAccordionFoldEdgePivotsAndReducedMotion() {
        final MotionTransform3D out = new MotionTransform3D();

        // 1. cardCube: edge pivots 0f for t > 0, 1f for t < 0 in both horizontal and vertical.
        final SpatialMotionPolicy cube = CardTransformPresets.cardCube(8f, 0.4f);
        cube.evaluate(new ItemMotionPose(1, 200f, 1f, 0.5f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationY(), 0.01f);
        assertEquals(0.2f, out.getDimAlpha(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        cube.evaluate(new ItemMotionPose(0, -200f, -1f, 0.5f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getPivotFractionX(), 0.001f);
        assertEquals(-45f, out.getRotationY(), 0.01f);
        assertTrue(out.isVisible());

        cube.evaluate(new ItemMotionPose(1, 200f, 1f, 0.5f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getPivotFractionY(), 0.001f);
        assertEquals(-45f, out.getRotationX(), 0.01f);

        cube.evaluate(new ItemMotionPose(0, -200f, -1f, 0.5f, 400f, 0f, true, false), out);
        assertEquals(1f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationX(), 0.01f);

        cube.evaluate(new ItemMotionPose(2, 400f, 1f, 0f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        cube.evaluate(new ItemMotionPose(1, 200f, 1f, 0.5f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 2. bookFlip: outgoing leaf (c <= 0) pivots on leading spine & lifts toward +Z; incoming
        // leaf (c > 0) sits flat underneath at center; back-face culls past 90 deg.
        final SpatialMotionPolicy book = CardTransformPresets.bookFlip(8f, 0.35f);
        book.evaluate(new ItemMotionPose(0, -50f, -0.25f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(-45f, out.getRotationY(), 0.01f);
        assertEquals(50f, out.getTranslationX(), 0.01f);
        assertEquals(1.75f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());
        assertTrue(out.getDimAlpha() > 0f);

        // Past 90 deg (c = -120, denom = 200 -> flip = 0.6 >= 0.5): back-face culled.
        book.evaluate(new ItemMotionPose(0, -120f, -0.6f, 1f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);
        assertEquals(-1f, out.getZOrder(), 0.001f);

        // Incoming leaf (c = +100, denom = 200 -> u = 0.5): sits flat underneath at center.
        book.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(-100f, out.getTranslationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        // Vertical outgoing leaf lifts bottom edge toward +Z (+rotationX).
        book.evaluate(new ItemMotionPose(0, -50f, -0.25f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationX(), 0.01f);
        assertEquals(50f, out.getTranslationY(), 0.01f);
        assertTrue(out.isVisible());

        book.evaluate(new ItemMotionPose(0, -120f, -0.6f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 3. accordionFold: alternating even (0f) / odd (1f) pivots, opposing +-65, free-edge pull.
        final SpatialMotionPolicy accordion = CardTransformPresets.accordionFold(8f, 0.35f);
        final float fullForeshorten = (float) ((1.0 - Math.cos(Math.toRadians(32.5))) * 200.0);

        // Even panel on right: left edge is the hinge facing center -> zero pull.
        accordion.evaluate(new ItemMotionPose(0, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(32.5f, out.getRotationY(), 0.01f);
        assertEquals(0f, out.getTranslationX(), 0.01f);

        // Odd panel on right: right edge is hinge, free left edge pulls inward by -foreshorten.
        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getPivotFractionX(), 0.001f);
        assertEquals(-32.5f, out.getRotationY(), 0.01f);
        assertEquals(-fullForeshorten, out.getTranslationX(), 0.05f);

        // Even panel on left: left edge is hinge, free right edge pulls inward by +foreshorten.
        accordion.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(32.5f, out.getRotationY(), 0.01f);
        assertEquals(fullForeshorten, out.getTranslationX(), 0.05f);

        // Vertical odd panel below center: bottom edge hinge, free top edge folds into -Z (+rotX).
        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(1f, out.getPivotFractionY(), 0.001f);
        assertEquals(32.5f, out.getRotationX(), 0.01f);
        assertEquals(-fullForeshorten, out.getTranslationY(), 0.05f);

        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void helixDepthWheelAndCardDeckStackAnchorCollapseAndReducedMotion() {
        final MotionTransform3D out = new MotionTransform3D();

        // 1. helixDepthWheel: cross-axis sin(p*pi/2)*radialOffset, focal scale, zOrder = 1 - |p|.
        final SpatialMotionPolicy helix = CardTransformPresets.helixDepthWheel(30f, 0.75f, 60f, 8f);
        helix.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertTrue(out.getSpecularIntensity() > 0f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        final float expectedArc = (float) Math.sin(0.5 * Math.PI * 0.5) * 60f;
        assertEquals(expectedArc, out.getTranslationY(), 0.05f);
        assertTrue(out.getScaleX() < 1f && out.getScaleX() > 0.75f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertTrue(out.getRotationZ() > 0f);
        assertEquals(-15f, out.getRotationY(), 0.01f);
        assertEquals(7.5f, out.getRotationX(), 0.01f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(expectedArc, out.getTranslationX(), 0.05f);
        assertEquals(15f, out.getRotationX(), 0.01f);
        assertEquals(-7.5f, out.getRotationY(), 0.01f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 2. cardDeckStack: anchor collapse for signedDepth >= 0, leading peel for signedDepth < 0.
        final SpatialMotionPolicy deck = CardTransformPresets.cardDeckStack(4, 0.06f, 20f, 3f);

        // Front card (c = 0): scale = 1, translation = 0, zOrder = 4, rotZ = 0.
        deck.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(4f, out.getZOrder(), 0.001f);
        assertEquals(0f, out.getRotationZ(), 0.001f);
        assertTrue(out.isVisible());

        // Depth 1 (c = 200, itemExtent = 200 -> signedDepth = 1): scale = 0.94,
        // anchorShift = -200 + 20 + 0.5 * 200 * 0.06 = -174 (protrudes exact 20px past front card).
        deck.evaluate(new ItemMotionPose(1, 200f, 1f, 1f, 400f, 0f, true, false), out);
        assertEquals(-174f, out.getTranslationY(), 0.01f);
        assertEquals(0.94f, out.getScaleX(), 0.001f);
        assertEquals(3f, out.getZOrder(), 0.001f);
        assertEquals(3f, out.getRotationZ(), 0.01f);
        assertEquals(1f - (0.35f / 4f), out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Beyond visibleDepth (c = 800, signedDepth = 4): culled cleanly.
        deck.evaluate(new ItemMotionPose(4, 800f, 1f, 0f, 400f, 0f, true, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        // Peeling card (c = -100, signedDepth = -0.5): frontmost zOrder > 4, smooth alpha = 0.5.
        deck.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertTrue(out.getZOrder() > 4f);
        assertTrue(out.getRotationZ() < 0f);
        assertEquals(0.5f, out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Reduced motion: identity transforms, dim=0, specular=0, visible=true, keeps deck zOrder.
        deck.evaluate(new ItemMotionPose(1, 200f, 1f, 1f, 400f, 0f, true, true), out);
        assertIdentityTransform3D(out, true);
        assertEquals(3f, out.getZOrder(), 0.001f);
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
        final View fullScreenCard = new View(mContext);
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
        final View unmeasuredView = new View(mContext);
        edgePivot.applyToView(unmeasuredView, 2.625f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertFalse(unmeasuredView.isPivotSet());
        }

        // 4. ItemMotionPose.resetCameraDistanceAndPivot skips resetPivot() on API 28+ when
        // !isPivotSet(), and calls it once when pivot was explicitly set.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            final PivotResetCountingView pivotSpy = new PivotResetCountingView(mContext);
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

    @Test
    public void cylindricalWheelGeometryInvariantsAcrossPixel8WidgetAndTablet() {
        final MotionTransform3D.InternalSpatialEvaluator wheel =
                (MotionTransform3D.InternalSpatialEvaluator)
                        CardTransformPresets.cylindricalWheel();
        final MotionTransform3D out = new MotionTransform3D();

        // Check Pixel 8 shelf (W=1080, w=525, gap=32), Pixel 8 full-page (1080/1080), small widget
        // (400/200), and tablet shelf & full-page (1600/525 & 1600/1600).
        final float[][] configs = {
            {1080f, 525f, 32f, 2.625f},
            {1080f, 1080f, 0f, 2.625f},
            {400f, 200f, 16f, 1.0f},
            {1600f, 525f, 32f, 2.0f},
            {1600f, 1600f, 0f, 2.0f},
        };
        for (final float[] cfg : configs) {
            final float viewportW = cfg[0];
            final float itemW = cfg[1];
            final float density = cfg[3];
            final float radius = Math.max(viewportW * 0.65f, itemW * 1.15f);
            final float horizon = (float) (radius * Math.PI * 0.5);

            // Monotonic visualX across (-horizon, +horizon) and convex drum signs.
            float prevVisualX = Float.NEGATIVE_INFINITY;
            for (int step = -18; step <= 18; step++) {
                final float c = (step / 20f) * horizon;
                wheel.evaluateRawWithContext(
                        0,
                        c / (viewportW * 0.5f),
                        c,
                        viewportW,
                        itemW,
                        false,
                        false,
                        false,
                        density,
                        out);
                assertTrue("Expected visible inside horizon at c=" + c, out.isVisible());
                final float visualX = c + out.getTranslationX();
                assertTrue(
                        "Expected monotonic visualX: " + prevVisualX + " -> " + visualX,
                        visualX > prevVisualX);
                prevVisualX = visualX;
                if (c > 0f) {
                    assertTrue("Expected convex rotY > 0 for c > 0", out.getRotationY() > 0f);
                } else if (c < 0f) {
                    assertTrue("Expected convex rotY < 0 for c < 0", out.getRotationY() < 0f);
                }
            }

            // Derivative d(visualX)/dc == 1.0 at center.
            wheel.evaluateRawWithContext(
                    0, 0f, 1f, viewportW, itemW, false, false, false, density, out);
            final float visPlus = 1f + out.getTranslationX();
            wheel.evaluateRawWithContext(
                    0, 0f, -1f, viewportW, itemW, false, false, false, density, out);
            final float visMinus = -1f + out.getTranslationX();
            assertEquals(1.0f, (visPlus - visMinus) * 0.5f, 0.002f);

            // Vertical convex drum: rotationX < 0 for c > 0.
            wheel.evaluateRawWithContext(
                    0, 0.5f, radius * 0.5f, viewportW, itemW, true, false, false, density, out);
            assertTrue(out.isVisible());
            assertTrue(out.getRotationX() < 0f);

            // Near 90-degree horizon reaches full minScale (0.72f).
            final float nearHorizon = horizon * 0.99f;
            wheel.evaluateRawWithContext(
                    0, 1f, nearHorizon, viewportW, itemW, false, false, false, density, out);
            assertTrue(out.isVisible());
            assertEquals(0.72f, out.getScaleX(), 0.02f);

            // Past horizon culls cleanly.
            wheel.evaluateRawWithContext(
                    0, 1f, horizon + 5f, viewportW, itemW, false, false, false, density, out);
            assertFalse(out.isVisible());
            assertEquals(0f, out.getAlpha(), 0.001f);
            assertEquals(-1f, out.getZOrder(), 0.001f);
        }

        // Pixel 8 shelf specific: resting neighbor at c = 557 is visible, and midpoint swipe has
        // zero >100px void between adjacent cards!
        final float pixelW = 1080f;
        final float pixelItem = 525f;
        final float pitch = 525f + 32f;
        wheel.evaluateRawWithContext(
                1, 1f, pitch, pixelW, pixelItem, false, false, false, 2.625f, out);
        assertTrue("Pixel 8 resting neighbor must stay visible", out.isVisible());
        assertTrue(out.getAlpha() > 0.5f);

        wheel.evaluateRawWithContext(
                0, -0.5f, -pitch * 0.5f, pixelW, pixelItem, false, false, false, 2.625f, out);
        final float leftVisualCenter = (-pitch * 0.5f) + out.getTranslationX();
        final float leftHalfW =
                pixelItem
                        * 0.5f
                        * out.getScaleX()
                        * (float) Math.cos(Math.toRadians(out.getRotationY()));
        final float leftRightEdge = leftVisualCenter + leftHalfW;

        wheel.evaluateRawWithContext(
                1, 0.5f, pitch * 0.5f, pixelW, pixelItem, false, false, false, 2.625f, out);
        final float rightVisualCenter = (pitch * 0.5f) + out.getTranslationX();
        final float rightHalfW =
                pixelItem
                        * 0.5f
                        * out.getScaleX()
                        * (float) Math.cos(Math.toRadians(out.getRotationY()));
        final float rightLeftEdge = rightVisualCenter - rightHalfW;
        final float midpointGap = rightLeftEdge - leftRightEdge;
        assertTrue(
                "Expected midpoint gap in [0, 100]px on Pixel 8, got " + midpointGap,
                midpointGap >= 0f && midpointGap <= 100f);
    }

    @Test
    public void cardCubeGeometryInvariantsFullScreenPagerAndShelves() {
        final MotionTransform3D.InternalSpatialEvaluator cube =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.cardCube();
        final MotionTransform3D leftOut = new MotionTransform3D();
        final MotionTransform3D rightOut = new MotionTransform3D();

        // 1. Full-screen pagers (Pixel 8 1080px and Tablet 1600px): exact +-45 deg (90 deg corner)
        // and BOTH faces visible at 50% swipe -> ZERO blank screen!
        for (final float extent : new float[] {1080f, 1600f}) {
            cube.evaluateRawWithContext(
                    0, -1f, -extent * 0.5f, extent, extent, false, false, false, 2.625f, leftOut);
            cube.evaluateRawWithContext(
                    1, 1f, extent * 0.5f, extent, extent, false, false, false, 2.625f, rightOut);
            assertTrue(leftOut.isVisible());
            assertTrue(rightOut.isVisible());
            assertEquals(1f, leftOut.getPivotFractionX(), 0.001f);
            assertEquals(0f, rightOut.getPivotFractionX(), 0.001f);
            assertEquals(-45f, leftOut.getRotationY(), 0.01f);
            assertEquals(45f, rightOut.getRotationY(), 0.01f);
            assertEquals(90f, rightOut.getRotationY() - leftOut.getRotationY(), 0.01f);

            // Vertical full-screen 50% swipe: exact +-45 deg around X.
            cube.evaluateRawWithContext(
                    0, -1f, -extent * 0.5f, extent, extent, true, false, false, 2.625f, leftOut);
            cube.evaluateRawWithContext(
                    1, 1f, extent * 0.5f, extent, extent, true, false, false, 2.625f, rightOut);
            assertTrue(leftOut.isVisible());
            assertTrue(rightOut.isVisible());
            assertEquals(45f, leftOut.getRotationX(), 0.01f);
            assertEquals(-45f, rightOut.getRotationX(), 0.01f);
        }

        // 2. Shelves (Pixel 8 1080/525+32, Tablet 1600/525+32, Small widget 400/200+16):
        // flanking cards at rest remain clearly visible!
        final float[][] shelves = {
            {1080f, 525f, 32f},
            {1600f, 525f, 32f},
            {400f, 200f, 16f},
        };
        for (final float[] shelf : shelves) {
            final float viewportW = shelf[0];
            final float itemW = shelf[1];
            final float pitch = itemW + shelf[2];
            cube.evaluateRawWithContext(
                    0, -1f, -pitch, viewportW, itemW, false, false, false, 2.625f, leftOut);
            cube.evaluateRawWithContext(
                    2, 1f, pitch, viewportW, itemW, false, false, false, 2.625f, rightOut);
            assertTrue("Left flanking card must stay visible on shelf", leftOut.isVisible());
            assertTrue("Right flanking card must stay visible on shelf", rightOut.isVisible());
            assertTrue(leftOut.getRotationY() < 0f && leftOut.getRotationY() > -90f);
            assertTrue(rightOut.getRotationY() > 0f && rightOut.getRotationY() < 90f);
        }
    }

    @Test
    public void bookFlipGeometryInvariantsLtrRtlVerticalAndZeroBlankFrames() {
        final MotionTransform3D.InternalSpatialEvaluator book =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.bookFlip();
        final MotionTransform3D outgoing = new MotionTransform3D();
        final MotionTransform3D incoming = new MotionTransform3D();

        // Sweep 0%..100% swipe across Pixel 8 1080px pager in LTR, RTL, and Vertical -> ZERO blank
        // frames!
        final float page = 1080f;
        for (int pct = 0; pct <= 100; pct++) {
            final float s = pct / 100f;

            // Horizontal LTR: outgoing moves 0 -> -1080, incoming moves +1080 -> 0.
            book.evaluateRawWithContext(
                    0, -s * 2f, -s * page, page, page, false, false, false, 2.625f, outgoing);
            book.evaluateRawWithContext(
                    1,
                    (1f - s) * 2f,
                    (1f - s) * page,
                    page,
                    page,
                    false,
                    false,
                    false,
                    2.625f,
                    incoming);
            assertTrue(
                    "LTR blank frame at pct=" + pct, outgoing.isVisible() || incoming.isVisible());
            if (pct > 0 && pct < 50) {
                assertTrue(outgoing.isVisible());
                assertTrue(incoming.isVisible());
                assertEquals(0f, outgoing.getPivotFractionX(), 0.001f);
                assertTrue(outgoing.getRotationY() < 0f);
                assertEquals(0f, incoming.getRotationY(), 0.001f);
                assertTrue(outgoing.getZOrder() > incoming.getZOrder());
            } else if (pct >= 50) {
                assertFalse(outgoing.isVisible());
                assertTrue(incoming.isVisible());
            }

            // Horizontal RTL: outgoing moves 0 -> +1080, incoming moves -1080 -> 0.
            book.evaluateRawWithContext(
                    0, s * 2f, s * page, page, page, false, false, true, 2.625f, outgoing);
            book.evaluateRawWithContext(
                    1,
                    -(1f - s) * 2f,
                    -(1f - s) * page,
                    page,
                    page,
                    false,
                    false,
                    true,
                    2.625f,
                    incoming);
            assertTrue(
                    "RTL blank frame at pct=" + pct, outgoing.isVisible() || incoming.isVisible());
            if (pct > 0 && pct < 50) {
                assertTrue(outgoing.isVisible());
                assertTrue(incoming.isVisible());
                assertEquals(1f, outgoing.getPivotFractionX(), 0.001f);
                assertTrue(outgoing.getRotationY() > 0f);
                assertEquals(0f, incoming.getRotationY(), 0.001f);
                assertTrue(outgoing.getZOrder() > incoming.getZOrder());
            }

            // Vertical: outgoing moves 0 -> -1080, bottom edge lifts toward +Z (+rotationX).
            book.evaluateRawWithContext(
                    0, -s * 2f, -s * page, page, page, true, false, false, 2.625f, outgoing);
            book.evaluateRawWithContext(
                    1,
                    (1f - s) * 2f,
                    (1f - s) * page,
                    page,
                    page,
                    true,
                    false,
                    false,
                    2.625f,
                    incoming);
            assertTrue(
                    "Vertical blank frame at pct=" + pct,
                    outgoing.isVisible() || incoming.isVisible());
            if (pct > 0 && pct < 50) {
                assertEquals(0f, outgoing.getPivotFractionY(), 0.001f);
                assertTrue(outgoing.getRotationX() > 0f);
                assertTrue(outgoing.getZOrder() > incoming.getZOrder());
            }
        }
    }

    @Test
    public void accordionFoldGeometryInvariantsZeroOverlapAndZeroSeamGap() {
        final MotionTransform3D.InternalSpatialEvaluator accordion =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.accordionFold();
        final MotionTransform3D leftOut = new MotionTransform3D();
        final MotionTransform3D centerOut = new MotionTransform3D();
        final MotionTransform3D rightOut = new MotionTransform3D();

        final float[][] layouts = {
            {1080f, 525f},
            {400f, 200f},
            {1600f, 525f},
        };
        for (final float[] layout : layouts) {
            final float viewport = layout[0];
            final float extent = layout[1];

            // Test BOTH even-centered (pos 2 at center) AND odd-centered (pos 1 at center) in both
            // horizontal and vertical orientations.
            for (final int centerPos : new int[] {2, 1}) {
                for (final boolean vertical : new boolean[] {false, true}) {
                    accordion.evaluateRawWithContext(
                            centerPos - 1,
                            -extent / (viewport * 0.5f),
                            -extent,
                            viewport,
                            extent,
                            vertical,
                            false,
                            false,
                            2.625f,
                            leftOut);
                    accordion.evaluateRawWithContext(
                            centerPos, 0f, 0f, viewport, extent, vertical, false, false, 2.625f,
                            centerOut);
                    accordion.evaluateRawWithContext(
                            centerPos + 1,
                            extent / (viewport * 0.5f),
                            extent,
                            viewport,
                            extent,
                            vertical,
                            false,
                            false,
                            2.625f,
                            rightOut);

                    final float centerLeading = -extent * 0.5f;
                    final float centerTrailing = extent * 0.5f;

                    final float leftPivot =
                            vertical ? leftOut.getPivotFractionY() : leftOut.getPivotFractionX();
                    final float leftRot =
                            vertical ? leftOut.getRotationX() : leftOut.getRotationY();
                    final float leftTx =
                            vertical ? leftOut.getTranslationY() : leftOut.getTranslationX();
                    final float leftProjWidth =
                            extent * (float) Math.cos(Math.toRadians(Math.abs(leftRot)));
                    final float leftProjectedTrailing =
                            leftPivot == 0f
                                    ? ((-extent - (extent * 0.5f)) + leftTx) + leftProjWidth
                                    : (-extent + (extent * 0.5f)) + leftTx;
                    assertEquals(
                            "Left seam must have zero overlap and zero gap",
                            centerLeading,
                            leftProjectedTrailing,
                            0.1f);

                    final float rightPivot =
                            vertical ? rightOut.getPivotFractionY() : rightOut.getPivotFractionX();
                    final float rightRot =
                            vertical ? rightOut.getRotationX() : rightOut.getRotationY();
                    final float rightTx =
                            vertical ? rightOut.getTranslationY() : rightOut.getTranslationX();
                    final float rightProjWidth =
                            extent * (float) Math.cos(Math.toRadians(Math.abs(rightRot)));
                    final float rightProjectedLeading =
                            rightPivot == 0f
                                    ? (extent - (extent * 0.5f)) + rightTx
                                    : ((extent + (extent * 0.5f)) + rightTx) - rightProjWidth;
                    assertEquals(
                            "Right seam must have zero overlap and zero gap",
                            centerTrailing,
                            rightProjectedLeading,
                            0.1f);

                    // Verify vertical folds consistently into -Z: even (pivot=0) uses rotX < 0,
                    // odd (pivot=1) uses rotX > 0.
                    if (vertical) {
                        if (((centerPos - 1) & 1) == 0) {
                            assertTrue(leftOut.getRotationX() < 0f);
                        } else {
                            assertTrue(leftOut.getRotationX() > 0f);
                        }
                        if (((centerPos + 1) & 1) == 0) {
                            assertTrue(rightOut.getRotationX() < 0f);
                        } else {
                            assertTrue(rightOut.getRotationX() > 0f);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void cardDeckStackGeometryInvariantsPixel8ShelfFullPageRtlAndPeel() {
        final MotionTransform3D.InternalSpatialEvaluator deck =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.cardDeckStack();
        final MotionTransform3D out = new MotionTransform3D();

        // Pixel 8 shelf (w=525), Pixel 8 full-page (w=1080), small widget (w=200), tablet (w=525).
        final float[][] configs = {
            {1080f, 525f, 32f, 2.625f},
            {1080f, 1080f, 0f, 2.625f},
            {400f, 200f, 16f, 1.0f},
            {1600f, 525f, 32f, 2.0f},
        };
        for (final float[] cfg : configs) {
            final float viewportW = cfg[0];
            final float itemW = cfg[1];
            final float pitch = itemW + cfg[2];
            final float density = cfg[3];

            // LTR horizontal: cards 0, 1, 2, 3 must all be visible with strictly increasing
            // trailing edge (never hidden behind Card 0 even on 1080px cards!).
            float prevTrailingEdge = Float.NEGATIVE_INFINITY;
            float prevZ = Float.POSITIVE_INFINITY;
            for (int depth = 0; depth < 4; depth++) {
                final float c = depth * pitch;
                deck.evaluateRawWithContext(
                        depth,
                        c / (viewportW * 0.5f),
                        c,
                        viewportW,
                        itemW,
                        false,
                        false,
                        false,
                        density,
                        out);
                assertTrue("Deck card " + depth + " must be visible", out.isVisible());
                assertTrue("Deck card " + depth + " must stay crisp", out.getAlpha() >= 0.65f);
                final float visualCenter = c + out.getTranslationX();
                final float trailingEdge = visualCenter + (0.5f * itemW * out.getScaleX());
                assertTrue(
                        "Deck card " + depth + " must peek past previous card",
                        trailingEdge > prevTrailingEdge + 1f);
                assertTrue("Deck zOrder must decrease with depth", out.getZOrder() < prevZ);
                prevTrailingEdge = trailingEdge;
                prevZ = out.getZOrder();
            }

            // RTL horizontal mirrors cleanly: cards 1, 2, 3 sit at c < 0 and peek strictly leftward
            // past Card 0's left edge with negated fan rotation.
            float prevLeftEdge = Float.POSITIVE_INFINITY;
            for (int depth = 0; depth < 4; depth++) {
                final float c = -depth * pitch;
                deck.evaluateRawWithContext(
                        depth,
                        c / (viewportW * 0.5f),
                        c,
                        viewportW,
                        itemW,
                        false,
                        false,
                        true,
                        density,
                        out);
                assertTrue(out.isVisible());
                final float visualCenter = c + out.getTranslationX();
                final float leftEdge = visualCenter - (0.5f * itemW * out.getScaleX());
                assertTrue(leftEdge < prevLeftEdge - 1f);
                if (depth > 0) {
                    assertTrue(out.getRotationZ() < 0f);
                }
                prevLeftEdge = leftEdge;
            }
        }

        // Smooth peel alpha down to 0 and RTL peel rotation mirroring.
        deck.evaluateRawWithContext(
                0, -0.5f, -262.5f, 1080f, 525f, false, false, false, 2.625f, out);
        assertTrue(out.isVisible());
        assertEquals(0.5f, out.getAlpha(), 0.01f);
        assertTrue(out.getRotationZ() < 0f);

        deck.evaluateRawWithContext(
                0, -0.95f, -498.75f, 1080f, 525f, false, false, false, 2.625f, out);
        assertTrue(out.isVisible());
        assertEquals(0.05f, out.getAlpha(), 0.01f);

        deck.evaluateRawWithContext(0, -1f, -525f, 1080f, 525f, false, false, false, 2.625f, out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        // RTL peel moves rightward (c > 0) and rotates positive Z.
        deck.evaluateRawWithContext(0, 0.5f, 262.5f, 1080f, 525f, false, false, true, 2.625f, out);
        assertTrue(out.isVisible());
        assertEquals(0.5f, out.getAlpha(), 0.01f);
        assertTrue(out.getRotationZ() > 0f);
    }

    @Test
    public void coverFlow3DGeometryInvariantsMonotonicOrderAndPixel8Overlap() {
        final MotionTransform3D.InternalSpatialEvaluator defaultFlow =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.coverFlow3D();
        final MotionTransform3D.InternalSpatialEvaluator extremeFlow =
                (MotionTransform3D.InternalSpatialEvaluator)
                        CardTransformPresets.coverFlow3D(75f, 0.6f, 0.5f, 1.5f, 0.4f, 8f);
        final MotionTransform3D out = new MotionTransform3D();

        final float[][] configs = {
            {1080f, 525f},
            {1080f, 1080f},
            {400f, 200f},
            {1600f, 525f},
        };
        for (final MotionTransform3D.InternalSpatialEvaluator policy :
                new MotionTransform3D.InternalSpatialEvaluator[] {defaultFlow, extremeFlow}) {
            for (final float[] cfg : configs) {
                final float viewportW = cfg[0];
                final float itemW = cfg[1];
                final float halfW = viewportW * 0.5f;
                float prevVisualX = Float.NEGATIVE_INFINITY;
                for (int step = -24; step <= 24; step++) {
                    final float c = (step / 20f) * halfW;
                    policy.evaluateRawWithContext(
                            0, c / halfW, c, viewportW, itemW, false, false, false, 2.625f, out);
                    assertTrue(out.isVisible());
                    final float visualX = c + out.getTranslationX();
                    assertTrue(
                            "CoverFlow3D fold-back detected at c="
                                    + c
                                    + ": "
                                    + prevVisualX
                                    + " -> "
                                    + visualX,
                            visualX > prevVisualX);
                    prevVisualX = visualX;
                }
            }
        }

        // Pixel 8 shelf (W=1080, w=525, gap=32): Card 1 at rest (c=557) tucks cleanly behind
        // Card 0 (right edge +262.5) with tight overlap and stays strictly right of center.
        defaultFlow.evaluateRawWithContext(
                1, 1f, 557f, 1080f, 525f, false, false, false, 2.625f, out);
        final float card1VisualCenter = 557f + out.getTranslationX();
        final float card1ProjHalfW =
                525f
                        * 0.5f
                        * out.getScaleX()
                        * (float) Math.cos(Math.toRadians(Math.abs(out.getRotationY())));
        final float card1LeftEdge = card1VisualCenter - card1ProjHalfW;
        assertTrue(card1VisualCenter > 262.5f);
        assertTrue("Expected tight overlap behind Card 0", card1LeftEdge < 262.5f);
        assertTrue("Card 1 must not cross behind Card 0 center", card1LeftEdge > 0f);
    }

    @Test
    public void helixDepthWheelSymmetrizesAxesAndScalesDefaultOffsetWithDensity() {
        final MotionTransform3D.InternalSpatialEvaluator defaultHelix =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.helixDepthWheel();
        final MotionTransform3D.InternalSpatialEvaluator explicitHelix =
                (MotionTransform3D.InternalSpatialEvaluator)
                        CardTransformPresets.helixDepthWheel(28f, 0.78f, 48f, 8f);
        final MotionTransform3D hOut = new MotionTransform3D();
        final MotionTransform3D vOut = new MotionTransform3D();

        // Symmetrized axes: horizontal rotationX magnitude matches vertical rotationY magnitude.
        defaultHelix.evaluateRawWithContext(
                1, 0.5f, 200f, 1080f, 525f, false, false, false, 2.625f, hOut);
        defaultHelix.evaluateRawWithContext(
                1, 0.5f, 200f, 1080f, 525f, true, false, false, 2.625f, vOut);
        assertEquals(Math.abs(vOut.getRotationX()), Math.abs(hOut.getRotationY()), 0.01f);
        assertEquals(Math.abs(vOut.getRotationY()), Math.abs(hOut.getRotationX()), 0.01f);
        assertTrue(hOut.getRotationX() > 0f);
        assertTrue(vOut.getRotationY() < 0f);

        // Default overload scales radialOffsetPx with display density; explicit overload stays
        // fixed in pixels.
        defaultHelix.evaluateRawWithContext(
                1, 1f, 540f, 1080f, 525f, false, false, false, 1.0f, hOut);
        final float arcAt1x = hOut.getTranslationY();
        defaultHelix.evaluateRawWithContext(
                1, 1f, 540f, 1080f, 525f, false, false, false, 2.625f, hOut);
        assertEquals(arcAt1x * 2.625f, hOut.getTranslationY(), 0.05f);

        explicitHelix.evaluateRawWithContext(
                1, 1f, 540f, 1080f, 525f, false, false, false, 2.625f, hOut);
        assertEquals(48f, hOut.getTranslationY(), 0.01f);
    }

    @Test
    public void presetFactoriesValidateInvalidParameters() {
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.coverFlow3D(-1f, 0.8f, 0.5f, 0.4f, 0.3f, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.coverFlow3D(30f, 0f, 0.5f, 0.4f, 0.3f, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.coverFlow3D(30f, 0.8f, 1.2f, 0.4f, 0.3f, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.cylindricalWheel(0f, 90f, 0.7f, true, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.cylindricalWheel(200f, 0f, 0.7f, true, 8f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.cardCube(0f, 0.3f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.bookFlip(8f, 1.5f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.accordionFold(Float.NaN, 0.3f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.helixDepthWheel(-5f, 0.8f, 40f, 8f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.cardDeckStack(0, 0.06f, 20f, 2f));
    }

    @Test
    public void cardDeckTouchControllerDragTiltProgressUnderlyingScaleAndZeroOvershootSnapBack() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(5);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setMaxTiltDegrees(20f);
        controller.setDismissThresholdFraction(0.4f);
        controller.setUnderlyingScaleStep(0.08f);
        controller.attach(listView);
        assertTrue(controller.isAttached());

        final List<Float> reportedSx = new ArrayList<>();
        final List<Float> reportedSy = new ArrayList<>();
        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        controller.setOnSwipeProgressListener((position, sx, sy, direction) -> {
            reportedSx.add(sx);
            reportedSy.add(sy);
        });
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));

        final View frontCard = listView.getChildAt(0);
        final View underlyingCard = listView.getChildAt(1);
        assertNotNull(frontCard);
        assertNotNull(underlyingCard);

        // Card width is 200px, threshold = 80px. Drag right by 48px and up by 16px (below 80px).
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 100L, 148f, 104f);

        assertTrue(controller.isDragging());
        assertEquals(48f, frontCard.getTranslationX(), 0.01f);
        assertEquals(-16f, frontCard.getTranslationY(), 0.01f);
        // Torque: clamp(48 / 200, -1, 1) * 20 = 4.8 deg.
        assertEquals(4.8f, frontCard.getRotation(), 0.05f);
        // Normalized progress: sx = 48 / 80 = 0.6, sy = -16 / 80 = -0.2.
        assertEquals(0.6f, controller.getSwipeProgressX(), 0.01f);
        assertEquals(-0.2f, controller.getSwipeProgressY(), 0.01f);
        assertFalse(reportedSx.isEmpty());
        assertEquals(0.6f, reportedSx.get(reportedSx.size() - 1), 0.01f);
        assertEquals(-0.2f, reportedSy.get(reportedSy.size() - 1), 0.01f);
        // Underlying card scales by 1 - 0.08 + 0.08 * max(0.6, 0.2) = 0.968.
        assertEquals(0.968f, underlyingCard.getScaleX(), 0.005f);
        assertEquals(0.968f, underlyingCard.getScaleY(), 0.005f);

        // Hold stationary then release -> critically damped zero-overshoot snap-back!
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 300L, 148f, 104f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 350L, 148f, 104f);
        assertFalse(controller.isDragging());
        assertTrue(controller.isAnimating());

        // Step frame-by-frame verifying zero overshoot past 0!
        for (int frame = 0; frame < 50 && controller.isAnimating(); frame++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            assertTrue(
                    "Snap-back must not overshoot negative X: " + frontCard.getTranslationX(),
                    frontCard.getTranslationX() >= -0.01f);
            assertTrue(
                    "Snap-back must not overshoot positive Y: " + frontCard.getTranslationY(),
                    frontCard.getTranslationY() <= 0.01f);
        }
        assertFalse(controller.isAnimating());
        assertEquals(0f, frontCard.getTranslationX(), 0.01f);
        assertEquals(0f, frontCard.getTranslationY(), 0.01f);
        assertEquals(0f, frontCard.getRotation(), 0.01f);
        assertTrue(dismissed.isEmpty());
        assertFalse(controller.canUndo());

        controller.detach();
        assertFalse(controller.isAttached());
    }

    @Test
    @Config(sdk = {24, 35, 36})
    public void deckReleasesReadCurrentMotionPreferenceWithoutCreatingAnEnvironmentHub() {
        try (final ActivityController<Activity> activity =
                        Robolectric.buildActivity(Activity.class).setup();
                final CardDeckTouchController deck = new CardDeckTouchController()) {
            final AbstractAdapterView<?, ?> host = mountStackedDeck(activity.get());
            deck.attach(host);
            deck.setDismissVelocityThresholdPxPerSecond(Float.MAX_VALUE);

            final long start = SystemClock.uptimeMillis();
            dispatchTouch(host, MotionEvent.ACTION_DOWN, start, start, 100f, 120f);
            dispatchTouch(host, MotionEvent.ACTION_MOVE, start, start + 100L, 148f, 120f);
            dispatchTouch(host, MotionEvent.ACTION_UP, start, start + 200L, 148f, 120f);
            assertTrue(deck.isAnimating());
            advanceControllerAnimations(deck);
            assertFalse(deck.canUndo());
            assertNull(ReflectionHelpers.getField(host, "mSystemEnvironmentHub"));

            final long next = SystemClock.uptimeMillis();
            dispatchTouch(host, MotionEvent.ACTION_DOWN, next, next, 100f, 120f);
            dispatchTouch(host, MotionEvent.ACTION_MOVE, next, next + 100L, 200f, 120f);
            assertTrue(deck.isDragging());
            Settings.Global.putFloat(
                    mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
            dispatchTouch(host, MotionEvent.ACTION_UP, next, next + 200L, 200f, 120f);
            assertFalse(deck.isAnimating());
            assertEquals(1, deck.getDismissedCount());
            assertNull(ReflectionHelpers.getField(host, "mSystemEnvironmentHub"));
        }
    }

    @Test
    public void deckDismissRefreshesExistingHubBeforeTheSettingsObserverRuns() {
        try (final ActivityController<Activity> activity =
                        Robolectric.buildActivity(Activity.class).setup();
                final CardDeckTouchController deck = new CardDeckTouchController()) {
            final AbstractAdapterView<?, ?> host = mountStackedDeck(activity.get());
            final SystemEnvironmentHub hub = host.systemEnvironmentHub();
            assertTrue(hub.isAttached());
            assertFalse(hub.isReducedMotion());
            deck.attach(host);
            final List<Integer> changes = new ArrayList<>();
            try (final SystemEnvironmentHub.Subscription subscription =
                    hub.subscribe(changes::add)) {
                Settings.Global.putFloat(
                        mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
                assertTrue(changes.isEmpty());
                assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
                assertFalse(deck.isAnimating());
                assertTrue(subscription.isActive());
                assertTrue(hub.isReducedMotion());
                assertEquals(
                        Collections.singletonList(SystemEnvironmentHub.CHANGE_REDUCED_MOTION),
                        changes);
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, changes.size());
            }
        }
    }

    @Test
    public void cardDeckTouchControllerCommitsThresholdVelocityUndoRingAndProgrammaticDismiss() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(6);
        final CardDeckTouchController controller = new CardDeckTouchController(2);
        assertEquals(2, controller.getUndoCapacity());
        controller.attach(listView);

        final List<CardDeckTouchController.DismissedCard> dismissed = new ArrayList<>();
        final List<CardDeckTouchController.DismissedCard> undone = new ArrayList<>();
        controller.setOnCardDismissedListener((pos, id, dir) ->
                dismissed.add(new CardDeckTouchController.DismissedCard(pos, id, dir)));
        controller.setOnCardUndoListener((pos, id, prevDir) ->
                undone.add(new CardDeckTouchController.DismissedCard(pos, id, prevDir)));

        // 1. Distance threshold commit (> 38% of 200px = 76px) to RIGHT.
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 100L, 200f, 125f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 200L, 200f, 125f);
        advanceControllerAnimations(controller);

        assertEquals(1, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.RIGHT, dismissed.get(0).getDirection());
        assertEquals(0, dismissed.get(0).getPosition());
        assertTrue(controller.canUndo());
        assertEquals(1, controller.getDismissedCount());

        // 2. Fast velocity throw (< 76px distance, high velocity) to LEFT.
        final long t1 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t1, t1, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 10L, 80f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 20L, 60f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t1, t1 + 20L, 60f, 120f);
        advanceControllerAnimations(controller);

        assertEquals(2, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, dismissed.get(1).getDirection());
        assertEquals(2, controller.getDismissedCount());

        // 3. Programmatic dismiss UP overflows ring buffer capacity=2 (oldest RIGHT evicted!).
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.UP));
        advanceControllerAnimations(controller);
        assertEquals(3, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.UP, dismissed.get(2).getDirection());
        assertEquals(2, controller.getDismissedCount());

        // Disallowed direction is rejected cleanly.
        controller.setAllowedDirections(true, true, true, false);
        assertFalse(controller.dismiss(CardDeckTouchController.SwipeDirection.DOWN));

        // Multi-step LIFO undo restores UP then LEFT, then exhausts cleanly.
        final CardDeckTouchController.DismissedCard firstUndo = controller.undoLastDismiss();
        assertNotNull(firstUndo);
        assertEquals(CardDeckTouchController.SwipeDirection.UP, firstUndo.getDirection());
        assertEquals(1, controller.getDismissedCount());

        final CardDeckTouchController.DismissedCard secondUndo = controller.undoLastDismiss();
        assertNotNull(secondUndo);
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, secondUndo.getDirection());
        assertEquals(0, controller.getDismissedCount());
        assertFalse(controller.canUndo());
        assertNull(controller.undoLastDismiss());
        assertEquals(2, undone.size());
        assertEquals(dismissed.get(2), undone.get(0));
        assertEquals(dismissed.get(1), undone.get(1));

        controller.detach();
    }

    @Test
    public void cardDeckTouchControllerBringToFrontBackgroundTapReducedMotionAndAccessibility() {
        final ListView<BaseAdapter> listView = createStackedDeckHost(5);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final List<Integer> focusedPositions = new ArrayList<>();
        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        controller.setOnCardFocusListener((position, itemId) -> focusedPositions.add(position));
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));

        // 1. Programmatic Apple Wallet bringToFront(3).
        assertTrue(controller.bringToFront(3));
        assertEquals(3, controller.getFocusedPosition());
        assertEquals(Collections.singletonList(3), focusedPositions);
        assertFalse(controller.bringToFront(99));

        // 2. Tap exposed background card (card 2 sits at [234, 406] x [34, 206]) -> focuses card 2!
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 320f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 30L, 320f, 120f);
        assertEquals(2, controller.getFocusedPosition());
        assertEquals(2, focusedPositions.size());
        assertEquals(Integer.valueOf(2), focusedPositions.get(1));
        layoutView(listView, 480, 240);
        assertEquals(2, listView.getFirstVisiblePosition());

        // 3. Reduced motion: dismiss commits INSTANTLY without running animation frames!
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertFalse(controller.isAnimating());
        assertEquals(1, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.RIGHT, dismissed.get(0));
        assertTrue(controller.canUndo());

        // 4. Accessibility info advertises swipe, dismiss, and undo actions and executes them.
        final AccessibilityNodeInfo nodeInfo = listView.createAccessibilityNodeInfo();
        final List<Integer> actionIds = new ArrayList<>();
        for (final AccessibilityNodeInfo.AccessibilityAction action : nodeInfo.getActionList()) {
            actionIds.add(action.getId());
        }
        assertTrue(
                actionIds.contains(
                        controller.getDismissActionId(
                                CardDeckTouchController.SwipeDirection.LEFT)));
        assertTrue(actionIds.contains(AccessibilityNodeInfo.ACTION_DISMISS));
        assertTrue(actionIds.contains(controller.getUndoActionId()));

        assertTrue(
                listView.performAccessibilityAction(
                        controller.getDismissActionId(CardDeckTouchController.SwipeDirection.LEFT),
                        null));
        assertEquals(2, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, dismissed.get(1));

        assertTrue(listView.performAccessibilityAction(controller.getUndoActionId(), null));
        assertEquals(1, controller.getDismissedCount());

        controller.detach();
    }

    private AbstractAdapterView<?, ?> mountStackedDeck(final Activity activity) {
        final ListView<BaseAdapter> host = createStackedDeckHost(5);
        activity.setContentView(host, new FrameLayout.LayoutParams(480, 240));
        layoutView(host, 480, 240);
        assertTrue(host.isAttachedToWindow());
        return host;
    }

    private ListView<BaseAdapter> createStackedDeckHost(final int count) {
        final ListView<BaseAdapter> listView = createListView(false, count, 200, 480, 240);
        // Position 0 frontmost at [0, 200] (z=10), position 1 directly underneath at [0, 200]
        // (z=9, translated -200 to align under card 0), position 2 exposed at [220, 420] (z=8)
        // for background-tap focus verification.
        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        final int pos = pose.getPosition();
                        out.setZOrder(10f - pos);
                        if (pos == 1) {
                            out.setTranslationX(-200f);
                            out.setScaleX(0.92f);
                            out.setScaleY(0.92f);
                        } else if (pos == 2) {
                            out.setTranslationX(-180f);
                            out.setScaleX(0.86f);
                            out.setScaleY(0.86f);
                        }
                    }
                });
        return listView;
    }

    private static boolean isDrawingOrderEnabled(final AbstractAdapterView<?, ?> host) {
        return Boolean.TRUE.equals(
                ReflectionHelpers.callInstanceMethod(host, "isChildrenDrawingOrderEnabled"));
    }

    private ListView<BaseAdapter> createListView(
            final boolean vertical,
            final int count,
            final int itemExtentPx,
            final int widthPx,
            final int heightPx) {
        final ListView<BaseAdapter> listView =
                vertical ? new VerticalListView(mContext) : new HorizontalListView(mContext);
        listView.setAdapter(new FixedBoxAdapter(mContext, count, itemExtentPx, vertical));
        layoutView(listView, widthPx, heightPx);
        return listView;
    }

    private static void layoutView(final View view, final int widthPx, final int heightPx) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, widthPx, heightPx);
    }

    private static void advanceControllerAnimations(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        assertFalse(controller.isAnimating());
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(target, MotionEvent.ACTION_DOWN, downTime, downTime, x, y);
        dispatchTouch(target, MotionEvent.ACTION_UP, downTime, downTime + 40L, x, y);
    }

    private static void dispatchTouch(
            final View target,
            final int action,
            final long downTime,
            final long eventTime,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static List<View> snapshotChildren(final ViewGroup parent) {
        final List<View> views = new ArrayList<>(parent.getChildCount());
        for (int index = 0; index < parent.getChildCount(); index++) {
            views.add(parent.getChildAt(index));
        }
        return views;
    }

    private static void assertIdentityTransform3D(
            final MotionTransform3D out, final boolean allowNonZeroZOrder) {
        assertEquals(0f, out.getTranslationX(), 0.001f);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getScaleY(), 0.001f);
        assertEquals(0f, out.getRotationX(), 0.001f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(0f, out.getRotationZ(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionX(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionY(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(0f, out.getDimAlpha(), 0.001f);
        assertEquals(0f, out.getSpecularIntensity(), 0.001f);
        assertTrue(out.isVisible());
        if (!allowNonZeroZOrder) {
            assertEquals(0f, out.getZOrder(), 0.001f);
        }
    }

    private static void assertNeutralTransform(final View view) {
        assertEquals(0f, view.getTranslationX(), 0.001f);
        assertEquals(0f, view.getTranslationY(), 0.001f);
        assertEquals(0f, view.getTranslationZ(), 0.001f);
        assertEquals(1f, view.getScaleX(), 0.001f);
        assertEquals(1f, view.getScaleY(), 0.001f);
        assertEquals(0f, view.getRotation(), 0.001f);
        assertEquals(0f, view.getRotationX(), 0.001f);
        assertEquals(0f, view.getRotationY(), 0.001f);
        assertEquals(1f, view.getAlpha(), 0.001f);
    }

    private static void assertThrowsIllegalArgument(final Runnable action) {
        try {
            action.run();
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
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

    private static final class HorizontalListView extends ListView<BaseAdapter> {
        HorizontalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0);
        }
    }

    private static final class VerticalListView extends ListView<BaseAdapter> {
        VerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private static final class FixedBoxAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mItemExtentPx;
        private final boolean mVertical;
        int mRecycledCount;
        boolean mAllRecycledViewsWereNeutral = true;

        FixedBoxAdapter(
                final Context context,
                final int count,
                final int itemExtentPx,
                final boolean vertical) {
            mContext = context;
            mCount = count;
            mItemExtentPx = itemExtentPx;
            mVertical = vertical;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                mRecycledCount++;
                if (convertView.getTranslationX() != 0f
                        || convertView.getTranslationY() != 0f
                        || convertView.getTranslationZ() != 0f
                        || convertView.getAlpha() != 1f
                        || convertView.getScaleX() != 1f
                        || convertView.getScaleY() != 1f
                        || convertView.getRotation() != 0f
                        || convertView.getRotationX() != 0f
                        || convertView.getRotationY() != 0f) {
                    mAllRecycledViewsWereNeutral = false;
                }
            }
            final FrameLayout container =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : new FrameLayout(mContext);
            if (container.getChildCount() == 0) {
                container.addView(new TextView(mContext));
            }
            ((TextView) container.getChildAt(0)).setText("Card " + position);
            final int width = mVertical ? ViewGroup.LayoutParams.MATCH_PARENT : mItemExtentPx;
            final int height = mVertical ? mItemExtentPx : 200;
            container.setLayoutParams(new ViewGroup.LayoutParams(width, height));
            return container;
        }
    }

    private static final class RecordingItemClickListener
            implements AdapterView.OnItemClickListener {
        int mLastPosition = -1;

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mLastPosition = position;
        }
    }
}
