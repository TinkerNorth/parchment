// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
public class CardDeckSnapAndPassiveCoverageTest {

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
    public void
            cardDeckEngineCoversDragSnapBackRegrabPointerUpDismissParkRestoreAndReducedMotion() {
        final SharedTestViews.HorizontalListView host =
                new SharedTestViews.HorizontalListView(mActivity);
        host.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        final SharedTestAdapters.FixedRows rows =
                SharedTestAdapters.FixedRows.stable(8, 240, 200).withFocusable(true);
        host.setAdapter(rows);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 320, 200);

        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setAllowedDirections(true, true, true, true);
        controller.setTapBackgroundToFocusEnabled(true);
        controller.setDismissVelocityThresholdPxPerSecond(6000f);
        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));
        controller.attach(host);

        final AbstractAdapterView<?, ?> baseHost = host;
        final CardDeckEngine engine = controller.mEngine;

        // 1. Slow drag below dismiss threshold -> release -> snap-back spring -> re-grab mid
        // snap-back -> cancel!
        final View front = controller.findCardInZOrder(null);
        assertNotNull(front);
        final float cx = front.getLeft() + front.getWidth() * 0.5f;
        final float cy = front.getTop() + front.getHeight() * 0.5f;

        final MotionEvent down1 = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, cx, cy, 0);
        engine.handleActionDown(baseHost, down1);
        assertTrue(engine.canSwipeHorizontally(View.FOCUS_RIGHT));
        final MotionEvent moveSmall =
                MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_MOVE, cx + 2f, cy, 0);
        engine.handleActionMove(baseHost, moveSmall);
        final MotionEvent moveDrag =
                MotionEvent.obtain(0L, 60L, MotionEvent.ACTION_MOVE, cx + 40f, cy, 0);
        assertTrue(engine.handleActionMove(baseHost, moveDrag));
        final MotionEvent upSlow =
                MotionEvent.obtain(0L, 200L, MotionEvent.ACTION_UP, cx + 40f, cy, 0);
        assertTrue(engine.handleActionUp(upSlow));
        // Now in STATE_SNAPPING_BACK -> re-grab!
        final MotionEvent regrab =
                MotionEvent.obtain(210L, 210L, MotionEvent.ACTION_DOWN, cx + 40f, cy, 0);
        engine.handleActionDown(baseHost, regrab);
        // Cancel during drag triggers snap-back again, then advance looper to settle.
        engine.handleActionCancel();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        down1.recycle();
        moveSmall.recycle();
        moveDrag.recycle();
        upSlow.recycle();
        regrab.recycle();

        // 2. Multi-pointer ACTION_POINTER_DOWN and ACTION_POINTER_UP handoff during drag.
        final MotionEvent d2 = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, cx, cy, 0);
        engine.handleActionDown(baseHost, d2);
        final MotionEvent m2 =
                MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_MOVE, cx + 50f, cy, 0);
        engine.handleActionMove(baseHost, m2);
        assertTrue(engine.handlePointerDown());
        final MotionEvent.PointerProperties[] props = {
            new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()
        };
        props[0].id = 0;
        props[1].id = 1;
        final MotionEvent.PointerCoords[] coords = {
            new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
        };
        coords[0].x = cx + 50f;
        coords[0].y = cy;
        coords[1].x = cx + 60f;
        coords[1].y = cy;
        final MotionEvent ptrUp =
                MotionEvent.obtain(
                        500L,
                        540L,
                        MotionEvent.ACTION_POINTER_UP,
                        2,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        0,
                        0);
        assertTrue(engine.handlePointerUp(ptrUp));
        // Drag past dismiss threshold with promoted pointer id=1 -> commits dismiss & parks card!
        final MotionEvent.PointerProperties[] p1 = {props[1]};
        final MotionEvent.PointerCoords[] c1 = {new MotionEvent.PointerCoords()};
        c1[0].x = cx + 260f;
        c1[0].y = cy;
        final MotionEvent mFar =
                MotionEvent.obtain(
                        500L, 560L, MotionEvent.ACTION_MOVE, 1, p1, c1, 0, 0, 1f, 1f, 0, 0, 0, 0);
        engine.handleActionMove(baseHost, mFar);
        final MotionEvent uFar =
                MotionEvent.obtain(
                        500L, 570L, MotionEvent.ACTION_UP, 1, p1, c1, 0, 0, 1f, 1f, 0, 0, 0, 0);
        engine.handleActionUp(uFar);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertFalse(dismissed.isEmpty());
        d2.recycle();
        m2.recycle();
        ptrUp.recycle();
        mFar.recycle();
        uFar.recycle();

        // 3. Programmatic dismiss with reduced motion -> immediate commitDismiss + parked card
        // restore on undo & bringToFront!
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        assertNotNull(controller.undoLastDismiss());
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertTrue(controller.bringToFront(2));

        // 4. Tap background card & onHostEvent / onChildRemoved / detach.
        final MotionEvent bgDown =
                MotionEvent.obtain(900L, 900L, MotionEvent.ACTION_DOWN, 310f, cy, 0);
        engine.handleActionDown(baseHost, bgDown);
        final MotionEvent bgUp = MotionEvent.obtain(900L, 920L, MotionEvent.ACTION_UP, 310f, cy, 0);
        engine.handleActionUp(bgUp);
        bgDown.recycle();
        bgUp.recycle();

        engine.onHostEvent(HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST);
        engine.onHostEvent(HostLifecycleHub.EVENT_DETACHED);
        engine.onChildRemoved(host.getChildAt(0));
        controller.detach();
    }

    @Test
    public void snapAndReadingLineEngineCoversMaxFlingMagneticExtrapolationAndTapSnap() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(30, 200, 100));
        list.setSnapAlignment(SnapAlignment.CENTER);
        list.setMaxFlingItems(2);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> lm = host.sceneLayout();
        final SnapAndReadingLineEngine<?> snap = lm.mSnap;

        // Exercise tap snap with configured reading line & fallback (onScreen).
        final View child1 = list.getChildAt(1);
        snap.getTapSnapDistanceForView(300, child1);
        snap.getSnapToPixelDistanceForView(300, child1);
        snap.getSnapToPixelDistanceForView(300, new View(mActivity));
        snap.getTapSnapDistanceForView(300, new View(mActivity));

        // Scroll mid-list so both cellsBeforeFirst > 0 and cellsAfterLast > 0.
        host.scrollForInput(-800);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);

        // Exercise magnetic snap adjustment forward, backward, in-window, with & without
        // maxFlingItems!
        snap.getMagneticSnapAdjustment(list, -1200, -4000f);
        snap.getMagneticSnapAdjustment(list, 1200, 4000f);
        snap.getMagneticSnapAdjustment(list, -50, -300f);
        snap.getMagneticSnapAdjustment(list, 50, 300f);
        snap.getMagneticSnapAdjustment(list, 0, 0f);
        snap.projectedScrollItem(list, -900);
        snap.projectedScrollItem(list, 900);
        snap.projectedScrollItem(list, 0);
        snap.getFlingSnapAdjustment(list, -900);
        snap.getFlingSnapAdjustment(list, 900);

        // Huge displacement exercises long-overflow path of preferSnapCandidate!
        snap.getMagneticSnapAdjustment(list, Integer.MIN_VALUE + 1000, -10000f);
        snap.getMagneticSnapAdjustment(list, Integer.MAX_VALUE - 1000, 10000f);

        // Switch to unconfigured reading line fallback + custom SnapAlignment.
        list.setSnapAlignment(null);
        list.setMaxFlingItems(0);
        snap.getTapSnapDistanceForView(300, list.getChildAt(0));
        snap.getMagneticSnapAdjustment(list, -400, -1000f);
        snap.getMagneticSnapAdjustment(list, 400, 1000f);
        assertTrue(snap.setCellSnapAlignment(SnapAlignment.keyline(0.33, 0)));
        assertTrue(snap.hasExplicitReadingLine());
        snap.snapTo(list);
    }

    @Test
    public void passiveSceneReconcilerCoversIsolatedClipEdgeDistanceMeasureAndRestoreOrder() {
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(SharedTestAdapters.FixedRows.stable(10, 200, 300));
        bg.setItemPrefetchCount(2);
        bg.setPadding(0, 10, 0, 10);
        bg.setClipToPadding(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, bg, 200, 300);

        final AbstractAdapterView<?, ?> host = bg;
        final LayoutManager<?> lm = host.sceneLayout();
        final PassiveSceneReconciler<?> reconciler = lm.mPassive;

        // Enter passive mode and place single isolated scene, then multi-scene wrapped window.
        host.setSceneHost(null, true);
        reconciler.placeScene(bg, 0L, 0L, true, false, 0);
        assertTrue(reconciler.isPassiveSceneIsolated());
        assertTrue(reconciler.passiveEdgeDistancePx(1) >= 0);
        assertTrue(reconciler.passiveEdgeDistancePx(-1) >= 0);
        assertEquals(0, reconciler.passiveEdgeDistancePx(0));
        assertNotNull(reconciler.drawnScene(0));

        final Rect clipRect = new Rect();
        assertTrue(reconciler.resolvePassiveSceneClip(clipRect));
        reconciler.clipPassiveScene(new Canvas());
        assertTrue(reconciler.passiveSceneClipStart() >= 0);

        // Place non-isolated wrapping window spanning multiple scenes, then jump to different
        // scene!
        reconciler.placeScene(bg, 1L, -50L, false, true, 0);
        assertFalse(reconciler.isPassiveSceneIsolated());
        assertFalse(reconciler.resolvePassiveSceneClip(clipRect));
        reconciler.clipPassiveScene(new Canvas());
        // Calling with identical pose hits the no-op early return!
        reconciler.placeScene(bg, 1L, -50L, false, true, 0);
        // Shift to scene 4 and back to 0 to exercise reconcilePassiveWindow removals & admissions.
        reconciler.placeScene(bg, 4L, -20L, false, true, 0);
        reconciler.measureScene(2, false);
        reconciler.measureScene(3, true);
        reconciler.clearScene();
        host.setSceneHost(null, false);
    }

    @Test
    public void playbackFocusWatchCoversAttachDetachFocusScrollAndPreDrawCallbacks() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 120).withFocusable(true));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 360);
        ParchmentViewTestFixtures.makeWindowVisible(list);

        final AtomicInteger changes = new AtomicInteger();
        final PlaybackFocusConfig cfg =
                new PlaybackFocusConfig.Builder().dwellMillis(0L).preferFocusedItem(true).build();
        final ActivePlaybackFocusController sub =
                list.observePlaybackFocus(
                        cfg,
                        (pos, id) -> pos % 2 == 0,
                        (activePos, activeId, nextPos, nextId, fast) -> changes.incrementAndGet());

        // Trigger focus, scroll, layout, detach, reattach, and close!
        list.getChildAt(0).requestFocus();
        list.getChildAt(2).requestFocus();
        list.clearFocus();
        ((AbstractAdapterView<?, ?>) list).scrollForInput(-150);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 360);
        shadowOf(Looper.getMainLooper()).idle();

        mRoot.removeView(list);
        mRoot.addView(list);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 360);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(changes.get() >= 1);
        sub.close();
        sub.close(); // idempotent close
    }
}
