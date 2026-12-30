// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.content.res.Resources;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.host.SampleColors;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.CarouselAutoPlayController;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

public final class CoastalCarousel
        implements View.OnClickListener,
                CompoundButton.OnCheckedChangeListener,
                View.OnAttachStateChangeListener,
                View.OnLayoutChangeListener {
    private static final float PARALLAX_DEFAULT_FACTOR = 0.5f;
    private static final float PARALLAX_REVEAL_FACTOR = 1.0f;
    private static final float PERCENT_SCALE = 100f;
    private static final float NOTE_MIN_ALPHA = 0.25f;

    private final MaskedCarouselView<?> mGallery;
    private final CarouselIndicatorView mIndicator;
    private final TextView mSelector;
    private final TextView mStatus;
    private final CheckBox mAgslToggle;
    private final TextView mMaskStatus;
    private final CarouselAutoPlayController mAutoPlay = new CarouselAutoPlayController();
    private final AutoPlayProgressBridge mAutoPlayBridge;
    private final MaskTelemetryListener mMaskTelemetry;
    private final Runnable mDeferredStatusRefresh = new RefreshMaskStatusRunnable(this);
    private final CoastalCarouselAdapter mPhotos;
    private boolean mRefreshPosted;
    private boolean mAutoPlayEnabled;
    private boolean mParallaxEnabled;
    private int mMaskCallbackCount;
    private int mLastAutoPlayPosition = -1;
    private int mLastMaskPercent = -1;
    private int mLastFocalPercent = -1;
    private int mLastExposedExtentPx = -1;
    private int mLastFullExtentPx = -1;
    @Nullable private TextView mXml;

    public CoastalCarousel(
            final MaskedCarouselView<?> gallery,
            final CarouselIndicatorView indicator,
            final TextView selector,
            final TextView status,
            final CheckBox agslToggle,
            final TextView maskStatus,
            final MaskedCarouselView.Preset initialPreset,
            final boolean agslEnabled,
            final boolean vertical,
            final boolean circular,
            final boolean autoPlay,
            final CarouselIndicatorView.Style indicatorStyle,
            final boolean tapToFocus,
            final boolean parallax,
            final boolean shortLoop) {
        mGallery = gallery;
        mIndicator = indicator;
        mSelector = selector;
        mStatus = status;
        mAgslToggle = agslToggle;
        mMaskStatus = maskStatus;
        final boolean tvMode = TvMode.isTelevision(gallery.getContext());
        mPhotos = new CoastalCarouselAdapter(gallery.getResources(), shortLoop, tvMode, this);
        mAutoPlayBridge = new AutoPlayProgressBridge(this);
        mMaskTelemetry = new MaskTelemetryListener(this);

        final Resources resources = gallery.getResources();
        mIndicator.setActiveColor(SampleColors.resolve(resources, R.color.suite_accent));
        mIndicator.setInactiveColor(SampleColors.resolve(resources, R.color.suite_outline));
        mIndicator.setStyle(indicatorStyle);
        mIndicator.attachTo(mGallery);

        mStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mSelector.setVisibility(View.VISIBLE);
        mSelector.setOnClickListener(this);
        mGallery.setHardwareShaderMaskingEnabled(agslEnabled);
        mAgslToggle.setChecked(agslEnabled);
        mAgslToggle.setOnCheckedChangeListener(this);
        mGallery.addOnAttachStateChangeListener(this);
        if (mGallery.isAttachedToWindow()) {
            mGallery.addOnLayoutChangeListener(this);
        }

        setPreset(initialPreset);
        setVertical(vertical);
        setCircularScroll(circular);
        setTapToFocusEnabled(tapToFocus);
        setParallaxEnabled(parallax);
        setAutoPlayEnabled(autoPlay);
    }

    public MaskedCarouselView.Preset preset() {
        return mGallery.getPreset();
    }

    public boolean multiBrowse() {
        return mGallery.getPreset() == MaskedCarouselView.Preset.MULTI_BROWSE;
    }

    public boolean agslMaskEnabled() {
        return mGallery.isHardwareShaderMaskingEnabled();
    }

    public boolean isVertical() {
        return mGallery.isVertical();
    }

    public boolean isCircularScroll() {
        return mGallery.isCircularScroll();
    }

    public boolean isAutoPlayEnabled() {
        return mAutoPlayEnabled;
    }

    public CarouselIndicatorView.Style indicatorStyle() {
        return mIndicator.getStyle();
    }

    public boolean isTapToFocusEnabled() {
        return mGallery.isTapToFocusEnabled();
    }

    public boolean isParallaxEnabled() {
        return mParallaxEnabled;
    }

    public CarouselIndicatorView indicator() {
        return mIndicator;
    }

    public CarouselAutoPlayController autoPlayController() {
        return mAutoPlay;
    }

    public int maskCallbackCount() {
        return mMaskCallbackCount;
    }

    public int lastAutoPlayPosition() {
        return mLastAutoPlayPosition;
    }

    public void stepPreset(final int delta) {
        final MaskedCarouselView.Preset[] presets = MaskedCarouselView.Preset.values();
        final int nextIndex = (preset().ordinal() + delta + presets.length) % presets.length;
        setPreset(presets[nextIndex]);
    }

    public static int indicatorStyleLabelRes(final CarouselIndicatorView.Style style) {
        return indicatorStyleLabel(style);
    }

    public void setPreset(final MaskedCarouselView.Preset preset) {
        mGallery.setPreset(preset);
        final Resources resources = mGallery.getResources();
        mSelector.setText(
                resources.getString(
                        R.string.carousel_preset_button,
                        resources.getString(presetLabelRes(preset))));
        refreshXml();
        refreshMaskStatus();
    }

    public void setVertical(final boolean vertical) {
        mGallery.setVertical(vertical);
        refreshXml();
    }

    public void setCircularScroll(final boolean circular) {
        mGallery.setCircularScroll(circular);
        mIndicator.setCircular(circular);
        refreshXml();
    }

    public void setAutoPlayEnabled(final boolean enabled) {
        mAutoPlayEnabled = enabled;
        mLastAutoPlayPosition = -1;
        if (enabled) {
            mAutoPlay.setOnAutoPlayProgressListener(mAutoPlayBridge);
            mAutoPlay.attach(mGallery);
        } else {
            mAutoPlay.setOnAutoPlayProgressListener(null);
            mAutoPlay.detach();
            mIndicator.setSegmentProgress(0f);
        }
        refreshXml();
    }

    public CarouselIndicatorView.Style cycleIndicatorStyle() {
        final CarouselIndicatorView.Style[] styles = CarouselIndicatorView.Style.values();
        final int nextIndex = (mIndicator.getStyle().ordinal() + 1) % styles.length;
        final CarouselIndicatorView.Style next = styles[nextIndex];
        setIndicatorStyle(next);
        final Resources resources = mGallery.getResources();
        mStatus.setText(
                resources.getString(
                        R.string.carousel_indicator_style_status,
                        resources.getString(indicatorStyleLabel(next))));
        return next;
    }

    public void setIndicatorStyle(final CarouselIndicatorView.Style style) {
        mIndicator.setStyle(style);
        refreshXml();
    }

    public void setTapToFocusEnabled(final boolean enabled) {
        mGallery.setTapToFocusEnabled(enabled);
        refreshXml();
    }

    public void setParallaxEnabled(final boolean enabled) {
        mParallaxEnabled = enabled;
        mLastMaskPercent = -1;
        mLastFocalPercent = -1;
        mLastExposedExtentPx = -1;
        mLastFullExtentPx = -1;
        mGallery.setItemMaskParallaxFactor(
                enabled ? PARALLAX_REVEAL_FACTOR : PARALLAX_DEFAULT_FACTOR);
        mGallery.setFocalSnapEnabled(enabled);
        mGallery.setOnCarouselItemMaskListener(enabled ? mMaskTelemetry : null);
        if (!enabled) {
            resetVisibleNoteAlphas();
        }
        refreshXml();
    }

    public void close() {
        mAutoPlayEnabled = false;
        mLastAutoPlayPosition = -1;
        mAutoPlay.setOnAutoPlayProgressListener(null);
        mAutoPlay.detach();
        mIndicator.detach();
        mGallery.setOnCarouselItemMaskListener(null);
        mGallery.removeOnAttachStateChangeListener(this);
        mGallery.removeOnLayoutChangeListener(this);
        mGallery.removeCallbacks(mDeferredStatusRefresh);
        mRefreshPosted = false;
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

    public void bindXml(final TextView xml) {
        mXml = xml;
        refreshXml();
    }

    private void refreshXml() {
        if (mXml == null) {
            return;
        }
        mXml.setText(
                PlaygroundXml.carousel(
                        mXml.getResources(),
                        preset(),
                        isVertical(),
                        isCircularScroll(),
                        agslMaskEnabled(),
                        isTapToFocusEnabled(),
                        isParallaxEnabled(),
                        isAutoPlayEnabled(),
                        indicatorStyle()));
    }

    public CoastAdapter adapter() {
        return mPhotos;
    }

    public boolean showFocusedNote() {
        final View focused = mGallery.findFocus();
        int position = focused != null ? mGallery.getPositionForView(focused) : -1;
        if (position < 0 || position >= mPhotos.getCount()) {
            position = mGallery.getCurrentFocalPosition();
        }
        if (position >= 0 && position < mPhotos.getCount()) {
            mStatus.setText(mPhotos.noteAt(position));
            return true;
        }
        return false;
    }

    @Override
    public void onClick(final View action) {
        if (action == mSelector) {
            final MaskedCarouselView.Preset[] presets = MaskedCarouselView.Preset.values();
            final int nextIndex = (preset().ordinal() + 1) % presets.length;
            setPreset(presets[nextIndex]);
        } else {
            final int position = mGallery.getPositionForView(action);
            if (position >= 0) {
                mStatus.setText(mPhotos.noteAt(position));
            }
        }
    }

    @Override
    public void onCheckedChanged(final CompoundButton buttonView, final boolean isChecked) {
        if (buttonView == mAgslToggle) {
            mGallery.setHardwareShaderMaskingEnabled(isChecked);
            refreshXml();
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

    private void resetVisibleNoteAlphas() {
        final int count = mGallery.getChildCount();
        for (int index = 0; index < count; index++) {
            final View note = CoastAdapter.noteButton(mGallery.getChildAt(index));
            if (note != null) {
                note.setAlpha(1f);
            }
        }
    }

    private void onAutoPlayProgress(final int currentPosition, final float progressFraction) {
        mIndicator.setSegmentProgress(progressFraction);
        if (currentPosition != mLastAutoPlayPosition
                && currentPosition >= 0
                && currentPosition < mPhotos.getCount()) {
            mLastAutoPlayPosition = currentPosition;
            mStatus.setText(mPhotos.noteAt(currentPosition));
        }
    }

    private void onMaskChanged(
            final MaskedCarouselView<?> carousel,
            final View itemView,
            final int position,
            final float maskFraction,
            final float focalFraction,
            final int exposedExtentPx,
            final int fullExtentPx) {
        if (carousel != mGallery) {
            return;
        }
        mMaskCallbackCount++;
        final View note = CoastAdapter.noteButton(itemView);
        if (note != null) {
            note.setAlpha(Math.max(NOTE_MIN_ALPHA, Math.min(1f, maskFraction)));
        }
        if (!mParallaxEnabled || position != carousel.getCurrentFocalPosition()) {
            return;
        }
        final int maskPct = Math.round(maskFraction * PERCENT_SCALE);
        final int focalPct = Math.round(focalFraction * PERCENT_SCALE);
        if (maskPct == mLastMaskPercent
                && focalPct == mLastFocalPercent
                && exposedExtentPx == mLastExposedExtentPx
                && fullExtentPx == mLastFullExtentPx) {
            return;
        }
        mLastMaskPercent = maskPct;
        mLastFocalPercent = focalPct;
        mLastExposedExtentPx = exposedExtentPx;
        mLastFullExtentPx = fullExtentPx;
        mStatus.setText(
                carousel.getResources()
                        .getString(
                                R.string.carousel_parallax_status,
                                maskPct,
                                focalPct,
                                exposedExtentPx,
                                fullExtentPx));
    }

    static int presetLabelRes(final MaskedCarouselView.Preset preset) {
        switch (preset) {
            case MULTI_BROWSE:
                return R.string.carousel_preset_multi_browse;
            case CENTERED_HERO:
                return R.string.carousel_preset_centered_hero;
            case UNCONTAINED:
                return R.string.carousel_preset_uncontained;
            case FULL_SCREEN:
                return R.string.carousel_preset_full_screen;
            case HERO:
            default:
                return R.string.carousel_preset_hero;
        }
    }

    private static int indicatorStyleLabel(final CarouselIndicatorView.Style style) {
        switch (style) {
            case EXPANDING_PILL:
                return R.string.carousel_indicator_pill;
            case SCROLLING_DOTS:
                return R.string.carousel_indicator_dots;
            case SEGMENTED_BAR:
                return R.string.carousel_indicator_segmented;
            case WORM:
            default:
                return R.string.carousel_indicator_worm;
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

    private static final class AutoPlayProgressBridge
            implements CarouselAutoPlayController.OnAutoPlayProgressListener {
        private final CoastalCarousel mOwner;

        private AutoPlayProgressBridge(final CoastalCarousel owner) {
            mOwner = owner;
        }

        @Override
        public void onAutoPlayProgress(final int currentPosition, final float progressFraction) {
            mOwner.onAutoPlayProgress(currentPosition, progressFraction);
        }
    }

    private static final class MaskTelemetryListener
            implements MaskedCarouselView.OnCarouselItemMaskListener {
        private final CoastalCarousel mOwner;

        private MaskTelemetryListener(final CoastalCarousel owner) {
            mOwner = owner;
        }

        @Override
        public void onCarouselItemMaskChanged(
                @NonNull final MaskedCarouselView<?> carousel,
                @NonNull final View itemView,
                final int position,
                final float maskFraction,
                final float focalFraction,
                final int exposedExtentPx,
                final int fullExtentPx) {
            mOwner.onMaskChanged(
                    carousel,
                    itemView,
                    position,
                    maskFraction,
                    focalFraction,
                    exposedExtentPx,
                    fullExtentPx);
        }
    }
}
