// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class TrackedViews {
    static final float CARD_TEXT_SIZE_SP = 12f;

    private TrackedViews() {}

    public static final class TrackedListView extends ListView<BaseAdapter> {
        AdapterViewManager mRecycler;
        ChildTouchGestureListener mController;
        private SuiteCounters mCounters;

        public TrackedListView(final Context context) {
            super(context);
        }

        public TrackedListView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        void setCounters(final SuiteCounters counters) {
            mCounters = counters;
        }

        Parcelable saveViewState() {
            return onSaveInstanceState();
        }

        void restoreViewState(final Parcelable state) {
            onRestoreInstanceState(state);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidations++;
            }
            super.invalidate();
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<View> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            mRecycler = views;
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    public static final class TrackedGridView extends GridView<BaseAdapter> {
        GridLayoutManager mGridLayout;
        AdapterViewManager mRecycler;
        ChildTouchGestureListener mController;
        private SuiteCounters mCounters;

        public TrackedGridView(final Context context) {
            super(context);
        }

        public TrackedGridView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        void setCounters(final SuiteCounters counters) {
            mCounters = counters;
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidations++;
            }
            super.invalidate();
        }

        @Override
        protected AdapterViewInitializer<Group> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<Group> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            mRecycler = views;
            mGridLayout = (GridLayoutManager) manager;
            final AdapterViewInitializer<Group> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    public static final class TrackedGridPatternView extends GridPatternView<Adapter> {
        AdapterViewManager mRecycler;
        ChildTouchGestureListener mController;
        private SuiteCounters mCounters;

        public TrackedGridPatternView(final Context context) {
            super(context);
        }

        public TrackedGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        void setCounters(final SuiteCounters counters) {
            mCounters = counters;
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidations++;
            }
            super.invalidate();
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<GridPatternGroup> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            mRecycler = views;
            final AdapterViewInitializer<GridPatternGroup> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    public static final class TrackedRecyclerView extends RecyclerView {
        private SuiteCounters mCounters;

        public TrackedRecyclerView(final Context context) {
            super(context);
        }

        public TrackedRecyclerView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        void setCounters(final SuiteCounters counters) {
            mCounters = counters;
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidations++;
            }
            super.invalidate();
        }
    }

    public static final class SuiteCardView extends FrameLayout {
        private static final int HORIZONTAL_PADDING_PX = 4;
        private static final int VERTICAL_PADDING_PX = 2;
        private static final int HEADER_RED = 36;
        private static final int HEADER_GREEN_BASE = 64;
        private static final int HEADER_GREEN_MOD = 32;
        private static final int HEADER_BLUE = 108;
        private static final int ITEM_RED_BASE = 58;
        private static final int ITEM_RED_MOD = 90;
        private static final int ITEM_GREEN_BASE = 76;
        private static final int ITEM_GREEN_MOD = 48;
        private static final int ITEM_BLUE_BASE = 112;
        private static final int ITEM_BLUE_MOD = 100;

        private final TextView mLabel;
        private SuiteCounters mCounters;
        int mPosition;
        long mItemId;
        int mRevision;
        boolean mHeading;

        public SuiteCardView(final Context context) {
            this(context, null);
        }

        public SuiteCardView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            mLabel = new TextView(context);
            mLabel.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            mLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, CARD_TEXT_SIZE_SP);
            mLabel.setTextColor(Color.WHITE);
            mLabel.setPadding(
                    HORIZONTAL_PADDING_PX,
                    VERTICAL_PADDING_PX,
                    HORIZONTAL_PADDING_PX,
                    VERTICAL_PADDING_PX);
            mLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            setScreenReaderFocusable(true);
            final LayoutParams labelParams =
                    new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
            addView(mLabel, labelParams);
        }

        void setCounters(final SuiteCounters counters) {
            mCounters = counters;
        }

        void bindContent(
                final int position,
                final long itemId,
                final int revision,
                final String text,
                final boolean heading) {
            mPosition = position;
            mItemId = itemId;
            mRevision = revision;
            mHeading = heading;
            mLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, CARD_TEXT_SIZE_SP);
            mLabel.setText(text);
            setContentDescription(text);
            setAccessibilityHeading(heading);
            final int red =
                    heading ? HEADER_RED : ITEM_RED_BASE + Math.floorMod(position, ITEM_RED_MOD);
            final int green =
                    heading
                            ? HEADER_GREEN_BASE + Math.floorMod(revision, HEADER_GREEN_MOD)
                            : ITEM_GREEN_BASE + Math.floorMod(revision, ITEM_GREEN_MOD);
            final int blue =
                    heading ? HEADER_BLUE : ITEM_BLUE_BASE + Math.floorMod(position, ITEM_BLUE_MOD);
            setBackgroundColor(Color.rgb(red, green, blue));
        }

        TextView labelView() {
            return mLabel;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(final AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setHeading(mHeading);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidations++;
            }
            super.invalidate();
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            if (mCounters != null) {
                mCounters.mMeasures++;
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            if (mCounters != null) {
                mCounters.mLayouts++;
            }
            super.onLayout(changed, left, top, right, bottom);
        }
    }
}
