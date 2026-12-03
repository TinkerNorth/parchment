// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

final class AtlasAdapter extends BaseAdapter implements ItemExtentProvider {
    enum Page {
        CAPTION,
        PRINT,
        NOTES,
        COLLAGE,
        DEPTH_NOTES,
        DEPTH_PRINT
    }

    static final int TILES = 3;
    static final int[] PRINTS = {
        R.drawable.atlas_light,
        R.drawable.atlas_arch,
        R.drawable.atlas_spruce,
        R.drawable.atlas_wharf,
        R.drawable.atlas_stacks
    };
    private static final int[] FRONT_WIDTHS = {300, 180, 540, 240, 300};
    private static final int[] BACK_WIDTHS = {300, 600, 120, 480, 300};
    private static final int REFERENCE_WIDTH = 300;
    private static final int REFERENCE_HEIGHT = 360;

    final Page mPage;
    final boolean mPatterned;
    final boolean mVertical;
    final String[] mPlaces;
    final String[] mNotes;
    final String[] mDetails;
    final String[] mBearings;
    final String[] mDepths;
    final String[] mDepthNotes;
    private final AtlasWalk mWalk;

    AtlasAdapter(final Context context, final AtlasWalk walk, final Page page) {
        mWalk = walk;
        mPage = page;
        mVertical = walk != AtlasWalk.PASSAGE;
        mPatterned = page == Page.NOTES || page == Page.COLLAGE;
        mPlaces = context.getResources().getStringArray(R.array.atlas_places);
        mNotes = context.getResources().getStringArray(R.array.atlas_notes);
        mDetails = context.getResources().getStringArray(R.array.atlas_details);
        mBearings = context.getResources().getStringArray(R.array.atlas_bearings);
        mDepths = context.getResources().getStringArray(R.array.atlas_depths);
        mDepthNotes = context.getResources().getStringArray(R.array.atlas_depth_notes);
    }

    @Override
    public int getCount() {
        if (mWalk == AtlasWalk.SOUNDINGS) return 1;
        return mPatterned ? PRINTS.length * TILES : PRINTS.length;
    }

    @Override
    public String getItem(final int position) {
        if (mWalk == AtlasWalk.SOUNDINGS) return mDepths[0];
        final int scene = sceneAt(position);
        final int member = memberAt(position);
        return member == 0 ? mPlaces[scene] : detailAt(scene, member);
    }

    int sceneAt(final int position) {
        return mPatterned ? position / TILES : position;
    }

    int memberAt(final int position) {
        return mPatterned ? position % TILES : 0;
    }

    String detailAt(final int scene, final int member) {
        return mDetails[scene * (TILES - 1) + member - 1];
    }

    @Override
    public long getItemId(final int position) {
        return ((long) mPage.ordinal() << Integer.SIZE) + position;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public int getItemExtent(final int position, final ViewGroup viewport, final boolean vertical) {
        final int available = vertical ? viewport.getMeasuredHeight() : viewport.getMeasuredWidth();
        if (mPatterned) return 0;
        if (mWalk == AtlasWalk.SOUNDINGS) {
            final int depth = mPage == Page.DEPTH_NOTES ? 1000 : 600;
            return Math.round((float) available * depth / REFERENCE_HEIGHT);
        }
        final int[] widths = mPage == Page.CAPTION ? FRONT_WIDTHS : BACK_WIDTHS;
        return Math.round((float) available * widths[position] / REFERENCE_WIDTH);
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        final AtlasSheet sheet = convertView == null ? newSheet(parent) : (AtlasSheet) convertView;
        sheet.show(position);
        return sheet;
    }

    private AtlasSheet newSheet(final ViewGroup parent) {
        switch (mPage) {
            case PRINT:
            case COLLAGE:
            case DEPTH_PRINT:
                return new AtlasPrint(parent, this);
            default:
                return new AtlasCaption(parent, this);
        }
    }
}
