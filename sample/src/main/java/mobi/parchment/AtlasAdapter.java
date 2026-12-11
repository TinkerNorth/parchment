// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.Arrays;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

final class AtlasAdapter extends BaseAdapter implements ItemExtentProvider {
    enum Page {
        CAPTION,
        PRINT,
        NOTES,
        COLLAGE,
        DEPTH_NOTES,
        DEPTH_PRINT,
        FIELD_NOTE
    }

    static final int TILES = 3;
    static final int DETAILS_PER_SCENE = 4;
    static final int[] PRINTS = {
        R.drawable.atlas_light,
        R.drawable.atlas_arch,
        R.drawable.atlas_spruce,
        R.drawable.atlas_wharf,
        R.drawable.atlas_stacks
    };
    private static final int[] FRONT_WIDTHS = {300, 180, 540, 240, 300};
    private static final int[] BACK_WIDTHS = {300, 600, 120, 480, 300};
    // Adjacent print centers are three quarters as far apart as the corresponding captions.
    private static final int[] PASSAGE_CAPTIONS = {300, 420, 180, 540, 300};
    private static final int[] PASSAGE_PRINTS = {300, 240, 210, 330, 300};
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
    private final int[] mStarts;
    private final boolean mDepth;
    private final AtlasWalk mWalk;
    private AtlasCaption.Reserve mCaptionReserve;

    AtlasAdapter(final Context context, final AtlasWalk walk, final Page page) {
        this(
                context,
                walk,
                page,
                walk != AtlasWalk.PASSAGE,
                page == Page.NOTES || page == Page.COLLAGE,
                walk == AtlasWalk.SOUNDINGS
                        ? new int[] {0, 1}
                        : uniformScenes(page == Page.NOTES || page == Page.COLLAGE ? TILES : 1));
    }

    private AtlasAdapter(
            final Context context,
            final AtlasWalk walk,
            final Page page,
            final boolean vertical,
            final boolean patterned,
            final int[] starts) {
        mPage = page;
        mWalk = walk;
        mVertical = vertical;
        mPatterned = patterned;
        mStarts = starts;
        mDepth = page == Page.DEPTH_NOTES || page == Page.DEPTH_PRINT;
        mPlaces = context.getResources().getStringArray(R.array.atlas_places);
        mNotes = context.getResources().getStringArray(R.array.atlas_notes);
        mDetails = context.getResources().getStringArray(R.array.atlas_details);
        mBearings = context.getResources().getStringArray(R.array.atlas_bearings);
        mDepths = context.getResources().getStringArray(R.array.atlas_depths);
        mDepthNotes = context.getResources().getStringArray(R.array.atlas_depth_notes);
    }

    static AtlasAdapter forPlane(
            final Context context, final PlaygroundOptions options, final boolean foreground) {
        final ViewKind kind = options.getViewKind();
        final boolean grouped = kind != ViewKind.listView;
        final Page page =
                foreground
                        ? (grouped ? Page.NOTES : Page.CAPTION)
                        : (grouped ? Page.COLLAGE : Page.PRINT);
        final int[] starts;
        if (kind == ViewKind.gridPatternView) {
            starts = new int[PRINTS.length + 1];
            for (int i = 0; i < PRINTS.length; i++)
                starts[i + 1] = starts[i] + options.getPattern().itemCountInGroup(i);
        } else {
            starts = uniformScenes(grouped ? options.getViewsPerCell().getCount() : 1);
        }
        return new AtlasAdapter(
                context,
                null,
                page,
                options.getOrientation() == OrientationOption.vertical,
                kind == ViewKind.gridPatternView,
                starts);
    }

    private static int[] uniformScenes(final int itemsPerScene) {
        final int[] starts = new int[PRINTS.length + 1];
        for (int i = 1; i < starts.length; i++) starts[i] = i * itemsPerScene;
        return starts;
    }

    @Override
    public int getCount() {
        return mStarts[mStarts.length - 1];
    }

    @Override
    public String getItem(final int position) {
        if (mDepth) return mDepths[0];
        final int scene = sceneAt(position);
        final int member = memberAt(position);
        return member == 0 ? mPlaces[scene] : detailAt(scene, member);
    }

    int sceneAt(final int position) {
        final int index = Arrays.binarySearch(mStarts, position);
        return index >= 0 ? index : -index - 2;
    }

    int memberAt(final int position) {
        return position - mStarts[sceneAt(position)];
    }

    String detailAt(final int scene, final int member) {
        return mDetails[scene * DETAILS_PER_SCENE + member - 1];
    }

    @Override
    public long getItemId(final int position) {
        return idFor(mPage, position);
    }

    static long idFor(final Page page, final int position) {
        return ((long) page.ordinal() << Integer.SIZE) + position;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public int getItemExtent(final int position, final ViewGroup viewport, final boolean vertical) {
        final int available = vertical ? viewport.getMeasuredHeight() : viewport.getMeasuredWidth();
        if (mPatterned) return 0;
        if (mDepth) {
            final int depth = mPage == Page.DEPTH_NOTES ? 1000 : 600;
            return Math.round((float) available * depth / REFERENCE_HEIGHT);
        }
        if (mWalk == AtlasWalk.FIELD_CARDS)
            return FieldNotesPattern.printHeight(viewport, position == getCount() - 1);
        final int[] widths;
        if (mWalk == AtlasWalk.PASSAGE)
            widths = mPage == Page.CAPTION ? PASSAGE_CAPTIONS : PASSAGE_PRINTS;
        else widths = mPage == Page.CAPTION || mPage == Page.NOTES ? FRONT_WIDTHS : BACK_WIDTHS;
        return Math.round((float) available * widths[sceneAt(position)] / REFERENCE_WIDTH);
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
                return mCaptionReserve == null
                        ? new AtlasCaption(parent, this)
                        : mCaptionReserve.take(parent);
        }
    }

    void preparePassageCaptions(final AbstractAdapterView<?, ?> foreground) {
        mCaptionReserve = new AtlasCaption.Reserve(foreground, this);
    }
}
