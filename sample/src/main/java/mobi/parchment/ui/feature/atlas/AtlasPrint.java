// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;

public final class AtlasPrint extends AtlasSheet {
    private static final int[] ACROSS = {Gravity.START, Gravity.CENTER_HORIZONTAL, Gravity.END};
    private final CoastImage mImage;
    private final TextView[] mMarks;

    AtlasPrint(final ViewGroup parent, final AtlasAdapter atlas) {
        super(parent, atlas);
        mImage = new CoastImage(getContext(), null);
        mImage.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(mImage, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        final boolean collage = atlas.mPage == AtlasWalk.Page.COLLAGE;
        mMarks = new TextView[collage ? 1 : CoastalCatalog.TILES];
        final LayoutInflater inflater = LayoutInflater.from(getContext());
        for (int index = 0; index < mMarks.length; index++) {
            final TextView mark = (TextView) inflater.inflate(R.layout.atlas_mark, this, false);
            final LayoutParams params = (LayoutParams) mark.getLayoutParams();
            params.gravity =
                    atlas.mVertical
                            ? Gravity.END | DEPTH_GRAVITIES[index]
                            : Gravity.TOP | ACROSS[index];
            mMarks[index] = mark;
            addView(mark);
        }
    }

    @Override
    void bind(final int scene, final int member) {
        if (mAtlas.mPage == AtlasWalk.Page.DEPTH_PRINT) {
            mImage.show(R.drawable.atlas_pool, 0);
            for (int index = 0; index < mMarks.length; index++) {
                mMarks[index].setText(
                        getResources()
                                .getString(
                                        R.string.atlas_depth_mark,
                                        index + 1,
                                        mAtlas.mDepths[index]));
            }
        } else {
            mImage.showScene(scene, member);
            labelCoast(scene, member);
        }
    }

    private void labelCoast(final int scene, final int member) {
        if (mAtlas.mPage == AtlasWalk.Page.COLLAGE) {
            mMarks[0].setText(member == 0 ? mAtlas.mPlaces[scene] : mAtlas.detailAt(scene, member));
            return;
        }
        for (int index = 0; index < mMarks.length; index++) {
            mMarks[index].setText(mAtlas.mBearings[index]);
        }
    }
}
