// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.res.Resources;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.sample.R;

public final class CinemaClip {
    public static final int INITIAL_PAGE_SIZE = 18;
    public static final int NEXT_PAGE_SIZE = 6;
    private static final int STILL_INTERVAL = 4;
    private static final int CROP_VARIANTS = 3;
    private static final long BASE_DURATION_MS = 45_000L;
    private static final long DURATION_STEP_MS = 12_000L;
    private static final int DURATION_BUCKETS = 6;
    private static final int[] ARTWORKS = {
        R.drawable.atlas_light,
        R.drawable.atlas_arch,
        R.drawable.atlas_spruce,
        R.drawable.atlas_wharf,
        R.drawable.atlas_stacks,
        R.drawable.atlas_pool
    };

    private final long mId;
    private final String mTitle;
    private final int mArtworkRes;
    private final int mCrop;
    private final boolean mVideo;
    private final long mDurationMs;
    private final int mPage;

    public CinemaClip(
            final long id,
            final String title,
            final int artworkRes,
            final int crop,
            final boolean video,
            final long durationMs,
            final int page) {
        mId = id;
        mTitle = title;
        mArtworkRes = artworkRes;
        mCrop = crop;
        mVideo = video;
        mDurationMs = video ? Math.max(0L, durationMs) : 0L;
        mPage = page;
    }

    public long getId() {
        return mId;
    }

    public String getTitle() {
        return mTitle;
    }

    public int getArtworkRes() {
        return mArtworkRes;
    }

    public int getCrop() {
        return mCrop;
    }

    public boolean isVideo() {
        return mVideo;
    }

    public long getDurationMs() {
        return mDurationMs;
    }

    public int getPage() {
        return mPage;
    }

    public static List<CinemaClip> createPage(
            final Resources resources, final int pageNumber, final long startId, final int count) {
        final String[] titles = resources.getStringArray(R.array.cinema_clip_titles);
        final List<CinemaClip> clips = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final long id = startId + index;
            final int zeroBased = (int) (id - 1L);
            final boolean video = (id % STILL_INTERVAL) != 0L;
            final String baseTitle = titles[zeroBased % titles.length];
            final String title =
                    pageNumber <= 1
                            ? baseTitle
                            : resources.getString(
                                    R.string.cinema_paged_title, baseTitle, pageNumber);
            final int artwork = ARTWORKS[zeroBased % ARTWORKS.length];
            final int crop = (zeroBased / ARTWORKS.length) % CROP_VARIANTS;
            final long durationMs =
                    video
                            ? BASE_DURATION_MS + ((zeroBased % DURATION_BUCKETS) * DURATION_STEP_MS)
                            : 0L;
            clips.add(new CinemaClip(id, title, artwork, crop, video, durationMs, pageNumber));
        }
        return clips;
    }
}
