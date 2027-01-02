// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.gridview.GridView;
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
@Config(sdk = 35, qualifiers = "mdpi")
public final class GridPinchZoomCoverageTest {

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
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void attachValidationDiscreteZoomStateRestoreAndAccessibilityCoverAllPaths() {
        final GridView<Adapter> grid =
                new GridView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final FixedRows rows =
                FixedRows.stable(30, 100, 100).withContext(mActivity).withFocusable(true);
        grid.setAdapter(rows);
        grid.setFixedLaneCount(2);
        mount(grid, 300, 300);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> GridPinchZoomController.attach(grid, null, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {2}, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {0, 2}, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {2, 2}, null));

        final List<Integer> tierEvents = new ArrayList<>();
        final GridPinchZoomController pinch =
                GridPinchZoomController.attach(
                        grid,
                        new int[] {4, 2, 3, 2},
                        (cols, tierIdx, stableId, pos) -> tierEvents.add(cols));

        // Non-touch focused child exercises captureDiscreteFocalItem() focused branch.
        setTouchMode(grid, false);
        final View child = grid.getChildAt(0);
        if (child != null) {
            child.requestFocus();
        }
        assertThat(pinch.zoomOut()).isTrue();
        assertThat(pinch.getCurrentColumnCount()).isEqualTo(3);
        assertThat(pinch.zoomOut()).isTrue();
        assertThat(pinch.getCurrentColumnCount()).isEqualTo(4);
        assertThat(pinch.zoomOut()).isFalse();

        // Accessibility actions at max tier advertise zoom-in only; mid tier advertises both; min
        // advertises zoom-out only.
        pinch.installAccessibilityActions();
        pinch.installAccessibilityActions();
        final AccessibilityNodeInfo maxInfo = new AccessibilityNodeInfo();
        pinch.populateAccessibilityActions(maxInfo);
        assertThat(maxInfo.getActionList()).hasSize(1);
        assertThat(pinch.performAccessibilityActionInternal(maxInfo.getActionList().get(0).getId()))
                .isTrue();
        assertThat(pinch.getCurrentColumnCount()).isEqualTo(3);

        final AccessibilityNodeInfo midInfo = new AccessibilityNodeInfo();
        pinch.populateAccessibilityActions(midInfo);
        assertThat(midInfo.getActionList()).hasSize(2);

        assertThat(pinch.zoomIn()).isTrue();
        assertThat(pinch.getCurrentColumnCount()).isEqualTo(2);
        assertThat(pinch.zoomIn()).isFalse();

        final AccessibilityNodeInfo minInfo = new AccessibilityNodeInfo();
        pinch.populateAccessibilityActions(minInfo);
        assertThat(minInfo.getActionList()).hasSize(1);
        assertThat(pinch.performAccessibilityActionInternal(minInfo.getActionList().get(0).getId()))
                .isTrue();
        assertThat(pinch.performAccessibilityActionInternal(999_999)).isFalse();

        // setColumnCount invalid/unchanged/valid + saveState/restoreState edge cases.
        assertThat(pinch.setColumnCount(99)).isFalse();
        assertThat(pinch.setColumnCount(3)).isFalse();
        assertThat(pinch.setColumnCount(4)).isTrue();

        final Bundle saved = pinch.saveState();
        pinch.setColumnCount(2);
        pinch.restoreState(null);
        pinch.restoreState(new Bundle());
        pinch.restoreState(saved);
        assertThat(pinch.getCurrentColumnCount()).isEqualTo(4);

        // Disabled host suppresses accessibility population & actions.
        grid.setEnabled(false);
        final AccessibilityNodeInfo disabledInfo = new AccessibilityNodeInfo();
        pinch.populateAccessibilityActions(disabledInfo);
        assertThat(disabledInfo.getActionList()).isEmpty();
        assertThat(pinch.performAccessibilityActionInternal(minInfo.getActionList().get(0).getId()))
                .isFalse();
        grid.setEnabled(true);

        pinch.close();
        pinch.close();
        assertThat(pinch.setColumnCount(2)).isFalse();
        assertThat(tierEvents).isNotEmpty();
    }

    @Test
    public void scaleBeginScaleEndSettleAndReducedMotionCoverFocalResolutionAndInterruptions() {
        final GridView<Adapter> grid =
                new GridView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final FixedRows rows = FixedRows.stable(30, 100, 100).withContext(mActivity);
        grid.setAdapter(rows);
        grid.setFixedLaneCount(2);
        mount(grid, 300, 300);

        final List<Float> scales = new ArrayList<>();
        final GridPinchZoomController pinch =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 4}, null);
        pinch.setOnPinchProgressListener(
                (progress, visualScale, active) -> scales.add(visualScale));

        final FakeScaleDetector detector = new FakeScaleDetector(mActivity);

        // Not pinching -> onScaleInternal returns false; onScaleEndInternal is no-op.
        assertThat(pinch.onScaleInternal(detector)).isFalse();
        pinch.onScaleEndInternal();

        // Begin pinch with focus inside grid; invalid/NaN/non-positive scale factors return false.
        detector.mFocusX = 150f;
        detector.mFocusY = 150f;
        assertThat(pinch.onScaleBeginInternal(detector)).isTrue();
        detector.mScaleFactor = Float.NaN;
        assertThat(pinch.onScaleInternal(detector)).isFalse();
        detector.mScaleFactor = 0f;
        assertThat(pinch.onScaleInternal(detector)).isFalse();

        // Small pinch scale starts visual preview without crossing tier, then ends with settle
        // animation.
        detector.mScaleFactor = 1.12f;
        assertThat(pinch.onScaleInternal(detector)).isTrue();
        pinch.onScaleEndInternal();

        // Immediately begin a second pinch while settle animator is running (re-entry mid-settle
        // branch!).
        detector.mFocusX = Float.NaN;
        detector.mFocusY = Float.NaN;
        assertThat(pinch.onScaleBeginInternal(detector)).isTrue();

        // Shift stable IDs before crossing a tier so resolveFocalPosition() uses
        // findStableIdPrimitive!
        rows.mFirstId = -1L;
        detector.mScaleFactor = 0.5f;
        assertThat(pinch.onScaleInternal(detector)).isTrue();
        pinch.onScaleEndInternal();

        // Drive settle update & end explicitly.
        pinch.onSettleUpdate(1.05f);
        pinch.onSettleEnd();

        // Reduced motion skips visual scale & settle animator.
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        assertThat(pinch.onScaleBeginInternal(detector)).isTrue();
        detector.mScaleFactor = 1.5f;
        assertThat(pinch.onScaleInternal(detector)).isTrue();
        pinch.onScaleEndInternal();

        // Empty adapter focal resolution & closed guards.
        grid.setAdapter(FixedRows.stable(0, 100, 100).withContext(mActivity));
        ParchmentViewTestFixtures.layoutExactly(grid, 300, 300);
        assertThat(pinch.zoomIn()).isTrue();

        pinch.close();
        assertThat(pinch.onScaleBeginInternal(detector)).isFalse();
        pinch.onSettleUpdate(1.0f);
        pinch.onSettleEnd();
        assertThat(scales).isNotEmpty();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void setTouchMode(final View view, final boolean inTouchMode) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", inTouchMode);
        }
    }

    private static final class FakeScaleDetector extends ScaleGestureDetector {
        float mScaleFactor = 1f;
        float mFocusX = 100f;
        float mFocusY = 100f;

        FakeScaleDetector(final Context context) {
            super(context, new SimpleOnScaleGestureListener());
        }

        @Override
        public float getScaleFactor() {
            return mScaleFactor;
        }

        @Override
        public float getFocusX() {
            return mFocusX;
        }

        @Override
        public float getFocusY() {
            return mFocusY;
        }
    }
}
