// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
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
public class TabFocusShelfStoreNestedDragAndHostPortTest {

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
    public void listTabFocusShelfStateStoreAndCollectionHostPortBranchesCovered() {
        // 1. ListTabFocus: FOCUS_AFTER_DESCENDANTS, INVISIBLE, remembered stop,
        // FOCUS_BACKWARD/FORWARD, vertical & horizontal revealDistance!
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 100).withFocusable(true));
        list.setFocusable(true);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final ListTabFocus tab = new ListTabFocus(list);
        final ArrayList<View> stops = new ArrayList<>();
        stops.add(list);
        final View row0 = list.getChildAt(0);
        final View row1 = list.getChildAt(1);
        row0.setAlpha(0f); // visually hidden child filtered out!
        stops.add(row0);
        stops.add(row1);
        tab.filter(stops, 0, View.FOCUSABLES_ALL);
        assertFalse(stops.contains(row0));
        row0.setAlpha(1f);

        list.setVisibility(View.INVISIBLE);
        final ArrayList<View> hiddenStops = new ArrayList<>();
        hiddenStops.add(list);
        tab.filter(hiddenStops, 0, View.FOCUSABLES_ALL);
        list.setVisibility(View.VISIBLE);

        // Request with remembered stop + backward & forward traversal + vertical & horizontal
        // revealDistance!
        tab.request(list, row1, View.FOCUS_FORWARD, null);
        tab.request(list, null, View.FOCUS_BACKWARD, null);
        tab.revealDistance(row0, true);
        tab.revealDistance(row1, false);
        tab.revealDistance(new View(mActivity), true); // non-intersecting -> 0

        // 2. ShelfStateStore: remove focused key not in mEntries (L218 cb=0!), LRU eviction,
        // saveState/restoreState, idempotent rebind!
        final ShelfStateStore store = new ShelfStateStore(2);
        final SharedTestViews.HorizontalListView shelfA =
                new SharedTestViews.HorizontalListView(mActivity);
        final SharedTestViews.HorizontalListView shelfB =
                new SharedTestViews.HorizontalListView(mActivity);
        final BaseAdapter adA =
                SharedTestAdapters.FixedRows.stable(6, 100, 100).withFocusable(true);
        final BaseAdapter adB =
                SharedTestAdapters.FixedRows.stable(6, 100, 100).withFocusable(true);
        final BaseAdapter adC =
                SharedTestAdapters.FixedRows.stable(6, 100, 100).withFocusable(true);
        mRoot.addView(shelfA, new FrameLayout.LayoutParams(250, 100));
        mRoot.addView(shelfB, new FrameLayout.LayoutParams(250, 100));
        store.bind(1L, shelfA, adA);
        store.bind(1L, shelfA, adA); // idempotent same key+shelf+adapter!
        ParchmentViewTestFixtures.layoutExactly(shelfA, 250, 100);
        if (shelfA.getChildCount() > 0) shelfA.getChildAt(0).requestFocus();

        store.bind(2L, shelfB, adB);
        ParchmentViewTestFixtures.layoutExactly(shelfB, 250, 100);
        store.bind(3L, shelfB, adC); // triggers LRU cap (maxSavedEntries=2)!
        final Bundle saved = store.saveState();
        assertNotNull(saved);
        store.forget(999L); // missing key
        store.forget(1L); // removes focused entry
        store.forget(1L); // already removed
        final ShelfStateStore restored = new ShelfStateStore(2);
        restored.restoreState(saved);
        restored.bind(2L, shelfB, adB);

        // 3. CollectionHostPort: setHostPreviewScale / clearHostPreviewScale with custom
        // pivotX/pivotY (L76 & L79 cb=0!)!
        final AbstractAdapterView<?, ?> host = list;
        final CollectionHostPort port = new CollectionHostPort(host);
        host.setPivotX(15f);
        host.setPivotY(25f);
        port.setHostPreviewScale(0.9f, 40f, 60f);
        port.clearHostPreviewScale();
        assertEquals(15f, host.getPivotX(), 0.01f);
        assertEquals(25f, host.getPivotY(), 0.01f);
        port.isUserActivelyScrolling();
        port.isBoundShelf();
        port.isInCollectionLayoutPass();
    }

    @Test
    public void nestedDragMaskedCarouselViewAndMediaForecastSubscriptionBranchesCovered() {
        // 1. NestedDrag: horizontal & vertical nested scrolling with parent consuming partial delta
        // & setting window offset!
        final ConsumingNestedParent nestedParent = new ConsumingNestedParent(mActivity);
        final SharedTestViews.VerticalListView<BaseAdapter> vChild =
                new SharedTestViews.VerticalListView<>(mActivity);
        vChild.setAdapter(SharedTestAdapters.FixedRows.stable(10, 200, 100));
        vChild.setNestedScrollingEnabled(true);
        nestedParent.addView(vChild, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, nestedParent, 200, 300);

        final AbstractAdapterView<?, ?> vHost = vChild;
        final NestedDrag vDrag = new NestedDrag(vHost, true);
        vDrag.start();
        assertTrue(vDrag.hasNestedParent());
        assertFalse(vDrag.hasFlingConnection());
        final MotionEvent down =
                MotionEvent.obtain(100, 100, MotionEvent.ACTION_DOWN, 100f, 200f, 0);
        final MotionEvent move =
                MotionEvent.obtain(100, 116, MotionEvent.ACTION_MOVE, 100f, 120f, 0);
        final MotionEvent up = MotionEvent.obtain(100, 132, MotionEvent.ACTION_UP, 100f, 120f, 0);
        vDrag.observe(vHost.mAdapterViewInitializer, down);
        vDrag.observe(vHost.mAdapterViewInitializer, move);
        assertFalse(vDrag.isObserving(up));
        vDrag.afterPreScroll(40);
        vDrag.applyDrag(20, true);
        assertTrue(vDrag.wasParentConsumedThisGesture());
        vDrag.startFling();
        vDrag.completeFling();
        vDrag.stopFling();
        vDrag.resetGestureState();
        down.recycle();
        move.recycle();
        up.recycle();

        // Horizontal NestedDrag covers !vertical axis routing (L145-148)!
        final SharedTestViews.HorizontalListView hChild =
                new SharedTestViews.HorizontalListView(mActivity);
        hChild.setAdapter(SharedTestAdapters.FixedRows.stable(10, 120, 200));
        hChild.setNestedScrollingEnabled(true);
        nestedParent.removeAllViews();
        nestedParent.addView(hChild, new FrameLayout.LayoutParams(300, 200));
        ParchmentViewTestFixtures.layoutExactly(nestedParent, 300, 200);
        final NestedDrag hDrag = new NestedDrag((AbstractAdapterView<?, ?>) hChild, false);
        hDrag.start();
        hDrag.afterPreScroll(30);
        hDrag.applyDrag(15, true);
        hDrag.startFling();
        hDrag.stopFling();

        // 2. MaskedCarouselView: getItemMaskParallaxFactor (L179 cb=0!), focalOffset,
        // readIndicatorPageState, getAutoPlayStopCount!
        final MaskedCarouselView<BaseAdapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 160));
        carousel.setItemMaskParallaxFactor(0.4f);
        assertEquals(0.4f, carousel.getItemMaskParallaxFactor(), 0.001f);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, carousel, 360, 200);
        carousel.focalOffsetForPosition(2);
        final int[] countAndPage = new int[2];
        final float[] frac = new float[1];
        carousel.readIndicatorPageState(countAndPage, frac);
        assertTrue(carousel.getAutoPlayStopCount() > 0);
        carousel.setVertical(false); // same orientation -> no-op branch

        // 3. MediaForecastSubscription: detach/reattach to new parent + double close!
        final MediaForecastSubscription sub =
                vChild.observeUpcomingMedia(
                        new OnUpcomingMediaListener() {
                            @Override
                            public void onMediaRequested(final MediaTarget target) {}

                            @Override
                            public void onMediaCancelled(final MediaTarget target) {}
                        });
        mRoot.removeAllViews();
        mRoot.addView(vChild, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        sub.close();
        sub.close();
    }

    private static final class ConsumingNestedParent extends FrameLayout {
        ConsumingNestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            return true;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            consumed[0] = dx / 2;
            consumed[1] = dy / 2;
        }

        @Override
        public boolean onNestedPreFling(
                final View target, final float velocityX, final float velocityY) {
            return false;
        }

        @Override
        public boolean onNestedFling(
                final View target,
                final float velocityX,
                final float velocityY,
                final boolean consumed) {
            return true;
        }
    }
}
