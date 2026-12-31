// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.app.Activity;
import android.content.Context;
import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.core.view.NestedScrollingParent3;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.recyclerview.AndroidXNestedFling;
import mobi.parchment.recyclerview.PooledRowLayout;
import mobi.parchment.widget.adapterview.RowLifecycle;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import mobi.parchment.widget.adapterview.listview.ListView;

final class BridgeContractProbe {
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;
    private static final int ROW_HEIGHT = 60;
    private static final int ITEM_COUNT = 30;
    private static final int SAVED_ANCHOR_POSITION = 9;
    private static final int FLING_STEPS = 5;
    private static final long FLING_STEP_MILLIS = 8L;
    private static final float START_Y = 40f;
    private static final float END_Y = 220f;
    private static final float ASPECT_RATIO = 1f;
    private static final int NO_SPACING = 0;
    private static final int DISTANCE_COMPONENTS = 2;
    private static final int SNAP_VELOCITY_Y = 500;
    private static final String PRINT_PREFIX = "Print ";

    private BridgeContractProbe() {}

    static void verifyBridgeContracts(final Activity activity) {
        verifyPatternSavedStateAndSnap(activity);
        verifyHorizontalRtlPatternCompatibility(activity);
        verifyAndroidXNestedFling(activity);
        verifyPooledRowLayout(activity);
    }

    private static void verifyPatternSavedStateAndSnap(final Activity activity) {
        final List<GridPatternGroupDefinition> patterns = buildMosaicPatterns(true);
        final RecyclerView first = new RecyclerView(activity);
        final PatternLayoutManager firstManager =
                new PatternLayoutManager(RecyclerView.VERTICAL, NO_SPACING, ASPECT_RATIO, patterns);
        final TileAdapter firstAdapter = new TileAdapter(ITEM_COUNT);
        first.setLayoutManager(firstManager);
        first.setAdapter(firstAdapter);
        final PatternSnapHelper snapHelper = new PatternSnapHelper();
        snapHelper.attachToRecyclerView(first);
        activity.setContentView(first);
        JavaContractProbe.measureAndLayout(first, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final View snapView = snapHelper.findSnapView(firstManager);
        JavaContractProbe.check(snapView != null, "Expected PatternSnapHelper to find snap view");
        final int[] distance = snapHelper.calculateDistanceToFinalSnap(firstManager, snapView);
        final boolean hasTwoComponents = distance != null && distance.length == DISTANCE_COMPONENTS;
        JavaContractProbe.check(
                hasTwoComponents, "Expected PatternSnapHelper distance array of length 2");
        final int target = snapHelper.findTargetSnapPosition(firstManager, 0, SNAP_VELOCITY_Y);
        JavaContractProbe.check(target >= 0, "Expected valid target snap position");
        firstManager.scrollToPosition(SAVED_ANCHOR_POSITION);
        JavaContractProbe.measureAndLayout(first, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final RecyclerView.State beforeState = new RecyclerView.State();
        final int offsetBefore = firstManager.computeVerticalScrollOffset(beforeState);
        JavaContractProbe.check(
                offsetBefore > 0, "Expected positive vertical scroll offset before save");
        final Parcelable rawSaved = firstManager.onSaveInstanceState();
        JavaContractProbe.check(
                rawSaved != null, "Expected PatternLayoutManager.onSaveInstanceState non-null");
        final ClassLoader loader = activity.getClassLoader();
        final Parcelable parcelled = Parcels.roundTrip(rawSaved, loader);
        snapHelper.attachToRecyclerView(null);

        final RecyclerView restored = new RecyclerView(activity);
        final PatternLayoutManager restoredManager =
                new PatternLayoutManager(RecyclerView.VERTICAL, NO_SPACING, ASPECT_RATIO, patterns);
        final TileAdapter restoredAdapter = new TileAdapter(ITEM_COUNT);
        restored.setLayoutManager(restoredManager);
        restored.setAdapter(restoredAdapter);
        restoredManager.onRestoreInstanceState(parcelled);
        activity.setContentView(restored);
        JavaContractProbe.measureAndLayout(restored, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final RecyclerView.State afterState = new RecyclerView.State();
        final int offsetAfter = restoredManager.computeVerticalScrollOffset(afterState);
        JavaContractProbe.check(
                offsetAfter > 0,
                "Expected restored PatternLayoutManager scroll offset > 0, got " + offsetAfter);
        final View restoredHero = restoredManager.findViewByPosition(SAVED_ANCHOR_POSITION);
        JavaContractProbe.check(
                restoredHero != null,
                "Expected restored PatternLayoutManager to display saved anchor "
                        + SAVED_ANCHOR_POSITION);
    }

    private static void verifyHorizontalRtlPatternCompatibility(final Activity activity) {
        final List<GridPatternGroupDefinition> patterns = buildMosaicPatterns(false);
        final RecyclerView horizontal = new RecyclerView(activity);
        horizontal.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final PatternLayoutManager manager =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, NO_SPACING, ASPECT_RATIO, patterns);
        final TileAdapter adapter = new TileAdapter(ITEM_COUNT);
        horizontal.setLayoutManager(manager);
        horizontal.setAdapter(adapter);
        activity.setContentView(horizontal);
        JavaContractProbe.measureAndLayout(horizontal, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int direction = horizontal.getLayoutDirection();
        final boolean isRtl = direction == View.LAYOUT_DIRECTION_RTL;
        JavaContractProbe.check(isRtl, "Expected horizontal PatternLayoutManager RecyclerView RTL");
        final boolean canScroll = manager.canScrollHorizontally();
        JavaContractProbe.check(
                canScroll, "Expected horizontal PatternLayoutManager.canScrollHorizontally()");
        final View firstTile = manager.findViewByPosition(0);
        final View secondTile = manager.findViewByPosition(1);
        final boolean hasInitialTiles = firstTile != null && secondTile != null;
        JavaContractProbe.check(
                hasInitialTiles,
                "Expected horizontal PatternLayoutManager to lay out initial tiles");
        verifyTileLabel(firstTile, "Print 0");
        verifyTileLabel(secondTile, "Print 1");
        final int firstLeft = firstTile.getLeft();
        final int secondLeft = secondTile.getLeft();
        final int firstTop = firstTile.getTop();
        final int secondTop = secondTile.getTop();
        final boolean distinct = firstLeft != secondLeft || firstTop != secondTop;
        JavaContractProbe.check(distinct, "Expected distinct horizontal pattern tile coordinates");
        verifyHorizontalSnap(horizontal, manager, firstTile);
    }

    private static void verifyTileLabel(final View tile, final String expected) {
        final AccessibilityNodeInfo node = tile.createAccessibilityNodeInfo();
        final CharSequence description = node.getContentDescription();
        final boolean matches = description != null && expected.contentEquals(description);
        JavaContractProbe.check(matches, "Expected accessible tile label " + expected);
    }

    private static void verifyHorizontalSnap(
            final RecyclerView horizontal,
            final PatternLayoutManager manager,
            final View firstTile) {
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(horizontal);
        try {
            final View target = snap.findSnapView(manager);
            JavaContractProbe.check(target == firstTile, "Expected snap to the first RTL tile");
            final int position = manager.getPosition(target);
            JavaContractProbe.check(position == 0, "Snap target belongs to another item");
            verifyTileLabel(target, "Print 0");
        } finally {
            snap.attachToRecyclerView(null);
        }
    }

    private static void verifyAndroidXNestedFling(final Activity activity) {
        final BridgeNestedHost parent = new BridgeNestedHost(activity);
        activity.setContentView(parent);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, parent);
        final Rows rows = new Rows(ROW_HEIGHT);
        list.setAdapter(rows);
        list.setNestedScrollingEnabled(true);
        AndroidXNestedFling.install(list);
        parent.addView(list);
        JavaContractProbe.measureAndLayout(parent, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        Touches.fling(list, true, END_Y, START_Y, FLING_STEPS, FLING_STEP_MILLIS);
        final int nonTouchStarts = parent.nonTouchStartCount();
        JavaContractProbe.check(
                nonTouchStarts > 0,
                "Expected AndroidXNestedFling to start TYPE_NON_TOUCH nested fling");
    }

    private static void verifyPooledRowLayout(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View inflatedRoot = inflater.inflate(R.layout.pooled_row, host, false);
        final PooledRowLayout inflatedRow = inflatedRoot.findViewById(R.id.pooled_row);
        final HierarchyRecorder hierarchy = new HierarchyRecorder();
        inflatedRow.setOnHierarchyChangeListener(hierarchy);
        final TextView child = new TextView(activity);
        child.setText("pooled-xml");
        inflatedRow.addView(child);
        inflatedRow.removeView(child);
        final boolean addedOnce = hierarchy.addedCount() == 1;
        final boolean removedOnce = hierarchy.removedCount() == 1;
        JavaContractProbe.check(
                addedOnce && removedOnce,
                "Expected PooledRowLayout to forward hierarchy listener events");
        final RowLifecycle lifecycle = inflatedRow;
        lifecycle.onRowReleased();

        final ListView<PooledAdapter> list = JavaContractProbe.inflateVerticalList(activity, host);
        final PooledAdapter adapter = new PooledAdapter(activity);
        list.setAdapter(adapter);
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int childCount = list.getChildCount();
        JavaContractProbe.check(
                childCount > 0, "Expected ListView with PooledRowLayout rows to lay out");
        list.setAdapter(null);
    }

    static List<GridPatternGroupDefinition> buildMosaicPatterns(final boolean vertical) {
        final List<GridPatternItemDefinition> tiles = buildMosaicTiles(vertical);
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(vertical, tiles);
        return Collections.singletonList(group);
    }

    private static List<GridPatternItemDefinition> buildMosaicTiles(final boolean vertical) {
        if (vertical) {
            final GridPatternItemDefinition hero = new GridPatternItemDefinition(0, 0, 1, 2);
            final GridPatternItemDefinition left = new GridPatternItemDefinition(1, 0, 1, 1);
            final GridPatternItemDefinition right = new GridPatternItemDefinition(1, 1, 1, 1);
            return Arrays.asList(hero, left, right);
        }
        final GridPatternItemDefinition hero = new GridPatternItemDefinition(0, 0, 2, 1);
        final GridPatternItemDefinition top = new GridPatternItemDefinition(0, 1, 1, 1);
        final GridPatternItemDefinition bottom = new GridPatternItemDefinition(1, 1, 1, 1);
        return Arrays.asList(hero, top, bottom);
    }

    static final class TileHolder extends RecyclerView.ViewHolder {
        private final TextView mLabel;

        TileHolder(final TextView label) {
            super(label);
            mLabel = label;
        }
    }

    static final class TileAdapter extends RecyclerView.Adapter<TileHolder> {
        private final int mCount;

        TileAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public TileHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final Context context = parent.getContext();
            final TextView label = new TextView(context);
            return new TileHolder(label);
        }

        @Override
        public void onBindViewHolder(final TileHolder holder, final int position) {
            final String label = Integer.toString(position);
            holder.mLabel.setText(label);
            final String description = PRINT_PREFIX + label;
            holder.mLabel.setContentDescription(description);
        }
    }

    private static final class BridgeNestedHost extends FrameLayout
            implements NestedScrollingParent3 {
        private int mNonTouchStarts;

        BridgeNestedHost(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int axes, final int type) {
            final boolean vertical = (axes & ViewCompat.SCROLL_AXIS_VERTICAL) != 0;
            if (!vertical) {
                return false;
            }
            if (type == ViewCompat.TYPE_NON_TOUCH) {
                mNonTouchStarts += 1;
            }
            return true;
        }

        @Override
        public void onNestedScrollAccepted(
                final View child, final View target, final int axes, final int type) {}

        @Override
        public void onStopNestedScroll(final View target, final int type) {}

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                final int type,
                final int[] consumed) {}

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                final int type) {}

        @Override
        public void onNestedPreScroll(
                final View target,
                final int dx,
                final int dy,
                final int[] consumed,
                final int type) {}

        int nonTouchStartCount() {
            return mNonTouchStarts;
        }
    }

    private static final class HierarchyRecorder implements ViewGroup.OnHierarchyChangeListener {
        private int mAdded;
        private int mRemoved;

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            mAdded += 1;
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            mRemoved += 1;
        }

        int addedCount() {
            return mAdded;
        }

        int removedCount() {
            return mRemoved;
        }
    }

    private static final class PooledAdapter extends BaseAdapter {
        private static final int COUNT = 20;
        private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;

        private final Context mContext;

        PooledAdapter(final Context context) {
            mContext = context;
        }

        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final PooledRowLayout row = obtainRow(recycled);
            final TextView label = (TextView) row.getChildAt(0);
            label.setText("pooled-" + position);
            return row;
        }

        private PooledRowLayout obtainRow(final View recycled) {
            if (recycled != null) {
                return (PooledRowLayout) recycled;
            }
            final PooledRowLayout row = new PooledRowLayout(mContext);
            final ViewGroup.LayoutParams params =
                    new ViewGroup.LayoutParams(MATCH_PARENT, ROW_HEIGHT);
            row.setLayoutParams(params);
            final TextView label = new TextView(mContext);
            row.addView(label);
            return row;
        }
    }
}
