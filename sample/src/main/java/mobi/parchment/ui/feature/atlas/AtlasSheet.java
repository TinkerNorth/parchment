// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;

abstract class AtlasSheet extends FrameLayout {
    static final int[] DEPTH_GRAVITIES = {Gravity.TOP, Gravity.CENTER_VERTICAL, Gravity.BOTTOM};
    final AtlasAdapter mAtlas;
    private final ViewGroup mViewport;
    private int mPosition;

    AtlasSheet(final ViewGroup viewport, final AtlasAdapter atlas) {
        super(viewport.getContext());
        mAtlas = atlas;
        mViewport = viewport;
        setLayoutParams(
                new ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    final void show(final int position) {
        mPosition = position;
        bind(mAtlas.sceneAt(position), mAtlas.memberAt(position));
    }

    abstract void bind(int scene, int member);

    @Override
    protected final void onMeasure(final int widthSpec, final int heightSpec) {
        if (mAtlas.mPatterned) {
            super.onMeasure(widthSpec, heightSpec);
            return;
        }
        final int extent = mAtlas.getItemExtent(mPosition, mViewport, mAtlas.mVertical);
        final int along = MeasureSpec.makeMeasureSpec(extent, MeasureSpec.EXACTLY);
        if (mAtlas.mVertical) super.onMeasure(widthSpec, along);
        else super.onMeasure(along, heightSpec);
    }
}
