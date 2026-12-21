// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.CancellationSignal;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncListAdapter;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.ItemContentAdapter;
import mobi.parchment.widget.adapterview.LayoutManagerState;
import mobi.parchment.widget.adapterview.NestedFlingConnection;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxSceneMap;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RowLifecycle;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.StableLayoutManagerState;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;

final class JavaContractProbe {
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;
    private static final int ROW_HEIGHT = 60;
    private static final int HORIZONTAL_ITEM_WIDTH = 80;
    private static final int HORIZONTAL_ITEM_HEIGHT = 120;
    private static final int EDGE_ROW_COUNT = 6;
    private static final int PARALLAX_PLANE_COUNT = 2;
    private static final int PREPEND_COUNT = 5;
    private static final int REMOVE_START = 2;
    private static final int REMOVE_COUNT = 3;
    private static final int EXPECTED_ASYNC_COUNT = 3;
    private static final long SECOND_ASYNC_ID = 2L;
    private static final int EXPECTED_ASYNC_MIDDLE_INDEX = 1;
    private static final int HERO_COLUMN_SPAN = 2;
    private static final int FLING_STEPS = 5;
    private static final long FLING_STEP_MILLIS = 8L;
    private static final int DRAG_STEPS = 4;
    private static final long DRAG_STEP_MILLIS = 16L;
    private static final float START_Y = 40f;
    private static final float END_Y = 220f;
    private static final String PAYLOAD_BADGE = "badge";
    private static final int SECTION_ADAPTER_CAPACITY = 2;
    private static final int FIRST_SECTION_KEY = 1;
    private static final int SECOND_SECTION_KEY = 2;
    private static final int CACHE_SIZE_ZERO = 0;
    private static final int PREFETCH_COUNT = 2;
    private static final int RECYCLE_SCROLL_PAGES = 4;
    private static final int MAX_END_SCROLL_STEPS = 12;
    private static final int MOVE_FROM_INDEX = 1;
    private static final int MOVE_TO_INDEX = 3;
    private static final double HANDOFF_MIDPOINT = 0.5d;

    private ListView<Rows> mFlingList;
    private Rows mFlingRows;
    private ListView<MutableIncrementalAdapter> mIncrementalList;
    private MutableIncrementalAdapter mIncrementalAdapter;
    private RecordingScrollListener mIncrementalScrollListener;
    private TextAsyncAdapter mAsyncAdapter;
    private ListView<TextAsyncAdapter> mAsyncList;
    private ExecutorService mPreparedExecutor;

    void verifyCoreContracts(final Activity activity) {
        verifyParallaxJavaContract(activity);
        verifyPositionalSavedState(activity);
        verifyEdgeFeedback(activity);
        verifyHorizontalRtlCompatibility(activity);
        verifyGridPatternView(activity);
        verifySectionAdapter(activity);
        verifyGestureLifecycleAndNestedFling(activity);
        startLiveFlingAndAsyncProbes(activity);
    }

    boolean isAsyncVerificationReady() {
        final boolean flingIdle =
                mFlingRows == null || mFlingRows.scrollState() == ScrollState.idle;
        final boolean incrementalIdle =
                mIncrementalScrollListener == null
                        || mIncrementalScrollListener.scrollState() == ScrollState.idle;
        final boolean asyncDone =
                mAsyncAdapter == null || mAsyncAdapter.getCount() == EXPECTED_ASYNC_COUNT;
        return flingIdle && incrementalIdle && asyncDone;
    }

    void finishAsyncContracts() {
        try {
            if (mFlingList == null || mFlingRows == null) {
                throw new IllegalStateException("Fling probe was not started");
            }
            final ScrollState flingFinalState = mFlingRows.scrollState();
            final boolean flingIdle = flingFinalState == ScrollState.idle;
            check(
                    flingIdle,
                    "Expected fling to settle cleanly to idle after mid-fling mutation, got "
                            + flingFinalState);
            final int flingCount = mFlingRows.getCount();
            assertConsistentChildren(mFlingList, flingCount);

            if (mIncrementalList == null
                    || mIncrementalAdapter == null
                    || mIncrementalScrollListener == null) {
                throw new IllegalStateException("Incremental fling probe was not started");
            }
            final ScrollState incrementalFinalState = mIncrementalScrollListener.scrollState();
            final boolean incrementalIdle = incrementalFinalState == ScrollState.idle;
            check(
                    incrementalIdle,
                    "Expected incremental fling to settle to idle after mid-fling updates, got "
                            + incrementalFinalState);
            final int incrementalCount = mIncrementalAdapter.getCount();
            assertConsistentChildren(mIncrementalList, incrementalCount);

            if (mAsyncAdapter == null || mAsyncList == null) {
                throw new IllegalStateException("Async probe was not started");
            }
            final int count = mAsyncAdapter.getCount();
            final boolean expectedCount = count == EXPECTED_ASYNC_COUNT;
            check(
                    expectedCount,
                    "Expected AsyncListAdapter initial count "
                            + EXPECTED_ASYNC_COUNT
                            + ", got "
                            + count);
            final int middlePosition = mAsyncAdapter.positionForStableId(SECOND_ASYNC_ID);
            final boolean expectedMiddle = middlePosition == EXPECTED_ASYNC_MIDDLE_INDEX;
            check(expectedMiddle, "Expected stable ID 2 at index 1, got " + middlePosition);
            measureAndLayout(mAsyncList, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
            final int childCount = mAsyncList.getChildCount();
            final boolean expectedChildren = childCount == EXPECTED_ASYNC_COUNT;
            check(expectedChildren, "Expected 3 laid out async rows, got " + childCount);
        } finally {
            if (mPreparedExecutor != null) {
                mPreparedExecutor.shutdownNow();
                mPreparedExecutor = null;
            }
        }
    }

    private static void verifyParallaxJavaContract(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View root = inflater.inflate(R.layout.planes, host, false);
        final ParallaxView parallax = root.findViewById(R.id.stage);
        final FrameLayout frame = parallax;
        final int planeCount = frame.getChildCount();
        final boolean hasTwoPlanes = planeCount == PARALLAX_PLANE_COUNT;
        check(hasTwoPlanes, "Expected 2 parallax planes inside FrameLayout");
        final ListView<Rows> background = frame.findViewById(R.id.background);
        final ListView<Rows> foreground = frame.findViewById(R.id.foreground);
        final Rows backRows = new Rows(ROW_HEIGHT);
        final Rows frontRows = new Rows(ROW_HEIGHT);
        background.setAdapter(backRows);
        foreground.setAdapter(frontRows);

        final long[] frontIds = new long[] {0L, 1L};
        final long[] backIds = new long[] {0L, 1L};
        final ParallaxSceneMap idMap = new ParallaxSceneMap(frontIds, backIds);
        final ParallaxOptions idOptions = new ParallaxOptions.Builder().sceneMap(idMap).build();
        parallax.setOptions(idOptions);
        final ParallaxOptions activeIdOptions = parallax.getOptions();
        check(activeIdOptions == idOptions, "Expected ParallaxView to retain ID-mapped options");

        final int[] byPositionIndices = new int[] {0, 1, 2};
        final ParallaxSceneMap positionMap = ParallaxSceneMap.byPosition(byPositionIndices);
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.CONTENT)
                        .underfill(ParallaxOptions.Gravity.START)
                        .fallback(ParallaxOptions.Fallback.LOCAL)
                        .seam(ParallaxOptions.Seam.HOLD)
                        .interior(ParallaxOptions.Interior.PAN)
                        .curve(ParallaxOptions.Curve.SMOOTHSTEP)
                        .handoff(HANDOFF_MIDPOINT)
                        .sceneMap(positionMap)
                        .build();
        parallax.setOptions(options);
        final ParallaxOptions current = parallax.getOptions();
        check(current == options, "Expected ParallaxView.getOptions to return assigned options");
        parallax.setMotionEnabled(false);
        parallax.setMotionEnabled(true);
        host.addView(frame);
        measureAndLayout(frame, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int frontChildren = foreground.getChildCount();
        check(frontChildren > 1, "Expected foreground parallax list to lay out rows");
    }

    private static void verifyPositionalSavedState(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = inflateVerticalList(activity, host);
        final Rows positional = new Rows(ROW_HEIGHT, false);
        final boolean hasStable = positional.hasStableIds();
        check(!hasStable, "Expected positional adapter to disable stable IDs");
        list.setAdapter(positional);
        host.addView(list);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int scrollForward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        final boolean firstPage = list.performAccessibilityAction(scrollForward, null);
        final boolean secondPage = list.performAccessibilityAction(scrollForward, null);
        check(firstPage && secondPage, "Expected positional list accessibility scroll forward");
        final int before = list.getFirstVisiblePosition();
        check(before > 0, "Expected positional list to scroll past 0, got " + before);
        final ClassLoader loader = activity.getClassLoader();
        final SparseArray<Parcelable> parcelled = Parcels.roundTripView(list, loader);
        final int listId = list.getId();
        final Parcelable state = parcelled.get(listId);
        final boolean isLayoutState = state instanceof LayoutManagerState;
        final boolean isStableState = state instanceof StableLayoutManagerState;
        check(isLayoutState, "Expected positional saved state to be LayoutManagerState");
        check(!isStableState, "Expected positional saved state not to be StableLayoutManagerState");
        host.removeView(list);
        final ListView<Rows> restored = inflateVerticalList(activity, host);
        final Rows restoredRows = new Rows(ROW_HEIGHT, false);
        restored.setAdapter(restoredRows);
        host.addView(restored);
        restored.restoreHierarchyState(parcelled);
        measureAndLayout(restored, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int after = restored.getFirstVisiblePosition();
        final boolean anchorRestored = after == before;
        check(anchorRestored, "Expected restored positional anchor " + before + ", got " + after);
    }

    private void startDataChangesDuringFling(final Activity activity, final FrameLayout host) {
        final ListView<Rows> list = inflateVerticalList(activity, host);
        final Rows rows = new Rows(ROW_HEIGHT);
        list.setAdapter(rows);
        list.setOnScrollListener(rows);
        final FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        host.addView(list, params);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        Touches.fling(list, true, END_Y, START_Y, FLING_STEPS, FLING_STEP_MILLIS);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final boolean sawSettling = rows.sawSettling();
        final ScrollState activeState = rows.scrollState();
        final boolean isSettling = activeState == ScrollState.settling;
        check(sawSettling, "Expected touch fling to enter ScrollState.settling");
        check(
                isSettling,
                "Expected active settling state before mid-fling mutation, got " + activeState);
        rows.prependItems(PREPEND_COUNT);
        rows.removeRange(REMOVE_START, REMOVE_COUNT);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int count = rows.getCount();
        assertConsistentChildren(list, count);
        mFlingList = list;
        mFlingRows = rows;
    }

    private void startIncrementalAdapterAndMidFlingUpdates(
            final Activity activity, final FrameLayout host) {
        final ListView<MutableIncrementalAdapter> list = inflateVerticalList(activity, host);
        final MutableIncrementalAdapter adapter = new MutableIncrementalAdapter(ROW_HEIGHT);
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        list.setAdapter(adapter);
        list.setOnScrollListener(scrollListener);
        list.setItemAnimationsEnabled(true);
        final FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        host.addView(list, params);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        adapter.changeWithPayload(0, PAYLOAD_BADGE);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int initialPayloads = adapter.payloadBindCount();
        check(initialPayloads > 0, "Expected IncrementalAdapter payload bind to run");
        Touches.fling(list, true, END_Y, START_Y, FLING_STEPS, FLING_STEP_MILLIS);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final boolean sawSettling = scrollListener.sawSettling();
        final ScrollState activeState = scrollListener.scrollState();
        final boolean isSettling = activeState == ScrollState.settling;
        check(sawSettling, "Expected incremental list fling to enter ScrollState.settling");
        check(
                isSettling,
                "Expected incremental list settling before mid-fling update, got " + activeState);
        adapter.insertAtStart("inserted-a", "inserted-b");
        adapter.moveItem(MOVE_FROM_INDEX, MOVE_TO_INDEX);
        adapter.removeAt(0);
        final int visiblePosition = list.getFirstVisiblePosition();
        adapter.changeWithPayload(visiblePosition, PAYLOAD_BADGE);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int payloadsAfterFling = adapter.payloadBindCount();
        check(
                payloadsAfterFling > initialPayloads,
                "Expected mid-fling changeWithPayload to trigger partial bind");
        final int count = adapter.getCount();
        assertConsistentChildren(list, count);
        mIncrementalList = list;
        mIncrementalAdapter = adapter;
        mIncrementalScrollListener = scrollListener;
    }

    private static void verifyEdgeFeedback(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = inflateVerticalList(activity, host);
        final int matchParent = ViewGroup.LayoutParams.MATCH_PARENT;
        final Rows rows = new Rows(matchParent, ROW_HEIGHT, true, EDGE_ROW_COUNT);
        list.setAdapter(rows);
        list.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        host.addView(list);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final Bitmap surface =
                Bitmap.createBitmap(VIEWPORT_WIDTH, VIEWPORT_HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            final Canvas canvas = new Canvas(surface);
            final DrawAction drawWhileHeld = new DrawAction(list, canvas);
            Touches.dragAndHold(
                    list, true, START_Y, END_Y, DRAG_STEPS, DRAG_STEP_MILLIS, drawWhileHeld);
            list.draw(canvas);
            final int startAnchor = list.getFirstVisiblePosition();
            check(startAnchor == 0, "Expected start edge overscroll to hold position 0");
            scrollToBottom(list);
            final int lastIndex = rows.getCount() - 1;
            Touches.dragAndHold(
                    list, true, END_Y, START_Y, DRAG_STEPS, DRAG_STEP_MILLIS, drawWhileHeld);
            list.draw(canvas);
            final int endVisible = list.getLastVisiblePosition();
            check(endVisible == lastIndex, "Expected end edge overscroll to hold last position");
        } finally {
            surface.recycle();
        }
    }

    private static void verifyHorizontalRtlCompatibility(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View listRoot = inflater.inflate(R.layout.horizontal_list, host, false);
        final ListView<Rows> list = listRoot.findViewById(R.id.horizontal_list);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final Rows listRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        list.setAdapter(listRows);
        host.addView(list);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int listDirection = list.getLayoutDirection();
        final boolean listIsRtl = listDirection == View.LAYOUT_DIRECTION_RTL;
        check(listIsRtl, "Expected horizontal ListView RTL");
        final int listChildren = list.getChildCount();
        check(listChildren >= 2, "Expected at least 2 visible horizontal ListView children");
        final View firstItem = list.getChildAt(0);
        final View secondItem = list.getChildAt(1);
        final int firstLeft = firstItem.getLeft();
        final int secondLeft = secondItem.getLeft();
        check(
                firstLeft != secondLeft,
                "Expected distinct horizontal positions for adjacent ListView items");
        host.removeView(list);

        final View gridRoot = inflater.inflate(R.layout.horizontal_grid, host, false);
        final GridView<Rows> grid = gridRoot.findViewById(R.id.horizontal_grid);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final Rows gridRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        grid.setAdapter(gridRows);
        host.addView(grid);
        measureAndLayout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int gridDirection = grid.getLayoutDirection();
        final boolean gridIsRtl = gridDirection == View.LAYOUT_DIRECTION_RTL;
        check(gridIsRtl, "Expected horizontal GridView RTL");
        final int gridChildren = grid.getChildCount();
        check(gridChildren >= 3, "Expected at least 3 visible horizontal GridView children");
        final View gridFirst = grid.getChildAt(0);
        final View gridSecondColumn = grid.getChildAt(2);
        final int firstColLeft = gridFirst.getLeft();
        final int secondColLeft = gridSecondColumn.getLeft();
        check(
                firstColLeft != secondColLeft,
                "Expected horizontal GridView columns at distinct x coordinates");
    }

    private static void verifyGridPatternView(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View root = inflater.inflate(R.layout.pattern_grid, host, false);
        final GridPatternView<Rows> pattern = root.findViewById(R.id.pattern_grid);
        final GridPatternItemDefinition heroDef = new GridPatternItemDefinition(0, 0, 1, 2);
        final GridPatternItemDefinition leftDef = new GridPatternItemDefinition(1, 0, 1, 1);
        final GridPatternItemDefinition rightDef = new GridPatternItemDefinition(1, 1, 1, 1);
        final List<GridPatternItemDefinition> tiles = Arrays.asList(heroDef, leftDef, rightDef);
        pattern.add(tiles);
        pattern.clear();
        pattern.addGridPatternGroupDefinition(tiles);
        final Rows rows = new Rows(ROW_HEIGHT);
        pattern.setAdapter(rows);
        host.addView(pattern);
        measureAndLayout(pattern, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int childCount = pattern.getChildCount();
        check(childCount >= 3, "Expected GridPatternView to lay out at least 3 tiles");
        final View hero = pattern.getChildAt(0);
        final View firstTile = pattern.getChildAt(1);
        final int heroWidth = hero.getWidth();
        final int expectedHeroWidth = HERO_COLUMN_SPAN * firstTile.getWidth();
        check(
                heroWidth == expectedHeroWidth,
                "Expected GridPatternView hero width " + expectedHeroWidth + ", got " + heroWidth);
        final int heroBottom = hero.getBottom();
        final int firstTileTop = firstTile.getTop();
        check(
                heroBottom == firstTileTop,
                "Expected GridPatternView second row directly below hero");
    }

    private static void verifySectionAdapter(final Activity activity) {
        final SectionAdapter legacyFlagAdapter = new SectionAdapter(1, true);
        final Rows sharedRows = new Rows(ROW_HEIGHT);
        legacyFlagAdapter.insertSection(0, sharedRows);
        final int legacyCount = legacyFlagAdapter.getCount();
        final int sharedCount = sharedRows.getCount();
        check(legacyCount == sharedCount, "Expected shared SectionAdapter count");
        final SectionAdapter sections =
                new SectionAdapter(
                        SECTION_ADAPTER_CAPACITY,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        final Rows first = new Rows(ROW_HEIGHT);
        final Rows second = new Rows(ROW_HEIGHT);
        sections.insertSection(0, first, FIRST_SECTION_KEY);
        sections.insertSection(1, second, SECOND_SECTION_KEY);
        final int combinedCount = sections.getCount();
        final int firstCount = first.getCount();
        final int secondCount = second.getCount();
        final int expectedCombined = firstCount + secondCount;
        check(combinedCount == expectedCombined, "Expected combined SectionAdapter count");
        final boolean hasStableIds = sections.hasStableIds();
        check(hasStableIds, "Expected ISOLATED SectionAdapter to have stable IDs");
        final int targetIndex = firstCount + 2;
        final long stableId = sections.getItemId(targetIndex);
        final int resolvedPosition = sections.positionForStableId(stableId);
        check(resolvedPosition == targetIndex, "Expected stable ID lookup to match section index");
        final int viewTypeCount = sections.getViewTypeCount();
        check(viewTypeCount >= 2, "Expected isolated view types across two sections");
        final int firstType = sections.getItemViewType(0);
        final int secondType = sections.getItemViewType(targetIndex);
        check(firstType != secondType, "Expected distinct isolated view types per section");
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<SectionAdapter> list = inflateVerticalList(activity, host);
        list.setAdapter(sections);
        host.addView(list);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int laidOutChildren = list.getChildCount();
        check(laidOutChildren > 0, "Expected SectionAdapter rows to lay out");
        sections.removeSection(1);
        final int afterRemove = sections.getCount();
        check(afterRemove == firstCount, "Expected SectionAdapter count after removeSection");
    }

    private static void verifyGestureLifecycleAndNestedFling(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<LifecycleAdapter> list = inflateVerticalList(activity, host);
        final LifecycleAdapter lifecycleAdapter = new LifecycleAdapter(ROW_HEIGHT);
        final RecordingGestureListener gestures = new RecordingGestureListener();
        final RecordingFlingConnection flingConnection = new RecordingFlingConnection();
        list.setItemViewCacheSize(CACHE_SIZE_ZERO);
        list.setOnItemGestureListener(gestures);
        list.setNestedScrollingEnabled(true);
        list.setNestedFlingConnection(flingConnection);
        list.setAdapter(lifecycleAdapter);
        host.addView(list);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final LifecycleRow firstRow = (LifecycleRow) list.getChildAt(0);
        verifyPayloadBindings(list, lifecycleAdapter, firstRow);
        final AccessibilityNodeInfo rowNode = firstRow.createAccessibilityNodeInfo();
        check(rowNode != null, "Expected row AccessibilityNodeInfo for gesture description");
        final int dragCalls = gestures.canDragCalls();
        final int swipeCalls = gestures.canSwipeCalls();
        check(dragCalls > 0, "Expected Parchment to invoke OnItemGestureListener.canDrag");
        check(swipeCalls > 0, "Expected Parchment to invoke OnItemGestureListener.canSwipe");
        Touches.fling(list, true, END_Y, START_Y, FLING_STEPS, FLING_STEP_MILLIS);
        final boolean flingStarted = flingConnection.started();
        check(flingStarted, "Expected NestedFlingConnection.start during touch fling");
        final int scrollForward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        for (int page = 0; page < RECYCLE_SCROLL_PAGES; page++) {
            list.performAccessibilityAction(scrollForward, null);
        }
        list.setAdapter(null);
        final int unbound = firstRow.mUnbound;
        final int released = firstRow.mReleased;
        check(unbound > 0, "Expected RowLifecycle.onRowUnbound to fire");
        check(released > 0, "Expected RowLifecycle.onRowReleased to fire");
    }

    private static void verifyPayloadBindings(
            final ListView<LifecycleAdapter> list,
            final LifecycleAdapter adapter,
            final LifecycleRow row) {
        final int unbound = row.mUnbound;
        final int released = row.mReleased;
        final PayloadChanges<Object> changes = PayloadChanges.forAdapter(adapter);
        adapter.mFirstLabel = PAYLOAD_BADGE;
        changes.change(0, PAYLOAD_BADGE);
        final int partialBinds = adapter.mPartialBinds;
        check(partialBinds == 1, "Expected the badge to use the payload binder");
        final CharSequence badge = row.getText();
        check(PAYLOAD_BADGE.contentEquals(badge), "Expected the badge on the attached row");

        final String refreshed = "refreshed";
        adapter.mFirstLabel = refreshed;
        PayloadChanges.refresh(adapter, 0);
        measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final CharSequence label = row.getText();
        check(refreshed.contentEquals(label), "Expected a full bind to read the updated label");
        final int afterRefresh = adapter.mPartialBinds;
        check(afterRefresh == partialBinds, "Null payload reached the partial binder");
        final View rebound = list.getChildAt(0);
        check(rebound == row, "Expected both updates to retain the same row");
        check(row.mUnbound == unbound, "Expected no unbind during an in-place update");
        check(row.mReleased == released, "Expected no release during an in-place update");
    }

    private void startLiveFlingAndAsyncProbes(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        startDataChangesDuringFling(activity, host);
        startIncrementalAdapterAndMidFlingUpdates(activity, host);
        final DirectExecutor direct = new DirectExecutor();
        final TextAsyncAdapter asyncAdapter = new TextAsyncAdapter(direct, ROW_HEIGHT);
        final ListView<TextAsyncAdapter> asyncList = inflateVerticalList(activity, host);
        asyncList.setAdapter(asyncAdapter);
        final FrameLayout.LayoutParams asyncParams =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        host.addView(asyncList, asyncParams);
        measureAndLayout(asyncList, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final List<String> initial = Arrays.asList("alpha", "beta", "gamma");
        asyncAdapter.submitList(initial);
        mAsyncAdapter = asyncAdapter;
        mAsyncList = asyncList;

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        mPreparedExecutor = worker;
        final PreparedTextAdapter prepared = new PreparedTextAdapter(worker, ROW_HEIGHT);
        final ListView<PreparedTextAdapter> preparedList = inflateVerticalList(activity, host);
        preparedList.setItemPrefetchEnabled(true);
        preparedList.setItemPrefetchCount(PREFETCH_COUNT);
        preparedList.setAdapter(prepared);
        final FrameLayout.LayoutParams preparedParams =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        host.addView(preparedList, preparedParams);
        measureAndLayout(preparedList, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        Touches.drag(preparedList, true, END_Y, START_Y, DRAG_STEPS, DRAG_STEP_MILLIS);
        final int preparedChildren = preparedList.getChildCount();
        check(preparedChildren > 0, "Expected ItemContentAdapter list to lay out rows");
    }

    static <A extends android.widget.Adapter> ListView<A> inflateVerticalList(
            final Activity activity, final ViewGroup parent) {
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View root = inflater.inflate(R.layout.vertical_list, parent, false);
        return root.findViewById(R.id.vertical_list);
    }

    static void scrollToBottom(final AbstractAdapterView<?, ?> view) {
        final int scrollForward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        for (int step = 0; step < MAX_END_SCROLL_STEPS; step++) {
            final boolean canScrollDown = view.canScrollVertically(1);
            if (!canScrollDown) {
                return;
            }
            view.performAccessibilityAction(scrollForward, null);
        }
        final boolean reachedBottom = !view.canScrollVertically(1);
        check(reachedBottom, "Expected list to reach bottom edge");
    }

    static void measureAndLayout(final View view, final int width, final int height) {
        view.requestLayout();
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static void assertConsistentChildren(
            final AbstractAdapterView<?, ?> view, final int adapterCount) {
        final int childCount = view.getChildCount();
        check(childCount > 0, "Expected non-empty children after mid-fling update");
        for (int index = 0; index < childCount; index++) {
            final View child = view.getChildAt(index);
            final int position = view.getPositionForView(child);
            final boolean validPosition = position >= 0 && position < adapterCount;
            check(
                    validPosition,
                    "Child position out of bounds: " + position + " vs count " + adapterCount);
            final int height = child.getBottom() - child.getTop();
            check(height > 0, "Expected positive child height after mid-fling update");
        }
    }

    static void check(final boolean condition, final String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    static final class DrawAction implements Runnable {
        private final View mTarget;
        private final Canvas mCanvas;

        DrawAction(final View target, final Canvas canvas) {
            mTarget = target;
            mCanvas = canvas;
        }

        @Override
        public void run() {
            mTarget.draw(mCanvas);
        }
    }

    private static final class RecordingScrollListener implements OnScrollListener {
        private boolean mSettlingSeen;
        private ScrollState mScrollState = ScrollState.idle;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mScrollState = scrollState;
            if (scrollState == ScrollState.settling) {
                mSettlingSeen = true;
            }
        }

        boolean sawSettling() {
            return mSettlingSeen;
        }

        ScrollState scrollState() {
            return mScrollState;
        }
    }

    private static final class MutableIncrementalAdapter extends IncrementalAdapter {
        private static final int INITIAL_ITEMS = 60;
        private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;

        private final int mHeight;
        private final ArrayList<String> mItems;
        private int mPayloadBinds;

        MutableIncrementalAdapter(final int height) {
            mHeight = height;
            mItems = new ArrayList<>(INITIAL_ITEMS);
            for (int index = 0; index < INITIAL_ITEMS; index++) {
                mItems.add("item-" + index);
            }
        }

        @Override
        public int getCount() {
            return mItems.size();
        }

        @Override
        public String getItem(final int position) {
            return mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final TextView row = obtainTextRow(recycled, parent);
            final ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(MATCH_PARENT, mHeight);
            row.setLayoutParams(params);
            final String label = mItems.get(position);
            row.setText(label);
            return row;
        }

        @Override
        public View getView(
                final int position,
                final View recycled,
                final ViewGroup parent,
                final Object payload) {
            if (payload != null) {
                mPayloadBinds += 1;
            }
            return getView(position, recycled, parent);
        }

        void insertAtStart(final String first, final String second) {
            mItems.add(0, second);
            mItems.add(0, first);
            notifyItemRangeInserted(0, 2);
        }

        void removeAt(final int position) {
            mItems.remove(position);
            notifyItemRangeRemoved(position, 1);
        }

        void moveItem(final int fromPosition, final int toPosition) {
            final String item = mItems.remove(fromPosition);
            mItems.add(toPosition, item);
            notifyItemRangeMoved(fromPosition, toPosition, 1);
        }

        void changeWithPayload(final int position, final Object payload) {
            final String previous = mItems.get(position);
            mItems.set(position, previous + "*");
            notifyItemRangeChanged(position, 1, payload);
        }

        int payloadBindCount() {
            return mPayloadBinds;
        }
    }

    private static final class DirectExecutor implements Executor {
        @Override
        public void execute(final Runnable command) {
            command.run();
        }
    }

    private static final class TextAsyncAdapter extends AsyncListAdapter<String> {
        private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;
        private static final long ALPHA_ID = 1L;
        private static final long BETA_ID = 2L;
        private static final long GAMMA_ID = 3L;

        private final int mHeight;

        TextAsyncAdapter(final Executor worker, final int height) {
            super(worker);
            mHeight = height;
        }

        @Override
        protected long getStableId(final String item) {
            if ("alpha".equals(item)) {
                return ALPHA_ID;
            }
            if ("beta".equals(item)) {
                return BETA_ID;
            }
            return GAMMA_ID;
        }

        @Override
        protected boolean areContentsTheSame(final String previous, final String next) {
            return previous.equals(next);
        }

        @Override
        protected Object getChangePayload(final String previous, final String next) {
            return PAYLOAD_BADGE;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final TextView row = obtainTextRow(recycled, parent);
            final ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(MATCH_PARENT, mHeight);
            row.setLayoutParams(params);
            final String item = getItem(position);
            row.setText(item);
            return row;
        }
    }

    private static final class PreparedTextAdapter extends BaseAdapter
            implements ItemContentAdapter<Integer, String> {
        private static final int ITEM_COUNT = 40;
        private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;

        private final Executor mExecutor;
        private final int mHeight;

        PreparedTextAdapter(final Executor executor, final int height) {
            mExecutor = executor;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return ITEM_COUNT;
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
            final TextView row = obtainTextRow(recycled, parent);
            final ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(MATCH_PARENT, mHeight);
            row.setLayoutParams(params);
            row.setText("raw-" + position);
            return row;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExecutor;
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int width, final int height) {
            return position;
        }

        @Override
        public String prepareItemContent(final Integer key, final CancellationSignal signal) {
            return "prepared-" + key;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View recycled,
                final ViewGroup parent,
                final String prepared) {
            final TextView row = obtainTextRow(recycled, parent);
            final ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(MATCH_PARENT, mHeight);
            row.setLayoutParams(params);
            row.setText(prepared);
            return row;
        }
    }

    private static final class RecordingGestureListener implements OnItemGestureListener {
        private int mCanDragCalls;
        private int mCanSwipeCalls;

        @Override
        public boolean canDrag(final int position) {
            mCanDragCalls += 1;
            return position >= 0;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            mCanSwipeCalls += 1;
            return position >= 0 && direction != 0;
        }

        @Override
        public boolean onMove(final int fromPosition, final int toPosition) {
            return fromPosition != toPosition;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return position >= 0 && direction != 0;
        }

        int canDragCalls() {
            return mCanDragCalls;
        }

        int canSwipeCalls() {
            return mCanSwipeCalls;
        }
    }

    private static final class LifecycleRow extends TextView implements RowLifecycle {
        private int mUnbound;
        private int mReleased;

        LifecycleRow(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mUnbound += 1;
        }

        @Override
        public void onRowReleased() {
            mReleased += 1;
        }
    }

    private static final class LifecycleAdapter extends IncrementalAdapter {
        private static final int ITEM_COUNT = 80;
        private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;

        private final int mHeight;
        private String mFirstLabel = "0";
        private int mPartialBinds;

        LifecycleAdapter(final int height) {
            mHeight = height;
        }

        @Override
        public int getCount() {
            return ITEM_COUNT;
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
            final LifecycleRow row = obtainLifecycleRow(recycled, parent);
            final ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(MATCH_PARENT, mHeight);
            row.setLayoutParams(params);
            final String label = position == 0 ? mFirstLabel : Integer.toString(position);
            row.setText(label);
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            mPartialBinds += 1;
            final LifecycleRow row = (LifecycleRow) view;
            final String label = (String) payload;
            row.setText(label);
            return row;
        }

        private LifecycleRow obtainLifecycleRow(final View recycled, final ViewGroup parent) {
            if (recycled != null) {
                return (LifecycleRow) recycled;
            }
            final Context context = parent.getContext();
            return new LifecycleRow(context);
        }
    }

    private static final class RecordingFlingConnection implements NestedFlingConnection {
        private boolean mStarted;
        private int mPreScrollCalls;
        private int mScrollCalls;
        private int mStopCalls;

        @Override
        public boolean start(final int axis) {
            mStarted = axis == View.SCROLL_AXIS_VERTICAL;
            return mStarted;
        }

        @Override
        public int preScroll(final int distance) {
            mPreScrollCalls += 1;
            return 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mScrollCalls += 1;
            return 0;
        }

        @Override
        public void stop() {
            mStopCalls += 1;
        }

        boolean started() {
            return mStarted || mPreScrollCalls > 0 || mScrollCalls > 0 || mStopCalls > 0;
        }
    }

    private static TextView obtainTextRow(final View recycled, final ViewGroup parent) {
        if (recycled != null) {
            return (TextView) recycled;
        }
        final Context context = parent.getContext();
        return new TextView(context);
    }
}
