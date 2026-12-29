// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mobi.parchment.widget.adapterview.AdapterViewDataSetObserver;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.RowLifecycle;
import mobi.parchment.widget.adapterview.SnapAlignment;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class CellContainerPoolingTest {
    private static final int MAX_POOLED_GROUPS = 16;
    private static final int VIEWPORT_WIDTH = 300;
    private static final int VIEWPORT_HEIGHT = 300;
    private static final int ROW_HEIGHT = 50;

    @Test
    public void uniformGridScrollRecyclesGroupsWithinBoundedPoolAndClearsViews()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final InspectableGridView grid =
                attachGrid(activity, VIEWPORT_WIDTH, VIEWPORT_HEIGHT, ROW_HEIGHT, 300);

        verifyScrollRecycling(grid, false);
    }

    @Test
    public void spanningGridScrollRecyclesGroupsAndResetsFirstPosition()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final InspectableGridView grid =
                attachGrid(activity, VIEWPORT_WIDTH, VIEWPORT_HEIGHT, ROW_HEIGHT, 300);
        grid.setSpanSizeLookup((position, laneCount) -> {
            switch (position % 5) {
                case 0:
                    return laneCount;
                case 1:
                    return Math.min(2, laneCount);
                default:
                    return 1;
            }
        });
        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        verifyScrollRecycling(grid, true);
    }

    @Test
    public void gridGroupPoolCapsAtSixteenAndRejectsMismatchedOrientation()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final InspectableGridView tallGrid = attachGrid(activity, VIEWPORT_WIDTH, 1000, 40, 300);
        final GridLayoutManager tallManager = tallGrid.layoutManager();
        final List<?> cells = readFieldList(LayoutManager.class, tallManager, "mCells");
        final List<?> pool = readFieldList(GridLayoutManager.class, tallManager, "mGroupPool");

        assertThat(cells.size()).isGreaterThanOrEqualTo(20);

        tallGrid.setAdapter(null);
        assertThat(cells).isEmpty();
        assertThat(pool).hasSize(MAX_POOLED_GROUPS);
        for (final Object pooled : pool) {
            final Group group = (Group) pooled;
            assertThat(group.isEmpty()).isTrue();
            assertThat(group.getNumberOfItems()).isZero();
            assertThat(group.firstPosition()).isZero();
        }

        final InspectableGridView freshGrid =
                attachGrid(activity, VIEWPORT_WIDTH, VIEWPORT_HEIGHT, ROW_HEIGHT, 0);
        final GridLayoutManager manager = freshGrid.layoutManager();
        final List<?> freshPool = readFieldList(GridLayoutManager.class, manager, "mGroupPool");

        manager.recycleCellContainer(null);
        assertThat(freshPool).isEmpty();

        final Group horizontal = new Group(false, 42);
        horizontal.addView(new View(activity));
        manager.recycleCellContainer(horizontal);
        assertThat(horizontal.isEmpty()).isTrue();
        assertThat(horizontal.getNumberOfItems()).isZero();
        assertThat(horizontal.firstPosition()).isZero();
        assertThat(freshPool).isEmpty();

        final Group vertical = new Group(true, 17);
        vertical.addView(new View(activity));
        manager.recycleCellContainer(vertical);
        assertThat(vertical.isEmpty()).isTrue();
        assertThat(vertical.getNumberOfItems()).isZero();
        assertThat(vertical.firstPosition()).isZero();
        assertThat(freshPool).hasSize(1);
        assertThat(freshPool.get(0)).isSameAs(vertical);

        final Group customSubclass = new Group(true, 9) {};
        customSubclass.addView(new View(activity));
        manager.recycleCellContainer(customSubclass);
        assertThat(customSubclass.isEmpty()).isTrue();
        assertThat(freshPool).hasSize(1);

        ((ViewGroup) tallGrid.getParent()).removeView(tallGrid);
        assertThat(pool).isEmpty();
    }

    @Test
    public void wrapContentProbeMeasureRecyclesGroupsIntoPoolWithoutLeakingViews()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);
        final InspectableGridView grid = new InspectableGridView(activity);
        grid.setFixedLaneCount(3);
        grid.setAdapter(new FixedRowsAdapter(activity, 30, ROW_HEIGHT));
        container.addView(
                grid,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, VIEWPORT_HEIGHT));

        grid.measure(
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_WIDTH, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_HEIGHT, View.MeasureSpec.EXACTLY));

        final List<?> pool =
                readFieldList(GridLayoutManager.class, grid.layoutManager(), "mGroupPool");
        assertThat(pool).isNotEmpty();
        final Set<Group> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : pool) {
            final Group pooled = (Group) item;
            assertThat(seen.add(pooled)).isTrue();
            assertThat(pooled.isEmpty()).isTrue();
            assertThat(pooled.getNumberOfItems()).isZero();
        }
    }

    @Test
    public void reentrantAdapterChangeDuringMultiViewGroupTeardownDoesNotCrashOrAlias()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);
        final InspectableGridView grid = new InspectableGridView(activity);
        grid.setFixedLaneCount(3);
        final boolean[] triggered = new boolean[1];
        final BaseAdapter replacement = new FixedRowsAdapter(activity, 6, ROW_HEIGHT);
        final BaseAdapter reentrantAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 24;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final UnbindRow row =
                                convertView != null
                                        ? (UnbindRow) convertView
                                        : new UnbindRow(
                                                activity,
                                                () -> {
                                                    if (!triggered[0]) {
                                                        triggered[0] = true;
                                                        grid.setAdapter(replacement);
                                                    }
                                                });
                        row.setLayoutParams(
                                new ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT, ROW_HEIGHT));
                        row.setTag(position);
                        return row;
                    }
                };
        grid.setAdapter(reentrantAdapter);
        container.addView(grid, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        grid.setAdapter(null);
        assertThat(triggered[0]).isTrue();

        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final GridLayoutManager manager = grid.layoutManager();
        final List<?> cells = readFieldList(LayoutManager.class, manager, "mCells");
        final List<?> pool = readFieldList(GridLayoutManager.class, manager, "mGroupPool");
        final Set<Group> active = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : cells) {
            assertThat(active.add((Group) item)).isTrue();
        }
        final Set<Group> seenPool = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : pool) {
            final Group pooled = (Group) item;
            assertThat(seenPool.add(pooled)).isTrue();
            assertThat(active.contains(pooled)).isFalse();
            assertThat(pooled.isEmpty()).isTrue();
        }
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringMultiViewGroupTeardownLeavesNoZombieChildren()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);
        final InspectableGridView grid = new InspectableGridView(activity);
        grid.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        grid.setFixedLaneCount(3);
        final boolean[] armed = new boolean[1];
        final boolean[] triggered = new boolean[1];
        final int[] unboundCount = new int[1];
        final BaseAdapter adapter =
                new BaseAdapter() {
                    @Override
                    public boolean hasStableIds() {
                        return true;
                    }

                    @Override
                    public int getCount() {
                        return 24;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final UnbindRow row =
                                convertView != null
                                        ? (UnbindRow) convertView
                                        : new UnbindRow(
                                                activity,
                                                () -> {
                                                    if (!armed[0]) return;
                                                    unboundCount[0]++;
                                                    if (!triggered[0]) {
                                                        triggered[0] = true;
                                                        notifyDataSetChanged();
                                                    }
                                                });
                        row.setLayoutParams(
                                new ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT, ROW_HEIGHT));
                        row.setTag(position);
                        return row;
                    }
                };
        grid.setAdapter(adapter);
        container.addView(grid, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        final int initialChildren = grid.getChildCount();
        assertThat(initialChildren).isGreaterThanOrEqualTo(6);

        armed[0] = true;
        adapter.notifyDataSetChanged();
        assertThat(triggered[0]).isTrue();
        assertThat(grid.getChildCount()).isZero();
        assertThat(unboundCount[0]).isEqualTo(initialChildren);

        final GridLayoutManager manager = grid.layoutManager();
        final AdapterViewManager recycler =
                (AdapterViewManager)
                        readField(AdapterViewDataSetObserver.class, manager, "mAdapterViewManager");
        final Object cache = readField(AdapterViewManager.class, recycler, "mCache");
        final Map<?, ?> attached = (Map<?, ?>) readField(cache.getClass(), cache, "mAttached");
        assertThat(attached).isEmpty();

        armed[0] = false;
        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final List<?> cells = readFieldList(LayoutManager.class, manager, "mCells");
        int expectedChildren = 0;
        for (final Object item : cells) {
            expectedChildren += ((Group) item).getNumberOfItems();
        }
        assertThat(grid.getChildCount()).isEqualTo(expectedChildren);

        triggered[0] = false;
        unboundCount[0] = 0;
        armed[0] = true;
        grid.setSelection(18);
        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(triggered[0]).isTrue();
        armed[0] = false;
        layout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        int postJumpChildren = 0;
        for (final Object item : cells) {
            postJumpChildren += ((Group) item).getNumberOfItems();
        }
        assertThat(grid.getChildCount()).isEqualTo(postJumpChildren);
    }

    private static void verifyScrollRecycling(
            final InspectableGridView grid, final boolean spanning)
            throws ReflectiveOperationException {
        final GridLayoutManager manager = grid.layoutManager();
        final List<?> cells = readFieldList(LayoutManager.class, manager, "mCells");
        final List<?> pool = readFieldList(GridLayoutManager.class, manager, "mGroupPool");

        final Map<Group, Integer> lastPositionByGroup = new IdentityHashMap<>();
        final Set<Group> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        int reassignments = 0;
        int observedNonEmptyPoolSteps = 0;

        recordStep(cells, pool, lastPositionByGroup, distinct, spanning);

        for (int step = 0; step < 120; step++) {
            assertThat(grid.scrollByPixels(25)).isEqualTo(25);
            if (!pool.isEmpty()) observedNonEmptyPoolSteps++;
            reassignments += recordStep(cells, pool, lastPositionByGroup, distinct, spanning);
        }
        for (int step = 0; step < 40; step++) {
            assertThat(grid.scrollByPixels(-25)).isEqualTo(-25);
            if (!pool.isEmpty()) observedNonEmptyPoolSteps++;
            reassignments += recordStep(cells, pool, lastPositionByGroup, distinct, spanning);
        }

        assertThat(observedNonEmptyPoolSteps).isGreaterThan(0);
        assertThat(reassignments).isGreaterThanOrEqualTo(40);
        assertThat(distinct.size()).isLessThanOrEqualTo(MAX_POOLED_GROUPS);
        assertThat(pool.size()).isLessThanOrEqualTo(MAX_POOLED_GROUPS);
        assertThat(grid.getFirstVisiblePosition()).isGreaterThan(0);
    }

    private static int recordStep(
            final List<?> cells,
            final List<?> pool,
            final Map<Group, Integer> lastPositionByGroup,
            final Set<Group> distinct,
            final boolean spanning) {
        assertThat(pool.size()).isLessThanOrEqualTo(MAX_POOLED_GROUPS);
        final Set<Group> active = Collections.newSetFromMap(new IdentityHashMap<>());
        int reassignments = 0;

        for (final Object item : cells) {
            final Group group = (Group) item;
            assertThat(active.add(group)).isTrue();
            distinct.add(group);
            assertThat(group.getNumberOfItems()).isGreaterThan(0);
            final int firstTag = ((Integer) group.getView(0).getTag()).intValue();
            if (spanning) {
                assertThat(group.firstPosition()).isEqualTo(firstTag);
            }
            final Integer previous = lastPositionByGroup.put(group, firstTag);
            if (previous != null && previous.intValue() != firstTag) {
                reassignments++;
            }
        }

        final Set<Group> seenPooled = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : pool) {
            final Group pooled = (Group) item;
            assertThat(seenPooled.add(pooled)).isTrue();
            distinct.add(pooled);
            assertThat(active.contains(pooled)).isFalse();
            assertThat(pooled.isEmpty()).isTrue();
            assertThat(pooled.getNumberOfItems()).isZero();
            assertThat(pooled.firstPosition()).isZero();
        }
        return reassignments;
    }

    private static InspectableGridView attachGrid(
            final Activity activity,
            final int width,
            final int height,
            final int rowHeight,
            final int count) {
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);
        final InspectableGridView grid = new InspectableGridView(activity);
        grid.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        grid.setFixedLaneCount(3);
        grid.setAdapter(new FixedRowsAdapter(activity, count, rowHeight));
        container.addView(grid, new FrameLayout.LayoutParams(width, height));
        layout(grid, width, height);
        return grid;
    }

    private static void layout(final View view, final int width, final int height) {
        view.forceLayout();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static List<?> readFieldList(
            final Class<?> owner, final Object target, final String name)
            throws ReflectiveOperationException {
        return (List<?>) readField(owner, target, name);
    }

    private static Object readField(final Class<?> owner, final Object target, final String name)
            throws ReflectiveOperationException {
        final Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static final class InspectableGridView extends GridView<BaseAdapter> {
        InspectableGridView(final Context context) {
            super(context);
        }

        GridLayoutManager layoutManager() {
            return (GridLayoutManager) sceneLayout();
        }
    }

    private static final class FixedRowsAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mRowHeight;

        FixedRowsAdapter(final Context context, final int count, final int rowHeight) {
            mContext = context;
            mCount = count;
            mRowHeight = rowHeight;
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
            final View view = convertView != null ? convertView : new View(mContext);
            view.setTag(position);
            if (convertView == null) {
                view.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, mRowHeight));
            }
            return view;
        }
    }

    private static final class UnbindRow extends View implements RowLifecycle {
        private final Runnable mOnUnbind;

        private UnbindRow(final Context context, final Runnable onUnbind) {
            super(context);
            mOnUnbind = onUnbind;
        }

        @Override
        public void onRowUnbound() {
            mOnUnbind.run();
        }

        @Override
        public void onRowReleased() {}
    }
}
