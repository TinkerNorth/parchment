// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import mobi.parchment.harness.HarnessActivity;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CarouselDirectionInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int WIDTH = 240;
    private static final int HEIGHT = 96;
    private static final int START = 7;
    private static final int END = 19;
    private static final int BUTTON = 32;
    private static final int JUMP = 12;
    private static final int PREFETCH_POSITION = 2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void controlsInheritLiveDirectionChangesInBothTheFocalCardAndPreview() {
        final MaskedCarouselView<Cards> carousel = mount(new Cards(false));
        assertPair(carousel, 0, View.LAYOUT_DIRECTION_RTL);
        carousel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layout(carousel);
        assertPair(carousel, 0, View.LAYOUT_DIRECTION_LTR);
        carousel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(carousel);
        assertPair(carousel, 0, View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    @UiThreadTest
    public void recycledCardsKeepTheirControlsAtTheRightInRtl() {
        final Cards cards = new Cards(false);
        final MaskedCarouselView<Cards> carousel = mount(cards);
        carousel.setItemViewCacheSize(0);
        final int step = assertPair(carousel, 0, View.LAYOUT_DIRECTION_RTL);
        final int distance = JUMP * step;
        final int reuses = cards.mReuses;
        assertEquals(-distance, carousel.scrollByPixels(-distance));
        assertTrue("Expected a recycled card", cards.mReuses > reuses);
        assertPair(carousel, JUMP, View.LAYOUT_DIRECTION_RTL);
        assertEquals(distance, carousel.scrollByPixels(distance));
        assertPair(carousel, 0, View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    @UiThreadTest
    public void replacementDuringAttachedMeasureDiscardsTheStaleWindow() {
        checkReplacement(new Cards(false));
    }

    @Test
    @UiThreadTest
    public void replacementDuringMeasurementCanTransferTheCardToAnotherHost() {
        try (final SharedRowPool pool = new SharedRowPool(1)) {
            checkReplacement(new SharedCards(pool));
            assertTrue(pool.hasDonorFor(mActivity));
        }
    }

    private void checkReplacement(final Cards first) {
        final Cards next = new Cards(true);
        first.mReplacement = next;
        final MaskedCarouselView<Cards> carousel = mount(first);
        assertSame(next, carousel.getAdapter());
        assertEquals(1, first.mBinds);
        carousel.requestLayout();
        layout(carousel);
        assertPair(carousel, 0, View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    @UiThreadTest
    public void cachedWindowReentersWithTheCurrentDirectionWithoutRebinding() {
        checkReturn(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_LTR);
        checkReturn(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL);
        checkReturn(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_RTL);
    }

    private void checkReturn(final int start, final int end) {
        final Cards cards = new Cards(false);
        final MaskedCarouselView<Cards> carousel = mount(cards, start);
        carousel.setItemViewCacheSize(4);
        final int step = assertPair(carousel, 0, start);
        final LayoutManager<?> layout = carousel.sceneLayout();
        final View original = layout.getViewForPosition(0);
        final int distance = start == View.LAYOUT_DIRECTION_RTL ? -step : step;
        assertEquals(distance, carousel.scrollByPixels(distance));
        assertSame(original, layout.getAdapterViewManager().peekBoundView(0));
        carousel.setLayoutDirection(end);
        layout(carousel);
        final int binds = cards.mBinds;
        final int reverse = end == View.LAYOUT_DIRECTION_RTL ? step : -step;
        assertEquals(reverse, carousel.scrollByPixels(reverse));
        assertSame(original, layout.getViewForPosition(0));
        assertEquals(binds, cards.mBinds);
        assertPair(carousel, 0, end);
    }

    @Test
    @UiThreadTest
    public void cachedPreviewReturnsWithoutRebindingInEitherDirection() {
        checkCachedPreview(View.LAYOUT_DIRECTION_LTR);
        checkCachedPreview(View.LAYOUT_DIRECTION_RTL);
    }

    private void checkCachedPreview(final int direction) {
        final Cards cards = new Cards(false);
        final MaskedCarouselView<Cards> carousel = mount(cards, direction);
        carousel.setItemViewCacheSize(4);
        final int step = assertPair(carousel, 0, direction);
        final LayoutManager<?> layout = carousel.sceneLayout();
        final View preview = layout.getViewForPosition(1);
        final View original = CarouselWindow.contentOf(preview);
        final int distance = direction == View.LAYOUT_DIRECTION_RTL ? -2 * step : 2 * step;
        assertEquals(distance, carousel.scrollByPixels(distance));
        assertSame(preview, layout.getAdapterViewManager().peekBoundView(1));
        assertFalse(original.isLayoutRequested());
        final int binds = cards.mBinds;
        assertEquals(-distance, carousel.scrollByPixels(-distance));
        assertEquals(binds, cards.mBinds);
        assertSame(original, CarouselWindow.contentOf(layout.getViewForPosition(1)));
        assertPair(carousel, 0, direction);
    }

    @Test
    @UiThreadTest
    public void leftToRightPrefetchedPreviewOpensWithTheSameControls() {
        checkPrefetchedPreview(new Cards(false), View.LAYOUT_DIRECTION_LTR, false);
    }

    @Test
    @UiThreadTest
    public void rightToLeftPrefetchedPreviewOpensWithTheSameControls() {
        checkPrefetchedPreview(new Cards(false), View.LAYOUT_DIRECTION_RTL, false);
    }

    @Test
    @UiThreadTest
    @SdkSuppress(minSdkVersion = 29)
    public void controlsStayLeftToRightAfterDetachedDisplayListWarmup() {
        checkPrefetchedPreview(new Cards(false), View.LAYOUT_DIRECTION_LTR, true);
    }

    @Test
    @UiThreadTest
    @SdkSuppress(minSdkVersion = 29)
    public void controlsFollowTheRtlHostAfterDetachedDisplayListWarmup() {
        checkPrefetchedPreview(new Cards(false), View.LAYOUT_DIRECTION_RTL, true);
    }

    @Test
    @UiThreadTest
    public void stagedBindingReceivesTheCardThatOpensFromTheRightToLeftPreview() {
        final StagedCards cards = new StagedCards();
        final Card opened = checkPrefetchedPreview(cards, View.LAYOUT_DIRECTION_RTL, false);
        assertSame(cards.mTarget, opened);
    }

    @Test
    @UiThreadTest
    @SdkSuppress(minSdkVersion = 29)
    public void plainWarmCardOnlyRemeasuresWhenItsDirectionChanges() {
        checkPlainCard(View.LAYOUT_DIRECTION_LTR, 0);
        checkPlainCard(View.LAYOUT_DIRECTION_RTL, 1);
    }

    private void checkPlainCard(final int direction, final int extraMeasures) {
        final MaskedCarouselView<Cards> carousel = mount(new PlainCards(), direction);
        final int step = assertPair(carousel, 0, direction);
        final PlainCard card = (PlainCard) prefetch(carousel, step, true);
        assertFalse(card.isLayoutRequested());
        assertEquals(1, card.mDetachedDraws);
        final int measures = card.mMeasures;
        final int distance = direction == View.LAYOUT_DIRECTION_RTL ? -step : step;
        assertEquals(distance, carousel.scrollByPixels(distance));
        final View preview = carousel.sceneLayout().getViewForPosition(PREFETCH_POSITION);
        assertTrue(preview instanceof CarouselWindow);
        assertSame(card, CarouselWindow.contentOf(preview));
        assertEquals(direction, card.mMeasuredDirection);
        assertEquals(direction, card.getLayoutDirection());
        assertEquals(measures + extraMeasures, card.mMeasures);
    }

    private static View prefetch(
            final MaskedCarouselView<Cards> carousel, final int step, final boolean warm) {
        final LayoutManager<?> layout = carousel.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        recycler.setItemPrefetchEnabled(true);
        final int target = PREFETCH_POSITION;
        final int width = layout.prefetchWidthMeasureSpec(target);
        final int height = layout.prefetchHeightMeasureSpec(target);
        assertNull(layout.getViewForPosition(target));
        assertNull(recycler.peekBoundView(target));
        final long deadline = Long.MAX_VALUE;
        assertTrue(recycler.prefetchStep(carousel, target, width, height, deadline, warm));
        final View cached = recycler.peekBoundView(target);
        assertNotNull(cached);
        assertFalse(cached.isAttachedToWindow());
        final View original = CarouselWindow.contentOf(cached);
        assertEquals(step, original.getMeasuredWidth());
        if (warm) {
            assertTrue("Expected a detached layout", original.isLaidOut());
            assertTrue(recycler.prefetchStep(carousel, target, width, height, deadline, true));
            assertSame(cached, recycler.peekBoundView(target));
        }
        return original;
    }

    private Card checkPrefetchedPreview(
            final Cards cards, final int direction, final boolean warm) {
        final MaskedCarouselView<Cards> carousel = mount(cards, direction);
        final int step = assertPair(carousel, 0, direction);
        final LayoutManager<?> layout = carousel.sceneLayout();
        final int target = PREFETCH_POSITION;
        final Card original = (Card) prefetch(carousel, step, warm);
        final int binds = cards.mBinds;
        final int distance = direction == View.LAYOUT_DIRECTION_RTL ? -step : step;
        assertEquals(distance, carousel.scrollByPixels(distance));
        assertEquals(binds, cards.mBinds);
        final View preview = layout.getViewForPosition(target);
        assertTrue("Expected a mask around the prefetched card", preview instanceof CarouselWindow);
        assertSame(original, CarouselWindow.contentOf(preview));
        assertEquals(-(step - preview.getWidth()) / 2, original.getLeft());
        assertPair(carousel, 1, direction);

        final int measures = original.mMeasures;
        assertEquals(distance, carousel.scrollByPixels(distance));
        assertEquals(measures, original.mMeasures);
        assertSame(original, CarouselWindow.contentOf(layout.getViewForPosition(target)));
        assertEquals(0, original.getLeft());
        assertPair(carousel, target, direction);
        return original;
    }

    @Test
    @UiThreadTest
    public void explicitLeftToRightControlsStayOnTheLeftInsideRightToLeftWindows() {
        final MaskedCarouselView<Cards> carousel = mount(new Cards(true));
        assertPair(carousel, 0, View.LAYOUT_DIRECTION_RTL);
    }

    private MaskedCarouselView<Cards> mount(final Cards cards) {
        return mount(cards, View.LAYOUT_DIRECTION_RTL);
    }

    private MaskedCarouselView<Cards> mount(final Cards cards, final int direction) {
        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setLayoutDirection(direction);
        if (cards.mReplacement != null) cards.mHost = carousel;
        carousel.setAdapter(cards);
        mActivity.content().addView(carousel, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout(carousel);
        return carousel;
    }

    private static void layout(final View view) {
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        view.measure(width, height);
        view.layout(0, 0, WIDTH, HEIGHT);
    }

    private static int assertPair(
            final MaskedCarouselView<Cards> carousel, final int position, final int direction) {
        assertEquals(direction, carousel.getLayoutDirection());
        final View focal = carousel.sceneLayout().getViewForPosition(position);
        final View preview = carousel.sceneLayout().getViewForPosition(position + 1);
        assertTrue(focal instanceof CarouselWindow);
        assertTrue(preview instanceof CarouselWindow);
        final int width = focal.getWidth();
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        assertTrue(preview.getWidth() > 0 && preview.getWidth() < width);
        assertEquals(rtl ? WIDTH - width : 0, focal.getLeft());
        assertEquals(rtl ? 0 : width, preview.getLeft());
        final boolean explicitLtr = carousel.getAdapter().mExplicitLtr;
        final int expected = explicitLtr ? View.LAYOUT_DIRECTION_LTR : direction;
        assertCard(focal, width, expected);
        assertCard(preview, width, expected);
        return width;
    }

    private static void assertCard(final View window, final int width, final int direction) {
        final Card card = (Card) CarouselWindow.contentOf(window);
        assertTrue(card.isAttachedToWindow());
        assertEquals(width, card.getMeasuredWidth());
        assertEquals(width, card.getWidth());
        assertEquals(direction, card.mMeasuredDirection);
        assertEquals(direction, card.getLayoutDirection());
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        assertEquals(rtl ? END : START, card.getPaddingLeft());
        assertEquals(rtl ? START : END, card.getPaddingRight());
        final View first = card.getChildAt(0);
        final View second = card.getChildAt(1);
        assertEquals(direction, first.getLayoutDirection());
        assertEquals(direction, second.getLayoutDirection());
        assertEquals(START, rtl ? width - first.getRight() : first.getLeft());
        assertEquals(START + BUTTON, rtl ? width - second.getRight() : second.getLeft());
    }

    private static final class Card extends LinearLayout {
        private final Cards mCards;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mMeasures;

        Card(final Context context, final Cards cards) {
            super(context);
            mCards = cards;
            if (cards.mExplicitLtr) setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setOrientation(HORIZONTAL);
            setPaddingRelative(START, 0, END, 0);
            addView(new Button(context), BUTTON, BUTTON);
            addView(new Button(context), BUTTON, BUTTON);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(width, height);
            if (mCards.mReplacement != null && isAttachedToWindow()) {
                final Cards next = mCards.mReplacement;
                mCards.mReplacement = null;
                mCards.mHost.setAdapter(next);
            }
        }
    }

    private static final class PlainCard extends View {
        private int mMeasures;
        private int mDetachedDraws;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;

        PlainCard(final Context context) {
            super(context);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (!isAttachedToWindow()) mDetachedDraws++;
            super.onDraw(canvas);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(width, height);
        }
    }

    private static final class PlainCards extends Cards {
        PlainCards() {
            super(false);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (position == PREFETCH_POSITION) {
                assertNull(recycled);
                return new PlainCard(parent.getContext());
            }
            return super.getView(position, recycled, parent);
        }
    }

    private static final class SharedCards extends Cards implements SharedRowPoolProvider {
        private final SharedRowPool mPool;

        SharedCards(final SharedRowPool pool) {
            super(false);
            mPool = pool;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return mPool;
        }
    }

    private static final class StagedCards extends Cards implements StagedAdapter {
        private View mTarget;

        StagedCards() {
            super(false);
        }

        @Override
        public View createView(final Context context, final ViewGroup parent, final int type) {
            return new Card(context, this);
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            assertTrue(view instanceof Card);
            assertSame(view, super.getView(position, view, parent));
            if (position == PREFETCH_POSITION) mTarget = view;
        }
    }

    private static class Cards extends BaseAdapter {
        private final boolean mExplicitLtr;
        private int mReuses;
        private int mBinds;
        private MaskedCarouselView<Cards> mHost;
        private Cards mReplacement;

        Cards(final boolean explicitLtr) {
            mExplicitLtr = explicitLtr;
        }

        @Override
        public int getCount() {
            return 2 * JUMP;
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
            mBinds++;
            if (recycled == null) return new Card(parent.getContext(), this);
            mReuses++;
            return recycled;
        }
    }
}
