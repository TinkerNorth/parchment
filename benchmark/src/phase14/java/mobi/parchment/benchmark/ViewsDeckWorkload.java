// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.BenchmarkInspection;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.SnapPosition;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.json.JSONException;
import org.json.JSONObject;

final class ViewsDeckWorkload extends ViewsWorkload
        implements CardDeckTouchController.OnCardDismissedListener,
                CardDeckTouchController.OnCardUndoListener {
    private static final int CYCLES = 10;
    private static final int PARTIAL = 18;
    private static final int COMMIT = 20;

    private enum Stage {
        DOWN,
        PEEL,
        RELEASE,
        SETTLE,
        UNDO
    }

    private final CardDeckTouchController mDeck = new CardDeckTouchController();
    private final long[] mDragStarts = new long[2 * CYCLES];
    private final long[] mReleases = new long[2 * CYCLES];
    private final long[] mSettled = new long[2 * CYCLES];
    private final long[] mSnapBack = new long[CYCLES];
    private final long[] mUndo = new long[CYCLES];
    private ListView<ViewsCards> mHost;
    private ViewsCards mCards;
    private Stage mStage = Stage.DOWN;
    private int mPass;
    private int mDragFrame;
    private int mMoves;
    private float mX;
    private float mY;
    private float mDelta;
    private long mDown;
    private int mDismissals;
    private int mRestores;
    private long mUndoStarted;
    private float mResidual;

    @Override
    void install(final FrameLayout root) {
        final int width = dp(root, 240);
        final int height = dp(root, 320);
        mCards = new ViewsCards(60, width, height, dp(root, 20), false);
        mHost = new ListView<>(root.getContext(), Orientation.vertical, SnapPosition.center);
        mHost.setAdapter(mCards);
        mHost.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        mHost.setItemAnimationsEnabled(false);
        root.addView(mHost, new FrameLayout.LayoutParams(width, height * 3, Gravity.CENTER));
        mDeck.setOnCardDismissedListener(this);
        mDeck.setOnCardUndoListener(this);
        mDeck.attach(mHost);
        mDeck.setDismissVelocityThresholdPxPerSecond(Float.MAX_VALUE);
    }

    @Override
    boolean ready() {
        return mHost.getChildCount() > 0;
    }

    @Override
    void warmup(final int frame) {
        if (frame == 0) mHost.scrollToPosition(0);
    }

    @Override
    boolean advance(final long vsync) {
        final boolean commit = (mPass & 1) != 0;
        switch (mStage) {
            case DOWN:
                verifyTop(0);
                final View top = BenchmarkInspection.front(mHost);
                mX = (top.getLeft() + top.getRight()) * 0.5f;
                mY = (top.getTop() + top.getBottom()) * 0.5f;
                mDelta = top.getWidth() * (commit ? 0.55f : 0.25f);
                mDown = SystemClock.uptimeMillis();
                dispatch(MotionEvent.ACTION_DOWN, 0f);
                mDragFrame = 0;
                mStage = Stage.PEEL;
                break;
            case PEEL:
                if (mDragFrame == 0) mDragStarts[mPass] = vsync;
                mDragFrame++;
                mMoves++;
                final int frames = commit ? COMMIT : PARTIAL;
                dispatch(MotionEvent.ACTION_MOVE, (float) mDragFrame / frames);
                if (mDragFrame == frames) mStage = Stage.RELEASE;
                break;
            case RELEASE:
                require(mDeck.isDragging(), "No live peel");
                dispatch(MotionEvent.ACTION_UP, 1f);
                mReleases[mPass] = vsync;
                mStage = Stage.SETTLE;
                break;
            case SETTLE:
                if (busy()) break;
                mSettled[mPass] = vsync;
                if (!commit) {
                    require(!mDeck.canUndo(), "Partial peel dismissed a card");
                    verifyTop(0);
                    mSnapBack[mPass / 2] = vsync - mReleases[mPass];
                    mPass++;
                    mStage = Stage.DOWN;
                } else {
                    verifyTop(1);
                    if (mDeck.undoLastDismiss() == null) {
                        throw new IllegalStateException("Commit peel failed to dismiss");
                    }
                    mUndoStarted = vsync;
                    mStage = Stage.UNDO;
                }
                break;
            case UNDO:
                if (busy()) break;
                verifyTop(0);
                require(!mDeck.canUndo(), "Undo left dismissal history");
                mUndo[mPass / 2] = vsync - mUndoStarted;
                mPass++;
                mStage = Stage.DOWN;
                break;
        }
        return mPass == 2 * CYCLES;
    }

    private boolean busy() {
        return mDeck.isAnimating() || mDeck.isDragging() || mHost.isLayoutRequested();
    }

    private void verifyTop(final int expected) {
        final ViewsCards.Tile card = (ViewsCards.Tile) BenchmarkInspection.front(mHost);
        require(card.mBoundId == expected, "Wrong top card");
        mResidual =
                Math.max(
                        mResidual,
                        Math.max(
                                Math.abs(mDeck.getSwipeProgressX() * card.getWidth()),
                                Math.abs(mDeck.getSwipeProgressY() * card.getHeight())));
        require(mResidual == 0f, "Residual swipe after settle");
    }

    private void dispatch(final int action, final float progress) {
        final MotionEvent event =
                MotionEvent.obtain(
                        mDown, SystemClock.uptimeMillis(), action, mX + mDelta * progress, mY, 0);
        try {
            mHost.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Override
    public void onCardDismissed(
            final int position,
            final long id,
            final CardDeckTouchController.SwipeDirection direction) {
        require(
                position == 0
                        && id == 0
                        && direction == CardDeckTouchController.SwipeDirection.RIGHT,
                "Unexpected dismissal");
        mDismissals++;
        mCards.shiftTop(1);
        mHost.scrollToPosition(0);
    }

    @Override
    public void onCardUndo(
            final int position,
            final long id,
            final CardDeckTouchController.SwipeDirection direction) {
        require(
                position == 0
                        && id == 0
                        && direction == CardDeckTouchController.SwipeDirection.RIGHT,
                "Unexpected undo");
        mRestores++;
        mCards.shiftTop(0);
    }

    @Override
    void report(final JSONObject result, final Phase14FrameCollector frames) throws JSONException {
        require(mDismissals == CYCLES && mRestores == CYCLES, "Incomplete deck cycle");
        result.put("itemCount", mCards.getCount());
        result.put("cycleCount", mPass / 2);
        result.put("dismissCount", mDismissals);
        result.put("undoCount", mRestores);
        result.put("dragFrames", mMoves);
        result.put("topIndex", ((ViewsCards.Tile) BenchmarkInspection.front(mHost)).mBoundId);
        result.put("residualOffsetPx", mResidual);
        result.put(
                "allocatedBytesPerCycle",
                result.isNull("allocatedBytes")
                        ? JSONObject.NULL
                        : result.getDouble("allocatedBytes") / CYCLES);
        Arrays.sort(mSnapBack);
        Arrays.sort(mUndo);
        result.put(
                "snapBackSettleMsP95", Phase14FrameCollector.percentileMs(mSnapBack, CYCLES, 0.95));
        result.put("undoSettleMsP95", Phase14FrameCollector.percentileMs(mUndo, CYCLES, 0.95));
        frames.writeIntervalMetrics(result, "drag", mDragStarts, mReleases, mPass);
        frames.writeIntervalMetrics(result, "settle", mReleases, mSettled, mPass);
    }

    @Override
    public void destroy() {
        mDeck.detach();
    }
}
