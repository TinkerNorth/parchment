// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.SpatialCatalog;
import mobi.parchment.data.SpatialCatalog.SpatialCard;
import mobi.parchment.domain.spatial.SpatialCardSizing;
import mobi.parchment.domain.spatial.SpatialGalleryState;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.CaptureHooks;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.SharedRowPool;

public final class SpatialStageController implements AutoCloseable {
    public interface Chrome {
        void onHostAttached(View host, int hint);
    }

    private static final String STATE_DECK = "spatialDeck";
    private static final String STATE_MODE = "spatialMode";
    private static final String STATE_DECK_ORDER = "spatialDeckOrder";
    private static final String STATE_PINNED_IDS = "spatialPinnedIds";

    private final Activity mActivity;
    private final Chrome mChrome;
    private final SpatialCardSizing mSizing;
    private final SpatialGalleryState mState;
    private final List<SpatialCard> mCatalog;
    private final Map<Long, SpatialCard> mCardsById = new HashMap<>();
    private final SharedRowPool mCardPool;
    private final PinToggleCallback mPinCallback;
    private final StageLayoutListener mStageLayoutListener;
    private final FrameLayout mStage;
    @Nullable private final TvAudioEngine mAudio;
    private final boolean mTvMode;
    private final SpatialHostConfigurator mHostConfig;
    private final SpatialGalleryChrome mControls;
    private final SpatialDeckController mDeck;
    private final SpatialKeyInputHandler mKeyInput;

    private AdpfWorkloadHintSink mAdpfSink;
    private SpatialMode mMode = SpatialMode.COVER_FLOW_3D;
    @Nullable private String mLastActionText;
    @Nullable private SpatialHostViews.BaseSpatialHostView mActiveHost;
    @Nullable private SpatialCardAdapter mActiveAdapter;
    @Nullable private CaptureHooks.Session mCaptureHarness;
    private int mLastStageWidth;
    private int mLastStageHeight;

    public SpatialStageController(
            final Activity activity,
            final Chrome chrome,
            final SharedRowPool pool,
            final boolean tvMode,
            @Nullable final TvAudioEngine audio,
            @Nullable final String initialMode,
            @Nullable final Bundle savedInstanceState) {
        mActivity = activity;
        mChrome = chrome;
        mTvMode = tvMode;
        mAudio = audio;
        mSizing =
                new SpatialCardSizing(
                        mActivity.getResources().getDisplayMetrics().density,
                        tvMode,
                        tvMode ? TvMode.overscanHorizontalPx(activity) : 0);
        mCardPool = pool;
        mCatalog = SpatialCatalog.buildCatalog(mActivity.getResources());
        final List<Long> ids = new ArrayList<>(mCatalog.size());
        for (final SpatialCard card : mCatalog) {
            final Long id = Long.valueOf(card.mId);
            ids.add(id);
            mCardsById.put(id, card);
        }
        mState = new SpatialGalleryState(ids);
        mAdpfSink = AdpfWorkloadHintSink.create();
        mPinCallback = new PinToggleCallback(this);
        mStageLayoutListener = new StageLayoutListener(this);
        mStage = mActivity.findViewById(R.id.spatial_stage);
        mHostConfig = new SpatialHostConfigurator(mActivity, mStage, mSizing);
        mControls = new SpatialGalleryChrome(mActivity, this, mCatalog.size(), mTvMode);
        mDeck =
                new SpatialDeckController(
                        mActivity, this, mState, mSizing, mCardsById, mControls, mAudio, mTvMode);
        mKeyInput = new SpatialKeyInputHandler(mActivity, this, mDeck, mControls, mState);

        final SpatialMode selected =
                SpatialMode.parse(
                        savedInstanceState == null
                                ? initialMode
                                : savedInstanceState.getString(STATE_MODE));
        if (selected != null) {
            mMode = selected;
        }
        if (savedInstanceState != null) {
            mState.restore(
                    savedInstanceState.getLongArray(STATE_DECK_ORDER),
                    savedInstanceState.getLongArray(STATE_PINNED_IDS));
            mDeck.restoreState(savedInstanceState.getBundle(STATE_DECK));
        }
        mStage.addOnLayoutChangeListener(mStageLayoutListener);
        applyMode(mMode, true);
    }

    public void save(final Bundle outState) {
        outState.putString(STATE_MODE, mMode.name());
        outState.putLongArray(
                STATE_DECK_ORDER, SpatialHostConfigurator.toLongArray(mState.order()));
        outState.putLongArray(STATE_PINNED_IDS, SpatialHostConfigurator.toLongArray(mState.pins()));
        outState.putBundle(STATE_DECK, mDeck.saveState());
    }

    @Override
    public void close() {
        mStage.removeOnLayoutChangeListener(mStageLayoutListener);
        detachActiveHost();
        mDeck.close();
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
    }

    public boolean handleSpatialKeyDown(final int keyCode, final KeyEvent event) {
        return mKeyInput.handleKeyDown(keyCode, event);
    }

    void cycleMode(final int delta) {
        final SpatialMode[] modes = SpatialMode.values();
        final int nextIndex = (mMode.ordinal() + delta + modes.length) % modes.length;
        selectMode(modes[nextIndex]);
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    boolean isFocusInChrome() {
        final View focused = mActivity.getCurrentFocus();
        return focused != null && mActiveHost != null && !mActiveHost.hasFocus();
    }

    public int activeCardWidthPxForTest() {
        return mActiveAdapter == null ? 0 : mActiveAdapter.cardWidthPx();
    }

    public SpatialMode currentMode() {
        return mMode;
    }

    @Nullable
    public SpatialHostViews.BaseSpatialHostView activeHost() {
        return mActiveHost;
    }

    public CardDeckTouchController deckController() {
        return mDeck.touchController();
    }

    @Nullable
    public SpatialCardAdapter activeAdapter() {
        return mActiveAdapter;
    }

    @Nullable
    public AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    public int pinnedCount() {
        return mState.pins().size();
    }

    public int undoCount() {
        return mDeck.undoCount();
    }

    public int deckRemainingCount() {
        return mState.order().size();
    }

    void selectMode(final SpatialMode nextMode) {
        if (mMode == nextMode && mActiveHost != null) {
            return;
        }
        mLastActionText = null;
        applyMode(nextMode, false);
    }

    private void applyMode(final SpatialMode mode, final boolean initial) {
        // Removing the focused host can move focus to the first mode chip.
        final boolean focusContent = mTvMode && (initial || !isFocusInChrome());
        mMode = mode;
        detachActiveHost();
        mControls.updateModeChips(mMode);
        updateSwipeBadges(0f, 0f, 0f);

        final int stageWidth = mHostConfig.resolveStageWidth();
        final int stageHeight = mHostConfig.resolveStageHeight();
        mLastStageWidth = stageWidth;
        mLastStageHeight = stageHeight;

        final int cardWidth = mSizing.computeCardWidthPx(mode, stageWidth, stageHeight);
        final int cardHeight = mSizing.computeCardHeightPx(mode, stageHeight);
        final List<SpatialCard> items =
                mode == SpatialMode.CARD_DECK ? mDeck.resolveDeckCards() : mCatalog;
        final SpatialCardAdapter adapter =
                new SpatialCardAdapter(
                        mActivity.getResources(),
                        mCardPool,
                        items,
                        mState.pins(),
                        cardWidth,
                        cardHeight,
                        mTvMode,
                        mPinCallback);
        adapter.setDeckMode(mode == SpatialMode.CARD_DECK);
        final SpatialHostViews.BaseSpatialHostView host =
                mHostConfig.createAndAttachHost(mode, adapter, stageWidth, cardWidth, mAdpfSink);
        if (mode != SpatialMode.CARD_DECK && mTvMode) {
            host.setOnItemClickListener(new PinItemClickListener(this));
        }
        mActiveHost = host;
        mActiveAdapter = adapter;

        final boolean deckMode = mode == SpatialMode.CARD_DECK;
        final boolean hideChrome = CaptureHooks.shouldHideChrome(mActivity);

        mControls.setDeckVisible(deckMode, hideChrome);
        mChrome.onHostAttached(
                host,
                hideChrome
                        ? 0
                        : deckMode ? R.string.tv_hint_spatial_deck : R.string.tv_hint_spatial_3d);
        if (deckMode) {
            mDeck.attach(host);
            mDeck.updateDeckChrome();
        }
        if (!initial) {
            host.refreshItemMotion();
        }
        if (focusContent && deckMode && mState.order().isEmpty()) {
            mControls.focusEmptyReset();
        } else if (focusContent) {
            if (!initial) {
                host.requestFocus();
            }
            TvFocusHelper.requestInitialContentFocus(host);
        }

        mCaptureHarness =
                CaptureHooks.attachSpatial(
                        mActivity,
                        mStage,
                        host,
                        mDeck.touchController(),
                        deckMode,
                        R.id.spatial_status,
                        R.id.spatial_mode_strip,
                        R.id.spatial_deck_controls);
        updateStatusText();
    }

    private void detachActiveHost() {
        if (mCaptureHarness != null) {
            mCaptureHarness.close();
            mCaptureHarness = null;
        }
        mDeck.detach();
        if (mActiveHost != null) {
            mActiveHost.setWorkloadHintSink(null);
            mActiveHost.setItemMotionPolicy(null);
            mActiveHost.setAdapter(null);
            mStage.removeView(mActiveHost);
            mActiveHost = null;
        }
        mActiveAdapter = null;
    }

    void onStageSizeChanged(final int width, final int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        if (width == mLastStageWidth && height == mLastStageHeight) {
            return;
        }
        mLastStageWidth = width;
        mLastStageHeight = height;
        if (mActiveHost == null || mActiveAdapter == null) {
            return;
        }
        final int cardWidth = mSizing.computeCardWidthPx(mMode, width, height);
        final int cardHeight = mSizing.computeCardHeightPx(mMode, height);
        mHostConfig.applyPadding(mActiveHost, width, cardWidth);
        final boolean retainDeckFocus =
                mTvMode && mMode == SpatialMode.CARD_DECK && !isFocusInChrome();
        mActiveAdapter.setCardDimensions(cardWidth, cardHeight);
        if (mMode == SpatialMode.CARD_DECK) {
            mDeck.centerTopCard();
            if (retainDeckFocus) {
                mDeck.focusTopCardAfterRelayout();
            }
        }
        mActiveHost.refreshItemMotion();
    }

    void onTogglePin(final long cardId) {
        final Long key = Long.valueOf(cardId);
        if (!mCardsById.containsKey(key)) {
            return;
        }
        final boolean nowPinned = mState.togglePin(key);
        if (mActiveAdapter != null) {
            mActiveAdapter.updatePinnedState(mActiveHost, mState.pins());
        }
        final SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mLastActionText =
                    mActivity.getString(
                            nowPinned
                                    ? R.string.spatial_action_pinned
                                    : R.string.spatial_action_unpinned,
                            card.mTitle);
        }
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
        updateStatusText();
    }

    void handleDeckCommand(final int viewId) {
        mDeck.handleCommand(viewId);
    }

    public void updateSwipeBadges(final float like, final float nope, final float superLike) {
        mControls.updateSwipeBadges(like, nope, superLike);
    }

    void setLastActionText(@Nullable final String text) {
        mLastActionText = text;
    }

    void updateStatusText() {
        mControls.updateStatus(
                mMode,
                mState.order().size(),
                mDeck.undoCount(),
                mState.pins().size(),
                mLastActionText);
    }

    int resolveStageHeight() {
        return mHostConfig.resolveStageHeight();
    }

    private static final class PinToggleCallback implements SpatialCardAdapter.OnPinToggleListener {
        private final SpatialStageController mOwner;

        PinToggleCallback(final SpatialStageController owner) {
            mOwner = owner;
        }

        @Override
        public void onTogglePin(final long cardId) {
            mOwner.onTogglePin(cardId);
        }
    }

    private static final class PinItemClickListener implements AdapterView.OnItemClickListener {
        private final SpatialStageController mOwner;

        PinItemClickListener(final SpatialStageController owner) {
            mOwner = owner;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mOwner.onTogglePin(id);
        }
    }

    private static final class StageLayoutListener implements View.OnLayoutChangeListener {
        private final SpatialStageController mOwner;

        StageLayoutListener(final SpatialStageController owner) {
            mOwner = owner;
        }

        @Override
        public void onLayoutChange(
                final View view,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            mOwner.onStageSizeChanged(right - left, bottom - top);
        }
    }
}
