// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import mobi.parchment.benchmark.Phase14GraphicsScenarios.BenchmarkCarouselView;
import mobi.parchment.benchmark.Phase14GraphicsScenarios.ControllableListView;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.BenchmarkInspection;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.json.JSONException;
import org.json.JSONObject;

final class ViewsTvWorkload extends ViewsWorkload {
    private static final int GRID_COLUMNS = 3;
    private static final long INTERVAL_NS = 60_000_000L;
    private static final int PRESSES = 100;
    private static final int HOPS = 5;
    private static final int ITEM_COUNT = 600;
    private final long[] mLatency = new long[PRESSES];
    private final boolean mGrid;
    private final boolean mCarousel;
    private final boolean mShelves;
    private AbstractAdapterView<?, ?> mHost;
    private ControllableListView mParent;
    private ViewsCards mCards;
    private int mPresses;
    private long mFirst;
    private long mDown;
    private long mLastPress;
    private int mPrevious;
    private int mHops;
    private int mRestores;
    private int mBeforePage = -1;
    private int mLastRepeatedIndex = -1;
    private int mMeasuresBeforePage;
    private int mLosses;
    private int mError;
    private float mVote;
    private int mMoves;

    ViewsTvWorkload(final String arm) {
        mGrid = "grid".equals(arm);
        mCarousel = "carousel".equals(arm);
        mShelves = "shelves".equals(arm);
    }

    @Override
    void install(final FrameLayout root) {
        final int height = dp(root, 220);
        final int width = dp(root, mCarousel ? 340 : 240);
        mCards = new ViewsCards(ITEM_COUNT, width, height, mCarousel ? 0 : dp(root, 16), true);
        if (mGrid) {
            final GridView<ViewsCards> grid =
                    new GridView<>(root.getContext(), Orientation.vertical, SnapPosition.center);
            grid.setFixedLaneCount(GRID_COLUMNS);
            grid.setAdapter(mCards);
            mHost = grid;
        } else if (mCarousel) {
            final BenchmarkCarouselView carousel = ViewsCards.carousel(root, true, false);
            carousel.setAdapter(mCards);
            mHost = carousel;
        } else {
            final ControllableListView list = horizontal(root, mCards);
            mHost = list;
            if (mShelves) {
                mParent =
                        (ControllableListView)
                                LayoutInflater.from(root.getContext())
                                        .inflate(R.layout.phase14_vertical_list, root, false);
                mParent.setAdapter(
                        new Shelves(
                                list,
                                horizontal(
                                        root,
                                        new ViewsCards(
                                                ITEM_COUNT, width, height, dp(root, 16), true)),
                                height));
            }
        }
        if (mGrid) mHost.setFocusAlignment(SnapAlignment.CENTER);
        root.addView(
                mShelves ? mParent : mHost,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        mGrid ? FrameLayout.LayoutParams.MATCH_PARENT : height * (mShelves ? 2 : 1),
                        Gravity.CENTER));
    }

    private static ControllableListView horizontal(final FrameLayout root, final ViewsCards cards) {
        final ControllableListView list = ViewsCards.horizontal(root);
        list.setAdapter(cards);
        list.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        list.setFocusAlignment(SnapAlignment.CENTER);
        return list;
    }

    @Override
    boolean ready() {
        return mHost.getChildCount() > 0;
    }

    @Override
    void warmup(final int frame) {
        if (frame == 0) {
            require(!mHost.isInTouchMode(), "D-pad requires non-touch input");
            require(
                    BenchmarkInspection.item(mHost, 0).requestFocus(),
                    "Could not focus first item");
        }
    }

    @Override
    boolean advance(final long vsync) {
        observeFocus();
        if (mFirst == 0L) {
            mFirst = vsync;
            mDown = SystemClock.uptimeMillis();
        }
        if (mLastPress != 0) {
            measureMove(vsync);
        }
        if (mPresses < PRESSES) {
            if (vsync >= mFirst + mPresses * INTERVAL_NS) {
                mPrevious = position();
                send(mHost, KeyEvent.ACTION_DOWN, axisKey(), mPresses, mDown);
                mLastPress = vsync;
                mPresses++;
                observeFocus();
            }
            return false;
        }
        if (vsync < mFirst + PRESSES * INTERVAL_NS) return false;
        if (mDown != 0) {
            mLastRepeatedIndex = position();
            send(mHost, KeyEvent.ACTION_UP, axisKey(), 0, mDown);
            mDown = 0;
            mLastPress = 0;
        }
        if (mShelves && mHops < HOPS * 2) {
            hop();
            return false;
        }
        if (mBeforePage < 0) {
            verifyRestoration();
            mBeforePage = position();
            mMeasuresBeforePage = mCards.mMeasures;
            tap(mHost, KeyEvent.KEYCODE_PAGE_DOWN);
            return false;
        }
        require(position() > mBeforePage, "PageDown did not advance");
        checkPivot();
        return true;
    }

    private void measureMove(final long vsync) {
        final int current = position();
        if (current != mPrevious) {
            require(
                    current == mPrevious + (mGrid ? GRID_COLUMNS : 1),
                    "Repeat skipped a focus target");
            mLatency[mMoves++] = vsync - mLastPress;
            checkPivot();
            mLastPress = 0L;
        }
    }

    private void observeFocus() {
        final View root = mShelves ? mParent : mHost;
        if (root.findFocus() == null) mLosses++;
        if (Build.VERSION.SDK_INT >= 35) {
            final float vote = mHost.getRequestedFrameRate();
            if (Float.isNaN(vote)) return;
            if (!BenchmarkTelemetry.isTvRateAllowed(vote, mHost.getDisplay().getRefreshRate())) {
                throw new IllegalStateException(
                        "Excessive frame rate vote " + vote + " at press " + mPresses);
            }
            mVote = Math.max(mVote, vote);
        }
    }

    private void checkPivot() {
        final View child = mHost.getFocusedChild();
        if (child == null) {
            mLosses++;
            return;
        }
        final int delta =
                mGrid
                        ? child.getTop() + child.getBottom() - mHost.getHeight()
                        : child.getLeft() + child.getRight() - mHost.getWidth();
        mError = Math.max(mError, Math.round(Math.abs(delta) / 2f));
        if (mCarousel)
            require(!BenchmarkInspection.cropped(child), "Focused preview still cropped");
    }

    private int axisKey() {
        return mGrid ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private int position() {
        return mHost.getPositionForView(mHost.findFocus());
    }

    private void verifyRestoration() {
        if (mHops > 0 && mHops % 2 == 0) {
            require(position() == mPrevious && mHost.hasFocus(), "Shelf did not restore focus");
            if (position() == mPrevious) mRestores++;
        }
    }

    private void hop() {
        final boolean down = mHops % 2 == 0;
        if (down) {
            verifyRestoration();
            mPrevious = position();
        } else {
            require(
                    mParent.getPositionForView(mParent.findFocus()) == 1,
                    "Shelf hop did not advance");
        }
        tap(mParent, down ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        mHops++;
    }

    private static void tap(final View host, final int key) {
        final long now = SystemClock.uptimeMillis();
        send(host, KeyEvent.ACTION_DOWN, key, 0, now);
        send(host, KeyEvent.ACTION_UP, key, 0, now);
    }

    private static void send(
            final View host, final int action, final int key, final int repeat, final long down) {
        final long eventTime =
                action == KeyEvent.ACTION_DOWN ? down + repeat * 60L : SystemClock.uptimeMillis();
        host.dispatchKeyEvent(
                new KeyEvent(
                        down,
                        eventTime,
                        action,
                        key,
                        repeat,
                        0,
                        KeyEvent.KEYCODE_UNKNOWN,
                        0,
                        0,
                        InputDevice.SOURCE_DPAD));
    }

    @Override
    void report(final JSONObject result, final Phase14FrameCollector frames) throws JSONException {
        // The native input router accepts every other 60 ms repeat under its 90 ms throttle.
        require(mMoves == PRESSES / 2, "Unexpected throttled movement count");
        require(
                mLastRepeatedIndex == mMoves * (mGrid ? GRID_COLUMNS : 1),
                "Unexpected focus target");
        require(mError <= 2 && mLosses == 0, "Focus lost or off keyline");
        Arrays.sort(mLatency, 0, mMoves);
        result.put("repeatCount", mPresses);
        result.put("focusMoves", mMoves);
        result.put("lastRepeatedIndex", mLastRepeatedIndex);
        result.put("focusLossCount", mLosses);
        result.put("restoreCount", mRestores);
        result.put("pageAdvanced", position() > mBeforePage);
        result.put("pivotErrorPx", mError);
        result.put("beyondBoundsRemeasureCount", mCards.mMeasures - mMeasuresBeforePage);
        result.put("arrVoteHz", Build.VERSION.SDK_INT >= 35 ? mVote : JSONObject.NULL);
        result.put(
                "keyEventToFocusSettleMsP50",
                Phase14FrameCollector.percentileMs(mLatency, mMoves, 0.50));
        result.put(
                "keyEventToFocusSettleMsP95",
                Phase14FrameCollector.percentileMs(mLatency, mMoves, 0.95));
        if (!mGrid && !mCarousel) ViewsFlingWorkload.inspectLayers(result, mHost);
    }

    private static final class Shelves extends BaseAdapter {
        private final View[] mRows;

        Shelves(final View first, final View second, final int height) {
            mRows = new View[] {first, second};
            for (final View row : mRows) {
                row.setLayoutParams(
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            }
        }

        @Override
        public int getCount() {
            return mRows.length;
        }

        @Override
        public Object getItem(final int position) {
            return mRows[position];
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return mRows[position];
        }
    }
}
