// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.selection;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import mobi.parchment.sample.R;

final class PrintSelectionDialogs {
    interface OptionCallback {
        void onOptionChosen(int optionId);
    }

    private static final int[] TV_OPTIONS = {
        R.id.print_selection_zoom_in,
        R.id.print_selection_zoom_out,
        R.id.print_selection_lasso,
        R.id.print_selection_hinge
    };

    private final Activity mActivity;
    private final OptionCallback mCallback;
    private final Dialog mHelp;
    private Dialog mTvOptionsDialog;

    PrintSelectionDialogs(
            final Activity activity, final OptionCallback callback, final boolean showHelp) {
        mActivity = activity;
        mCallback = callback;
        mHelp =
                new AlertDialog.Builder(activity)
                        .setTitle(R.string.print_selection_guide_title)
                        .setMessage(R.string.print_selection_guide)
                        .setPositiveButton(R.string.demo_close, null)
                        .create();
        if (showHelp) {
            mHelp.show();
        }
    }

    boolean isHelpShowing() {
        return mHelp != null && mHelp.isShowing();
    }

    void showHelp() {
        mHelp.show();
    }

    void showTvOptions(final boolean lassoEnabled, final boolean hingeEnabled) {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
        }
        final String on = mActivity.getString(R.string.tv_state_on);
        final String off = mActivity.getString(R.string.tv_state_off);
        final CharSequence[] items = {
            mActivity.getString(R.string.print_selection_zoom_in),
            mActivity.getString(R.string.print_selection_zoom_out),
            mActivity.getString(R.string.print_selection_lasso) + ": " + (lassoEnabled ? on : off),
            mActivity.getString(R.string.print_selection_hinge) + ": " + (hingeEnabled ? on : off)
        };
        mTvOptionsDialog =
                new AlertDialog.Builder(mActivity)
                        .setTitle(R.string.tv_options_title)
                        .setItems(items, new SelectionTvOptionChoice(this))
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        mTvOptionsDialog.show();
    }

    void dismissAll() {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
            mTvOptionsDialog = null;
        }
        if (mHelp != null) {
            mHelp.dismiss();
        }
    }

    private void onTvOptionChosen(final int which) {
        if (which >= 0 && which < TV_OPTIONS.length) {
            mCallback.onOptionChosen(TV_OPTIONS[which]);
        }
    }

    private static final class SelectionTvOptionChoice implements DialogInterface.OnClickListener {
        private final PrintSelectionDialogs mOwner;

        private SelectionTvOptionChoice(final PrintSelectionDialogs owner) {
            mOwner = owner;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            dialog.dismiss();
            mOwner.onTvOptionChosen(which);
        }
    }
}
