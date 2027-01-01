// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static mobi.parchment.recyclerview.PatternLayoutTestFixture.HeadingRows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Holder;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.ItemState;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.RecordingLookup;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Rows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.manager;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.single;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerFocusAndAccessibilityTest {
    private final PatternLayoutTestFixture mF = new PatternLayoutTestFixture();

    @Test
    public void tvLineFollowsTheFocusedButtonInsideAHorizontalPattern() {
        final View focused = mountFocusButtons();
        assertThat(focused.requestFocusFromTouch()).isTrue();
        mF.mLayout.setFocusAlignment(new SnapAlignment(.5, .5, 4));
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
        mF.mView.addOnScrollListener(new ScrollAgain());
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertThat(focusedLeft(focused)).isEqualTo(5 + 67 - 40 + 15);
    }

    @Test
    public void anExplicitChapterMoveRetainsItsHeadingAfterPendingKeyboardAlignment() {
        final HeadingRows first = new HeadingRows(9);
        final HeadingRows second = new HeadingRows(9);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mF.mountPinned(true, new ConcatAdapter(first, second), lookup);
        final Button original = mF.mLayout.findViewByPosition(0).findViewById(android.R.id.button1);
        assertThat(original.requestFocusFromTouch()).isTrue();
        mF.mLayout.setFocusAlignment(new SnapAlignment(.75, .5));
        assertThat(
                        mF.mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        mF.layout(196, 172);
        final long arrival = mF.mLayout.getScrollOffsetPixels();
        assertThat(arrival).isPositive();
        assertThat(mF.mLayout.findViewByPosition(9).getTop()).isEqualTo(7);
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo(arrival);
        assertThat(mF.mLayout.findViewByPosition(9).getTop()).isEqualTo(7);
        assertThat(mF.advertises(mobi.parchment.R.id.parchment_previous_chapter)).isTrue();
    }

    @Test
    public void enablingAccessibilityAfterBindingPreservesTheApplicationsHeadingDelegateAndFocus() {
        final AccessibilityManager service =
                mF.mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(service).setEnabled(false);
        mF.mLayout = manager(true);
        mF.mLayout.setSectionLayoutLookup(
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48)));
        final HeadingRows rows = new HeadingRows(20);
        mF.mount(true, rows);
        final View heading = mF.mLayout.findViewByPosition(0);
        final Button button = heading.findViewById(android.R.id.button1);
        assertThat(button.requestFocus()).isTrue();
        final CoastalHeadingDelegate application = new CoastalHeadingDelegate();
        ViewCompat.setAccessibilityDelegate(heading, application);
        assertThat(heading.createAccessibilityNodeInfo().getCollectionItemInfo()).isNull();

        shadowOf(service).setEnabled(true);
        shadowOf(Looper.getMainLooper()).idle();
        mF.layout(true);
        final AccessibilityNodeInfo info = heading.createAccessibilityNodeInfo();
        assertThat(info.getCollectionItemInfo()).isNotNull();
        assertThat(info.getCollectionItemInfo().getColumnSpan()).isEqualTo(2);
        assertThat(info.getStateDescription().toString()).isEqualTo("Coastal chapter");
        assertThat(mF.mLayout.findViewByPosition(0)).isSameAs(heading);
        assertThat(mF.mView.findFocus()).isSameAs(button);
        final int binds = rows.mHeaderBinds;
        mF.mView.requestLayout();
        mF.layout(true);
        assertThat(rows.mHeaderBinds).isEqualTo(binds);
        mF.mView.setAdapter(null);
        assertThat(ViewCompat.getAccessibilityDelegate(heading)).isSameAs(application);
    }

    @Test
    public void aReusedManagerRefreshesOnlyItsCurrentRecyclerWhenAServiceStarts() {
        final AccessibilityManager service =
                mF.mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(service).setEnabled(false);
        mF.setup(true);
        mF.mActivity.setContentView(new FrameLayout(mF.mActivity));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mF.mView.isAttachedToWindow()).isFalse();
        mF.layout(true);
        assertThat(mF.mView.isLayoutRequested()).isFalse();
        shadowOf(service).setEnabled(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mF.mView.isLayoutRequested()).isFalse();
        shadowOf(service).setEnabled(false);
        mF.mView.setLayoutManager(null);
        final RecyclerView other = new RecyclerView(mF.mActivity);
        mF.mActivity.setContentView(other);
        other.setLayoutManager(mF.mLayout);
        other.setAdapter(new Rows());
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        other.measure(spec, spec);
        other.layout(0, 0, 200, 200);
        final View first = mF.mLayout.findViewByPosition(0);
        assertThat(first.createAccessibilityNodeInfo().getCollectionItemInfo()).isNull();
        shadowOf(service).setEnabled(true);
        shadowOf(Looper.getMainLooper()).idle();
        other.measure(spec, spec);
        other.layout(0, 0, 200, 200);
        assertThat(first.createAccessibilityNodeInfo().getCollectionItemInfo()).isNotNull();
        assertThat(mF.mLayout.findViewByPosition(0)).isSameAs(first);
    }

    @Test
    public void reversedChapterActionsTrackTheRealHeadingOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final HeadingRows first = new HeadingRows(9);
            final HeadingRows second = new HeadingRows(9);
            final RecordingLookup lookup =
                    new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
            mF.mountPinned(vertical, new ConcatAdapter(first, second), lookup);
            mF.mLayout.setReverseLayout(true);
            final int width = vertical ? 196 : 172;
            final int height = vertical ? 172 : 196;
            mF.layout(width, height);
            final int next = mobi.parchment.R.id.parchment_next_chapter;
            final int previous = mobi.parchment.R.id.parchment_previous_chapter;
            assertThat(mF.advertises(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD)).isTrue();
            assertThat(mF.advertises(next)).isTrue();
            assertThat(mF.mView.performAccessibilityAction(next, null)).isTrue();
            mF.layout(width, height);
            final View heading = mF.mLayout.findViewByPosition(9);
            assertThat(heading).isNotNull();
            assertThat(heading.getLocalVisibleRect(new Rect())).isTrue();
            assertThat(mF.advertises(previous)).isTrue();
            assertThat(mF.advertises(next)).isFalse();
            assertThat(mF.mView.performAccessibilityAction(previous, null)).isTrue();
            mF.layout(width, height);
            assertThat(mF.mLayout.findViewByPosition(0)).isNotNull();
            assertThat(mF.advertises(previous)).isFalse();
        }
    }

    @Test
    public void suppressedLayoutDeclinesChapterActionsUntilMovementIsAvailableAgain() {
        final HeadingRows first = new HeadingRows(5);
        final HeadingRows second = new HeadingRows(5);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mF.mountPinned(true, new ConcatAdapter(first, second), lookup);
        final int next = mobi.parchment.R.id.parchment_next_chapter;
        assertThat(mF.advertises(next)).isTrue();
        mF.mView.suppressLayout(true);
        assertThat(mF.mView.performAccessibilityAction(next, null)).isFalse();
        assertThat(mF.advertises(next)).isFalse();
        mF.mView.suppressLayout(false);
        mF.layout(196, 172);
        assertThat(mF.mLayout.findViewByPosition(0).getTop()).isEqualTo(7);
        assertThat(mF.advertises(next)).isTrue();
        assertThat(mF.mView.performAccessibilityAction(next, null)).isTrue();
        mF.layout(196, 172);
        assertThat(mF.mLayout.findViewByPosition(5).getTop()).isEqualTo(7);
        assertThat(mF.advertises(next)).isFalse();
    }

    @Test
    @Config(sdk = 35)
    public void aSupersedingPlacementDoesNotAnnounceAChapterThatWasAlreadyInView() {
        final View heading = mountWithNextChapterVisible(5);
        final int initialEdge = heading.getTop() - mF.mView.getPaddingTop();
        final TargetEvents events = new TargetEvents();
        heading.setAccessibilityDelegate(events);
        assertThat(
                        mF.mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();

        mF.mLayout.scrollToPositionWithOffset(5, initialEdge);
        mF.layout(196, 172);

        assertThat(mF.mLayout.findViewByPosition(5)).isSameAs(heading);
        assertThat(heading.getTop() - mF.mView.getPaddingTop()).isEqualTo(initialEdge);
        assertThat(events.mAnnouncements).isZero();

        final List<String> receipts = new ArrayList<>();
        mF.requestCompletion(9, receipts, "moving");
        assertThat(
                        mF.mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        mF.layout(196, 172);
        assertThat(mF.mLayout.findViewByPosition(5)).isSameAs(heading);
        assertThat(heading.getTop()).isEqualTo(mF.mView.getPaddingTop());
        assertThat(events.mAnnouncements).isOne();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertThat(receipts).containsExactly("moving REPLACED");
        assertThat(heading.getTop()).isEqualTo(mF.mView.getPaddingTop());
    }

    @Test
    @Config(sdk = 35)
    public void aSmoothScrollSupersedesBothThePendingChapterPlacementAndItsAnnouncement() {
        final View heading = mountWithNextChapterVisible(40);
        final long before = mF.mLayout.getScrollOffsetPixels();
        final TargetEvents events = new TargetEvents();
        heading.setAccessibilityDelegate(events);
        assertThat(
                        mF.mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();

        mF.mView.smoothScrollToPosition(32);
        assertThat(mF.mLayout.isSmoothScrolling()).isTrue();
        mF.layout(196, 172);

        assertThat(events.mAnnouncements).isZero();
        assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo(before);
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        assertThat(mF.mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
        final View target = mF.mLayout.findViewByPosition(32);
        assertThat(target).isNotNull();
        assertThat(target.getTop()).isLessThan(mF.mView.getHeight() - mF.mView.getPaddingBottom());
        assertThat(target.getBottom()).isGreaterThan(mF.mView.getPaddingTop());
    }

    @Test
    public void collectionAndItemBoundsDescribeRealPatternRowsColumnsAndSpans() {
        final AccessibilityManager accessibility =
                (AccessibilityManager)
                        mF.mActivity.getSystemService(Activity.ACCESSIBILITY_SERVICE);
        shadowOf(accessibility).setEnabled(true);
        mF.setup(true);
        final AccessibilityNodeInfo.CollectionInfo collection =
                mF.mView.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getColumnCount()).isEqualTo(2);
        assertThat(collection.getRowCount()).isEqualTo(3000);
        final AccessibilityNodeInfo.CollectionItemInfo item =
                mF.mLayout
                        .findViewByPosition(2)
                        .createAccessibilityNodeInfo()
                        .getCollectionItemInfo();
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
        mF.mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        mF.mRows.mCount = 6;
        mF.mount(false);
        final View second = mF.mLayout.findViewByPosition(1);
        second.setFocusableInTouchMode(true);
        assertThat(second.requestFocus()).isTrue();
        final View next = mF.mView.focusSearch(second, View.FOCUS_RIGHT);
        assertThat(next).isSameAs(mF.mLayout.findViewByPosition(2)).isNotNull();
        final AccessibilityEvent visible = new AccessibilityEvent();
        mF.mLayout.onInitializeAccessibilityEvent(visible);
        assertThat(visible.getToIndex()).isEqualTo(1);
        mF.mView.scrollToPosition(5);
        mF.layout(false);
        final View last = mF.mLayout.findViewByPosition(5);
        assertThat(mF.mView.focusSearch(last, View.FOCUS_RIGHT)).isNull();
    }

    @Test
    public void
            focusSearchFailedAlignsForwardAndBackwardWithReverseOrderAndRecyclesOffscreenViews() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mF.mRows.mCount = 20;
            mF.mLayout = single(vertical);
            mF.mLayout.setReverseLayout(true);
            mF.mount(vertical);
            mF.mLayout.scrollToPositionWithOffset(6, 0);
            mF.layout(vertical);

            final int visibleBefore = mF.mLayout.getChildCount();
            assertThat(visibleBefore).isEqualTo(2);
            final View bottomOrRight = mF.mLayout.findViewByPosition(5);
            assertThat(bottomOrRight).isNotNull();
            assertThat(bottomOrRight.requestFocus()).isTrue();

            final View forwardTarget = mF.mView.focusSearch(bottomOrRight, View.FOCUS_FORWARD);
            assertThat(forwardTarget).isNotNull();
            assertThat(mF.mLayout.getPosition(forwardTarget)).isEqualTo(4);
            assertThat(mF.mLayout.getChildCount()).isEqualTo(visibleBefore + 1);
            assertThat(mF.mLayout.findViewByPosition(3)).isNull();

            mF.mLayout.scrollToPositionWithOffset(6, 0);
            mF.layout(vertical);
            final View topOrLeft = mF.mLayout.findViewByPosition(6);
            assertThat(topOrLeft).isNotNull();
            assertThat(topOrLeft.requestFocus()).isTrue();
            final View backwardTarget = mF.mView.focusSearch(topOrLeft, View.FOCUS_BACKWARD);
            assertThat(backwardTarget).isNotNull();
            assertThat(mF.mLayout.getPosition(backwardTarget)).isEqualTo(7);
            assertThat(mF.mLayout.getChildCount()).isEqualTo(visibleBefore + 1);
            assertThat(mF.mLayout.findViewByPosition(8)).isNull();
        }
    }

    @Test
    public void offscreenFocusSearchWaitsForCommittedCountAndSectionPolicy() {
        mF.mRows.mCount = 20;
        mF.mLayout = single(true);
        mF.mount(true);
        final View last = mF.mLayout.findViewByPosition(1);
        assertThat(last.requestFocus()).isTrue();
        final int binds = mF.mRows.mBinds;
        final RecyclerView.Recycler recycler = ReflectionHelpers.getField(mF.mView, "mRecycler");
        final ItemState preLayout = new ItemState(mF.mRows.mCount);
        preLayout.mPreLayout = true;
        assertThat(mF.mLayout.onFocusSearchFailed(last, View.FOCUS_DOWN, recycler, preLayout))
                .isNull();
        assertThat(
                        mF.mLayout.onFocusSearchFailed(
                                last,
                                View.FOCUS_DOWN,
                                recycler,
                                new ItemState(mF.mRows.mCount - 1)))
                .isNull();

        mF.mLayout.setSectionLayoutLookup(new RecordingLookup(SectionLayout.grid(2)));
        assertThat(mF.mView.focusSearch(last, View.FOCUS_DOWN)).isNull();
        assertThat(mF.mRows.mBinds).isEqualTo(binds);
        assertThat(mF.mLayout.getChildCount()).isEqualTo(2);

        mF.layout(true);
        final int visible = mF.mLayout.getChildCount();
        assertThat(visible).isGreaterThan(2);
        final View bottom = mF.mLayout.getChildAt(visible - 1);
        assertThat(bottom.requestFocus()).isTrue();
        final View next = mF.mView.focusSearch(bottom, View.FOCUS_DOWN);
        assertThat(next).isNotNull();
        assertThat(mF.mLayout.getPosition(next)).isEqualTo(mF.mLayout.getPosition(bottom) + 2);
        assertThat(mF.mLayout.getChildCount()).isEqualTo(visible + 1);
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
        mF.mLayout = single(true);
        mF.mount(true, nonFocusableOffscreen);
        final int visibleBefore = mF.mLayout.getChildCount();
        final View lastVisible = mF.mLayout.findViewByPosition(1);
        assertThat(lastVisible).isNotNull();
        assertThat(lastVisible.requestFocus()).isTrue();

        final View next = mF.mView.focusSearch(lastVisible, View.FOCUS_DOWN);
        assertThat(next).isNull();
        assertThat(mF.mLayout.getChildCount()).isEqualTo(visibleBefore);
    }

    private View focusDuringSettling(final Runnable nextFrame) {
        final View focused = mountFocusButtons();
        mF.mLayout.setFocusAlignment(new SnapAlignment(.5, .5, 4));
        mF.mView.addOnScrollListener(new MoveFocus(focused, nextFrame));
        mF.mView.smoothScrollBy(40, 0, null, 400);
        assertThat(mF.mView.findFocus()).isSameAs(focused);
        return focused;
    }

    private View mountFocusButtons() {
        mF.mLayout = single(false);
        mF.mount(false, new FocusButtons());
        mF.mView.setLayoutParams(new FrameLayout.LayoutParams(212, 112));
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        mF.mLayout.scrollToPositionWithOffset(12, 0);
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        return mF.mLayout.findViewByPosition(12).findViewById(321);
    }

    private int focusedLeft(final View focused) {
        assertThat(mF.mView.findFocus()).isSameAs(focused);
        final Rect bounds = new Rect();
        focused.getDrawingRect(bounds);
        mF.mView.offsetDescendantRectToMyCoords(focused, bounds);
        return bounds.left;
    }

    private View mountWithNextChapterVisible(final int nextChapterSize) {
        final HeadingRows first = new HeadingRows(5);
        final HeadingRows second = new HeadingRows(nextChapterSize);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mF.mountPinned(true, new ConcatAdapter(first, second), lookup);
        mF.mView.scrollBy(0, 177);
        final View heading = mF.mLayout.findViewByPosition(5);
        assertThat(heading).isNotNull();
        assertThat(heading.getTop()).isGreaterThan(mF.mView.getPaddingTop());
        return heading;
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
            assertThat(mF.mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_SETTLING);
            mF.mLayout.setFocusAlignment(null);
        }
    }

    private final class PlaceTile implements Runnable {
        @Override
        public void run() {
            assertThat(mF.mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_SETTLING);
            mF.mView.setLayoutParams(new FrameLayout.LayoutParams(252, 112));
            mF.mLayout.scrollToPositionWithOffset(12, 0);
            mF.mView.stopScroll();
        }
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

    private static final class FocusButtons extends Rows {
        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final FrameLayout row = new FrameLayout(parent.getContext());
            final Button button = new Button(parent.getContext());
            button.setId(321);
            button.setFocusableInTouchMode(true);
            final FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(20, 40);
            placement.leftMargin = 67;
            row.addView(button, placement);
            return new Holder(row);
        }
    }

    private static final class CoastalHeadingDelegate extends AccessibilityDelegateCompat {
        @Override
        public void onInitializeAccessibilityNodeInfo(
                final View host, final AccessibilityNodeInfoCompat info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setStateDescription("Coastal chapter");
        }
    }

    private static final class TargetEvents extends View.AccessibilityDelegate {
        private int mAnnouncements;

        @Override
        public void sendAccessibilityEvent(final View host, final int eventType) {
            if (eventType == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL) mAnnouncements++;
            super.sendAccessibilityEvent(host, eventType);
        }
    }
}
