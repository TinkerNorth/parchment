// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.selection;

import android.app.ActionBar;
import android.app.Activity;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.domain.selection.HingeRectMath;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.FoldHingeBounds;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.gridview.GridView;

final class PrintSelectionLayoutModes implements AutoCloseable {
    private static final String STATE_ZOOM_COLUMNS = "zoomColumns";
    private static final String STATE_LASSO_ENABLED = "lassoEnabled";
    private static final String STATE_HINGE_ENABLED = "hingeEnabled";
    private static final int[] ZOOM_COLUMNS = {1, 2, 3, 4};

    private final Activity mActivity;
    private final GridView<CoastAdapter> mPrints;
    private final DragRangeSelectController.OnRangeSelectListener mRangeSelectListener;
    private final HingeLayoutListener mHingeLayoutListener = new HingeLayoutListener(this);
    private final ColumnTierListener mColumnTierListener = new ColumnTierListener(this);

    private GridPinchZoomController mPinchZoom;
    private DragRangeSelectController mDragRangeSelect;
    private int mZoomColumns;
    private boolean mLassoEnabled;
    private boolean mHingeEnabled;

    PrintSelectionLayoutModes(
            final Activity activity,
            final GridView<CoastAdapter> prints,
            final DragRangeSelectController.OnRangeSelectListener rangeSelectListener,
            @Nullable final Bundle state) {
        mActivity = activity;
        mPrints = prints;
        mRangeSelectListener = rangeSelectListener;

        mPinchZoom = GridPinchZoomController.attach(mPrints, ZOOM_COLUMNS, mColumnTierListener);
        mPinchZoom.installAccessibilityActions();
        mPrints.addOnLayoutChangeListener(mHingeLayoutListener);

        if (state != null) {
            mZoomColumns = state.getInt(STATE_ZOOM_COLUMNS, 0);
            if (mZoomColumns > 0) {
                mPinchZoom.setColumnCount(mZoomColumns);
            }
            mLassoEnabled = state.getBoolean(STATE_LASSO_ENABLED, false);
            mHingeEnabled = state.getBoolean(STATE_HINGE_ENABLED, false);
        }
        if (mLassoEnabled) {
            setLassoEnabled(true);
        }
        if (mHingeEnabled) {
            applyHingeBounds();
        }
        updateSubtitle();
    }

    void saveState(@NonNull final Bundle state) {
        state.putInt(STATE_ZOOM_COLUMNS, mZoomColumns);
        state.putBoolean(STATE_LASSO_ENABLED, mLassoEnabled);
        state.putBoolean(STATE_HINGE_ENABLED, mHingeEnabled);
    }

    void syncMenuChecks(final Menu menu) {
        final MenuItem lasso = menu.findItem(R.id.print_selection_lasso);
        if (lasso != null) {
            lasso.setChecked(mLassoEnabled);
        }
        final MenuItem hinge = menu.findItem(R.id.print_selection_hinge);
        if (hinge != null) {
            hinge.setChecked(mHingeEnabled);
        }
    }

    boolean onOptionsItemSelected(final MenuItem item) {
        final int id = item.getItemId();
        if (!applyOption(id)) {
            return false;
        }
        if (id == R.id.print_selection_lasso) {
            item.setChecked(mLassoEnabled);
        } else if (id == R.id.print_selection_hinge) {
            item.setChecked(mHingeEnabled);
        }
        return true;
    }

    boolean applyOption(final int id) {
        if (id == R.id.print_selection_zoom_in) {
            syncPinchZoomToResolvedLanesIfUnset();
            mPinchZoom.zoomIn();
            return true;
        }
        if (id == R.id.print_selection_zoom_out) {
            syncPinchZoomToResolvedLanesIfUnset();
            mPinchZoom.zoomOut();
            return true;
        }
        if (id == R.id.print_selection_lasso) {
            setLassoEnabled(!mLassoEnabled);
            return true;
        }
        if (id == R.id.print_selection_hinge) {
            setHingeEnabled(!mHingeEnabled);
            return true;
        }
        return false;
    }

    GridPinchZoomController pinchZoomController() {
        return mPinchZoom;
    }

    DragRangeSelectController dragRangeSelectController() {
        return mDragRangeSelect;
    }

    boolean isLassoEnabled() {
        return mLassoEnabled;
    }

    boolean isHingeEnabled() {
        return mHingeEnabled;
    }

    @Override
    public void close() {
        mPrints.removeOnLayoutChangeListener(mHingeLayoutListener);
        if (mDragRangeSelect != null) {
            mDragRangeSelect.close();
            mDragRangeSelect = null;
        }
        if (mPinchZoom != null) {
            mPinchZoom.close();
            mPinchZoom = null;
        }
    }

    private void syncPinchZoomToResolvedLanesIfUnset() {
        if (mZoomColumns > 0 || mPinchZoom == null) {
            return;
        }
        final int resolved = mPrints.getResolvedLaneCount();
        final int clamped =
                Math.max(
                        ZOOM_COLUMNS[0], Math.min(ZOOM_COLUMNS[ZOOM_COLUMNS.length - 1], resolved));
        mPinchZoom.setColumnCount(clamped);
    }

    private void setLassoEnabled(final boolean enabled) {
        mLassoEnabled = enabled;
        if (enabled) {
            if (mDragRangeSelect == null) {
                mDragRangeSelect = DragRangeSelectController.attach(mPrints, mRangeSelectListener);
            }
        } else if (mDragRangeSelect != null) {
            mDragRangeSelect.close();
            mDragRangeSelect = null;
        }
        updateSubtitle();
    }

    private void setHingeEnabled(final boolean enabled) {
        mHingeEnabled = enabled;
        if (enabled) {
            applyHingeBounds();
        } else {
            mPrints.setFoldHingeBounds(FoldHingeBounds.NONE);
        }
        updateSubtitle();
    }

    void applyHingeBounds() {
        if (!mHingeEnabled) {
            return;
        }
        final int width =
                mPrints.getWidth() > 0
                        ? mPrints.getWidth()
                        : mActivity.getResources().getDisplayMetrics().widthPixels;
        final int height =
                mPrints.getHeight() > 0
                        ? mPrints.getHeight()
                        : mActivity.getResources().getDisplayMetrics().heightPixels;
        final int requested =
                mActivity.getResources().getDimensionPixelSize(R.dimen.print_selection_hinge_width);
        final HingeRectMath bounds = HingeRectMath.center(width, height, requested);
        if (bounds == null) {
            return;
        }
        final Rect rect = new Rect(bounds.mLeft, 0, bounds.mRight, height);
        mPrints.setFoldHingeBounds(new FoldHingeBounds(rect, true, true));
    }

    void onColumnTierChanged(
            final int columnCount,
            final int tierIndex,
            final long focalStableId,
            final int focalPosition) {
        mZoomColumns = columnCount;
        if (mHingeEnabled) {
            applyHingeBounds();
        }
        updateSubtitle();
        final int focusOrdinal =
                focalPosition != AdapterView.INVALID_POSITION ? focalPosition + 1 : 0;
        final long stableId = focalStableId != AdapterView.INVALID_ROW_ID ? focalStableId : 0L;
        mPrints.setContentDescription(
                mActivity.getString(
                        R.string.print_selection_grid_zoom_description,
                        tierIndex + 1,
                        ZOOM_COLUMNS.length,
                        columnCount,
                        focusOrdinal,
                        stableId));
    }

    private void updateSubtitle() {
        final ActionBar bar = mActivity.getActionBar();
        if (bar == null) {
            return;
        }
        if (mZoomColumns == 0 && !mLassoEnabled && !mHingeEnabled) {
            bar.setSubtitle(null);
            return;
        }
        final int columns =
                mZoomColumns > 0 ? mZoomColumns : Math.max(1, mPrints.getResolvedLaneCount());
        final int subtitleRes;
        if (mLassoEnabled && mHingeEnabled) {
            subtitleRes = R.plurals.print_selection_subtitle_lasso_hinge;
        } else if (mLassoEnabled) {
            subtitleRes = R.plurals.print_selection_subtitle_lasso;
        } else if (mHingeEnabled) {
            subtitleRes = R.plurals.print_selection_subtitle_hinge;
        } else {
            subtitleRes = R.plurals.print_selection_subtitle_columns;
        }
        bar.setSubtitle(mActivity.getResources().getQuantityString(subtitleRes, columns, columns));
    }

    private static final class ColumnTierListener
            implements GridPinchZoomController.OnColumnTierChangedListener {
        private final PrintSelectionLayoutModes mOwner;

        private ColumnTierListener(final PrintSelectionLayoutModes owner) {
            mOwner = owner;
        }

        @Override
        public void onColumnTierChanged(
                final int columnCount,
                final int tierIndex,
                final long focalStableId,
                final int focalPosition) {
            mOwner.onColumnTierChanged(columnCount, tierIndex, focalStableId, focalPosition);
        }
    }

    private static final class HingeLayoutListener implements View.OnLayoutChangeListener {
        private final PrintSelectionLayoutModes mOwner;

        private HingeLayoutListener(final PrintSelectionLayoutModes owner) {
            mOwner = owner;
        }

        @Override
        public void onLayoutChange(
                final View view,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            if (mOwner.mHingeEnabled
                    && ((right - left) != (oldRight - oldLeft)
                            || (bottom - top) != (oldBottom - oldTop))) {
                mOwner.applyHingeBounds();
            }
        }
    }
}
