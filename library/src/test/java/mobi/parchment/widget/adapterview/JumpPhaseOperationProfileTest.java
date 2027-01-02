// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileAdapter;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileCard;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileGridPatternView;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class JumpPhaseOperationProfileTest {

    private static final int FAR = 900;
    private static final int NEAR = 60;
    private static final int JUMP_COUNT = 16;
    private static final int WARMUP_STEPS = 12;
    private static final int WARMUP_STEP_PX = 8;
    private static final int CACHE_SIZE = 2;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void styledCarousel_setSelectionPhase_defersTeardownAndInvalidatesToOnLayout() {
        final ProfileGridPatternView carousel = createWarmedCarousel();
        final OperationCounters counters = carousel.mCounters;
        counters.reset();

        carousel.setSelection(FAR);

        assertThat(carousel.getSelectedItemPosition()).isEqualTo(FAR);
        assertThat(counters.mRemoveViewInLayouts).isZero();
        assertThat(counters.mChildDetachedFromWindow).isZero();
        assertThat(counters.mInvalidates).isZero();
        assertThat(counters.mBinds).isZero();
        assertThat(counters.mCreates).isZero();
        assertThat(counters.mChildMeasures).isZero();
        assertThat(counters.mRequestLayouts).isOne();

        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);

        assertThat(counters.mInvalidates).isLessThanOrEqualTo(1);
        assertCarouselPageGeometry(carousel, FAR);
    }

    @Test
    public void styledCarousel_sixteenAlternatingJumps_minimizesInvalidatesBindsAndCreates() {
        final ProfileGridPatternView carousel = createWarmedCarousel();
        final OperationCounters counters = carousel.mCounters;
        counters.reset();

        int setSelectionRemovals = 0;
        int setSelectionDetaches = 0;
        int setSelectionInvalidates = 0;
        int steadyJumpMeasures = 0;

        for (int step = 0; step < JUMP_COUNT; step++) {
            final int target = step % 2 == 0 ? FAR : NEAR;
            final int removalsBefore = counters.mRemoveViewInLayouts;
            final int detachesBefore = counters.mChildDetachedFromWindow;
            final int invalidatesBefore = counters.mInvalidates;
            final int measuresBefore = counters.mChildMeasures;

            carousel.setSelection(target);

            setSelectionRemovals += counters.mRemoveViewInLayouts - removalsBefore;
            setSelectionDetaches += counters.mChildDetachedFromWindow - detachesBefore;
            setSelectionInvalidates += counters.mInvalidates - invalidatesBefore;

            ProfileViews.layoutExact(
                    carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);
            if (step > 0) {
                steadyJumpMeasures += counters.mChildMeasures - measuresBefore;
            }
            assertCarouselPageGeometry(carousel, target);
            assertThat(carousel.getSelectedItemPosition()).isEqualTo(target);
        }

        assertThat(setSelectionRemovals).isZero();
        assertThat(setSelectionDetaches).isZero();
        assertThat(setSelectionInvalidates).isZero();
        assertThat(counters.mInvalidates).isLessThanOrEqualTo(JUMP_COUNT);
        assertThat(counters.mBinds).isEqualTo(20);
        assertThat(counters.mCreates).isZero();
        assertThat(counters.mChildMeasures).isLessThanOrEqualTo(1);
        assertThat(steadyJumpMeasures).isZero();
    }

    @Test
    public void horizontalList_onScreenAndStartSnap_skipsUnusedRedrawProbeAndInvalidatesOnce() {
        assertHorizontalListJumps(R.layout.profile_horizontal_list);
        assertHorizontalListJumps(R.layout.profile_horizontal_start_list);
    }

    private void assertHorizontalListJumps(final int layoutResId) {
        final ProfileListView list = createList(layoutResId);
        final OperationCounters counters = list.mCounters;

        list.setSelection(FAR);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        list.setSelection(NEAR);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        counters.reset();

        int setSelectionRemovals = 0;
        int setSelectionDetaches = 0;
        int setSelectionInvalidates = 0;
        int setSelectionBinds = 0;

        for (int step = 0; step < JUMP_COUNT; step++) {
            final int target = step % 2 == 0 ? FAR : NEAR;
            final int removalsBefore = counters.mRemoveViewInLayouts;
            final int detachesBefore = counters.mChildDetachedFromWindow;
            final int invalidatesBefore = counters.mInvalidates;
            final int bindsBefore = counters.mBinds;

            list.setSelection(target);

            setSelectionRemovals += counters.mRemoveViewInLayouts - removalsBefore;
            setSelectionDetaches += counters.mChildDetachedFromWindow - detachesBefore;
            setSelectionInvalidates += counters.mInvalidates - invalidatesBefore;
            setSelectionBinds += counters.mBinds - bindsBefore;

            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
            assertListWindowGeometry(list, target);
            assertThat(list.getSelectedItemPosition()).isEqualTo(target);
        }

        assertThat(setSelectionRemovals).isZero();
        assertThat(setSelectionDetaches).isZero();
        assertThat(setSelectionInvalidates).isZero();
        assertThat(setSelectionBinds).isZero();
        assertThat(counters.mInvalidates).isLessThanOrEqualTo(JUMP_COUNT);
        assertThat(counters.mCreates).isZero();
        assertThat(counters.mChildMeasures).isZero();
        mRoot.removeView(list);
    }

    @Test
    public void horizontalList_centerSnap_defersProbeToOnLayoutAndCentersTarget() {
        final ProfileListView list = createList(R.layout.profile_horizontal_center_list);
        final OperationCounters counters = list.mCounters;
        counters.reset();

        list.setSelection(FAR);
        assertThat(counters.mRemoveViewInLayouts).isZero();
        assertThat(counters.mChildDetachedFromWindow).isZero();
        assertThat(counters.mInvalidates).isZero();
        assertThat(counters.mBinds).isZero();

        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        final View targetView = list.mLayoutManager.getViewForPosition(FAR);
        final int expectedCenterLeft = (ProfileViews.LIST_WIDTH - ProfileViews.LIST_CARD_WIDTH) / 2;
        assertThat(targetView).isNotNull();
        assertThat(targetView.getLeft()).isEqualTo(expectedCenterLeft);
        assertThat(counters.mInvalidates).isLessThanOrEqualTo(1);
    }

    @Test
    public void sameWindowJump_reattachesWithoutDetachingFromWindowOrRebinding() {
        final ProfileGridPatternView carousel = createWarmedCarousel();
        carousel.setSelection(NEAR);
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);
        final View hero = carousel.mLayoutManager.getViewForPosition(NEAR);
        assertThat(hero.requestFocus()).isTrue();
        final OperationCounters carouselCounters = carousel.mCounters;
        carouselCounters.reset();

        carousel.setSelection(NEAR);
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);

        assertThat(carouselCounters.mChildDetachedFromWindow).isZero();
        assertThat(carouselCounters.mChildAttachedToWindow).isZero();
        assertThat(carouselCounters.mBinds).isZero();
        assertThat(carouselCounters.mRowUnbounds).isZero();
        assertThat(carouselCounters.mDetachViewFromParents).isEqualTo(3);
        assertThat(carouselCounters.mAttachViewToParents).isEqualTo(3);
        assertThat(carouselCounters.mRemoveDetachedViews).isZero();
        assertThat(carousel.mLayoutManager.getViewForPosition(NEAR)).isSameAs(hero);
        assertThat(hero.isAttachedToWindow()).isTrue();
        assertThat(hero.hasFocus()).isTrue();
        assertCarouselPageGeometry(carousel, NEAR);

        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        final View firstRow = list.mLayoutManager.getViewForPosition(0);
        final OperationCounters listCounters = list.mCounters;
        listCounters.reset();

        list.setSelection(0);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertThat(listCounters.mChildDetachedFromWindow).isZero();
        assertThat(listCounters.mChildAttachedToWindow).isZero();
        assertThat(listCounters.mBinds).isZero();
        assertThat(listCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mLayoutManager.getViewForPosition(0)).isSameAs(firstRow);
        assertThat(firstRow.isAttachedToWindow()).isTrue();
        assertListWindowGeometry(list, 0);
    }

    @Test
    public void partialOverlapJump_detachesUnattachedSurvivorsWithoutLeakingAttachInfo() {
        final ProfileListView onScreenList = createList(R.layout.profile_horizontal_list);
        final ProfileCard row0 = (ProfileCard) onScreenList.mLayoutManager.getViewForPosition(0);
        final ProfileCard row1 = (ProfileCard) onScreenList.mLayoutManager.getViewForPosition(1);
        final ProfileCard row2 = (ProfileCard) onScreenList.mLayoutManager.getViewForPosition(2);
        final ProfileCard row7 = (ProfileCard) onScreenList.mLayoutManager.getViewForPosition(7);
        final OperationCounters onScreenCounters = onScreenList.mCounters;
        onScreenCounters.reset();

        onScreenList.setSelection(2);
        ProfileViews.layoutExact(onScreenList, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertThat(onScreenList.mLayoutManager.getViewForPosition(2)).isSameAs(row2);
        assertThat(onScreenList.mLayoutManager.getViewForPosition(7)).isSameAs(row7);
        assertThat(row2.mDetaches).isZero();
        assertThat(row7.mDetaches).isZero();
        assertThat(row2.isAttachedToWindow()).isTrue();
        assertThat(row7.isAttachedToWindow()).isTrue();
        assertThat(row0.mDetaches).isOne();
        assertThat(row1.mDetaches).isOne();
        assertThat(onScreenCounters.mCreates).isZero();
        assertThat(onScreenCounters.mBinds).isEqualTo(2);
        assertListWindowGeometry(onScreenList, 2);
        mRoot.removeView(onScreenList);

        final ProfileListView centerList = createList(R.layout.profile_horizontal_center_list);
        centerList.setSelection(10);
        ProfileViews.layoutExact(centerList, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        final ProfileCard leftOut0 = (ProfileCard) centerList.mLayoutManager.getViewForPosition(6);
        final ProfileCard leftOut1 = (ProfileCard) centerList.mLayoutManager.getViewForPosition(7);
        final ProfileCard retained = (ProfileCard) centerList.mLayoutManager.getViewForPosition(10);
        assertThat(leftOut0).isNotNull();
        assertThat(leftOut1).isNotNull();
        assertThat(retained).isNotNull();
        final OperationCounters centerCounters = centerList.mCounters;
        centerCounters.reset();

        centerList.setSelection(12);
        ProfileViews.layoutExact(centerList, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertThat(centerList.mLayoutManager.getViewForPosition(10)).isSameAs(retained);
        assertThat(retained.mDetaches).isZero();
        assertThat(retained.isAttachedToWindow()).isTrue();
        assertThat(centerCounters.mRemoveDetachedViews).isZero();
        assertThat(centerCounters.mRemoveViewInLayouts).isGreaterThanOrEqualTo(2);
        assertThat(leftOut0.getParent()).isNull();
        assertThat(leftOut1.getParent()).isNull();
        assertThat(leftOut0.isAttachedToWindow()).isFalse();
        assertThat(leftOut1.isAttachedToWindow()).isFalse();
        assertThat(leftOut0.mDetaches).isOne();
        assertThat(leftOut1.mDetaches).isOne();
    }

    @Test
    public void scrollToPositionWithOffset_retainsJumpCacheAndSkipsOverlapDetaches() {
        final ProfileGridPatternView carousel = createWarmedCarousel();
        final OperationCounters counters = carousel.mCounters;
        counters.reset();

        for (int step = 0; step < JUMP_COUNT; step++) {
            final int target = step % 2 == 0 ? FAR : NEAR;
            carousel.scrollToPositionWithOffset(target, 0);
            ProfileViews.layoutExact(
                    carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);
            assertCarouselPageGeometry(carousel, target);
        }

        assertThat(counters.mBinds).isEqualTo(20);
        assertThat(counters.mCreates).isZero();

        counters.reset();
        carousel.scrollToPositionWithOffset(NEAR, 0);
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);

        assertThat(counters.mChildDetachedFromWindow).isZero();
        assertThat(counters.mBinds).isZero();
    }

    @Test
    public void backToBackSetSelectionBeforeLayout_landsOnLatestTargetWithoutEarlyTeardown() {
        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        final OperationCounters counters = list.mCounters;
        counters.reset();

        list.setSelection(NEAR);
        list.setSelection(FAR);
        assertThat(list.getSelectedItemPosition()).isEqualTo(FAR);
        assertThat(counters.mRemoveViewInLayouts).isZero();
        assertThat(counters.mInvalidates).isZero();

        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        assertListWindowGeometry(list, FAR);
    }

    @Test
    public void setSelectionBeforeSaveInstanceState_persistsSelectedTarget() {
        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        list.setSelection(NEAR);
        final Parcelable saved = roundTripParcelable(list.onSaveInstanceState());

        final ProfileListView restored = createList(R.layout.profile_horizontal_list);
        restored.onRestoreInstanceState(saved);
        ProfileViews.layoutExact(restored, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertListWindowGeometry(restored, NEAR);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(NEAR);
    }

    @Test
    public void setSelectionFollowedByNotifyDataSetChanged_rebindsFreshly() {
        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        final ProfileAdapter adapter = (ProfileAdapter) list.getAdapter();
        adapter.setStableIds(false);

        list.setSelection(FAR);
        adapter.incrementRevision();
        adapter.notifyDataSetChanged();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        final View refreshed = list.mLayoutManager.getViewForPosition(FAR);
        assertThat(refreshed).isNotNull();
        assertThat(refreshed.getContentDescription().toString()).isEqualTo(adapter.label(FAR));
    }

    @Test
    public void setSelectionFollowedBySetAdapter_appliesTargetToReplacementAndClearsOnNull() {
        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        list.setSelection(NEAR);
        final ProfileAdapter replacement =
                new ProfileAdapter(
                        list.mCounters,
                        false,
                        ProfileViews.LIST_CARD_WIDTH,
                        ProfileViews.LIST_HEIGHT);
        replacement.incrementRevision();

        list.setAdapter(replacement);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertListWindowGeometry(list, NEAR);
        final View replacedTarget = list.mLayoutManager.getViewForPosition(NEAR);
        assertThat(replacedTarget).isNotNull();
        assertThat(replacedTarget.getContentDescription().toString())
                .isEqualTo(replacement.label(NEAR));

        list.setSelection(FAR);
        list.setAdapter(null);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void setSelectionFollowedBySmoothScrollBeforeLayout_cancelsPendingJump() {
        final ProfileListView list = createList(R.layout.profile_horizontal_start_list);
        final RecordingCompletion completion = new RecordingCompletion();

        list.setSelection(FAR);
        final boolean accepted = list.smoothScrollToPosition(0, completion);
        assertThat(accepted).isTrue();

        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(completion.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);
    }

    @Test
    public void setSelectionFollowedBySeekStableItemBeforeLayout_cancelsPendingJump() {
        final ProfileListView list = createList(R.layout.profile_horizontal_start_list);
        final RecordingCompletion completion = new RecordingCompletion();

        list.setSelection(FAR);
        final boolean accepted =
                list.smoothScrollToItemId(0L, new SnapAlignment(0.0, 0.0), completion);
        assertThat(accepted).isTrue();

        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(completion.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);
    }

    @Test
    public void setSelectionFollowedByOnscreenTapBeforeLayout_doesNotKillTapSnapAnimation() {
        final ProfileListView list = createList(R.layout.profile_horizontal_center_list);
        list.setSelection(10);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        final View row12 = list.mLayoutManager.getViewForPosition(12);
        assertThat(row12).isNotNull();
        final int expectedCenterLeft = (ProfileViews.LIST_WIDTH - ProfileViews.LIST_CARD_WIDTH) / 2;
        assertThat(row12.getLeft()).isGreaterThan(expectedCenterLeft);

        list.setSelection(FAR);
        dispatchTap(list, (row12.getLeft() + row12.getRight()) / 2f, row12.getHeight() / 2f);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        for (int frame = 0; frame < 40; frame++) {
            SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 16L);
            list.runAnimationFrame();
        }

        final View settledRow12 = list.mLayoutManager.getViewForPosition(12);
        assertThat(settledRow12).isNotNull();
        assertThat(settledRow12.getLeft()).isEqualTo(expectedCenterLeft);
    }

    @Test
    public void setSelectionWhenSnapToPositionDisabled_clearsPendingJump() {
        final ProfileListView list = new ProfileListView(mActivity);
        final ProfileAdapter adapter =
                new ProfileAdapter(
                        list.mCounters,
                        false,
                        ProfileViews.LIST_CARD_WIDTH,
                        ProfileViews.LIST_HEIGHT);
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        list.setSnapAlignment(new SnapAlignment(0.0, 0.0));
        list.setSelection(FAR);
        list.setSnapAlignment(null);
        list.setSelection(1);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.getSelectedItemPosition()).isOne();
    }

    @Test
    public void setSelectionFollowedByNonStructuralViewTypeChange_stillJumpsToTarget() {
        final ProfileListView list =
                (ProfileListView) View.inflate(mActivity, R.layout.profile_horizontal_list, null);
        final RetypingAdapter adapter = new RetypingAdapter();
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        list.setSelection(FAR);
        adapter.mChangedPosition = 0;
        adapter.notifyItemRangeChanged(0, 1, null);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertListWindowGeometry(list, FAR);
        assertThat(list.getSelectedItemPosition()).isEqualTo(FAR);
    }

    @Test
    public void wrapContentBreadthList_setSelectionGrowsAndShrinksToIncomingWindowBreadth() {
        assertWrapContentBreadthJump(View.MeasureSpec.AT_MOST);
        assertWrapContentBreadthJump(View.MeasureSpec.UNSPECIFIED);
    }

    private void assertWrapContentBreadthJump(final int heightMode) {
        final ProfileListView list =
                (ProfileListView) View.inflate(mActivity, R.layout.profile_horizontal_list, null);
        final VariableBreadthAdapter adapter = new VariableBreadthAdapter(50, 200, 100);
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(
                        ProfileViews.LIST_WIDTH, ViewGroup.LayoutParams.WRAP_CONTENT));
        shadowOf(Looper.getMainLooper()).idle();

        final int widthSpec =
                View.MeasureSpec.makeMeasureSpec(ProfileViews.LIST_WIDTH, View.MeasureSpec.EXACTLY);
        final int heightSpec =
                View.MeasureSpec.makeMeasureSpec(
                        heightMode == View.MeasureSpec.AT_MOST ? 400 : 0, heightMode);

        measureAndLayout(list, widthSpec, heightSpec);
        assertThat(list.getMeasuredHeight()).isEqualTo(50);

        list.setSelection(100);
        measureAndLayout(list, widthSpec, heightSpec);
        assertThat(list.getMeasuredHeight()).isEqualTo(200);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(100);

        list.setSelection(0);
        measureAndLayout(list, widthSpec, heightSpec);
        assertThat(list.getMeasuredHeight()).isEqualTo(50);
        assertThat(list.getFirstVisiblePosition()).isZero();

        mRoot.removeView(list);
    }

    @Test
    public void setSelectionFollowedByResizedMeasureAndCancel_remeasuresRetainedChildren() {
        final ProfileListView list =
                (ProfileListView) View.inflate(mActivity, R.layout.profile_horizontal_list, null);
        final ProfileAdapter adapter =
                new ProfileAdapter(
                        list.mCounters,
                        false,
                        ProfileViews.LIST_CARD_WIDTH,
                        ViewGroup.LayoutParams.MATCH_PARENT);
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        final View row0 = list.mLayoutManager.getViewForPosition(0);
        assertThat(row0.getMeasuredHeight()).isEqualTo(ProfileViews.LIST_HEIGHT);

        final int resizedHeight = ProfileViews.LIST_HEIGHT + 40;
        list.setSelection(FAR);
        final int widthSpec =
                View.MeasureSpec.makeMeasureSpec(ProfileViews.LIST_WIDTH, View.MeasureSpec.EXACTLY);
        final int resizedHeightSpec =
                View.MeasureSpec.makeMeasureSpec(resizedHeight, View.MeasureSpec.EXACTLY);
        list.measure(widthSpec, resizedHeightSpec);
        list.stopScroll();
        list.layout(0, 0, ProfileViews.LIST_WIDTH, resizedHeight);

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(row0.getMeasuredHeight()).isEqualTo(resizedHeight);
        assertThat(row0.getHeight()).isEqualTo(resizedHeight);
    }

    @Test
    public void inPlaceLayoutParamsMutationOnRecycledDonor_remeasuresAndLaysOutNewWidth() {
        final ProfileListView list =
                (ProfileListView) View.inflate(mActivity, R.layout.profile_horizontal_list, null);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final InPlaceWidthMutatingAdapter adapter = new InPlaceWidthMutatingAdapter();
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        assertThat(list.mLayoutManager.getViewForPosition(0).getWidth()).isEqualTo(64);

        list.setSelection(100);
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        final View target = list.mLayoutManager.getViewForPosition(100);
        assertThat(target).isNotNull();
        assertThat(target.getMeasuredWidth()).isEqualTo(128);
        assertThat(target.getWidth()).isEqualTo(128);
    }

    @Test
    public void updateScrapRejectionDuringTemporaryDetach_detachesBeforeUnbindAndOffersToPool() {
        final SharedRowPool acceptingPool = new SharedRowPool(8);
        try {
            final ProfileListView list =
                    (ProfileListView)
                            View.inflate(mActivity, R.layout.profile_horizontal_center_list, null);
            list.setItemViewCacheSize(0);
            list.setItemPrefetchEnabled(false);
            final LifecycleOrderAdapter adapter = new LifecycleOrderAdapter(acceptingPool);
            list.setAdapter(adapter);
            mRoot.addView(
                    list,
                    new FrameLayout.LayoutParams(
                            ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
            shadowOf(Looper.getMainLooper()).idle();
            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

            list.setSelection(10);
            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
            final OrderedLifecycleCard targetCard =
                    (OrderedLifecycleCard) list.mLayoutManager.getViewForPosition(10);
            assertThat(targetCard).isNotNull();
            targetCard.mEvents.clear();

            adapter.mRetypeOnNextObtain = true;
            list.scrollToPositionWithOffset(6, 0);
            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

            assertThat(targetCard.isAttachedToWindow()).isFalse();
            assertThat(targetCard.getParent()).isNull();
            assertThat(targetCard.mEvents).containsExactly("detached", "unbound");
            final List<View> pooled = new ArrayList<>();
            View taken = acceptingPool.take(mActivity);
            while (taken != null) {
                pooled.add(taken);
                taken = acceptingPool.take(mActivity);
            }
            assertThat(pooled).contains(targetCard);
            mRoot.removeView(list);
        } finally {
            acceptingPool.close();
        }

        final SharedRowPool rejectingPool = new SharedRowPool(0);
        try {
            final ProfileListView list =
                    (ProfileListView)
                            View.inflate(mActivity, R.layout.profile_horizontal_center_list, null);
            list.setItemViewCacheSize(0);
            list.setItemPrefetchEnabled(false);
            final LifecycleOrderAdapter adapter = new LifecycleOrderAdapter(rejectingPool);
            list.setAdapter(adapter);
            mRoot.addView(
                    list,
                    new FrameLayout.LayoutParams(
                            ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
            shadowOf(Looper.getMainLooper()).idle();
            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

            list.setSelection(10);
            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
            final OrderedLifecycleCard targetCard =
                    (OrderedLifecycleCard) list.mLayoutManager.getViewForPosition(10);
            assertThat(targetCard).isNotNull();
            targetCard.mEvents.clear();

            adapter.mRetypeOnNextObtain = true;
            list.scrollToPositionWithOffset(6, 0);
            ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

            assertThat(targetCard.isAttachedToWindow()).isFalse();
            assertThat(targetCard.mEvents).containsExactly("detached", "unbound", "released");
        } finally {
            rejectingPool.close();
        }
    }

    @Test
    public void onLayoutAfterChildResizeWithNoScrollOrChildChange_stillInvalidatesHost() {
        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        final OperationCounters counters = list.mCounters;
        counters.reset();

        final View first = list.getChildAt(0);
        first.requestLayout();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        assertThat(counters.mAddViewInLayouts).isZero();
        assertThat(counters.mRemoveViewInLayouts).isZero();
        assertThat(counters.mInvalidates).isOne();
    }

    @Test
    public void horizontalList_coldOnScreenJump_skipsUnusedProbeAndCreatesExactWindowOnly() {
        final ProfileListView list = createList(R.layout.profile_horizontal_list);
        final OperationCounters counters = list.mCounters;
        counters.reset();

        list.setSelection(FAR);
        assertThat(counters.mBinds).isZero();
        assertThat(counters.mCreates).isZero();

        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        assertThat(counters.mCreates).isZero();
        assertThat(counters.mBinds).isEqualTo(8);
        assertListWindowGeometry(list, FAR);
    }

    @Test
    public void measureViewGuard_skipsUnchangedChildrenAndRemeasuresDirtyOrResizedChildren() {
        final ProfileListView list =
                (ProfileListView) View.inflate(mActivity, R.layout.profile_horizontal_list, null);
        list.setItemViewCacheSize(CACHE_SIZE);
        list.setItemPrefetchEnabled(true);
        final ProfileAdapter adapter =
                new ProfileAdapter(
                        list.mCounters,
                        false,
                        ProfileViews.LIST_CARD_WIDTH,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT);
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);

        final OperationCounters counters = list.mCounters;
        counters.reset();

        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        assertThat(counters.mChildMeasures).isZero();

        final View first = list.getChildAt(0);
        first.requestLayout();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        assertThat(counters.mChildMeasures).isOne();

        counters.reset();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT + 16);
        assertThat(counters.mChildMeasures).isEqualTo(list.getChildCount());
    }

    private ProfileGridPatternView createWarmedCarousel() {
        final ProfileGridPatternView carousel =
                (ProfileGridPatternView) View.inflate(mActivity, R.layout.profile_carousel, null);
        carousel.addGridPatternGroupDefinition(ProfileViews.carouselPattern());
        carousel.setItemViewCacheSize(CACHE_SIZE);
        carousel.setItemPrefetchEnabled(true);
        final ProfileAdapter adapter = new ProfileAdapter(carousel.mCounters, true, 0, 0);
        carousel.setAdapter(adapter);
        mRoot.addView(
                carousel,
                new FrameLayout.LayoutParams(
                        ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);
        carousel.setSelection(ProfileViews.ITEM_COUNT - ProfileViews.CAROUSEL_PAGE_SIZE);
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);
        final AbstractAdapterView<?, ?> host = carousel;
        for (int step = 0; step < WARMUP_STEPS; step++) {
            host.scrollForInput(-WARMUP_STEP_PX);
            carousel.mLayoutManager.mPrefetch.prefetchAdjacent(-WARMUP_STEP_PX, Long.MAX_VALUE);
        }
        for (int step = 0; step < WARMUP_STEPS; step++) {
            host.scrollForInput(WARMUP_STEP_PX);
            carousel.mLayoutManager.mPrefetch.prefetchAdjacent(WARMUP_STEP_PX, Long.MAX_VALUE);
        }
        return carousel;
    }

    private ProfileListView createList(final int layoutResId) {
        final ProfileListView list = (ProfileListView) View.inflate(mActivity, layoutResId, null);
        list.setItemViewCacheSize(CACHE_SIZE);
        list.setItemPrefetchEnabled(true);
        final ProfileAdapter adapter =
                new ProfileAdapter(
                        list.mCounters,
                        false,
                        ProfileViews.LIST_CARD_WIDTH,
                        ProfileViews.LIST_HEIGHT);
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        return list;
    }

    private static void assertCarouselPageGeometry(
            final ProfileGridPatternView carousel, final int firstPosition) {
        assertThat(carousel.getChildCount()).isEqualTo(ProfileViews.CAROUSEL_PAGE_SIZE);
        final View hero = carousel.mLayoutManager.getViewForPosition(firstPosition);
        final View topSmall = carousel.mLayoutManager.getViewForPosition(firstPosition + 1);
        final View bottomSmall = carousel.mLayoutManager.getViewForPosition(firstPosition + 2);
        assertThat(hero).isNotNull();
        assertThat(topSmall).isNotNull();
        assertThat(bottomSmall).isNotNull();
        assertThat(hero.getLeft()).isZero();
        assertThat(hero.getRight()).isEqualTo(128);
        assertThat(topSmall.getLeft()).isEqualTo(128);
        assertThat(topSmall.getTop()).isZero();
        assertThat(bottomSmall.getLeft()).isEqualTo(128);
        assertThat(bottomSmall.getTop()).isEqualTo(64);
    }

    private static void assertListWindowGeometry(
            final ProfileListView list, final int firstPosition) {
        assertThat(list.getFirstVisiblePosition()).isEqualTo(firstPosition);
        final View leading = list.mLayoutManager.getViewForPosition(firstPosition);
        assertThat(leading).isNotNull();
        assertThat(leading.getLeft()).isZero();
        assertThat(leading.getWidth()).isEqualTo(ProfileViews.LIST_CARD_WIDTH);
    }

    private static Parcelable roundTripParcelable(final Parcelable state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(state, 0);
            parcel.setDataPosition(0);
            return parcel.readParcelable(state.getClass().getClassLoader(), Parcelable.class);
        } finally {
            parcel.recycle();
        }
    }

    private static void measureAndLayout(
            final View view, final int widthSpec, final int heightSpec) {
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        final MotionEvent up =
                MotionEvent.obtain(downTime, downTime + 10L, MotionEvent.ACTION_UP, x, y, 0);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            target.dispatchTouchEvent(down);
            target.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static final class RecordingCompletion implements ScrollCompletion {
        private final List<Outcome> mOutcomes = new ArrayList<>();

        @Override
        public void onFinished(final Outcome outcome) {
            mOutcomes.add(outcome);
        }
    }

    private static final class RetypingAdapter extends IncrementalAdapter {
        private int mChangedPosition = -1;

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return ProfileViews.ITEM_COUNT;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == mChangedPosition ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView == null ? new View(parent.getContext()) : convertView;
            if (convertView == null) {
                view.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ProfileViews.LIST_CARD_WIDTH, ProfileViews.LIST_HEIGHT));
            }
            view.setContentDescription(String.valueOf(position));
            return view;
        }
    }

    private static final class VariableBreadthAdapter extends IncrementalAdapter {
        private final int mSmallBreadth;
        private final int mLargeBreadth;
        private final int mThreshold;

        private VariableBreadthAdapter(
                final int smallBreadth, final int largeBreadth, final int threshold) {
            mSmallBreadth = smallBreadth;
            mLargeBreadth = largeBreadth;
            mThreshold = threshold;
        }

        @Override
        public int getCount() {
            return ProfileViews.ITEM_COUNT;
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
            final int height = position >= mThreshold ? mLargeBreadth : mSmallBreadth;
            final View view = convertView == null ? new View(parent.getContext()) : convertView;
            view.setLayoutParams(new ViewGroup.LayoutParams(ProfileViews.LIST_CARD_WIDTH, height));
            return view;
        }
    }

    private static final class InPlaceWidthMutatingAdapter extends IncrementalAdapter {
        @Override
        public int getCount() {
            return ProfileViews.ITEM_COUNT;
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
            final int width = position >= 100 ? 128 : 64;
            if (convertView == null) {
                final View view = new View(parent.getContext());
                view.setLayoutParams(new ViewGroup.LayoutParams(width, ProfileViews.LIST_HEIGHT));
                return view;
            }
            convertView.getLayoutParams().width = width;
            return convertView;
        }
    }

    private static final class OrderedLifecycleCard extends View implements RowLifecycle {
        private final List<String> mEvents = new ArrayList<>();

        private OrderedLifecycleCard(final Context context) {
            super(context);
        }

        @Override
        protected void onDetachedFromWindow() {
            mEvents.add("detached");
            super.onDetachedFromWindow();
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbound");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("released");
        }
    }

    private static final class LifecycleOrderAdapter extends IncrementalAdapter
            implements SharedRowPoolProvider {
        private final SharedRowPool mPool;
        private boolean mRetypeOnNextObtain;

        private LifecycleOrderAdapter(final SharedRowPool pool) {
            mPool = pool;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return viewType == 0 ? mPool : null;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return ProfileViews.ITEM_COUNT;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            if (mRetypeOnNextObtain && position == 10) {
                return 1;
            }
            return 0;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    convertView == null
                            ? new OrderedLifecycleCard(parent.getContext())
                            : convertView;
            if (convertView == null) {
                view.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ProfileViews.LIST_CARD_WIDTH, ProfileViews.LIST_HEIGHT));
            }
            return view;
        }
    }
}
