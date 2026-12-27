// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public final class RecyclerViewHardeningTest {
    private static final int GRID_SIZE = 200;
    private static final int LIST_WIDTH = 100;
    private static final int LIST_HEIGHT = 300;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void scrolledPrepend_preservesPreLayoutOffsetAndAnimatesWithoutJump() {
        final Mounted mounted = mountTwoColumnGrid(20);
        mounted.mHost.scrollBy(0, 200);
        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(200L);
        final long id4 = mounted.mAdapter.idAt(4);
        final long id5 = mounted.mAdapter.idAt(5);
        final long id6 = mounted.mAdapter.idAt(6);
        final long id7 = mounted.mAdapter.idAt(7);
        final long id8 = mounted.mAdapter.idAt(8);
        final long id9 = mounted.mAdapter.idAt(9);
        mounted.mAnimator.clear();

        // Prepending 2 items shifts mAnchor from 4 -> 6 before preLayout runs.
        mounted.mAdapter.insertRangeAt(0, 900L, 901L);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);

        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(300L);
        assertNoMovementOrPhantomRecords(mounted.mAnimator, id4, id5, id6, id7);
        assertThat(mounted.mAnimator.findRecord(id8)).isNull();
        assertThat(mounted.mAnimator.findRecord(id9)).isNull();

        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertVisibleTileIds(mounted, 6, 4);
        assertGridCell(mounted.mLayout, 6, 0, 0);
        assertGridCell(mounted.mLayout, 7, 100, 0);
        assertGridCell(mounted.mLayout, 8, 0, 100);
        assertGridCell(mounted.mLayout, 9, 100, 100);

        // Prepending 1 item shifts mAnchor from 6 -> 7 (same group), shifting visible tiles right.
        mounted.mAnimator.clear();
        mounted.mAdapter.insertAt(0, 902L);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);

        final AnimationRecord shifted = mounted.mAnimator.findRecord(id4);
        assertThat(shifted).isNotNull();
        assertThat(shifted.mKind).isEqualTo(AnimationKind.PERSISTENCE);
        assertThat(shifted.mPreLeft).isEqualTo(0);
        assertThat(shifted.mPreTop).isEqualTo(0);
        assertThat(shifted.mPostLeft).isEqualTo(100);
        assertThat(shifted.mPostTop).isEqualTo(0);

        final AnimationRecord pushedOut = mounted.mAnimator.findRecord(id7);
        assertThat(pushedOut).isNotNull();
        assertThat(pushedOut.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);
        assertThat(pushedOut.mHasPost).isTrue();
        assertThat(pushedOut.mPreLeft).isEqualTo(100);
        assertThat(pushedOut.mPreTop).isEqualTo(100);
        assertThat(pushedOut.mPostLeft).isEqualTo(0);
        assertThat(pushedOut.mPostTop).isEqualTo(200);

        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(mounted.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(mounted, 6, 4);
    }

    @Test
    public void scrolledRemoveBeforeAnchor_preservesPreLayoutOffsetWithoutBogusDisappearances() {
        final Mounted mounted = mountTwoColumnGrid(20);
        mounted.mHost.scrollBy(0, 200);
        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(200L);
        final long id2 = mounted.mAdapter.idAt(2);
        final long id3 = mounted.mAdapter.idAt(3);
        final long id4 = mounted.mAdapter.idAt(4);
        final long id5 = mounted.mAdapter.idAt(5);
        final long id6 = mounted.mAdapter.idAt(6);
        final long id7 = mounted.mAdapter.idAt(7);
        final long id8 = mounted.mAdapter.idAt(8);
        final long id9 = mounted.mAdapter.idAt(9);
        mounted.mAnimator.clear();

        // Removing 2 items before the viewport shifts mAnchor from 4 -> 2 before preLayout runs.
        mounted.mAdapter.removeRange(0, 2);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);

        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(100L);
        assertNoMovementOrPhantomRecords(mounted.mAnimator, id4, id5, id6, id7);
        assertThat(mounted.mAnimator.findRecord(id2)).isNull();
        assertThat(mounted.mAnimator.findRecord(id3)).isNull();
        assertThat(mounted.mAnimator.findRecord(id8)).isNull();
        assertThat(mounted.mAnimator.findRecord(id9)).isNull();

        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertVisibleTileIds(mounted, 2, 4);
        assertGridCell(mounted.mLayout, 2, 0, 0);
        assertGridCell(mounted.mLayout, 3, 100, 0);
        assertGridCell(mounted.mLayout, 4, 0, 100);
        assertGridCell(mounted.mLayout, 5, 100, 100);
    }

    @Test
    public void scrolledMoveOutOfViewportAndChange_animatesEnteringTileFromPreLayoutBounds() {
        final Mounted mounted = mountSingleColumnList(15);
        mounted.mHost.scrollBy(0, 300);
        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(300L);
        final long offscreenAboveId = mounted.mAdapter.idAt(2);
        final long changedId = mounted.mAdapter.idAt(3);
        final long movedOutId = mounted.mAdapter.idAt(4);
        final long shiftedUpId = mounted.mAdapter.idAt(5);
        final long enteringId = mounted.mAdapter.idAt(6);
        mounted.mAnimator.clear();

        mounted.mAdapter.moveItem(4, 10);
        mounted.mAdapter.notifyItemChanged(3, "payload");
        layout(mounted.mHost, LIST_WIDTH, LIST_HEIGHT);

        final AnimationRecord entering = mounted.mAnimator.findRecord(enteringId);
        assertThat(entering).isNotNull();
        assertThat(entering.mKind).isEqualTo(AnimationKind.APPEARANCE);
        assertThat(entering.mHasPre).isTrue();
        assertThat(entering.mPreTop).isEqualTo(300);
        assertThat(entering.mPostTop).isEqualTo(200);

        final AnimationRecord shifted = mounted.mAnimator.findRecord(shiftedUpId);
        assertThat(shifted).isNotNull();
        assertThat(shifted.mKind).isEqualTo(AnimationKind.PERSISTENCE);
        assertThat(shifted.mPreTop).isEqualTo(200);
        assertThat(shifted.mPostTop).isEqualTo(100);

        final AnimationRecord movedOut = mounted.mAnimator.findRecord(movedOutId);
        assertThat(movedOut).isNotNull();
        assertThat(movedOut.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);
        assertThat(movedOut.mHasPost).isTrue();
        assertThat(movedOut.mPreTop).isEqualTo(100);
        assertThat(movedOut.mPostTop).isEqualTo(700);

        final AnimationRecord changed = mounted.mAnimator.findRecord(changedId);
        assertThat(changed).isNotNull();
        assertThat(changed.mKind).isEqualTo(AnimationKind.CHANGE);

        // Off-screen extra-space neighbor above viewport must not get a phantom disappearance.
        assertThat(mounted.mAnimator.findRecord(offscreenAboveId)).isNull();

        finishAnimations(mounted.mHost, LIST_WIDTH, LIST_HEIGHT);
        assertVisibleTileIds(mounted, 3, 3);
        assertThat(mounted.mLayout.findViewByPosition(3).getTop()).isEqualTo(0);
        assertThat(mounted.mLayout.findViewByPosition(4).getTop()).isEqualTo(100);
        assertThat(mounted.mLayout.findViewByPosition(5).getTop()).isEqualTo(200);
    }

    @Test
    public void simultaneousRemoveInsertMoveChangeBatch_finishesCleanlyWithExactBounds() {
        final Mounted mounted = mountTwoColumnGrid(16);
        mounted.mHost.scrollBy(0, 200);

        mounted.mAdapter.removeAt(1);
        mounted.mAdapter.insertAt(4, 800L);
        mounted.mAdapter.moveItem(6, 2);
        mounted.mAdapter.notifyItemChanged(5, "refresh");
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);

        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(mounted.mAnimator.isRunning()).isFalse();
        assertThat(mounted.mLayout.getChildCount()).isEqualTo(4);
        final int firstPosition = mounted.mLayout.getPosition(mounted.mLayout.getChildAt(0));
        assertVisibleTileIds(mounted, firstPosition, 4);
        assertGridCell(mounted.mLayout, firstPosition, 0, 0);
        assertGridCell(mounted.mLayout, firstPosition + 1, 100, 0);
        assertGridCell(mounted.mLayout, firstPosition + 2, 0, 100);
        assertGridCell(mounted.mLayout, firstPosition + 3, 100, 100);
    }

    @Test
    public void reverseLayoutStackFromEndAndLogicalRtl_runPredictiveAnimationsCleanly() {
        // 1. reverseLayout = true (vertical).
        final Mounted reversed = mountTwoColumnGrid(20, true, true, false, false);
        reversed.mHost.scrollBy(0, -200);
        assertThat(reversed.mLayout.getScrollOffsetPixels()).isEqualTo(-200L);
        assertThat(reversed.mLayout.supportsPredictiveItemAnimations()).isTrue();
        reversed.mAdapter.removeAt(5);
        layout(reversed.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(reversed.mAnimator.isRunning()).isTrue();
        finishAnimations(reversed.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(reversed.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(reversed, 4, 4);

        // 2. stackFromEnd = true (vertical).
        final Mounted stacked = mountTwoColumnGrid(20, true, false, true, false);
        assertThat(stacked.mLayout.getScrollOffsetPixels()).isEqualTo(800L);
        assertThat(stacked.mLayout.supportsPredictiveItemAnimations()).isTrue();
        final long tailId16 = stacked.mAdapter.idAt(16);
        final long tailId19 = stacked.mAdapter.idAt(19);
        stacked.mAnimator.clear();
        stacked.mAdapter.insertRangeAt(0, 910L, 911L);
        layout(stacked.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(stacked.mLayout.getScrollOffsetPixels()).isEqualTo(900L);
        assertNoMovementOrPhantomRecords(stacked.mAnimator, tailId16, tailId19);
        finishAnimations(stacked.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(stacked.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(stacked, 18, 4);

        // 3. useLogicalDirection = true in horizontal RTL.
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final Mounted rtl = mountTwoColumnGrid(20, false, false, false, true);
        rtl.mHost.scrollBy(-200, 0);
        assertThat(rtl.mLayout.getScrollOffsetPixels()).isEqualTo(-200L);
        assertThat(rtl.mLayout.supportsPredictiveItemAnimations()).isTrue();
        rtl.mAdapter.removeAt(5);
        rtl.mAdapter.insertAt(4, 920L);
        layout(rtl.mHost, GRID_SIZE, GRID_SIZE);
        finishAnimations(rtl.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(rtl.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(rtl, 4, 4);
    }

    @Test
    public void chapterStartsChangeAndEmptyTransitions_guardSupportsPredictiveItemAnimations() {
        final Mounted mounted = mountTwoColumnGrid(12);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();

        // Changing chapter starts invalidates mLayoutVersion vs mRequestedVersion immediately.
        mounted.mLayout.setPatternChapterStarts(3);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isFalse();

        mounted.mAdapter.removeAt(0);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);
        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();

        // Removing all items from a populated list still supports predictive removal animations.
        mounted.mAnimator.clear();
        final long visible0 = mounted.mAdapter.idAt(0);
        mounted.mAdapter.removeRange(0, mounted.mAdapter.getItemCount());
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(mounted.mAnimator.findRecord(visible0)).isNotNull();
        assertThat(mounted.mAnimator.findRecord(visible0).mKind)
                .isEqualTo(AnimationKind.DISAPPEARANCE);

        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        // After committing an empty layout (mPixels == null), predictive animations stay off.
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isFalse();

        // Populating from empty stays at the top and re-enables predictive animations after layout.
        // With chapter start 3 on a 2-column 200x200 grid, row 0 has (0, 1) and row 1 has (2).
        mounted.mAdapter.insertRangeAt(0, 1L, 2L, 3L, 4L, 5L, 6L);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);
        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();
        assertThat(mounted.mLayout.getScrollOffsetPixels()).isZero();
        assertVisibleTileIds(mounted, 0, 3);
        assertThat(mounted.mLayout.findViewByPosition(3)).isNull();
    }

    @Test
    public void offScreenPreLayoutExtraSpaceScrap_isSkippedInLayoutDisappearingScrap() {
        final Mounted mounted = mountTwoColumnGrid(16);
        mounted.mHost.scrollBy(0, 200);
        final long offScreenAbove2 = mounted.mAdapter.idAt(2);
        final long offScreenAbove3 = mounted.mAdapter.idAt(3);
        final long removed5 = mounted.mAdapter.idAt(5);
        final long entering8 = mounted.mAdapter.idAt(8);
        final long offScreenBelow9 = mounted.mAdapter.idAt(9);
        mounted.mAnimator.clear();

        // Removing item 5 adds extra preLayout space both above (2, 3) and below (8, 9).
        mounted.mAdapter.removeAt(5);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);

        final AnimationRecord entering = mounted.mAnimator.findRecord(entering8);
        assertThat(entering).isNotNull();
        assertThat(entering.mKind).isEqualTo(AnimationKind.APPEARANCE);
        assertThat(entering.mHasPre).isTrue();
        assertThat(entering.mPreTop).isEqualTo(200);
        assertThat(entering.mPostTop).isEqualTo(100);

        final AnimationRecord removed = mounted.mAnimator.findRecord(removed5);
        assertThat(removed).isNotNull();
        assertThat(removed.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);

        // Off-screen extra-space scrap views must NOT receive phantom disappearance animations.
        assertThat(mounted.mAnimator.findRecord(offScreenAbove2)).isNull();
        assertThat(mounted.mAnimator.findRecord(offScreenAbove3)).isNull();
        assertThat(mounted.mAnimator.findRecord(offScreenBelow9)).isNull();

        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);
        assertThat(mounted.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(mounted, 4, 4);
    }

    @Test
    public void recyclerItemAccessibility_handlesNullAccessibilityManagerSafely() {
        final Context noAccessibility =
                new ContextWrapper(mActivity) {
                    @Override
                    public Object getSystemService(final String name) {
                        if (Context.ACCESSIBILITY_SERVICE.equals(name)) {
                            return null;
                        }
                        return super.getSystemService(name);
                    }
                };
        final RecyclerView host = new RecyclerView(noAccessibility);
        final PatternLayoutManager layout = twoColumnManager(true);
        final StableTileAdapter adapter = new StableTileAdapter(12);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        mRoot.removeAllViews();
        mRoot.addView(host, new FrameLayout.LayoutParams(GRID_SIZE, GRID_SIZE));
        layout(host, GRID_SIZE, GRID_SIZE);

        assertThat(layout.getChildCount()).isEqualTo(4);
        host.scrollBy(0, 100);
        assertThat(layout.getScrollOffsetPixels()).isEqualTo(100L);
        mRoot.removeView(host);
    }

    @Test
    public void
            recyclerItemAccessibility_neverRebindsDuringPreLayoutWithShrinkingAdapterAndTalkBack() {
        final AccessibilityManager service = mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(service).setEnabled(false);

        final Mounted mounted = mountTwoColumnGrid(10);
        mounted.mHost.scrollBy(0, 200);
        assertThat(mounted.mLayout.findViewByPosition(4)).isNotNull();

        // Enable TalkBack and shrink the adapter below the scrolled preLayout positions before
        // layout runs. preLayout must never call bindViewToPosition on removed/out-of-range slots.
        shadowOf(service).setEnabled(true);
        mounted.mAdapter.removeRange(4, 6);
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);
        finishAnimations(mounted.mHost, GRID_SIZE, GRID_SIZE);

        assertThat(mounted.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(mounted, 0, 4);
        assertThat(
                        mounted.mLayout
                                .findViewByPosition(0)
                                .createAccessibilityNodeInfo()
                                .getCollectionItemInfo())
                .isNotNull();
    }

    @Test
    public void recyclerItemAccessibility_customDelegateAfterBindDoesNotTriggerRedundantRebind() {
        final AccessibilityManager service = mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(service).setEnabled(true);

        final Mounted mounted = mountTwoColumnGrid(12);
        final int bindsAfterInitialLayout = mounted.mAdapter.mBindCount;
        final View firstTile = mounted.mLayout.findViewByPosition(0);
        assertThat(firstTile).isNotNull();

        final AccessibilityDelegateCompat customDelegate = new AccessibilityDelegateCompat();
        ViewCompat.setAccessibilityDelegate(firstTile, customDelegate);

        mounted.mHost.requestLayout();
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);
        mounted.mHost.requestLayout();
        layout(mounted.mHost, GRID_SIZE, GRID_SIZE);

        assertThat(mounted.mAdapter.mBindCount).isEqualTo(bindsAfterInitialLayout);
        assertThat(ViewCompat.getAccessibilityDelegate(firstTile)).isSameAs(customDelegate);
    }

    @Test
    public void patternScrollRequest_withPatternSnapHelper_reportsCompletedOnSnappedLanding() {
        final Mounted mounted = mountTwoColumnGrid(40);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mounted.mHost);

        final List<ScrollCompletion.Outcome> outcomes = new ArrayList<>();
        assertThat(mounted.mLayout.smoothScrollToPosition(21, new OutcomeCollector(outcomes)))
                .isTrue();
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);

        assertThat(outcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);
        assertThat(mounted.mHost.getScrollState()).isEqualTo(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(1000L);
        assertThat(mounted.mLayout.findViewByPosition(21)).isNotNull();
        assertThat(mounted.mLayout.findViewByPosition(21).getTop()).isZero();

        // Target already in viewport but off the leading snap edge still snaps and completes.
        outcomes.clear();
        assertThat(mounted.mLayout.smoothScrollToPosition(23, new OutcomeCollector(outcomes)))
                .isTrue();
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(outcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);
        assertThat(mounted.mLayout.getScrollOffsetPixels()).isEqualTo(1100L);
        assertThat(mounted.mLayout.findViewByPosition(23).getTop()).isZero();

        // Explicit interruption still reports INTERRUPTED even with PatternSnapHelper attached.
        outcomes.clear();
        assertThat(mounted.mLayout.smoothScrollToPosition(39, new OutcomeCollector(outcomes)))
                .isTrue();
        mounted.mHost.stopScroll();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertThat(outcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);
    }

    @Test
    public void patternSnapHelper_ignoresOffScreenPinnedHeaderAndTargetsNearestBodyGroup() {
        mRoot.removeAllViews();
        final RecyclerView host = new RecyclerView(mActivity);
        final PatternLayoutManager layout = twoColumnManager(true);
        layout.setSectionLayoutLookup(
                new FixedSectionLookup(SectionLayout.grid(2).withPinnedHeader(180)));
        final StableTileAdapter adapter = new StableTileAdapter(20);
        host.setItemAnimator(null);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        mRoot.addView(host, new FrameLayout.LayoutParams(GRID_SIZE, 240));
        layout(host, GRID_SIZE, 240);

        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(host);

        // At mOffset == 0, the pinned header's natural origin is on-screen so it is the snap view.
        final View atOrigin = snap.findSnapView(layout);
        assertThat(atOrigin).isNotNull();
        assertThat(layout.getPosition(atOrigin)).isZero();

        // Scroll 40 px past the 180 px tall header's natural origin: header delta is 40 px while
        // body group 1 (at y = 180) is 140 px away, yet the pinned header must not hijack snapping.
        host.scrollBy(0, 40);
        final View afterOriginOffScreen = snap.findSnapView(layout);
        assertThat(afterOriginOffScreen).isNotNull();
        assertThat(layout.getPosition(afterOriginOffScreen)).isEqualTo(1);

        // Deeper inside the section, the nearest body group (group 2 at 280) is selected.
        host.scrollBy(0, 260);
        final View deepBody = snap.findSnapView(layout);
        assertThat(deepBody).isNotNull();
        assertThat(layout.getPosition(deepBody)).isEqualTo(3);
    }

    private Mounted mountTwoColumnGrid(final int count) {
        return mountTwoColumnGrid(count, true, false, false, false);
    }

    private Mounted mountTwoColumnGrid(
            final int count,
            final boolean vertical,
            final boolean reverseLayout,
            final boolean stackFromEnd,
            final boolean rtlLogical) {
        final PatternLayoutManager layout = twoColumnManager(vertical);
        if (reverseLayout) {
            layout.setReverseLayout(true);
        }
        if (stackFromEnd) {
            layout.setStackFromEnd(true);
        }
        if (rtlLogical) {
            layout.setUseLogicalDirection(true);
        }
        return mount(layout, count, GRID_SIZE, GRID_SIZE, rtlLogical);
    }

    private Mounted mountSingleColumnList(final int count) {
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final PatternLayoutManager layout =
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group));
        return mount(layout, count, LIST_WIDTH, LIST_HEIGHT, false);
    }

    private static PatternLayoutManager twoColumnManager(final boolean vertical) {
        final List<GridPatternItemDefinition> items = new ArrayList<>();
        items.add(new GridPatternItemDefinition(0, 0, 1, 1));
        items.add(new GridPatternItemDefinition(vertical ? 0 : 1, vertical ? 1 : 0, 1, 1));
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(vertical, items);
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                0,
                1f,
                Collections.singletonList(group));
    }

    private Mounted mount(
            final PatternLayoutManager layout,
            final int count,
            final int width,
            final int height,
            final boolean rtl) {
        mRoot.removeAllViews();
        final RecyclerView host = new RecyclerView(mActivity);
        if (rtl) {
            host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        }
        final RecordingDefaultItemAnimator animator = new RecordingDefaultItemAnimator();
        final StableTileAdapter adapter = new StableTileAdapter(count);
        host.setItemAnimator(animator);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        mRoot.addView(host, new FrameLayout.LayoutParams(width, height));
        layout(host, width, height);
        return new Mounted(host, layout, adapter, animator);
    }

    private static void layout(final RecyclerView host, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        host.measure(widthSpec, heightSpec);
        host.layout(0, 0, width, height);
    }

    private static void finishAnimations(
            final RecyclerView host, final int width, final int height) {
        final RecyclerView.ItemAnimator animator = host.getItemAnimator();
        if (animator != null) {
            animator.endAnimations();
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        layout(host, width, height);
    }

    private static void assertNoMovementOrPhantomRecords(
            final RecordingDefaultItemAnimator animator, final long... itemIds) {
        for (final long itemId : itemIds) {
            final AnimationRecord record = animator.findRecord(itemId);
            if (record != null) {
                assertThat(record.mKind).isEqualTo(AnimationKind.PERSISTENCE);
                assertThat(record.mPreLeft).isEqualTo(record.mPostLeft);
                assertThat(record.mPreTop).isEqualTo(record.mPostTop);
            }
        }
    }

    private static void assertVisibleTileIds(
            final Mounted mounted, final int startPosition, final int count) {
        for (int offset = 0; offset < count; offset++) {
            final int position = startPosition + offset;
            final View tile = mounted.mLayout.findViewByPosition(position);
            assertThat(tile).isNotNull();
            final RecyclerView.ViewHolder holder = mounted.mHost.getChildViewHolder(tile);
            assertThat(holder.getItemId()).isEqualTo(mounted.mAdapter.idAt(position));
        }
    }

    private static void assertGridCell(
            final PatternLayoutManager layout, final int position, final int left, final int top) {
        final View tile = layout.findViewByPosition(position);
        assertThat(tile).isNotNull();
        assertThat(tile.getLeft()).isEqualTo(left);
        assertThat(tile.getTop()).isEqualTo(top);
    }

    private enum AnimationKind {
        APPEARANCE,
        DISAPPEARANCE,
        PERSISTENCE,
        CHANGE
    }

    private static final class Mounted {
        private final RecyclerView mHost;
        private final PatternLayoutManager mLayout;
        private final StableTileAdapter mAdapter;
        private final RecordingDefaultItemAnimator mAnimator;

        private Mounted(
                final RecyclerView host,
                final PatternLayoutManager layout,
                final StableTileAdapter adapter,
                final RecordingDefaultItemAnimator animator) {
            mHost = host;
            mLayout = layout;
            mAdapter = adapter;
            mAnimator = animator;
        }
    }

    private static final class AnimationRecord {
        private final long mItemId;
        private final AnimationKind mKind;
        private final boolean mHasPre;
        private final int mPreLeft;
        private final int mPreTop;
        private final boolean mHasPost;
        private final int mPostLeft;
        private final int mPostTop;

        private AnimationRecord(
                final long itemId,
                final AnimationKind kind,
                @Nullable final RecyclerView.ItemAnimator.ItemHolderInfo pre,
                @Nullable final RecyclerView.ItemAnimator.ItemHolderInfo post) {
            mItemId = itemId;
            mKind = kind;
            mHasPre = pre != null;
            mPreLeft = pre != null ? pre.left : 0;
            mPreTop = pre != null ? pre.top : 0;
            mHasPost = post != null;
            mPostLeft = post != null ? post.left : 0;
            mPostTop = post != null ? post.top : 0;
        }
    }

    private static final class RecordingDefaultItemAnimator extends DefaultItemAnimator {
        private final List<AnimationRecord> mRecords = new ArrayList<>();

        private void clear() {
            mRecords.clear();
        }

        private AnimationRecord findRecord(final long itemId) {
            for (int index = mRecords.size() - 1; index >= 0; index--) {
                final AnimationRecord record = mRecords.get(index);
                if (record.mItemId == itemId) {
                    return record;
                }
            }
            return null;
        }

        @Override
        public boolean animateDisappearance(
                @NonNull final RecyclerView.ViewHolder viewHolder,
                @NonNull final ItemHolderInfo preLayoutInfo,
                @Nullable final ItemHolderInfo postLayoutInfo) {
            mRecords.add(
                    new AnimationRecord(
                            viewHolder.getItemId(),
                            AnimationKind.DISAPPEARANCE,
                            preLayoutInfo,
                            postLayoutInfo));
            return super.animateDisappearance(viewHolder, preLayoutInfo, postLayoutInfo);
        }

        @Override
        public boolean animateAppearance(
                @NonNull final RecyclerView.ViewHolder viewHolder,
                @Nullable final ItemHolderInfo preLayoutInfo,
                @NonNull final ItemHolderInfo postLayoutInfo) {
            mRecords.add(
                    new AnimationRecord(
                            viewHolder.getItemId(),
                            AnimationKind.APPEARANCE,
                            preLayoutInfo,
                            postLayoutInfo));
            return super.animateAppearance(viewHolder, preLayoutInfo, postLayoutInfo);
        }

        @Override
        public boolean animatePersistence(
                @NonNull final RecyclerView.ViewHolder viewHolder,
                @NonNull final ItemHolderInfo preInfo,
                @NonNull final ItemHolderInfo postInfo) {
            mRecords.add(
                    new AnimationRecord(
                            viewHolder.getItemId(), AnimationKind.PERSISTENCE, preInfo, postInfo));
            return super.animatePersistence(viewHolder, preInfo, postInfo);
        }

        @Override
        public boolean animateChange(
                @NonNull final RecyclerView.ViewHolder oldHolder,
                @NonNull final RecyclerView.ViewHolder newHolder,
                @NonNull final ItemHolderInfo preInfo,
                @NonNull final ItemHolderInfo postInfo) {
            mRecords.add(
                    new AnimationRecord(
                            newHolder.getItemId(), AnimationKind.CHANGE, preInfo, postInfo));
            return super.animateChange(oldHolder, newHolder, preInfo, postInfo);
        }
    }

    private static final class OutcomeCollector implements ScrollCompletion {
        private final List<Outcome> mOutcomes;

        private OutcomeCollector(final List<Outcome> outcomes) {
            mOutcomes = outcomes;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mOutcomes.add(outcome);
        }
    }

    private static final class FixedSectionLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final SectionLayout mLayout;

        private FixedSectionLookup(final SectionLayout layout) {
            mLayout = layout;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return mLayout;
        }
    }

    private static final class TileHolder extends RecyclerView.ViewHolder {
        private TileHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class StableTileAdapter extends RecyclerView.Adapter<TileHolder> {
        private final List<Long> mIds = new ArrayList<>();
        private int mBindCount;

        private StableTileAdapter(final int count) {
            setHasStableIds(true);
            for (int index = 0; index < count; index++) {
                mIds.add(100L + index);
            }
        }

        private long idAt(final int position) {
            return mIds.get(position);
        }

        private void removeAt(final int position) {
            mIds.remove(position);
            notifyItemRemoved(position);
        }

        private void removeRange(final int start, final int count) {
            for (int index = 0; index < count; index++) {
                mIds.remove(start);
            }
            notifyItemRangeRemoved(start, count);
        }

        private void insertAt(final int position, final long id) {
            mIds.add(position, id);
            notifyItemInserted(position);
        }

        private void insertRangeAt(final int position, final long... ids) {
            for (int index = ids.length - 1; index >= 0; index--) {
                mIds.add(position, ids[index]);
            }
            notifyItemRangeInserted(position, ids.length);
        }

        private void moveItem(final int fromPosition, final int toPosition) {
            final Long moved = mIds.remove(fromPosition);
            mIds.add(toPosition, moved);
            notifyItemMoved(fromPosition, toPosition);
        }

        @NonNull
        @Override
        public TileHolder onCreateViewHolder(@NonNull final ViewGroup parent, final int viewType) {
            return new TileHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(@NonNull final TileHolder holder, final int position) {
            mBindCount++;
        }

        @Override
        public int getItemCount() {
            return mIds.size();
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }
    }
}
