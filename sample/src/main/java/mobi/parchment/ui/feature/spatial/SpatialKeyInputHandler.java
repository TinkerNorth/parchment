// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import mobi.parchment.domain.spatial.SpatialGalleryState;
import mobi.parchment.domain.spatial.SpatialKeyRouter;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.CardDeckTouchController;

final class SpatialKeyInputHandler {
    private final Activity mActivity;
    private final SpatialStageController mStage;
    private final SpatialDeckController mDeck;
    private final SpatialGalleryChrome mControls;
    private final SpatialGalleryState mState;

    SpatialKeyInputHandler(
            final Activity activity,
            final SpatialStageController stage,
            final SpatialDeckController deck,
            final SpatialGalleryChrome controls,
            final SpatialGalleryState state) {
        mActivity = activity;
        mStage = stage;
        mDeck = deck;
        mControls = controls;
        mState = state;
    }

    boolean handleKeyDown(final int keyCode, final KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (event.getRepeatCount() == 0) {
                mStage.cycleMode(-1);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (event.getRepeatCount() == 0) {
                mStage.cycleMode(1);
            }
            return true;
        }
        if (mStage.currentMode() == SpatialMode.CARD_DECK) {
            return handleDeckKeyDown(keyCode, event);
        }
        if (TvMode.isConfirmKey(keyCode)
                && event.getRepeatCount() == 0
                && !mStage.isFocusInChrome()) {
            final View focused = mActivity.getCurrentFocus();
            if (focused != null && focused.getId() == R.id.spatial_card_pin) {
                return false;
            }
            final long cardId = resolveFocused3DCardId();
            if (cardId != AdapterView.INVALID_ROW_ID) {
                mStage.onTogglePin(cardId);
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
                        mStage.isFocusInChrome(),
                        focused != null && focused.getId() == R.id.spatial_card_pin,
                        !mState.order().isEmpty(),
                        mDeck.canUndo(),
                        event.getRepeatCount() > 0);
        switch (action) {
            case PASS:
                return false;
            case RESET:
                mDeck.resetDeck();
                break;
            case UNDO:
                mDeck.performUndo();
                break;
            case LEFT:
                mDeck.dismiss(CardDeckTouchController.SwipeDirection.LEFT);
                break;
            case RIGHT:
                mDeck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
                break;
            case UP:
                mDeck.dismiss(CardDeckTouchController.SwipeDirection.UP);
                break;
            case PIN:
                mStage.onTogglePin(mState.order().get(0).longValue());
                break;
            case FOCUS_MODES:
                return mControls.focusMode(mStage.currentMode());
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
            case KeyEvent.KEYCODE_DEL:
                return SpatialKeyRouter.Key.BACK;
            case KeyEvent.KEYCODE_BUTTON_X:
                return SpatialKeyRouter.Key.REJECT;
            case KeyEvent.KEYCODE_BUTTON_Y:
                return SpatialKeyRouter.Key.SUPER;
            case KeyEvent.KEYCODE_BUTTON_A:
                return SpatialKeyRouter.Key.ACCEPT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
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

    private long resolveFocused3DCardId() {
        final SpatialHostViews.BaseSpatialHostView host = mStage.activeHost();
        final SpatialCardAdapter adapter = mStage.activeAdapter();
        if (host == null || adapter == null || adapter.getCount() == 0) {
            return AdapterView.INVALID_ROW_ID;
        }
        final View focused = host.findFocus();
        if (focused != null && focused != host) {
            final int pos = host.getPositionForView(focused);
            if (pos >= 0 && pos < adapter.getCount()) {
                return adapter.getItemId(pos);
            }
        }
        final int selected = host.getSelectedItemPosition();
        if (selected >= 0 && selected < adapter.getCount()) {
            return adapter.getItemId(selected);
        }
        final int first = host.getFirstVisiblePosition();
        if (first >= 0 && first < adapter.getCount()) {
            return adapter.getItemId(first);
        }
        return adapter.getItemId(0);
    }
}
