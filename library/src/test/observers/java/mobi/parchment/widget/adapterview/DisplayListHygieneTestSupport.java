// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.robolectric.Robolectric;

/**
 * Shared activity host, counters assertions, and lifecycle adapters for display-list hygiene tests.
 */
final class DisplayListHygieneTestSupport {

    static final int CARD_CHILD_ID = 0x2080a01;

    Activity mActivity;
    FrameLayout mRoot;

    void setUp() {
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

    static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    <T extends View> T inflateFromHygiene(final int id) {
        final View root = View.inflate(mActivity, R.layout.display_list_hygiene_scrollbars, null);
        final T view = root.findViewById(id);
        ((ViewGroup) view.getParent()).removeView(view);
        return view;
    }

    void mountAndLayout(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(view, width, height);
    }

    static void assertPureOffsetSkipsParentInvalidate(
            final AbstractAdapterView<?, ?> host,
            final OperationCounters counters,
            final int delta) {
        counters.reset();
        final int moved = host.scrollForInput(delta);
        assertThat(moved).isNotZero();
        assertThat(childMutationCount(counters)).isZero();
        assertThat(counters.mInvalidates).isZero();
    }

    static void assertChildMutationTriggersParentInvalidate(
            final AbstractAdapterView<?, ?> host,
            final OperationCounters counters,
            final int delta) {
        counters.reset();
        host.scrollForInput(delta);
        assertThat(childMutationCount(counters)).isPositive();
        assertThat(counters.mInvalidates).isPositive();
    }

    static int childMutationCount(final OperationCounters counters) {
        return counters.mAddViewInLayouts
                + counters.mRemoveViewInLayouts
                + counters.mDetachViewFromParents
                + counters.mAttachViewToParents;
    }

    static List<GridPatternItemDefinition> carouselPattern() {
        return Arrays.asList(
                new GridPatternItemDefinition(0, 0, 2, 2),
                new GridPatternItemDefinition(0, 2, 1, 1),
                new GridPatternItemDefinition(1, 2, 1, 1));
    }

    static void dispatchTouch(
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

    static final class LifecycleCard extends FrameLayout implements RowLifecycle {
        private final OperationCounters mCounters;
        final List<String> mEvents = new ArrayList<>();
        int mDetaches;
        int mAttaches;
        boolean mAttachedDuringBind;

        LifecycleCard(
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

    static final class LifecycleAdapter extends BaseAdapter implements SharedRowPoolProvider {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final SharedRowPool mSharedPool;
        private final OperationCounters mCounters;
        boolean mFocusable;
        boolean mRejectConvert;
        boolean mThrowOnBind;
        int mCreates;
        int mBinds;

        LifecycleAdapter(
                final int count,
                final int width,
                final int height,
                final SharedRowPool sharedPool) {
            this(count, width, height, sharedPool, null);
        }

        LifecycleAdapter(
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

    static final class CarouselTypedAdapter extends BaseAdapter {
        private final int mCount;
        private final OperationCounters mCounters;
        int mCreates;
        int mBinds;

        CarouselTypedAdapter(final int count, final OperationCounters counters) {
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
}
