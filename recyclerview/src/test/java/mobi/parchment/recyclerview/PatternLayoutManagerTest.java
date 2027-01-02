// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static mobi.parchment.recyclerview.PatternLayoutTestFixture.GridLookup;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Insets;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.ItemState;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Registry;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Rows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.manager;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.single;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.os.Parcelable;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerTest {
    private final PatternLayoutTestFixture mF = new PatternLayoutTestFixture();

    @Test
    public void reversedPixelsPlaceTheActualSparseTileAtAPhysicalInset() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mF.mRows.mCount = 300;
            mF.mLayout = manager(vertical);
            mF.mLayout.setReverseLayout(true);
            mF.mount(vertical);
            final int target = 31;
            mF.mLayout.scrollToPositionWithOffset(target, -13);
            mF.layout(vertical);
            final View tile = mF.mLayout.findViewByPosition(target);
            final int physical = (vertical ? 3 : 5) - 13;
            assertThat(vertical ? tile.getTop() : tile.getLeft()).isEqualTo(physical);
            final long before = mF.mLayout.getScrollOffsetPixels();
            assertThat(before).isNegative();
            mF.mView.scrollBy(vertical ? 0 : 7, vertical ? 7 : 0);
            assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo(before + 7);
            assertThat(vertical ? tile.getTop() : tile.getLeft()).isEqualTo(physical - 7);
        }
    }

    @Test
    public void verticalIndexedOffsetKeepsExactLongsAndUsesNormalRecyclerViewScrollBy() {
        checkIndexedOffset(true);
    }

    @Test
    public void horizontalIndexedOffsetKeepsExactLongsAndUsesNormalRecyclerViewScrollBy() {
        checkIndexedOffset(false);
    }

    @Test
    public void pendingIndexedOffsetSurvivesRecreationBeforeTheFirstPlacement() {
        mF.mRows.mCount = 80;
        mF.setup(true);
        mF.mLayout.scrollToPositionWithOffset(37, -19);
        final Parcelable pending = mF.mLayout.onSaveInstanceState();
        mF.mLayout = manager(true);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.mLayout.onRestoreInstanceState(pending);
        mF.layout(true);
        assertThat(mF.mLayout.findViewByPosition(37).getTop()).isEqualTo(3 - 19);
    }

    private void checkIndexedOffset(final boolean vertical) {
        mF.mRows.mCount = 99000001;
        final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(square));
        mF.mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        4,
                        1f,
                        Collections.singletonList(group));
        mF.mount(vertical);
        final int pos = 41000000;
        mF.mLayout.scrollToPositionWithOffset(pos, -13);
        mF.layout(vertical);
        final View tile = mF.mLayout.findViewByPosition(pos);
        assertThat(vertical ? tile.getTop() : tile.getLeft()).isEqualTo((vertical ? 3 : 5) - 13);
        assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo((long) pos * 104 + 13);
        mF.mView.scrollBy(vertical ? 0 : 19, vertical ? 19 : 0);
        assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo((long) pos * 104 + 32);
        mF.mLayout.scrollToPositionWithOffset(mF.mRows.mCount - 1, -99);
        mF.layout(vertical);
        final long end = mF.mLayout.getScrollOffsetPixels();
        mF.mView.scrollBy(vertical ? 0 : 123, vertical ? 123 : 0);
        assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo(end);
        mF.mView.smoothScrollToPosition(pos);
        mF.mView.stopScroll();
        assertThat(mF.mView.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
    }

    @Test
    public void logicalHorizontalPatternRetainsItsAnchorAndFollowsRtlAtRuntime() {
        mF.mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mF.mLayout = single(false);
        mF.mLayout.setUseLogicalDirection(true);
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        mF.mount(false);
        mF.mView.scrollToPosition(14);
        mF.layout(false);
        mF.mView.scrollBy(27, 0);
        assertThat(mF.mLayout.findViewByPosition(14).getLeft()).isEqualTo(5 - 27);
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mF.mView.requestLayout();
        mF.layout(false);
        assertThat(mF.mLayout.findViewByPosition(14).getRight()).isEqualTo(205 + 27);
        assertThat(mF.mLayout.computeScrollVectorForPosition(15).x).isEqualTo(-1);
        mF.mView.scrollBy(-20, 0);
        assertThat(mF.mLayout.findViewByPosition(14).getRight()).isEqualTo(205 + 47);
        mF.mLayout.setReverseLayout(true);
        mF.layout(false);
        assertThat(mF.mLayout.findViewByPosition(0).getLeft()).isEqualTo(5);
    }

    @Test
    public void reverseOrderAndTailAnchorWorkIndependentlyOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            for (final boolean reverse : new boolean[] {true, false}) {
                for (final boolean tail : new boolean[] {true, false}) {
                    mF.mRows.mCount = 10;
                    mF.mLayout = single(vertical);
                    mF.mLayout.setReverseLayout(reverse);
                    mF.mLayout.setStackFromEnd(tail);
                    mF.mount(vertical);
                    final int item = tail ? 9 : 0;
                    final View anchored = mF.mLayout.findViewByPosition(item);
                    final int start = vertical ? 3 : 5;
                    final int end = vertical ? 203 : 205;
                    assertThat(vertical ? anchored.getTop() : anchored.getLeft())
                            .isEqualTo(reverse == tail ? start : end - 100);
                    final int away = (reverse == tail ? 1 : -1) * 51;
                    mF.mView.scrollBy(vertical ? 0 : away, vertical ? away : 0);
                    assertThat(vertical ? anchored.getTop() : anchored.getLeft())
                            .isEqualTo((reverse == tail ? start : end - 100) - away);
                    mF.mView.scrollBy(vertical ? 0 : -away, vertical ? -away : 0);
                    assertThat(mF.mLayout.getPosition(anchored)).isEqualTo(item);
                }
            }
        }
    }

    @Test
    public void restoringAnEmptyGalleryKeepsItsInitialEndAnchorUntilItemsArrive() {
        mF.mRows.mCount = 0;
        mF.mLayout = single(true);
        mF.mLayout.setStackFromEnd(true);
        mF.mount(true);
        final Parcelable saved = mF.mLayout.onSaveInstanceState();
        mF.mLayout = single(true);
        mF.mLayout.setStackFromEnd(true);
        mF.mLayout.onRestoreInstanceState(saved);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.layout(true);
        mF.mRows.mCount = 20;
        mF.mRows.notifyDataSetChanged();
        mF.layout(true);
        final View last = mF.mLayout.findViewByPosition(19);
        assertThat(last).isNotNull();
        assertThat(last.getBottom()).isEqualTo(203);
    }

    @Test
    public void endAnchoredShortContentStaysAtThePaddedEdgeAndRestoredHistoryWins() {
        mF.mLayout = single(true);
        mF.mLayout.setStackFromEnd(true);
        mF.mRows.mCount = 1;
        mF.mount(true);
        mF.assertBounds(0, 5, 103, 105, 203);
        mF.mRows.mCount = 20;
        mF.mRows.notifyDataSetChanged();
        mF.layout(true);
        mF.mView.scrollToPosition(5);
        mF.layout(true);
        mF.mView.scrollBy(0, 33);
        final Parcelable saved = mF.mLayout.onSaveInstanceState();
        mF.mLayout = single(true);
        mF.mLayout.setStackFromEnd(true);
        mF.mLayout.onRestoreInstanceState(saved);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.layout(true);
        assertThat(mF.mLayout.findViewByPosition(5).getTop()).isEqualTo(-30);
    }

    @Test
    public void changingManagersOnADetachedHostReleasesAdapterObservation() {
        mF.mLayout = manager(true);
        mF.mLayout.setSectionLayoutLookup(new GridLookup(1));
        mF.mView.setAdapter(mF.mRows);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.layout(112, 212);
        mF.mView.setLayoutManager(null);
        mF.mView.setAdapter(null);
        assertRowsReleased();
    }

    @Test
    public void uninstallingTheManagerBeforeTheAdapterReleasesTheOldRows() {
        mF.setup(true);
        assertThat(mF.mLayout.committedScenes(mF.mView)).isNotNull();
        mF.mView.setLayoutManager(null);
        mF.mView.setAdapter(null);
        assertRowsReleased();
    }

    @Test
    public void clearingTheAdapterFirstReleasesThePreviousSectionRows() {
        mF.mLayout = manager(true);
        mF.mLayout.setSectionLayoutLookup(new GridLookup(1));
        mF.mount(true);
        mF.mView.setAdapter(null);
        mF.mView.setLayoutManager(null);
        assertRowsReleased();
    }

    private void assertRowsReleased() {
        assertThat(mF.mRows.hasObservers()).isFalse();
        // Inspect the references directly so the assertion does not depend on GC timing.
        final Object adapter = ReflectionHelpers.getField(mF.mLayout, "mAdapter");
        assertThat(adapter).isNotSameAs(mF.mRows);
        final Object scenes = ReflectionHelpers.getField(mF.mLayout, "mCommittedScenes");
        assertThat(scenes).isNull();
        final Object cache = ReflectionHelpers.getField(mF.mLayout, "mSectionCache");
        assertNoSectionReference(ReflectionHelpers.getField(cache, "mRequestedSnapshot"));
        assertNoSectionReference(ReflectionHelpers.getField(cache, "mLayoutSnapshot"));
    }

    private void assertNoSectionReference(final Object snapshot) {
        if (snapshot == null) return;
        final Object sections = ReflectionHelpers.getField(snapshot, "mSections");
        if (sections == null) return;
        final List<?> children = ReflectionHelpers.getField(sections, "mChildren");
        assertThat(children.contains(mF.mRows)).isFalse();
    }

    @Test
    public void temporaryDetachPreservesTheAnchorAndSupportsManagerReuse() {
        mF.mLayout = manager(true);
        mF.mLayout.setSectionLayoutLookup(new GridLookup(1));
        mF.mount(true);
        mF.mLayout.scrollToPositionWithOffset(21, 0);
        mF.layout(true);
        assertThat(mF.mLayout.findViewByPosition(21).getTop()).isEqualTo(3);
        mF.mActivity.setContentView(new FrameLayout(mF.mActivity));
        assertThat(mF.mView.isAttachedToWindow()).isFalse();
        assertThat(mF.mLayout.committedScenes(mF.mView)).isNull();
        mF.mActivity.setContentView(mF.mView);
        mF.layout(true);
        assertThat(mF.mLayout.findViewByPosition(21).getTop()).isEqualTo(3);

        mF.mView.setLayoutManager(null);
        mF.mView.setAdapter(null);
        final RecyclerView other = new RecyclerView(mF.mActivity);
        final Rows replacement = new Rows();
        replacement.mCount = 3;
        other.setAdapter(replacement);
        other.setLayoutManager(mF.mLayout);
        mF.mActivity.setContentView(other);
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        other.measure(spec, spec);
        other.layout(0, 0, 200, 200);
        assertThat(mF.mLayout.getItemCount()).isEqualTo(3);
        assertThat(replacement.mBinds).isPositive();
        assertThat(mF.mRows.hasObservers()).isFalse();
        assertThat(mF.mLayout.committedScenes(other)).isNotNull();
        assertThat(mF.mLayout.committedScenes(mF.mView)).isNull();
    }

    @Test
    public void horizontalGroupsUseCoreTileBoundsPaddingAndARealRecycler() {
        mF.setup(false);
        mF.assertBounds(0, 5, 3, 53, 51);
        mF.assertBounds(1, 5, 55, 53, 103);
        mF.assertBounds(2, 57, 3, 261, 103);
        final View survivor = mF.mLayout.findViewByPosition(2);
        final int binds = mF.mRows.mBinds;
        mF.mView.scrollBy(20, 10);
        assertThat(mF.mLayout.findViewByPosition(2)).isSameAs(survivor);
        assertThat(mF.mRows.mBinds).isEqualTo(binds);
        mF.assertBounds(2, 37, 3, 241, 103);
        mF.mView.scrollBy(50000, 0);
        assertThat(mF.mView.getChildCount()).isLessThanOrEqualTo(5);
        assertThat(mF.mRows.mBinds - binds).isLessThanOrEqualTo(5);
        mF.mView.scrollBy(-50020, 0);
        mF.assertBounds(0, 5, 3, 53, 51);
    }

    @Test
    public void aChapterLimitsUnmeasuredPrefetchAndBecomesTheNextFlingTarget() {
        mF.mLayout = manager(true);
        final int[] starts = {0, 1};
        mF.mLayout.setPatternChapterStarts(starts);
        starts[1] = 2;
        final Registry registry = new Registry();
        mF.mLayout.collectInitialPrefetchPositions(6, registry);
        assertThat(registry.mPositions).containsExactly(0);
        assertThat(mF.mRows.mBinds).isZero();

        mF.mount(true);
        mF.assertBounds(1, 5, 55, 53, 103);
        mF.assertBounds(2, 57, 55, 105, 103);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mF.mView);
        assertThat(snap.findTargetSnapPosition(mF.mLayout, 0, 900)).isEqualTo(1);
        mF.mView.scrollBy(0, 52);
        assertThat(snap.findTargetSnapPosition(mF.mLayout, 0, -900)).isZero();

        mF.mView.scrollBy(0, -52);
        mF.mLayout.setPatternChapterStarts();
        mF.layout(true);
        mF.assertBounds(1, 57, 3, 105, 51);
        assertThat(snap.findTargetSnapPosition(mF.mLayout, 0, 900)).isEqualTo(2);
    }

    @Test
    public void returningDataUsesNewChapterDimensionsAfterAnEmptyLayout() {
        mF.mRows.mCount = 4;
        mF.setup(true);
        final ItemState state = new ItemState(4);
        assertThat(mF.mLayout.getRowCountForAccessibility(null, state)).isEqualTo(4);
        mF.mRows.mCount = 0;
        mF.mRows.notifyDataSetChanged();
        mF.layout(true);

        mF.mRows.mCount = 4;
        mF.mLayout.setPatternChapterStarts(2);
        mF.mRows.notifyDataSetChanged();
        assertThat(mF.mLayout.getRowCountForAccessibility(null, state)).isEqualTo(2);
        mF.layout(true);
        assertThat(mF.mLayout.getRowCountForAccessibility(null, state)).isEqualTo(2);
    }

    @Test
    public void aDistantHorizontalChapterRestoresItsPixelOffsetAfterAnEarlierInsertion() {
        final int chapter = 1_000_001;
        mF.mRows.mCount = 0;
        mF.mLayout = manager(false);
        mF.mLayout.setPatternChapterStarts(1, chapter);
        mF.mount(false);
        assertThat(mF.mView.getChildCount()).isZero();
        mF.mRows.mCount = chapter + 100;
        mF.mRows.notifyDataSetChanged();
        mF.mView.scrollToPosition(chapter);
        mF.layout(false);
        mF.assertBounds(chapter, 5, 3, 53, 51);
        assertThat(mF.mRows.mBinds).isLessThanOrEqualTo(5);
        mF.mView.scrollBy(17, 0);
        mF.mRows.mCount++;
        mF.mLayout.setPatternChapterStarts(2, chapter + 1);
        mF.mRows.notifyItemInserted(0);
        mF.layout(false);
        mF.assertBounds(chapter + 1, -12, 3, 36, 51);
        final Parcelable saved = mF.mLayout.onSaveInstanceState();

        mF.mLayout = manager(false);
        mF.mLayout.setPatternChapterStarts(2, chapter + 1);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.mLayout.onRestoreInstanceState(saved);
        mF.layout(212, 212);
        mF.assertBounds(chapter + 1, -12, 3, 86, 101);
        mF.mView.scrollBy(-100, 0);
        mF.assertBounds(chapter, -14, 3, 84, 101);
        mF.assertBounds(chapter + 1, 88, 3, 186, 101);
    }

    @Test
    public void editRestoreAndEmptyStatesKeepPositionsAndPixelRemainderInBounds() {
        mF.setup(false);
        mF.mView.scrollToPosition(121);
        mF.layout(false);
        assertThat(mF.mLayout.findViewByPosition(121)).isNotNull();
        mF.mView.scrollBy(17, 0);
        final int first = mF.mLayout.getPosition(mF.mView.getChildAt(0));
        final int left = mF.mView.getChildAt(0).getLeft();
        final Parcelable saved = mF.mLayout.onSaveInstanceState();
        mF.mLayout = manager(false);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.mRows.mCount = 0;
        mF.mRows.notifyDataSetChanged();
        mF.mLayout.onRestoreInstanceState(saved);
        mF.layout(false);
        assertThat(mF.mView.getChildCount()).isZero();
        mF.mRows.mCount = 3000;
        mF.mRows.notifyDataSetChanged();
        mF.layout(false);
        assertThat(mF.mLayout.findViewByPosition(first).getLeft()).isEqualTo(left);
        mF.mRows.mCount++;
        mF.mRows.notifyItemInserted(0);
        mF.layout(false);
        assertThat(mF.mLayout.findViewByPosition(first + 1)).isNotNull();
        mF.mRows.mCount = 1;
        mF.mRows.notifyDataSetChanged();
        mF.layout(false);
        assertThat(mF.mView.getChildCount()).isOne();
        mF.assertBounds(0, 5, 3, 53, 51);
    }

    @Test
    public void groupWithManyTilesAttachesOnlyIntersectionsAndCanRevealAnInteriorTile() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, tiles);
        mF.mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        mF.mount(false);
        assertThat(mF.mView.getChildCount()).isEqualTo(2);
        mF.mView.scrollToPosition(950);
        mF.layout(false);
        mF.assertBounds(950, 5, 3, 105, 103);
        assertThat(mF.mRows.mBinds).isLessThanOrEqualTo(4);
        final AccessibilityEvent event = new AccessibilityEvent();
        mF.mLayout.onInitializeAccessibilityEvent(event);
        assertThat(event.getFromIndex()).isEqualTo(950);
        assertThat(event.getToIndex()).isEqualTo(951);
    }

    @Test
    public void rtlKeepsPhysicalCoordinatesAndMarginsAndDecorationsInsideEachTile() {
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mF.mView.addItemDecoration(new Insets());
        mF.mRows.mMargin = 2;
        mF.setup(false);
        mF.assertBounds(0, 10, 9, 46, 43);
        mF.assertBounds(1, 10, 61, 46, 95);
        mF.mView.scrollBy(10, 0);
        mF.assertBounds(0, 0, 9, 36, 43);
    }

    @Test
    public void maximumCountPartialFinalGroupHasReachableTilesAndBoundedMetadata() {
        mF.mRows.mCount = Integer.MAX_VALUE;
        mF.setup(false);
        mF.mView.scrollToPosition(Integer.MAX_VALUE - 1);
        mF.layout(false);
        final View last = mF.mLayout.findViewByPosition(Integer.MAX_VALUE - 1);
        assertThat(last).isNotNull();
        assertThat(last.getRight()).isEqualTo(205);
        assertThat(mF.mView.canScrollHorizontally(1)).isFalse();
        assertThat(mF.mRows.mBinds).isLessThanOrEqualTo(8);
    }

    @Test
    public void
            setUseLogicalDirectionInvalidatesCommittedScenesAndPredictiveAnimationsUntilLayout() {
        mF.mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mF.mRows.mCount = 40;
        mF.mLayout = single(false);
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mF.mount(false);
        assertThat(mF.mLayout.committedScenes(mF.mView)).isNotNull();
        assertThat(mF.mLayout.supportsPredictiveItemAnimations()).isTrue();

        mF.mLayout.setUseLogicalDirection(true);
        assertThat(mF.mLayout.committedScenes(mF.mView)).isNull();
        assertThat(mF.mLayout.supportsPredictiveItemAnimations()).isFalse();

        mF.layout(false);
        assertThat(mF.mLayout.committedScenes(mF.mView)).isNotNull();
        assertThat(mF.mLayout.supportsPredictiveItemAnimations()).isTrue();

        // Flipping View layout direction directly also disables predictive animations until laid
        // out.
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        assertThat(mF.mLayout.supportsPredictiveItemAnimations()).isFalse();
        mF.mView.requestLayout();
        mF.layout(false);
        assertThat(mF.mLayout.supportsPredictiveItemAnimations()).isTrue();
    }
}
