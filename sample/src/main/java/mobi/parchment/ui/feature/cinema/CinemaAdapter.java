// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.Target;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.domain.cinema.CinemaPlaybackSnapshot;
import mobi.parchment.host.SampleColors;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.TypedViewFactory;

public final class CinemaAdapter extends BaseAdapter implements TypedViewFactory {
    private static final long MILLIS_PER_SECOND = 1_000L;
    private static final long SECONDS_PER_MINUTE = 60L;

    private final Resources mResources;
    @Nullable private final TypedViewFactory mViewFactory;
    private final List<CinemaClip> mClips = new ArrayList<>();
    private final int mColorGold;
    private final int mColorAccent;
    private final int mColorMuted;
    private int mActivePosition = AdapterView.INVALID_POSITION;
    private int mNextCandidatePosition = AdapterView.INVALID_POSITION;
    private CinemaPlaybackSnapshot.Badge mActiveBadge = CinemaPlaybackSnapshot.Badge.PAUSED;

    public CinemaAdapter(
            @NonNull final Resources resources, @Nullable final TypedViewFactory viewFactory) {
        mResources = resources;
        mViewFactory = viewFactory;
        mColorGold = SampleColors.resolve(resources, R.color.suite_gold);
        mColorAccent = SampleColors.resolve(resources, R.color.suite_accent);
        mColorMuted = SampleColors.resolve(resources, R.color.suite_muted);
    }

    public void setClips(final List<CinemaClip> clips) {
        mClips.clear();
        if (clips != null) {
            mClips.addAll(clips);
        }
        notifyDataSetChanged();
    }

    public void appendClips(final List<CinemaClip> clips) {
        if (clips == null || clips.isEmpty()) {
            return;
        }
        mClips.addAll(clips);
        notifyDataSetChanged();
    }

    public void clearClips() {
        mClips.clear();
        mActivePosition = AdapterView.INVALID_POSITION;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mActiveBadge = CinemaPlaybackSnapshot.Badge.PAUSED;
        notifyDataSetChanged();
    }

    public void updatePlaybackFocus(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final CinemaPlaybackSnapshot state) {
        final boolean active = state.mActivePosition != AdapterView.INVALID_POSITION;
        final CinemaPlaybackSnapshot.Badge badge = state.badge(active, active);
        if (mActivePosition == state.mActivePosition
                && mNextCandidatePosition == state.mNextCandidatePosition
                && mActiveBadge == badge) {
            return;
        }
        mActivePosition = state.mActivePosition;
        mNextCandidatePosition = state.mNextCandidatePosition;
        mActiveBadge = badge;
        final int childCount = host.getChildCount();
        for (int index = 0; index < childCount; index++) {
            final View row = host.getChildAt(index);
            final int position = host.getPositionForView(row);
            if (position >= 0 && position < mClips.size()) {
                bindRowBadge(row, position, mClips.get(position));
            }
        }
    }

    public boolean isEligibleForPlayback(final int position) {
        return position >= 0 && position < mClips.size() && mClips.get(position).isVideo();
    }

    @Nullable
    public CinemaClip getClipOrNull(final int position) {
        return position >= 0 && position < mClips.size() ? mClips.get(position) : null;
    }

    @Nullable
    public Target<Bitmap> preload(
            final Context context,
            final RequestManager requests,
            final MediaTarget target,
            final int fallbackWidthPx,
            final int fallbackHeightPx) {
        final CinemaClip clip = getClipOrNull(target.getPosition());
        if (clip == null || clip.getId() != target.getItemId()) {
            return null;
        }
        final int width = target.getWidthPixels() > 0 ? target.getWidthPixels() : fallbackWidthPx;
        final int height =
                target.getHeightPixels() > 0 ? target.getHeightPixels() : fallbackHeightPx;
        return CoastImage.preload(
                context, requests, clip.getArtworkRes(), clip.getCrop(), width, height);
    }

    @Override
    public int getCount() {
        return mClips.size();
    }

    @Override
    public CinemaClip getItem(final int position) {
        return mClips.get(position);
    }

    @Override
    public long getItemId(final int position) {
        return mClips.get(position).getId();
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View createView(final Context context, final ViewGroup parent, final int viewType) {
        final View row;
        if (mViewFactory != null) {
            row = mViewFactory.createView(context, parent, viewType);
        } else {
            row = LayoutInflater.from(context).inflate(R.layout.cinema_clip_row, parent, false);
        }
        row.setClipToOutline(true);
        return row;
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        final View row =
                convertView != null ? convertView : createView(parent.getContext(), parent, 0);
        final CinemaClip clip = mClips.get(position);
        final ClipViewHolder holder = ClipViewHolder.from(row);
        holder.mArt.show(clip.getArtworkRes(), clip.getCrop());
        holder.mTitle.setText(clip.getTitle());
        holder.mMeta.setText(formatMeta(clip));
        bindRowBadge(row, position, clip);
        return row;
    }

    private void bindRowBadge(final View row, final int position, final CinemaClip clip) {
        final TextView badge = ClipViewHolder.from(row).mBadge;
        if (badge == null) {
            return;
        }
        final int badgeRes;
        final int badgeColor;
        if (!clip.isVideo()) {
            badgeRes = R.string.cinema_badge_still;
            badgeColor = mColorMuted;
        } else if (position == mActivePosition) {
            badgeRes = CinemaUiMapper.badgeResource(mActiveBadge);
            badgeColor = mColorGold;
        } else if (position == mNextCandidatePosition) {
            badgeRes = R.string.cinema_badge_next;
            badgeColor = mColorAccent;
        } else {
            badgeRes = R.string.cinema_badge_ready;
            badgeColor = mColorMuted;
        }
        final String badgeText = mResources.getString(badgeRes);
        badge.setText(badgeText);
        badge.setTextColor(badgeColor);
        row.setContentDescription(
                mResources.getString(
                        R.string.cinema_row_description,
                        clip.getTitle(),
                        formatMeta(clip),
                        badgeText));
    }

    private String formatMeta(final CinemaClip clip) {
        if (!clip.isVideo()) {
            return mResources.getString(R.string.cinema_row_meta_still, clip.getPage());
        }
        final long totalSeconds = clip.getDurationMs() / MILLIS_PER_SECOND;
        final long minutes = totalSeconds / SECONDS_PER_MINUTE;
        final long seconds = totalSeconds % SECONDS_PER_MINUTE;
        return mResources.getString(
                R.string.cinema_row_meta_reel, minutes, seconds, clip.getPage());
    }

    private static final class ClipViewHolder {
        private final CoastImage mArt;
        private final TextView mTitle;
        private final TextView mMeta;
        private final TextView mBadge;

        private ClipViewHolder(final View row) {
            mArt = row.findViewById(R.id.cinema_row_art);
            mArt.setClipToOutline(true);
            mTitle = row.findViewById(R.id.cinema_row_title);
            mMeta = row.findViewById(R.id.cinema_row_meta);
            mBadge = row.findViewById(R.id.cinema_row_badge);
        }

        private static ClipViewHolder from(final View row) {
            final Object tag = row.getTag();
            if (tag instanceof ClipViewHolder) {
                return (ClipViewHolder) tag;
            }
            final ClipViewHolder holder = new ClipViewHolder(row);
            row.setTag(holder);
            return holder;
        }
    }
}
