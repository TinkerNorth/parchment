// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

public final class DemoOptionsController
        implements DialogInterface.OnClickListener, View.OnClickListener {
    private enum Option {
        PRESET(R.id.demo_carousel_preset, R.string.tv_carousel_option_preset),
        VERTICAL(R.id.demo_carousel_vertical, R.string.tv_carousel_option_vertical),
        CIRCULAR(R.id.demo_carousel_circular, R.string.tv_carousel_option_circular),
        AUTO_PLAY(R.id.demo_carousel_autoplay, R.string.tv_carousel_option_autoplay),
        INDICATOR(R.id.demo_carousel_indicator_style, R.string.tv_carousel_option_indicator),
        TAP_FOCUS(R.id.demo_carousel_tap_focus, R.string.tv_carousel_option_tap_focus),
        PARALLAX(R.id.demo_carousel_parallax, R.string.tv_carousel_option_parallax),
        WINTER(R.id.demo_winter_opening, R.string.demo_winter_opening),
        SCROLL(R.id.demo_scroll_to, R.string.demo_scroll_to);

        private final int mId;
        private final int mLabel;

        Option(final int id, final int label) {
            mId = id;
            mLabel = label;
        }
    }

    private final Context mContext;
    private final CoastalCarousel mCoastalCarousel;
    private final ChapterPrints mChapterPrints;
    private final boolean mShelves;
    private final Dialog mScrollToDialog;
    private final List<Option> mVisible = new ArrayList<>();
    private Dialog mTvOptionsDialog;
    private Dialog mCarouselPresetDialog;

    public DemoOptionsController(
            final Context context,
            final CoastalCarousel carousel,
            final ChapterPrints chapters,
            final boolean shelves,
            final Dialog scrollTo) {
        mContext = context;
        mCoastalCarousel = carousel;
        mChapterPrints = chapters;
        mShelves = shelves;
        mScrollToDialog = scrollTo;
        for (final Option option : Option.values()) {
            if (isVisible(option)) {
                mVisible.add(option);
            }
        }
    }

    private boolean isVisible(final Option option) {
        switch (option) {
            case WINTER:
                return mChapterPrints != null;
            case SCROLL:
                return true;
            default:
                return mCoastalCarousel != null;
        }
    }

    public void syncMenu(final Menu menu) {
        for (final Option option : Option.values()) {
            final MenuItem item = menu.findItem(option.mId);
            final boolean visible = isVisible(option);
            item.setVisible(visible);
            if (visible && item.isCheckable()) {
                item.setChecked(isChecked(option));
            }
            if (option == Option.SCROLL && mShelves) {
                item.setTitle(R.string.coastal_go_to);
            }
        }
    }

    private boolean isChecked(final Option option) {
        switch (option) {
            case VERTICAL:
                return mCoastalCarousel.isVertical();
            case CIRCULAR:
                return mCoastalCarousel.isCircularScroll();
            case AUTO_PLAY:
                return mCoastalCarousel.isAutoPlayEnabled();
            case TAP_FOCUS:
                return mCoastalCarousel.isTapToFocusEnabled();
            case PARALLAX:
                return mCoastalCarousel.isParallaxEnabled();
            default:
                return false;
        }
    }

    public boolean select(final MenuItem item) {
        final int id = item.getItemId();
        for (final Option option : mVisible) {
            if (option.mId == id) {
                apply(option);
                if (item.isCheckable()) {
                    item.setChecked(isChecked(option));
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public void onClick(final View button) {
        show();
    }

    public void show() {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
        }
        final CharSequence[] labels = new CharSequence[mVisible.size()];
        for (int index = 0; index < labels.length; index++) {
            labels[index] = label(mVisible.get(index));
        }
        mTvOptionsDialog =
                new AlertDialog.Builder(mContext)
                        .setTitle(R.string.tv_options_title)
                        .setItems(labels, this)
                        .setNegativeButton(R.string.demo_close, null)
                        .show();
    }

    private String label(final Option option) {
        switch (option) {
            case WINTER:
                return mContext.getString(option.mLabel);
            case SCROLL:
                return mContext.getString(mShelves ? R.string.coastal_go_to : option.mLabel);
            case PRESET:
                return formattedLabel(
                        option, CoastalCarousel.presetLabelRes(mCoastalCarousel.preset()));
            case INDICATOR:
                return formattedLabel(
                        option,
                        CoastalCarousel.indicatorStyleLabelRes(mCoastalCarousel.indicatorStyle()));
            default:
                return formattedLabel(
                        option, isChecked(option) ? R.string.tv_state_on : R.string.tv_state_off);
        }
    }

    private String formattedLabel(final Option option, final int value) {
        final String text = mContext.getString(value);
        return mContext.getString(option.mLabel, text);
    }

    @Override
    public void onClick(final DialogInterface dialog, final int which) {
        if (which >= 0 && which < mVisible.size()) {
            apply(mVisible.get(which));
        }
        dialog.dismiss();
    }

    private void apply(final Option option) {
        switch (option) {
            case PRESET:
                showCarouselPresetDialog();
                return;
            case VERTICAL:
                mCoastalCarousel.setVertical(!isChecked(option));
                return;
            case CIRCULAR:
                mCoastalCarousel.setCircularScroll(!isChecked(option));
                return;
            case AUTO_PLAY:
                mCoastalCarousel.setAutoPlayEnabled(!isChecked(option));
                return;
            case INDICATOR:
                mCoastalCarousel.cycleIndicatorStyle();
                return;
            case TAP_FOCUS:
                mCoastalCarousel.setTapToFocusEnabled(!isChecked(option));
                return;
            case PARALLAX:
                mCoastalCarousel.setParallaxEnabled(!isChecked(option));
                return;
            case WINTER:
                mChapterPrints.returnToWinterOpening();
                return;
            case SCROLL:
                mScrollToDialog.show();
                return;
            default:
                throw new AssertionError(option);
        }
    }

    public void close() {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
            mTvOptionsDialog = null;
        }
        if (mCarouselPresetDialog != null) {
            mCarouselPresetDialog.dismiss();
            mCarouselPresetDialog = null;
        }
    }

    private void showCarouselPresetDialog() {
        if (mCarouselPresetDialog != null) {
            mCarouselPresetDialog.dismiss();
        }
        final MaskedCarouselView.Preset[] presets = MaskedCarouselView.Preset.values();
        final CharSequence[] labels = new CharSequence[presets.length];
        for (int index = 0; index < presets.length; index++) {
            labels[index] = mContext.getString(CoastalCarousel.presetLabelRes(presets[index]));
        }
        final int selectedIndex = mCoastalCarousel.preset().ordinal();
        mCarouselPresetDialog =
                new AlertDialog.Builder(mContext)
                        .setTitle(R.string.carousel_preset_dialog_title)
                        .setSingleChoiceItems(
                                labels,
                                selectedIndex,
                                new CarouselPresetChoice(mCoastalCarousel, presets))
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        mCarouselPresetDialog.show();
    }

    private static final class CarouselPresetChoice implements DialogInterface.OnClickListener {
        private final CoastalCarousel mCarousel;
        private final MaskedCarouselView.Preset[] mPresets;

        private CarouselPresetChoice(
                final CoastalCarousel carousel, final MaskedCarouselView.Preset[] presets) {
            mCarousel = carousel;
            mPresets = presets;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            if (which >= 0 && which < mPresets.length) {
                mCarousel.setPreset(mPresets[which]);
            }
            dialog.dismiss();
        }
    }
}
