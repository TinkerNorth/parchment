// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.provider.Settings;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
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
public class HardwareEligibilityAndHostSlotTest {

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
        mActivity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class HwParallaxView extends ParallaxStage {
        boolean mHwAccel = true;

        HwParallaxView(final Activity activity) {
            super(activity);
        }

        @Override
        public boolean isHardwareAccelerated() {
            return mHwAccel;
        }
    }

    private static final class BgRows extends BaseAdapter implements FixedItemExtentProvider {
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup parent, final boolean vertical) {
            return 320;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final FrameLayout row = new FrameLayout(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(200, 320));
            row.addView(new View(parent.getContext()));
            return row;
        }
    }

    private static final class HwListView extends SharedTestViews.VerticalListView<BaseAdapter> {
        boolean mHwAccel = true;

        HwListView(final Activity activity) {
            super(activity);
        }

        @Override
        public boolean isHardwareAccelerated() {
            return mHwAccel;
        }
    }

    @Test
    public void hardwarePlaneEligibilityCoversBackdropColorVisualGuardsDescendantsAndCache() {
        // resolveOpaqueBackdropColor: null, translucent ColorDrawable, ColorFilter,
        // non-ColorDrawable, opaque ancestor!
        final int[] color = new int[1];
        final FrameLayout outer = new FrameLayout(mActivity);
        final View inner = new View(mActivity);
        outer.addView(inner);
        assertFalse(HardwarePlaneEligibility.resolveOpaqueBackdropColor(inner, color));

        outer.setBackground(new GradientDrawable());
        assertFalse(HardwarePlaneEligibility.resolveOpaqueBackdropColor(inner, color));

        outer.setBackground(new ColorDrawable(0x80FF0000));
        assertFalse(HardwarePlaneEligibility.resolveOpaqueBackdropColor(inner, color));

        final ColorDrawable filtered = new ColorDrawable(Color.BLUE);
        filtered.setColorFilter(new PorterDuffColorFilter(Color.RED, PorterDuff.Mode.SRC_IN));
        outer.setBackground(filtered);
        assertFalse(HardwarePlaneEligibility.resolveOpaqueBackdropColor(inner, color));

        final ColorDrawable partialAlpha = new ColorDrawable(Color.BLUE);
        partialAlpha.setAlpha(128);
        outer.setBackground(partialAlpha);
        assertFalse(HardwarePlaneEligibility.resolveOpaqueBackdropColor(inner, color));

        outer.setBackground(new ColorDrawable(Color.BLACK));
        assertTrue(HardwarePlaneEligibility.resolveOpaqueBackdropColor(inner, color));
        assertEquals(Color.BLACK, color[0]);

        // Mount HW-accelerated ParallaxStage with HW-accelerated background & foreground.
        final HwParallaxView stage = new HwParallaxView(mActivity);
        final HwListView bg = new HwListView(mActivity);
        bg.setBackgroundColor(Color.BLACK);
        bg.setAdapter(new BgRows());
        final HwListView fg = new HwListView(mActivity);
        fg.setAdapter(new SharedTestAdapters.FixedExtentRows(4, 200, 400));
        stage.addView(bg);
        stage.addView(fg);
        mRoot.removeAllViews();
        mRoot.addView(stage, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        shadowOf(Looper.getMainLooper()).idle();
        stage.getViewTreeObserver().dispatchOnPreDraw();
        ParchmentViewTestFixtures.makeWindowVisible(mRoot);
        ParchmentViewTestFixtures.makeWindowVisible(stage);
        ParchmentViewTestFixtures.makeWindowVisible(bg);
        ParchmentViewTestFixtures.makeWindowVisible(fg);

        final HardwarePlaneEligibility elig = new HardwarePlaneEligibility();
        final Rect clip = new Rect();
        assertTrue(
                "bg children="
                        + bg.getChildCount()
                        + " fg children="
                        + fg.getChildCount()
                        + " bgHost="
                        + stage.backgroundPlaneView()
                        + " fgHost="
                        + stage.foregroundPlaneView(),
                bg.getChildCount() > 0);
        assertTrue(
                "stage shown="
                        + stage.isShown()
                        + " motion="
                        + stage.isMotionEnabledForHardwarePlane(),
                stage.isMotionEnabledForHardwarePlane());

        // Happy path + descendant cache hit on 2nd call!
        assertTrue(elig.isEligible(stage, bg, fg, 1L, clip));
        final int walksAfterFirst = elig.descendantWalkCount();
        assertTrue(elig.isEligible(stage, bg, fg, 1L, clip));
        assertEquals(walksAfterFirst, elig.descendantWalkCount());

        // Exercise every rejection guard cleanly and restore.
        stage.mHwAccel = false;
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        stage.mHwAccel = true;

        stage.setMotionEnabled(false);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        stage.setMotionEnabled(true);

        bg.setClipChildren(false);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setClipChildren(true);

        bg.setVerticalFadingEdgeEnabled(true);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setVerticalFadingEdgeEnabled(false);

        bg.setScrollbarFadingEnabled(false);
        bg.setVerticalScrollBarEnabled(true);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setVerticalScrollBarEnabled(false);

        // Foreground drawable triggers Api23ViewProperties.hasForegroundDrawable -> true!
        bg.setForeground(new ColorDrawable(Color.WHITE));
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setForeground(null);

        bg.setElevation(4f);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setElevation(0f);

        bg.setAlpha(0.8f);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setAlpha(1f);

        bg.setClipBounds(new Rect(0, 0, 50, 50));
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setClipBounds(null);

        bg.setClipToOutline(true);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setClipToOutline(false);

        bg.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        bg.setLayerType(View.LAYER_TYPE_NONE, null);

        // Non-identity ancestor check (mRoot).
        mRoot.setScaleX(0.9f);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        mRoot.setScaleX(1f);

        // Visibility / null plane guards.
        assertFalse(elig.isEligible(stage, null, fg, 1L, clip));
        assertFalse(elig.isEligible(stage, bg, null, 1L, clip));
        fg.setVisibility(View.INVISIBLE);
        assertFalse(elig.isEligible(stage, bg, fg, 1L, clip));
        fg.setVisibility(View.VISIBLE);

        // Ineligible descendant (EditText / SurfaceView) fails descendant walk!
        final ViewGroup firstBgRow = (ViewGroup) bg.getChildAt(0);
        firstBgRow.addView(new SurfaceView(mActivity));
        assertFalse(elig.isEligible(stage, bg, fg, 2L, clip));
        firstBgRow.removeViewAt(firstBgRow.getChildCount() - 1);
        elig.invalidateDescendantCache();
        assertTrue(elig.isEligible(stage, bg, fg, 3L, clip));
    }

    @Test
    public void hardwareSurfaceHostSlotCoversAttachDeferredPreDrawLayoutOrderAndExternalRemoval() {
        final ParallaxView stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 300));
        final SharedTestViews.VerticalListView<BaseAdapter> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        fg.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 100));
        stage.addView(bg);
        stage.addView(fg);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, stage, 200, 300);

        final HardwareSurfaceHostSlot slot = new HardwareSurfaceHostSlot(stage);
        assertNull(slot.surfaceHost());
        assertEquals(2, slot.planeChildCount());
        assertEquals(bg, slot.planeChildAt(0));
        assertEquals(fg, slot.planeChildAt(1));
        assertNull(slot.planeChildAt(2));

        // Create two mock ParallaxSurfaceHost views to exercise attach, re-attach, swap, measure,
        // layout, order, a11y!
        final HardwareParallaxPlane.ParallaxSurfaceHost host1 =
                new HardwareParallaxPlane.ParallaxSurfaceHost(mActivity);
        final HardwareParallaxPlane.ParallaxSurfaceHost host2 =
                new HardwareParallaxPlane.ParallaxSurfaceHost(mActivity);

        // Deferred pre-draw attach schedules runnable instead of mutating synchronously.
        slot.setInHardwarePreDraw(true);
        slot.attach(host1);
        slot.detach(host1);
        slot.setInHardwarePreDraw(false);
        slot.run(); // deferred sync runs cleanly!

        // Synchronous attach & idempotent re-attach.
        slot.attach(host1);
        assertTrue(slot.isInternalHardwareHost(host1));
        assertEquals(2, slot.planeChildCount());
        assertEquals(fg, slot.planeChildAt(1));
        slot.attach(host1); // same host already attached

        // Drawing order puts internal surface host (last child) first!
        assertEquals(2, slot.resolveChildDrawingOrder(3, 0));
        assertEquals(0, slot.resolveChildDrawingOrder(3, 1));
        assertEquals(1, slot.resolveChildDrawingOrder(3, 2));

        // Accessibility removes internal surface host.
        final ArrayList<View> a11y = new ArrayList<>();
        a11y.add(bg);
        a11y.add(fg);
        a11y.add(host1);
        slot.removeFromAccessibility(a11y);
        assertFalse(a11y.contains(host1));

        // measureToMatch and layoutToMatch for VISIBLE and GONE background!
        slot.measureToMatch(bg);
        slot.layoutToMatch(bg);
        assertEquals(200, host1.getWidth());
        bg.setVisibility(View.GONE);
        slot.measureToMatch(bg);
        slot.layoutToMatch(bg);
        assertEquals(0, host1.getWidth());
        bg.setVisibility(View.VISIBLE);

        // Swapping to host2 detaches host1 and attaches host2!
        slot.attach(host2);
        assertEquals(host2, slot.surfaceHost());
        assertNull(host1.getParent());

        // External hierarchy removal notifies stage and clears slot!
        assertTrue(slot.onInternalHierarchyChange(host2, false));
        assertNull(slot.surfaceHost());
        assertFalse(slot.onInternalHierarchyChange(fg, false));
        assertEquals(-1, slot.resolveChildDrawingOrder(2, 0));

        // Null detach & cancelDeferredDetach are safe no-ops.
        slot.detach(null);
        slot.detachNow(null);
        slot.cancelDeferredDetach();
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(stage);
    }
}
