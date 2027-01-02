// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.assertPureOffsetSkipsParentInvalidate;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.childMutationCount;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.dispatchTouch;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.host;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Adapter;
import android.widget.EdgeEffect;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.LifecycleAdapter;
import mobi.parchment.widget.adapterview.DisplayListTeardownAndHygieneTest.CountingGridPatternView;
import mobi.parchment.widget.adapterview.DisplayListTeardownAndHygieneTest.CountingListView;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class DisplayListParentInvalidateTriggersTest {

    private final DisplayListHygieneTestSupport mHost = new DisplayListHygieneTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void parentInvalidateStillFiresForDividerEdgeEffectDropTargetAndScrollbars() {
        final CountingListView dividerList = mHost.inflateFromHygiene(R.id.hygiene_divider_list);
        dividerList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mHost.mountAndLayout(dividerList, 300, 300);
        dividerList.mCounters.reset();
        host(dividerList).scrollForInput(-4);
        assertThat(childMutationCount(dividerList.mCounters)).isZero();
        assertThat(dividerList.mCounters.mInvalidates).isPositive();
        mHost.mRoot.removeView(dividerList);

        final CountingListView edgeList = mHost.inflateFromHygiene(R.id.hygiene_vertical_list);
        edgeList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        edgeList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        edgeList.setEdgeEffectFactory((host, gravity) -> new UnfinishedEdgeEffect(mHost.mActivity));
        mHost.mountAndLayout(edgeList, 300, 300);
        host(edgeList).edges().pull(-16, null);
        edgeList.mCounters.reset();
        host(edgeList).scrollForInput(-4);
        assertThat(childMutationCount(edgeList.mCounters)).isZero();
        assertThat(edgeList.mCounters.mInvalidates).isPositive();
        host(edgeList).edges().finish();
        assertPureOffsetSkipsParentInvalidate(edgeList, edgeList.mCounters, -4);
        mHost.mRoot.removeView(edgeList);

        final CountingListView gestureList = mHost.inflateFromHygiene(R.id.hygiene_vertical_list);
        gestureList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        gestureList.setOnItemGestureListener(new DragOnlyGestureListener());
        mHost.mountAndLayout(gestureList, 300, 300);
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(gestureList, downTime, MotionEvent.ACTION_DOWN, 100f, 32f);
        assertThat(gestureList.onLongClick(gestureList.getChildAt(0))).isTrue();
        dispatchTouch(gestureList, downTime, MotionEvent.ACTION_MOVE, 100f, 160f);
        gestureList.mCounters.reset();
        host(gestureList).scrollForInput(-4);
        assertThat(childMutationCount(gestureList.mCounters)).isZero();
        assertThat(gestureList.mCounters.mInvalidates).isPositive();
        dispatchTouch(gestureList, downTime, MotionEvent.ACTION_CANCEL, 100f, 160f);
        mHost.mRoot.removeView(gestureList);

        final CountingListView scrollbarList = mHost.inflateFromHygiene(R.id.hygiene_vertical_list);
        scrollbarList.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mHost.mountAndLayout(scrollbarList, 300, 300);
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
        mHost.mRoot.removeView(scrollbarList);
    }

    @Test
    public void sectionDecorationHooksAndVisibleDecorationsDriveSelectiveParentInvalidate() {
        final HookedDecorationListView hooked = new HookedDecorationListView(mHost.mActivity);
        hooked.setAdapter(new LifecycleAdapter(30, 300, 64, null));
        mHost.mountAndLayout(hooked, 300, 300);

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
        mHost.mRoot.removeView(hooked);

        final CountingGridPatternView decorated =
                mHost.inflateFromHygiene(R.id.hygiene_section_grid_pattern);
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
        mHost.mountAndLayout(decorated, 200, 240);

        decorated.mCounters.reset();
        host(decorated).scrollForInput(-4);
        assertThat(childMutationCount(decorated.mCounters)).isZero();
        assertThat(decorated.mCounters.mInvalidates).isPositive();

        host(decorated).scrollForInput(-110);
        assertPureOffsetSkipsParentInvalidate(decorated, decorated.mCounters, -4);
        mHost.mRoot.removeView(decorated);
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
}
