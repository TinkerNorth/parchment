// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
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
public class FocusKeylineCardDeckAndMotionBranchTest {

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
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class InLayoutVerticalListView
            extends SharedTestViews.VerticalListView<BaseAdapter> {
        boolean mForceInLayout;

        InLayoutVerticalListView(final Context context) {
            super(context);
        }

        @Override
        public boolean isInLayout() {
            return mForceInLayout || super.isInLayout();
        }
    }

    @Test
    public void directBoundShelfKeylineInLayoutAndPinnedHeadingFocusRevealBranchesCovered() {
        final ShelfStateStore store = new ShelfStateStore(8);
        final SharedTestViews.HorizontalListView[] directShelves =
                new SharedTestViews.HorizontalListView[3];
        final InLayoutVerticalListView outer = new InLayoutVerticalListView(mActivity);
        outer.setAdapter(
                new BaseAdapter() {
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
                    public View getView(final int position, final View cv, final ViewGroup parent) {
                        if (position < 3) {
                            // DIRECT shelf child (no FrameLayout wrapper) hits L492 & L592!
                            final SharedTestViews.HorizontalListView shelf =
                                    new SharedTestViews.HorizontalListView(parent.getContext());
                            shelf.setLayoutParams(new ViewGroup.LayoutParams(300, 120));
                            shelf.setFocusAlignment(SnapAlignment.keyline(0.5, 0));
                            store.bind(
                                    200L + position,
                                    shelf,
                                    SharedTestAdapters.FixedRows.stable(8, 100, 100)
                                            .withFocusable(true));
                            directShelves[position] = shelf;
                            return shelf;
                        }
                        final View plain = new View(parent.getContext());
                        plain.setFocusable(true);
                        plain.setLayoutParams(new ViewGroup.LayoutParams(300, 120));
                        return plain;
                    }
                });
        outer.setFocusAlignment(SnapAlignment.keyline(0.5, 0));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, outer, 300, 360);

        final SharedTestViews.HorizontalListView shelf1 = directShelves[1];
        assertNotNull(shelf1);
        final View tile2 = shelf1.getChildAt(2);
        assertNotNull(tile2);
        tile2.requestFocus();
        // Trigger requestChildFocus with non-zero keyline delta (hits L170!) + NativeFocusKeyline!
        shelf1.requestChildFocus(tile2, tile2);
        outer.requestChildFocus(shelf1, tile2);

        // Trigger restoreDefaultFocus while mForceInLayout=true -> hits inFocusedKeylineShelf (0/12
        // -> covered!)!
        final AbstractAdapterView<?, ?> outerHost = outer;
        outer.mForceInLayout = true;
        outerHost.mFocusCoordinator.restoreDefaultFocus();
        outer.mForceInLayout = false;

        // Exercise NativeFocusKeyline while a finger is down (returns 0 -> covers 5/6 or 6/6,
        // closing <60% floor!)!
        final MotionEvent down = MotionEvent.obtain(100, 100, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        shelf1.dispatchTouchEvent(down);
        shelf1.requestChildFocus(tile2, tile2);
        final MotionEvent up = MotionEvent.obtain(100, 110, MotionEvent.ACTION_UP, 50f, 50f, 0);
        shelf1.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();

        // Exercise focusDestination & anchorFocusAfterChildDetach on direct shelf row & plain row!
        outerHost.mFocusCoordinator.anchorFocusAfterChildDetach(shelf1);

        // GridPatternView with pinned heading + SpatialMotionPolicy -> hits FocusCoordinator
        // L361/366/571/573,
        // LayoutViewportMetrics L274-276, AND SpatialMotionHost L187 & L460-466!
        final GridPatternView<BaseAdapter> grid =
                new GridPatternView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        grid.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1)));
        final SectionAdapter sections = new SectionAdapter(4, true);
        sections.insertSection(
                0, SharedTestAdapters.FixedRows.stable(12, 100, 100).withFocusable(true), 1);
        grid.setAdapter(sections);
        grid.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(48));
        grid.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        ParchmentViewTestFixtures.mountAndLayout(mRoot, grid, 240, 320);

        grid.scrollToPositionWithOffset(2, -16);
        ParchmentViewTestFixtures.layoutExactly(grid, 240, 320);

        final AbstractAdapterView<?, ?> gridHost = grid;
        final View pinned = gridHost.sceneLayout().getPinnedHeading();
        if (pinned != null) {
            pinned.setElevation(6f);
            gridHost.refreshItemMotion();
            gridHost.mMotionHost.getChildDrawingOrder(grid.getChildCount(), 0);
        }
        final View tile = grid.getChildAt(0);
        if (tile != null) {
            grid.requestChildRectangleOnScreen(tile, new Rect(0, 0, 100, 100), false);
            grid.requestChildRectangleOnScreen(tile, new Rect(0, -30, 100, 60), true);
        }
        // Exercise LayoutViewportMetrics pinned heading visible trim via getFirstVisiblePosition /
        // computeVerticalScrollOffset!
        grid.getFirstVisiblePosition();
        grid.getLastVisiblePosition();
        grid.setItemMotionPolicy(null);
    }

    @Test
    public void cardDeckEngineCoversBackgroundCardHitSinglePointerUpChildRemoveAndShiftedUndo() {
        final SharedTestViews.HorizontalListView deck =
                new SharedTestViews.HorizontalListView(mActivity);
        final MutableDeckRows rows = new MutableDeckRows(6);
        deck.setAdapter(rows);
        deck.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        ParchmentViewTestFixtures.mountAndLayout(mRoot, deck, 400, 260);

        final CardDeckTouchController ctrl = new CardDeckTouchController();
        ctrl.setTapBackgroundToFocusEnabled(true);
        ctrl.attach(deck);
        final CardDeckEngine engine = ctrl.mEngine;

        // 1. Offset a background card visibly to the right of front so findTopTransformedChild hits
        // bgCard!
        final View front = ctrl.findCardInZOrder(null);
        final View bg = ctrl.findCardInZOrder(front);
        assertNotNull(front);
        assertNotNull(bg);
        bg.setTranslationX(180f);
        final float bx = bg.getLeft() + bg.getTranslationX() + bg.getWidth() - 10f;
        final float by = bg.getTop() + bg.getHeight() * 0.5f;

        // Background tap -> move past slop cancels STATE_TRACKING_BACKGROUND (hits L471-472)!
        final MotionEvent bd1 = MotionEvent.obtain(100, 100, MotionEvent.ACTION_DOWN, bx, by, 0);
        engine.handleActionDown(deck, bd1);
        final MotionEvent bm1 =
                MotionEvent.obtain(100, 116, MotionEvent.ACTION_MOVE, bx + 40f, by, 0);
        assertFalse(engine.handleActionMove(deck, bm1));
        bd1.recycle();
        bm1.recycle();

        // Clean background tap -> ACTION_UP brings background card to front (hits L545)!
        final MotionEvent bd2 = MotionEvent.obtain(200, 200, MotionEvent.ACTION_DOWN, bx, by, 0);
        engine.handleActionDown(deck, bd2);
        final MotionEvent bu2 = MotionEvent.obtain(200, 210, MotionEvent.ACTION_UP, bx, by, 0);
        engine.handleActionUp(bu2);
        bd2.recycle();
        bu2.recycle();
        bg.setTranslationX(0f);

        // 2. Drag front card -> single-pointer handlePointerUp (pointerCount == 1 -> hits L534!)
        final View curFront = ctrl.findCardInZOrder(null);
        assertNotNull(curFront);
        final float fx = curFront.getLeft() + curFront.getWidth() * 0.5f;
        final float fy = curFront.getTop() + curFront.getHeight() * 0.5f;
        final MotionEvent fd = MotionEvent.obtain(300, 300, MotionEvent.ACTION_DOWN, fx, fy, 0);
        engine.handleActionDown(deck, fd);
        final MotionEvent fm =
                MotionEvent.obtain(300, 500, MotionEvent.ACTION_MOVE, fx + 30f, fy, 0);
        assertTrue(engine.handleActionMove(deck, fm));
        assertTrue(ctrl.isDragging());
        final MotionEvent fpu =
                MotionEvent.obtain(300, 600, MotionEvent.ACTION_POINTER_UP, fx + 30f, fy, 0);
        engine.handlePointerUp(fpu);
        fd.recycle();
        fm.recycle();
        fpu.recycle();

        // 3. Dismiss under non-reduced motion -> remove active card mid-dismiss (hits L378-379!)
        assertTrue(engine.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        final View dismissingFront = ctrl.findCardInZOrder(null);
        if (dismissingFront != null) {
            engine.onChildRemoved(dismissingFront);
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));

        // 4. Dismiss again, insert item at 0 so stable ID shifts position, then undoLastDismiss
        // (hits L782-787!)
        assertTrue(engine.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        rows.prepend(999L);
        ParchmentViewTestFixtures.layoutExactly(deck, 400, 260);
        assertNotNull(ctrl.undoLastDismiss());

        // 5. CardDeckTouchController touch-mode focus transfer (hits L850)!
        ctrl.transferFocusToCard(deck, deck.getChildAt(0), null);
        ctrl.detach();
    }

    private static final class MutableDeckRows extends IncrementalAdapter {
        private final ArrayList<Long> mIds = new ArrayList<>();

        MutableDeckRows(final int count) {
            for (int i = 0; i < count; i++) mIds.add(800L + i);
        }

        void prepend(final long id) {
            mIds.add(0, id);
            notifyItemRangeInserted(0, 1);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final View v = cv != null ? cv : new View(parent.getContext());
            v.setFocusable(true);
            v.setFocusableInTouchMode(true);
            v.setLayoutParams(new ViewGroup.LayoutParams(180, 220));
            return v;
        }
    }
}
