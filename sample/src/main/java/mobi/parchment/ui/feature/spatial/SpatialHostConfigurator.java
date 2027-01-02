// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.Nullable;
import java.util.Collection;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.domain.spatial.SpatialCardSizing;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MagneticSnapPolicy;
import mobi.parchment.widget.adapterview.SnapAlignment;

final class SpatialHostConfigurator {
    private static final int ITEM_VIEW_CACHE_SIZE = 4;
    private static final int DECK_DEFAULT_HORIZONTAL_PAD_DP = 24;
    private static final int MAGNETIC_CAPTURE_RADIUS_DP = 64;
    private static final int MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC = 2400;

    private final Activity mActivity;
    private final FrameLayout mStage;
    private final SpatialCardSizing mSizing;

    SpatialHostConfigurator(
            final Activity activity, final FrameLayout stage, final SpatialCardSizing sizing) {
        mActivity = activity;
        mStage = stage;
        mSizing = sizing;
    }

    SpatialHostViews.BaseSpatialHostView createAndAttachHost(
            final SpatialMode mode,
            final SpatialCardAdapter adapter,
            final int stageWidth,
            final int cardWidth,
            @Nullable final AdpfWorkloadHintSink adpfSink) {
        final SpatialHostViews.BaseSpatialHostView host =
                SpatialPresentation.createHostForMode(mActivity, mode);
        configurePerformance(host, mode, adpfSink);
        applyPadding(host, stageWidth, cardWidth);
        host.setAdapter(adapter);
        host.setItemMotionPolicy(SpatialPresentation.policyForMode(mode));
        if (mode != SpatialMode.CARD_DECK) {
            host.setFocusAlignment(SnapAlignment.CENTER);
        }
        // Android restores a dynamically created host through this stable hierarchy ID.
        host.setId(R.id.spatial_gallery_host);
        final FrameLayout.LayoutParams hostParams =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        mStage.addView(host, 0, hostParams);
        return host;
    }

    void configurePerformance(
            final SpatialHostViews.BaseSpatialHostView host,
            final SpatialMode mode,
            @Nullable final AdpfWorkloadHintSink adpfSink) {
        host.setWorkloadHintSink(adpfSink);
        host.setGpuWorkloadHintsEnabled(true);
        host.setHapticDetentConfig(HapticDetentConfig.defaults());
        host.setItemViewCacheSize(ITEM_VIEW_CACHE_SIZE);
        host.setItemPrefetchEnabled(true);
        host.setTouchPredictionEnabled(true);
        if (mode == SpatialMode.COVER_FLOW_3D
                || mode == SpatialMode.CYLINDRICAL_WHEEL
                || mode == SpatialMode.ACCORDION_FOLD
                || mode == SpatialMode.HELIX_DEPTH) {
            host.setTapToSnapEnabled(true);
            host.setMagneticSnapPolicy(
                    new MagneticSnapPolicy(
                            mSizing.dpPx(MAGNETIC_CAPTURE_RADIUS_DP),
                            mSizing.dpPx(MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC)));
        }
    }

    void applyPadding(
            final SpatialHostViews.BaseSpatialHostView host,
            final int stageWidth,
            final int cardWidth) {
        if (host instanceof SpatialHostViews.PagerHostView) {
            final int horizontalPad = Math.max(0, (stageWidth - cardWidth) / 2);
            ((SpatialHostViews.PagerHostView) host).applyHorizontalPadding(horizontalPad);
        } else if (host instanceof SpatialHostViews.DeckHostView) {
            final int horizontalPad =
                    cardWidth > 0
                            ? Math.max(0, (stageWidth - cardWidth) / 2)
                            : mSizing.dpPx(DECK_DEFAULT_HORIZONTAL_PAD_DP);
            ((SpatialHostViews.DeckHostView) host).applyHorizontalPadding(horizontalPad);
        }
    }

    int resolveStageWidth() {
        final int measured = mStage.getWidth();
        if (measured > 0) {
            return measured;
        }
        final DisplayMetrics metrics = mActivity.getResources().getDisplayMetrics();
        return Math.max(1, metrics.widthPixels);
    }

    int resolveStageHeight() {
        final int measured = mStage.getHeight();
        if (measured > 0) {
            return measured;
        }
        final DisplayMetrics metrics = mActivity.getResources().getDisplayMetrics();
        return Math.max(1, metrics.heightPixels / 2);
    }

    static long[] toLongArray(final Collection<Long> values) {
        final long[] result = new long[values.size()];
        int index = 0;
        for (final Long value : values) {
            result[index++] = value.longValue();
        }
        return result;
    }
}
