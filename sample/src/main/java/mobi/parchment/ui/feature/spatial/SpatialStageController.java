// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.SpatialCatalog;
import mobi.parchment.data.SpatialCatalog.SpatialCard;
import mobi.parchment.domain.spatial.SpatialCardSizing;
import mobi.parchment.domain.spatial.SpatialGalleryState;
import mobi.parchment.domain.spatial.SpatialKeyRouter;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.CaptureHooks;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MagneticSnapPolicy;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SnapAlignment;

public final class SpatialStageController implements AutoCloseable {
    public interface Chrome {
        void onHostAttached(View host, int hint);
    }

    private final Activity mActivity;
    private final Chrome mChrome;
    private final SpatialCardSizing mSizing;
    private final SpatialGalleryState mState;
    private static final String STATE_DECK = "spatialDeck";
    private static final String STATE_MODE = "spatialMode";
    private static final String STATE_DECK_ORDER = "spatialDeckOrder";
    private static final String STATE_PINNED_IDS = "spatialPinnedIds";
    private static final int ITEM_VIEW_CACHE_SIZE = 4;
    private static final int DECK_DEFAULT_HORIZONTAL_PAD_DP = 24;
    private static final int MAGNETIC_CAPTURE_RADIUS_DP = 64;
    private static final int MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC = 2400;
    private static final float SWIPE_BADGE_GAIN = 1.6f;
    private final List<SpatialCard> mCatalog;
    private final Map<Long, SpatialCard> mCardsById = new HashMap<>();
    private final SharedRowPool mCardPool;
    private AdpfWorkloadHintSink mAdpfSink;
    private final CardDeckTouchController mDeckController;
    private final DeckTouchCallbacks mDeckCallbacks;
    private final PinToggleCallback mPinCallback;
    private final StageLayoutListener mStageLayoutListener;

    private final FrameLayout mStage;
    @Nullable private final TvAudioEngine mAudio;
    private final boolean mTvMode;
    private final SpatialGalleryChrome mControls;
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

        mDeckController = new CardDeckTouchController();
        mDeckController.setTapBackgroundToFocusEnabled(true);
        mDeckCallbacks = new DeckTouchCallbacks(this);
        mDeckController.setOnSwipeProgressListener(mDeckCallbacks);
        mDeckController.setOnCardDismissedListener(mDeckCallbacks);
        mDeckController.setOnCardUndoListener(mDeckCallbacks);
        mDeckController.setOnCardFocusListener(mDeckCallbacks);
        mPinCallback = new PinToggleCallback(this);
        mStageLayoutListener = new StageLayoutListener(this);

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
            mDeckController.restoreState(savedInstanceState.getBundle(STATE_DECK));
        }
        mStage = mActivity.findViewById(R.id.spatial_stage);

        mControls = new SpatialGalleryChrome(mActivity, this, mCatalog.size(), mTvMode);
        mStage.addOnLayoutChangeListener(mStageLayoutListener);

        applyMode(mMode, true);
    }

    public void save(final Bundle outState) {
        outState.putString(STATE_MODE, mMode.name());
        outState.putLongArray(STATE_DECK_ORDER, toLongArray(mState.order()));
        outState.putLongArray(STATE_PINNED_IDS, toLongArray(mState.pins()));
        outState.putBundle(STATE_DECK, mDeckController.saveState());
    }

    @Override
    public void close() {
        mStage.removeOnLayoutChangeListener(mStageLayoutListener);
        detachActiveHost();
        mDeckController.close();
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
    }

    public boolean handleSpatialKeyDown(final int keyCode, final KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (event.getRepeatCount() == 0) {
                cycleMode(-1);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (event.getRepeatCount() == 0) {
                cycleMode(1);
            }
            return true;
        }
        if (mMode == SpatialMode.CARD_DECK) {
            return handleDeckKeyDown(keyCode, event);
        }
        if (TvMode.isConfirmKey(keyCode) && event.getRepeatCount() == 0 && !isFocusInChrome()) {
            final View focused = mActivity.getCurrentFocus();
            if (focused != null && focused.getId() == R.id.spatial_card_pin) {
                return false;
            }
            final long cardId = resolveFocused3DCardId();
            if (cardId != AdapterView.INVALID_ROW_ID) {
                onTogglePin(cardId);
                return true;
            }
        }
        return false;
    }

    private boolean handleDeckKeyDown(final int keyCode, final KeyEvent event) {

        final View focused = mActivity.getCurrentFocus();
        final SpatialKeyRouter.Action action =
                SpatialKeyRouter.deck(
                        keyFor(keyCode),
                        isFocusInChrome(),
                        focused != null && focused.getId() == R.id.spatial_card_pin,
                        !mState.order().isEmpty(),
                        mDeckController.canUndo(),
                        event.getRepeatCount() > 0);
        switch (action) {
            case PASS:
                return false;
            case RESET:
                resetDeck();
                break;
            case UNDO:
                performUndo();
                break;
            case LEFT:
                mDeckController.dismiss(CardDeckTouchController.SwipeDirection.LEFT);
                break;
            case RIGHT:
                mDeckController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
                break;
            case UP:
                mDeckController.dismiss(CardDeckTouchController.SwipeDirection.UP);
                break;
            case PIN:
                onTogglePin(mState.order().get(0).longValue());
                break;
            case FOCUS_MODES:
                return mControls.focusMode(mMode);
            case CONSUME:
                break;
        }
        return true;
    }

    private static SpatialKeyRouter.Key keyFor(final int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_START:
                return SpatialKeyRouter.Key.RESET;
            case KeyEvent.KEYCODE_BUTTON_L2:
                return SpatialKeyRouter.Key.UNDO;
            case KeyEvent.KEYCODE_BUTTON_B:
                return SpatialKeyRouter.Key.BACK;
            case KeyEvent.KEYCODE_DEL:
                return SpatialKeyRouter.Key.BACK;
            case KeyEvent.KEYCODE_BUTTON_X:
                return SpatialKeyRouter.Key.REJECT;
            case KeyEvent.KEYCODE_BUTTON_Y:
                return SpatialKeyRouter.Key.SUPER;
            case KeyEvent.KEYCODE_BUTTON_A:
                return SpatialKeyRouter.Key.ACCEPT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return SpatialKeyRouter.Key.CONFIRM;
            case KeyEvent.KEYCODE_ENTER:
                return SpatialKeyRouter.Key.CONFIRM;
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return SpatialKeyRouter.Key.CONFIRM;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return SpatialKeyRouter.Key.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return SpatialKeyRouter.Key.RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP:
                return SpatialKeyRouter.Key.UP;

            default:
                return SpatialKeyRouter.Key.OTHER;
        }
    }

    private void cycleMode(final int delta) {
        final SpatialMode[] modes = SpatialMode.values();
        final int nextIndex = (mMode.ordinal() + delta + modes.length) % modes.length;
        selectMode(modes[nextIndex]);
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    private boolean isFocusInChrome() {
        final View focused = mActivity.getCurrentFocus();
        return focused != null && mActiveHost != null && !mActiveHost.hasFocus();
    }

    private long resolveFocused3DCardId() {
        if (mActiveHost == null || mActiveAdapter == null || mActiveAdapter.getCount() == 0) {
            return AdapterView.INVALID_ROW_ID;
        }
        final View focused = mActiveHost.findFocus();
        if (focused != null && focused != mActiveHost) {
            final int pos = mActiveHost.getPositionForView(focused);
            if (pos >= 0 && pos < mActiveAdapter.getCount()) {
                return mActiveAdapter.getItemId(pos);
            }
        }
        final int selected = mActiveHost.getSelectedItemPosition();
        if (selected >= 0 && selected < mActiveAdapter.getCount()) {
            return mActiveAdapter.getItemId(selected);
        }
        final int first = mActiveHost.getFirstVisiblePosition();
        if (first >= 0 && first < mActiveAdapter.getCount()) {
            return mActiveAdapter.getItemId(first);
        }
        return mActiveAdapter.getItemId(0);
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
        return mDeckController;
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
        return mDeckController.getDismissedCount();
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

        final int stageWidth = resolveStageWidth();
        final int stageHeight = resolveStageHeight();
        mLastStageWidth = stageWidth;
        mLastStageHeight = stageHeight;

        final SpatialHostViews.BaseSpatialHostView host =
                SpatialPresentation.createHostForMode(mActivity, mode);
        configureHostPerformance(host, mode);
        final int cardWidth = mSizing.computeCardWidthPx(mode, stageWidth, stageHeight);
        final int cardHeight = mSizing.computeCardHeightPx(mode, stageHeight);
        if (host instanceof SpatialHostViews.PagerHostView) {
            final int horizontalPad = Math.max(0, (stageWidth - cardWidth) / 2);
            ((SpatialHostViews.PagerHostView) host).applyHorizontalPadding(horizontalPad);
        } else if (host instanceof SpatialHostViews.DeckHostView) {
            final int horizontalPad =
                    cardWidth > 0
                            ? Math.max(0, (stageWidth - cardWidth) / 2)
                            : mSizing.dpPx(DECK_DEFAULT_HORIZONTAL_PAD_DP);
            ((SpatialHostViews.DeckHostView) host).applyHorizontalPadding(horizontalPad);
        }

        final List<SpatialCard> items =
                mode == SpatialMode.CARD_DECK ? resolveDeckCards() : mCatalog;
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
        host.setAdapter(adapter);
        host.setItemMotionPolicy(SpatialPresentation.policyForMode(mode));
        if (mode != SpatialMode.CARD_DECK) {
            host.setFocusAlignment(SnapAlignment.CENTER);
            if (mTvMode) {
                host.setOnItemClickListener(new PinItemClickListener(this));
            }
        }

        // Android restores a dynamically created host through this stable hierarchy ID.
        host.setId(R.id.spatial_gallery_host);
        final FrameLayout.LayoutParams hostParams =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        mStage.addView(host, 0, hostParams);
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
            mDeckController.attach(host);
            updateDeckChrome();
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
                        mDeckController,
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
        if (mDeckController != null && mDeckController.isAttached()) {
            mDeckController.detach();
        }
        if (mActiveHost != null) {
            mActiveHost.setWorkloadHintSink(null);
            mActiveHost.setItemMotionPolicy(null);
            mActiveHost.setAdapter(null);
            mStage.removeView(mActiveHost);
            mActiveHost = null;
        }
        mActiveAdapter = null;
    }

    private void configureHostPerformance(
            final SpatialHostViews.BaseSpatialHostView host, final SpatialMode mode) {
        host.setWorkloadHintSink(mAdpfSink);
        host.setGpuWorkloadHintsEnabled(true);
        host.setHapticDetentConfig(HapticDetentConfig.defaults());
        host.setItemViewCacheSize(ITEM_VIEW_CACHE_SIZE);
        host.setItemPrefetchEnabled(true);
        host.setTouchPredictionEnabled(true);
        if (mode == SpatialMode.COVER_FLOW_3D
                || mode == SpatialMode.CYLINDRICAL_WHEEL
                || mode == SpatialMode.ACCORDION_FOLD
                || mode == SpatialMode.HELIX_DEPTH) {
            host.setTapToSnapEnabled(true);
            host.setMagneticSnapPolicy(
                    new MagneticSnapPolicy(
                            mSizing.dpPx(MAGNETIC_CAPTURE_RADIUS_DP),
                            mSizing.dpPx(MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC)));
        }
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
        if (mActiveHost instanceof SpatialHostViews.PagerHostView) {
            final int horizontalPad = Math.max(0, (width - cardWidth) / 2);
            ((SpatialHostViews.PagerHostView) mActiveHost).applyHorizontalPadding(horizontalPad);
        } else if (mActiveHost instanceof SpatialHostViews.DeckHostView) {
            final int horizontalPad =
                    cardWidth > 0
                            ? Math.max(0, (width - cardWidth) / 2)
                            : mSizing.dpPx(DECK_DEFAULT_HORIZONTAL_PAD_DP);
            ((SpatialHostViews.DeckHostView) mActiveHost).applyHorizontalPadding(horizontalPad);
        }
        final boolean retainDeckFocus =
                mTvMode && mMode == SpatialMode.CARD_DECK && !isFocusInChrome();
        mActiveAdapter.setCardDimensions(cardWidth, cardHeight);
        if (mMode == SpatialMode.CARD_DECK) {
            centerDeckTopCard();
            if (retainDeckFocus) {
                focusDeckTopCardAfterRelayout();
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
        if (mMode != SpatialMode.CARD_DECK) {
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

    private void performUndo() {

        mDeckController.undoLastDismiss();
    }

    private void resetDeck() {
        mDeckController.clearUndoHistory();

        mDeckController.cancelActiveInteraction();
        mState.reset();
        updateSwipeBadges(0f, 0f, 0f);
        if (mActiveAdapter != null) {
            mActiveAdapter.setCards(resolveDeckCards());
        }
        centerDeckTopCard();
        mLastActionText = mActivity.getString(R.string.spatial_action_reset);
        updateDeckChrome();
        if (mTvMode) {
            focusDeckTopCardAfterRelayout();
        }
        updateStatusText();
    }

    public void updateSwipeBadges(final float like, final float nope, final float superLike) {
        mControls.updateSwipeBadges(like, nope, superLike);
    }

    void onDeckCardDismissed(
            final long itemId, @NonNull final CardDeckTouchController.SwipeDirection direction) {

        final Long target = Long.valueOf(itemId);
        if (!mState.dismiss(target)) {
            return;
        }
        final boolean retainDeckFocus = mTvMode && !isFocusInChrome();
        if (mActiveAdapter != null) {
            mActiveAdapter.setCards(resolveDeckCards());
        }
        if (!mState.order().isEmpty()) {
            centerDeckTopCard();
        }
        updateSwipeBadges(0f, 0f, 0f);
        final SpatialCard card = mCardsById.get(target);
        if (card != null) {
            mLastActionText =
                    mActivity.getString(
                            SpatialPresentation.dismissActionLabel(direction), card.mTitle);
        }
        playDeckDismissEarcon(direction);
        updateDeckChrome();
        if (retainDeckFocus) {
            if (mState.order().isEmpty()) {
                mControls.focusEmptyReset();
            } else {
                focusDeckTopCardAfterRelayout();
            }
        }
        updateStatusText();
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

    void onDeckCardFocused(final long itemId) {
        final Long key = Long.valueOf(itemId);
        final int currentIndex = mState.order().indexOf(key);
        if (currentIndex < 0) {
            return;
        }
        if (currentIndex > 0) {

            mState.restoreToFront(key);
            if (mActiveAdapter != null) {
                mActiveAdapter.setCards(resolveDeckCards());
            }
            centerDeckTopCard();
        }
        final SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mLastActionText = mActivity.getString(R.string.spatial_action_focus, card.mTitle);
        }
        updateStatusText();
    }

    private void restoreCardToDeckTop(final long cardId) {
        final Long key = Long.valueOf(cardId);
        if (!mCardsById.containsKey(key)) {
            return;
        }
        final boolean retainDeckFocus =
                mTvMode
                        && (!isFocusInChrome()
                                || mControls.emptyResetFocused()
                                || (mControls.undoFocused() && !mDeckController.canUndo()));

        mState.restoreToFront(key);
        if (mActiveAdapter != null) {
            mActiveAdapter.setCards(resolveDeckCards());
        }
        centerDeckTopCard();
        final SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mLastActionText = mActivity.getString(R.string.spatial_action_undo, card.mTitle);
        }
        if (mAudio != null) {
            mAudio.playDeckUndo();
        }
        updateDeckChrome();
        if (retainDeckFocus) {
            focusDeckTopCardAfterRelayout();
        }
        updateStatusText();
    }

    private void focusDeckTopCardAfterRelayout() {
        final SpatialHostViews.BaseSpatialHostView host = mActiveHost;
        if (host == null || mMode != SpatialMode.CARD_DECK || mState.order().isEmpty()) {
            return;
        }
        requestTopDeckCardFocus(host);
        host.post(new DeckTopFocusRunnable(this, host));
    }

    void requestTopDeckCardFocus(@NonNull final SpatialHostViews.BaseSpatialHostView host) {
        if (mActiveHost != host || mMode != SpatialMode.CARD_DECK || mState.order().isEmpty()) {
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

    private void centerDeckTopCard() {
        if (mActiveHost == null || mState.order().isEmpty()) {
            return;
        }
        final int hostHeight =
                mActiveHost.getHeight() > 0 ? mActiveHost.getHeight() : resolveStageHeight();
        final int cardHeight = mSizing.computeCardHeightPx(SpatialMode.CARD_DECK, hostHeight);
        final int offset = Math.max(0, (hostHeight - cardHeight) / 2);
        mActiveHost.scrollToPositionWithOffset(0, offset);
        mActiveHost.refreshItemMotion();
    }

    private void updateDeckChrome() {

        mControls.updateDeck(mDeckController.getDismissedCount(), mState.order().isEmpty());
    }

    private void updateStatusText() {
        mControls.updateStatus(
                mMode,
                mState.order().size(),
                mDeckController.getDismissedCount(),
                mState.pins().size(),
                mLastActionText);
    }

    private List<SpatialCard> resolveDeckCards() {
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

    private int resolveStageWidth() {
        final int measured = mStage.getWidth();
        if (measured > 0) {
            return measured;
        }
        final DisplayMetrics metrics = mActivity.getResources().getDisplayMetrics();
        return Math.max(1, metrics.widthPixels);
    }

    private int resolveStageHeight() {
        final int measured = mStage.getHeight();
        if (measured > 0) {
            return measured;
        }
        final DisplayMetrics metrics = mActivity.getResources().getDisplayMetrics();
        return Math.max(1, metrics.heightPixels / 2);
    }

    private static long[] toLongArray(final Collection<Long> values) {
        final long[] result = new long[values.size()];
        int index = 0;
        for (final Long value : values) {
            result[index++] = value.longValue();
        }
        return result;
    }

    static float clampUnit(final float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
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

    private static final class DeckTouchCallbacks
            implements CardDeckTouchController.OnSwipeProgressListener,
                    CardDeckTouchController.OnCardDismissedListener,
                    CardDeckTouchController.OnCardUndoListener,
                    CardDeckTouchController.OnCardFocusListener {
        private final SpatialStageController mOwner;

        DeckTouchCallbacks(final SpatialStageController owner) {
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
            mOwner.updateSwipeBadges(likeAlpha, nopeAlpha, superAlpha);
        }

        @Override
        public void onCardDismissed(
                final int position,
                final long itemId,
                @NonNull final CardDeckTouchController.SwipeDirection direction) {
            mOwner.onDeckCardDismissed(itemId, direction);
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
            mOwner.onDeckCardFocused(itemId);
        }
    }

    private static final class DeckTopFocusRunnable implements Runnable {
        private final SpatialStageController mOwner;
        private final SpatialHostViews.BaseSpatialHostView mHost;

        DeckTopFocusRunnable(
                final SpatialStageController owner,
                final SpatialHostViews.BaseSpatialHostView host) {
            mOwner = owner;
            mHost = host;
        }

        @Override
        public void run() {
            if (!mOwner.isFocusInChrome()) {
                mOwner.requestTopDeckCardFocus(mHost);
            }
        }
    }
}
