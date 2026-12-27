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
        assertSame(listView.getChildAt(2), host.childInDrawingOrder(5, 4));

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
        assertSame(pinnedHeading, gridHost.childInDrawingOrder(childCount, childCount - 1));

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
        assertSame(closestToCenter, gridHost.childInDrawingOrder(childCount, childCount - 2));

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
                        .childInDrawingOrder(childCount, childCount - 1));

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
        assertEquals(1280f * 1f * 8f, transform.computeCameraDistancePx(0.75f), 0.01f);
        assertEquals(1280f * 1f * 8f, transform.computeCameraDistancePx(1f), 0.01f);
        assertEquals(1280f * 2.5f * 8f, transform.computeCameraDistancePx(2.5f), 0.01f);

        transform.setCameraDistanceMultiplier(10f);
        assertEquals(1280f * 3f * 10f, transform.computeCameraDistancePx(3f), 0.01f);

        // Guard redundant cameraDistance writes and pivot reset.
        final CameraCountingView spy = new CameraCountingView(mContext);
        spy.layout(0, 0, 120, 80);
        spy.setElevation(6f);
        transform.setPivotFractionX(0f);
        transform.setPivotFractionY(1f);
        transform.setRotationY(30f);
        transform.applyToView(spy, 2f);
        assertEquals(1, spy.mCameraDistanceWrites);
        assertEquals(1280f * 2f * 10f, spy.getCameraDistance(), 0.01f);
        assertEquals(0f, spy.getPivotX(), 0.01f);
        assertEquals(80f, spy.getPivotY(), 0.01f);
        assertEquals(6f, spy.getElevation(), 0.001f);

        // Repeating the identical camera distance writes 0 additional times.
        transform.applyToView(spy, 2f);
        assertEquals(1, spy.mCameraDistanceWrites);

        // Standalone apply + back-face culling hides with INVISIBLE, and reset restores VISIBLE,
        // while app-set GONE / INVISIBLE stays untouched!
        final SpatialMotionPolicy cylinder =
                CardTransformPresets.cylindricalWheel(300f, 120f, 0.7f, true, 8f);
        cylinder.apply(spy, new ItemMotionPose(0, 200f, 0.9f, 1f, 400f, 0f, false, false));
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
        assertEquals(
                1280f * Math.max(1f, ItemMotionPose.displayDensity(firstChild)) * 8f,
                firstChild.getCameraDistance(),
                0.01f);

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
        final float expectedPull = -(float) (1.0 - Math.cos(Math.toRadians(22.5))) * 200f * 0.5f;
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

        // Center (p = 0): theta = 0, scale = 1, alpha = 1, zOrder = 1, visible = true.
        wheel.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getTranslationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.01f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        // Mid-arc (p = 0.5 -> theta = 60 deg): R*sin(60) - centerDist, rot = -60, z = cos(60).
        wheel.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        final double rad60 = Math.toRadians(60.0);
        final float expectedTx = (float) (300.0 * Math.sin(rad60)) - 100f;
        final float expectedDepth = (float) ((1.0 + Math.cos(rad60)) * 0.5);
        final float expectedScale = 0.7f + (0.3f * expectedDepth);
        assertEquals(expectedTx, out.getTranslationX(), 0.05f);
        assertEquals(-60f, out.getRotationY(), 0.01f);
        assertEquals(expectedScale, out.getScaleX(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertEquals(0.5f, out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Vertical orientation uses rotationX and translationY.
        wheel.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(expectedTx, out.getTranslationY(), 0.05f);
        assertEquals(-60f, out.getRotationX(), 0.01f);

        // Past 90 deg (p = 0.85 -> theta = 102 deg > 90 deg): back-face culled!
        wheel.evaluate(new ItemMotionPose(2, 170f, 0.85f, 1f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);
        assertTrue(out.getZOrder() < 0f);

        // Default overload auto-scales radius cleanly and reduced motion returns identity.
        final SpatialMotionPolicy defaultWheel = CardTransformPresets.cylindricalWheel();
        defaultWheel.evaluate(new ItemMotionPose(1, 100f, 0.4f, 1f, 400f, 0f, false, false), out);
        assertTrue(out.isVisible());
        assertTrue(out.getRotationY() < 0f);
        defaultWheel.evaluate(new ItemMotionPose(1, 100f, 0.85f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void cardCubeBookFlipAndAccordionFoldEdgePivotsAndReducedMotion() {
        final MotionTransform3D out = new MotionTransform3D();

        // 1. cardCube: edge pivots 0f for p > 0, 1f for p < 0 in both horizontal and vertical.
        final SpatialMotionPolicy cube = CardTransformPresets.cardCube(8f, 0.4f);
        cube.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationY(), 0.01f);
        assertEquals(0.2f, out.getDimAlpha(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);

        cube.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getPivotFractionX(), 0.001f);
        assertEquals(-45f, out.getRotationY(), 0.01f);

        cube.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getPivotFractionY(), 0.001f);
        assertEquals(-45f, out.getRotationX(), 0.01f);

        cube.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(1f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationX(), 0.01f);

        cube.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 2. bookFlip: spine pivotFraction=0f, -clamp(p,0,1)*180, anchor collapse, cull past 90.
        final SpatialMotionPolicy book = CardTransformPresets.bookFlip(8f, 0.35f);
        book.evaluate(new ItemMotionPose(1, 100f, 0.25f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(-45f, out.getRotationY(), 0.01f);
        assertEquals(-100f, out.getTranslationX(), 0.01f);
        assertTrue(out.isVisible());
        assertTrue(out.getDimAlpha() > 0f);

        book.evaluate(new ItemMotionPose(2, 150f, 0.75f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(-135f, out.getRotationY(), 0.01f);
        assertEquals(-150f, out.getTranslationX(), 0.01f);
        assertFalse(out.isVisible());

        book.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getPivotFractionY(), 0.001f);
        assertEquals(0f, out.getRotationX(), 0.01f);
        assertTrue(out.isVisible());

        book.evaluate(new ItemMotionPose(2, 150f, 0.75f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 3. accordionFold: alternating even (0f) / odd (1f) pivots, opposing +-65, trig pull.
        final SpatialMotionPolicy accordion = CardTransformPresets.accordionFold(8f, 0.35f);
        accordion.evaluate(new ItemMotionPose(0, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(32.5f, out.getRotationY(), 0.01f);
        final float expectedCompression =
                -(float) (1.0 - Math.cos(Math.toRadians(32.5))) * 200f * 0.5f;
        assertEquals(expectedCompression, out.getTranslationX(), 0.05f);

        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getPivotFractionX(), 0.001f);
        assertEquals(-32.5f, out.getRotationY(), 0.01f);
        assertEquals(expectedCompression, out.getTranslationX(), 0.05f);

        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(1f, out.getPivotFractionY(), 0.001f);
        assertEquals(-32.5f, out.getRotationX(), 0.01f);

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
        assertTrue(out.getRotationY() < 0f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(expectedArc, out.getTranslationX(), 0.05f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 2. cardDeckStack: anchor collapse for p >= 0, leading peel for p < 0, reduced motion.
        final SpatialMotionPolicy deck = CardTransformPresets.cardDeckStack(4, 0.06f, 20f, 3f);

        // Front card (p = 0, centerDist = 0): scale = 1, translation = 0, zOrder = 4, rotZ = 0.
        deck.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(4f, out.getZOrder(), 0.001f);
        assertEquals(0f, out.getRotationZ(), 0.001f);
        assertTrue(out.isVisible());

        // Depth 1 (p = 0.25, centerDist = 100): anchor collapse = -100 + 20 = -80, scale = 0.94.
        deck.evaluate(new ItemMotionPose(1, 100f, 0.25f, 1f, 400f, 0f, true, false), out);
        assertEquals(-80f, out.getTranslationY(), 0.01f);
        assertEquals(0.94f, out.getScaleX(), 0.001f);
        assertEquals(3f, out.getZOrder(), 0.001f);
        assertEquals(3f, out.getRotationZ(), 0.01f);
        assertTrue(out.isVisible());

        // Beyond visibleDepth (p = 1.0, depth = 4): culled cleanly.
        deck.evaluate(new ItemMotionPose(4, 200f, 1f, 1f, 400f, 0f, true, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        // Peeling card (p = -0.5): no anchor collapse, frontmost zOrder > 4, tilts off leading.
        deck.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertTrue(out.getZOrder() > 4f);
        assertTrue(out.getRotationZ() < 0f);
        assertTrue(out.isVisible());

        // Reduced motion: identity transforms, dim=0, specular=0, visible=true, keeps deck zOrder.
        deck.evaluate(new ItemMotionPose(1, 100f, 0.25f, 1f, 400f, 0f, true, true), out);
        assertIdentityTransform3D(out, true);
        assertEquals(3f, out.getZOrder(), 0.001f);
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
