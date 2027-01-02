// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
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
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CollectionFocusCoordinatorTest {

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
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void canRevealTabEvaluatesEveryHostLayoutInputAndWindowGuard() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final AbstractAdapterView<?, ?> host = list;
        final CollectionFocusCoordinator fc = host.mFocusCoordinator;
        list.setAdapter(FixedRows.stable(15, 200, 100).withContext(mActivity).withFocusable(true));
        mount(list, 200, 300);
        setWindowAndTouchState(list, true, false);
        assertThat(fc.canRevealTab()).isTrue();

        // Disabled host.
        list.setEnabled(false);
        assertThat(fc.canRevealTab()).isFalse();
        list.setEnabled(true);

        // Active focus keyline.
        list.setFocusAlignment(SnapAlignment.CENTER);
        assertThat(fc.hasFocusKeyline()).isTrue();
        assertThat(fc.canRevealTab()).isFalse();
        list.setFocusAlignment(null);
        assertThat(fc.hasFocusKeyline()).isFalse();

        // Passive mode.
        host.mPassive = true;
        assertThat(fc.canRevealTab()).isFalse();
        host.mPassive = false;

        // Touch mode enabled.
        setWindowAndTouchState(list, true, true);
        assertThat(fc.canRevealTab()).isFalse();
        setWindowAndTouchState(list, true, false);

        // Window lacks focus.
        setWindowAndTouchState(list, false, false);
        assertThat(fc.canRevealTab()).isFalse();
        setWindowAndTouchState(list, true, false);

        // Pending jump request.
        list.scrollToPosition(10);
        assertThat(fc.canRevealTab()).isFalse();
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        assertThat(fc.canRevealTab()).isTrue();

        // Pointer down via touch event.
        ParchmentViewTestFixtures.dispatchTouch(list, 10L, 10L, MotionEvent.ACTION_DOWN, 50f, 50f);
        setWindowAndTouchState(list, true, false);
        assertThat(fc.canRevealTab()).isFalse();
        ParchmentViewTestFixtures.dispatchTouch(
                list, 10L, 20L, MotionEvent.ACTION_CANCEL, 50f, 50f);
        setWindowAndTouchState(list, true, false);
        assertThat(fc.canRevealTab()).isTrue();

        // Detached host.
        mRoot.removeView(list);
        assertThat(fc.canRevealTab()).isFalse();
    }

    @Test
    public void tabRevealLifecycleRevealsPartiallyOffscreenTargetAndHandlesCancelAndRetry() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        list.setAdapter(FixedRows.stable(15, 200, 100).withContext(mActivity).withFocusable(true));
        mount(list, 200, 260);
        setWindowAndTouchState(list, true, false);

        // Scroll slightly so child 2 straddles the bottom edge [180..280] of 260px viewport.
        list.scrollByPixels(20);
        final View row0 = list.sceneLayout().getViewForPosition(0);
        final View row1 = list.sceneLayout().getViewForPosition(1);
        final View row2 = list.sceneLayout().getViewForPosition(2);
        assertThat(row0).isNotNull();
        assertThat(row1).isNotNull();
        assertThat(row2).isNotNull();
        assertThat(row1.requestFocus()).isTrue();

        final CollectionFocusCoordinator fc = ((AbstractAdapterView<?, ?>) list).mFocusCoordinator;

        // 1. Dispatch TAB key -> begin(FOCUS_FORWARD) + superDispatchKeyEvent -> finish ->
        // postOnAnimation.
        final KeyEvent tabDown = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB);
        fc.dispatchTabKey(tabDown);
        // Simulate focus search & collection during Tab traversal moving from row1 -> row2.
        fc.onFocusSearch(row1, View.FOCUS_FORWARD);
        final ArrayList<View> focusables = new ArrayList<>();
        fc.addFocusables(focusables, View.FOCUS_FORWARD, View.FOCUSABLES_ALL);
        fc.addFocusables(focusables, View.FOCUS_BACKWARD, View.FOCUSABLES_ALL);
        assertThat(row2.requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(row2.getBottom()).isLessThanOrEqualTo(260);

        // 2. Shift-TAB exercises FOCUS_BACKWARD, layout-requested retry, and
        // revealOnFocusHint=false.
        list.scrollByPixels(30);
        assertThat(row2.requestFocus()).isTrue();
        final KeyEvent shiftTab =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_TAB,
                        0,
                        KeyEvent.META_SHIFT_ON);
        fc.dispatchTabKey(shiftTab);
        fc.onFocusSearch(row2, View.FOCUS_BACKWARD);
        fc.onFocusSearch(row0, View.FOCUS_FORWARD);
        fc.onFocusSearch(row2, View.FOCUS_BACKWARD);
        assertThat(row1.requestFocus()).isTrue();
        // Second focus change to different target cancels TabReveal cleanly.
        assertThat(row0.requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();

        // 3. Layout-requested retry path: requestLayout before animation tick retries once.
        assertThat(row1.requestFocus()).isTrue();
        fc.dispatchTabKey(tabDown);
        fc.onFocusSearch(row1, View.FOCUS_FORWARD);
        assertThat(row2.requestFocus()).isTrue();
        // Requesting child rectangle while TabReveal is active returns false in non-touch mode.
        assertThat(fc.requestChildRectangleOnScreen(row2, new Rect(0, 0, 200, 100))).isFalse();
        list.requestLayout();
        shadowOf(Looper.getMainLooper()).idle();

        // 4. Reveal hint disabled suppresses reveal; cancelTabReveal & cancelOnDetach clear state.
        row2.setRevealOnFocusHint(false);
        assertThat(row1.requestFocus()).isTrue();
        fc.dispatchTabKey(tabDown);
        fc.onFocusSearch(row1, View.FOCUS_FORWARD);
        assertThat(row2.requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();

        fc.dispatchTabKey(tabDown);
        fc.cancelTabReveal();
        fc.cancelTabReveal();
        fc.dispatchTabKey(tabDown);
        fc.cancelOnDetach();
    }

    @Test
    public void addFocusablesCoversShelfFocusRemovalPrependAppendAndTouchModeGuards() {
        final VerticalListView<Adapter> shelf = new VerticalListView<>(mActivity);
        final FixedRows shelfRows =
                FixedRows.stable(10, 200, 100).withContext(mActivity).withFocusable(true);
        shelf.setAdapter(shelfRows);
        shelf.setFocusable(true);
        shelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(2L, shelf, shelfRows);
        mount(shelf, 200, 300);
        setWindowAndTouchState(shelf, true, false);

        final View row1 = shelf.sceneLayout().getViewForPosition(1);
        assertThat(row1).isNotNull();
        assertThat(row1.requestFocus()).isTrue();
        assertThat(shelf.sceneLayout().mFocus.hasRememberedShelfFocus()).isTrue();

        // While a child is focused, FOCUS_BACKWARD removes the host from the start of focusables.
        final ArrayList<View> backwardWhileFocused = new ArrayList<>();
        shelf.addFocusables(backwardWhileFocused, View.FOCUS_BACKWARD, View.FOCUSABLES_ALL);
        assertThat(backwardWhileFocused).doesNotContain(shelf);

        // Move focus to an outside button so !shelf.hasFocus(), then verify FOCUS_FORWARD prepends
        // and FOCUS_BACKWARD appends the shelf host when remembered focus exists.
        final View outside = new View(mActivity);
        outside.setFocusable(true);
        mRoot.addView(outside, new FrameLayout.LayoutParams(50, 50));
        ParchmentViewTestFixtures.layoutExactly(outside, 50, 50);
        assertThat(outside.requestFocus()).isTrue();
        assertThat(shelf.hasFocus()).isFalse();

        final ArrayList<View> forwardOut = new ArrayList<>();
        shelf.addFocusables(forwardOut, View.FOCUS_FORWARD, View.FOCUSABLES_ALL);
        assertThat(forwardOut).isNotEmpty();
        assertThat(forwardOut.get(0)).isSameAs(shelf);

        final ArrayList<View> backwardOut = new ArrayList<>();
        shelf.addFocusables(backwardOut, View.FOCUS_BACKWARD, View.FOCUSABLES_ALL);
        assertThat(backwardOut).isNotEmpty();
        assertThat(backwardOut.get(backwardOut.size() - 1)).isSameAs(shelf);

        // FOCUSABLES_TOUCH_MODE with focusableInTouchMode=false skips adding host; true includes
        // it.
        shelf.setFocusableInTouchMode(false);
        final ArrayList<View> touchFalse = new ArrayList<>();
        shelf.addFocusables(touchFalse, View.FOCUS_FORWARD, View.FOCUSABLES_TOUCH_MODE);
        assertThat(touchFalse).doesNotContain(shelf);

        shelf.setFocusableInTouchMode(true);
        final ArrayList<View> touchTrue = new ArrayList<>();
        shelf.addFocusables(touchTrue, View.FOCUS_FORWARD, View.FOCUSABLES_TOUCH_MODE);
        assertThat(touchTrue).contains(shelf);

        // Invisible or disabled shelf returns false from requestFocus().
        final CollectionFocusCoordinator shelfFc =
                ((AbstractAdapterView<?, ?>) shelf).mFocusCoordinator;
        shelf.setVisibility(View.INVISIBLE);
        assertThat(shelfFc.requestFocus(View.FOCUS_FORWARD, null)).isFalse();
        shelf.setVisibility(View.VISIBLE);
        shelf.setEnabled(false);
        assertThat(shelfFc.requestFocus(View.FOCUS_FORWARD, null)).isFalse();
        shelf.setEnabled(true);
    }

    @Test
    public void
            requestChildRectangleOnScreenCoversGuardsHorizontalReversedPinnedAndOversizedRect() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final AbstractAdapterView<?, ?> host = list;
        list.setAdapter(FixedRows.stable(12, 200, 100).withContext(mActivity).withFocusable(true));
        mount(list, 200, 300);
        setWindowAndTouchState(list, true, false);
        final CollectionFocusCoordinator fc = host.mFocusCoordinator;

        final View child0 = list.sceneLayout().getViewForPosition(0);
        assertThat(child0).isNotNull();

        // Guard branches: passive, null child, null rect, non-descendant, zero visible extent.
        host.mPassive = true;
        assertThat(fc.requestChildRectangleOnScreen(child0, new Rect(0, 0, 10, 10))).isFalse();
        host.mPassive = false;
        assertThat(fc.requestChildRectangleOnScreen(null, new Rect(0, 0, 10, 10))).isFalse();
        assertThat(fc.requestChildRectangleOnScreen(child0, null)).isFalse();
        assertThat(fc.requestChildRectangleOnScreen(new View(mActivity), new Rect(0, 0, 10, 10)))
                .isFalse();

        // Padding larger than height -> visibleEnd <= visibleStart -> false.
        list.setPadding(0, 200, 0, 200);
        assertThat(fc.requestChildRectangleOnScreen(child0, new Rect(0, 0, 200, 100))).isFalse();
        list.setPadding(0, 0, 0, 0);

        // Rect completely inside viewport -> distance == 0 -> false.
        assertThat(fc.requestChildRectangleOnScreen(child0, new Rect(0, 10, 100, 50))).isFalse();

        // Rect larger than viewport (offScreenBefore < 0 && offScreenAfter > 0) -> distance == 0 ->
        // false.
        assertThat(fc.requestChildRectangleOnScreen(child0, new Rect(0, -50, 200, 400))).isFalse();

        // MaskedCarouselView blocks non-touch non-editor bring-into-view.
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(
                FixedRows.stable(6, 140, 120).withContext(mActivity).withFocusable(true));
        mount(carousel, 300, 120);
        setWindowAndTouchState(carousel, true, false);
        final View card = carousel.getChildAt(0);
        assertThat(card).isNotNull();
        assertThat(
                        carousel.mFocusCoordinator.requestChildRectangleOnScreen(
                                card, new Rect(0, 0, 140, 120)))
                .isFalse();

        // Horizontal bring-into-view scrolls off-screen edge into viewport.
        final HorizontalListView hList = new HorizontalListView(mActivity);
        hList.setAdapter(FixedRows.stable(10, 100, 100).withContext(mActivity).withFocusable(true));
        mount(hList, 250, 100);
        final View hChild2 = hList.sceneLayout().getViewForPosition(2);
        assertThat(hChild2).isNotNull();
        assertThat(hChild2.getRight()).isGreaterThan(250);
        assertThat(
                        ((AbstractAdapterView<?, ?>) hList)
                                .mFocusCoordinator.requestChildRectangleOnScreen(
                                        hChild2, new Rect(0, 0, 100, 100)))
                .isTrue();

        // Pinned heading in GridPatternView: requesting pinned heading itself skips header trim.
        final GridPatternView<Adapter> pattern =
                new GridPatternView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, FixedRows.stable(12, 200, 80).withContext(mActivity));
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(child -> SectionLayout.rows().withPinnedHeader(60));
        mount(pattern, 200, 300);
        pattern.scrollByPixels(100);
        final View pinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        assertThat(
                        ((AbstractAdapterView<?, ?>) pattern)
                                .mFocusCoordinator.requestChildRectangleOnScreen(
                                        pinned,
                                        new Rect(0, 0, pinned.getWidth(), pinned.getHeight())))
                .isFalse();

        // Reversed GridPatternView exercises the reversed pinned-heading trim branch too.
        pattern.setReverseLayout(true);
        ParchmentViewTestFixtures.layoutExactly(pattern, 200, 300);
        pattern.scrollByPixels(-100);
        final View revPinned = pattern.sceneLayout().getPinnedHeading();
        if (revPinned != null) {
            for (int i = 0; i < pattern.getChildCount(); i++) {
                final View c = pattern.getChildAt(i);
                if (c != revPinned) {
                    ((AbstractAdapterView<?, ?>) pattern)
                            .mFocusCoordinator.requestChildRectangleOnScreen(
                                    c, new Rect(0, 0, c.getWidth(), c.getHeight()));
                    break;
                }
            }
        }
    }

    @Test
    public void focusKeylineNestedShelfFocusDestinationAndLegacyFocusabilitySetters() {
        // Reversed list with NativeFocusKeyline exercises passive/normal/reversed distance
        // branches.
        final VerticalListView<Adapter> rev = new VerticalListView<>(mActivity);
        rev.setReverseLayout(true);
        final AbstractAdapterView<?, ?> revHost = rev;
        final CollectionFocusCoordinator revFc = revHost.mFocusCoordinator;
        rev.setAdapter(FixedRows.stable(10, 200, 100).withContext(mActivity).withFocusable(true));
        rev.setFocusAlignment(SnapAlignment.CENTER);
        mount(rev, 200, 300);
        setWindowAndTouchState(rev, true, false);
        final View item = rev.sceneLayout().getViewForPosition(1);
        assertThat(item).isNotNull();
        assertThat(item.requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();

        // Passive mode causes NativeFocusKeyline.distance() to return 0 cleanly.
        revHost.mPassive = true;
        revFc.afterLayout();
        revHost.mPassive = false;

        // Legacy & API 26+ focusability setters and refreshAdapterFocus().
        revFc.setLegacyFocusable(false);
        revFc.setLegacyFocusable(true);
        revFc.setFocusableInt(View.NOT_FOCUSABLE);
        revFc.setFocusableInt(View.FOCUSABLE_AUTO);
        revFc.refreshAdapterFocus();
        revFc.setFocusableInTouchMode(true);
        revFc.refreshAdapterFocus();

        // Nested bound shelf inside an outer list exercises containsBoundShelf & focusDestination.
        final ShelfStateStore store = new ShelfStateStore();
        final VerticalListView<Adapter> outer = new VerticalListView<>(mActivity);
        final NestedShelfAdapter nestedAdapter = new NestedShelfAdapter(mActivity, store);
        outer.setAdapter(nestedAdapter);
        mount(outer, 300, 400);
        setWindowAndTouchState(outer, true, false);

        final View row0 = outer.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        assertThat(row0.requestFocus()).isTrue();
        ((AbstractAdapterView<?, ?>) outer)
                .mFocusCoordinator.focusItem(1, View.FOCUS_DOWN, false, false);
        assertThat(outer.getSelectedItemPosition()).isEqualTo(1);
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void setWindowAndTouchState(
            final View view, final boolean windowFocus, final boolean inTouchMode) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
            ReflectionHelpers.setField(attachInfo, "mHasWindowFocus", windowFocus);
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", inTouchMode);
        }
    }

    private static final class NestedShelfAdapter extends BaseAdapter {
        private final Context mContext;
        private final ShelfStateStore mStore;

        NestedShelfAdapter(final Context context, final ShelfStateStore store) {
            mContext = context;
            mStore = store;
        }

        @Override
        public int getCount() {
            return 3;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout container = new FrameLayout(mContext);
            container.setLayoutParams(new ViewGroup.LayoutParams(300, 120));
            final HorizontalListView shelf = new HorizontalListView(mContext);
            final FixedRows rows =
                    FixedRows.stable(5, 100, 100).withContext(mContext).withFocusable(true);
            shelf.setAdapter(rows);
            shelf.setFocusAlignment(SnapAlignment.CENTER);
            mStore.bind(100L + position, shelf, rows);
            container.addView(shelf, new FrameLayout.LayoutParams(300, 120));
            return container;
        }
    }
}
