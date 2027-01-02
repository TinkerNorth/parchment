// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.app.Activity;
import android.content.Context;
import android.database.DataSetObserver;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.robolectric.Robolectric;

abstract class NestedShelfPoolTestSupport {
    static final int CARD_WIDTH = 64;
    static final int CARD_HEIGHT = 80;
    static final int SHELF_WIDTH = 240;
    static final int OUTER_HEIGHT = 200;
    static final int BUTTON_ID = 0x10020;

    FrameLayout mRoot;
    View mOutsideFocus;

    @Before
    public void setUp() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        mOutsideFocus = new View(activity);
        mOutsideFocus.setFocusableInTouchMode(true);
        mRoot.addView(mOutsideFocus, new FrameLayout.LayoutParams(8, 8));
        mOutsideFocus.requestFocus();
    }

    void layoutRoot() {
        ParchmentViewTestFixtures.layoutExactly(mRoot, SHELF_WIDTH, OUTER_HEIGHT);
    }

    static AbstractAdapterView<BaseAdapter, View> host(final ListView<BaseAdapter> view) {
        return view;
    }

    HorizontalShelf attachShelf() {
        final HorizontalShelf shelf = new HorizontalShelf(mRoot.getContext());
        mRoot.addView(shelf, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        return shelf;
    }

    static void layoutShelf(final View shelf) {
        ParchmentViewTestFixtures.layoutExactly(shelf, SHELF_WIDTH, CARD_HEIGHT);
    }

    static void layoutOuter(final View outer) {
        ParchmentViewTestFixtures.layoutExactly(outer, SHELF_WIDTH, OUTER_HEIGHT);
    }

    static int consecutiveUnbinds(final List<String> events) {
        int doubles = 0;
        for (int index = 1; index < events.size(); index++) {
            if ("unbind".equals(events.get(index)) && "unbind".equals(events.get(index - 1))) {
                doubles++;
            }
        }
        return doubles;
    }

    static class HorizontalShelf extends ListView<BaseAdapter> {
        int mRequestLayoutCount;
        int mOnLayoutCount;

        HorizontalShelf(final Context context) {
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
                            false);
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, false, null, 0);
        }

        @Override
        public void requestLayout() {
            mRequestLayoutCount++;
            super.requestLayout();
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mOnLayoutCount++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    static final class VerticalOuterList extends ListView<BaseAdapter> {
        VerticalOuterList(final Context context) {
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
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, true, null, 0);
        }
    }

    static final class SnappingVerticalOuterList extends ListView<BaseAdapter> {
        SnappingVerticalOuterList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false, true, false, 0, SnapPosition.start, true, 0, false, false, true);
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, true, null, 0);
        }
    }

    static final class LifecycleRow extends View implements RowLifecycle {
        final List<String> mEvents = new ArrayList<>();
        Runnable mOnUnbind;

        LifecycleRow(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
            if (mOnUnbind != null) mOnUnbind.run();
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    static class LifecycleCardAdapter extends BaseAdapter {
        private final int mCount;
        private final int mTypeCount;
        boolean mStableIds = true;
        long mIdOffset;
        int mCreates;
        int mBindsForPosZero;
        final List<LifecycleRow> mCreatedRows = new ArrayList<>();

        LifecycleCardAdapter(final int count, final int typeCount) {
            mCount = count;
            mTypeCount = typeCount;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return mIdOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public int getViewTypeCount() {
            return mTypeCount;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % mTypeCount;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LifecycleRow row;
            if (convertView instanceof LifecycleRow) {
                row = (LifecycleRow) convertView;
            } else {
                row = new LifecycleRow(parent.getContext());
                mCreates++;
                mCreatedRows.add(row);
            }
            if (position == 0) mBindsForPosZero++;
            row.mEvents.add("bind " + position);
            row.setTag(getItemId(position));
            return row;
        }
    }

    static final class SharedLifecycleAdapter extends LifecycleCardAdapter
            implements SharedRowPoolProvider {
        private final SharedRowPool mPool;

        SharedLifecycleAdapter(final SharedRowPool pool, final int count) {
            super(count, 1);
            mPool = pool;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mPool;
        }
    }

    static final class FocusableCardAdapter extends BaseAdapter {
        int mCount;
        long mStartId;
        int mCreates;

        FocusableCardAdapter(final int count, final long startId) {
            mCount = count;
            mStartId = startId;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mStartId + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                mCreates++;
                final Context context = parent.getContext();
                row = new LinearLayout(context);
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
                row.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                final View primary = new View(context);
                primary.setFocusableInTouchMode(true);
                row.addView(primary, new LinearLayout.LayoutParams(CARD_WIDTH / 2, CARD_HEIGHT));
                final View secondary = new View(context);
                secondary.setId(BUTTON_ID);
                secondary.setFocusableInTouchMode(true);
                row.addView(secondary, new LinearLayout.LayoutParams(CARD_WIDTH / 2, CARD_HEIGHT));
            }
            row.setTag(getItemId(position));
            return row;
        }
    }

    static final class ObserverTrackingCardAdapter extends BaseAdapter {
        private final int mCount;
        long mIdOffset;
        final List<DataSetObserver> mActiveObservers = new ArrayList<>();
        int mBinds;

        ObserverTrackingCardAdapter(final int count, final long idOffset) {
            mCount = count;
            mIdOffset = idOffset;
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            super.registerDataSetObserver(observer);
            mActiveObservers.add(observer);
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            super.unregisterDataSetObserver(observer);
            mActiveObservers.remove(observer);
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIdOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
            row.setTag(getItemId(position));
            return row;
        }
    }
}
