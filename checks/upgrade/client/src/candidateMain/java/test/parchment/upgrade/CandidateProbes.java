// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CheckedItemsState;
import mobi.parchment.widget.adapterview.CollectionEdgeEffectFactory;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.SectionScrubber;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;

final class CandidateProbes {
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;
    private static final int ROW_HEIGHT = 60;
    private static final int HORIZONTAL_ITEM_WIDTH = 80;
    private static final int HORIZONTAL_ITEM_HEIGHT = 120;
    private static final int EDGE_ROW_COUNT = 6;
    private static final int FIRST_CHECKED = 2;
    private static final int SECOND_CHECKED = 5;
    private static final int UNCHECKED_POSITION = 3;
    private static final int DRAG_STEPS = 4;
    private static final long DRAG_STEP_MILLIS = 16L;
    private static final float START_Y = 40f;
    private static final float END_Y = 220f;
    private static final long FIRST_SECTION_KEY = 10L;
    private static final long SECOND_SECTION_KEY = 20L;
    private static final int SECOND_SECTION_START = 20;
    private static final long SHELF_KEY = 42L;

    private CandidateProbes() {}

    static void verifyCore(final Activity activity) {
        verifyCheckedItemsState(activity);
        verifyShelfStateStore(activity);
        verifyEdgeEffectFactory(activity);
        verifyHorizontalRtlMirroredGeometry(activity);
        verifyCandidateXmlViews(activity);
        CandidateStageProbes.verifyCore(activity);
    }

    private static void verifyCheckedItemsState(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, host);
        final Rows rows = new Rows(ROW_HEIGHT, true);
        list.setAdapter(rows);
        list.setMultiSelectEnabled(true);
        list.setItemChecked(FIRST_CHECKED, true);
        list.setItemChecked(SECOND_CHECKED, true);
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int scrollForward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        final boolean scrolled = list.performAccessibilityAction(scrollForward, null);
        JavaContractProbe.check(scrolled, "Expected multi-select list to scroll forward");
        final int savedAnchor = list.getFirstVisiblePosition();
        JavaContractProbe.check(savedAnchor > 0, "Expected non-zero anchor before state save");
        final ClassLoader loader = activity.getClassLoader();
        final SparseArray<Parcelable> parcelled = Parcels.roundTripView(list, loader);
        final int listId = list.getId();
        final Parcelable state = parcelled.get(listId);
        final boolean isCheckedState = state instanceof CheckedItemsState;
        JavaContractProbe.check(
                isCheckedState, "Expected multi-select saved state to be CheckedItemsState");
        host.removeView(list);

        final ListView<Rows> restored = JavaContractProbe.inflateVerticalList(activity, host);
        final Rows restoredRows = new Rows(ROW_HEIGHT, true);
        restored.setAdapter(restoredRows);
        host.addView(restored);
        restored.restoreHierarchyState(parcelled);
        JavaContractProbe.measureAndLayout(restored, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final boolean multiSelectRestored = restored.isMultiSelectEnabled();
        JavaContractProbe.check(
                multiSelectRestored, "Expected multi-select to survive parcel restore");
        final boolean firstChecked = restored.isItemChecked(FIRST_CHECKED);
        final boolean secondChecked = restored.isItemChecked(SECOND_CHECKED);
        final boolean thirdUnchecked = !restored.isItemChecked(UNCHECKED_POSITION);
        JavaContractProbe.check(firstChecked, "Expected position 2 checked after restore");
        JavaContractProbe.check(secondChecked, "Expected position 5 checked after restore");
        JavaContractProbe.check(thirdUnchecked, "Expected position 3 unchecked after restore");
        final long[] ids = restored.getCheckedItemIds();
        final long[] expected = new long[] {FIRST_CHECKED, SECOND_CHECKED};
        final boolean matchingIds = Arrays.equals(ids, expected);
        JavaContractProbe.check(matchingIds, "Expected checked item IDs [2, 5] after restore");
        final int restoredAnchor = restored.getFirstVisiblePosition();
        final boolean anchorMatches = restoredAnchor == savedAnchor;
        JavaContractProbe.check(
                anchorMatches,
                "Expected anchor "
                        + savedAnchor
                        + " after CheckedItemsState restore, got "
                        + restoredAnchor);
    }

    private static void verifyShelfStateStore(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();
        final View shelfRoot = inflater.inflate(R.layout.horizontal_list, host, false);
        final ListView<Rows> shelf = shelfRoot.findViewById(R.id.horizontal_list);
        final Rows rows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        host.addView(shelf);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(SHELF_KEY, shelf, rows);
        JavaContractProbe.measureAndLayout(shelf, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int scrollForward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        final boolean scrolled = shelf.performAccessibilityAction(scrollForward, null);
        JavaContractProbe.check(scrolled, "Expected shelf ListView to scroll forward");
        final int savedAnchor = shelf.getFirstVisiblePosition();
        JavaContractProbe.check(
                savedAnchor > 0, "Expected non-zero shelf anchor before ShelfStateStore save");
        final Bundle saved = store.saveState();
        final ClassLoader loader = activity.getClassLoader();
        final Bundle restoredBundle = Parcels.roundTripBundle(saved, loader);
        host.removeView(shelf);

        final ShelfStateStore restoredStore = new ShelfStateStore();
        restoredStore.restoreState(restoredBundle);
        final View restoredRoot = inflater.inflate(R.layout.horizontal_list, host, false);
        final ListView<Rows> restoredShelf = restoredRoot.findViewById(R.id.horizontal_list);
        final Rows restoredRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        host.addView(restoredShelf);
        restoredStore.bind(SHELF_KEY, restoredShelf, restoredRows);
        JavaContractProbe.measureAndLayout(restoredShelf, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int restoredAnchor = restoredShelf.getFirstVisiblePosition();
        final boolean anchorMatches = restoredAnchor == savedAnchor;
        JavaContractProbe.check(
                anchorMatches,
                "Expected shelf anchor "
                        + savedAnchor
                        + " after ShelfStateStore restore, got "
                        + restoredAnchor);
        restoredStore.forget(SHELF_KEY);
        host.removeView(restoredShelf);

        final View forgottenRoot = inflater.inflate(R.layout.horizontal_list, host, false);
        final ListView<Rows> forgottenShelf = forgottenRoot.findViewById(R.id.horizontal_list);
        final Rows forgottenRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        host.addView(forgottenShelf);
        restoredStore.bind(SHELF_KEY, forgottenShelf, forgottenRows);
        JavaContractProbe.measureAndLayout(forgottenShelf, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int forgottenAnchor = forgottenShelf.getFirstVisiblePosition();
        JavaContractProbe.check(
                forgottenAnchor == 0,
                "Expected forgotten shelf to start at position 0, got " + forgottenAnchor);
    }

    private static void verifyEdgeEffectFactory(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, host);
        final int matchParent = ViewGroup.LayoutParams.MATCH_PARENT;
        final Rows rows = new Rows(matchParent, ROW_HEIGHT, true, EDGE_ROW_COUNT);
        final RecordingEdgeFactory factory = new RecordingEdgeFactory();
        list.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        list.setEdgeEffectFactory(factory);
        list.setAdapter(rows);
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final Bitmap surface =
                Bitmap.createBitmap(VIEWPORT_WIDTH, VIEWPORT_HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            final Canvas canvas = new Canvas(surface);
            final JavaContractProbe.DrawAction drawWhileHeld =
                    new JavaContractProbe.DrawAction(list, canvas);
            Touches.dragAndHold(
                    list, true, START_Y, END_Y, DRAG_STEPS, DRAG_STEP_MILLIS, drawWhileHeld);
            final RecordingEdgeEffect top = factory.topEdge();
            JavaContractProbe.check(top != null, "Expected Gravity.TOP EdgeEffect to be created");
            JavaContractProbe.check(top.pullCount() > 0, "Expected top EdgeEffect onPull");
            JavaContractProbe.check(top.drawCount() > 0, "Expected top EdgeEffect draw");
            JavaContractProbe.check(top.releaseCount() > 0, "Expected top EdgeEffect onRelease");

            JavaContractProbe.scrollToBottom(list);
            Touches.dragAndHold(
                    list, true, END_Y, START_Y, DRAG_STEPS, DRAG_STEP_MILLIS, drawWhileHeld);
            final RecordingEdgeEffect bottom = factory.bottomEdge();
            JavaContractProbe.check(
                    bottom != null, "Expected Gravity.BOTTOM EdgeEffect to be created");
            JavaContractProbe.check(bottom.pullCount() > 0, "Expected bottom EdgeEffect onPull");
            JavaContractProbe.check(bottom.drawCount() > 0, "Expected bottom EdgeEffect draw");
            JavaContractProbe.check(
                    bottom.releaseCount() > 0, "Expected bottom EdgeEffect onRelease");
        } finally {
            surface.recycle();
        }
    }

    private static void verifyHorizontalRtlMirroredGeometry(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();

        final View listRoot = inflater.inflate(R.layout.horizontal_list, host, false);
        final ListView<Rows> list = listRoot.findViewById(R.id.horizontal_list);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        list.setUseLogicalDirection(true);
        final Rows listRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        list.setAdapter(listRows);
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final View firstRow = list.getChildAt(0);
        final View secondRow = list.getChildAt(1);
        final int firstRowRight = firstRow.getRight();
        final int secondRowRight = secondRow.getRight();
        final int firstRowLeft = firstRow.getLeft();
        JavaContractProbe.check(
                firstRowRight == VIEWPORT_WIDTH,
                "Expected RTL horizontal ListView item 0 right edge at "
                        + VIEWPORT_WIDTH
                        + ", got "
                        + firstRowRight);
        JavaContractProbe.check(
                secondRowRight <= firstRowLeft,
                "Expected RTL horizontal ListView item 1 to the left of item 0");
        host.removeView(list);

        final View gridRoot = inflater.inflate(R.layout.horizontal_grid, host, false);
        final GridView<Rows> grid = gridRoot.findViewById(R.id.horizontal_grid);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setUseLogicalDirection(true);
        final Rows gridRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        grid.setAdapter(gridRows);
        host.addView(grid);
        JavaContractProbe.measureAndLayout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final View firstTile = grid.getChildAt(0);
        final View nextColumnTile = grid.getChildAt(2);
        final int firstTileRight = firstTile.getRight();
        final int nextColumnRight = nextColumnTile.getRight();
        final int firstTileLeft = firstTile.getLeft();
        JavaContractProbe.check(
                firstTileRight == VIEWPORT_WIDTH,
                "Expected RTL horizontal GridView column 0 right edge at "
                        + VIEWPORT_WIDTH
                        + ", got "
                        + firstTileRight);
        JavaContractProbe.check(
                nextColumnRight <= firstTileLeft,
                "Expected RTL horizontal GridView column 1 to the left of column 0");
    }

    private static void verifyCandidateXmlViews(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final LayoutInflater inflater = activity.getLayoutInflater();

        final View masonryRoot = inflater.inflate(R.layout.masonry_grid, host, false);
        final MasonryGridView<Rows> masonry = masonryRoot.findViewById(R.id.masonry_grid);
        final Rows masonryRows = new Rows(ROW_HEIGHT, true);
        masonry.setAdapter(masonryRows);
        host.addView(masonry);
        JavaContractProbe.measureAndLayout(masonry, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int masonryChildren = masonry.getChildCount();
        JavaContractProbe.check(masonryChildren > 1, "Expected XML MasonryGridView rows");
        host.removeView(masonry);

        final View justifiedRoot = inflater.inflate(R.layout.justified_grid, host, false);
        final JustifiedGridView<Rows> justified = justifiedRoot.findViewById(R.id.justified_grid);
        final Rows justifiedRows = new Rows(ROW_HEIGHT, true);
        justified.setAdapter(justifiedRows);
        host.addView(justified);
        JavaContractProbe.measureAndLayout(justified, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int justifiedChildren = justified.getChildCount();
        JavaContractProbe.check(justifiedChildren > 1, "Expected XML JustifiedGridView rows");
        host.removeView(justified);

        final View carouselRoot = inflater.inflate(R.layout.masked_carousel, host, false);
        final MaskedCarouselView<Rows> carousel = carouselRoot.findViewById(R.id.masked_carousel);
        final Rows carouselRows = new Rows(HORIZONTAL_ITEM_WIDTH, HORIZONTAL_ITEM_HEIGHT, true);
        carousel.setAdapter(carouselRows);
        host.addView(carousel);
        JavaContractProbe.measureAndLayout(carousel, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int carouselChildren = carousel.getChildCount();
        JavaContractProbe.check(carouselChildren > 0, "Expected XML MaskedCarouselView items");
        host.removeView(carousel);

        final View scrubberRoot = inflater.inflate(R.layout.section_scrubber, host, false);
        final SectionScrubber scrubber = scrubberRoot.findViewById(R.id.section_scrubber);
        final RecordingScrubListener scrubListener = new RecordingScrubListener();
        scrubber.setOnSectionScrubListener(scrubListener);
        final SectionScrubber.Section alpha =
                new SectionScrubber.Section(FIRST_SECTION_KEY, "Alpha", 0);
        final SectionScrubber.Section beta =
                new SectionScrubber.Section(SECOND_SECTION_KEY, "Beta", SECOND_SECTION_START);
        final List<SectionScrubber.Section> sections = Arrays.asList(alpha, beta);
        scrubber.setSections(sections);
        final boolean scrubbed = scrubber.scrubToKey(SECOND_SECTION_KEY);
        JavaContractProbe.check(scrubbed, "Expected SectionScrubber.scrubToKey(20L) to succeed");
        final long notifiedKey = scrubListener.lastKey();
        JavaContractProbe.check(
                notifiedKey == SECOND_SECTION_KEY,
                "Expected SectionScrubber listener to receive key 20");
        host.addView(scrubber);
        JavaContractProbe.measureAndLayout(scrubber, VIEWPORT_WIDTH, ROW_HEIGHT);
        final ClassLoader loader = activity.getClassLoader();
        final SparseArray<Parcelable> savedScrubber = Parcels.roundTripView(scrubber, loader);
        final int scrubberId = scrubber.getId();
        final Parcelable state = savedScrubber.get(scrubberId);
        final boolean isSavedState = state instanceof SectionScrubber.SavedState;
        JavaContractProbe.check(
                isSavedState, "Expected SectionScrubber saved state to survive parcel round-trip");
        host.removeView(scrubber);

        final View restoredRoot = inflater.inflate(R.layout.section_scrubber, host, false);
        final SectionScrubber restoredScrubber = restoredRoot.findViewById(R.id.section_scrubber);
        restoredScrubber.setSections(sections);
        restoredScrubber.restoreHierarchyState(savedScrubber);
        final SectionScrubber.Section current = restoredScrubber.getCurrentSection();
        final boolean restoredKeyMatches =
                current != null && current.getKey() == SECOND_SECTION_KEY;
        JavaContractProbe.check(
                restoredKeyMatches, "Expected restored SectionScrubber section key 20");
    }

    private static final class RecordingEdgeFactory implements CollectionEdgeEffectFactory {
        private RecordingEdgeEffect mTop;
        private RecordingEdgeEffect mBottom;

        @Override
        public EdgeEffect createEdgeEffect(final AbstractAdapterView<?, ?> host, final int edge) {
            final Context context = host.getContext();
            final RecordingEdgeEffect effect = new RecordingEdgeEffect(context);
            if (edge == Gravity.TOP) {
                mTop = effect;
            } else if (edge == Gravity.BOTTOM) {
                mBottom = effect;
            }
            return effect;
        }

        RecordingEdgeEffect topEdge() {
            return mTop;
        }

        RecordingEdgeEffect bottomEdge() {
            return mBottom;
        }
    }

    private static final class RecordingScrubListener
            implements SectionScrubber.OnSectionScrubListener {
        private long mLastKey;

        @Override
        public void onScrubTo(final SectionScrubber.Section section) {
            mLastKey = section.getKey();
        }

        long lastKey() {
            return mLastKey;
        }
    }

    private static final class RecordingEdgeEffect extends EdgeEffect {
        private boolean mActive;
        private int mPulls;
        private int mDraws;
        private int mReleases;

        RecordingEdgeEffect(final Context context) {
            super(context);
        }

        @Override
        public boolean isFinished() {
            return !mActive && super.isFinished();
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            mPulls += 1;
            super.onPull(deltaDistance, displacement);
            if (deltaDistance > 0f) {
                mActive = true;
            }
        }

        @Override
        public boolean draw(final Canvas canvas) {
            mDraws += 1;
            return super.draw(canvas);
        }

        @Override
        public void onRelease() {
            mReleases += 1;
            mActive = false;
            super.onRelease();
        }

        @Override
        public void finish() {
            mActive = false;
            super.finish();
        }

        int pullCount() {
            return mPulls;
        }

        int drawCount() {
            return mDraws;
        }

        int releaseCount() {
            return mReleases;
        }
    }
}
