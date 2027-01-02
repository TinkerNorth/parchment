// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.CARD_CHILD_ID;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.host;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.LifecycleAdapter;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.LifecycleCard;
import mobi.parchment.widget.adapterview.DisplayListTeardownAndHygieneTest.CountingGridView;
import mobi.parchment.widget.adapterview.DisplayListTeardownAndHygieneTest.CountingListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class DisplayListReflowAndFocusTeardownTest {

    private final DisplayListHygieneTestSupport mHost = new DisplayListHygieneTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void adaptiveGridReflowAcrossLaneBoundaryReattachesSurvivingRowsWithoutWindowDetach() {
        final CountingGridView grid = mHost.inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        final LifecycleAdapter adapter = new LifecycleAdapter(100, 40, 48, null);
        grid.setAdapter(adapter);
        mHost.mountAndLayout(grid, 192, 96);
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
        mHost.mRoot.removeView(grid);
    }

    @Test
    public void focusedExitingRowNeverTeleportsInputOrAccessibilityFocusToReboundDonor() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        adapter.mFocusable = true;
        list.setAdapter(adapter);
        mHost.mountAndLayout(list, 200, 100);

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
                (AccessibilityManager)
                        mHost.mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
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
        mHost.mRoot.removeView(list);
    }

    @Test
    public void focusedTemporarilyDetachedRowClearsFocusBeforeReuseAfterReflowOrJump() {
        final CountingGridView grid = mHost.inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        grid.setMinLaneSize(48);
        final LifecycleAdapter gridAdapter = new LifecycleAdapter(100, 40, 48, null);
        gridAdapter.mFocusable = true;
        grid.setAdapter(gridAdapter);
        mHost.mountAndLayout(grid, 192, 144);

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
        mHost.mRoot.removeView(grid);

        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter listAdapter = new LifecycleAdapter(40, 64, 128, null);
        listAdapter.mFocusable = true;
        list.setAdapter(listAdapter);
        mHost.mountAndLayout(list, 250, 128);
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
        mHost.mRoot.removeView(list);
    }

    @Test
    public void gridReflowMeasureWithoutLayoutFinalizesDetachedViewsOnVisibilityGoneAndIdle() {
        final CountingGridView grid = mHost.inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        grid.setAdapter(new LifecycleAdapter(100, 40, 48, null));
        mHost.mountAndLayout(grid, 192, 96);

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
        mHost.mRoot.removeView(grid);

        final CountingGridView speculativeGrid =
                mHost.inflateFromHygiene(R.id.hygiene_adaptive_grid);
        speculativeGrid.setMinLaneSize(48);
        speculativeGrid.setAdapter(new LifecycleAdapter(100, 40, 48, null));
        mHost.mountAndLayout(speculativeGrid, 192, 144);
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
        mHost.mRoot.removeView(speculativeGrid);
    }

    @Test
    public void
            finalizedTemporarilyDetachedViewDispatchesFocusAccessibilityEventSynchronouslyAfterReuse() {
        final AccessibilityManager manager =
                (AccessibilityManager)
                        mHost.mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(true);

        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setItemViewCacheSize(1);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        adapter.mFocusable = true;
        list.setAdapter(adapter);
        mHost.mountAndLayout(list, 200, 100);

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
        mHost.mRoot.removeView(list);
    }

    @Test
    public void gridReflowDetachedViewsSurviveUntilVsyncTraversalReattachesThem() {
        final CountingGridView grid = mHost.inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        grid.setAdapter(new LifecycleAdapter(100, 40, 48, null));
        mHost.mountAndLayout(grid, 192, 96);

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
        mHost.mRoot.removeView(grid);
    }
}
