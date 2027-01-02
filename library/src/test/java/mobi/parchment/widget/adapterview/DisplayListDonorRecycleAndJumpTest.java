// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.carouselPattern;
import static mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.host;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.CarouselTypedAdapter;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.LifecycleAdapter;
import mobi.parchment.widget.adapterview.DisplayListHygieneTestSupport.LifecycleCard;
import mobi.parchment.widget.adapterview.DisplayListTeardownAndHygieneTest.CountingGridPatternView;
import mobi.parchment.widget.adapterview.DisplayListTeardownAndHygieneTest.CountingListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class DisplayListDonorRecycleAndJumpTest {

    private final DisplayListHygieneTestSupport mHost = new DisplayListHygieneTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void sameFrameViewportExitReusesWarmViewAndFinalizesUnattachedLeftoversInOrder() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        list.setAdapter(adapter);
        mHost.mountAndLayout(list, 200, 100);

        final LifecycleCard card0 = (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        assertThat(card0).isNotNull();
        card0.mEvents.clear();
        card0.mDetaches = 0;
        card0.mAttaches = 0;
        list.mCounters.reset();

        host(list).scrollForInput(-54);

        assertThat(list.sceneLayout().getViewForPosition(5)).isSameAs(card0);
        assertThat(card0.mDetaches).isOne();
        assertThat(card0.mAttaches).isOne();
        assertThat(card0.mAttachedDuringBind).isFalse();
        assertThat(card0.isAttachedToWindow()).isTrue();
        assertThat(card0.mEvents).containsExactly("detached", "unbound", "bind 5");
        assertThat(list.mCounters.mDetachViewFromParents).isZero();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mCounters.mRemoveViewInLayouts).isOne();
        assertThat(list.mCounters.mAddViewInLayouts).isOne();
        mHost.mRoot.removeView(list);

        final SharedRowPool rejectingPool = new SharedRowPool(0);
        try {
            final CountingListView leftoverList =
                    mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
            leftoverList.setItemViewCacheSize(0);
            leftoverList.setItemPrefetchEnabled(false);
            final LifecycleAdapter leftoverAdapter =
                    new LifecycleAdapter(7, 60, 100, rejectingPool);
            leftoverList.setAdapter(leftoverAdapter);
            mHost.mountAndLayout(leftoverList, 200, 100);
            host(leftoverList).scrollForInput(-160);
            final LifecycleCard exiting =
                    (LifecycleCard) leftoverList.sceneLayout().getViewForPosition(2);
            assertThat(exiting).isNotNull();
            exiting.mEvents.clear();
            exiting.mDetaches = 0;

            host(leftoverList).scrollForInput(-30);

            assertThat(exiting.isAttachedToWindow()).isFalse();
            assertThat(exiting.getParent()).isNull();
            assertThat(exiting.mDetaches).isOne();
            assertThat(exiting.mEvents).containsExactly("detached", "unbound", "released");
            mHost.mRoot.removeView(leftoverList);
        } finally {
            rejectingPool.close();
        }
    }

    @Test
    public void rejectedOrThrowingSameFrameDonorDetachesBeforeReleaseWithoutLeakingAttachInfo() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(20, 50, 100, null);
        list.setAdapter(adapter);
        mHost.mountAndLayout(list, 200, 100);

        final LifecycleCard rejectedDonor =
                (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        assertThat(rejectedDonor).isNotNull();
        rejectedDonor.mEvents.clear();
        adapter.mRejectConvert = true;

        host(list).scrollForInput(-54);

        assertThat(rejectedDonor.isAttachedToWindow()).isFalse();
        assertThat(rejectedDonor.getParent()).isNull();
        assertThat(rejectedDonor.mEvents).containsExactly("detached", "unbound", "released");
        assertThat(list.sceneLayout().getViewForPosition(5)).isNotSameAs(rejectedDonor);

        adapter.mRejectConvert = false;
        final LifecycleCard throwingDonor =
                (LifecycleCard) list.sceneLayout().getViewForPosition(1);
        assertThat(throwingDonor).isNotNull();
        throwingDonor.mEvents.clear();
        adapter.mThrowOnBind = true;

        assertThatIllegalStateException().isThrownBy(() -> host(list).scrollForInput(-54));

        assertThat(throwingDonor.isAttachedToWindow()).isFalse();
        assertThat(throwingDonor.getParent()).isNull();
        assertThat(throwingDonor.mEvents).containsExactly("detached", "unbound", "released");
        mHost.mRoot.removeView(list);
    }

    @Test
    public void disjointJumpsRebindDetachedDonorsWithoutCreatingViewsOrLeakingAttachInfo() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(0);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter listAdapter =
                new LifecycleAdapter(600, 64, 128, null, list.mCounters);
        list.setAdapter(listAdapter);
        mHost.mountAndLayout(list, 480, 128);
        assertThat(list.getChildCount()).isEqualTo(8);
        list.mCounters.reset();
        listAdapter.mCreates = 0;
        listAdapter.mBinds = 0;

        list.setSelection(500);
        ProfileViews.layoutExact(list, 480, 128);

        assertThat(list.getFirstVisiblePosition()).isEqualTo(500);
        assertThat(list.mCounters.mChildDetachedFromWindow).isEqualTo(8);
        assertThat(list.mCounters.mChildAttachedToWindow).isEqualTo(8);
        assertThat(list.mCounters.mDetachViewFromParents).isZero();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mCounters.mRemoveViewInLayouts).isEqualTo(8);
        assertThat(listAdapter.mCreates).isZero();
        assertThat(listAdapter.mBinds).isEqualTo(8);
        for (int index = 0; index < list.getChildCount(); index++) {
            final LifecycleCard card = (LifecycleCard) list.getChildAt(index);
            assertThat(card.isAttachedToWindow()).isTrue();
            assertThat(card.mAttachedDuringBind).isFalse();
        }
        mHost.mRoot.removeView(list);

        final CountingGridPatternView carousel = mHost.inflateFromHygiene(R.id.hygiene_carousel);
        carousel.addGridPatternGroupDefinition(carouselPattern());
        carousel.setItemViewCacheSize(0);
        carousel.setItemPrefetchEnabled(false);
        final CarouselTypedAdapter carouselAdapter =
                new CarouselTypedAdapter(600, carousel.mCounters);
        carousel.setAdapter(carouselAdapter);
        mHost.mountAndLayout(carousel, 192, 128);
        assertThat(carousel.getChildCount()).isEqualTo(3);
        carousel.mCounters.reset();
        carouselAdapter.mCreates = 0;
        carouselAdapter.mBinds = 0;

        carousel.setSelection(300);
        ProfileViews.layoutExact(carousel, 192, 128);

        assertThat(carousel.getFirstVisiblePosition()).isEqualTo(300);
        assertThat(carousel.mCounters.mChildDetachedFromWindow).isEqualTo(3);
        assertThat(carousel.mCounters.mChildAttachedToWindow).isEqualTo(3);
        assertThat(carousel.mCounters.mDetachViewFromParents).isZero();
        assertThat(carousel.mCounters.mRemoveDetachedViews).isZero();
        assertThat(carousel.mCounters.mRemoveViewInLayouts).isEqualTo(3);
        assertThat(carouselAdapter.mCreates).isZero();
        assertThat(carouselAdapter.mBinds).isEqualTo(3);
        mHost.mRoot.removeView(carousel);
    }

    @Test
    public void updateScrapSparseArrayIsReusedAcrossSteadySameWindowJumps() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setAdapter(new LifecycleAdapter(40, 64, 128, null));
        mHost.mountAndLayout(list, 480, 128);
        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();

        list.setSelection(1);
        ProfileViews.layoutExact(list, 480, 128);
        final SparseArray<?> spareAfterFirstJump = recycler.updateScrapSpareForTest();
        assertThat(spareAfterFirstJump).isNotNull();
        assertThat(spareAfterFirstJump.size()).isZero();

        list.setSelection(2);
        ProfileViews.layoutExact(list, 480, 128);
        final SparseArray<?> spareAfterSecondJump = recycler.updateScrapSpareForTest();
        assertThat(spareAfterSecondJump).isSameAs(spareAfterFirstJump);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(list.getPositionForView(list.getChildAt(0))).isEqualTo(2);
        mHost.mRoot.removeView(list);
    }

    @Test
    public void sameWindowJumpRetainsOverlapWithoutWindowDetachAndFinalizesBoundCacheLeftover() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        list.setItemViewCacheSize(5);
        list.setItemPrefetchEnabled(false);
        final LifecycleAdapter adapter = new LifecycleAdapter(40, 64, 128, null);
        list.setAdapter(adapter);
        mHost.mountAndLayout(list, 250, 128);

        final LifecycleCard exiting0 = (LifecycleCard) list.sceneLayout().getViewForPosition(0);
        final LifecycleCard survivor1 = (LifecycleCard) list.sceneLayout().getViewForPosition(1);
        final LifecycleCard survivor2 = (LifecycleCard) list.sceneLayout().getViewForPosition(2);
        assertThat(exiting0).isNotNull();
        assertThat(survivor1).isNotNull();
        assertThat(survivor2).isNotNull();
        exiting0.mDetaches = 0;
        exiting0.mAttaches = 0;
        exiting0.mEvents.clear();
        survivor1.mDetaches = 0;
        survivor1.mAttaches = 0;
        survivor1.mEvents.clear();
        survivor2.mDetaches = 0;
        survivor2.mAttaches = 0;
        survivor2.mEvents.clear();
        adapter.mBinds = 0;
        list.mCounters.reset();

        list.scrollToPositionWithOffset(1, 0);
        ProfileViews.layoutExact(list, 250, 128);

        assertThat(list.sceneLayout().getViewForPosition(1)).isSameAs(survivor1);
        assertThat(list.sceneLayout().getViewForPosition(2)).isSameAs(survivor2);
        assertThat(survivor1.mDetaches).isZero();
        assertThat(survivor1.mAttaches).isZero();
        assertThat(survivor1.mEvents).isEmpty();
        assertThat(survivor2.mDetaches).isZero();
        assertThat(survivor2.mAttaches).isZero();
        assertThat(survivor2.mEvents).isEmpty();
        assertThat(list.mCounters.mAttachViewToParents).isGreaterThanOrEqualTo(2);

        assertThat(exiting0.getParent()).isNull();
        assertThat(exiting0.isAttachedToWindow()).isFalse();
        assertThat(exiting0.mDetaches).isOne();
        assertThat(exiting0.mEvents).containsExactly("detached");
        assertThat(adapter.mBinds).isOne();

        adapter.mBinds = 0;
        list.scrollToPositionWithOffset(0, 0);
        ProfileViews.layoutExact(list, 250, 128);
        assertThat(list.sceneLayout().getViewForPosition(0)).isSameAs(exiting0);
        assertThat(exiting0.isAttachedToWindow()).isTrue();
        assertThat(adapter.mBinds).isZero();

        exiting0.mDetaches = 0;
        exiting0.mEvents.clear();
        list.mCounters.reset();
        host(list).scrollForInput(-70);
        assertThat(exiting0.getParent()).isNull();
        assertThat(exiting0.isAttachedToWindow()).isFalse();
        assertThat(exiting0.mDetaches).isOne();
        assertThat(exiting0.mEvents).containsExactly("detached");
        assertThat(list.mCounters.mDetachViewFromParents).isOne();
        assertThat(list.mCounters.mRemoveDetachedViews).isZero();
        assertThat(list.mCounters.mAttachViewToParents).isOne();
        assertThat(list.mCounters.mRemoveViewInLayouts).isOne();

        adapter.mBinds = 0;
        host(list).scrollForInput(70);
        assertThat(list.sceneLayout().getViewForPosition(0)).isSameAs(exiting0);
        assertThat(exiting0.isAttachedToWindow()).isTrue();
        assertThat(adapter.mBinds).isZero();
        mHost.mRoot.removeView(list);
    }

    @Test
    public void directAdapterViewManagerSetAdapterPreservesViewportLookupUntilReleased() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        final LifecycleAdapter initial = new LifecycleAdapter(20, 64, 128, null);
        list.setAdapter(initial);
        mHost.mountAndLayout(list, 256, 128);

        final View first = list.sceneLayout().getViewForPosition(0);
        assertThat(first).isNotNull();
        assertThat(list.sceneLayout().getPosition(first)).isZero();

        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        final LifecycleAdapter replacement = new LifecycleAdapter(4, 64, 128, null);
        recycler.setAdapter(replacement);

        assertThat(list.sceneLayout().getPosition(first)).isZero();
        assertThat(list.sceneLayout().getViewForPosition(0)).isSameAs(first);

        list.setAdapter(replacement);
        ProfileViews.layoutExact(list, 256, 128);
        assertThat(list.getChildCount()).isEqualTo(4);
        assertThat(list.sceneLayout().getPosition(list.getChildAt(0))).isZero();
        mHost.mRoot.removeView(list);
    }

    @Test
    public void directSetAdapterSanitizesOrphanEntriesAndPreventsStaleTypeOrDuplicateViewport() {
        final CountingListView list = mHost.inflateFromHygiene(R.id.hygiene_horizontal_list);
        final CarouselTypedAdapter twoTypeAdapter = new CarouselTypedAdapter(20, null);
        list.setAdapter(twoTypeAdapter);
        mHost.mountAndLayout(list, 250, 128);

        final View typeOneRow = list.sceneLayout().getViewForPosition(1);
        assertThat(typeOneRow).isNotNull();
        assertThat(twoTypeAdapter.getItemViewType(1)).isOne();

        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        final BaseAdapter reusingSingleType =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 4;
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
                        if (position == 0) {
                            return typeOneRow;
                        }
                        final View view = new View(parent.getContext());
                        view.setLayoutParams(new ViewGroup.LayoutParams(64, 128));
                        return view;
                    }
                };
        recycler.setAdapter(reusingSingleType);

        assertThat(recycler.viewportPosition(typeOneRow)).isOne();
        recycler.markInViewport(typeOneRow, 2);
        recycler.recycle(typeOneRow);
        assertThat(recycler.isInViewport(typeOneRow)).isFalse();

        final View rowZero = list.sceneLayout().getViewForPosition(0);
        assertThat(rowZero).isNotNull();
        final View reused = recycler.getView(list, 0, 64, 128);
        assertThat(reused).isSameAs(typeOneRow);
        recycler.markInViewport(reused, 0);
        int occurrences = 0;
        for (int index = 0; index < recycler.viewportCount(); index++) {
            if (recycler.viewportViewAt(index) == reused) {
                occurrences++;
            }
        }
        assertThat(occurrences).isOne();
        assertThat(recycler.viewportPosition(null)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(recycler.clearInViewport(null)).isFalse();
        assertThat(recycler.isInViewport(null)).isFalse();
        mHost.mRoot.removeView(list);
    }
}
