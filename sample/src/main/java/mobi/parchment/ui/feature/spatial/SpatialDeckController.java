// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import mobi.parchment.data.SpatialCatalog.SpatialCard;
import mobi.parchment.domain.spatial.SpatialCardSizing;
import mobi.parchment.domain.spatial.SpatialGalleryState;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.CardDeckTouchController;

final class SpatialDeckController implements AutoCloseable {
    private static final float SWIPE_BADGE_GAIN = 1.6f;

    private final Activity mActivity;
    private final SpatialStageController mStage;
    private final SpatialGalleryState mState;
    private final SpatialCardSizing mSizing;
    private final Map<Long, SpatialCard> mCardsById;
    private final SpatialGalleryChrome mControls;
    @Nullable private final TvAudioEngine mAudio;
    private final boolean mTvMode;
    private final CardDeckTouchController mDeckController;
    private final DeckTouchCallbacks mDeckCallbacks;

    SpatialDeckController(
            final Activity activity,
            final SpatialStageController stage,
            final SpatialGalleryState state,
            final SpatialCardSizing sizing,
            final Map<Long, SpatialCard> cardsById,
            final SpatialGalleryChrome controls,
            @Nullable final TvAudioEngine audio,
            final boolean tvMode) {
        mActivity = activity;
        mStage = stage;
        mState = state;
        mSizing = sizing;
        mCardsById = cardsById;
        mControls = controls;
        mAudio = audio;
        mTvMode = tvMode;
        mDeckController = new CardDeckTouchController();
        mDeckController.setTapBackgroundToFocusEnabled(true);
        mDeckCallbacks = new DeckTouchCallbacks(this);
        mDeckController.setOnSwipeProgressListener(mDeckCallbacks);
        mDeckController.setOnCardDismissedListener(mDeckCallbacks);
        mDeckController.setOnCardUndoListener(mDeckCallbacks);
        mDeckController.setOnCardFocusListener(mDeckCallbacks);
    }

    CardDeckTouchController touchController() {
        return mDeckController;
    }

    void restoreState(@Nullable final Bundle state) {
        mDeckController.restoreState(state);
    }

    Bundle saveState() {
        return mDeckController.saveState();
    }

    void attach(final SpatialHostViews.BaseSpatialHostView host) {
        mDeckController.attach(host);
    }

    void detach() {
        if (mDeckController.isAttached()) {
            mDeckController.detach();
        }
    }

    @Override
    public void close() {
        mDeckController.close();
    }

    boolean canUndo() {
        return mDeckController.canUndo();
    }

    int undoCount() {
        return mDeckController.getDismissedCount();
    }

    void dismiss(final CardDeckTouchController.SwipeDirection direction) {
        mDeckController.dismiss(direction);
    }

    void handleCommand(final int viewId) {
        if (mStage.currentMode() != SpatialMode.CARD_DECK) {
            return;
        }
        if (viewId == R.id.spatial_deck_nope) {
            mDeckController.dismiss(CardDeckTouchController.SwipeDirection.LEFT);
        } else if (viewId == R.id.spatial_deck_like) {
            mDeckController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
        } else if (viewId == R.id.spatial_deck_super) {
            mDeckController.dismiss(CardDeckTouchController.SwipeDirection.UP);
        } else if (viewId == R.id.spatial_deck_undo) {
            performUndo();
        } else if (viewId == R.id.spatial_deck_reset || viewId == R.id.spatial_deck_empty_reset) {
            resetDeck();
        }
    }

    void performUndo() {
        mDeckController.undoLastDismiss();
    }

    void resetDeck() {
        mDeckController.clearUndoHistory();
        mDeckController.cancelActiveInteraction();
        mState.reset();
        mStage.updateSwipeBadges(0f, 0f, 0f);
        final SpatialCardAdapter adapter = mStage.activeAdapter();
        if (adapter != null) {
            adapter.setCards(resolveDeckCards());
        }
        centerTopCard();
        mStage.setLastActionText(mActivity.getString(R.string.spatial_action_reset));
        updateDeckChrome();
        if (mTvMode) {
            focusTopCardAfterRelayout();
        }
        mStage.updateStatusText();
    }

    void onCardDismissed(
            final long itemId, @NonNull final CardDeckTouchController.SwipeDirection direction) {
        final Long target = Long.valueOf(itemId);
        if (!mState.dismiss(target)) {
            return;
        }
        final boolean retainDeckFocus = mTvMode && !mStage.isFocusInChrome();
        final SpatialCardAdapter adapter = mStage.activeAdapter();
        if (adapter != null) {
            adapter.setCards(resolveDeckCards());
        }
        if (!mState.order().isEmpty()) {
            centerTopCard();
        }
        mStage.updateSwipeBadges(0f, 0f, 0f);
        final SpatialCard card = mCardsById.get(target);
        if (card != null) {
            mStage.setLastActionText(
                    mActivity.getString(
                            SpatialPresentation.dismissActionLabel(direction), card.mTitle));
        }
        playDeckDismissEarcon(direction);
        updateDeckChrome();
        if (retainDeckFocus) {
            if (mState.order().isEmpty()) {
                mControls.focusEmptyReset();
            } else {
                focusTopCardAfterRelayout();
            }
        }
        mStage.updateStatusText();
    }

    private void playDeckDismissEarcon(
            @NonNull final CardDeckTouchController.SwipeDirection direction) {
        if (mAudio == null) {
            return;
        }
        switch (direction) {
            case LEFT:
                mAudio.playDeckNope();
                break;
            case UP:
                mAudio.playDeckSuper();
                break;
            case RIGHT:
            case DOWN:
            case NONE:
            default:
                mAudio.playDeckLike();
                break;
        }
    }

    void onCardFocused(final long itemId) {
        final Long key = Long.valueOf(itemId);
        final int currentIndex = mState.order().indexOf(key);
        if (currentIndex < 0) {
            return;
        }
        if (currentIndex > 0) {
            mState.restoreToFront(key);
            final SpatialCardAdapter adapter = mStage.activeAdapter();
            if (adapter != null) {
                adapter.setCards(resolveDeckCards());
            }
            centerTopCard();
        }
        final SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mStage.setLastActionText(
                    mActivity.getString(R.string.spatial_action_focus, card.mTitle));
        }
        mStage.updateStatusText();
    }

    void restoreCardToDeckTop(final long cardId) {
        final Long key = Long.valueOf(cardId);
        if (!mCardsById.containsKey(key)) {
            return;
        }
        final boolean retainDeckFocus =
                mTvMode
                        && (!mStage.isFocusInChrome()
                                || mControls.emptyResetFocused()
                                || (mControls.undoFocused() && !mDeckController.canUndo()));

        mState.restoreToFront(key);
        final SpatialCardAdapter adapter = mStage.activeAdapter();
        if (adapter != null) {
            adapter.setCards(resolveDeckCards());
        }
        centerTopCard();
        final SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mStage.setLastActionText(
                    mActivity.getString(R.string.spatial_action_undo, card.mTitle));
        }
        if (mAudio != null) {
            mAudio.playDeckUndo();
        }
        updateDeckChrome();
        if (retainDeckFocus) {
            focusTopCardAfterRelayout();
        }
        mStage.updateStatusText();
    }

    void focusTopCardAfterRelayout() {
        final SpatialHostViews.BaseSpatialHostView host = mStage.activeHost();
        if (host == null
                || mStage.currentMode() != SpatialMode.CARD_DECK
                || mState.order().isEmpty()) {
            return;
        }
        requestTopCardFocus(host);
        host.post(new DeckTopFocusRunnable(this, host));
    }

    void requestTopCardFocus(@NonNull final SpatialHostViews.BaseSpatialHostView host) {
        if (mStage.activeHost() != host
                || mStage.currentMode() != SpatialMode.CARD_DECK
                || mState.order().isEmpty()) {
            return;
        }
        final int count = host.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = host.getChildAt(index);
            if (host.getPositionForView(child) == 0) {
                child.requestFocus();
                return;
            }
        }
        if (count > 0) {
            host.getChildAt(0).requestFocus();
        } else {
            host.requestFocus();
        }
    }

    void centerTopCard() {
        final SpatialHostViews.BaseSpatialHostView host = mStage.activeHost();
        if (host == null || mState.order().isEmpty()) {
            return;
        }
        final int hostHeight =
                host.getHeight() > 0 ? host.getHeight() : mStage.resolveStageHeight();
        final int cardHeight = mSizing.computeCardHeightPx(SpatialMode.CARD_DECK, hostHeight);
        final int offset = Math.max(0, (hostHeight - cardHeight) / 2);
        host.scrollToPositionWithOffset(0, offset);
        host.refreshItemMotion();
    }

    void updateDeckChrome() {
        mControls.updateDeck(mDeckController.getDismissedCount(), mState.order().isEmpty());
    }

    List<SpatialCard> resolveDeckCards() {
        if (mState.order().isEmpty()) {
            return Collections.emptyList();
        }
        final List<SpatialCard> cards = new ArrayList<>(mState.order().size());
        for (int index = 0; index < mState.order().size(); index++) {
            final SpatialCard card = mCardsById.get(mState.order().get(index));
            if (card != null) {
                cards.add(card);
            }
        }
        return cards;
    }

    static float clampUnit(final float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
    }

    private static final class DeckTouchCallbacks
            implements CardDeckTouchController.OnSwipeProgressListener,
                    CardDeckTouchController.OnCardDismissedListener,
                    CardDeckTouchController.OnCardUndoListener,
                    CardDeckTouchController.OnCardFocusListener {
        private final SpatialDeckController mOwner;

        DeckTouchCallbacks(final SpatialDeckController owner) {
            mOwner = owner;
        }

        @Override
        public void onSwipeProgress(
                final int position,
                final float swipeProgressX,
                final float swipeProgressY,
                @NonNull final CardDeckTouchController.SwipeDirection direction) {
            final float likeAlpha = clampUnit(swipeProgressX * SWIPE_BADGE_GAIN);
            final float nopeAlpha = clampUnit(-swipeProgressX * SWIPE_BADGE_GAIN);
            final float superAlpha = clampUnit(-swipeProgressY * SWIPE_BADGE_GAIN);
            mOwner.mStage.updateSwipeBadges(likeAlpha, nopeAlpha, superAlpha);
        }

        @Override
        public void onCardDismissed(
                final int position,
                final long itemId,
                @NonNull final CardDeckTouchController.SwipeDirection direction) {
            mOwner.onCardDismissed(itemId, direction);
        }

        @Override
        public void onCardUndo(
                final int position,
                final long itemId,
                @NonNull final CardDeckTouchController.SwipeDirection previousDirection) {
            mOwner.restoreCardToDeckTop(itemId);
        }

        @Override
        public void onCardFocused(final int position, final long itemId) {
            mOwner.onCardFocused(itemId);
        }
    }

    private static final class DeckTopFocusRunnable implements Runnable {
        private final SpatialDeckController mOwner;
        private final SpatialHostViews.BaseSpatialHostView mHost;

        DeckTopFocusRunnable(
                final SpatialDeckController owner,
                final SpatialHostViews.BaseSpatialHostView host) {
            mOwner = owner;
            mHost = host;
        }

        @Override
        public void run() {
            if (!mOwner.mStage.isFocusInChrome()) {
                mOwner.requestTopCardFocus(mHost);
            }
        }
    }
}
