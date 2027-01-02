// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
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
public class SnapPassiveGridAndTouchScrollBranchTest {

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
    public void snapReadingLineVariableExtentGridMediaAndHorizontalScrollParentCovered() {
        // 1. Custom SnapAlignment multi-cell nearest-cell search + variable ItemExtentProvider
        // (ListLayoutManager L363)!
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.keyline(0.5, 0));
        list.setAdapter(new VariableExtentRows(20));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 320);

        final AbstractAdapterView<?, ?> listHost = list;
        final LayoutManager<?> lm = listHost.sceneLayout();
        listHost.scrollForInput(-95);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 320);
        // Trigger snap & fling snap with custom SnapAlignment -> hits
        // SnapAndReadingLineEngine.findNearestCellIndex (L466-470)!
        lm.mSnap.getFlingSnapAdjustment(list, 0);
        lm.mSnap.getFlingSnapAdjustment(list, -120);
        lm.mSnap.getFlingSnapAdjustment(list, 120);
        lm.mSnap.projectedScrollItem(list, -150);
        lm.mSnap.projectedScrollItem(list, 0);

        // Circular ListView distance wrap-around -> hits LayoutViewportMetrics L261-265!
        final CircularVerticalList circ = new CircularVerticalList(mActivity);
        circ.setAdapter(SharedTestAdapters.FixedRows.stable(10, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, circ, 200, 300);
        circ.scrollToPositionWithOffset(1, -20);
        ParchmentViewTestFixtures.layoutExactly(circ, 200, 300);
        circ.smoothScrollToPosition(9); // wraps backward across 0 -> behind < ahead!
        ParchmentViewTestFixtures.layoutExactly(circ, 200, 300);

        // 2. GridView vertical & horizontal: observeUpcomingMedia exercises mediaDimension (L267,
        // L269) & getCrossAxisSize (L937)!
        final OnUpcomingMediaListener noopMedia =
                new OnUpcomingMediaListener() {
                    @Override
                    public void onMediaRequested(final MediaTarget target) {}

                    @Override
                    public void onMediaCancelled(final MediaTarget target) {}
                };
        final GridView<BaseAdapter> vGrid =
                new GridView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        vGrid.setAdapter(SharedTestAdapters.FixedRows.stable(18, 90, 90));
        final MediaForecastSubscription vSub = vGrid.observeUpcomingMedia(noopMedia);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, vGrid, 270, 300);
        vGrid.scrollToPositionWithOffset(7, -15);
        ParchmentViewTestFixtures.layoutExactly(vGrid, 270, 300);
        vSub.close();

        final GridView<BaseAdapter> hGrid =
                new GridView<>(mActivity, Orientation.horizontal, SnapPosition.start);
        hGrid.setAdapter(SharedTestAdapters.FixedRows.stable(18, 90, 90));
        final MediaForecastSubscription hSub = hGrid.observeUpcomingMedia(noopMedia);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, hGrid, 300, 270);
        hGrid.scrollToPositionWithOffset(4, -10);
        ParchmentViewTestFixtures.layoutExactly(hGrid, 300, 270);
        hSub.close();

        // 3. HorizontalListView inside HorizontalScrollView -> hits ChildTouchGestureListener
        // L555-568!
        final HorizontalScrollView hsv = new HorizontalScrollView(mActivity);
        final FrameLayout wide = new FrameLayout(mActivity);
        final SharedTestViews.HorizontalListView nestedH =
                new SharedTestViews.HorizontalListView(mActivity);
        nestedH.setAdapter(SharedTestAdapters.FixedRows.stable(10, 120, 120));
        wide.addView(nestedH, new FrameLayout.LayoutParams(300, 120));
        final View filler = new View(mActivity);
        wide.addView(filler, new FrameLayout.LayoutParams(900, 120));
        hsv.addView(wide, new FrameLayout.LayoutParams(900, 120));
        mRoot.removeAllViews();
        mRoot.addView(hsv, new FrameLayout.LayoutParams(300, 120));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 300, 120);

        final MotionEvent down =
                MotionEvent.obtain(100, 100, MotionEvent.ACTION_DOWN, 150f, 60f, 0);
        final MotionEvent move = MotionEvent.obtain(100, 116, MotionEvent.ACTION_MOVE, 90f, 60f, 0);
        final MotionEvent up = MotionEvent.obtain(100, 132, MotionEvent.ACTION_UP, 90f, 60f, 0);
        nestedH.dispatchTouchEvent(down);
        nestedH.dispatchTouchEvent(move);
        nestedH.dispatchTouchEvent(up);
        down.recycle();
        move.recycle();
        up.recycle();
    }

    @Test
    public void passiveParallaxSubscribersWrapResizeAndCheckedItemsShiftNavigationCovered() {
        // 1. ParallaxView with WorkingRangeListener on bg + wrapping/circular bg + resizing passive
        // row!
        final ParallaxView stage = new ParallaxView(mActivity);
        final CircularVerticalList bg = new CircularVerticalList(mActivity);
        final ResizingRows bgRows = new ResizingRows(6);
        bg.setBackgroundColor(Color.BLACK);
        bg.setAdapter(bgRows);
        bg.setItemPrefetchCount(2);
        final AtomicInteger wrEvents = new AtomicInteger();
        final WorkingRangeSubscription sub =
                bg.observeWorkingRange((view, snapshot) -> wrEvents.incrementAndGet());

        final SharedTestViews.VerticalListView<BaseAdapter> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        fg.setAdapter(new SharedTestAdapters.FixedExtentRows(6, 200, 420));
        stage.addView(bg);
        stage.addView(fg);
        stage.setOptions(
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build());
        ParchmentViewTestFixtures.mountAndLayout(mRoot, stage, 200, 300);

        // Scroll & fling foreground so PassiveParallaxPrefetcher hits hasSubscribers (L112, L197) &
        // wrap (L564-574)!
        final AbstractAdapterView<?, ?> fgHost = fg;
        fgHost.scrollForInput(-180);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        bgRows.mGrow =
                true; // next measure grows passive child -> hits PassiveSceneReconciler RESIZED
        // loop (L259-287)!
        fgHost.mAdapterViewInitializer.getChildTouchListener().fling(0f, -3200f, false);
        fg.advanceSettlingFrame(16_666_667L);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        fg.advanceSettlingFrame(16_666_667L);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);

        // Hide foreground -> exercises ParallaxStage.placeBackground / project clearScene with
        // subscribers (L589)!
        fg.setVisibility(View.INVISIBLE);
        stage.project();
        fg.setVisibility(View.VISIBLE);
        stage.project();
        sub.close();
        assertTrue(wrEvents.get() >= 1);

        // 2. CheckedItems: Shift+Arrow range select (repeatCount=0 & repeatCount>0) +
        // LongIntTable.copyFrom non-empty!
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(8, 200, 100).withFocusable(true));
        list.setMultiSelectEnabled(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 320);

        final View first = list.getChildAt(0);
        first.requestFocus();
        // Shift + DPAD_DOWN (repeatCount=0 toggles anchor, moves focus, checks target;
        // repeatCount=1 extends without re-toggling!)
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                0,
                                KeyEvent.META_SHIFT_ON)));
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                1,
                                KeyEvent.META_SHIFT_ON)));
        assertTrue(((AbstractAdapterView<?, ?>) list).mCheckedItems.checked(0));
        assertTrue(((AbstractAdapterView<?, ?>) list).mCheckedItems.checked(1));

        // Non-empty LongIntTable.putAll (CheckedItems L770)!
        final CheckedItems.LongIntTable src = new CheckedItems.LongIntTable(4);
        src.put(10L, 1);
        src.put(20L, 2);
        final CheckedItems.LongIntTable dst = new CheckedItems.LongIntTable(4);
        dst.putAll(src);
        assertEquals(2, dst.size());
        assertFalse(dst.isEmpty());
    }

    private static final class VariableExtentRows extends BaseAdapter
            implements ItemExtentProvider {
        private final int mCount;

        VariableExtentRows(final int count) {
            mCount = count;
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
        public int getItemExtent(
                final int position, final ViewGroup parent, final boolean isVertical) {
            return 80 + (position % 3) * 40;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final View v = cv != null ? cv : new View(parent.getContext());
            v.setLayoutParams(new ViewGroup.LayoutParams(200, 80 + (position % 3) * 40));
            return v;
        }
    }

    private static final class ResizingRows extends BaseAdapter {
        private final int mCount;
        boolean mGrow;

        ResizingRows(final int count) {
            mCount = count;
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
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final int h = mGrow ? 380 : 320;
            final View v = cv != null ? cv : new View(parent.getContext());
            v.setLayoutParams(new ViewGroup.LayoutParams(200, h));
            return v;
        }
    }

    private static final class CircularVerticalList
            extends SharedTestViews.VerticalListView<BaseAdapter> {
        CircularVerticalList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final android.util.AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final mobi.parchment.widget.adapterview.listview.ListLayoutManager layout =
                    new mobi.parchment.widget.adapterview.listview.ListLayoutManager(
                            this, this, recycler, attrs);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }
}
