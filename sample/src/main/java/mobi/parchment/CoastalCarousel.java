// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

final class CoastalCarousel extends CoastAdapter implements View.OnClickListener {
    private final MaskedCarouselView<?> mGallery;
    private final TextView mSelector;
    private final TextView mStatus;
    private TextView mXml;

    CoastalCarousel(
            final MaskedCarouselView<?> gallery,
            final TextView selector,
            final TextView status,
            final boolean multi) {
        super(gallery.getResources(), R.layout.coastal_carousel_print);
        mGallery = gallery;
        mSelector = selector;
        mStatus = status;
        mStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mSelector.setVisibility(View.VISIBLE);
        mSelector.setOnClickListener(this);
        choose(multi);
    }

    boolean multiBrowse() {
        return mGallery.getPreset() == MaskedCarouselView.Preset.MULTI_BROWSE;
    }

    private void choose(final boolean multi) {
        mGallery.setPreset(
                multi ? MaskedCarouselView.Preset.MULTI_BROWSE : MaskedCarouselView.Preset.HERO);
        mSelector.setText(multi ? R.string.carousel_use_hero : R.string.carousel_use_multi);
        if (mXml != null) bindXml(mXml);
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
}
