// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.assertChildMutationTriggersParentInvalidate;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.assertPureOffsetSkipsParentInvalidate;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.carouselPattern;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.childMutationCount;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.dispatchTouch;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.host;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.Adapter;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.LifecycleAdapter;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class DisplayListTeardownAndHygieneTest {

    private final DisplayListHygieneTestSupport mHost = new DisplayListHygieneTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void pureOffsetFramesEmitZeroParentInvalidatesAcrossAllCollections() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_vertical_list);
        list.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mHost.mountAndLayout(list, 300, 300);
        assertPureOffsetSkipsParentInvalidate(list, list.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(list, list.mCounters, -80);
        mHost.mRoot.removeView(list);

        final CountingGridView grid = mHost.inflateFromHygiene(R.id.hygiene_adaptive_grid);
        grid.setMinLaneSize(48);
        grid.setAdapter(new LifecycleAdapter(40, 48, 48, null));
        mHost.mountAndLayout(grid, 192, 96);
        host(grid).scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(grid, grid.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(grid, grid.mCounters, -60);
        mHost.mRoot.removeView(grid);

        final CountingGridPatternView pattern = mHost.inflateFromHygiene(R.id.hygiene_carousel);
        pattern.addGridPatternGroupDefinition(carouselPattern());
        pattern.setAdapter(new LifecycleAdapter(60, 0, 0, null));
        mHost.mountAndLayout(pattern, 192, 128);
        host(pattern).scrollForInput(-8);
        assertPureOffsetSkipsParentInvalidate(pattern, pattern.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(pattern, pattern.mCounters, -120);
        mHost.mRoot.removeView(pattern);

        final CountingMasonryGridView masonry = new CountingMasonryGridView(mHost.mActivity);
        masonry.setAdapter(new LifecycleAdapter(40, 100, 100, null));
        mHost.mountAndLayout(masonry, 200, 200);
        host(masonry).scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(masonry, masonry.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(masonry, masonry.mCounters, -120);
        mHost.mRoot.removeView(masonry);

        final CountingJustifiedGridView justified = new CountingJustifiedGridView(mHost.mActivity);
        justified.setTargetRowHeight(80);
        justified.setAdapter(new LifecycleAdapter(40, 80, 80, null));
        mHost.mountAndLayout(justified, 200, 200);
        host(justified).scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(justified, justified.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(justified, justified.mCounters, -120);
        mHost.mRoot.removeView(justified);

        final CountingMaskedCarouselView carousel = new CountingMaskedCarouselView(mHost.mActivity);
        carousel.setPreferredCardWidth(180);
        carousel.setAdapter(new LifecycleAdapter(20, 180, 160, null));
        mHost.mountAndLayout(carousel, 320, 160);
        carousel.scrollForInput(-10);
        assertPureOffsetSkipsParentInvalidate(carousel, carousel.mCounters, -4);
        assertChildMutationTriggersParentInvalidate(carousel, carousel.mCounters, -320);
        mHost.mRoot.removeView(carousel);
    }

    @Test
    public void xmlScrollbarsAndRuntimeSettersAreRespected() {
        final View root =
                View.inflate(mHost.mActivity, R.layout.display_list_hygiene_scrollbars, null);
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
                (AccessibilityManager)
                        mHost.mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(accessibilityManager).setEnabled(false);

        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_vertical_list);
        list.setAdapter(new LifecycleAdapter(40, 300, 64, null));
        mHost.mountAndLayout(list, 300, 300);

        list.mScrollAccessibilityEvents = 0;
        host(list).scrollForInput(-12);
        host(list).scrollForInput(-12);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(list.mScrollAccessibilityEvents).isZero();

        shadowOf(accessibilityManager).setEnabled(true);
        list.mScrollAccessibilityEvents = 0;
        final int slop = ViewConfiguration.get(mHost.mActivity).getScaledTouchSlop();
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
        mHost.mRoot.removeView(list);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertThat(delegateEvents[0]).isEqualTo(2);
    }

    @Test
    public void fadingEdgesForceParentInvalidateOnPureOffsetMove() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_vertical_list);
        list.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mHost.mountAndLayout(list, 300, 300);
        assertPureOffsetSkipsParentInvalidate(list, list.mCounters, -4);

        list.setVerticalFadingEdgeEnabled(true);
        list.mCounters.reset();
        final int moved = host(list).scrollForInput(-4);
        assertThat(moved).isNotZero();
        assertThat(childMutationCount(list.mCounters)).isZero();
        assertThat(list.mCounters.mInvalidates).isPositive();

        list.setVerticalFadingEdgeEnabled(false);
        assertPureOffsetSkipsParentInvalidate(list, list.mCounters, -4);
        mHost.mRoot.removeView(list);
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
