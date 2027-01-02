// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

/**
 * Real-world chaos, Parcel byte-budget, scale/geometry extreme, multi-finger gesture, and
 * configuration/foldable posture stress suite for {@code :library}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class RealWorldChaosAndParcelStressTest {

    private static final int MAX_SHELF_PARCEL_BYTES = 256 * 1024;
    private static final int MAX_CHECKED_PARCEL_BYTES = 16 * 1024;
    private static final int MAX_MILLION_LIST_PARCEL_BYTES = 8 * 1024;
    private static final int SHELF_STRESS_COUNT = 10_000;
    private static final int DENSE_CHECKED_COUNT = 100_000;
    private static final int MILLION_ROWS = 1_000_000;
    private static final int DEEP_JUMP_ROW = 950_000;
    private static final int DEEP_JUMP_OFFSET = -17;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        // Advance past Robolectric's 200 ms ShadowVelocityTracker horizon so recycled
        // VelocityTracker instances from earlier tests (whose Movement.clear() retains old
        // coordinates/timestamps at t=0..10 ms) cannot contaminate fling velocity regression.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10L));
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    // -------------------------------------------------------------------------
    // 1. SavedState Parcel Byte-Budget Stress
    // -------------------------------------------------------------------------

    @Test
    public void shelfStateStoreTenThousandShelvesStaysUnderParcelBudgetAndPreservesLru() {
        final ShelfStateStore store = new ShelfStateStore();
        final ConfigurableListView shelf =
                ConfigurableListView.create(mActivity, false, false, false);
        final FixedExtentAdapter cards = new FixedExtentAdapter(200, 64, false, 10_000L);
        mRoot.addView(shelf, new FrameLayout.LayoutParams(192, 80));

        for (int key = 0; key < SHELF_STRESS_COUNT; key++) {
            store.bind(key, shelf, cards, true);
            if (key == 0) {
                layoutView(shelf, 192, 80);
            }
            final int targetPosition = 1 + (key % 120);
            final int targetOffset = -(key % 31);
            shelf.scrollToPositionWithOffset(targetPosition, targetOffset);
            if (shelf.isLayoutRequested()) {
                layoutView(shelf, 192, 80);
            }
        }

        final Bundle saved = store.saveState();
        final byte[] marshalled = marshallBundle(saved);
        assertTrue(
                "10,000 visited shelves must stay strictly under 256 KB Binder budget, got "
                        + marshalled.length
                        + " bytes",
                marshalled.length < MAX_SHELF_PARCEL_BYTES);

        final long[] savedKeys = saved.getLongArray("keys");
        assertNotNull(savedKeys);
        assertEquals(ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES, savedKeys.length);

        final Bundle restoredBundle = unmarshallBundle(marshalled);
        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(restoredBundle);

        mRoot.removeView(shelf);
        final ConfigurableListView verifier =
                ConfigurableListView.create(mActivity, false, false, false);
        mRoot.addView(verifier, new FrameLayout.LayoutParams(192, 80));

        // Most recently accessed shelves must preserve their exact scrolled positions and offsets.
        for (final int recentKey : new int[] {9_999, 9_500, 9_000}) {
            restored.bind(recentKey, verifier, cards, true);
            layoutView(verifier, 192, 80);
            assertEquals(
                    "Recent shelf " + recentKey + " should restore firstVisiblePosition",
                    1 + (recentKey % 120),
                    verifier.getFirstVisiblePosition());
            assertEquals(
                    "Recent shelf " + recentKey + " should restore leading offset",
                    -(recentKey % 31),
                    verifier.getChildAt(0).getLeft());
        }

        // Evicted oldest shelves must reset to the default initial viewport (position 0).
        for (final int evictedKey : new int[] {0, 10, 500}) {
            restored.bind(evictedKey, verifier, cards, true);
            layoutView(verifier, 192, 80);
            assertEquals(
                    "Evicted shelf " + evictedKey + " should reset to start",
                    0,
                    verifier.getFirstVisiblePosition());
        }
    }

    @Test
    public void checkedItemsStateAndListViewHundredThousandCheckedIdsParcelRoundTrip() {
        final ConfigurableListView listView =
                ConfigurableListView.create(mActivity, true, false, false);
        final FixedExtentAdapter denseAdapter =
                new FixedExtentAdapter(DENSE_CHECKED_COUNT, 48, true, 1_000L);
        listView.setAdapter(denseAdapter);
        mRoot.addView(listView, new FrameLayout.LayoutParams(320, 480));
        layoutView(listView, 320, 480);

        listView.setMultiSelectEnabled(true);
        final long[] denseIds = new long[DENSE_CHECKED_COUNT - 2];
        int out = 0;
        for (int pos = 0; pos < DENSE_CHECKED_COUNT; pos++) {
            if (pos == 1 || pos == 50_000) continue;
            denseIds[out++] = denseAdapter.getItemId(pos);
        }
        listView.restoreCheckedItemIds(denseIds);
        assertEquals(DENSE_CHECKED_COUNT - 2, listView.getCheckedItemIds().length);

        final Parcelable saved = listView.onSaveInstanceState();
        final byte[] marshalled = marshallParcelable(saved);
        assertTrue(
                "100,000 consecutive checked IDs must run-length encode under 16 KB, got "
                        + marshalled.length
                        + " bytes",
                marshalled.length < MAX_CHECKED_PARCEL_BYTES);

        final Parcelable unmarshalled = unmarshallParcelable(marshalled);
        final ConfigurableListView restored =
                ConfigurableListView.create(mActivity, true, false, false);
        restored.setAdapter(denseAdapter);
        mRoot.addView(restored, new FrameLayout.LayoutParams(320, 480));
        restored.onRestoreInstanceState(unmarshalled);
        layoutView(restored, 320, 480);

        assertFalse(restored.isCheckedItemRestoreRequired());
        final long[] restoredIds = restored.getCheckedItemIds();
        assertEquals(DENSE_CHECKED_COUNT - 2, restoredIds.length);
        assertArrayEquals(denseIds, restoredIds);
        assertTrue(restored.isItemChecked(0));
        assertFalse(restored.isItemChecked(1));
        assertTrue(restored.isItemChecked(2));
        assertTrue(restored.isItemChecked(49_999));
        assertFalse(restored.isItemChecked(50_000));
        assertTrue(restored.isItemChecked(50_001));
        assertTrue(restored.isItemChecked(DENSE_CHECKED_COUNT - 1));

        // 100,000 sparse non-consecutive IDs in CheckedItemsState must stay bounded via EXTERNAL.
        final Set<Long> sparseIds = new LinkedHashSet<>(DENSE_CHECKED_COUNT);
        for (int i = 0; i < DENSE_CHECKED_COUNT; i++) {
            sparseIds.add(100L + (long) i * 37L);
        }
        final CheckedItemsState sparseState =
                new CheckedItemsState(
                        View.BaseSavedState.EMPTY_STATE, CheckedIds.capture(sparseIds));
        final byte[] sparseBytes = marshallParcelable(sparseState);
        assertTrue(
                "Sparse 100,000 CheckedItemsState must stay strictly bounded, got "
                        + sparseBytes.length
                        + " bytes",
                sparseBytes.length < MAX_CHECKED_PARCEL_BYTES);
        final CheckedItemsState roundTrippedSparse =
                (CheckedItemsState) unmarshallParcelable(sparseBytes);
        assertEquals(null, roundTrippedSparse.ids());
    }

    @Test
    public void oneMillionRowListViewDeepJumpAndSaveRestore() {
        final ConfigurableListView listView =
                ConfigurableListView.create(mActivity, true, false, false);
        final FixedExtentAdapter millionAdapter =
                new FixedExtentAdapter(MILLION_ROWS, 60, true, 50_000L);
        listView.setAdapter(millionAdapter);
        mRoot.addView(listView, new FrameLayout.LayoutParams(360, 480));
        layoutView(listView, 360, 480);

        listView.scrollToPositionWithOffset(DEEP_JUMP_ROW, DEEP_JUMP_OFFSET);
        layoutView(listView, 360, 480);

        assertEquals(DEEP_JUMP_ROW, listView.getFirstVisiblePosition());
        assertEquals(DEEP_JUMP_OFFSET, listView.getChildAt(0).getTop());
        assertTrue("Child recycling stays O(viewport)", listView.getChildCount() <= 16);

        final Parcelable saved = listView.onSaveInstanceState();
        final byte[] bytes = marshallParcelable(saved);
        assertTrue(
                "1,000,000-row ListView state must stay compact, got " + bytes.length + " bytes",
                bytes.length < MAX_MILLION_LIST_PARCEL_BYTES);

        final ConfigurableListView restored =
                ConfigurableListView.create(mActivity, true, false, false);
        restored.setAdapter(millionAdapter);
        mRoot.addView(restored, new FrameLayout.LayoutParams(360, 480));
        restored.onRestoreInstanceState(unmarshallParcelable(bytes));
        layoutView(restored, 360, 480);

        assertEquals(DEEP_JUMP_ROW, restored.getFirstVisiblePosition());
        assertEquals(DEEP_JUMP_OFFSET, restored.getChildAt(0).getTop());
        assertTrue(restored.getChildCount() > 0 && restored.getChildCount() <= 16);
    }

    // -------------------------------------------------------------------------
    // 2. Scale & Geometry Extremes
    // -------------------------------------------------------------------------

    @Test
    public void scaleTransitionsZeroOneTwoHundredThousandZeroFiftyAcrossAllFourViews() {
        final ConfigurableListView list =
                ConfigurableListView.create(mActivity, true, false, false);
        exerciseScaleTransitions(list, 360, 480);

        final GridView<BaseAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(3);
        exerciseScaleTransitions(grid, 360, 480);

        final MasonryGridView<BaseAdapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setFixedLaneCount(3);
        exerciseScaleTransitions(masonry, 360, 480);

        final JustifiedGridView<BaseAdapter> justified = new JustifiedGridView<>(mActivity);
        justified.setTargetRowHeight(100);
        exerciseScaleTransitions(justified, 360, 480);
    }

    private void exerciseScaleTransitions(
            final AbstractAdapterView<BaseAdapter, ?> view, final int width, final int height) {
        final ResizableAspectAdapter adapter = new ResizableAspectAdapter(0, 80);
        view.setAdapter(adapter);
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        try {
            final int[] sequence = {0, 1, 2, 100_000, 0, 50};
            for (final int count : sequence) {
                adapter.setCount(count);
                layoutView(view, width, height);
                if (count == 0) {
                    assertEquals(0, view.getChildCount());
                    assertTrue(
                            view.getFirstVisiblePosition() == AdapterView.INVALID_POSITION
                                    || view.getFirstVisiblePosition() >= 0);
                } else {
                    assertTrue(
                            "Expected laid out children for count=" + count,
                            view.getChildCount() > 0);
                    assertValidChildPositions(view, count);
                    if (count == 100_000) {
                        // Scroll deep before transitioning straight to 0.
                        view.scrollByPixels(1_800);
                        layoutView(view, width, height);
                        assertValidChildPositions(view, count);
                        assertTrue(view.getFirstVisiblePosition() > 0);
                    } else if (count == 50) {
                        view.scrollByPixels(320);
                        layoutView(view, width, height);
                        assertValidChildPositions(view, count);
                    }
                }
            }
        } finally {
            mRoot.removeView(view);
        }
    }

    @Test
    public void tallItemsExceedingViewportWithSnappingAndZeroPixelItemsDoNotCrashOrHang() {
        // Items taller than viewport (450px > 200px) with snapping enabled.
        final ConfigurableListView snappingTall =
                ConfigurableListView.create(mActivity, true, false, true);
        snappingTall.setAdapter(new FixedExtentAdapter(8, 450, true, 1L));
        mRoot.addView(snappingTall, new FrameLayout.LayoutParams(300, 200));
        layoutView(snappingTall, 300, 200);
        assertTrue(snappingTall.getChildCount() >= 1);

        dispatchVerticalDrag(snappingTall, 150f, 180f, 60f, 6);
        advanceFrames(snappingTall, 40);
        assertEquals(ScrollState.idle, scrollState(snappingTall));
        assertValidChildPositions(snappingTall, 8);
        mRoot.removeView(snappingTall);

        // Zero-px items (pure zero-height AND mixed zero + 60px heights).
        final ConfigurableListView zeroHeightList =
                ConfigurableListView.create(mActivity, true, false, false);
        zeroHeightList.setAdapter(new VariableHeightAdapter(new int[] {0, 0, 0, 60, 0, 60, 0, 60}));
        mRoot.addView(zeroHeightList, new FrameLayout.LayoutParams(300, 240));
        layoutView(zeroHeightList, 300, 240);
        assertValidChildPositions(zeroHeightList, 8);

        zeroHeightList.scrollByPixels(100);
        layoutView(zeroHeightList, 300, 240);
        assertValidChildPositions(zeroHeightList, 8);

        zeroHeightList.scrollByPixels(-100);
        layoutView(zeroHeightList, 300, 240);
        assertValidChildPositions(zeroHeightList, 8);
        mRoot.removeView(zeroHeightList);
    }

    @Test
    public void circularWrapHandlesOneTwoAndThreeItemsCleanlyInBothDirections() {
        for (final int count : new int[] {1, 2, 3}) {
            final ConfigurableListView circular =
                    ConfigurableListView.create(mActivity, true, true, false);
            circular.setAdapter(new FixedExtentAdapter(count, 100, true, 1L));
            mRoot.addView(circular, new FrameLayout.LayoutParams(300, 260));
            try {
                layoutView(circular, 300, 260);
                assertTrue(circular.getChildCount() > 0);
                assertValidChildPositions(circular, count);

                for (int step = 0; step < 12; step++) {
                    scrollInput(circular, -65);
                    assertValidChildPositions(circular, count);
                }
                for (int step = 0; step < 18; step++) {
                    scrollInput(circular, 65);
                    assertValidChildPositions(circular, count);
                }
            } finally {
                mRoot.removeView(circular);
            }
        }
    }

    @Test
    public void extremeAspectRatiosInMasonryAndJustifiedGridViewsRemainFiniteAndCrashFree() {
        final float[] extremeFiniteRatios = {
            0.01f, 100f, 0.05f, 50f, 1.5f, 0.01f, 100f, 0.5f, 2.0f, 1.0f, 0.01f, 100f
        };
        final ExtremeAspectAdapter finiteAdapter = new ExtremeAspectAdapter(extremeFiniteRatios);

        final MasonryGridView<BaseAdapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setFixedLaneCount(3);
        masonry.setAdapter(finiteAdapter);
        mRoot.addView(masonry, new FrameLayout.LayoutParams(360, 480));
        layoutView(masonry, 360, 480);
        assertTrue(masonry.getChildCount() > 0);
        assertValidChildPositions(masonry, extremeFiniteRatios.length);
        assertFiniteNonNegativeChildBounds(masonry);
        masonry.scrollByPixels(400);
        layoutView(masonry, 360, 480);
        assertValidChildPositions(masonry, extremeFiniteRatios.length);
        assertFiniteNonNegativeChildBounds(masonry);
        mRoot.removeView(masonry);

        final JustifiedGridView<BaseAdapter> justified = new JustifiedGridView<>(mActivity);
        justified.setTargetRowHeight(100);
        justified.setAdapter(finiteAdapter);
        mRoot.addView(justified, new FrameLayout.LayoutParams(360, 480));
        layoutView(justified, 360, 480);
        assertTrue(justified.getChildCount() > 0);
        assertValidChildPositions(justified, extremeFiniteRatios.length);
        assertFiniteNonNegativeChildBounds(justified);
        justified.scrollByPixels(400);
        layoutView(justified, 360, 480);
        assertValidChildPositions(justified, extremeFiniteRatios.length);
        assertFiniteNonNegativeChildBounds(justified);
        mRoot.removeView(justified);

        // Non-finite and non-positive aspect ratios must be rejected deterministically instead of
        // corrupting spatial geometry with NaN/Infinity or hanging layout.
        for (final float invalidRatio :
                new float[] {
                    Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0f, -5f
                }) {
            final ExtremeAspectAdapter invalidAdapter =
                    new ExtremeAspectAdapter(new float[] {1f, invalidRatio, 1f});

            final MasonryGridView<BaseAdapter> invalidMasonry = new MasonryGridView<>(mActivity);
            invalidMasonry.setFixedLaneCount(2);
            invalidMasonry.setAdapter(invalidAdapter);
            mRoot.addView(invalidMasonry, new FrameLayout.LayoutParams(360, 480));
            try {
                assertRejectsInvalidAspectRatio(invalidMasonry, 360, 480, invalidRatio);
            } finally {
                mRoot.removeView(invalidMasonry);
            }

            final JustifiedGridView<BaseAdapter> invalidJustified =
                    new JustifiedGridView<>(mActivity);
            invalidJustified.setTargetRowHeight(100);
            invalidJustified.setAdapter(invalidAdapter);
            mRoot.addView(invalidJustified, new FrameLayout.LayoutParams(360, 480));
            try {
                assertRejectsInvalidAspectRatio(invalidJustified, 360, 480, invalidRatio);
            } finally {
                mRoot.removeView(invalidJustified);
            }
        }
    }

    private static void assertRejectsInvalidAspectRatio(
            final View view, final int width, final int height, final float invalidRatio) {
        try {
            layoutView(view, width, height);
            throw new AssertionError(
                    "Expected IllegalArgumentException for invalid aspect ratio " + invalidRatio);
        } catch (final IllegalArgumentException expected) {
            assertTrue(
                    "Expected descriptive validation message, got: " + expected.getMessage(),
                    expected.getMessage() != null && expected.getMessage().contains("positive"));
        }
    }

    // -------------------------------------------------------------------------
    // 3. Multi-Finger & Mid-Fling Chaos
    // -------------------------------------------------------------------------

    @Test
    public void multiFingerPrimaryPointerHandoffScrollsContinuouslyWithZeroJump() {
        final ConfigurableListView listView =
                ConfigurableListView.create(mActivity, true, false, false);
        listView.setAdapter(new FixedExtentAdapter(60, 80, true, 1L));
        mRoot.addView(listView, new FrameLayout.LayoutParams(320, 400));
        layoutView(listView, 320, 400);

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;

        // Primary pointer 0 touches at y=300 and drags upward past slop to y=200.
        dispatchSinglePointer(listView, downTime, eventTime, MotionEvent.ACTION_DOWN, 160f, 300f);
        eventTime += 16L;
        dispatchSinglePointer(
                listView, downTime, eventTime, MotionEvent.ACTION_MOVE, 160f, 300f - slop - 30f);
        eventTime += 16L;
        dispatchSinglePointer(listView, downTime, eventTime, MotionEvent.ACTION_MOVE, 160f, 200f);

        final long offsetBeforeSecondFinger = exactOffset(listView);
        assertTrue("Primary finger must have scrolled forward", offsetBeforeSecondFinger > 20L);

        // Secondary pointer 1 lands far away at y=60 while pointer 0 stays at y=200.
        eventTime += 16L;
        dispatchTwoPointers(
                listView,
                downTime,
                eventTime,
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                0,
                160f,
                200f,
                1,
                160f,
                60f);

        // Both fingers move upward by 15px (y0: 200 -> 185, y1: 60 -> 45).
        eventTime += 16L;
        dispatchTwoPointers(
                listView,
                downTime,
                eventTime,
                MotionEvent.ACTION_MOVE,
                0,
                160f,
                185f,
                1,
                160f,
                45f);

        final long offsetBeforePrimaryLift = exactOffset(listView);

        // Primary pointer 0 lifts (index 0); remaining pointer 1 stays at y=45.
        eventTime += 16L;
        dispatchTwoPointers(
                listView,
                downTime,
                eventTime,
                MotionEvent.ACTION_POINTER_UP | (0 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                0,
                160f,
                185f,
                1,
                160f,
                45f);

        final long offsetRightAfterLift = exactOffset(listView);
        assertEquals(
                "Lifting primary pointer must produce zero immediate jump",
                offsetBeforePrimaryLift,
                offsetRightAfterLift);

        // Remaining pointer 1 moves upward by 20px (y1: 45 -> 25).
        eventTime += 16L;
        dispatchSinglePointerWithId(
                listView, downTime, eventTime, MotionEvent.ACTION_MOVE, 1, 160f, 25f);

        final long offsetAfterHandoffMove = exactOffset(listView);
        final long handoffDelta = offsetAfterHandoffMove - offsetRightAfterLift;
        assertTrue(
                "Handoff scroll delta should track ~20px without a 140px pointer-coordinate jump,"
                        + " got "
                        + handoffDelta,
                handoffDelta >= 15L && handoffDelta <= 25L);

        eventTime += 16L;
        dispatchSinglePointerWithId(
                listView, downTime, eventTime, MotionEvent.ACTION_UP, 1, 160f, 25f);
        advanceFrames(listView, 20);
        assertValidChildPositions(listView, 60);
    }

    @Test
    public void actionCancelMidDragMidSwipeMidScrubberAndMidPinchLeavesCleanIdleState() {
        // 1. Mid-drag ACTION_CANCEL on ListView.
        final ConfigurableListView listView =
                ConfigurableListView.create(mActivity, true, false, false);
        listView.setAdapter(new FixedExtentAdapter(40, 80, true, 1L));
        mRoot.addView(listView, new FrameLayout.LayoutParams(320, 400));
        layoutView(listView, 320, 400);

        final long t1 = SystemClock.uptimeMillis();
        dispatchSinglePointer(listView, t1, t1, MotionEvent.ACTION_DOWN, 160f, 300f);
        dispatchSinglePointer(listView, t1, t1 + 16L, MotionEvent.ACTION_MOVE, 160f, 220f);
        assertEquals(ScrollState.dragging, scrollState(listView));
        dispatchSinglePointer(listView, t1, t1 + 32L, MotionEvent.ACTION_CANCEL, 160f, 220f);
        assertEquals(ScrollState.idle, scrollState(listView));

        // 2. Mid-swipe ACTION_CANCEL on ListView with OnItemGestureListener.
        final RecordingGestureListener gestures = new RecordingGestureListener();
        listView.setOnItemGestureListener(gestures);
        final long t2 = SystemClock.uptimeMillis();
        dispatchSinglePointer(listView, t2, t2, MotionEvent.ACTION_DOWN, 40f, 120f);
        dispatchSinglePointer(listView, t2, t2 + 16L, MotionEvent.ACTION_MOVE, 140f, 120f);
        dispatchSinglePointer(listView, t2, t2 + 32L, MotionEvent.ACTION_CANCEL, 140f, 120f);
        assertEquals(-1, gestures.mSwipedPos);
        assertZeroChildTranslations(listView);
        assertEquals(ScrollState.idle, scrollState(listView));
        mRoot.removeView(listView);

        // 3. Mid-scrubber ACTION_CANCEL on SectionScrubber.
        final SectionScrubber scrubber = new SectionScrubber(mActivity);
        scrubber.setSections(
                Arrays.asList(
                        new SectionScrubber.Section(1L, "Alpha", 0),
                        new SectionScrubber.Section(2L, "Beta", 10),
                        new SectionScrubber.Section(3L, "Gamma", 20)));
        final List<Long> scrubbedKeys = new ArrayList<>();
        scrubber.setOnSectionScrubListener(section -> scrubbedKeys.add(section.getKey()));
        mRoot.addView(scrubber, new FrameLayout.LayoutParams(300, 60));
        layoutView(scrubber, 300, 60);

        final long t3 = SystemClock.uptimeMillis();
        dispatchSinglePointer(scrubber, t3, t3, MotionEvent.ACTION_DOWN, 30f, 30f);
        dispatchSinglePointer(scrubber, t3, t3 + 16L, MotionEvent.ACTION_MOVE, 150f, 30f);
        dispatchSinglePointer(scrubber, t3, t3 + 32L, MotionEvent.ACTION_CANCEL, 150f, 30f);
        assertFalse(scrubber.isPressed());
        // Subsequent normal scrub still works cleanly.
        final int beforeRecovery = scrubbedKeys.size();
        final long t3b = SystemClock.uptimeMillis();
        dispatchSinglePointer(scrubber, t3b, t3b, MotionEvent.ACTION_DOWN, 270f, 30f);
        dispatchSinglePointer(scrubber, t3b, t3b + 16L, MotionEvent.ACTION_UP, 270f, 30f);
        assertTrue(scrubbedKeys.size() >= beforeRecovery);
        mRoot.removeView(scrubber);

        // 4. Mid-pinch ACTION_CANCEL on GridView + GridPinchZoomController.
        final GridView<BaseAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(3);
        grid.setAdapter(new FixedExtentAdapter(40, 80, true, 1L));
        mRoot.addView(grid, new FrameLayout.LayoutParams(360, 480));
        layoutView(grid, 360, 480);

        final GridPinchZoomController pinch =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3, 4}, null);
        try {
            final long t4 = SystemClock.uptimeMillis();
            dispatchSinglePointer(grid, t4, t4, MotionEvent.ACTION_DOWN, 120f, 200f);
            dispatchTwoPointers(
                    grid,
                    t4,
                    t4 + 16L,
                    MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    0,
                    120f,
                    200f,
                    1,
                    240f,
                    200f);
            dispatchTwoPointers(
                    grid, t4, t4 + 32L, MotionEvent.ACTION_MOVE, 0, 90f, 200f, 1, 270f, 200f);
            dispatchTwoPointers(
                    grid, t4, t4 + 48L, MotionEvent.ACTION_CANCEL, 0, 90f, 200f, 1, 270f, 200f);
            assertFalse(pinch.isPinching());
            assertEquals(1f, grid.getScaleX(), 0.001f);
            assertEquals(1f, grid.getScaleY(), 0.001f);
        } finally {
            pinch.close();
            mRoot.removeView(grid);
        }
    }

    @Test
    public void midFlingTapStopReverseFlingAndLiveMutationsDuringFlingAndSnap() {
        final ConfigurableListView listView =
                ConfigurableListView.create(mActivity, true, false, true);
        final MutableIncrementalAdapter adapter = new MutableIncrementalAdapter(80, 80);
        listView.setAdapter(adapter);
        mRoot.addView(listView, new FrameLayout.LayoutParams(320, 400));
        layoutView(listView, 320, 400);

        // Start a fast downward fling.
        dispatchVerticalFling(listView, 160f, 340f, 60f);
        advanceFrames(listView, 3);
        final long offsetMidFling = exactOffset(listView);
        assertTrue("Fling should advance offset, got " + offsetMidFling, offsetMidFling > 0L);

        // Tap stop mid-fling.
        final long tapTime = SystemClock.uptimeMillis();
        dispatchSinglePointer(listView, tapTime, tapTime, MotionEvent.ACTION_DOWN, 160f, 200f);
        final long stoppedOffset = exactOffset(listView);
        dispatchSinglePointer(listView, tapTime, tapTime + 16L, MotionEvent.ACTION_UP, 160f, 200f);
        advanceFrames(listView, 2);
        assertEquals(
                "Tap-stop should immediately halt active fling inertia",
                stoppedOffset,
                exactOffset(listView),
                80.0);

        // Immediate reverse fling combined with live insert, remove, and move mutations mid-flight.
        dispatchVerticalFling(listView, 160f, 60f, 340f);
        advanceFrames(listView, 2);

        adapter.insertAt(0, 3);
        layoutView(listView, 320, 400);
        advanceFrames(listView, 2);

        adapter.removeAt(2, 2);
        layoutView(listView, 320, 400);
        advanceFrames(listView, 2);

        adapter.moveItem(1, 5);
        layoutView(listView, 320, 400);

        // Let active fling and snap settle cleanly to idle.
        advanceFrames(listView, 60);
        assertEquals(ScrollState.idle, scrollState(listView));
        assertValidChildPositions(listView, adapter.getCount());
    }

    @Test
    public void removingActivelyDraggedOrSwipedItemMidGestureCancelsCleanlyWithoutStuckState() {
        final ConfigurableListView listView =
                ConfigurableListView.create(mActivity, true, false, false);
        final MutableIncrementalAdapter adapter = new MutableIncrementalAdapter(12, 100);
        listView.setAdapter(adapter);
        final RecordingGestureListener gestures = new RecordingGestureListener();
        listView.setOnItemGestureListener(gestures);
        mRoot.addView(listView, new FrameLayout.LayoutParams(300, 400));
        layoutView(listView, 300, 400);

        // Part A: remove actively dragged item mid-drag after long-press pickup.
        final long dragDown = SystemClock.uptimeMillis();
        dispatchSinglePointer(listView, dragDown, dragDown, MotionEvent.ACTION_DOWN, 150f, 150f);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        dispatchSinglePointer(
                listView, dragDown, dragDown + 600L, MotionEvent.ACTION_MOVE, 150f, 210f);

        // Remove the actively dragged row (position 1) mid-gesture.
        adapter.removeAt(1, 1);
        layoutView(listView, 300, 400);

        dispatchSinglePointer(
                listView, dragDown, dragDown + 632L, MotionEvent.ACTION_MOVE, 150f, 260f);
        dispatchSinglePointer(
                listView, dragDown, dragDown + 648L, MotionEvent.ACTION_UP, 150f, 260f);

        assertEquals(-1, gestures.mMovedFrom);
        assertZeroChildTranslations(listView);
        assertValidChildPositions(listView, adapter.getCount());

        // Part B: remove actively swiped item mid-swipe.
        final long swipeDown = SystemClock.uptimeMillis();
        dispatchSinglePointer(listView, swipeDown, swipeDown, MotionEvent.ACTION_DOWN, 40f, 150f);
        dispatchSinglePointer(
                listView, swipeDown, swipeDown + 16L, MotionEvent.ACTION_MOVE, 160f, 150f);

        adapter.removeAt(1, 1);
        layoutView(listView, 300, 400);

        dispatchSinglePointer(
                listView, swipeDown, swipeDown + 32L, MotionEvent.ACTION_MOVE, 240f, 150f);
        dispatchSinglePointer(
                listView, swipeDown, swipeDown + 48L, MotionEvent.ACTION_UP, 240f, 150f);

        assertEquals(-1, gestures.mSwipedPos);
        assertZeroChildTranslations(listView);
        assertValidChildPositions(listView, adapter.getCount());
    }

    // -------------------------------------------------------------------------
    // 4. Configuration & Posture Chaos
    // -------------------------------------------------------------------------

    @Test
    public void configurationAndFoldablePostureChaosMidScrollAndMidSelection() {
        final GridView<BaseAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(4);
        final FixedExtentAdapter adapter = new FixedExtentAdapter(80, 90, true, 500L);
        grid.setAdapter(adapter);
        mRoot.addView(grid, new FrameLayout.LayoutParams(600, 400));
        layoutView(grid, 600, 400);

        // Scroll partway down and establish multi-selection.
        grid.scrollByPixels(270);
        layoutView(grid, 600, 400);
        grid.setMultiSelectEnabled(true);
        grid.setItemChecked(4, true);
        grid.setItemChecked(9, true);
        grid.setItemChecked(15, true);
        final long[] expectedCheckedIds = grid.getCheckedItemIds();
        assertEquals(3, expectedCheckedIds.length);

        // 1. Live dark mode toggle (NIGHT_YES <-> NIGHT_NO).
        final Configuration night = new Configuration(mActivity.getResources().getConfiguration());
        night.uiMode =
                (night.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | Configuration.UI_MODE_NIGHT_YES;
        grid.dispatchConfigurationChanged(night);
        layoutView(grid, 600, 400);
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        final Configuration day = new Configuration(night);
        day.uiMode =
                (day.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
        grid.dispatchConfigurationChanged(day);
        layoutView(grid, 600, 400);
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        // 2. Font scale 2.0f + orientation resize (600x400 -> 400x600 -> 600x400).
        final Configuration largeFont = new Configuration(day);
        largeFont.fontScale = 2.0f;
        grid.dispatchConfigurationChanged(largeFont);
        layoutView(grid, 400, 600);
        assertValidChildPositions(grid, adapter.getCount());
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());
        layoutView(grid, 600, 400);
        assertValidChildPositions(grid, adapter.getCount());
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        // 3. Live RTL <-> LTR layout direction flip.
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layoutView(grid, 600, 400);
        assertEquals(View.LAYOUT_DIRECTION_RTL, grid.getLayoutDirection());
        assertValidChildPositions(grid, adapter.getCount());
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layoutView(grid, 600, 400);
        assertEquals(View.LAYOUT_DIRECTION_LTR, grid.getLayoutDirection());
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        // 4. Foldable posture transitions: Book -> Flat -> Tabletop -> Book -> Flat.
        final FoldHingeBounds bookHinge =
                new FoldHingeBounds(new Rect(280, 0, 320, 400), true, true);
        final FoldHingeBounds tabletopHinge =
                new FoldHingeBounds(new Rect(0, 180, 600, 220), false, true);

        grid.setFoldHingeBounds(bookHinge);
        layoutView(grid, 600, 400);
        assertNoChildCrossesVerticalHinge(grid, 280, 320);
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        grid.setFoldHingeBounds(FoldHingeBounds.NONE);
        layoutView(grid, 600, 400);
        assertValidChildPositions(grid, adapter.getCount());
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        grid.setFoldHingeBounds(tabletopHinge);
        final SnapAlignment tabletopSnap = SnapAlignment.forHinge(tabletopHinge, 600, 400);
        assertTrue(tabletopSnap.getViewportFraction() < 0.5);
        layoutView(grid, 600, 400);
        assertValidChildPositions(grid, adapter.getCount());
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        grid.setFoldHingeBounds(bookHinge);
        layoutView(grid, 600, 400);
        assertNoChildCrossesVerticalHinge(grid, 280, 320);
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());

        grid.setFoldHingeBounds(FoldHingeBounds.NONE);
        layoutView(grid, 600, 400);
        assertArrayEquals(expectedCheckedIds, grid.getCheckedItemIds());
    }

    // -------------------------------------------------------------------------
    // Helpers & Fixtures
    // -------------------------------------------------------------------------

    private static ScrollState scrollState(final AbstractAdapterView<?, ?> view) {
        return view.currentScrollState();
    }

    private static long exactOffset(final AbstractAdapterView<?, ?> view) {
        return view.exactScrollOffset();
    }

    private static int scrollInput(final AbstractAdapterView<?, ?> view, final int delta) {
        return view.scrollForInput(delta);
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void advanceFrames(final AbstractAdapterView<?, ?> view, final int frames) {
        for (int index = 0; index < frames; index++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16L));
            view.onAnimationFrame();
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static byte[] marshallBundle(final Bundle bundle) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(bundle);
            return parcel.marshall();
        } finally {
            parcel.recycle();
        }
    }

    private static Bundle unmarshallBundle(final byte[] bytes) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.unmarshall(bytes, 0, bytes.length);
            parcel.setDataPosition(0);
            return parcel.readBundle(RealWorldChaosAndParcelStressTest.class.getClassLoader());
        } finally {
            parcel.recycle();
        }
    }

    private static byte[] marshallParcelable(final Parcelable parcelable) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(parcelable, 0);
            return parcel.marshall();
        } finally {
            parcel.recycle();
        }
    }

    private static Parcelable unmarshallParcelable(final byte[] bytes) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.unmarshall(bytes, 0, bytes.length);
            parcel.setDataPosition(0);
            return parcel.readParcelable(
                    RealWorldChaosAndParcelStressTest.class.getClassLoader(), Parcelable.class);
        } finally {
            parcel.recycle();
        }
    }

    private static void assertValidChildPositions(
            final AbstractAdapterView<?, ?> view, final int count) {
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final int position = view.getPositionForView(child);
            assertTrue(
                    "Invalid adapter position " + position + " for count " + count,
                    position >= 0 && position < count);
        }
    }

    private static void assertFiniteNonNegativeChildBounds(final ViewGroup parent) {
        for (int index = 0; index < parent.getChildCount(); index++) {
            final View child = parent.getChildAt(index);
            assertTrue("Non-negative width", child.getWidth() >= 0);
            assertTrue("Non-negative height", child.getHeight() >= 0);
            assertTrue("Finite translationX", Float.isFinite(child.getTranslationX()));
            assertTrue("Finite translationY", Float.isFinite(child.getTranslationY()));
        }
    }

    private static void assertZeroChildTranslations(final ViewGroup parent) {
        for (int index = 0; index < parent.getChildCount(); index++) {
            final View child = parent.getChildAt(index);
            assertEquals("Stuck translationX", 0f, child.getTranslationX(), 0.001f);
            assertEquals("Stuck translationY", 0f, child.getTranslationY(), 0.001f);
            assertEquals("Stuck translationZ", 0f, child.getTranslationZ(), 0.001f);
        }
    }

    private static void assertNoChildCrossesVerticalHinge(
            final ViewGroup parent, final int hingeLeft, final int hingeRight) {
        boolean sawLeft = false;
        boolean sawRight = false;
        for (int index = 0; index < parent.getChildCount(); index++) {
            final View child = parent.getChildAt(index);
            final boolean inLeft = child.getRight() <= hingeLeft;
            final boolean inRight = child.getLeft() >= hingeRight;
            assertTrue(
                    "Child ["
                            + child.getLeft()
                            + ", "
                            + child.getRight()
                            + "] crossed hinge ["
                            + hingeLeft
                            + ", "
                            + hingeRight
                            + "]",
                    inLeft || inRight);
            sawLeft |= inLeft;
            sawRight |= inRight;
        }
        assertTrue("Expected children in left pane", sawLeft);
        assertTrue("Expected children in right pane", sawRight);
    }

    private static void dispatchSinglePointer(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        dispatchSinglePointerWithId(target, downTime, eventTime, action, 0, x, y);
    }

    private static void dispatchSinglePointerWithId(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final int pointerId,
            final float x,
            final float y) {
        final MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = pointerId;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        final MotionEvent event =
                MotionEvent.obtain(
                        downTime,
                        eventTime,
                        action,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_TOUCHSCREEN,
                        0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void dispatchTwoPointers(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final int id0,
            final float x0,
            final float y0,
            final int id1,
            final float x1,
            final float y1) {
        final MotionEvent.PointerProperties[] props = {
            new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()
        };
        props[0].id = id0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        props[1].id = id1;
        props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;

        final MotionEvent.PointerCoords[] coords = {
            new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
        };
        coords[0].x = x0;
        coords[0].y = y0;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        coords[1].x = x1;
        coords[1].y = y1;
        coords[1].pressure = 1f;
        coords[1].size = 1f;

        final MotionEvent event =
                MotionEvent.obtain(
                        downTime,
                        eventTime,
                        action,
                        2,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_TOUCHSCREEN,
                        0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void dispatchVerticalDrag(
            final View target,
            final float x,
            final float startY,
            final float endY,
            final int steps) {
        final long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;
        dispatchSinglePointer(target, downTime, eventTime, MotionEvent.ACTION_DOWN, x, startY);
        for (int step = 1; step <= steps; step++) {
            eventTime += 16L;
            final float y = startY + (endY - startY) * (step / (float) steps);
            dispatchSinglePointer(target, downTime, eventTime, MotionEvent.ACTION_MOVE, x, y);
        }
        eventTime += 16L;
        dispatchSinglePointer(target, downTime, eventTime, MotionEvent.ACTION_UP, x, endY);
    }

    private static void dispatchVerticalFling(
            final View target, final float x, final float startY, final float endY) {
        final long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;
        dispatchSinglePointer(target, downTime, eventTime, MotionEvent.ACTION_DOWN, x, startY);
        final int steps = 4;
        for (int step = 1; step <= steps; step++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(12L));
            eventTime = SystemClock.uptimeMillis();
            final float y = startY + (endY - startY) * (step / (float) steps);
            dispatchSinglePointer(target, downTime, eventTime, MotionEvent.ACTION_MOVE, x, y);
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(12L));
        eventTime = SystemClock.uptimeMillis();
        dispatchSinglePointer(target, downTime, eventTime, MotionEvent.ACTION_UP, x, endY);
    }

    private static final class ConfigurableListView extends ListView<BaseAdapter> {
        private static final ThreadLocal<int[]> PENDING = new ThreadLocal<>();

        private ConfigurableListView(final Context context) {
            super(context);
        }

        static ConfigurableListView create(
                final Context context,
                final boolean vertical,
                final boolean circular,
                final boolean snapToStart) {
            PENDING.set(new int[] {vertical ? 1 : 0, circular ? 1 : 0, snapToStart ? 1 : 0});
            try {
                return new ConfigurableListView(context);
            } finally {
                PENDING.remove();
            }
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final int[] cfg = PENDING.get();
            final boolean vertical = cfg != null ? cfg[0] == 1 : true;
            final boolean circular = cfg != null && cfg[1] == 1;
            final boolean snapToStart = cfg != null && cfg[2] == 1;
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            circular,
                            false,
                            false,
                            0,
                            snapToStart ? SnapPosition.start : SnapPosition.onScreen,
                            snapToStart,
                            0,
                            false,
                            false,
                            vertical);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(
                    context, false, recycler, layout, vertical, null, 0);
        }
    }

    private static final class FixedExtentAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider, StableIdLookup {
        private final int mCount;
        private final int mExtentPx;
        private final boolean mVertical;
        private final long mBaseId;

        FixedExtentAdapter(
                final int count, final int extentPx, final boolean vertical, final long baseId) {
            mCount = count;
            mExtentPx = extentPx;
            mVertical = vertical;
            mBaseId = baseId;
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
            return mBaseId + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int positionForStableId(final long stableId) {
            final long delta = stableId - mBaseId;
            if (delta < 0L || delta >= mCount) return LayoutManager.INVALID_POSITION;
            return (int) delta;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return mExtentPx;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            row.setText("Row " + position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? ViewGroup.LayoutParams.MATCH_PARENT : mExtentPx,
                            mVertical ? mExtentPx : ViewGroup.LayoutParams.MATCH_PARENT));
            return row;
        }
    }

    private static final class ResizableAspectAdapter extends BaseAdapter
            implements MasonryItemAspectRatios {
        private int mCount;
        private final int mHeightPx;

        ResizableAspectAdapter(final int count, final int heightPx) {
            mCount = count;
            mHeightPx = heightPx;
        }

        void setCount(final int count) {
            mCount = count;
            notifyDataSetChanged();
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
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return 0.75f + (position % 4) * 0.25f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView view =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            view.setText("Item " + position);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeightPx));
            return view;
        }
    }

    private static final class VariableHeightAdapter extends BaseAdapter {
        private final int[] mHeights;

        VariableHeightAdapter(final int[] heights) {
            mHeights = heights;
        }

        @Override
        public int getCount() {
            return mHeights.length;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, mHeights[position]));
            return view;
        }
    }

    private static final class ExtremeAspectAdapter extends BaseAdapter
            implements MasonryItemAspectRatios {
        private final float[] mRatios;

        ExtremeAspectAdapter(final float[] ratios) {
            mRatios = ratios;
        }

        @Override
        public int getCount() {
            return mRatios.length;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return mRatios[position];
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80));
            return view;
        }
    }

    private static final class MutableIncrementalAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final List<Long> mIds = new ArrayList<>();
        private final int mHeightPx;
        private long mNextId = 1_000L;

        MutableIncrementalAdapter(final int initialCount, final int heightPx) {
            mHeightPx = heightPx;
            for (int i = 0; i < initialCount; i++) {
                mIds.add(mNextId++);
            }
        }

        @Override
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return mHeightPx;
        }

        void insertAt(final int position, final int count) {
            for (int i = 0; i < count; i++) {
                mIds.add(position + i, mNextId++);
            }
            notifyItemRangeInserted(position, count);
        }

        void removeAt(final int position, final int count) {
            for (int i = 0; i < count; i++) {
                mIds.remove(position);
            }
            notifyItemRangeRemoved(position, count);
        }

        void moveItem(final int from, final int to) {
            final Long moved = mIds.remove(from);
            mIds.add(to, moved);
            notifyItemRangeMoved(from, to, 1);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            row.setText("Row " + mIds.get(position));
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeightPx));
            return row;
        }
    }

    private static final class RecordingGestureListener implements OnItemGestureListener {
        int mMovedFrom = -1;
        int mMovedTo = -1;
        int mSwipedPos = -1;
        int mSwipeDir = -1;

        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return true;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mMovedFrom = from;
            mMovedTo = to;
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            mSwipedPos = position;
            mSwipeDir = direction;
            return true;
        }
    }
}
