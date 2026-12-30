// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.editorial;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.generated.EditorialSurveyRowFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.StableIdLookup;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;

public final class EditorialMillionAdapter extends BaseAdapter
        implements FixedItemExtentProvider, StableIdLookup, TypedViewFactory {
    public static final int SURVEY_COUNT = 1_000_000;
    private static final int ROW_HEIGHT_IN_EMS = 5;
    private static final int[] TIDE_CM = {
        118, 134, 159, 188, 219, 244, 261, 252, 224, 191, 162, 131
    };
    private static final int[] SOUNDING_M = {6, 9, 14, 19, 24, 31, 27, 21, 15, 11};

    private final Resources mResources;
    private final String[] mPlaces;
    private final String[] mBearings;
    @Nullable private final TypedViewFactory mViewFactory;
    private final int mRowHeight;

    public EditorialMillionAdapter(final Resources resources) {
        this(resources, EditorialSurveyRowFactory.INSTANCE);
    }

    public EditorialMillionAdapter(
            final Resources resources, @Nullable final TypedViewFactory viewFactory) {
        mResources = resources;
        mPlaces = resources.getStringArray(R.array.atlas_places);
        mBearings = resources.getStringArray(R.array.atlas_bearings);
        mViewFactory = viewFactory;
        final int minHeight = resources.getDimensionPixelSize(R.dimen.editorial_survey_min_height);
        final int typeSize = resources.getDimensionPixelSize(R.dimen.editorial_survey_type_size);
        mRowHeight = Math.max(minHeight, ROW_HEIGHT_IN_EMS * typeSize);
    }

    public int getRowHeight() {
        return mRowHeight;
    }

    @Override
    public int getCount() {
        return SURVEY_COUNT;
    }

    @Override
    public String getItem(final int position) {
        final String place = mPlaces[position % mPlaces.length];
        final String bearing = mBearings[(position / mPlaces.length) % mBearings.length];
        return mResources.getString(R.string.editorial_survey_title, place, bearing);
    }

    @Override
    public long getItemId(final int position) {
        return position;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public int positionForStableId(final long id) {
        return id >= 0L && id < SURVEY_COUNT ? (int) id : -1;
    }

    @Override
    public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
        return vertical ? mRowHeight : 0;
    }

    @Override
    @NonNull
    public View createView(
            @NonNull final Context context, final ViewGroup parent, final int viewType) {
        if (viewType != 0) {
            throw new IllegalArgumentException("Unsupported viewType: " + viewType);
        }
        if (mViewFactory != null) {
            return mViewFactory.createView(context, parent, viewType);
        }
        return LayoutInflater.from(context).inflate(R.layout.editorial_survey_row, parent, false);
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        final View row =
                convertView != null ? convertView : createView(parent.getContext(), parent, 0);
        final ViewGroup.LayoutParams params = row.getLayoutParams();
        if (params != null) {
            params.height = mRowHeight;
        } else {
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mRowHeight));
        }
        final String title = getItem(position);
        final int tideCm = TIDE_CM[position % TIDE_CM.length];
        final int soundingM = SOUNDING_M[(position / 3) % SOUNDING_M.length];
        final SurveyHolder holder = SurveyHolder.from(row);
        holder.mIndex.setText(mResources.getString(R.string.editorial_survey_index, position));
        holder.mTitle.setText(title);
        holder.mMeta.setText(
                mResources.getString(R.string.editorial_survey_meta, tideCm, soundingM));
        row.setContentDescription(
                mResources.getString(R.string.editorial_survey_a11y, position, title, tideCm));
        return row;
    }

    private static final class SurveyHolder {
        private final TextView mIndex;
        private final TextView mTitle;
        private final TextView mMeta;

        private SurveyHolder(final View row) {
            mIndex = row.findViewById(R.id.editorial_survey_index);
            mTitle = row.findViewById(R.id.editorial_survey_title);
            mMeta = row.findViewById(R.id.editorial_survey_meta);
        }

        private static SurveyHolder from(final View row) {
            final Object tag = row.getTag();
            if (tag instanceof SurveyHolder) {
                return (SurveyHolder) tag;
            }
            final SurveyHolder holder = new SurveyHolder(row);
            row.setTag(holder);
            return holder;
        }
    }
}
