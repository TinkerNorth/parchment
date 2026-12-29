// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.home;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.data.TvBrowseCatalog.BrowseItem;
import mobi.parchment.data.TvBrowseCatalog.RailSpec;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;

final class TvBrowseHeroBinder {
    private static final long HERO_FADE_MS = 140L;
    private final CoastImage mHeroBackdrop;
    private final TextView mHeroEyebrow;
    private final TextView mHeroTitle;
    private final TextView mHeroDescription;
    private final LinearLayout mHeroPills;

    @Nullable private ObjectAnimator mHeroAnimator;
    private long mHeroItemId = -1L;

    TvBrowseHeroBinder(final Activity activity) {
        mHeroBackdrop = activity.findViewById(R.id.tv_hero_backdrop);
        mHeroEyebrow = activity.findViewById(R.id.tv_hero_eyebrow);
        mHeroTitle = activity.findViewById(R.id.tv_hero_title);
        mHeroDescription = activity.findViewById(R.id.tv_hero_description);
        mHeroPills = activity.findViewById(R.id.tv_hero_pills);
    }

    void close() {
        if (mHeroAnimator != null) {
            mHeroAnimator.cancel();
            mHeroAnimator = null;
        }
    }

    void show(@NonNull final RailSpec rail, @NonNull final BrowseItem item, final boolean animate) {
        if (mHeroItemId == item.mId) {
            return;
        }
        mHeroItemId = item.mId;
        mHeroEyebrow.setText(rail.mTitleRes);
        mHeroTitle.setText(item.mTitleRes);
        mHeroDescription.setText(item.mDescriptionRes);
        mHeroBackdrop.showBackdrop(item.mArtworkRes);
        renderPills(item);
        if (animate) {
            if (mHeroAnimator != null) {
                mHeroAnimator.cancel();
            }
            mHeroBackdrop.setAlpha(0.72f);
            mHeroAnimator = ObjectAnimator.ofFloat(mHeroBackdrop, View.ALPHA, 0.72f, 1f);
            mHeroAnimator.setDuration(HERO_FADE_MS);
            mHeroAnimator.start();
        } else {
            mHeroBackdrop.setAlpha(1f);
        }
    }

    private void renderPills(final BrowseItem item) {
        final int count = item.pillCount();
        while (mHeroPills.getChildCount() < count) {
            final LayoutInflater inflater = LayoutInflater.from(mHeroPills.getContext());
            inflater.inflate(R.layout.tv_hero_pill, mHeroPills);
        }
        for (int index = 0; index < mHeroPills.getChildCount(); index++) {
            final TextView pill = (TextView) mHeroPills.getChildAt(index);
            if (index < count) {
                pill.setText(item.pillAt(index));
                pill.setVisibility(View.VISIBLE);
            } else {
                pill.setVisibility(View.GONE);
            }
        }
    }
}
