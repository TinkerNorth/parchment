// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.BitSet;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.robolectric.Robolectric;

/**
 * Shared harness and test doubles for sticky-header fast-path, drawing-order, and reentry tests.
 */
final class StickyHeaderFastPathTestSupport {
    static final int HEADER_EXTENT = 48;
    static final int START_PADDING = 7;

    Activity mActivity;
    TrackedStickyPatternView mView;
    SectionAdapter mSections;
    boolean mVertical;
    int mWidth;
    int mHeight;

    interface HostConfigurator {
        void configure(TrackedStickyPatternView view);
    }

    void open(
            final boolean vertical,
            final Cards[] sections,
            final SectionLayoutLookup<Adapter> lookup) {
        open(
                vertical,
                vertical ? R.layout.sticky_pattern_vertical : R.layout.sticky_pattern_horizontal,
                sections,
                lookup,
                null);
    }

    void open(
            final boolean vertical,
            final int layoutRes,
            final Cards[] sections,
            final SectionLayoutLookup<Adapter> lookup,
            final HostConfigurator configurator) {
        mVertical = vertical;
        mWidth = vertical ? 196 : 172;
        mHeight = vertical ? 172 : 196;
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final LayoutInflater inflater = LayoutInflater.from(mActivity).cloneInContext(mActivity);
        inflater.setFactory2(
                new LayoutInflater.Factory2() {
                    @Override
                    public View onCreateView(
                            final View parent,
                            final String name,
                            final Context context,
                            final AttributeSet attrs) {
                        if (GridPatternView.class.getName().equals(name)) {
                            return new TrackedStickyPatternView(context, attrs);
                        }
                        return null;
                    }

                    @Override
                    public View onCreateView(
                            final String name, final Context context, final AttributeSet attrs) {
                        return onCreateView(null, name, context, attrs);
                    }
                });
        mView = (TrackedStickyPatternView) inflater.inflate(layoutRes, null);
        mView.setPadding(
                vertical ? 9 : START_PADDING,
                vertical ? START_PADDING : 9,
                vertical ? 11 : 13,
                vertical ? 13 : 11);
        mView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (configurator != null) {
            configurator.configure(mView);
        }
        mSections = new SectionAdapter(8, true);
        for (int index = 0; index < sections.length; index++) {
            mSections.insertSection(index, sections[index]);
        }
        mView.setAdapter(mSections);
        mView.setSectionLayoutLookup(lookup);
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        root.addView(mView, new FrameLayout.LayoutParams(mWidth, mHeight));
        layout(mWidth, mHeight);
    }

    void layout(final int width, final int height) {
        ParchmentViewTestFixtures.layoutExactly(mView, width, height);
    }

    void scroll(final int distance) {
        final AbstractAdapterView<?, ?> host = mView;
        host.scrollForInput(-distance);
    }

    Bitmap drawHost() {
        final Bitmap bitmap =
                Bitmap.createBitmap(mView.getWidth(), mView.getHeight(), Bitmap.Config.ARGB_8888);
        mView.draw(new Canvas(bitmap));
        return bitmap;
    }

    void tap(final int x, final int y) {
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            dispatchTouch(1, 1 + action, action, x, y);
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    void longPressAndRelease(final int x, final int y) {
        final long down = SystemClock.uptimeMillis();
        dispatchTouch(down, down, MotionEvent.ACTION_DOWN, x, y);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        dispatchTouch(
                down,
                down + ViewConfiguration.getLongPressTimeout() + 120L,
                MotionEvent.ACTION_UP,
                x,
                y);
        shadowOf(Looper.getMainLooper()).idle();
    }

    void dispatchTouch(
            final long downTime, final long eventTime, final int action, final int x, final int y) {
        dispatchTouchTo(mView, downTime, eventTime, action, x, y);
    }

    static void dispatchTouchTo(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final int x,
            final int y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    int start(final View view) {
        return mVertical ? view.getTop() : view.getLeft();
    }

    View at(final int position) {
        View found = null;
        for (int index = 0; index < mView.getChildCount(); index++) {
            final View child = mView.getChildAt(index);
            if (mView.getPositionForView(child) == position) {
                assertThat(found).isNull();
                found = child;
            }
        }
        assertThat(found).as("child at adapter position %d", position).isNotNull();
        return found;
    }

    static void assertValidDrawingOrderBijection(
            final TrackedStickyPatternView view, final View expectedLast) {
        assertValidDrawingOrderBijection(view, view.getChildCount(), expectedLast);
    }

    static void assertValidDrawingOrderBijection(
            final TrackedStickyPatternView view, final int childCount, final View expectedLast) {
        final boolean[] seen = new boolean[childCount];
        int lastMapped = -1;
        for (int drawingPosition = 0; drawingPosition < childCount; drawingPosition++) {
            final int childIndex = view.childDrawingOrderAt(childCount, drawingPosition);
            assertThat(childIndex).isBetween(0, childCount - 1);
            assertThat(seen[childIndex]).isFalse();
            seen[childIndex] = true;
            lastMapped = childIndex;
        }
        if (expectedLast != null && childCount > 0) {
            final int stickyIndex = view.indexOfChild(expectedLast);
            assertThat(stickyIndex).isBetween(0, childCount - 1);
            assertThat(lastMapped).isEqualTo(stickyIndex);
        }
    }

    static CountingVisibleSet countVisibleSets(final LayoutManager<?> manager)
            throws ReflectiveOperationException {
        final CountingVisibleSet visible = new CountingVisibleSet();
        final Field scratch = GridPatternLayoutManager.class.getDeclaredField("mVisibleTiles");
        scratch.setAccessible(true);
        scratch.set(manager, visible);
        return visible;
    }

    static final class CountingVisibleSet extends BitSet {
        private static final long serialVersionUID = 1L;
        int mQueries;

        @Override
        public void clear() {
            mQueries++;
            super.clear();
        }
    }

    static final class TrackedStickyPatternView extends GridPatternView<Adapter> {
        int mBringChildToFrontCalls;
        int mRequestLayoutCalls;

        TrackedStickyPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        void resetCounters() {
            mBringChildToFrontCalls = 0;
            mRequestLayoutCalls = 0;
        }

        GridPatternLayoutManager layoutManager() {
            return (GridPatternLayoutManager) sceneLayout();
        }

        boolean isChildrenDrawingOrderEnabledPublic() {
            return isChildrenDrawingOrderEnabled();
        }

        int childDrawingOrderAt(final int childCount, final int drawingPosition) {
            return getChildDrawingOrder(childCount, drawingPosition);
        }

        @Override
        public void bringChildToFront(final View child) {
            mBringChildToFrontCalls++;
            super.bringChildToFront(child);
        }

        @Override
        public void requestLayout() {
            mRequestLayoutCalls++;
            super.requestLayout();
        }
    }

    static final class CountingHeaderView extends LinearLayout {
        int mMeasureCalls;
        int mLayoutCalls;
        Runnable mOnMeasureHook;
        Runnable mOnSetSelectedHook;

        CountingHeaderView(final Context context) {
            super(context);
        }

        void resetCounters() {
            mMeasureCalls = 0;
            mLayoutCalls = 0;
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            mMeasureCalls++;
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            if (mOnMeasureHook != null) {
                mOnMeasureHook.run();
            }
        }

        @Override
        public void setSelected(final boolean selected) {
            super.setSelected(selected);
            if (mOnSetSelectedHook != null) {
                mOnSetSelectedHook.run();
            }
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayoutCalls++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    static final class Cards extends IncrementalAdapter implements View.OnClickListener {
        private int mCount;
        private final long mOffset;
        private final boolean mHeader;
        boolean mClickableHeaderButton = true;
        boolean mWrapContentHeader;
        int mHeaderClicks;
        int mBodyClicks;

        Cards(final int count, final long offset, final boolean header) {
            mCount = count;
            mOffset = offset;
            mHeader = header;
        }

        void removeBodyItem(final int localPosition) {
            mCount--;
            notifyItemRangeRemoved(localPosition, 1);
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mHeader && position == 0 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (getItemViewType(position) == 0) {
                final TextView body =
                        recycled == null ? new TextView(parent.getContext()) : (TextView) recycled;
                body.setText("");
                body.setBackgroundColor(Color.BLUE);
                body.setElevation(0f);
                if (mClickableHeaderButton) {
                    body.setOnClickListener(this);
                } else {
                    body.setOnClickListener(null);
                    body.setClickable(false);
                }
                return body;
            }
            if (recycled != null) return recycled;
            final CountingHeaderView header = new CountingHeaderView(parent.getContext());
            header.setBackgroundColor(Color.RED);
            header.setElevation(0f);
            if (mWrapContentHeader) {
                header.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (mClickableHeaderButton) {
                final Button button = new Button(parent.getContext());
                button.setId(android.R.id.button2);
                button.setBackgroundColor(Color.TRANSPARENT);
                button.setOnClickListener(this);
                header.addView(
                        button,
                        mWrapContentHeader
                                ? new LinearLayout.LayoutParams(40, 24)
                                : new LinearLayout.LayoutParams(-1, -1));
            }
            return header;
        }

        @Override
        public void onClick(final View view) {
            if (view.getId() == android.R.id.button2) mHeaderClicks++;
            else mBodyClicks++;
        }
    }

    static final class RecordingGestureListener implements OnItemGestureListener {
        int mSwipedPosition = -1;
        int mSwipedDirection = -1;
        int mMovedFrom = -1;
        int mMovedTo = -1;
        int mDropFrom = -1;
        int mDropTo = -1;
        View mDropTarget;

        void reset() {
            mSwipedPosition = -1;
            mSwipedDirection = -1;
            mMovedFrom = -1;
            mMovedTo = -1;
            mDropFrom = -1;
            mDropTo = -1;
            mDropTarget = null;
        }

        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return true;
        }

        @Override
        public void onDrawDropTarget(
                final Canvas canvas, final View target, final int from, final int to) {
            mDropTarget = target;
            mDropFrom = from;
            mDropTo = to;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mMovedFrom = from;
            mMovedTo = to;
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            mSwipedPosition = position;
            mSwipedDirection = direction;
            return true;
        }
    }
}
