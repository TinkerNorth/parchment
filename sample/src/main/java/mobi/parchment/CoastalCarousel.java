// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

final class CoastalCarousel extends CoastAdapter
        implements View.OnClickListener,
                CompoundButton.OnCheckedChangeListener,
                View.OnAttachStateChangeListener,
                View.OnLayoutChangeListener {
    private final MaskedCarouselView<?> mGallery;
    private final TextView mSelector;
    private final TextView mStatus;
    private final CheckBox mAgslToggle;
    private final TextView mMaskStatus;
    private final Runnable mDeferredStatusRefresh = new RefreshMaskStatusRunnable(this);
    private boolean mRefreshPosted;
    private TextView mXml;

    CoastalCarousel(
            final MaskedCarouselView<?> gallery,
            final TextView selector,
            final TextView status,
            final LinearLayout controls,
            final CheckBox agslToggle,
            final TextView maskStatus,
            final boolean multi,
            final boolean agslEnabled) {
        super(gallery.getResources(), R.layout.coastal_carousel_print);
        mGallery = gallery;
        mSelector = selector;
        mStatus = status;
        mAgslToggle = agslToggle;
        mMaskStatus = maskStatus;
        mStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mSelector.setVisibility(View.VISIBLE);
        mSelector.setOnClickListener(this);
        layoutControlsForOrientation(controls);
        mGallery.setHardwareShaderMaskingEnabled(agslEnabled);
        mAgslToggle.setChecked(agslEnabled);
        mAgslToggle.setOnCheckedChangeListener(this);
        mGallery.addOnAttachStateChangeListener(this);
        if (mGallery.isAttachedToWindow()) {
            mGallery.addOnLayoutChangeListener(this);
        }
        choose(multi);
    }

    private void layoutControlsForOrientation(final LinearLayout controls) {
        final boolean landscape =
                controls.getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE;
        if (!landscape) {
            return;
        }
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout.LayoutParams toggleParams =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mAgslToggle.setLayoutParams(toggleParams);
        final LinearLayout.LayoutParams statusParams =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statusParams.setMarginStart(
                controls.getResources().getDimensionPixelSize(R.dimen.suite_space_sm));
        mMaskStatus.setLayoutParams(statusParams);
    }

    boolean multiBrowse() {
        return mGallery.getPreset() == MaskedCarouselView.Preset.MULTI_BROWSE;
    }

    boolean agslMaskEnabled() {
        return mGallery.isHardwareShaderMaskingEnabled();
    }

    private void choose(final boolean multi) {
        mGallery.setPreset(
                multi ? MaskedCarouselView.Preset.MULTI_BROWSE : MaskedCarouselView.Preset.HERO);
        mSelector.setText(multi ? R.string.carousel_use_hero : R.string.carousel_use_multi);
        if (mXml != null) bindXml(mXml);
        refreshMaskStatus();
    }

    private String computeMaskStatus() {
        final float density = mGallery.getResources().getDisplayMetrics().density;
        final int radiusDp =
                density > 0f
                        ? Math.round(mGallery.getCardCornerRadius() / density)
                        : Math.round(mGallery.getCardCornerRadius());
        final int message;
        if (mGallery.isHardwareShaderMaskingActive()) {
            message = R.string.carousel_mask_status_agsl;
        } else if (!mGallery.isHardwareShaderMaskingEnabled()) {
            message = R.string.carousel_mask_status_fallback_disabled;
        } else {
            message = R.string.carousel_mask_status_fallback_unsupported;
        }
        return mGallery.getResources().getString(message, radiusDp);
    }

    private void refreshMaskStatus() {
        mRefreshPosted = false;
        final String expected = computeMaskStatus();
        if (!expected.contentEquals(mMaskStatus.getText())) {
            mMaskStatus.setText(expected);
        }
    }

    void bindXml(final TextView xml) {
        mXml = xml;
        xml.setText(PlaygroundXml.carousel(xml.getResources(), multiBrowse()));
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final View row = super.getView(position, recycled, parent);
        final View note = row.findViewById(R.id.coastal_note);
        note.setContentDescription(
                row.getResources().getString(R.string.coastal_note_for, getItem(position)));
        note.setOnClickListener(this);
        return row;
    }

    @Override
    public void onClick(final View action) {
        if (action == mSelector) {
            choose(!multiBrowse());
        } else {
            final int position = mGallery.getPositionForView(action);
            if (position >= 0) mStatus.setText(noteAt(position));
        }
    }

    @Override
    public void onCheckedChanged(final CompoundButton buttonView, final boolean isChecked) {
        if (buttonView == mAgslToggle) {
            mGallery.setHardwareShaderMaskingEnabled(isChecked);
            refreshMaskStatus();
        }
    }

    @Override
    public void onViewAttachedToWindow(final View view) {
        if (view == mGallery) {
            mGallery.removeOnLayoutChangeListener(this);
            mGallery.addOnLayoutChangeListener(this);
            refreshMaskStatus();
        }
    }

    @Override
    public void onViewDetachedFromWindow(final View view) {
        if (view == mGallery) {
            mGallery.removeOnLayoutChangeListener(this);
            mGallery.removeCallbacks(mDeferredStatusRefresh);
            mRefreshPosted = false;
        }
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
        if (view != mGallery) {
            return;
        }
        final String expected = computeMaskStatus();
        if (expected.contentEquals(mMaskStatus.getText())) {
            return;
        }
        if (mGallery.isInLayout() || mMaskStatus.isInLayout()) {
            if (!mRefreshPosted) {
                mRefreshPosted = true;
                mGallery.post(mDeferredStatusRefresh);
            }
        } else {
            mMaskStatus.setText(expected);
        }
    }

    private static final class RefreshMaskStatusRunnable implements Runnable {
        private final CoastalCarousel mOwner;

        private RefreshMaskStatusRunnable(final CoastalCarousel owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.refreshMaskStatus();
        }
    }
}
