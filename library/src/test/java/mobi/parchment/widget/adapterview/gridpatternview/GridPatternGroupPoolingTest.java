// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.util.SparseBooleanArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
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
import mobi.parchment.widget.adapterview.SnapPosition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class GridPatternGroupPoolingTest {
    private static final int MAX_POOLED_GROUPS = 16;
    private static final int VIEWPORT_WIDTH = 300;
    private static final int VIEWPORT_HEIGHT = 300;

    @Test
    public void patternGridScrollRecyclesGroupsWithinBoundedPoolAndClearsReferences()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);

        final InspectableGridPatternView patternView = new InspectableGridPatternView(activity);
        patternView.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        patternView.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 3),
                        new GridPatternItemDefinition(0, 3, 1, 3),
                        new GridPatternItemDefinition(1, 3, 1, 3)));
        patternView.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 3),
                        new GridPatternItemDefinition(0, 3, 1, 3)));
        patternView.setAdapter(new TileAdapter(activity, 300));
        container.addView(
                patternView, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        final GridPatternLayoutManager manager = patternView.layoutManager();
        final List<?> cells = readFieldList(LayoutManager.class, manager, "mCells");
        final List<?> pool = readFieldList(GridPatternLayoutManager.class, manager, "mGroupPool");

        final Map<GridPatternGroup, Integer> lastPositionByGroup = new IdentityHashMap<>();
        final Set<GridPatternGroup> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        int reassignments = 0;
        int observedNonEmptyPoolSteps = 0;

        recordStep(cells, pool, lastPositionByGroup, distinct);

        for (int step = 0; step < 180; step++) {
            assertThat(patternView.scrollByPixels(25)).isEqualTo(25);
            if (!pool.isEmpty()) observedNonEmptyPoolSteps++;
            reassignments += recordStep(cells, pool, lastPositionByGroup, distinct);
        }
        for (int step = 0; step < 60; step++) {
            assertThat(patternView.scrollByPixels(-25)).isEqualTo(-25);
            if (!pool.isEmpty()) observedNonEmptyPoolSteps++;
            reassignments += recordStep(cells, pool, lastPositionByGroup, distinct);
        }

        assertThat(observedNonEmptyPoolSteps).isGreaterThan(0);
        assertThat(reassignments).isGreaterThanOrEqualTo(40);
        assertThat(distinct.size()).isLessThanOrEqualTo(MAX_POOLED_GROUPS);
        assertThat(pool.size()).isLessThanOrEqualTo(MAX_POOLED_GROUPS);
        assertThat(patternView.getFirstVisiblePosition()).isGreaterThan(0);
    }

    @Test
    public void patternGroupPoolCapsAtSixteenAndRejectsMismatchedHost()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);

        final InspectableGridPatternView tallPattern = new InspectableGridPatternView(activity);
        tallPattern.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        final List<GridPatternItemDefinition> sixColumnRow = new ArrayList<>();
        for (int column = 0; column < 6; column++) {
            sixColumnRow.add(new GridPatternItemDefinition(0, column, 1, 1));
        }
        tallPattern.add(sixColumnRow);
        tallPattern.setAdapter(new TileAdapter(activity, 300));
        container.addView(tallPattern, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, 1200));
        layout(tallPattern, VIEWPORT_WIDTH, 1200);

        final GridPatternLayoutManager tallManager = tallPattern.layoutManager();
        final List<?> cells = readFieldList(LayoutManager.class, tallManager, "mCells");
        final List<?> pool =
                readFieldList(GridPatternLayoutManager.class, tallManager, "mGroupPool");

        assertThat(cells.size()).isGreaterThanOrEqualTo(20);

        tallPattern.setAdapter(null);
        assertThat(cells).isEmpty();
        assertThat(pool).hasSize(MAX_POOLED_GROUPS);
        for (final Object pooled : pool) {
            assertClearedForPool((GridPatternGroup) pooled);
        }

        final FrameLayout host = new FrameLayout(activity);
        layout(host, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final AdapterViewManager adapterViewManager = new AdapterViewManager();
        adapterViewManager.setAdapter(new TileAdapter(activity, 12));
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        false,
                        4,
                        false,
                        false,
                        true,
                        1.0f);
        final GridPatternLayoutManager manager =
                new GridPatternLayoutManager(host, null, adapterViewManager, attributes);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        manager.addGridPatternGroupDefinition(definition);
        final List<?> directPool =
                readFieldList(GridPatternLayoutManager.class, manager, "mGroupPool");

        manager.recycleCellContainer(null);
        assertThat(directPool).isEmpty();

        final GridPatternGroup wrongHost =
                populateGroup(activity, definition, new FrameLayout(activity), true, 1.0f, 4);
        manager.recycleCellContainer(wrongHost);
        assertClearedForPool(wrongHost);
        assertThat(directPool).isEmpty();

        final GridPatternGroup wrongOrientation =
                populateGroup(activity, definition, host, false, 1.0f, 4);
        manager.recycleCellContainer(wrongOrientation);
        assertClearedForPool(wrongOrientation);
        assertThat(directPool).isEmpty();

        final GridPatternGroup wrongRatio =
                populateGroup(activity, definition, host, true, 2.0f, 4);
        manager.recycleCellContainer(wrongRatio);
        assertClearedForPool(wrongRatio);
        assertThat(directPool).isEmpty();

        final GridPatternGroup matching = populateGroup(activity, definition, host, true, 1.0f, 4);
        manager.recycleCellContainer(matching);
        assertClearedForPool(matching);
        assertThat(directPool).hasSize(1);
        assertThat(directPool.get(0)).isSameAs(matching);

        final GridPatternGroup reused = manager.getCell(0);
        assertThat(reused).isSameAs(matching);
        assertThat(directPool).isEmpty();
        assertThat(reused.firstPosition()).isEqualTo(-1);
        assertThat(reused.getNumberOfItems()).isEqualTo(1);
        assertThat(reused.getGridPatternGroupDefinition()).isNotNull();

        final GridPatternGroup subclass =
                new NoGetViewsPatternGroup(definition, host, true, 1.0f, 4);
        manager.recycleCellContainer(subclass);
        assertClearedForPool(subclass);
        assertThat(directPool).isEmpty();

        ((ViewGroup) tallPattern.getParent()).removeView(tallPattern);
        assertThat(pool).isEmpty();
    }

    @Test
    public void reentrantTeardownDuringMultiTilePatternGroupRecycleDoesNotCrashOrAlias()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);

        final InspectableGridPatternView patternView = new InspectableGridPatternView(activity);
        patternView.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        patternView.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 3),
                        new GridPatternItemDefinition(0, 3, 1, 3),
                        new GridPatternItemDefinition(1, 3, 1, 3)));
        final boolean[] triggered = new boolean[1];
        final BaseAdapter replacement = new TileAdapter(activity, 9);
        final BaseAdapter reentrantAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 30;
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
                        final UnbindTile tile =
                                convertView != null
                                        ? (UnbindTile) convertView
                                        : new UnbindTile(
                                                activity,
                                                () -> {
                                                    if (!triggered[0]) {
                                                        triggered[0] = true;
                                                        patternView.setAdapter(replacement);
                                                    }
                                                });
                        tile.setLayoutParams(
                                new ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT));
                        tile.setTag(position);
                        return tile;
                    }
                };
        patternView.setAdapter(reentrantAdapter);
        container.addView(
                patternView, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        patternView.setAdapter(null);
        assertThat(triggered[0]).isTrue();

        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final GridPatternLayoutManager manager = patternView.layoutManager();
        final List<?> cells = readFieldList(LayoutManager.class, manager, "mCells");
        final List<?> pool = readFieldList(GridPatternLayoutManager.class, manager, "mGroupPool");
        final Set<GridPatternGroup> active = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : cells) {
            assertThat(active.add((GridPatternGroup) item)).isTrue();
        }
        final Set<GridPatternGroup> seenPool = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : pool) {
            final GridPatternGroup pooled = (GridPatternGroup) item;
            assertThat(seenPool.add(pooled)).isTrue();
            assertThat(active.contains(pooled)).isFalse();
            assertClearedForPool(pooled);
        }
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringPatternGroupTeardownLeavesNoZombieChildren()
            throws ReflectiveOperationException {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);

        final InspectableGridPatternView patternView = new InspectableGridPatternView(activity);
        patternView.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        patternView.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 3),
                        new GridPatternItemDefinition(0, 3, 1, 3),
                        new GridPatternItemDefinition(1, 3, 1, 3)));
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
                        return 30;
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
                        final UnbindTile tile =
                                convertView != null
                                        ? (UnbindTile) convertView
                                        : new UnbindTile(
                                                activity,
                                                () -> {
                                                    if (!armed[0]) return;
                                                    unboundCount[0]++;
                                                    if (!triggered[0]) {
                                                        triggered[0] = true;
                                                        notifyDataSetChanged();
                                                    }
                                                });
                        tile.setLayoutParams(
                                new ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT));
                        tile.setTag(position);
                        return tile;
                    }
                };
        patternView.setAdapter(adapter);
        container.addView(
                patternView, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        final int initialChildren = patternView.getChildCount();
        assertThat(initialChildren).isGreaterThanOrEqualTo(3);

        armed[0] = true;
        adapter.notifyDataSetChanged();
        assertThat(triggered[0]).isTrue();
        assertThat(patternView.getChildCount()).isZero();
        assertThat(unboundCount[0]).isEqualTo(initialChildren);

        final GridPatternLayoutManager manager = patternView.layoutManager();
        final AdapterViewManager recycler =
                (AdapterViewManager)
                        readField(AdapterViewDataSetObserver.class, manager, "mAdapterViewManager");
        final Map<?, ?> attached =
                (Map<?, ?>) readField(AdapterViewManager.class, recycler, "mAttached");
        assertThat(attached).isEmpty();

        armed[0] = false;
        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final List<?> cells = readFieldList(LayoutManager.class, manager, "mCells");
        int expectedChildren = 0;
        for (final Object item : cells) {
            expectedChildren += ((GridPatternGroup) item).getNumberOfItems();
        }
        assertThat(patternView.getChildCount()).isEqualTo(expectedChildren);

        triggered[0] = false;
        unboundCount[0] = 0;
        armed[0] = true;
        patternView.setSelection(18);
        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(triggered[0]).isTrue();
        armed[0] = false;
        layout(patternView, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        int postJumpChildren = 0;
        for (final Object item : cells) {
            postJumpChildren += ((GridPatternGroup) item).getNumberOfItems();
        }
        assertThat(patternView.getChildCount()).isEqualTo(postJumpChildren);
    }

    @Test
    public void measureGridPatternGroupMeasuresAllTilesWithoutCallingGetViews() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = new FrameLayout(activity);
        layout(host, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        final AdapterViewManager adapterViewManager = new AdapterViewManager();
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        false,
                        0,
                        false,
                        false,
                        true,
                        1.0f);
        final GridPatternLayoutManager manager =
                new GridPatternLayoutManager(host, null, adapterViewManager, attributes);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(
                        true,
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 2, 2),
                                new GridPatternItemDefinition(0, 2, 1, 1),
                                new GridPatternItemDefinition(1, 2, 1, 1)));

        final NoGetViewsPatternGroup eagerGroup =
                new NoGetViewsPatternGroup(definition, host, true, 1.0f, 0);
        final View first = tileView(activity);
        final View second = tileView(activity);
        final View third = tileView(activity);
        eagerGroup.addView(first);
        eagerGroup.addView(second);
        eagerGroup.addView(third);

        manager.measure(eagerGroup, host);
        assertThat(first.getMeasuredWidth()).isEqualTo(200);
        assertThat(first.getMeasuredHeight()).isEqualTo(200);
        assertThat(second.getMeasuredWidth()).isEqualTo(100);
        assertThat(second.getMeasuredHeight()).isEqualTo(100);
        assertThat(third.getMeasuredWidth()).isEqualTo(100);
        assertThat(third.getMeasuredHeight()).isEqualTo(100);

        final NoGetViewsPatternGroup virtualGroup =
                new NoGetViewsPatternGroup(definition, host, true, 1.0f, 0);
        virtualGroup.virtualize(12, 3);
        final View sparseZero = tileView(activity);
        final View sparseTwo = tileView(activity);
        virtualGroup.insert(0, 0, sparseZero);
        virtualGroup.insert(1, 2, sparseTwo);

        manager.measure(virtualGroup, host);
        assertThat(sparseZero.getMeasuredWidth()).isEqualTo(200);
        assertThat(sparseZero.getMeasuredHeight()).isEqualTo(200);
        assertThat(sparseTwo.getMeasuredWidth()).isEqualTo(100);
        assertThat(sparseTwo.getMeasuredHeight()).isEqualTo(100);
    }

    private static int recordStep(
            final List<?> cells,
            final List<?> pool,
            final Map<GridPatternGroup, Integer> lastPositionByGroup,
            final Set<GridPatternGroup> distinct)
            throws ReflectiveOperationException {
        assertThat(pool.size()).isLessThanOrEqualTo(MAX_POOLED_GROUPS);
        final Set<GridPatternGroup> active = Collections.newSetFromMap(new IdentityHashMap<>());
        int reassignments = 0;

        for (final Object item : cells) {
            final GridPatternGroup group = (GridPatternGroup) item;
            assertThat(active.add(group)).isTrue();
            distinct.add(group);
            final int firstPosition = group.firstPosition();
            assertThat(firstPosition).isGreaterThanOrEqualTo(0);
            for (int child = 0; child < group.getNumberOfItems(); child++) {
                final int expectedPosition = firstPosition + group.tileIndex(child);
                assertThat(group.getView(child).getTag()).isEqualTo(expectedPosition);
            }
            final Integer previous = lastPositionByGroup.put(group, firstPosition);
            if (previous != null && previous.intValue() != firstPosition) {
                reassignments++;
            }
        }

        final Set<GridPatternGroup> seenPooled = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object item : pool) {
            final GridPatternGroup pooled = (GridPatternGroup) item;
            assertThat(seenPooled.add(pooled)).isTrue();
            distinct.add(pooled);
            assertThat(active.contains(pooled)).isFalse();
            assertClearedForPool(pooled);
        }
        return reassignments;
    }

    private static GridPatternGroup populateGroup(
            final Activity activity,
            final GridPatternGroupDefinition definition,
            final ViewGroup host,
            final boolean isVerticalScroll,
            final float stretchRatio,
            final int cellSpacing) {
        final GridPatternGroup group =
                new GridPatternGroup(definition, host, isVerticalScroll, stretchRatio, cellSpacing);
        group.virtualize(10, 1);
        group.setStartOffset(120);
        group.mAnchorId = 99L;
        group.mHasAnchorId = true;
        group.rememberViewport(group.geometry(), 300, 10, 0, 200);
        group.insert(0, 0, new View(activity));
        return group;
    }

    private static void assertClearedForPool(final GridPatternGroup group)
            throws ReflectiveOperationException {
        assertThat(group.isEmpty()).isTrue();
        assertThat(group.getNumberOfItems()).isZero();
        assertThat(group.getGridPatternGroupDefinition()).isNull();
        assertThat(readField(GridPatternGroup.class, group, "mCellSpacing")).isEqualTo(0);
        assertThat(group.firstPosition()).isEqualTo(-1);
        assertThat(group.mHasAnchorId).isFalse();
        assertThat(group.mAnchorId).isZero();
        assertThat(readField(GridPatternGroup.class, group, "mVisibleGeometry")).isNull();
        assertThat(readField(GridPatternGroup.class, group, "mStartOffset")).isEqualTo(0);
        assertThat(readField(GridPatternGroup.class, group, "mViewportEnd")).isEqualTo(0);
        assertThat(readField(GridPatternGroup.class, group, "mSelectedPosition")).isEqualTo(0);
        assertThat(readField(GridPatternGroup.class, group, "mMinimumStart")).isEqualTo(0);
        assertThat(readField(GridPatternGroup.class, group, "mMaximumStart")).isEqualTo(0);
        assertThat(readField(GridPatternGroup.class, group, "mLogicalCount")).isEqualTo(0);
        final SparseBooleanArray tileIndices =
                (SparseBooleanArray) readField(GridPatternGroup.class, group, "mTileIndices");
        assertThat(tileIndices.size()).isZero();
    }

    private static View tileView(final Context context) {
        final View view = new View(context);
        view.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return view;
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

    private static final class InspectableGridPatternView extends GridPatternView<BaseAdapter> {
        InspectableGridPatternView(final Context context) {
            super(context);
        }

        GridPatternLayoutManager layoutManager() {
            return (GridPatternLayoutManager) sceneLayout();
        }
    }

    private static final class NoGetViewsPatternGroup extends GridPatternGroup {
        NoGetViewsPatternGroup(
                final GridPatternGroupDefinition definition,
                final ViewGroup viewGroup,
                final boolean isVerticalScroll,
                final float stretchRatio,
                final int cellSpacing) {
            super(definition, viewGroup, isVerticalScroll, stretchRatio, cellSpacing);
        }

        @Override
        public List<View> getViews() {
            throw new AssertionError("measure(GridPatternGroup, ViewGroup) must not call getViews");
        }
    }

    private static final class TileAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;

        TileAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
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
            final View view = convertView != null ? convertView : tileView(mContext);
            view.setTag(position);
            return view;
        }
    }

    private static final class UnbindTile extends View implements RowLifecycle {
        private final Runnable mOnUnbind;

        private UnbindTile(final Context context, final Runnable onUnbind) {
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
