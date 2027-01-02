// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayList;
import mobi.parchment.test.R;
import org.robolectric.Robolectric;

/** Shared harness and card doubles for {@link MaskedCarouselView} unit test suites. */
final class MaskedCarouselTestSupport {
    static final int SOURCE = 0x19007;
    static final int FULL_WIDTH = 242;
    static final int PREVIEW_WIDTH = 48;
    static final int STEP = 252;

    final Cards mCards = new Cards();
    MaskedCarouselView<Cards> mCarousel;
    FrameLayout mScreen;

    void mount(final boolean rtl) {
        mount(rtl, mCards);
    }

    void mount(final boolean rtl, final Cards cards) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mScreen = new FrameLayout(activity);
        activity.setContentView(mScreen);
        final View inflated =
                activity.getLayoutInflater().inflate(R.layout.masked_carousel, mScreen, false);
        mCarousel = inflated.findViewById(R.id.masked_carousel);
        mCarousel.setPadding(7, 3, 13, 5);
        mCarousel.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        mCarousel.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mScreen.addView(mCarousel, new FrameLayout.LayoutParams(320, 88));
        mCarousel.setAdapter(cards);
        shadowOf(Looper.getMainLooper()).idle();
        layout(320);
    }

    void layout(final int width) {
        mCarousel.forceLayout();
        ParchmentViewTestFixtures.layoutExactly(mCarousel, width, 88);
    }

    static void layoutSize(final View view, final int width, final int height) {
        view.forceLayout();
        ParchmentViewTestFixtures.layoutExactly(view, width, height);
    }

    AbstractAdapterView<?, ?> host() {
        return mCarousel;
    }

    View tile(final int pos) {
        final View tile = host().sceneLayout().getViewForPosition(pos);
        assertNotNull("tile " + pos, tile);
        return tile;
    }

    Stripe source(final int pos) {
        return tile(pos).findViewById(SOURCE);
    }

    void tap(final int x) {
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            final MotionEvent e = MotionEvent.obtain(1, 2 + action, action, x, 30, 0);
            mCarousel.dispatchTouchEvent(e);
            e.recycle();
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
    }

    void assertPixel(final int pos, final int local) {
        final View row = tile(pos);
        final Bitmap bitmap =
                Bitmap.createBitmap(
                        mCarousel.getWidth(), mCarousel.getHeight(), Bitmap.Config.ARGB_8888);
        mCarousel.draw(new Canvas(bitmap));
        final int sourcePixel = (source(pos).getWidth() - row.getWidth()) / 2 + local;
        assertEquals(Stripe.color(sourcePixel), bitmap.getPixel(row.getLeft() + local, 30));
    }

    static void assertDirection(final Stripe card, final int expected) {
        assertEquals(expected, card.mMeasuredDirection);
        assertEquals(expected, card.getLayoutDirection());
    }

    Stripe prefetchNextPreview(final Cards cards, final boolean rtl) {
        mCarousel.setItemViewCacheSize(3);
        mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int displacement = rtl ? STEP : -STEP;
        final int logicalDisplacement = layout.axisDelta(displacement);
        final int position = 2;
        assertNull(layout.getViewForPosition(position));
        assertEquals(position, layout.mPrefetch.adjacentPosition(logicalDisplacement));
        assertNull(recycler.peekBoundView(position));
        final int binds = cards.mBinds;
        layout.mPrefetch.prefetchAdjacent(logicalDisplacement, Long.MAX_VALUE);
        final View cached = recycler.peekBoundView(position);
        assertNotNull(cached);
        assertNull(cached.getParent());
        final View content = CarouselWindow.contentOf(cached);
        assertEquals(binds + 1, cards.mBinds);
        assertEquals(FULL_WIDTH, content.getMeasuredWidth());
        assertEquals(displacement, host().scrollForInput(displacement));
        assertNull(recycler.peekBoundView(position));
        assertSame(cached, tile(position));
        assertSame(content, source(position));
        assertEquals(binds + 1, cards.mBinds);
        return openPreview(position, rtl);
    }

    Stripe openPreview(final int position, final boolean rtl) {
        assertPreview(position, rtl);
        final View window = tile(position);
        final Stripe card = source(position);
        final int binds = card.mBinds;
        final int measures = card.mMeasures;
        final int layouts = card.mLayouts;
        final int drag = rtl ? STEP / 2 : -STEP / 2;
        assertEquals(drag, host().scrollForInput(drag));
        assertSame(window, tile(position));
        assertSame(card, source(position));
        assertEquals(145, window.getWidth());
        assertEquals(FULL_WIDTH, card.getWidth());
        assertEquals(binds, card.mBinds);
        assertEquals(measures, card.mMeasures);
        assertEquals(layouts, card.mLayouts);
        assertPixel(position, 1);
        return card;
    }

    void assertPreview(final int position, final boolean rtl) {
        final View window = tile(position);
        assertTrue("Preview was " + window.getClass().getName(), window instanceof CarouselWindow);
        final Stripe card = source(position);
        assertNotNull(card);
        assertSame(mCarousel, window.getParent());
        assertSame(card, CarouselWindow.contentOf(window));
        assertSame(window, card.getParent());
        assertEquals(position, card.mPosition);
        assertEquals(FULL_WIDTH, window.getMeasuredWidth());
        assertEquals(FULL_WIDTH, card.getMeasuredWidth());
        assertEquals(FULL_WIDTH, card.getWidth());
        assertEquals(PREVIEW_WIDTH, window.getWidth());
        assertEquals(rtl ? 7 : 259, window.getLeft());
        assertEquals((PREVIEW_WIDTH - FULL_WIDTH) / 2, card.getLeft());
        assertDirection(card, rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        assertPixel(position, 1);
        assertPixel(position, PREVIEW_WIDTH - 3);
    }

    Stripe recycleDonor() {
        final LayoutManager<?> layout = host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int width = layout.prefetchWidthMeasureSpec(6);
        final int height = layout.prefetchHeightMeasureSpec(6);
        final View donor = recycler.getView(mCarousel, 6, width, height);
        final Stripe content = (Stripe) CarouselWindow.contentOf(donor);
        recycler.recycle(donor);
        assertNull(content.getParent());
        return content;
    }

    static void dispatchTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static void dispatchMultiTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final int[] ids,
            final float[] xs,
            final float[] ys) {
        final int count = ids.length;
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = ids[i];
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xs[i];
            coords[i].y = ys[i];
            coords[i].pressure = 1f;
            coords[i].size = 1f;
        }
        final MotionEvent event =
                MotionEvent.obtain(
                        downTime, eventTime, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, 0,
                        0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static long performSwipe(
            final MaskedCarouselView<?> carousel,
            final boolean horizontal,
            final float fixedCross,
            final float startMain,
            final float endMain,
            final int steps,
            final long stepMillis,
            final boolean pauseBeforeUp) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(
                carousel,
                downTime,
                downTime,
                MotionEvent.ACTION_DOWN,
                horizontal ? startMain : fixedCross,
                horizontal ? fixedCross : startMain);
        long t = downTime;
        for (int i = 1; i <= steps; i++) {
            t += stepMillis;
            final float main = startMain + (endMain - startMain) * ((float) i / steps);
            dispatchTouch(
                    carousel,
                    downTime,
                    t,
                    MotionEvent.ACTION_MOVE,
                    horizontal ? main : fixedCross,
                    horizontal ? fixedCross : main);
        }
        final long releaseScroll = carousel.getScrollOffsetPixels();
        final float upMain;
        if (pauseBeforeUp) {
            t += 400L;
            dispatchTouch(
                    carousel,
                    downTime,
                    t,
                    MotionEvent.ACTION_MOVE,
                    horizontal ? endMain : fixedCross,
                    horizontal ? fixedCross : endMain);
            t += 5L;
            upMain = endMain;
        } else {
            t += stepMillis;
            upMain = endMain + (endMain - startMain) / steps;
        }
        dispatchTouch(
                carousel,
                downTime,
                t,
                MotionEvent.ACTION_UP,
                horizontal ? upMain : fixedCross,
                horizontal ? fixedCross : upMain);
        return releaseScroll;
    }

    static void driveToRest(
            final AbstractAdapterView<?, ?> view, final int width, final int height) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        for (int frame = 0; frame < 400; frame++) {
            if (view.currentScrollState() == ScrollState.idle) {
                break;
            }
            now += 8_333_333L;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(view, width, height);
    }

    static class Cards extends IncrementalAdapter {
        int mCount = 80, mBase = 100, mBinds, mClicked = -1, mReused;
        int mDirection = View.LAYOUT_DIRECTION_INHERIT;
        boolean mTouchFocusable, mControls;

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int pos) {
            return getItemId(pos);
        }

        @Override
        public long getItemId(final int pos) {
            return mBase + (long) pos;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int pos, final View convert, final ViewGroup parent) {
            mBinds++;
            if (convert != null) {
                assertNull(convert.getParent());
                mReused++;
            }
            if (mControls) return convert == null ? new Controls(parent.getContext()) : convert;
            final Stripe row =
                    convert == null ? new Stripe(parent.getContext(), this) : (Stripe) convert;
            row.mBinds++;
            row.mPosition = pos;
            return row;
        }
    }

    static class FactoryCards extends Cards implements TypedViewFactory {
        @Override
        public View createView(final Context context, final ViewGroup parent, final int type) {
            return new TrackedStripe(context, this);
        }
    }

    static final class StagedCards extends FactoryCards implements StagedAdapter {
        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            assertSame(view, super.getView(position, view, parent));
            ((TrackedStripe) view).mEvents.add("bind " + position);
        }
    }

    static final class TrackedStripe extends Stripe implements RowLifecycle {
        final ArrayList<String> mEvents = new ArrayList<>();

        TrackedStripe(final Context context, final Cards cards) {
            super(context, cards);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    static final class Controls extends FrameLayout {
        final View mLeading;
        final View mCenter;
        final TextView mLabel;

        Controls(final Context context) {
            super(context);
            mLeading = new View(context);
            mCenter = new View(context);
            mLabel = new TextView(context);
            mLabel.setTextSize(20);
            mLabel.setText("Coastal photographs");
            addView(mLabel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            mLeading.setFocusableInTouchMode(true);
            mCenter.setFocusableInTouchMode(true);
            addView(mLeading, new LayoutParams(15, 30, Gravity.LEFT | Gravity.BOTTOM));
            addView(mCenter, new LayoutParams(15, 30, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        }
    }

    static class Stripe extends View implements View.OnClickListener {
        private final Cards mCards;
        private final Paint mPaint = new Paint();
        int mBinds;
        int mPosition, mMeasures, mLayouts;
        int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            super.onLayout(changed, left, top, right, bottom);
        }

        Stripe(final Context context, final Cards cards) {
            super(context);
            mCards = cards;
            if (cards.mDirection != LAYOUT_DIRECTION_INHERIT) setLayoutDirection(cards.mDirection);
            setId(SOURCE);
            setFocusable(true);
            setFocusableInTouchMode(cards.mTouchFocusable);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(this);
            setLayoutParams(new ViewGroup.LayoutParams(242, 80));
        }

        @Override
        protected void onMeasure(final int w, final int h) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(w, h);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            for (int x = 0; x < getWidth(); x++) {
                mPaint.setColor(color(x));
                canvas.drawRect(x, 0, x + 1, getHeight(), mPaint);
            }
        }

        static int color(final int x) {
            return Color.rgb(x & 255, (x * 3) & 255, 17);
        }

        @Override
        public void onClick(final View view) {
            mCards.mClicked = mPosition;
        }
    }
}
