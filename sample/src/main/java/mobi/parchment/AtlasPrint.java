// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import mobi.parchment.sample.R;

final class AtlasPrint extends AtlasSheet {
    private static final int[] ACROSS = {Gravity.START, Gravity.CENTER_HORIZONTAL, Gravity.END};
    private final PrintImage mImage;
    private final TextView[] mMarks;

    AtlasPrint(final ViewGroup parent, final AtlasAdapter atlas) {
        super(parent, atlas);
        mImage = new PrintImage(getContext());
        mImage.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(mImage, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        final boolean collage = atlas.mPage == AtlasAdapter.Page.COLLAGE;
        mMarks = new TextView[collage ? 1 : AtlasAdapter.TILES];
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
        if (mAtlas.mPage == AtlasAdapter.Page.DEPTH_PRINT) {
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
            mImage.show(AtlasAdapter.PRINTS[scene], member);
            labelCoast(scene, member);
        }
    }

    private void labelCoast(final int scene, final int member) {
        if (mAtlas.mPatterned) {
            mMarks[0].setText(member == 0 ? mAtlas.mPlaces[scene] : mAtlas.detailAt(scene, member));
            return;
        }
        for (int index = 0; index < mMarks.length; index++) {
            mMarks[index].setText(mAtlas.mBearings[index]);
        }
    }

    private static final class PrintImage extends ImageView {
        private static final float DETAIL_SCALE = 1.65f;
        private final Matrix mCrop = new Matrix();
        private int mMember;

        PrintImage(final Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
        }

        void show(final int resource, final int member) {
            mMember = member;
            setImageResource(resource);
            crop();
        }

        @Override
        protected void onSizeChanged(
                final int width, final int height, final int oldWidth, final int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            crop();
        }

        private void crop() {
            final Drawable print = getDrawable();
            if (print == null || getWidth() == 0 || getHeight() == 0) return;
            final int width = print.getIntrinsicWidth();
            final int height = print.getIntrinsicHeight();
            final float cover = Math.max((float) getWidth() / width, (float) getHeight() / height);
            final float scale = mMember == 0 ? cover : cover * DETAIL_SCALE;
            final float focusY = mMember == 0 ? 0.4f : mMember == 1 ? 0.17f : 0.75f;
            final float offsetX = (getWidth() - width * scale) * 0.5f;
            final float offsetY = (getHeight() - height * scale) * focusY;
            mCrop.setScale(scale, scale);
            mCrop.postTranslate(offsetX, offsetY);
            setImageMatrix(mCrop);
        }
    }
}
