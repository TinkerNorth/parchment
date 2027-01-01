// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.Parcelable;
import android.view.AbsSavedState;
import android.view.ViewParent;
import androidx.annotation.Nullable;
import java.util.Locale;
import java.util.Objects;

/**
 * Coordinates saved-state serialization, live {@link Configuration} rebuilds (dark mode, font
 * scale, density, locale/RTL, orientation, screen layout), and explicit recycled-view memory
 * trimming for {@link AbstractAdapterView}.
 */
final class CollectionConfigAndStateCoordinator {
    private final AbstractAdapterView<?, ?> mHost;
    private boolean mHasConfigSnapshot;
    private int mLastUiMode;
    private float mLastFontScale;
    private int mLastDensityDpi;
    private int mLastLayoutDirection;
    private int mLastOrientation;
    private int mLastScreenLayout;
    private String mLastLocaleKey;

    CollectionConfigAndStateCoordinator(
            final AbstractAdapterView<?, ?> host, final Context context) {
        mHost = host;
        final Resources resources = context == null ? null : context.getResources();
        if (resources != null) {
            captureConfig(resources.getConfiguration());
        }
    }

    void onConfigurationChanged(@Nullable final Configuration newConfig) {
        mHost.mFramePipeline.mTelemetry.onDisplayConfigurationChanged();
        if (mHost.mSystemEnvironmentHub != null)
            mHost.mSystemEnvironmentHub.onConfigurationChanged();
        if (newConfig == null) {
            return;
        }
        if (!didVisualConfigChange(newConfig)) {
            return;
        }
        captureConfig(newConfig);
        rebuildForConfigurationChange();
    }

    void clearRecycledViews() {
        mHost.mFramePipeline.mTelemetry.discardFlingLayers(true);
        final AdapterViewInitializer<?> initializer = mHost.mAdapterViewInitializer;
        if (initializer == null) {
            return;
        }
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        final LayoutManager<?> layout = initializer.getLayoutManager();
        if (recycler != null) {
            recycler.clearRecycledViews();
        }
        if (layout != null) {
            layout.clearCellContainerPool();
        }
        if (!mHost.mFramePipeline.isInLayoutFrame() && !mHost.isInCollectionLayoutPass()) {
            mHost.mDetachedHost.finishDetachedViews();
        }
    }

    Parcelable onSaveInstanceState(final Parcelable superState) {
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final Parcelable layout = layoutManager.onSaveInstanceState(superState);
        final CheckedItems checked = mHost.mCheckedItems;
        if (checked == null) return layout;
        final CheckedIds snapshot = checked.snapshot();
        return new CheckedItemsState(layout, snapshot);
    }

    Parcelable unwrapSuperState(final Parcelable parcelable) {
        final CheckedItemsState checked =
                parcelable instanceof CheckedItemsState ? (CheckedItemsState) parcelable : null;
        final Parcelable layout = checked == null ? parcelable : checked.getSuperState();
        return layout instanceof AbsSavedState ? ((AbsSavedState) layout).getSuperState() : layout;
    }

    void finishRestoreInstanceState(final Parcelable parcelable) {
        final CheckedItemsState checked =
                parcelable instanceof CheckedItemsState ? (CheckedItemsState) parcelable : null;
        final Parcelable layout = checked == null ? parcelable : checked.getSuperState();
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        layoutManager.onRestoreInstanceState(layout);
        if (checked != null) {
            mHost.ensureCheckedItems().restoreState(checked.ids());
        }
    }

    private void rebuildForConfigurationChange() {
        final AdapterViewInitializer<?> initializer = mHost.mAdapterViewInitializer;
        if (initializer == null) {
            return;
        }
        final LayoutManager<?> layout = initializer.getLayoutManager();
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        mHost.mBoundCachePreserver.clearPreAttachFlags();
        mHost.mTouchCoordinator.resetOnConfigurationChange();
        mHost.mPrefetchCoordinator.cancelPrefetch();
        mHost.mFramePipeline.mTelemetry.discardFlingLayers(true);
        final ItemTransitions transitions = mHost.mItemTransitions;
        if (transitions != null) {
            transitions.cancel();
        }
        if (layout != null) {
            layout.mWindow.setDragAdmissionMargins(0, 0);
            layout.mPrefetch.clearSettlingLandingZone();
            layout.mPrefetch.clearPlannedCandidates();
            layout.mPrefetch.clearPassivePrefetchScenes();
            if (!mHost.mPassive && !layout.mCells.isEmpty()) {
                layout.beginGridReflow();
                if (recycler != null) {
                    recycler.onConfigurationChanged();
                }
                layout.invalidatePixelIndex();
                layout.clearCellContainerPool();
                layout.endGridReflow();
            } else {
                if (recycler != null) {
                    recycler.onConfigurationChanged();
                }
                layout.invalidatePixelIndex();
                layout.reconfigureSceneGeometry();
                layout.clearCellContainerPool();
            }
        } else if (recycler != null) {
            recycler.onConfigurationChanged();
        }
        if (!mHost.mFramePipeline.isInLayoutFrame() && !mHost.isInCollectionLayoutPass()) {
            mHost.mDetachedHost.finishDetachedViews();
        }
        notifyParallaxHostDirty();
        mHost.requestLayoutForCollection();
        mHost.invalidate();
    }

    private void notifyParallaxHostDirty() {
        if (mHost.mSceneHost != null) mHost.mSceneHost.onSceneDataChanged();
        final ViewParent parent = mHost.getParent();
        if (parent instanceof ParallaxStage) {
            final ParallaxStage stage = (ParallaxStage) parent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                stage.onDescendantInvalidated(mHost, mHost);
            } else {
                stage.invalidate();
            }
        }
    }

    private boolean didVisualConfigChange(final Configuration next) {
        if (!mHasConfigSnapshot) {
            return true;
        }
        return next.uiMode != mLastUiMode
                || Float.compare(next.fontScale, mLastFontScale) != 0
                || next.densityDpi != mLastDensityDpi
                || next.getLayoutDirection() != mLastLayoutDirection
                || next.orientation != mLastOrientation
                || next.screenLayout != mLastScreenLayout
                || !Objects.equals(localeKey(next), mLastLocaleKey);
    }

    private void captureConfig(@Nullable final Configuration config) {
        if (config == null) {
            return;
        }
        mHasConfigSnapshot = true;
        mLastUiMode = config.uiMode;
        mLastFontScale = config.fontScale;
        mLastDensityDpi = config.densityDpi;
        mLastLayoutDirection = config.getLayoutDirection();
        mLastOrientation = config.orientation;
        mLastScreenLayout = config.screenLayout;
        mLastLocaleKey = localeKey(config);
    }

    private static String localeKey(final Configuration config) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return config.getLocales().toLanguageTags();
        }
        return Locale.getDefault().toString();
    }
}
