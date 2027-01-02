// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;

final class CinemaKeyHandler {
    private final Activity mActivity;
    private final CoastalCinemaController mController;

    CinemaKeyHandler(final Activity activity, final CoastalCinemaController controller) {
        mActivity = activity;
        mController = controller;
    }

    boolean handleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (!repeating) {
                mController.togglePlayPause(keyCode);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            final View focused = mActivity.getCurrentFocus();
            if (focused instanceof Button) {
                return false;
            }
            if (!repeating) {
                mController.togglePlayPause(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                || keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
            if (!repeating) {
                mController.fastForwardLong();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_REWIND || keyCode == KeyEvent.KEYCODE_BUTTON_L1) {
            if (!repeating) {
                mController.flushOrReplaceSeek();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating) {
                mController.appendNextPageWithSound();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating) {
                mController.toggleOfflineWithSound();
            }
            return true;
        }
        return false;
    }
}
