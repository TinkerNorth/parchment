// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;

final class CoastalCarouselAdapter extends CoastAdapter {
    private final boolean mTvMode;
    private final View.OnClickListener mOpenNote;

    CoastalCarouselAdapter(
            final Resources resources,
            final boolean shortLoop,
            final boolean tvMode,
            final View.OnClickListener openNote) {
        super(resources, R.layout.coastal_carousel_print, shortLoop);
        mTvMode = tvMode;
        mOpenNote = openNote;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final View row = super.getView(position, recycled, parent);
        final View note = CoastAdapter.noteButton(row);
        note.setAlpha(1f);
        note.setContentDescription(
                row.getResources().getString(R.string.coastal_note_for, getItem(position)));
        note.setOnClickListener(mOpenNote);
        if (mTvMode) {
            note.setFocusable(false);
            note.setFocusableInTouchMode(false);
        }
        return row;
    }
}
