// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.dispatches;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.concurrent.Executor;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AsyncListAdapter;
import mobi.parchment.widget.adapterview.TypedViewFactory;

public final class DispatchReportsAdapter extends AsyncListAdapter<Integer>
        implements TypedViewFactory {
    private final String[] mPlaces;
    private final String[] mReports;
    @Nullable private final TypedViewFactory mViewFactory;

    public DispatchReportsAdapter(
            final Executor worker,
            final Resources resources,
            @Nullable final TypedViewFactory viewFactory) {
        super(worker);
        mPlaces = resources.getStringArray(R.array.atlas_places);
        mReports = resources.getStringArray(R.array.dispatches_reports);
        mViewFactory = viewFactory;
    }

    @Override
    protected long getStableId(final Integer id) {
        return id;
    }

    @Override
    protected boolean areContentsTheSame(final Integer previous, final Integer next) {
        return previous.equals(next);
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
        return LayoutInflater.from(context).inflate(R.layout.dispatch_report, parent, false);
    }

    @Override
    public View getView(final int position, final View convert, final ViewGroup parent) {
        final View row = convert == null ? createView(parent.getContext(), parent, 0) : convert;
        final int id = getItem(position);
        final int scene = (id - 1) % mPlaces.length;
        final String station =
                parent.getResources().getString(R.string.dispatches_station, id, mPlaces[scene]);
        final ReportHolder holder = ReportHolder.from(row);
        holder.mPhoto.showScene(scene, 0);
        holder.mStation.setText(station);
        holder.mReport.setText(mReports[(id - 1) % mReports.length]);
        return row;
    }

    private static final class ReportHolder {
        private final CoastImage mPhoto;
        private final TextView mStation;
        private final TextView mReport;

        private ReportHolder(final View row) {
            mPhoto = row.findViewById(R.id.dispatches_photo);
            mStation = row.findViewById(R.id.dispatches_station);
            mReport = row.findViewById(R.id.dispatches_report);
        }

        private static ReportHolder from(final View row) {
            final Object tag = row.getTag();
            if (tag instanceof ReportHolder) {
                return (ReportHolder) tag;
            }
            final ReportHolder holder = new ReportHolder(row);
            row.setTag(holder);
            return holder;
        }
    }
}
