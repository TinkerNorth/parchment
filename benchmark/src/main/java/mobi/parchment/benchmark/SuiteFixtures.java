// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.OverScroller;
import android.widget.Scroller;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;

final class SuiteFixtures {
    static final int DEFAULT_ITEM_COUNT = 240;
    static final int CARD_WIDTH_PX = 64;
    static final int CARD_HEIGHT_PX = 128;
    static final int VIEWPORT_WIDTH_PX = 480;
    static final int VIEWPORT_HEIGHT_PX = 128;
    static final int PAGE_VIEWPORT_WIDTH_PX = 240;
    static final long FRAME_MS = 16L;

    private static final int FLING_VELOCITY_START = 2400;
    private static final int FLING_VELOCITY_END = 2600;
    private static final float TEXT_SIZE_TOLERANCE_PX = 0.75f;
    private static final float GESTURE_ORIGIN_HIGH = 160f;
    private static final float GESTURE_ORIGIN_LOW = 40f;
    private static final long MOVE_EVENT_DELTA_MS = 10L;

    private static final String[] SHORT_TITLES = {"Harbour", "Courtyard", "Gallery", "Pavilion"};

    private static final String[] VARIABLE_SNIPPETS = {
        "Short note.",
        "Guided walk through the afternoon printmaking exhibition.",
        "Browse local ceramics, hand-bound editions, and archival woodblock maps in the north"
                + " wing.",
        "المعرض مفتوح للجميع · Community studio open house with letterpress proofs and live"
                + " bindings."
    };

    private SuiteFixtures() {}

    static String itemText(
            final int position,
            final int revision,
            final ReleaseSuiteConfig.ContentProfile profile,
            final boolean heading) {
        if (heading) {
            return "Section " + position + " · rev " + revision;
        }
        final int titleIndex = Math.floorMod(position, SHORT_TITLES.length);
        final String base = SHORT_TITLES[titleIndex] + " " + position + " · r" + revision;
        if (profile == ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT) {
            final int snippetIndex = Math.floorMod(position, VARIABLE_SNIPPETS.length);
            return base + "\n" + VARIABLE_SNIPPETS[snippetIndex];
        }
        return base;
    }

    static Context configuredContext(
            final Context base,
            final ReleaseSuiteConfig.Direction direction,
            final float fontScale) {
        final Configuration updated = new Configuration(base.getResources().getConfiguration());
        updated.fontScale = fontScale;
        final Locale locale =
                direction == ReleaseSuiteConfig.Direction.RTL
                        ? Locale.forLanguageTag("ar")
                        : Locale.US;
        updated.setLayoutDirection(locale);
        return base.createConfigurationContext(updated);
    }

    static int dpToPx(final Context context, final int dp) {
        final DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        final float scaled = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, metrics);
        return Math.round(scaled);
    }

    static void applyLayoutDirection(
            final View view, final ReleaseSuiteConfig.Direction direction) {
        final int androidDirection =
                direction == ReleaseSuiteConfig.Direction.RTL
                        ? View.LAYOUT_DIRECTION_RTL
                        : View.LAYOUT_DIRECTION_LTR;
        view.setLayoutDirection(androidDirection);
    }

    static void measureAndLayout(final View view, final int widthPx, final int heightPx) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, widthPx, heightPx);
    }

    static TrackedViews.TrackedListView inflateTrackedList(
            final Context context, final ViewGroup parent, final int layoutRes) {
        final View inflated = LayoutInflater.from(context).inflate(layoutRes, parent, false);
        return (TrackedViews.TrackedListView) inflated;
    }

    static TrackedViews.TrackedGridView inflateTrackedGrid(
            final Context context, final ViewGroup parent, final int layoutRes) {
        final View inflated = LayoutInflater.from(context).inflate(layoutRes, parent, false);
        return (TrackedViews.TrackedGridView) inflated;
    }

    static TrackedViews.TrackedGridPatternView inflateTrackedPattern(
            final Context context, final ViewGroup parent, final int layoutRes) {
        final View inflated = LayoutInflater.from(context).inflate(layoutRes, parent, false);
        return (TrackedViews.TrackedGridPatternView) inflated;
    }

    static int matchedFlingVelocity(final Context context) {
        final Scroller legacy = new Scroller(context);
        final OverScroller modern = new OverScroller(context);
        for (int velocity = FLING_VELOCITY_START; velocity < FLING_VELOCITY_END; velocity++) {
            legacy.forceFinished(true);
            modern.forceFinished(true);
            legacy.fling(0, 0, -velocity, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0);
            modern.fling(0, 0, velocity, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0);
            if (-legacy.getFinalX() == modern.getFinalX()) {
                return velocity;
            }
        }
        return FLING_VELOCITY_START;
    }

    static boolean dispatchTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            return target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static List<TrackedViews.SuiteCardView> visibleCards(final ViewGroup host) {
        final int hostWidth = host.getWidth();
        final int hostHeight = host.getHeight();
        final List<TrackedViews.SuiteCardView> visible = new ArrayList<>();
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (!(child instanceof TrackedViews.SuiteCardView)) {
                continue;
            }
            final boolean intersectsX = child.getRight() > 0 && child.getLeft() < hostWidth;
            final boolean intersectsY = child.getBottom() > 0 && child.getTop() < hostHeight;
            if (intersectsX && intersectsY) {
                visible.add((TrackedViews.SuiteCardView) child);
            }
        }
        return visible;
    }

    static TrackedViews.SuiteCardView firstLogicalVisibleCard(
            final ViewGroup host, final boolean rtl) {
        final List<TrackedViews.SuiteCardView> visible = visibleCards(host);
        if (visible.isEmpty()) {
            return null;
        }
        TrackedViews.SuiteCardView best = visible.get(0);
        for (int index = 1; index < visible.size(); index++) {
            final TrackedViews.SuiteCardView candidate = visible.get(index);
            if (rtl) {
                if (candidate.getRight() > best.getRight()) {
                    best = candidate;
                }
            } else {
                if (candidate.getLeft() < best.getLeft()) {
                    best = candidate;
                }
            }
        }
        return best;
    }

    static int horizontalLogicalOffset(
            final ViewGroup host, final int itemWidth, final boolean rtl) {
        final TrackedViews.SuiteCardView first = firstLogicalVisibleCard(host, rtl);
        if (first == null) {
            return -1;
        }
        if (rtl) {
            final int startEdge = host.getWidth() - host.getPaddingRight();
            final int scrolledPastStart = first.getRight() - startEdge;
            return first.mPosition * itemWidth + scrolledPastStart;
        }
        final int startEdge = host.getPaddingLeft();
        final int scrolledPastStart = startEdge - first.getLeft();
        return first.mPosition * itemWidth + scrolledPastStart;
    }

    static boolean verifyHorizontalListGeometry(
            final ViewGroup host,
            final int itemWidth,
            final int itemHeight,
            final int itemCount,
            final boolean rtl) {
        final List<TrackedViews.SuiteCardView> visible = visibleCards(host);
        if (visible.isEmpty()) {
            return false;
        }
        if (rtl) {
            Collections.sort(visible, new RightEdgeDescendingComparator());
        } else {
            Collections.sort(visible, new LeftEdgeAscendingComparator());
        }
        final int viewportLeft = host.getPaddingLeft();
        final int viewportRight = host.getWidth() - host.getPaddingRight();
        for (int index = 0; index < visible.size(); index++) {
            final TrackedViews.SuiteCardView card = visible.get(index);
            if (card.getWidth() != itemWidth || card.getHeight() != itemHeight) {
                return false;
            }
            if (card.mPosition < 0 || card.mPosition >= itemCount) {
                return false;
            }
            if (index > 0) {
                final TrackedViews.SuiteCardView prev = visible.get(index - 1);
                if (card.mPosition != prev.mPosition + 1) {
                    return false;
                }
                if (rtl) {
                    if (card.getRight() != prev.getLeft()) {
                        return false;
                    }
                } else {
                    if (card.getLeft() != prev.getRight()) {
                        return false;
                    }
                }
            }
        }
        final TrackedViews.SuiteCardView leading = visible.get(0);
        final TrackedViews.SuiteCardView trailing = visible.get(visible.size() - 1);
        if (rtl) {
            final boolean coversStart = leading.getRight() >= viewportRight;
            final boolean coversEnd =
                    trailing.getLeft() <= viewportLeft || trailing.mPosition == itemCount - 1;
            return coversStart && coversEnd;
        }
        final boolean coversStart = leading.getLeft() <= viewportLeft;
        final boolean coversEnd =
                trailing.getRight() >= viewportRight || trailing.mPosition == itemCount - 1;
        return coversStart && coversEnd;
    }

    static boolean verifyAccessibilityParity(
            final ViewGroup host, final float expectedFontScale, final boolean checkHeading) {
        if (!verifyHostAccessibility(host)) {
            return false;
        }
        final List<TrackedViews.SuiteCardView> visible = visibleCards(host);
        if (visible.isEmpty()) {
            return false;
        }
        final DisplayMetrics metrics = host.getResources().getDisplayMetrics();
        final float expectedPx =
                TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_SP, TrackedViews.CARD_TEXT_SIZE_SP, metrics);
        final float configScale = host.getResources().getConfiguration().fontScale;
        if (Math.abs(configScale - expectedFontScale) > 0.01f) {
            return false;
        }
        for (final TrackedViews.SuiteCardView card : visible) {
            if (!verifyCardAccessibility(card, expectedPx, checkHeading)) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyHostAccessibility(final ViewGroup host) {
        final AccessibilityNodeInfo hostNode = host.createAccessibilityNodeInfo();
        if (hostNode == null) {
            return false;
        }
        final boolean hasCollectionInfo = hostNode.getCollectionInfo() != null;
        final boolean isScrollable = hostNode.isScrollable();
        return hasCollectionInfo || isScrollable;
    }

    private static boolean verifyCardAccessibility(
            final TrackedViews.SuiteCardView card,
            final float expectedTextPx,
            final boolean checkHeading) {
        if (!card.isImportantForAccessibility()) {
            return false;
        }
        final AccessibilityNodeInfo node = card.createAccessibilityNodeInfo();
        if (node == null || !node.isScreenReaderFocusable()) {
            return false;
        }
        final CharSequence description = node.getContentDescription();
        final CharSequence labelText = card.labelView().getText();
        if (description == null || labelText == null) {
            return false;
        }
        if (!labelText.toString().contentEquals(description)) {
            return false;
        }
        if (checkHeading && node.isHeading() != card.mHeading) {
            return false;
        }
        final float actualPx = card.labelView().getTextSize();
        return Math.abs(actualPx - expectedTextPx) <= TEXT_SIZE_TOLERANCE_PX;
    }

    static boolean verifyFocusParity(final ViewGroup host) {
        final List<TrackedViews.SuiteCardView> visible = visibleCards(host);
        if (visible.isEmpty()) {
            return false;
        }
        final TrackedViews.SuiteCardView target = visible.get(0);
        final boolean granted = target.requestFocus();
        if (!granted) {
            return false;
        }
        final View focused = host.findFocus();
        return focused == target;
    }

    static long uptimeMillis() {
        return SystemClock.uptimeMillis();
    }

    static final class ControllerDrag {
        private final ChildTouchGestureListener mController;
        private final boolean mVertical;
        private MotionEvent mDown;
        private MotionEvent mMove;
        private boolean mActive;

        ControllerDrag(final ChildTouchGestureListener controller, final boolean vertical) {
            mController = controller;
            mVertical = vertical;
        }

        void scroll(final int dx, final int dy) {
            if (dx == 0 && dy == 0) {
                return;
            }
            if (!mActive) {
                final long now = uptimeMillis();
                final float downX = mVertical ? GESTURE_ORIGIN_LOW : GESTURE_ORIGIN_HIGH;
                final float downY = mVertical ? GESTURE_ORIGIN_HIGH : GESTURE_ORIGIN_LOW;
                mDown = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, downX, downY, 0);
                mMove =
                        MotionEvent.obtain(
                                now,
                                now + MOVE_EVENT_DELTA_MS,
                                MotionEvent.ACTION_MOVE,
                                GESTURE_ORIGIN_LOW,
                                GESTURE_ORIGIN_LOW,
                                0);
                mController.onDown(mDown);
                mActive = true;
            }
            mController.onScroll(mDown, mMove, dx, dy);
        }

        void release() {
            if (!mActive) {
                return;
            }
            mController.onUp();
            mActive = false;
            if (mDown != null) {
                mDown.recycle();
                mDown = null;
            }
            if (mMove != null) {
                mMove.recycle();
                mMove = null;
            }
        }
    }

    static final class LeftEdgeAscendingComparator
            implements Comparator<TrackedViews.SuiteCardView> {
        @Override
        public int compare(
                final TrackedViews.SuiteCardView left, final TrackedViews.SuiteCardView right) {
            return Integer.compare(left.getLeft(), right.getLeft());
        }
    }

    static final class RightEdgeDescendingComparator
            implements Comparator<TrackedViews.SuiteCardView> {
        @Override
        public int compare(
                final TrackedViews.SuiteCardView left, final TrackedViews.SuiteCardView right) {
            return Integer.compare(right.getRight(), left.getRight());
        }
    }

    static final class TopEdgeAscendingComparator
            implements Comparator<TrackedViews.SuiteCardView> {
        @Override
        public int compare(
                final TrackedViews.SuiteCardView left, final TrackedViews.SuiteCardView right) {
            final int byTop = Integer.compare(left.getTop(), right.getTop());
            if (byTop != 0) {
                return byTop;
            }
            return Integer.compare(left.getLeft(), right.getLeft());
        }
    }

    static final class FixedCardAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mCardWidth;
        private final int mCardHeight;
        private final ReleaseSuiteConfig.ContentProfile mProfile;
        private final SuiteCounters mCounters;
        private final boolean mVerticalExtent;

        FixedCardAdapter(
                final int count,
                final int cardWidth,
                final int cardHeight,
                final ReleaseSuiteConfig.ContentProfile profile,
                final SuiteCounters counters,
                final boolean verticalExtent) {
            mCount = count;
            mCardWidth = cardWidth;
            mCardHeight = cardHeight;
            mProfile = profile;
            mCounters = counters;
            mVerticalExtent = verticalExtent;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TrackedViews.SuiteCardView card;
            if (convertView instanceof TrackedViews.SuiteCardView) {
                card = (TrackedViews.SuiteCardView) convertView;
            } else {
                card = new TrackedViews.SuiteCardView(parent.getContext());
                card.setCounters(mCounters);
                card.setLayoutParams(new ViewGroup.LayoutParams(mCardWidth, mCardHeight));
                mCounters.mCreates++;
            }
            final String text = itemText(position, 0, mProfile, false);
            card.bindContent(position, position, 0, text, false);
            mCounters.mBinds++;
            return card;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            mCounters.mMetadataReads++;
            return mVerticalExtent ? mCardHeight : mCardWidth;
        }
    }

    static final class CardViewHolder extends RecyclerView.ViewHolder {
        final TrackedViews.SuiteCardView mCard;

        CardViewHolder(final TrackedViews.SuiteCardView card) {
            super(card);
            mCard = card;
        }
    }

    static final class FixedCardRecyclerAdapter extends RecyclerView.Adapter<CardViewHolder> {
        private final int mCount;
        private final int mCardWidth;
        private final int mCardHeight;
        private final ReleaseSuiteConfig.ContentProfile mProfile;
        private final SuiteCounters mCounters;

        FixedCardRecyclerAdapter(
                final int count,
                final int cardWidth,
                final int cardHeight,
                final ReleaseSuiteConfig.ContentProfile profile,
                final SuiteCounters counters) {
            mCount = count;
            mCardWidth = cardWidth;
            mCardHeight = cardHeight;
            mProfile = profile;
            mCounters = counters;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public CardViewHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final TrackedViews.SuiteCardView card =
                    new TrackedViews.SuiteCardView(parent.getContext());
            card.setCounters(mCounters);
            card.setLayoutParams(new RecyclerView.LayoutParams(mCardWidth, mCardHeight));
            mCounters.mCreates++;
            return new CardViewHolder(card);
        }

        @Override
        public void onBindViewHolder(final CardViewHolder holder, final int position) {
            final String text = itemText(position, 0, mProfile, false);
            holder.mCard.bindContent(position, position, 0, text, false);
            mCounters.mBinds++;
        }
    }

    static final class WorkloadOutcome {
        final int mScrollDistancePx;
        final double mInputToVisibleMs;
        final double mTimeToSettleMs;
        final boolean mGeometryParity;
        final boolean mFocusParity;
        final boolean mAccessibilityParity;
        final boolean mSettled;
        final Map<String, Object> mCapabilities;

        WorkloadOutcome(
                final int scrollDistancePx,
                final double inputToVisibleMs,
                final double timeToSettleMs,
                final boolean geometryParity,
                final boolean focusParity,
                final boolean accessibilityParity,
                final boolean settled,
                final Map<String, Object> capabilities) {
            mScrollDistancePx = scrollDistancePx;
            mInputToVisibleMs = inputToVisibleMs;
            mTimeToSettleMs = timeToSettleMs;
            mGeometryParity = geometryParity;
            mFocusParity = focusParity;
            mAccessibilityParity = accessibilityParity;
            mSettled = settled;
            mCapabilities = Collections.unmodifiableMap(new LinkedHashMap<>(capabilities));
        }
    }

    interface FrameDriver {
        void advanceFrameMillis(long millis);
    }
}
