// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.backdrop.DepthBackdropLayer;
import mobi.parchment.widget.adapterview.backdrop.DepthBackdropRenderer;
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
public class EdgesInputDividerAndRendererBranchTest {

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
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void collectionEdgesCoversReleaseStretchPartialFullNullTouchHorizontalDrawAndAbsorb() {
        // 1. Vertical host: pull leading & trailing, then releaseStretch (partial, full-to-zero,
        // null/non-null touch!).
        final SharedTestViews.VerticalListView<BaseAdapter> vList =
                new SharedTestViews.VerticalListView<>(mActivity);
        vList.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 100));
        vList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, vList, 200, 300);

        final CollectionEdges vEdges = new CollectionEdges(vList, true, null);
        final MotionEvent touch =
                MotionEvent.obtain(100, 100, MotionEvent.ACTION_MOVE, 100f, 150f, 0);
        try {
            // Pull leading edge with non-null touch -> releaseStretch partially (with touch) then
            // fully (with null touch!).
            vEdges.pull(-120, touch);
            final int remPartial = vEdges.releaseStretch(20, touch);
            assertTrue(remPartial <= 20);
            vEdges.releaseStretch(500, null);
            assertEquals(15, vEdges.releaseStretch(15, touch)); // already 0 -> unchanged

            // Pull trailing edge -> releaseStretch partially & fully!
            vEdges.pull(120, null);
            vEdges.releaseStretch(-20, touch);
            vEdges.releaseStretch(-500, touch);

            // Absorb leading & trailing + zero/invalid guards.
            vEdges.absorb(-50, 1200);
            vEdges.absorb(50, 1200);
            vEdges.absorb(0, 1200);
            vEdges.absorb(50, 0);
            final Canvas vCanvas =
                    new Canvas(Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888));
            vEdges.draw(vCanvas);
            vEdges.release();
        } finally {
            touch.recycle();
        }

        // 2. Horizontal host: pull both edges & draw -> covers horizontal translate/rotate (-90 &
        // +90) and clipToPadding!
        final SharedTestViews.HorizontalListView hList =
                new SharedTestViews.HorizontalListView(mActivity);
        hList.setAdapter(SharedTestAdapters.FixedRows.stable(6, 120, 200));
        hList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        hList.setPadding(8, 4, 8, 4);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, hList, 300, 200);
        final CollectionEdges hEdges = new CollectionEdges(hList, false, null);
        final MotionEvent hTouch =
                MotionEvent.obtain(100, 100, MotionEvent.ACTION_MOVE, 120f, 80f, 0);
        try {
            hEdges.pull(-100, hTouch);
            hEdges.pull(100, hTouch);
            final Canvas hCanvas =
                    new Canvas(Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888));
            hEdges.draw(hCanvas);
            hEdges.releaseStretch(30, hTouch);
            hEdges.releaseStretch(-30, hTouch);
            hEdges.release();
        } finally {
            hTouch.recycle();
        }

        // Zero-length host exercises length <= 0 guard in releaseStretch and right <= left in draw!
        final SharedTestViews.VerticalListView<BaseAdapter> empty =
                new SharedTestViews.VerticalListView<>(mActivity);
        empty.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        final CollectionEdges zeroEdges = new CollectionEdges(empty, true, null);
        assertEquals(10, zeroEdges.releaseStretch(10, null));
        zeroEdges.draw(new Canvas(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)));
    }

    @Test
    public void genericScrollInputSelectedPositionWorkingRangeAndDepthRendererBranchesCovered() {
        // 1. GenericScrollInput: SOURCE_GAMEPAD / SOURCE_JOYSTICK MOVE & CANCEL,
        // SOURCE_ROTARY_ENCODER, NaN/0 units!
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AbstractAdapterView<?, ?> host = list;
        final GenericScrollInput input = new GenericScrollInput(host, true);

        final MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 0;
        final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].setAxisValue(MotionEvent.AXIS_Y, 0.8f);
        coords[0].setAxisValue(MotionEvent.AXIS_RZ, 0.5f);

        final MotionEvent joyMove =
                MotionEvent.obtain(
                        100,
                        100,
                        MotionEvent.ACTION_MOVE,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_JOYSTICK,
                        0);
        input.scroll(joyMove);
        joyMove.recycle();

        final MotionEvent padCancel =
                MotionEvent.obtain(
                        100,
                        110,
                        MotionEvent.ACTION_CANCEL,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_GAMEPAD,
                        0);
        assertFalse(input.scroll(padCancel));
        padCancel.recycle();

        final MotionEvent padMove =
                MotionEvent.obtain(
                        100,
                        120,
                        MotionEvent.ACTION_MOVE,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_GAMEPAD,
                        0);
        input.scroll(padMove);
        padMove.recycle();

        // Rotary encoder + zero / NaN scroll units.
        coords[0].setAxisValue(MotionEvent.AXIS_SCROLL, 1.5f);
        final MotionEvent rotary =
                MotionEvent.obtain(
                        100,
                        130,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_ROTARY_ENCODER,
                        0);
        input.scroll(rotary);
        rotary.recycle();

        coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, Float.NaN);
        final MotionEvent nanWheel =
                MotionEvent.obtain(
                        100,
                        140,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_CLASS_POINTER,
                        0);
        assertFalse(input.scroll(nanWheel));
        nanWheel.recycle();
        input.reset();

        // 2. SelectedPositionManager.onViewsDrawn(Map) with null/non-matching/matching entries +
        // null/non-null listener!
        final AtomicInteger selectedCalls = new AtomicInteger();
        final SelectedPositionManager spm =
                new SelectedPositionManager(view -> selectedCalls.incrementAndGet());
        spm.setSelectedPosition(2, false);
        final Map<View, Integer> map = new HashMap<>();
        final View v0 = new View(mActivity);
        final View v2 = new View(mActivity);
        map.put(v0, null);
        map.put(new View(mActivity), 1);
        spm.onViewsDrawn(map); // selectedView == null -> returns without calling
        assertEquals(0, selectedCalls.get());
        map.put(v2, 2);
        spm.onViewsDrawn(map);
        assertEquals(1, selectedCalls.get());
        spm.onViewsDrawn(map); // already called -> no-op
        assertEquals(1, selectedCalls.get());
        spm.setSelectNothing();
        assertEquals(2, selectedCalls.get());

        final SelectedPositionManager nullListenerSpm = new SelectedPositionManager(null);
        nullListenerSpm.setSelectedPosition(2, false);
        nullListenerSpm.onViewsDrawn(map);
        nullListenerSpm.setSelectNothing();

        // 3. WorkingRangeTracker.contains for TRAILING / DISPLAY / PRELOAD!
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        tracker.update(list, ThermalGovernor.Tier.NOMINAL, 3, 5, 16, 300, 100, 1, -1, -1, false);
        assertTrue(tracker.contains(1, WorkingRangeTier.TRAILING));
        assertFalse(tracker.contains(4, WorkingRangeTier.TRAILING));
        assertTrue(tracker.contains(6, WorkingRangeTier.DISPLAY));
        assertTrue(tracker.contains(10, WorkingRangeTier.PRELOAD));

        // 4. DepthBackdropRenderer.computeProjectedOffsetPx fallback branches (0, mid, clamped >=
        // travel, underfill)!
        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(
                        Collections.singletonList(
                                new DepthBackdropLayer(0.5f, 100f, Color.BLUE, Color.CYAN)));
        assertEquals(0f, renderer.computeProjectedOffsetPx(0, 0L, 1000L, 500L, 200, false), 0.01f);
        assertEquals(
                300f, renderer.computeProjectedOffsetPx(0, 1200L, 1000L, 500L, 200, false), 0.01f);
        assertTrue(renderer.computeProjectedOffsetPx(0, 400L, 1000L, 500L, 200, false) > 0f);
        assertEquals(
                -50f, renderer.computeProjectedOffsetPx(0, 100L, 1000L, 100L, 200, false), 0.01f);
    }

    @Test
    public void hardwareSceneMatcherSectionAdapterAndAndroidEnvironmentSourceBranchesCovered() {
        // 1. HardwareSceneMatcher: negative padding, GONE child, evaluateSceneHit pass-2
        // mismatches!
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, bg, 200, 300);

        final Rect clip = new Rect();
        bg.setPadding(-1, 0, 0, 0);
        assertFalse(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 300, clip));
        bg.setPadding(0, 0, 0, 0);
        assertTrue(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 300, clip));

        final View c0 = bg.getChildAt(0);
        final View c1 = bg.getChildAt(1);
        final View c2 = bg.getChildAt(2);
        c2.setVisibility(View.GONE); // exercises GONE skip in captureScene!
        final Rect capBounds = new Rect(0, 0, 200, 300);
        final HardwareSceneMatcher.CapturedScene scene =
                HardwareSceneMatcher.captureScene(bg, capBounds, Color.BLACK, 1L, true, capBounds);
        c2.setVisibility(View.VISIBLE);

        final HardwareSceneMatcher matcher = new HardwareSceneMatcher();
        final HardwareSceneMatcher.HitResult out = new HardwareSceneMatcher.HitResult();

        // Put c1 outside visibleClip (so pass 1 skips c1, then pass 2 checks wouldBeVisible & c1's
        // geometry!).
        final int origL = c1.getLeft(),
                origT = c1.getTop(),
                origR = c1.getRight(),
                origB = c1.getBottom();
        c1.setVisibility(View.GONE);
        assertFalse(matcher.evaluateSceneHit(scene, bg, clip, Color.BLACK, true, capBounds, out));
        c1.setVisibility(View.VISIBLE);

        // Wrong width in pass 2 (move outside clip vertically AND change width, or keep inside with
        // wrong width)!
        c1.layout(origL, 500, origR - 10, 600);
        assertFalse(matcher.evaluateSceneHit(scene, bg, clip, Color.BLACK, true, capBounds, out));

        // Wrong height while outside clip!
        c1.layout(origL, 500, origR, 580);
        assertFalse(matcher.evaluateSceneHit(scene, bg, clip, Color.BLACK, true, capBounds, out));

        // Wrong left while outside clip!
        c1.layout(origL + 5, 500, origR + 5, 600);
        assertFalse(matcher.evaluateSceneHit(scene, bg, clip, Color.BLACK, true, capBounds, out));

        // Wrong top while outside clip (left matches, width/height match, top - scene.mTops !=
        // intDy)!
        c1.layout(origL, 500, origR, 600);
        assertFalse(matcher.evaluateSceneHit(scene, bg, clip, Color.BLACK, true, capBounds, out));

        // Restore c1 and test isolated clip mismatch!
        c1.layout(origL, origT, origR, origB);
        c2.setVisibility(View.GONE);
        assertFalse(
                matcher.evaluateSceneHit(
                        scene, bg, clip, Color.BLACK, true, new Rect(5, 0, 200, 300), out));
        assertTrue(matcher.evaluateSceneHit(scene, bg, clip, Color.BLACK, true, capBounds, out));

        // 2. SectionAdapter: areAllItemsEnabled on collapsed KEEP_FIRST_ROW_HEADER + nested
        // supportsStagedViewCreation!
        final boolean[] firstEnabled = {false};
        final BaseAdapter toggleRows =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 3;
                    }

                    @Override
                    public Object getItem(final int p) {
                        return p;
                    }

                    @Override
                    public long getItemId(final int p) {
                        return p;
                    }

                    @Override
                    public boolean areAllItemsEnabled() {
                        return firstEnabled[0];
                    }

                    @Override
                    public boolean isEnabled(final int p) {
                        return p == 0 ? firstEnabled[0] : true;
                    }

                    @Override
                    public View getView(final int p, final View cv, final ViewGroup parent) {
                        return cv != null ? cv : new View(parent.getContext());
                    }
                };
        final SectionAdapter inner = new SectionAdapter(4, false);
        inner.insertSection(0, toggleRows, 10);
        inner.setSectionCollapseMode(10, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        inner.setSectionExpanded(10, false);
        assertFalse(inner.areAllItemsEnabled());
        firstEnabled[0] = true;
        assertTrue(inner.areAllItemsEnabled());

        final SectionAdapter outer = new SectionAdapter(4, false);
        outer.insertSection(0, inner, 1);
        assertFalse(outer.supportsStagedViewCreation(-1));
        assertFalse(outer.supportsStagedViewCreation(99));
        assertFalse(outer.supportsStagedViewCreation(0));

        // 3. AndroidEnvironmentSource: lowRam, television, talkBack (touchExploration & spoken),
        // reducedMotion notify!
        shadowOf((ActivityManager) mActivity.getSystemService(Context.ACTIVITY_SERVICE))
                .setIsLowRamDevice(true);
        final AccessibilityManager am =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(am).setEnabled(true);
        shadowOf(am).setTouchExplorationEnabled(true);
        final Configuration cfg = mActivity.getResources().getConfiguration();
        final int oldUiMode = cfg.uiMode;
        cfg.uiMode =
                (cfg.uiMode & ~Configuration.UI_MODE_TYPE_MASK)
                        | Configuration.UI_MODE_TYPE_TELEVISION;
        final SystemEnvironmentHub hub = SystemEnvironmentHub.create(bg);
        hub.attach();
        assertTrue(hub.prefersOutlineMasks());
        assertTrue(hub.isFixedRateTelevision());
        assertTrue(hub.isTalkBackActive());
        cfg.uiMode = oldUiMode;
        hub.onConfigurationChanged();
        assertTrue(hub.prefersOutlineMasks()); // still true because isLowRamDevice=true!
        assertFalse(hub.isFixedRateTelevision());
        shadowOf(am).setTouchExplorationEnabled(false);
        hub.refreshAccessibility();
        assertFalse(hub.isTalkBackActive());
        mActivity
                .getContentResolver()
                .notifyChange(
                        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), null);
        hub.detach();
        shadowOf((ActivityManager) mActivity.getSystemService(Context.ACTIVITY_SERVICE))
                .setIsLowRamDevice(false);
        shadowOf(am).setEnabled(false);
    }
}
