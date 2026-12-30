// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.content.res.Resources;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.sample.R;

public final class SpatialCatalog {
    private SpatialCatalog() {}

    public static final int CARD_COUNT = 12;
    private static final long BASE_CARD_ID = 1001L;

    public static final class SpatialCard {
        public final long mId;
        public final int mArtworkRes;
        public final int mCrop;
        public final String mBadge;
        public final String mTitle;
        public final String mSubtitle;
        public final String mDescription;

        SpatialCard(
                final long id,
                final int artworkRes,
                final int crop,
                final String badge,
                final String title,
                final String subtitle,
                final String description) {
            mId = id;
            mArtworkRes = artworkRes;
            mCrop = crop;
            mBadge = badge;
            mTitle = title;
            mSubtitle = subtitle;
            mDescription = description;
        }
    }

    public static List<SpatialCard> buildCatalog(@NonNull final Resources resources) {
        final String[] titles = resources.getStringArray(R.array.spatial_card_titles);
        final String[] subtitles = resources.getStringArray(R.array.spatial_card_subtitles);
        final List<SpatialCard> catalog = new ArrayList<>(CARD_COUNT);
        for (int index = 0; index < CARD_COUNT; index++) {
            final int artwork = CoastalCatalog.artwork(index);
            final int crop = index / 6;
            final String badge = resources.getString(R.string.spatial_card_badge, index + 1);
            final String title = titles[index % titles.length];
            final String subtitle = subtitles[index % subtitles.length];
            final String description =
                    resources.getString(R.string.spatial_card_description, badge, title, subtitle);
            catalog.add(
                    new SpatialCard(
                            BASE_CARD_ID + index,
                            artwork,
                            crop,
                            badge,
                            title,
                            subtitle,
                            description));
        }
        return Collections.unmodifiableList(catalog);
    }
}
