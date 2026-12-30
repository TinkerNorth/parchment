// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.generated.SpatialGalleryCardFactory;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.spatial.SpatialCardAdapter;
import mobi.parchment.ui.feature.spatial.SpatialStageController;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.SharedRowPool;

public final class SpatialGalleryActivity extends BaseSampleActivity
        implements SpatialStageController.Chrome {
    public static final String EXTRA_MODE = "mode";
    private static final int POOL_CAPACITY = 8;
    private static final int WARM_CARD_COUNT = 6;

    private SpatialStageController mStage;

    @Override
    protected void onCreate(@Nullable final Bundle savedInstanceState) {
        getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_spatial_gallery);
        final SharedRowPool pool = new SharedRowPool(POOL_CAPACITY);
        managePool(pool);
        poolWarmer().warm(pool, SpatialGalleryCardFactory.INSTANCE, 0, WARM_CARD_COUNT);
        final Intent intent = getIntent();
        final String mode = intent == null ? null : intent.getStringExtra(EXTRA_MODE);
        mStage =
                new SpatialStageController(
                        this, this, pool, isTv(), tvAudio(), mode, savedInstanceState);
    }

    @Override
    public void onHostAttached(final View host, final int hint) {
        setTvHint(hint);
        suppressTvSounds(host);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        mStage.save(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        return mStage != null && mStage.handleSpatialKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (mStage != null) {
            mStage.close();
        }
        super.onDestroy();
    }

    int activeCardWidthPxForTest() {
        return mStage.activeCardWidthPxForTest();
    }

    SpatialMode currentMode() {
        return mStage.currentMode();
    }

    @Nullable
    SpatialHostViews.BaseSpatialHostView activeHost() {
        return mStage.activeHost();
    }

    CardDeckTouchController deckController() {
        return mStage.deckController();
    }

    @Nullable
    SpatialCardAdapter activeAdapter() {
        return mStage.activeAdapter();
    }

    @Nullable
    AdpfWorkloadHintSink adpfSink() {
        return mStage.adpfSink();
    }

    int pinnedCount() {
        return mStage.pinnedCount();
    }

    int undoCount() {
        return mStage.undoCount();
    }

    int deckRemainingCount() {
        return mStage.deckRemainingCount();
    }

    void updateSwipeBadges(final float like, final float nope, final float superLike) {
        mStage.updateSwipeBadges(like, nope, superLike);
    }
}
