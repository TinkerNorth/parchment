// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.SampleColors;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TvFocusHelper;

final class SpatialGalleryChrome {
    private final Activity mActivity;
    private final int mTotal;
    private final TextView mStatusView;
    private final View mModeStrip;
    private final View mDeckControlsBar;
    private final Button mUndoButton;
    private final View mSwipeOverlay;
    private final TextView mBadgeLike;
    private final TextView mBadgeNope;
    private final TextView mBadgeSuper;
    private final ViewGroup mDeckEmptyOverlay;
    private final TextView mDeckEmptyMessage;
    private final Button[] mModeChips = new Button[SpatialMode.values().length];
    private final int mAccentColor;
    private final int mOnAccentColor;

    SpatialGalleryChrome(
            final Activity activity,
            final SpatialStageController owner,
            final int total,
            final boolean tvMode) {
        mActivity = activity;
        mTotal = total;
        mAccentColor = SampleColors.resolve(mActivity.getResources(), R.color.suite_accent);
        mOnAccentColor = SampleColors.resolve(mActivity.getResources(), R.color.suite_on_accent);
        mStatusView = mActivity.findViewById(R.id.spatial_status);
        mModeStrip = mActivity.findViewById(R.id.spatial_mode_strip);
        mDeckControlsBar = mActivity.findViewById(R.id.spatial_deck_controls);
        mUndoButton = mActivity.findViewById(R.id.spatial_deck_undo);
        if (tvMode) {
            applyTvChromeCompactLayout();
        }
        mSwipeOverlay = mActivity.findViewById(R.id.spatial_swipe_overlay);
        mBadgeLike = mActivity.findViewById(R.id.spatial_badge_like);
        mBadgeNope = mActivity.findViewById(R.id.spatial_badge_nope);
        mBadgeSuper = mActivity.findViewById(R.id.spatial_badge_super);
        mDeckEmptyOverlay = mActivity.findViewById(R.id.spatial_deck_empty);
        mDeckEmptyMessage = mActivity.findViewById(R.id.spatial_deck_empty_message);
        mDeckEmptyMessage.setText(
                mActivity
                        .getResources()
                        .getQuantityString(R.plurals.spatial_deck_empty_message, mTotal, mTotal));

        final SpatialMode[] modes = SpatialMode.values();
        for (int index = 0; index < modes.length; index++) {
            final SpatialMode mode = modes[index];
            final Button chip = mActivity.findViewById(SpatialPresentation.chip(mode));
            chip.setOnClickListener(new ModeClickListener(owner, mode));
            mModeChips[index] = chip;
        }

        final DeckCommandListener deckCommands = new DeckCommandListener(owner);
        mActivity.findViewById(R.id.spatial_deck_nope).setOnClickListener(deckCommands);
        mActivity.findViewById(R.id.spatial_deck_like).setOnClickListener(deckCommands);
        mActivity.findViewById(R.id.spatial_deck_super).setOnClickListener(deckCommands);
        mUndoButton.setOnClickListener(deckCommands);
        mActivity.findViewById(R.id.spatial_deck_reset).setOnClickListener(deckCommands);
        mActivity.findViewById(R.id.spatial_deck_empty_reset).setOnClickListener(deckCommands);
    }

    boolean focusMode(final SpatialMode mode) {
        return mModeChips[mode.ordinal()].requestFocus();
    }

    void focusEmptyReset() {
        TvFocusHelper.requestInitialContentFocus(mDeckEmptyOverlay);
    }

    boolean emptyResetFocused() {
        return mDeckEmptyOverlay.hasFocus();
    }

    boolean undoFocused() {
        return mUndoButton.hasFocus();
    }

    void setDeckVisible(final boolean deckMode, final boolean hideChrome) {
        mDeckControlsBar.setVisibility(deckMode && !hideChrome ? View.VISIBLE : View.GONE);
        mSwipeOverlay.setVisibility(deckMode ? View.VISIBLE : View.GONE);

        if (!deckMode) {
            mDeckEmptyOverlay.setVisibility(View.GONE);
        }
    }

    private void applyTvChromeCompactLayout() {
        final int overscanH = TvMode.overscanHorizontalPx(mActivity);
        final int topPad = TvMode.overscanVerticalPx(mActivity);
        final int smallPad = TvMode.dpPx(mActivity, 2);
        mStatusView.setPadding(overscanH, topPad, overscanH, smallPad);
        mModeStrip.setPadding(overscanH, smallPad, overscanH, smallPad);
        mDeckControlsBar.setPadding(overscanH, smallPad, overscanH, smallPad);
        final int chipMinHeight = TvMode.dpPx(mActivity, 40);
        final int chipPadV = TvMode.dpPx(mActivity, 4);
        for (final SpatialMode mode : SpatialMode.values()) {
            final Button chip = mActivity.findViewById(SpatialPresentation.chip(mode));
            if (chip != null) {
                chip.setMinHeight(chipMinHeight);
                chip.setMinimumHeight(chipMinHeight);
                chip.setPadding(chip.getPaddingLeft(), chipPadV, chip.getPaddingRight(), chipPadV);
            }
        }
    }

    void updateModeChips(final SpatialMode mode) {
        final SpatialMode[] modes = SpatialMode.values();
        for (int index = 0; index < modes.length; index++) {
            final boolean selected = modes[index] == mode;
            final Button chip = mModeChips[index];
            chip.setSelected(selected);
            chip.setBackground(
                    mActivity.getDrawable(
                            selected ? R.drawable.suite_primary_button : R.drawable.suite_card));
            chip.setTextColor(selected ? mOnAccentColor : mAccentColor);
        }
    }

    void updateSwipeBadges(final float likeAlpha, final float nopeAlpha, final float superAlpha) {
        if (Float.compare(mBadgeLike.getAlpha(), likeAlpha) != 0) {
            mBadgeLike.setAlpha(likeAlpha);
        }
        if (Float.compare(mBadgeNope.getAlpha(), nopeAlpha) != 0) {
            mBadgeNope.setAlpha(nopeAlpha);
        }
        if (Float.compare(mBadgeSuper.getAlpha(), superAlpha) != 0) {
            mBadgeSuper.setAlpha(superAlpha);
        }
    }

    void updateDeck(final int undoCount, final boolean empty) {
        mUndoButton.setText(mActivity.getString(R.string.spatial_deck_undo, undoCount));
        mUndoButton.setEnabled(undoCount > 0);
        mDeckEmptyOverlay.setVisibility(empty ? View.VISIBLE : View.GONE);
        mSwipeOverlay.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    void updateStatus(
            final SpatialMode mode,
            final int remaining,
            final int undoCount,
            final int pinned,
            @Nullable final String action) {
        final String modeLabel = mActivity.getString(SpatialPresentation.label(mode));
        final String base;
        if (mode == SpatialMode.CARD_DECK) {
            base =
                    mActivity
                            .getResources()
                            .getQuantityString(
                                    R.plurals.spatial_status_deck,
                                    remaining,
                                    modeLabel,
                                    remaining,
                                    undoCount,
                                    pinned);
        } else {
            base =
                    mActivity
                            .getResources()
                            .getQuantityString(
                                    R.plurals.spatial_status_mode,
                                    mTotal,
                                    modeLabel,
                                    mTotal,
                                    pinned);
        }
        if (action != null) {
            mStatusView.setText(mActivity.getString(R.string.spatial_status_action, base, action));
        } else {
            mStatusView.setText(base);
        }
    }

    private static final class ModeClickListener implements View.OnClickListener {
        private final SpatialStageController mOwner;
        private final SpatialMode mMode;

        ModeClickListener(final SpatialStageController owner, final SpatialMode mode) {
            mOwner = owner;
            mMode = mode;
        }

        @Override
        public void onClick(final View view) {
            mOwner.selectMode(mMode);
        }
    }

    private static final class DeckCommandListener implements View.OnClickListener {
        private final SpatialStageController mOwner;

        DeckCommandListener(final SpatialStageController owner) {
            mOwner = owner;
        }

        @Override
        public void onClick(final View view) {
            mOwner.handleDeckCommand(view.getId());
        }
    }
}
