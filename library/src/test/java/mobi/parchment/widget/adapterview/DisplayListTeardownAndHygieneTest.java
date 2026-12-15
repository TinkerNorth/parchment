// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class DisplayListTeardownAndHygieneTest {

    private static final int CARD_CHILD_ID = 0x2080a01;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void pureOffsetFramesEmitZeroParentInvalidatesAcrossAllCollections() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_vertical_list);
        list.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mountAndLayout(list, 300, 300);
        assertPureOffsetSkipsParentInvalidate(list, list.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(list, list.mCounters, -80);
        mRoot.removeView(list);

        final CountingGridView grid = inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        grid.setAdapter(new LifecycleAdapter(40, 48, 48, null));
        mountAndLayout(grid, 192, 96);
        host(grid).scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(grid, grid.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(grid, grid.mCounters, -60);
        mRoot.removeView(grid);

        final CountingGridPatternView pattern = inflateFromHygiene(R.id.hygiene_carousel);
        pattern.addGridPatternGroupDefinition(carouselPattern());
        pattern.setAdapter(new LifecycleAdapter(60, 0, 0, null));
        mountAndLayout(pattern, 192, 128);
        host(pattern).scrollForInput(-8);
        assertPureOffsetSkipsParentInvalidate(pattern, pattern.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(pattern, pattern.mCounters, -120);
        mRoot.removeView(pattern);

        final CountingMasonryGridView masonry = new CountingMasonryGridView(mActivity);
        masonry.setAdapter(new LifecycleAdapter(40, 100, 100, null));
        mountAndLayout(masonry, 200, 200);
        host(masonry).scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(masonry, masonry.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(masonry, masonry.mCounters, -120);
        mRoot.removeView(masonry);

        final CountingJustifiedGridView justified = new CountingJustifiedGridView(mActivity);
        justified.setTargetRowHeight(80);
        justified.setAdapter(new LifecycleAdapter(40, 80, 80, null));
        mountAndLayout(justified, 200, 200);
        host(justified).scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(justified, justified.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(justified, justified.mCounters, -120);
        mRoot.removeView(justified);

        final CountingMaskedCarouselView carousel = new CountingMaskedCarouselView(mActivity);
        carousel.setPreferredCardWidth(180);
        carousel.setAdapter(new LifecycleAdapter(20, 180, 160, null));
        mountAndLayout(carousel, 320, 160);
        carousel.scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(carousel, carousel.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(carousel, carousel.mCounters, -320);
        mRoot.removeView(carousel);
    }

    @Test
    public void parentInvalidateStillFiresForDividerEdgeEffectDropTargetAndScrollbars() {
        final CountingListView dividerList = inflateFromHygiene(R.id.hygiene_divider_list);
        dividerList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mountAndLayout(dividerList, 300, 300);
        dividerList.mCounters.reset();
        host(dividerList).scrollForInput(-4);
        assertThat(childMutationCount(dividerList.mCounters)).isZero();
        assertThat(dividerList.mCounters.mInvalidates).isPositive();
        mRoot.removeView(dividerList);

        final CountingListView edgeList = inflateFromHygiene(R.id.hygiene_vertical_list);
        edgeList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        edgeList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        edgeList.setEdgeEffectFactory((host, gravity) -> new UnfinishedEdgeEffect(mActivity));
        mountAndLayout(edgeList, 300, 300);
        host(edgeList).edges().pull(-16, null);
        edgeList.mCounters.reset();
        host(edgeList).scrollForInput(-4);
        assertThat(childMutationCount(edgeList.mCounters)).isZero();
        assertThat(edgeList.mCounters.mInvalidates).isPositive();
        host(edgeList).edges().finish();
        assertPureOffsetSkipsParentInvalidate(edgeList, edgeList.mCounters, -4);
        mRoot.removeView(edgeList);

        final CountingListView gestureList = inflateFromHygiene(R.id.hygiene_vertical_list);
        gestureList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        gestureList.setOnItemGestureListener(new DragOnlyGestureListener());
        mountAndLayout(gestureList, 300, 300);
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(gestureList, downTime, MotionEvent.ACTION_DOWN, 100f, 32f);
        assertThat(gestureList.onLongClick(gestureList.getChildAt(0))).isTrue();
        dispatchTouch(gestureList, downTime, MotionEvent.ACTION_MOVE, 100f, 160f);
        gestureList.mCounters.reset();
        host(gestureList).scrollForInput(-4);
        assertThat(childMutationCount(gestureList.mCounters)).isZero();
        assertThat(gestureList.mCounters.mInvalidates).isPositive();
        dispatchTouch(gestureList, downTime, MotionEvent.ACTION_CANCEL, 100f, 160f);
        mRoot.removeView(gestureList);

        final CountingListView scrollbarList = inflateFromHygiene(R.id.hygiene_vertical_list);
        scrollbarList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mountAndLayout(scrollbarList, 300, 300);
        scrollbarList.setVerticalScrollBarEnabled(true);
        scrollbarList.setScrollbarFadingEnabled(true);
        scrollbarList.mCounters.reset();
        scrollbarList.mPostInvalidates = 0;
        host(scrollbarList).scrollForInput(-4);
        assertThat(childMutationCount(scrollbarList.mCounters)).isZero();
        assertThat(scrollbarList.mCounters.mInvalidates + scrollbarList.mPostInvalidates)
                .isPositive();

        scrollbarList.setScrollbarFadingEnabled(false);
        scrollbarList.mCounters.reset();
        scrollbarList.mPostInvalidates = 0;
        host(scrollbarList).scrollForInput(-4);
        assertThat(childMutationCount(scrollbarList.mCounters)).isZero();
        assertThat(scrollbarList.mCounters.mInvalidates).isPositive();

        scrollbarList.setVerticalScrollBarEnabled(false);
        scrollbarList.mPostInvalidates = 0;
        assertPureOffsetSkipsParentInvalidate(scrollbarList, scrollbarList.mCounters, -4);
        assertThat(scrollbarList.mPostInvalidates).isZero();
        mRoot.removeView(scrollbarList);
    }

    @Test
    public void sectionDecorationHooksAndVisibleDecorationsDriveSelectiveParentInvalidate() {
        final HookedDecorationListView hooked = new HookedDecorationListView(mActivity);
        hooked.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mountAndLayout(hooked, 300, 300);

        hooked.mHasVisibleDecoration = true;
        hooked.mCounters.reset();
        host(hooked).scrollForInput(-4);
        assertThat(childMutationCount(hooked.mCounters)).isZero();
        assertThat(hooked.mCounters.mInvalidates).isOne();

        hooked.mHasVisibleDecoration = false;
        hooked.mPendingExitRedraw = true;
        hooked.mCounters.reset();
        host(hooked).scrollForInput(-4);
        assertThat(childMutationCount(hooked.mCounters)).isZero();
        assertThat(hooked.mCounters.mInvalidates).isOne();
        assertThat(hooked.mPendingExitRedraw).isFalse();

        assertPureOffsetSkipsParentInvalidate(hooked, hooked.mCounters, -4);
        mRoot.removeView(hooked);

        final CountingGridPatternView decorated =
                inflateFromHygiene(R.id.hygiene_section_grid_pattern);
        final SectionAdapter sections = new SectionAdapter(4, false);
        final LifecycleAdapter headerSection = new LifecycleAdapter(2, 0, 0, null);
        final LifecycleAdapter bodySection = new LifecycleAdapter(24, 0, 0, null);
        sections.insertSection(0, headerSection);
        sections.insertSection(1, bodySection);
        final SectionDecoration decoration =
                new SectionDecoration() {
                    @Override
                    public void drawBackground(
                            final Canvas canvas, final SectionDrawBounds bounds) {}
                };
        decorated.setSectionLayoutLookup(child ->
                child == headerSection
                        ? SectionLayout.grid(2).withDecoration(decoration)
                        : SectionLayout.grid(2));
        decorated.setAdapter(sections);
        mountAndLayout(decorated, 200, 240);

        decorated.mCounters.reset();
        host(decorated).scrollForInput(-4);
        assertThat(childMutationCount(decorated.mCounters)).isZero();
        assertThat(decorated.mCounters.mInvalidates).isPositive();

        host(decorated).scrollForInput(-110);
        assertPureOffsetSkipsParentInvalidate(decorated, decorated.mCounters, -4);
        mRoot.removeView(decorated);
    }

    @Test
    public void sameFrameViewportExitReusesWarmViewAndFinalizesUnattachedLeftoversInOrder() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        list.setAdapter(adapter);
        mountAndLayout(list, 200, 100);

        final LifecycleCard card0 = (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        assertThat(card0).isNotNull();
        card0.mEvents.clear();
        card0.mDetaches = 0;
        card0.mAttaches = 0;
        list.mCounters.reset();

        host(list).scrollForInput(-54);

        assertThat(list.sceneLayout().getViewForPosition(5)).isSameAs(card0);
        assertThat(card0.mDetaches).isOne();
        assertThat(card0.mAttaches).isOne();
        assertThat(card0.mAttachedDuringBind).isFalse();
        assertThat(card0.isAttachedToWindow()).isTrue();
        assertThat(card0.mEvents).containsExactly("detached", "unbound", "bind 5");
        assertThat(list.mCounters.mDetachViewFromParents).isZero();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mCounters.mRemoveViewInLayouts).isOne();
        assertThat(list.mCounters.mAddViewInLayouts).isOne();
        mRoot.removeView(list);

        final SharedRowPool rejectingPool = new SharedRowPool(0);
        try {
            final CountingListView leftoverList = inflateFromHygiene(R.id.hygiene_horizontal_list);
            leftoverList.setItemViewCacheSize(0);
            leftoverList.setItemPrefetchEnabled(false);
            final LifecycleAdapter leftoverAdapter =
                    new LifecycleAdapter(7, 60, 100, rejectingPool);
            leftoverList.setAdapter(leftoverAdapter);
            mountAndLayout(leftoverList, 200, 100);
            host(leftoverList).scrollForInput(-160);
            final LifecycleCard exiting =
                    (LifecycleCard) leftoverList.sceneLayout().getViewForPosition(2);
            assertThat(exiting).isNotNull();
            exiting.mEvents.clear();
            exiting.mDetaches = 0;

            host(leftoverList).scrollForInput(-30);

            assertThat(exiting.isAttachedToWindow()).isFalse();
            assertThat(exiting.getParent()).isNull();
            assertThat(exiting.mDetaches).isOne();
            assertThat(exiting.mEvents).containsExactly("detached", "unbound", "released");
            mRoot.removeView(leftoverList);
        } finally {
            rejectingPool.close();
        }
    }

    @Test
    public void rejectedOrThrowingSameFrameDonorDetachesBeforeReleaseWithoutLeakingAttachInfo() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        list.setAdapter(adapter);
        mountAndLayout(list, 200, 100);

        final LifecycleCard rejectedDonor =
                (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        assertThat(rejectedDonor).isNotNull();
        rejectedDonor.mEvents.clear();
        adapter.mRejectConvert = true;

        host(list).scrollForInput(-54);

        assertThat(rejectedDonor.isAttachedToWindow()).isFalse();
        assertThat(rejectedDonor.getParent()).isNull();
        assertThat(rejectedDonor.mEvents).containsExactly("detached", "unbound", "released");
        assertThat(list.sceneLayout().getViewForPosition(5)).isNotSameAs(rejectedDonor);

        adapter.mRejectConvert = false;
        final LifecycleCard throwingDonor =
                (LifecycleCard) list.sceneLayout().getViewForPosition(1);
        assertThat(throwingDonor).isNotNull();
        throwingDonor.mEvents.clear();
        adapter.mThrowOnBind = true;

        assertThatIllegalStateException().isThrownBy(() -> host(list).scrollForInput(-54));

        assertThat(throwingDonor.isAttachedToWindow()).isFalse();
        assertThat(throwingDonor.getParent()).isNull();
        assertThat(throwingDonor.mEvents).containsExactly("detached", "unbound", "released");
        mRoot.removeView(list);
    }

    @Test
    public void disjointJumpsRebindDetachedDonorsWithoutCreatingViewsOrLeakingAttachInfo() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter listAdapter =
                new LifecycleAdapter(600, 64, 128, null, list.mCounters);
        list.setAdapter(listAdapter);
        mountAndLayout(list, 480, 128);
        assertThat(list.getChildCount()).isEqualTo(8);
        list.mCounters.reset();
        listAdapter.mCreates = 0;
        listAdapter.mBinds = 0;

        list.setSelection(500);
        ProfileViews.layoutExact(list, 480, 128);

        assertThat(list.getFirstVisiblePosition()).isEqualTo(500);
        assertThat(list.mCounters.mChildDetachedFromWindow).isEqualTo(8);
        assertThat(list.mCounters.mChildAttachedToWindow).isEqualTo(8);
        assertThat(list.mCounters.mDetachViewFromParents).isZero();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mCounters.mRemoveViewInLayouts).isEqualTo(8);
        assertThat(listAdapter.mCreates).isZero();
        assertThat(listAdapter.mBinds).isEqualTo(8);
        for (int index = 0; index < list.getChildCount(); index++) {
            final LifecycleCard card = (LifecycleCard) list.getChildAt(index);
            assertThat(card.isAttachedToWindow()).isTrue();
            assertThat(card.mAttachedDuringBind).isFalse();
        }
        mRoot.removeView(list);

        final CountingGridPatternView carousel = inflateFromHygiene(R.id.hygiene_carousel);
        carousel.addGridPatternGroupDefinition(carouselPattern());
        carousel.setItemViewCacheSize(0);
        carousel.setItemPrefetchEnabled(false);
        final CarouselTypedAdapter carouselAdapter =
                new CarouselTypedAdapter(600, carousel.mCounters);
        carousel.setAdapter(carouselAdapter);
        mountAndLayout(carousel, 192, 128);
        assertThat(carousel.getChildCount()).isEqualTo(3);
        carousel.mCounters.reset();
        carouselAdapter.mCreates = 0;
        carouselAdapter.mBinds = 0;

        carousel.setSelection(300);
        ProfileViews.layoutExact(carousel, 192, 128);

        assertThat(carousel.getFirstVisiblePosition()).isEqualTo(300);
        assertThat(carousel.mCounters.mChildDetachedFromWindow).isEqualTo(3);
        assertThat(carousel.mCounters.mChildAttachedToWindow).isEqualTo(3);
        assertThat(carousel.mCounters.mDetachViewFromParents).isZero();
        assertThat(carousel.mCounters.mRemoveDetachedViews).isZero();
        assertThat(carousel.mCounters.mRemoveViewInLayouts).isEqualTo(3);
        assertThat(carouselAdapter.mCreates).isZero();
        assertThat(carouselAdapter.mBinds).isEqualTo(3);
        mRoot.removeView(carousel);
    }

    @Test
    public void adaptiveGridReflowAcrossLaneBoundaryReattachesSurvivingRowsWithoutWindowDetach() {
        final CountingGridView grid = inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        final LifecycleAdapter adapter = new LifecycleAdapter(100, 40, 48, null);
        grid.setAdapter(adapter);
        mountAndLayout(grid, 192, 96);
        host(grid).scrollForInput(-4 * 40 - 11);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(8);

        final List<LifecycleCard> survivors = new ArrayList<>();
        for (int position = 8; position < 16; position++) {
            final LifecycleCard card =
                    (LifecycleCard) grid.sceneLayout().getViewForPosition(position);
            assertThat(card).isNotNull();
            card.mDetaches = 0;
            card.mAttaches = 0;
            card.mEvents.clear();
            survivors.add(card);
        }
        grid.mCounters.reset();

        ProfileViews.layoutExact(grid, 192, 144);

        for (int index = 0; index < survivors.size(); index++) {
            final LifecycleCard card = survivors.get(index);
            assertThat(grid.sceneLayout().getViewForPosition(8 + index)).isSameAs(card);
            assertThat(card.mDetaches).isZero();
            assertThat(card.mAttaches).isZero();
            assertThat(card.mEvents).isEmpty();
            assertThat(card.isAttachedToWindow()).isTrue();
        }
        assertThat(grid.mCounters.mDetachViewFromParents).isGreaterThanOrEqualTo(survivors.size());
        assertThat(grid.mCounters.mAttachViewToParents).isGreaterThanOrEqualTo(survivors.size());
        assertThat(grid.mCounters.mRemoveDetachedViews).isZero();

        final List<LifecycleCard> drawnAtThreeLanes = new ArrayList<>();
        for (int index = 0; index < grid.getChildCount(); index++) {
            final LifecycleCard card = (LifecycleCard) grid.getChildAt(index);
            card.mDetaches = 0;
            drawnAtThreeLanes.add(card);
        }
        grid.mCounters.reset();

        ProfileViews.layoutExact(grid, 192, 96);

        int detachedLeftovers = 0;
        for (final LifecycleCard card : drawnAtThreeLanes) {
            if (card.getParent() == grid) {
                assertThat(card.mDetaches).isZero();
                assertThat(card.isAttachedToWindow()).isTrue();
            } else {
                detachedLeftovers++;
                assertThat(card.getParent()).isNull();
                assertThat(card.isAttachedToWindow()).isFalse();
                assertThat(card.mDetaches).isOne();
            }
        }
        assertThat(detachedLeftovers).isPositive();
        mRoot.removeView(grid);
    }

    @Test
    public void focusedExitingRowNeverTeleportsInputOrAccessibilityFocusToReboundDonor() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        adapter.mFocusable = true;
        list.setAdapter(adapter);
        mountAndLayout(list, 200, 100);

        final LifecycleCard focusedRow = (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        assertThat(focusedRow).isNotNull();
        assertThat(focusedRow.findViewById(CARD_CHILD_ID).requestFocus()).isTrue();
        assertThat(focusedRow.hasFocus()).isTrue();
        focusedRow.mDetaches = 0;

        host(list).scrollForInput(-54);

        final View incoming = list.sceneLayout().getViewForPosition(5);
        assertThat(incoming).isNotNull();
        assertThat(incoming.hasFocus()).isFalse();
        assertThat(list.getFocusedChild()).isNotSameAs(incoming);
        assertThat(focusedRow.mDetaches).isOne();

        final AccessibilityManager accessibilityManager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(accessibilityManager).setEnabled(true);
        shadowOf(accessibilityManager).setTouchExplorationEnabled(true);

        final LifecycleCard accessibleRow =
                (LifecycleCard) list.sceneLayout().getViewForPosition(1);
        assertThat(accessibleRow).isNotNull();
        final View accessibleChild = accessibleRow.findViewById(CARD_CHILD_ID);
        assertThat(
                        accessibleChild.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
                .isTrue();
        assertThat(accessibleChild.isAccessibilityFocused()).isTrue();
        accessibleRow.mDetaches = 0;

        host(list).scrollForInput(-54);

        final View nextIncoming = list.sceneLayout().getViewForPosition(6);
        assertThat(nextIncoming).isNotNull();
        assertThat(LayoutManager.hasAccessibilityFocus(nextIncoming)).isFalse();
        assertThat(accessibleRow.mDetaches).isOne();
        mRoot.removeView(list);
    }

    @Test
    public void xmlScrollbarsAndRuntimeSettersAreRespected() {
        final View root = View.inflate(mActivity, R.layout.display_list_hygiene_scrollbars, null);
        final ListView<?> omitted = root.findViewById(R.id.hygiene_scrollbars_omitted);
        final ListView<?> none = root.findViewById(R.id.hygiene_scrollbars_none);
        final ListView<?> vertical = root.findViewById(R.id.hygiene_scrollbars_vertical);
        final ListView<?> horizontal = root.findViewById(R.id.hygiene_scrollbars_horizontal);

        assertThat(omitted.isVerticalScrollBarEnabled()).isFalse();
        assertThat(omitted.isHorizontalScrollBarEnabled()).isFalse();
        assertThat(none.isVerticalScrollBarEnabled()).isFalse();
        assertThat(none.isHorizontalScrollBarEnabled()).isFalse();
        assertThat(vertical.isVerticalScrollBarEnabled()).isTrue();
        assertThat(vertical.isHorizontalScrollBarEnabled()).isFalse();
        assertThat(horizontal.isHorizontalScrollBarEnabled()).isTrue();
        assertThat(horizontal.isVerticalScrollBarEnabled()).isFalse();

        omitted.setVerticalScrollBarEnabled(true);
        assertThat(omitted.isVerticalScrollBarEnabled()).isTrue();
        omitted.setVerticalScrollBarEnabled(false);
        assertThat(omitted.isVerticalScrollBarEnabled()).isFalse();

        omitted.setHorizontalScrollBarEnabled(true);
        assertThat(omitted.isHorizontalScrollBarEnabled()).isTrue();
        omitted.setHorizontalScrollBarEnabled(false);
        assertThat(omitted.isHorizontalScrollBarEnabled()).isFalse();
    }

    @Test
    public void scrollAccessibilityEventsAreGatedThrottledFlushedOnIdleAndCancelledOnDetach() {
        final AccessibilityManager accessibilityManager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(accessibilityManager).setEnabled(false);

        final CountingListView list = inflateFromHygiene(R.id.hygiene_vertical_list);
        list.setAdapter(new LifecycleAdapter(40, 300, 64, null));
        mountAndLayout(list, 300, 300);

        list.mScrollAccessibilityEvents = 0;
        host(list).scrollForInput(-12);
        host(list).scrollForInput(-12);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(list.mScrollAccessibilityEvents).isZero();

        shadowOf(accessibilityManager).setEnabled(true);
        list.mScrollAccessibilityEvents = 0;
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis();
        int y = 260;
        dispatchTouch(list, downTime, MotionEvent.ACTION_DOWN, 150f, y);
        y -= slop + 10;
        dispatchTouch(list, downTime, MotionEvent.ACTION_MOVE, 150f, y);
        assertThat(list.mScrollAccessibilityEvents).isOne();
        final long firstEventTime = SystemClock.uptimeMillis();

        for (int frame = 0; frame < 4; frame++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
            y -= 10;
            dispatchTouch(list, downTime, MotionEvent.ACTION_MOVE, 150f, y);
        }
        assertThat(SystemClock.uptimeMillis() - firstEventTime).isLessThan(100L);
        assertThat(list.mScrollAccessibilityEvents).isOne();

        final long remainingToInterval =
                Math.max(0L, firstEventTime + 100L - SystemClock.uptimeMillis());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(remainingToInterval));
        assertThat(list.mScrollAccessibilityEvents).isEqualTo(2);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
        y -= 10;
        dispatchTouch(list, downTime, MotionEvent.ACTION_MOVE, 150f, y);
        assertThat(list.mScrollAccessibilityEvents).isEqualTo(2);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
        dispatchTouch(list, downTime, MotionEvent.ACTION_CANCEL, 150f, y);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(list.mScrollAccessibilityEvents).isEqualTo(3);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(list.mScrollAccessibilityEvents).isEqualTo(3);

        shadowOf(accessibilityManager).setEnabled(false);
        final int[] delegateEvents = new int[1];
        list.setAccessibilityDelegate(
                new View.AccessibilityDelegate() {
                    @Override
                    public void sendAccessibilityEvent(final View host, final int eventType) {
                        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                            delegateEvents[0]++;
                        }
                        super.sendAccessibilityEvent(host, eventType);
                    }
                });
        list.mScrollAccessibilityEvents = 0;
        host(list).scrollForInput(-10);
        assertThat(delegateEvents[0]).isOne();
        final long firstDelegateTime = SystemClock.uptimeMillis();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
        host(list).scrollForInput(-10);
        assertThat(SystemClock.uptimeMillis() - firstDelegateTime).isLessThan(100L);
        assertThat(delegateEvents[0]).isOne();
        final long remainingDelegate =
                Math.max(0L, firstDelegateTime + 100L - SystemClock.uptimeMillis());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(remainingDelegate));
        assertThat(delegateEvents[0]).isEqualTo(2);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
        host(list).scrollForInput(-10);
        assertThat(delegateEvents[0]).isEqualTo(2);
        mRoot.removeView(list);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(delegateEvents[0]).isEqualTo(2);
    }

    @Test
    public void updateScrapSparseArrayIsReusedAcrossSteadySameWindowJumps() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setAdapter(new LifecycleAdapter(40, 64, 128, null));
        mountAndLayout(list, 480, 128);
        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();

        list.setSelection(1);
        ProfileViews.layoutExact(list, 480, 128);
        final SparseArray<?> spareAfterFirstJump =
                ReflectionHelpers.getField(recycler, "mUpdateScrapSpare");
        assertThat(spareAfterFirstJump).isNotNull();
        assertThat(spareAfterFirstJump.size()).isZero();

        list.setSelection(2);
        ProfileViews.layoutExact(list, 480, 128);
        final SparseArray<?> spareAfterSecondJump =
                ReflectionHelpers.getField(recycler, "mUpdateScrapSpare");
        assertThat(spareAfterSecondJump).isSameAs(spareAfterFirstJump);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(list.getPositionForView(list.getChildAt(0))).isEqualTo(2);
        mRoot.removeView(list);
    }

    @Test
    public void sameWindowJumpRetainsOverlapWithoutWindowDetachAndFinalizesBoundCacheLeftover() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(5);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(40, 64, 128, null);
        list.setAdapter(adapter);
        mountAndLayout(list, 250, 128);

        final LifecycleCard exiting0 = (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        final LifecycleCard survivor1 = (LifecycleCard) list.sceneLayout().getViewForPosition(1);
        final LifecycleCard survivor2 = (LifecycleCard) list.sceneLayout().getViewForPosition(2);
        assertThat(exiting0).isNotNull();
        assertThat(survivor1).isNotNull();
        assertThat(survivor2).isNotNull();
        exiting0.mDetaches = 0;
        exiting0.mAttaches = 0;
        exiting0.mEvents.clear();
        survivor1.mDetaches = 0;
        survivor1.mAttaches = 0;
        survivor1.mEvents.clear();
        survivor2.mDetaches = 0;
        survivor2.mAttaches = 0;
        survivor2.mEvents.clear();
        adapter.mBinds = 0;
        list.mCounters.reset();

        list.scrollToPositionWithOffset(1, 0);
        ProfileViews.layoutExact(list, 250, 128);

        assertThat(list.sceneLayout().getViewForPosition(1)).isSameAs(survivor1);
        assertThat(list.sceneLayout().getViewForPosition(2)).isSameAs(survivor2);
        assertThat(survivor1.mDetaches).isZero();
        assertThat(survivor1.mAttaches).isZero();
        assertThat(survivor1.mEvents).isEmpty();
        assertThat(survivor2.mDetaches).isZero();
        assertThat(survivor2.mAttaches).isZero();
        assertThat(survivor2.mEvents).isEmpty();
        assertThat(list.mCounters.mAttachViewToParents).isGreaterThanOrEqualTo(2);

        assertThat(exiting0.getParent()).isNull();
        assertThat(exiting0.isAttachedToWindow()).isFalse();
        assertThat(exiting0.mDetaches).isOne();
        assertThat(exiting0.mEvents).containsExactly("detached");
        assertThat(adapter.mBinds).isOne();

        adapter.mBinds = 0;
        list.scrollToPositionWithOffset(0, 0);
        ProfileViews.layoutExact(list, 250, 128);
        assertThat(list.sceneLayout().getViewForPosition(0)).isSameAs(exiting0);
        assertThat(exiting0.isAttachedToWindow()).isTrue();
        assertThat(adapter.mBinds).isZero();

        exiting0.mDetaches = 0;
        exiting0.mEvents.clear();
        list.mCounters.reset();
        host(list).scrollForInput(-70);
        assertThat(exiting0.getParent()).isNull();
        assertThat(exiting0.isAttachedToWindow()).isFalse();
        assertThat(exiting0.mDetaches).isOne();
        assertThat(exiting0.mEvents).containsExactly("detached");
        assertThat(list.mCounters.mDetachViewFromParents).isOne();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mCounters.mAttachViewToParents).isOne();
        assertThat(list.mCounters.mRemoveViewInLayouts).isOne();

        adapter.mBinds = 0;
        host(list).scrollForInput(70);
        assertThat(list.sceneLayout().getViewForPosition(0)).isSameAs(exiting0);
        assertThat(exiting0.isAttachedToWindow()).isTrue();
        assertThat(adapter.mBinds).isZero();
        mRoot.removeView(list);
    }

    @Test
    public void directAdapterViewManagerSetAdapterPreservesViewportLookupUntilReleased() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        final LifecycleAdapter initial = new LifecycleAdapter(20, 64, 128, null);
        list.setAdapter(initial);
        mountAndLayout(list, 256, 128);

        final View first = list.sceneLayout().getViewForPosition(0);
        assertThat(first).isNotNull();
        assertThat(list.sceneLayout().getPosition(first)).isZero();

        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        final LifecycleAdapter replacement = new LifecycleAdapter(4, 64, 128, null);
        recycler.setAdapter(replacement);

        assertThat(list.sceneLayout().getPosition(first)).isZero();
        assertThat(list.sceneLayout().getViewForPosition(0)).isSameAs(first);

        list.setAdapter(replacement);
        ProfileViews.layoutExact(list, 256, 128);
        assertThat(list.getChildCount()).isEqualTo(4);
        assertThat(list.sceneLayout().getPosition(list.getChildAt(0))).isZero();
        mRoot.removeView(list);
    }

    @Test
    public void focusedTemporarilyDetachedRowClearsFocusBeforeReuseAfterReflowOrJump() {
        final CountingGridView grid = inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        grid.setMinLaneSize(48);
        final LifecycleAdapter gridAdapter = new LifecycleAdapter(100, 40, 48, null);
        gridAdapter.mFocusable = true;
        grid.setAdapter(gridAdapter);
        mountAndLayout(grid, 192, 144);

        final int lastPosition = grid.getLastVisiblePosition();
        final LifecycleCard exitingRow =
                (LifecycleCard) grid.sceneLayout().getViewForPosition(lastPosition);
        assertThat(exitingRow).isNotNull();
        final View focusChild = exitingRow.findViewById(CARD_CHILD_ID);
        final int[] focusLostCalls = new int[1];
        focusChild.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) focusLostCalls[0]++;
        });
        assertThat(focusChild.requestFocus()).isTrue();
        assertThat(exitingRow.hasFocus()).isTrue();
        assertThat(focusChild.isFocused()).isTrue();

        grid.measure(
                View.MeasureSpec.makeMeasureSpec(192, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY));
        grid.setVisibility(View.GONE);

        assertThat(exitingRow.getParent()).isNull();
        assertThat(exitingRow.isAttachedToWindow()).isFalse();
        assertThat(exitingRow.hasFocus()).isFalse();
        assertThat(focusChild.isFocused()).isFalse();
        assertThat(grid.getFocusedChild()).isNull();
        assertThat(focusLostCalls[0]).isOne();
        mRoot.removeView(grid);

        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter listAdapter = new LifecycleAdapter(40, 64, 128, null);
        listAdapter.mFocusable = true;
        list.setAdapter(listAdapter);
        mountAndLayout(list, 250, 128);
        list.scrollToPositionWithOffset(5, 0);
        ProfileViews.layoutExact(list, 250, 128);

        final LifecycleCard trailingFocused =
                (LifecycleCard) list.sceneLayout().getViewForPosition(8);
        assertThat(trailingFocused).isNotNull();
        final View trailingChild = trailingFocused.findViewById(CARD_CHILD_ID);
        final int[] jumpFocusLost = new int[1];
        trailingChild.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) jumpFocusLost[0]++;
        });
        assertThat(trailingChild.requestFocus()).isTrue();
        assertThat(trailingFocused.hasFocus()).isTrue();

        list.scrollToPositionWithOffset(6, 140);
        ProfileViews.layoutExact(list, 250, 128);

        assertThat(trailingFocused.getParent()).isNull();
        assertThat(trailingFocused.isAttachedToWindow()).isFalse();
        assertThat(trailingFocused.hasFocus()).isFalse();
        assertThat(trailingChild.isFocused()).isFalse();
        assertThat(list.getFocusedChild()).isNotSameAs(trailingFocused);
        assertThat(jumpFocusLost[0]).isOne();
        mRoot.removeView(list);
    }

    @Test
    public void gridReflowMeasureWithoutLayoutFinalizesDetachedViewsOnVisibilityGoneAndIdle() {
        final CountingGridView grid = inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        grid.setAdapter(new LifecycleAdapter(100, 40, 48, null));
        mountAndLayout(grid, 192, 96);

        final List<LifecycleCard> initialRows = new ArrayList<>();
        for (int index = 0; index < grid.getChildCount(); index++) {
            initialRows.add((LifecycleCard) grid.getChildAt(index));
        }
        assertThat(initialRows).isNotEmpty();

        grid.measure(
                View.MeasureSpec.makeMeasureSpec(192, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(144, View.MeasureSpec.EXACTLY));
        grid.setVisibility(View.GONE);

        for (final LifecycleCard row : initialRows) {
            assertThat(row.getParent()).isNull();
            assertThat(row.isAttachedToWindow()).isFalse();
        }
        mRoot.removeView(grid);

        final CountingGridView speculativeGrid = inflateFromHygiene(R.id.hygiene_adaptive_grid);
        speculativeGrid.setMinLaneSize(48);
        speculativeGrid.setAdapter(new LifecycleAdapter(100, 40, 48, null));
        mountAndLayout(speculativeGrid, 192, 144);
        final List<LifecycleCard> threeLaneRows = new ArrayList<>();
        for (int index = 0; index < speculativeGrid.getChildCount(); index++) {
            threeLaneRows.add((LifecycleCard) speculativeGrid.getChildAt(index));
        }
        assertThat(threeLaneRows).isNotEmpty();

        speculativeGrid.measure(
                View.MeasureSpec.makeMeasureSpec(192, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY));
        shadowOf(Looper.getMainLooper()).idle();

        for (final LifecycleCard row : threeLaneRows) {
            assertThat(row.getParent()).isNull();
            assertThat(row.isAttachedToWindow()).isFalse();
        }
        mRoot.removeView(speculativeGrid);
    }

    @Test
    public void
            finalizedTemporarilyDetachedViewDispatchesFocusAccessibilityEventSynchronouslyAfterReuse() {
        final AccessibilityManager manager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(true);

        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setItemViewCacheSize(1);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        adapter.mFocusable = true;
        list.setAdapter(adapter);
        mountAndLayout(list, 200, 100);

        final LifecycleCard recycled = (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        assertThat(recycled).isNotNull();
        list.mCounters.reset();

        host(list).scrollForInput(-54);
        assertThat(list.mCounters.mDetachViewFromParents).isOne();
        assertThat(list.mCounters.mAttachViewToParents).isOne();
        assertThat(list.mCounters.mRemoveViewInLayouts).isOne();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(recycled.isAttachedToWindow()).isFalse();

        host(list).scrollForInput(-54);
        assertThat(list.sceneLayout().getViewForPosition(6)).isSameAs(recycled);
        assertThat(recycled.isAttachedToWindow()).isTrue();

        list.mFocusedAccessibilityEvents = 0;
        final View focusChild = recycled.findViewById(CARD_CHILD_ID);
        assertThat(focusChild.requestFocus()).isTrue();
        assertThat(list.mFocusedAccessibilityEvents).isOne();
        mRoot.removeView(list);
    }

    @Test
    public void gridReflowDetachedViewsSurviveUntilVsyncTraversalReattachesThem() {
        final CountingGridView grid = inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        grid.setAdapter(new LifecycleAdapter(100, 40, 48, null));
        mountAndLayout(grid, 192, 96);

        final List<LifecycleCard> rows = new ArrayList<>();
        for (int index = 0; index < grid.getChildCount(); index++) {
            final LifecycleCard card = (LifecycleCard) grid.getChildAt(index);
            card.mDetaches = 0;
            card.mAttaches = 0;
            rows.add(card);
        }
        assertThat(rows).isNotEmpty();

        grid.setLayoutParams(new FrameLayout.LayoutParams(192, 144));
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(192, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(144, View.MeasureSpec.EXACTLY));
        shadowOf(Looper.getMainLooper()).idle();

        for (final LifecycleCard row : rows) {
            assertThat(row.isAttachedToWindow()).isTrue();
            assertThat(row.getParent()).isSameAs(grid);
            assertThat(row.mDetaches).isZero();
            assertThat(row.mAttaches).isZero();
        }
        mRoot.removeView(grid);
    }

    @Test
    public void fadingEdgesForceParentInvalidateOnPureOffsetMove() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_vertical_list);
        list.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mountAndLayout(list, 300, 300);
        assertPureOffsetSkipsParentInvalidate(list, list.mCounters, -4);

        list.setVerticalFadingEdgeEnabled(true);
        list.mCounters.reset();
        final int moved = host(list).scrollForInput(-4);
        assertThat(moved).isNotZero();
        assertThat(childMutationCount(list.mCounters)).isZero();
        assertThat(list.mCounters.mInvalidates).isPositive();

        list.setVerticalFadingEdgeEnabled(false);
        assertPureOffsetSkipsParentInvalidate(list, list.mCounters, -4);
        mRoot.removeView(list);
    }

    @Test
    public void directSetAdapterSanitizesOrphanEntriesAndPreventsStaleTypeOrDuplicateViewport() {
        final CountingListView list = inflateFromHygiene(R.id.hygiene_horizontal_list);
        final CarouselTypedAdapter twoTypeAdapter = new CarouselTypedAdapter(20, null);
        list.setAdapter(twoTypeAdapter);
        mountAndLayout(list, 250, 128);

        final View typeOneRow = list.sceneLayout().getViewForPosition(1);
        assertThat(typeOneRow).isNotNull();
        assertThat(twoTypeAdapter.getItemViewType(1)).isOne();

        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        final BaseAdapter reusingSingleType =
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (position == 0) {
                            return typeOneRow;
                        }
                        final View view = new View(parent.getContext());
                        view.setLayoutParams(new ViewGroup.LayoutParams(64, 128));
                        return view;
                    }
                };
        recycler.setAdapter(reusingSingleType);

        assertThat(recycler.viewportPosition(typeOneRow)).isOne();
        recycler.markInViewport(typeOneRow, 2);
        recycler.recycle(typeOneRow);
        assertThat(recycler.isInViewport(typeOneRow)).isFalse();

        final View rowZero = list.sceneLayout().getViewForPosition(0);
        assertThat(rowZero).isNotNull();
        final View reused = recycler.getView(list, 0, 64, 128);
        assertThat(reused).isSameAs(typeOneRow);
        recycler.markInViewport(reused, 0);
        int occurrences = 0;
        for (int index = 0; index < recycler.viewportCount(); index++) {
            if (recycler.viewportViewAt(index) == reused) {
                occurrences++;
            }
        }
        assertThat(occurrences).isOne();
        assertThat(recycler.viewportPosition(null)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(recycler.clearInViewport(null)).isFalse();
        assertThat(recycler.isInViewport(null)).isFalse();
        mRoot.removeView(list);
    }

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private <T extends View> T inflateFromHygiene(final int id) {
        final View root = View.inflate(mActivity, R.layout.display_list_hygiene_scrollbars, null);
        final T view = root.findViewById(id);
        ((ViewGroup) view.getParent()).removeView(view);
        return view;
    }

    private void mountAndLayout(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(view, width, height);
    }

    private static void assertPureOffsetSkipsParentInvalidate(
            final AbstractAdapterView<?, ?> host,
            final OperationCounters counters,
            final int delta) {
        counters.reset();
        final int moved = host.scrollForInput(delta);
        assertThat(moved).isNotZero();
        assertThat(childMutationCount(counters)).isZero();
        assertThat(counters.mInvalidates).isZero();
    }

    private static void assertChildMutationTriggersParentInvalidate(
            final AbstractAdapterView<?, ?> host,
            final OperationCounters counters,
            final int delta) {
        counters.reset();
        host.scrollForInput(delta);
        assertThat(childMutationCount(counters)).isPositive();
        assertThat(counters.mInvalidates).isPositive();
    }

    private static int childMutationCount(final OperationCounters counters) {
        return counters.mAddViewInLayouts
                + counters.mRemoveViewInLayouts
                + counters.mDetachViewFromParents
                + counters.mAttachViewToParents;
    }

    private static List<GridPatternItemDefinition> carouselPattern() {
        return Arrays.asList(
                new GridPatternItemDefinition(0, 0, 2, 2),
                new GridPatternItemDefinition(0, 2, 1, 1),
                new GridPatternItemDefinition(1, 2, 1, 1));
    }

    private static void dispatchTouch(
            final View target,
            final long downTime,
            final int action,
            final float x,
            final float y) {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent event = MotionEvent.obtain(downTime, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class UnfinishedEdgeEffect extends EdgeEffect {
        private boolean mFinished = true;

        private UnfinishedEdgeEffect(final Context context) {
            super(context);
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            super.onPull(deltaDistance, displacement);
            mFinished = false;
        }

        @Override
        public void finish() {
            mFinished = true;
            super.finish();
        }

        @Override
        public boolean isFinished() {
            return mFinished;
        }
    }

    private static final class DragOnlyGestureListener implements OnItemGestureListener {
        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return false;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return false;
        }
    }

    private static final class LifecycleCard extends FrameLayout implements RowLifecycle {
        private final OperationCounters mCounters;
        private final List<String> mEvents = new ArrayList<>();
        private int mDetaches;
        private int mAttaches;
        private boolean mAttachedDuringBind;

        private LifecycleCard(
                final Context context, final boolean focusable, final OperationCounters counters) {
            super(context);
            mCounters = counters;
            final View child = new View(context);
            child.setId(CARD_CHILD_ID);
            child.setFocusable(focusable);
            child.setFocusableInTouchMode(focusable);
            addView(child, new FrameLayout.LayoutParams(16, 16));
        }

        @Override
        protected void onAttachedToWindow() {
            mAttaches++;
            if (mCounters != null) mCounters.mChildAttachedToWindow++;
            super.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            mDetaches++;
            if (mCounters != null) mCounters.mChildDetachedFromWindow++;
            mEvents.add("detached");
            super.onDetachedFromWindow();
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbound");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("released");
        }
    }

    private static final class LifecycleAdapter extends BaseAdapter
            implements SharedRowPoolProvider {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final SharedRowPool mSharedPool;
        private final OperationCounters mCounters;
        private boolean mFocusable;
        private boolean mRejectConvert;
        private boolean mThrowOnBind;
        private int mCreates;
        private int mBinds;

        private LifecycleAdapter(
                final int count,
                final int width,
                final int height,
                final SharedRowPool sharedPool) {
            this(count, width, height, sharedPool, null);
        }

        private LifecycleAdapter(
                final int count,
                final int width,
                final int height,
                final SharedRowPool sharedPool,
                final OperationCounters counters) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mSharedPool = sharedPool;
            mCounters = counters;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
        }

        @Override
        public boolean hasStableIds() {
            return true;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mThrowOnBind) {
                throw new IllegalStateException("Simulated bind failure");
            }
            mBinds++;
            final LifecycleCard card;
            if (convertView == null || mRejectConvert) {
                mCreates++;
                card = new LifecycleCard(parent.getContext(), mFocusable, mCounters);
                if (mWidth > 0 && mHeight > 0) {
                    card.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
                }
            } else {
                card = (LifecycleCard) convertView;
            }
            card.mAttachedDuringBind = card.isAttachedToWindow();
            card.mEvents.add("bind " + position);
            card.setContentDescription(String.valueOf(position));
            return card;
        }
    }

    private static final class CarouselTypedAdapter extends BaseAdapter {
        private final int mCount;
        private final OperationCounters mCounters;
        private int mCreates;
        private int mBinds;

        private CarouselTypedAdapter(final int count, final OperationCounters counters) {
            mCount = count;
            mCounters = counters;
        }

        @Override
        public boolean hasStableIds() {
            return true;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % 3 == 0 ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final LifecycleCard card;
            if (convertView == null) {
                mCreates++;
                card = new LifecycleCard(parent.getContext(), false, mCounters);
            } else {
                card = (LifecycleCard) convertView;
            }
            card.mAttachedDuringBind = card.isAttachedToWindow();
            card.mEvents.add("bind " + position);
            return card;
        }
    }

    private static final class HookedDecorationListView extends ListView<Adapter> {
        private final OperationCounters mCounters = new OperationCounters();
        private boolean mHasVisibleDecoration;
        private boolean mPendingExitRedraw;

        private HookedDecorationListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            true);
            final AdapterViewManager recycler = new AdapterViewManager();
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, attributes) {
                        @Override
                        protected boolean hasVisibleSectionDecorations() {
                            return mHasVisibleDecoration;
                        }

                        @Override
                        protected boolean consumeSectionDecorationRedraw() {
                            final boolean redraw = mPendingExitRedraw;
                            mPendingExitRedraw = false;
                            return redraw;
                        }
                    };
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    public static final class CountingListView extends ListView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();
        int mScrollAccessibilityEvents;
        int mFocusedAccessibilityEvents;
        int mPostInvalidates;

        public CountingListView(final Context context) {
            super(context);
        }

        public CountingListView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public CountingListView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        @Override
        public boolean onRequestSendAccessibilityEvent(
                final View child, final AccessibilityEvent event) {
            if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                mFocusedAccessibilityEvents++;
            }
            return super.onRequestSendAccessibilityEvent(child, event);
        }

        @Override
        public void sendAccessibilityEvent(final int eventType) {
            if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                mScrollAccessibilityEvents++;
            }
            super.sendAccessibilityEvent(eventType);
        }

        @Override
        public void postInvalidateOnAnimation() {
            mPostInvalidates++;
            super.postInvalidateOnAnimation();
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    public static final class CountingGridView extends GridView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();

        public CountingGridView(final Context context) {
            super(context);
        }

        public CountingGridView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public CountingGridView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    public static final class CountingGridPatternView extends GridPatternView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();

        public CountingGridPatternView(final Context context) {
            super(context);
        }

        public CountingGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public CountingGridPatternView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    private static final class CountingMasonryGridView extends MasonryGridView<Adapter> {
        private final OperationCounters mCounters = new OperationCounters();

        private CountingMasonryGridView(final Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    private static final class CountingJustifiedGridView extends JustifiedGridView<Adapter> {
        private final OperationCounters mCounters = new OperationCounters();

        private CountingJustifiedGridView(final Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    private static final class CountingMaskedCarouselView extends MaskedCarouselView<Adapter> {
        private final OperationCounters mCounters = new OperationCounters();

        private CountingMaskedCarouselView(final Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }
}
