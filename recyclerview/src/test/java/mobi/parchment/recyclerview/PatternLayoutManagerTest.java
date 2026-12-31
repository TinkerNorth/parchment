// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import mobi.parchment.widget.adapterview.gridpatternview.RecyclerUpcomingMedia;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final Rows mRows = new Rows();
    private final RecyclerView mView = new RecyclerView(mActivity);
    private PatternLayoutManager mLayout;

    @Test
    public void tvLineFollowsTheFocusedButtonInsideAHorizontalPattern() {
        final View focused = mountFocusButtons();
        assertThat(focused.requestFocusFromTouch()).isTrue();
        mLayout.setFocusAlignment(new SnapAlignment(.5, .5, 4));
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertThat(focusedLeft(focused)).isEqualTo(5 + 100 - 10 + 4);
    }

    @Test
    public void aKeyboardMoveDuringRecyclerSettlingAlignsTheButtonWhenMotionEnds() {
        final View focused = focusDuringSettling(null);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertThat(focusedLeft(focused)).isEqualTo(5 + 100 - 10 + 4);
    }

    @Test
    public void clearingTheKeyboardLineWhileSettlingFinishesTheOriginalPixelScroll() {
        final View focused = focusDuringSettling(new ClearKeyboardLine());
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertThat(focusedLeft(focused)).isEqualTo(5 + 67 - 40);
    }

    @Test
    public void explicitTilePlacementWinsOverDeferredKeyboardAlignmentDuringResize() {
        final View focused = focusDuringSettling(new PlaceTile());
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertThat(focusedLeft(focused)).isEqualTo(5 + 67);
    }

    @Test
    public void anotherPixelScrollFromIdleReplacesTheDeferredKeyboardLine() {
        final View focused = focusDuringSettling(null);
        mView.addOnScrollListener(new ScrollAgain());
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertThat(focusedLeft(focused)).isEqualTo(5 + 67 - 40 + 15);
    }

    private static final class ScrollAgain extends RecyclerView.OnScrollListener {
        @Override
        public void onScrollStateChanged(final RecyclerView view, final int state) {
            if (state != RecyclerView.SCROLL_STATE_IDLE) return;
            view.removeOnScrollListener(this);
            view.smoothScrollBy(-15, 0, null, 200);
        }
    }

    private final class ClearKeyboardLine implements Runnable {
        @Override
        public void run() {
            assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_SETTLING);
            mLayout.setFocusAlignment(null);
        }
    }

    private final class PlaceTile implements Runnable {
        @Override
        public void run() {
            assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_SETTLING);
            mView.setLayoutParams(new FrameLayout.LayoutParams(252, 112));
            mLayout.scrollToPositionWithOffset(12, 0);
            mView.stopScroll();
        }
    }

    private View focusDuringSettling(final Runnable nextFrame) {
        final View focused = mountFocusButtons();
        mLayout.setFocusAlignment(new SnapAlignment(.5, .5, 4));
        mView.addOnScrollListener(new MoveFocus(focused, nextFrame));
        mView.smoothScrollBy(40, 0, null, 400);
        assertThat(mView.findFocus()).isSameAs(focused);
        return focused;
    }

    private static final class MoveFocus extends RecyclerView.OnScrollListener {
        private final View mFocused;
        private final Runnable mNextFrame;

        MoveFocus(final View focused, final Runnable nextFrame) {
            mFocused = focused;
            mNextFrame = nextFrame;
        }

        @Override
        public void onScrollStateChanged(final RecyclerView view, final int state) {
            assertThat(state).isEqualTo(RecyclerView.SCROLL_STATE_SETTLING);
            view.removeOnScrollListener(this);
            assertThat(mFocused.requestFocusFromTouch()).isTrue();
            if (mNextFrame != null) view.postOnAnimation(mNextFrame);
        }
    }

    private View mountFocusButtons() {
        mLayout = single(false);
        mount(false, new FocusButtons());
        mView.setLayoutParams(new FrameLayout.LayoutParams(212, 112));
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        mLayout.scrollToPositionWithOffset(12, 0);
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        return mLayout.findViewByPosition(12).findViewById(321);
    }

    private int focusedLeft(final View focused) {
        assertThat(mView.findFocus()).isSameAs(focused);
        final Rect bounds = new Rect();
        focused.getDrawingRect(bounds);
        mView.offsetDescendantRectToMyCoords(focused, bounds);
        return bounds.left;
    }

    @Test
    public void anExplicitChapterMoveRetainsItsHeadingAfterPendingKeyboardAlignment() {
        final HeadingRows first = new HeadingRows(9);
        final HeadingRows second = new HeadingRows(9);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mountPinned(true, new ConcatAdapter(first, second), lookup);
        final Button original = mLayout.findViewByPosition(0).findViewById(android.R.id.button1);
        assertThat(original.requestFocusFromTouch()).isTrue();
        mLayout.setFocusAlignment(new SnapAlignment(.75, .5));
        assertThat(
                        mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        layout(196, 172);
        final long arrival = mLayout.getScrollOffsetPixels();
        assertThat(arrival).isPositive();
        assertThat(mLayout.findViewByPosition(9).getTop()).isEqualTo(7);
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertThat(mLayout.getScrollOffsetPixels()).isEqualTo(arrival);
        assertThat(mLayout.findViewByPosition(9).getTop()).isEqualTo(7);
        assertThat(advertises(mobi.parchment.R.id.parchment_previous_chapter)).isTrue();
    }

    private static final class FocusButtons extends Rows {
        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final android.widget.FrameLayout row =
                    new android.widget.FrameLayout(parent.getContext());
            final android.widget.Button button = new android.widget.Button(parent.getContext());
            button.setId(321);
            button.setFocusableInTouchMode(true);
            final android.widget.FrameLayout.LayoutParams placement =
                    new android.widget.FrameLayout.LayoutParams(20, 40);
            placement.leftMargin = 67;
            row.addView(button, placement);
            return new Holder(row);
        }
    }

    @Test
    public void aLiveHorizontalDirectionChangeInterruptsAnOldRequestAndAllowsANewArrival() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRows.mCount = 80;
        mLayout = single(false);
        mLayout.setUseLogicalDirection(true);
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        mount(false);
        final List<String> receipts = new ArrayList<>();
        requestCompletion(48, receipts, "initial");
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mView.requestLayout();
        layout(false);
        requestCompletion(35, receipts, "rtl");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(mLayout.findViewByPosition(35)).isNotNull();
        assertThat(receipts).containsExactly("initial INTERRUPTED", "rtl COMPLETED");
    }

    @Test
    public void reversingInterruptsOneRequestAndReportsARealArrivalInTheNewOrder() {
        mRows.mCount = 80;
        setup(true);
        final List<String> receipts = new ArrayList<>();
        requestCompletion(48, receipts, "initial");
        mLayout.setReverseLayout(true);
        layout(true);
        requestCompletion(35, receipts, "reversed");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(mLayout.findViewByPosition(35)).isNotNull();
        assertThat(receipts).containsExactly("initial INTERRUPTED", "reversed COMPLETED");
    }

    @Test
    public void aSuppressedRecyclerViewDeclinesRequestsUntilScrollingResumes() {
        mRows.mCount = 80;
        setup(true);
        final List<String> receipts = new ArrayList<>();
        mView.suppressLayout(true);
        assertThat(mLayout.smoothScrollToPosition(18, new Receipt(receipts, "suppressed")))
                .isFalse();
        assertThat(mLayout.smoothScrollToPosition(18, null)).isFalse();
        mView.suppressLayout(false);
        requestCompletion(24, receipts, "resumed");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("resumed COMPLETED");
        assertThat(mLayout.findViewByPosition(24)).isNotNull();
    }

    @Test
    public void twoRecyclerRequestsDeliverIndependentReplacementAndArrival() {
        mRows.mCount = 80;
        setup(true);
        final List<String> receipts = new ArrayList<>();
        requestCompletion(56, receipts, "old");
        requestCompletion(18, receipts, "new");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("old REPLACED", "new COMPLETED");
        assertThat(mLayout.findViewByPosition(18)).isNotNull();
    }

    @Test
    public void stoppingBeforeTheFirstRecyclerFrameAndRemovingTheNextTargetHaveDistinctOutcomes() {
        mRows.mCount = 80;
        setup(false);
        final List<String> receipts = new ArrayList<>();
        requestCompletion(46, receipts, "stopped");
        mView.stopScroll();
        requestCompletion(39, receipts, "removed");
        mRows.mCount--;
        mRows.notifyItemRemoved(39);
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("stopped INTERRUPTED", "removed TARGET_REMOVED");
    }

    @Test
    public void aStopBetweenAnEditAndTheNextRecyclerFrameCannotRestartTheRequest() {
        mRows.mCount = 70;
        setup(true);
        final List<String> receipts = new ArrayList<>();
        requestCompletion(15, receipts, "stopped");
        mRows.mCount++;
        mRows.notifyItemInserted(0);
        mView.stopScroll();
        ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("stopped INTERRUPTED");
        assertThat(mLayout.findViewByPosition(16)).isNull();
    }

    @Test
    public void aRecyclerRequestFollowsItsMovedItemAndAReplacementCanStartFromItsObserver() {
        mRows.mCount = 70;
        setup(false);
        final List<String> receipts = new ArrayList<>();
        assertThat(mLayout.smoothScrollToPosition(16, new RestartScroll(mLayout, receipts)))
                .isTrue();
        requestCompletion(33, receipts, "second");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts)
                .containsExactly("first REPLACED", "second REPLACED", "third COMPLETED");
        requestCompletion(34, receipts, "moved");
        mRows.notifyItemMoved(34, 48);
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).endsWith("moved COMPLETED");
        assertThat(mLayout.findViewByPosition(48)).isNotNull();
    }

    private static final class RestartScroll implements ScrollCompletion {
        private final PatternLayoutManager mLayout;
        private final List<String> mReceipts;

        RestartScroll(final PatternLayoutManager layout, final List<String> receipts) {
            mLayout = layout;
            mReceipts = receipts;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mReceipts.add("first " + outcome.name());
            mLayout.smoothScrollToPosition(42, new Receipt(mReceipts, "third"));
        }
    }

    private void requestCompletion(
            final int position, final List<String> receipts, final String name) {
        assertThat(mLayout.smoothScrollToPosition(position, new Receipt(receipts, name))).isTrue();
    }

    private static final class Receipt implements ScrollCompletion {
        private final List<String> mReceipts;
        private final String mName;

        Receipt(final List<String> receipts, final String name) {
            mReceipts = receipts;
            mName = name;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mReceipts.add(mName + " " + outcome.name());
        }
    }

    @Test
    public void reversedPixelsPlaceTheActualSparseTileAtAPhysicalInset() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mRows.mCount = 300;
            mLayout = manager(vertical);
            mLayout.setReverseLayout(true);
            mount(vertical);
            final int target = 31;
            mLayout.scrollToPositionWithOffset(target, -13);
            layout(vertical);
            final View tile = mLayout.findViewByPosition(target);
            final int physical = (vertical ? 3 : 5) - 13;
            assertThat(vertical ? tile.getTop() : tile.getLeft()).isEqualTo(physical);
            final long before = mLayout.getScrollOffsetPixels();
            assertThat(before).isNegative();
            mView.scrollBy(vertical ? 0 : 7, vertical ? 7 : 0);
            assertThat(mLayout.getScrollOffsetPixels()).isEqualTo(before + 7);
            assertThat(vertical ? tile.getTop() : tile.getLeft()).isEqualTo(physical - 7);
        }
    }

    @Test
    public void enablingAccessibilityAfterBindingPreservesTheApplicationsHeadingDelegateAndFocus() {
        final AccessibilityManager service = mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(service).setEnabled(false);
        mLayout = manager(true);
        mLayout.setSectionLayoutLookup(
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48)));
        final HeadingRows rows = new HeadingRows(20);
        mount(true, rows);
        final View heading = mLayout.findViewByPosition(0);
        final Button button = heading.findViewById(android.R.id.button1);
        assertThat(button.requestFocus()).isTrue();
        final CoastalHeadingDelegate application = new CoastalHeadingDelegate();
        ViewCompat.setAccessibilityDelegate(heading, application);
        assertThat(heading.createAccessibilityNodeInfo().getCollectionItemInfo()).isNull();

        shadowOf(service).setEnabled(true);
        shadowOf(Looper.getMainLooper()).idle();
        layout(true);
        final AccessibilityNodeInfo info = heading.createAccessibilityNodeInfo();
        assertThat(info.getCollectionItemInfo()).isNotNull();
        assertThat(info.getCollectionItemInfo().getColumnSpan()).isEqualTo(2);
        assertThat(info.getStateDescription().toString()).isEqualTo("Coastal chapter");
        assertThat(mLayout.findViewByPosition(0)).isSameAs(heading);
        assertThat(mView.findFocus()).isSameAs(button);
        final int binds = rows.mHeaderBinds;
        mView.requestLayout();
        layout(true);
        assertThat(rows.mHeaderBinds).isEqualTo(binds);
        mView.setAdapter(null);
        assertThat(ViewCompat.getAccessibilityDelegate(heading)).isSameAs(application);
    }

    @Test
    public void aReusedManagerRefreshesOnlyItsCurrentRecyclerWhenAServiceStarts() {
        final AccessibilityManager service = mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(service).setEnabled(false);
        setup(true);
        mActivity.setContentView(new FrameLayout(mActivity));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mView.isAttachedToWindow()).isFalse();
        layout(true);
        assertThat(mView.isLayoutRequested()).isFalse();
        shadowOf(service).setEnabled(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mView.isLayoutRequested()).isFalse();
        shadowOf(service).setEnabled(false);
        mView.setLayoutManager(null);
        final RecyclerView other = new RecyclerView(mActivity);
        mActivity.setContentView(other);
        other.setLayoutManager(mLayout);
        other.setAdapter(new Rows());
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        other.measure(spec, spec);
        other.layout(0, 0, 200, 200);
        final View first = mLayout.findViewByPosition(0);
        assertThat(first.createAccessibilityNodeInfo().getCollectionItemInfo()).isNull();
        shadowOf(service).setEnabled(true);
        shadowOf(Looper.getMainLooper()).idle();
        other.measure(spec, spec);
        other.layout(0, 0, 200, 200);
        assertThat(first.createAccessibilityNodeInfo().getCollectionItemInfo()).isNotNull();
        assertThat(mLayout.findViewByPosition(0)).isSameAs(first);
    }

    private static final class CoastalHeadingDelegate extends AccessibilityDelegateCompat {
        @Override
        public void onInitializeAccessibilityNodeInfo(
                final View host, final AccessibilityNodeInfoCompat info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setStateDescription("Coastal chapter");
        }
    }

    @Test
    public void reversedViewportReportsSignedTravelAndPhysicalEdgesOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mRows.mCount = 10;
            mLayout = single(vertical);
            mLayout.setReverseLayout(true);
            mount(vertical);
            final ViewportState initial = mLayout.getViewportState();
            assertThat(initial.getFirstVisibleEdgePixels()).isEqualTo(100);
            mView.scrollBy(vertical ? 0 : -51, vertical ? -51 : 0);
            final ViewportState moved = mLayout.getViewportState();
            assertThat(moved.getFirstVisiblePosition()).isZero();
            assertThat(moved.getFirstVisibleEdgePixels()).isEqualTo(151);
            assertThat(mLayout.getScrollOffsetPixels()).isEqualTo(-51);
            assertThat(moved.getScrollOffsetPixels()).isEqualTo(mLayout.getScrollOffsetPixels());
            assertThat(initial.getScrollOffsetPixels()).isZero();
        }
    }

    @Test
    public void independentViewportSnapshotsFollowPatternMotionAndPaddedResizesOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mRows.mCount = 100;
            setup(vertical);
            final Viewports first = new Viewports();
            final Viewports second = new Viewports();
            mLayout.addOnViewportChangedListener(first);
            mLayout.addOnViewportChangedListener(second);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            final ViewportState initial = first.latest();
            assertThat(initial.getItemCount()).isEqualTo(100);
            assertThat(initial.isVertical()).isEqualTo(vertical);
            assertThat(initial.getWidthPixels()).isEqualTo(mView.getWidth() - 12);
            final int calls = first.mValues.size();
            mLayout.removeOnViewportChangedListener(first);
            mView.scrollBy(vertical ? 0 : 32, vertical ? 32 : 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(second.latest().getScrollOffsetPixels()).isEqualTo(32);
            assertThat(initial.getScrollOffsetPixels()).isZero();
            assertThat(first.mValues).hasSize(calls);
            mView.setPadding(16, 3, 7, 9);
            ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);
            assertThat(second.latest().getWidthPixels()).isEqualTo(mView.getWidth() - 23);
            mLayout.removeOnViewportChangedListener(second);
        }
    }

    @Test
    public void movingTheManagerReportsTheNewHostEvenWhenItsCommittedViewportMatches() {
        mRows.mCount = 100;
        setup(true);
        final Viewports reader = new Viewports();
        mLayout.addOnViewportChangedListener(reader);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final ViewportState before = reader.latest();
        assertThat(reader.mHosts).containsOnly(mView);
        assertThat(before.getItemCount()).isEqualTo(100);

        final RecyclerView replacement = new RecyclerView(mActivity);
        moveManagerTo(replacement);
        ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);
        assertThat(reader.latest()).isEqualTo(before);
        assertThat(reader.mHosts.get(reader.mHosts.size() - 1)).isSameAs(replacement);
    }

    @Test
    public void movingTheManagerInsideACallbackSendsRemainingObserversOnlyTheNewHost() {
        mRows.mCount = 100;
        setup(true);
        final RecyclerView replacement = new RecyclerView(mActivity);
        final Viewports reader = new Viewports();
        mLayout.addOnViewportChangedListener(new MoveManager(this, replacement));
        mLayout.addOnViewportChangedListener(reader);
        ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);

        assertThat(reader.mHosts).doesNotContain(mView);
        assertThat(reader.mHosts).contains(replacement);
        assertThat(reader.latest().getItemCount()).isEqualTo(100);
    }

    private void moveManagerTo(final RecyclerView replacement) {
        mView.setLayoutManager(null);
        mActivity.setContentView(replacement);
        replacement.setPadding(5, 3, 7, 9);
        replacement.setItemAnimator(null);
        replacement.setLayoutManager(mLayout);
        replacement.setAdapter(mRows);
    }

    private static final class MoveManager implements OnViewportChangedListener {
        private final PatternLayoutManagerTest mFixture;
        private final RecyclerView mReplacement;

        MoveManager(final PatternLayoutManagerTest fixture, final RecyclerView replacement) {
            mFixture = fixture;
            mReplacement = replacement;
        }

        @Override
        public void onViewportChanged(final View host, final ViewportState value) {
            mFixture.mLayout.removeOnViewportChangedListener(this);
            mFixture.moveManagerTo(mReplacement);
        }
    }

    private static final class Viewports implements OnViewportChangedListener {
        private final List<View> mHosts = new ArrayList<>();
        private final List<ViewportState> mValues = new ArrayList<>();

        @Override
        public void onViewportChanged(final View host, final ViewportState value) {
            mHosts.add(host);
            mValues.add(value);
        }

        ViewportState latest() {
            return mValues.get(mValues.size() - 1);
        }
    }

    @Test
    public void verticalIndexedOffsetKeepsExactLongsAndUsesNormalRecyclerViewScrollBy() {
        checkIndexedOffset(true);
    }

    @Test
    public void horizontalIndexedOffsetKeepsExactLongsAndUsesNormalRecyclerViewScrollBy() {
        checkIndexedOffset(false);
    }

    @Test
    public void pendingIndexedOffsetSurvivesRecreationBeforeTheFirstPlacement() {
        mRows.mCount = 80;
        setup(true);
        mLayout.scrollToPositionWithOffset(37, -19);
        final android.os.Parcelable pending = mLayout.onSaveInstanceState();
        mLayout = manager(true);
        mView.setLayoutManager(mLayout);
        mLayout.onRestoreInstanceState(pending);
        layout(true);
        assertThat(mLayout.findViewByPosition(37).getTop()).isEqualTo(3 - 19);
    }

    private void checkIndexedOffset(final boolean vertical) {
        mRows.mCount = 99000001;
        final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(square));
        mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        4,
                        1f,
                        Collections.singletonList(group));
        mount(vertical);
        final int pos = 41000000;
        mLayout.scrollToPositionWithOffset(pos, -13);
        layout(vertical);
        final View tile = mLayout.findViewByPosition(pos);
        assertThat(vertical ? tile.getTop() : tile.getLeft()).isEqualTo((vertical ? 3 : 5) - 13);
        assertThat(mLayout.getScrollOffsetPixels()).isEqualTo((long) pos * 104 + 13);
        mView.scrollBy(vertical ? 0 : 19, vertical ? 19 : 0);
        assertThat(mLayout.getScrollOffsetPixels()).isEqualTo((long) pos * 104 + 32);
        mLayout.scrollToPositionWithOffset(mRows.mCount - 1, -99);
        layout(vertical);
        final long end = mLayout.getScrollOffsetPixels();
        mView.scrollBy(vertical ? 0 : 123, vertical ? 123 : 0);
        assertThat(mLayout.getScrollOffsetPixels()).isEqualTo(end);
        mView.smoothScrollToPosition(pos);
        mView.stopScroll();
        assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
    }

    @Test
    public void logicalHorizontalPatternRetainsItsAnchorAndFollowsRtlAtRuntime() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        mLayout = single(false);
        mLayout.setUseLogicalDirection(true);
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        mount(false);
        mView.scrollToPosition(14);
        layout(false);
        mView.scrollBy(27, 0);
        assertThat(mLayout.findViewByPosition(14).getLeft()).isEqualTo(5 - 27);
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mView.requestLayout();
        layout(false);
        assertThat(mLayout.findViewByPosition(14).getRight()).isEqualTo(205 + 27);
        assertThat(mLayout.computeScrollVectorForPosition(15).x).isEqualTo(-1);
        mView.scrollBy(-20, 0);
        assertThat(mLayout.findViewByPosition(14).getRight()).isEqualTo(205 + 47);
        mLayout.setReverseLayout(true);
        layout(false);
        assertThat(mLayout.findViewByPosition(0).getLeft()).isEqualTo(5);
    }

    @Test
    public void reverseOrderAndTailAnchorWorkIndependentlyOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            for (final boolean reverse : new boolean[] {true, false}) {
                for (final boolean tail : new boolean[] {true, false}) {
                    mRows.mCount = 10;
                    mLayout = single(vertical);
                    mLayout.setReverseLayout(reverse);
                    mLayout.setStackFromEnd(tail);
                    mount(vertical);
                    final int item = tail ? 9 : 0;
                    final View anchored = mLayout.findViewByPosition(item);
                    final int start = vertical ? 3 : 5;
                    final int end = vertical ? 203 : 205;
                    assertThat(vertical ? anchored.getTop() : anchored.getLeft())
                            .isEqualTo(reverse == tail ? start : end - 100);
                    final int away = (reverse == tail ? 1 : -1) * 51;
                    mView.scrollBy(vertical ? 0 : away, vertical ? away : 0);
                    assertThat(vertical ? anchored.getTop() : anchored.getLeft())
                            .isEqualTo((reverse == tail ? start : end - 100) - away);
                    mView.scrollBy(vertical ? 0 : -away, vertical ? -away : 0);
                    assertThat(mLayout.getPosition(anchored)).isEqualTo(item);
                }
            }
        }
    }

    @Test
    public void restoringAnEmptyGalleryKeepsItsInitialEndAnchorUntilItemsArrive() {
        mRows.mCount = 0;
        mLayout = single(true);
        mLayout.setStackFromEnd(true);
        mount(true);
        final Parcelable saved = mLayout.onSaveInstanceState();
        mLayout = single(true);
        mLayout.setStackFromEnd(true);
        mLayout.onRestoreInstanceState(saved);
        mView.setLayoutManager(mLayout);
        layout(true);
        mRows.mCount = 20;
        mRows.notifyDataSetChanged();
        layout(true);
        final View last = mLayout.findViewByPosition(19);
        assertThat(last).isNotNull();
        assertThat(last.getBottom()).isEqualTo(203);
    }

    @Test
    public void endAnchoredShortContentStaysAtThePaddedEdgeAndRestoredHistoryWins() {
        mLayout = single(true);
        mLayout.setStackFromEnd(true);
        mRows.mCount = 1;
        mount(true);
        assertBounds(0, 5, 103, 105, 203);
        mRows.mCount = 20;
        mRows.notifyDataSetChanged();
        layout(true);
        mView.scrollToPosition(5);
        layout(true);
        mView.scrollBy(0, 33);
        final Parcelable saved = mLayout.onSaveInstanceState();
        mLayout = single(true);
        mLayout.setStackFromEnd(true);
        mLayout.onRestoreInstanceState(saved);
        mView.setLayoutManager(mLayout);
        layout(true);
        assertThat(mLayout.findViewByPosition(5).getTop()).isEqualTo(-30);
    }

    private static PatternLayoutManager single(final boolean vertical) {
        final GridPatternGroupDefinition row =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                0,
                1,
                Collections.singletonList(row));
    }

    @Test
    public void attachedSnapHelperTracksRealFlingsWithoutRecordingQueriesAsActions() {
        mRows.mCount = 45;
        setup(true);
        mView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(112, 212));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        final PatternSnapHelper snap = new PatternSnapHelper();
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
        snap.attachToRecyclerView(mView);
        final ScrollItemState rest = snap.getScrollItemState();
        assertThat(rest.getCurrentPosition()).isZero();
        assertThat(rest.getSettledPosition()).isZero();
        final int forecast = snap.findTargetSnapPosition(mLayout, 0, 1200);
        assertThat(forecast).isEqualTo(2);
        assertThat(snap.getScrollItemState()).isEqualTo(rest);
        assertThat(mView.fling(0, 1200)).isTrue();
        final ScrollItemState moving = snap.getScrollItemState();
        assertThat(moving.getScrollState()).isEqualTo(ScrollState.settling);
        assertThat(moving.getTargetPosition()).isEqualTo(forecast);
        assertThat(moving.getSettledPosition()).isZero();
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        assertThat(snap.getScrollItemState().getSettledPosition())
                .as(
                        "actual snap position %s at %s, offset %s, motion %s",
                        mLayout.getPosition(snap.findSnapView(mLayout)),
                        mView.getHeight(),
                        mView.computeVerticalScrollOffset(),
                        mView.getScrollState())
                .isEqualTo(forecast);
        assertThat(rest.getCurrentPosition()).isZero();
        snap.attachToRecyclerView(null);
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
    }

    @Test
    public void horizontalSnapHelperReadsReplacedSmoothTargetsAndImmediateStops() {
        mRows.mCount = 45;
        setup(false);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mView);
        mView.smoothScrollToPosition(29);
        assertThat(snap.getScrollItemState().getTargetPosition()).isEqualTo(29);
        mView.smoothScrollToPosition(11);
        assertThat(snap.getScrollItemState().getTargetPosition()).isEqualTo(11);
        mView.stopScroll();
        final ScrollItemState stopped = snap.getScrollItemState();
        assertThat(stopped.getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(stopped.getSettledPosition()).isEqualTo(stopped.getCurrentPosition());
        assertThat(stopped.getTargetPosition()).isEqualTo(stopped.getCurrentPosition());
        mRows.mCount = 0;
        mRows.notifyDataSetChanged();
        layout(false);
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
    }

    @Test
    public void verticalSectionPinsTheRealHeadingThroughPushOffAndReverse() {
        verifyPinnedHeader(true);
    }

    @Test
    public void horizontalSectionPinsTheRealHeadingThroughPushOffAndReverse() {
        verifyPinnedHeader(false);
    }

    @Test
    public void coldJumpBindsOnlyTheOwningHeadingAndUpdatesItsRealHolder() {
        final HeadingRows first = new HeadingRows(60_000_001);
        final HeadingRows skipped = new HeadingRows(501);
        final HeadingRows active = new HeadingRows(1000);
        final Rows plain = new Rows();
        plain.mCount = 8;
        final ConcatAdapter collection = new ConcatAdapter(first, skipped, active, plain);
        final RecordingLookup lookup = new RecordingLookup(SectionLayout.rows());
        final SectionLayout grid = SectionLayout.grid(2).withPinnedHeader(48);
        lookup.mLayouts.put(first, grid);
        lookup.mLayouts.put(skipped, grid);
        lookup.mLayouts.put(active, grid);
        mountPinned(true, collection, lookup);
        final int start = first.getItemCount() + skipped.getItemCount();
        mView.scrollToPosition(start + 401);
        layout(196, 172);
        final View header = mLayout.findViewByPosition(start);
        assertThat(header.getTop()).isEqualTo(7);
        assertThat(mLayout.findViewByPosition(start + 401).getTop()).isEqualTo(7);
        assertThat(mView.getChildCount()).isLessThanOrEqualTo(7);
        assertThat(first.mHeaderBinds).isOne();
        assertThat(skipped.mHeaderBinds).isZero();
        assertThat(active.mHeaderBinds).isOne();

        final Button button = header.findViewById(android.R.id.button1);
        active.mLabel = "Updated";
        active.notifyItemChanged(0, "label");
        layout(196, 172);
        assertThat(mLayout.findViewByPosition(start)).isSameAs(header);
        assertThat(button.getText().toString()).isEqualTo("Updated");
        final Rows leading = new Rows();
        leading.mCount = 3;
        collection.addAdapter(0, leading);
        layout(196, 172);
        assertThat(mLayout.findViewByPosition(start + 3)).isSameAs(header);
        assertThat(mLayout.findViewByPosition(start + 404).getTop()).isEqualTo(7);
        assertThat(button.createAccessibilityNodeInfo().isHeading()).isFalse();

        lookup.mLayouts.put(active, SectionLayout.rows());
        mLayout.setSectionLayoutLookup(lookup);
        final AccessibilityNodeInfoCompat displayed =
                AccessibilityNodeInfoCompat.wrap(new AccessibilityNodeInfo());
        mLayout.onInitializeAccessibilityNodeInfoForItem(
                null, new ItemState(collection.getItemCount()), header, displayed);
        assertThat(displayed.isHeading()).isTrue();
        collection.removeAdapter(active);
        layout(196, 172);
        assertThat(mView.findContainingViewHolder(button)).isNull();
        assertThat(mLayout.findViewByPosition(start + 3).createAccessibilityNodeInfo().isHeading())
                .isFalse();
    }

    @Test
    public void anElevatedBodyCardDoesNotReceiveTouchesInsideThePinnedButton() {
        final HeadingRows section = new HeadingRows(30);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mountPinned(true, section, lookup);
        final Clicks bodyClicks = new Clicks();
        final Clicks headingClicks = new Clicks();
        final View header = mLayout.findViewByPosition(0);
        header.setElevation(1f);
        header.setTranslationZ(0.5f);
        final View action = header.findViewById(android.R.id.button1);
        action.setOnClickListener(headingClicks);
        assertThat(action.requestFocus()).isTrue();
        scrollAlong(true, 176);
        for (int i = 0; i < mView.getChildCount(); i++) {
            final View child = mView.getChildAt(i);
            if (child != header) {
                child.setOnClickListener(bodyClicks);
                child.setElevation(4f);
            }
        }
        scrollAlong(true, 1);
        tap(24, 24);
        assertThat(headingClicks.mCount).isOne();
        assertThat(bodyClicks.mCount).isZero();
        assertThat(header.getTranslationZ()).isEqualTo(0.5f);
        header.setElevation(2f);
        mView.getViewTreeObserver().dispatchOnPreDraw();
        tap(24, 24);
        assertThat(headingClicks.mCount).isEqualTo(2);
        scrollAlong(true, -177);
        assertThat(header.getElevation()).isEqualTo(2f);
        assertThat(header.getTranslationZ()).isEqualTo(0.5f);
    }

    private void tap(final float x, final float y) {
        final long down = SystemClock.uptimeMillis();
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            final MotionEvent event = MotionEvent.obtain(down, down + action, action, x, y, 0);
            try {
                mView.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS);
    }

    private static final class Clicks implements View.OnClickListener {
        int mCount;

        @Override
        public void onClick(final View view) {
            mCount++;
        }
    }

    @Test
    public void aHeaderLeavingThePinReturnsToItsOwnNaturalSlotOnReverse() {
        final HeadingRows first = new HeadingRows(5);
        final HeadingRows next = new HeadingRows(8);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mountPinned(true, new ConcatAdapter(first, next), lookup);
        scrollAlong(true, 240);
        final View second = mLayout.findViewByPosition(5);
        assertThat(second.getTop()).isEqualTo(7);
        second.setTranslationX(2f);
        scrollAlong(true, -40);
        assertThat(mLayout.findViewByPosition(5)).isSameAs(second);
        assertThat(second.getTop()).isEqualTo(47);
        assertThat(second.getTranslationX()).isEqualTo(2f);
        assertHeader(mLayout.findViewByPosition(0), true, -9);
        assertThat(next.mHeaderBinds).isOne();

        mView.scrollToPosition(6);
        layout(244, 172);
        assertThat(mLayout.findViewByPosition(5)).isSameAs(second);
        assertThat(second.getWidth()).isEqualTo(224);
        assertThat(second.getHeight()).isEqualTo(48);
        assertThat(second.getTop()).isEqualTo(7);

        final DefaultItemAnimator animator = new DefaultItemAnimator();
        mView.setItemAnimator(animator);
        mView.addItemDecoration(new Insets());
        final RecyclerView.LayoutParams params =
                (RecyclerView.LayoutParams) second.getLayoutParams();
        params.setMargins(2, 2, 2, 2);
        layout(244, 172);
        scrollAlong(true, 12);
        assertThat(mLayout.findViewByPosition(5)).isSameAs(second);
        assertThat(second.getTop()).isEqualTo(7 + 4 + 2);
        assertThat(second.getHeight()).isEqualTo(48 - 4 - 6 - 4);
        assertThat(second.getTranslationX()).isEqualTo(2f);
        assertThat(mView.getItemAnimator()).isSameAs(animator);
    }

    @Test
    public void pinnedSectionRestoresItsFocusedButtonAcrossActivityRecreation() {
        recreateFocusedHeading(true);
    }

    @Test
    public void ordinarySectionRestoresItsFocusedButtonAcrossActivityRecreation() {
        recreateFocusedHeading(false);
    }

    private void recreateFocusedHeading(final boolean pin) {
        final Intent intent = new Intent(mActivity, FocusScreen.class).putExtra("pin", pin);
        try (ActivityController<FocusScreen> screen =
                Robolectric.buildActivity(FocusScreen.class, intent).setup()) {
            screen.get().size();
            final RecyclerView initial = screen.get().mCollection;
            initial.scrollBy(0, pin ? 176 : 16);
            final Button button =
                    initial.getLayoutManager()
                            .findViewByPosition(0)
                            .findViewById(android.R.id.button1);
            assertThat(button.requestFocus()).isTrue();
            assertThat(initial.findFocus()).isSameAs(button);
            assertThat(initial.getChildCount()).isGreaterThan(2);
            final int offset = initial.computeVerticalScrollOffset();
            assertThat(offset).isEqualTo(pin ? 176 : 16);
            screen.recreate();
            screen.get().size();
            final RecyclerView restored = screen.get().mCollection;
            assertThat(restored).isNotSameAs(initial);
            if (pin) assertThat(restored.computeVerticalScrollOffset()).isEqualTo(offset);
            final View header = restored.getLayoutManager().findViewByPosition(0);
            assertThat(restored.findFocus()).isNotSameAs(button);
            assertThat(restored.findFocus()).isSameAs(header.findViewById(android.R.id.button1));
            assertThat(restored.getChildViewHolder(header).getItemId()).isZero();
        }
    }

    public static final class FocusScreen extends Activity {
        RecyclerView mCollection;

        @Override
        protected void onCreate(final Bundle state) {
            super.onCreate(state);
            final boolean pin = getIntent().getBooleanExtra("pin", false);
            final FocusRows cards = new FocusRows();
            cards.setHasStableIds(true);
            mCollection = new RecyclerView(this);
            mCollection.setId(android.R.id.list);
            mCollection.setPadding(9, 7, 11, 13);
            mCollection.setItemAnimator(null);
            final PatternLayoutManager manager = manager(true);
            final SectionLayout grid = SectionLayout.grid(2);
            manager.setSectionLayoutLookup(
                    new RecordingLookup(pin ? grid.withPinnedHeader(48) : grid));
            mCollection.setLayoutManager(manager);
            mCollection.setAdapter(cards);
            setContentView(mCollection, new ViewGroup.LayoutParams(196, 172));
        }

        void size() {
            mCollection.measure(
                    View.MeasureSpec.makeMeasureSpec(196, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(172, View.MeasureSpec.EXACTLY));
            mCollection.layout(0, 0, 196, 172);
        }
    }

    @Test
    public void reversedChapterActionsTrackTheRealHeadingOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final HeadingRows first = new HeadingRows(9);
            final HeadingRows second = new HeadingRows(9);
            final RecordingLookup lookup =
                    new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
            mountPinned(vertical, new ConcatAdapter(first, second), lookup);
            mLayout.setReverseLayout(true);
            final int width = vertical ? 196 : 172;
            final int height = vertical ? 172 : 196;
            layout(width, height);
            final int next = mobi.parchment.R.id.parchment_next_chapter;
            final int previous = mobi.parchment.R.id.parchment_previous_chapter;
            assertThat(advertises(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD)).isTrue();
            assertThat(advertises(next)).isTrue();
            assertThat(mView.performAccessibilityAction(next, null)).isTrue();
            layout(width, height);
            final View heading = mLayout.findViewByPosition(9);
            assertThat(heading).isNotNull();
            assertThat(heading.getLocalVisibleRect(new android.graphics.Rect())).isTrue();
            assertThat(advertises(previous)).isTrue();
            assertThat(advertises(next)).isFalse();
            assertThat(mView.performAccessibilityAction(previous, null)).isTrue();
            layout(width, height);
            assertThat(mLayout.findViewByPosition(0)).isNotNull();
            assertThat(advertises(previous)).isFalse();
        }
    }

    @Test
    public void
            upcomingMediaUsesBothNearestMosaicTilesAndReplacesItsRequestsOnReversalResizeAndClose() {
        final MediaRows rows = new MediaRows();
        mLayout = manager(false);
        mount(false, rows);
        mView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(212, 112));
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final ForecastEvents events = new ForecastEvents();
        final int binds = rows.binds();
        final MediaForecastSubscription observation = RecyclerUpcomingMedia.observe(mView, events);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(rows.binds()).isEqualTo(binds);
        assertThat(events.mLive).hasSize(2);
        final MediaTarget first = events.mLive.get(0);
        assertThat(first.getPosition()).isEqualTo(3);
        assertThat(first.getItemId()).isEqualTo(Long.MIN_VALUE + 3);
        assertThat(first.getWidthPixels()).isEqualTo(48);
        assertThat(first.getHeightPixels()).isEqualTo(48);
        mView.scrollBy(140, 0);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(mLayout.findViewByPosition(3).getWidth()).isEqualTo(first.getWidthPixels());
        assertThat(events.mCancelled).contains(first);
        mView.scrollBy(-1, 0);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(events.mLive).isNotEmpty();
        final MediaTarget backwards = events.mLive.get(0);
        assertThat(backwards.getPosition()).isLessThan(3);
        mView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(212, 140));
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(events.mCancelled).contains(backwards);
        observation.close();
        assertThat(events.mLive).isEmpty();
    }

    @Test
    public void closingAForecastTwiceRemovesOnlyItsListenerAndCancelsQueuedWork() {
        final List<RecyclerView.OnScrollListener> added = new ArrayList<>();
        final List<RecyclerView.OnScrollListener> removed = new ArrayList<>();
        final RecyclerView host =
                new RecyclerView(mActivity) {
                    @Override
                    public void addOnScrollListener(final OnScrollListener listener) {
                        added.add(listener);
                        super.addOnScrollListener(listener);
                    }

                    @Override
                    public void removeOnScrollListener(final OnScrollListener listener) {
                        removed.add(listener);
                        super.removeOnScrollListener(listener);
                    }
                };
        host.setPadding(5, 3, 7, 9);
        host.setLayoutManager(manager(false));
        host.setAdapter(new MediaRows());
        mActivity.setContentView(host, new FrameLayout.LayoutParams(212, 112));
        final ForecastEvents first = new ForecastEvents();
        final ForecastEvents second = new ForecastEvents();
        final MediaForecastSubscription one = RecyclerUpcomingMedia.observe(host, first);
        final MediaForecastSubscription two = RecyclerUpcomingMedia.observe(host, second);
        try {
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(added).hasSize(2);
            assertThat(first.mLive).hasSize(2);
            assertThat(second.mLive).hasSize(2);
            final List<MediaTarget> pending = new ArrayList<>(first.mLive);
            host.scrollBy(140, 0);
            one.close();
            one.close();
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(second.mCancelled).isNotEmpty();
            // Reverse toward the now unbound first group. Only the second subscription should
            // issue new requests.
            host.scrollBy(-1, 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(second.mLive).isNotEmpty();
            assertThat(second.mLive.get(0).getPosition()).isLessThan(pending.get(0).getPosition());
            assertThat(removed).containsExactly(added.get(0));
            assertThat(first.mLive).isEmpty();
            assertThat(first.mCancelled).containsExactlyInAnyOrderElementsOf(pending);
        } finally {
            one.close();
            two.close();
        }
        assertThat(removed).containsExactlyElementsOf(added);
        assertThat(second.mLive).isEmpty();
    }

    @Test
    public void aReversedRecyclerForecastsTheFirstUnboundTilesBeforeAnyMotion() {
        mLayout = manager(false);
        mLayout.setReverseLayout(true);
        verifyMediaEntry(-1);
    }

    @Test
    public void aLogicalRtlRecyclerForecastsInReadingOrderWithEitherReversalSetting() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        for (final boolean reverse : new boolean[] {false, true}) {
            mLayout = manager(false);
            mLayout.setUseLogicalDirection(true);
            mLayout.setReverseLayout(reverse);
            verifyMediaEntry(reverse ? 1 : -1);
        }
    }

    private void verifyMediaEntry(final int forward) {
        final MediaRows rows = new MediaRows();
        mount(false, rows);
        mView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(212, 112));
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final ForecastEvents events = new ForecastEvents();
        final MediaForecastSubscription observation = RecyclerUpcomingMedia.observe(mView, events);
        try {
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(events.mLive).hasSize(2);
            final MediaTarget first = events.mLive.get(0);
            assertThat(mLayout.findViewByPosition(first.getPosition())).isNull();
            mView.scrollBy(140 * forward, 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            final View arrived = mLayout.findViewByPosition(first.getPosition());
            assertThat(arrived).isNotNull();
            assertThat(mView.getChildViewHolder(arrived).getItemId()).isEqualTo(first.getItemId());
            assertThat(arrived.getWidth()).isEqualTo(first.getWidthPixels());
            assertThat(events.mCancelled).contains(first);
            mView.scrollBy(-forward, 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(events.mLive).isNotEmpty();
            assertThat(events.mLive.get(0).getPosition()).isLessThan(first.getPosition());
        } finally {
            observation.close();
        }
    }

    private static final class MediaRows extends Rows {
        MediaRows() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            return Long.MIN_VALUE + position;
        }

        int binds() {
            return ((Rows) this).mBinds;
        }
    }

    private static final class ForecastEvents implements OnUpcomingMediaListener {
        private final List<MediaTarget> mLive = new ArrayList<>();
        private final List<MediaTarget> mCancelled = new ArrayList<>();

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mLive.add(target);
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            assertThat(mLive.remove(target)).isTrue();
            mCancelled.add(target);
        }
    }

    @Test
    public void suppressedLayoutDeclinesChapterActionsUntilMovementIsAvailableAgain() {
        final HeadingRows first = new HeadingRows(5);
        final HeadingRows second = new HeadingRows(5);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mountPinned(true, new ConcatAdapter(first, second), lookup);
        final int next = mobi.parchment.R.id.parchment_next_chapter;
        assertThat(advertises(next)).isTrue();
        mView.suppressLayout(true);
        assertThat(mView.performAccessibilityAction(next, null)).isFalse();
        assertThat(advertises(next)).isFalse();
        mView.suppressLayout(false);
        layout(196, 172);
        assertThat(mLayout.findViewByPosition(0).getTop()).isEqualTo(7);
        assertThat(advertises(next)).isTrue();
        assertThat(mView.performAccessibilityAction(next, null)).isTrue();
        layout(196, 172);
        assertThat(mLayout.findViewByPosition(5).getTop()).isEqualTo(7);
        assertThat(advertises(next)).isFalse();
    }

    @Test
    @Config(sdk = 35)
    public void aSupersedingPlacementDoesNotAnnounceAChapterThatWasAlreadyInView() {
        final View heading = mountWithNextChapterVisible(5);
        final int initialEdge = heading.getTop() - mView.getPaddingTop();
        final TargetEvents events = new TargetEvents();
        heading.setAccessibilityDelegate(events);
        assertThat(
                        mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();

        mLayout.scrollToPositionWithOffset(5, initialEdge);
        layout(196, 172);

        assertThat(mLayout.findViewByPosition(5)).isSameAs(heading);
        assertThat(heading.getTop() - mView.getPaddingTop()).isEqualTo(initialEdge);
        assertThat(events.mAnnouncements).isZero();

        final List<String> receipts = new ArrayList<>();
        requestCompletion(9, receipts, "moving");
        assertThat(
                        mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        layout(196, 172);
        assertThat(mLayout.findViewByPosition(5)).isSameAs(heading);
        assertThat(heading.getTop()).isEqualTo(mView.getPaddingTop());
        assertThat(events.mAnnouncements).isOne();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertThat(receipts).containsExactly("moving REPLACED");
        assertThat(heading.getTop()).isEqualTo(mView.getPaddingTop());
    }

    @Test
    @Config(sdk = 35)
    public void aSmoothScrollSupersedesBothThePendingChapterPlacementAndItsAnnouncement() {
        final View heading = mountWithNextChapterVisible(40);
        final long before = mLayout.getScrollOffsetPixels();
        final TargetEvents events = new TargetEvents();
        heading.setAccessibilityDelegate(events);
        assertThat(
                        mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();

        mView.smoothScrollToPosition(32);
        assertThat(mLayout.isSmoothScrolling()).isTrue();
        layout(196, 172);

        assertThat(events.mAnnouncements).isZero();
        assertThat(mLayout.getScrollOffsetPixels()).isEqualTo(before);
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        assertThat(mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
        final View target = mLayout.findViewByPosition(32);
        assertThat(target).isNotNull();
        assertThat(target.getTop()).isLessThan(mView.getHeight() - mView.getPaddingBottom());
        assertThat(target.getBottom()).isGreaterThan(mView.getPaddingTop());
    }

    private View mountWithNextChapterVisible(final int nextChapterSize) {
        final HeadingRows first = new HeadingRows(5);
        final HeadingRows second = new HeadingRows(nextChapterSize);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mountPinned(true, new ConcatAdapter(first, second), lookup);
        mView.scrollBy(0, 177);
        final View heading = mLayout.findViewByPosition(5);
        assertThat(heading).isNotNull();
        assertThat(heading.getTop()).isGreaterThan(mView.getPaddingTop());
        return heading;
    }

    private static final class TargetEvents extends View.AccessibilityDelegate {
        private int mAnnouncements;

        @Override
        public void sendAccessibilityEvent(final View host, final int eventType) {
            if (eventType == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL) mAnnouncements++;
            super.sendAccessibilityEvent(host, eventType);
        }
    }

    private boolean advertises(final int id) {
        final AccessibilityNodeInfo node = mView.createAccessibilityNodeInfo();
        for (final AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            if (action.getId() == id) return true;
        }
        return false;
    }

    private void verifyPinnedHeader(final boolean vertical) {
        final HeadingRows first = new HeadingRows(5);
        final Rows ordinary = new Rows();
        ordinary.mCount = 8;
        final RecordingLookup lookup = new RecordingLookup(SectionLayout.rows());
        lookup.mLayouts.put(first, SectionLayout.grid(2).withPinnedHeader(48));
        mountPinned(vertical, new ConcatAdapter(first, ordinary), lookup);
        final View header = mLayout.findViewByPosition(0);
        final Button button = header.findViewById(android.R.id.button1);
        assertThat(button.requestFocus()).isTrue();
        final int pad = vertical ? 7 : 9;
        assertHeader(header, vertical, pad);
        scrollAlong(vertical, 16);
        assertHeader(header, vertical, pad);
        scrollAlong(vertical, 160);
        assertHeader(header, vertical, pad);
        scrollAlong(vertical, 24);
        assertHeader(header, vertical, pad - 16);
        assertThat(mView.findFocus()).isSameAs(button);
        assertThat(first.mHeaderBinds).isOne();
        final float x = vertical ? 15 : 10;
        final float y = vertical ? 8 : 15;
        assertThat(mView.findChildViewUnder(x, y)).isSameAs(header);
        assertThat(mView.getChildViewHolder(header).getBindingAdapter()).isSameAs(first);
        final AccessibilityNodeInfo heading = header.createAccessibilityNodeInfo();
        assertThat(heading.isHeading()).isTrue();
        assertThat(heading.getCollectionItemInfo().getRowIndex()).isZero();
        assertThat(heading.getCollectionItemInfo().getColumnIndex()).isZero();
        assertThat(heading.getCollectionItemInfo().getColumnSpan()).isEqualTo(vertical ? 2 : 1);
        assertThat(heading.getCollectionItemInfo().getRowSpan()).isEqualTo(vertical ? 1 : 2);
        final AccessibilityEvent pinned = new AccessibilityEvent();
        mLayout.onInitializeAccessibilityEvent(pinned);
        assertThat(pinned.getFromIndex()).isZero();
        assertThat(pinned.getToIndex()).isGreaterThanOrEqualTo(5);
        scrollAlong(vertical, 32);
        assertThat(mLayout.findViewByPosition(0)).isNull();
        final View next = mLayout.findViewByPosition(5);
        assertThat(vertical ? next.getTop() : next.getLeft()).isEqualTo(pad + 8);
        final AccessibilityEvent departed = new AccessibilityEvent();
        mLayout.onInitializeAccessibilityEvent(departed);
        assertThat(departed.getFromIndex()).isEqualTo(5);
        scrollAlong(vertical, -32);
        assertHeader(mLayout.findViewByPosition(0), vertical, pad - 16);
        scrollAlong(vertical, -200);
        assertHeader(mLayout.findViewByPosition(0), vertical, pad);
    }

    private void assertHeader(final View header, final boolean vertical, final int leading) {
        assertThat(mLayout.findViewByPosition(0)).isSameAs(header).isNotNull();
        assertThat(vertical ? header.getTop() : header.getLeft()).isEqualTo(leading);
        assertThat(vertical ? header.getHeight() : header.getWidth()).isEqualTo(48);
        assertThat(vertical ? header.getWidth() : header.getHeight()).isEqualTo(176);
    }

    private void scrollAlong(final boolean vertical, final int delta) {
        mView.scrollBy(vertical ? 0 : delta, vertical ? delta : 0);
    }

    private void mountPinned(
            final boolean vertical,
            final RecyclerView.Adapter<?> adapter,
            final RecordingLookup lookup) {
        final android.view.accessibility.AccessibilityManager accessibility =
                (android.view.accessibility.AccessibilityManager)
                        mActivity.getSystemService(Activity.ACCESSIBILITY_SERVICE);
        shadowOf(accessibility).setEnabled(true);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        8,
                        1f,
                        Collections.singletonList(group));
        mLayout.setSectionLayoutLookup(lookup);
        final int width = vertical ? 196 : 172;
        final int height = vertical ? 172 : 196;
        mActivity.setContentView(mView, new ViewGroup.LayoutParams(width, height));
        mView.setItemAnimator(null);
        mView.setLayoutManager(mLayout);
        mView.setAdapter(adapter);
        mView.setPadding(9, 7, 11, 13);
        layout(width, height);
    }

    private static final class FocusRows extends HeadingRows {
        FocusRows() {
            super(50);
        }

        @Override
        public int getItemViewType(final int position) {
            return 1;
        }
    }

    private static class HeadingRows extends Rows {
        int mHeaderBinds;
        String mLabel = "More";

        HeadingRows(final int count) {
            mCount = count;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 0 ? 1 : 0;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            if (type == 0) return super.onCreateViewHolder(parent, type);
            final FrameLayout header = new FrameLayout(parent.getContext());
            final Button button = new Button(parent.getContext());
            button.setId(android.R.id.button1);
            button.setFocusableInTouchMode(true);
            header.addView(button);
            return new Holder(header);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            super.onBindViewHolder(holder, position);
            if (position == 0) {
                mHeaderBinds++;
                final Button button = holder.itemView.findViewById(android.R.id.button1);
                button.setText(mLabel);
            }
        }
    }

    @Test
    public void concatSectionsKeepLocalTypesAndBindingsWhenAnInsertShiftsTheirTiles() {
        mRows.mCount = 1;
        final Captions captions = new Captions();
        mLayout = manager(false);
        mount(false, new ConcatAdapter(mRows, captions));
        assertCaption(1, 0);
        assertBounds(1, 5, 55, 53, 103);
        assertCaption(2, 1);

        mRows.mCount++;
        mRows.notifyItemInserted(1);
        layout(false);
        assertThat(mView.findViewHolderForAdapterPosition(1)).isInstanceOf(Holder.class);
        assertCaption(2, 0);
        assertBounds(2, 57, 3, 261, 103);

        mView.scrollBy(5000, 0);
        mView.scrollBy(-5000, 0);
        mRows.mCount--;
        mRows.notifyItemRemoved(1);
        layout(false);
        assertThat(mView.findViewHolderForAdapterPosition(0)).isInstanceOf(Holder.class);
        assertCaption(1, 0);
        assertBounds(1, 5, 55, 53, 103);
        assertCaption(2, 1);
    }

    @Test
    public void sectionRowsGridAndFallbackOwnTheHolderBoundsAndAccessibilityLines() {
        mRows.mCount = 1;
        final Captions captions = new Captions();
        final Rows mosaic = new Rows();
        mosaic.mCount = 3;
        final ConcatAdapter collection = new ConcatAdapter(mRows, captions, mosaic);
        mLayout = manager(true);
        final RecordingLookup lookup = new RecordingLookup(null);
        lookup.mLayouts.put(mRows, SectionLayout.rows());
        lookup.mLayouts.put(captions, SectionLayout.grid(2));
        mLayout.setSectionLayoutLookup(lookup);
        mount(true, collection);
        assertBounds(0, 5, 3, 105, 103);
        assertBounds(1, 5, 107, 53, 155);
        assertBounds(2, 57, 107, 105, 155);
        assertCaption(1, 0);
        assertThat(mLayout.getRowCountForAccessibility(null, new ItemState(12))).isEqualTo(8);
        final int resolved = lookup.mCalls.size();
        mView.scrollBy(0, 45);
        mView.scrollBy(0, -45);
        assertThat(lookup.mCalls).hasSize(resolved);
        assertThat(lookup.mCalls).contains(mRows, captions, mosaic);
        mLayout.scrollToPosition(9);
        layout(true);
        assertThat(mLayout.findViewByPosition(9).getWidth()).isEqualTo(48);

        mLayout.setPatternChapterStarts(1);
        mLayout.setSectionLayoutLookup(null);
        mView.scrollToPosition(0);
        layout(true);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 5, 55, 53, 103);
    }

    @Test
    public void replacingTheLookupInsideItsFirstCallUsesTheReplacementForThisLayout() {
        verifyChangedLookup(new GridLookup(2));
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 57, 3, 105, 51);
    }

    @Test
    public void clearingTheLookupInsideItsFirstCallResumesTheManualChapterStarts() {
        verifyChangedLookup(null);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 5, 55, 53, 103);
    }

    private void verifyChangedLookup(final SectionLayoutLookup<RecyclerView.Adapter<?>> next) {
        mRows.mCount = 2;
        final Rows tail = new Rows();
        tail.mCount = 5;
        mLayout = manager(true);
        mLayout.setPatternChapterStarts(1);
        final ReplacingLookup old = new ReplacingLookup(mLayout, next);
        mLayout.setSectionLayoutLookup(old);
        mount(true, new ConcatAdapter(mRows, tail));
        assertThat(old.mCalls).isEqualTo(1);
    }

    @Test
    public void clearingTheLookupFromAChildCountSkipsAllOldLookupsInNestedPrefetch() {
        final ClearingRows lead = new ClearingRows();
        mRows.mCount = 2;
        mLayout = manager(true);
        mLayout.setPatternChapterStarts(1);
        final ConcatAdapter collection = new ConcatAdapter(lead, mRows);
        mount(true, collection);
        final RecordingLookup old = new RecordingLookup(SectionLayout.rows());
        mLayout.setSectionLayoutLookup(old);
        lead.mManager = mLayout;
        final Registry initial = new Registry();
        mLayout.collectInitialPrefetchPositions(collection.getItemCount(), initial);
        assertThat(old.mCalls).isEmpty();
        assertThat(initial.mPositions).containsExactly(0);
        layout(true);
        assertBounds(1, 5, 55, 53, 103);
    }

    private static final class ClearingRows extends Rows {
        PatternLayoutManager mManager;

        @Override
        public int getItemCount() {
            if (mManager != null) {
                mManager.setSectionLayoutLookup(null);
                mManager = null;
            }
            return super.getItemCount();
        }
    }

    @Test
    public void repeatedlyReplacingTheLookupStopsAfterTwoReadsAndRetriesAtTheNextLayout() {
        mRows.mCount = 2;
        final Rows tail = new Rows();
        tail.mCount = 5;
        mLayout = manager(true);
        mount(true, new ConcatAdapter(mRows, tail));
        final ShadowLooper main = shadowOf(Looper.getMainLooper());
        main.idleFor(100, TimeUnit.MILLISECONDS);
        final RefreshingLookup lookup = new RefreshingLookup(mLayout);
        mLayout.setSectionLayoutLookup(lookup);
        for (int task = 0; task < 30 && lookup.mCalls == 0; task++) main.runOneTask();
        assertThat(lookup.mCalls).isEqualTo(2);
        final int width = mView.getWidth() - mView.getPaddingLeft() - mView.getPaddingRight();
        assertThat(mLayout.findViewByPosition(0).getWidth()).isLessThan(width);
        lookup.mChanging = false;
        main.idleFor(100, TimeUnit.MILLISECONDS);
        assertThat(mLayout.findViewByPosition(0).getWidth()).isEqualTo(width);
    }

    private static final class RecordingLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        final List<RecyclerView.Adapter<?>> mCalls = new ArrayList<>();
        final IdentityHashMap<RecyclerView.Adapter<?>, SectionLayout> mLayouts =
                new IdentityHashMap<>();
        final SectionLayout mFallback;

        RecordingLookup(final SectionLayout fallback) {
            mFallback = fallback;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            mCalls.add(child);
            return mLayouts.containsKey(child) ? mLayouts.get(child) : mFallback;
        }
    }

    private static final class GridLookup implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        int mLanes;

        GridLookup(final int lanes) {
            mLanes = lanes;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return SectionLayout.grid(mLanes);
        }
    }

    @Test
    public void removingTheAdapterDuringNestedPrefetchRegistersNoPositions() {
        mLayout = manager(true);
        mount(true);
        final Registry initial = new Registry();
        mLayout.setSectionLayoutLookup(new RemovingAdapter(mView));
        mLayout.collectInitialPrefetchPositions(mRows.getItemCount(), initial);
        assertThat(mView.getAdapter()).isNull();
        assertThat(initial.mPositions).isEmpty();
    }

    private static final class RemovingAdapter
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final RecyclerView mView;

        RemovingAdapter(final RecyclerView view) {
            mView = view;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            mView.setAdapter(null);
            return SectionLayout.rows();
        }
    }

    private static final class RefreshingLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        final PatternLayoutManager mManager;
        int mCalls;
        boolean mChanging = true;

        RefreshingLookup(final PatternLayoutManager manager) {
            mManager = manager;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            mCalls++;
            if (mChanging) mManager.setSectionLayoutLookup(this);
            return SectionLayout.rows();
        }
    }

    private static final class ReplacingLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final PatternLayoutManager mManager;
        private final SectionLayoutLookup<RecyclerView.Adapter<?>> mNext;
        private int mCalls;

        ReplacingLookup(
                final PatternLayoutManager manager,
                final SectionLayoutLookup<RecyclerView.Adapter<?>> next) {
            mManager = manager;
            mNext = next;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            if (++mCalls == 1) mManager.setSectionLayoutLookup(mNext);
            return SectionLayout.rows();
        }
    }

    @Test
    public void sameSizeChildReplacementRefreshesPrefetchWithoutChangingAttachedGeometry() {
        final Rows first = new Rows();
        first.mCount = 2;
        final Rows replacement = new Rows();
        replacement.mCount = 2;
        mRows.mCount = 10;
        final ConcatAdapter collection = new ConcatAdapter(first, mRows);
        mLayout = manager(true);
        final RecordingLookup lookup = new RecordingLookup(SectionLayout.rows());
        lookup.mLayouts.put(replacement, SectionLayout.grid(2));
        mLayout.setSectionLayoutLookup(lookup);
        mount(true, collection);
        assertBounds(0, 5, 3, 105, 103);
        collection.removeAdapter(first);
        collection.addAdapter(0, replacement);
        final Registry adjacent = new Registry();
        mLayout.collectAdjacentPrefetchPositions(0, 1, new ItemState(12), adjacent);
        assertThat(adjacent.mPositions).isEmpty();
        final Registry initial = new Registry();
        mLayout.collectInitialPrefetchPositions(12, initial);
        assertThat(initial.mPositions).containsExactly(0, 1);
        assertThat(mLayout.getColumnCountForAccessibility(null, new ItemState(12))).isEqualTo(1);
        layout(true);
        assertThat(mLayout.getColumnCountForAccessibility(null, new ItemState(12))).isEqualTo(2);
        mLayout.scrollToPosition(0);
        layout(true);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 57, 3, 105, 51);
        mView.setAdapter(mRows);
        layout(true);
        assertBounds(0, 5, 3, 105, 103);
    }

    @Test
    public void movedConcatSectionPreservesItsLocalAnchorAndPixelOffset() {
        final Rows lead = new Rows();
        lead.mCount = 6;
        final Rows album = new Rows();
        album.mCount = 20;
        final Rows tail = new Rows();
        tail.mCount = 10;
        final ConcatAdapter collection = new ConcatAdapter(lead, album, tail);
        mLayout = manager(true);
        mLayout.setSectionLayoutLookup(new GridLookup(2));
        mount(true, collection);
        mLayout.scrollToPosition(10);
        layout(true);
        mView.scrollBy(0, 11);
        assertBounds(10, 5, -8, 53, 40);
        collection.removeAdapter(album);
        collection.addAdapter(album);
        layout(true);
        assertBounds(20, 5, -8, 53, 40);
        assertThat(mView.findViewHolderForAdapterPosition(20).getBindingAdapter()).isSameAs(album);
        lead.mCount++;
        lead.notifyItemInserted(0);
        layout(212, 212);
        assertBounds(21, 5, -8, 103, 90);
        assertThat(mView.findViewHolderForAdapterPosition(21).getBindingAdapterPosition())
                .isEqualTo(4);
    }

    @Test
    public void aFullChildRefreshRestoresItsStableIdAndReapplyingALookupReplacesItsRules() {
        final StableRows photos = new StableRows();
        final GridLookup lookup = new GridLookup(2);
        mLayout = manager(true);
        mLayout.setSectionLayoutLookup(lookup);
        mount(true, photos);
        mLayout.scrollToPosition(12);
        layout(true);
        mView.scrollBy(0, 11);
        assertBounds(12, 5, -8, 53, 40);
        photos.mLeading = 2;
        photos.notifyDataSetChanged();
        layout(true);
        assertBounds(14, 5, -8, 53, 40);
        assertThat(mView.findViewHolderForAdapterPosition(14).getItemId()).isEqualTo(12);
        lookup.mLanes = 1;
        photos.notifyItemChanged(14);
        final Registry registry = new Registry();
        mLayout.collectInitialPrefetchPositions(photos.getItemCount(), registry);
        assertThat(registry.mPositions).containsExactly(14, 15);
        layout(true);
        assertBounds(14, 5, -8, 53, 40);
        mLayout.setSectionLayoutLookup(lookup);
        layout(true);
        assertBounds(14, 5, -8, 105, 92);
    }

    private static final class StableRows extends Rows {
        private int mLeading;

        StableRows() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            return position - (long) mLeading;
        }
    }

    @Test
    public void changingManagersOnADetachedHostReleasesAdapterObservation() {
        mLayout = manager(true);
        mLayout.setSectionLayoutLookup(new GridLookup(1));
        mView.setAdapter(mRows);
        mView.setLayoutManager(mLayout);
        layout(112, 212);
        mView.setLayoutManager(null);
        mView.setAdapter(null);
        assertRowsReleased();
    }

    @Test
    public void uninstallingTheManagerBeforeTheAdapterReleasesTheOldRows() {
        setup(true);
        assertThat(mLayout.committedScenes(mView)).isNotNull();
        mView.setLayoutManager(null);
        mView.setAdapter(null);
        assertRowsReleased();
    }

    @Test
    public void clearingTheAdapterFirstReleasesThePreviousSectionRows() {
        mLayout = manager(true);
        mLayout.setSectionLayoutLookup(new GridLookup(1));
        mount(true);
        mView.setAdapter(null);
        mView.setLayoutManager(null);
        assertRowsReleased();
    }

    private void assertRowsReleased() {
        assertThat(mRows.hasObservers()).isFalse();
        // Inspect the references directly so the assertion does not depend on GC timing.
        final Object adapter = ReflectionHelpers.getField(mLayout, "mAdapter");
        assertThat(adapter).isNotSameAs(mRows);
        final Object scenes = ReflectionHelpers.getField(mLayout, "mCommittedScenes");
        assertThat(scenes).isNull();
        final Object cache = ReflectionHelpers.getField(mLayout, "mSectionCache");
        assertNoSectionReference(ReflectionHelpers.getField(cache, "mRequestedSnapshot"));
        assertNoSectionReference(ReflectionHelpers.getField(cache, "mLayoutSnapshot"));
    }

    private void assertNoSectionReference(final Object snapshot) {
        if (snapshot == null) return;
        final Object sections = ReflectionHelpers.getField(snapshot, "mSections");
        if (sections == null) return;
        final List<?> children = ReflectionHelpers.getField(sections, "mChildren");
        assertThat(children.contains(mRows)).isFalse();
    }

    @Test
    public void temporaryDetachPreservesTheAnchorAndSupportsManagerReuse() {
        mLayout = manager(true);
        mLayout.setSectionLayoutLookup(new GridLookup(1));
        mount(true);
        mLayout.scrollToPositionWithOffset(21, 0);
        layout(true);
        assertThat(mLayout.findViewByPosition(21).getTop()).isEqualTo(3);
        mActivity.setContentView(new FrameLayout(mActivity));
        assertThat(mView.isAttachedToWindow()).isFalse();
        assertThat(mLayout.committedScenes(mView)).isNull();
        mActivity.setContentView(mView);
        layout(true);
        assertThat(mLayout.findViewByPosition(21).getTop()).isEqualTo(3);

        mView.setLayoutManager(null);
        mView.setAdapter(null);
        final RecyclerView other = new RecyclerView(mActivity);
        final Rows replacement = new Rows();
        replacement.mCount = 3;
        other.setAdapter(replacement);
        other.setLayoutManager(mLayout);
        mActivity.setContentView(other);
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        other.measure(spec, spec);
        other.layout(0, 0, 200, 200);
        assertThat(mLayout.getItemCount()).isEqualTo(3);
        assertThat(replacement.mBinds).isPositive();
        assertThat(mRows.hasObservers()).isFalse();
        assertThat(mLayout.committedScenes(other)).isNotNull();
        assertThat(mLayout.committedScenes(mView)).isNull();
    }

    private void assertCaption(final int global, final int local) {
        final RecyclerView.ViewHolder holder = mView.findViewHolderForAdapterPosition(global);
        assertThat(holder).isInstanceOf(Caption.class);
        assertThat(holder.getBindingAdapterPosition()).isEqualTo(local);
        assertThat(((TextView) holder.itemView).getText().toString()).isEqualTo("Caption " + local);
    }

    private static final class Caption extends RecyclerView.ViewHolder {
        Caption(final TextView label) {
            super(label);
        }
    }

    private static final class Captions extends RecyclerView.Adapter<Caption> {
        @Override
        public int getItemCount() {
            return 8;
        }

        @Override
        public Caption onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Caption(new TextView(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Caption caption, final int position) {
            ((TextView) caption.itemView).setText("Caption " + position);
        }
    }

    @Test
    public void horizontalGroupsUseCoreTileBoundsPaddingAndARealRecycler() {
        setup(false);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 5, 55, 53, 103);
        assertBounds(2, 57, 3, 261, 103);
        final View survivor = mLayout.findViewByPosition(2);
        final int binds = mRows.mBinds;
        mView.scrollBy(20, 10);
        assertThat(mLayout.findViewByPosition(2)).isSameAs(survivor);
        assertThat(mRows.mBinds).isEqualTo(binds);
        assertBounds(2, 37, 3, 241, 103);
        mView.scrollBy(50000, 0);
        assertThat(mView.getChildCount()).isLessThanOrEqualTo(5);
        assertThat(mRows.mBinds - binds).isLessThanOrEqualTo(5);
        mView.scrollBy(-50020, 0);
        assertBounds(0, 5, 3, 53, 51);
    }

    @Test
    public void prefetchRegistersOnlyTheAdjacentPairAtItsPaddedPixelDistance() {
        setup(false);
        final Registry registry = new Registry();
        final ItemState state = new ItemState(mRows.mCount);
        final int binds = mRows.mBinds;
        mLayout.collectAdjacentPrefetchPositions(3, 0, state, registry);
        assertThat(registry.mPositions).containsExactly(3, 4);
        assertThat(registry.mDistances).containsExactly(60, 60);
        assertThat(mRows.mBinds).isEqualTo(binds);
        assertThat(mView.getChildCount()).isEqualTo(3);
        mView.scrollBy(130, 0);
        registry.clear();
        mLayout.collectAdjacentPrefetchPositions(-3, 0, state, registry);
        assertThat(registry.mPositions).containsExactly(0, 1);
        assertThat(registry.mDistances).containsExactly(82, 82);
    }

    @Test
    public void verticalPrefetchStopsAtPartialGroupsAndSkipsStaleAndIdleRequests() {
        mRows.mCount = 4;
        setup(true);
        final Registry registry = new Registry();
        final ItemState state = new ItemState(mRows.mCount);
        mLayout.collectAdjacentPrefetchPositions(3, 0, state, registry);
        mLayout.collectAdjacentPrefetchPositions(0, -3, state, registry);
        mLayout.collectAdjacentPrefetchPositions(0, 3, new ItemState(6), registry);
        state.mPreLayout = true;
        mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        assertThat(registry.mPositions).isEmpty();
        state.mPreLayout = false;
        mLayout.collectInitialPrefetchPositions(6, new Registry());
        mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        assertThat(registry.mPositions).containsExactly(3);
        assertThat(registry.mDistances).containsExactly(60);
        registry.clear();
        mView.scrollToPosition(3);
        mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        layout(true);
        mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        assertThat(registry.mPositions).isEmpty();
    }

    @Test
    public void nestedInitialPrefetchUsesTheFirstSpatialColumnAndClampsAPendingTarget() {
        final List<GridPatternItemDefinition> tiles =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 8, 2, 1),
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1));
        mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL,
                        4,
                        1f,
                        Collections.singletonList(new GridPatternGroupDefinition(false, tiles)));
        final Registry registry = new Registry();
        mLayout.collectInitialPrefetchPositions(0, registry);
        assertThat(registry.mPositions).isEmpty();
        mLayout.collectInitialPrefetchPositions(9, registry);
        assertThat(registry.mPositions).containsExactly(1, 2);
        assertThat(registry.mDistances).containsExactly(0, 0);
        registry.clear();
        mLayout.scrollToPosition(100);
        mLayout.collectInitialPrefetchPositions(8, registry);
        assertThat(registry.mPositions).containsExactly(7);
        assertThat(mRows.mBinds).isZero();
    }

    @Test
    public void androidXNestedPrefetchReusesTwoSharedPoolHoldersAndRespectsDisable()
            throws ReflectiveOperationException {
        final RecyclerView.RecycledViewPool pool = new RecyclerView.RecycledViewPool();
        final RecyclerView sibling = new RecyclerView(mActivity);
        sibling.setRecycledViewPool(pool);
        sibling.setAdapter(mRows);
        pool.putRecycledView(mRows.createViewHolder(sibling, 0));
        pool.putRecycledView(mRows.createViewHolder(sibling, 0));
        mLayout = manager(false);
        mView.setRecycledViewPool(pool);
        mView.setLayoutManager(mLayout);
        mView.setAdapter(mRows);
        assertThat(mRows.mBinds).isZero();
        mLayout.setItemPrefetchEnabled(false);
        nestedPrefetch(mView);
        assertThat(pool.getRecycledViewCount(0)).isEqualTo(2);
        assertThat(mRows.mBinds).isZero();
        mLayout.setItemPrefetchEnabled(true);
        nestedPrefetch(mView);
        assertThat(mView.getChildCount()).isZero();
        assertThat(pool.getRecycledViewCount(0)).isZero();
        assertThat(mRows.mBinds).isEqualTo(2);
        assertThat(mRows.mCreates).isEqualTo(2);
        mView.setPadding(5, 3, 7, 9);
        layout(false);
        assertThat(mRows.mBinds).isEqualTo(3);
        assertThat(mView.getChildCount()).isEqualTo(3);
    }

    private static void nestedPrefetch(final RecyclerView inner)
            throws ReflectiveOperationException {
        final Class<?> gapWorker = Class.forName("androidx.recyclerview.widget.GapWorker");
        final Constructor<?> constructor = gapWorker.getDeclaredConstructor();
        constructor.setAccessible(true);
        final Method prefetch =
                gapWorker.getDeclaredMethod(
                        "prefetchInnerRecyclerViewWithDeadline", RecyclerView.class, long.class);
        prefetch.setAccessible(true);
        prefetch.invoke(constructor.newInstance(), inner, Long.MAX_VALUE);
    }

    @Test
    public void restoringADeepPanoramaPrefetchesTheTileAtTheSavedWindow() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final List<GridPatternGroupDefinition> groups =
                Collections.singletonList(new GridPatternGroupDefinition(false, tiles));
        mLayout = new PatternLayoutManager(RecyclerView.HORIZONTAL, 0, 1f, groups);
        mount(false);
        mView.scrollToPosition(950);
        layout(false);
        final Parcelable saved = mLayout.onSaveInstanceState();
        final PatternLayoutManager restored =
                new PatternLayoutManager(RecyclerView.HORIZONTAL, 0, 1f, groups);
        restored.onRestoreInstanceState(saved);
        final Registry registry = new Registry();
        restored.collectInitialPrefetchPositions(mRows.mCount, registry);
        assertThat(registry.mPositions).containsExactly(950);
        registry.clear();
        restored.collectInitialPrefetchPositions(600, registry);
        assertThat(registry.mPositions).containsExactly(599);
    }

    private static final class Registry
            implements RecyclerView.LayoutManager.LayoutPrefetchRegistry {
        private final List<Integer> mPositions = new ArrayList<>();
        private final List<Integer> mDistances = new ArrayList<>();

        @Override
        public void addPosition(final int position, final int distance) {
            mPositions.add(position);
            mDistances.add(distance);
        }

        private void clear() {
            mPositions.clear();
            mDistances.clear();
        }
    }

    private static final class ItemState extends RecyclerView.State {
        private final int mCount;
        private boolean mPreLayout;

        private ItemState(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public boolean isPreLayout() {
            return mPreLayout;
        }
    }

    @Test
    public void aChapterLimitsUnmeasuredPrefetchAndBecomesTheNextFlingTarget() {
        mLayout = manager(true);
        final int[] starts = {0, 1};
        mLayout.setPatternChapterStarts(starts);
        starts[1] = 2;
        final Registry registry = new Registry();
        mLayout.collectInitialPrefetchPositions(6, registry);
        assertThat(registry.mPositions).containsExactly(0);
        assertThat(mRows.mBinds).isZero();

        mount(true);
        assertBounds(1, 5, 55, 53, 103);
        assertBounds(2, 57, 55, 105, 103);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mView);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, 900)).isEqualTo(1);
        mView.scrollBy(0, 52);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, -900)).isZero();

        mView.scrollBy(0, -52);
        mLayout.setPatternChapterStarts();
        layout(true);
        assertBounds(1, 57, 3, 105, 51);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, 900)).isEqualTo(2);
    }

    @Test
    public void returningDataUsesNewChapterDimensionsAfterAnEmptyLayout() {
        mRows.mCount = 4;
        setup(true);
        final ItemState state = new ItemState(4);
        assertThat(mLayout.getRowCountForAccessibility(null, state)).isEqualTo(4);
        mRows.mCount = 0;
        mRows.notifyDataSetChanged();
        layout(true);

        mRows.mCount = 4;
        mLayout.setPatternChapterStarts(2);
        mRows.notifyDataSetChanged();
        assertThat(mLayout.getRowCountForAccessibility(null, state)).isEqualTo(2);
        layout(true);
        assertThat(mLayout.getRowCountForAccessibility(null, state)).isEqualTo(2);
    }

    @Test
    public void aDistantHorizontalChapterRestoresItsPixelOffsetAfterAnEarlierInsertion() {
        final int chapter = 1_000_001;
        mRows.mCount = 0;
        mLayout = manager(false);
        mLayout.setPatternChapterStarts(1, chapter);
        mount(false);
        assertThat(mView.getChildCount()).isZero();
        mRows.mCount = chapter + 100;
        mRows.notifyDataSetChanged();
        mView.scrollToPosition(chapter);
        layout(false);
        assertBounds(chapter, 5, 3, 53, 51);
        assertThat(mRows.mBinds).isLessThanOrEqualTo(5);
        mView.scrollBy(17, 0);
        mRows.mCount++;
        mLayout.setPatternChapterStarts(2, chapter + 1);
        mRows.notifyItemInserted(0);
        layout(false);
        assertBounds(chapter + 1, -12, 3, 36, 51);
        final Parcelable saved = mLayout.onSaveInstanceState();

        mLayout = manager(false);
        mLayout.setPatternChapterStarts(2, chapter + 1);
        mView.setLayoutManager(mLayout);
        mLayout.onRestoreInstanceState(saved);
        layout(212, 212);
        assertBounds(chapter + 1, -12, 3, 86, 101);
        mView.scrollBy(-100, 0);
        assertBounds(chapter, -14, 3, 84, 101);
        assertBounds(chapter + 1, 88, 3, 186, 101);
    }

    @Test
    public void verticalGroupsSnapOncePerGroupAndRespectTheScrollEdges() {
        setup(true);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 57, 3, 105, 51);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mView);
        mView.scrollBy(0, 34);
        final View nearest = snap.findSnapView(mLayout);
        assertThat(mLayout.getPosition(nearest)).isEqualTo(2);
        assertThat(snap.calculateDistanceToFinalSnap(mLayout, nearest)).containsExactly(0, 18);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, 900)).isEqualTo(2);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, -900)).isZero();
        mView.scrollBy(0, Integer.MAX_VALUE);
        final View end = snap.findSnapView(mLayout);
        assertThat(snap.calculateDistanceToFinalSnap(mLayout, end)).containsExactly(0, 0);
        assertThat(mView.canScrollVertically(1)).isFalse();
        mView.scrollBy(0, Integer.MIN_VALUE);
        assertThat(mView.canScrollVertically(-1)).isFalse();
    }

    @Test
    public void editRestoreAndEmptyStatesKeepPositionsAndPixelRemainderInBounds() {
        setup(false);
        mView.scrollToPosition(121);
        layout(false);
        assertThat(mLayout.findViewByPosition(121)).isNotNull();
        mView.scrollBy(17, 0);
        final int first = mLayout.getPosition(mView.getChildAt(0));
        final int left = mView.getChildAt(0).getLeft();
        final Parcelable saved = mLayout.onSaveInstanceState();
        mLayout = manager(false);
        mView.setLayoutManager(mLayout);
        mRows.mCount = 0;
        mRows.notifyDataSetChanged();
        mLayout.onRestoreInstanceState(saved);
        layout(false);
        assertThat(mView.getChildCount()).isZero();
        mRows.mCount = 3000;
        mRows.notifyDataSetChanged();
        layout(false);
        assertThat(mLayout.findViewByPosition(first).getLeft()).isEqualTo(left);
        mRows.mCount++;
        mRows.notifyItemInserted(0);
        layout(false);
        assertThat(mLayout.findViewByPosition(first + 1)).isNotNull();
        mRows.mCount = 1;
        mRows.notifyDataSetChanged();
        layout(false);
        assertThat(mView.getChildCount()).isOne();
        assertBounds(0, 5, 3, 53, 51);
    }

    @Test
    public void groupWithManyTilesAttachesOnlyIntersectionsAndCanRevealAnInteriorTile() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, tiles);
        mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        mount(false);
        assertThat(mView.getChildCount()).isEqualTo(2);
        mView.scrollToPosition(950);
        layout(false);
        assertBounds(950, 5, 3, 105, 103);
        assertThat(mRows.mBinds).isLessThanOrEqualTo(4);
        final AccessibilityEvent event = new AccessibilityEvent();
        mLayout.onInitializeAccessibilityEvent(event);
        assertThat(event.getFromIndex()).isEqualTo(950);
        assertThat(event.getToIndex()).isEqualTo(951);
    }

    @Test
    public void collectionAndItemBoundsDescribeRealPatternRowsColumnsAndSpans() {
        final android.view.accessibility.AccessibilityManager accessibility =
                (android.view.accessibility.AccessibilityManager)
                        mActivity.getSystemService(Activity.ACCESSIBILITY_SERVICE);
        org.robolectric.Shadows.shadowOf(accessibility).setEnabled(true);
        setup(true);
        final android.view.accessibility.AccessibilityNodeInfo.CollectionInfo collection =
                mView.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getColumnCount()).isEqualTo(2);
        assertThat(collection.getRowCount()).isEqualTo(3000);
        final android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo item =
                mLayout.findViewByPosition(2).createAccessibilityNodeInfo().getCollectionItemInfo();
        assertThat(item.getColumnIndex()).isZero();
        assertThat(item.getRowIndex()).isEqualTo(1);
        assertThat(item.getRowSpan()).isEqualTo(2);
        assertThat(item.getColumnSpan()).isEqualTo(1);
    }

    @Test
    public void focusSearchRevealsTheNextTileAndStopsAtTheLastItem() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, tiles);
        mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        mRows.mCount = 6;
        mount(false);
        final View second = mLayout.findViewByPosition(1);
        second.setFocusableInTouchMode(true);
        assertThat(second.requestFocus()).isTrue();
        final View next = mView.focusSearch(second, View.FOCUS_RIGHT);
        assertThat(next).isSameAs(mLayout.findViewByPosition(2)).isNotNull();
        final AccessibilityEvent visible = new AccessibilityEvent();
        mLayout.onInitializeAccessibilityEvent(visible);
        assertThat(visible.getToIndex()).isEqualTo(1);
        mView.scrollToPosition(5);
        layout(false);
        final View last = mLayout.findViewByPosition(5);
        assertThat(mView.focusSearch(last, View.FOCUS_RIGHT)).isNull();
    }

    @Test
    public void rtlKeepsPhysicalCoordinatesAndMarginsAndDecorationsInsideEachTile() {
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mView.addItemDecoration(new Insets());
        mRows.mMargin = 2;
        setup(false);
        assertBounds(0, 10, 9, 46, 43);
        assertBounds(1, 10, 61, 46, 95);
        mView.scrollBy(10, 0);
        assertBounds(0, 0, 9, 36, 43);
    }

    @Test
    public void maximumCountPartialFinalGroupHasReachableTilesAndBoundedMetadata() {
        mRows.mCount = Integer.MAX_VALUE;
        setup(false);
        mView.scrollToPosition(Integer.MAX_VALUE - 1);
        layout(false);
        final View last = mLayout.findViewByPosition(Integer.MAX_VALUE - 1);
        assertThat(last).isNotNull();
        assertThat(last.getRight()).isEqualTo(205);
        assertThat(mView.canScrollHorizontally(1)).isFalse();
        assertThat(mRows.mBinds).isLessThanOrEqualTo(8);
    }

    private static final class Insets extends RecyclerView.ItemDecoration {
        @Override
        public void getItemOffsets(
                final android.graphics.Rect rect,
                final View view,
                final RecyclerView parent,
                final RecyclerView.State state) {
            rect.set(3, 4, 5, 6);
        }
    }

    private void setup(final boolean vertical) {
        mLayout = manager(vertical);
        mount(vertical);
    }

    private void mount(final boolean vertical) {
        mount(vertical, mRows);
    }

    @Test
    public void
            focusSearchFailedAlignsForwardAndBackwardWithReverseOrderAndRecyclesOffscreenViews() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mRows.mCount = 20;
            mLayout = single(vertical);
            mLayout.setReverseLayout(true);
            mount(vertical);
            mLayout.scrollToPositionWithOffset(6, 0);
            layout(vertical);

            // Under reverseLayout, scrollToPositionWithOffset(6, 0) places tile 6 at physical
            // top/left (start of reading order) and tile 5 at physical bottom/right (end of
            // reading order). FOCUS_FORWARD from tile 5 must reveal tile 4 (lower position,
            // physically further down/right) and recycle extra off-screen tiles (e.g. tile 3).
            final int visibleBefore = mLayout.getChildCount();
            assertThat(visibleBefore).isEqualTo(2);
            final View bottomOrRight = mLayout.findViewByPosition(5);
            assertThat(bottomOrRight).isNotNull();
            assertThat(bottomOrRight.requestFocus()).isTrue();

            final View forwardTarget = mView.focusSearch(bottomOrRight, View.FOCUS_FORWARD);
            assertThat(forwardTarget).isNotNull();
            assertThat(mLayout.getPosition(forwardTarget)).isEqualTo(4);
            assertThat(mLayout.getChildCount()).isEqualTo(visibleBefore + 1);
            assertThat(mLayout.findViewByPosition(3)).isNull();

            // Reset layout and verify FOCUS_BACKWARD from tile 6 reveals tile 7 (higher position,
            // physically further up/left) and recycles extra off-screen tiles (e.g. tile 8).
            mLayout.scrollToPositionWithOffset(6, 0);
            layout(vertical);
            final View topOrLeft = mLayout.findViewByPosition(6);
            assertThat(topOrLeft).isNotNull();
            assertThat(topOrLeft.requestFocus()).isTrue();
            final View backwardTarget = mView.focusSearch(topOrLeft, View.FOCUS_BACKWARD);
            assertThat(backwardTarget).isNotNull();
            assertThat(mLayout.getPosition(backwardTarget)).isEqualTo(7);
            assertThat(mLayout.getChildCount()).isEqualTo(visibleBefore + 1);
            assertThat(mLayout.findViewByPosition(8)).isNull();
        }
    }

    @Test
    public void offscreenFocusSearchWaitsForCommittedCountAndSectionPolicy() {
        mRows.mCount = 20;
        mLayout = single(true);
        mount(true);
        final View last = mLayout.findViewByPosition(1);
        assertThat(last.requestFocus()).isTrue();
        final int binds = mRows.mBinds;
        final RecyclerView.Recycler recycler = ReflectionHelpers.getField(mView, "mRecycler");
        final ItemState preLayout = new ItemState(mRows.mCount);
        preLayout.mPreLayout = true;
        assertThat(mLayout.onFocusSearchFailed(last, View.FOCUS_DOWN, recycler, preLayout))
                .isNull();
        assertThat(
                        mLayout.onFocusSearchFailed(
                                last, View.FOCUS_DOWN, recycler, new ItemState(mRows.mCount - 1)))
                .isNull();

        mLayout.setSectionLayoutLookup(new RecordingLookup(SectionLayout.grid(2)));
        assertThat(mView.focusSearch(last, View.FOCUS_DOWN)).isNull();
        assertThat(mRows.mBinds).isEqualTo(binds);
        assertThat(mLayout.getChildCount()).isEqualTo(2);

        layout(true);
        final int visible = mLayout.getChildCount();
        assertThat(visible).isGreaterThan(2);
        final View bottom = mLayout.getChildAt(visible - 1);
        assertThat(bottom.requestFocus()).isTrue();
        final View next = mView.focusSearch(bottom, View.FOCUS_DOWN);
        assertThat(next).isNotNull();
        assertThat(mLayout.getPosition(next)).isEqualTo(mLayout.getPosition(bottom) + 2);
        assertThat(mLayout.getChildCount()).isEqualTo(visible + 1);
    }

    @Test
    public void focusSearchFailedDoesNotLeakUnfocusableOffscreenViews() {
        final Rows nonFocusableOffscreen =
                new Rows() {
                    @Override
                    public void onBindViewHolder(final Holder holder, final int position) {
                        super.onBindViewHolder(holder, position);
                        holder.itemView.setFocusable(position < 2);
                    }
                };
        nonFocusableOffscreen.mCount = 30;
        mLayout = single(true);
        mount(true, nonFocusableOffscreen);
        final int visibleBefore = mLayout.getChildCount();
        final View lastVisible = mLayout.findViewByPosition(1);
        assertThat(lastVisible).isNotNull();
        assertThat(lastVisible.requestFocus()).isTrue();

        final View next = mView.focusSearch(lastVisible, View.FOCUS_DOWN);
        assertThat(next).isNull();
        assertThat(mLayout.getChildCount()).isEqualTo(visibleBefore);
    }

    @Test
    public void
            setUseLogicalDirectionInvalidatesCommittedScenesAndPredictiveAnimationsUntilLayout() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRows.mCount = 40;
        mLayout = single(false);
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mount(false);
        assertThat(mLayout.committedScenes(mView)).isNotNull();
        assertThat(mLayout.supportsPredictiveItemAnimations()).isTrue();

        mLayout.setUseLogicalDirection(true);
        assertThat(mLayout.committedScenes(mView)).isNull();
        assertThat(mLayout.supportsPredictiveItemAnimations()).isFalse();

        layout(false);
        assertThat(mLayout.committedScenes(mView)).isNotNull();
        assertThat(mLayout.supportsPredictiveItemAnimations()).isTrue();

        // Flipping View layout direction directly also disables predictive animations until laid
        // out.
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        assertThat(mLayout.supportsPredictiveItemAnimations()).isFalse();
        mView.requestLayout();
        layout(false);
        assertThat(mLayout.supportsPredictiveItemAnimations()).isTrue();
    }

    private void mount(final boolean vertical, final RecyclerView.Adapter<?> adapter) {
        mActivity.setContentView(mView);
        mView.setPadding(5, 3, 7, 9);
        mView.setItemAnimator(null);
        mView.setLayoutManager(mLayout);
        mView.setAdapter(adapter);
        layout(vertical);
    }

    private static PatternLayoutManager manager(final boolean vertical) {
        final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternItemDefinition second =
                new GridPatternItemDefinition(vertical ? 0 : 1, vertical ? 1 : 0, 1, 1);
        final GridPatternItemDefinition wide =
                new GridPatternItemDefinition(0, 0, vertical ? 2 : 1, vertical ? 1 : 2);
        final GridPatternGroupDefinition pair =
                new GridPatternGroupDefinition(vertical, Arrays.asList(square, second));
        final GridPatternGroupDefinition large =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(wide));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                4,
                1f,
                Arrays.asList(pair, large));
    }

    private void layout(final boolean vertical) {
        layout(vertical ? 112 : 212, vertical ? 212 : 112);
    }

    private void layout(final int width, final int height) {
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private void assertBounds(
            final int position, final int left, final int top, final int right, final int bottom) {
        final View child = mLayout.findViewByPosition(position);
        assertThat(child).isNotNull();
        assertThat(child.getLeft()).isEqualTo(left);
        assertThat(child.getTop()).isEqualTo(top);
        assertThat(child.getRight()).isEqualTo(right);
        assertThat(child.getBottom()).isEqualTo(bottom);
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    private static class Rows extends RecyclerView.Adapter<Holder> {
        int mCount = 3000;
        private int mBinds;
        private int mCreates;
        private int mMargin;

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            mCreates++;
            final View row = new View(parent.getContext());
            row.setFocusable(true);
            final RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-2, -2);
            params.setMargins(mMargin, mMargin, mMargin, mMargin);
            row.setLayoutParams(params);
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mBinds++;
        }
    }
}
